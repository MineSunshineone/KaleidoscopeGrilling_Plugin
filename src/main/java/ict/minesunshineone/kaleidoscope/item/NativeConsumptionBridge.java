package ict.minesunshineone.kaleidoscope.item;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** JDK callback types cross plugin loaders; the native interceptor never links an addon class. */
public final class NativeConsumptionBridge implements AutoCloseable {
    private static final String HOOKS_CLASS = NativeConsumptionHooks.class.getName();

    private record Handler(Plugin plugin, BiConsumer<LivingEntity, ItemStack> callback) {
    }

    private record PluginAccess(MethodHandle dispatcher, MethodHandle handler, MethodHandle after, MethodHandle nesting) {
    }

    private static final ClassValue<PluginAccess> PLUGIN_CACHE = new ClassValue<>() {
        @Override
        protected PluginAccess computeValue(Class<?> type) {
            return new PluginAccess(
                    findMethod(type, "ictNativeConsumptionDispatcher"),
                    findMethod(type, "ictNativeConsumptionHandler"),
                    findMethod(type, "ictNativeConsumptionAfter"),
                    findMethod(type, "ictNativeConsumptionNesting")
            );
        }
    };

    private final Plugin owner;
    private final BiConsumer<LivingEntity, ItemStack> callback;
    private final Control control;
    private volatile boolean closed;

    private NativeConsumptionBridge(Plugin owner, BiConsumer<LivingEntity, ItemStack> callback, Control control) {
        this.owner = owner;
        this.callback = callback;
        this.control = control;
    }

