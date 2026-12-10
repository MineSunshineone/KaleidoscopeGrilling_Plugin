package ict.minesunshineone.grilling.fluid;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import ict.minesunshineone.kaleidoscope.util.SafeScheduler;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Extend the core's existing fluid scan; private tracker keys never enter registry/network tag sets. */
public final class NativeOilEntityPhysics implements AutoCloseable {
    static final String ENTITY = Entity.class.getName();
    static final String INTERACTION = EntityFluidInteraction.class.getName();
    static final String ITEM = ItemEntity.class.getName();
    static final String LIVING = LivingEntity.class.getName();
    static final String FLOAT = FloatGoal.class.getName();
    static final String WALK = WalkNodeEvaluator.class.getName();
    static final String PATH_CONTEXT = PathfindingContext.class.getName();
    static final String BRIDGE = NativeOilEntityBridge.class.getName();
    static final String ITEM_BRIDGE = NativeOilItemBridge.class.getName();
    static final String LIVING_BRIDGE = NativeOilLivingBridge.class.getName();
    static final String MOTION_BRIDGE = NativeOilMotionBridge.class.getName();
    static final String PATH_BRIDGE = NativeOilPathBridge.class.getName();

    record Bound(
            Map<Object, Object> types,
            Object[] tags,
            MethodHandle factory,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle trackers,
            MethodHandle currents
    ) {
    }

    record ItemBound(
            Map<Object, Object> groups,
            Set<Object> oils,
            MethodHandle interaction,
            MethodHandle trackers,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle buoyancy
    ) {
    }

    record LivingBound(Map<Object, Object> types) {
    }

    record MotionBound(
            Map<Object, Object> types,
            MethodHandle interaction,
            MethodHandle trackers,
            MethodHandle height,
            MethodHandle fluidType,
            MethodHandle nativeJump,
            MethodHandle eyes
    ) {
    }

    record PathBound(MethodHandle entries) {
    }

    private final Class<?> bridge;
    private final Class<?> itemBridge;
    private final Class<?> livingBridge;
    private final Class<?> motionBridge;
    private final Class<?> pathBridge;
    private final Bound bound;
    private final PathBound paths;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final AtomicBoolean installed;
    private final AtomicBoolean active;
    private final AtomicBoolean failed;
    private volatile boolean closed;

    static Bound resolve(Map<String, NativeOilRegistry.Pair> pairs) throws ReflectiveOperationException {
        if (!pairs.keySet().equals(Set.copyOf(NativeOilRegistry.IDS))) {
            throw new IllegalArgumentException("All native oil types are required");
        }
        Class<?> tracker = Class.forName(INTERACTION + "$Tracker");
        Class<?> accumulator = Class.forName(INTERACTION + "$CurrentAccumulator");
        if (Entity.class.getDeclaredMethod("updateFluidInteraction").getReturnType() != boolean.class
                || Entity.class.getDeclaredField("fluidInteraction").getType() != EntityFluidInteraction.class) {
            throw new IllegalStateException("Native oil entity signatures changed");
        }
        if (EntityFluidInteraction.class.getDeclaredMethod("getCurrentAccumulatorFor", Holder.class).getReturnType() != accumulator) {
            throw new IllegalStateException("Native fluid accumulator signature changed");
        }
        Map<Object, Object> values = new IdentityHashMap<>();
        List<Object> tags = new ArrayList<>();
        String generation = UUID.randomUUID().toString();
        for (String name : NativeOilRegistry.IDS) {
            NativeOilRegistry.Pair pair = pairs.get(name);
            if (pair == null || !(pair.source() instanceof Fluid sourceFluid) || !(pair.flowing() instanceof Fluid flowingFluid)) {
                throw new IllegalArgumentException("Missing native oil pair " + name);
            }
            if (!("kaleidoscope_grilling:" + name).equals(String.valueOf(BuiltInRegistries.FLUID.getKey(sourceFluid)))
                    || !("kaleidoscope_grilling:flowing_" + name).equals(String.valueOf(BuiltInRegistries.FLUID.getKey(flowingFluid)))) {
                throw new IllegalArgumentException("Wrong native oil registration " + name);
            }
            Identifier location = Identifier.parse("kaleidoscope_grilling:entity_" + name + "_" + generation);
            TagKey<Fluid> value = TagKey.create(Registries.FLUID, location);
            tags.add(value);
            if (values.put(sourceFluid.builtInRegistryHolder(), value) != null
                    || values.put(flowingFluid.builtInRegistryHolder(), value) != null) {
                throw new IllegalArgumentException("Duplicate native oil object");
            }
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
                Collections.unmodifiableMap(values),
                tags.toArray(),
                lookup.unreflectConstructor(constructor).asType(MethodType.methodType(Object.class)),
                lookup.unreflectGetter(height).asType(MethodType.methodType(double.class, Object.class)),
                lookup.unreflectGetter(type).asType(MethodType.methodType(Object.class, Object.class)),
                lookup.unreflectGetter(list).asType(MethodType.methodType(Object.class, Object.class)),
                lookup.unreflectGetter(map).asType(MethodType.methodType(Object.class, Object.class))
        );
    }

