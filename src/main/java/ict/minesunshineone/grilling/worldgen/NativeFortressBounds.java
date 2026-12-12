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
    private static final Class<?> REGION = optionalType("net.minecraft.server.level.WorldGenRegion");
    private static final Class<?> SERVER_LEVEL = optionalType("net.minecraft.server.level.ServerLevel");
    private static final Method LEVEL = optionalMethod(REGION, "getLevel");
    private static final Method REGION_STRUCTURE_MANAGER = optionalMethod(REGION, "structureManager");
    private static final Class<?> STRUCTURE_MANAGER = optionalType("net.minecraft.world.level.StructureManager");
    private static final Method LEVEL_STRUCTURE_MANAGER = optionalMethod(SERVER_LEVEL, "structureManager");
    private static final Method FOR_WORLD_GEN_REGION = optionalMethod(STRUCTURE_MANAGER, "forWorldGenRegion", REGION);
    private static final Method TO_NATIVE = optionalMethod(optionalType("org.bukkit.craftbukkit.generator.structure.CraftStructure"), "bukkitToMinecraft", Structure.class);
    private static final Class<?> NMS_STRUCTURE = optionalType("net.minecraft.world.level.levelgen.structure.Structure");
    private static final Method STARTS_INTS = optionalMethod(STRUCTURE_MANAGER, "startsForStructure", int.class, int.class, NMS_STRUCTURE);
    private static final Method STARTS_INTS_PRED = optionalMethod(STRUCTURE_MANAGER, "startsForStructure", int.class, int.class, Predicate.class);
    private static final Class<?> CHUNK_POS = optionalType("net.minecraft.world.level.ChunkPos");
    private static final Method STARTS_CHUNK_PRED = optionalMethod(STRUCTURE_MANAGER, "startsForStructure", CHUNK_POS, Predicate.class);
    private static final Constructor<?> CHUNK_POS_CTOR = optionalConstructor(CHUNK_POS, int.class, int.class);
    private static final Method BOUNDS = optionalMethod(optionalType("net.minecraft.world.level.levelgen.structure.StructureStart"), "getBoundingBox");
    private static final Class<?> BOX = optionalType("net.minecraft.world.level.levelgen.structure.BoundingBox");
    private static final Method[] COORDINATES = {
            optionalMethod(BOX, "minX"), optionalMethod(BOX, "minY"), optionalMethod(BOX, "minZ"),
            optionalMethod(BOX, "maxX"), optionalMethod(BOX, "maxY"), optionalMethod(BOX, "maxZ")
    };
    private static final String UNAVAILABLE_REASON = detectUnavailableReason();

    record Capture(World world, FortressWartRules.Box bounds) { }

    private NativeFortressBounds() { }

    static boolean isAvailable() {
        return UNAVAILABLE_REASON == null;
    }

    static String unavailableReason() {
        return UNAVAILABLE_REASON;
    }

    static Capture capture(Object region, int chunkX, int chunkZ, Key id) throws ReflectiveOperationException {
        if (!isAvailable() || !REGION.isInstance(region)) {
            return null;
        }
        Object level = LEVEL.invoke(region);
        World world = LevelProxy.INSTANCE.getWorld(level);
        if (world.getEnvironment() != World.Environment.NETHER) {
            return null;
        }
        Structure structure = Registry.STRUCTURE.get(NamespacedKey.fromString(id.asString()));
        if (structure == null) {
            return null;
        }
        Object nativeStructure = TO_NATIVE.invoke(null, structure);
        Object manager = resolveStructureManager(region, level);
        List<?> starts;
        if (STARTS_INTS != null) {
            starts = (List<?>) STARTS_INTS.invoke(manager, chunkX, chunkZ, nativeStructure);
        } else if (STARTS_INTS_PRED != null) {
            Predicate<Object> predicate = candidate -> candidate == nativeStructure;
            starts = (List<?>) STARTS_INTS_PRED.invoke(manager, chunkX, chunkZ, predicate);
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

    private static Object resolveStructureManager(Object region, Object level) throws ReflectiveOperationException {
        if (REGION_STRUCTURE_MANAGER != null) {
            return REGION_STRUCTURE_MANAGER.invoke(region);
        }
        return FOR_WORLD_GEN_REGION.invoke(LEVEL_STRUCTURE_MANAGER.invoke(level), region);
    }

    private static String detectUnavailableReason() {
        if (REGION == null || LEVEL == null) {
            return "missing WorldGenRegion.getLevel";
        }
        if (STRUCTURE_MANAGER == null) {
            return "missing StructureManager";
        }
        if (REGION_STRUCTURE_MANAGER == null && (LEVEL_STRUCTURE_MANAGER == null || FOR_WORLD_GEN_REGION == null)) {
            return "missing WorldGenRegion.structureManager() and ServerLevel.structureManager().forWorldGenRegion(WorldGenRegion)";
        }
        if (TO_NATIVE == null || NMS_STRUCTURE == null) {
            return "missing CraftStructure.bukkitToMinecraft";
        }
        if (STARTS_INTS == null && STARTS_INTS_PRED == null && (STARTS_CHUNK_PRED == null || CHUNK_POS_CTOR == null)) {
            return "missing StructureManager.startsForStructure overload";
        }
        if (BOUNDS == null || BOX == null) {
            return "missing StructureStart.getBoundingBox";
        }
        for (Method coordinate : COORDINATES) {
            if (coordinate == null) {
                return "missing BoundingBox coordinate accessor";
            }
        }
        return null;
    }

    private static Class<?> optionalType(String name) {
        try {
            return Class.forName(name, false, NativeFortressBounds.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    private static Method optionalMethod(Class<?> owner, String name, Class<?>... parameters) {
        if (owner == null) {
            return null;
        }
        for (Class<?> parameter : parameters) {
            if (parameter == null) {
                return null;
            }
        }
        try {
            return owner.getMethod(name, parameters);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Constructor<?> optionalConstructor(Class<?> owner, Class<?>... parameters) {
        if (owner == null) {
            return null;
        }
        for (Class<?> parameter : parameters) {
            if (parameter == null) {
                return null;
            }
        }
        try {
            return owner.getConstructor(parameters);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}
