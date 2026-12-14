package de.tradeview;

import de.tradeview.mixin.RandomSequenceAccessor;
import de.tradeview.mixin.RandomSequencesAccessor;
import de.tradeview.mixin.Xoroshiro128PlusPlusAccessor;
import de.tradeview.mixin.XoroshiroRandomSourceAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Unit;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.RandomSequences;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.item.trading.VillagerTrade;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/**
 * Read-only replica of the 26.2 data-driven villager trade-set generator.
 *
 * Every prediction receives a private copy of the named Xoroshiro sequence.
 * The live RandomSequences map and its RandomSource are only read, never advanced.
 */
public final class TradeSetPredictor {
    private static final int MAX_DUPLICATE_PICK_ATTEMPTS = 4096;

    private TradeSetPredictor() {}

    /**
     * Reads the live sequence's position without creating or advancing it. If the
     * sequence does not exist yet, derive its initial position in an isolated copy.
     */
    public static Optional<SequenceState> liveSequenceState(MinecraftServer server, Identifier sequenceId) {
        RandomSequences live = server.getRandomSequences();
        RandomSequence current = ((RandomSequencesAccessor) live).tradeview$getSequences().get(sequenceId);
        if (current != null) return sequenceState(current);

        RandomSequences isolated = new RandomSequences();
        RandomSequencesAccessor liveAccess = (RandomSequencesAccessor) live;
        isolated.setSeedDefaults(
            liveAccess.tradeview$getSalt(),
            liveAccess.tradeview$includesWorldSeed(),
            liveAccess.tradeview$includesSequenceId()
        );
        isolated.get(sequenceId, server.getWorldGenSettings().options().seed());
        RandomSequence initial = ((RandomSequencesAccessor) isolated).tradeview$getSequences().get(sequenceId);
        return initial == null ? Optional.empty() : sequenceState(initial);
    }

    private static Optional<SequenceState> sequenceState(RandomSequence sequence) {
        XoroshiroRandomSource source = ((RandomSequenceAccessor) sequence).tradeview$getSource();
        var generator = ((XoroshiroRandomSourceAccessor) source).tradeview$getGenerator();
        var state = (Xoroshiro128PlusPlusAccessor) generator;
        return Optional.of(new SequenceState(state.tradeview$getSeedLo(), state.tradeview$getSeedHi()));
    }

    public record SequenceState(long lo, long hi) {}

    /**
     * Copies one named sequence at its current position. If the sequence has not yet
     * been created, it is initialized in an isolated RandomSequences instance using
     * the world's actual sequence settings and seed.
     */
    public static Optional<RandomSource> copySequence(MinecraftServer server, Identifier sequenceId) {
        RandomSequences live = server.getRandomSequences();
        RandomSequencesAccessor liveAccess = (RandomSequencesAccessor) live;

        RandomSequences isolated = new RandomSequences();
        isolated.setSeedDefaults(
            liveAccess.tradeview$getSalt(),
            liveAccess.tradeview$includesWorldSeed(),
            liveAccess.tradeview$includesSequenceId()
        );

        RandomSequence current = liveAccess.tradeview$getSequences().get(sequenceId);
        if (current != null) {
            XoroshiroRandomSource source = ((RandomSequenceAccessor) current).tradeview$getSource();
            var generator = ((XoroshiroRandomSourceAccessor) source).tradeview$getGenerator();
            var state = (Xoroshiro128PlusPlusAccessor) generator;
            XoroshiroRandomSource clonedSource =
                new XoroshiroRandomSource(state.tradeview$getSeedLo(), state.tradeview$getSeedHi());
            ((RandomSequencesAccessor) isolated).tradeview$getSequences()
                .put(sequenceId, new RandomSequence(clonedSource));
        }

        // Calling get() only mutates the isolated copy. It returns the same dirty-marking
        // wrapper vanilla uses, but that wrapper belongs exclusively to this simulation.
        return Optional.of(isolated.get(sequenceId, server.getWorldGenSettings().options().seed()));
    }


