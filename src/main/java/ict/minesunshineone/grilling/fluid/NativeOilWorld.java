package ict.minesunshineone.grilling.fluid;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import ict.minesunshineone.grilling.block.behavior.NativeOilBlockBehavior;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.bukkit.util.BlockStateUtils;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.BlockShape;
import net.momirealms.craftengine.core.block.DelegatingBlock;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.proxy.minecraft.world.level.block.state.BlockBehaviourProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.AABBProxy;
import net.momirealms.craftengine.proxy.minecraft.world.phys.shapes.ShapesProxy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Binds completed CE definitions after reload; delegates native fluid/physics compat to compat sourceSet. */
public final class NativeOilWorld implements Listener, AutoCloseable {
    private static final String COMPAT_CLASS = "ict.minesunshineone.grilling.fluid.compat.NativeOilWorldCompat";
    private static final List<String> IDS = List.of("canola_oil", "secret_chili_oil", "premium_chili_oil");

    private record ShapeBinding(DelegatingBlock owner, BlockShape before, boolean collision, List<Object> states) { }

    private static final class EmptyShapeValue {
        static final Object VALUE = ShapesProxy.INSTANCE.create(AABBProxy.INSTANCE.newInstance(0, 0, 0, 0, 0, 0));
    }

    private static final BlockShape EMPTY = new BlockShape() {
        private Object empty() {
            return EmptyShapeValue.VALUE;
        }

        @Override
        public Object getShape(Object owner, Object state, Object world, Object pos, Object context) {
            return empty();
        }

        @Override
        public Object getCollisionShape(Object owner, Object state, Object world, Object pos, Object context) {
            return empty();
        }

        @Override
        public Object getSupportShape(Object owner, Object state, Object world, Object pos) {
            return empty();
        }
    };

    private final Object compat;
    private final Method hasIdMethod;
    private final Method bindBlockStatesMethod;
    private final Method installPhysicsMethod;
    private final Method bindPathStatesMethod;
    private final Method enabledMethod;
    private final Method physicsReadyMethod;
    private final Method closePhysicsMethod;
    private final MethodHandle forgetEntityHandle;
    private final List<AutoCloseable> caches = new ArrayList<>();
    private final List<ShapeBinding> shapes = new ArrayList<>();
    private final OilBucketEchoes placementEchoes = new OilBucketEchoes();
    private volatile boolean closed;
    private volatile boolean ready;
    private boolean physicsInstalled;

    private NativeOilWorld(Object compat) throws ReflectiveOperationException {
        this.compat = Objects.requireNonNull(compat, "compat");
        Class<?> type = compat.getClass();
        this.hasIdMethod = type.getMethod("hasId", String.class);
        this.bindBlockStatesMethod = type.getMethod("bindBlockStates", String.class, Object.class, Object[].class);
        this.installPhysicsMethod = type.getMethod("installEntityPhysics");
        this.bindPathStatesMethod = type.getMethod("bindPathStates", Collection.class);
        this.enabledMethod = type.getMethod("enabled", boolean.class);
        this.physicsReadyMethod = type.getMethod("entityPhysicsReady");
        this.closePhysicsMethod = type.getMethod("closePhysics");
        this.forgetEntityHandle = MethodHandles.publicLookup()
                .unreflect(type.getMethod("forgetEntity", UUID.class))
                .bindTo(compat)
                .asType(MethodType.methodType(void.class, UUID.class));
    }

    public static NativeOilWorld register() {
        try {
            Class<?> type = Class.forName(COMPAT_CLASS, true, NativeOilWorld.class.getClassLoader());
            Object compat = type.getMethod("register").invoke(null);
            return new NativeOilWorld(compat);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register native world oils", error);
        }
    }

    public boolean ready() {
        return this.ready && !this.closed;
    }

    public boolean recovering() {
        return !this.closed;
    }

    public boolean entityPhysicsReady() {
        if (!this.physicsInstalled) {
            return false;
        }
        try {
            return (boolean) this.physicsReadyMethod.invoke(this.compat);
        } catch (ReflectiveOperationException error) {
            return false;
        }
    }

