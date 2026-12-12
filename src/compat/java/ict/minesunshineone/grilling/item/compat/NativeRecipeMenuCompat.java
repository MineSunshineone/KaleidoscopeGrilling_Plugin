package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.NativeRecipeMenu;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Items;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.entity.CraftEntityProxy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Re-send only projected slots through vanilla's synchronizer/state counter, without inventory writes. */
public final class NativeRecipeMenuCompat implements NativeRecipeMenu.Compat {
    private static final MethodHandle SYNC;

    static {
        try {
            Field synchronizer = AbstractContainerMenu.class.getDeclaredField("synchronizer");
            synchronizer.setAccessible(true);
            SYNC = MethodHandles.lookup()
                    .unreflectGetter(synchronizer)
                    .asType(MethodType.methodType(ContainerSynchronizer.class, AbstractContainerMenu.class));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unsupported native recipe menu synchronizer", error);
        }
    }

    public NativeRecipeMenuCompat() { }

    @Override
    public void verify() { }

    @Override
    public boolean refreshPlayer(Player viewer, Predicate<ItemStack> animated, BooleanSupplier active) {
        if (!active.getAsBoolean()) {
            return false;
        }
        ServerPlayer actor = (ServerPlayer) CraftEntityProxy.INSTANCE.getEntity(viewer);
        AbstractContainerMenu menu = actor.containerMenu;
        return refreshMenu(menu, animated, () -> active.getAsBoolean()
                && CraftEntityProxy.INSTANCE.getEntity(viewer) == actor
                && actor.containerMenu == menu);
    }

    @Override
    public boolean refreshMenu(Object rawMenu, Predicate<ItemStack> animated, BooleanSupplier current) {
        try {
            if (!current.getAsBoolean()) {
                return false;
            }
            AbstractContainerMenu menu = (AbstractContainerMenu) rawMenu;
            ContainerSynchronizer sync = (ContainerSynchronizer) SYNC.invokeExact(menu);
            if (sync == null) {
                return false;
            }
            List<Slot> slots = menu.slots;
            for (int index = 0; index < slots.size(); index++) {
                if (!current.getAsBoolean()) {
                    return false;
                }
                net.minecraft.world.item.ItemStack stack = slots.get(index).getItem();
                if (stack.getItem() == Items.PAPER && animated.test(ItemCompat.asCraftMirror(stack))) {
                    if (!current.getAsBoolean()) {
                        return false;
                    }
                    sync.sendSlotChange(menu, index, stack);
                }
            }
            if (!current.getAsBoolean()) {
                return false;
            }
            net.minecraft.world.item.ItemStack carried = menu.getCarried();
            if (carried.getItem() == Items.PAPER && animated.test(ItemCompat.asCraftMirror(carried))) {
                if (!current.getAsBoolean()) {
                    return false;
                }
                sync.sendCarriedChange(menu, carried);
            }
            return current.getAsBoolean();
        } catch (Throwable error) {
            if (error instanceof Error fatal) {
                throw fatal;
            }
            if (error instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Cannot refresh animated recipe slots", error);
        }
    }
}
