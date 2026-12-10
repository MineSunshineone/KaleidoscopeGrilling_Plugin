package ict.minesunshineone.grilling.item.compat;

import ict.minesunshineone.grilling.item.NativeSkewerSound;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.kaleidoscope.lib.compat.EntityClassResolver;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.compat.RegistryCompat;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bytecode.assign.Assigner;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/**
 * Multi-version (1.21.1-26.3) native skewer eating sound hook:
 * - >=1.21.2: hooks FoodProperties.onConsume(4) + Consumable.emitParticlesAndSounds(4) (resolved dynamically without linking Consumable)
 * - 1.21.1: hooks LivingEntity.eat(Level, ItemStack, FoodProperties) + LivingEntity.triggerItemUseEffects(ItemStack, int)
 * - Probes Level.playSound arg 0 (Entity on >=1.21.5 vs Player on 1.21.1-1.21.4).
 */
public final class NativeSkewerSoundCompat implements NativeSkewerSound.Handle {
    private static final String CONSUMABLE_CLASS = "net.minecraft.world.item.component.Consumable";

    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    private final ConcurrentMap<UUID, BiFunction<Object, Object, Object>> handlers;
    private final AtomicBoolean installed;
    private final SoundEvent empty;
    private final SoundEvent eat;
    private final MethodHandle levelPlaySound;
    private final Consumer<Throwable> errors;
    private final AtomicBoolean reported = new AtomicBoolean();

