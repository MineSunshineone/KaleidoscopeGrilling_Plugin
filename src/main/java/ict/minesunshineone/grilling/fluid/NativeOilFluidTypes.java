package ict.minesunshineone.grilling.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.WaterFluid;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.FieldAccessor;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.FixedValue;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.StubMethod;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Native source/flow class definitions; registry/state binding is a separate startup transaction. */
public final class NativeOilFluidTypes {
    private NativeOilFluidTypes() {
    }

    public static Map<String, Class<?>> loadPair(ClassLoader server) throws ReflectiveOperationException {
        DynamicType.Unloaded<?> source = define(server, "Source");
        DynamicType.Unloaded<?> flowing = define(server, "Flowing");
        DynamicType.Loaded<?> loaded = source.include(flowing).load(server, ClassLoadingStrategy.Default.WRAPPER);
        Map<String, Class<?>> result = new HashMap<>();
        for (Class<?> type : loaded.getAllLoaded().values()) {
            result.put(type.getSimpleName(), type);
        }
        return Map.copyOf(result);
    }

    public static DynamicType.Unloaded<?> define(ClassLoader server, String base) throws ReflectiveOperationException {
        Class<?> parent = switch (base) {
            case "Source" -> WaterFluid.Source.class;
            case "Flowing" -> WaterFluid.Flowing.class;
            default -> throw new IllegalArgumentException("Unknown oil fluid variant " + base);
        };
        DynamicType.Builder<?> builder = new ByteBuddy().subclass(parent)
                .name("ict.minesunshineone.grilling.nativefluid.Oil" + base)
                .defineField("oilSource", Fluid.class, Modifier.PUBLIC)
                .defineField("oilFlowing", Fluid.class, Modifier.PUBLIC)
                .defineField("oilBucket", Item.class, Modifier.PUBLIC)
                .defineField("oilBlockStates", Map.class, Modifier.PUBLIC)
                .method(named("getSource").and(takesArguments(0))).intercept(FieldAccessor.ofField("oilSource"))
                .method(named("getFlowing").and(takesArguments(0))).intercept(FieldAccessor.ofField("oilFlowing"))
                .method(named("getBucket")).intercept(FieldAccessor.ofField("oilBucket"))
                .method(named("isSame")).intercept(Advice.to(Same.class).wrap(StubMethod.INSTANCE))
                .method(named("canBeReplacedWith")).intercept(Advice.to(Replace.class).wrap(StubMethod.INSTANCE))
                .method(named("createLegacyBlock")).intercept(Advice.to(Legacy.class).wrap(StubMethod.INSTANCE))
                .method(named("canConvertToSource")).intercept(FixedValue.value(false))
                .method(named("entityInside").or(named("animateTick"))).intercept(StubMethod.INSTANCE)
                .method(named("getDripParticle")).intercept(FixedValue.nullValue())
                .method(named("getExplosionResistance")).intercept(FixedValue.value(1f))
                .method(named("getPickupSound")).intercept(Advice.to(Pickup.class).wrap(StubMethod.INSTANCE))
                .method(named("getTickDelay")).intercept(FixedValue.value(5))
                .method(named("getDropOff")).intercept(FixedValue.value(1))
                .method(named("getSlopeFindDistance")).intercept(FixedValue.value(4));
        return builder.make();
    }

    public static void bind(Object source, Object flowing, Object bucket, Object[] blocks) throws ReflectiveOperationException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(flowing);
        Objects.requireNonNull(bucket);
        if (blocks == null || blocks.length != 16 || Arrays.stream(blocks).anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Oil requires all 16 native legacy block levels");
        }
        Class<?> type = source.getClass();
        Class<?> other = flowing.getClass();
        if (!type.getName().equals("ict.minesunshineone.grilling.nativefluid.OilSource")
                || !other.getName().equals("ict.minesunshineone.grilling.nativefluid.OilFlowing")
                || type.getClassLoader() != other.getClassLoader()) {
            throw new IllegalArgumentException("Expected one generated oil source/flow class pair");
        }
        for (Object block : blocks) {
            if (!(block instanceof BlockState)) {
                throw new IllegalArgumentException("Oil block table contains a non-native state");
            }
        }
        if (!(bucket instanceof Item)) {
            throw new IllegalArgumentException("Oil bucket must be a native item");
        }
        if (!(source instanceof Fluid sourceFluid) || !(flowing instanceof Fluid flowingFluid)) {
            throw new IllegalArgumentException("Invalid native fluid references");
        }
        Method legacy = FlowingFluid.class.getDeclaredMethod("getLegacyLevel", FluidState.class);
        legacy.setAccessible(true);
        Map<Object, Object> mapping = new IdentityHashMap<>();
        for (Fluid fluid : List.of(sourceFluid, flowingFluid)) {
            for (FluidState state : fluid.getStateDefinition().getPossibleStates()) {
                int index = (int) legacy.invoke(null, state);
                if (index < 0 || index >= 16) {
                    throw new IllegalArgumentException("Invalid native oil level " + index);
                }
                mapping.put(state, blocks[index]);
            }
        }
        Map<Object, Object> immutable = Collections.unmodifiableMap(mapping);
        // Validate the whole payload before publishing; generated objects retain only native/JDK values.
        for (Fluid fluid : List.of(sourceFluid, flowingFluid)) {
            fluid.getClass().getField("oilSource").set(fluid, sourceFluid);
            fluid.getClass().getField("oilFlowing").set(fluid, flowingFluid);
            fluid.getClass().getField("oilBucket").set(fluid, bucket);
            fluid.getClass().getField("oilBlockStates").set(fluid, immutable);
        }
    }

    public static final class Pickup {
        @Advice.OnMethodExit
        public static void exit(@Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) {
            result = Optional.empty();
        }
    }

    public static final class Same {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.Argument(0) Object value,
                @Advice.FieldValue("oilSource") Object source,
                @Advice.FieldValue("oilFlowing") Object flowing,
                @Advice.Return(readOnly = false) boolean result
        ) {
            result = value == source || value == flowing;
        }
    }

    public static final class Replace {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.Argument(3) Object value,
                @Advice.Argument(4) Object direction,
                @Advice.FieldValue("oilSource") Object source,
                @Advice.FieldValue("oilFlowing") Object flowing,
                @Advice.Return(readOnly = false) boolean result
        ) {
            result = ((Enum<?>) direction).name().equals("DOWN") && value != source && value != flowing;
        }
    }

    public static final class Legacy {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.Argument(0) Object state,
                @Advice.FieldValue("oilBlockStates") Map<?, ?> blocks,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result
        ) {
            if (blocks == null) {
                throw new IllegalStateException("Oil fluid block states are not bound");
            }
            result = blocks.get(state);
            if (result == null) {
                throw new IllegalStateException("Unbound native oil fluid state");
            }
        }
    }
}
