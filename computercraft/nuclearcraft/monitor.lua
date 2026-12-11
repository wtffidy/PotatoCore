-- PotatoCore NuclearCraft: remote Ender Modem monitor receiver.
-- Run on the computer with the monitor and its own Ender Modem.
-- The modem is auto-detected, regardless of which side it is attached to.

local CHANNEL = 48112
local MAX_STALE_SECONDS = 4

local modem = peripheral.find("modem", function(_, candidate)
    return candidate.isWireless()
end)
if not modem then error("No wireless modem found. Attach an Ender Modem to this computer.") end

local monitor = peripheral.find("monitor")
if not monitor then error("No monitor found. Attach a monitor to this computer.") end

modem.open(CHANNEL)
monitor.setTextScale(0.5)

local state = nil
local lastReceived = 0

local function commas(value)
    if type(value) ~= "number" then return "N/A" end
    local s = tostring(math.floor(value))
    local sign = ""
    if s:sub(1, 1) == "-" then sign, s = "-", s:sub(2) end
    return sign .. s:reverse():gsub("(%d%d%d)", "%1,"):reverse():gsub("^,", "")
end

local function line(y, label, value, valueColor)
    local width, height = monitor.getSize()
    if y > height then return end
    local valueText = tostring(value or "N/A")
    monitor.setCursorPos(2, y)
    monitor.setTextColor(colors.lightGray)
    monitor.write(label)
    monitor.setCursorPos(math.max(2, width - #valueText - 1), y)
    monitor.setTextColor(valueColor or colors.white)
    monitor.write(valueText)
end

local function bar(y, heat, maxHeat)
    local width, height = monitor.getSize()
    if y > height then return end
    local barWidth = math.max(1, width - 4)
    local ratio = math.max(0, math.min(1, heat / maxHeat))
    local filled = math.floor(barWidth * ratio)
    monitor.setCursorPos(2, y)
    monitor.setTextColor(colors.gray)
    monitor.write("[")
    monitor.setTextColor(ratio >= 0.7 and colors.red or ratio >= 0.6 and colors.orange or colors.lime)
    if filled > 0 then monitor.write(string.rep("#", filled)) end
    monitor.setTextColor(colors.gray)
    if barWidth > filled then monitor.write(string.rep("-", barWidth - filled)) end
    monitor.write("]")
end

local function draw()
    local width, height = monitor.getSize()
    monitor.setBackgroundColor(colors.black)
    monitor.clear()
    monitor.setCursorPos(2, 1)
    monitor.setTextColor(colors.cyan)
    monitor.write("POTATOCORE / NUCLEARCRAFT")
    monitor.setCursorPos(2, 2)
    monitor.setTextColor(colors.gray)
    monitor.write("ENDER MODEM REACTOR LINK")
    monitor.setCursorPos(2, 3)
    monitor.write(string.rep("-", math.max(1, width - 3)))

    if not state or os.clock() - lastReceived > MAX_STALE_SECONDS then
        line(5, "LINK STATUS", "NO SIGNAL", colors.red)
        line(7, "CHANNEL", CHANNEL, colors.cyan)
        line(9, "WAITING FOR REACTOR COMPUTER", "", colors.gray)
        monitor.setCursorPos(2, height)
        monitor.setTextColor(colors.gray)
        monitor.write("Check both Ender Modems and reactor computer.")
        return
    end

    local heat = type(state.heat) == "number" and state.heat or 0
    local maxHeat = type(state.maxHeat) == "number" and state.maxHeat or 480000
    local warningHeat = type(state.warningHeat) == "number" and state.warningHeat or 288000
    local shutdownHeat = type(state.shutdownHeat) == "number" and state.shutdownHeat or 336000
    local netHeat = type(state.netHeat) == "number" and state.netHeat or 0

    local status, statusColor
    if heat >= shutdownHeat then
        status, statusColor = "SHUTDOWN THRESHOLD", colors.red
    elseif heat >= warningHeat then
        status, statusColor = "HIGH HEAT", colors.orange
    elseif netHeat > 0 then
        status, statusColor = "HEATING", colors.yellow
    elseif netHeat < 0 then
        status, statusColor = "COOLING", colors.lime
    else
        status, statusColor = "STABLE / IDLE", colors.lightGray
    end

    line(5, "LINK STATUS", "CONNECTED", colors.lime)
    line(6, "REACTOR STATUS", status, statusColor)
    line(7, "STORED HEAT", commas(heat) .. " / " .. commas(maxHeat), statusColor)
    bar(8, heat, maxHeat)
    line(10, "HEAT GENERATION", commas(state.heatGeneration) .. " /t", colors.yellow)
    line(11, "COOLING", commas(state.cooling) .. " /t", colors.cyan)
    line(12, "NET HEAT CHANGE", commas(netHeat) .. " /t", netHeat > 0 and colors.orange or colors.lime)
    line(14, "ENERGY STORED", commas(state.energyStored) .. " RF", colors.yellow)
    line(15, "ENERGY OUTPUT", commas(state.energyPerTick) .. " RF/t", colors.yellow)
    line(16, "FUEL", state.fuel or "UNKNOWN", state.fuel == "LOADED" and colors.lime or colors.orange)
    line(17, "DEPLETION", state.depletion and (tostring(state.depletion) .. "%") or "N/A", colors.white)
    line(18, "MODE", state.steamMode == nil and "N/A" or (state.steamMode and "STEAM" or "POWER"), colors.cyan)
    if state.steamMode then line(19, "STEAM RATE", commas(state.steamRate) .. " /t", colors.cyan) end

    monitor.setCursorPos(2, height)
    monitor.setTextColor(colors.gray)
    monitor.write("WARN " .. commas(warningHeat) .. " | TRIP " .. commas(shutdownHeat))
end

local timer = os.startTimer(0.25)
while true do
    local event, side, channel, replyChannel, message = os.pullEvent()
    if event == "modem_message" and channel == CHANNEL and type(message) == "table" and message.protocol == "potatocore_nuclearcraft_v1" then
        if type(message.heat) == "number" or message.status == "ONLINE" then
            state = message
            lastReceived = os.clock()
        end
    elseif event == "timer" and side == timer then
        draw()
        timer = os.startTimer(0.25)
    end
end
