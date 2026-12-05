package ict.minesunshineone.grilling.item;

import net.momirealms.craftengine.bukkit.item.behavior.BlockItemBehavior;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.context.UseOnContext;

public final class SeasoningItemBehavior extends BlockItemBehavior {
    private final boolean pending;
    public SeasoningItemBehavior(Key block, boolean pending) { super(block); this.pending = pending; }
    @Override public InteractionResult useOnBlock(UseOnContext context) { return pending && !context.isSecondaryUseActive() ? InteractionResult.PASS : super.useOnBlock(context); }
}
