-- ============================================================
-- POTATOCORE // BLOOD ALTAR TRANSMITTER
-- Project Infinity 0.1 | Blood Magic 3.3.8-50
--
-- Hardware:
--   Bloodstone Brick directly below the Blood Altar.
--   Comparator beside the altar, rear/input facing the altar.
--   Comparator output wired to CONFIG.orbComparatorSide on this computer.
--   Block Reader faces the altar and is connected through a wired modem.
--   Ender Modem can use any other computer side.
--
-- The reader and modem are auto-discovered.
-- ============================================================

local CONFIG = {
    modemSide = "bottom",
    protocol = "potatocore_blood_altar_v1",
    updateInterval = 0.5,
    readerGracePeriod = 15,
    altarBlock = "bloodmagic:altar",
    orbComparatorSide = "back",
    altarLabel = "AUTO"
}

-- Blood Magic 3.3.8 orb capacities from BloodMagicItems.java.
local ORBS = {
    ["bloodmagic:weakbloodorb"] = { name = "Weak", capacity = 5000 },
    ["bloodmagic:apprenticebloodorb"] = { name = "Apprentice", capacity = 25000 },
    ["bloodmagic:magicianbloodorb"] = { name = "Magician", capacity = 150000 },
    ["bloodmagic:masterbloodorb"] = { name = "Master", capacity = 1000000 },
    ["bloodmagic:archmagebloodorb"] = { name = "Archmage", capacity = 10000000 }
}

local function hasType(name, expected)
    local types = { peripheral.getType(name) }
    local expectedType = tostring(expected):lower():gsub("[_%-]", "")

    for _, peripheralType in ipairs(types) do
        local actualType = tostring(peripheralType):lower():gsub("[_%-]", "")
        if actualType == expectedType then
            return true
        end
    end

    return false
end

local function isWirelessModem(name)
    local candidate = peripheral.wrap(name)
    if not candidate or type(candidate.isWireless) ~= "function" then
        return false
    end

    local ok, wireless = pcall(candidate.isWireless)
    return ok and wireless == true
end

local function findModem()
    if peripheral.isPresent(CONFIG.modemSide) and hasType(CONFIG.modemSide, "modem")
        and isWirelessModem(CONFIG.modemSide) then
        return CONFIG.modemSide
    end

    for _, name in ipairs(peripheral.getNames()) do
        if hasType(name, "modem") and isWirelessModem(name) then
            return name
        end
    end

    return nil
end

local function findBlockReader()
    for _, name in ipairs(peripheral.getNames()) do
        if hasType(name, "blockReader") or hasType(name, "block_reader") then
            local reader = peripheral.wrap(name)
            if reader and type(reader.getBlockName) == "function"
                and type(reader.getBlockData) == "function" then
                return reader, name
            end
        end
    end

    return nil, nil
end

local modemSide = findModem()
if not modemSide then
    error("No wireless Ender Modem found. Check that one is attached directly to this computer. Peripherals: " .. table.concat(peripheral.getNames(), ", "))
end

local reader, readerName = findBlockReader()
if not reader then
    error("No Block Reader found. Connect the reader facing the altar through a wired modem network.")
end

rednet.open(modemSide)

local function readInputItem(blockData)
    local items = blockData.Items or blockData.items
    if type(items) ~= "table" then
        return "Empty", 0
    end

    for _, stack in pairs(items) do
        if type(stack) == "table" and tonumber(stack.Slot or stack.slot) == 0 then
            local itemId = tostring(stack.id or stack.Id or stack.name or stack.Name or "Unknown")
            return itemId, tonumber(stack.Count or stack.count) or 1, stack
        end
    end

    return "Empty", 0, nil
end

local function getAltarLabel()
    if type(CONFIG.altarLabel) == "string" and CONFIG.altarLabel ~= "" and CONFIG.altarLabel ~= "AUTO" then
        return CONFIG.altarLabel
    end

    return "ALTAR " .. tostring(os.getComputerID())
end

