package ict.minesunshineone.grilling.plugin.compat;

import ict.minesunshineone.grilling.worldgen.compat.NativePepperTypes;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;

/** Paper 1.21.4+ pre-discovery hook ensuring native pepper feature/filter codecs exist before datapack parsing. */
public final class GrillingBootstrapCompat {
    private GrillingBootstrapCompat() {
    }

    public static void registerPepperTypesBeforeDiscovery(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY, event -> {
            // Minecraft bootstraps after plugin bootstrap entry points, but before datapack discovery.
            NativePepperTypes.register();
        });
    }
}
