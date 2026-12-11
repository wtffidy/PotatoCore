-- PotatoCore NuclearCraft: remote Ender Modem monitor and touchscreen controls.
-- Attach a Monitor and Ender Modem to this computer.

local DATA_CHANNEL = 48112
local COMMAND_CHANNEL = 48113
local MAX_STALE_SECONDS = 4
local PROTOCOL = "potatocore_nuclearcraft_v1"
local CONTROL_PROTOCOL = "potatocore_nuclearcraft_control_v1"

local modem = peripheral.find("modem", function(_, candidate)
    return candidate.isWireless()
end)
if not modem then error("No wireless modem found. Attach an Ender Modem to this computer.") end

local monitor = peripheral.find("monitor")
if not monitor then error("No monitor found. Attach a Monitor to this computer.") end

local monitorName = peripheral.getName(monitor)
modem.open(DATA_CHANNEL)
monitor.setTextScale(0.5)

local state = nil
local lastReceived = 0

local function commas(value)
    if type(value) ~= "number" then return "N/A" end
    local s = tostring(math.floor(math.abs(value)))
    local sign = value < 0 and "-" or ""
    return sign .. s:reverse():gsub("(%d%d%d)", "%1,"):reverse():gsub("^,", "")
end

local function formatDuration(seconds)
    if type(seconds) ~= "number" or seconds < 0 then return "N/A" end
    seconds = math.floor(seconds)
    local minutes = math.floor(seconds / 60)
    local remaining = seconds % 60
    if minutes > 0 then return minutes .. "m " .. remaining .. "s" end
    return remaining .. "s"
end

local function line(y, label, value, valueColor)
    local width, height = monitor.getSize()
    if y > height - 3 then return end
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
    if y > height - 3 then return end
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

