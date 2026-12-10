package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.block.behavior.NativeOilBlockBehavior;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.util.Items;
import ict.minesunshineone.kaleidoscope.util.OwnedEntityCleanup;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.proxy.bukkit.craftbukkit.CraftWorldProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelAccessorProxy;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.Set;

/** Only corrects vanilla's empty-bucket pickup, whose result would otherwise lose the CE components. */
public final class OilDispenser implements Listener {
    private static final Set<String> OILS = Set.of(
            "kaleidoscope_grilling:canola_oil",
            "kaleidoscope_grilling:secret_chili_oil",
            "kaleidoscope_grilling:premium_chili_oil"
    );
    private static final net.minecraft.world.item.ItemStack REFERENCE_BUCKET =
            CraftItemStack.asNMSCopy(ItemStack.of(Material.BUCKET));

    private final KaleidoscopeGrillingPlugin plugin;

    public OilDispenser(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean active() {
        return this.plugin.isEnabled() && this.plugin.worldOilsReady();
    }

    private static boolean owned(Block block) {
        World world = block.getWorld();
        return block.getY() >= world.getMinHeight()
                && block.getY() < world.getMaxHeight()
                && world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(block.getLocation());
    }

    private static BlockPos pos(Block block) {
        return (BlockPos) LocationUtils.toBlockPos(block.getX(), block.getY(), block.getZ());
    }

    private static ServerLevel level(Block block) {
        return (ServerLevel) CraftWorldProxy.INSTANCE.getWorld(block.getWorld());
    }

    private static Object tile(Block block) {
        return BlockGetterProxy.INSTANCE.getBlockEntity(level(block), pos(block));
    }

    private static void delegate(Block block, Object tile, ItemStack replacement) {
        if (replacement.isEmpty()) {
            return;
        }
        BlockState sourceData = (BlockState) BlockStateUtils.blockDataToBlockState(block.getBlockData());
        BlockSource source = new BlockSource(level(block), pos(block), sourceData, (DispenserBlockEntity) tile);
        net.minecraft.world.item.ItemStack item = CraftItemStack.asNMSCopy(replacement);
        DispenseItemBehavior behavior = DispenserBlock.getDispenseBehavior(source, item);
        DispenseItemBehavior reference = DispenserBlock.getDispenseBehavior(source, REFERENCE_BUCKET);
        if (behavior != DispenseItemBehavior.NOOP && behavior != reference) {
            behavior.dispense(source, item);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void before(BlockPreDispenseEvent event) {
        Block block = event.getBlock();
        // The fixed source mod registers no dispense behavior for its full oil buckets: let native ejection run.
        if (event.getItemStack().getType() != Material.BUCKET || !active() || block.getType() != Material.DISPENSER || !owned(block)) {
            return;
        }
        Directional data = (Directional) block.getBlockData();
        Block target = block.getRelative(data.getFacing());
        if (!owned(target)) {
            return;
        }
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(target);
        if (state == null || !OILS.contains(state.owner().value().id().asString()) || state.<Integer>get(state.getProperty("level")) != 0) {
            return;
        }
        NativeOilBlockBehavior oil = state.behavior().getFirst(NativeOilBlockBehavior.class);
        if (oil == null) {
            return;
        }
        if (!(block.getState() instanceof Dispenser dispenser)) {
            return;
        }
        Inventory inventory = dispenser.getInventory();
        ItemStack[] before = copy(inventory.getContents());
        int slot = event.getSlot();
        if (slot < 0 || slot >= before.length || before[slot] == null || before[slot].isEmpty() || !before[slot].isSimilar(event.getItemStack())) {
            return;
        }
        Object sourceTile = tile(block);
        if (sourceTile == null) {
            return;
        }
        BlockData targetData = target.getBlockData();
        event.setCancelled(true);
        Bukkit.getRegionScheduler().run(this.plugin, block.getLocation(), task -> {
            if (!event.isCancelled() || !valid(block, target, inventory, before, sourceTile, data) || !sameTarget(target, targetData, state)) {
                return;
            }
            take(block, target, inventory, before, slot, sourceTile, data, targetData, state, oil);
        });
    }

    private boolean valid(Block dispenser, Block target, Inventory inventory, ItemStack[] before, Object sourceTile, BlockData sourceData) {
        return active()
                && owned(dispenser)
                && owned(target)
                && tile(dispenser) == sourceTile
                && dispenser.getBlockData().equals(sourceData)
                && Arrays.equals(before, inventory.getContents());
    }

    private static boolean sameTarget(Block target, BlockData targetData, ImmutableBlockState state) {
        return target.getBlockData().equals(targetData) && CraftEngineBlocks.getCustomBlockState(target) == state;
    }

    private void take(
            Block dispenser,
            Block target,
            Inventory inventory,
            ItemStack[] before,
            int slot,
            Object sourceTile,
            Directional sourceData,
            BlockData targetData,
            ImmutableBlockState state,
            NativeOilBlockBehavior oil
    ) {
        ItemStack input = before[slot].asOne();
        BlockDispenseEvent event = new BlockDispenseEvent(dispenser, input.clone(), target.getLocation().toVector());
        if (!event.callEvent() || !valid(dispenser, target, inventory, before, sourceTile, sourceData) || !sameTarget(target, targetData, state)) {
            return;
        }
        if (!event.getItem().equals(input) && event.getItem().getType() != Material.BUCKET) {
            delegate(dispenser, sourceTile, event.getItem());
            return;
        }
        ItemStack output = Items.create(state.owner().value().id().asString() + "_bucket", 1);
        if (output == null) {
            return;
        }
        ItemStack[] plan = exchange(before, slot, output);
        Item dropped = null;
        boolean committed = false;
        try {
            if (plan == null) {
                dropped = target.getWorld().dropItem(dispenser.getLocation().add(0.5, 0.5, 0.5), output);
                if (!Bukkit.isOwnedByCurrentRegion(dropped) || !dropped.isValid() || !dropped.getItemStack().equals(output)
                        || !valid(dispenser, target, inventory, before, sourceTile, sourceData)
                        || !sameTarget(target, targetData, state)) {
                    return;
                }
                plan = copy(before);
                plan[slot] = plan[slot].asQuantity(plan[slot].getAmount() - 1);
            }
            Object raw = BlockStateUtils.blockDataToBlockState(targetData);
            // Call the same native-adapter pickup as a player's bucket; `setType(AIR,false)` skips neighbour flow updates.
            ItemStack actual = ItemStackUtils.asCraftMirror(oil.pickupBlock(BlockStateUtils.getBlockOwner(raw), new Object[]{null, level(target), pos(target), raw}));
            if (actual.isEmpty()) {
                return;
            }
            boolean removed = owned(target) && target.isEmpty();
            if (!removed || !actual.equals(output) || !valid(dispenser, target, inventory, before, sourceTile, sourceData)) {
                if (removed) {
                    target.setBlockData(targetData, true);
                }
                return;
            }
            inventory.setContents(plan);
            committed = true;
            target.getWorld().sendGameEvent(null, GameEvent.FLUID_PICKUP, target.getLocation().add(0.5, 0.5, 0.5).toVector());
            ServerLevel dispenserLevel = level(dispenser);
            BlockPos position = pos(dispenser);
            LevelAccessorProxy.INSTANCE.levelEvent(dispenserLevel, 1000, position, 0);
            int dir = switch (sourceData.getFacing()) {
                case DOWN -> 0;
                case UP -> 1;
                case NORTH -> 2;
                case SOUTH -> 3;
                case WEST -> 4;
                case EAST -> 5;
                default -> throw new IllegalStateException("Invalid dispenser facing");
            };
            LevelAccessorProxy.INSTANCE.levelEvent(dispenserLevel, 2000, position, dir);
        } finally {
            if (!committed && dropped != null) {
                OwnedEntityCleanup.discard(dropped, this.plugin.getLogger());
            }
        }
    }

    static ItemStack[] exchange(ItemStack[] input, int slot, ItemStack output) {
        if (slot < 0 || slot >= input.length || input[slot] == null || input[slot].isEmpty() || output == null || output.isEmpty()) {
            throw new IllegalArgumentException("Invalid oil dispenser exchange");
        }
        ItemStack[] result = copy(input);
        if (result[slot].getAmount() == 1) {
            result[slot] = output.clone();
            return result;
        }
        int space = -1;
        for (int i = 0; i < result.length; i++) {
            if (result[i] == null || result[i].isEmpty()) {
                space = i;
                break;
            }
        }
        if (space < 0) {
            return null;
        }
        result[slot] = result[slot].asQuantity(result[slot].getAmount() - 1);
        result[space] = output.clone();
        return result;
    }

    private static ItemStack[] copy(ItemStack[] values) {
        return Arrays.stream(values).map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);
    }
}
