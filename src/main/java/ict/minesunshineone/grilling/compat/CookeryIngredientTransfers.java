package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.block.entity.StockpotStage;
import net.kaleidoscope.cookery.recipe.ApplianceFoodRegistry;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.cookery.util.Localization;
import net.kaleidoscope.cookery.util.MessageKeys;
import net.kaleidoscope.cookery.util.RecipeUtils;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.util.PreparedPlayerOutput;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Joint inventory/source changes for the addon's bottled ingredient and source recipe auto-fill. */
public final class CookeryIngredientTransfers {
    private static final class Frame {
        final List<Item> inserted = new ArrayList<>();
        boolean removed;
    }

    private static final class Permit {
        final Object controller;
        final CookeryExtensionRegistry.TransferKind kind;
        boolean used;

        Permit(Object controller, CookeryExtensionRegistry.TransferKind kind) {
            this.controller = controller;
            this.kind = kind;
        }
    }

    private static final Map<BlockEntityController, Frame> BUSY = new ConcurrentHashMap<>();
    private static final ThreadLocal<Permit> PERMIT = new ThreadLocal<>();
    private static final Field POT_INPUTS = field(PotController.class, "ingredients");
    private static final Field STOCK_INPUTS = field(StockpotController.class, "ingredients");
    private static final Field POT_ANIMATING = field(PotController.class, "animating");
    private static final Field POT_EXACT = field(PotController.class, "exactCooking");
    private static final Field POT_BLOCKED = field(PotController.class, "processingBlocked");

    private final KaleidoscopeGrillingPlugin plugin;

