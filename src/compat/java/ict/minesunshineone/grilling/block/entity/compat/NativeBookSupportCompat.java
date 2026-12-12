package ict.minesunshineone.grilling.block.entity.compat;

import ict.minesunshineone.grilling.block.entity.BookSupportIndex;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.ObjLongConsumer;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.NeighborUpdater;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native neighbor-shape hook:
 * - 1.21.4-26.3: executeShapeUpdate(LevelAccessor, Direction, BlockPos pos, BlockPos neighborPos, BlockState, int, int) -> arg 2
 * - 1.21.1-1.21.3: executeShapeUpdate(LevelAccessor, Direction, BlockState, BlockPos pos, BlockPos neighborPos, int, int) -> arg 3
 */
public final class NativeBookSupportCompat implements AutoCloseable {
    private static final String TARGET = NeighborUpdater.class.getName();

    private final NativeHookInstaller.InstalledHook hook;
    private final Field callbacks;
    private final Field worlds;
    private final AtomicBoolean installed;
    private final ObjLongConsumer<Object>[] handlers;
    private boolean closed;

    @SuppressWarnings("unchecked")
    public NativeBookSupportCompat(BookSupportIndex index) {
        int posArgIndex;
        boolean claimed = false;
        try {
            posArgIndex = detectPosArgumentIndex();
            if (!Arrays.stream(Direction.values()).map(Direction::name).toList()
                    .equals(List.of("DOWN", "UP", "NORTH", "SOUTH", "WEST", "EAST"))) {
                throw new IllegalStateException("Native direction order changed");
            }
            ClassLoader serverLoader = NeighborUpdater.class.getClassLoader();
            Class<?> bridge = NativeHookInstaller.injectClass(serverLoader, BookSupportBridge.class);
            this.callbacks = bridge.getField("callbacks");
            this.worlds = bridge.getField("worlds");
            this.installed = (AtomicBoolean) bridge.getField("installed").get(null);
            if (!this.installed.compareAndSet(false, true)) {
                throw new IllegalStateException("Book support hook already installed");
            }
            claimed = true;
            this.handlers = (ObjLongConsumer<Object>[]) new ObjLongConsumer<?>[6];
            for (int direction = 0; direction < 6; direction++) {
                int expected = direction;
                this.handlers[direction] = (world, position) -> index.shape(world, position, expected);
            }
            this.worlds.set(null, index.worlds());
            ((AtomicBoolean) bridge.getField("failed").get(null)).set(false);
        } catch (ReflectiveOperationException error) {
            if (claimed) {
                clear();
            }
            throw new IllegalStateException("Cannot bind native book support", error);
        } catch (RuntimeException | Error error) {
            if (claimed) {
                clear();
            }
            throw error;
        }
        Class<?> adviceClass = posArgIndex == 2 ? ShapeAdviceArg2.class : ShapeAdviceArg3.class;
        try {
            this.hook = NativeHookInstaller.retransform(
                    "Book support native",
                    named(TARGET),
                    1,
                    true,
                    (builder, type, loader, module, domain) -> builder.visit(
                            Advice.to(adviceClass).on(named("executeShapeUpdate").and(isStatic()).and(takesArguments(7)))));
        } catch (RuntimeException | Error error) {
            clear();
            throw error;
        }
        try {
            this.callbacks.set(null, this.handlers);
        } catch (ReflectiveOperationException error) {
            try {
                this.hook.close();
            } finally {
                clear();
            }
            throw new IllegalStateException(error);
        }
    }

    private static int detectPosArgumentIndex() throws NoSuchMethodException {
        try {
            Method modern = NeighborUpdater.class.getMethod("executeShapeUpdate",
                    LevelAccessor.class, Direction.class, BlockPos.class, BlockPos.class, BlockState.class, int.class, int.class);
            if (Modifier.isStatic(modern.getModifiers()) && modern.getReturnType() == void.class) {
                return 2;
            }
        } catch (NoSuchMethodException ignored) {
            // Try 1.21.1-1.21.3 parameter ordering
        }
        Method legacy = NeighborUpdater.class.getMethod("executeShapeUpdate",
                LevelAccessor.class, Direction.class, BlockState.class, BlockPos.class, BlockPos.class, int.class, int.class);
        if (Modifier.isStatic(legacy.getModifiers()) && legacy.getReturnType() == void.class) {
            return 3;
        }
        throw new IllegalStateException("Native neighbor shape signature changed");
    }

    public static final class ShapeAdviceArg2 {
        @Advice.OnMethodExit
        public static void exit(@Advice.Argument(0) Object world, @Advice.Argument(1) Object direction, @Advice.Argument(2) Object target) {
            BookSupportBridge.changed(world, direction, target);
        }
    }

    public static final class ShapeAdviceArg3 {
        @Advice.OnMethodExit
        public static void exit(@Advice.Argument(0) Object world, @Advice.Argument(1) Object direction, @Advice.Argument(3) Object target) {
            BookSupportBridge.changed(world, direction, target);
        }
    }

    private void clear() {
        try {
            this.callbacks.set(null, null);
            this.worlds.set(null, Set.of());
            this.installed.set(false);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot clear native book support", error);
        }
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        clear();
        this.hook.close();
    }
}
