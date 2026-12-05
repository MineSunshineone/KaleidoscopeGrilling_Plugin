package ict.minesunshineone.grilling.block.behavior;

import ict.minesunshineone.grilling.block.entity.SeasoningBottleController;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.block.behavior.EntityBlock;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.*;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.proxy.minecraft.core.DirectionProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.BlockGetterProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.*;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

public final class SeasoningBottleBehavior extends BukkitBlockBehavior implements EntityBlock {
    private final KaleidoscopeGrillingPlugin plugin;
    public SeasoningBottleBehavior(BlockDefinition block, KaleidoscopeGrillingPlugin plugin) { super(block); this.plugin = plugin; }
    @Override public void initControllerId(int id) { }
    @Override public BlockEntityController createBlockEntityController(BlockEntity entity) { return new SeasoningBottleController(entity, plugin); }
    @Override public boolean canSurvive(Object block, Object[] args) {
        var below = LocationUtils.fromBlockPos(args[2]).below(); var pos = LocationUtils.toBlockPos(below);
        var state = BlockGetterProxy.INSTANCE.getBlockState(args[1], pos);
        return BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.isFaceSturdy(state, args[1], pos, DirectionProxy.UP, SupportTypeProxy.FULL);
    }
    @Override public Object updateShape(Object block, Object[] args) {
        if (DirectionUtils.fromNMSDirection(args[updateShape$direction]) == Direction.DOWN && !canSurvive(block, new Object[]{args[0], args[updateShape$level], args[updateShape$blockPos]})) return BlocksProxy.AIR$defaultState;
        return args[0];
    }
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context, ImmutableBlockState state) {
        if (context.getClickedFace() != Direction.UP) return null;
        return state.with(state.<Direction>getProperty("facing"), context.getHorizontalDirection().opposite()).with(state.<Integer>getProperty("count"), 1);
    }
    @Override public boolean canUseOnBlockIfSecondaryUseActive(UseOnContext context, ImmutableBlockState state) { return true; }
    @Override public InteractionResult useOnBlock(UseOnContext context, ImmutableBlockState state) {
        if (!plugin.isEnabled() || context.getPlayer() == null) return InteractionResult.PASS;
        Player player = (Player) context.getPlayer().platformPlayer();
        var pos = context.getClickedPos(); var world = (World) context.getLevel().platformWorld();
        Location location = new Location(world, pos.x(), pos.y(), pos.z());
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(location) || player.getGameMode() == GameMode.SPECTATOR
                || !BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location)) return InteractionResult.FAIL;
        var entity = context.getLevel().storageWorld().getBlockEntityAtIfLoaded(pos);
        var controller = entity == null ? null : entity.controller.get(SeasoningBottleController.class, 0);
        return controller != null && controller.interact(player, context.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND)
                ? InteractionResult.SUCCESS_AND_CANCEL : InteractionResult.PASS;
    }
}
