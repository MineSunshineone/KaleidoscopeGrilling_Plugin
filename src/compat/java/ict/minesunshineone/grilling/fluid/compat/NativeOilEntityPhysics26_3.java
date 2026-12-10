package ict.minesunshineone.grilling.fluid.compat;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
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
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 26.3+ oil entity physics using EntityFluidInteraction. Loaded only when EntityFluidInteraction exists. */
public final class NativeOilEntityPhysics26_3 implements NativeOilPhysicsHandle {
    static final String ENTITY = Entity.class.getName();
    static final String INTERACTION = EntityFluidInteraction.class.getName();
    static final String ITEM = ItemEntity.class.getName();
    static final String LIVING = LivingEntity.class.getName();
    static final String FLOAT = FloatGoal.class.getName();
    static final String WALK = WalkNodeEvaluator.class.getName();
    static final String PATH_CONTEXT = PathfindingContext.class.getName();
    static final String BRIDGE = NativeOilEntityBridge26_3.class.getName();
    static final String ITEM_BRIDGE = NativeOilItemBridge26_3.class.getName();
    static final String LIVING_BRIDGE = NativeOilLivingBridge.class.getName();
    static final String MOTION_BRIDGE = NativeOilMotionBridge26_3.class.getName();
    static final String PATH_BRIDGE = NativeOilPathBridge.class.getName();

    record Bound(
            Map<Object, Object> types,
            Object[] tags,
            MethodHandle factory,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle trackers,
            MethodHandle currents
    ) { }

    record ItemBound(
            Map<Object, Object> groups,
            Set<Object> oils,
            MethodHandle interaction,
            MethodHandle trackers,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle buoyancy
    ) { }

    record MotionBound(
            Map<Object, Object> types,
            MethodHandle interaction,
            MethodHandle trackers,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle nativeJump,
            MethodHandle eyes
    ) { }

    private final Class<?> bridge;
    private final Class<?> itemBridge;
    private final Class<?> livingBridge;
    private final Class<?> motionBridge;
    private final Class<?> pathBridge;
    private final Bound bound;
    private final NativeOilCommon.PathBound paths;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final AtomicBoolean installed;
    private final AtomicBoolean active;
    private final AtomicBoolean failed;
    private final AtomicBoolean anyInOil;
    private final Set<java.util.UUID> inOil;
    private volatile boolean closed;

    private static Bound resolve(Map<String, NativeOilRegistry.Pair> pairs) throws ReflectiveOperationException {
        NativeOilCommon.OilTags oilTags = NativeOilCommon.createOilTags(pairs);
        Class<?> tracker = Class.forName(INTERACTION + "$Tracker");
        Class<?> accumulator = Class.forName(INTERACTION + "$CurrentAccumulator");
        if (Entity.class.getDeclaredMethod("updateFluidInteraction").getReturnType() != boolean.class
                || Entity.class.getDeclaredField("fluidInteraction").getType() != EntityFluidInteraction.class) {
            throw new IllegalStateException("Native oil entity signatures changed");
        }
        if (EntityFluidInteraction.class.getDeclaredMethod("getCurrentAccumulatorFor", Holder.class).getReturnType() != accumulator) {
            throw new IllegalStateException("Native fluid accumulator signature changed");
        }
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        Constructor<?> constructor = accumulator.getDeclaredConstructor();
        constructor.setAccessible(true);
        Field list = EntityFluidInteraction.class.getDeclaredField("fluidTrackers");
        Field map = EntityFluidInteraction.class.getDeclaredField("currentAccumulators");
        Field height = tracker.getDeclaredField("height");
        Field type = tracker.getDeclaredField("fluidType");
        for (Field field : List.of(list, map, height, type)) {
            field.setAccessible(true);
        }
        return new Bound(
                oilTags.types(),
                oilTags.tags(),
                lookup.unreflectConstructor(constructor).asType(MethodType.methodType(Object.class)),
                lookup.unreflectGetter(height).asType(MethodType.methodType(double.class, Object.class)),
                lookup.unreflectGetter(type).asType(MethodType.methodType(Object.class, Object.class)),
                lookup.unreflectGetter(list).asType(MethodType.methodType(Object.class, Object.class)),
                lookup.unreflectGetter(map).asType(MethodType.methodType(Object.class, Object.class))
        );
    }

    private static ItemBound resolveItems(Bound bound) throws ReflectiveOperationException {
        Map<Object, Object> groups = new IdentityHashMap<>(bound.types);
        for (Fluid type : BuiltInRegistries.FLUID) {
            Holder<Fluid> key = type.builtInRegistryHolder();
            if (!groups.containsKey(key)) {
                groups.put(key, type instanceof FlowingFluid flowing ? flowing.getSource().builtInRegistryHolder() : key);
            }
        }
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        Field interaction = Entity.class.getDeclaredField("fluidInteraction");
        interaction.setAccessible(true);
        Method buoyancy = ItemEntity.class.getDeclaredMethod("setUnderwaterMovement");
        buoyancy.setAccessible(true);
        return new ItemBound(
                Collections.unmodifiableMap(groups),
                Set.copyOf(Arrays.asList(bound.tags)),
                lookup.unreflectGetter(interaction).asType(MethodType.methodType(Object.class, Object.class)),
                bound.trackers,
                bound.height,
                bound.fluidType,
                lookup.unreflect(buoyancy).asType(MethodType.methodType(void.class, Object.class))
        );
    }

