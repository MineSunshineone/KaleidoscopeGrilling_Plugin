package ict.minesunshineone.grilling.plugin;

import ict.minesunshineone.grilling.api.GrillAutomationApi;
import ict.minesunshineone.grilling.api.OilPressApi;
import ict.minesunshineone.grilling.block.behavior.AdvancedRackBehavior;
import ict.minesunshineone.grilling.block.behavior.GrillBehavior;
import ict.minesunshineone.grilling.block.behavior.GrillingCropBehavior;
import ict.minesunshineone.grilling.block.behavior.GrillingShapes;
import ict.minesunshineone.grilling.block.behavior.NativeOilBlockBehavior;
import ict.minesunshineone.grilling.block.behavior.OilApplianceBehavior;
import ict.minesunshineone.grilling.block.behavior.OilPotBehavior;
import ict.minesunshineone.grilling.block.behavior.PepperLeavesBehavior;
import ict.minesunshineone.grilling.block.behavior.PepperLogBehavior;
import ict.minesunshineone.grilling.block.behavior.PepperSaplingBehavior;
import ict.minesunshineone.grilling.block.behavior.SeasoningBottleBehavior;
import ict.minesunshineone.grilling.block.behavior.SkewerBookBehavior;
import ict.minesunshineone.grilling.block.behavior.SkewerPlateBehavior;
import ict.minesunshineone.grilling.block.entity.BookSupportPhysics;
import ict.minesunshineone.grilling.block.entity.GrillController;
import ict.minesunshineone.grilling.block.entity.OilPotController;
import ict.minesunshineone.grilling.block.entity.OilPressController;
import ict.minesunshineone.grilling.block.entity.VatController;
import ict.minesunshineone.grilling.block.entity.render.GrillAmbience;
import ict.minesunshineone.grilling.block.entity.render.NativeOilParticles;
import ict.minesunshineone.grilling.compat.CookeryIntegration;
import ict.minesunshineone.grilling.compat.CookeryVinegar;
import ict.minesunshineone.grilling.crop.GrassSeedDrops;
import ict.minesunshineone.grilling.crop.GrassSeedLoot;
import ict.minesunshineone.grilling.crop.NativeTreeCapture;
import ict.minesunshineone.grilling.crop.PlantNeighborhoods;
import ict.minesunshineone.grilling.effect.GrillingEffects;
import ict.minesunshineone.grilling.fluid.NativeOilWorld;
import ict.minesunshineone.grilling.item.AdvancedRackItemBehavior;
import ict.minesunshineone.grilling.item.AdvancedRackListener;
import ict.minesunshineone.grilling.item.AdvancedRackShortcuts;
import ict.minesunshineone.grilling.item.GrillActions;
import ict.minesunshineone.grilling.item.GrillingAdvancements;
import ict.minesunshineone.grilling.item.GrillingFoodTooltips;
import ict.minesunshineone.grilling.item.GrillingListener;
import ict.minesunshineone.grilling.item.HotFoodBadgeClock;
import ict.minesunshineone.grilling.item.HotFoodConsumption;
import ict.minesunshineone.grilling.item.HotFoodMaintenance;
import ict.minesunshineone.grilling.item.KnifeSources;
import ict.minesunshineone.grilling.item.MachineHud;
import ict.minesunshineone.grilling.item.NativeOilBucketBehavior;
import ict.minesunshineone.grilling.item.OilApplianceItemBehavior;
import ict.minesunshineone.grilling.item.OilApplianceListener;
import ict.minesunshineone.grilling.item.OilDispenser;
import ict.minesunshineone.grilling.item.OilPotListener;
import ict.minesunshineone.grilling.item.OilResidueBehavior;
import ict.minesunshineone.grilling.item.SeasoningItemBehavior;
import ict.minesunshineone.grilling.item.SeasoningListener;
import ict.minesunshineone.grilling.item.SeasoningUse;
import ict.minesunshineone.grilling.item.SkewerBookTooltips;
import ict.minesunshineone.grilling.item.SkewerBookUse;
import ict.minesunshineone.grilling.item.SkewerEating;
import ict.minesunshineone.grilling.item.SkewerPlateEating;
import ict.minesunshineone.grilling.item.SkewerPlateItemBehavior;
import ict.minesunshineone.grilling.item.SkewerPlateListener;
import ict.minesunshineone.grilling.item.SweetPotatoPowder;
import ict.minesunshineone.grilling.item.WeddingCandy;
import ict.minesunshineone.grilling.recipe.AdvancedRackItems;
import ict.minesunshineone.grilling.recipe.AdvancedRackMigration;
import ict.minesunshineone.grilling.recipe.ApplianceMigration;
import ict.minesunshineone.grilling.recipe.BowlFoodMigration;
import ict.minesunshineone.grilling.recipe.ClearSeasoningCrafting;
import ict.minesunshineone.grilling.recipe.ClearSeasoningMigration;
import ict.minesunshineone.grilling.recipe.ColdHouttuyniaRecipe;
import ict.minesunshineone.grilling.recipe.OilPressToolMigration;
import ict.minesunshineone.grilling.recipe.OilProfiles;
import ict.minesunshineone.grilling.recipe.SeasoningIngredients;
import ict.minesunshineone.grilling.recipe.SkewerBookRecipe;
import ict.minesunshineone.grilling.recipe.SkewerRecipes;
import ict.minesunshineone.grilling.recipe.SkewerVisualMigration;
import ict.minesunshineone.grilling.recipe.SkewerVisuals;
import ict.minesunshineone.grilling.recipe.VatFluids;
import ict.minesunshineone.grilling.worldgen.FortressWartReplacement;
import ict.minesunshineone.grilling.worldgen.PepperWorldgen;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import net.kaleidoscope.lib.block.NativeShapeUnload;
import net.kaleidoscope.lib.block.WorkstationController;
import net.kaleidoscope.lib.consumption.ConsumptionGuards;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.util.DeferredItemReturns;
import net.kyori.adventure.text.Component;
import net.momirealms.craftengine.bukkit.item.behavior.FurnitureItemBehavior;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureBehaviors;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.loot.function.LootFunctions;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.plugin.config.template.argument.TemplateArguments;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;

