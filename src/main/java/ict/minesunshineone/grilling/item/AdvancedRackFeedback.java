package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.block.entity.AdvancedRackController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.world.entity.player.PlayerProxy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public final class AdvancedRackFeedback {
    private static volatile ConcurrentMap<Object,Supplier<Runnable>> menus;
    private static volatile ConcurrentMap<Object,java.util.function.BooleanSupplier> guards;
    private AdvancedRackFeedback(){ }
    @SuppressWarnings("unchecked") public static void install()throws ReflectiveOperationException {
        var loader=Class.forName("net.minecraft.world.inventory.AbstractContainerMenu").getClassLoader();String name="ict.minesunshineone.grilling.item.AdvancedRackFeedbackBridge";Class<?> bridge;
        try{bridge=Class.forName(name,false,loader);}catch(ClassNotFoundException missing){var locator=ict.minesunshineone.kaleidoscope.util.BridgeBytecode.locator(AdvancedRackFeedback.class.getClassLoader());bridge=new ByteBuddy().redefine(TypePool.Default.of(locator).describe(name).resolve(),locator).make().load(loader,ClassLoadingStrategy.Default.INJECTION).getLoaded();}
        menus=(ConcurrentMap<Object,Supplier<Runnable>>)bridge.getField("menus").get(null);guards=(ConcurrentMap<Object,java.util.function.BooleanSupplier>)bridge.getField("guards").get(null);menus.clear();guards.clear();
    }
    public static Object menu(Player player,InventoryView expected){return player.getOpenInventory()==expected?PlayerProxy.INSTANCE.getContainerMenu(BukkitAdaptor.adapt(player).minecraftPlayer()):null;}
    public static void track(Object menu,AdvancedRackController rack,Player player,KaleidoscopeGrillingPlugin plugin){
        var callbacks=menus;if(callbacks==null)return;var reported=new AtomicBoolean();
        java.util.function.Consumer<RuntimeException> error=failed->{if(reported.compareAndSet(false,true))plugin.getLogger().log(java.util.logging.Level.SEVERE,"Advanced rack click sound failed",failed);};
        guards.put(menu,()->{try{return rack.accessible(player);}catch(RuntimeException failed){error.accept(failed);return false;}});callbacks.put(menu,()->{
            try{if(!rack.valid())return null;int before=rack.itemCount();return ()->{try{if(rack.valid())rack.feedback(before);}catch(RuntimeException failed){error.accept(failed);}};}
            catch(RuntimeException failed){error.accept(failed);return null;}
        });
    }
    public static void forget(Object menu){var callbacks=menus;var checks=guards;if(menu!=null){if(callbacks!=null)callbacks.remove(menu);if(checks!=null)checks.remove(menu);}}
    public static void clear(){var callbacks=menus;var checks=guards;if(callbacks!=null)callbacks.clear();if(checks!=null)checks.clear();}
}
