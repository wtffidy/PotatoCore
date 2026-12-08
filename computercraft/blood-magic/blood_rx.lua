-- ============================================================
-- POTATOCORE // DUAL BLOOD ALTAR MONITOR
-- Project Infinity 0.1 | Blood Magic 3.3.8-50
--
-- Tracks up to two altar transmitters independently by computer ID.
-- ============================================================

local CONFIG = {
    modemSide = "left",
    monitorSide = "back",
    protocol = "potatocore_blood_altar_v1",
    transmitterTimeout = 6,
    receiveInterval = 0.25,
    textScales = { 1.5, 1.0, 0.5 },
    altarOrder = { "ORB / CHARGING", "CRAFTING" },
    maximumAltars = 2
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
        if peripheralType == expected then return true end
    end
    return false
end

local function isWirelessModem(name)
    local candidate = peripheral.wrap(name)
    if not candidate or type(candidate.isWireless) ~= "function" then return false end
    local ok, wireless = pcall(candidate.isWireless)
    return ok and wireless == true
end

local function findPeripheral(preferredSide, expectedType, wirelessOnly)
    local function matches(name)
        return hasType(name, expectedType) and (not wirelessOnly or isWirelessModem(name))
    end
    if peripheral.isPresent(preferredSide) and matches(preferredSide) then
        return peripheral.wrap(preferredSide), preferredSide
    end
    for _, name in ipairs(peripheral.getNames()) do
        if matches(name) then return peripheral.wrap(name), name end
    end
    return nil, nil
end

local modem, modemSide = findPeripheral(CONFIG.modemSide, "modem", true)
if not modem then
    error("Wireless Ender Modem not found. Peripherals: " .. table.concat(peripheral.getNames(), ", "))
end

local monitor, monitorSide = findPeripheral(CONFIG.monitorSide, "monitor")
if not monitor then error("Monitor not found. Connect a monitor and restart the program.") end
rednet.open(modemSide)

local width, height
local horizontal
local selectedScale

local function getLayout(w, h)
    if w >= 56 and h >= 18 then return "horizontal" end
    if w >= 32 and h >= 27 then return "stacked" end
    return nil
end

if type(monitor.setTextScale) == "function" then
    for _, scale in ipairs(CONFIG.textScales) do
        local ok = pcall(monitor.setTextScale, scale)
        if ok then
            width, height = monitor.getSize()
            local layout = getLayout(width, height)
            if layout then
                selectedScale = scale
                horizontal = layout == "horizontal"
                break
            end
        end
    end
else
    width, height = monitor.getSize()
    local layout = getLayout(width, height)
    if layout then horizontal = layout == "horizontal" end
end

if not horizontal and getLayout(width or 0, height or 0) == nil then
    error("Monitor is too small for the dual dashboard. Detected "
        .. tostring(width or 0) .. "x" .. tostring(height or 0)
        .. " characters. The smallest supported layout is 32x27 stacked.")
end

local sources = {}
local previousRows = {}

local function fit(value, limit)
    value = tostring(value or "")
    if #value <= limit then return value end
    if limit <= 3 then return value:sub(1, limit) end
    return value:sub(1, limit - 3) .. "..."
end

local function compact(value)
    value = tonumber(value) or 0
    local absolute = math.abs(value)
    if absolute >= 1000000 then return string.format("%.2fM", value / 1000000) end
    if absolute >= 1000 then return string.format("%.1fK", value / 1000) end
    return tostring(math.floor(value + 0.5))
end

local function formatRate(value)
    value = tonumber(value) or 0
    local sign = value > 0 and "+" or (value < 0 and "-" or "")
    local absolute = math.abs(value)
    if absolute >= 1000000 then return sign .. string.format("%.2fM", absolute / 1000000) end
    if absolute >= 1000 then return sign .. string.format("%.1fK", absolute / 1000) end
    return sign .. string.format("%.1f", absolute)
end

local function addSample(samples, timestamp, value)
    table.insert(samples, { time = timestamp, value = value })
    while #samples > 1 and timestamp - samples[1].time > 5000 do
        table.remove(samples, 1)
    end
end

local function getRate(samples)
    if #samples < 2 then return nil end
    local first = samples[1]
    local last = samples[#samples]
    local elapsed = (last.time - first.time) / 1000
    if elapsed < 1 then return nil end
    return (last.value - first.value) / elapsed
end

local function displayItem(item)
    local value = tostring(item or "Empty")
    value = value:match("^[^:]+:(.+)$") or value
    local names = {
        blankslate = "Blank Slate",
        reinforcedslate = "Reinforced Slate",
        imbuedslate = "Imbued Slate",
        demonicslate = "Demonic Slate",
        etherealslate = "Ethereal Slate"
    }
    if names[value] then return names[value] end
    value = value:gsub("_", " "):gsub("(%l)(%u)", "%1 %2")
    return value:gsub("^%l", string.upper)
end

local function makeCanvas()
    local canvas = { chars = {}, fg = {}, bg = {} }
    local fg = colors.toBlit(C.white)
    local bg = colors.toBlit(C.black)
    for y = 1, height do
        canvas.chars[y] = {}
        canvas.fg[y] = {}
        canvas.bg[y] = {}
        for x = 1, width do
            canvas.chars[y][x] = " "
            canvas.fg[y][x] = fg
            canvas.bg[y][x] = bg
        end
    end
    return canvas
end

local function writeAt(canvas, x, y, value, colour)
    if y < 1 or y > height or x > width then return end
    value = fit(value, math.max(0, width - x + 1))
    local fg = colors.toBlit(colour or C.white)
    for i = 1, #value do
        local position = x + i - 1
        if position >= 1 and position <= width then
            canvas.chars[y][position] = value:sub(i, i)
            canvas.fg[y][position] = fg
        end
    end
end

local function writePanel(canvas, x, y, panelWidth, value, colour)
    writeAt(canvas, x, y, fit(value, panelWidth), colour)
end

local function drawBar(canvas, x, y, barWidth, percent, colour)
    if barWidth < 3 or y < 1 or y > height then return end
    local innerWidth = barWidth - 2
    local filled = math.floor(innerWidth * math.max(0, math.min(100, percent or 0)) / 100)
    writeAt(canvas, x, y, "[", C.muted)
    for i = 0, innerWidth - 1 do
        local position = x + i + 1
        local fill = i < filled and colour or C.muted
        canvas.chars[y][position] = " "
        canvas.fg[y][position] = colors.toBlit(fill)
        canvas.bg[y][position] = colors.toBlit(fill)
    end
    writeAt(canvas, x + barWidth - 1, y, "]", C.muted)
end

local function statusFor(entry, now)
    if not entry then return "WAITING FOR TRANSMITTER", C.muted end
    if now - entry.seen > CONFIG.transmitterTimeout * 1000 then
        return "TRANSMITTER LINK LOST", C.red
    end
    if entry.readerOffline then return "BLOCK READER OFFLINE", C.orange end
    local altar = entry.altar
    if altar and altar.readingDelayed then return "BLOCK READER RETRYING", C.orange end
    if altar and altar.progressDecaying then return "PROGRESS DECAYING", C.orange end
    if altar and altar.active and (tonumber(altar.progress) or 0) > 0 then return "CRAFTING", C.cyan end
    if altar and altar.active then return "ACTIVE", C.green end
    return "STANDBY", C.orange
end

local function drawPanel(canvas, entry, slot, x, y, panelWidth, panelHeight, now)
    local altar = entry and entry.altar or nil
    local label = altar and altar.label or (entry and entry.label) or ("ALTAR " .. tostring(slot))
    local title = tostring(label) .. (entry and (" [PC " .. tostring(entry.id) .. "]") or "")
    local status, statusColour = statusFor(entry, now)
    local row = y
    local function line(value, colour)
        writePanel(canvas, x, row, panelWidth, value, colour)
        row = row + 1
    end

    line(title, C.red)
    line(altar and ("T" .. tostring(altar.tier or "?") .. "  " .. status) or status, statusColour)
    if not altar then
        line(entry and (entry.error or "No altar sample received.") or "No telemetry received yet.", C.muted)
        return
    end

    local stored = math.max(0, tonumber(altar.storedLP) or 0)
    local capacity = math.max(0, tonumber(altar.capacity) or 0)
    local tankPercent = capacity > 0 and math.max(0, math.min(100, stored / capacity * 100)) or 0
    line("LP " .. compact(stored) .. "/" .. compact(capacity) .. "  " .. string.format("%.1f%%", tankPercent), C.white)
    drawBar(canvas, x, row, panelWidth - 1, tankPercent, tankPercent <= 10 and C.orange or C.red)
    row = row + 1

    local count = math.max(0, tonumber(altar.inputCount) or 0)
    local item = count > 0 and (displayItem(altar.inputItem) .. " x" .. tostring(count)) or "No item on altar"
    line("INPUT " .. item, C.yellow)

    local progress = math.max(0, tonumber(altar.progress) or 0)
    local perItem = math.max(0, tonumber(altar.liquidRequiredPerItem or altar.liquidRequired) or 0)
    local required = math.max(0, tonumber(altar.totalLiquidRequired) or perItem * count)
    local progressPercent = required > 0 and math.max(0, math.min(100, progress / required * 100)) or 0
    line(required > 0 and ("PROGRESS " .. string.format("%.1f%%", progressPercent)
        .. "  " .. compact(progress) .. "/" .. compact(required) .. " LP") or "PROGRESS -- (NO RECIPE)", C.cyan)
    drawBar(canvas, x, row, panelWidth - 1, progressPercent, altar.progressDecaying and C.orange or C.cyan)
    row = row + 1

    local rate = entry.lpRate
    local rateText = rate ~= nil and (formatRate(rate) .. " LP/s") or "-- LP/s"
    local rateColour = rate == nil and C.muted or (rate > 0 and C.green or (rate < 0 and C.orange or C.white))
    line("NET ALTAR LP " .. rateText, rateColour)

    local orbText = "NONE IN ALTAR"
    local orbColour = C.muted
    if altar.orbPresent == true then
        local orbPercent = tonumber(altar.orbPercent)
        orbText = tostring(altar.orbName or "BLOOD ORB")
        if orbPercent ~= nil then
            orbText = orbText .. " ~" .. string.format("%.0f%%", orbPercent)
            orbColour = orbPercent >= 90 and C.green or C.cyan
        else
            orbText = orbText .. " NO COMPARATOR DATA"
            orbColour = C.orange
        end
        if altar.orbBound == false then
            orbText = orbText .. " UNBOUND"
            orbColour = C.orange
        end
    end
    line("ORB " .. orbText, orbColour)
    line("CHARGING BUFFER " .. compact(altar.totalCharge) .. "/" .. compact(altar.maxCharge), C.blue)

    if panelHeight >= 11 then
        line("USE " .. tostring(altar.consumptionRate or 0) .. "/t  DRAIN "
            .. tostring(altar.drainRate or 0) .. "/t", C.muted)
    end
    if panelHeight >= 12 and (altar.readerError or entry.error) then
        line("READER: " .. tostring(altar.readerError or entry.error), C.orange)
    elseif panelHeight >= 12 and tonumber(altar.orbCapacityMultiplier or 1) > 1 then
        line("ORB GAUGE USES BASE CAPACITY", C.orange)
    end
end

local function getSources()
    local entries = {}
    for _, entry in pairs(sources) do
        entries[#entries + 1] = entry
    end

    local function priority(entry)
        local label = string.upper(tostring(entry.label or (entry.altar and entry.altar.label) or ""))
        for index, expected in ipairs(CONFIG.altarOrder) do
            if label == string.upper(expected) then return index end
        end
        return #CONFIG.altarOrder + 1
    end

    table.sort(entries, function(a, b)
        local priorityA = priority(a)
        local priorityB = priority(b)
        if priorityA ~= priorityB then return priorityA < priorityB end

        local labelA = string.upper(tostring(a.label or ""))
        local labelB = string.upper(tostring(b.label or ""))
        if labelA ~= labelB then return labelA < labelB end

        return a.id < b.id
    end)

    return entries[1], entries[2]
end

local function render(canvas)
    for y = 1, height do
        local chars = table.concat(canvas.chars[y])
        local fg = table.concat(canvas.fg[y])
        local bg = table.concat(canvas.bg[y])
        local key = chars .. fg .. bg
        if previousRows[y] ~= key then
            monitor.setCursorPos(1, y)
            monitor.blit(chars, fg, bg)
            previousRows[y] = key
        end
    end
end

local function drawDashboard()
    local now = os.epoch("utc")
    local first, second = getSources()
    local canvas = makeCanvas()
    writeAt(canvas, math.max(1, math.floor((width - 26) / 2) + 1), 1, "POTATOCORE // BLOOD MAGIC", C.red)
    writeAt(canvas, 1, 2, string.rep("-", width), C.purple)
    writeAt(canvas, math.max(1, math.floor((width - 22) / 2) + 1), 3, "DUAL T4 ALTAR MONITOR", C.purple)

    if horizontal then
        local gap = 3
        local panelWidth = math.floor((width - gap - 2) / 2)
        drawPanel(canvas, first, 1, 2, 5, panelWidth, height - 6, now)
        drawPanel(canvas, second, 2, 2 + panelWidth + gap, 5, panelWidth, height - 6, now)
    else
        local panelWidth = width - 4
        local panelHeight = math.floor((height - 7) / 2)
        drawPanel(canvas, first, 1, 2, 5, panelWidth, panelHeight, now)
        writeAt(canvas, 1, 5 + panelHeight, string.rep("-", width), C.purple)
        drawPanel(canvas, second, 2, 2, 6 + panelHeight, panelWidth, panelHeight, now)
    end

    writeAt(canvas, math.max(1, math.floor((width - 43) / 2) + 1), height,
        "NET RATE = ALTAR LP CHANGE, NOT WELL OUTPUT", C.muted)
    render(canvas)
end

local function updateSource(senderId, message)
    if message.kind ~= "blood_altar" and message.kind ~= "blood_altar_offline" then return end
    local now = os.epoch("utc")
    local entry = sources[senderId] or { id = senderId, lpSamples = {}, progressSamples = {} }
    entry.seen = now

    if message.kind == "blood_altar" and type(message.altar) == "table" then
        local altar = message.altar
        local recipeKey = tostring(altar.inputItem) .. ":" .. tostring(altar.inputCount)
            .. ":" .. tostring(altar.liquidRequired)
        local progress = tonumber(altar.progress) or 0
        if entry.recipeKey ~= recipeKey
            or (entry.previousProgress ~= nil and progress < entry.previousProgress) then
            entry.progressSamples = {}
        end

        addSample(entry.lpSamples, now, tonumber(altar.storedLP) or 0)
        addSample(entry.progressSamples, now, progress)
        entry.lpRate = getRate(entry.lpSamples)
        altar.progressDecaying = entry.recipeKey == recipeKey
            and entry.previousProgress ~= nil and altar.active == true
            and progress < entry.previousProgress

        entry.recipeKey = recipeKey
        entry.previousProgress = progress
        entry.altar = altar
        entry.label = tostring(altar.label or ("ALTAR " .. tostring(senderId)))
        entry.readerOffline = false
        entry.error = altar.readerError
    else
        entry.readerOffline = true
        entry.label = tostring(message.label or ("ALTAR " .. tostring(senderId)))
        entry.error = tostring(message.error or "Block Reader offline")
    end
    sources[senderId] = entry
end

print("POTATOCORE // DUAL BLOOD ALTAR MONITOR")
print("Monitor: " .. monitorSide .. " (" .. width .. "x" .. height .. ")")
print("Text scale: " .. tostring(selectedScale or "unchanged"))
print("Layout: " .. (horizontal and "side-by-side" or "stacked"))
print("Modem: " .. modemSide)
print("Tracking up to " .. CONFIG.maximumAltars .. " altar transmitters")
monitor.setBackgroundColor(C.black)
monitor.setTextColor(C.white)
monitor.clear()
previousRows = {}
drawDashboard()

while true do
    local senderId, message = rednet.receive(CONFIG.protocol, CONFIG.receiveInterval)
    if senderId and type(message) == "table" then
        updateSource(senderId, message)
    end
    drawDashboard()
end
