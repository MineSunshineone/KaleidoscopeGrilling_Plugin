package ict.minesunshineone.kaleidoscope.block.entity;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class PressController extends WorkstationController {
    private final int requiredPresses;
    private int cooldown;

    public PressController(BlockEntity entity, AddonPlugin plugin, String station, int requiredPresses) {
        super(entity, plugin, station);
        this.requiredPresses = requiredPresses;
    }

    protected int power(ItemStack held) { return held.isEmpty() ? 1 : 0; }

    @Override
    public boolean begin() {
        if (!super.begin()) return false;
        remaining = requiredPresses;
        changed();
        return true;
    }

    public boolean press(int power) {
        if (power <= 0 || cooldown > 0 || (pending == null && !begin())) return false;
        remaining = Math.max(0, remaining - power);
        cooldown = 10;
        if (remaining == 0) finish();
        changed();
        return true;
    }

    @Override
    public void interact(Player player) {
        if(delivering()||!sourceOwned()||!org.bukkit.Bukkit.isOwnedByCurrentRegion(player))return;
        ItemStack held = player.getInventory().getItemInMainHand();
        int power = power(held);
        if (outputs.isEmpty() && power > 0 && !player.isSneaking() && press(power)) {
            message(player, remaining == 0 ? "压榨完成，空手取出" : "压榨进度 " + (requiredPresses - remaining) + "/" + requiredPresses);
        } else if (pending != null) {
            message(player, "尚需 " + remaining + " 点压榨进度；两次按压间隔半秒");
        } else super.interact(player);
    }

    @Override
    public void tick() { if (cooldown > 0) cooldown--; }
}
