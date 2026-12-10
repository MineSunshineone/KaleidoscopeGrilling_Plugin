package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.block.entity.AdvancedRackController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.proxy.minecraft.world.entity.player.PlayerProxy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;

public final class AdvancedRackFeedback {
    private static volatile ConcurrentMap<Object, Supplier<Runnable>> menus;
    private static volatile ConcurrentMap<Object, BooleanSupplier> guards;

    private AdvancedRackFeedback() { }

    public static void bindMaps(ConcurrentMap<Object, Supplier<Runnable>> menuMap,
                                ConcurrentMap<Object, BooleanSupplier> guardMap) {
        menus = menuMap;
        guards = guardMap;
        menuMap.clear();
        guardMap.clear();
    }

    public static Object menu(Player player, InventoryView expected) {
        return player.getOpenInventory() == expected
                ? PlayerProxy.INSTANCE.getContainerMenu(BukkitAdaptor.adapt(player).minecraftPlayer())
                : null;
    }

    public static void track(Object menu, AdvancedRackController rack, Player player, KaleidoscopeGrillingPlugin plugin) {
        ConcurrentMap<Object, Supplier<Runnable>> callbacks = menus;
        ConcurrentMap<Object, BooleanSupplier> checks = guards;
        if (callbacks == null || checks == null) {
            return;
        }
        AtomicBoolean reported = new AtomicBoolean();
        Consumer<RuntimeException> error = failed -> {
            if (reported.compareAndSet(false, true)) {
                plugin.getLogger().log(Level.SEVERE, "Advanced rack click sound failed", failed);
            }
        };
        checks.put(menu, () -> {
            try {
                return rack.accessible(player);
            } catch (RuntimeException failed) {
                error.accept(failed);
                return false;
            }
        });
        callbacks.put(menu, () -> {
            try {
                if (!rack.valid()) {
                    return null;
                }
                int before = rack.itemCount();
                return () -> {
                    try {
                        if (rack.valid()) {
                            rack.feedback(before);
                        }
                    } catch (RuntimeException failed) {
                        error.accept(failed);
                    }
                };
            } catch (RuntimeException failed) {
                error.accept(failed);
                return null;
            }
        });
    }

    public static void forget(Object menu) {
        ConcurrentMap<Object, Supplier<Runnable>> callbacks = menus;
        ConcurrentMap<Object, BooleanSupplier> checks = guards;
        if (menu != null) {
            if (callbacks != null) {
                callbacks.remove(menu);
            }
            if (checks != null) {
                checks.remove(menu);
            }
        }
    }

    public static void clear() {
        ConcurrentMap<Object, Supplier<Runnable>> callbacks = menus;
        ConcurrentMap<Object, BooleanSupplier> checks = guards;
        if (callbacks != null) {
            callbacks.clear();
        }
        if (checks != null) {
            checks.clear();
        }
    }
}
