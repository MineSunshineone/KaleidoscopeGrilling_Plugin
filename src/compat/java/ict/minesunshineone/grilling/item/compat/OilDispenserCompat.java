package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.OilDispenser;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import net.kaleidoscope.lib.compat.ItemCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.CraftWorldProxy;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

/**
 * Multi-version (1.21.1-26.3) native dispenser delegation helper for OilDispenser.
 * Probes static DispenserBlock.getDispenseBehavior(BlockSource, ItemStack) (26.3+)
 * and falls back to protected DispenserBlock.getDispenseMethod(Level, ItemStack) (1.21.1-26.2).
 */
public final class OilDispenserCompat implements OilDispenser.Compat {
    private static final net.minecraft.world.item.ItemStack REFERENCE_BUCKET =
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUCKET);

    private static final MethodHandle STATIC_BEHAVIOR;
    private static final MethodHandle INSTANCE_METHOD;

    static {
        MethodHandle staticHandle = null;
        MethodHandle instanceHandle = null;
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            Method method = DispenserBlock.class.getMethod("getDispenseBehavior",
                    BlockSource.class, net.minecraft.world.item.ItemStack.class);
            staticHandle = lookup.unreflect(method).asType(MethodType.methodType(
                    DispenseItemBehavior.class, BlockSource.class, net.minecraft.world.item.ItemStack.class));
        } catch (ReflectiveOperationException ignored) {
            try {
                Method method = DispenserBlock.class.getDeclaredMethod("getDispenseMethod",
                        Level.class, net.minecraft.world.item.ItemStack.class);
                method.setAccessible(true);
                instanceHandle = lookup.unreflect(method).asType(MethodType.methodType(
                        DispenseItemBehavior.class, DispenserBlock.class, Level.class, net.minecraft.world.item.ItemStack.class));
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        STATIC_BEHAVIOR = staticHandle;
        INSTANCE_METHOD = instanceHandle;
    }

    public OilDispenserCompat() { }

    @Override
    public void delegate(Block block, Object tile, ItemStack replacement) {
        if (replacement == null || replacement.isEmpty()) {
            return;
        }
        ServerLevel level = (ServerLevel) CraftWorldProxy.INSTANCE.getWorld(block.getWorld());
        BlockPos pos = (BlockPos) LocationUtils.toBlockPos(block.getX(), block.getY(), block.getZ());
        BlockState sourceData = (BlockState) BlockStateUtils.blockDataToBlockState(block.getBlockData());
        BlockSource source = new BlockSource(level, pos, sourceData, (DispenserBlockEntity) tile);
        net.minecraft.world.item.ItemStack item = (net.minecraft.world.item.ItemStack) ItemCompat.asNMSCopy(replacement);
        DispenseItemBehavior behavior = resolveBehavior(source, level, sourceData, item);
        DispenseItemBehavior reference = resolveBehavior(source, level, sourceData, REFERENCE_BUCKET);
        if (behavior != null && behavior != DispenseItemBehavior.NOOP && behavior != reference) {
            behavior.dispense(source, item);
        }
    }

    private static DispenseItemBehavior resolveBehavior(
            BlockSource source,
            ServerLevel level,
            BlockState sourceData,
            net.minecraft.world.item.ItemStack item
    ) {
        try {
            if (STATIC_BEHAVIOR != null) {
                return (DispenseItemBehavior) STATIC_BEHAVIOR.invokeExact(source, item);
            }
            if (sourceData.getBlock() instanceof DispenserBlock dispenser) {
                return (DispenseItemBehavior) INSTANCE_METHOD.invokeExact(dispenser, (Level) level, item);
            }
            return DispenseItemBehavior.NOOP;
        } catch (Throwable error) {
            throw new IllegalStateException("Cannot resolve native dispenser behavior", error);
        }
    }
}
