package ict.minesunshineone.kaleidoscope.effect;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;

public abstract class LivingEffects implements Listener {
    protected final AddonPlugin plugin;
    private final long activation;
    private volatile boolean closed;
    private final Set<UUID> restoring=ConcurrentHashMap.newKeySet();
    private final Set<UUID> invalidReported=ConcurrentHashMap.newKeySet();
    private NativeEffectParticles particles;
    private final NamespacedKey dataKey;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Set<String> unsupported = ConcurrentHashMap.newKeySet();

    private static final class Session {
        final LivingEntity player;
        final EffectClock clock;
        final EffectFrame frame=new EffectFrame();
        volatile Map<String, Integer> active;
        ScheduledTask task;
        int ticks;
        boolean reported;
        Session(LivingEntity player, EffectClock clock) { this.player = player; this.clock = clock; this.active = clock.active(); }
    }

    protected LivingEffects(AddonPlugin plugin) {
        this(plugin, new NamespacedKey(plugin.namespace(), "active_effects"));
    }

    protected LivingEffects(AddonPlugin plugin, NamespacedKey key) {
        this.plugin = plugin;
        this.dataKey = key;
        this.activation=plugin.activation();
    }
    private boolean inactive(){return closed||!plugin.isEnabled()||plugin.activation()!=activation;}
    private static boolean currentEntity(LivingEntity entity){if(!entity.isValid())return false;if(entity instanceof Player player){var current=Bukkit.getPlayer(player.getUniqueId());if(current!=null&&current!=player)return false;}return true;}
    private Session session(LivingEntity entity){var session=sessions.get(entity.getUniqueId());if(session==null&&!inactive()&&Bukkit.isOwnedByCurrentRegion(entity)&&currentEntity(entity)&&!restoring.contains(entity.getUniqueId())&&entity.getPersistentDataContainer().has(dataKey)){restore(entity);session=sessions.get(entity.getUniqueId());}return session!=null&&session.player==entity?session:null;}

    protected abstract Set<String> supported();
    public Set<String> supportedIds() { return supported(); }
    /** Registration alone does not prove support for every entity type. */
    public Set<String> fullySupportedIds() { return supported(); }
    /** Only inspect identity/type here: region dispatch happens after this test. */
    protected boolean supports(LivingEntity entity,String id) { return supported().contains(id); }
    protected String unsupportedReason(LivingEntity entity,String id) { return "Effect has no server implementation: "+id; }
    protected abstract void changed(LivingEntity player);
    protected abstract void tick(LivingEntity player, int tick);
    protected void ended(LivingEntity player, String id, boolean expired) { }
    protected boolean instant(String id) { return false; }
    protected void performInstant(LivingEntity player, String id, int amplifier) { }
    protected boolean curable(String id) { return true; }
    protected void departed(LivingEntity player) { }
    protected void restored(LivingEntity player) { }
    protected int effectColor(String id){return -1;}
    private void project(LivingEntity entity){if(entity instanceof Player player)plugin.refreshEffectHud(player);if(particles==null)return;var session=sessions.get(entity.getUniqueId());var colors=new ArrayList<Integer>();if(!inactive()&&session!=null&&session.player==entity)for(String id:session.active.keySet()){int color=effectColor(id);if(color>=0)colors.add(color);}particles.update(entity,colors);}

