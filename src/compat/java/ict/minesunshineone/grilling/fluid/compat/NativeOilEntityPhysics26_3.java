package ict.minesunshineone.grilling.fluid.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 26.3+ oil entity physics using EntityFluidInteraction. Loaded only when EntityFluidInteraction$CurrentAccumulator exists. */
public final class NativeOilEntityPhysics26_3 extends NativeOilEntityPhysicsBase {
    private static final String INTERACTION = EntityFluidInteraction.class.getName();
    private static final String ITEM_BRIDGE = NativeOilItemBridge26_3.class.getName();
    private static final String MOTION_BRIDGE = NativeOilMotionBridge26_3.class.getName();
    private static final Set<String> TARGETS = Set.of(ENTITY, INTERACTION, ITEM, LIVING, FLOAT, WALK, PATH_CONTEXT);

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

    private record Resolved(Bound bound, ItemBound items, NativeOilCommon.LivingBound living, MotionBound motion, NativeOilCommon.PathBound paths) { }

    private final Bound bound;

    public NativeOilEntityPhysics26_3(Map<String, NativeOilRegistry.Pair> pairs) {
        this(resolveAll(pairs));
    }

    private NativeOilEntityPhysics26_3(Resolved resolved) {
        super(
                "MC 26.3",
                resolved.bound.types,
                NativeOilEntityBridge26_3.class,
                NativeOilItemBridge26_3.class,
                NativeOilMotionBridge26_3.class,
                resolved.bound,
                resolved.items,
                resolved.living,
                resolved.motion,
                resolved.paths,
                TARGETS,
                named(ENTITY).or(named(INTERACTION)).or(named(ITEM)).or(named(LIVING)).or(named(FLOAT)).or(named(WALK)).or(named(PATH_CONTEXT)),
                NativeOilEntityPhysics26_3::visitor
        );
        this.bound = resolved.bound;
    }

    private static Resolved resolveAll(Map<String, NativeOilRegistry.Pair> pairs) {
        try {
            Bound bound = resolve(pairs);
            ItemBound items = resolveItems(bound);
            NativeOilCommon.LivingBound living = NativeOilCommon.resolveLiving(bound.types);
            MotionBound motion = resolveMotion(bound, items);
            NativeOilCommon.PathBound paths = NativeOilCommon.resolvePaths();
            return new Resolved(bound, items, living, motion, paths);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind native oil entity physics", error);
        }
    }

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

    private static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String name) {
        if (name.equals(ITEM)) {
            return NativeOilItemHook.visitor(builder, ITEM_BRIDGE);
        }
        if (name.equals(LIVING)) {
            return NativeOilMotionHook.livingVisitor(
                    NativeOilLivingHook.visitor(builder), true, true, MOTION_BRIDGE, NativeOilMotionHook.TravelCondition26_3.class);
        }
        if (name.equals(FLOAT)) {
            return builder.visit(Advice.to(NativeOilMotionHook.FloatGoal26_3.class).on(named("canUse").and(takesArguments(0))));
        }
        if (name.equals(WALK)) {
            return NativeOilPathHook.visitor(builder);
        }
        if (name.equals(PATH_CONTEXT)) {
            return builder.visit(Advice.to(PathContextAdvice.class).on(isConstructor().and(takesArguments(2))));
        }
        return name.equals(INTERACTION)
                ? builder.visit(Advice.to(AccumulatorAdvice.class).on(named("getCurrentAccumulatorFor").and(takesArguments(1))))
                : NativeOilMotionHook.entityVisitor(builder, MOTION_BRIDGE)
                        .visit(Advice.to(UpdateAdvice.class).on(named("updateFluidInteraction").and(takesArguments(0))));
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
    protected void clearBridgeFields() throws ReflectiveOperationException {
        this.bridge.getField("types").set(null, Map.of());
        this.bridge.getField("tags").set(null, new Object[0]);
        this.itemBridge.getField("groups").set(null, Map.of());
        this.itemBridge.getField("oils").set(null, Set.of());
        this.livingBridge.getField("types").set(null, Map.of());
        this.motionBridge.getField("types").set(null, Map.of());
    }

    @Override
    protected void cleanupEntityEntry(Object interaction, Object actor) throws Throwable {
        Map<?, ?> map = (Map<?, ?>) (Object) this.bound.currents.invokeExact(interaction);
        for (Object tag : this.bound.tags) {
            map.remove(tag);
        }
    }
}