    /** Simulates the next round for a profession-level trade set without advancing its live sequence. */
    public static Optional<MerchantOffers> predictNextRound(
        MinecraftServer server, ServerLevel level, Villager villager, ResourceKey<TradeSet> tradeSetKey
    ) {
        Optional<TradeSet> tradeSet = getTradeSet(server, tradeSetKey);
        if (tradeSet.isEmpty() || tradeSet.get().randomSequence().isEmpty()) return Optional.empty();
        Optional<RandomSource> random = copySequence(server, tradeSet.get().randomSequence().get());
        if (random.isEmpty()) return Optional.empty();
        return simulateRound(level, villager, tradeSet.get(), random.get());
    }

    /** Generates one future trade-set round using the supplied isolated random stream. */
    public static Optional<MerchantOffers> simulateRound(
        ServerLevel level, Villager villager, TradeSet tradeSet, RandomSource random
    ) {
        LootParams params = new LootParams.Builder(level)
            .withParameter(LootContextParams.ORIGIN, villager.position())
            .withParameter(LootContextParams.THIS_ENTITY, villager)
            .withParameter(LootContextParams.ADDITIONAL_COST_COMPONENT_ALLOWED, Unit.INSTANCE)
            .create(LootContextParamSets.VILLAGER_TRADE);

        LootContext context = new LootContext.Builder(params)
            .withOptionalRandomSource(random)
            .create(Optional.empty());

        int wanted = tradeSet.calculateNumberOfTrades(context);
        MerchantOffers offers = new MerchantOffers();
        if (wanted <= 0) return Optional.of(offers);

        HolderSet<VillagerTrade> pool = tradeSet.getTrades();
        if (tradeSet.allowDuplicates()) {
            int found = 0;
            int attempts = 0;
            int maxAttempts = Math.min(MAX_DUPLICATE_PICK_ATTEMPTS, Math.max(64, wanted * 64));
            while (found < wanted && attempts < maxAttempts) {
                attempts++;
                Optional<Holder<VillagerTrade>> picked = pool.getRandomElement(context.getRandom());
                if (picked.isEmpty()) break;
                MerchantOffer offer = picked.get().value().getOffer(context);
                if (offer != null) {
                    offers.add(offer);
                    found++;
                }
            }
            // Vanilla's allow_duplicates path has no failure escape for predicates that
            // always reject a trade. Refuse an incomplete forecast rather than hang the server.
            if (found < wanted && attempts >= maxAttempts) return Optional.empty();
            return Optional.of(offers);
        }

        List<Holder<VillagerTrade>> remaining = new ArrayList<>();
        for (Holder<VillagerTrade> trade : pool) remaining.add(trade);

        int found = 0;
        while (found < wanted && !remaining.isEmpty()) {
            Holder<VillagerTrade> picked = remaining.remove(context.getRandom().nextInt(remaining.size()));
            MerchantOffer offer = picked.value().getOffer(context);
            if (offer != null) {
                offers.add(offer);
                found++;
            }
        }
        return Optional.of(offers);
    }

    /** Finds the trade-set resource for a villager profession and level. */
    public static Optional<TradeSet> getTradeSet(MinecraftServer server, ResourceKey<TradeSet> key) {
        return server.registryAccess().lookupOrThrow(Registries.TRADE_SET).getOptional(key);
    }

    /** Identifies a stored enchanted-book offer that satisfies the requested level and price. */
    public static Optional<Match> findBook(
        MerchantOffers offers,
        net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
        int requestedLevel,
        int maxPrice,
        boolean minimumLevel
    ) {
        for (MerchantOffer offer : offers) {
            if (!offer.getResult().is(Items.ENCHANTED_BOOK)) continue;
            var stored = offer.getResult().get(DataComponents.STORED_ENCHANTMENTS);
            int level = stored == null ? 0 : stored.getLevel(enchantment);
            boolean levelMatches = minimumLevel ? level >= requestedLevel : level == requestedLevel;
            int price = offer.getBaseCostA().getCount();
            if (level > 0 && levelMatches && (maxPrice < 0 || price <= maxPrice))
                return Optional.of(new Match(level, price));
        }
        return Optional.empty();
    }

    public record Match(int level, int basePrice) {}
}
