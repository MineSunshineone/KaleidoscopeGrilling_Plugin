package ict.minesunshineone.grilling.fluid;

import java.lang.reflect.*;
import java.util.*;

/** Cold-start registration only: callers must run before worlds/tick threads can observe new fluids. */
public final class NativeOilRegistry {
    public static final List<String> IDS=List.of("canola_oil","secret_chili_oil","premium_chili_oil");
    public record Pair(Object source,Object flowing){ }
    private NativeOilRegistry(){ }
    public static Map<String,Pair> register(ClassLoader server)throws ReflectiveOperationException {
        var registryType=Class.forName("net.minecraft.core.Registry",false,server);
        var mappedType=Class.forName("net.minecraft.core.MappedRegistry",false,server);
        var nativeFluid=Class.forName("net.minecraft.world.level.material.Fluid",false,server);
        var identifier=Class.forName("net.minecraft.resources.Identifier",false,server);
        Object registry=Class.forName("net.minecraft.core.registries.BuiltInRegistries",false,server).getField("FLUID").get(null);
        Method parse=identifier.getMethod("parse",String.class),contains=registryType.getMethod("containsKey",identifier);
        var names=new LinkedHashMap<String,Object>();
        for(String id:IDS)for(String prefix:List.of("","flowing_")){
            String name="kaleidoscope_grilling:"+prefix+id;Object key=parse.invoke(null,name);
            if((boolean)contains.invoke(registry,key))throw new IllegalStateException("Oil fluid already registered; refusing replacement: "+name);
            names.put(name,key);
        }
        Field frozen=field(mappedType,"frozen"),intrusive=field(mappedType,"unregisteredIntrusiveHolders"),temporary=field(mappedType,"temporaryUnfrozenMap");
        if(!frozen.getBoolean(registry)||intrusive.get(registry)!=null)throw new IllegalStateException("Oil registration requires a frozen, fully bound fluid registry");
        Method register=registryType.getMethod("registerForHolder",registryType,identifier,Object.class);
        var holderType=Class.forName("net.minecraft.core.Holder$Reference",false,server);
        Method bindValue=holderType.getDeclaredMethod("bindValue",Object.class),bindTags=holderType.getDeclaredMethod("bindTags",Collection.class);bindValue.setAccessible(true);bindTags.setAccessible(true);
        Object stateIds=nativeFluid.getField("FLUID_STATE_REGISTRY").get(null);Method add=stateIds.getClass().getMethod("add",Object.class);
        var classes=NativeOilFluidTypes.loadPair(server);var pairs=new LinkedHashMap<String,Pair>();
        @SuppressWarnings("unchecked") Map<Object,Object> temp=(Map<Object,Object>)temporary.get(registry);var previousTemp=new HashMap<>(temp);
        synchronized(registry){
            // Do not call freeze(): it rejects the already-bound tags and would rebuild external registry views.
            frozen.setBoolean(registry,false);intrusive.set(registry,new IdentityHashMap<>());
            try{
                for(String id:IDS){
                    Object source=classes.get("OilSource").getConstructor().newInstance(),flowing=classes.get("OilFlowing").getConstructor().newInstance();
                    for(Object fluid:List.of(source,flowing)){fluid.getClass().getField("oilSource").set(fluid,source);fluid.getClass().getField("oilFlowing").set(fluid,flowing);}
                    pairs.put(id,new Pair(source,flowing));
                }
                for(var entry:pairs.entrySet())for(boolean source:new boolean[]{true,false}){
                    Object fluid=source?entry.getValue().source:entry.getValue().flowing;
                    Object holder=register.invoke(null,registry,names.get("kaleidoscope_grilling:"+(source?"":"flowing_")+entry.getKey()),fluid);
                    bindValue.invoke(holder,fluid);bindTags.invoke(holder,List.of());
                    Object definition=nativeFluid.getMethod("getStateDefinition").invoke(fluid);
                    for(Object state:(Iterable<?>)definition.getClass().getMethod("getPossibleStates").invoke(definition))add.invoke(stateIds,state);
                }
                if(!((Map<?,?>)intrusive.get(registry)).isEmpty())throw new IllegalStateException("Unbound intrusive oil fluid holders");
            }catch(ReflectiveOperationException|RuntimeException|Error failure){
                // Registry IDs cannot be removed safely once exposed: abort startup rather than continue partially enabled.
                throw new IllegalStateException("Oil registry installation failed; startup must abort and restart",failure);
            }finally{
                intrusive.set(registry,null);frozen.setBoolean(registry,true);temp.clear();temp.putAll(previousTemp);
            }
        }
        return Collections.unmodifiableMap(pairs);
    }
    private static Field field(Class<?> type,String name)throws ReflectiveOperationException{var value=type.getDeclaredField(name);value.setAccessible(true);return value;}
}
