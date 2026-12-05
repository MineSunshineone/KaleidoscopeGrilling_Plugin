package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Runs after Bukkit click cancellation and before native transfer, then restores unextracted output. */
public final class HotFoodStorageBridge implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public HotFoodStorageBridge() {
        try {
            var player = Class.forName("net.minecraft.world.entity.player.Player");
            Class.forName("net.minecraft.world.inventory.AbstractContainerMenu").getMethod("clicked", int.class, int.class, Class.forName("net.minecraft.world.inventory.ContainerInput"), player);
            Class.forName("net.minecraft.world.inventory.AbstractFurnaceMenu").getMethod("quickMoveStack", player, int.class);
            Class.forName("org.bukkit.craftbukkit.inventory.CraftContainer").getMethod("stillValid",player);
            AdvancedRackFeedback.install();
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Native furnace transfer methods changed", error); }
        Instrumentation agent; try { agent = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException missing) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>(); Set<String> transformed = ConcurrentHashMap.newKeySet();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType) { transformed.add(type.getName()); }
                }).type(namedOneOf("net.minecraft.world.inventory.AbstractContainerMenu", "net.minecraft.world.inventory.AbstractFurnaceMenu","org.bukkit.craftbukkit.inventory.CraftContainer"))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith("CraftContainer")?builder.visit(Advice.to(RackValidity.class).on(named("stillValid").and(takesArguments(1)))):type.getName().endsWith("AbstractFurnaceMenu")
                        ? builder.visit(Advice.to(QuickMoveAdvice.class).on(named("quickMoveStack").and(takesArguments(2))))
                        : builder.visit(Advice.to(ClickAdvice.class).on(named("clicked").and(takesArguments(4))))
                            .visit(Advice.to(RackAdvice.class).on(named("clicked").and(takesArguments(4)))))
                .installOn(instrumentation);
        if (failure.get() != null || transformed.size() != 3) { transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION); throw new IllegalStateException("Native inventory advice incomplete: " + transformed, failure.get()); }
    }
    @Override public void close() { AdvancedRackFeedback.clear();if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Furnace heat reset rejected"); }
    public static final class ClickAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"unchecked", "rawtypes"})
        public static Object enter(@Advice.This Object menu, @Advice.Argument(0) int index, @Advice.Argument(2) Object input, @Advice.Argument(3) Object nativePlayer, @Advice.Local("handler") BiFunction handler) throws ReflectiveOperationException {
            String action = ((Enum<?>) input).name();
            if (action.equals("CLONE") || action.equals("QUICK_CRAFT") || index != 2 && !action.equals("PICKUP_ALL")) return null;
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictHotFoodStorageHandler").invoke(plugin);
            if (!(callback instanceof BiFunction function)) return null;
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativePlayer);
            if (bukkit instanceof Player player) { handler = function; return handler.apply("begin", new Object[]{menu, player}); }
            return null;
        }
        @Advice.OnMethodExit(onThrowable = Throwable.class) @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.Enter Object token, @Advice.Local("handler") BiFunction handler) { if (handler != null) handler.apply("end", new Object[]{token}); }
    }
    public static final class RackAdvice {
        @Advice.OnMethodEnter public static Runnable enter(@Advice.This Object menu){return AdvancedRackFeedbackBridge.begin(menu);}
        @Advice.OnMethodExit(onThrowable=Throwable.class) public static void exit(@Advice.Enter Runnable callback,@Advice.Thrown Throwable failure){AdvancedRackFeedbackBridge.finish(callback,failure);}
    }
    public static final class RackValidity {
        @Advice.OnMethodExit public static void exit(@Advice.This Object menu,@Advice.Return(readOnly=false) boolean valid){valid=AdvancedRackFeedbackBridge.valid(menu,valid);}
    }
    public static final class QuickMoveAdvice {
        @Advice.OnMethodEnter @SuppressWarnings({"unchecked", "rawtypes"})
        public static Object enter(@Advice.This Object menu, @Advice.Argument(0) Object nativePlayer, @Advice.Argument(1) int index, @Advice.Local("handler") BiFunction handler) throws ReflectiveOperationException {
            if (index != 2) return null;
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictHotFoodStorageHandler").invoke(plugin);
            if (!(callback instanceof BiFunction function)) return null;
            Object bukkit = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativePlayer);
            if (bukkit instanceof Player player) { handler = function; return handler.apply("begin", new Object[]{menu, player}); }
            return null;
        }
        @Advice.OnMethodExit(onThrowable = Throwable.class) @SuppressWarnings({"unchecked", "rawtypes"})
        public static void exit(@Advice.Enter Object token, @Advice.Local("handler") BiFunction handler) { if (handler != null) handler.apply("end", new Object[]{token}); }
    }
}
