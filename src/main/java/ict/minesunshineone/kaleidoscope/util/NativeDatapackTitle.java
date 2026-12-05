package ict.minesunshineone.kaleidoscope.util;

import io.papermc.paper.datapack.DiscoveredDatapack;
import net.kyori.adventure.text.Component;
import java.lang.reflect.*;
import java.util.Objects;

/** Paper's lazy title equality needs world registries before they exist during multi-pack discovery. */
public final class NativeDatapackTitle {
    private record Bindings(Field pack,Method title,Class<?> wrapper,Method original,Field nativeValue,Method literal){ }
    private static final class Native {
        static final Bindings API=resolve();
        private static Bindings resolve(){try{
            Class<?> discovered=Class.forName("io.papermc.paper.datapack.PaperDiscoveredDatapack"),pack=Class.forName("net.minecraft.server.packs.repository.Pack"),wrapper=Class.forName("io.papermc.paper.adventure.AdventureComponent"),component=Class.forName("net.minecraft.network.chat.Component");
            Field raw=discovered.getDeclaredField("pack"),cached=wrapper.getDeclaredField("vanilla");raw.setAccessible(true);cached.setAccessible(true);
            return new Bindings(raw,pack.getMethod("getTitle"),wrapper,wrapper.getMethod("adventure$component"),cached,component.getMethod("literal",String.class));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Unsupported native datapack title wrapper",error);}}
    }
    private NativeDatapackTitle(){ }
    public static void prepare(DiscoveredDatapack discovered){
        Objects.requireNonNull(discovered,"Datapack discovery failed");
        try{
            var api=Native.API;Object title=api.title.invoke(api.pack.get(discovered));if(!api.wrapper.isInstance(title)||api.nativeValue.get(title)!=null)return;
            String name=discovered.getName();if(!Component.text(name).equals(api.original.invoke(title)))throw new IllegalArgumentException("Expected unchanged literal datapack title: "+name);
            // Cache only the equivalent literal on our returned pack; no global registry or serializer changes.
            api.nativeValue.set(title,api.literal.invoke(null,name));
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot prepare native datapack literal title: "+discovered.getName(),error);}
    }
}
