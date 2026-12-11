-- PotatoCore NuclearCraft: reactor-side telemetry and remote control.
-- The computer's BACK face must touch the reactor controller.
-- The Ender Modem is auto-detected on any side (including TOP).

local REACTOR_TYPE = "nc_fission_reactor"
local DATA_CHANNEL = 48112
local COMMAND_CHANNEL = 48113
local CONTROL_SIDE = "back"
local WARNING_HEAT = 288000
local SHUTDOWN_HEAT = 336000
local MAX_HEAT = 480000
local UPDATE_SECONDS = 0.5

local reactor = peripheral.find(REACTOR_TYPE)
if not reactor then
    error("Reactor peripheral not found. Place this computer against the reactor controller.")
end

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

local commandStatus = "SAFE START: OUTPUT OFF"
local previousHeat = nil
local previousSampleTime = nil
local smoothedHeatRate = nil

local function buildPacket()
    local heat = numeric(read("getHeatStored")) or 0
    local heatGeneration = numeric(read("getHeat")) or 0
    local cooling = numeric(read("getCooling")) or 0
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
    if heatRatePerSecond and heatRatePerSecond < -0.01 and heat > WARNING_HEAT then
        cooldownSeconds = (heat - WARNING_HEAT) / -heatRatePerSecond
    end

    return {
        protocol = "potatocore_nuclearcraft_v1",
        heat = heat,
        maxHeat = numeric(read("getMaxHeatCapacity")) or MAX_HEAT,
        heatGeneration = heatGeneration,
        cooling = cooling,
        heatRatePerSecond = heatRatePerSecond,
        cooldownSeconds = cooldownSeconds,
        energyStored = numeric(read("getEnergyStored")),
        energyPerTick = numeric(read("getEnergyPerTick")),
        depletion = numeric(read("getDepletionProgress")),
        fuel = getFuelStatus(),
        steamMode = steamMode,
        steamRate = numeric(read("getSteamRate")),
        warningHeat = WARNING_HEAT,
        shutdownHeat = SHUTDOWN_HEAT,
        controlOutput = redstone.getOutput(CONTROL_SIDE),
        controlStatus = heat >= SHUTDOWN_HEAT and "SAFETY TRIP" or commandStatus,
        controlSide = CONTROL_SIDE,
        updatedAt = os.clock()
    }
end

local function handleCommand(message)
    if message.command == "off" then
        redstone.setOutput(CONTROL_SIDE, false)
        local ok, err = pcall(reactor.disableReactor)
        if ok then
            commandStatus = "STOP REQUESTED"
            print("Remote STOP request accepted.")
        else
            commandStatus = "STOP FAILED: " .. tostring(err)
            printError(commandStatus)
        end
        return
    end

    if message.command == "on" then
        local heat = numeric(read("getHeatStored"))
        local formed = read("isFormed")

        if heat == nil then
            commandStatus = "START BLOCKED: HEAT UNAVAILABLE"
            return
        end
        if heat >= WARNING_HEAT then
            commandStatus = "START BLOCKED: HEAT TOO HIGH"
            return
        end
        if formed == false then
            commandStatus = "START BLOCKED: REACTOR NOT FORMED"
            return
        end

        local signalOk, signalError = pcall(redstone.setOutput, CONTROL_SIDE, true)
        if not signalOk then
            commandStatus = "START FAILED: " .. tostring(signalError)
            return
        end

        local enableOk, enableError = pcall(reactor.enableReactor)
        if enableOk then
            commandStatus = "START REQUESTED"
            print("Remote START request accepted.")
        else
            redstone.setOutput(CONTROL_SIDE, false)
            commandStatus = "START FAILED: " .. tostring(enableError)
            printError(commandStatus)
        end
    end
end

-- Start in a known, safe state. Use the remote monitor's START button when ready.
redstone.setOutput(CONTROL_SIDE, false)
local shutdownOk, shutdownError = pcall(reactor.disableReactor)
if not shutdownOk then
    commandStatus = "STARTUP SHUTDOWN FAILED: " .. tostring(shutdownError)
end
modem.open(COMMAND_CHANNEL)

print("PotatoCore NuclearCraft controller online.")
print("Wireless modem detected. Data channel: " .. DATA_CHANNEL)
print("Command channel: " .. COMMAND_CHANNEL .. " | Redstone output: " .. CONTROL_SIDE)
print("The reactor starts OFF. Use the remote monitor to start it.")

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
