package ict.minesunshineone.grilling.crop.compat;

import ict.minesunshineone.grilling.crop.NativeTreeCapture;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import net.kaleidoscope.lib.util.compat.CapturedBlockWrite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.TreeType;

/** Multi-version (Paper + Folia) native tree capture bridge. */
public final class NativeTreeCaptureCompat implements NativeTreeCapture.Compat {
    private static final MethodHandle WRITE;
    private static final ThreadLocal<TreeType> TREE_TYPE_RT;
    private static final Field TREE_TYPE_STATIC;

    static {
        try {
            WRITE = MethodHandles.publicLookup()
                    .unreflect(Level.class.getMethod("setBlock", BlockPos.class, BlockState.class, int.class))
                    .asType(MethodType.methodType(boolean.class, Object.class, Object.class, Object.class, int.class));
            ThreadLocal<TreeType> rt = null;
            Field staticField = null;
            try {
                @SuppressWarnings("unchecked")
                ThreadLocal<TreeType> found = (ThreadLocal<TreeType>) SaplingBlock.class.getField("treeTypeRT").get(null);
                rt = found;
            } catch (NoSuchFieldException notFolia) {
                staticField = SaplingBlock.class.getField("treeType");
            }
            TREE_TYPE_RT = rt;
            TREE_TYPE_STATIC = staticField;
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    public NativeTreeCaptureCompat() { }

    @Override
    public boolean active(Object level) {
        return CapturedBlockWrite.activeStates(level) != null;
    }

    @Override
    public boolean propose(Object level, List<NativeTreeCapture.Change> changes, BooleanSupplier valid) {
        try {
            Map<Object, Object> states = CapturedBlockWrite.activeStates(level);
            if (states == null) {
                return false;
            }
            boolean applied = apply(states, changes,
                    () -> valid.getAsBoolean() && CapturedBlockWrite.activeStates(level) == states,
                    (pos, state) -> {
                        try {
                            return (boolean) WRITE.invokeExact(level, pos, state, 3);
                        } catch (Throwable error) {
                            throw failure(error);
                        }
                    });
            if (applied) {
                setTreeType(TreeType.TREE);
            }
            return applied;
        } catch (Throwable error) {
            throw failure(error);
        }
    }

    private static void setTreeType(TreeType type) throws IllegalAccessException {
        if (TREE_TYPE_RT != null) {
            TREE_TYPE_RT.set(type);
        } else if (TREE_TYPE_STATIC != null) {
            TREE_TYPE_STATIC.set(null, type);
        }
    }

    private static boolean apply(Map<Object, Object> states, List<NativeTreeCapture.Change> changes,
                                 BooleanSupplier valid, BiPredicate<Object, Object> write) {
        List<CapturedBlockWrite> undo = new ArrayList<>();
        try {
            for (NativeTreeCapture.Change change : changes) {
                if (!valid.getAsBoolean()) {
                    throw new CancellationException("Tree definitions/capture changed");
                }
                CapturedBlockWrite row = new CapturedBlockWrite(states, change.pos(), change.state());
                undo.add(row);
                boolean accepted;
                try {
                    accepted = write.test(change.pos(), change.state());
                } finally {
                    row.capture();
                }
                if (!accepted || !row.matches()) {
                    throw new CancellationException("Native tree capture rejected a cell");
                }
            }
            if (!valid.getAsBoolean()) {
                throw new CancellationException("Tree definitions/capture changed");
            }
            return !changes.isEmpty();
        } catch (RuntimeException | LinkageError error) {
            for (int i = undo.size() - 1; i >= 0; i--) {
                try {
                    undo.get(i).restore();
                } catch (RuntimeException | LinkageError rollback) {
                    error.addSuppressed(rollback);
                }
            }
            if (error instanceof CancellationException && error.getSuppressed().length == 0) {
                return false;
            }
            throw error;
        }
    }

    private static RuntimeException failure(Throwable error) {
        return error instanceof RuntimeException value ? value : new IllegalStateException("Native tree capture failed", error);
    }
}
