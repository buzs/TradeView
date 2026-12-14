package de.tradeview.mixin;

import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.RandomSequences;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RandomSequences.class)
public interface RandomSequencesAccessor {
    @Accessor("salt") int tradeview$getSalt();
    @Accessor("includeWorldSeed") boolean tradeview$includesWorldSeed();
    @Accessor("includeSequenceId") boolean tradeview$includesSequenceId();
    @Accessor("sequences") Map<Identifier, RandomSequence> tradeview$getSequences();
}
