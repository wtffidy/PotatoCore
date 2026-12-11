-- PotatoCore NuclearCraft: Neoteric fission reactor monitor.
-- Attach a ComputerCraft monitor to this computer (directly or over a wired modem).

local REACTOR_TYPE = "nc_fission_reactor"
local WARNING_HEAT = 288000
local SHUTDOWN_HEAT = 336000
local MAX_HEAT = 480000
local REFRESH_SECONDS = 0.5

local reactor = peripheral.find(REACTOR_TYPE)
if not reactor then
    error("No " .. REACTOR_TYPE .. " peripheral found. Check the reactor modem/peripheral.")
end

local monitor = peripheral.find("monitor")
if not monitor then
    error("No monitor found. Attach a monitor to this computer or its wired network.")
end

monitor.setTextScale(0.5)

local function read(method)
    local fn = reactor[method]
    if type(fn) ~= "function" then return nil end
    local ok, value = pcall(fn)
    if ok then return value end
    return nil
end

local function number(value)
    if type(value) == "number" then return value end
    return nil
end

local function commas(value)
    if type(value) ~= "number" then return "N/A" end
    local s = tostring(math.floor(value))
    local sign = ""
    if s:sub(1, 1) == "-" then sign, s = "-", s:sub(2) end
    local result = s:reverse():gsub("(%d%d%d)", "%1,"):reverse():gsub("^,", "")
    return sign .. result
end

local function writeLine(y, label, value, labelColor, valueColor)
    local width, height = monitor.getSize()
    if y > height then return end
    monitor.setCursorPos(2, y)
    monitor.setTextColor(labelColor or colors.lightGray)
    monitor.write(label)
    local valueText = tostring(value)
    local x = math.max(2, width - #valueText - 1)
    monitor.setCursorPos(x, y)
    monitor.setTextColor(valueColor or colors.white)
    monitor.write(valueText)
end

local function drawBar(y, heat)
    local width, height = monitor.getSize()
    if y > height then return end
    local barWidth = math.max(1, width - 4)
    local ratio = math.max(0, math.min(1, heat / MAX_HEAT))
    local filled = math.floor(barWidth * ratio)
    monitor.setCursorPos(2, y)
    monitor.setTextColor(colors.gray)
    monitor.write("[")
    monitor.setTextColor(heat >= SHUTDOWN_HEAT and colors.red or heat >= WARNING_HEAT and colors.orange or colors.lime)
    if filled > 0 then monitor.write(string.rep("#", filled)) end
    monitor.setTextColor(colors.gray)
    if barWidth - filled > 0 then monitor.write(string.rep("-", barWidth - filled)) end
    monitor.write("]")
end

local function draw()
    local heat = number(read("getHeatStored")) or 0
    local heatPerTick = number(read("getHeat")) or 0
    local cooling = number(read("getCooling")) or 0
    local net = heatPerTick + cooling
    local energy = number(read("getEnergyStored"))
    local energyPerTick = number(read("getEnergyPerTick"))
    local depletion = number(read("getDepletionProgress"))
    local steam = number(read("getSteamRate"))
    local fuel = read("getFuelInSlot")
    local fuelLoaded = fuel ~= nil and (type(fuel) ~= "table" or #fuel > 0)
    local steamMode = read("isSteamMode")
    local enabled = read("isReactorOn")
    local width, height = monitor.getSize()

    monitor.setBackgroundColor(colors.black)
    monitor.clear()
    monitor.setCursorPos(2, 1)
    monitor.setTextColor(colors.cyan)
    monitor.write("POTATOCORE  /  NUCLEARCRAFT")
    monitor.setCursorPos(2, 2)
    monitor.setTextColor(colors.gray)
    monitor.write("NEOTERIC FISSION REACTOR")
    monitor.setCursorPos(2, 3)
    monitor.setTextColor(colors.gray)
    monitor.write(string.rep("-", math.max(1, width - 3)))

    local status, statusColor
    if heat >= SHUTDOWN_HEAT then
        status, statusColor = "SHUTDOWN THRESHOLD", colors.red
    elseif heat >= WARNING_HEAT then
        status, statusColor = "HIGH HEAT", colors.orange
    elseif net > 0 then
        status, statusColor = "HEATING", colors.yellow
    elseif net < 0 then
        status, statusColor = "COOLING", colors.lime
    else
        status, statusColor = "STABLE / IDLE", colors.lightGray
    end

    writeLine(5, "STATUS", status, colors.lightGray, statusColor)
    writeLine(6, "HEAT", commas(heat) .. " / " .. commas(MAX_HEAT), colors.lightGray, statusColor)
    drawBar(7, heat)
    writeLine(9, "HEAT GENERATION", commas(heatPerTick) .. " /t", colors.lightGray, colors.yellow)
    writeLine(10, "COOLING", commas(cooling) .. " /t", colors.lightGray, colors.cyan)
    writeLine(11, "NET HEAT CHANGE", commas(net) .. " /t", colors.lightGray, net > 0 and colors.orange or colors.lime)
    writeLine(13, "ENERGY STORED", commas(energy) .. " RF", colors.lightGray, colors.yellow)
    writeLine(14, "ENERGY OUTPUT", commas(energyPerTick) .. " RF/t", colors.lightGray, colors.yellow)
    writeLine(15, "FUEL", fuelLoaded and "LOADED" or "EMPTY / UNKNOWN", colors.lightGray, fuelLoaded and colors.lime or colors.orange)
    writeLine(16, "DEPLETION", depletion and (tostring(depletion) .. "%") or "N/A", colors.lightGray, colors.white)
    writeLine(17, "MODE", steamMode == nil and "N/A" or (steamMode and "STEAM" or "POWER"), colors.lightGray, colors.cyan)
    if steam ~= nil and steamMode then writeLine(18, "STEAM RATE", commas(steam) .. " /t", colors.lightGray, colors.cyan) end

    monitor.setCursorPos(2, height)
    monitor.setTextColor(colors.gray)
    monitor.write("WARN " .. commas(WARNING_HEAT) .. "  |  TRIP " .. commas(SHUTDOWN_HEAT))
end

while true do
    local ok, err = pcall(draw)
    if not ok then
        monitor.setBackgroundColor(colors.black)
        monitor.clear()
        monitor.setCursorPos(2, 2)
        monitor.setTextColor(colors.red)
        monitor.write("MONITOR ERROR")
        monitor.setCursorPos(2, 4)
        monitor.setTextColor(colors.white)
        monitor.write(tostring(err):sub(1, math.max(1, monitor.getSize() - 2)))
    end
    sleep(REFRESH_SECONDS)
end
