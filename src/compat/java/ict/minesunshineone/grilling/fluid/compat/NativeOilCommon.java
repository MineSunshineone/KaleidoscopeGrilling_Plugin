package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.kaleidoscope.lib.compat.IdentifierCompat;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/** Version-neutral (1.21.1-26.3) oil physics helpers: tags, living breathing, path cache, and cleanup. */
final class NativeOilCommon {
    record OilTags(Map<Object, Object> types, Object[] tags) { }

    record LivingBound(Map<Object, Object> types, Class<?> boatClass, MethodHandle boatUnderWater) { }

    record PathBound(MethodHandle entries) { }

    private NativeOilCommon() { }

    static OilTags createOilTags(Map<String, NativeOilRegistry.Pair> pairs) throws ReflectiveOperationException {
        if (!pairs.keySet().equals(Set.copyOf(NativeOilRegistry.IDS))) {
            throw new IllegalArgumentException("All native oil types are required");
        }
        Method createTag = TagKey.class.getMethod("create", ResourceKey.class, IdentifierCompat.nativeClass());
        Method getKey = net.minecraft.core.Registry.class.getMethod("getKey", Object.class);
        Map<Object, Object> values = new IdentityHashMap<>();
        List<Object> tags = new ArrayList<>();
        String generation = UUID.randomUUID().toString();
        for (String name : NativeOilRegistry.IDS) {
            NativeOilRegistry.Pair pair = pairs.get(name);
            if (pair == null || !(pair.source() instanceof Fluid sourceFluid) || !(pair.flowing() instanceof Fluid flowingFluid)) {
                throw new IllegalArgumentException("Missing native oil pair " + name);
            }
            if (!("kaleidoscope_grilling:" + name).equals(String.valueOf(getKey.invoke(BuiltInRegistries.FLUID, sourceFluid)))
                    || !("kaleidoscope_grilling:flowing_" + name).equals(String.valueOf(getKey.invoke(BuiltInRegistries.FLUID, flowingFluid)))) {
                throw new IllegalArgumentException("Wrong native oil registration " + name);
            }
            Object location = IdentifierCompat.parse("kaleidoscope_grilling:entity_" + name + "_" + generation);
            Object tag = createTag.invoke(null, Registries.FLUID, location);
            tags.add(tag);
            if (values.put(sourceFluid.builtInRegistryHolder(), tag) != null
                    || values.put(flowingFluid.builtInRegistryHolder(), tag) != null) {
                throw new IllegalArgumentException("Duplicate native oil object");
            }
        }
        return new OilTags(Collections.unmodifiableMap(values), tags.toArray());
    }

    static LivingBound resolveLiving(Map<Object, Object> types) throws ReflectiveOperationException {
        Class<?> boatClass = EntityClassResolver.abstractBoat();
        Method underWater = boatClass.getMethod("isUnderWater");
        MethodHandle boatHandle = MethodHandles.lookup().unreflect(underWater)
                .asType(MethodType.methodType(boolean.class, Object.class));
        return new LivingBound(types, boatClass, boatHandle);
    }

    static PathBound resolvePaths() throws ReflectiveOperationException {
        Field entries = PathTypeCache.class.getDeclaredField("pathTypes");
        entries.setAccessible(true);
        return new PathBound(
                MethodHandles.lookup().unreflectGetter(entries).asType(MethodType.methodType(Object.class, Object.class))
        );
    }

    static void publish(Class<?> bridge, Record bound) throws ReflectiveOperationException {
        for (RecordComponent component : bound.getClass().getRecordComponents()) {
            bridge.getField(component.getName()).set(null, component.getAccessor().invoke(bound));
        }
    }

    static void clearPathCache(PathBound paths, Object level, Object cache, boolean stopping) throws Throwable {
        // Folia's shutdown thread owns the regions but has no current regionized world data.
        if (stopping || ((ServerLevel) level).getPathTypeCache() == cache) {
            Arrays.fill((Object[]) (Object) paths.entries.invokeExact(cache), null);
        }
    }

    @SuppressWarnings("unchecked")
    static void clearPaths(Class<?> pathBridge, PathBound paths) throws ReflectiveOperationException {
        pathBridge.getField("states").set(null, Map.of());
        Map<Object, Object[]> touched = (Map<Object, Object[]>) pathBridge.getMethod("drain").invoke(null);
        RuntimeException failure = null;
        for (Map.Entry<Object, Object[]> entry : touched.entrySet()) {
            try {
                Object cache = entry.getKey();
                Object level = ((WeakReference<?>) entry.getValue()[1]).get();
                if (level == null) {
                    continue;
                }
                World world = ((Level) level).getWorld();
                int x = (Integer) entry.getValue()[2];
                int z = (Integer) entry.getValue()[3];
                Runnable clear = () -> {
                    try {
                        if (Bukkit.isOwnedByCurrentRegion(world, x, z) && world.isChunkLoaded(x, z)) {
                            clearPathCache(paths, level, cache, Bukkit.isStopping());
                        }
                    } catch (Throwable error) {
                        throw new IllegalStateException("Cannot clear native oil path cache", error);
                    }
                };
                if (Bukkit.isOwnedByCurrentRegion(world, x, z)) {
                    clear.run();
                } else {
                    Plugin schedulerOwner = schedulerPlugin();
                    if (schedulerOwner != null) {
                        SafeScheduler.runRegion(schedulerOwner, world, x, z, clear);
                    }
                }
            } catch (Throwable error) {
                if (failure == null) {
                    failure = new IllegalStateException("Cannot restore oil path caches", error);
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    static void runEntityCleanup(org.bukkit.entity.Entity entity, Runnable task) {
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            task.run();
            return;
        }
        Plugin schedulerOwner = schedulerPlugin();
        if (schedulerOwner != null) {
            SafeScheduler.runEntityOrNow(schedulerOwner, entity, task);
        }
    }

    private static Plugin schedulerPlugin() {
        Plugin grilling = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");
        if (grilling != null && grilling.isEnabled()) {
            return grilling;
        }
        Plugin craftEngine = Bukkit.getPluginManager().getPlugin("CraftEngine");
        return craftEngine != null && craftEngine.isEnabled() ? craftEngine : null;
    }
}
