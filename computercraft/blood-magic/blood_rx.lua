-- ============================================================
-- POTATOCORE // BLOOD ALTAR MONITOR
-- Project Infinity 0.1 | Blood Magic 3.3.8-50
--
-- Monitor computer:
--   Ender Modem: LEFT (auto-discovered if moved)
--   Monitor: BACK (auto-discovered)
--
-- Uses colored capacity/progress bars and avoids setTextScale
-- unless the attached monitor actually exposes that method.
-- ============================================================

local CONFIG = {
    modemSide = "left",
    monitorSide = "back",
    protocol = "potatocore_blood_altar_v1",
    transmitterTimeout = 6,
    receiveInterval = 0.25,
    textScale = 1.5
}

local C = {
    black = colors.black,
    white = colors.white,
    muted = colors.gray,
    red = colors.red,
    orange = colors.orange,
    green = colors.lime,
    cyan = colors.cyan,
    purple = colors.purple,
    blue = colors.lightBlue,
    yellow = colors.yellow
}

local function hasType(name, expected)
    local types = { peripheral.getType(name) }
    for _, peripheralType in ipairs(types) do
        if peripheralType == expected then
            return true
        end
    end
    return false
end

local function findPeripheral(preferredSide, expectedType)
    if peripheral.isPresent(preferredSide) and hasType(preferredSide, expectedType) then
        return peripheral.wrap(preferredSide), preferredSide
    end

    for _, name in ipairs(peripheral.getNames()) do
        if hasType(name, expectedType) then
            return peripheral.wrap(name), name
        end
    end

    return nil, nil
end

local modem, modemSide = findPeripheral(CONFIG.modemSide, "modem")
if not modem then
    error("Ender Modem not found. Expected LEFT. Peripherals: " .. table.concat(peripheral.getNames(), ", "))
end

local monitor, monitorSide = findPeripheral(CONFIG.monitorSide, "monitor")
if not monitor then
    error("Monitor not found. Expected BACK or a connected monitor peripheral.")
end

rednet.open(modemSide)

-- Some monitor peripherals expose setTextScale and some wrappers do not.
-- Never assume the method exists: the previous script crashed here.
if type(monitor.setTextScale) == "function" then
    pcall(monitor.setTextScale, CONFIG.textScale)
end

local width, height = monitor.getSize()
if width < 24 or height < 12 then
    error("Monitor is too small: " .. width .. "x" .. height .. ". Use a larger monitor or smaller text scale.")
end

local source
local lastError
local previousProgress
local previousRecipe
local previousRows = {}
local lpSamples = {}
local progressSamples = {}
local lpNetRate
local progressRate

local function fit(value, limit)
    value = tostring(value or "")
    if #value <= limit then
        return value
    end
    if limit <= 3 then
        return value:sub(1, limit)
    end
    return value:sub(1, limit - 3) .. "..."
end

local function number(value)
    local result = tostring(math.floor(math.max(0, tonumber(value) or 0)))
    while true do
        local formatted, count = result:gsub("^(%d+)(%d%d%d)", "%1,%2")
        result = formatted
        if count == 0 then
            return result
        end
    end
end

local function compact(value)
    value = tonumber(value) or 0
    local absolute = math.abs(value)
    if absolute >= 1000000 then
        return string.format("%.2fM", value / 1000000)
    elseif absolute >= 1000 then
        return string.format("%.1fK", value / 1000)
    end
    return number(value)
end

local function addSample(samples, timestamp, value)
    table.insert(samples, { time = timestamp, value = value })
    while #samples > 1 and timestamp - samples[1].time > 5000 do
        table.remove(samples, 1)
    end
end

