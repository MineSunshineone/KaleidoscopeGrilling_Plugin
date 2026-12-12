package ict.minesunshineone.grilling.item;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import ict.minesunshineone.grilling.plugin.KaleidoscopeGrillingPlugin;
import java.lang.reflect.Constructor;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.HotFoodRules;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/** Start-side snapshots survive native stop during completion; only an actual native finish commits. */
public final class HotFoodConsumption implements Listener, AutoCloseable {
    public interface BridgeHandle extends AutoCloseable {
        ConcurrentMap<UUID, Integer> clock();

        void markActive(UUID actor);

        void clearActive(UUID actor);

        void setHasVanillaProfiles(boolean value);
    }

    private record Before(Map<String, Integer> vanilla, Map<String, Integer> custom, Float saturation) { }

    private static final class Frame {
        final LivingEntity actor;
        final Before before;
        int nativeDepth;
        ItemStack food;

        Frame(LivingEntity actor, Before before) {
            this.actor = actor;
            this.before = before;
        }
    }

    private record NativeFinish(Frame frame, ItemStack food, LivingEntity actor, Object input, String eatingToken) { }

    private final Map<UUID, Before> starting = new ConcurrentHashMap<>();
    private final ThreadLocal<Deque<Frame>> completing = ThreadLocal.withInitial(ArrayDeque::new);
    private final KaleidoscopeGrillingPlugin plugin;
    private final BiConsumer<LivingEntity, ItemStack> effects;
    private BridgeHandle bridge;
    private volatile boolean closed;

    public HotFoodConsumption(KaleidoscopeGrillingPlugin plugin, BiConsumer<LivingEntity, ItemStack> effects) {
        this.plugin = plugin;
        this.effects = effects;
    }

    public void install() {
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.item.compat.HotFoodUseBridgeCompat");
            Constructor<?> ctor = compat.getConstructor(BiFunction.class);
            BiFunction<String, Object[], Object> callback = this::handle;
            this.bridge = (BridgeHandle) ctor.newInstance(callback);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install HotFoodUseBridgeCompat", error);
        }
        this.plugin.skewerEating().bindClock(this.bridge.clock());
        this.bridge.setHasVanillaProfiles(this.plugin.skewerEating().hasVanillaProfiles());
        this.plugin.skewerEating().bindVanillaProfileListener(this.bridge::setHasVanillaProfiles);
        this.plugin.skewerEating().installSounds();
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    private Frame frame(LivingEntity actor) {
        for (Frame value : this.completing.get()) {
            if (value.actor == actor) {
                return value;
            }
        }
        return null;
    }

    private boolean refreshingSettledSkewer(LivingEntity actor, boolean force, boolean wasUsing) {
        // LivingEntity.completeUsingItem calls startUsingItem(hand, true) on the item it is
        // already finishing. Let vanilla refresh the item without ending/restarting its HUD and sound.
        return force && wasUsing && frame(actor) != null && this.plugin.skewerEating().itemToken(actor.getActiveItem()) != null;
    }

