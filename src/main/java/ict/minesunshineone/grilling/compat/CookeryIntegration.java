package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import ict.minesunshineone.grilling.item.GrillingListener;
import ict.minesunshineone.grilling.item.OilPotData;
import ict.minesunshineone.grilling.item.SeasoningData;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.grilling.recipe.CookerySeasoningState;
import ict.minesunshineone.grilling.recipe.OilPotState;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.event.PotExtractDishEvent;
import net.kaleidoscope.cookery.api.event.StockpotExtractDishEvent;
import net.kaleidoscope.cookery.block.behavior.TableBehavior;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.kaleidoscope.cookery.recipe.FoodRecipeManager;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.kaleidoscope.lib.compat.GameRuleCompat;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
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
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class CookeryIntegration implements Listener, AutoCloseable {
    private static final String DATA_KEY = "kaleidoscope_grilling:cookery";
    private static final Key WOOD_SOUND = Key.of("minecraft:block.wood.place");
    private static final Key WATER_SOUND = Key.of("minecraft:item.bucket.empty");

    private record PendingOil(PotController pot, String type) { }

    private static final class CompanionData {
        final CookerySeasoningState state = new CookerySeasoningState();
        boolean hadDish;
    }

    private final KaleidoscopeGrillingPlugin plugin;
    private final CookeryRecipeRecords records;
    private final CookeryIngredientTransfers ingredients;
    private final KitchenChoppingOverrides choppingOverrides = new KitchenChoppingOverrides();
    private final ThreadLocal<Deque<PendingOil>> pendingOils = ThreadLocal.withInitial(ArrayDeque::new);
    private boolean extensionsRegistered;

    public CookeryIntegration(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
        this.ingredients = new CookeryIngredientTransfers(plugin);
        this.records = new CookeryRecipeRecords(plugin, this.ingredients);
    }

    private boolean enabled() {
        return this.plugin.isEnabled() && this.plugin.getConfig().getBoolean("hot-food.cookery-integration", true);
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

    public CookeryHudData hudData(BlockEntity blockEntity) {
        if (!this.plugin.isEnabled() || blockEntity == null || blockEntity.world == null || !blockEntity.isValid()) {
            return null;
        }
        PotController pot = blockEntity.controller.get(PotController.class, 0);
        if (pot == null) {
            return null;
        }
        World world = (World) blockEntity.world.world().platformWorld();
        BlockPos pos = blockEntity.pos;
        if (!Bukkit.isOwnedByCurrentRegion(world, pos.x() >> 4, pos.z() >> 4)) {
            return null;
        }
        boolean heat = pos.y() > world.getMinHeight()
                && HeatSourceUtils.isHeatSource(blockEntity.world.world().minecraftWorld(),
                LocationUtils.toBlockPos(new BlockPos(pos.x(), pos.y() - 1, pos.z())));
        List<Component> names = pot.ingredients().stream()
                .filter(item -> !item.isEmpty())
                .map(item -> GrillingItemComponents.effectiveName((ItemStack) item.platformItem()))
                .toList();
        CompanionData data = dataOf(pot);
        return new CookeryHudData(pot.stage().ordinal(), heat, pot.hasOil(), data.state.oil(), names,
                !data.state.seasoning().isEmpty(), enabled());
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
            public void onLoad(PotController controller) {
                CompanionData data = dataOf(controller);
                data.hadDish = !controller.result().isEmpty();
            }

            @Override
            public void onRemove(PotController controller) {
                CookeryIngredientTransfers.removing(controller);
            }

            @Override
            public void onTick(PotController controller) {
                tickPot(controller);
            }

            @Override
            public void loadCustomData(PotController controller, CompoundTag tag) {
                CompanionData data = dataOf(controller);
                data.state.resetPot();
                loadFromTag(data, tag.getCompound(DATA_KEY));
                data.hadDish = !controller.result().isEmpty();
            }

            @Override
            public void saveCustomData(PotController controller, CompoundTag tag) {
                tag.put(DATA_KEY, writeToTag(dataOf(controller)));
            }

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
                CompanionData data = dataOf(controller);
                data.state.resetPot();
                data.hadDish = !controller.result().isEmpty();
                syncPreserved(controller, data);
                controller.markDirty();
            }

            @Override
            public Item transformCookedResult(PotController controller, Item result, PotStage stage) {
                return transformPotCooked(controller, result, stage);
            }

            @Override
            public Item transformServedItem(PotController controller, Item item) {
                return serveItem(controller, item);
            }
        });
        registry.registerStockpotExtension(this.plugin, new CookeryExtensionRegistry.StockpotExtension() {
            @Override
            public void onLoad(StockpotController controller) {
                CompanionData data = dataOf(controller);
                data.hadDish = !controller.result().isEmpty();
            }

            @Override
            public void onRemove(StockpotController controller) {
                CookeryIngredientTransfers.removing(controller);
            }

            @Override
            public void loadCustomData(StockpotController controller, CompoundTag tag) {
                CompanionData data = dataOf(controller);
                data.state.resetPot();
                loadFromTag(data, tag.getCompound(DATA_KEY));
                data.hadDish = !controller.result().isEmpty();
            }

            @Override
            public void saveCustomData(StockpotController controller, CompoundTag tag) {
                tag.put(DATA_KEY, writeToTag(dataOf(controller)));
            }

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
            public Item transformCookedResult(StockpotController controller, Item result) {
                return transformStockpotCooked(controller, result);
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

    private CompanionData dataOf(PotController pot) {
        return pot.computeExtensionDataIfAbsent(DATA_KEY, key -> {
            CompanionData data = new CompanionData();
            loadFromTag(data, pot.getPreservedExtensionTag(DATA_KEY));
            data.hadDish = !pot.result().isEmpty();
            return data;
        });
    }

    private CompanionData dataOf(StockpotController stockpot) {
        return stockpot.computeExtensionDataIfAbsent(DATA_KEY, key -> {
            CompanionData data = new CompanionData();
            loadFromTag(data, stockpot.getPreservedExtensionTag(DATA_KEY));
            data.hadDish = !stockpot.result().isEmpty();
            return data;
        });
    }

    private CompanionData dataOf(BlockEntityController controller) {
        if (controller instanceof PotController pot) {
            return dataOf(pot);
        }
        if (controller instanceof StockpotController stockpot) {
            return dataOf(stockpot);
        }
        return null;
    }

    private static void loadFromTag(CompanionData data, CompoundTag tag) {
        if (tag == null) {
            return;
        }
        if (tag.getInt("version", 1) != 1) {
            throw new IllegalArgumentException("Unsupported cookery companion data version");
        }
        String oil = tag.getString("oil", "");
        if (!oil.isEmpty()) {
            data.state.oil(oil);
        }
        String values = tag.getString("seasoning", "");
        data.state.seasoning(values.isEmpty() ? List.of() : List.of(values.split("\n", -1)));
    }

    private static CompoundTag writeToTag(CompanionData data) {
        CompoundTag tag = new CompoundTag();
        writeIntoTag(tag, data);
        return tag;
    }

    private static void writeIntoTag(CompoundTag tag, CompanionData data) {
        tag.putInt("version", 1);
        tag.putString("oil", data.state.oil());
        tag.putString("seasoning", String.join("\n", data.state.seasoning()));
    }

    private static void syncPreserved(PotController pot, CompanionData data) {
        CompoundTag preserved = pot.getPreservedExtensionTag(DATA_KEY);
        if (preserved != null) {
            writeIntoTag(preserved, data);
        }
    }

    private static void syncPreserved(StockpotController stockpot, CompanionData data) {
        CompoundTag preserved = stockpot.getPreservedExtensionTag(DATA_KEY);
        if (preserved != null) {
            writeIntoTag(preserved, data);
        }
    }

    private static void syncPreserved(BlockEntityController controller, CompanionData data) {
        if (controller instanceof PotController pot) {
            syncPreserved(pot, data);
        } else if (controller instanceof StockpotController stockpot) {
            syncPreserved(stockpot, data);
        }
    }

    private static void markDirty(BlockEntityController controller) {
        if (controller instanceof PotController pot) {
            pot.markDirty();
        } else if (controller instanceof StockpotController stockpot) {
            stockpot.markDirty();
        }
    }

    private void tickPot(PotController pot) {
        CompanionData data = pot.getExtensionData(DATA_KEY, CompanionData.class);
        boolean hasResult = !pot.result().isEmpty();
        if (data == null) {
            if (hasResult) {
                dataOf(pot).hadDish = true;
            }
            return;
        }
        if (data.hadDish && !hasResult) {
            data.state.resetPot();
            data.hadDish = false;
            syncPreserved(pot, data);
            pot.markDirty();
            return;
        }
        data.hadDish = hasResult;
    }

    private Item transformPotCooked(PotController pot, Item result, PotStage stage) {
        CompanionData data = dataOf(pot);
        boolean hadDishBefore = data.hadDish;
        data.hadDish = result != null && !result.isEmpty();
        if (!enabled() || result == null || result.isEmpty()) {
            return result;
        }
        if (stage == PotStage.BURNT && hadDishBefore) {
            return result;
        }
        boolean heat = !data.state.oil().isEmpty();
        if (!heat && data.state.seasoning().isEmpty()) {
            return result;
        }
        return ItemStackUtils.wrap(decorate(pot, data.state, (ItemStack) result.platformItem(), heat));
    }

    private Item transformStockpotCooked(StockpotController stockpot, Item result) {
        CompanionData data = dataOf(stockpot);
        data.hadDish = result != null && !result.isEmpty();
        if (!enabled() || result == null || result.isEmpty()) {
            return result;
        }
        if (data.state.seasoning().isEmpty()) {
            return result;
        }
        return ItemStackUtils.wrap(decorate(stockpot, data.state, (ItemStack) result.platformItem(), true));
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
        CompanionData data = dataOf(pot);
        data.state.oil(entry.type);
        syncPreserved(pot, data);
        pot.markDirty();
    }

    private ItemStack decorate(BlockEntityController kitchen, CookerySeasoningState state, ItemStack source, boolean heat) {
        ItemStack dish = source.clone();
        if (!enabled() || dish.isEmpty()) {
            return dish;
        }
        if (heat) {
            int ticks = kitchen instanceof StockpotController
                    ? 1200
                    : this.plugin.oils().heatTicks(
                            state.oil().isEmpty() || state.oil().equals("default")
                                    ? OilPotState.Type.FAT
                                    : OilPotState.Type.of(state.oil()));
            GrillingListener.setHeat(dish, ((World) kitchen.blockEntity().world.world().platformWorld()).getGameTime() + ticks);
        }
        if (!state.seasoning().isEmpty()) {
            SeasoningData.ingredients(dish, state.seasoning());
        }
        return dish;
    }

    private ItemStack serve(BlockEntityController kitchen, ItemStack source) {
        CompanionData data = dataOf(kitchen);
        if (data == null) {
            return source;
        }
        return decorate(kitchen, data.state, source, true);
    }

    private Item serveItem(BlockEntityController target, Item item) {
        if (item == null || item.isEmpty()) {
            return item;
        }
        return ItemStackUtils.wrap(serve(target, (ItemStack) item.platformItem()));
    }

    private BlockEntityController kitchenController(Location location) {
        if (!Bukkit.isOwnedByCurrentRegion(location)) {
            return null;
        }
        BlockEntity entity = BukkitAdaptor.adapt(location.getWorld()).storageWorld()
                .getBlockEntityAtIfLoaded(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
        if (entity == null || !entity.isValid()) {
            return null;
        }
        BlockEntityController pot = entity.controller.get(PotController.class, 0);
        return pot != null ? pot : entity.controller.get(StockpotController.class, 0);
    }

    private BooleanSupplier prepareSeason(BlockEntityController kitchen, List<String> values) {
        List<String> ingredientsList = List.copyOf(values);
        CompoundTag before = new CompoundTag();
        kitchen.saveCustomData(before);
        return () -> {
            CompoundTag current = new CompoundTag();
            kitchen.saveCustomData(current);
            if (!before.equals(current)) {
                return false;
            }
            CompanionData data = dataOf(kitchen);
            if (data == null) {
                return false;
            }
            List<String> previous = data.state.seasoning();
            data.state.seasoning(ingredientsList);
            try {
                syncPreserved(kitchen, data);
                markDirty(kitchen);
            } catch (RuntimeException failure) {
                data.state.seasoning(previous);
                syncPreserved(kitchen, data);
                throw failure;
            }
            return true;
        };
    }

    private boolean isSeasonContextLive(
            Player player,
            Location location,
            BlockEntityController controller,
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
                && kitchenController(location) == controller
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
        BlockEntityController controller = kitchenController(location);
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
            BooleanSupplier prepared = prepareSeason(controller, list);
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
        BlockEntityController controller = kitchenController(event.location());
        if (!(controller instanceof PotController)) {
            return;
        }
        if (event.dish() == null || event.dish().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        event.setDish(serve(controller, event.dish()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void stockpot(StockpotExtractDishEvent event) {
        BlockEntityController controller = kitchenController(event.location());
        if (!(controller instanceof StockpotController)) {
            return;
        }
        if (event.dish() == null || event.dish().isEmpty()) {
            event.setCancelled(true);
            return;
        }
        event.setDish(serve(controller, event.dish()));
    }

    @Override
    public void close() {
        this.pendingOils.remove();
        HandlerList.unregisterAll(this);
        if (this.extensionsRegistered) {
            this.extensionsRegistered = false;
            CookeryExtensionRegistry.instance().unregisterAll(this.plugin);
        }
    }
}
