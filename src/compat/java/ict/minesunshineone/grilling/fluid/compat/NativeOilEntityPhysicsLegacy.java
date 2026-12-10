package ict.minesunshineone.grilling.fluid.compat;

import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 1.21.1-26.2 oil entity physics using Entity.fluidHeight & fluidOnEyes (zero 26.3-only links). */
public final class NativeOilEntityPhysicsLegacy implements NativeOilPhysicsHandle {
    static final String ENTITY = Entity.class.getName();
    static final String ITEM = ItemEntity.class.getName();
    static final String LIVING = LivingEntity.class.getName();
    static final String FLOAT = FloatGoal.class.getName();
    static final String WALK = WalkNodeEvaluator.class.getName();
    static final String PATH_CONTEXT = PathfindingContext.class.getName();
    static final String BRIDGE = NativeOilEntityBridgeLegacy.class.getName();
    static final String ITEM_BRIDGE = NativeOilItemBridgeLegacy.class.getName();
    static final String LIVING_BRIDGE = NativeOilLivingBridge.class.getName();
    static final String MOTION_BRIDGE = NativeOilMotionBridgeLegacy.class.getName();
    static final String PATH_BRIDGE = NativeOilPathBridge.class.getName();

    record Bound(
            Map<Object, Object> types,
            Object[] tags,
            MethodHandle fluidHeight,
            MethodHandle fluidOnEyes,
            boolean fallDistanceIsFloat,
            MethodHandle fallDistanceGetFloat,
            MethodHandle fallDistanceSetFloat,
            MethodHandle fallDistanceGetDouble,
            MethodHandle fallDistanceSetDouble,
            Class<?> boatClass,
            MethodHandle boatUnderWater
    ) { }

    record ItemBound(
            Map<Object, Object> types,
            Set<Object> oils,
            MethodHandle fluidHeight,
            MethodHandle buoyancy
    ) { }

    record MotionBound(
            Map<Object, Object> types,
            Set<Object> oils,
            MethodHandle fluidHeight,
            MethodHandle fluidOnEyes,
            MethodHandle nativeJump
    ) { }

    private final Class<?> bridge;
    private final Class<?> itemBridge;
    private final Class<?> livingBridge;
    private final Class<?> motionBridge;
    private final Class<?> pathBridge;
    private final Bound bound;
    private final NativeOilCommon.PathBound paths;
    private final boolean hasTravelInFluid;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final AtomicBoolean installed;
    private final AtomicBoolean active;
    private final AtomicBoolean failed;
    private final AtomicBoolean anyInOil;
    private final Set<java.util.UUID> inOil;
    private volatile boolean closed;

    private static Bound resolve(Map<String, NativeOilRegistry.Pair> pairs, NativeOilCommon.LivingBound living)
            throws ReflectiveOperationException {
        NativeOilCommon.OilTags oilTags = NativeOilCommon.createOilTags(pairs);
        Entity.class.getDeclaredMethod("updateInWaterStateAndDoFluidPushing");
        Entity.class.getDeclaredMethod("updateFluidOnEyes");
        Field fluidHeightField = Entity.class.getDeclaredField("fluidHeight");
        Field fluidOnEyesField = Entity.class.getDeclaredField("fluidOnEyes");
        Field fallDistanceField = Entity.class.getField("fallDistance");
        fluidHeightField.setAccessible(true);
        fluidOnEyesField.setAccessible(true);
        fallDistanceField.setAccessible(true);
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        MethodHandle heightHandle = lookup.unreflectGetter(fluidHeightField)
                .asType(MethodType.methodType(Object.class, Object.class));
        MethodHandle eyesHandle = lookup.unreflectGetter(fluidOnEyesField)
                .asType(MethodType.methodType(Object.class, Object.class));
        boolean isFloat = fallDistanceField.getType() == float.class;
        MethodHandle getFloat = isFloat
                ? lookup.unreflectGetter(fallDistanceField).asType(MethodType.methodType(float.class, Object.class))
                : null;
        MethodHandle setFloat = isFloat
                ? lookup.unreflectSetter(fallDistanceField).asType(MethodType.methodType(void.class, Object.class, float.class))
                : null;
        MethodHandle getDouble = isFloat
                ? null
                : lookup.unreflectGetter(fallDistanceField).asType(MethodType.methodType(double.class, Object.class));
        MethodHandle setDouble = isFloat
                ? null
                : lookup.unreflectSetter(fallDistanceField).asType(MethodType.methodType(void.class, Object.class, double.class));
        return new Bound(
                oilTags.types(),
                oilTags.tags(),
                heightHandle,
                eyesHandle,
                isFloat,
                getFloat,
                setFloat,
                getDouble,
                setDouble,
                living.boatClass(),
                living.boatUnderWater()
        );
    }

