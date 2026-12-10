package ict.minesunshineone.grilling.worldgen.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** Isolated MC >=26.3 FeaturePlacer caller so <26.3 never links FeaturePlacer. */
final class PepperPlacer26_3 {
    private PepperPlacer26_3() { }

    static boolean place(Object placer, Object placed, Object random, Object origin) {
        return ((FeaturePlacer) placer).placeWithBiomeCheck((PlacedFeature) placed, (RandomSource) random, (BlockPos) origin);
    }
}
