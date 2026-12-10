package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.recipe.AdvancedRackMenuLayout;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.FixedValue;
import net.momirealms.craftengine.proxy.minecraft.world.inventory.AbstractContainerMenuProxy;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Protect display-only slots at the native layer as well as the Bukkit event boundary. */
public final class AdvancedRackMenuSlotsCompat {
    private record Binding(Constructor<?> constructor, Field container, Field index, Field x, Field y, Method source) { }

    private static final Binding BINDING = bind();

    private AdvancedRackMenuSlotsCompat() { }

    private static Binding bind() {
        try {
            String name = "ict.minesunshineone.grilling.menu.ReadOnlyRackSlot";
            ClassLoader serverLoader = Slot.class.getClassLoader();
            Class<?> readonly;
            synchronized (serverLoader) {
                try {
                    readonly = Class.forName(name, false, serverLoader);
                } catch (ClassNotFoundException absent) {
                    readonly = create(name).load(serverLoader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
                }
            }
            return new Binding(
                    readonly.getConstructor(Container.class, int.class, int.class, int.class),
                    Slot.class.getField("container"),
                    Slot.class.getField("index"),
                    Slot.class.getField("x"),
                    Slot.class.getField("y"),
                    Slot.class.getMethod("getContainerSlot")
            );
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static DynamicType.Unloaded<?> create(String name) {
        return new ByteBuddy().subclass(Slot.class).name(name)
                .method(named("mayPlace").and(takesArguments(ItemStack.class))
                        .or(named("mayPickup").and(takesArguments(Player.class))))
                .intercept(FixedValue.value(false))
                .method(named("isFake").and(takesArguments(0)))
                .intercept(FixedValue.value(true))
                .method(named("safeClone").and(takesArguments(Player.class)))
                .intercept(FixedValue.reference(ItemStack.EMPTY))
                .make();
    }

    public static void protect(Object menu) {
        List<Object> slots = AbstractContainerMenuProxy.INSTANCE.getSlots(menu);
        if (slots.size() != AdvancedRackMenuLayout.SIZE + 36) {
            throw new IllegalStateException("Unexpected rack menu slot count");
        }
        try {
            for (int raw = 0; raw < AdvancedRackMenuLayout.SIZE; raw++) {
                if (AdvancedRackMenuLayout.readonly(raw)) {
                    Object old = slots.get(raw);
                    Object guarded = BINDING.constructor.newInstance(
                            BINDING.container.get(old),
                            (int) BINDING.source.invoke(old),
                            BINDING.x.getInt(old),
                            BINDING.y.getInt(old)
                    );
                    BINDING.index.setInt(guarded, BINDING.index.getInt(old));
                    slots.set(raw, guarded);
                }
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot protect rack preview slots", error);
        }
    }
}
