-- PotatoCore NuclearCraft: responsive Ender Modem monitor and touchscreen controls.
-- Page 1: live reactor operation. Page 2: structure, control and radiation diagnostics.

local DATA_CHANNEL = 48112
local COMMAND_CHANNEL = 48113
local MAX_STALE_SECONDS = 4
local PROTOCOL = "potatocore_nuclearcraft_v2"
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
local page = 1

local function commas(value)
    if type(value) ~= "number" then return "N/A" end
    local s = tostring(math.floor(math.abs(value)))
    local sign = value < 0 and "-" or ""
    return sign .. s:reverse():gsub("(%d%d%d)", "%1,"):reverse():gsub("^,", "")
end

local function number(value, suffix)
    if type(value) ~= "number" then return "N/A" end
    return commas(value) .. (suffix or "")
end

local function truncate(value, maxLength)
    value = tostring(value or "")
    if maxLength <= 0 then return "" end
    if #value <= maxLength then return value end
    if maxLength <= 3 then return string.sub(value, 1, maxLength) end
    return string.sub(value, 1, maxLength - 3) .. "..."
end

local function formatDuration(seconds)
    if type(seconds) ~= "number" or seconds < 0 then return "N/A" end
    seconds = math.floor(seconds)
    local hours = math.floor(seconds / 3600)
    local minutes = math.floor((seconds % 3600) / 60)
    local remaining = seconds % 60
    if hours > 0 then return hours .. "h " .. minutes .. "m" end
    if minutes > 0 then return minutes .. "m " .. remaining .. "s" end
    return remaining .. "s"
end

local function clearLine(y)
    local width = monitor.getSize()
    if y < 1 then return end
    monitor.setCursorPos(1, y)
    monitor.setBackgroundColor(colors.black)
    monitor.setTextColor(colors.white)
    monitor.write(string.rep(" ", width))
end

local function writeLine(y, value, color)
    local width, height = monitor.getSize()
    if y < 1 or y > height then return end
    clearLine(y)
    monitor.setCursorPos(2, y)
    monitor.setTextColor(color or colors.white)
    monitor.write(truncate(value, math.max(0, width - 2)))
end

local function row(y, label, value, valueColor)
    local width, height = monitor.getSize()
    if y < 1 or y > height - 3 then return end

    local labelText = tostring(label or "")
    local valueText = tostring(value or "N/A")
    clearLine(y)

    if width < 34 then
        writeLine(y, labelText .. ": " .. valueText, valueColor or colors.white)
        return
    end

    local labelWidth = math.min(24, math.floor(width * 0.44))
    local valueWidth = math.max(1, width - labelWidth - 5)
    monitor.setCursorPos(2, y)
    monitor.setTextColor(colors.lightGray)
    monitor.write(truncate(labelText, labelWidth))
    monitor.setCursorPos(labelWidth + 4, y)
    monitor.setTextColor(valueColor or colors.white)
    monitor.write(truncate(valueText, valueWidth))
end

local function bar(y, heat, maxHeat, warningHeat, shutdownHeat)
    local width, height = monitor.getSize()
    if y < 1 or y > height - 3 then return end

    local barWidth = math.max(1, width - 4)
    local ratio = maxHeat > 0 and math.max(0, math.min(1, heat / maxHeat)) or 0
    local warningRatio = maxHeat > 0 and warningHeat / maxHeat or 0.6
    local shutdownRatio = maxHeat > 0 and shutdownHeat / maxHeat or 0.7
    local filled = math.floor(barWidth * ratio)
    clearLine(y)
    monitor.setCursorPos(2, y)
    monitor.setTextColor(colors.gray)
    monitor.write("[")
    monitor.setTextColor(ratio >= shutdownRatio and colors.red or ratio >= warningRatio and colors.orange or colors.lime)
    if filled > 0 then monitor.write(string.rep("#", filled)) end
    monitor.setTextColor(colors.gray)
    if barWidth > filled then monitor.write(string.rep("-", barWidth - filled)) end
    monitor.write("]")