    static ItemBound resolveItems(Bound bound) throws ReflectiveOperationException {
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

    static void publish(Class<?> bridge, Record bound) throws ReflectiveOperationException {
        for (RecordComponent component : bound.getClass().getRecordComponents()) {
            bridge.getField(component.getName()).set(null, component.getAccessor().invoke(bound));
        }
    }

    static LivingBound resolveLiving(Bound bound) {
        return new LivingBound(bound.types);
    }

    static MotionBound resolveMotion(Bound bound, ItemBound items) throws ReflectiveOperationException {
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

    static PathBound resolvePaths() throws ReflectiveOperationException {
        Field entries = PathTypeCache.class.getDeclaredField("pathTypes");
        entries.setAccessible(true);
        return new PathBound(
                MethodHandles.lookup().unreflectGetter(entries).asType(MethodType.methodType(Object.class, Object.class))
        );
    }

    private static Class<?> inject(String name, ClassLoader server, ClassLoader plugin) throws ReflectiveOperationException {
        try {
            return Class.forName(name, false, server);
        } catch (ClassNotFoundException absent) {
            ClassFileLocator locator = BridgeBytecode.locator(plugin, server);
            return new ByteBuddy()
                    .redefine(TypePool.Default.of(locator).describe(name).resolve(), locator)
                    .make()
                    .load(server, ClassLoadingStrategy.Default.INJECTION)
                    .getLoaded();
        }
    }

    public NativeOilEntityPhysics(ClassLoader pluginLoader, Map<String, NativeOilRegistry.Pair> pairs) {
        try {
            this.bound = resolve(pairs);
            ItemBound items = resolveItems(this.bound);
            LivingBound living = resolveLiving(this.bound);
            MotionBound motion = resolveMotion(this.bound, items);
            this.paths = resolvePaths();
            ClassLoader serverLoader = Entity.class.getClassLoader();
            this.bridge = inject(BRIDGE, serverLoader, pluginLoader);
            this.itemBridge = inject(ITEM_BRIDGE, serverLoader, pluginLoader);
            this.livingBridge = inject(LIVING_BRIDGE, serverLoader, pluginLoader);
            this.motionBridge = inject(MOTION_BRIDGE, serverLoader, pluginLoader);
            this.pathBridge = inject(PATH_BRIDGE, serverLoader, pluginLoader);
            this.installed = (AtomicBoolean) this.bridge.getField("installed").get(null);
            this.active = (AtomicBoolean) this.bridge.getField("active").get(null);
            this.failed = (AtomicBoolean) this.bridge.getField("failed").get(null);
            if (!this.installed.compareAndSet(false, true)) {
                throw new IllegalStateException("Native oil entity hooks are already installed");
            }
            try {
                publish(this.bridge, this.bound);
                publish(this.itemBridge, items);
                publish(this.livingBridge, living);
                publish(this.motionBridge, motion);
                publish(this.pathBridge, this.paths);
                for (Class<?> helper : List.of(this.itemBridge, this.livingBridge, this.motionBridge, this.pathBridge)) {
                    helper.getField("active").set(null, this.active);
                    helper.getField("failed").set(null, this.failed);
                }
                this.failed.set(false);
                this.active.set(false);
            } catch (ReflectiveOperationException error) {
                this.installed.set(false);
                throw error;
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native oil entity physics", error);
        }
        Instrumentation agent;
        try {
            try {
                agent = ByteBuddyAgent.getInstrumentation();
            } catch (IllegalStateException absent) {
                agent = ByteBuddyAgent.install();
            }
        } catch (RuntimeException | Error error) {
            this.active.set(false);
            this.installed.set(false);
            throw error;
        }
        this.instrumentation = agent;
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

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String name) {
        if (name.equals(ITEM)) {
            return NativeOilItemHook.visitor(builder);
        }
        if (name.equals(LIVING)) {
            return NativeOilMotionHook.visitor(NativeOilLivingHook.visitor(builder));
        }
        if (name.equals(FLOAT)) {
            return builder.visit(Advice.to(NativeOilMotionHook.FloatGoal.class).on(named("canUse").and(takesArguments(0))));
        }
        if (name.equals(WALK)) {
            return NativeOilPathHook.visitor(builder);
        }
        if (name.equals(PATH_CONTEXT)) {
            return builder.visit(Advice.to(PathContextAdvice.class).on(isConstructor().and(takesArguments(2))));
        }
        return name.equals(INTERACTION)
                ? builder.visit(Advice.to(AccumulatorAdvice.class).on(named("getCurrentAccumulatorFor").and(takesArguments(1))))
                : NativeOilMotionHook.entityVisitor(builder).visit(Advice.to(UpdateAdvice.class).on(named("updateFluidInteraction").and(takesArguments(0))));
    }

    public static final class PathContextAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.FieldValue("cache") Object cache, @Advice.Argument(1) Object actor) {
            NativeOilPathBridge.context(cache, actor);
        }
    }

    synchronized void bindPathStates(Collection<?> values) {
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

    public static final class AccumulatorAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.Argument(0) Object holder,
                @Advice.FieldValue("currentAccumulators") Map<Object, Object> values,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (result == null) {
                result = NativeOilEntityBridge.accumulator(holder, values);
            }
        }
    }

