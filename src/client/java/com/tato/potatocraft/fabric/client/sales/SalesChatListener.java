package com.tato.potatocraft.fabric.client.sales;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SalesChatListener {
    private static final Pattern TITLE_MONEY_PATTERN = Pattern.compile(
        "^\\+\\$([\\d,]+(?:\\.\\d+)?)([KMBT])?$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MONEY_TOKEN_PATTERN = Pattern.compile(
        "\\+?\\$([\\d,]+(?:\\.\\d+)?)([KMBT])?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SALE_CONTEXT_PATTERN = Pattern.compile(
        "\\b(?:sold|sell|sale|selling|earned|received|proceeds)\\b",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SOLD_QUANTITY_PATTERN = Pattern.compile(
        "(?i)\\bsold\\s+([\\d,]+)\\s+items?\\b"
    );
    private static final Pattern ITEM_SALE_PATTERN = Pattern.compile(
        "(?i)^(.+?)\\s+x([\\d,]+)\\s+sold\\s+for\\s+\\$([\\d,]+(?:\\.\\d+)?)([KMBT])?$"
    );

    private static final long SAME_SOURCE_DEDUPE_MS = 150L;
    private static final long CROSS_SOURCE_DEDUPE_MS = 500L;
    private static final List<PendingSale> PENDING_SALES = new ArrayList<>();
    private static final ArrayDeque<RecentSale> RECENT_SALES = new ArrayDeque<>();
    private static boolean registered;

    private SalesChatListener() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;

        // Fabric API 0.169.0+26.3 exposes the title directly; no Gui mixin is needed.
        ClientReceiveMessageEvents.TITLE.register(title -> parseTitlePopup(title.getString()));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> parseMessage(message.getString()));
        ClientReceiveMessageEvents.CHAT.register((message, playerChatMessage, sender, boundChatType, timeStamp) ->
            parseMessage(message.getString())
        );

        // InventoryDeltaTracker is registered first, so container changes are sampled
        // before a queued title/chat sale is committed to the ledger.
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    public static void parseTitlePopup(String rawText) {
        if (!InventoryDeltaTracker.isSellSessionActive()) {
            return;
        }
        String clean = clean(rawText);
        Matcher matcher = TITLE_MONEY_PATTERN.matcher(clean);
        if (!matcher.matches()) {
            return;
        }

        Double amount = parseAmount(matcher.group(1), matcher.group(2));
        if (amount != null) {
            queueSale(amount, Source.TITLE, 0);
        }
    }

    private static void parseMessage(String rawText) {
        if (!InventoryDeltaTracker.isSellSessionActive()) {
            return;
        }
        String clean = clean(rawText);
        Matcher itemSale = ITEM_SALE_PATTERN.matcher(clean);
        if (itemSale.matches()) {
            Double itemAmount = parseAmount(itemSale.group(3), itemSale.group(4));
            int quantity = parseQuantity(itemSale.group(2));
            if (itemAmount != null && quantity > 0) {
                queueSale(itemAmount, Source.MESSAGE, quantity, itemSale.group(1).trim());
                return;
            }
        }

        Matcher exactTitle = TITLE_MONEY_PATTERN.matcher(clean);
        if (exactTitle.matches()) {
            Double amount = parseAmount(exactTitle.group(1), exactTitle.group(2));
            if (amount != null) {
                queueSale(amount, Source.MESSAGE, 0);
            }
            return;
        }

        Matcher context = SALE_CONTEXT_PATTERN.matcher(clean);
        if (!context.find()) {
            return;
        }

        Matcher money = MONEY_TOKEN_PATTERN.matcher(clean);
        while (money.find()) {
            if (Math.abs(context.start() - money.start()) > 100) {
                continue;
            }

            Double amount = parseAmount(money.group(1), money.group(2));
            if (amount != null) {
                queueSale(amount, Source.MESSAGE, parseSoldQuantity(clean));
                return;
            }
        }
    }

    private static void queueSale(double amount, Source source, int reportedQuantity) {
        queueSale(amount, source, reportedQuantity, null);
    }

    private static void queueSale(double amount, Source source, int reportedQuantity, String soldItemName) {
        long now = System.currentTimeMillis();
        long amountCents = Math.round(amount * 100.0D);
        pruneRecentSales(now);

        for (PendingSale pending : PENDING_SALES) {
            if (pending.amountCents != amountCents || !Objects.equals(pending.soldItemName, soldItemName)) {
                continue;
            }
            long elapsed = now - pending.receivedAtMs;
            if (pending.sources.contains(source) && elapsed <= SAME_SOURCE_DEDUPE_MS) {
                if (reportedQuantity > 0) pending.reportedQuantity = reportedQuantity;
                if (soldItemName != null) pending.soldItemName = soldItemName;
                return;
            }
            if (!pending.sources.contains(source) && elapsed <= CROSS_SOURCE_DEDUPE_MS) {
                pending.sources.add(source);
                if (reportedQuantity > 0) pending.reportedQuantity = reportedQuantity;
                if (soldItemName != null) pending.soldItemName = soldItemName;
                return;
            }
        }

        for (RecentSale recent : RECENT_SALES) {
            if (recent.amountCents != amountCents || !Objects.equals(recent.soldItemName, soldItemName)) {
                continue;
            }
            long elapsed = now - recent.recordedAtMs;
            if (recent.sources.contains(source) && elapsed <= SAME_SOURCE_DEDUPE_MS) {
                return;
            }
            if (!recent.sources.contains(source) && elapsed <= CROSS_SOURCE_DEDUPE_MS) {
                recent.sources.add(source);
                return;
            }
        }

        PENDING_SALES.add(new PendingSale(amount, amountCents, source, reportedQuantity, soldItemName, now));
    }

    private static void tick() {
        long now = System.currentTimeMillis();
        boolean hasItemDetails = PENDING_SALES.stream().anyMatch(pending -> pending.soldItemName != null);
        boolean hasReadySale = PENDING_SALES.stream().anyMatch(pending -> pending.ticksWaiting >= 1);
        Map<Item, Integer> remainingSoldItems = hasReadySale
            ? InventoryDeltaTracker.consumeRecentSoldItems()
            : Map.of();
        Map<Item, Integer> receiptItems = new java.util.IdentityHashMap<>();
        Map<Item, Double> receiptItemAmounts = new java.util.IdentityHashMap<>();
        double receiptAmount = 0.0D;
        int reportedQuantity = 0;
        int unmatchedItemQuantity = 0;
        boolean receiptReady = false;

        Iterator<PendingSale> iterator = PENDING_SALES.iterator();
        while (iterator.hasNext()) {
            PendingSale pending = iterator.next();
            pending.ticksWaiting++;
            if (pending.ticksWaiting < 2) {
                continue;
            }

            if (pending.soldItemName == null && hasItemDetails) {
                iterator.remove();
                continue;
            }

            receiptReady = true;
            receiptAmount += pending.amount;
            reportedQuantity = Math.max(reportedQuantity, pending.reportedQuantity);

            if (pending.soldItemName != null) {
                Item soldItem = findItemByDisplayName(pending.soldItemName);
                if (soldItem != null) {
                    int quantity = Math.max(1, remainingSoldItems.getOrDefault(soldItem, pending.reportedQuantity));
                    receiptItems.merge(soldItem, quantity, Integer::sum);
                    receiptItemAmounts.merge(soldItem, pending.amount, Double::sum);
                    remainingSoldItems.remove(soldItem);
                } else {
                    unmatchedItemQuantity += Math.max(1, pending.reportedQuantity);
                }
            } else if (!remainingSoldItems.isEmpty()) {
                remainingSoldItems.forEach((item, quantity) -> receiptItems.merge(item, quantity, Integer::sum));
                for (Map.Entry<Item, Double> entry : getServerProvidedItemAmounts(remainingSoldItems).entrySet()) {
                    receiptItemAmounts.merge(entry.getKey(), entry.getValue(), Double::sum);
                }
                remainingSoldItems.clear();
            }

            RECENT_SALES.addLast(new RecentSale(pending.amountCents, pending.sources, pending.soldItemName, now));
            iterator.remove();
        }

        if (receiptReady) {
            if (!remainingSoldItems.isEmpty()) {
                remainingSoldItems.forEach((item, quantity) -> receiptItems.merge(item, quantity, Integer::sum));
                for (Map.Entry<Item, Double> entry : getServerProvidedItemAmounts(remainingSoldItems).entrySet()) {
                    receiptItemAmounts.merge(entry.getKey(), entry.getValue(), Double::sum);
                }
            }
            int observedQuantity = receiptItems.values().stream().mapToInt(Integer::intValue).sum();
            int fallbackQuantity = Math.max(reportedQuantity, observedQuantity + unmatchedItemQuantity);
            PotatoSalesHud.recordSale(receiptItems, fallbackQuantity, receiptAmount, receiptItemAmounts);
        }

        pruneRecentSales(now);
    }

    /** Returns only prices explicitly supplied by an item's server-provided tooltip. */
    private static Map<Item, Double> getServerProvidedItemAmounts(Map<Item, Integer> soldItems) {
        Map<Item, Double> itemAmounts = new java.util.IdentityHashMap<>();
        for (Map.Entry<Item, SalePriceCache.PriceQuote> entry : SalePriceCache.quoteBatch(soldItems).entrySet()) {
            SalePriceCache.PriceQuote quote = entry.getValue();
            if (entry.getKey() != null && quote != null && quote.serverProvided()) {
                itemAmounts.put(entry.getKey(), quote.batchAmount());
            }
        }
        return itemAmounts;
    }

    private static Item findItemByDisplayName(String itemName) {
        if (itemName == null || itemName.isBlank()) return null;
        return BuiltInRegistries.ITEM.stream()
            .filter(item -> new ItemStack(item).getHoverName().getString().equalsIgnoreCase(itemName))
            .findFirst()
            .orElse(null);
    }

    private static int parseQuantity(String value) {
        try {
            return Integer.parseInt(value.replace(",", ""));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static void pruneRecentSales(long now) {
        while (!RECENT_SALES.isEmpty() && now - RECENT_SALES.peekFirst().recordedAtMs > CROSS_SOURCE_DEDUPE_MS) {
            RECENT_SALES.removeFirst();
        }
    }

    private static int parseSoldQuantity(String text) {
        Matcher matcher = SOLD_QUANTITY_PATTERN.matcher(text);
        if (!matcher.find()) return 0;
        try {
            return Integer.parseInt(matcher.group(1).replace(",", ""));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static Double parseAmount(String numericPart, String suffix) {
        try {
            double amount = Double.parseDouble(numericPart.replace(",", ""));
            if (suffix != null) {
                amount *= switch (suffix.toUpperCase(Locale.ROOT)) {
                    case "K" -> 1_000.0D;
                    case "M" -> 1_000_000.0D;
                    case "B" -> 1_000_000_000.0D;
                    case "T" -> 1_000_000_000_000.0D;
                    default -> 1.0D;
                };
            }
            return Double.isFinite(amount) && amount > 0.0D ? amount : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String clean(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        return rawText.replaceAll("(?i)§[0-9A-FK-ORX]", "").replace('\n', ' ').trim();
    }

    private enum Source {
        TITLE,
        MESSAGE
    }

    private static final class PendingSale {
        private final double amount;
        private final long amountCents;
        private final Set<Source> sources;
        private final long receivedAtMs;
        private int reportedQuantity;
        private String soldItemName;
        private int ticksWaiting;

        private PendingSale(double amount, long amountCents, Source source, int reportedQuantity, String soldItemName, long receivedAtMs) {
            this.amount = amount;
            this.amountCents = amountCents;
            this.sources = EnumSet.of(source);
            this.reportedQuantity = reportedQuantity;
            this.soldItemName = soldItemName;
            this.receivedAtMs = receivedAtMs;
        }
    }

    private static final class RecentSale {
        private final long amountCents;
        private final Set<Source> sources;
        private final String soldItemName;
        private final long recordedAtMs;

        private RecentSale(long amountCents, Set<Source> sources, String soldItemName, long recordedAtMs) {
            this.amountCents = amountCents;
            this.sources = EnumSet.copyOf(sources);
            this.soldItemName = soldItemName;
            this.recordedAtMs = recordedAtMs;
        }
    }
}
