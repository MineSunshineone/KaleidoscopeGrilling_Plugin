package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Hook native use/finish boundaries; consumption and cancellation remain in the native bodies. */
public final class HotFoodUseBridge implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final ConcurrentMap<UUID,Integer> clock;
    private final AtomicBoolean clockInstalled;
    public ConcurrentMap<UUID,Integer> clock(){return clock;}
    @SuppressWarnings("unchecked")
    public HotFoodUseBridge() {
        try {
            var living = Class.forName("net.minecraft.world.entity.LivingEntity");
            living.getMethod("startUsingItem", Class.forName("net.minecraft.world.InteractionHand"), boolean.class);
            living.getMethod("completeUsingItem"); living.getMethod("stopUsingItem");
            living.getMethod("releaseUsingItem");
            living.getMethod("getTicksUsingItem");living.getDeclaredField("useItemRemaining");living.getDeclaredField("totalEatTimeTicks");
            Class.forName("net.minecraft.world.item.ItemStack").getMethod("finishUsingItem", Class.forName("net.minecraft.world.level.Level"), living);
            String name="ict.minesunshineone.grilling.item.SkewerUseClock";Class<?> bridge;
            try{bridge=Class.forName(name,false,living.getClassLoader());}catch(ClassNotFoundException missing){var locator=ict.minesunshineone.kaleidoscope.util.BridgeBytecode.locator(getClass().getClassLoader());bridge=new ByteBuddy().redefine(TypePool.Default.of(locator).describe(name).resolve(),locator).make().load(living.getClassLoader(),ClassLoadingStrategy.Default.INJECTION).getLoaded();}
            clock=(ConcurrentMap<UUID,Integer>)bridge.getField("offsets").get(null);clockInstalled=(AtomicBoolean)bridge.getField("installed").get(null);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native food-use methods are unavailable", error); }
        Instrumentation agent; try { agent = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException missing) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent;
        if(!clockInstalled.compareAndSet(false,true))throw new IllegalStateException("Eating clock is already installed");clock.clear();
        AtomicReference<Throwable> failure = new AtomicReference<>(); Set<String> transformed = ConcurrentHashMap.newKeySet();
        try{transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType) { transformed.add(type.getName()); }
                }).type(namedOneOf("net.minecraft.world.entity.LivingEntity", "net.minecraft.world.item.ItemStack"))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith("ItemStack")
                        ? builder.visit(Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2))))
                        : builder.visit(Advice.to(StartAdvice.class).on(named("startUsingItem").and(takesArguments(2))))
                        .visit(Advice.to(CompleteAdvice.class).on(named("completeUsingItem").and(takesArguments(0))))
                        .visit(Advice.to(StopAdvice.class).on(named("stopUsingItem").and(takesArguments(0))))
                        .visit(Advice.to(ReleaseAdvice.class).on(named("releaseUsingItem").and(takesArguments(0))))
                        .visit(Advice.to(ElapsedAdvice.class).on(named("getTicksUsingItem").and(takesArguments(0)))))
                .installOn(instrumentation);}catch(RuntimeException|Error error){clock.clear();clockInstalled.set(false);throw error;}
        if (failure.get() != null || transformed.size() != 2) { transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);clock.clear();clockInstalled.set(false); throw new IllegalStateException("Hot-food use advice incomplete: " + transformed, failure.get()); }
    }
    @Override public void close() { if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Hot-food use reset rejected");clock.clear();clockInstalled.set(false); }
    public static final class ElapsedAdvice {
        @Advice.OnMethodExit public static void exit(@Advice.FieldValue("uuid") UUID actor,@Advice.Return(readOnly=false) int value){if(value>0)value=SkewerUseClock.elapsed(actor,value);}
    }
    public static final class StartAdvice {
        @Advice.OnMethodEnter(skipOn=Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes","unchecked"}) public static boolean enter(@Advice.This Object nativeActor,@Advice.Argument(0) Object hand,@Advice.Argument(1) boolean force, @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) throws ReflectiveOperationException {
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);
            if (bukkit instanceof LivingEntity living) { actor = living; wasUsing = living.hasActiveItem(); }
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(actor!=null&&plugin!=null&&plugin.isEnabled()){Object callback=plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);if(callback instanceof BiFunction handler)return Boolean.TRUE.equals(handler.apply("prepare",new Object[]{actor,((Enum<?>)hand).name(),force,wasUsing}));}return false;
        }
        @Advice.OnMethodExit(onThrowable=Throwable.class) @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.Enter boolean skipped,@Advice.Argument(1) boolean force,@Advice.Thrown Throwable failure,@Advice.FieldValue(value="useItemRemaining",readOnly=false) int remaining,@Advice.FieldValue(value="totalEatTimeTicks",readOnly=false) int total, @Advice.Local("actor") LivingEntity actor, @Advice.Local("wasUsing") boolean wasUsing) throws ReflectiveOperationException {
            if(skipped)return;
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (actor == null || plugin == null || !plugin.isEnabled()) return;
            Object callback = plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);
            if (callback instanceof BiFunction handler){Object selected=handler.apply("start",new Object[]{actor,wasUsing,force,remaining,failure});if(selected instanceof Number ticks&&ticks.intValue()>0){remaining=ticks.intValue();total=remaining;}}
        }
    }
    public static final class CompleteAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"unchecked", "rawtypes"})
        public static Object enter(@Advice.This Object nativeActor, @Advice.Local("handler") BiFunction handler) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);
            if (callback instanceof BiFunction function && bukkit instanceof LivingEntity actor) { handler = function; return handler.apply("begin", new Object[]{actor}); }
            return null;
        }
        @Advice.OnMethodExit(onThrowable = Throwable.class) @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.Enter Object token, @Advice.Thrown Throwable failure, @Advice.Local("handler") BiFunction handler) { if (handler != null) handler.apply("end", new Object[]{token, failure}); }
    }
    public static final class StopAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"unchecked", "rawtypes"})
        public static void enter(@Advice.This Object nativeActor,@Advice.Local("actor") LivingEntity actor,@Advice.Local("handler") BiFunction handler) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return;
            Object callback = plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);
            if (callback instanceof BiFunction function && bukkit instanceof LivingEntity living){actor=living;handler=function;}
        }
        @Advice.OnMethodExit @SuppressWarnings({"rawtypes","unchecked"}) public static void exit(@Advice.Local("actor") LivingEntity actor,@Advice.Local("handler") BiFunction handler){if(handler!=null)handler.apply("stop",new Object[]{actor});}
    }
    public static final class ReleaseAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"rawtypes","unchecked"}) public static void enter(@Advice.This Object nativeActor)throws ReflectiveOperationException {
            Object actor=Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);if(!(actor instanceof LivingEntity)||actor instanceof Player)return;
            var plugin=Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin");if(plugin==null||!plugin.isEnabled())return;
            Object callback=plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);if(callback instanceof BiFunction handler)handler.apply("before_release",new Object[]{actor});
        }
    }
    public static final class FinishAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"unchecked", "rawtypes"})
        public static Object enter(@Advice.This Object nativeStack, @Advice.Argument(1) Object nativeActor,@Advice.Local("actor") LivingEntity actor,@Advice.Local("primary") boolean primary, @Advice.Local("handler") BiFunction handler) throws ReflectiveOperationException {
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);
            if (!(bukkit instanceof LivingEntity living)) return null;actor=living;primary=Class.forName("net.minecraft.world.entity.LivingEntity").getMethod("getUseItem").invoke(nativeActor)==nativeStack;
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictHotFoodUseHandler").invoke(plugin);
            if (callback instanceof BiFunction function) { handler = function; return handler.apply("native_enter", new Object[]{actor, nativeStack}); }
            return null;
        }
        @Advice.OnMethodExit(onThrowable = Throwable.class) @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.Return Object result,@Advice.Local("primary") boolean primary,@Advice.Enter Object token, @Advice.Thrown Throwable failure, @Advice.Local("handler") BiFunction handler) { if (handler != null){handler.apply("eat_result",new Object[]{token,result,primary});handler.apply("native_exit", new Object[]{token, failure});} }
    }
}
