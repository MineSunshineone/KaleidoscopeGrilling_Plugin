package ict.minesunshineone.kaleidoscope.effect;

import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.ConfigConstants;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.context.function.*;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.plugin.context.selector.PlayerSelector;
import net.momirealms.craftengine.core.registry.*;
import net.momirealms.craftengine.core.util.*;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import org.bukkit.Bukkit;
import java.lang.reflect.*;
import java.util.*;

/** CE function factories also provide a shared ABI between the independent addon JARs. */
public final class CEEffectFunctions {
    private CEEffectFunctions() { }
    private record Access(Method apply,Method has){ }
    private static final ClassValue<Access> ACCESS=new ClassValue<>(){@Override protected Access computeValue(Class<?> type){try{return new Access(type.getMethod("ictApplyCustomEffect",LivingEntity.class,String.class,int.class,int.class),type.getMethod("ictHasCustomEffect",LivingEntity.class,String.class));}catch(NoSuchMethodException error){throw new IllegalStateException("Missing addon effect dispatch API on "+type.getName(),error);}}};
    static boolean dispatchApply(String owner,LivingEntity actor,String id,int ticks,int amplifier){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin==null||!plugin.isEnabled())return false;try{return (boolean)ACCESS.get(plugin.getClass()).apply.invoke(plugin,actor,id,ticks,amplifier);}catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot dispatch current addon effect",error);}}
    static boolean dispatchHas(String owner,LivingEntity actor,String id){var plugin=Bukkit.getPluginManager().getPlugin(owner);if(plugin==null||!plugin.isEnabled())return false;try{return (boolean)ACCESS.get(plugin.getClass()).has.invoke(plugin,actor,id);}catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot query current addon effect",error);}}
    public static boolean registered(String id) { return BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id)) != null; }
    static boolean ownedBy(String id,String owner){var type=BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(id));if(type==null)return false;Object factory=type.factory();if(!factory.getClass().getName().equals(Factory.class.getName()))return false;try{var field=factory.getClass().getDeclaredField("owner");field.setAccessible(true);return owner.equals(field.get(factory));}catch(ReflectiveOperationException legacy){return false;}}

    @SuppressWarnings("unchecked")
    public static void register(LivingEffects effects) {
        // Registry factories outlive their owner jar; resolve their addon classes while that jar is open.
        for(Class<?> type:CEEffectFunctions.class.getDeclaredClasses()){type.getDeclaredConstructors();type.getDeclaredMethods();type.getDeclaredFields();}
        String owner=effects.plugin.getName();
        for (String id : effects.supportedIds()) {
            if (registered(id)) continue;
            Key key = Key.of(id);
            CommonFunctionType<Apply> type = new CommonFunctionType<>(key, new Factory(owner, id));
            ((WritableRegistry<CommonFunctionType<? extends Function<Context>>>) BuiltInRegistries.COMMON_FUNCTION_TYPE)
                    .register(ResourceKey.create(Registries.COMMON_FUNCTION_TYPE.location(), key), type);
            CommonConditions.register(key, section -> new Has(owner,id));
        }
    }

    public static boolean active(LivingEntity player, String id) {
        CommonConditionType<?> type = BuiltInRegistries.COMMON_CONDITION_TYPE.getValue(Key.of(id));
        return type != null && type.factory().create(ConfigSection.ofRoot(Map.of()))
                .test(context(player));
    }

    public static boolean apply(LivingEntity player, EffectProfiles.Effect effect) {
        CommonFunctionType<?> type = BuiltInRegistries.COMMON_FUNCTION_TYPE.getValue(Key.of(effect.id()));
        if (type == null) return false;
        Function<Context> function = type.factory().create(ConfigSection.ofRoot(Map.of("duration", effect.ticks(), "amplifier", effect.amplifier())));
        function.run(context(player));
        return true;
    }

    private static Context context(LivingEntity entity) {
        return entity instanceof Player player ? PlayerOptionalContext.of(BukkitAdaptor.adapt(player))
                : SimpleContext.of(ContextHolder.builder(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(entity)).build());
    }

    private static final class Apply extends AbstractConditionalFunction<Context> {
        private final String owner;
        private final String id;
        private final NumberProvider duration;
        private final NumberProvider amplifier;
        private final PlayerSelector<Context> selector;
        Apply(List<Condition<Context>> conditions, String owner, String id, NumberProvider duration, NumberProvider amplifier, PlayerSelector<Context> selector) {
            super(conditions);
            this.owner = owner; this.id = id; this.duration = duration; this.amplifier = amplifier; this.selector = selector;
        }
        @Override protected void runInternal(Context context) {
            int ticks = duration.getInt(context), level = amplifier.getInt(context);
            if (selector == null) DirectContextParameters.getOptionalLivingEntity(context).ifPresent(target ->
                    dispatchApply(owner,(LivingEntity) target.platformEntity(), id, ticks, level));
            else for (net.momirealms.craftengine.core.entity.player.Player target : selector.get(context)) {
                dispatchApply(owner,(Player) target.platformPlayer(), id, ticks, level);
            }
        }
    }
    private static final class Has implements Condition<Context>{
        private final String owner,id;
        Has(String owner,String id){this.owner=owner;this.id=id;}
        @Override public boolean test(Context context){return DirectContextParameters.getOptionalLivingEntity(context).map(target->dispatchHas(owner,(LivingEntity)target.platformEntity(),id)).orElse(false);}
    }

    public static final class Factory extends AbstractConditionalFunction.AbstractFactory<Context, Apply> {
        private final String owner;
        private final String id;
        Factory(String owner, String id) { super(CommonConditions::fromConfig); this.owner = owner; this.id = id; }
        public String ictEffectOwner(){return owner;}
        public Apply create(ConfigSection section) {
            return new Apply(getPredicates(section), owner, id, section.getNumber("duration", ConfigConstants.CONSTANT_TWENTY),
                    section.getNumber("amplifier", ConfigConstants.CONSTANT_ZERO), getPlayerSelector(section));
        }
    }
}
