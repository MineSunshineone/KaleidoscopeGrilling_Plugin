package ict.minesunshineone.grilling.plugin;

import ict.minesunshineone.grilling.worldgen.NativePepperTypes;
import io.papermc.paper.plugin.bootstrap.*;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.Objects;

public final class GrillingBootstrap implements PluginBootstrap {
    @Override public void bootstrap(BootstrapContext context){
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY,event->{
            // Minecraft bootstraps after plugin bootstrap entry points, but before datapack discovery.
            NativePepperTypes.register();
            try{var uri=Objects.requireNonNull(GrillingBootstrap.class.getResource("/datapack")).toURI();var pack=event.registrar().discoverPack(uri,"grilling",config->config.autoEnableOnServerStart(true));if(pack==null)throw new IllegalStateException("Grilling native datapack discovery failed");ict.minesunshineone.kaleidoscope.util.NativeDatapackTitle.prepare(pack);}
            catch(IOException|URISyntaxException error){throw new IllegalStateException("Cannot discover Grilling native registry content",error);}
        });
    }
}