public final class KaleidoscopeGrillingPlugin extends AddonPlugin {
    private WeddingCandy weddingCandy;
    private GrillingAdvancements advancements;
    private BookSupportPhysics bookSupport;
    private GrillingEffects effects;
    private KnifeSources knifeSources;
    private GrassSeedDrops grassSeedDrops;
    private FortressWartReplacement fortressWart;
    private NativeOilWorld worldOils;
    private NativeOilParticles oilParticles;
    private SkewerRecipes skewers;
    private SkewerEating skewerEating;
    private volatile SkewerBookTooltips bookTooltips;
    private GrillingFoodTooltips foodTooltips;
    private NativeShapeUnload shapeUnload;
    private GrillAmbience grillAmbience;
    private SkewerVisuals skewerVisuals;
    private ColdHouttuyniaRecipe coldHouttuynia;
    private SeasoningIngredients seasonings;
    private OilProfiles oils;
    private VatFluids vatFluids;
    private CookeryIntegration cookery;
    private HotFoodConsumption hotFood;
    private SeasoningUse seasoningUse;
    private GrillActions grillActions;
    private DeferredItemReturns foodReturns;
    private volatile HotFoodMaintenance hotFoodStorage;
    private GrillingShapes grillingShapes;
    private PepperWorldgen pepperWorldgen;
    private PlantNeighborhoods plantNeighborhoods;
    private NativeTreeCapture.Guard treeCaptures;
    private SkewerPlateEating plateEating;
    private SweetPotatoPowder sweetPotatoPowder;
    private AutoCloseable bookRemainders;
    private AdvancedRackItems rackItems;
    private AdvancedRackShortcuts rackShortcuts;

