package ict.minesunshineone.grilling.worldgen;

import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.core.BlockPosProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.chunk.ChunkAccessProxy;
import net.momirealms.craftengine.bukkit.plugin.injector.WorldStorageInjector;
import net.momirealms.craftengine.bukkit.world.BukkitWorldManager;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import java.lang.invoke.*;
import java.util.*;
import java.util.function.Supplier;

/** Reuse the actual 26.3 placement modifiers, feature placer and worldgen random source. */
final class PepperGenerationAccess {
    private static final Class<?> LEVEL=type("net.minecraft.world.level.WorldGenLevel"),RANDOM=type("net.minecraft.util.RandomSource"),POS=BlockPosProxy.CLASS;
    private static final Class<?> SERVER_LEVEL=type("net.minecraft.server.level.ServerLevel");
    private static final Class<?> PLACED=type("net.minecraft.world.level.levelgen.placement.PlacedFeature"),HOLDER=type("net.minecraft.core.Holder");
    private static final MethodHandle FEATURES=method(type("net.minecraft.world.level.biome.FeatureSorter$StepFeatureData"),"features",MethodType.methodType(List.class,Object.class));
    private static final MethodHandle PLACE=method(type("net.minecraft.world.level.levelgen.placement.FeaturePlacer"),"placeWithBiomeCheck",MethodType.methodType(boolean.class,Object.class,Object.class,Object.class,Object.class),PLACED,RANDOM,POS);
    private static final MethodHandle HAS_CHUNK=method(type("net.minecraft.world.level.LevelReader"),"hasChunk",MethodType.methodType(boolean.class,Object.class,int.class,int.class),int.class,int.class);
    private static final Class<?> CHUNK_STATUS=type("net.minecraft.world.level.chunk.status.ChunkStatus");
    private static final Object EMPTY_CHUNK=field(CHUNK_STATUS,"EMPTY");
    private static final MethodHandle GET_CHUNK=method(type("net.minecraft.world.level.LevelReader"),"getChunk",MethodType.methodType(Object.class,Object.class,int.class,int.class,Object.class,boolean.class),int.class,int.class,CHUNK_STATUS,boolean.class);
    private static final MethodHandle SECTION=method(type("net.minecraft.world.level.LevelHeightAccessor"),"getSectionIndex",MethodType.methodType(int.class,Object.class,int.class),int.class);
    private static final MethodHandle OUTSIDE=method(type("net.minecraft.world.level.LevelHeightAccessor"),"isOutsideBuildHeight",MethodType.methodType(boolean.class,Object.class,Object.class),POS);
    private static final MethodHandle WRITABLE=method(LEVEL,"ensureCanWrite",MethodType.methodType(boolean.class,Object.class,Object.class),POS);
    private static final MethodHandle HAS_ENTITY=method(type("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase"),"hasBlockEntity",MethodType.methodType(boolean.class,Object.class));
    private static final MethodHandle GENERATING=method(LEVEL,"setCurrentlyGenerating",MethodType.methodType(void.class,Object.class,Supplier.class),Supplier.class);
    private PepperGenerationAccess() { }
    static boolean area(Object level,int x,int z){
        if(!SERVER_LEVEL.isInstance(level))return true;var world=LevelProxy.INSTANCE.getWorld(level);
        for(int cx=(x-1)>>4;cx<=((x+1)>>4);cx++)for(int cz=(z-1)>>4;cz<=((z+1)>>4);cz++)if(!world.isChunkLoaded(cx,cz)||!org.bukkit.Bukkit.isOwnedByCurrentRegion(world,cx,cz))return false;
        return true;
    }
    @SuppressWarnings({"rawtypes","unchecked"}) static int stage(){return Enum.valueOf((Class)type("net.minecraft.world.level.levelgen.GenerationStep$Decoration"),"VEGETAL_DECORATION").ordinal();}
    static Object placed(Key id,int rarity,int depth,String heightmap,Key biomeTag) {
        Object holder=BukkitWorldManager.instance().configuredFeatureHolderById(id);
        if(holder==null&&id.asString().equals(NativePepperTypes.FEATURE_ID))throw new IllegalStateException("Pepper configured feature datapack was not discovered; cold start required");
        try {
            if(holder==null)holder=HOLDER.getMethod("direct",Object.class).invoke(null,NativePepperTypes.feature(id.asString()));
            Class<?> heights=type("net.minecraft.world.level.levelgen.Heightmap$Types");Object height=heights.getField(heightmap).get(null);
            List<Object> modifiers=List.of(type("net.minecraft.world.level.levelgen.placement.RarityFilter").getMethod("onAverageOnceEvery",int.class).invoke(null,rarity),
                type("net.minecraft.world.level.levelgen.placement.InSquarePlacement").getMethod("spread").invoke(null),
                type("net.minecraft.world.level.levelgen.placement.SurfaceWaterDepthFilter").getMethod("forMaxDepth",int.class).invoke(null,depth),
                type("net.minecraft.world.level.levelgen.placement.HeightmapPlacement").getMethod("onHeightmap",heights).invoke(null,height),NativePepperTypes.filter(biomeTag.asString()));
            return PLACED.getConstructor(HOLDER,List.class).newInstance(holder,modifiers);
        } catch(ReflectiveOperationException error){throw failure(error);}
    }
    static Object registeredPlaced(Key id){try{Object holder=BukkitWorldManager.instance().placedFeatureHolderById(id);return holder==null?null:HOLDER.getMethod("value").invoke(holder);}catch(ReflectiveOperationException error){throw failure(error);}}
    static boolean contains(Object data,Object placed){try{return placed!=null&&((List<?>)FEATURES.invokeExact(data)).contains(placed);}catch(Throwable error){throw failure(error);}}
    static int featureCount(Object data){try{return ((List<?>)FEATURES.invokeExact(data)).size();}catch(Throwable error){throw failure(error);}}
    static boolean place(Object placer,Object placed,Object random,Object origin){try{return (boolean)PLACE.invokeExact(placer,placed,random,origin);}catch(Throwable error){throw failure(error);}}
    static boolean readable(Object level,Object pos,int x,int z){try{return !(boolean)OUTSIDE.invokeExact(level,pos) && (boolean)HAS_CHUNK.invokeExact(level,x>>4,z>>4);}catch(Throwable error){throw failure(error);}}
    static boolean writable(Object level,Object pos){try{return (boolean)WRITABLE.invokeExact(level,pos);}catch(Throwable error){throw failure(error);}}
    static boolean tracked(Object level,int x,int y,int z,Map<Long,Object[]> chunks) {
        long key=((long)(x>>4)<<32)^((z>>4)&0xffffffffL);
        try {
            Object[] sections=chunks.get(key);
            if(sections==null) {
                Object chunk=(Object)GET_CHUNK.invokeExact(level,x>>4,z>>4,EMPTY_CHUNK,false);if(chunk==null)return false;
                sections=ChunkAccessProxy.INSTANCE.getSections(chunk);chunks.put(key,sections);
            }
            int index=(int)SECTION.invokeExact(level,y);
            return index>=0&&index<sections.length&&WorldStorageInjector.isSectionInjected(sections[index]);
        } catch(Throwable error){throw failure(error);}
    }
    static boolean blockEntity(Object state){try{return (boolean)HAS_ENTITY.invokeExact(state);}catch(Throwable error){throw failure(error);}}
    static void generating(Object level,Supplier<String> label){try{GENERATING.invokeExact(level,(Supplier)label);}catch(Throwable error){throw failure(error);}}
    private static Class<?> type(String name){try{return Class.forName(name);}catch(ClassNotFoundException error){throw new ExceptionInInitializerError(error);}}
    private static Object field(Class<?> owner,String name){try{return owner.getField(name).get(null);}catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    private static MethodHandle method(Class<?> owner,String name,MethodType signature,Class<?>... args){try{return MethodHandles.publicLookup().unreflect(owner.getMethod(name,args)).asType(signature);}catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    private static IllegalStateException failure(Throwable error){return new IllegalStateException("Native pepper placement failed",error);}
}
