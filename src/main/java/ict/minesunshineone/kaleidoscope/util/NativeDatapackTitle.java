package ict.minesunshineone.kaleidoscope.util;

import io.papermc.paper.adventure.AdventureComponent;
import io.papermc.paper.datapack.DiscoveredDatapack;
import io.papermc.paper.datapack.PaperDiscoveredDatapack;
import net.kyori.adventure.text.Component;
import net.minecraft.server.packs.repository.Pack;

import java.lang.reflect.Field;
import java.util.Objects;

/** Paper's lazy title equality needs world registries before they exist during multi-pack discovery. */
public final class NativeDatapackTitle {
    private static final class Native {
        static final Field PACK;
        static final Field VANILLA;

        static {
            try {
                PACK = PaperDiscoveredDatapack.class.getDeclaredField("pack");
                PACK.setAccessible(true);
                VANILLA = AdventureComponent.class.getDeclaredField("vanilla");
                VANILLA.setAccessible(true);
            } catch (NoSuchFieldException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
    }

    private NativeDatapackTitle() {
    }

    public static void prepare(DiscoveredDatapack discovered) {
        Objects.requireNonNull(discovered, "Datapack discovery failed");
        try {
            Pack pack = (Pack) Native.PACK.get(discovered);
            net.minecraft.network.chat.Component title = pack.getTitle();
            if (!(title instanceof AdventureComponent wrapper) || Native.VANILLA.get(wrapper) != null) {
                return;
            }
            String name = discovered.getName();
            if (!Component.text(name).equals(wrapper.adventure$component())) {
                throw new IllegalArgumentException("Expected unchanged literal datapack title: " + name);
            }
            // Cache only the equivalent literal on our returned pack; no global registry or serializer changes.
            Native.VANILLA.set(wrapper, net.minecraft.network.chat.Component.literal(name));
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot prepare native datapack literal title: " + discovered.getName(), error);
        }
    }
}
