package de.tradeview.mixin;

import net.minecraft.world.RandomSequence;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RandomSequence.class)
public interface RandomSequenceAccessor {
    @Accessor("source") XoroshiroRandomSource tradeview$getSource();
}
