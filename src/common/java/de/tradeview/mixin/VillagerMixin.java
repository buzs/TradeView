package de.tradeview.mixin;

import de.tradeview.PreviewVillager;
import de.tradeview.TradeSetPredictor;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Presents future villager trades as forecasts. All RNG draws happen on isolated
 * sequence copies; actual vanilla updateTrades remains responsible for real unlocks.
 */
@Mixin(Villager.class)
public abstract class VillagerMixin extends AbstractVillager implements PreviewVillager {
    @Unique private int tradeview$version;
    @Unique private boolean tradeview$predicting;

    @Shadow public abstract VillagerData getVillagerData();
    @Shadow public abstract void setVillagerData(VillagerData data);

    protected VillagerMixin(EntityType<? extends AbstractVillager> type, Level level) {
        super(type, level);
    }

    @Override public int tradeview$revision() {
        return tradeview$version;
    }

    @Override public Map<Integer, MerchantOffers> tradeview$preview() {
        if (!(level() instanceof ServerLevel serverLevel) || tradeview$predicting) return Map.of();

        VillagerData original = getVillagerData();
        if (original.level() >= 5) return Map.of();

        Map<Integer, MerchantOffers> predicted = new TreeMap<>();
        tradeview$predicting = true;
        try {
            for (int targetLevel = original.level() + 1; targetLevel <= 5; targetLevel++) {
                ResourceKey<TradeSet> tradeSetKey = original.profession().value().getTrades(targetLevel);
                if (tradeSetKey == null) continue;

                // Vanilla's trade predicates receive THIS_ENTITY. Temporarily expose the
                // target level during synchronous simulation, then restore it in finally.
                setVillagerData(original.withLevel(targetLevel));
                var offers = TradeSetPredictor.predictNextRound(serverLevel.getServer(), serverLevel,
                    (Villager) (Object) this, tradeSetKey);
                if (offers.isPresent()) predicted.put(targetLevel, offers.get());
            }
        } finally {
            setVillagerData(original);
            tradeview$predicting = false;
        }
        return Map.copyOf(predicted);
    }

    /** Prices in the forecast are base prices; player discounts apply only to real trades. */
    @Override public Map<Integer, MerchantOffers> tradeview$preview(Player player) {
        return tradeview$preview();
    }

    @Inject(method = "setOffers", at = @At("HEAD"))
    private void tradeview$offersReplaced(MerchantOffers offers, CallbackInfo ci) {
        if (!tradeview$predicting) tradeview$version++;
    }

    @Inject(method = "setVillagerData", at = @At("HEAD"))
    private void tradeview$professionChanged(VillagerData data, CallbackInfo ci) {
        if (tradeview$predicting) return;
        VillagerData old = getVillagerData();
        if (!old.profession().equals(data.profession()) || !old.type().equals(data.type())) {
            tradeview$version++;
        }
    }
}
