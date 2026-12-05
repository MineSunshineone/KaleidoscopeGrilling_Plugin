package ict.minesunshineone.grilling.block.behavior;

import ict.minesunshineone.grilling.block.entity.SkewerPlateController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

public final class SkewerPlateBehavior extends BukkitBlockBehavior implements EntityBlock {
    private final KaleidoscopeGrillingPlugin plugin;
    public SkewerPlateBehavior(BlockDefinition block, KaleidoscopeGrillingPlugin plugin) { super(block); this.plugin = plugin; }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new SkewerPlateController(entity, plugin); }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return context.getClickedFace() != Direction.UP ? null : state.with(state.<Direction>getProperty("facing"), context.getHorizontalDirection());
    }
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) { return true; }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (!plugin.isEnabled() || context.getPlayer() == null) return InteractionResult.PASS;
        Player player = (Player) context.getPlayer().platformPlayer(); var pos = context.getClickedPos();
        Location location = new Location((World) context.getLevel().platformWorld(), pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(location) || player.getGameMode() == GameMode.SPECTATOR
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location)) return InteractionResult.FAIL;
        var entity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(pos);
        var controller = entity == null ? null : entity.controller.get(SkewerPlateController.class, 0);
        return controller != null && controller.interact(player, context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND)
                ? InteractionResult.SUCCESS_AND_CANCEL : InteractionResult.PASS;
    }
}
