package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.*;
import java.util.function.BiFunction;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Item-specific finish bodies; native stack cooldown/remainder processing stays intact. */
public final class GrillingItemFinishBridge implements AutoCloseable {
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public GrillingItemFinishBridge() {
        try { Class.forName("net.minecraft.world.item.Item").getMethod("finishUsingItem", Class.forName("net.minecraft.world.item.ItemStack"),
                Class.forName("net.minecraft.world.level.Level"), Class.forName("net.minecraft.world.entity.LivingEntity")); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Native grilling item finish method changed", error); }
        Instrumentation agent; try { agent = ByteBuddyAgent.getInstrumentation(); } catch (IllegalStateException missing) { agent = ByteBuddyAgent.install(); }
        instrumentation = agent; AtomicReference<Throwable> failure = new AtomicReference<>(); AtomicBoolean installed = new AtomicBoolean();
        transformer = new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
                                                          net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamicType) { installed.set(true); }
                }).type(named("net.minecraft.world.item.Item"))
                .transform((builder, type, loader, module, domain) -> builder.visit(Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(3)))))
                .installOn(instrumentation);
        if (failure.get() != null || !installed.get()) { transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION); throw new IllegalStateException("Native grilling item bodies were not installed", failure.get()); }
    }
    @Override public void close() { if (!transformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) throw new IllegalStateException("Native grilling item finish reset rejected"); }
    public static final class FinishAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class) @SuppressWarnings({"rawtypes", "unchecked"})
        public static Object enter(@Advice.Argument(0) Object stack, @Advice.Argument(2) Object nativeActor) throws ReflectiveOperationException {
            var plugin = Bukkit.getPluginManager().getPlugin("KaleidoscopeGrillingPlugin"); if (plugin == null || !plugin.isEnabled()) return null;
            Object callback = plugin.getClass().getMethod("ictItemFinishHandler").invoke(plugin);
            Object actor = Class.forName("net.minecraft.world.entity.Entity").getMethod("getBukkitEntity").invoke(nativeActor);
            return callback instanceof BiFunction handler && actor instanceof LivingEntity living ? handler.apply(living, stack) : null;
        }
        @Advice.OnMethodExit
        public static void exit(@Advice.Enter Object itemResult, @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result) { if (itemResult != null) result = itemResult; }
    }
}
