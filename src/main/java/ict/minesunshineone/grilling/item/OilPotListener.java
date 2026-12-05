package ict.minesunshineone.grilling.item;

import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.compat.KitchenOilPotBridge;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.grilling.recipe.OilPotState;
import ict.minesunshineone.kaleidoscope.util.Items;
import ict.minesunshineone.kaleidoscope.util.PreparedPlayerOutput;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.*;
import net.momirealms.craftengine.bukkit.world.BukkitExistingBlock;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.*;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.context.function.Function;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.*;
import net.momirealms.craftengine.core.util.Cancellable;
import net.momirealms.craftengine.core.world.*;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.*;
import java.util.logging.Level;

public final class OilPotListener implements Listener {
    private final KaleidoscopeGrillingPlugin plugin;
    public OilPotListener(KaleidoscopeGrillingPlugin plugin) { this.plugin = plugin; }
    // Intercept before CE's HIGH air / HIGHEST block dispatch, preserving its block-use-before-item order.
    @EventHandler(priority = EventPriority.NORMAL)
    public void interact(PlayerInteractEvent event) {
        if (event.getHand() == null || event.useItemInHand() == Event.Result.DENY
                || event.getPlayer().getGameMode() == GameMode.SPECTATOR || event.getPlayer().getGameMode() == GameMode.ADVENTURE) return;
        Player player = event.getPlayer();
        ItemStack held = player.getInventory().getItem(event.getHand());
        ItemStack expected = held.clone();
        var profile = plugin.oils().bucket(Items.id(held));
        try {
            if (event.getAction() == Action.RIGHT_CLICK_AIR && event.getHand() == EquipmentSlot.HAND && profile != null && OilPotData.pot(player.getInventory().getItemInOffHand())) {
                event.setCancelled(true);
                ItemStack pot = player.getInventory().getItemInOffHand().clone();
                var state = OilPotData.read(pot);
                if (!state.fill(profile.type(), profile.bucketPoints())) { mismatch(player); return; }
                ItemStack result = OilPotData.write(pot, state, plugin);
                if (result == null) return;
                var bucketReturn=OilBucketReturn.prepare(expected,player.getGameMode());
                if(PreparedPlayerOutput.replaceHands(player,expected,pot,bucketReturn.hand(),result,bucketReturn.overflow(),plugin,()->true,()->true)){
                    mark(player);if(Bukkit.isOwnedByCurrentRegion(player))OilPotController.pour(player.getLocation(), state);
                }
                return;
            }
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null || event.useInteractedBlock() == Event.Result.DENY) return;
            var clicked = event.getClickedBlock(); var location = clicked.getLocation();
            if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(location)) return;
            var state = CraftEngineBlocks.getCustomBlockState(clicked);
            boolean kitchenFill = profile != null && event.getHand() == EquipmentSlot.HAND && state != null && state.owner().value().id().asString().equals(OilPotData.FILLED);
            if (!kitchenFill && (!OilPotData.typed(held) || !Items.id(held).equals(OilPotData.FILLED))) return;
            var adapter = BukkitAdaptor.adapt(player);
            if (adapter == null) return;
            if (adapter.hasInteractionInThisTick()) { event.setCancelled(true); return; }
            var point = event.getInteractionPoint(); if (point == null) point = location.clone().add(.5, .5, .5);
            var hit = new BlockHitResult(new Vec3d(point.getX(), point.getY(), point.getZ()), Direction.valueOf(event.getBlockFace().name()), new BlockPos(clicked.getX(), clicked.getY(), clicked.getZ()), false);
            var hand = event.getHand() == EquipmentSlot.HAND ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            var context = new UseOnContext(adapter, hand, adapter.getItemInHand(hand), hit);
            if (kitchenFill) {
                event.setCancelled(true);
                if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location) || useBlock(event, state, context)) return;
                if (!player.getInventory().getItem(event.getHand()).equals(expected) || CraftEngineBlocks.getCustomBlockState(clicked) != state) return;
                var contents = new OilPotState(OilPotState.Type.FAT, 0); contents.fill(profile.type(), profile.bucketPoints());
                var empty = Items.create(OilPotData.EMPTY, 1);
                var filled = empty == null ? null : OilPotData.write(empty, contents, plugin);
                if (filled == null) return;
                var fill=KitchenOilPotBridge.prepare(location,state,filled,plugin);if(fill==null){mismatch(player);return;}
                var inventory=player.getInventory();var origin=player.getLocation();var mode=player.getGameMode();int selected=inventory.getHeldItemSlot();
                java.util.function.BooleanSupplier actor=()->Bukkit.isOwnedByCurrentRegion(player)&&Bukkit.getPlayer(player.getUniqueId())==player&&player.getInventory()==inventory
                        &&origin.equals(player.getLocation())&&player.getGameMode()==mode&&inventory.getHeldItemSlot()==selected;
                var bucketReturn=OilBucketReturn.prepare(expected,mode);
                boolean committed=PreparedPlayerOutput.replaceHand(player,EquipmentSlot.HAND,expected,bucketReturn.hand(),bucketReturn.overflow(),plugin,
                        ()->actor.getAsBoolean()&&fill.matches()&&BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.INTERACT,location)&&actor.getAsBoolean()&&fill.matches(),
                        ()->{var published=PreparedPlayerOutput.snapshot(inventory);return fill.commit(()->actor.getAsBoolean()&&PreparedPlayerOutput.same(published,PreparedPlayerOutput.snapshot(inventory)),()->plugin.foodReturns().defer(player,empty));});
                if(committed){
                    try{fill.publish();}catch(RuntimeException failure){plugin.getLogger().log(Level.WARNING,"Oil pot conversion committed; native notification failed",failure);}
                    if(Bukkit.isOwnedByCurrentRegion(player)){mark(player);if(player.getWorld()==location.getWorld())OilPotController.pour(location.clone().add(.5,.5,.5),contents);}
                }
                return;
            }
            if (state == null && !adapter.isSecondaryUseActive() && InteractUtils.isInteractable(player, clicked.getBlockData(), hit, context.getItem())) return;
            event.setCancelled(true);
            if (state != null && useBlock(event, state, context)) return;
            if (!player.getInventory().getItem(event.getHand()).equals(expected) || CraftEngineBlocks.getCustomBlockState(clicked) != state) return;
            if (!Bukkit.isOwnedByCurrentRegion(clicked.getRelative(event.getBlockFace()).getLocation())) return;
            // Validate every referenced item before CE commits placement and consumes the held pot.
            if (OilPotData.write(held, OilPotData.read(held), plugin) == null) return;
            context = new UseOnContext(adapter, hand, adapter.getItemInHand(hand), hit);
            if (new BlockItemBehavior(Key.of(OilPotData.FALLBACK)).useOnBlock(context).success()) mark(player);
        } catch (IllegalArgumentException invalid) {
            event.setCancelled(true); player.sendActionBar(net.kyori.adventure.text.Component.text("油壶数据无效，已保留原物品"));
        } catch (ReflectiveOperationException | IllegalStateException incompatible) {
            event.setCancelled(true); player.sendActionBar(net.kyori.adventure.text.Component.text("油壶转换失败，未消耗油桶；请查看服务器日志"));
            plugin.getLogger().log(Level.WARNING, "Kitchen oil pot conversion failed", incompatible);
        }
    }
    private boolean customEvent(PlayerInteractEvent event, ImmutableBlockState state) {
        var custom = new CustomBlockInteractEvent(event.getPlayer(), event.getClickedBlock().getLocation(), event.getInteractionPoint(), state, event.getClickedBlock(), event.getBlockFace(),
                event.getHand() == EquipmentSlot.HAND ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND, CustomBlockInteractEvent.Action.RIGHT_CLICK, event.getItem());
        Bukkit.getPluginManager().callEvent(custom); return !custom.isCancelled();
    }
    private boolean useBlock(PlayerInteractEvent event, ImmutableBlockState state, UseOnContext context) {
        if (!customEvent(event, state)) return true;
        var functions = state.owner().value().eventFunctions(EventTrigger.RIGHT_CLICK);
        if (!functions.isEmpty()) {
            Cancellable dummy = Cancellable.dummy();
            Function.execute(PlayerOptionalContext.of(context.getPlayer(), ContextHolder.builder()
                    .withParameter(DirectContextParameters.PLAYER, context.getPlayer()).withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                    .withParameter(DirectContextParameters.HAND, context.getHand()).withParameter(DirectContextParameters.EVENT, dummy)
                    .withParameter(DirectContextParameters.BLOCK, new BukkitExistingBlock(event.getClickedBlock()))
                    .withParameter(DirectContextParameters.POSITION, LocationUtils.toWorldPosition(event.getClickedBlock().getLocation()))
                    .withOptionalParameter(DirectContextParameters.ITEM_IN_HAND, ItemUtils.emptyToNull(context.getItem())).build()), functions);
            if (dummy.isCancelled()) return true;
        }
        var adapter = BukkitAdaptor.adapt(event.getPlayer());
        if (adapter.hasInteractionInThisTick()) return true;
        var behavior = state.behavior();
        if (adapter.isSecondaryUseActive() && !behavior.canUseOnBlockIfSecondaryUseActive(context, state)) return false;
        var result = behavior.useOnBlock(context, state);
        if (result == InteractionResult.TRY_EMPTY_HAND && context.getHand() == InteractionHand.MAIN_HAND) result = behavior.useWithoutItem(context, state);
        if (result.success()) mark(event.getPlayer());
        return result.success() || result == InteractionResult.FAIL;
    }
    private void mark(Player player) {
        var adapter = BukkitAdaptor.adapt(player); if (adapter != null) adapter.updateLastSuccessfulInteractionTick(adapter.gameTicks());
        // The kitchen consumes native durability itself; refresh the type/count tooltip after its use commits.
        player.getScheduler().run(plugin, task -> hydrate(player), null);
    }
    public void hydrate(Player player) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            var item = player.getInventory().getItem(slot);
            if (!OilPotData.pot(item) || !OilPotData.typed(item) && !Items.id(item).equals(OilPotData.FALLBACK) && !Items.id(item).equals(OilPotData.FALLBACK_EMPTY)) continue;
            try {
                var result = OilPotData.write(item, OilPotData.read(item), plugin);
                if (result != null) player.getInventory().setItem(slot, result);
            } catch (IllegalArgumentException invalid) { plugin.getLogger().warning("Invalid oil pot data retained in slot " + slot + " for " + player.getUniqueId()); }
        }
    }
    @EventHandler public void join(PlayerJoinEvent event) { event.getPlayer().getScheduler().run(plugin, task -> hydrate(event.getPlayer()), null); }
    @EventHandler public void reload(CraftEngineReloadEvent event) { for (var player : Bukkit.getOnlinePlayers()) player.getScheduler().run(plugin, task -> hydrate(player), null); }
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void placing(CustomBlockAttemptPlaceEvent event) {
        if (!event.customBlock().id().asString().equals(OilPotData.FALLBACK)) return;
        if (!Bukkit.isOwnedByCurrentRegion(event.player()) || !Bukkit.isOwnedByCurrentRegion(event.location())
                || !BukkitCraftEngine.instance().antiGriefProvider().test(event.player(), Flag.PLACE, event.location())) { event.setCancelled(true); return; }
        OilPotController.placing(event.location(), plugin);
    }
    private void mismatch(Player player) { player.sendActionBar(net.kyori.adventure.text.Component.translatable("message.kaleidoscope_grilling.oil_type_mismatch")); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void drops(BlockBreakEvent event) {
        var block = event.getBlock(); var state = CraftEngineBlocks.getCustomBlockState(block);
        if (state == null || !state.owner().value().id().asString().equals(OilPotData.FALLBACK)) return;
        var entity = BukkitAdaptor.adapt(block.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(block.getX(), block.getY(), block.getZ()));
        var controller = entity == null ? null : entity.controller.get(OilPotController.class, 0);
        if (controller != null) controller.suppressDrops(!event.isDropItems());
    }
}
