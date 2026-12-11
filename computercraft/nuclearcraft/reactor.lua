-- PotatoCore NuclearCraft: reactor-side telemetry and remote control.
-- Keep the local safety watcher independent from the wireless monitor.

local REACTOR_TYPE = "nc_fission_reactor"
local DATA_CHANNEL = 48112
local COMMAND_CHANNEL = 48113
local CONTROL_SIDE = "left"
local WARNING_PERCENT = 0.60
local SHUTDOWN_PERCENT = 0.70
local DEFAULT_MAX_HEAT = 4800000
local UPDATE_SECONDS = 0.5

local reactor = peripheral.find(REACTOR_TYPE)
if not reactor then
    error("Reactor peripheral not found. Place this computer against the reactor controller.")
end

local API_CONTROL = type(reactor.enableReactor) == "function" and type(reactor.disableReactor) == "function"
local commandedOn = false

local modem = peripheral.find("modem", function(_, candidate)
    return candidate.isWireless()
end)
if not modem then
    error("No wireless modem found. Attach an Ender Modem to this computer.")
end

local function read(method)
    local fn = reactor[method]
    if type(fn) ~= "function" then return nil end
    local ok, value = pcall(fn)
    if ok then return value end
    return nil
end

local function numeric(value)
    if type(value) == "number" then return value end
    return nil
end

local function getFuelStatus()
    local fuel = read("getFuelInSlot")
    if fuel == nil then return "UNKNOWN" end
    if type(fuel) == "table" then
        for _, value in pairs(fuel) do
            if value ~= nil then return "LOADED" end
        end
        return "EMPTY"
    end
    return tostring(fuel)
end

local function getHeatLimits()
    local maxHeat = numeric(read("getMaxHeatCapacity")) or DEFAULT_MAX_HEAT
    if maxHeat <= 0 then maxHeat = DEFAULT_MAX_HEAT end
    return maxHeat, maxHeat * WARNING_PERCENT, maxHeat * SHUTDOWN_PERCENT
end

local previousHeat = nil
local previousSampleTime = nil
local smoothedHeatRate = nil

local function buildPacket()
    local heat = numeric(read("getHeatStored")) or 0
    local heatGeneration = numeric(read("getHeat")) or 0
    local cooling = numeric(read("getCooling")) or 0
    local maxHeat, warningHeat, shutdownHeat = getHeatLimits()
    local steamMode = read("isSteamMode")
    local now = os.clock()
    local heatRatePerSecond = nil

    -- Track real stored-heat movement instead of treating theoretical generation as net heating.
    if previousHeat ~= nil and previousSampleTime ~= nil then
        local elapsed = now - previousSampleTime
        if elapsed > 0 then
            local measuredRate = (heat - previousHeat) / elapsed
            smoothedHeatRate = smoothedHeatRate and (smoothedHeatRate * 0.6 + measuredRate * 0.4) or measuredRate
            heatRatePerSecond = smoothedHeatRate
        end
    end
    previousHeat = heat
    previousSampleTime = now

    local cooldownSeconds = nil
    if heatRatePerSecond and heatRatePerSecond < -0.01 and heat > warningHeat then
        cooldownSeconds = (heat - warningHeat) / -heatRatePerSecond
    end

    local energyStored = numeric(read("getEnergyStored"))
    local energyPerTick = numeric(read("getEnergyPerTick"))
    local steamRate = numeric(read("getSteamRate"))
    local heatMultiplier = numeric(read("getHeatMultiplier"))
    local depletion = numeric(read("getDepletionProgress"))
    local formed = read("isFormed")
    local hasRecipe = read("hasRecipe")
    local fuelStatus = getFuelStatus()
    local reactorEnabled = read("isReactorEnabled")
    local redstoneAllowed = read("isRedstoneActivated")

    -- Optional getters are included only when the installed NuclearCraft build exposes them.
    local irradiationLines = numeric(read("getIrradiationLines"))
    local irradiativeFlux = numeric(read("getIrradiativeFlux"))
    local validIrradiators = numeric(read("getValidIrradiators"))
    local allIrradiators = numeric(read("getAllIrradiators"))
    local activeHeatSinks = numeric(read("getActiveHeatSinksCount"))

    local controlOutput
    if API_CONTROL then
        controlOutput = reactorEnabled == nil and commandedOn or reactorEnabled == true
    else
        controlOutput = redstone.getOutput(CONTROL_SIDE)
    end

    local controlStatus
    if heat >= shutdownHeat then
        controlStatus = "SAFETY TRIP"
    elseif formed == false then
        controlStatus = "REACTOR NOT FORMED"
    elseif reactorEnabled == false then
        controlStatus = "SHUTDOWN LATCH"
    elseif redstoneAllowed == false then
        controlStatus = "PORT SWITCH OFF"
    elseif steamMode == true and steamRate and steamRate > 0 then
        controlStatus = "GENERATING STEAM"
    elseif energyPerTick and energyPerTick > 0 then
        controlStatus = "GENERATING POWER"
    elseif controlOutput and heatMultiplier ~= nil and heatMultiplier <= 0 and (energyPerTick or 0) <= 0 and (steamRate or 0) <= 0 then
        controlStatus = "ZERO HEAT MULTIPLIER"
    elseif controlOutput and fuelStatus == "EMPTY" then
        controlStatus = "ENABLED / NO FUEL"
    elseif controlOutput and hasRecipe == true and heatRatePerSecond and heatRatePerSecond > 1 then
        controlStatus = "HEATING / REACTING"
    elseif controlOutput and hasRecipe == true then
        controlStatus = "ENABLED / WAITING"
    elseif controlOutput then
        controlStatus = "STARTED / SPIN-UP"
    elseif hasRecipe == true then
        controlStatus = "COASTING / DECAYING"
    else
        controlStatus = "OFF"
    end

    return {
        protocol = "potatocore_nuclearcraft_v2",
        reactorName = read("getName"),
        heat = heat,
        maxHeat = maxHeat,
        heatGeneration = heatGeneration,
        cooling = cooling,
        netHeatPerTick = heatGeneration - cooling,
        heatRatePerSecond = heatRatePerSecond,
        cooldownSeconds = cooldownSeconds,
        energyStored = energyStored,
        energyPerTick = energyPerTick,
        heatMultiplier = heatMultiplier,
        depletion = depletion,
        fuel = fuelStatus,
        steamMode = steamMode,
        steamRate = steamRate,
        warningHeat = warningHeat,
        shutdownHeat = shutdownHeat,
        formed = formed,
        hasRecipe = hasRecipe,
        fuelCells = numeric(read("getFuelCellsCount")),
        moderators = numeric(read("getModeratorsCount")),
        heatSinks = numeric(read("getHeatSinksCount")),
        activeHeatSinks = activeHeatSinks,
        irradiationLines = irradiationLines,
        irradiativeFlux = irradiativeFlux,
        validIrradiators = validIrradiators,
        allIrradiators = allIrradiators,
        controlOutput = controlOutput,
        controlStatus = controlStatus,
        reactorEnabled = reactorEnabled,
        redstoneAllowed = redstoneAllowed,
        controlMode = API_CONTROL and "NUCLEARCRAFT API" or "SWITCH PORT",
        controlSide = CONTROL_SIDE,
        updatedAt = now
    }
