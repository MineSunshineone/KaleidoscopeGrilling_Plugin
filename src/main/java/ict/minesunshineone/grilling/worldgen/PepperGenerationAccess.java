package ict.minesunshineone.grilling.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.level.levelgen.placement.SurfaceWaterDepthFilter;
import net.momirealms.craftengine.bukkit.plugin.injector.WorldStorageInjector;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.chunk.ChunkAccessProxy;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Reuse the actual 26.3 placement modifiers, feature placer and worldgen random source. */
final class PepperGenerationAccess {
    private PepperGenerationAccess() {
    }

    static boolean area(Object level, int x, int z) {
        if (!(level instanceof ServerLevel)) {
            return true;
        }
        World world = LevelProxy.INSTANCE.getWorld(level);
        for (int cx = (x - 1) >> 4; cx <= ((x + 1) >> 4); cx++) {
            for (int cz = (z - 1) >> 4; cz <= ((z + 1) >> 4); cz++) {
                if (!world.isChunkLoaded(cx, cz) || !Bukkit.isOwnedByCurrentRegion(world, cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    static int stage() {
        return GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object placed(Key id, int rarity, int depth, String heightmap, Key biomeTag) {
        Holder holder = (Holder) BukkitWorldManager.instance().configuredFeatureHolderById(id);
        if (holder == null && id.asString().equals(NativePepperTypes.FEATURE_ID)) {
            throw new IllegalStateException("Pepper configured feature datapack was not discovered; cold start required");
        }
        if (holder == null) {
            holder = Holder.direct((Feature) NativePepperTypes.feature(id.asString()));
        }
        Heightmap.Types height = Heightmap.Types.valueOf(heightmap);
        List<PlacementModifier> modifiers = List.of(
                RarityFilter.onAverageOnceEvery(rarity),
                InSquarePlacement.spread(),
                SurfaceWaterDepthFilter.forMaxDepth(depth),
                HeightmapPlacement.onHeightmap(height),
                (PlacementModifier) NativePepperTypes.filter(biomeTag.asString())
        );
        return new PlacedFeature(holder, modifiers);
    }

    static Object registeredPlaced(Key id) {
        Holder<?> holder = (Holder<?>) BukkitWorldManager.instance().placedFeatureHolderById(id);
        return holder == null ? null : holder.value();
    }

    static boolean contains(Object data, Object placed) {
        return placed != null && ((FeatureSorter.StepFeatureData) data).features().contains(placed);
    }

    static int featureCount(Object data) {
        return ((FeatureSorter.StepFeatureData) data).features().size();
    }

    static boolean place(Object placer, Object placed, Object random, Object origin) {
        return ((FeaturePlacer) placer).placeWithBiomeCheck((PlacedFeature) placed, (RandomSource) random, (BlockPos) origin);
    }

    static boolean readable(Object level, Object pos, int x, int z) {
        return !((LevelHeightAccessor) level).isOutsideBuildHeight((BlockPos) pos)
                && ((LevelReader) level).hasChunk(x >> 4, z >> 4);
    }

    static boolean writable(Object level, Object pos) {
        return ((WorldGenLevel) level).ensureCanWrite((BlockPos) pos);
    }

    static boolean tracked(Object level, int x, int y, int z, Map<Long, Object[]> chunks) {
        long key = ((long) (x >> 4) << 32) ^ ((z >> 4) & 0xffffffffL);
        Object[] sections = chunks.get(key);
        if (sections == null) {
            ChunkAccess chunk = ((LevelReader) level).getChunk(x >> 4, z >> 4, ChunkStatus.EMPTY, false);
            if (chunk == null) {
                return false;
            }
            sections = ChunkAccessProxy.INSTANCE.getSections(chunk);
            chunks.put(key, sections);
        }
        int index = ((LevelHeightAccessor) level).getSectionIndex(y);
        return index >= 0 && index < sections.length && WorldStorageInjector.isSectionInjected(sections[index]);
    }

    static boolean blockEntity(Object state) {
        return ((BlockBehaviour.BlockStateBase) state).hasBlockEntity();
    }

    static void generating(Object level, Supplier<String> label) {
        ((WorldGenLevel) level).setCurrentlyGenerating(label);
    }
}
