package ict.minesunshineone.grilling.item;

import ict.minesunshineone.kaleidoscope.util.BridgeBytecode;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import net.momirealms.craftengine.proxy.minecraft.core.HolderProxy;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.instrument.Instrumentation;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

public final class NativeSkewerSound implements AutoCloseable {
    private static final String BRIDGE_CLASS = SkewerEatingSoundBridge.class.getName();
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final ConcurrentMap<UUID, BiFunction<Object, Object, Object>> handlers;
    private final AtomicBoolean installed;
    private final SoundEvent empty;
    private final SoundEvent eat;
    private final Consumer<Throwable> errors;
    private final AtomicBoolean reported = new AtomicBoolean();

    @SuppressWarnings("unchecked")
    public NativeSkewerSound(Consumer<Throwable> errors) {
        this.errors = errors;
        try {
            Entity.class.getMethod("playSound", SoundEvent.class, float.class, float.class);
            FoodProperties.class.getMethod("onConsume", Level.class, LivingEntity.class, ItemStack.class, Consumable.class);
            Consumable.class.getMethod("emitParticlesAndSounds", RandomSource.class, LivingEntity.class, ItemStack.class, int.class);
            Level.class.getMethod("playSound", Entity.class, double.class, double.class, double.class, SoundEvent.class, SoundSource.class, float.class, float.class);
            ClassLoader serverLoader = Entity.class.getClassLoader();
            Class<?> bridge;
            try {
                bridge = Class.forName(BRIDGE_CLASS, false, serverLoader);
            } catch (ClassNotFoundException missing) {
                ClassFileLocator locator = BridgeBytecode.locator(getClass().getClassLoader(), serverLoader);
                bridge = new ByteBuddy()
                        .redefine(TypePool.Default.of(locator).describe(BRIDGE_CLASS).resolve(), locator)
                        .make()
                        .load(serverLoader, ClassLoadingStrategy.Default.INJECTION)
                        .getLoaded();
            }
            this.handlers = (ConcurrentMap<UUID, BiFunction<Object, Object, Object>>) bridge.getField("handlers").get(null);
            this.installed = (AtomicBoolean) bridge.getField("installed").get(null);
            this.empty = SoundEvents.EMPTY;
            Object eating = SoundEvents.GENERIC_EAT;
            this.eat = eating instanceof SoundEvent event ? event : (SoundEvent) HolderProxy.INSTANCE.value(eating);
            bridge.getField("empty").set(null, this.empty);
            bridge.getField("eat").set(null, this.eat);
            bridge.getField("burp").set(null, SoundEvents.PLAYER_BURP);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Skewer sound signatures changed", error);
        }
        Instrumentation agent;
        try {
            agent = ByteBuddyAgent.getInstrumentation();
        } catch (IllegalStateException missing) {
            agent = ByteBuddyAgent.install();
        }
        this.instrumentation = agent;
        if (!this.installed.compareAndSet(false, true)) {
            throw new IllegalStateException("Skewer sound hooks already active");
        }
        this.handlers.clear();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> changed = ConcurrentHashMap.newKeySet();
        try {
            this.transformer = new AgentBuilder.Default()
                    .disableClassFormatChanges()
                    .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                    .with(new AgentBuilder.Listener.Adapter() {
                        @Override
                        public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) {
                            failure.compareAndSet(null, error);
                        }

                        @Override
                        public void onTransformation(
                                net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,
                                ClassLoader loader,
                                JavaModule module,
                                boolean loaded,
                                DynamicType dynamic
                        ) {
                            changed.add(type.getName());
                        }
                    })
                    .type(namedOneOf(
                            Entity.class.getName(),
                            Level.class.getName(),
                            FoodProperties.class.getName(),
                            Consumable.class.getName()
                    ))
                    .transform((builder, type, loader, module, domain) -> {
                        if (type.getName().endsWith("Entity")) {
                            return builder.visit(Advice.to(EntitySound.class).on(named("playSound").and(takesArguments(3))));
                        }
                        if (type.getName().endsWith("Level")) {
                            return builder.visit(Advice.to(LevelSound.class).on(
                                    named("playSound").and(takesArguments(8)).and(takesArgument(4, named(SoundEvent.class.getName())))
                            ));
                        }
                        if (type.getName().endsWith("Consumable")) {
                            return builder.visit(Advice.to(EmitScope.class).on(named("emitParticlesAndSounds").and(takesArguments(4))));
                        }
                        return builder.visit(Advice.to(ConsumeScope.class).on(named("onConsume").and(takesArguments(4))));
                    })
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            this.installed.set(false);
            this.handlers.clear();
            throw error;
        }
        if (failure.get() != null || changed.size() != 4) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            this.installed.set(false);
            this.handlers.clear();
            throw new IllegalStateException("Skewer sound hooks incomplete: " + changed, failure.get());
        }
    }

    public BiFunction<Object, Object, Object> start(Player actor) {
        BiFunction<Object, Object, Object> handler = (sound, values) -> {
            if (!Bukkit.isOwnedByCurrentRegion(actor)) {
                return false;
            }
            try {
                float[] args = (float[]) values;
                Entity nativeActor = (Entity) BukkitAdaptor.adapt(actor).minecraftPlayer();
                if (sound.equals(this.empty) && actor.hasActiveItem() && actor.getActiveItemUsedTime() < 7) {
                    return true;
                }
                SoundEvent selected = sound.equals(this.empty) ? this.eat : (SoundEvent) sound;
                nativeActor.level().playSound(nativeActor, actor.getX(), actor.getY(), actor.getZ(), selected, SoundSource.PLAYERS, args[0], args[1]);
                return true;
            } catch (RuntimeException error) {
                if (this.reported.compareAndSet(false, true)) {
                    this.errors.accept(error);
                }
                return false;
            }
        };
        this.handlers.put(actor.getUniqueId(), handler);
        return handler;
    }

    public void stop(UUID actor, BiFunction<Object, Object, Object> handler) {
        this.handlers.remove(actor, handler);
    }

    @Override
    public void close() {
        this.handlers.clear();
        if (!this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)) {
            throw new IllegalStateException("Skewer sound reset rejected");
        }
        this.installed.set(false);
    }

    public static final class EntitySound {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        public static boolean enter(@Advice.FieldValue("uuid") UUID actor, @Advice.Argument(0) Object sound, @Advice.Argument(1) float volume, @Advice.Argument(2) float pitch) {
            return SkewerEatingSoundBridge.play(actor, sound, volume, pitch);
        }
    }

    public static final class LevelSound {
        @Advice.OnMethodEnter
        public static void enter(
                @Advice.Argument(value = 0, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object excluded,
                @Advice.Argument(value = 4, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object sound
        ) {
            excluded = SkewerEatingSoundBridge.exclude(excluded, sound);
            sound = SkewerEatingSoundBridge.completion(sound);
        }
    }

    public static final class ConsumeScope {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.Argument(1) Object actor) {
            return SkewerEatingSoundBridge.begin(actor);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Object old) {
            if (old == null) {
                SkewerEatingSoundBridge.consumer.remove();
            } else {
                SkewerEatingSoundBridge.consumer.set(old);
            }
        }
    }

    public static final class EmitScope {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.Argument(1) Object actor) {
            return SkewerEatingSoundBridge.beginEmit(actor);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.Enter Object old) {
            if (old == null) {
                SkewerEatingSoundBridge.emitter.remove();
            } else {
                SkewerEatingSoundBridge.emitter.set(old);
            }
        }
    }
}
