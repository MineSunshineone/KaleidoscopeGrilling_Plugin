package ict.minesunshineone.grilling.worldgen;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Predicate;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.generator.structure.Structure;

/** Read structure metadata through the generation region's bounded manager, never a live-world chunk lookup. */
final class NativeFortressBounds {
    private static final Class<?> REGION = type("net.minecraft.server.level.WorldGenRegion");
    private static final Method LEVEL = method(REGION, "getLevel");
    private static final Method MANAGER = method(REGION, "structureManager");
    private static final Method TO_NATIVE = method(type("org.bukkit.craftbukkit.generator.structure.CraftStructure"), "bukkitToMinecraft", Structure.class);
    private static final Class<?> STRUCTURE_MANAGER = type("net.minecraft.world.level.StructureManager");
    private static final Class<?> NMS_STRUCTURE = type("net.minecraft.world.level.levelgen.structure.Structure");
    private static final Method STARTS_INTS = optionalMethod(STRUCTURE_MANAGER, "startsForStructure", int.class, int.class, NMS_STRUCTURE);
    private static final Method STARTS_CHUNK_PRED = optionalMethod(STRUCTURE_MANAGER, "startsForStructure", type("net.minecraft.world.level.ChunkPos"), Predicate.class);
    private static final Constructor<?> CHUNK_POS_CTOR = constructor(type("net.minecraft.world.level.ChunkPos"), int.class, int.class);
    private static final Method BOUNDS = method(type("net.minecraft.world.level.levelgen.structure.StructureStart"), "getBoundingBox");
    private static final Class<?> BOX = type("net.minecraft.world.level.levelgen.structure.BoundingBox");
    private static final Method[] COORDINATES = {
            method(BOX, "minX"), method(BOX, "minY"), method(BOX, "minZ"),
            method(BOX, "maxX"), method(BOX, "maxY"), method(BOX, "maxZ")
    };

    record Capture(World world, FortressWartRules.Box bounds) { }

    private NativeFortressBounds() { }

    static void validate() {
        if (STARTS_INTS == null && STARTS_CHUNK_PRED == null) {
            throw new IllegalStateException("Missing StructureManager.startsForStructure overload");
        }
    }

    static Capture capture(Object region, int chunkX, int chunkZ, Key id) throws ReflectiveOperationException {
        if (!REGION.isInstance(region)) {
            return null;
        }
        World world = LevelProxy.INSTANCE.getWorld(LEVEL.invoke(region));
        if (world.getEnvironment() != World.Environment.NETHER) {
            return null;
        }
        Structure structure = Registry.STRUCTURE.get(NamespacedKey.fromString(id.asString()));
        if (structure == null) {
            return null;
        }
        Object nativeStructure = TO_NATIVE.invoke(null, structure);
        Object manager = MANAGER.invoke(region);
        List<?> starts;
        if (STARTS_INTS != null) {
            starts = (List<?>) STARTS_INTS.invoke(manager, chunkX, chunkZ, nativeStructure);
        } else {
            Object chunkPos = CHUNK_POS_CTOR.newInstance(chunkX, chunkZ);
            Predicate<Object> predicate = candidate -> candidate == nativeStructure;
            starts = (List<?>) STARTS_CHUNK_PRED.invoke(manager, chunkPos, predicate);
        }
        FortressWartRules.Box combined = null;
        for (Object start : starts) {
            Object box = BOUNDS.invoke(start);
            int[] values = new int[6];
            for (int i = 0; i < values.length; i++) {
                values[i] = (int) COORDINATES[i].invoke(box);
            }
            FortressWartRules.Box bounds = new FortressWartRules.Box(values[0], values[1], values[2], values[3], values[4], values[5]);
            if (bounds.maxX() < (chunkX << 4) || bounds.minX() > (chunkX << 4) + 15
                    || bounds.maxZ() < (chunkZ << 4) || bounds.minZ() > (chunkZ << 4) + 15) {
                continue;
            }
            combined = combined == null ? bounds : combined.union(bounds);
        }
        if (combined == null) {
            return null;
        }
        return new Capture(world, combined.clip(chunkX, chunkZ, world.getMinHeight(), world.getMaxHeight()));
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException("Missing native fortress type: " + name, error);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Missing native fortress method: " + name, error);
        }
    }

    private static Method optionalMethod(Class<?> owner, String name, Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Constructor<?> constructor(Class<?> owner, Class<?>... parameters) {
        try {
            return owner.getConstructor(parameters);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Missing native fortress constructor: " + owner.getName(), error);
        }
    }
}
