package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.item.OilPotData;
import ict.minesunshineone.grilling.item.SeasoningData;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.event.PotExtractDishEvent;
import net.kaleidoscope.cookery.api.event.StockpotExtractDishEvent;
import net.kaleidoscope.cookery.block.behavior.TableBehavior;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.FoodRecipeManager;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.ConfigParser;
import net.momirealms.craftengine.core.registry.BuiltInRegistries;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.chunk.CEChunk;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class CookeryIntegration implements Listener, AutoCloseable {
    private static final Key WOOD_SOUND = Key.of("minecraft:block.wood.place");
    private static final Key WATER_SOUND = Key.of("minecraft:item.bucket.empty");

    private record PendingOil(PotController pot, String type) { }

    private final KaleidoscopeGrillingPlugin plugin;
    private final Field potResult;
    private final Field stockpotResult;
    private final CookeryRecipeRecords records;
    private final CookeryIngredientTransfers ingredients;
    private final KitchenChoppingOverrides choppingOverrides = new KitchenChoppingOverrides();
    private final ThreadLocal<Deque<PendingOil>> pendingOils = ThreadLocal.withInitial(ArrayDeque::new);
    private AutoCloseable companionHook;
    private boolean extensionsRegistered;

    public CookeryIntegration(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        this.ingredients = new CookeryIngredientTransfers(plugin);
        this.records = new CookeryRecipeRecords(plugin, this.ingredients);
        try {
            this.potResult = PotController.class.getDeclaredField("result");
            this.stockpotResult = StockpotController.class.getDeclaredField("result");
            this.potResult.setAccessible(true);
            this.stockpotResult.setAccessible(true);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Kitchen result API has changed", error);
        }
    }

    public void installHooks() {
        if (this.companionHook == null) {
            try {
                Class<?> hookClass = Class.forName("ict.minesunshineone.grilling.compat.CookeryCompanionHook");
                Constructor<?> ctor = hookClass.getConstructor(BiFunction.class);
                BiFunction<Object, Object, Object> wrapFn = this::wrap;
                this.companionHook = (AutoCloseable) ctor.newInstance(wrapFn);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot install CookeryCompanionHook", error);
            }
        }
    }

    private Key choppingSound(net.momirealms.craftengine.core.world.World world, Vec3d center, Key defaultSound) {
        if (!WOOD_SOUND.equals(defaultSound)) {
            return defaultSound;
        }
        BlockPos pos = new BlockPos((int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z));
        World platform = (World) world.platformWorld();
        if (!this.plugin.isEnabled() || !Bukkit.isOwnedByCurrentRegion(platform, pos.x() >> 4, pos.z() >> 4)) {
            return defaultSound;
        }
        BlockEntity entity = world.storageWorld().getBlockEntityAtIfLoaded(pos, false);
        if (entity == null || !entity.isValid()) {
            return defaultSound;
        }
        ChoppingBoardController controller = entity.controller.get(ChoppingBoardController.class, 0);
        return controller != null && waterCut(controller.placedItem().id().asString(), controller.currentStage())
                ? WATER_SOUND
                : defaultSound;
    }

    static boolean waterCut(String item, int stage) {
        return stage == 3 && item.equals("kaleidoscope_grilling:sweet_potato_powder");
    }

    private Runnable captureChop(ChoppingBoardController controller) {
        BlockEntity entity = controller.blockEntity();
        if (!this.plugin.isEnabled() || entity.world == null || !entity.isValid()) {
            return null;
        }
        World world = (World) entity.world.world().platformWorld();
        BlockPos pos = entity.pos;
        if (!Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)
                || !controller.placedItem().id().asString().equals("minecraft:chicken")) {
            return null;
        }
        long generation = this.plugin.contentGeneration();
        long activation = this.plugin.activation();
        return () -> {
            if (!this.plugin.isEnabled()
                    || this.plugin.contentGeneration() != generation
                    || this.plugin.activation() != activation
                    || !Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)
                    || !entity.isValid()
                    || entity.world.getBlockEntityAtIfLoaded(pos, false) != entity
                    || !GameRuleCompat.blockDrops(world)) {
                return;
            }
            ItemStack result = Items.create("kaleidoscope_grilling:chicken_skin", 1 + ThreadLocalRandom.current().nextInt(3));
            if (result != null) {
                world.dropItemNaturally(new Location(world, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5), result);
            }
        };
    }

    public boolean table(ImmutableBlockState state) {
        return state != null && state.behavior().getFirst(TableBehavior.class) != null;
    }

    public void activate() {
        registerExtensions();
        var manager = CraftEngine.instance().packManager();
        ConfigParser chopping = null;
        for (ConfigParser parser : BuiltInRegistries.CONFIG_PARSER) {
            if (parser.loadingStage() == FoodRecipeManager.CHOPPING_BOARD_RAWS) {
                chopping = parser;
            }
        }
        if (chopping == null) {
            throw new IllegalStateException("Kitchen chopping parser is missing");
        }
        manager.unregisterConfigSectionParser(chopping);
        if (!manager.registerConfigSectionParser(this.choppingOverrides.before(chopping))) {
            throw new IllegalStateException("Kitchen chopping parser ordering could not be registered");
        }
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                int x = chunk.getX();
                int z = chunk.getZ();
                SafeScheduler.runRegion(this.plugin, world, x, z, () -> {
                    CEChunk stored = BukkitAdaptor.adapt(world).storageWorld().getChunkAtIfLoaded(x, z);
                    if (stored == null || !world.isChunkLoaded(x, z)) {
                        return;
                    }
                    for (BlockEntity entity : stored.blockEntities()) {
                        BlockEntityController wrapped = (BlockEntityController) wrap(entity, entity.controller);
                        if (wrapped == entity.controller) {
                            continue;
                        }
                        entity.controller = wrapped;
                        ((CookeryCompanionController) wrapped).initializeView();
                        stored.replaceOrCreateTickingBlockEntity(entity);
                        stored.setUnsaved(true);
                    }
                });
            }
        }
    }

    private void registerExtensions() {
        if (this.extensionsRegistered) {
            return;
        }
        this.extensionsRegistered = true;
        CookeryExtensionRegistry registry = CookeryExtensionRegistry.instance();
        registry.registerIngredientAlias(this.plugin, CookeryVinegar.CONTENTS, CookeryVinegar.FULL);
        registry.registerPotExtension(this.plugin, new CookeryExtensionRegistry.PotExtension() {
            @Override
            public InteractionResult beforeRecipe(UseOnContext context, PotController controller,
                                                  net.momirealms.craftengine.core.entity.player.Player player,
                                                  InteractionHand hand, Item item, boolean hasHeatSource) {
                return CookeryIntegration.this.records.usePot(controller, player, hand, item, hasHeatSource);
            }

            @Override
            public InteractionResult beforeAddIngredient(UseOnContext context, PotController controller,
                                                         net.momirealms.craftengine.core.entity.player.Player player,
                                                         InteractionHand hand, Item item, boolean hasHeatSource) {
                return CookeryIntegration.this.ingredients.usePot(controller, player, hand, item, hasHeatSource);
            }

            @Override
            public InteractionResult beforeTakeIngredient(PotController controller,
                                                          net.momirealms.craftengine.core.entity.player.Player player,
                                                          InteractionHand hand) {
                return CookeryIntegration.this.ingredients.usePot(controller, player, hand, player.getItemInHand(hand), false);
            }

            @Override
            public InteractionResult onUseFallback(UseOnContext context, PotController controller,
                                                   net.momirealms.craftengine.core.entity.player.Player player,
                                                   ImmutableBlockState state, boolean hasHeatSource) {
                return CookeryIntegration.this.ingredients.usePotFallback(context, controller, player);
            }

            @Override
            public boolean guardIngredientTransfer(PotController controller, CookeryExtensionRegistry.TransferKind kind) {
                return CookeryIngredientTransfers.guarded(controller, kind);
            }

            @Override
            public void beforeAddOil(PotController controller, Item oilItem) {
                recordPendingOil(controller, oilItem);
            }

            @Override
            public void afterAddOil(PotController controller, Item oilItem) {
                commitPendingOil(controller);
            }

            @Override
            public void afterReset(PotController controller) {
                reset(controller);
            }

            @Override
            public Item transformServedItem(PotController controller, Item item) {
                return serveItem(controller, item);
            }
        });
        registry.registerStockpotExtension(this.plugin, new CookeryExtensionRegistry.StockpotExtension() {
            @Override
            public InteractionResult beforeRecipe(StockpotController controller,
                                                  net.momirealms.craftengine.core.entity.player.Player player,
                                                  InteractionHand hand, Item item) {
                return CookeryIntegration.this.records.useStockpot(controller, player, hand, item);
            }

            @Override
            public InteractionResult beforeIngredient(StockpotController controller,
                                                      net.momirealms.craftengine.core.entity.player.Player player,
                                                      InteractionHand hand, Item item) {
                return CookeryIntegration.this.ingredients.useStockpot(controller, player, hand, item);
            }

            @Override
            public boolean guardIngredientTransfer(StockpotController controller, CookeryExtensionRegistry.TransferKind kind) {
                return CookeryIngredientTransfers.guarded(controller, kind);
            }

            @Override
            public Item transformServedItem(StockpotController controller, Item item) {
                return serveItem(controller, item);
            }
        });
        registry.registerChoppingExtension(this.plugin, new CookeryExtensionRegistry.ChoppingExtension() {
            @Override
            public Key resolveChopSound(net.momirealms.craftengine.core.world.World world, Vec3d pos, Key defaultSound, float pitch) {
                return choppingSound(world, pos, defaultSound);
            }

            @Override
            public ChoppingBoardRecipe transformRecipe(ChoppingBoardRecipe recipe) {
                return CookeryIntegration.this.choppingOverrides.transform(recipe);
            }

            @Override
            public Runnable beforeChop(ChoppingBoardController controller) {
                return captureChop(controller);
            }
        });
    }

    private void recordPendingOil(PotController pot, Item oilItem) {
        if (pot == null || pot.hasOil() || oilItem == null) {
            this.pendingOils.get().push(new PendingOil(pot, null));
            return;
        }
        ItemStack stack = (ItemStack) oilItem.platformItem();
        String type = OilPotData.typed(stack) ? OilPotData.read(stack).type().id : "default";
        this.pendingOils.get().push(new PendingOil(pot, type));
    }

    private void commitPendingOil(PotController pot) {
        Deque<PendingOil> stack = this.pendingOils.get();
        PendingOil entry = stack.isEmpty() ? null : stack.pop();
        if (stack.isEmpty()) {
            this.pendingOils.remove();
        }
        if (entry == null || entry.pot != pot || entry.type == null || !pot.hasOil()) {
            return;
        }
        BlockEntityController owner = pot.blockEntity().controller;
        if (owner == null) {
            return;
        }
        CookeryCompanionController companion = owner.get(CookeryCompanionController.class, 0);
        if (companion != null) {
            companion.oil(entry.type);
        }
    }

    public Object wrap(Object entity, Object original) {
        BlockEntityController controller = (BlockEntityController) original;
        if (controller.get(CookeryCompanionController.class, 0) != null) {
            return controller;
        }
        BlockEntityController kitchen = controller.get(PotController.class, 0);
        if (kitchen == null) {
            kitchen = controller.get(StockpotController.class, 0);
        }
        Field field = kitchen instanceof PotController
                ? this.potResult
                : (kitchen instanceof StockpotController ? this.stockpotResult : null);
        if (field == null) {
            return controller;
        }
        return new CookeryCompanionController((BlockEntity) entity, controller, kitchen, field, this.plugin);
    }

    private void reset(BlockEntityController value) {
        BlockEntityController owner = value.blockEntity().controller;
        if (owner == null) {
            return;
        }
        CookeryCompanionController controller = owner.get(CookeryCompanionController.class, 0);
        if (controller != null) {
            controller.resetPot();
        }
    }

    private Item serveItem(BlockEntityController target, Item item) {
        if (item == null || item.isEmpty()) {
            return item;
        }
        BlockEntityController owner = target.blockEntity().controller;
        if (owner == null) {
            return item;
        }
        CookeryCompanionController controller = owner.get(CookeryCompanionController.class, 0);
        return controller == null ? item : ItemStackUtils.wrap(controller.serve((ItemStack) item.platformItem()));
    }

    private CookeryCompanionController controller(Location location) {
        if (!Bukkit.isOwnedByCurrentRegion(location)) {
            return null;
        }
        BlockEntity entity = BukkitAdaptor.adapt(location.getWorld()).storageWorld()
                .getBlockEntityAtIfLoaded(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
        return entity == null ? null : entity.controller.get(CookeryCompanionController.class, 0);
    }

    private boolean isSeasonContextLive(
            Player player,
            Location location,
            CookeryCompanionController controller,
            BlockEntity entity,
            ImmutableBlockState state,
            GameMode mode,
            long activation,
            long generation
    ) {
        if (!this.plugin.isEnabled() || this.plugin.activation() != activation || this.plugin.contentGeneration() != generation) {
            return false;
        }
        if (CraftEngine.instance().isReloading()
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
        if (event.action() != CustomBlockInteractEvent.Action.RIGHT_CLICK || event.hand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Player player = event.player();
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand().clone();
        if (!SeasoningData.finished(held)) {
            return;
        }
        Location location = event.location();
        CookeryCompanionController controller = controller(location);
        if (controller == null) {
            return;
        }
        event.setCancelled(true);
        if (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE) {
            return;
        }
        if (!this.plugin.getConfig().getBoolean("hot-food.cookery-integration", true)) {
            player.sendActionBar(Component.translatable("message.kaleidoscope_grilling.cookery_integration_disabled"));
            return;
        }
        long activation = this.plugin.activation();
        long generation = this.plugin.contentGeneration();
        BlockEntity entity = controller.blockEntity();
        ImmutableBlockState state = entity.blockState;
        GameMode mode = player.getGameMode();
        BooleanSupplier live = () -> isSeasonContextLive(player, location, controller, entity, state, mode, activation, generation);
        try {
            if (!live.getAsBoolean()) {
                return;
            }
            List<String> list = SeasoningData.ingredients(held);
            if (list.isEmpty()) {
                return;
            }
            BooleanSupplier prepared = controller.prepareSeason(list);
            if (!BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, location) || !live.getAsBoolean()) {
                return;
            }
            ItemStack replacement = mode == GameMode.CREATIVE ? held : SeasoningData.afterUse(held, 1, this.plugin);
            if (replacement == null) {
                return;
            }
            if (!PreparedPlayerOutput.replaceHand(player, EquipmentSlot.HAND, held, replacement, List.of(), this.plugin,
                    live, () -> live.getAsBoolean() && prepared.getAsBoolean())) {
                return;
            }
            if (!Bukkit.isOwnedByCurrentRegion(player)) {
                return;
            }
            if (SeasoningData.finished(replacement)) {
                this.plugin.grillActions().start(player, EquipmentSlot.HAND, "season", replacement);
            }
            player.getWorld().playSound(player.getLocation(), "kaleidoscope_grilling:season", SoundCategory.PLAYERS, 0.85f, 1.0f);
            player.swingMainHand();
        } catch (IllegalArgumentException invalid) {
            player.sendMessage("调料数据无效，未消耗调料瓶");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pot(PotExtractDishEvent event) {
        CookeryCompanionController controller = controller(event.location());
        if (controller == null) {
            return;
        }
        if (event.dish() == null || event.dish().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        event.setDish(controller.serve(event.dish()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stockpot(StockpotExtractDishEvent event) {
        CookeryCompanionController controller = controller(event.location());
        if (controller == null) {
            return;
        }
        if (event.dish() == null || event.dish().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        event.setDish(controller.serve(event.dish()));
    }

    @Override
    public void close() {
        this.pendingOils.remove();
        if (this.extensionsRegistered) {
            this.extensionsRegistered = false;
            CookeryExtensionRegistry.instance().unregisterAll(this.plugin);
        }
        if (this.companionHook != null) {
            AutoCloseable hook = this.companionHook;
            this.companionHook = null;
            try {
                hook.close();
            } catch (Exception error) {
                throw new IllegalStateException("Cannot close CookeryCompanionHook", error);
            }
        }
    }
}
