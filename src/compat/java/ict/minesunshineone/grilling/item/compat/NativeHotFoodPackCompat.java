package ict.minesunshineone.grilling.item.compat;

import java.util.Objects;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** CE pack workflow hook using NativeHookRegistry (zero injected bridge classes). */
public final class NativeHotFoodPackCompat implements AutoCloseable {
    public static final String TARGET = "net.momirealms.craftengine.core.pack.AbstractPackManager$WorkflowRun";
    public static final String KEY = "grilling:hot_food_pack";

    private final ClassLoader serverLoader;
    private final NativeHookInstaller.InstalledHook hook;
    private final Consumer<Object> callback;
    private boolean closed;

    public NativeHotFoodPackCompat(Consumer<Object> callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.serverLoader = Entity.class.getClassLoader();
        try {
            Class<?> target = Class.forName(TARGET);
            target.getMethod("generate", Class.forName("net.momirealms.craftengine.core.pack.PackGenerationOptions"));
            target.getMethod("loadZip", String.class);
            target.getMethod("generatedPackPath");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("CE pack workflow signatures changed", error);
        }
        NativeHookInstaller.bind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.bind(KEY, this.callback);
        try {
            this.hook = NativeHookInstaller.retransform(
                    "CE hot food model",
                    named(TARGET),
                    1,
                    true,
                    (builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(GeneratedAdvice.class).on(named("generate").or(named("loadZip")).and(takesArguments(1)))));
        } catch (RuntimeException | Error error) {
            unbind();
            throw error;
        }
    }

    private void unbind() {
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
        NativeHookRegistry.unbind(KEY, this.callback);
    }

    public static final class GeneratedAdvice {
        @Advice.OnMethodExit
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(@Advice.This Object context) {
            Object fn = NativeHookRegistry.get(KEY);
            if (fn instanceof Consumer consumer) {
                consumer.accept(context);
            }
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        unbind();
        this.hook.close();
    }
}
