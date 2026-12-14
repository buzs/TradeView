package de.tradeview;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.TradeSet;

/**
 * Read-only enchanted-book prediction. Every job advances an isolated copy of the
 * villager profession's named random sequence; it never rerolls or writes to a villager.
 */
public final class TradeFindServer {
    static final int HARD_MAX_REROLLS = 10000;
    private static final long BUDGET_NANOS = 8_000_000L;

    private static final class Prediction {
        final AbstractContainerMenu menu;
        final Villager villager;
        final Holder<Enchantment> enchantment;
        final TradeSet tradeSet;
        final RandomSource random;
        final net.minecraft.resources.Identifier sequenceId;
        final Optional<TradeSetPredictor.SequenceState> startingSequenceState;
        final int requestedLevel;
        final int maxRerolls;
        final int maxPrice;
        final boolean minimumLevel;
        int rolls;

        Prediction(AbstractContainerMenu menu, Villager villager, Holder<Enchantment> enchantment,
                   TradeSet tradeSet, RandomSource random, net.minecraft.resources.Identifier sequenceId,
                   Optional<TradeSetPredictor.SequenceState> startingSequenceState, int requestedLevel,
                   int maxRerolls, int maxPrice, boolean minimumLevel) {
            this.menu = menu;
            this.villager = villager;
            this.enchantment = enchantment;
            this.tradeSet = tradeSet;
            this.random = random;
            this.sequenceId = sequenceId;
            this.startingSequenceState = startingSequenceState;
            this.requestedLevel = requestedLevel;
            this.maxRerolls = maxRerolls;
            this.maxPrice = maxPrice;
            this.minimumLevel = minimumLevel;
        }
    }

    private record Match(int bookLevel, int price) {}

    private static final Map<ServerPlayer, Prediction> predictions = new WeakHashMap<>();

    private TradeFindServer() {}

    public static void request(MinecraftServer server, ServerPlayer player, TradeFindRequest request) {
        if (request.level() <= 0) {
            if (predictions.remove(player) != null)
                player.sendSystemMessage(Component.translatable("tradeview.find.cancelled"));
            return;
        }

        Villager villager = TradeRerollServer.trader(player, request.containerId());
        if (villager == null) return;

        Optional<? extends Holder<Enchantment>> enchantment =
            server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .get(ResourceKey.create(Registries.ENCHANTMENT, request.enchantment()));
        if (enchantment.isEmpty()) {
            player.sendSystemMessage(Component.translatable("tradeview.find.unknown", request.enchantment().toString()));
            return;
        }

        Holder<Enchantment> holder = enchantment.get();
        if (request.level() > holder.value().getMaxLevel()) {
            player.sendSystemMessage(Component.translatable("tradeview.find.tooHigh",
                Enchantment.getFullname(holder, 1), holder.value().getMaxLevel()));
            return;
        }

        var data = villager.getVillagerData();
        ResourceKey<TradeSet> tradeSetKey = data.profession().value().getTrades(data.level());
        if (tradeSetKey == null) {
            player.sendSystemMessage(Component.translatable("tradeview.find.noTradeSet"));
            return;
        }

        Optional<TradeSet> tradeSet = TradeSetPredictor.getTradeSet(server, tradeSetKey);
        if (tradeSet.isEmpty()) {
            player.sendSystemMessage(Component.translatable("tradeview.find.noTradeSet"));
            return;
        }

        Optional<net.minecraft.resources.Identifier> sequenceId = tradeSet.get().randomSequence();
        if (sequenceId.isEmpty()) {
            player.sendSystemMessage(Component.translatable("tradeview.find.notDeterministic"));
            return;
        }

        Optional<TradeSetPredictor.SequenceState> startingSequenceState =
            TradeSetPredictor.liveSequenceState(server, sequenceId.get());
        Optional<RandomSource> random = TradeSetPredictor.copySequence(server, sequenceId.get());
        if (random.isEmpty()) {
            player.sendSystemMessage(Component.translatable("tradeview.find.snapshotFailed"));
            return;
        }

        int maxRerolls = Math.clamp(request.maxRerolls(), 1, HARD_MAX_REROLLS);
        int maxPrice = request.maxPrice() < 0 ? -1 : Math.clamp(request.maxPrice(), 1, 64);
        predictions.put(player, new Prediction(player.containerMenu, villager, holder, tradeSet.get(),
            random.get(), sequenceId.get(), startingSequenceState, request.level(),
            maxRerolls, maxPrice, request.minimumLevel()));
        player.sendSystemMessage(Component.translatable("tradeview.find.started",
            Enchantment.getFullname(holder, request.level())));
    }

