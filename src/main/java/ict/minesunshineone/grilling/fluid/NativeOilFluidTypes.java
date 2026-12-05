package ict.minesunshineone.grilling.fluid;

import java.lang.reflect.*;
import java.util.*;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.*;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Native source/flow class definitions; registry/state binding is a separate startup transaction. */
public final class NativeOilFluidTypes {
    private NativeOilFluidTypes(){ }
    public static Map<String,Class<?>> loadPair(ClassLoader server)throws ReflectiveOperationException {
        var source=define(server,"Source");var flowing=define(server,"Flowing");
        var loaded=source.include(flowing).load(server,net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy.Default.WRAPPER);
        var result=new HashMap<String,Class<?>>();for(var type:loaded.getAllLoaded().values())result.put(type.getSimpleName(),type);
        return Map.copyOf(result);
    }
    public static DynamicType.Unloaded<?> define(ClassLoader server,String base)throws ReflectiveOperationException {
        if(!base.equals("Source")&&!base.equals("Flowing"))throw new IllegalArgumentException("Unknown oil fluid variant "+base);
        Class<?> parent=Class.forName("net.minecraft.world.level.material.WaterFluid$"+base,false,server);
        Class<?> fluid=Class.forName("net.minecraft.world.level.material.Fluid",false,server);
        DynamicType.Builder<?> builder=new ByteBuddy().subclass(parent).name("ict.minesunshineone.grilling.nativefluid.Oil"+base)
                .defineField("oilSource",fluid,Modifier.PUBLIC).defineField("oilFlowing",fluid,Modifier.PUBLIC)
                .defineField("oilBucket",Class.forName("net.minecraft.world.item.Item",false,server),Modifier.PUBLIC)
                .defineField("oilBlockStates",Map.class,Modifier.PUBLIC)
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
    public static void bind(Object source,Object flowing,Object bucket,Object[] blocks)throws ReflectiveOperationException {
        Objects.requireNonNull(source);Objects.requireNonNull(flowing);Objects.requireNonNull(bucket);
        if(blocks==null||blocks.length!=16||Arrays.stream(blocks).anyMatch(Objects::isNull))throw new IllegalArgumentException("Oil requires all 16 native legacy block levels");
        Class<?> type=source.getClass(),other=flowing.getClass();
        if(!type.getName().equals("ict.minesunshineone.grilling.nativefluid.OilSource")||!other.getName().equals("ict.minesunshineone.grilling.nativefluid.OilFlowing")||type.getClassLoader()!=other.getClassLoader())throw new IllegalArgumentException("Expected one generated oil source/flow class pair");
        ClassLoader server=type.getSuperclass().getClassLoader();Class<?> fluidState=Class.forName("net.minecraft.world.level.material.FluidState",false,server),flow=Class.forName("net.minecraft.world.level.material.FlowingFluid",false,server);
        Class<?> blockState=Class.forName("net.minecraft.world.level.block.state.BlockState",false,server);for(Object block:blocks)if(!blockState.isInstance(block))throw new IllegalArgumentException("Oil block table contains a non-native state");
        Method legacy=flow.getDeclaredMethod("getLegacyLevel",fluidState);legacy.setAccessible(true);
        var mapping=new IdentityHashMap<Object,Object>();
        for(Object fluid:List.of(source,flowing)){
            Object definition=fluid.getClass().getMethod("getStateDefinition").invoke(fluid);
            for(Object state:(Iterable<?>)definition.getClass().getMethod("getPossibleStates").invoke(definition)){
                int index=(int)legacy.invoke(null,state);if(index<0||index>=16)throw new IllegalArgumentException("Invalid native oil level "+index);mapping.put(state,blocks[index]);
            }
        }
        Map<Object,Object> immutable=Collections.unmodifiableMap(mapping);
        // Validate the whole payload before publishing; generated objects retain only native/JDK values.
        for(Class<?> target:List.of(type,other)){
            if(!target.getField("oilBucket").getType().isInstance(bucket))throw new IllegalArgumentException("Oil bucket must be a native item");
            if(!target.getField("oilSource").getType().isInstance(source)||!target.getField("oilFlowing").getType().isInstance(flowing))throw new IllegalArgumentException("Invalid native fluid references");
        }
        for(Object fluid:List.of(source,flowing)){
            fluid.getClass().getField("oilSource").set(fluid,source);fluid.getClass().getField("oilFlowing").set(fluid,flowing);fluid.getClass().getField("oilBucket").set(fluid,bucket);fluid.getClass().getField("oilBlockStates").set(fluid,immutable);
        }
    }
    public static final class Pickup {
        @Advice.OnMethodExit public static void exit(@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){result=Optional.empty();}
    }
    public static final class Same {
        @Advice.OnMethodExit public static void exit(@Advice.Argument(0) Object value,@Advice.FieldValue("oilSource") Object source,@Advice.FieldValue("oilFlowing") Object flowing,@Advice.Return(readOnly=false) boolean result){result=value==source||value==flowing;}
    }
    public static final class Replace {
        @Advice.OnMethodExit public static void exit(@Advice.Argument(3) Object value,@Advice.Argument(4) Object direction,@Advice.FieldValue("oilSource") Object source,@Advice.FieldValue("oilFlowing") Object flowing,@Advice.Return(readOnly=false) boolean result){result=((Enum<?>)direction).name().equals("DOWN")&&value!=source&&value!=flowing;}
    }
    public static final class Legacy {
        @Advice.OnMethodExit public static void exit(@Advice.Argument(0) Object state,@Advice.FieldValue("oilBlockStates") Map<?,?> blocks,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){
            if(blocks==null)throw new IllegalStateException("Oil fluid block states are not bound");result=blocks.get(state);if(result==null)throw new IllegalStateException("Unbound native oil fluid state");
        }
    }
}
