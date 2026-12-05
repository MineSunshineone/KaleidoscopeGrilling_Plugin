package ict.minesunshineone.grilling.api;

import ict.minesunshineone.grilling.block.entity.VatController;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import java.util.*;

/** Registered handlers must probe without mutation and insert the complete batch atomically. */
public final class OilPressContainerApi {
    public static final String CANOLA = "kaleidoscope_grilling:canola_oil";
    public enum Probe { NOT_CONTAINER, READY, FULL, INCOMPATIBLE }
    public enum Status { SUCCESS, NO_CONTAINER, FULL, INCOMPATIBLE, REGION_UNAVAILABLE }
    public record TransferResult(Status status,BlockPos containerPos,NamespacedKey handlerId){public boolean success(){return status==Status.SUCCESS;}}
    public interface Handler { Probe probe(Location location, int buckets); boolean insert(Location location, int buckets); }
    private static final NamespacedKey VAT = new NamespacedKey("kaleidoscope_grilling", "big_vat");
    private static final Map<NamespacedKey, Handler> HANDLERS = new LinkedHashMap<>();
    static {
        HANDLERS.put(VAT, new Handler() {
            @Override public Probe probe(Location location, int buckets) {
                VatController vat = OilPressApi.controller(location, VatController.class);
                if (vat == null || !vat.owned()) return Probe.NOT_CONTAINER;
                if (vat.amount() > 0 && !vat.fluid().equals(CANOLA)) return Probe.INCOMPATIBLE;
                return vat.fill(CANOLA, buckets * 1000, true) == buckets * 1000 ? Probe.READY : Probe.FULL;
            }
            @Override public boolean insert(Location location, int buckets) {
                VatController vat = OilPressApi.controller(location, VatController.class); return vat != null && vat.insertExact(CANOLA, buckets * 1000);
            }
        });
    }
    private OilPressContainerApi() { }
    public static synchronized void register(NamespacedKey key, Handler handler) {
        Objects.requireNonNull(key); Objects.requireNonNull(handler);
        if (HANDLERS.putIfAbsent(key, handler) != null) throw new IllegalArgumentException("Duplicate oil container handler: " + key);
    }
    public static synchronized void unregister(NamespacedKey key) { if (!key.equals(VAT)) HANDLERS.remove(key); }
    private static synchronized Map<NamespacedKey, Handler> snapshot() { return new LinkedHashMap<>(HANDLERS); }
    public static Status insertNearby(Location press, int buckets) { return scan(press, buckets, true).status; }
    public static Status probeNearby(Location press, int buckets) { return scan(press, buckets, false).status; }
    public static TransferResult inspectNearby(Location press,int buckets){return scan(press,buckets,false);}
    private static TransferResult scan(Location press, int buckets, boolean insert) {
        if (press.getWorld() == null || buckets <= 0 || buckets > 8 || !Bukkit.isOwnedByCurrentRegion(press)) return new TransferResult(Status.REGION_UNAVAILABLE,null,null);
        var world=press.getWorld();int px=press.getBlockX(),py=press.getBlockY(),pz=press.getBlockZ();
        int minX=(px-4)>>4,maxX=(px+4)>>4,minZ=(pz-4)>>4,maxZ=(pz+4)>>4,widthZ=maxZ-minZ+1,loaded=0;
        // Active Folia regions retain a neighbor buffer; preflight each of the at most four chunks once.
        for(int cx=minX;cx<=maxX;cx++)for(int cz=minZ;cz<=maxZ;cz++){
            if(!world.isChunkLoaded(cx,cz))continue;
            if(!Bukkit.isOwnedByCurrentRegion(world,cx,cz))return new TransferResult(Status.REGION_UNAVAILABLE,null,null);
            loaded|=1<<((cx-minX)*widthZ+cz-minZ);
        }
        int minY=Math.max(-2,world.getMinHeight()-py),maxY=Math.min(2,world.getMaxHeight()-1-py);
        var handlers = snapshot();TransferResult vatFailure=new TransferResult(Status.NO_CONTAINER,null,null);
        for (boolean vats : List.of(true, false)) {
            TransferResult failure=new TransferResult(Status.NO_CONTAINER,null,null);
            for(int z=-4;z<=4;z++)for(int y=minY;y<=maxY;y++)for(int x=-4;x<=4;x++) {
                int chunkIndex=(((px+x)>>4)-minX)*widthZ+((pz+z)>>4)-minZ;
                if((loaded&(1<<chunkIndex))==0)continue;
                for(var entry:handlers.entrySet()) {
                    if (entry.getKey().equals(VAT) != vats) continue;
                    Probe probe = entry.getValue().probe(new Location(world,px+x,py+y,pz+z), buckets);
                    if (probe == Probe.NOT_CONTAINER) continue;
                    if (probe == Probe.READY && (!insert || entry.getValue().insert(new Location(world,px+x,py+y,pz+z), buckets))) return new TransferResult(Status.SUCCESS,new BlockPos(px+x,py+y,pz+z),entry.getKey());
                    Status status = probe == Probe.INCOMPATIBLE ? Status.INCOMPATIBLE : Status.FULL;
                    if (failure.status == Status.NO_CONTAINER || status == Status.FULL) failure = new TransferResult(status,new BlockPos(px+x,py+y,pz+z),entry.getKey());
                }
            }
            if (vats) vatFailure = failure; else return vatFailure.status == Status.NO_CONTAINER ? failure : vatFailure;
        }
        return vatFailure;
    }
}
