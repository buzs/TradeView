package de.tradeview.client;

import de.tradeview.TradeFindRequest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.enchantment.Enchantment;

/** Client-side bridge for the configurable enchanted-book finder. */
public final class TradeFindClient {
    static final long PENDING_TIMEOUT_NANOS = 60_000_000_000L;
    private record Target(Identifier enchantment, int level, Component name, long expiresAt,
                          int maxRerolls, int maxPrice, boolean minimumLevel) {}
    private static Target pending;
    

    private TradeFindClient() {}

    public static void screenInitialized(Screen screen) {
        if (pending == null || !(screen instanceof MerchantScreen)
            || !(screen instanceof TradeRerollScreen trade)) return;
        Target target = pending;
        pending = null;
        trade.tradeview$find(target.enchantment(), target.level(), target.maxRerolls(),
            target.maxPrice(), target.minimumLevel());
    }

    public static void tick(Minecraft client) {
        Target target = pending;
        if (target == null || System.nanoTime() - target.expiresAt() < 0) return;
        pending = null;
        if (client.player != null)
            client.player.sendSystemMessage(Component.translatable("tradeview.find.timeout", target.name()));
    }

    public static void disconnect() { pending = null; }
    public static boolean isPending() { return pending != null; }
    public static int maxRerolls() { return TradeViewConfig.finderMaxRerolls(); }
    public static int maxPrice() { return TradeViewConfig.finderMaxPrice(); }
    public static boolean minimumLevel() { return TradeViewConfig.finderMinimumLevel(); }
    public static void setMinimumLevel(boolean value) {
        TradeViewConfig.setFinderOptions(maxRerolls(), maxPrice(), value);
    }

    public static void setMaxRerolls(int value) { TradeViewConfig.setFinderOptions(value, maxPrice(), minimumLevel()); }
    public static void setMaxPrice(int value) { TradeViewConfig.setFinderOptions(maxRerolls(), value, minimumLevel()); }
    public static void setMinimumLevel(boolean value) { TradeViewConfig.setFinderOptions(maxRerolls(), maxPrice(), value); }

    public static Component start(Holder.Reference<Enchantment> enchantment, int level) {
        if (!TradeViewConfig.isEnabled()) return Component.translatable("tradeview.find.disabled");
        if (!TradeViewClientNetwork.canSend(TradeFindRequest.TYPE))
            return Component.translatable("tradeview.find.unavailable");
        int max = enchantment.value().getMaxLevel();
        if (level > max)
            return Component.translatable("tradeview.find.tooHigh", Enchantment.getFullname(enchantment, 1), max);
        Component name = Enchantment.getFullname(enchantment, level);
        pending = new Target(enchantment.key().identifier(), level, name,
            System.nanoTime() + PENDING_TIMEOUT_NANOS, maxRerolls(), maxPrice(), minimumLevel());
        Component message = Component.translatable("tradeview.find.pending", name);
        return enchantment.is(EnchantmentTags.TRADEABLE) ? message
            : message.copy().append("\n").append(Component.translatable("tradeview.find.notTradeable", name));
    }

    public static Component stop() {
        pending = null;
        if (TradeViewClientNetwork.canSend(TradeFindRequest.TYPE))
            TradeViewClientNetwork.send(TradeFindRequest.stop());
        return Component.translatable("tradeview.find.cancelled");
    }
}
