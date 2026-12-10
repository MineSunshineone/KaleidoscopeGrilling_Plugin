package ict.minesunshineone.grilling.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;

import java.lang.reflect.Method;

public final class GrillingBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.plugin.compat.GrillingBootstrapCompat");
            Method register = compat.getMethod("registerPepperTypesBeforeDiscovery", BootstrapContext.class);
            register.invoke(null, context);
        } catch (ReflectiveOperationException | LinkageError legacyPaper) {
            context.getLogger().info("DATAPACK_DISCOVERY pre-hook skipped on this Paper build; pepper codecs will register during plugin load.");
        }
        SourceDataBootstrap.register(context, "grilling-datapack.zip", "grilling");
    }
}