local function getButtons()
    local width, height = monitor.getSize()
    local y = height - 2
    local startLabel = " START REACTOR "
    local stopLabel = " STOP REACTOR "
    local startX = 2
    local stopX = math.max(startX + #startLabel + 3, width - #stopLabel - 1)
    return {
        y = y,
        startX = startX,
        startEnd = startX + #startLabel - 1,
        startLabel = startLabel,
        stopX = stopX,
        stopEnd = stopX + #stopLabel - 1,
        stopLabel = stopLabel
    }
end

local function drawButtons()
    local buttons = getButtons()
    local width, height = monitor.getSize()
    if buttons.y < 1 or buttons.y > height - 1 or buttons.stopEnd > width then return end

    monitor.setCursorPos(buttons.startX, buttons.y)
    monitor.setBackgroundColor(colors.lime)
    monitor.setTextColor(colors.black)
    monitor.write(buttons.startLabel)

    monitor.setCursorPos(buttons.stopX, buttons.y)
    monitor.setBackgroundColor(colors.red)
    monitor.setTextColor(colors.white)
    monitor.write(buttons.stopLabel)
    monitor.setBackgroundColor(colors.black)
end

local function sendCommand(command)
    modem.transmit(COMMAND_CHANNEL, 0, {
        protocol = CONTROL_PROTOCOL,
        command = command
    })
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
        line(7, "DATA CHANNEL", DATA_CHANNEL, colors.cyan)
        line(9, "WAITING FOR REACTOR COMPUTER", "", colors.gray)
        drawButtons()
        monitor.setCursorPos(2, height)
        monitor.setTextColor(colors.gray)
        monitor.write("START is heat-locked by the reactor computer.")
        return
    end

    local heat = type(state.heat) == "number" and state.heat or 0
    local maxHeat = type(state.maxHeat) == "number" and state.maxHeat or 480000
    local warningHeat = type(state.warningHeat) == "number" and state.warningHeat or maxHeat * 0.60
    local shutdownHeat = type(state.shutdownHeat) == "number" and state.shutdownHeat or maxHeat * 0.70
    local heatRate = type(state.heatRatePerSecond) == "number" and state.heatRatePerSecond or nil
    local controlOn = state.controlOutput == true

    local status, statusColor
    if heat >= shutdownHeat then
        status, statusColor = "SHUTDOWN THRESHOLD", colors.red
    elseif heat >= warningHeat then
        status, statusColor = "HIGH HEAT", colors.orange
    elseif state.heatMultiplier ~= nil and state.heatMultiplier <= 0 then
        status, statusColor = "ZERO HEAT MULTIPLIER", colors.red
    elseif heatRate and heatRate > 1 then
        status, statusColor = "HEATING", colors.yellow
    elseif heatRate and heatRate < -1 then
        status, statusColor = "COOLING", colors.lime
    elseif heatRate then
        status, statusColor = "STABLE / IDLE", colors.lightGray
    else
        status, statusColor = "MEASURING TREND", colors.gray
    end

    line(5, "LINK STATUS", "CONNECTED", colors.lime)
    line(6, "REACTOR STATUS", status, statusColor)
    line(7, "STORED HEAT", commas(heat) .. " / " .. commas(maxHeat), statusColor)
    bar(8, heat, maxHeat)
    local multiplierText = state.heatMultiplier == nil and "N/A" or string.format("%.2f x", state.heatMultiplier)
    line(9, "HEAT MULTIPLIER", multiplierText, state.heatMultiplier ~= nil and state.heatMultiplier <= 0 and colors.red or colors.lime)
    line(10, "HEAT GENERATION", commas(state.heatGeneration) .. " /t", colors.yellow)
    line(11, "COOLING", commas(state.cooling) .. " /t", colors.cyan)
    line(12, "NET HEAT CHANGE", commas(state.netHeatPerTick) .. " /t", type(state.netHeatPerTick) == "number" and (state.netHeatPerTick > 0 and colors.orange or colors.lime) or colors.gray)
    line(13, "OBSERVED HEAT RATE", heatRate and (commas(heatRate) .. " /s") or "MEASURING", heatRate and (heatRate > 0 and colors.orange or colors.lime) or colors.gray)
    local cooldownText
    if heat <= warningHeat then
        cooldownText = "READY TO START"
    elseif state.cooldownSeconds then
        cooldownText = formatDuration(state.cooldownSeconds)
    elseif heatRate and heatRate >= -1 then
        cooldownText = "NOT COOLING"
    else
        cooldownText = "CALCULATING"
    end
    line(14, "TIME TO START SAFE", cooldownText, heat <= warningHeat and colors.lime or colors.yellow)
    line(15, "ENERGY STORED", commas(state.energyStored) .. " RF", colors.yellow)
    line(16, "ENERGY OUTPUT", commas(state.energyPerTick) .. " RF/t", colors.yellow)
    line(17, "FUEL", state.fuel or "UNKNOWN", state.fuel == "LOADED" and colors.lime or colors.orange)
    line(18, "DEPLETION", state.depletion and (tostring(state.depletion) .. "%") or "N/A", colors.white)
    line(19, "MODE", state.steamMode == nil and "N/A" or (state.steamMode and "STEAM" or "POWER"), colors.cyan)
    line(20, "CONTROL OUTPUT", controlOn and "ON" or "OFF", controlOn and colors.lime or colors.red)
    line(21, "CONTROL STATE", state.controlStatus or "UNKNOWN", colors.yellow)

    drawButtons()
    monitor.setCursorPos(2, height)
    monitor.setBackgroundColor(colors.black)
    monitor.setTextColor(colors.gray)
    monitor.write("WARN " .. commas(warningHeat) .. " | TRIP " .. commas(shutdownHeat))
end

local function handleTouch(side, x, y)
    if side ~= monitorName then return end
    local buttons = getButtons()
    if y ~= buttons.y then return end

    if x >= buttons.startX and x <= buttons.startEnd then
        sendCommand("on")
    elseif x >= buttons.stopX and x <= buttons.stopEnd then
        sendCommand("off")
    end
end

local timer = os.startTimer(0.25)
while true do
    local event, side, x, y, message = os.pullEvent()
    if event == "modem_message" then
        local modemSide, channel, replyChannel, packet = side, x, y, message
        if channel == DATA_CHANNEL and type(packet) == "table" and packet.protocol == PROTOCOL then
            if type(packet.heat) == "number" then
                state = packet
                lastReceived = os.clock()
                draw()
            end
        end
    elseif event == "monitor_touch" then
        handleTouch(side, x, y)
    elseif event == "timer" and side == timer then
        draw()
        timer = os.startTimer(0.25)
    end
end
