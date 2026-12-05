package ict.minesunshineone.grilling.block.entity.render;

import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import ict.minesunshineone.kaleidoscope.block.entity.render.DisplayTickSampling;
import io.papermc.paper.event.packet.ClientTickEndEvent;
import net.momirealms.craftengine.core.world.*;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.event.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.random.RandomGenerator;

/** Oil owners publish positions; only the viewer's region samples and sends display particles. */
public final class NativeOilParticles implements Listener,AutoCloseable {
    private final KaleidoscopeGrillingPlugin plugin;
    private final ConcurrentMap<UUID,ConcurrentMap<Long,ConcurrentMap<BlockPos,Object>>> active=new ConcurrentHashMap<>();
    private volatile boolean closed;
    public NativeOilParticles(KaleidoscopeGrillingPlugin plugin){this.plugin=plugin;}
    public void update(UUID world,BlockPos pos,Object owner,boolean visible){
        if(closed)return;
        active.compute(world,(id,sections)->{
            if(sections==null){if(!visible)return null;sections=new ConcurrentHashMap<>();}
            sections.compute(SectionPos.of(pos).asLong(),(key,positions)->{
                if(positions==null){if(!visible)return null;positions=new ConcurrentHashMap<>();}
                if(visible&&!closed)positions.put(pos,owner);else positions.remove(pos,owner);
                return positions.isEmpty()?null:positions;
            });
            return sections.isEmpty()?null:sections;
        });
        if(closed)active.clear();
    }
    record Burst(double x,double y,double z,boolean flame){ }
    private static Burst burst(BlockPos pos,RandomGenerator random){return new Burst(pos.x()+.15+random.nextDouble()*.7,pos.y()+.75+random.nextDouble()*.2,pos.z()+.15+random.nextDouble()*.7,random.nextBoolean());}
    void visit(UUID world,int x,int y,int z,LongPredicate sent,RandomGenerator random,Consumer<Burst> emit){
        if(closed)return;var sections=active.get(world);if(sections==null)return;
        var nearby=new ArrayList<ConcurrentMap<BlockPos,Object>>();int count=0;
        for(int cx=(x-31)>>4;cx<=(x+31)>>4;cx++)for(int cz=(z-31)>>4;cz<=(z+31)>>4;cz++){
            if(!sent.test(ChunkPos.asLong(cx,cz)))continue;
            for(int cy=(y-31)>>4;cy<=(y+31)>>4;cy++){var positions=sections.get(new SectionPos(cx,cy,cz).asLong());if(positions!=null){nearby.add(positions);count+=positions.size();}}
        }
        if(count<=1334){
            for(var positions:nearby)for(var pos:positions.keySet()){
                int visits=DisplayTickSampling.sample(pos.x()-x,pos.y()-y,pos.z()-z,.2,random);
                for(int i=0;i<visits&&!closed;i++)emit.accept(burst(pos,random));
                if(closed)return;
            }
        }else{
            // Dense pools use vanilla's bounded 667 trials per radius rather than scanning every oil cell.
            for(int range:new int[]{16,32})for(int i=0;i<667&&!closed;i++){
                if(random.nextInt(5)!=0)continue;
                var pos=new BlockPos(x+random.nextInt(range)-random.nextInt(range),y+random.nextInt(range)-random.nextInt(range),z+random.nextInt(range)-random.nextInt(range));
                if(!sent.test(ChunkPos.asLong(pos.x()>>4,pos.z()>>4)))continue;
                var positions=sections.get(SectionPos.of(pos).asLong());if(positions!=null&&positions.containsKey(pos))emit.accept(burst(pos,random));
            }
        }
    }
    @EventHandler(priority=EventPriority.MONITOR) public void tick(ClientTickEndEvent event){
        var player=event.getPlayer();if(closed||!plugin.isEnabled()||!plugin.worldOilsReady()||!Bukkit.isOwnedByCurrentRegion(player)||active.isEmpty())return;
        var point=player.getLocation();visit(player.getWorld().getUID(),point.getBlockX(),point.getBlockY(),point.getBlockZ(),player::isChunkSent,ThreadLocalRandom.current(),burst->{
            player.spawnParticle(Particle.LAVA,burst.x,burst.y,burst.z,0,0,.05,0,1);
            if(burst.flame)player.spawnParticle(Particle.FLAME,burst.x,burst.y,burst.z,0,0,.035,0,1);
        });
    }
    @Override public void close(){closed=true;active.clear();}
}
