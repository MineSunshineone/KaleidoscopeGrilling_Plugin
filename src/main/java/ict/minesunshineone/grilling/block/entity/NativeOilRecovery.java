package ict.minesunshineone.grilling.block.entity;

import ict.minesunshineone.grilling.block.behavior.NativeOilBlockBehavior;
import net.momirealms.craftengine.core.block.entity.*;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import ict.minesunshineone.grilling.block.entity.render.NativeOilParticles;
import java.util.*;

/** One load callback and sparse neighbour-load subscriptions; native scheduled ticks own ongoing flow. */
public final class NativeOilRecovery extends BlockEntityController {
    private final NativeOilBlockBehavior behavior;
    private final NativeOilParticles particles;
    private UUID particleWorld;
    public NativeOilRecovery(BlockEntity entity,NativeOilBlockBehavior behavior,NativeOilParticles particles){super(entity);this.behavior=behavior;this.particles=particles;}
    @Override public void onLoad(){
        resume();if(blockEntity.world==null||!blockEntity.isValid())return;display(blockEntity.blockState);
        for(var target:neighbours(blockEntity.pos))subscribeChunkLoad(target,this::resume);
    }
    private void resume(){if(blockEntity.world!=null&&blockEntity.isValid())behavior.resume(blockEntity.world.world().minecraftWorld(),blockEntity.pos);}
    private void clear(){if(particles!=null&&particleWorld!=null){particles.update(particleWorld,blockEntity.pos,this,false);particleWorld=null;}}
    private void display(ImmutableBlockState state){
        if(particles==null)return;
        if(!state.owner().value().id().asString().equals("kaleidoscope_grilling:premium_chili_oil")||blockEntity.world==null||!blockEntity.isValid()){clear();return;}
        UUID world=((org.bukkit.World)blockEntity.world.world().platformWorld()).getUID();
        if(!world.equals(particleWorld)){clear();particleWorld=world;particles.update(world,blockEntity.pos,this,true);}
    }
    @Override public void preBlockStateChange(ImmutableBlockState state){display(state);}
    @Override public void onUnload(){clear();}
    @Override public void onRemove(){clear();}
    public static List<BlockPos> neighbours(BlockPos pos){
        // Native flow searches four cells for slopes after entering the adjacent cell.
        var result=new ArrayList<BlockPos>();int ownerX=pos.x()>>4,ownerZ=pos.z()>>4;
        for(int x=(pos.x()-5)>>4;x<=((pos.x()+5)>>4);x++)for(int z=(pos.z()-5)>>4;z<=((pos.z()+5)>>4);z++)if(x!=ownerX||z!=ownerZ)result.add(new BlockPos(x<<4,pos.y(),z<<4));
        return List.copyOf(result);
    }
}