    @SuppressWarnings("unchecked")
    public NativeSkewerSoundCompat(Consumer<Throwable> errors) {
        this.errors = errors;
        Class<?> consumableClass = EntityClassResolver.resolveOptional(CONSUMABLE_CLASS);
        boolean modernConsumable = consumableClass != null;
        try {
            Entity.class.getMethod("playSound", SoundEvent.class, float.class, float.class);
            this.levelPlaySound = resolveLevelPlaySound();
            if (modernConsumable) {
                FoodProperties.class.getMethod("onConsume", Level.class, LivingEntity.class, ItemStack.class, consumableClass);
                consumableClass.getMethod("emitParticlesAndSounds", net.minecraft.util.RandomSource.class, LivingEntity.class, ItemStack.class, int.class);
            } else {
                LivingEntity.class.getMethod("eat", Level.class, ItemStack.class, FoodProperties.class);
                LivingEntity.class.getDeclaredMethod("triggerItemUseEffects", ItemStack.class, int.class);
            }
            ClassLoader serverLoader = Entity.class.getClassLoader();
            Class<?> bridge = NativeHookInstaller.injectClass(serverLoader, SkewerEatingSoundBridge.class);
            this.handlers = (ConcurrentMap<UUID, BiFunction<Object, Object, Object>>) bridge.getField("handlers").get(null);
            this.installed = (AtomicBoolean) bridge.getField("installed").get(null);
            this.empty = resolveSound("minecraft:intentionally_empty");
            this.eat = resolveSound("minecraft:entity.generic.eat");
            SoundEvent burp = resolveSound("minecraft:entity.player.burp");
            bridge.getField("empty").set(null, this.empty);
            bridge.getField("eat").set(null, this.eat);
            bridge.getField("burp").set(null, burp);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Skewer sound signatures changed", error);
        }
        this.instrumentation = NativeHookInstaller.instrumentation();
        if (!this.installed.compareAndSet(false, true)) {
            throw new IllegalStateException("Skewer sound hooks already active");
        }
        this.handlers.clear();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> changed = ConcurrentHashMap.newKeySet();
        int expectedCount = modernConsumable ? 4 : 3;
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
                        public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module,
                                                     boolean loaded, DynamicType dynamic) {
                            changed.add(type.getName());
                        }
                    })
                    .type(modernConsumable
                            ? namedOneOf(Entity.class.getName(), Level.class.getName(), FoodProperties.class.getName(), CONSUMABLE_CLASS)
                            : namedOneOf(Entity.class.getName(), Level.class.getName(), LivingEntity.class.getName()))
                    .transform((builder, type, loader, module, domain) -> {
                        String name = type.getName();
                        if (Entity.class.getName().equals(name)) {
                            return builder.visit(Advice.to(EntitySound.class).on(named("playSound").and(takesArguments(3))));
                        }
                        if (Level.class.getName().equals(name)) {
                            return builder.visit(Advice.to(LevelSound.class).on(
                                    named("playSound").and(takesArguments(8)).and(takesArgument(4, named(SoundEvent.class.getName())))
                            ));
                        }
                        if (modernConsumable) {
                            if (CONSUMABLE_CLASS.equals(name)) {
                                return builder.visit(Advice.to(EmitScope.class).on(named("emitParticlesAndSounds").and(takesArguments(4))));
                            }
                            return builder.visit(Advice.to(ConsumeScope.class).on(named("onConsume").and(takesArguments(4))));
                        }
                        return builder.visit(Advice.to(LegacyConsumeScope.class).on(named("eat").and(takesArguments(3))))
                                .visit(Advice.to(LegacyEmitScope.class).on(named("triggerItemUseEffects").and(takesArguments(2))));
                    })
                    .installOn(this.instrumentation);
        } catch (RuntimeException | Error error) {
            this.installed.set(false);
            this.handlers.clear();
            throw error;
        }
        if (failure.get() != null || changed.size() != expectedCount) {
            this.transformer.reset(this.instrumentation, AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
            this.installed.set(false);
            this.handlers.clear();
            throw new IllegalStateException("Skewer sound hooks incomplete: " + changed, failure.get());
        }
    }

    private static SoundEvent resolveSound(String id) {
        Object value = RegistryCompat.getValue(BuiltInRegistries.SOUND_EVENT, Key.of(id));
        if (value instanceof SoundEvent event) {
            return event;
        }
        throw new IllegalStateException("Missing SoundEvent registry entry: " + id);
    }

    private static MethodHandle resolveLevelPlaySound() throws ReflectiveOperationException {
        for (Class<?> arg0 : new Class<?>[]{Entity.class, net.minecraft.world.entity.player.Player.class}) {
            try {
                Method method = Level.class.getMethod("playSound", arg0, double.class, double.class, double.class,
                        SoundEvent.class, SoundSource.class, float.class, float.class);
                return MethodHandles.publicLookup().unreflect(method).asType(MethodType.methodType(
                        void.class, Level.class, Object.class, double.class, double.class, double.class,
                        SoundEvent.class, SoundSource.class, float.class, float.class));
            } catch (NoSuchMethodException ignored) {
                // Try older/newer arg0 type
            }
        }
        throw new NoSuchMethodException("Level.playSound(Entity/Player, double, double, double, SoundEvent, SoundSource, float, float)");
    }

    @Override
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
                this.levelPlaySound.invokeExact(nativeActor.level(), (Object) nativeActor,
                        actor.getX(), actor.getY(), actor.getZ(), selected, SoundSource.PLAYERS, args[0], args[1]);
                return true;
            } catch (Throwable error) {
                if (error instanceof Error fatal) {
                    throw fatal;
                }
                if (this.reported.compareAndSet(false, true)) {
                    this.errors.accept(error);
                }
                return false;
            }
        };
        this.handlers.put(actor.getUniqueId(), handler);
        return handler;
    }

    @Override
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
        public static boolean enter(@Advice.FieldValue("uuid") UUID actor, @Advice.Argument(0) Object sound,
                                    @Advice.Argument(1) float volume, @Advice.Argument(2) float pitch) {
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

    public static final class LegacyConsumeScope {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.This Object actor) {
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

    public static final class LegacyEmitScope {
        @Advice.OnMethodEnter
        public static Object enter(@Advice.This Object actor) {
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
