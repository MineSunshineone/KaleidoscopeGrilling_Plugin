package ict.minesunshineone.grilling.api;

import ict.minesunshineone.grilling.block.entity.OilPressController;
import ict.minesunshineone.grilling.recipe.OilPressProcess;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.world.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;

/** Call from the location's Folia region; unloaded blocks are never loaded by the API. */
public final class OilPressApi {
    public enum InspectionResult { NOT_WAITING, WAITING, COMPLETED }
    private OilPressApi() { }
    public static int requiredProgress() { return OilPressProcess.REQUIRED; }
    public static boolean addProgress(Location location, int amount) {
        OilPressController press = controller(location, OilPressController.class); return press != null && press.addProgress(amount);
    }
    public static InspectionResult inspectForContainer(Location location){
        OilPressController press=controller(location,OilPressController.class);return press==null?InspectionResult.NOT_WAITING:press.inspectForContainer();
    }
    public static <T extends BlockEntityController> T controller(Location location, Class<T> type) {
        if (location.getWorld() == null || !Bukkit.isOwnedByCurrentRegion(location)) return null;
        var storage = BukkitAdaptor.adapt(location.getWorld()).storageWorld();
        var entity = storage == null ? null : storage.getBlockEntityAtIfLoaded(new BlockPos(location.getBlockX(), location.getBlockY(), location.getBlockZ()));
        return entity == null || !entity.isValid() ? null : entity.controller.get(type, 0);
    }
}
