package ict.minesunshineone.grilling.crop;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.util.RandomSourceProxy;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockStateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.Vec3Proxy;

/** Multi-version (1.21.1-26.3) cached native entry points preserving random stream and damage result. */
public final class PepperNative {
    private static final MethodHandle INT = method(RandomSourceProxy.CLASS, "nextInt",
            MethodType.methodType(int.class, Object.class, int.class), int.class);
    private static final MethodHandle FLOAT = method(RandomSourceProxy.CLASS, "nextFloat",
            MethodType.methodType(float.class, Object.class));
    private static final MethodHandle STUCK = method(EntityProxy.CLASS, "makeStuckInBlock",
            MethodType.methodType(void.class, Object.class, Object.class, Object.class), BlockStateProxy.CLASS, Vec3Proxy.CLASS);
    private static final MethodHandle SCHEDULE = resolveSchedule();
    private static final MethodHandle BERRY = method(type("net.minecraft.world.damagesource.DamageSources"), "sweetBerryBush",
            MethodType.methodType(Object.class, Object.class));
    private static final MethodHandle HURT_SERVER = optionalMethod(EntityProxy.CLASS, "hurtServer",
            MethodType.methodType(boolean.class, Object.class, Object.class, Object.class, float.class),
            type("net.minecraft.server.level.ServerLevel"), type("net.minecraft.world.damagesource.DamageSource"), float.class);
    private static final MethodHandle HURT_LEGACY = HURT_SERVER != null ? null : method(EntityProxy.CLASS, "hurt",
            MethodType.methodType(boolean.class, Object.class, Object.class, float.class),
            type("net.minecraft.world.damagesource.DamageSource"), float.class);
    private static final Object SLOW = Vec3Proxy.INSTANCE.newInstance(0.8, 0.75, 0.8);

    private PepperNative() { }

    public static int nextInt(Object random, int bound) {
        try {
            return (int) INT.invokeExact(random, bound);
        } catch (Throwable error) {
            throw failure("nextInt", error);
        }
    }

    public static float nextFloat(Object random) {
        try {
            return (float) FLOAT.invokeExact(random);
        } catch (Throwable error) {
            throw failure("nextFloat", error);
        }
    }

    public static void schedule(Object level, Object pos, Object block, int delay) {
        try {
            SCHEDULE.invokeExact(level, pos, block, delay);
        } catch (Throwable error) {
            throw failure("scheduleTick", error);
        }
    }

    public static void slow(Object entity, Object state) {
        try {
            STUCK.invokeExact(entity, state, SLOW);
        } catch (Throwable error) {
            throw failure("makeStuckInBlock", error);
        }
    }

    public static boolean sting(Object entity, Object level) {
        try {
            Object source = (Object) BERRY.invokeExact(EntityProxy.INSTANCE.damageSources(entity));
            if (HURT_SERVER != null) {
                return (boolean) HURT_SERVER.invokeExact(entity, level, source, 1.0f);
            }
            return (boolean) HURT_LEGACY.invokeExact(entity, source, 1.0f);
        } catch (Throwable error) {
            throw failure("hurt", error);
        }
    }

    private static MethodHandle resolveSchedule() {
        Class<?> blockClass = type("net.minecraft.world.level.block.Block");
        for (String owner : new String[]{"net.minecraft.world.level.ScheduledTickAccess", "net.minecraft.world.level.LevelAccessor"}) {
            try {
                Class<?> iface = Class.forName(owner);
                return MethodHandles.publicLookup()
                        .unreflect(iface.getMethod("scheduleTick", BlockPosProxy.CLASS, blockClass, int.class))
                        .asType(MethodType.methodType(void.class, Object.class, Object.class, Object.class, int.class));
            } catch (ReflectiveOperationException ignored) {
                // Try next version's owner interface
            }
        }
        throw new ExceptionInInitializerError("Cannot locate scheduleTick(BlockPos, Block, int)");
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static MethodHandle method(Class<?> owner, String name, MethodType signature, Class<?>... args) {
        try {
            return MethodHandles.publicLookup().unreflect(owner.getMethod(name, args)).asType(signature);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static MethodHandle optionalMethod(Class<?> owner, String name, MethodType signature, Class<?>... args) {
        try {
            return MethodHandles.publicLookup().unreflect(owner.getMethod(name, args)).asType(signature);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static IllegalStateException failure(String operation, Throwable error) {
        return new IllegalStateException("Native pepper operation failed: " + operation, error);
    }
}