    public Object handle(String operation, Object[] values) {
        if (this.closed && !operation.equals("end") && !operation.equals("native_exit") && !operation.equals("eat_result")) {
            return null;
        }
        try {
            return switch (operation) {
                case "prepare" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    boolean force = (boolean) values[2];
                    boolean used = (boolean) values[3];
                    yield !refreshingSettledSkewer(actor, force, used)
                            && this.plugin.skewerEating().prepare(actor, (String) values[1], force, used);
                }
                case "start" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    boolean used = (boolean) values[1];
                    boolean force = (boolean) values[2];
                    if (values[4] != null) {
                        this.plugin.seasoningUse().stop(actor);
                        this.plugin.skewerEating().stop(actor);
                        clearActiveUser(actor.getUniqueId());
                        yield null;
                    }
                    if (refreshingSettledSkewer(actor, force, used)) {
                        yield null;
                    }
                    boolean tracked = false;
                    if (frame(actor) == null && (!used || force)) {
                        this.starting.remove(actor.getUniqueId());
                        if (actor.hasActiveItem() && hot(actor, actor.getActiveItem())) {
                            this.starting.put(actor.getUniqueId(), snapshot(actor));
                            tracked = true;
                        }
                    }
                    boolean seasoningActive = false;
                    if (!used || force) {
                        seasoningActive = actor.hasActiveItem() && SeasoningUse.ID.equals(Items.id(actor.getActiveItem()));
                        this.plugin.seasoningUse().started(actor);
                    }
                    Object selected = !used || force ? this.plugin.skewerEating().started(actor, (int) values[3]) : null;
                    if (tracked || seasoningActive || (selected instanceof Integer ticks && ticks > 0)) {
                        markActiveUser(actor.getUniqueId());
                    }
                    yield selected;
                }
                case "before_release" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    if (frame(actor) == null) {
                        this.plugin.skewerEating().beforeRelease(actor);
                    }
                    yield null;
                }
                case "stop" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    if (frame(actor) == null) {
                        this.starting.remove(actor.getUniqueId());
                        clearActiveUser(actor.getUniqueId());
                    }
                    this.plugin.seasoningUse().stop(actor);
                    this.plugin.skewerEating().stop(actor);
                    yield null;
                }
                case "begin" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    Frame value = new Frame(actor, this.starting.remove(actor.getUniqueId()));
                    this.completing.get().push(value);
                    yield value;
                }
                case "end" -> {
                    Frame value = (Frame) values[0];
                    if (value != null) {
                        Deque<Frame> stack = this.completing.get();
                        stack.removeFirstOccurrence(value);
                        if (stack.isEmpty()) {
                            this.completing.remove();
                        }
                        if (values[1] == null && value.food != null) {
                            settle(value.actor, value.food, value.before);
                        }
                        if (!value.actor.hasActiveItem()) {
                            clearActiveUser(value.actor.getUniqueId());
                        }
                    }
                    yield null;
                }
                case "native_enter" -> {
                    LivingEntity actor = (LivingEntity) values[0];
                    if (Bukkit.isOwnedByCurrentRegion(actor)) {
                        BowlFoods.hydrate(ItemStackUtils.asCraftMirror(values[1]));
                    }
                    Frame value = frame(actor);
                    if (value != null && value.food != null) {
                        value = null;
                    }
                    ItemStack stack = ItemStackUtils.asCraftMirror(values[1]);
                    ItemStack food = value != null && value.nativeDepth++ == 0 ? stack.asOne() : null;
                    yield new NativeFinish(value, food, actor, values[1], this.plugin.skewerEating().itemToken(stack));
                }
                case "eat_result" -> {
                    NativeFinish token = (NativeFinish) values[0];
                    if (token != null) {
                        this.plugin.skewerEating().finished(token.actor, token.input, values[1], (boolean) values[2], token.eatingToken);
                    }
                    yield null;
                }
                case "native_exit" -> {
                    NativeFinish token = (NativeFinish) values[0];
                    if (token != null && token.frame != null && --token.frame.nativeDepth == 0 && values[1] == null) {
                        token.frame.food = token.food;
                    }
                    yield null;
                }
                default -> throw new IllegalArgumentException("Unknown food use hook: " + operation);
            };
        } catch (RuntimeException error) {
            this.plugin.getLogger().log(Level.SEVERE, "Hot-food use hook failed: " + operation, error);
            return operation.equals("prepare") ? Boolean.TRUE : null;
        }
    }

    public void nonPlayerFinished(LivingEntity actor, ItemStack food) {
        Frame frame = frame(actor);
        if (frame != null) {
            frame.food = food.asOne();
        } else {
            settle(actor, food, null);
        }
    }

    public ItemStack finishNested(LivingEntity actor, ItemStack food, Supplier<ItemStack> finish) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Plate consumption requires the entity region");
        }
        Before before = hot(actor, food) ? snapshot(actor) : null;
        ItemStack result = finish.get();
        if (result != null) {
            finishHeat(actor, food, before);
            this.plugin.advancements().food(actor, food);
        }
        return result;
    }

    private boolean hot(LivingEntity actor, ItemStack food) {
        return GrillingListener.isHot(food, actor);
    }

    private Before snapshot(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            throw new IllegalStateException("Food use snapshot outside entity region");
        }
        Map<String, Integer> vanilla = new HashMap<>();
        for (PotionEffect effect : actor.getActivePotionEffects()) {
            vanilla.put(effect.getType().getKey().asString(), effect.getDuration());
        }
        Map<String, Integer> custom = EffectService.instance().activeDurations(actor);
        return new Before(Map.copyOf(vanilla), Map.copyOf(custom), actor instanceof Player player ? player.getSaturation() : null);
    }

    private void settle(LivingEntity actor, ItemStack food, Before before) {
        if (this.closed || !this.plugin.isEnabled()) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor)) {
            SafeScheduler.runEntity(this.plugin, actor, () -> settle(actor, food, before));
            return;
        }
        this.plugin.seasoningUse().finished(actor, food);
        this.effects.accept(actor, food);
        finishHeat(actor, food, before);
        this.plugin.advancements().food(actor, food);
    }

    private void finishHeat(LivingEntity actor, ItemStack food, Before before) {
        if (!hot(actor, food)) {
            return;
        }
        if (before != null) {
            for (PotionEffect effect : List.copyOf(actor.getActivePotionEffects())) {
                int duration = HotFoodRules.duration(before.vanilla.getOrDefault(effect.getType().getKey().asString(), 0), effect.getDuration());
                if (duration == effect.getDuration()) {
                    continue;
                }
                actor.removePotionEffect(effect.getType());
                actor.addPotionEffect(new PotionEffect(effect.getType(), duration, effect.getAmplifier(),
                        effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
            }
            EffectService.instance().boostNewEffects(actor, before.custom);
            if (before.saturation != null && actor instanceof Player player) {
                player.setSaturation(HotFoodRules.saturation(before.saturation, player.getSaturation(), player.getFoodLevel(),
                        this.plugin.getConfig().getInt("hot-food.saturation-percent", 125)));
            }
        }
        SeasoningData.apply(actor, food, this.plugin);
    }

    private void markActiveUser(UUID id) {
        BridgeHandle active = this.bridge;
        if (active != null) {
            active.markActive(id);
        }
    }

    private void clearActiveUser(UUID id) {
        BridgeHandle active = this.bridge;
        if (active != null) {
            active.clearActive(id);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        this.starting.remove(id);
        clearActiveUser(id);
    }

    @EventHandler
    public void removed(EntityRemoveFromWorldEvent event) {
        UUID id = event.getEntity().getUniqueId();
        this.starting.remove(id);
        clearActiveUser(id);
    }

    @Override
    public void close() {
        this.closed = true;
        if (this.bridge != null) {
            BridgeHandle active = this.bridge;
            this.bridge = null;
            try {
                active.close();
            } catch (Exception error) {
                throw new IllegalStateException("Cannot close HotFoodUseBridgeCompat", error);
            }
        }
        this.starting.clear();
        this.completing.remove();
    }
}
