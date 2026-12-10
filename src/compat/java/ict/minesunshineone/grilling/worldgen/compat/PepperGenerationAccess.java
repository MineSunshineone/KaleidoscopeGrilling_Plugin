package ict.minesunshineone.grilling.worldgen.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.kaleidoscope.lib.compat.EntityClassResolver;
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
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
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

/** Multi-version (1.21.1-26.3) native placement modifiers, feature placer, and worldgen queries. */
public final class PepperGenerationAccess {
    private static final boolean HAS_FEATURE_PLACER = EntityClassResolver.resolveOptional(
            "net.minecraft.world.level.levelgen.placement.FeaturePlacer") != null;
    private static volatile MethodHandle legacyPlaceWithBiomeCheck;

    private PepperGenerationAccess() { }

    public static boolean area(Object level, int x, int z) {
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

    public static int stage() {
        return GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object placed(Key id, int rarity, int depth, String heightmap, Key biomeTag) {
        Holder holder = (Holder) BukkitWorldManager.instance().configuredFeatureHolderById(id);
        if (holder == null && id.asString().equals(NativePepperTypes.FEATURE_ID)) {
            if (NativePepperTypes.isInterfaceMode()) {
                throw new IllegalStateException("Pepper configured feature datapack was not discovered; cold start required");
            }
        }
        if (holder == null) {
            if (NativePepperTypes.isInterfaceMode()) {
                holder = Holder.direct((Feature) NativePepperTypes.feature(id.asString()));
            } else {
                holder = Holder.direct(createLegacyConfiguredFeature(NativePepperTypes.legacyFeatureInstance()));
            }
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

    private static Object createLegacyConfiguredFeature(Object feature) {
        try {
            Class<?> configuredClass = Class.forName("net.minecraft.world.level.levelgen.feature.ConfiguredFeature");
            Class<?> configClass = Class.forName("net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration");
            Class<?> noneClass = Class.forName("net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration");
            Object noneInstance = noneClass.getField("INSTANCE").get(null);
            Constructor<?> ctor = configuredClass.getConstructor(Feature.class, configClass);
            return ctor.newInstance(feature, noneInstance);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot create legacy ConfiguredFeature for pepper tree", error);
        }
    }

    public static Object registeredPlaced(Key id) {
        Holder<?> holder = (Holder<?>) BukkitWorldManager.instance().placedFeatureHolderById(id);
        return holder == null ? null : holder.value();
    }

    public static boolean contains(Object data, Object placed) {
        return placed != null && ((FeatureSorter.StepFeatureData) data).features().contains(placed);
    }

    public static int featureCount(Object data) {
        return ((FeatureSorter.StepFeatureData) data).features().size();
    }

    public static boolean place(Object level, Object placer, Object placed, Object random, Object origin) {
        if (HAS_FEATURE_PLACER) {
            return PepperPlacer26_3.place(placer, placed, random, origin);
        }
        try {
            MethodHandle handle = legacyPlaceWithBiomeCheck;
            if (handle == null) {
                handle = MethodHandles.publicLookup().unreflect(
                        PlacedFeature.class.getMethod("placeWithBiomeCheck", WorldGenLevel.class, ChunkGenerator.class, RandomSource.class, BlockPos.class)
                ).asType(MethodType.methodType(boolean.class, Object.class, Object.class, Object.class, Object.class, Object.class));
                legacyPlaceWithBiomeCheck = handle;
            }
            return (boolean) handle.invokeExact(placed, level, placer, random, origin);
        } catch (Throwable error) {
            if (error instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (error instanceof Error fatal) {
                throw fatal;
            }
            throw new IllegalStateException("Cannot place pepper feature on <26.3", error);
        }
    }

    public static boolean readable(Object level, Object pos, int x, int z) {
        return !((LevelHeightAccessor) level).isOutsideBuildHeight((BlockPos) pos)
                && ((LevelReader) level).hasChunk(x >> 4, z >> 4);
    }

    public static boolean writable(Object level, Object pos) {
        return ((WorldGenLevel) level).ensureCanWrite((BlockPos) pos);
    }

    public static boolean tracked(Object level, int x, int y, int z, Map<Long, Object[]> chunks) {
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

    public static boolean blockEntity(Object state) {
        return ((BlockBehaviour.BlockStateBase) state).hasBlockEntity();
    }

    public static void generating(Object level, Supplier<String> label) {
        ((WorldGenLevel) level).setCurrentlyGenerating(label);
    }
}
