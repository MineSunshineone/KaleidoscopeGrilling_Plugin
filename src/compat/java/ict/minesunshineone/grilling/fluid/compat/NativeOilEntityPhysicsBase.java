package ict.minesunshineone.grilling.fluid.compat;

import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatcher;

/** Shared lifecycle, bridge injection, path-state binding, and cleanup for versioned oil entity physics. */
abstract class NativeOilEntityPhysicsBase implements NativeOilPhysicsHandle {
    static final String ENTITY = Entity.class.getName();
    static final String ITEM = ItemEntity.class.getName();
    static final String LIVING = LivingEntity.class.getName();
    static final String FLOAT = FloatGoal.class.getName();
    static final String WALK = WalkNodeEvaluator.class.getName();
    static final String PATH_CONTEXT = PathfindingContext.class.getName();
    static final String LIVING_BRIDGE = NativeOilLivingBridge.class.getName();
    static final String PATH_BRIDGE = NativeOilPathBridge.class.getName();

    protected final Class<?> bridge;
    protected final Class<?> itemBridge;
    protected final Class<?> livingBridge;
    protected final Class<?> motionBridge;
    protected final Class<?> pathBridge;
    private final Map<Object, Object> fluidTypes;
    private final NativeOilCommon.PathBound paths;
    private final NativeHookInstaller.InstalledHook hook;
    private final AtomicBoolean installed;
    private final AtomicBoolean active;
    private final AtomicBoolean failed;
    private final AtomicBoolean anyInOil;
    private final Set<UUID> inOil;
    private volatile boolean closed;