    public void start() {
        if(inactive())throw new IllegalStateException("Cannot restart an inactive effect service");
        if(supported().stream().anyMatch(id->effectColor(id)>=0))particles=new NativeEffectParticles(plugin);
        CEEffectFunctions.register(this);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : Bukkit.getOnlinePlayers()) player.getScheduler().run(plugin, task -> restore(player), null);
        for (World world : Bukkit.getWorlds()) for (Chunk chunk : world.getLoadedChunks()) {
            int x = chunk.getX(), z = chunk.getZ();
            Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                if (!world.isChunkLoaded(x, z)) return;
                for (Entity entity : world.getChunkAt(x, z).getEntities()) if (entity instanceof LivingEntity living && !(living instanceof Player)
                        && Bukkit.isOwnedByCurrentRegion(living) && living.getPersistentDataContainer().has(dataKey)) restore(living);
            });
        }
    }

    public boolean apply(LivingEntity player, String id, int ticks, int amplifier) {
        if (inactive()) return false;
        if (!supports(player,id)) {
            if (unsupported.add(id)) plugin.getLogger().warning(unsupportedReason(player,id));
            return false;
        }
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            player.getScheduler().run(plugin, task -> apply(player, id, ticks, amplifier), null);
            return true;
        }
        if(!currentEntity(player))return false;
        if (instant(id)) { performInstant(player, id, amplifier); return true; }
        EffectClock.validate(id,ticks,amplifier);
        if(!restore(player))return false;
        Session session;
        synchronized(sessions){if(inactive())return false;session=sessions.computeIfAbsent(player.getUniqueId(),uuid->new Session(player,new EffectClock()));}
        if(session.frame.active()){EffectClock.validate(id,ticks,amplifier);session.frame.defer(()->apply(player,id,ticks,amplifier));return true;}
        boolean refreshed=session.active.getOrDefault(id,-1)==amplifier&&ticks>session.clock.remaining(id);
        session.clock.add(id, ticks, amplifier);
        if(!publish(session)&&refreshed)changed(player);
        save(session);
        schedule(session);
        return true;
    }

    public boolean has(UUID uuid, String id) {
        Session session = sessions.get(uuid);
        return !inactive() && session != null && session.active.containsKey(id);
    }
    public Map<String, Integer> durations(LivingEntity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("Effect snapshots require the entity region");
        Session session = session(entity); return inactive()||session==null ? Map.of() : session.clock.durations();
    }
    public void boostNew(LivingEntity entity, Map<String, Integer> before) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("Hot-food effects require the entity region");
        Session session = session(entity);
        if(inactive()||session==null)return;
        if(session.frame.active()){var snapshot=Map.copyOf(before);session.frame.defer(()->boostNew(entity,snapshot));return;}
        if (session.clock.boostNew(before)) {if(!publish(session))changed(entity);save(session);}
    }

    public boolean has(LivingEntity player, String id) {var session=session(player);return !inactive()&&session!=null&&session.active.containsKey(id);}
    protected int amplifier(LivingEntity player, String id) {
        Session session = session(player);
        return inactive()||session==null ? -1 : session.active.getOrDefault(id, -1);
    }
    protected int remaining(LivingEntity player,String id){if(!Bukkit.isOwnedByCurrentRegion(player))throw new IllegalStateException("Effect duration requires the entity owner");var session=session(player);return inactive()||session==null?0:session.clock.remaining(id);}

    protected void remove(LivingEntity player, String id) {
        Session session = session(player);
        if (inactive()||session==null||!session.active.containsKey(id)) return;
        if(session.frame.active()){session.frame.defer(()->remove(player,id));return;}
        session.clock.remove(id);
        ended(player, id, false);
        publish(session);
        save(session);
    }

    protected void spend(LivingEntity player, String id, int ticks) {
        Session session = session(player);
        if (inactive()||session==null) return;
        if(session.frame.active()){session.frame.defer(()->spend(player,id,ticks));return;}
        session.clock.spend(id, ticks);
        publish(session);
        save(session);
    }

    protected void heal(LivingEntity player, double amount) {
        heal(player,amount,EntityRegainHealthEvent.RegainReason.MAGIC);
    }
    protected void heal(LivingEntity player,double amount,EntityRegainHealthEvent.RegainReason reason) {
        if (!Bukkit.isOwnedByCurrentRegion(player)||!player.isValid()||player.isDead()||player.getHealth()<=0||amount<=0) return;
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(player, amount, reason);
        if (event.callEvent()&&Bukkit.isOwnedByCurrentRegion(player)&&player.isValid()&&!player.isDead()&&Double.isFinite(event.getAmount())&&event.getAmount()>0)player.setHealth(Math.min(player.getAttribute(Attribute.MAX_HEALTH).getValue(),player.getHealth()+event.getAmount()));
    }

    private void schedule(Session session) {
        if (inactive()||session.task!=null) return;
        Runnable runTick=()->tick(session.player,++session.ticks);
        Runnable decay=()->{
            if(sessions.get(session.player.getUniqueId())!=session)return;
            Set<String> expired=session.clock.tick();
            try{publish(session);if(session.ticks%20==0&&session.player instanceof Player player)plugin.refreshEffectHud(player);for(String id:expired)ended(session.player,id,true);}finally{if(session.ticks%20==0||!expired.isEmpty())save(session);}
        };
        java.util.function.BooleanSupplier valid=()->!inactive()&&sessions.get(session.player.getUniqueId())==session;
        java.util.function.Consumer<RuntimeException> errors=error->{if(!session.reported){session.reported=true;plugin.getLogger().log(java.util.logging.Level.SEVERE,"Custom effect tick failed; durations continue to expire",error);}};
        try{session.task = session.player.getScheduler().runAtFixedRate(plugin, task -> {
            if(inactive()||sessions.get(session.player.getUniqueId())!=session){task.cancel();return;}
            if (session.clock.isEmpty()) {
                task.cancel();
                sessions.remove(session.player.getUniqueId(), session);
                return;
            }
            session.frame.run(runTick,decay,valid,errors);
        }, () -> sessions.remove(session.player.getUniqueId(), session), 1, 1);}catch(org.bukkit.plugin.IllegalPluginAccessException disabled){if(!inactive())throw disabled;}
    }

    private boolean publish(Session session) {
        Map<String, Integer> active = session.clock.active();
        if (!session.active.equals(active)) {
            session.active = active;
            project(session.player);
            changed(session.player);
            return true;
        }
        return false;
    }

    private void save(Session session) {
        if (session.clock.isEmpty()) session.player.getPersistentDataContainer().remove(dataKey);
        else session.player.getPersistentDataContainer().set(dataKey, PersistentDataType.STRING, session.clock.encode());
    }

    private boolean restore(LivingEntity player) {
        if(inactive()||!Bukkit.isOwnedByCurrentRegion(player)||!currentEntity(player))return false;
        Session existing = sessions.get(player.getUniqueId());
        if (existing != null && existing.player == player) return true;
        if (existing != null) {
            if(!sessions.remove(player.getUniqueId(), existing))return false;
            if (existing.task != null) existing.task.cancel();
        }
        if(!restoring.add(player.getUniqueId()))return false;
        try {
            if(player.getPersistentDataContainer().has(dataKey)&&!player.getPersistentDataContainer().has(dataKey,PersistentDataType.STRING))throw new IllegalArgumentException("Saved effect data is not a string");
            String stored = player.getPersistentDataContainer().getOrDefault(dataKey, PersistentDataType.STRING, "");
            EffectClock clock = EffectClock.decode(stored);
            for (String id : clock.active().keySet()) if (!supports(player,id)) clock.remove(id);
            if (!clock.isEmpty()) {
                Session session = new Session(player, clock);
                Session previous;
                synchronized(sessions){if(inactive())return false;previous=sessions.put(player.getUniqueId(),session);}
                if (previous != null && previous.task != null) previous.task.cancel();
                save(session);
                schedule(session);
            } else player.getPersistentDataContainer().remove(dataKey);
            changed(player);
            restored(player);
            project(player);
            invalidReported.remove(player.getUniqueId());
            return true;
        } catch (IllegalArgumentException error) {
            if(invalidReported.add(player.getUniqueId()))plugin.getLogger().warning("Cannot restore custom effects for " + player.getUniqueId() + ": " + error.getMessage());
            changed(player);
            project(player);
            return false;
        }finally{restoring.remove(player.getUniqueId());
        }
    }

    @EventHandler public void added(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) {
            living.getScheduler().run(plugin, task -> { if (living.getPersistentDataContainer().has(dataKey)) restore(living); }, null);
        }
    }

    @EventHandler public void unloading(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) if (entity instanceof LivingEntity living && !(living instanceof Player)) detach(living);
    }

    @EventHandler public void removed(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player)) detach(living);
    }

    private void detach(LivingEntity entity) {
        if(particles!=null)particles.remove(entity);
        Session session = sessions.get(entity.getUniqueId());
        if (session != null && session.player == entity && sessions.remove(entity.getUniqueId(), session)) {
            if (Bukkit.isOwnedByCurrentRegion(entity)) save(session);
            if (session.task != null) session.task.cancel();
        }
        if (!sessions.containsKey(entity.getUniqueId())){invalidReported.remove(entity.getUniqueId());departed(entity);}
    }

    @EventHandler public void join(PlayerJoinEvent event) { event.getPlayer().getScheduler().run(plugin, task -> restore(event.getPlayer()), null); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        detach(event.getPlayer());
        plugin.clearEffectHud(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        var actor=event.getEntity();Session session = sessions.get(actor.getUniqueId());
        if(inactive()||session!=null&&session.player!=actor)return;
        if(actor instanceof Player player){var current=Bukkit.getPlayer(player.getUniqueId());if(current!=null&&current!=player)return;}
        if(session==null){if(!actor.getPersistentDataContainer().has(dataKey))return;}
        else{if(!sessions.remove(actor.getUniqueId(),session))return;if(session.task!=null)session.task.cancel();session.clock.clear();session.active=Map.of();}
        invalidReported.remove(actor.getUniqueId());
        event.getEntity().getPersistentDataContainer().remove(dataKey);
        project(event.getEntity());
        changed(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void milk(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() != Material.MILK_BUCKET) return;
        cure(event.getPlayer());
    }
    public void cure(LivingEntity entity) {
        if(inactive())return;
        if (!Bukkit.isOwnedByCurrentRegion(entity)) {
            entity.getScheduler().run(plugin, task -> cure(entity), null); return;
        }
        Session session = session(entity);
        if (session != null) for (String id : session.active.keySet()) if (curable(id)) remove(entity, id);
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value) {
        attribute(player, attribute, name, value, AttributeModifier.Operation.ADD_NUMBER);
    }

    protected void attribute(LivingEntity player, Attribute attribute, String name, double value, AttributeModifier.Operation operation) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) return;
        NamespacedKey key = new NamespacedKey(plugin.namespace(), name);
        AttributeModifier old = instance.getModifier(key);
        if (old != null && old.getAmount() == value && old.getOperation() == operation) return;
        if (old != null) instance.removeModifier(old);
        if (value != 0) instance.addTransientModifier(new AttributeModifier(key, value, operation));
    }

    /** Visit loaded chunks on their own regions, then operate only on entities owned by that callback. */
    protected void nearby(Location origin, double radius, Consumer<Entity> action) {
        World world = origin.getWorld();
        for (int cx = (int) Math.floor((origin.getX() - radius) / 16); cx <= Math.floor((origin.getX() + radius) / 16); cx++) {
            for (int cz = (int) Math.floor((origin.getZ() - radius) / 16); cz <= Math.floor((origin.getZ() + radius) / 16); cz++) {
                int x = cx, z = cz;
                if (!world.isChunkLoaded(x, z)) continue;
                Bukkit.getRegionScheduler().execute(plugin, world, x, z, () -> {
                    if (!world.isChunkLoaded(x, z)) return;
                    for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                        if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid()) continue;
                        Location position = entity.getLocation();
                        if (Math.abs(position.getX() - origin.getX()) <= radius && Math.abs(position.getY() - origin.getY()) <= radius
                                && Math.abs(position.getZ() - origin.getZ()) <= radius) action.accept(entity);
                    }
                });
            }
        }
    }

    public void close() {
        List<Session> retiring;
        synchronized(sessions){if(closed)return;closed=true;retiring=new ArrayList<>(sessions.values());sessions.clear();}
        invalidReported.clear();
        if(particles!=null)particles.close();
        org.bukkit.plugin.Plugin owner = Bukkit.getPluginManager().getPlugin("CraftEngine");
        for (Session session : retiring) {
            if (session.task != null) session.task.cancel();
            Runnable cleanup=()->{
                var current=Bukkit.getPluginManager().getPlugin(plugin.getName());
                if(plugin.activation()!=activation||current!=null&&current!=plugin||!Bukkit.isOwnedByCurrentRegion(session.player)||!currentEntity(session.player))return;
                save(session);
                session.active = Map.of();
                changed(session.player);
            };
            if(Bukkit.isOwnedByCurrentRegion(session.player))cleanup.run();
            else if(owner!=null&&owner.isEnabled())session.player.getScheduler().run(owner,task->cleanup.run(),null);
        }
    }
}
