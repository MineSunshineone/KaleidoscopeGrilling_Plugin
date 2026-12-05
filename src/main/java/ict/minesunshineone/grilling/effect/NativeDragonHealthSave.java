package ict.minesunshineone.grilling.effect;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.*;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.*;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Capture before Bukkit values are serialized; never turn the temporary health bonus permanent. */
final class NativeDragonHealthSave implements AutoCloseable {
    static final String TARGET="net.minecraft.world.entity.Entity";
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private boolean closed;
    NativeDragonHealthSave(){
        try{
            Class<?> entity=Class.forName(TARGET),output=Class.forName("net.minecraft.world.level.storage.ValueOutput");
            if(entity.getDeclaredMethod("saveWithoutId",output,boolean.class,boolean.class,boolean.class).getReturnType()!=void.class)throw new IllegalStateException("Native entity save signature changed");
            entity.getDeclaredField("bukkitEntity");
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot bind dragon health serialization",error);}
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException absent){agent=ByteBuddyAgent.install();}instrumentation=agent;
        var failure=new AtomicReference<Throwable>();var changed=new AtomicInteger();
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter(){
                    @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){if(name.equals(TARGET))failure.compareAndSet(null,error);}
                    @Override public void onTransformation(TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,DynamicType dynamic){if(type.getName().equals(TARGET))changed.incrementAndGet();}
                }).type(named(TARGET)).transform((builder,type,loader,module,domain)->builder.visit(Advice.to(Save.class).on(named("saveWithoutId").and(takesArguments(4))))).installOn(instrumentation);
        if(failure.get()!=null||changed.get()!=1){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Dragon health save hook was not installed",failure.get());}
    }
    public static final class Save {
        @Advice.OnMethodEnter(suppress=Throwable.class)
        public static Runnable enter(@Advice.FieldValue(value="bukkitEntity",typing=Assigner.Typing.DYNAMIC) Object entity)throws ReflectiveOperationException{
            if(!(entity instanceof LivingEntity living)||!Bukkit.isOwnedByCurrentRegion(living))return null;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return null;
            return (Runnable)plugin.getClass().getMethod("ictDragonHealthSave",LivingEntity.class).invoke(plugin,living);
        }
        @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
        public static void exit(@Advice.Enter Runnable restore){if(restore!=null)restore.run();}
    }
    @Override public void close(){if(closed)return;closed=true;if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Dragon health save hook reset rejected");}
}
