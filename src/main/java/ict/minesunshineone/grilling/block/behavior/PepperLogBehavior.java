package ict.minesunshineone.grilling.block.behavior;

import net.momirealms.craftengine.bukkit.block.behavior.BukkitBlockBehavior;
import net.momirealms.craftengine.core.block.*;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.context.BlockPlaceContext;

public final class PepperLogBehavior extends BukkitBlockBehavior {
    public PepperLogBehavior(BlockDefinition block) {super(block);}
    @Override public ImmutableBlockState updateStateForPlacement(BlockPlaceContext context,ImmutableBlockState state) {return state.with(state.<Direction.Axis>getProperty("axis"),context.getClickedFace().axis());}
}
