-- PotatoCore NuclearCraft: reactor telemetry broadcaster.
-- Run on the computer attached to the NuclearCraft reactor controller.
-- The Ender Modem is auto-detected, regardless of which side it is attached to.

local REACTOR_TYPE = "nc_fission_reactor"
local CHANNEL = 48112
local WARNING_HEAT = 288000
local SHUTDOWN_HEAT = 336000
local MAX_HEAT = 480000
local UPDATE_SECONDS = 0.5

local reactor = peripheral.find(REACTOR_TYPE)
if not reactor then
    error("Reactor peripheral not found. Place this computer against the reactor controller.")
end

local modem = peripheral.find("modem")
if not modem then
    error("No modem found. Attach an Ender Modem to this computer.")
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

local function buildPacket()
    local heat = numeric(read("getHeatStored")) or 0
    local heatGeneration = numeric(read("getHeat")) or 0
    local cooling = numeric(read("getCooling")) or 0
    local steamMode = read("isSteamMode")
    return {
        protocol = "potatocore_nuclearcraft_v1",
        heat = heat,
        maxHeat = MAX_HEAT,
        heatGeneration = heatGeneration,
        cooling = cooling,
        netHeat = heatGeneration + cooling,
        energyStored = numeric(read("getEnergyStored")),
        energyPerTick = numeric(read("getEnergyPerTick")),
        depletion = numeric(read("getDepletionProgress")),
        fuel = getFuelStatus(),
        steamMode = steamMode,
        steamRate = numeric(read("getSteamRate")),
        warningHeat = WARNING_HEAT,
        shutdownHeat = SHUTDOWN_HEAT,
        updatedAt = os.clock()
    }
end

modem.transmit(CHANNEL, CHANNEL, {
    protocol = "potatocore_nuclearcraft_v1",
    status = "ONLINE",
    maxHeat = MAX_HEAT,
    warningHeat = WARNING_HEAT,
    shutdownHeat = SHUTDOWN_HEAT
})

print("PotatoCore NuclearCraft broadcaster online.")
print("Modem: auto-detected | Channel: " .. CHANNEL)

while true do
    local packet = buildPacket()
    local ok, err = pcall(modem.transmit, CHANNEL, CHANNEL, packet)
    if not ok then
        printError("Modem transmit failed: " .. tostring(err))
    end
    sleep(UPDATE_SECONDS)
end
