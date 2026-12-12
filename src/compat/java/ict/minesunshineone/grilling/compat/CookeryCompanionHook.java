package ict.minesunshineone.grilling.compat;

import java.util.Objects;
import java.util.function.BiFunction;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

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
    private final NativeHookInstaller.InstalledHook hook;
    private final BiFunction<Object, Object, Object> wrapper;
    private boolean closed;

    public CookeryCompanionHook(BiFunction<Object, Object, Object> wrapper) {
        this.wrapper = Objects.requireNonNull(wrapper, "wrapper");
        this.serverLoader = Entity.class.getClassLoader();
        NativeHookInstaller.bind(this.serverLoader, KEY, this.wrapper);
        NativeHookRegistry.bind(KEY, this.wrapper);
        try {
            this.hook = NativeHookInstaller.retransform(
                    "Cookery companion BlockEntity",
                    named(BlockEntity.class.getName()),
                    1,
                    (builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(FactoryAdvice.class).on(isConstructor().and(takesArguments(2)))));
        } catch (RuntimeException | Error error) {
            NativeHookInstaller.unbind(this.serverLoader, KEY, this.wrapper);
            NativeHookRegistry.unbind(KEY, this.wrapper);
            throw error;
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
        this.hook.close();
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
