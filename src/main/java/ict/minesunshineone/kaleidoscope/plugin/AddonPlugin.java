package ict.minesunshineone.kaleidoscope.plugin;

import ict.minesunshineone.kaleidoscope.block.behavior.WorkstationBehavior;
import ict.minesunshineone.kaleidoscope.block.entity.WorkstationController;
import ict.minesunshineone.kaleidoscope.recipe.RecipeBook;
import ict.minesunshineone.kaleidoscope.recipe.StationRecipe;
import ict.minesunshineone.kaleidoscope.effect.EffectProfiles;
import ict.minesunshineone.kaleidoscope.effect.LivingEffects;
import ict.minesunshineone.kaleidoscope.effect.CookeryEffects;
import ict.minesunshineone.kaleidoscope.util.Items;
import ict.minesunshineone.kaleidoscope.block.entity.render.ItemDisplaySlots;
import ict.minesunshineone.kaleidoscope.item.NativeConsumptionBridge;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipInputStream;

public abstract class AddonPlugin extends JavaPlugin implements TabCompleter {
    private volatile long activation;
    public final long activation(){return activation;}
    private volatile long contentGeneration;
    public long contentGeneration(){return contentGeneration;}
    private RecipeBook recipes;
    private EffectProfiles effectProfiles;
    private CookeryEffects sharedCookeryEffects;
    private ict.minesunshineone.kaleidoscope.effect.EffectHud effectHud;
    public final void refreshEffectHud(Player player){if(effectHud!=null)effectHud.update(player,effects(),sharedCookeryEffects);}
    public final void clearEffectHud(Player player){if(effectHud!=null)effectHud.remove(player);}
    private volatile NativeConsumptionBridge nativeConsumption;
    private java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> nestedFood;
    public final java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> ictNestedFoodHandler() { return isEnabled() ? nestedFood : null; }
    public final java.util.function.Function<org.bukkit.entity.LivingEntity, AutoCloseable> ictNativeConsumptionNesting() { return nativeConsumption == null ? null : nativeConsumption.nativeNesting(); }
    public final java.util.function.BiFunction<org.bukkit.entity.LivingEntity, ItemStack, Boolean> ictNativeConsumptionGate() { return nativeConsumption == null ? null : nativeConsumption.nativeGate(); }
    public final java.util.function.Function<org.bukkit.entity.LivingEntity, Map<String, Integer>> ictEffectDurations() {
        return !isEnabled() || effects() == null ? null : actor -> {
            Map<String, Integer> snapshot = new HashMap<>(effects().durations(actor));
            if (sharedCookeryEffects != null) snapshot.putAll(sharedCookeryEffects.durations(actor)); return Map.copyOf(snapshot);
        };
    }
    public final java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, Map<String, Integer>> ictBoostNewEffects() {
        return !isEnabled() || effects() == null ? null : (actor, before) -> { effects().boostNew(actor, before); if (sharedCookeryEffects != null) sharedCookeryEffects.boostNew(actor, before); };
    }
    public final java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> ictNativeConsumptionDispatcher() {
        return nativeConsumption == null ? null : nativeConsumption.nativeDispatcher();
    }
    public final java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> ictNativeConsumptionHandler() {
        return nativeConsumption == null ? null : nativeConsumption.nativeHandler();
    }
    public abstract String namespace();
    public abstract String commandName();
    public abstract LivingEffects effects();
    private LivingEffects effectService(String id){var primary=effects();if(primary!=null&&primary.supportedIds().contains(id))return primary;return sharedCookeryEffects!=null&&sharedCookeryEffects.supportedIds().contains(id)?sharedCookeryEffects:null;}
    public final boolean ictApplyCustomEffect(org.bukkit.entity.LivingEntity actor,String id,int ticks,int amplifier){var service=effectService(id);return isEnabled()&&service!=null&&service.apply(actor,id,ticks,amplifier);}
    public final boolean ictHasCustomEffect(org.bukkit.entity.LivingEntity actor,String id){var service=effectService(id);return isEnabled()&&service!=null&&service.has(actor,id);}
    public abstract WorkstationController createController(BlockEntity entity, String station);
    public RecipeBook recipes() { return recipes; }
    public EffectProfiles effectProfiles() { return effectProfiles; }
    protected Set<String> additionalStations() { return Set.of(); }
    protected List<String> additionalRecipeDescriptions(String station) { return List.of(); }
    protected void additionalStatus(CommandSender sender) { }
    protected void registerNativeConsumption(java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> callback) {
        registerNativeConsumption(callback, callback);
    }
    protected void registerNativeConsumption(java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> callback,
                                             java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> nested) {
        if (nativeConsumption != null) throw new IllegalStateException("Native consumption already registered");
        nestedFood = consumptionCallback(nested);
        nativeConsumption = NativeConsumptionBridge.register(this, consumptionCallback(callback));
    }
    private java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> consumptionCallback(java.util.function.BiConsumer<org.bukkit.entity.LivingEntity, ItemStack> callback) {
        return (actor, food) -> {
            if (food.getType() == org.bukkit.Material.MILK_BUCKET) {
                effects().cure(actor);
                if (sharedCookeryEffects != null) sharedCookeryEffects.cure(actor);
            }
            callback.accept(actor, food);
        };
    }

