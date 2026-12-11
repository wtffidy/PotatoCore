-- PotatoCore NuclearCraft: independent heat watcher.
-- This requests a reactor shutdown at the configured threshold.
-- NuclearCraft may ramp reactivity down before the reactor fully stops.
-- This script never automatically re-enables the reactor.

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

local function findReactor()
    while true do
        local reactor = peripheral.find(REACTOR_TYPE)
        if reactor then return reactor end
        log("Waiting for " .. REACTOR_TYPE .. " peripheral.")
        sleep(2)
    end
end

local reactor = findReactor()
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
                log("EMERGENCY SHUTDOWN REQUESTED at heat " .. heat .. ". Verify reactor reactivity reaches zero.")
            else
                log("SHUTDOWN REQUEST FAILED at heat " .. heat .. ": " .. tostring(result))
            end
        end
    else
        log("Could not read reactor heat: " .. tostring(heat))
    end
    sleep(CHECK_SECONDS)
end