    public CookeryIngredientTransfers(KaleidoscopeGrillingPlugin plugin) {
        this.plugin = plugin;
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    public static boolean guarded(BlockEntityController controller, CookeryExtensionRegistry.TransferKind kind) {
        if (controller == null || !BUSY.containsKey(controller)) {
            return false;
        }
        Permit permit = PERMIT.get();
        if (permit != null && permit.controller == controller && permit.kind == kind && !permit.used) {
            permit.used = true;
            return false;
        }
        return true;
    }

    private static <T> T allowed(Object controller, CookeryExtensionRegistry.TransferKind kind, Supplier<T> action) {
        Permit previous = PERMIT.get();
        PERMIT.set(new Permit(controller, kind));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                PERMIT.remove();
            } else {
                PERMIT.set(previous);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static void removing(BlockEntityController controller) {
        Frame frame = BUSY.get(controller);
        if (frame == null) {
            return;
        }
        frame.removed = true;
        try {
            List<Item> inputs = (List<Item>) (controller instanceof PotController ? POT_INPUTS : STOCK_INPUTS).get(controller);
            inputs.removeIf(item -> frame.inserted.stream().anyMatch(own -> own == item));
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot suppress uncommitted kitchen inputs", error);
        }
    }

    private static boolean flag(Field field, Object value) {
        try {
            return field.getBoolean(value);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean canTake(BlockEntityController value) {
        if (value instanceof StockpotController stock) {
            return !stock.hasLid() && (stock.stage() == StockpotStage.PUT_INGREDIENT || stock.stage() == StockpotStage.COOKING);
        }
        PotController pot = (PotController) value;
        if (pot.stage() == PotStage.DONE || pot.stage() == PotStage.BURNT || flag(POT_ANIMATING, pot)) {
            return false;
        }
        try {
            return pot.stage() != PotStage.COOKING || POT_EXACT.get(pot) == null || flag(POT_BLOCKED, pot);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<Item> inputs(BlockEntityController value) {
        return value instanceof PotController pot ? pot.ingredients() : ((StockpotController) value).ingredients();
    }

    private static ApplianceType kind(BlockEntityController value) {
        return value instanceof PotController ? ApplianceType.POT : ApplianceType.STOCKPOT;
    }

    private static CompoundTag save(BlockEntityController value) {
        CompoundTag tag = new CompoundTag();
        value.saveCustomData(tag);
        return tag;
    }

    private boolean isPluginReady(long activation, long generation) {
        return this.plugin.isEnabled()
                && this.plugin.activation() == activation
                && this.plugin.contentGeneration() == generation
                && !CraftEngine.instance().isReloading();
    }

    private static boolean isActorActive(Player actor) {
        return Bukkit.isOwnedByCurrentRegion(actor)
                && actor.isValid()
                && !actor.isDead()
                && actor.getGameMode() != GameMode.SPECTATOR;
    }

    private boolean live(Player actor, BlockEntityController value, long activation, long generation) {
        if (!isPluginReady(activation, generation) || !isActorActive(actor)) {
            return false;
        }
        BlockEntity entity = value.blockEntity();
        if (entity.world == null || !entity.isValid() || entity.world.world().platformWorld() != actor.getWorld()) {
            return false;
        }
        BlockPos pos = entity.pos;
        return Bukkit.isOwnedByCurrentRegion(actor.getWorld(), pos.x() >> 4, pos.z() >> 4)
                && entity.world.getBlockEntityAtIfLoaded(pos, false) == entity
                && entity.controller.get(value.getClass(), 0) == value;
    }

    private static boolean accepts(BlockEntityController value, int count) {
        if (inputs(value).size() + count > 9) {
            return false;
        }
        if (value instanceof PotController pot) {
            return !flag(POT_ANIMATING, pot)
                    && pot.stage() != PotStage.DONE
                    && pot.stage() != PotStage.BURNT
                    && pot.stage() != PotStage.COOKING;
        }
        StockpotController stock = (StockpotController) value;
        return !stock.hasLid() && (stock.stage() == StockpotStage.PUT_INGREDIENT || stock.stage() == StockpotStage.COOKING);
    }

    public InteractionResult usePot(PotController value,
                                    net.momirealms.craftengine.core.entity.player.Player user,
                                    InteractionHand hand,
                                    Item held,
                                    boolean heat) {
        return useInternal(value, user, hand, held, heat);
    }

    public InteractionResult usePotFallback(UseOnContext context,
                                            PotController value,
                                            net.momirealms.craftengine.core.entity.player.Player user) {
        if (context.getHand() != InteractionHand.MAIN_HAND || user == null) {
            return null;
        }
        if (!(user.platformPlayer() instanceof Player actor)
                || !Bukkit.isOwnedByCurrentRegion(actor)
                || context.getLevel().platformWorld() != actor.getWorld()) {
            return null;
        }
        Item held = user.getItemInHand(InteractionHand.MAIN_HAND);
        if (!held.id().asString().equals(CookeryVinegar.BOTTLE)) {
            return null;
        }
        BlockPos pos = context.getClickedPos();
        if (!Bukkit.isOwnedByCurrentRegion(actor.getWorld(), pos.x() >> 4, pos.z() >> 4)) {
            return null;
        }
        return useInternal(value, user, InteractionHand.MAIN_HAND, held, false);
    }

    public InteractionResult useStockpot(StockpotController value,
                                         net.momirealms.craftengine.core.entity.player.Player user,
                                         InteractionHand hand,
                                         Item held) {
        return useInternal(value, user, hand, held, false);
    }

    private InteractionResult useInternal(BlockEntityController value,
                                          net.momirealms.craftengine.core.entity.player.Player user,
                                          InteractionHand hand,
                                          Item held,
                                          boolean heat) {
        if (!(user.platformPlayer() instanceof Player actor)) {
            return null;
        }
        long activation = this.plugin.activation();
        long generation = this.plugin.contentGeneration();
        if (!live(actor, value, activation, generation)) {
            return null;
        }
        List<Item> source = inputs(value);
        Item last = source.isEmpty() ? null : source.getLast();
        boolean add = held.id().equals(CookeryVinegar.FULL) || held.id().equals(CookeryVinegar.CONTENTS);
        boolean take = last != null
                && last.id().equals(CookeryVinegar.CONTENTS)
                && (held.isEmpty() || held.id().asString().equals(CookeryVinegar.BOTTLE));
        if (!add && !take) {
            return null;
        }
        if (take) {
            if (!canTake(value)) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            if (held.isEmpty()) {
                actor.sendActionBar(Component.text("请手持空酒瓶取回醋"));
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            recover(actor, user, value, hand, last, activation, generation);
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (!ApplianceFoodRegistry.instance().isAllowed(kind(value), held.id())) {
            return null;
        }
        if (!accepts(value, 1)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        try {
            Item addition = held.id().equals(CookeryVinegar.FULL)
                    ? CookeryVinegar.ingredient((ItemStack) held.platformItem())
                    : held.copyWithCount(1);
            CookeryVinegar.bottle(addition);
            List<ItemStack> before = PreparedPlayerOutput.snapshot(actor.getInventory());
            List<ItemStack> next = new ArrayList<>(before);
            boolean creative = actor.getGameMode() == GameMode.CREATIVE;
            int slot = hand == InteractionHand.MAIN_HAND ? actor.getInventory().getHeldItemSlot() : 40;
            if (!creative) {
                next.set(slot, before.get(slot).asQuantity(before.get(slot).getAmount() - 1));
            }
            List<ItemStack> returns = new ArrayList<>();
            if (!creative && held.id().equals(CookeryVinegar.FULL)) {
                ItemStack bottle = Items.create(CookeryVinegar.BOTTLE, 1);
                if (bottle == null) {
                    return InteractionResult.SUCCESS_AND_CANCEL;
                }
                returns.add(bottle);
            }
            if (transfer(actor, user, value, heat, before, next, List.of(addition), returns, activation, generation)) {
                feedback(actor, user, value, hand);
            }
        } catch (IllegalArgumentException invalid) {
            actor.sendActionBar(Component.text("醋的数据无效，未消耗原料"));
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    public record FillPlan(List<ItemStack> inventory, List<Item> additions, List<ItemStack> containers) { }

    public static FillPlan plan(List<ItemStack> inventory, List<Key> wanted, boolean creative) {
        if (inventory.size() != 41 || wanted.isEmpty() || wanted.size() > 9) {
            throw new IllegalArgumentException("Invalid kitchen fill plan");
        }
        List<ItemStack> next = new ArrayList<>(inventory.stream().map(ItemStack::clone).toList());
        List<Item> additions = new ArrayList<>();
        List<ItemStack> returns = new ArrayList<>();
        for (Key need : CookeryVinegar.normalize(wanted)) {
            int found = -1;
            for (int slot = 0; slot < 41; slot++) {
                if (!next.get(slot).isEmpty() && Items.id(next.get(slot)).equals(need.asString())) {
                    found = slot;
                    break;
                }
            }
            if (found < 0 && need.equals(CookeryVinegar.FULL)) {
                for (int slot = 0; slot < 41; slot++) {
                    if (!next.get(slot).isEmpty() && Items.id(next.get(slot)).equals(CookeryVinegar.CONTENTS.asString())) {
                        found = slot;
                        break;
                    }
                }
            }
            if (found < 0) {
                return null;
            }
            ItemStack held = next.get(found);
            Item addition;
            if (Items.id(held).equals(CookeryVinegar.FULL.asString())) {
                addition = CookeryVinegar.ingredient(held);
                if (!creative) {
                    ItemStack bottle = Items.create(CookeryVinegar.BOTTLE, 1);
                    if (bottle == null) {
                        return null;
                    }
                    returns.add(bottle);
                }
            } else {
                addition = ItemStackUtils.wrap(held).copyWithCount(1);
                if (addition.id().equals(CookeryVinegar.CONTENTS)) {
                    CookeryVinegar.bottle(addition);
                }
            }
            additions.add(addition);
            if (!creative) {
                next.set(found, held.asQuantity(held.getAmount() - 1));
            }
        }
        return new FillPlan(List.copyOf(next), List.copyOf(additions), List.copyOf(returns));
    }

    public InteractionResult autoFill(BlockEntityController value,
                                      net.momirealms.craftengine.core.entity.player.Player user,
                                      InteractionHand hand,
                                      ItemStack book,
                                      boolean heat) {
        ItemMeta meta = book.getItemMeta();
        if (meta == null) {
            return null;
        }
        PersistentDataContainer data = meta.getPersistentDataContainer();
        String recipe = data.get(RecipeUtils.RECIPE_ID_KEY, PersistentDataType.STRING);
        String type = data.get(RecipeUtils.RECIPE_TYPE_KEY, PersistentDataType.STRING);
        String raw = data.get(RecipeUtils.RECIPE_INGREDIENTS_KEY, PersistentDataType.STRING);
        if (recipe == null || !recipe.startsWith("kaleidoscope_grilling:") || raw == null) {
            return null;
        }
        List<Key> wanted;
        try {
            String[] split = raw.split(",", 10);
            if (split.length > 9) {
                return InteractionResult.SUCCESS_AND_CANCEL;
            }
            wanted = Arrays.stream(split).map(Key::of).toList();
        } catch (IllegalArgumentException invalid) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (!wanted.contains(CookeryVinegar.FULL) && !wanted.contains(CookeryVinegar.CONTENTS)) {
            return null;
        }
        if (!(user.platformPlayer() instanceof Player actor)) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        long activation = this.plugin.activation();
        long generation = this.plugin.contentGeneration();
        if (!live(actor, value, activation, generation) || !inputs(value).isEmpty() || !accepts(value, wanted.size())) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (type != null && type.startsWith("source_") && !type.equals("source_" + kind(value).name().toLowerCase(Locale.ROOT))) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (value instanceof PotController pot && !pot.cookVerdict(heat, user).allowed()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        if (value instanceof StockpotController stock && stock.stage() != StockpotStage.PUT_INGREDIENT) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        Key liquid = value instanceof StockpotController stock ? stock.soupBaseId() : null;
        if (FoodRecipeRegistry.instance().findExactRecipe(kind(value), CookeryVinegar.normalize(wanted), liquid).isEmpty()) {
            return InteractionResult.SUCCESS_AND_CANCEL;
        }
        try {
            List<ItemStack> before = PreparedPlayerOutput.snapshot(actor.getInventory());
            FillPlan plan = plan(before, wanted, actor.getGameMode() == GameMode.CREATIVE);
            if (plan != null && transfer(actor, user, value, heat, before, plan.inventory, plan.additions, plan.containers, activation, generation)) {
                feedback(actor, user, value, hand);
            } else {
                user.sendActionBar(Localization.component(value instanceof PotController
                        ? MessageKeys.POT_NOT_ENOUGH_INGREDIENTS
                        : MessageKeys.STOCKPOT_NOT_ENOUGH_INGREDIENTS));
            }
        } catch (IllegalArgumentException invalid) {
            actor.sendActionBar(Component.text("食谱原料数据无效，未消耗原料"));
        }
        return InteractionResult.SUCCESS_AND_CANCEL;
    }

    private void feedback(Player actor, net.momirealms.craftengine.core.entity.player.Player user, BlockEntityController value, InteractionHand hand) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || actor.isDead()) {
            return;
        }
        try {
            user.swingHand(hand);
            if (value instanceof PotController) {
                BlockPos pos = value.blockEntity().pos;
                actor.getWorld().playSound(new Location(actor.getWorld(), pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5),
                        "minecraft:block.lantern.place", SoundCategory.BLOCKS, 1.0f, 0.5f);
            }
        } catch (RuntimeException failure) {
            this.plugin.getLogger().log(Level.FINE, "Kitchen ingredient transfer completed; feedback failed", failure);
        }
    }

    private boolean transfer(Player actor, net.momirealms.craftengine.core.entity.player.Player user, BlockEntityController value,
                             boolean heat, List<ItemStack> before, List<ItemStack> next, List<Item> additions,
                             List<ItemStack> returns, long activation, long generation) {
        Frame frame = new Frame();
        if (BUSY.putIfAbsent(value, frame) != null) {
            return false;
        }
        try {
            CompoundTag snapshot = save(value);
            Location origin = actor.getLocation();
            BlockPos pos = value.blockEntity().pos;
            Location location = new Location(actor.getWorld(), pos.x(), pos.y(), pos.z());
            BooleanSupplier ready = () -> !frame.removed
                    && live(actor, value, activation, generation)
                    && origin.equals(actor.getLocation())
                    && snapshot.equals(save(value));
            if (!BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location) || !ready.getAsBoolean()) {
                return false;
            }
            return PreparedPlayerOutput.exchangeInventory(actor, before, next, returns, this.plugin,
                    () -> ready.getAsBoolean()
                            && BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location)
                            && ready.getAsBoolean(),
                    () -> {
                        if (!ready.getAsBoolean()) {
                            return false;
                        }
                        try {
                            for (Item addition : additions) {
                                frame.inserted.add(addition);
                                boolean added = allowed(value, CookeryExtensionRegistry.TransferKind.ADD,
                                        () -> value instanceof PotController pot
                                                ? pot.addIngredient(addition, heat, user)
                                                : ((StockpotController) value).addIngredient(addition));
                                if (!added || frame.removed) {
                                    throw new IllegalStateException("Kitchen rejected a prepared ingredient");
                                }
                            }
                            return true;
                        } catch (RuntimeException failure) {
                            if (!frame.removed && live(actor, value, activation, generation)) {
                                try {
                                    allowed(value, CookeryExtensionRegistry.TransferKind.LOAD, () -> {
                                        value.loadCustomData(snapshot);
                                        return true;
                                    });
                                    value.blockEntity().world.blockEntityChanged(value.blockEntity().pos);
                                } catch (RuntimeException rollback) {
                                    failure.addSuppressed(rollback);
                                }
                            }
                            this.plugin.getLogger().log(Level.WARNING, "Kitchen ingredient batch rolled back", failure);
                            return false;
                        }
                    });
        } finally {
            BUSY.remove(value, frame);
        }
    }

    private boolean canApplyTakeFeedback(Player actor, long activation) {
        return this.plugin.isEnabled()
                && this.plugin.activation() == activation
                && !CraftEngine.instance().isReloading()
                && Bukkit.isOwnedByCurrentRegion(actor)
                && actor.isValid()
                && !actor.isDead()
                && Bukkit.getPlayer(actor.getUniqueId()) == actor;
    }

    private void afterTake(Player actor, InteractionHand hand, boolean hot, boolean pot, long activation) {
        Runnable feedback = () -> {
            if (!canApplyTakeFeedback(actor, activation)) {
                return;
            }
            try {
                net.momirealms.craftengine.core.entity.player.Player user = BukkitAdaptor.adapt(actor);
                if (user == null) {
                    return;
                }
                user.swingHand(hand);
                if (hot) {
                    double health = actor.getHealth() + actor.getAbsorptionAmount();
                    user.damage(2, Key.of("minecraft:generic"), null);
                    if (actor.getHealth() + actor.getAbsorptionAmount() < health) {
                        KaleidoscopeAdvancements.recordEvent(user, pot ? "hurt_when_takeout_from_pot" : "hurt_when_takeout_from_stockpot");
                    }
                }
            } catch (RuntimeException failure) {
                this.plugin.getLogger().log(Level.FINE, "Vinegar takeout completed; feedback failed", failure);
            }
        };
        SafeScheduler.runEntity(this.plugin, actor, feedback);
    }

    private void recover(Player actor, net.momirealms.craftengine.core.entity.player.Player user, BlockEntityController value,
                         InteractionHand hand, Item last, long activation, long generation) {
        if (!canTake(value) || last.count() != 1) {
            return;
        }
        Frame frame = new Frame();
        if (BUSY.putIfAbsent(value, frame) != null) {
            return;
        }
        try {
            ItemStack output = CookeryVinegar.bottle(last);
            CompoundTag before = save(value);
            Location origin = actor.getLocation();
            BlockPos pos = value.blockEntity().pos;
            Location location = new Location(actor.getWorld(), pos.x(), pos.y(), pos.z());
            boolean hot = value instanceof PotController pot ? pot.hasOil() : ((StockpotController) value).stage() == StockpotStage.COOKING;
            BooleanSupplier ready = () -> !frame.removed
                    && live(actor, value, activation, generation)
                    && origin.equals(actor.getLocation())
                    && before.equals(save(value));
            EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
            boolean done = PreparedPlayerOutput.exchange(actor, slot, output, this.plugin,
                    () -> ready.getAsBoolean()
                            && BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.INTERACT, location)
                            && ready.getAsBoolean(),
                    () -> {
                        if (!ready.getAsBoolean()) {
                            return false;
                        }
                        try {
                            Item taken = allowed(value, CookeryExtensionRegistry.TransferKind.EXTRACT,
                                    () -> value instanceof PotController pot
                                            ? pot.extractItem(null)
                                            : ((StockpotController) value).extractIngredient(null));
                            if (taken == null || taken != last || frame.removed) {
                                throw new IllegalStateException("Kitchen source changed while taking vinegar");
                            }
                            return true;
                        } catch (RuntimeException failure) {
                            if (!frame.removed && live(actor, value, activation, generation)) {
                                try {
                                    allowed(value, CookeryExtensionRegistry.TransferKind.LOAD, () -> {
                                        value.loadCustomData(before);
                                        return true;
                                    });
                                    value.blockEntity().world.blockEntityChanged(value.blockEntity().pos);
                                } catch (RuntimeException rollback) {
                                    failure.addSuppressed(rollback);
                                }
                            }
                            this.plugin.getLogger().log(Level.WARNING, "Kitchen vinegar takeout rolled back", failure);
                            return false;
                        }
                    });
            if (done) {
                afterTake(actor, hand, hot, value instanceof PotController, activation);
            }
        } catch (IllegalArgumentException invalid) {
            actor.sendActionBar(Component.text("锅内醋的数据无效，未消耗空瓶"));
        } finally {
            BUSY.remove(value, frame);
        }
    }
}