    public static void disconnect(ServerPlayer player) { predictions.remove(player); }
    public static void stop() { predictions.clear(); }

    public static void tick(MinecraftServer server) {
        if (predictions.isEmpty()) return;

        for (Iterator<Map.Entry<ServerPlayer, Prediction>> it = predictions.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            ServerPlayer player = entry.getKey();
            Prediction prediction = entry.getValue();

            if (player.hasDisconnected()) {
                it.remove();
                continue;
            }
            if (!TradeSetPredictor.liveSequenceState(server, prediction.sequenceId)
                .equals(prediction.startingSequenceState)) {
                it.remove();
                player.sendOverlayMessage(Component.empty());
                player.sendSystemMessage(Component.translatable("tradeview.find.stale"));
                continue;
            }
            if (player.containerMenu != prediction.menu || prediction.villager.isRemoved()
                || prediction.villager.getTradingPlayer() != player) {
                it.remove();
                player.sendOverlayMessage(Component.empty());
                player.sendSystemMessage(Component.translatable("tradeview.find.closed",
                    Enchantment.getFullname(prediction.enchantment, prediction.requestedLevel)));
                continue;
            }

            Component result = step(server, prediction, System.nanoTime() + BUDGET_NANOS);
            if (result == null) {
                if (server.getTickCount() % 10 == 0) {
                    player.sendOverlayMessage(Component.translatable("tradeview.find.progress",
                        Enchantment.getFullname(prediction.enchantment, prediction.requestedLevel),
                        prediction.rolls, prediction.maxRerolls));
                }
                continue;
            }

            it.remove();
            player.sendOverlayMessage(Component.empty());
            player.sendSystemMessage(result);
        }
    }

    /** Returns null while more isolated simulation work remains. */
    private static Component step(MinecraftServer server, Prediction prediction, long deadline) {
        while (true) {
            if (System.nanoTime() > deadline) return null;

            Optional<MerchantOffers> offers = TradeSetPredictor.simulateRound(
                (net.minecraft.server.level.ServerLevel) prediction.villager.level(),
                prediction.villager, prediction.tradeSet, prediction.random);
            if (offers.isEmpty()) {
                return Component.translatable("tradeview.find.simulationUnsupported",
                    Enchantment.getFullname(prediction.enchantment, prediction.requestedLevel));
            }

            prediction.rolls++;
            Match match = locate(offers.get(), prediction);
            if (match != null) {
                return Component.translatable("tradeview.find.predicted",
                    Enchantment.getFullname(prediction.enchantment, match.bookLevel()),
                    prediction.rolls, match.price());
            }
            if (prediction.rolls >= prediction.maxRerolls) {
                return Component.translatable("tradeview.find.limit",
                    Enchantment.getFullname(prediction.enchantment, prediction.requestedLevel),
                    prediction.maxRerolls);
            }
        }
    }

    private static Match locate(MerchantOffers offers, Prediction prediction) {
        for (MerchantOffer offer : offers) {
            if (!offer.getResult().is(Items.ENCHANTED_BOOK)) continue;
            var stored = offer.getResult().get(DataComponents.STORED_ENCHANTMENTS);
            int found = stored == null ? 0 : stored.getLevel(prediction.enchantment);
            boolean levelMatches = prediction.minimumLevel
                ? found >= prediction.requestedLevel : found == prediction.requestedLevel;
            int price = offer.getBaseCostA().getCount();
            if (found > 0 && levelMatches && (prediction.maxPrice < 0 || price <= prediction.maxPrice))
                return new Match(found, price);
        }
        return null;
    }
}
