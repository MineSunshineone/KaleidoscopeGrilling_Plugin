package ict.minesunshineone.kaleidoscope.util;

import java.lang.invoke.*;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;

/** Roll back transient entities even after plugin schedulers stop; no chunk loading or foreign-region removal. */
public final class OwnedEntityCleanup {
    private static EntityRollbackRecovery recovery;
    public static synchronized void install(org.bukkit.plugin.Plugin plugin){
        try{
            var next=new EntityRollbackRecovery(new EntityRollbackLedger(plugin.getDataFolder().toPath().resolve("rollback-entities-v1.txt")),plugin.getLogger());
            if(recovery!=null)org.bukkit.event.HandlerList.unregisterAll(recovery);
            Bukkit.getPluginManager().registerEvents(next,plugin);recovery=next;next.recoverLoaded(plugin);
        }catch(java.io.IOException error){throw new IllegalStateException("Cannot read entity rollback records; original file retained",error);}
    }
    private static synchronized void remember(UUID id,Logger logger){
        if(recovery==null){logger.severe("Entity rollback recovery is not installed: "+id);return;}
        try{recovery.remember(id);}catch(java.io.IOException error){logger.log(Level.SEVERE,"Cannot persist entity rollback UUID "+id+"; only in-memory recovery is available",error);}
    }
    private record Bindings(MethodHandle scheduler,MethodHandle schedule,MethodHandle raw,MethodHandle bukkit,MethodHandle reason,MethodHandle uuid,Object discarded,Object killed){ }
    private static final class Native {
        static final Bindings API=resolve();
        private static Bindings resolve(){try{
            var lookup=MethodHandles.lookup();Class<?> craft=Class.forName("org.bukkit.craftbukkit.entity.CraftEntity"),scheduler=Class.forName("io.papermc.paper.threadedregions.EntityScheduler"),actor=Class.forName("net.minecraft.world.entity.Entity"),reason=Class.forName("net.minecraft.world.entity.Entity$RemovalReason");
            return new Bindings(lookup.unreflectGetter(craft.getField("taskScheduler")).asType(MethodType.methodType(Object.class,Object.class)),
                lookup.unreflect(scheduler.getMethod("schedule",Consumer.class,Consumer.class,long.class)).asType(MethodType.methodType(boolean.class,Object.class,Consumer.class,Consumer.class,long.class)),
                lookup.unreflect(craft.getMethod("getHandleRaw")).asType(MethodType.methodType(Object.class,Object.class)),
                lookup.unreflect(actor.getMethod("getBukkitEntity")).asType(MethodType.methodType(Object.class,Object.class)),
                lookup.unreflect(actor.getMethod("getRemovalReason")).asType(MethodType.methodType(Object.class,Object.class)),
                lookup.unreflect(actor.getMethod("getUUID")).asType(MethodType.methodType(UUID.class,Object.class)),reason.getField("DISCARDED").get(null),reason.getField("KILLED").get(null));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Unsupported native entity cleanup API",error);}}
    }
    private OwnedEntityCleanup(){ }
    public static boolean discard(Entity entity,Logger logger){
        try{
            if(Bukkit.isOwnedByCurrentRegion(entity)){entity.remove();boolean removed=terminal(Native.API,(Object)Native.API.raw.invokeExact((Object)entity),logger);if(!removed)remember(entity.getUniqueId(),logger);return removed;}
            remember(entity.getUniqueId(),logger);
            return queue(entity,logger);
        }catch(Throwable error){remember(entity.getUniqueId(),logger);logger.log(Level.SEVERE,"Cannot roll back an uncommitted entity",error);return false;}
    }
    static boolean queue(Entity entity,Logger logger){
        try{
            var api=Native.API;Object scheduler=api.scheduler.invokeExact((Object)entity),original=api.raw.invokeExact((Object)entity);UUID id=(UUID)api.uuid.invokeExact(original);
            Consumer<Object> run=actor->{try{((Entity)(Object)api.bukkit.invokeExact(actor)).remove();terminal(api,actor,logger);}catch(Throwable error){logger.log(Level.SEVERE,"Deferred entity rollback failed: "+id,error);}};
            Consumer<Object> retired=actor->{try{terminal(api,actor,logger);}catch(Throwable error){logger.log(Level.SEVERE,"Cannot inspect retired rollback entity: "+id,error);}};
            if((boolean)api.schedule.invokeExact(scheduler,(Consumer)run,(Consumer)retired,1L))return true;
            return terminal(api,(Object)api.raw.invokeExact((Object)entity),logger);
        }catch(Throwable error){logger.log(Level.SEVERE,"Cannot enqueue an uncommitted entity rollback",error);return false;}
    }
    private static boolean terminal(Bindings api,Object actor,Logger logger)throws Throwable{
        Object reason=api.reason.invokeExact(actor);if(reason==api.discarded||reason==api.killed)return true;
        UUID id=(UUID)api.uuid.invokeExact(actor);logger.warning("Uncommitted entity rollback retired without destruction: "+id+" ("+(reason==null?"unknown":((Enum<?>)reason).name())+"); recovery remains pending on entity load");return false;
    }
}
