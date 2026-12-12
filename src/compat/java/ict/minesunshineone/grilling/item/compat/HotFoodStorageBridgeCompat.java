package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.AdvancedRackFeedback;
import ict.minesunshineone.grilling.item.HotFoodMaintenance;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import org.bukkit.Location;
import org.bukkit.craftbukkit.inventory.CraftContainer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native inventory/furnace hook using EntityClassResolver.containerClickType()
 * (ContainerInput / ClickType) and NativeHookRegistry.
 */
public final class HotFoodStorageBridgeCompat implements HotFoodMaintenance.StorageBridge {
    public static final String KEY = "grilling:hot_food_storage";

    private static final Field FURNACE_CONTAINER;

    static {
        try {
            FURNACE_CONTAINER = AbstractFurnaceMenu.class.getDeclaredField("container");
            FURNACE_CONTAINER.setAccessible(true);
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private final ClassLoader serverLoader;
    private final NativeHookInstaller.InstalledHook hook;
    private final BiFunction<String, Object[], Object> callback;
    private boolean closed;

    @SuppressWarnings("unchecked")
    public HotFoodStorageBridgeCompat(BiFunction<String, Object[], Object> callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.serverLoader = AbstractContainerMenu.class.getClassLoader();
        try {
            Class<?> clickType = EntityClassResolver.containerClickType();
            AbstractContainerMenu.class.getMethod("clicked", int.class, int.class, clickType, net.minecraft.world.entity.player.Player.class);
            AbstractFurnaceMenu.class.getMethod("quickMoveStack", net.minecraft.world.entity.player.Player.class, int.class);
            CraftContainer.class.getMethod("stillValid", net.minecraft.world.entity.player.Player.class);
            Class<?> rackBridge = NativeHookInstaller.injectClass(this.serverLoader, AdvancedRackFeedbackBridge.class);
            ConcurrentMap<Object, Supplier<Runnable>> menus = (ConcurrentMap<Object, Supplier<Runnable>>) rackBridge.getField("menus").get(null);
            ConcurrentMap<Object, BooleanSupplier> guards = (ConcurrentMap<Object, BooleanSupplier>) rackBridge.getField("guards").get(null);
            AdvancedRackFeedback.bindMaps(menus, guards);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Native furnace transfer methods changed", error);
        }
        NativeHookInstaller.bind(this.serverLoader, KEY, this.callback);
        try {
            this.hook = NativeHookInstaller.retransform(
                    "Native inventory",
                    namedOneOf(
                            AbstractContainerMenu.class.getName(),
                            AbstractFurnaceMenu.class.getName(),
                            CraftContainer.class.getName()
                    ),
                    3,
                    (builder, type, loader, module, domain) -> type.getName().endsWith("CraftContainer")
                            ? builder.visit(Advice.to(RackValidity.class).on(named("stillValid").and(takesArguments(1))))
                            : (type.getName().endsWith("AbstractFurnaceMenu")
                                    ? builder.visit(Advice.to(QuickMoveAdvice.class).on(named("quickMoveStack").and(takesArguments(2))))
                                    : builder.visit(Advice.to(ClickAdvice.class).on(named("clicked").and(takesArguments(4))))
                                            .visit(Advice.to(RackAdvice.class).on(named("clicked").and(takesArguments(4))))));
        } catch (RuntimeException | Error error) {
            NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
            AdvancedRackFeedback.clear();
            throw error;
        }
    }

    @Override
    public Location furnaceLocation(Object menu) {
        if (!(menu instanceof AbstractFurnaceMenu furnace)) {
            return null;
        }
        try {
            if (!(FURNACE_CONTAINER.get(furnace) instanceof AbstractFurnaceBlockEntity)) {
                return null;
            }
            InventoryView view = ((AbstractContainerMenu) furnace).getBukkitView();
            return view.getTopInventory().getLocation();
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot inspect furnace container", error);
        }
    }

    @Override
    public ItemStack readFurnaceResult(Object menu) {
        Slot slot = ((AbstractFurnaceMenu) menu).getSlot(2);
        return ItemCompat.asBukkitCopy(slot.getItem());
    }

    @Override
    public Object replaceFurnaceResult(Object menu, ItemStack heated) {
        Slot slot = ((AbstractFurnaceMenu) menu).getSlot(2);
        net.minecraft.world.item.ItemStack nativeStack = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(heated);
        slot.set(nativeStack);
        return nativeStack;
    }

    @Override
    public void restoreFurnaceResult(Object menu, Object expectedNative, ItemStack before, ItemStack heated) {
        Slot slot = ((AbstractFurnaceMenu) menu).getSlot(2);
        net.minecraft.world.item.ItemStack current = slot.getItem();
        if (current != expectedNative) {
            return;
        }
        ItemStack remaining = ItemCompat.asBukkitCopy(current);
        if (remaining.isEmpty() || !remaining.isSimilar(heated)) {
            return;
        }
        remaining.setItemMeta(before.getItemMeta());
        slot.set((net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(remaining));
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        NativeHookInstaller.unbind(this.serverLoader, KEY, this.callback);
        AdvancedRackFeedback.clear();
        this.hook.close();
    }

    public static final class ClickAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Object enter(
                @Advice.This Object menu,
                @Advice.Argument(0) int index,
                @Advice.Argument(2) Object input,
                @Advice.Argument(3) Object nativePlayer,
                @Advice.Local("handler") BiFunction handler
        ) {
            String action = ((Enum<?>) input).name();
            if (action.equals("CLONE") || action.equals("QUICK_CRAFT") || (index != 2 && !action.equals("PICKUP_ALL"))) {
                return null;
            }
            Object active = NativeHookRegistry.get(KEY);
            if (!(active instanceof BiFunction fn)) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativePlayer).getBukkitEntity();
            if (bukkit instanceof Player player) {
                handler = fn;
                return fn.apply("begin", new Object[]{menu, player});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(
                @Advice.Enter Object token,
                @Advice.Local("handler") BiFunction handler
        ) {
            if (handler != null) {
                handler.apply("end", new Object[]{token});
            }
        }
    }

    public static final class RackAdvice {
        @Advice.OnMethodEnter
        public static Runnable enter(@Advice.This Object menu) {
            return AdvancedRackFeedbackBridge.begin(menu);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Runnable callback, @Advice.Thrown Throwable failure) {
            AdvancedRackFeedbackBridge.finish(callback, failure);
        }
    }

    public static final class RackValidity {
        @Advice.OnMethodExit
        public static void exit(@Advice.This Object menu, @Advice.Return(readOnly = false) boolean valid) {
            valid = AdvancedRackFeedbackBridge.valid(menu, valid);
        }
    }

    public static final class QuickMoveAdvice {
        @Advice.OnMethodEnter
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static Object enter(
                @Advice.This Object menu,
                @Advice.Argument(0) Object nativePlayer,
                @Advice.Argument(1) int index,
                @Advice.Local("handler") BiFunction handler
        ) {
            if (index != 2) {
                return null;
            }
            Object active = NativeHookRegistry.get(KEY);
            if (!(active instanceof BiFunction fn)) {
                return null;
            }
            org.bukkit.entity.Entity bukkit = ((Entity) nativePlayer).getBukkitEntity();
            if (bukkit instanceof Player player) {
                handler = fn;
                return fn.apply("begin", new Object[]{menu, player});
            }
            return null;
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        @SuppressWarnings({"rawtypes", "unchecked"})
        public static void exit(
                @Advice.Enter Object token,
                @Advice.Local("handler") BiFunction handler
        ) {
            if (handler != null) {
                handler.apply("end", new Object[]{token});
            }
        }
    }
}