local function getRate(samples)
    if #samples < 2 then
        return nil
    end

    local first = samples[1]
    local last = samples[#samples]
    local elapsed = (last.time - first.time) / 1000
    if elapsed < 1 then
        return nil
    end

    return (last.value - first.value) / elapsed
end

local function formatDuration(seconds)
    seconds = math.max(0, math.floor(seconds))
    local hours = math.floor(seconds / 3600)
    local minutes = math.floor((seconds % 3600) / 60)
    local remainingSeconds = seconds % 60

    if hours > 0 then
        return string.format("%dh%02dm", hours, minutes)
    end

    return string.format("%dm%02ds", minutes, remainingSeconds)
end

local function formatRate(value)
    value = math.abs(tonumber(value) or 0)
    if value >= 1000000 then
        return string.format("%.2fM", value / 1000000)
    elseif value >= 1000 then
        return string.format("%.1fK", value / 1000)
    end

    return string.format("%.1f", value)
end

local function displayItem(item)
    local itemId = tostring(item or "Empty")
    local itemName = itemId:match("^[^:]+:(.+)$") or itemId
    local knownNames = {
        blankslate = "Blank Slate",
        reinforcedslate = "Reinforced Slate",
        imbuedslate = "Imbued Slate",
        demonicslate = "Demonic Slate",
        etherealslate = "Ethereal Slate"
    }

    if knownNames[itemName] then
        return knownNames[itemName]
    end

    itemName = itemName:gsub("_", " "):gsub("(%l)(%u)", "%1 %2")
    return itemName:gsub("^%l", string.upper)
end

local function makeCanvas()
    local canvas = { chars = {}, foreground = {}, background = {} }
    local fg = colors.toBlit(C.white)
    local bg = colors.toBlit(C.black)

    for y = 1, height do
        canvas.chars[y] = {}
        canvas.foreground[y] = {}
        canvas.background[y] = {}
        for x = 1, width do
            canvas.chars[y][x] = " "
            canvas.foreground[y][x] = fg
            canvas.background[y][x] = bg
        end
    end

    return canvas
end

local function writeAt(canvas, x, y, value, foreground, background)
    if not canvas or not canvas.chars or not canvas.chars[y]
        or not canvas.foreground or not canvas.foreground[y]
        or not canvas.background or not canvas.background[y]
        or y < 1 or y > height or x > width then
        return
    end

    value = fit(value, math.max(0, width - x + 1))
    local fg = colors.toBlit(foreground or C.white)
    local bg = colors.toBlit(background or C.black)

    for index = 1, #value do
        local position = x + index - 1
        if position >= 1 and position <= width then
            canvas.chars[y][position] = value:sub(index, index)
            canvas.foreground[y][position] = fg
            canvas.background[y][position] = bg
        end
    end
end

local function centered(canvas, y, value, colour)
    value = tostring(value)
    writeAt(canvas, math.max(1, math.floor((width - #value) / 2) + 1), y, value, colour)
end

local function rule(canvas, y, colour)
    writeAt(canvas, 1, y, string.rep("-", width), colour or C.purple)
end

local function bar(canvas, y, percent, fillColour)
    if not canvas or not canvas.chars or not canvas.chars[y]
        or not canvas.foreground or not canvas.foreground[y]
        or not canvas.background or not canvas.background[y]
        or y < 1 or y > height then
        return
    end

    local barWidth = math.max(1, math.min(width - 10, width - 10))
    local x = 4
    local filled = math.floor(barWidth * math.max(0, math.min(100, percent)) / 100)
    writeAt(canvas, x, y, "[", C.muted)
    for offset = 0, barWidth - 1 do
        local position = x + 1 + offset
        if position >= 1 and position <= width
            and canvas.chars[y][position] and canvas.foreground[y][position]
            and canvas.background[y][position] then
            local colour = offset < filled and fillColour or C.muted
            canvas.chars[y][position] = " "
            canvas.foreground[y][position] = colors.toBlit(colour)
            canvas.background[y][position] = colors.toBlit(colour)
        end
    end
    writeAt(canvas, x + barWidth + 1, y, "]", C.muted)
end

local function render(canvas)
    for y = 1, height do
        local chars = table.concat(canvas.chars[y])
        local fg = table.concat(canvas.foreground[y])
        local bg = table.concat(canvas.background[y])
        local key = chars .. fg .. bg
        if previousRows[y] ~= key then
            monitor.setCursorPos(1, y)
            monitor.blit(chars, fg, bg)
            previousRows[y] = key
        end
    end
end

local function drawOffline()
    local canvas = makeCanvas()
    centered(canvas, 2, "POTATOCORE  //  BLOOD MAGIC", C.red)
    rule(canvas, 3, C.purple)
    centered(canvas, math.floor(height / 2) - 1, "ALTAR LINK OFFLINE", C.orange)
    centered(canvas, math.floor(height / 2) + 1, lastError or "Waiting for altar telemetry...", C.muted)
    centered(canvas, height - 2, "CHECK ALTAR PC + ENDER MODEM", C.muted)
    render(canvas)
end
local function orbSummary(altar)
    if altar.orbPresent ~= true then
        return "NO BLOOD ORB IN ALTAR", 0, C.muted,
            "INSERT A BOUND BLOOD ORB", "INSERT A BOUND BLOOD ORB"
    end

    local percent = tonumber(altar.orbPercent)
    if percent == nil then
        return tostring(altar.orbName or "BLOOD ORB") .. " // NO COMPARATOR DATA",
            0, C.orange, "CHECK COMPARATOR + COMPUTER INPUT",
            "CHECK COMPARATOR + COMPUTER INPUT"
    end

    local estimatedLP = tonumber(altar.orbEstimatedLP) or 0
    local capacity = tonumber(altar.orbBaseCapacity) or 0
    local multiplier = tonumber(altar.orbCapacityMultiplier) or 1
    local shortNames = {
        Weak = "Weak",
        Apprentice = "Appr",
        Magician = "Magi",
        Master = "Master",
        Archmage = "Arch"
    }
    local orbName = tostring(altar.orbName or "Orb")
    local boundText = altar.orbBound and "BND" or "UNBND"
    local summary = (shortNames[orbName] or orbName) .. " " .. boundText
        .. " ~" .. string.format("%.0f%%", percent)

    local signal = tonumber(altar.orbSignal)
    if signal ~= nil then
        summary = summary .. " S" .. tostring(signal) .. "/15"
    end

    local detail = capacity > 0
        and ("~" .. compact(estimatedLP) .. "/" .. compact(capacity) .. " LP EST")
        or "ORB CAPACITY UNKNOWN"

    if multiplier > 1 then
        summary = summary .. "  BASE CAP"
    end

    local note = multiplier > 1
        and "ORB RUNES: COMPARATOR USES BASE CAPACITY"
        or "15-LEVEL COMPARATOR ESTIMATE"
    if multiplier > 1 then
        detail = "BASE CAP EST: " .. detail
    end
    return summary, percent, percent >= 90 and C.green or C.cyan, note, detail
end

local function drawDashboard()
    local altar = source and source.altar
    local online = altar ~= nil and os.epoch("utc") - source.seen <= CONFIG.transmitterTimeout * 1000
    if not online then
        drawOffline()
        return
    end

    local stored = math.max(0, tonumber(altar.storedLP) or 0)
    local capacity = math.max(0, tonumber(altar.capacity) or 0)
    local tankPercent = capacity > 0 and math.max(0, math.min(100, stored / capacity * 100)) or 0

    local progress = math.max(0, tonumber(altar.progress) or 0)
    local inputCount = math.max(1, tonumber(altar.inputCount) or 1)
    -- Blood Altar progress is measured against recipe LP multiplied by the
    -- full input stack size, not just the cost of one item.
    local requiredPerItem = math.max(0, tonumber(altar.liquidRequiredPerItem or altar.liquidRequired) or 0)
    local required = math.max(0, tonumber(altar.totalLiquidRequired) or (requiredPerItem * inputCount))
    local progressPercent = required > 0 and math.max(0, math.min(100, progress / required * 100)) or 0

    local status = altar.active and "ACTIVE" or "STANDBY"
    local statusColour = altar.active and C.green or C.orange
    if altar.progressDecaying then
        status = "PROGRESS DECAYING"
        statusColour = C.orange
    elseif altar.active and progress > 0 then
        status = "CRAFTING"
        statusColour = C.cyan
    end
    if altar.readingDelayed then
        status = "READER RETRY"
        statusColour = C.orange
    end

    local canvas = makeCanvas()

    -- Compact layout designed for a 5x5-block monitor at text scale 1.5.
    local orbText, orbPercent, orbColour, orbNote, orbDetail = orbSummary(altar)

    if height < 34 then
        local tierText = "T" .. tostring(altar.tier or "?")
        local item = displayItem(altar.inputItem)
        local count = tonumber(altar.inputCount) or 0
        local completedItems = requiredPerItem > 0 and math.min(count, math.floor(progress / requiredPerItem)) or 0
        local itemText = count > 0 and (item .. " x" .. count) or "No item on altar"
        local netRateText = lpNetRate and ((lpNetRate >= 0 and "+" or "-")
            .. formatRate(math.abs(lpNetRate)) .. "/s") or "--/s"
        local netRateColour = lpNetRate and (lpNetRate >= 0 and C.green or C.orange) or C.muted
        local etaText = "--"
        local etaColour = C.muted

        if required > 0 and progress >= required then
            etaText = "DONE"
            etaColour = C.green
        elseif altar.active and not altar.progressDecaying and progressRate and progressRate > 0
            and required > progress then
            etaText = formatDuration((required - progress) / progressRate)
            etaColour = C.cyan
        end

        local lowLP = stored <= 0 or (capacity > 0 and tankPercent <= 10)
        local heading = "BLOOD ALTAR  " .. tierText
        centered(canvas, 1, heading, C.red)
        rule(canvas, 2, C.purple)
        centered(canvas, 3, status, statusColour)

        writeAt(canvas, 2, 4, "LP " .. compact(stored) .. "/" .. compact(capacity), C.white)
        local percentText = string.format("%.0f%%", tankPercent)
        writeAt(canvas, math.max(2, width - #percentText), 4, percentText, lowLP and C.orange or C.green)
        bar(canvas, 5, tankPercent, lowLP and C.orange or C.red)

        rule(canvas, 6, C.purple)
        writeAt(canvas, 2, 7, "BATCH", C.cyan)
        writeAt(canvas, 9, 7, itemText, C.yellow)
        writeAt(canvas, 2, 8, compact(progress) .. "/" .. compact(required) .. " LP", C.white)
        local progressLabel = string.format("%.1f%%", progressPercent)
        writeAt(canvas, math.max(2, width - #progressLabel), 8, progressLabel, C.cyan)
        bar(canvas, 9, progressPercent, altar.progressDecaying and C.orange or C.cyan)

        writeAt(canvas, 2, 10, "DONE " .. completedItems .. "/" .. count, C.white)
        writeAt(canvas, 2, 11, "NET " .. netRateText, netRateColour)
        writeAt(canvas, math.max(2, math.floor(width / 2) + 1), 11, "ETA " .. etaText, etaColour)

        rule(canvas, 12, C.purple)
        writeAt(canvas, 2, 13, "ORB " .. orbText, orbColour)
        bar(canvas, 14, orbPercent, orbColour)

        local footer = altar.progressDecaying and "WARNING: DECAYING"
            or (altar.readingDelayed and "READER RETRY"
            or (lowLP and "LOW ALTAR LP"
            or (altar.orbBound == false and altar.orbPresent and "ORB IS NOT BOUND"
            or orbDetail)))
        local footerColour = (altar.progressDecaying or altar.readingDelayed or lowLP
            or (altar.orbBound == false and altar.orbPresent)) and C.orange or C.muted
        centered(canvas, 15, footer, footerColour)
        render(canvas)
        return
    end

    centered(canvas, 2, "POTATOCORE  //  BLOOD MAGIC", C.red)
    rule(canvas, 3, C.purple)

    writeAt(canvas, 3, 5, "ALTAR STATUS", C.muted)
    local tierText = "TIER " .. tostring(altar.tier or "?")
    writeAt(canvas, math.max(3, width - #tierText - 2), 5, tierText, C.purple)
    centered(canvas, 6, status, statusColour)

    rule(canvas, 8, C.purple)
    writeAt(canvas, 3, 10, "LIFE ESSENCE", C.red)
    local lpText = compact(stored) .. " / " .. compact(capacity) .. " LP"
    writeAt(canvas, 3, 11, lpText, C.white)
    local percentText = string.format("%.1f%%", tankPercent)
    writeAt(canvas, math.max(3, width - #percentText - 2), 11, percentText, C.green)
    bar(canvas, 13, tankPercent, C.red)

    rule(canvas, 15, C.purple)
    writeAt(canvas, 3, 17, "CURRENT RECIPE", C.cyan)
    local item = tostring(altar.inputItem or "Empty")
    local count = tonumber(altar.inputCount) or 0
    local itemText = count > 0 and (item .. " x" .. count) or "No item on altar"
    writeAt(canvas, 3, 18, itemText, C.yellow)

    writeAt(canvas, 3, 20, compact(progress) .. " / " .. compact(required) .. " LP", C.white)
    local progressLabel = string.format("%.1f%%", progressPercent)
    writeAt(canvas, math.max(3, width - #progressLabel - 2), 20, progressLabel, C.cyan)
    bar(canvas, 22, progressPercent, altar.progressDecaying and C.orange or C.cyan)

    rule(canvas, 24, C.purple)
    writeAt(canvas, 3, 26, "LP USE", C.muted)
    writeAt(canvas, 12, 26, tostring(altar.consumptionRate or 0) .. " / tick", C.orange)
    writeAt(canvas, math.max(3, math.floor(width / 2) + 2), 26, "DRAIN", C.muted)
    writeAt(canvas, math.max(3, math.floor(width / 2) + 10), 26, tostring(altar.drainRate or 0) .. " / tick", C.orange)

    writeAt(canvas, 3, 28, "CHARGING RUNE BUFFER", C.muted)
    local bufferText = compact(altar.totalCharge) .. " / " .. compact(altar.maxCharge)
    writeAt(canvas, math.max(3, width - #bufferText - 2), 28, bufferText, C.blue)

    rule(canvas, 29, C.purple)
    writeAt(canvas, 3, 30, "SOUL NETWORK  " .. orbDetail, C.muted)
    writeAt(canvas, 3, 31, "ORB " .. orbText, orbColour)
    bar(canvas, 32, orbPercent, orbColour)

    if altar.progressDecaying then
        centered(canvas, height - 1, "WARNING: PROGRESS IS DECAYING", C.orange)
    elseif altar.readingDelayed then
        centered(canvas, height - 1, "BLOCK READER RETRYING", C.orange)
    elseif altar.orbBound == false and altar.orbPresent then
        centered(canvas, height - 1, "WARNING: ORB IS NOT BOUND", C.orange)
    else
        centered(canvas, height - 1, orbNote, C.muted)
    end

    render(canvas)
end

print("========================================")
print(" POTATOCORE // BLOOD MAGIC MONITOR")
print(" BUILD: ALTAR + ORB GAUGE")
print("========================================")
print("Monitor: " .. monitorSide .. " (" .. width .. "x" .. height .. ")")
print("Modem  : " .. modemSide)
print("Scale  : " .. (type(monitor.setTextScale) == "function" and tostring(CONFIG.textScale) or "monitor default"))
print("Protocol: " .. CONFIG.protocol)
monitor.setBackgroundColor(C.black)
monitor.setTextColor(C.white)
monitor.clear()
drawOffline()

while true do
    local senderId, message = rednet.receive(CONFIG.protocol, CONFIG.receiveInterval)

    if senderId and type(message) == "table" then
        if message.kind == "blood_altar" and type(message.altar) == "table" then
            local incoming = message.altar
            local recipeKey = tostring(incoming.inputItem) .. ":" .. tostring(incoming.inputCount)
                .. ":" .. tostring(incoming.liquidRequired)
            local now = os.epoch("utc")
            local currentProgress = tonumber(incoming.progress) or 0

            if previousRecipe ~= recipeKey or (previousProgress ~= nil and currentProgress < previousProgress) then
                progressSamples = {}
                progressRate = nil
            end

            addSample(lpSamples, now, tonumber(incoming.storedLP) or 0)
            addSample(progressSamples, now, currentProgress)
            lpNetRate = getRate(lpSamples)
            progressRate = getRate(progressSamples)

            incoming.progressDecaying = false
            if previousRecipe == recipeKey and previousProgress ~= nil
                and incoming.active and (tonumber(incoming.progress) or 0) < previousProgress then
                incoming.progressDecaying = true
            end

            previousRecipe = recipeKey
            previousProgress = tonumber(incoming.progress) or 0
            source = {
                computer = senderId,
                altar = incoming,
                seen = os.epoch("utc")
            }
            lastError = incoming.readerError
        elseif message.kind == "blood_altar_offline" then
            lastError = tostring(message.error or "Altar reader offline")
        end

        drawDashboard()
    elseif source and os.epoch("utc") - source.seen > CONFIG.transmitterTimeout * 1000 then
        source = nil
        previousProgress = nil
        previousRecipe = nil
        lpSamples = {}
        progressSamples = {}
        lpNetRate = nil
        progressRate = nil
        drawOffline()
    end
end
