package ict.minesunshineone.grilling.block.entity;

import ict.minesunshineone.kaleidoscope.block.entity.WorkstationController;
import ict.minesunshineone.kaleidoscope.block.entity.render.ItemDisplaySlots;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.grilling.item.SeasoningData;
import ict.minesunshineone.grilling.recipe.SeasoningRules;
import ict.minesunshineone.kaleidoscope.util.Items;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.render.element.BlockEntityElement;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;

public final class SeasoningBottleController extends WorkstationController {
    private static final float[][][] OFFSETS = {{{0, 0}}, {{4, 3}, {-3, -1}}, {{4, 4}, {-3, 3}, {3, -3.75f}}, {{4, 5}, {-3, 4}, {3.5f, -3.25f}, {-4.25f, -3.25f}}};
    private final ItemDisplaySlots display;
    private boolean dirty = true, countDirty = true, suppressDrops;
    private long paletteRevision = -1;
    public SeasoningBottleController(BlockEntity entity, KaleidoscopeGrillingPlugin plugin) { super(entity, plugin, "seasoning_bottle"); display = new ItemDisplaySlots(plugin, entity.pos, 4); }
    private KaleidoscopeGrillingPlugin grilling() { return (KaleidoscopeGrillingPlugin) plugin; }
    private Location location() { return new Location((World) blockEntity.world.world().platformWorld(), blockEntity.pos.x(), blockEntity.pos.y(), blockEntity.pos.z()); }
    @Override public void loadCustomDataFromItem(Item item) {
        ItemStack stack = (ItemStack) item.platformItem();
        if (!SeasoningData.bottle(stack)) throw new IllegalArgumentException("Not a seasoning bottle");
        SeasoningData.ingredients(stack); inputs.clear(); inputs.add(stack.asOne()); changed(); syncCount();
    }
    private boolean owned(){return sourceOwned()&&blockEntity.world.getBlockStateAtIfLoaded(blockEntity.pos)==blockEntity.blockState;}
    @Override public void interact(Player player){interact(player,EquipmentSlot.HAND);}
    private void syncCount() {
        if(!countDirty||!owned()||delivering())return;
        var state = blockEntity.blockState;
        int count=Math.max(1,inputs.size());var next=state.with(state.<Integer>getProperty("count"),count);
        if(next!=state){blockEntity.world.world().setBlockState(blockEntity.pos.x(),blockEntity.pos.y(),blockEntity.pos.z(),next,UpdateFlags.UPDATE_ALL);
            if(!blockEntity.isValid()||blockEntity.world.getBlockStateAtIfLoaded(blockEntity.pos)!=next)return;blockEntity.setBlockState(next);}
        countDirty=inputs.size()!=count&&!(inputs.isEmpty()&&count==1);
    }
    public boolean interact(Player player, EquipmentSlot hand) {
        if(delivering()||!owned()||!Bukkit.isOwnedByCurrentRegion(player)||player.getWorld()!=location().getWorld()||hand!=EquipmentSlot.HAND&&hand!=EquipmentSlot.OFF_HAND)return false;
        Location origin=location();ItemStack held=player.getInventory().getItem(hand).clone();var before=copyItems(inputs);var originalWorld=blockEntity.world;var originalState=blockEntity.blockState;long activation=plugin.activation(),generation=plugin.contentGeneration();
        java.util.function.BooleanSupplier same=()->owned()&&originalWorld==blockEntity.world&&originalState==blockEntity.blockState&&plugin.activation()==activation&&plugin.contentGeneration()==generation&&before.equals(inputs);
        if (held.isEmpty()) {
            if (inputs.isEmpty()) return true;
            ItemStack result = inputs.getLast().asOne();
            var values = SeasoningData.ingredients(result);
            if (Items.id(result).equals("kaleidoscope_grilling:empty_seasoning_bottle") && grilling().seasonings().hasBase(values)) {
                result = SeasoningData.pending(result,grilling());
                if (result == null) return false;
                SeasoningData.ingredients(result, values);
            }
            SeasoningData.refresh(result, grilling());
            boolean last=inputs.size()==1;
            if(!replaceHand(player,hand,held,result,same,()->{if(last)return removeForPickup();inputs.removeLast();return true;}))return true;
            syncCount();
            if(Bukkit.isOwnedByCurrentRegion(player)&&player.getWorld()==origin.getWorld()){
                origin.getWorld().playSound(origin,"kaleidoscope_grilling:seasoning_bottle_place",1,1);
                if(!values.isEmpty()&&!grilling().seasonings().hasBase(values))
                    player.sendMessage(Component.translatable("message.kaleidoscope_grilling.missing_base_seasoning"));
            }
            return true;
        }
        if (SeasoningData.bottle(held)) {
            if (inputs.size() >= 4) return true;
            SeasoningData.ingredients(held);ItemStack added=held.asOne(),remaining=player.getGameMode()==GameMode.CREATIVE?held:held.asQuantity(held.getAmount()-1);
            if(!replaceHand(player,hand,held,remaining,same,()->{inputs.add(added);return true;}))return true;syncCount();
            if(Bukkit.isOwnedByCurrentRegion(player)&&player.getWorld()==origin.getWorld())origin.getWorld().playSound(origin,"kaleidoscope_grilling:seasoning_bottle_stack",1,1);return true;
        }
        if (inputs.isEmpty()) return true;
        ItemStack top = inputs.getLast();
        ItemStack result = SeasoningData.append(top, Items.id(held), grilling());
        if(result==null){
            String key=SeasoningData.ingredients(top).size()>=SeasoningRules.CAPACITY
                ?"message.kaleidoscope_grilling.bottle_full":"message.kaleidoscope_grilling.invalid_seasoning";
            player.sendActionBar(Component.translatable(key));
            return true;
        }
        ItemStack remaining=player.getGameMode()==GameMode.CREATIVE?held:held.asQuantity(held.getAmount()-1);
        if(!replaceHand(player,hand,held,remaining,same,()->{inputs.set(inputs.size()-1,result);return true;}))return true;
        if(!Bukkit.isOwnedByCurrentRegion(player)||player.getWorld()!=origin.getWorld())return true;
        grilling().advancements().seasoningAdded(player,SeasoningData.ingredients(result));
        if(!Bukkit.isOwnedByCurrentRegion(player)||player.getWorld()!=origin.getWorld())return true;Location center=origin.add(.5,.7,.5);
        player.getWorld().playSound(center, "kaleidoscope_grilling:action_success", .65f, 1);
        player.getWorld().spawnParticle(Particle.END_ROD, center, 5, .12, .12, .12, .01); return true;
    }
    private boolean removeForPickup(){
        var world=blockEntity.world;var original=blockEntity.blockState;boolean previous=suppressDrops,removed=false;suppressDrops=true;
        try{removed=LevelProxy.INSTANCE.removeBlock(world.world().minecraftWorld(),LocationUtils.toBlockPos(blockEntity.pos),false);return removed;}
        catch(RuntimeException failure){
            if(!blockEntity.isValid()&&Bukkit.isOwnedByCurrentRegion(location())&&location().getWorld().isChunkLoaded(blockEntity.pos.x()>>4,blockEntity.pos.z()>>4)&&world.getBlockStateAtIfLoaded(blockEntity.pos)!=original){removed=true;plugin.getLogger().log(java.util.logging.Level.WARNING,"Seasoning group removed but neighbour callback failed; prepared bottle retained",failure);return true;}
            throw failure;
        }finally{if(removed){inputs.clear();outputs.clear();pending=null;}else suppressDrops=previous;}
    }
    @Override public boolean insert(ItemStack item) { return false; }
    @Override public boolean begin() { return false; }
    @Override protected void processChanged() { dirty = true; countDirty = true; }
    @Override public void preBlockStateChange(net.momirealms.craftengine.core.block.ImmutableBlockState state) { dirty = true; countDirty = true; }
    @Override public boolean hasElement() { return true; }
    @Override public void gatherElements(java.util.function.Consumer<BlockEntityElement> consumer) { consumer.accept(display); }
    @Override public void onLoad() {
        if (inputs.size() > 4 || inputs.stream().anyMatch(item -> !SeasoningData.bottle(item))) throw new IllegalArgumentException("Invalid seasoning bottle group inventory");
        display.activate(); dirty = true; countDirty = true; syncCount();render();
    }
    @Override public void onUnload() { display.deactivate(); }
    @Override public void tick() { if(delivering()||!countDirty&&!dirty&&grilling().seasonings().revision()==paletteRevision)return;if(owned()){syncCount();render();} }
    private void render() {
        long revision = grilling().seasonings().revision();
        if ((!dirty && revision == paletteRevision) || blockEntity.world == null) return;
        List<ItemDisplaySlots.Draw> frame = new ArrayList<>();
        Direction facing = blockEntity.blockState.get(blockEntity.blockState.<Direction>getProperty("facing"), Direction.NORTH);
        float degrees = switch (facing) { case EAST -> -90; case SOUTH -> 180; case WEST -> 90; default -> 0; };
        Quaternionf rotation = new Quaternionf().rotateY((float) Math.toRadians(degrees));
        for (int index = 0; index < inputs.size(); index++) {
            ItemStack stack = inputs.get(index).asOne(); SeasoningData.refresh(stack, grilling());
            Vector3f offset = new Vector3f(OFFSETS[inputs.size() - 1][index][0] / 16, 0, OFFSETS[inputs.size() - 1][index][1] / 16).rotate(rotation);
            frame.add(new ItemDisplaySlots.Draw(new ItemDisplaySlots.Appearance(ItemStackUtils.wrap(stack), new Vector3f(1), rotation, (byte) 0, -1), offset));
        }
        display.publish(frame); dirty = false; paletteRevision = revision;
    }
    public void suppressDrops(boolean suppress) { suppressDrops = suppress; }
    @Override public void onRemove() {
        display.deactivate();
        if (suppressDrops || blockEntity.world != null && !Boolean.TRUE.equals(location().getWorld().getGameRuleValue(GameRules.BLOCK_DROPS))) inputs.clear();
        super.onRemove();
    }
}
