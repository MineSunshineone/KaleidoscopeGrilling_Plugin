package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.item.GrillingItemComponents;
import ict.minesunshineone.grilling.item.GrillingListener;
import ict.minesunshineone.grilling.item.SeasoningData;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.grilling.recipe.*;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.block.entity.tick.BlockEntityTicker;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.world.CEWorld;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.World;
import org.bukkit.Bukkit;
import net.kyori.adventure.text.Component;
import net.kaleidoscope.cookery.util.HeatSourceUtils;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.inventory.ItemStack;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.BooleanSupplier;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;

/** CE saves this alongside the untouched kitchen controller, including while the addon is disabled. */
public final class CookeryCompanionController extends BlockEntityController {
    private static final String DATA = "kaleidoscope_grilling:cookery";
    private final KaleidoscopeGrillingPlugin plugin;
    private final BlockEntityController delegate;
    private final BlockEntityController kitchen;
    private final Field resultField;
    private final CookerySeasoningState state = new CookerySeasoningState();
    private Item lastResult;
    private boolean hadDish;
    public record HudData(int stage,boolean heat,boolean hasOil,String oil,List<Component> ingredients,boolean seasoned,boolean integration){ }
    public HudData hudData(){
        if(!plugin.isEnabled()||blockEntity.world==null||!blockEntity.isValid()||!(kitchen instanceof PotController pot))return null;
        World world=(World)blockEntity.world.world().platformWorld();var pos=blockEntity.pos;if(!Bukkit.isOwnedByCurrentRegion(world,pos.x()>>4,pos.z()>>4))return null;
        boolean heat=pos.y()>world.getMinHeight()&&HeatSourceUtils.isHeatSource(blockEntity.world.world().minecraftWorld(),LocationUtils.toBlockPos(new BlockPos(pos.x(),pos.y()-1,pos.z())));
        var names=pot.ingredients().stream().filter(item->!item.isEmpty()).map(item->GrillingItemComponents.effectiveName((ItemStack)item.platformItem())).toList();
        return new HudData(pot.stage().ordinal(),heat,pot.hasOil(),state.oil(),names,!state.seasoning().isEmpty(),enabled());
    }
    public CookeryCompanionController(BlockEntity entity, BlockEntityController delegate, BlockEntityController kitchen, Field resultField, KaleidoscopeGrillingPlugin plugin) {
        super(entity); this.delegate = delegate; this.kitchen = kitchen; this.resultField = resultField; this.plugin = plugin;
    }
    @Override public <C> C get(Class<C> type, int order) {
        C original = delegate.get(type, order); if (original != null) return original;
        int count = 0; while (delegate.get(type, count) != null) count++;
        return order == count && type.isInstance(this) ? type.cast(this) : null;
    }
    @Override public <C> C getAt(Class<C> type, int index) {
        C original = delegate.getAt(type, index); if (original != null) return original;
        int count = 0; while (delegate.getAt(BlockEntityController.class, count) != null) count++;
        return index == count && type.isInstance(this) ? type.cast(this) : null;
    }
    @Override public <C> void let(Class<C> type, int order, Consumer<C> action) { C value = get(type, order); if (value != null) action.accept(value); }
    @Override public <C, V> V let(Class<C> type, int order, Function<C, V> action) { C value = get(type, order); return value == null ? null : action.apply(value); }
    @Override public <C> void let(Class<C> type, Consumer<C> action) { delegate.let(type, action); if (type.isInstance(this)) action.accept(type.cast(this)); }
    @Override public boolean hasElement() { return delegate.hasElement(); }
    @Override public void gatherElements(Consumer<BlockEntityElement> action) { delegate.gatherElements(action); }
    @Override public void preBlockStateChange(ImmutableBlockState state) { delegate.preBlockStateChange(state); }
    @Override public void loadCustomDataFromItem(Item item) { delegate.loadCustomDataFromItem(item); }
    @Override public void onUnload() { delegate.onUnload(); }
    @Override public void onRemove() { CookeryIngredientTransfers.removing(kitchen);delegate.onRemove(); }
    private boolean enabled() { return plugin.isEnabled() && plugin.getConfig().getBoolean("hot-food.cookery-integration", true); }
    private Item result() {
        if (this.kitchen instanceof PotController pot) {
            return pot.result();
        }
        if (this.kitchen instanceof StockpotController stockpot) {
            return stockpot.result();
        }
        try {
            return (Item) this.resultField.get(this.kitchen);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot access kitchen dish for heat/seasoning", error);
        }
    }
    private void dirty() { if (blockEntity.world != null) blockEntity.world.blockEntityChanged(blockEntity.pos); }
    public void oil(String type) { state.oil(type); dirty(); }
    public BooleanSupplier prepareSeason(List<String> values) {
        var ingredients=List.copyOf(values);var before=new CompoundTag();saveCustomData(before);
        return ()->{
            var current=new CompoundTag();saveCustomData(current);
            if(!before.equals(current))return false;
            var previous=state.seasoning();state.seasoning(ingredients);
            try{dirty();}catch(RuntimeException failure){state.seasoning(previous);throw failure;}
            return true;
        };
    }
    public void resetPot() { state.resetPot(); lastResult = result(); hadDish = !lastResult.isEmpty(); dirty(); }
    public ItemStack serve(ItemStack source) { return decorate(source, true); }
    private ItemStack decorate(ItemStack source, boolean heat) {
        ItemStack dish = source.clone();
        if (!enabled() || dish.isEmpty()) return dish;
        if (heat) {
            int ticks = kitchen instanceof StockpotController ? 1200 : plugin.oils().heatTicks(
                    state.oil().isEmpty() || state.oil().equals("default") ? OilPotState.Type.FAT : OilPotState.Type.of(state.oil()));
            GrillingListener.setHeat(dish, ((World) blockEntity.world.world().platformWorld()).getGameTime() + ticks);
        }
        if (!state.seasoning().isEmpty()) SeasoningData.ingredients(dish, state.seasoning());
        return dish;
    }
    public void initializeView() { lastResult = result(); hadDish = !lastResult.isEmpty(); }
    @Override public void onLoad() { delegate.onLoad(); initializeView(); }
    public void tick() {
        Item result = result();
        if (result == lastResult && !hadDish) {
            return;
        }
        boolean empty = result.isEmpty();
        if (kitchen instanceof PotController && hadDish && empty) { state.resetPot(); dirty(); }
        hadDish = !empty;
        if (result == lastResult) return;
        Item previous = lastResult;
        lastResult = result;
        if (!enabled() || empty) return;
        if (kitchen instanceof PotController pot && pot.stage() == net.kaleidoscope.cookery.block.entity.PotStage.BURNT && previous != null && !previous.isEmpty()) return;
        boolean heat = kitchen instanceof PotController ? !state.oil().isEmpty() : !state.seasoning().isEmpty();
        if (!heat && state.seasoning().isEmpty()) return;
        ItemStack updated = decorate((ItemStack) result.platformItem(), heat);
        Item prepared = ItemStackUtils.wrap(updated);
        // Replace only the result's component snapshot; keep its count and the kitchen carrier/transaction intact.
        try { resultField.set(kitchen, prepared); lastResult = prepared; }
        catch (IllegalAccessException error) { throw new IllegalStateException("Cannot update kitchen dish metadata", error); }
        dirty();
    }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createBlockEntityTicker(CEWorld world, ImmutableBlockState block) {
        BlockEntityTicker<BlockEntityController> original = delegate.createBlockEntityTicker(world, block);
        return createTickerHelper((BlockEntityTicker<CookeryCompanionController>) (level, pos, state, controller) -> {
            if (original != null) original.tick(level, pos, state, delegate); controller.tick();
        });
    }
    @Override public <C extends BlockEntityController> BlockEntityTicker<C> createAsyncBlockEntityTicker(CEWorld world, ImmutableBlockState block) {
        BlockEntityTicker<BlockEntityController> original = delegate.createAsyncBlockEntityTicker(world, block);
        return original == null ? null : createTickerHelper((BlockEntityTicker<CookeryCompanionController>) (level, pos, state, controller) -> original.tick(level, pos, state, delegate));
    }
    @Override public void saveCustomData(CompoundTag tag) {
        delegate.saveCustomData(tag);
        CompoundTag data = new CompoundTag(); data.putInt("version", 1); data.putString("oil", state.oil());
        data.putString("seasoning", String.join("\n", state.seasoning())); tag.put(DATA, data);
    }
    @Override public void loadCustomData(CompoundTag tag) {
        delegate.loadCustomData(tag);
        CompoundTag data = tag.getCompound(DATA); if (data == null) return;
        if (data.getInt("version", 1) != 1) throw new IllegalArgumentException("Unsupported cookery companion data version");
        state.oil(data.getString("oil", "")); String values = data.getString("seasoning", "");
        state.seasoning(values.isEmpty() ? List.of() : List.of(values.split("\n", -1)));
    }
}
