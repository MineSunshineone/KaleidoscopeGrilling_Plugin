package ict.minesunshineone.grilling.compat;

import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.item.OilPotData;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.util.NativeBlockUpdates;
import net.momirealms.craftengine.bukkit.api.*;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.UpdateFlags;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

/** Prepare a quiet conversion of a verified empty kitchen pot, then publish after inventory commit. */
public final class KitchenOilPotBridge {
    private KitchenOilPotBridge(){ }
    private static boolean known(Location location){return location.getWorld().isChunkLoaded(location.getBlockX()>>4,location.getBlockZ()>>4)&&Bukkit.isOwnedByCurrentRegion(location);}
    public static Fill prepare(Location location,ImmutableBlockState previous,ItemStack filled,KaleidoscopeGrillingPlugin plugin)throws ReflectiveOperationException{
        if(!known(location)||!previous.owner().value().id().asString().equals(OilPotData.FILLED))return null;
        var kitchen=Bukkit.getPluginManager().getPlugin("KaleidoscopeCookeryPlugin");var engine=Bukkit.getPluginManager().getPlugin("CraftEngine");
        if(kitchen==null||!kitchen.isEnabled()||engine==null||!engine.isEnabled()||!plugin.isEnabled()||CraftEngine.instance().isReloading())return null;
        var level=BukkitAdaptor.adapt(location.getWorld()).storageWorld();var pos=new BlockPos(location.getBlockX(),location.getBlockY(),location.getBlockZ());var old=level.getBlockEntityAtIfLoaded(pos,false);
        if(old==null||!old.isValid()||old.blockState!=previous||level.getBlockStateAtIfLoaded(pos)!=previous)return null;
        CompoundTag snapshot=new CompoundTag();old.controller.saveCustomData(snapshot);var data=snapshot.getCompound(OilPotData.FILLED);
        if(data==null||!data.containsKey("oil_count")||data.getInt("oil_count",-1)!=0)return null;
        var definition=CraftEngineBlocks.byId(Key.of(OilPotData.FALLBACK));if(definition==null)return null;
        var contents=OilPotData.read(filled);if(contents.points()==0)return null;
        var target=definition.defaultState();target=target.with(target.<net.momirealms.craftengine.core.util.Direction>getProperty("facing"),previous.get(previous.<net.momirealms.craftengine.core.util.Direction>getProperty("facing")))
                .with(target.<Integer>getProperty("oil"),contents.visual());
        var guard=Class.forName("net.kaleidoscope.cookery.util.PlacementGuard",false,kitchen.getClass().getClassLoader()).getMethod("beginPlace",Location.class);
        return new Fill(location.clone(),previous,target,old,snapshot,filled.asOne(),plugin,kitchen,engine,guard);
    }
    public static final class Fill {
        private final Location location;
        private final ImmutableBlockState previous,target;
        private final BlockEntity old;
        private final CompoundTag snapshot;
        private final ItemStack filled;
        private final KaleidoscopeGrillingPlugin plugin;
        private final Plugin kitchen,engine;
        private final Method guard;
        private final long activation,generation;
        private final Object token=new Object();
        private boolean used,committed,published;
        private BlockEntity receiver;
        private Fill(Location location,ImmutableBlockState previous,ImmutableBlockState target,BlockEntity old,CompoundTag snapshot,ItemStack filled,KaleidoscopeGrillingPlugin plugin,Plugin kitchen,Plugin engine,Method guard){
            this.location=location;this.previous=previous;this.target=target;this.old=old;this.snapshot=snapshot;this.filled=filled;this.plugin=plugin;this.kitchen=kitchen;this.engine=engine;this.guard=guard;activation=plugin.activation();generation=plugin.contentGeneration();
        }
        private boolean environment(){return known(location)&&plugin.isEnabled()&&plugin.activation()==activation&&plugin.contentGeneration()==generation&&!CraftEngine.instance().isReloading()
                &&kitchen.isEnabled()&&engine.isEnabled()&&Bukkit.getPluginManager().getPlugin(kitchen.getName())==kitchen&&Bukkit.getPluginManager().getPlugin(engine.getName())==engine;}
        private boolean unchanged(){
            if(!known(location)||!old.isValid()||old.world.getBlockEntityAtIfLoaded(old.pos,false)!=old||old.blockState!=previous||old.world.getBlockStateAtIfLoaded(old.pos)!=previous)return false;
            var current=new CompoundTag();old.controller.saveCustomData(current);return snapshot.equals(current);
        }
        public boolean matches(){return !used&&environment()&&unchanged();}
        private OilPotController tentative(){
            if(!known(location))return null;var live=old.world.getBlockEntityAtIfLoaded(old.pos,false);
            if(live==null||!live.isValid()||live.blockState!=target||old.world.getBlockStateAtIfLoaded(old.pos)!=target)return null;
            var controller=live.controller.get(OilPotController.class,0);return controller!=null&&controller.preparing(token)?controller:null;
        }
        public boolean commit(BooleanSupplier confirm,Runnable recover){
            if(used)return false;used=true;boolean attempted=false;
            try{
                if(!environment()||!unchanged()||!confirm.getAsBoolean()||!environment()||!unchanged())return false;
                guard.invoke(null,location);if(!environment()||!unchanged())return false;attempted=true;
                if(!OilPotController.placePrepared(location,target,token))return false;
                var controller=tentative();if(controller==null||!controller.seedPrepared(token,filled))return false;
                if(!environment()||!controller.prepared(token,target,filled)||!confirm.getAsBoolean()||!environment()||!controller.prepared(token,target,filled))return false;
                receiver=old.world.getBlockEntityAtIfLoaded(old.pos,false);if(!controller.acceptPrepared(token))return false;
                committed=true;return true;
            }catch(ReflectiveOperationException failure){throw new IllegalStateException("Cannot guard kitchen oil pot conversion",failure);}
            finally{if(attempted&&!committed)restore(recover);}
        }
        private void restore(Runnable recover){
            boolean restored=false;
            try{
                if(unchanged())restored=true;
                else if(tentative()!=null&&kitchen.isEnabled()&&engine.isEnabled()){
                    guard.invoke(null,location);
                    if(CraftEngineBlocks.place(location,previous,UpdateFlags.UPDATE_SKIP_ALL_SIDEEFFECTS,false)){
                        var returned=old.world.getBlockEntityAtIfLoaded(old.pos,false);
                        if(returned!=null&&returned.isValid()&&returned.blockState==previous&&old.world.getBlockStateAtIfLoaded(old.pos)==previous){returned.controller.loadCustomData(snapshot);returned.world.blockEntityChanged(returned.pos);restored=true;}
                    }
                }
            }catch(ReflectiveOperationException|RuntimeException failure){plugin.getLogger().log(Level.WARNING,"Cannot restore original kitchen oil pot",failure);}
            if(!restored){var own=tentative();if(own!=null)own.discardPrepared(token);recover.run();}
        }
        public boolean publish(){
            if(published||!committed||!known(location)||receiver==null||!receiver.isValid()||old.world.getBlockEntityAtIfLoaded(old.pos,false)!=receiver||old.world.getBlockStateAtIfLoaded(old.pos)!=target)return false;
            published=true;
            return NativeBlockUpdates.publish(location,previous.customBlockState().minecraftState(),target.customBlockState().minecraftState());
        }
    }
}
