package ict.minesunshineone.grilling.worldgen;

import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;

/** Server-lifetime native codecs; plugin-owned placement callbacks are detached when the module stops. */
public final class NativePepperTypes {
    public static final String FEATURE_ID="kaleidoscope_grilling:pepper_tree",FILTER_ID="kaleidoscope_grilling:pepper_biome_filter";
    private static Class<?> featureType,filterType;
    private static Object featureCodec,filterCodec;
    private static MethodHandle contextLevel,biome,isTag;
    private static volatile boolean installed;
    private static volatile BiFunction<String,Object[],Boolean> handler;
    private NativePepperTypes(){ }
    public static synchronized void register(){
        try{
            var registry=type("net.minecraft.core.Registry");var id=type("net.minecraft.resources.Identifier");var builtins=type("net.minecraft.core.registries.BuiltInRegistries");
            Object features=builtins.getField("FEATURE_TYPE").get(null),filters=builtins.getField("PLACEMENT_MODIFIER_TYPE").get(null);Method parse=id.getMethod("parse",String.class);Object featureKey=parse.invoke(null,FEATURE_ID),filterKey=parse.invoke(null,FILTER_ID);
            if(installed){if(registry.getMethod("getValue",id).invoke(features,featureKey)!=featureCodec||registry.getMethod("getValue",id).invoke(filters,filterKey)!=filterCodec)throw new IllegalStateException("Native pepper codec ownership changed");return;}
            if((boolean)registry.getMethod("containsKey",id).invoke(features,featureKey)||(boolean)registry.getMethod("containsKey",id).invoke(filters,filterKey))throw new IllegalStateException("Pepper native type already registered by another provider");
            featureType=type("net.minecraft.world.level.levelgen.feature.Feature");filterType=type("net.minecraft.world.level.levelgen.placement.PlacementFilter");if(!featureType.isInterface()||!filterType.isInterface())throw new IllegalStateException("Unsupported native feature API");
            var lookup=MethodHandles.publicLookup();Class<?> pos=type("net.minecraft.core.BlockPos"),tag=type("net.minecraft.tags.TagKey");
            contextLevel=lookup.unreflect(type("net.minecraft.world.level.levelgen.placement.PlacementContext").getMethod("getLevel")).asType(MethodType.methodType(Object.class,Object.class));
            biome=lookup.unreflect(type("net.minecraft.world.level.LevelReader").getMethod("getBiome",pos)).asType(MethodType.methodType(Object.class,Object.class,Object.class));isTag=lookup.unreflect(type("net.minecraft.core.Holder").getMethod("is",tag)).asType(MethodType.methodType(boolean.class,Object.class,Object.class));
            featureCodec=codec("profile",FEATURE_ID,value->create(false,value),value->node(value,false).name);filterCodec=codec("biome_tag","minecraft:is_forest",value->create(true,value),value->node(value,true).name);
            // Validate both frozen registries before either irreversible ID is published.
            validate(features);validate(filters);append(features,featureKey,featureCodec);append(filters,filterKey,filterCodec);installed=true;
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot register native pepper codecs; cold startup required",error);}
    }
    private static Object codec(String field,String fallback,Function<String,Object> decode,Function<Object,String> encode)throws ReflectiveOperationException{
        var codec=type("com.mojang.serialization.Codec");Object string=codec.getField("STRING").get(null),value=codec.getMethod("optionalFieldOf",String.class,Object.class).invoke(string,field,fallback);
        Function<Object,Object> reader=input->result(()->decode.apply((String)input)),writer=input->result(()->encode.apply(input));
        return type("com.mojang.serialization.MapCodec").getMethod("flatXmap",Function.class,Function.class).invoke(value,reader,writer);
    }
    private static Object result(Supplier<Object> value){try{var result=type("com.mojang.serialization.DataResult");try{return result.getMethod("success",Object.class).invoke(null,value.get());}catch(RuntimeException error){return result.getMethod("error",Supplier.class).invoke(null,(Supplier<String>)error::getMessage);}}catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot report native pepper codec result",error);}}
    private static void validate(Object registry)throws ReflectiveOperationException{var mapped=type("net.minecraft.core.MappedRegistry");if(!field(mapped,"frozen").getBoolean(registry)||field(mapped,"unregisteredIntrusiveHolders").get(registry)!=null)throw new IllegalStateException("Pepper types require fully frozen native registries");}
    private static void append(Object registry,Object name,Object codec)throws ReflectiveOperationException{
        var mapped=type("net.minecraft.core.MappedRegistry");var frozen=field(mapped,"frozen");var temporary=field(mapped,"temporaryUnfrozenMap");@SuppressWarnings("unchecked") var temp=(Map<Object,Object>)temporary.get(registry);var before=new HashMap<>(temp);
        synchronized(registry){frozen.setBoolean(registry,false);try{
            Object holder=type("net.minecraft.core.Registry").getMethod("registerForHolder",type("net.minecraft.core.Registry"),type("net.minecraft.resources.Identifier"),Object.class).invoke(null,registry,name,codec);var reference=type("net.minecraft.core.Holder$Reference");var bindValue=reference.getDeclaredMethod("bindValue",Object.class);var bindTags=reference.getDeclaredMethod("bindTags",Collection.class);bindValue.setAccessible(true);bindTags.setAccessible(true);bindValue.invoke(holder,codec);bindTags.invoke(holder,List.of());
        }finally{frozen.setBoolean(registry,true);temp.clear();temp.putAll(before);}}
    }
    public static Object feature(String profile){requireInstalled();return create(false,profile);}
    public static Object filter(String tag){requireInstalled();return create(true,tag);}
    public static synchronized void bind(BiFunction<String,Object[],Boolean> callback){requireInstalled();if(handler!=null)throw new IllegalStateException("Pepper placement handler is already bound");handler=Objects.requireNonNull(callback);}
    public static synchronized void unbind(BiFunction<String,Object[],Boolean> callback){if(handler==callback)handler=null;}
    private static void requireInstalled(){if(!installed)throw new IllegalStateException("Pepper native codecs were not bootstrapped before datapack discovery");}
    private static Object create(boolean filter,String name){
        try{Object parsed=type("net.minecraft.resources.Identifier").getMethod("parse",String.class).invoke(null,name);String normalized=parsed.toString();Object tag=null;
            if(filter)tag=type("net.minecraft.tags.TagKey").getMethod("create",type("net.minecraft.resources.ResourceKey"),type("net.minecraft.resources.Identifier")).invoke(null,type("net.minecraft.core.registries.Registries").getField("BIOME").get(null),parsed);
            return Proxy.newProxyInstance(featureType.getClassLoader(),new Class<?>[]{filter?filterType:featureType},new Node(filter,normalized,tag));
        }catch(ReflectiveOperationException error){throw new IllegalArgumentException("Invalid native pepper profile/tag: "+name,error);}
    }
    private static Node node(Object value,boolean filter){if(!Proxy.isProxyClass(value.getClass())||!(Proxy.getInvocationHandler(value) instanceof Node node)||node.filter!=filter)throw new IllegalArgumentException("Foreign pepper feature/filter");return node;}
    private record Node(boolean filter,String name,Object tag) implements InvocationHandler {
        @Override public Object invoke(Object proxy,Method method,Object[] args)throws Throwable{return switch(method.getName()){
            case "place"->{var current=handler;yield current!=null&&Boolean.TRUE.equals(current.apply(name,args));}
            case "shouldPlace"->{Object level=contextLevel.invokeExact(args[0]),holder=biome.invokeExact(level,args[2]);yield (boolean)isTag.invokeExact(holder,tag);}
            case "codec"->filter?filterCodec:featureCodec;
            case "toString"->(filter?FILTER_ID:FEATURE_ID)+"["+name+"]";case "hashCode"->System.identityHashCode(proxy);case "equals"->proxy==args[0];
            default->{if(method.isDefault())yield InvocationHandler.invokeDefault(proxy,method,args);throw new UnsupportedOperationException(method.toString());}
        };}
    }
    private static Class<?> type(String name)throws ClassNotFoundException{return Class.forName(name);}
    private static Field field(Class<?> type,String name)throws NoSuchFieldException{var field=type.getDeclaredField(name);field.setAccessible(true);return field;}
}
