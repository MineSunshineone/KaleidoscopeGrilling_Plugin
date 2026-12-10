package ict.minesunshineone.grilling.worldgen.compat;

import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Same configured-holder lookup and random sequence as the installed Paper decoration loop. */
public final class NativeFeatureSeeds {
    private static final MethodHandle LEVEL = method("net.minecraft.world.level.WorldGenLevel", "getMinecraftWorld", Object.class);
    private static final MethodHandle CONFIG = method("net.minecraft.server.level.ServerLevel", "paperConfig", Object.class);
    private static final MethodHandle SEEDS = field("io.papermc.paper.configuration.WorldConfiguration", "featureSeeds");
    private static final MethodHandle VALUES = field("io.papermc.paper.configuration.WorldConfiguration$FeatureSeeds", "features");
    private static final MethodHandle FEATURE = method("net.minecraft.world.level.levelgen.placement.PlacedFeature", "feature", Object.class);
    private static final MethodHandle X = method("net.minecraft.core.BlockPos", "getX", int.class);
    private static final MethodHandle Z = method("net.minecraft.core.BlockPos", "getZ", int.class);
    private static final MethodHandle DECORATION = nativeMethod("setDecorationSeed", long.class, long.class, int.class, int.class);
    private static final MethodHandle FEATURE_SEED = nativeMethod("setFeatureSeed", void.class, long.class, int.class, int.class);

    private NativeFeatureSeeds() { }

    public static void seed(Object level, Object placed, Object random, Object origin, long normal, int index, int step) {
        try {
            Object world = LEVEL.invokeExact(level);
            Object config = CONFIG.invokeExact(world);
            Object seeds = SEEDS.invokeExact(config);
            Object values = VALUES.invokeExact(seeds);
            Object holder = FEATURE.invokeExact(placed);
            apply((Reference2LongMap<?>) values, holder, random, (int) X.invokeExact(origin), (int) Z.invokeExact(origin), normal, index, step);
        } catch (Throwable error) {
            throw failure(error);
        }
    }

    static void apply(Reference2LongMap<?> seeds, Object holder, Object random, int x, int z, long normal, int index, int step) {
        try {
            long configured = seeds.getLong(holder);
            long population = configured == -1 ? normal : (long) DECORATION.invokeExact(random, configured, x, z);
            FEATURE_SEED.invokeExact(random, population, index, step);
        } catch (Throwable error) {
            throw failure(error);
        }
    }

    private static MethodHandle nativeMethod(String name, Class<?> result, Class<?>... args) {
        try {
            return MethodHandles.publicLookup()
                    .unreflect(Class.forName("net.minecraft.world.level.levelgen.WorldgenRandom").getMethod(name, args))
                    .asType(MethodType.methodType(result, Object.class, args));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static MethodHandle method(String owner, String name, Class<?> result) {
        try {
            return MethodHandles.publicLookup()
                    .unreflect(Class.forName(owner).getMethod(name))
                    .asType(MethodType.methodType(result, Object.class));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static MethodHandle field(String owner, String name) {
        try {
            return MethodHandles.publicLookup()
                    .unreflectGetter(Class.forName(owner).getField(name))
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static RuntimeException failure(Throwable error) {
        return error instanceof RuntimeException value ? value : new IllegalStateException("Native pepper feature seed failed", error);
    }
}