end

local function getButtons()
    local width, height = monitor.getSize()
    local startLabel = width < 24 and "START" or "[ START REACTOR ]"
    local stopLabel = width < 24 and "STOP" or "[ STOP REACTOR ]"
    local startX = 2
    local stopX = math.max(startX + #startLabel + 2, width - #stopLabel - 1)
    return {
        y = height,
        startX = startX,
        startEnd = math.min(width, startX + #startLabel - 1),
        startLabel = startLabel,
        stopX = stopX,
        stopEnd = math.min(width, stopX + #stopLabel - 1),
        stopLabel = stopLabel
    }
end

local function drawButtons()
    local buttons = getButtons()
    local width, height = monitor.getSize()
    clearLine(buttons.y)

    if buttons.stopX <= buttons.startEnd then
        monitor.setCursorPos(2, buttons.y)
        monitor.setBackgroundColor(colors.lime)
        monitor.setTextColor(colors.black)
        monitor.write("START")
        monitor.setCursorPos(math.max(1, math.floor(width / 2) + 1), buttons.y)
        monitor.setBackgroundColor(colors.red)
        monitor.setTextColor(colors.white)
        monitor.write("STOP")
    else
        monitor.setCursorPos(buttons.startX, buttons.y)
        monitor.setBackgroundColor(colors.lime)
        monitor.setTextColor(colors.black)
        monitor.write(truncate(buttons.startLabel, buttons.startEnd - buttons.startX + 1))
        monitor.setCursorPos(buttons.stopX, buttons.y)
        monitor.setBackgroundColor(colors.red)
        monitor.setTextColor(colors.white)
        monitor.write(truncate(buttons.stopLabel, width - buttons.stopX + 1))
    end
    monitor.setBackgroundColor(colors.black)
end

local function drawPageSelector()
    local width, height = monitor.getSize()
    if height < 3 then return end
    local label = page == 1 and "< OVERVIEW >     TAP FOR CORE / RADIATION" or "< CORE / RADIATION >     TAP FOR OVERVIEW"
    writeLine(height - 1, label, colors.cyan)
end

local function sendCommand(command)
    modem.transmit(COMMAND_CHANNEL, 0, {
        protocol = CONTROL_PROTOCOL,
        command = command
    })
end

local function getStatus()
    if not state or os.clock() - lastReceived > MAX_STALE_SECONDS then
        return "NO SIGNAL", colors.red
    end
    local heat = type(state.heat) == "number" and state.heat or 0
    local warningHeat = type(state.warningHeat) == "number" and state.warningHeat or (state.maxHeat or 4800000) * 0.60
    local shutdownHeat = type(state.shutdownHeat) == "number" and state.shutdownHeat or (state.maxHeat or 4800000) * 0.70

    if heat >= shutdownHeat then return "SAFETY TRIP", colors.red end
    if state.formed == false then return "NOT FORMED", colors.red end
    if heat >= warningHeat then return "HIGH HEAT", colors.orange end
    if state.controlStatus == "GENERATING POWER" then return "GENERATING POWER", colors.lime end
    if state.controlStatus == "GENERATING STEAM" then return "GENERATING STEAM", colors.lime end
    if state.controlStatus == "HEATING / REACTING" then return "HEATING / REACTING", colors.yellow end
    if state.controlStatus == "COASTING / DECAYING" then return "COASTING / DECAYING", colors.yellow end
    if state.controlStatus == "ENABLED / WAITING" or state.controlStatus == "STARTED / SPIN-UP" then return state.controlStatus, colors.cyan end
    if state.heatMultiplier ~= nil and state.heatMultiplier <= 0 and state.controlOutput then return "ZERO HEAT MULTIPLIER", colors.orange end
    return state.controlStatus or "UNKNOWN", colors.lightGray
end

local function drawOverview(width, height)
    local heat = type(state.heat) == "number" and state.heat or 0
    local maxHeat = type(state.maxHeat) == "number" and state.maxHeat > 0 and state.maxHeat or 4800000
    local warningHeat = type(state.warningHeat) == "number" and state.warningHeat or maxHeat * 0.60
    local shutdownHeat = type(state.shutdownHeat) == "number" and state.shutdownHeat or maxHeat * 0.70
    local heatRate = type(state.heatRatePerSecond) == "number" and state.heatRatePerSecond or nil
    local status, statusColor = getStatus()

    row(5, "LINK STATUS", "CONNECTED", colors.lime)
    row(6, "REACTOR STATUS", status, statusColor)
    row(7, "STORED HEAT", commas(heat) .. " / " .. commas(maxHeat), statusColor)
    bar(8, heat, maxHeat, warningHeat, shutdownHeat)
    row(9, "HEAT GENERATION", number(state.heatGeneration, " /t"), colors.yellow)
    row(10, "COOLING", number(state.cooling, " /t"), colors.cyan)
    local netColor = type(state.netHeatPerTick) == "number" and (state.netHeatPerTick > 0 and colors.orange or colors.lime) or colors.gray
    row(11, "NET HEAT CHANGE", number(state.netHeatPerTick, " /t"), netColor)
    row(12, "OBSERVED HEAT RATE", heatRate and (commas(heatRate) .. " /s") or "MEASURING", heatRate and (heatRate > 0 and colors.orange or colors.lime) or colors.gray)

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
    row(13, "TIME TO SAFE START", cooldownText, heat <= warningHeat and colors.lime or colors.yellow)
    row(14, "HEAT MULTIPLIER", state.heatMultiplier == nil and "N/A" or string.format("%.2f x", state.heatMultiplier), state.heatMultiplier ~= nil and state.heatMultiplier <= 0 and colors.orange or colors.lime)
    row(15, "ENERGY STORED", number(state.energyStored, " RF"), colors.yellow)
    row(16, "ENERGY OUTPUT", number(state.energyPerTick, " RF/t"), colors.yellow)
    row(17, "STEAM OUTPUT", number(state.steamRate, " /t"), colors.cyan)
    row(18, "FUEL", state.fuel or "UNKNOWN", state.fuel == "LOADED" and colors.lime or colors.orange)
    row(19, "FUEL DEPLETION", state.depletion ~= nil and (tostring(state.depletion) .. "%") or "N/A", colors.white)
    row(20, "REACTOR MODE", state.steamMode == nil and "N/A" or (state.steamMode and "STEAM" or "POWER"), colors.cyan)
    row(21, "CONTROL REQUEST", state.controlOutput == true and "ON" or "OFF", state.controlOutput == true and colors.lime or colors.red)
end

local function drawDiagnostics(width, height)
    local status, statusColor = getStatus()
    local formedText = state.formed == nil and "NOT EXPOSED" or (state.formed and "FORMED" or "INCOMPLETE")
    local recipeText = state.hasRecipe == nil and "NOT EXPOSED" or (state.hasRecipe and "FUEL RECIPE LOADED" or "NO ACTIVE RECIPE")
    local controlText = state.controlOutput == true and "ON" or "OFF"

    row(5, "REACTOR", state.reactorName or "FISSION CONTROLLER", colors.cyan)
    row(6, "MULTIBLOCK", formedText, state.formed == true and colors.lime or state.formed == false and colors.red or colors.gray)
    row(7, "FUEL RECIPE", recipeText, state.hasRecipe == true and colors.lime or colors.orange)
    row(8, "FUEL CELLS", number(state.fuelCells), colors.white)
    row(9, "MODERATORS", number(state.moderators), colors.white)
    row(10, "VALID HEAT SINKS", number(state.heatSinks), colors.white)
    row(11, "ACTIVE HEAT SINKS", number(state.activeHeatSinks), colors.white)
    row(12, "VALID IRRADIATORS", number(state.validIrradiators), colors.white)
    row(13, "IRRADIATION LINES", number(state.irradiationLines), colors.white)
    row(14, "IRRADIATIVE FLUX", number(state.irradiativeFlux), colors.white)
    row(15, "CONTROL INTERFACE", state.controlMode or "UNKNOWN", colors.cyan)
    row(16, "CONTROL REQUEST", controlText, state.controlOutput == true and colors.lime or colors.red)
    row(17, "LIVE STATE", status, statusColor)
    row(18, "PLAYER RADIATION", "NOT EXPOSED BY CC API", colors.gray)
    row(19, "CHUNK RADIATION", "NOT EXPOSED BY CC API", colors.gray)
    row(20, "TELEMETRY AGE", formatDuration(os.clock() - lastReceived), colors.lightGray)
    row(21, "SAFETY LIMITS", commas(state.warningHeat) .. " / " .. commas(state.shutdownHeat), colors.yellow)
end

local function drawCompactOverview()
    local heat = type(state.heat) == "number" and state.heat or 0
    local maxHeat = type(state.maxHeat) == "number" and state.maxHeat > 0 and state.maxHeat or 4800000
    local warningHeat = type(state.warningHeat) == "number" and state.warningHeat or maxHeat * 0.60
    local shutdownHeat = type(state.shutdownHeat) == "number" and state.shutdownHeat or maxHeat * 0.70
    local heatRate = type(state.heatRatePerSecond) == "number" and state.heatRatePerSecond or nil
    local status, statusColor = getStatus()
    local controlText = state.controlOutput == true and "ON" or "OFF"

    row(5, "STATUS / CONTROL", status .. " / " .. controlText, statusColor)
    row(6, "STORED HEAT", commas(heat) .. " / " .. commas(maxHeat), statusColor)
    bar(7, heat, maxHeat, warningHeat, shutdownHeat)
    row(8, "HEAT GENERATION", number(state.heatGeneration, " /t"), colors.yellow)
    row(9, "COOLING", number(state.cooling, " /t"), colors.cyan)
    local netColor = type(state.netHeatPerTick) == "number" and (state.netHeatPerTick > 0 and colors.orange or colors.lime) or colors.gray
    row(10, "NET HEAT CHANGE", number(state.netHeatPerTick, " /t"), netColor)
    row(11, "OBSERVED HEAT RATE", heatRate and (commas(heatRate) .. " /s") or "MEASURING", heatRate and (heatRate > 0 and colors.orange or colors.lime) or colors.gray)
    local cooldownText
    if heat <= warningHeat then cooldownText = "READY TO START"
    elseif state.cooldownSeconds then cooldownText = formatDuration(state.cooldownSeconds)
    elseif heatRate and heatRate >= -1 then cooldownText = "NOT COOLING"
    else cooldownText = "CALCULATING" end
    row(12, "TIME TO SAFE START", cooldownText, heat <= warningHeat and colors.lime or colors.yellow)
    row(13, "HEAT MULT / MODE", (state.heatMultiplier == nil and "N/A" or string.format("%.2f x", state.heatMultiplier)) .. " / " .. (state.steamMode and "STEAM" or "POWER"), colors.cyan)
    local outputText = state.steamMode and (number(state.steamRate, " steam/t") .. " | " .. number(state.energyStored, " RF stored")) or (number(state.energyPerTick, " RF/t") .. " | " .. number(state.energyStored, " RF stored"))
    row(14, "OUTPUT / BUFFER", outputText, colors.yellow)
    row(15, "FUEL / DEPLETION", (state.fuel or "UNKNOWN") .. " / " .. (state.depletion ~= nil and (tostring(state.depletion) .. "%") or "N/A"), colors.white)
end

local function drawCompactDiagnostics()
    local status, statusColor = getStatus()
    local formedText = state.formed == nil and "NOT EXPOSED" or (state.formed and "FORMED" or "INCOMPLETE")
    local recipeText = state.hasRecipe == nil and "NOT EXPOSED" or (state.hasRecipe and "LOADED" or "NO ACTIVE RECIPE")
    local irradiatorText
    if type(state.validIrradiators) == "number" and type(state.allIrradiators) == "number" then
        irradiatorText = commas(state.validIrradiators) .. " / " .. commas(state.allIrradiators)
    else
        irradiatorText = "NOT EXPOSED BY CC API"
    end

    row(5, "REACTOR", state.reactorName or "FISSION CONTROLLER", colors.cyan)
    row(6, "MULTIBLOCK", formedText, state.formed == true and colors.lime or state.formed == false and colors.red or colors.gray)
    row(7, "FUEL RECIPE", recipeText, state.hasRecipe == true and colors.lime or colors.orange)
    row(8, "FUEL CELLS", number(state.fuelCells), colors.white)
    row(9, "MODERATORS", number(state.moderators), colors.white)
    row(10, "VALID HEAT SINKS", number(state.heatSinks), colors.white)
    row(11, "ACTIVE HEAT SINKS", number(state.activeHeatSinks), colors.white)
    row(12, "IRRADIATORS VALID / ALL", irradiatorText, colors.white)
    row(13, "IRRADIATION FLUX", number(state.irradiativeFlux), colors.white)
    row(14, "CONTROL INTERFACE", (state.controlMode or "UNKNOWN") .. " / " .. status, statusColor)
    row(15, "RADIATION DATA", "PLAYER + CHUNK NOT EXPOSED BY CC API", colors.gray)
end

local function draw()
    local width, height = monitor.getSize()
    monitor.setBackgroundColor(colors.black)
    monitor.clear()

    writeLine(1, "POTATOCORE / NUCLEARCRAFT", colors.cyan)
    writeLine(2, page == 1 and "REACTOR OPERATIONS" or "CORE / IRRADIATION DIAGNOSTICS", colors.gray)
    writeLine(3, string.rep("-", math.max(1, width - 2)), colors.gray)

    if not state or os.clock() - lastReceived > MAX_STALE_SECONDS then
        row(5, "LINK STATUS", "NO SIGNAL", colors.red)
        row(6, "DATA CHANNEL", tostring(DATA_CHANNEL), colors.cyan)
        row(7, "WAITING FOR REACTOR COMPUTER", "", colors.gray)
        if page == 2 then row(8, "RADIATION DATA", "NOT PROVIDED BY REACTOR LINK", colors.gray) end
    elseif height < 24 then
        if page == 1 then drawCompactOverview() else drawCompactDiagnostics() end
    elseif page == 1 then
        drawOverview(width, height)
    else
        drawDiagnostics(width, height)
    end

    local footer = state and ("WARN " .. commas(state.warningHeat) .. " | TRIP " .. commas(state.shutdownHeat)) or "WAITING FOR REACTOR TELEMETRY"
    if height >= 4 then writeLine(height - 2, footer, colors.gray) end
    drawPageSelector()
    drawButtons()
end

local function handleTouch(side, x, y)
    if side ~= monitorName then return end
    local buttons = getButtons()
    if y == buttons.y then
        if buttons.stopX <= buttons.startEnd then
            local width = monitor.getSize()
            if x <= math.floor(width / 2) then sendCommand("on") else sendCommand("off") end
        elseif x >= buttons.startX and x <= buttons.startEnd then
            sendCommand("on")
        elseif x >= buttons.stopX and x <= buttons.stopEnd then
            sendCommand("off")
        end
        return
    end

    local _, height = monitor.getSize()
    if y == height - 1 then
        page = page == 1 and 2 or 1
        draw()
    end
end

local timer = os.startTimer(0.25)
while true do
    local event, side, x, y, message = os.pullEvent()
    if event == "modem_message" then
        local channel = x
        local packet = message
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