    private static MethodHandle findMethod(Class<?> type, String name) {
        try {
            return MethodHandles.publicLookup()
                    .unreflect(type.getMethod(name))
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (NoSuchMethodException otherPlugin) {
            return null;
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot bind native consumption bridge method " + name + " in " + type.getName(), error);
        }
    }

    private static boolean candidate(Plugin plugin) {
        return plugin.getName().startsWith("Kaleidoscope");
    }

    private static Object invoke(Plugin plugin, MethodHandle handle) {
        if (handle == null) {
            return null;
        }
        try {
            return handle.invokeExact((Object) plugin);
        } catch (Throwable error) {
            if (error instanceof Error fatal) {
                throw fatal;
            }
            if (error instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Cannot query native consumption bridge in " + plugin.getName(), error);
        }
    }

    @SuppressWarnings("unchecked")
    private static BiConsumer<LivingEntity, ItemStack> dispatcher() {
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (!candidate(plugin)) {
                continue;
            }
            Object value = invoke(plugin, PLUGIN_CACHE.get(plugin.getClass()).dispatcher);
            if (value instanceof BiConsumer<?, ?>) {
                return (BiConsumer<LivingEntity, ItemStack>) value;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Handler> handlers() {
        List<Handler> handlers = new ArrayList<>();
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (!plugin.isEnabled() || !candidate(plugin)) {
                continue;
            }
            Object value = invoke(plugin, PLUGIN_CACHE.get(plugin.getClass()).handler);
            if (value instanceof BiConsumer<?, ?>) {
                handlers.add(new Handler(plugin, (BiConsumer<LivingEntity, ItemStack>) value));
            }
        }
        return List.copyOf(handlers);
    }

    public static NativeConsumptionBridge register(Plugin owner, BiConsumer<LivingEntity, ItemStack> callback) {
        synchronized (Bukkit.getPluginManager()) {
            return new NativeConsumptionBridge(owner, callback, dispatcher() == null ? new Control() : null);
        }
    }

    public BiConsumer<LivingEntity, ItemStack> nativeDispatcher() {
        return this.control != null && this.control.installed.get() ? this.control : null;
    }

    public BiConsumer<LivingEntity, ItemStack> nativeHandler() {
        return !this.closed && this.owner.isEnabled() ? this.callback : null;
    }

    public Function<LivingEntity, AutoCloseable> nativeNesting() {
        return this.control != null && this.control.installed.get() ? this.control::beginNested : null;
    }

    public BiFunction<LivingEntity, ItemStack, Boolean> nativeGate() {
        return this.control != null && this.control.installed.get() ? this.control::gate : null;
    }

    @SuppressWarnings("unchecked")
    public static AutoCloseable nested(LivingEntity actor) {
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (!candidate(plugin)) {
                continue;
            }
            Object value = invoke(plugin, PLUGIN_CACHE.get(plugin.getClass()).nesting);
            if (value instanceof Function<?, ?>) {
                return ((Function<LivingEntity, AutoCloseable>) value).apply(actor);
            }
        }
        return () -> {
        };
    }

    @Override
    public void close() {
        synchronized (Bukkit.getPluginManager()) {
            this.closed = true;
            if (handlers().isEmpty()) {
                BiConsumer<LivingEntity, ItemStack> active = dispatcher();
                if (active instanceof AutoCloseable reset) {
                    try {
                        reset.close();
                    } catch (Exception error) {
                        throw new IllegalStateException("Could not reset native consumption bridge", error);
                    }
                }
            }
        }
    }

    private static final class Control implements BiConsumer<LivingEntity, ItemStack>, AutoCloseable {
        private final AtomicBoolean installed = new AtomicBoolean(true);
        private final Plugin schedulerOwner = Objects.requireNonNull(Bukkit.getPluginManager().getPlugin("CraftEngine"));
        private final ThreadLocal<Set<UUID>> processing = ThreadLocal.withInitial(HashSet::new);
        private final Instrumentation instrumentation;
        private final ResettableClassFileTransformer transformer;
        private final Field gateField;
        private final Field dispatcherField;

        AutoCloseable beginNested(LivingEntity actor) {
            Set<UUID> active = this.processing.get();
            boolean added = active.add(actor.getUniqueId());
            return () -> {
                if (added) {
                    active.remove(actor.getUniqueId());
                }
                if (active.isEmpty()) {
                    this.processing.remove();
                }
            };
        }

        boolean gate(LivingEntity actor, ItemStack food) {
            if (actor instanceof Player) {
                return true;
            }
            if (!Bukkit.isOwnedByCurrentRegion(actor)) {
                return false;
            }
            Set<UUID> active = this.processing.get();
            if (!active.add(actor.getUniqueId())) {
                return true;
            }
            try {
                return ConsumptionFunctions.run(actor, food);
            } catch (RuntimeException error) {
                this.schedulerOwner.getLogger().log(java.util.logging.Level.SEVERE, "CE non-player consume function failed", error);
                return true;
            } finally {
                active.remove(actor.getUniqueId());
                if (active.isEmpty()) {
                    this.processing.remove();
                }
            }
        }

        Control() {
            ClassLoader serverLoader = net.minecraft.world.item.ItemStack.class.getClassLoader();
            Class<?> hooks;
            try {
                net.minecraft.world.item.ItemStack.class.getMethod(
                        "finishUsingItem",
                        net.minecraft.world.level.Level.class,
                        net.minecraft.world.entity.LivingEntity.class
                );
                try {
                    hooks = Class.forName(HOOKS_CLASS, false, serverLoader);
                } catch (ClassNotFoundException missing) {
                    ClassFileLocator locator = BridgeBytecode.locator(NativeConsumptionBridge.class.getClassLoader(), serverLoader);
                    hooks = new ByteBuddy()
                            .redefine(TypePool.Default.of(locator).describe(HOOKS_CLASS).resolve(), locator)
                            .make()
                            .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                            .getLoaded();
                }
                this.gateField = hooks.getField("gate");
                this.dispatcherField = hooks.getField("dispatcher");
                this.gateField.set(null, (BiFunction<LivingEntity, ItemStack, Boolean>) this::gate);
                this.dispatcherField.set(null, (BiConsumer<LivingEntity, ItemStack>) this);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Native food completion API is unavailable", error);
            }
            Instrumentation agent;
            try {
                agent = ByteBuddyAgent.getInstrumentation();
            } catch (IllegalStateException unavailable) {
                agent = ByteBuddyAgent.install();
            }
            this.instrumentation = agent;
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicInteger applied = new AtomicInteger();
            try {
                this.transformer = new AgentBuilder.Default()
                        .disableClassFormatChanges()
                        .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                        .with(new AgentBuilder.Listener.Adapter() {
                            @Override
                            public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                                failure.compareAndSet(null, error);
                            }

                            @Override
                            public void onTransformation(
                                    net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,
                                    ClassLoader loader,
                                    JavaModule module,
                                    boolean loaded,
                                    net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic
                            ) {
                                if (type.getName().equals("net.minecraft.world.item.ItemStack")) {
                                    applied.incrementAndGet();
                                }
                            }
                        })
                        .type(named("net.minecraft.world.item.ItemStack"))
                        .transform((builder, type, loader, module, domain) -> builder.visit(
                                Advice.to(FinishAdvice.class).on(named("finishUsingItem").and(takesArguments(2)))))
                        .installOn(this.instrumentation);
            } catch (RuntimeException | Error error) {
                clearHooks();
                throw error;
            }
            if (failure.get() != null || applied.get() != 1) {
                this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
                clearHooks();
                throw new IllegalStateException("Native food completion advice was not fully installed", failure.get());
            }
        }

        private void clearHooks() {
            try {
                this.gateField.set(null, null);
                this.dispatcherField.set(null, null);
            } catch (IllegalAccessException ignored) {
            }
        }

        @SuppressWarnings("unchecked")
        @Override
        public void accept(LivingEntity actor, ItemStack food) {
            if (!this.installed.get()) {
                return;
            }
            if (!Bukkit.isOwnedByCurrentRegion(actor)) {
                actor.getScheduler().run(this.schedulerOwner, task -> accept(actor, food), null);
                return;
            }
            Set<UUID> active = this.processing.get();
            if (!active.add(actor.getUniqueId())) {
                return; // Secret-skewer ingredients are explicitly settled by the outer callback.
            }
            try {
                List<Handler> handlers = handlers();
                if (handlers.isEmpty()) {
                    return;
                }
                for (Handler handler : handlers) {
                    if (!handler.plugin.isEnabled()) {
                        continue;
                    }
                    try {
                        handler.callback.accept(actor, food.asOne());
                    } catch (RuntimeException error) {
                        handler.plugin.getLogger().log(java.util.logging.Level.SEVERE, "Food completion callback failed", error);
                    }
                }
                // Finish-only effects run after every addon has applied the food's effects, regardless of plugin order.
                for (Handler handler : handlers) {
                    if (!handler.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) {
                        continue;
                    }
                    try {
                        Object after = invoke(handler.plugin, PLUGIN_CACHE.get(handler.plugin.getClass()).after);
                        if (after instanceof BiConsumer<?, ?>) {
                            ((BiConsumer<LivingEntity, ItemStack>) after).accept(actor, food.asOne());
                        }
                    } catch (RuntimeException error) {
                        handler.plugin.getLogger().log(java.util.logging.Level.SEVERE, "Food post-completion callback failed", error);
                    }
                }
            } finally {
                active.remove(actor.getUniqueId());
                if (active.isEmpty()) {
                    this.processing.remove();
                }
            }
        }

        @Override
        public void close() {
            if (!this.installed.compareAndSet(true, false)) {
                return;
            }
            try {
                clearHooks();
                if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
                    throw new IllegalStateException("Native advice reset was rejected");
                }
            } catch (RuntimeException error) {
                this.installed.set(true);
                try {
                    this.gateField.set(null, (BiFunction<LivingEntity, ItemStack, Boolean>) this::gate);
                    this.dispatcherField.set(null, (BiConsumer<LivingEntity, ItemStack>) this);
                } catch (IllegalAccessException ignored) {
                }
                throw error;
            }
        }
    }