    protected EffectProfiles.LegacySecondProfile legacySecondProfiles() { return (path, item, profile) -> false; }

    @Override
    public void onLoad() { installPack(); }

    @Override
    public void onEnable() {
        activation++;
        ict.minesunshineone.kaleidoscope.util.OwnedEntityCleanup.install(this);
        effectHud=new ict.minesunshineone.kaleidoscope.effect.EffectHud(this);
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
            public void quit(org.bukkit.event.player.PlayerQuitEvent event) { ItemDisplaySlots.forget(event.getPlayer().getUniqueId(), event.getPlayer()); }
            @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
            public void reload(net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent event){contentGeneration++;}
        }, this);
        recipes = new RecipeBook(this);
        effectProfiles = new EffectProfiles(this, legacySecondProfiles());
        sharedCookeryEffects = CookeryEffects.claim(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(recipes);
        CraftEngine.instance().packManager().registerConfigSectionParser(effectProfiles);
        BlockBehaviors.register(Key.of(namespace() + ":workstation"),
                (block, section) -> new WorkstationBehavior(block, this, section.getString("station", "")));
        registerCommands();
        getLogger().info("Registered CE recipe/effect parsers and workstation behavior; data loads through /ce reload all.");
    }
    protected void registerCommands() {Objects.requireNonNull(getCommand(commandName())).setTabCompleter(this);}

    @Override public void onDisable() {
        if(effectHud!=null)effectHud.close();
        if (nativeConsumption != null) nativeConsumption.close();
        if (sharedCookeryEffects != null) sharedCookeryEffects.close();
        ItemDisplaySlots.close(this);
    }

    protected boolean skipBundledPackEntry(Path pack,String entry)throws IOException {return false;}
    private void installPack() {
        Path root = getDataFolder().toPath().getParent().resolve("CraftEngine/resources/" + namespace()).toAbsolutePath().normalize();
        Path workstationFile = root.resolve("configuration/recipe/workstations.yml");
        boolean hadWorkstationFile = Files.exists(workstationFile);
        try (InputStream source = Objects.requireNonNull(getResource("pack.zip")); ZipInputStream zip = new ZipInputStream(source)) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root)) throw new IOException("Invalid content pack path");
                if (entry.isDirectory() || skipBundledPackEntry(root,entry.getName())) continue;
                Files.createDirectories(target.getParent());
                if (!Files.exists(target)) Files.copy(zip, target);
            }
            Path legacy = getDataFolder().toPath().resolve("recipes.yml");
            if (!hadWorkstationFile && Files.exists(legacy)) {
                try {
                    org.bukkit.configuration.file.YamlConfiguration old = ict.minesunshineone.kaleidoscope.util.CeYaml.load(Files.readString(legacy));
                    org.bukkit.configuration.ConfigurationSection entries = Objects.requireNonNull(old.getConfigurationSection("recipes"), "Legacy recipes section");
                    org.bukkit.configuration.file.YamlConfiguration converted = new org.bukkit.configuration.file.YamlConfiguration();
                    org.bukkit.configuration.ConfigurationSection section = converted.createSection(namespace() + ":recipes");
                    for (String id : entries.getKeys(false)) section.set(id.contains(":") ? id : namespace() + ":" + id, entries.getConfigurationSection(id).getValues(false));
                    Path backup = legacy.resolveSibling("recipes.pre-ce-migration.yml");
                    if (!Files.exists(backup)) Files.copy(legacy, backup);
                    converted.save(workstationFile.toFile());
                    getLogger().info("Migrated legacy recipes into CraftEngine configuration; preserved recipes.pre-ce-migration.yml.");
                } catch (Exception error) {
                    Files.deleteIfExists(workstationFile);
                    throw new IOException("Legacy recipes could not be migrated; original file preserved", error);
                }
            }
            Path compat = root.resolve("compat");
            if (getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null
                    && Files.isDirectory(compat)) {
                Path installedCompat = root.resolve("configuration/compat"); Files.createDirectories(installedCompat);
                try (var files = Files.list(compat)) {
                    for (Path file : files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".yml")).sorted().toList()) {
                        Path installed = installedCompat.resolve(file.getFileName());
                        if (!Files.exists(installed)) Files.copy(file, installed);
                    }
                }
            }
        } catch (IOException | NullPointerException error) {
            throw new IllegalStateException("Cannot install CraftEngine pack", error);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return executeCommand(sender,label,args);
    }
    protected boolean executeCommand(CommandSender sender,String label,String[] args) {
        if (args.length == 0) {
            sender.sendMessage("/" + label + " recipes [设备] [页码] | status | give <玩家> <物品ID> [数量] | reload");
            return true;
        }
        try {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "recipes" -> {
                    String station = args.length > 1 ? args[1] : "all";
                    int page = args.length > 2 ? Math.max(1, Integer.parseInt(args[2])) : 1;
                    List<String> list = new ArrayList<>(recipes.all().stream().filter(recipe -> station.equals("all") || recipe.station().equals(station))
                            .map(recipe -> recipe.station() + ": " + String.join(" + ", recipe.ingredients().stream().map(group -> String.join("/", group)).toList())
                                    + " → " + recipe.result() + " ×" + recipe.count()).toList());
                    list.addAll(additionalRecipeDescriptions(station));
                    sender.sendMessage("配方 " + station + " 第 " + page + "/" + Math.max(1, (list.size() + 5) / 6) + " 页");
                    list.stream().skip((long) (page - 1) * 6).limit(6).forEach(sender::sendMessage);
                }
                case "status" -> {
                    long items = CraftEngineItems.loadedItems().keySet().stream().filter(key -> key.namespace().equals(namespace())).count();
                    Set<String> missing = new TreeSet<>();
                    for (StationRecipe recipe : recipes.all()) {
                        if (Items.create(recipe.result(), 1) == null) missing.add(recipe.result());
                        for (Set<String> group : recipe.ingredients()) {
                            if (group.stream().noneMatch(id -> Items.create(id, 1) != null)) missing.add(String.join("|", group));
                        }
                    }
                    sender.sendMessage(getName() + ": CE物品=" + items + ", 通用设备配方=" + recipes.all().size() + ", 未解析引用=" + missing.size());
                    if (!missing.isEmpty()) sender.sendMessage(String.join(", ", missing));
                    Set<String> full=effects().fullySupportedIds();Set<String> partial=new HashSet<>(effects().supportedIds());partial.removeAll(full);
                    Set<String> unsupported = effectProfiles.unimplemented(full,partial);
                    sender.sendMessage("CE效果配置中未完整支持的自定义效果=" + unsupported.size());
                    if (!unsupported.isEmpty()) sender.sendMessage(String.join(", ", unsupported));
                    additionalStatus(sender);
                }
                case "reload" -> {
                    if (!admin(sender)) return true;
                    reloadConfig();
                    sender.sendMessage("插件设置已重载；设备配方和效果请执行 /ce reload all 重载");
                }
                case "give" -> {
                    if (!admin(sender)) return true;
                    if (args.length < 3) throw new IllegalArgumentException("用法：give <玩家> <物品ID> [数量]");
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) throw new IllegalArgumentException("玩家未在线");
                    String id = args[2].contains(":") ? args[2] : namespace() + ":" + args[2];
                    int count = args.length > 3 ? Integer.parseInt(args[3]) : 1;
                    if (count < 1 || count > 64) throw new IllegalArgumentException("数量必须为 1~64");
                    target.getScheduler().run(this, task -> {
                        ItemStack item = Items.create(id, count);
                        if (item == null) target.sendMessage("物品未注册：" + id);
                        else Items.give(target, item);
                    }, null);
                    sender.sendMessage("已提交发放：" + id + " ×" + count);
                }
                default -> sender.sendMessage("未知子命令");
            }
        } catch (IllegalArgumentException error) { sender.sendMessage(error.getMessage()); }
        return true;
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission(namespace() + ".admin")) return true;
        sender.sendMessage("没有管理员权限");
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return completeCommand(sender,args);
    }
    protected List<String> completeCommand(CommandSender sender,String[] args) {
        if (args.length == 1) return List.of("recipes", "status", "give", "reload").stream().filter(s -> s.startsWith(args[0])).toList();
        if (args.length == 2 && args[0].equals("recipes")) return java.util.stream.Stream.concat(recipes.all().stream().map(StationRecipe::station), additionalStations().stream()).distinct().toList();
        if (args.length == 3 && args[0].equals("give")) return CraftEngineItems.loadedItems().keySet().stream()
                .filter(key -> key.namespace().equals(namespace())).map(Key::asString).filter(id -> id.startsWith(args[2])).toList();
        return List.of();
    }
}
