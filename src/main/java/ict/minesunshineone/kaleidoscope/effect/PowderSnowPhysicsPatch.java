package ict.minesunshineone.kaleidoscope.effect;

import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.TypeValidation;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.AgentBuilder;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.instrument.Instrumentation;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** The server counterpart of Cookery's PowderSnowBlock/LivingEntity mixins. */
final class PowderSnowPhysicsPatch implements AutoCloseable {
    static final NamespacedKey WALK = new NamespacedKey("kaleidoscope_addons", "tundra_walk");
    private final ResettableClassFileTransformer transformer;
    private final Instrumentation instrumentation;
    private boolean closed;

    PowderSnowPhysicsPatch() {
        String speedType;
        try {
            Class<?> snow = Class.forName("net.minecraft.world.level.block.PowderSnowBlock");
            boolean walkMethod = java.util.Arrays.stream(snow.getDeclaredMethods()).anyMatch(method -> method.getName().equals("canEntityWalkOnPowderSnow") && method.getParameterCount() == 1 && method.getReturnType() == boolean.class);
            if (!walkMethod) throw new IllegalStateException("Powder snow collision method is unavailable on this server");
            speedType = null;
            for (String name : new String[]{"net.minecraft.world.entity.Entity", "net.minecraft.world.entity.LivingEntity"}) {
                Class<?> type = Class.forName(name);
                if (java.util.Arrays.stream(type.getDeclaredMethods()).anyMatch(method -> method.getName().equals("getBlockSpeedFactor") && method.getParameterCount() == 0 && method.getReturnType() == float.class)) speedType = name;
            }
            if (speedType == null) throw new IllegalStateException("Block speed method is unavailable on this server");
        } catch (ClassNotFoundException error) { throw new IllegalStateException("Server snow implementation is unavailable", error); }
        Instrumentation agent;try{agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException missing){agent=ByteBuddyAgent.install();}instrumentation=agent;
        AtomicReference<Throwable> failure = new AtomicReference<>();var changed=new AtomicInteger();
        transformer = new AgentBuilder.Default(new ByteBuddy().with(TypeValidation.DISABLED)).disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(new AgentBuilder.Listener.Adapter() {
                    @Override public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable error) { failure.compareAndSet(null, error); }
                    @Override public void onTransformation(net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType dynamic){changed.incrementAndGet();}
                })
                .type(named("net.minecraft.world.level.block.PowderSnowBlock").or(named(speedType)))
                .transform((builder, type, loader, module, domain) -> type.getName().endsWith("PowderSnowBlock")
                        ? builder.visit(Advice.to(WalkAdvice.class).on(named("canEntityWalkOnPowderSnow").and(takesArguments(1)).and(returns(boolean.class))))
                        : builder.visit(Advice.to(SpeedAdvice.class).on(named("getBlockSpeedFactor").and(takesArguments(0)).and(returns(float.class)))))
                .installOn(instrumentation);
        if (failure.get() != null || changed.get()!=2) {
            close();
            throw new IllegalStateException("Snow physics advice could not be applied", failure.get());
        }
    }

    public synchronized void close() {if(closed)return;if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Cannot restore Tundra Strider physics");closed=true;}

    public static final class WalkAdvice {
        @Advice.OnMethodExit(suppress = Throwable.class)
        public static void exit(@Advice.Argument(0) Object entity, @Advice.Return(readOnly = false) boolean result) throws ReflectiveOperationException {
            if (result) return;
            Object bukkit = entity.getClass().getMethod("getBukkitEntity").invoke(entity);
            // Advice is inlined into the server loader; it cannot reference this plugin's static fields.
            if (bukkit instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living)) {
                result = living.getPersistentDataContainer().getOrDefault(new NamespacedKey("kaleidoscope_addons", "tundra_walk"), PersistentDataType.BYTE, (byte) 0) == 1;
            }
        }
    }

    public static final class SpeedAdvice {
        @Advice.OnMethodExit(suppress = Throwable.class)
        public static void exit(@Advice.This Object entity, @Advice.Return(readOnly = false) float result) throws ReflectiveOperationException {
            Object bukkit = entity.getClass().getMethod("getBukkitEntity").invoke(entity);
            if (!(bukkit instanceof LivingEntity living) || bukkit instanceof Player || !Bukkit.isOwnedByCurrentRegion(living)) return;
            if (living.getPersistentDataContainer().getOrDefault(new NamespacedKey("kaleidoscope_addons", "tundra_walk"), PersistentDataType.BYTE, (byte) 0) != 1) return;
            Material ground = living.getLocation().subtract(0, 0.5000001, 0).getBlock().getType();
            if (ground == Material.SNOW || ground == Material.SNOW_BLOCK || ground == Material.POWDER_SNOW || ground == Material.ICE
                    || ground == Material.PACKED_ICE || ground == Material.FROSTED_ICE || ground == Material.BLUE_ICE) {
                result = 1.1f + Math.max(1 - ground.getSlipperiness(), 0) * 0.5f;
            }
        }
    }
}
