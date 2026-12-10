package ict.minesunshineone.grilling.block.entity;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.NeighborUpdater;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ObjLongConsumer;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** One native neighbor-shape notification, after the unchanged core method succeeds. */
public final class NativeBookSupport implements AutoCloseable {
    static final String TARGET = NeighborUpdater.class.getName();
    static final String BRIDGE = BookSupportBridge.class.getName();

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final Field callbacks;
    private final Field worlds;
    private final AtomicBoolean installed;
    private final ObjLongConsumer<Object>[] handlers;
    private boolean closed;

    @SuppressWarnings("unchecked")
    public NativeBookSupport(ClassLoader pluginLoader, BookSupportIndex index) {
        boolean claimed = false;
        try {
            Method method = NeighborUpdater.class.getMethod(
                    "executeShapeUpdate",
                    LevelAccessor.class,
                    Direction.class,
                    BlockPos.class,
                    BlockPos.class,
                    BlockState.class,
                    int.class,
                    int.class
            );
            if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) {
                throw new IllegalStateException("Native neighbor shape signature changed");
            }
            if (!Arrays.stream(Direction.values()).map(Direction::name).toList()
                    .equals(List.of("DOWN", "UP", "NORTH", "SOUTH", "WEST", "EAST"))) {
                throw new IllegalStateException("Native direction order changed");
            }
            ClassLoader serverLoader = NeighborUpdater.class.getClassLoader();
            Class<?> bridge;
            try {
                bridge = Class.forName(BRIDGE, false, serverLoader);
            } catch (ClassNotFoundException absent) {
                ClassFileLocator locator = BridgeBytecode.locator(pluginLoader, serverLoader);
                bridge = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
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
        Instrumentation agent;
        try {
            try {
                agent = ByteBuddyAgent.getInstrumentation();
            } catch (IllegalStateException absent) {
                agent = ByteBuddyAgent.install();
            }
        } catch (RuntimeException | Error error) {
            clear();
            throw error;
        }
        this.instrumentation = agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean changed = new AtomicBoolean();
        try {
            this.transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED))
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type, ClassLoader loader, net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule module, boolean loaded, DynamicType dynamic) {
                            changed.set(true);
                        }
                    })
                    .type(named(TARGET))
                    .transform((builder, type, loader, module, domain) -> visitor(builder))
                    .installOn(agent);
        } catch (RuntimeException | Error error) {
            clear();
            throw error;
        }
        if (failure.get() != null || !changed.get()) {
            try {
                this.transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            } finally {
                clear();
            }
            throw new IllegalStateException("Book support native hook failed", failure.get());
        }
        try {
            this.callbacks.set(null, this.handlers);
        } catch (ReflectiveOperationException error) {
            try {
                this.transformer.reset(agent, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            } finally {
                clear();
            }
            throw new IllegalStateException(error);
        }
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(Advice.to(ShapeAdvice.class).on(named("executeShapeUpdate").and(isStatic()).and(takesArguments(7))));
    }

    public static final class ShapeAdvice {
        @Advice.OnMethodExit
        public static void exit(@Advice.Argument(0) Object world, @Advice.Argument(1) Object direction, @Advice.Argument(2) Object target) {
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
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Could not restore native neighbor support");
        }
    }
}