    protected NativeOilEntityPhysicsBase(
            String label,
            Map<Object, Object> fluidTypes,
            Class<?> entityBridgeClass,
            Class<?> itemBridgeClass,
            Class<?> motionBridgeClass,
            Record entityBound,
            Record itemBound,
            NativeOilCommon.LivingBound livingBound,
            Record motionBound,
            NativeOilCommon.PathBound paths,
            Set<String> targetNames,
            ElementMatcher<? super TypeDescription> typeMatcher,
            BiFunction<DynamicType.Builder<?>, String, DynamicType.Builder<?>> targetTransformer
    ) {
        this.fluidTypes = fluidTypes;
        this.paths = paths;
        try {
            ClassLoader serverLoader = Entity.class.getClassLoader();
            this.bridge = NativeHookInstaller.injectClass(serverLoader, entityBridgeClass);
            this.itemBridge = NativeHookInstaller.injectClass(serverLoader, itemBridgeClass);
            this.livingBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilLivingBridge.class);
            this.motionBridge = NativeHookInstaller.injectClass(serverLoader, motionBridgeClass);
            this.pathBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilPathBridge.class);
            this.installed = (AtomicBoolean) this.bridge.getField("installed").get(null);
            this.active = (AtomicBoolean) this.bridge.getField("active").get(null);
            this.failed = (AtomicBoolean) this.bridge.getField("failed").get(null);
            this.anyInOil = (AtomicBoolean) this.bridge.getField("anyInOil").get(null);
            @SuppressWarnings("unchecked")
            Set<UUID> trackedInOil = (Set<UUID>) this.bridge.getField("inOil").get(null);
            this.inOil = trackedInOil;
            if (!this.installed.compareAndSet(false, true)) {
                throw new IllegalStateException("Native oil entity hooks are already installed");
            }
            try {
                NativeOilCommon.publish(this.bridge, entityBound);
                NativeOilCommon.publish(this.itemBridge, itemBound);
                NativeOilCommon.publish(this.livingBridge, livingBound);
                NativeOilCommon.publish(this.motionBridge, motionBound);
                NativeOilCommon.publish(this.pathBridge, this.paths);
                for (Class<?> helper : List.of(this.itemBridge, this.livingBridge, this.motionBridge, this.pathBridge)) {
                    helper.getField("active").set(null, this.active);
                    helper.getField("failed").set(null, this.failed);
                }
                for (Class<?> helper : List.of(this.itemBridge, this.livingBridge, this.motionBridge)) {
                    helper.getField("anyInOil").set(null, this.anyInOil);
                    helper.getField("inOil").set(null, this.inOil);
                }
                this.inOil.clear();
                this.anyInOil.set(false);
                this.failed.set(false);
                this.active.set(false);
            } catch (ReflectiveOperationException error) {
                this.installed.set(false);
                throw error;
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind " + label + " native oil entity physics", error);
        }
        try {
            this.hook = NativeHookInstaller.retransform(
                    label + " native oil entity",
                    typeMatcher,
                    targetNames.size(),
                    (builder, type, loader, module, domain) -> targetTransformer.apply(builder, type.getName()));
        } catch (RuntimeException | Error error) {
            this.active.set(false);
            this.installed.set(false);
            throw error;
        }
    }

    protected abstract void clearBridgeFields() throws ReflectiveOperationException;

    protected abstract void cleanupEntityEntry(Object key, Object actor) throws Throwable;

    public static final class PathContextAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("cache") Object cache, @Advice.Argument(1) Object actor) {
            NativeOilPathBridge.context(cache, actor);
        }
    }

    @Override
    public synchronized void bindPathStates(Collection<?> values) {
        if (this.closed) {
            throw new IllegalStateException("Oil physics is closed");
        }
        Map<Object, Boolean> states = new IdentityHashMap<>();
        try {
            for (Object value : values) {
                if (!(value instanceof BlockState blockState)
                        || !this.fluidTypes.containsKey(blockState.getFluidState().getType().builtInRegistryHolder())
                        || states.put(blockState, true) != null) {
                    throw new IllegalArgumentException("Invalid or duplicate native oil path state");
                }
            }
            if (states.size() != 48) {
                throw new IllegalArgumentException("All 48 oil path states are required");
            }
            this.pathBridge.getField("states").set(null, Collections.unmodifiableMap(states));
            this.pathBridge.getMethod("invalidate").invoke(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind oil path states", error);
        }
    }

    @Override
    public synchronized void enabled(boolean value) {
        boolean next = value && !this.closed && !this.failed.get();
        this.active.set(next);
        if (!next) {
            this.inOil.clear();
            this.anyInOil.set(false);
        }
    }

    @Override
    public boolean ready() {
        return this.active.get() && !this.closed && !this.failed.get();
    }

    @Override
    public void forget(UUID id) {
        if (id != null && this.inOil.remove(id) && this.inOil.isEmpty()) {
            this.anyInOil.set(false);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.active.set(false);
        this.inOil.clear();
        this.anyInOil.set(false);
        RuntimeException failure = null;
        try {
            NativeOilCommon.clearPaths(this.pathBridge, this.paths);
        } catch (ReflectiveOperationException | RuntimeException error) {
            failure = new IllegalStateException("Cannot clear native oil path physics", error);
        }
        try {
            clearBridgeFields();
            Map<Object, WeakReference<Object>> touched = (Map<Object, WeakReference<Object>>) this.bridge.getMethod("drain").invoke(null);
            for (Map.Entry<Object, WeakReference<Object>> entry : touched.entrySet()) {
                try {
                    Object actor = entry.getValue().get();
                    if (actor == null) {
                        continue;
                    }
                    org.bukkit.entity.Entity entity = ((Entity) actor).getBukkitEntity();
                    Object key = entry.getKey();
                    Runnable clear = () -> {
                        try {
                            cleanupEntityEntry(key, actor);
                        } catch (Throwable error) {
                            throw new IllegalStateException("Cannot remove native oil entity state", error);
                        }
                    };
                    NativeOilCommon.runEntityCleanup(entity, clear);
                } catch (Throwable error) {
                    if (failure == null) {
                        failure = new IllegalStateException("Cannot clear native oil entity physics", error);
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
        } catch (Throwable error) {
            if (failure == null) {
                failure = new IllegalStateException("Cannot clear native oil entity physics", error);
            } else {
                failure.addSuppressed(error);
            }
        } finally {
            try {
                this.hook.close();
            } finally {
                this.installed.set(false);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
