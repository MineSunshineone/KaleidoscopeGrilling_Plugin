package ict.minesunshineone.grilling.recipe;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.*;
import java.util.function.Function;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** CE's definition-less vanilla fallback has no configurable per-recipe remainder. */
public final class NativeSkewerBookRemainder implements AutoCloseable {
    public static final String TARGET="net.momirealms.craftengine.bukkit.nms.v26_3.recipe.RecipeHelper";
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public NativeSkewerBookRemainder(){
        Class<?> helper;
        try{
            helper=Class.forName(TARGET,false,CraftEngine.class.getClassLoader());
            var method=helper.getDeclaredMethod("craftingRemainer",net.momirealms.craftengine.core.util.Key.class,Class.forName("net.minecraft.world.item.ItemStack"));
            if(!java.lang.reflect.Modifier.isStatic(method.getModifiers())||!method.getReturnType().getName().equals("net.minecraft.world.item.ItemStack"))throw new NoSuchMethodException("Unexpected remainder signature");
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Unsupported CE native recipe remainder binding",error);}
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException missing){agent=ByteBuddyAgent.install();}instrumentation=agent;
        var failure=new AtomicReference<Throwable>();var installed=new AtomicBoolean();
        // Preserve CE's shipped generic annotations; the JVM still verifies the transformed class.
        transformer=new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED)).disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter(){
                    @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType){installed.set(true);}
                }).type(named(TARGET),is(helper.getClassLoader()))
                .transform((builder,type,loader,module,domain)->builder.visit(Advice.to(RemainderAdvice.class,BridgeBytecode.locator(getClass().getClassLoader())).on(named("craftingRemainer").and(isStatic()).and(takesArguments(2)))))
                .installOn(instrumentation);
        if(failure.get()!=null||!installed.get()){transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native skewer recording remainder was not installed",failure.get());}
    }
    @Override public void close(){if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Native skewer recording remainder reset rejected");}
    public static final class RemainderAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes","unchecked"})
        public static Object enter(@Advice.Argument(0) Object recipe,@Advice.Argument(1) Object stack)throws ReflectiveOperationException{
            if(recipe==null||!"kaleidoscope_grilling:record_skewer_recipe".equals(recipe.toString()))return null;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return null;
            Object callback=plugin.getClass().getMethod("ictSkewerBookRemainderHandler").invoke(plugin);
            return callback instanceof Function handler?handler.apply(stack):null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object remainder,@Advice.Return(readOnly=false,typing=Assigner.Typing.DYNAMIC) Object result){if(remainder!=null)result=remainder;}
    }
}
