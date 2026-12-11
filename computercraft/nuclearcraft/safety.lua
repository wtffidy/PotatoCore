-- PotatoCore NuclearCraft: local emergency heat watcher.
-- Runs beside the reactor controller and does not depend on the modem link.
-- The computer's BACK redstone output faces the reactor controller.

local REACTOR_TYPE = "nc_fission_reactor"
local WARNING_PERCENT = 0.60
local SHUTDOWN_PERCENT = 0.70
local DEFAULT_MAX_HEAT = 480000
local CONTROL_SIDE = "back"
local CHECK_SECONDS = 0.1
local LOG_FILE = "/nuclearcraft_safety.log"

local function log(message)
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

local warned = false
local shutdownRequested = false
log("Safety watcher online. Limits are dynamic percentages of getMaxHeatCapacity().")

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
            redstone.setOutput(CONTROL_SIDE, false)
            local disabled, result = pcall(reactor.disableReactor)
            if disabled then
                log("EMERGENCY SHUTDOWN REQUESTED at heat " .. heat .. ". Redstone output disabled; verify reactor reactivity reaches zero.")
                printError("NUCLEARCRAFT SHUTDOWN REQUESTED! Heat: " .. heat)
            else
                log("SHUTDOWN REQUEST FAILED at heat " .. heat .. ": " .. tostring(result))
                printError("NUCLEARCRAFT SHUTDOWN FAILED: " .. tostring(result))
            end
        end
    else
        log("Could not read reactor heat: " .. tostring(heat))
    end
    sleep(CHECK_SECONDS)
end
