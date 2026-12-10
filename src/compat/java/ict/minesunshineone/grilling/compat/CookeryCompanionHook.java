package ict.minesunshineone.grilling.compat;

import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Wraps newly constructed CraftEngine BlockEntities for Cookery pots/stockpots before NBT load
 * using NativeHookRegistry (zero cross-plugin reflection and zero hooks on Cookery classes).
 */
public final class CookeryCompanionHook implements AutoCloseable {
    public static final String KEY = "grilling:cookery_companion";

    private final ClassLoader serverLoader;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final BiFunction<Object, Object, Object> wrapper;
    private boolean closed;

    public CookeryCompanionHook(BiFunction<Object, Object, Object> wrapper) {
        this.wrapper = Objects.requireNonNull(wrapper, "wrapper");
        this.serverLoader = Entity.class.getClassLoader();
        NativeHookInstaller.bind(this.serverLoader, KEY, this.wrapper);
        NativeHookRegistry.bind(KEY, this.wrapper);
        this.instrumentation = NativeHookInstaller.instrumentation();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean applied = new AtomicBoolean();
        this.transformer = new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override
                    public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                        failure.compareAndSet(null, error);
                    }

                    @Override
                    public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                 boolean loaded, DynamicType bytecode) {
                        if (BlockEntity.class.getName().equals(type.getName())) {
                            applied.set(true);
                        }
                    }
                })
                .type(named(BlockEntity.class.getName()))
                .transform((builder, type, loader, module, domain) -> builder.visit(
                        Advice.to(FactoryAdvice.class).on(isConstructor().and(takesArguments(2)))))
                .installOn(this.instrumentation);
        if (failure.get() != null || !applied.get()) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            NativeHookInstaller.unbind(this.serverLoader, KEY, this.wrapper);
            NativeHookRegistry.unbind(KEY, this.wrapper);
            throw new IllegalStateException("Cookery companion BlockEntity hook failed", failure.get());
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.wrapper);
        NativeHookRegistry.unbind(KEY, this.wrapper);
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Cookery companion BlockEntity hook reset rejected");
        }
    }

    public static final class FactoryAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(
                @Advice.This Object entity,
                @Advice.FieldValue(value = "controller", readOnly = false) BlockEntityController controller
        ) {
            if (controller == null) {
                return;
            }
            Object callback = NativeHookRegistry.get(KEY);
            if (callback instanceof BiFunction fn) {
                Object wrapped = fn.apply(entity, controller);
                if (wrapped instanceof BlockEntityController next && next != controller) {
                    controller = next;
                }
            }
        }
    }
}