    private static MotionBound resolveMotion(Bound bound, ItemBound items) throws ReflectiveOperationException {
        FloatGoal.class.getMethod("canUse");
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        Method jump = LivingEntity.class.getDeclaredMethod("jumpInLiquid", TagKey.class);
        jump.setAccessible(true);
        Field eyes = Class.forName(INTERACTION + "$Tracker").getDeclaredField("eyesInside");
        eyes.setAccessible(true);
        return new MotionBound(
                bound.types,
                items.interaction,
                bound.trackers,
                bound.height,
                bound.fluidType,
                lookup.unreflect(jump).asType(MethodType.methodType(void.class, Object.class, Object.class)),
                lookup.unreflectGetter(eyes).asType(MethodType.methodType(boolean.class, Object.class))
        );
    }

    public NativeOilEntityPhysics26_3(Map<String, NativeOilRegistry.Pair> pairs) {
        try {
            this.bound = resolve(pairs);
            ItemBound items = resolveItems(this.bound);
            NativeOilCommon.LivingBound living = NativeOilCommon.resolveLiving(this.bound.types);
            MotionBound motion = resolveMotion(this.bound, items);
            this.paths = NativeOilCommon.resolvePaths();
            ClassLoader serverLoader = Entity.class.getClassLoader();
            this.bridge = NativeHookInstaller.injectClass(serverLoader, NativeOilEntityBridge26_3.class);
            this.itemBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilItemBridge26_3.class);
            this.livingBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilLivingBridge.class);
            this.motionBridge = NativeHookInstaller.injectClass(serverLoader, NativeOilMotionBridge26_3.class);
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
                NativeOilCommon.publish(this.livingBridge, living);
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
            throw new IllegalStateException("Cannot bind native oil entity physics", error);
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
                .type(named(ENTITY).or(named(INTERACTION)).or(named(ITEM)).or(named(LIVING)).or(named(FLOAT)).or(named(WALK)).or(named(PATH_CONTEXT)))
                .transform((builder, type, loader, module, domain) -> visitor(builder, type.getName()))
                .installOn(this.instrumentation);
        if (failure.get() != null || applied.get() != 7) {
            this.active.set(false);
            if (this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                this.installed.set(false);
            }
            throw new IllegalStateException("Native oil entity hooks were not installed", failure.get());
        }
    }

    private static boolean target(String name) {
        return name.equals(ENTITY) || name.equals(INTERACTION) || name.equals(ITEM)
                || name.equals(LIVING) || name.equals(FLOAT) || name.equals(WALK) || name.equals(PATH_CONTEXT);
    }

    private static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String name) {
        if (name.equals(ITEM)) {
            return NativeOilItemHook26_3.visitor(builder);
        }
        if (name.equals(LIVING)) {
            return NativeOilMotionHook26_3.visitor(NativeOilLivingHook.visitor(builder));
        }
        if (name.equals(FLOAT)) {
            return builder.visit(Advice.to(NativeOilMotionHook26_3.FloatGoalAdvice.class).on(named("canUse").and(takesArguments(0))));
        }
        if (name.equals(WALK)) {
            return NativeOilPathHook.visitor(builder);
        }
        if (name.equals(PATH_CONTEXT)) {
            return builder.visit(Advice.to(PathContextAdvice.class).on(isConstructor().and(takesArguments(2))));
        }
        return name.equals(INTERACTION)
                ? builder.visit(Advice.to(AccumulatorAdvice.class).on(named("getCurrentAccumulatorFor").and(takesArguments(1))))
                : NativeOilMotionHook26_3.entityVisitor(builder).visit(Advice.to(UpdateAdvice.class).on(named("updateFluidInteraction").and(takesArguments(0))));
    }

    public static final class PathContextAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("cache") Object cache, @Advice.Argument(1) Object actor) {
            NativeOilPathBridge.context(cache, actor);
        }
    }

    public static final class AccumulatorAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.Argument(0) Object holder,
                @Advice.FieldValue("currentAccumulators") Map<Object, Object> values,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (result == null) {
                result = NativeOilEntityBridge26_3.accumulator(holder, values);
            }
        }
    }

    public static final class UpdateAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object actor, @Advice.FieldValue("fluidInteraction") Object interaction) {
            NativeOilEntityBridge26_3.after(actor, interaction);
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
                        || !this.bound.types.containsKey(blockState.getFluidState().typeHolder())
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
            this.itemBridge.getField("groups").set(null, Map.of());
            this.itemBridge.getField("oils").set(null, Set.of());
            this.livingBridge.getField("types").set(null, Map.of());
            this.motionBridge.getField("types").set(null, Map.of());
            Map<Object, WeakReference<Object>> touched = (Map<Object, WeakReference<Object>>) this.bridge.getMethod("drain").invoke(null);
            for (Map.Entry<Object, WeakReference<Object>> entry : touched.entrySet()) {
                try {
                    Object actor = entry.getValue().get();
                    if (actor == null) {
                        continue;
                    }
                    org.bukkit.entity.Entity entity = ((Entity) actor).getBukkitEntity();
                    Object interaction = entry.getKey();
                    Runnable clear = () -> {
                        try {
                            Map<?, ?> map = (Map<?, ?>) (Object) this.bound.currents.invokeExact(interaction);
                            for (Object tag : this.bound.tags) {
                                map.remove(tag);
                            }
                        } catch (Throwable error) {
                            throw new IllegalStateException("Cannot remove native oil entity accumulators", error);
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
            if (this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                this.installed.set(false);
            } else {
                IllegalStateException error = new IllegalStateException("Could not restore native oil entity methods");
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