    public static final class UpdateAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object actor, @Advice.FieldValue("fluidInteraction") Object interaction) {
            NativeOilEntityBridge.after(actor, interaction);
        }
    }

    public synchronized void enabled(boolean value) {
        this.active.set(value && !this.closed && !this.failed.get());
    }

    public boolean ready() {
        return this.active.get() && !this.closed && !this.failed.get();
    }

    static void clearPathCache(PathBound paths, Object level, Object cache, boolean stopping) throws Throwable {
        // Folia's shutdown thread owns the regions but has no current regionized world data.
        if (stopping || ((ServerLevel) level).getPathTypeCache() == cache) {
            Arrays.fill((Object[]) (Object) paths.entries.invokeExact(cache), null);
        }
    }

    @SuppressWarnings("unchecked")
    private void clearPaths() throws ReflectiveOperationException {
        this.pathBridge.getField("states").set(null, Map.of());
        Map<Object, Object[]> touched = (Map<Object, Object[]>) this.pathBridge.getMethod("drain").invoke(null);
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
                            clearPathCache(this.paths, level, cache, Bukkit.isStopping());
                        }
                    } catch (Throwable error) {
                        throw new IllegalStateException("Cannot clear native oil path cache", error);
                    }
                };
                SafeScheduler.runOnRegionOrCraftEngine(world, x, z, clear);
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

    @SuppressWarnings("unchecked")
    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.active.set(false);
        RuntimeException failure = null;
        try {
            clearPaths();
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
                    SafeScheduler.runOnEntityOrCraftEngine(entity, clear);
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
