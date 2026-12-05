package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.bukkit.plugin.gui.BukkitInventory;
import org.bukkit.inventory.Inventory;
import java.lang.invoke.*;

/** Use Bukkit's cancellable open path while retaining CE's persistent read-only GUI click guards. */
public final class AdvancedRackGuiBridge {
    private static final MethodHandle INVENTORY;
    static {try{INVENTORY=MethodHandles.privateLookupIn(BukkitInventory.class,MethodHandles.lookup()).findGetter(BukkitInventory.class,"inventory",Inventory.class).asType(MethodType.methodType(Inventory.class,Object.class));}catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}}
    private AdvancedRackGuiBridge(){ }
    public static Inventory inventory(net.momirealms.craftengine.core.plugin.gui.Inventory value){try{return (Inventory)INVENTORY.invokeExact((Object)value);}catch(Throwable error){if(error instanceof Error fatal)throw fatal;throw new IllegalStateException("Cannot access the provided CE GUI inventory",error);}}
}
