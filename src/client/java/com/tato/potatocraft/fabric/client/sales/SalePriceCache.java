package com.tato.potatocraft.fabric.client.sales;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.TooltipFlag;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stores per-item sell prices learned from server-provided tooltips or single-item-type sales.
 * Learned values are estimates; tooltip values are only accepted when the tooltip clearly
 * identifies a per-item price (or the displayed stack contains exactly one item).
 */
public final class SalePriceCache {
    private static final Path CACHE_PATH = FabricLoader.getInstance().getConfigDir()
        .resolve("saleshud")
        .resolve("prices.json");
    private static final Path TEMP_PATH = CACHE_PATH.resolveSibling("prices.json.tmp");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type CACHE_TYPE = new TypeToken<Map<String, PriceEntry>>() { }.getType();
    private static final Pattern TOOLTIP_PRICE_PATTERN = Pattern.compile(
        "(?i)\\b(worth|sell\\s*(?:price|value)|price\\s*per\\s*item)\\s*:?\\s*\\$\\s*([\\d,]+(?:\\.\\d{1,4})?)\\s*(each|per\\s*item|/\\s*item)?"
    );

    private static final Map<String, PriceEntry> PRICES = new HashMap<>();
    private static boolean loaded;

    private SalePriceCache() {
    }

    /** Loads the cache once. Missing or corrupt files safely start with an empty cache. */
    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!Files.isRegularFile(CACHE_PATH)) {
            return;
        }

        try {
            Map<String, PriceEntry> stored = GSON.fromJson(
                Files.readString(CACHE_PATH, StandardCharsets.UTF_8),
                CACHE_TYPE
            );
            if (stored != null) {
                for (Map.Entry<String, PriceEntry> entry : stored.entrySet()) {
                    PriceEntry value = entry.getValue();
                    if (entry.getKey() != null && value != null
                        && Double.isFinite(value.unitPrice) && value.unitPrice > 0.0D
                        && value.unitPrice <= 1_000_000_000.0D) {
                        PRICES.put(entry.getKey(), value);
                    }
                }
            }
        } catch (IOException | JsonParseException | IllegalStateException exception) {
            try {
                Files.copy(CACHE_PATH, CACHE_PATH.resolveSibling("prices.json.corrupt"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException backupException) {
                System.err.println("[Spud Ledger] Could not back up invalid price cache: " + backupException.getMessage());
            }
            System.err.println("[Spud Ledger] Price cache was invalid and has been reset: " + exception.getMessage());
            PRICES.clear();
        }
    }

    /** Reads a clearly per-item worth line from the server-provided item tooltip, when present. */
    public static Double readTooltipUnitPrice(ItemStack stack, Player player) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }

        try {
            for (Component line : stack.getTooltipLines(TooltipContext.EMPTY, player, TooltipFlag.NORMAL)) {
                Matcher matcher = TOOLTIP_PRICE_PATTERN.matcher(line.getString());
                if (!matcher.find()) {
                    continue;
                }

                String label = matcher.group(1).toLowerCase(Locale.ROOT);
                boolean perItemLabel = label.contains("per item") || matcher.group(3) != null;
                if (stack.getCount() > 1 && !perItemLabel) {
                    continue;
                }

                Double amount = parseAmount(matcher.group(2));
                if (amount != null) {
                    return amount;
                }
            }
        } catch (RuntimeException exception) {
            System.err.println("[Spud Ledger] Could not read an item tooltip price: " + exception.getMessage());
        }
        return null;
    }

    /** Stores a price explicitly supplied by the server's item tooltip. */
    public static synchronized void rememberTooltipPrice(Item item, double unitPrice) {
        if (!isValidPrice(unitPrice)) {
            return;
        }
        load();
        String itemId = getItemId(item);
        if (itemId == null) {
            return;
        }

        PriceEntry previous = PRICES.get(itemId);
        if (previous != null && previous.serverProvided && Math.abs(previous.unitPrice - unitPrice) < 0.0001D) {
            return;
        }

        PRICES.put(itemId, new PriceEntry(unitPrice, true));
        save();
    }

    /** Learns a per-item price only when a confirmed sale contains exactly one item type. */
    public static synchronized void learnFromSingleItemSale(Map<Item, Integer> soldItems, double batchAmount) {
        if (soldItems == null || soldItems.size() != 1 || !isValidPrice(batchAmount)) {
            return;
        }
        load();

        Map.Entry<Item, Integer> sold = soldItems.entrySet().iterator().next();
        Item item = sold.getKey();
        Integer quantity = sold.getValue();
        if (item == null || quantity == null || quantity <= 0) {
            return;
        }

        String itemId = getItemId(item);
        if (itemId == null) {
            return;
        }

        PriceEntry existing = PRICES.get(itemId);
        if (existing != null && existing.serverProvided) {
            return;
        }

        double unitPrice = batchAmount / quantity;
        if (!isValidPrice(unitPrice)) {
            return;
        }

        PRICES.put(itemId, new PriceEntry(unitPrice, false));
        save();
    }

    /** Returns cached batch values, marking server tooltip values separately from learned estimates. */
    public static synchronized Map<Item, PriceQuote> quoteBatch(Map<Item, Integer> soldItems) {
        load();
        Map<Item, PriceQuote> quotes = new IdentityHashMap<>();
        if (soldItems == null || soldItems.isEmpty()) {
            return quotes;
        }

        for (Map.Entry<Item, Integer> sold : soldItems.entrySet()) {
            Item item = sold.getKey();
            Integer quantity = sold.getValue();
            if (item == null || quantity == null || quantity <= 0) {
                continue;
            }

            PriceEntry cached = PRICES.get(getItemId(item));
            if (cached == null || !isValidPrice(cached.unitPrice)) {
                continue;
            }

            double batchValue = Math.round(cached.unitPrice * quantity * 100.0D) / 100.0D;
            if (Double.isFinite(batchValue) && batchValue >= 0.0D) {
                quotes.put(item, new PriceQuote(batchValue, cached.serverProvided));
            }
        }
        return quotes;
    }

    private static String getItemId(Item item) {
        return item == null ? null : BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static Double parseAmount(String value) {
        try {
            double amount = Double.parseDouble(value.replace(",", ""));
            return isValidPrice(amount) ? amount : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static boolean isValidPrice(double value) {
        return Double.isFinite(value) && value > 0.0D && value <= 1_000_000_000.0D;
    }

    private static void save() {
        try {
            Files.createDirectories(CACHE_PATH.getParent());
            Files.writeString(TEMP_PATH, GSON.toJson(PRICES), StandardCharsets.UTF_8);
            try {
                Files.move(TEMP_PATH, CACHE_PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(TEMP_PATH, CACHE_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            System.err.println("[Spud Ledger] Could not save price cache: " + exception.getMessage());
        }
    }

    public record PriceQuote(double batchAmount, boolean serverProvided) {
    }

    public static final class PriceEntry {
        public double unitPrice;
        public boolean serverProvided;

        public PriceEntry() {
        }

        public PriceEntry(double unitPrice, boolean serverProvided) {
            this.unitPrice = unitPrice;
            this.serverProvided = serverProvided;
        }
    }
}
