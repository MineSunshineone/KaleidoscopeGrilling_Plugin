package ict.minesunshineone.grilling.fluid.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Owns the native getFluidState cache only; CE retains the block/state registry and persistence. */
public final class NativeOilBlockStates implements AutoCloseable {
    private record Change(Object block, Object before, Object after, boolean liquid) { }

    private final Field cache;
    private final Field liquid;
    private final List<Change> changes = new ArrayList<>();

    public NativeOilBlockStates(NativeOilRegistry.Pair pair, Object bucket, Object[] blocks) throws ReflectiveOperationException {
        if (blocks == null || blocks.length != 16) {
            throw new IllegalArgumentException("Oil block cache requires levels 0..15");
        }
        Set<Object> unique = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object block : blocks) {
            if (block == null || !unique.add(block)) {
                throw new IllegalArgumentException("Oil block levels must be distinct and non-null");
            }
            if (!(block instanceof BlockState)) {
                throw new IllegalArgumentException("Oil cache target is not a native block state");
            }
        }
        this.cache = BlockBehaviour.BlockStateBase.class.getDeclaredField("fluidState");
        this.cache.setAccessible(true);
        Field liquidField;
        try {
            liquidField = BlockBehaviour.BlockStateBase.class.getDeclaredField("liquid");
            liquidField.setAccessible(true);
        } catch (NoSuchFieldException ignored) {
            liquidField = null;
        }
        this.liquid = liquidField;
        Method source = pair.source().getClass().getMethod("getSource", boolean.class);
        Method flowing = pair.flowing().getClass().getMethod("getFlowing", int.class, boolean.class);
        Object[] fluids = new Object[16];
        fluids[0] = source.invoke(pair.source(), false);
        for (int i = 1; i < 8; i++) {
            fluids[i] = flowing.invoke(pair.flowing(), 8 - i, false);
        }
        Arrays.fill(fluids, 8, 16, flowing.invoke(pair.flowing(), 8, true));
        List<Change> prepared = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            prepared.add(new Change(blocks[i], this.cache.get(blocks[i]), fluids[i],
                    this.liquid != null && this.liquid.getBoolean(blocks[i])));
        }
        NativeOilFluidTypes.bind(pair.source(), pair.flowing(), bucket, blocks);
        try {
            for (Change change : prepared) {
                this.cache.set(change.block, change.after);
                this.changes.add(change);
                if (this.liquid != null) {
                    this.liquid.setBoolean(change.block, true);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    @Override
    public void close() {
        RuntimeException error = null;
        for (Change change : this.changes.reversed()) {
            try {
                if (this.cache.get(change.block) == change.after) {
                    if (this.liquid != null) {
                        this.liquid.setBoolean(change.block, change.liquid);
                    }
                    this.cache.set(change.block, change.before);
                }
            } catch (IllegalAccessException failure) {
                if (error == null) {
                    error = new IllegalStateException("Cannot restore oil fluid state cache", failure);
                } else {
                    error.addSuppressed(failure);
                }
            }
        }
        if (error == null) {
            this.changes.clear();
        } else {
            throw error;
        }
    }
}