    public synchronized void installEntityPhysics(ClassLoader loader) {
        if (this.closed || this.physicsInstalled) {
            throw new IllegalStateException("Native oil entity physics lifecycle is not installable");
        }
        try {
            this.installPhysicsMethod.invoke(this.compat);
            this.physicsInstalled = true;
            if (this.ready) {
                List<Object> allStates = this.shapes.stream().flatMap(shape -> shape.states.stream()).toList();
                this.bindPathStatesMethod.invoke(this.compat, allStates);
            }
            this.enabledMethod.invoke(this.compat, this.ready);
        } catch (ReflectiveOperationException error) {
            Throwable cause = error.getCause() != null ? error.getCause() : error;
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Cannot install native oil entity physics", cause);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(CraftEngineReloadEvent event) {
        try {
            bind();
        } catch (RuntimeException | Error error) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    public void rememberBucketReturn(Player player, Block source, EquipmentSlot hand) {
        if (!ready() || !Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(source.getLocation())
                || player.getWorld() != source.getWorld()) {
            return;
        }
        World world = source.getWorld();
        this.placementEchoes.remember(player.getUniqueId(), world.getUID(), source.getX(), source.getY(), source.getZ(), hand, world.getGameTime());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        this.placementEchoes.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void entityRemoved(EntityRemoveFromWorldEvent event) {
        if (!this.physicsInstalled) {
            return;
        }
        try {
            this.forgetEntityHandle.invokeExact(event.getEntity().getUniqueId());
        } catch (Throwable error) {
            if (error instanceof Error fatal) {
                throw fatal;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent event) {
        if (!ready()) {
            return;
        }
        Block block = event.getBlock();
        Player player = event.getPlayer();
        if (player.getWorld() != block.getWorld() || !Bukkit.isOwnedByCurrentRegion(player)
                || !Bukkit.isOwnedByCurrentRegion(block.getLocation())) {
            return;
        }
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        if (state == null || state.behavior().getFirst(NativeOilBlockBehavior.class) == null
                || state.<Integer>get(state.getProperty("level")) != 0) {
            return;
        }
        String id = state.owner().value().id().asString();
        if (!id.startsWith("kaleidoscope_grilling:") || !hasOilId(id.substring(id.indexOf(':') + 1))) {
            return;
        }
        ItemStack result = event.getItemStack();
        if (result == null || result.getType() != Material.PAPER || result.getAmount() != 1 || result.hasItemMeta()) {
            return;
        }
        // A vanilla client cannot predict placement of the CE paper carrier. Its one click can also send use-in-air,
        // which then sees the returned empty bucket on the server. Do not apply that echo to the source we just placed.
        World world = block.getWorld();
        EquipmentSlot hand = event.getHand();
        if (event.getBucket() == Material.BUCKET && hand != null
                && player.getInventory().getItem(hand).equals(new ItemStack(Material.BUCKET))
                && this.placementEchoes.consume(player.getUniqueId(), world.getUID(), block.getX(), block.getY(), block.getZ(), hand, world.getGameTime())) {
            event.setCancelled(true);
            return;
        }
        BukkitItemDefinition bucket = CraftEngineItems.byId(Key.of(id + "_bucket"));
        if (bucket != null) {
            event.setItemStack(bucket.buildBukkitItem());
        }
    }

    private boolean hasOilId(String id) {
        try {
            return (boolean) this.hasIdMethod.invoke(this.compat, id);
        } catch (ReflectiveOperationException error) {
            return false;
        }
    }

    public synchronized void bind() {
        if (this.closed) {
            return;
        }
        this.ready = false;
        setPhysicsEnabled(false);
        Map<String, Object[]> prepared = new LinkedHashMap<>();
        Map<String, Object> buckets = new HashMap<>();
        for (String id : IDS) {
            BlockDefinition definition = CraftEngineBlocks.byId(Key.of("kaleidoscope_grilling:" + id));
            if (definition == null) {
                throw new IllegalStateException("Missing world oil CE block: " + id);
            }
            Object[] values = new Object[16];
            for (ImmutableBlockState state : definition.variantProvider().states()) {
                if (state.behavior().getFirst(NativeOilBlockBehavior.class) == null) {
                    throw new IllegalStateException("World oil must use its native behavior: " + id);
                }
                int level = state.<Integer>get(state.getProperty("level"));
                if (level < 0 || level >= 16 || values[level] != null) {
                    throw new IllegalStateException("Invalid/duplicate oil CE level: " + id);
                }
                values[level] = state.customBlockState().minecraftState();
            }
            if (Arrays.stream(values).anyMatch(Objects::isNull)) {
                throw new IllegalStateException("Oil CE block needs levels 0..15: " + id);
            }
            BukkitItemDefinition bucket = CraftEngineItems.byId(Key.of("kaleidoscope_grilling:" + id + "_bucket"));
            if (bucket == null) {
                throw new IllegalStateException("Missing oil CE bucket: " + id);
            }
            buckets.put(id, ItemStackUtils.wrap(bucket.buildBukkitItem()).minecraftItem());
            prepared.put(id, values);
        }
        restore();
        try {
            Map<DelegatingBlock, List<Object>> owners = new IdentityHashMap<>();
            for (Object[] values : prepared.values()) {
                for (Object state : values) {
                    DelegatingBlock owner = (DelegatingBlock) BlockStateUtils.getBlockOwner(state);
                    owners.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(state);
                }
            }
            for (Map.Entry<DelegatingBlock, List<Object>> entry : owners.entrySet()) {
                DelegatingBlock owner = entry.getKey();
                this.shapes.add(new ShapeBinding(
                        owner,
                        owner.shapeDelegate().value(),
                        BlockBehaviourProxy.INSTANCE.hasCollision(owner),
                        List.copyOf(entry.getValue())
                ));
                owner.shapeDelegate().bindValue(EMPTY);
                BlockBehaviourProxy.INSTANCE.setHasCollision(owner, false);
                for (Object state : entry.getValue()) {
                    BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.initCache(state);
                }
            }
            for (Map.Entry<String, Object[]> entry : prepared.entrySet()) {
                AutoCloseable cache = (AutoCloseable) this.bindBlockStatesMethod.invoke(
                        this.compat, entry.getKey(), buckets.get(entry.getKey()), entry.getValue());
                this.caches.add(cache);
            }
            if (this.physicsInstalled) {
                List<Object> allStates = prepared.values().stream().flatMap(Arrays::stream).toList();
                this.bindPathStatesMethod.invoke(this.compat, allStates);
            }
            this.ready = true;
            setPhysicsEnabled(true);
        } catch (ReflectiveOperationException | RuntimeException | Error error) {
            try {
                restore();
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw new IllegalStateException("Cannot bind native world oil CE states", error);
        }
    }

    private void setPhysicsEnabled(boolean value) {
        if (!this.physicsInstalled) {
            return;
        }
        try {
            this.enabledMethod.invoke(this.compat, value);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void restore() {
        this.ready = false;
        this.placementEchoes.clear();
        setPhysicsEnabled(false);
        RuntimeException failure = null;
        for (AutoCloseable cache : this.caches.reversed()) {
            try {
                cache.close();
            } catch (Exception error) {
                RuntimeException wrapped = error instanceof RuntimeException runtime
                        ? runtime : new IllegalStateException("Cannot restore oil cache", error);
                if (failure == null) {
                    failure = wrapped;
                } else {
                    failure.addSuppressed(wrapped);
                }
            }
        }
        for (ShapeBinding shape : this.shapes.reversed()) {
            try {
                if (shape.owner.shapeDelegate().value() == EMPTY) {
                    shape.owner.shapeDelegate().bindValue(shape.before);
                    BlockBehaviourProxy.INSTANCE.setHasCollision(shape.owner, shape.collision);
                    for (Object state : shape.states) {
                        BlockBehaviourProxy.BlockStateBaseProxy.INSTANCE.initCache(state);
                    }
                }
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = error;
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        this.caches.clear();
        this.shapes.clear();
    }

    public synchronized void unload() {
        restore();
    }

    @Override
    public synchronized void close() {
        this.closed = true;
        RuntimeException failure = null;
        try {
            if (this.physicsInstalled) {
                this.physicsInstalled = false;
                this.closePhysicsMethod.invoke(this.compat);
            }
        } catch (ReflectiveOperationException error) {
            Throwable cause = error.getCause() != null ? error.getCause() : error;
            failure = cause instanceof RuntimeException runtime
                    ? runtime : new IllegalStateException("Cannot close native oil entity physics", cause);
        } finally {
            try {
                restore();
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = error;
                } else {
                    failure.addSuppressed(error);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