    private static ItemBound resolveItems(Bound bound) throws ReflectiveOperationException {
        Method buoyancy = ItemEntity.class.getDeclaredMethod("setUnderwaterMovement");
        buoyancy.setAccessible(true);
        return new ItemBound(
                bound.types,
                Set.copyOf(Arrays.asList(bound.tags)),
                bound.fluidHeight,
                MethodHandles.lookup().unreflect(buoyancy).asType(MethodType.methodType(void.class, Object.class))
        );
    }

    private static MotionBound resolveMotion(Bound bound) throws ReflectiveOperationException {
        FloatGoal.class.getMethod("canUse");
        Method jump = LivingEntity.class.getDeclaredMethod("jumpInLiquid", TagKey.class);
        jump.setAccessible(true);
        return new MotionBound(
                bound.types,
                Set.copyOf(Arrays.asList(bound.tags)),
                bound.fluidHeight,
                bound.fluidOnEyes,
                MethodHandles.lookup().unreflect(jump).asType(MethodType.methodType(void.class, Object.class, Object.class))
        );
    }

    private static boolean probeTravelInFluid() {
        try {
            LivingEntity.class.getDeclaredMethod("shouldTravelInFluid", FluidState.class);
            LivingEntity.class.getDeclaredMethod("travelInFluid", Vec3.class);
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    public NativeOilEntityPhysicsLegacy(Map<String, NativeOilRegistry.Pair> pairs) {
        try {
            NativeOilCommon.OilTags oilTags = NativeOilCommon.createOilTags(pairs);
            NativeOilCommon.LivingBound living = NativeOilCommon.resolveLiving(oilTags.types());
            this.bound = resolve(pairs, living);
            ItemBound items = resolveItems(this.bound);
            MotionBound motion = resolveMotion(this.bound);
            this.paths = NativeOilCommon.resolvePaths();
            this.hasTravelInFluid = probeTravelInFluid();
            ClassLoader serverLoader = Entity.class.getClassLoader();
            this.bridge = NativeHookInstaller.injectClass(serverLoader, NativeOilEntityBridgeLegacy.class);
            this.itemBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilItemBridgeLegacy.class);
            this.livingBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilLivingBridge.class);
            this.motionBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilMotionBridgeLegacy.class);
            this.pathBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilPathBridge.class);
            this.installed = (AtomicBoolean) this.bridge.getField("installed").get(null);
            this.active = (AtomicBoolean) this.bridge.getField("active").get(null);
            this.failed = (AtomicBoolean) this.bridge.getField("failed").get(null);
            this.anyInOil = (AtomicBoolean) this.bridge.getField("anyInOil").get(null);
            @SuppressWarnings("unchecked")
            Set<java.util.UUID> trackedInOil = (Set<java.util.UUID>) this.bridge.getField("inOil").get(null);
            this.inOil = trackedInOil;
            if (!this.installed.compareAndSet(false, true)) {
                throw new IllegalStateException("Native oil entity hooks are already installed");
            }
            try {
                NativeOilCommon.publish(this.bridge, this.bound);
                NativeOilCommon.publish(this.itemBridge, items);
                NativeOilCommon.publish(this.livingBridge, new NativeOilCommon.LivingBound(
                        this.bound.types, living.boatClass(), living.boatUnderWater()));
                NativeOilCommon.publish(this.motionBridge, motion);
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
            throw new IllegalStateException("Cannot bind legacy native oil entity physics", error);
        }
        try {
            this.instrumentation = NativeHookInstaller.instrumentation();
        } catch (RuntimeException | Error error) {
            this.active.set(false);
            this.installed.set(false);
            throw error;
        }
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger applied = new AtomicInteger();
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        if (target(name)) {
                            failure.compareAndSet(null, error);
                        }
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded, DynamicType dynamic) {
                        if (target(type.getName())) {
                            applied.incrementAndGet();
                        }
                    }
                })
                .type(named(ENTITY).or(named(ITEM)).or(named(LIVING)).or(named(FLOAT)).or(named(WALK)).or(named(PATH_CONTEXT)))
                .transform((builder, type, loader, module, domain) -> visitor(builder, type.getName()))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 6) {
            this.active.set(false);
            if (this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                this.installed.set(false);
            }
            throw new IllegalStateException("Legacy native oil entity hooks were not installed", failure.get());
        }
    }

    private static boolean target(String name) {
        return name.equals(ENTITY) || name.equals(ITEM) || name.equals(LIVING)
                || name.equals(FLOAT) || name.equals(WALK) || name.equals(PATH_CONTEXT);
    }

    private DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String name) {
        if (name.equals(ITEM)) {
            return NativeOilItemHookLegacy.visitor(builder);
        }
        if (name.equals(LIVING)) {
            return NativeOilMotionHookLegacy.visitor(NativeOilLivingHook.visitor(builder), this.hasTravelInFluid);
        }
        if (name.equals(FLOAT)) {
            return builder.visit(Advice.to(NativeOilMotionHookLegacy.FloatGoalLegacy.class).on(named("canUse").and(takesArguments(0))));
        }
        if (name.equals(WALK)) {
            return NativeOilPathHook.visitor(builder);
        }
        if (name.equals(PATH_CONTEXT)) {
            return builder.visit(Advice.to(PathContextAdvice.class).on(isConstructor().and(takesArguments(2))));
        }
        return NativeOilMotionHookLegacy.entityVisitor(builder)
                .visit(Advice.to(FluidPushingAdvice.class).on(named("updateInWaterStateAndDoFluidPushing").and(takesArguments(0))))
                .visit(Advice.to(FluidOnEyesAdvice.class).on(named("updateFluidOnEyes").and(takesArguments(0))));
    }

    public static final class PathContextAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("cache") Object cache, @Advice.Argument(1) Object actor) {
            NativeOilPathBridge.context(cache, actor);
        }
    }

    public static final class FluidPushingAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object actor) {
            NativeOilEntityBridgeLegacy.afterFluidPushing(actor);
        }
    }

    public static final class FluidOnEyesAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object actor) {
            NativeOilEntityBridgeLegacy.afterFluidOnEyes(actor);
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
                        || !this.bound.types.containsKey(blockState.getFluidState().getType().builtInRegistryHolder())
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
    public void forget(java.util.UUID id) {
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
            this.bridge.getField("types").set(null, Map.of());
            this.bridge.getField("tags").set(null, new Object[0]);
            this.itemBridge.getField("types").set(null, Map.of());
            this.itemBridge.getField("oils").set(null, Set.of());
            this.livingBridge.getField("types").set(null, Map.of());
            this.motionBridge.getField("types").set(null, Map.of());
            this.motionBridge.getField("oils").set(null, Set.of());
            Map<Object, WeakReference<Object>> touched = (Map<Object, WeakReference<Object>>) this.bridge.getMethod("drain").invoke(null);
            for (Map.Entry<Object, WeakReference<Object>> entry : touched.entrySet()) {
                try {
                    Object actor = entry.getValue().get();
                    if (actor == null) {
                        continue;
                    }
                    org.bukkit.entity.Entity entity = ((Entity) actor).getBukkitEntity();
                    Runnable clear = () -> {
                        try {
                            Object2DoubleMap<Object> heights = (Object2DoubleMap<Object>) (Object) this.bound.fluidHeight.invokeExact(actor);
                            Set<Object> eyes = (Set<Object>) (Object) this.bound.fluidOnEyes.invokeExact(actor);
                            for (Object tag : this.bound.tags) {
                                heights.removeDouble(tag);
                                eyes.remove(tag);
                            }
                        } catch (Throwable error) {
                            throw new IllegalStateException("Cannot remove legacy native oil entity heights", error);
                        }
                    };
                    NativeOilCommon.runEntityCleanup(entity, clear);
                } catch (Throwable error) {
                    if (failure == null) {
                        failure = new IllegalStateException("Cannot clear legacy native oil entity physics", error);
                    } else {
                        failure.addSuppressed(error);
                    }
                }
            }
        } catch (Throwable error) {
            if (failure == null) {
                failure = new IllegalStateException("Cannot clear legacy native oil entity physics", error);
            } else {
                failure.addSuppressed(error);
            }
        } finally {
            if (this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                this.installed.set(false);
            } else {
                IllegalStateException error = new IllegalStateException("Could not restore legacy native oil entity methods");
                if (failure == null) {
                    failure = error;
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
