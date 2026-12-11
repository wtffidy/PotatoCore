-- PotatoCore NuclearCraft: reactor-side telemetry and remote control.
-- The computer's BACK face must touch the reactor controller.
-- The Ender Modem is auto-detected on any side (including TOP).

local REACTOR_TYPE = "nc_fission_reactor"
local DATA_CHANNEL = 48112
local COMMAND_CHANNEL = 48113
local CONTROL_SIDE = "left"
local WARNING_PERCENT = 0.60
local SHUTDOWN_PERCENT = 0.70
local DEFAULT_MAX_HEAT = 480000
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

    -- Measure actual stored-heat movement; getHeat() is theoretical and includes reactor output data during ramp-down.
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

    -- Report live reactor state, not the last START/STOP command acknowledgement.
    local energyStored = numeric(read("getEnergyStored"))
    local energyPerTick = numeric(read("getEnergyPerTick"))
    local steamRate = numeric(read("getSteamRate"))
    local heatMultiplier = numeric(read("getHeatMultiplier"))
    local reactorEnabled = read("isReactorEnabled")
    local redstoneAllowed = read("isRedstoneActivated")
    local controlOutput
    if API_CONTROL then
        controlOutput = reactorEnabled == nil and commandedOn or reactorEnabled == true
    else
        controlOutput = redstone.getOutput(CONTROL_SIDE)
    end
    local controlStatus
    if heat >= shutdownHeat then
        controlStatus = "SAFETY TRIP"
    elseif reactorEnabled == false then
        controlStatus = "SHUTDOWN LATCH"
    elseif redstoneAllowed == false then
        controlStatus = "PORT SWITCH OFF"
    elseif heatMultiplier ~= nil and heatMultiplier <= 0 and (energyPerTick or 0) <= 0 and (steamRate or 0) <= 0 then
        controlStatus = "ZERO HEAT MULTIPLIER"
    elseif energyPerTick and energyPerTick > 0 then
        controlStatus = "GENERATING POWER"
    elseif steamMode == true and steamRate and steamRate > 0 then
        controlStatus = "GENERATING STEAM"
    elseif controlOutput then
        controlStatus = "START SIGNAL / IDLE"
    else
        controlStatus = "OFF"
    end

    return {
        protocol = "potatocore_nuclearcraft_v1",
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
        depletion = numeric(read("getDepletionProgress")),
        fuel = getFuelStatus(),
        steamMode = steamMode,
        steamRate = steamRate,
        warningHeat = warningHeat,
        shutdownHeat = shutdownHeat,
        controlOutput = controlOutput,
        controlStatus = controlStatus,
        reactorEnabled = reactorEnabled,
        redstoneAllowed = redstoneAllowed,
        controlSide = CONTROL_SIDE,
        updatedAt = os.clock()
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

-- Start safely. Use API shutdown only when both paired methods are available;
-- otherwise use the external Switch-mode port and never latch force-shutdown.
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
print("Wireless modem detected. Data channel: " .. DATA_CHANNEL)
local maxHeat, warningHeat, shutdownHeat = getHeatLimits()
print("Command channel: " .. COMMAND_CHANNEL .. " | Redstone output: " .. CONTROL_SIDE)
if API_CONTROL then
    print("Control mode: NuclearCraft ComputerCraft API.")
else
    print("Control mode: redstone fallback; connect output to a Switch-mode Reactor Port.")
end
print("Dynamic limits: warning=" .. math.floor(warningHeat) .. ", trip=" .. math.floor(shutdownHeat) .. " / " .. math.floor(maxHeat))
print("The switch signal starts OFF. Use the remote monitor to start it.")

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
        local event, side, channel, replyChannel, message = os.pullEvent("modem_message")
        if channel == COMMAND_CHANNEL and type(message) == "table" and message.protocol == "potatocore_nuclearcraft_control_v1" then
            handleCommand(message)
        end
    end
end

parallel.waitForAll(broadcastLoop, commandLoop)