    public static final class FinishAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(
                @Advice.This Object nativeStack,
                @Advice.Argument(1) Object nativeActor,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("food") ItemStack food,
                @Advice.Local("replacement") ItemStack replacement
        ) {
            org.bukkit.entity.Entity bukkit = ((Entity) nativeActor).getBukkitEntity();
            if (bukkit instanceof LivingEntity living) {
                actor = living;
                food = CraftItemStack.asBukkitCopy((net.minecraft.world.item.ItemStack) nativeStack);
                if (!(actor instanceof Player) && !NativeConsumptionHooks.gateAllows(actor, food)) {
                    return true;
                }
                replacement = NativeConsumptionHooks.beforeKitchenConsume(actor, food);
                if (replacement != null) {
                    return true;
                }
            }
            return false;
        }

        @Advice.OnMethodExit
        public static void exit(
                @Advice.This Object nativeStack,
                @Advice.Enter boolean cancelled,
                @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object result,
                @Advice.Local("actor") LivingEntity actor,
                @Advice.Local("food") ItemStack food,
                @Advice.Local("replacement") ItemStack replacement
        ) {
            if (cancelled) {
                result = replacement == null ? nativeStack : CraftItemStack.asNMSCopy(replacement);
                return;
            }
            if (actor == null || food == null) {
                return;
            }
            NativeConsumptionHooks.dispatch(actor, food);
        }
    }
}
