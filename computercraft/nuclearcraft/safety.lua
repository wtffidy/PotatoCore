-- PotatoCore NuclearCraft: local emergency heat watcher.
-- Runs beside the reactor controller and does not depend on the modem link.

local REACTOR_TYPE = "nc_fission_reactor"
local WARNING_PERCENT = 0.60
local SHUTDOWN_PERCENT = 0.70
local DEFAULT_MAX_HEAT = 4800000
local CONTROL_SIDE = "left"
local CHECK_SECONDS = 0.1
local LOG_FILE = "/nuclearcraft_safety.log"
local MAX_LOG_BYTES = 16 * 1024
local READ_ERROR_LOG_INTERVAL_SECONDS = 30

local lastReadErrorLog = -READ_ERROR_LOG_INTERVAL_SECONDS

local function log(message)
    if fs.exists(LOG_FILE) and fs.getSize(LOG_FILE) >= MAX_LOG_BYTES then
        fs.delete(LOG_FILE)
    end

    local file = fs.open(LOG_FILE, "a")
    if file then
        file.writeLine(os.date("%Y-%m-%d %H:%M:%S") .. "  " .. message)
        file.close()
    end
end

local reactor = peripheral.find(REACTOR_TYPE)
if not reactor then
    error("Reactor peripheral not found. Safety watcher must run beside the reactor controller.")
end

local API_CONTROL = type(reactor.enableReactor) == "function" and type(reactor.disableReactor) == "function"
local warned = false
local shutdownRequested = false
log("Safety watcher online. Limits are dynamic percentages of getMaxHeatCapacity().")
log(API_CONTROL and "Using paired NuclearCraft enable/disable API control."
    or ("Control output " .. CONTROL_SIDE .. " must be wired to a Reactor Port configured as Switch."))

while true do
    local ok, heat = pcall(reactor.getHeatStored)
    local maxOk, maxHeat = pcall(reactor.getMaxHeatCapacity)
    if ok and type(heat) == "number" then
        if not maxOk or type(maxHeat) ~= "number" or maxHeat <= 0 then
            maxHeat = DEFAULT_MAX_HEAT
        end
        local warningHeat = maxHeat * WARNING_PERCENT
        local shutdownHeat = maxHeat * SHUTDOWN_PERCENT
        if heat >= warningHeat and not warned then
            warned = true
            log("HIGH HEAT WARNING: " .. heat .. " / " .. shutdownHeat)
        elseif heat < warningHeat then
            warned = false
            if shutdownRequested then
                shutdownRequested = false
                log("Heat below warning threshold. Safety watcher re-armed.")
            end
        end

        if heat >= shutdownHeat and not shutdownRequested then
            shutdownRequested = true
            if API_CONTROL then
                local disabled, result = pcall(reactor.disableReactor)
                if not disabled then
                    log("EMERGENCY API SHUTDOWN FAILED at heat " .. heat .. ": " .. tostring(result))
                    printError("NUCLEARCRAFT API SHUTDOWN FAILED: " .. tostring(result))
                else
                    log("EMERGENCY API SHUTDOWN REQUESTED at heat " .. heat)
                    printError("NUCLEARCRAFT EMERGENCY SHUTDOWN! Heat: " .. heat)
                end
            else
                redstone.setOutput(CONTROL_SIDE, false)
                log("EMERGENCY SHUTDOWN SIGNAL SENT at heat " .. heat .. ". Verify the Switch-mode port removes reactor activation and heat generation falls.")
                printError("NUCLEARCRAFT EMERGENCY STOP SIGNAL! Heat: " .. heat)
            end
        end
    else
        local now = os.clock()
        if now - lastReadErrorLog >= READ_ERROR_LOG_INTERVAL_SECONDS then
            lastReadErrorLog = now
            log("Could not read reactor heat: " .. tostring(heat))
        end
    end
    sleep(CHECK_SECONDS)
end
