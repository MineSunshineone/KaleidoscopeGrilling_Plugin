package ict.minesunshineone.grilling.fluid.compat;

import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 1.21.1-1.21.11 oil entity physics using Entity.fluidHeight & fluidOnEyes (zero 26.1+/26.3-only links). */
public final class NativeOilEntityPhysicsLegacy extends NativeOilEntityPhysicsBase {
    private static final String ITEM_BRIDGE = NativeOilItemBridgeLegacy.class.getName();
    private static final String MOTION_BRIDGE = NativeOilMotionBridgeLegacy.class.getName();
    private static final Set<String> TARGETS = Set.of(ENTITY, ITEM, LIVING, FLOAT, WALK, PATH_CONTEXT);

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

    private record Resolved(
            Bound bound,
            ItemBound items,
            NativeOilCommon.LivingBound living,
            MotionBound motion,
            NativeOilCommon.PathBound paths,
            boolean hasTravelInFluid
    ) { }

    private final Bound bound;

    public NativeOilEntityPhysicsLegacy(Map<String, NativeOilRegistry.Pair> pairs) {
        this(resolveAll(pairs));
    }

    private NativeOilEntityPhysicsLegacy(Resolved resolved) {
        super(
                "Legacy",
                resolved.bound.types,
                NativeOilEntityBridgeLegacy.class,
                NativeOilItemBridgeLegacy.class,
                NativeOilMotionBridgeLegacy.class,
                resolved.bound,
                resolved.items,
                resolved.living,
                resolved.motion,
                resolved.paths,
                TARGETS,
                named(ENTITY).or(named(ITEM)).or(named(LIVING)).or(named(FLOAT)).or(named(WALK)).or(named(PATH_CONTEXT)),
                (builder, name) -> visitor(builder, name, resolved.hasTravelInFluid)
        );
        this.bound = resolved.bound;
    }

    private static Resolved resolveAll(Map<String, NativeOilRegistry.Pair> pairs) {
        try {
            NativeOilCommon.OilTags oilTags = NativeOilCommon.createOilTags(pairs);
            NativeOilCommon.LivingBound living = NativeOilCommon.resolveLiving(oilTags.types());
            Bound bound = resolve(oilTags, living);
            ItemBound items = resolveItems(bound);
            MotionBound motion = resolveMotion(bound);
            NativeOilCommon.PathBound paths = NativeOilCommon.resolvePaths();
            return new Resolved(bound, items, living, motion, paths, probeTravelInFluid());
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot bind legacy native oil entity physics", error);
        }
    }

    private static Bound resolve(NativeOilCommon.OilTags oilTags, NativeOilCommon.LivingBound living)
            throws ReflectiveOperationException {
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

    private static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String name, boolean hasTravelInFluid) {
        if (name.equals(ITEM)) {
            return NativeOilItemHook.visitor(builder, ITEM_BRIDGE);
        }
        if (name.equals(LIVING)) {
            return NativeOilMotionHook.livingVisitor(
                    NativeOilLivingHook.visitor(builder), hasTravelInFluid, false, MOTION_BRIDGE, NativeOilMotionHook.TravelConditionLegacy.class);
        }
        if (name.equals(FLOAT)) {
            return builder.visit(Advice.to(NativeOilMotionHook.FloatGoalLegacy.class).on(named("canUse").and(takesArguments(0))));
        }
        if (name.equals(WALK)) {
            return NativeOilPathHook.visitor(builder);
        }
        if (name.equals(PATH_CONTEXT)) {
            return builder.visit(Advice.to(PathContextAdvice.class).on(isConstructor().and(takesArguments(2))));
        }
        return NativeOilMotionHook.entityVisitor(builder, MOTION_BRIDGE)
                .visit(Advice.to(FluidPushingAdvice.class).on(named("updateInWaterStateAndDoFluidPushing").and(takesArguments(0))))
                .visit(Advice.to(FluidOnEyesAdvice.class).on(named("updateFluidOnEyes").and(takesArguments(0))));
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
    protected void clearBridgeFields() throws ReflectiveOperationException {
        this.bridge.getField("types").set(null, Map.of());
        this.bridge.getField("tags").set(null, new Object[0]);
        this.itemBridge.getField("types").set(null, Map.of());
        this.itemBridge.getField("oils").set(null, Set.of());
        this.livingBridge.getField("types").set(null, Map.of());
        this.motionBridge.getField("types").set(null, Map.of());
        this.motionBridge.getField("oils").set(null, Set.of());
    }

    @SuppressWarnings("unchecked")
    @Override
    protected void cleanupEntityEntry(Object key, Object actor) throws Throwable {
        Object2DoubleMap<Object> heights = (Object2DoubleMap<Object>) (Object) this.bound.fluidHeight.invokeExact(actor);
        Set<Object> eyes = (Set<Object>) (Object) this.bound.fluidOnEyes.invokeExact(actor);
        for (Object tag : this.bound.tags) {
            heights.removeDouble(tag);
            eyes.remove(tag);
        }
    }
}