    public WeddingCandy weddingCandy() {
        return this.weddingCandy;
    }

    public GrillingAdvancements advancements() {
        return this.advancements;
    }

    public BookSupportPhysics bookSupport() {
        return this.bookSupport;
    }

    public KnifeSources knifeSources() {
        return this.knifeSources;
    }

    public boolean worldOilsReady() {
        return this.worldOils != null && this.worldOils.ready();
    }

    public boolean worldOilsRecovering() {
        return this.worldOils != null && this.worldOils.recovering();
    }

    public NativeOilParticles oilParticles() {
        return this.oilParticles;
    }

    public SkewerBookTooltips bookTooltips() {
        return this.bookTooltips;
    }

    public HotFoodBadgeClock itemClock(net.momirealms.craftengine.core.entity.player.Player player) {
        return this.hotFoodStorage == null ? null : this.hotFoodStorage.itemClock(player);
    }

    public SkewerEating skewerEating() {
        return this.skewerEating;
    }

    public GrillAmbience grillAmbience() {
        return this.grillAmbience;
    }

    public SkewerVisuals skewerVisuals() {
        return this.skewerVisuals;
    }

    public VatFluids vatFluids() {
        return this.vatFluids;
    }

    public SeasoningUse seasoningUse() {
        return this.seasoningUse;
    }

    public GrillActions grillActions() {
        return this.grillActions;
    }

    public DeferredItemReturns foodReturns() {
        return this.foodReturns;
    }

    public PlantNeighborhoods plantNeighborhoods() {
        return this.plantNeighborhoods;
    }

    public NativeTreeCapture.Guard treeCaptures() {
        return this.treeCaptures;
    }

    public AdvancedRackItems rackItems() {
        return this.rackItems;
    }

    public AdvancedRackShortcuts rackShortcuts() {
        return this.rackShortcuts;
    }

    public boolean cookeryTable(ImmutableBlockState state) {
        return this.cookery != null && this.cookery.table(state);
    }

    public OilProfiles oils() {
        return this.oils;
    }

    public SeasoningIngredients seasonings() {
        return this.seasonings;
    }

    public SkewerRecipes skewers() {
        return this.skewers;
    }

    @Override
    public GrillingEffects effects() {
        return this.effects;
    }

    public MachineHud machineHud() {
        return this.hotFoodStorage == null ? null : this.hotFoodStorage.machineHud();
    }

    private ItemStack handleItemFinishReplacement(LivingEntity actor, ItemStack stack) {
        if (!isEnabled() || this.sweetPotatoPowder == null || this.seasoningUse == null || this.plateEating == null) {
            return null;
        }
        ItemStack result = this.sweetPotatoPowder.finish(actor, stack);
        if (result == null) {
            result = this.seasoningUse.finish(actor, stack);
        }
        return result == null ? this.plateEating.finish(actor, stack) : result;
    }

