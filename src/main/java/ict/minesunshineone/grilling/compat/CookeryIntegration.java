package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.item.*;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.util.PreparedPlayerOutput;
import net.kaleidoscope.cookery.api.event.*;
import net.kaleidoscope.cookery.block.entity.*;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class CookeryIntegration implements Listener, AutoCloseable {
    private final KaleidoscopeGrillingPlugin plugin;
    private final Field potResult, stockpotResult;
    private CookeryHooks hooks;
    private final CookeryRecipeRecords records;
    private final CookeryIngredientTransfers ingredients;
    public Object ingredientUse(Object behavior,Object[] arguments){return ingredients.use(behavior,arguments);}
    public Object recipeUse(Object behavior,Object[] arguments){return records.use(behavior,arguments);}
    private final KitchenChoppingOverrides choppingOverrides=new KitchenChoppingOverrides();
    public Object choppingRecipe(Object[] arguments){return choppingOverrides.recipe(arguments);}
    private static final net.momirealms.craftengine.core.util.Key WOOD_SOUND=net.momirealms.craftengine.core.util.Key.of("minecraft:block.wood.place"),WATER_SOUND=net.momirealms.craftengine.core.util.Key.of("minecraft:item.bucket.empty");
    public Object choppingSound(Object[] arguments){
        if(!WOOD_SOUND.equals(arguments[2]))return arguments[2];
        var world=(net.momirealms.craftengine.core.world.World)arguments[0];var center=(net.momirealms.craftengine.core.world.Vec3d)arguments[1];
        var pos=new BlockPos((int)Math.floor(center.x),(int)Math.floor(center.y),(int)Math.floor(center.z));var platform=(World)world.platformWorld();
        if(!plugin.isEnabled()||!Bukkit.isOwnedByCurrentRegion(platform,pos.x()>>4,pos.z()>>4))return arguments[2];
        var entity=world.storageWorld().getBlockEntityAtIfLoaded(pos,false);if(entity==null||!entity.isValid())return arguments[2];
        var controller=entity.controller.get(ChoppingBoardController.class,0);
        return controller!=null&&waterCut(controller.placedItem().id().asString(),controller.currentStage())?WATER_SOUND:arguments[2];
    }
    static boolean waterCut(String item,int stage){return stage==3&&item.equals("kaleidoscope_grilling:sweet_potato_powder");}
    public CookeryIntegration(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;ingredients=new CookeryIngredientTransfers(plugin);records=new CookeryRecipeRecords(plugin,ingredients);
        try { potResult = PotController.class.getDeclaredField("result"); stockpotResult = StockpotController.class.getDeclaredField("result");
            potResult.setAccessible(true); stockpotResult.setAccessible(true); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Kitchen result API has changed", error); }
    }
    public void installHooks() { if (hooks == null) hooks = new CookeryHooks(plugin, this); }
    public Object captureChop(Object value){
        var controller=(ChoppingBoardController)value;var entity=controller.blockEntity();
        if(!plugin.isEnabled()||entity.world==null||!entity.isValid())return null;
        var world=(World)entity.world.world().platformWorld();var pos=entity.pos;
        if(!Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4)||!controller.placedItem().id().asString().equals("minecraft:chicken"))return null;
        long generation=plugin.contentGeneration(),activation=plugin.activation();
        return (Runnable)()->{
            if(!plugin.isEnabled()||plugin.contentGeneration()!=generation||plugin.activation()!=activation||!Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4)
                    ||!entity.isValid()||entity.world.getBlockEntityAtIfLoaded(pos,false)!=entity||!Boolean.TRUE.equals(world.getGameRuleValue(GameRules.BLOCK_DROPS)))return;
            var result=ict.minesunshineone.kaleidoscope.util.Items.create("kaleidoscope_grilling:chicken_skin",1+java.util.concurrent.ThreadLocalRandom.current().nextInt(3));
            if(result!=null)world.dropItemNaturally(new Location(world,pos.x()+.5,pos.y()+.5,pos.z()+.5),result);
        };
    }
    public boolean table(net.momirealms.craftengine.core.block.ImmutableBlockState state) {
        return state != null && state.behavior().getFirst(net.kaleidoscope.cookery.block.behavior.TableBehavior.class) != null;
    }
    public void activate() {
        var manager=net.momirealms.craftengine.core.plugin.CraftEngine.instance().packManager();
        net.momirealms.craftengine.core.plugin.config.ConfigParser chopping=null;
        for(var parser:net.momirealms.craftengine.core.registry.BuiltInRegistries.CONFIG_PARSER)if(parser.loadingStage()==net.kaleidoscope.cookery.recipe.FoodRecipeManager.CHOPPING_BOARD_RAWS)chopping=parser;
        if(chopping==null)throw new IllegalStateException("Kitchen chopping parser is missing");
        manager.unregisterConfigSectionParser(chopping);
        if(!manager.registerConfigSectionParser(choppingOverrides.before(chopping)))throw new IllegalStateException("Kitchen chopping parser ordering could not be registered");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (World world : Bukkit.getWorlds()) for (Chunk chunk : world.getLoadedChunks()) {
            int x = chunk.getX(), z = chunk.getZ();
            Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                var stored = BukkitAdaptor.adapt(world).storageWorld().getChunkAtIfLoaded(x, z);
                if (stored == null || !world.isChunkLoaded(x, z)) return;
                for (var entity : stored.blockEntities()) {
                    var wrapped = (BlockEntityController) wrap(entity, entity.controller);
                    if (wrapped == entity.controller) continue;
                    entity.controller = wrapped; ((CookeryCompanionController) wrapped).initializeView();
                    stored.replaceOrCreateTickingBlockEntity(entity); stored.setUnsaved(true);
                }
            });
        }
    }
    public Object wrap(Object entity, Object original) {
        var controller = (BlockEntityController) original;
        if (controller.get(CookeryCompanionController.class, 0) != null) return controller;
        BlockEntityController kitchen = controller.get(PotController.class, 0);
        if (kitchen == null) kitchen = controller.get(StockpotController.class, 0);
        Field field = kitchen instanceof PotController ? potResult : kitchen instanceof StockpotController ? stockpotResult : null;
        if (field == null) return controller;
        return new CookeryCompanionController((BlockEntity) entity, controller, kitchen, field, plugin);
    }
    public void reset(Object value) {
        var owner = ((BlockEntityController) value).blockEntity().controller; if (owner == null) return;
        var controller = owner.get(CookeryCompanionController.class, 0);
        if (controller != null) controller.resetPot();
    }
    public Object captureOil(Object target, Object value) {
        PotController pot = (PotController) target;
        var controller = pot.blockEntity().controller.get(CookeryCompanionController.class, 0);
        if (controller == null || pot.hasOil()) return null;
        ItemStack item = (ItemStack) ((Item) value).platformItem();
        String type = OilPotData.typed(item) ? OilPotData.read(item).type().id : "default";
        return (Runnable) () -> { if (pot.hasOil()) controller.oil(type); };
    }
    public Object serveItem(Object target, Object value) {
        Item item = (Item) value; if (item == null || item.isEmpty()) return item;
        var owner = ((BlockEntityController) target).blockEntity().controller; if (owner == null) return item;
        var controller = owner.get(CookeryCompanionController.class, 0);
        return controller == null ? item : net.momirealms.craftengine.bukkit.util.ItemStackUtils.wrap(controller.serve((ItemStack) item.platformItem()));
    }
    private CookeryCompanionController controller(Location location) {
        if (!Bukkit.isOwnedByCurrentRegion(location)) return null;
        var entity = BukkitAdaptor.adapt(location.getWorld()).storageWorld().getBlockEntityAtIfLoaded(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
        return entity == null ? null : entity.controller.get(CookeryCompanionController.class, 0);
    }
    private boolean isSeasonContextLive(
            org.bukkit.entity.Player player,
            Location location,
            CookeryCompanionController controller,
            BlockEntity entity,
            net.momirealms.craftengine.core.block.ImmutableBlockState state,
            GameMode mode,
            long activation,
            long generation
    ) {
        if (!this.plugin.isEnabled() || this.plugin.activation() != activation || this.plugin.contentGeneration() != generation) {
            return false;
        }
        if (net.momirealms.craftengine.core.plugin.CraftEngine.instance().isReloading()
                || !this.plugin.getConfig().getBoolean("hot-food.cookery-integration", true)) {
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player) || !player.isValid() || player.isDead() || player.getGameMode() != mode) {
            return false;
        }
        return player.getWorld() == location.getWorld()
                && controller(location) == controller
                && entity.isValid()
                && entity.blockState == state;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void season(CustomBlockInteractEvent event) {
        if (event.action() != CustomBlockInteractEvent.Action.RIGHT_CLICK || event.hand() != InteractionHand.MAIN_HAND) return;
        var player = event.player();if(!Bukkit.isOwnedByCurrentRegion(player))return;
        var held = player.getInventory().getItemInMainHand().clone();
        if (!SeasoningData.finished(held)) return;
        var location=event.location();var controller = controller(location); if (controller == null) return;
        event.setCancelled(true);
        if (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE) return;
        if (!plugin.getConfig().getBoolean("hot-food.cookery-integration", true)) {
            player.sendActionBar(net.kyori.adventure.text.Component.translatable("message.kaleidoscope_grilling.cookery_integration_disabled")); return;
        }
        long activation = this.plugin.activation();
        long generation = this.plugin.contentGeneration();
        var entity = controller.blockEntity();
        var state = entity.blockState;
        var mode = player.getGameMode();
        BooleanSupplier live = () -> isSeasonContextLive(player, location, controller, entity, state, mode, activation, generation);
        try {
            if(!live.getAsBoolean())return;
            var ingredients = SeasoningData.ingredients(held); if (ingredients.isEmpty()) return;
            var prepared=controller.prepareSeason(ingredients);
            if(!BukkitCraftEngine.instance().antiGriefProvider().test(player,Flag.INTERACT,location)||!live.getAsBoolean())return;
            ItemStack replacement = mode == GameMode.CREATIVE ? held : SeasoningData.afterUse(held, 1, plugin);
            if (replacement == null) return;
            if(!PreparedPlayerOutput.replaceHand(player,EquipmentSlot.HAND,held,replacement,List.of(),plugin,live,()->live.getAsBoolean()&&prepared.getAsBoolean()))return;
            if(!Bukkit.isOwnedByCurrentRegion(player))return;
            if(SeasoningData.finished(replacement))plugin.grillActions().start(player,EquipmentSlot.HAND,"season",replacement);
            player.getWorld().playSound(player.getLocation(), "kaleidoscope_grilling:season",SoundCategory.PLAYERS,.85f,1);player.swingMainHand();
        } catch (IllegalArgumentException invalid) { player.sendMessage("调料数据无效，未消耗调料瓶"); }
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pot(PotExtractDishEvent event) {
        var controller = controller(event.location()); if (controller == null) return;
        if (event.dish() == null || event.dish().isEmpty()) { event.setCancelled(true); return; }
        event.setDish(controller.serve(event.dish()));
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stockpot(StockpotExtractDishEvent event) {
        var controller = controller(event.location()); if (controller == null) return;
        if (event.dish() == null || event.dish().isEmpty()) { event.setCancelled(true); return; }
        event.setDish(controller.serve(event.dish()));
    }
    @Override public void close() { if (hooks != null) { hooks.close(); hooks = null; } }
}
