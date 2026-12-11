-- PotatoCore NuclearCraft: local emergency heat watcher.
-- This runs on the computer physically attached to the reactor controller.
-- It does not need a modem and never automatically re-enables the reactor.

local REACTOR_TYPE = "nc_fission_reactor"
local WARNING_HEAT = 288000
local SHUTDOWN_HEAT = 336000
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

log("Safety watcher online. Warning=" .. WARNING_HEAT .. ", shutdown=" .. SHUTDOWN_HEAT .. ".")

while true do
    local ok, heat = pcall(reactor.getHeatStored)
    if ok and type(heat) == "number" then
        if heat >= WARNING_HEAT and not warned then
            warned = true
            log("HIGH HEAT WARNING: " .. heat .. " / " .. SHUTDOWN_HEAT)
        elseif heat < WARNING_HEAT then
            warned = false
        end

        if heat >= SHUTDOWN_HEAT and not shutdownRequested then
            shutdownRequested = true
            local disabled, result = pcall(reactor.disableReactor)
            if disabled then
                log("EMERGENCY SHUTDOWN REQUESTED at heat " .. heat .. ". Confirm the reactor actually stops.")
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