    private static AutoCloseable installBookRemainders(Function<Object, Object> handler) {
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.recipe.compat.NativeSkewerBookRemainderCompat");
            Constructor<?> ctor = compat.getConstructor(Function.class);
            return (AutoCloseable) ctor.newInstance(handler);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot install NativeSkewerBookRemainderCompat", error);
        }
    }

    private static void ensurePepperTypesRegistered() {
        try {
            Class<?> compat = Class.forName("ict.minesunshineone.grilling.worldgen.compat.NativePepperTypes");
            Method register = compat.getMethod("register");
            register.invoke(null);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot register native pepper worldgen types", error);
        }
    }

    @Override
    protected boolean executeCommand(CommandSender sender, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("grill")) {
            if (args.length != 2 || (!args[1].equalsIgnoreCase("unlock") && !args[1].equalsIgnoreCase("unlockall"))) {
                sender.sendMessage("/" + label + " grill unlock|unlockall");
                return true;
            }
            if (args[1].equalsIgnoreCase("unlockall")) {
                if (!sender.hasPermission("kaleidoscope_grilling.admin")) {
                    sender.sendMessage("你没有执行此命令的权限");
                    return true;
                }
                GrillAutomationApi.forceUnlockAll().thenAccept(count -> {
                    if (!isEnabled()) {
                        return;
                    }
                    Component message = Component.translatable("command.kaleidoscope_grilling.grill.unlock_all", Component.text(count));
                    if (sender instanceof Player player) {
                        player.getScheduler().run(this, task -> player.sendMessage(message), null);
                    } else {
                        sender.sendMessage("已解除 " + count + " 个烧烤架的自动化占用");
                    }
                });
                return true;
            }
            if (!(sender instanceof Player player)) {
                sender.sendMessage("该命令需要玩家执行");
                return true;
            }
            player.getScheduler().run(this, task -> {
                RayTraceResult hit = player.rayTraceBlocks(6, FluidCollisionMode.NEVER);
                Block block = hit == null ? null : hit.getHitBlock();
                String key = "not_found";
                if (block != null) {
                    Location at = block.getLocation();
                    Location origin = player.getLocation();
                    GrillController original = OilPressApi.controller(at, GrillController.class);
                    GrillAutomationApi.Snapshot snapshot = GrillAutomationApi.snapshot(at);
                    if (snapshot != null
                            && BukkitCraftEngine.instance().antiGriefProvider().test(player, Flag.INTERACT, at)
                            && Bukkit.isOwnedByCurrentRegion(player)
                            && player.isValid()
                            && origin.equals(player.getLocation())
                            && OilPressApi.controller(at, GrillController.class) == original) {
                        key = GrillAutomationApi.forceUnlock(at) ? "unlocked" : "not_locked";
                    }
                }
                player.sendActionBar(Component.translatable("command.kaleidoscope_grilling.grill." + key));
            }, null);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("hud")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("该命令需要玩家执行");
                return true;
            }
            if (args.length != 2 || (!args[1].equalsIgnoreCase("on") && !args[1].equalsIgnoreCase("off"))) {
                sender.sendMessage("/" + label + " hud <on|off>");
                return true;
            }
            boolean enabled = args[1].equalsIgnoreCase("on");
            player.getScheduler().run(this, task -> {
                MachineHud hud = machineHud();
                if (hud != null) {
                    hud.enabled(player, enabled);
                    player.sendMessage(Component.translatable("hud.kaleidoscope_grilling.ce." + (enabled ? "enabled" : "disabled")));
                }
            }, null);
            return true;
        }
        boolean result = super.executeCommand(sender, label, args);
        if (args.length == 0) {
            sender.sendMessage("/" + label + " hud <on|off>");
        }
        return result;
    }

    @Override
    protected List<String> completeCommand(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return Stream.concat(super.completeCommand(sender, args).stream(), Stream.of("hud", "grill"))
                    .filter(value -> value.startsWith(args[0]))
                    .distinct()
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("grill")) {
            return List.of("unlock", "unlockall").stream().filter(value -> value.startsWith(args[1])).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("hud")) {
            return List.of("on", "off").stream().filter(value -> value.startsWith(args[1])).toList();
        }
        return super.completeCommand(sender, args);
    }

    @Override
    protected void additionalStatus(CommandSender sender) {
        sender.sendMessage("麻木已接状态/时长/图标；原版客户端的24像素准星环移尚未还原，按部分支持统计");
        if (this.worldOils != null) {
            sender.sendMessage("油液原生状态就绪=" + this.worldOils.ready()
                    + ", 推动/运动/坠落/物品浮力/呼吸/游泳状态/寻路处理就绪=" + this.worldOils.entityPhysicsReady()
                    + "；下潜输入/玩家预测仍未完成");
        }
        if (this.pepperWorldgen != null) {
            sender.sendMessage("花椒森林生成配置=" + this.pepperWorldgen.profileCount()
                    + ", 原生植被阶段就绪=" + this.pepperWorldgen.generationReady());
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        ensurePepperTypesRegistered();
        TemplateArguments.register(Key.of("kaleidoscope_grilling:tavern_enabled"),
                section -> (node, arguments) -> getServer().getPluginManager().isPluginEnabled("KaleidoscopeTavernPlugin"));
        // AIR makes the kitchen's conditional parser skip this recipe without stopping other recipes.
        TemplateArguments.register(Key.of("kaleidoscope_grilling:tavern_vinegar"),
                section -> (node, arguments) -> getServer().getPluginManager().isPluginEnabled("KaleidoscopeTavernPlugin")
                        ? "kaleidoscope_tavern:vinegar|kaleidoscope_grilling:vinegar_ingredient"
                        : "minecraft:air");
        ConsumptionGuards.register(namespace(), getName());
        ClearSeasoningCrafting.register(this);
        Path packRoot = getDataFolder().toPath().getParent().resolve("CraftEngine/resources/" + namespace());
        try {
            if (OilPressToolMigration.apply(getDataFolder().toPath().resolve("config.yml"))) {
                reloadConfig();
                getLogger().info("Updated default press tools to source item tag; original configuration bytes backed up.");
            }
            int clearRecipes = ClearSeasoningMigration.apply(packRoot, getResource("pack.zip"));
            if (clearRecipes > 0) {
                getLogger().info("Updated " + clearRecipes + " canonical legacy recipes; original bytes backed up.");
            }
            int cold = ApplianceMigration.restoreSourceColdHouttuynia(packRoot, getResource("pack.zip"));
            if (cold > 0) {
                getLogger().info("Restored four-slot cold houttuynia without a bowl remainder: " + cold + " stock files updated.");
            }
            int migrated = BowlFoodMigration.apply(packRoot);
            if (migrated > 0) {
                getLogger().info("Updated bowl rules in " + migrated + " CE files; original bytes preserved in .pre-bowl-fix backups.");
            }
            int racks = AdvancedRackMigration.apply(packRoot);
            if (racks > 0) {
                getLogger().info("Updated advanced rack placement; old GUI furniture and byte-exact backup retained.");
            }
            int threading = ApplianceMigration.threading(packRoot, getResource("migrations/threading_legacy.yml"));
            if (threading > 0) {
                getLogger().info("Removed " + threading + " canonical prototype workbench skewers; offhand/recipe-book production and original configuration backups retained.");
            }
            int cooking = ApplianceMigration.cooking(packRoot, getResource("migrations/cooking_legacy.yml"));
            if (cooking > 0) {
                getLogger().info("Removed " + cooking + " canonical prototype cooking definitions; source exact/fuzzy recipes installed and original bytes backed up.");
            }
            int stockpotBuckets = ApplianceMigration.sourceStockpotBuckets(packRoot, getResource("pack.zip"));
            if (stockpotBuckets > 0) {
                getLogger().info("Updated " + stockpotBuckets + " default source stockpot configurations to bucket IDs; original bytes backed up.");
            }
            int appliances = ApplianceMigration.apply(packRoot, getResource("pack.zip"));
            int models = SkewerVisualMigration.apply(packRoot, getResource("pack.zip"));
            if (models > 0) {
                getLogger().info("Upgraded " + models + " source skewer model nodes; preserved pre-skewer-models backups.");
            }
            if (appliances > 0) {
                getLogger().info("Updated legacy grill/native appliance definitions; original configuration backup retained.");
            }
            int guards = ConsumptionGuards.apply(packRoot, Set.of(namespace()), namespace());
            if (guards > 0) {
                getLogger().info("Protected " + guards + " Java-backed consumables with CE provider guards; original files backed up.");
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot migrate Grilling configuration; original files or backups preserved", error);
        }
        if (!getServer().getWorlds().isEmpty()) {
            throw new IllegalStateException("Native oil registration requires a cold server start before worlds load");
        }
        this.worldOils = NativeOilWorld.register();
        if (getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null) {
            // Attach before CE can deserialize kitchen blocks, so supplemental saved data is never discarded.
            this.cookery = new CookeryIntegration(this);
            this.cookery.installHooks();
        }
    }

    @Override
    public String namespace() {
        return "kaleidoscope_grilling";
    }

    @Override
    public String commandName() {
        return "kg";
    }

    @Override
    protected void registerCommands() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(commandName(), "烟火配方与管理", List.of("kgrilling"), new BasicCommand() {
                @Override
                public void execute(CommandSourceStack source, String[] args) {
                    executeCommand(source.getSender(), commandName(), args);
                }

                @Override
                public Collection<String> suggest(CommandSourceStack source, String[] args) {
                    return completeCommand(source.getSender(), args.length == 0 ? new String[]{""} : args);
                }
            });
            event.registrar().register("kgrack", "选择附近高级厨具架的仓格并借还物品", new BasicCommand() {
                @Override
                public void execute(CommandSourceStack source, String[] args) {
                    if (source.getSender() instanceof Player player && KaleidoscopeGrillingPlugin.this.rackShortcuts != null) {
                        KaleidoscopeGrillingPlugin.this.rackShortcuts.openNearest(player);
                    } else {
                        source.getSender().sendMessage("该命令需要玩家执行");
                    }
                }
            });
        });
    }

    @Override
    public WorkstationController createController(BlockEntity entity, String station) {
        return switch (station) {
            case "grill" -> new GrillController(entity, this);
            case "oil_press" -> new OilPressController(entity, this);
            case "big_vat" -> new VatController(entity, this);
            default -> new WorkstationController(entity, this, station);
        };
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.grassSeedDrops = new GrassSeedDrops();
        getServer().getPluginManager().registerEvents(this.grassSeedDrops, this);
        getServer().getPluginManager().registerEvents(new CookeryVinegar(this), this);
        this.sweetPotatoPowder = new SweetPotatoPowder(this);
        getServer().getPluginManager().registerEvents(this.sweetPotatoPowder, this);
        this.knifeSources = new KnifeSources(this);
        this.fortressWart = new FortressWartReplacement(this);
        this.oilParticles = new NativeOilParticles(this);
        getServer().getPluginManager().registerEvents(this.oilParticles, this);
        this.worldOils.installEntityPhysics(getClass().getClassLoader());
        getServer().getPluginManager().registerEvents(this.worldOils, this);
        getServer().getPluginManager().registerEvents(new OilDispenser(this), this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:world_oil"), (block, section) -> {
            Key bucket = section.getNonNullIdentifier("bucket");
            return new NativeOilBlockBehavior(block, () -> Item.byId(bucket), this);
        });
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:world_oil_bucket"), (pack, path, id, section) ->
                new NativeOilBucketBehavior(section.getNonNullIdentifier("block"), this::worldOilsReady, this.worldOils));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:oil_residue"), (pack, path, id, section) ->
                new OilResidueBehavior(() -> isEnabled() && !CraftEngine.instance().isReloading()));
        this.effects = new GrillingEffects(this);
        this.effects.start();
        this.advancements = new GrillingAdvancements(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.advancements);
        this.weddingCandy = new WeddingCandy(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.weddingCandy);
        this.rackShortcuts = new AdvancedRackShortcuts(this);
        getServer().getPluginManager().registerEvents(this.rackShortcuts, this);
        this.rackItems = new AdvancedRackItems(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.rackItems);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:advanced_rack"), (block, section) -> new AdvancedRackBehavior(block, this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:advanced_rack"), (pack, path, id, section) -> new AdvancedRackItemBehavior(this));
        this.grillAmbience = new GrillAmbience(this);
        getServer().getPluginManager().registerEvents(this.grillAmbience, this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:grill"), (block, section) -> new GrillBehavior(block, this, section));
        this.grillingShapes = new GrillingShapes();
        getServer().getPluginManager().registerEvents(this.grillingShapes, this);
        this.shapeUnload = new NativeShapeUnload(this.grillingShapes::close, this.worldOils::unload);
        getServer().getPluginManager().registerEvents(new AdvancedRackListener(this), this);
        this.pepperWorldgen = new PepperWorldgen(this, this.fortressWart::decoration);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.pepperWorldgen);
        getServer().getPluginManager().registerEvents(this.pepperWorldgen, this);
        this.pepperWorldgen.install();
        this.plantNeighborhoods = new PlantNeighborhoods(this);
        this.bookSupport = new BookSupportPhysics(this);
        getServer().getPluginManager().registerEvents(this.bookSupport, this);
        this.treeCaptures = new NativeTreeCapture.Guard(this);
        getServer().getPluginManager().registerEvents(this.treeCaptures, this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:crop"), (block, section) -> new GrillingCropBehavior(block, section, this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_sapling"), (block, section) -> new PepperSaplingBehavior(block, section, this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_log"), (block, section) -> new PepperLogBehavior(block));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_leaves"), (block, section) -> new PepperLeavesBehavior(block, this));
        LootFunctions.register(Key.of("kaleidoscope_grilling:grass_seed"),
                section -> new GrassSeedLoot(section.getFloat("chance", 0.125f)));
        this.skewers = new SkewerRecipes(this);
        this.skewerVisuals = new SkewerVisuals(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.skewerVisuals);
        this.coldHouttuynia = new ColdHouttuyniaRecipe(this);
        SkewerBookRecipe.register(this);
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:skewer_book"), (pack, path, id, section) ->
                new SkewerBookUse(this, FurnitureItemBehavior.FACTORY.create(pack, path, id, section)));
        FurnitureBehaviors.register(Key.of("kaleidoscope_grilling:skewer_book"),
                (definition, section) -> new SkewerBookBehavior(definition, this));
        this.seasonings = new SeasoningIngredients(this);
        this.oils = new OilProfiles(this);
        this.vatFluids = new VatFluids(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.vatFluids);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:oil_appliance"), (block, section) ->
                new OilApplianceBehavior(block, this, section.getNonEmptyString("station")));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:oil_appliance"), (pack, path, id, section) ->
                new OilApplianceItemBehavior(section.getNonNullIdentifier("block"), this));
        getServer().getPluginManager().registerEvents(new OilApplianceListener(this), this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.skewers);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.seasonings);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.oils);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:oil_pot"), (block, section) -> new OilPotBehavior(block, this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:skewer_plate"), (block, section) -> new SkewerPlateBehavior(block, this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:skewer_plate"), (pack, path, id, section) ->
                new SkewerPlateItemBehavior(this, section.getBoolean("packed", true)));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:seasoning_bottle"), (block, section) -> new SeasoningBottleBehavior(block, this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:seasoning_bottle"), (pack, path, id, section) ->
                new SeasoningItemBehavior(section.getNonNullIdentifier("block"), section.getBoolean("pending", false)));
        SeasoningListener seasoningListener = new SeasoningListener(this);
        getServer().getPluginManager().registerEvents(seasoningListener, this);
        OilPotListener oilListener = new OilPotListener(this);
        getServer().getPluginManager().registerEvents(oilListener, this);
        for (Player player : getServer().getOnlinePlayers()) {
            player.getScheduler().run(this, task -> oilListener.hydrate(player), null);
            player.getScheduler().run(this, task -> seasoningListener.hydrate(player), null);
        }
        this.foodReturns = new DeferredItemReturns(this, getDataFolder().toPath().resolve("pending-food-containers-v1.tsv"));
        GrillingListener listener = new GrillingListener(this);
        getServer().getPluginManager().registerEvents(listener, this);
        this.skewerEating = new SkewerEating(this, listener);
        getServer().getPluginManager().registerEvents(this.skewerEating, this);
        CraftEngine.instance().packManager().registerConfigSectionParser(this.skewerEating);
        this.bookTooltips = new SkewerBookTooltips(this);
        this.foodTooltips = new GrillingFoodTooltips(this);
        this.seasoningUse = new SeasoningUse(this);
        this.hotFood = new HotFoodConsumption(this, listener::foodEffects);
        registerConsumption(this.hotFood::nonPlayerFinished, listener::foodEffects);
        this.plateEating = new SkewerPlateEating(this, this.hotFood);
        ConsumptionService.instance().registerReplacement(this, this::handleItemFinishReplacement);
        this.hotFood.install();
        this.grillActions = new GrillActions(this);
        this.hotFoodStorage = new HotFoodMaintenance(this);
        this.hotFoodStorage.install();
        this.bookRemainders = installBookRemainders(stack -> SkewerBookRecipe.nativeRemainder(this, stack));
        SkewerPlateListener plateListener = new SkewerPlateListener(this);
        getServer().getPluginManager().registerEvents(plateListener, this);
        for (Player player : getServer().getOnlinePlayers()) {
            player.getScheduler().run(this, task -> plateListener.hydrate(player), null);
        }
        if (getServer().getPluginManager().isPluginEnabled("KaleidoscopeCookeryPlugin")) {
            if (this.cookery == null) {
                this.cookery = new CookeryIntegration(this);
            }
            this.cookery.installHooks();
            this.cookery.activate();
        }
        if (!this.effects.cursedSkewerSupported()) {
            getLogger().warning("Grilling server datapack is missing; ordinary_skewer consumption is blocked until the supplied datapack is installed and the server restarted.");
        }
    }

    @Override
    public void onDisable() {
        try (AutoCloseable effectSystems = this.effects;
             AutoCloseable knifeDrops = this.knifeSources;
             AutoCloseable seeds = this.grassSeedDrops;
             AutoCloseable fortress = this.fortressWart;
             AutoCloseable unload = this.shapeUnload;
             AutoCloseable nativeOilWorld = this.worldOils;
             AutoCloseable kitchen = this.cookery;
             AutoCloseable nativeFood = this.hotFood;
             AutoCloseable storage = this.hotFoodStorage;
             AutoCloseable seasoningSounds = this.seasoningUse;
             AutoCloseable actions = this.grillActions;
             AutoCloseable nativeBook = this.bookRemainders;
             AutoCloseable cold = this.coldHouttuynia;
             AutoCloseable shapes = this.grillingShapes;
             AutoCloseable forest = this.pepperWorldgen;
             AutoCloseable shortcuts = this.rackShortcuts;
             AutoCloseable ambience = this.grillAmbience;
             AutoCloseable oilDisplay = this.oilParticles;
             AutoCloseable bites = this.skewerEating;
             AutoCloseable plantReads = this.plantNeighborhoods;
             AutoCloseable treeProposals = this.treeCaptures;
             AutoCloseable candyEvent = this.weddingCandy;
             AutoCloseable nativeProgress = this.advancements;
             AutoCloseable bookPhysics = this.bookSupport;
             AutoCloseable recipePreviews = this.bookTooltips;
             AutoCloseable foodHints = this.foodTooltips) {
            // Closing every registered scope must continue if an earlier native reset fails.
        } catch (Exception error) {
            getLogger().log(java.util.logging.Level.WARNING, "Failed to close one or more Grilling hooks", error);
        } finally {
            try {
                try {
                    GrillAutomationApi.clearTracking();
                } finally {
                    OilPotController.clearPlacements();
                }
            } finally {
                super.onDisable();
            }
        }
    }
}
