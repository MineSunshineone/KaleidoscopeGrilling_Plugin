package ict.minesunshineone.grilling.block.behavior;

import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.*;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

public final class OilPotBehavior extends BukkitBlockBehavior implements EntityBlock {
    private final KaleidoscopeGrillingPlugin plugin;
    public OilPotBehavior(BlockDefinition block, KaleidoscopeGrillingPlugin plugin) { super(block); this.plugin = plugin; }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new OilPotController(entity, plugin); }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        return state.with(state.<Direction>getProperty("facing"), context.getHorizontalDirection().opposite()).with(state.<Integer>getProperty("oil"), 0);
    }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (!plugin.isEnabled() || context.getPlayer() == null || context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        Player player = (Player) context.getPlayer().platformPlayer();
        var pos = context.getClickedPos(); var world = (World) context.getLevel().platformWorld();
        Location location = new Location(world, pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(location) || player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location)) return InteractionResult.FAIL;
        var entity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(pos);
        var controller = entity == null ? null : entity.controller.get(OilPotController.class, 0);
        return controller != null && controller.interact(player) ? InteractionResult.SUCCESS_AND_CANCEL : InteractionResult.PASS;
    }
}