local function readAltar()
    local blockName = reader.getBlockName()
    if blockName ~= CONFIG.altarBlock then
        return nil, "Block Reader '" .. readerName .. "' sees " .. tostring(blockName)
            .. "; expected " .. CONFIG.altarBlock .. ". Check reader direction."
    end

    local blockData = reader.getBlockData()
    if type(blockData) ~= "table" then
        return nil, "Block Reader returned no altar tile data."
    end

    local altar = blockData.bloodAltar
    if type(altar) ~= "table" then
        return nil, "bloodAltar data missing. Run blood_probe.lua to inspect the reader."
    end

    local item, itemCount, inputStack = readInputItem(blockData)
    local storedLP = tonumber(altar.Amount or altar.amount) or 0
    local capacity = tonumber(altar.capacity) or 0
    local progress = tonumber(altar.progress) or 0
    local required = tonumber(altar.liquidRequired) or 0

    local orb = ORBS[item]
    local orbSignal
    local orbPercent
    local orbEstimatedLP
    local orbMultiplier = tonumber(altar.orbCapacityMultiplier) or 1
    local orbBaseCapacity = orb and orb.capacity or 0

    if orb and type(redstone) == "table" and type(redstone.getAnalogInput) == "function" then
        local signalOk, signal = pcall(redstone.getAnalogInput, CONFIG.orbComparatorSide)
        if signalOk then
            orbSignal = math.max(0, math.min(15, tonumber(signal) or 0))
            -- Blood Magic's comparator maps 0..14 to 15 discrete output levels.
            -- Use the midpoint of each non-empty band as a clearly-labelled estimate.
            orbPercent = orbSignal <= 0 and 0 or math.min(100, ((orbSignal - 0.5) / 14) * 100)
            orbEstimatedLP = math.floor(orbBaseCapacity * orbPercent / 100)
        end
    end

    local inputTag = type(inputStack) == "table"
        and (inputStack.tag or inputStack.Tag or inputStack.nbt or inputStack.Nbt) or nil
    local binding = type(inputTag) == "table" and (inputTag.binding or inputTag.Binding) or nil
    local orbBound = type(binding) == "table"

    return {
        label = getAltarLabel(),
        block = blockName,
        storedLP = storedLP,
        capacity = capacity,
        tier = tostring(altar.upgradeLevel or "UNKNOWN"),
        progress = progress,
        active = altar.isActive == true or tonumber(altar.isActive) == 1,
        -- Blood Magic applies the recipe's LP cost to the entire input stack.
        -- Keep the per-item value for reference and publish the real batch total.
        liquidRequired = required,
        liquidRequiredPerItem = required,
        totalLiquidRequired = required * itemCount,
        consumptionRate = tonumber(altar.consumptionRate) or 0,
        drainRate = tonumber(altar.drainRate) or 0,
        bufferCapacity = tonumber(altar.bufferCapacity) or 0,
        totalCharge = tonumber(altar.totalCharge) or 0,
        maxCharge = tonumber(altar.maxCharge) or 0,
        inputItem = item,
        inputCount = itemCount,
        orbPresent = orb ~= nil,
        orbName = orb and orb.name or nil,
        orbBaseCapacity = orbBaseCapacity,
        orbCapacityMultiplier = orbMultiplier,
        orbSignal = orbSignal,
        orbPercent = orbPercent,
        orbEstimatedLP = orbEstimatedLP,
        orbBound = orbBound,
        orbComparatorSide = CONFIG.orbComparatorSide,
        timestamp = os.epoch("utc")
    }
end

local function broadcast(message)
    rednet.broadcast(message, CONFIG.protocol)
end

local lastGoodAltar
local lastGoodAt
local lastError
local lastOfflineBroadcastAt

print("========================================")
print(" POTATOCORE // BLOOD ALTAR LINK")
print("========================================")
print("Computer    : " .. os.getComputerID())
print("Label       : " .. getAltarLabel())
print("Modem       : " .. modemSide)
print("Block Reader: " .. readerName)
print("Orb Comparator Input: " .. CONFIG.orbComparatorSide)
print("Protocol    : " .. CONFIG.protocol)
print("Status      : ONLINE")
print("----------------------------------------")

while true do
    local ok, altar, readError = pcall(readAltar)

    if ok and altar then
        altar.readingDelayed = false
        lastGoodAltar = altar
        lastGoodAt = os.epoch("utc")
        lastOfflineBroadcastAt = nil
        broadcast({
            kind = "blood_altar",
            version = 3,
            computer = os.getComputerID(),
            altar = altar
        })

        if lastError then
            print("Block Reader link restored.")
            lastError = nil
        end
    else
        local message = ok and tostring(readError) or tostring(altar)
        local now = os.epoch("utc")
        local staleSeconds = lastGoodAt and math.floor((now - lastGoodAt) / 1000) or nil

        if message ~= lastError then
            printError(message)
            lastError = message
        end

        if lastGoodAltar and staleSeconds and staleSeconds <= CONFIG.readerGracePeriod then
            local stale = {}
            for key, value in pairs(lastGoodAltar) do
                stale[key] = value
            end
            stale.readingDelayed = true
            stale.readerError = message
            stale.readingDelayedSeconds = staleSeconds
            broadcast({
                kind = "blood_altar",
                version = 3,
                computer = os.getComputerID(),
                altar = stale
            })
        elseif not lastOfflineBroadcastAt or now - lastOfflineBroadcastAt >= 2000 then
            broadcast({
                kind = "blood_altar_offline",
                version = 3,
                computer = os.getComputerID(),
                label = getAltarLabel(),
                error = message,
                timestamp = now
            })
            lastOfflineBroadcastAt = now
        end
    end

    sleep(CONFIG.updateInterval)
end