end

local function handleCommand(message)
    if message.command == "off" then
        redstone.setOutput(CONTROL_SIDE, false)
        if API_CONTROL then
            local ok, err = pcall(reactor.disableReactor)
            if not ok then
                printError("Remote STOP failed: " .. tostring(err))
                return
            end
            commandedOn = false
            print("Remote STOP accepted by NuclearCraft.")
        else
            commandedOn = false
            redstone.setOutput(CONTROL_SIDE, false)
            print("Remote STOP signal sent to the Switch-mode reactor port.")
        end
        return
    end

    if message.command == "on" then
        local heat = numeric(read("getHeatStored"))
        local formed = read("isFormed")

        if heat == nil then
            printError("START BLOCKED: HEAT UNAVAILABLE")
            return
        end
        local _, warningHeat = getHeatLimits()
        if heat >= warningHeat then
            printError("START BLOCKED: HEAT TOO HIGH")
            return
        end
        if formed ~= true then
            printError("START BLOCKED: REACTOR NOT FORMED")
            return
        end

        if API_CONTROL then
            local enableOk, enableError = pcall(reactor.enableReactor)
            if not enableOk then
                printError("START FAILED: " .. tostring(enableError))
                return
            end
            commandedOn = true
            print("START accepted by NuclearCraft.")
        else
            local signalOk, signalError = pcall(redstone.setOutput, CONTROL_SIDE, true)
            if not signalOk then
                printError("START FAILED: " .. tostring(signalError))
                return
            end
            commandedOn = true
            print("START signal sent to the Switch-mode reactor port.")
        end
    end
end

-- Start safely. The API is used only when both paired control methods exist.
if API_CONTROL then
    local shutdownOk, shutdownError = pcall(reactor.disableReactor)
    if not shutdownOk then
        printError("STARTUP SHUTDOWN FAILED: " .. tostring(shutdownError))
    end
else
    redstone.setOutput(CONTROL_SIDE, false)
end
commandedOn = false
modem.open(COMMAND_CHANNEL)

print("PotatoCore NuclearCraft controller online.")
print("Telemetry channel: " .. DATA_CHANNEL .. " | Command channel: " .. COMMAND_CHANNEL)
print("Control mode: " .. (API_CONTROL and "NuclearCraft API" or "Switch-mode Reactor Port"))
print("Redstone output: " .. CONTROL_SIDE .. " | Limits: " .. WARNING_PERCENT * 100 .. "% / " .. SHUTDOWN_PERCENT * 100 .. "%")
print("Startup control state: OFF. Use the remote monitor to start.")

local function broadcastLoop()
    while true do
        local packet = buildPacket()
        local ok, err = pcall(modem.transmit, DATA_CHANNEL, DATA_CHANNEL, packet)
        if not ok then printError("Telemetry transmit failed: " .. tostring(err)) end
        sleep(UPDATE_SECONDS)
    end
end

local function commandLoop()
    while true do
        local _, _, channel, _, message = os.pullEvent("modem_message")
        if channel == COMMAND_CHANNEL and type(message) == "table" and message.protocol == "potatocore_nuclearcraft_control_v1" then
            handleCommand(message)
        end
    end
end

parallel.waitForAll(broadcastLoop, commandLoop)
