package ict.minesunshineone.grilling.plugin;

import ict.minesunshineone.kaleidoscope.plugin.AddonPlugin;
import ict.minesunshineone.kaleidoscope.block.entity.WorkstationController;
import ict.minesunshineone.grilling.block.entity.GrillController;
import ict.minesunshineone.grilling.block.entity.OilPressController;
import ict.minesunshineone.grilling.block.entity.VatController;
import ict.minesunshineone.grilling.item.GrillingListener;
import ict.minesunshineone.grilling.item.SkewerEating;
import ict.minesunshineone.grilling.recipe.SkewerRecipes;
import ict.minesunshineone.grilling.recipe.SeasoningIngredients;
import ict.minesunshineone.grilling.item.SeasoningListener;
import ict.minesunshineone.grilling.item.SeasoningItemBehavior;
import ict.minesunshineone.grilling.block.behavior.SeasoningBottleBehavior;
import ict.minesunshineone.grilling.block.behavior.OilPotBehavior;
import ict.minesunshineone.grilling.item.OilPotListener;
import ict.minesunshineone.grilling.recipe.OilProfiles;
import ict.minesunshineone.grilling.compat.CookeryIntegration;
import ict.minesunshineone.grilling.item.HotFoodConsumption;
import ict.minesunshineone.grilling.item.HotFoodMaintenance;
import ict.minesunshineone.grilling.item.SkewerPlateEating;
import ict.minesunshineone.grilling.item.SkewerPlateItemBehavior;
import ict.minesunshineone.grilling.item.SkewerPlateListener;
import ict.minesunshineone.grilling.block.behavior.SkewerPlateBehavior;
import net.momirealms.craftengine.core.block.behavior.BlockBehaviors;
import net.momirealms.craftengine.core.item.behavior.ItemBehaviors;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.plugin.context.*;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import ict.minesunshineone.grilling.effect.GrillingEffects;
import net.momirealms.craftengine.core.block.entity.BlockEntity;

public final class KaleidoscopeGrillingPlugin extends AddonPlugin implements java.util.function.Function<String, Object> {
    @Override public Object apply(String name) {
        if (!"ictClearHeavyMetalPoisoning".equals(name) || !isEnabled() || effects == null) return null;
        java.util.function.Consumer<org.bukkit.entity.LivingEntity> clear = effects::clearHeavyMetalPoisoning;
        return clear;
    }
    private ict.minesunshineone.grilling.item.WeddingCandy weddingCandy;
    public ict.minesunshineone.grilling.item.WeddingCandy weddingCandy(){return weddingCandy;}
    private ict.minesunshineone.grilling.item.GrillingAdvancements advancements;
    public ict.minesunshineone.grilling.item.GrillingAdvancements advancements(){return advancements;}
    private ict.minesunshineone.grilling.block.entity.BookSupportPhysics bookSupport;
    public ict.minesunshineone.grilling.block.entity.BookSupportPhysics bookSupport(){return bookSupport;}
    private GrillingEffects effects;
    private ict.minesunshineone.grilling.item.KnifeSources knifeSources;
    private ict.minesunshineone.grilling.crop.GrassSeedDrops grassSeedDrops;
    public ict.minesunshineone.grilling.item.KnifeSources knifeSources(){return knifeSources;}
    private ict.minesunshineone.grilling.worldgen.FortressWartReplacement fortressWart;
    private ict.minesunshineone.grilling.fluid.NativeOilWorld worldOils;
    public boolean worldOilsReady(){return worldOils!=null&&worldOils.ready();}
    public boolean worldOilsRecovering(){return worldOils!=null&&worldOils.recovering();}
    private ict.minesunshineone.grilling.block.entity.render.NativeOilParticles oilParticles;
    public ict.minesunshineone.grilling.block.entity.render.NativeOilParticles oilParticles(){return oilParticles;}
    private SkewerRecipes skewers;
    private SkewerEating skewerEating;
    private volatile ict.minesunshineone.grilling.item.SkewerBookTooltips bookTooltips;
    private ict.minesunshineone.grilling.item.GrillingFoodTooltips foodTooltips;
    public ict.minesunshineone.grilling.item.SkewerBookTooltips bookTooltips(){return bookTooltips;}
    public ict.minesunshineone.grilling.item.HotFoodBadgeClock itemClock(net.momirealms.craftengine.core.entity.player.Player player){return hotFoodStorage==null?null:hotFoodStorage.itemClock(player);}
    private ict.minesunshineone.kaleidoscope.block.NativeShapeUnload shapeUnload;
    public SkewerEating skewerEating(){return skewerEating;}
    private ict.minesunshineone.grilling.block.entity.render.GrillAmbience grillAmbience;
    public ict.minesunshineone.grilling.block.entity.render.GrillAmbience grillAmbience(){return grillAmbience;}
    private ict.minesunshineone.grilling.recipe.SkewerVisuals skewerVisuals;
    public ict.minesunshineone.grilling.recipe.SkewerVisuals skewerVisuals(){return skewerVisuals;}
    private ict.minesunshineone.grilling.recipe.ColdHouttuyniaRecipe coldHouttuynia;
    private SeasoningIngredients seasonings;
    private OilProfiles oils;
    private ict.minesunshineone.grilling.recipe.VatFluids vatFluids;
    public ict.minesunshineone.grilling.recipe.VatFluids vatFluids() { return vatFluids; }
    private CookeryIntegration cookery;
    private HotFoodConsumption hotFood;
    private ict.minesunshineone.grilling.item.SeasoningUse seasoningUse;
    public ict.minesunshineone.grilling.item.SeasoningUse seasoningUse(){return seasoningUse;}
    private ict.minesunshineone.grilling.item.GrillActions grillActions;
    public ict.minesunshineone.grilling.item.GrillActions grillActions(){return grillActions;}
    private ict.minesunshineone.kaleidoscope.util.DeferredItemReturns foodReturns;
    public ict.minesunshineone.kaleidoscope.util.DeferredItemReturns foodReturns(){return foodReturns;}
    private volatile HotFoodMaintenance hotFoodStorage;
    private ict.minesunshineone.grilling.block.behavior.GrillingShapes grillingShapes;
    private ict.minesunshineone.grilling.worldgen.PepperWorldgen pepperWorldgen;
    private ict.minesunshineone.grilling.crop.PlantNeighborhoods plantNeighborhoods;
    public ict.minesunshineone.grilling.crop.PlantNeighborhoods plantNeighborhoods(){return plantNeighborhoods;}
    private ict.minesunshineone.grilling.crop.NativeTreeCapture.Guard treeCaptures;
    public ict.minesunshineone.grilling.crop.NativeTreeCapture.Guard treeCaptures(){return treeCaptures;}
    private SkewerPlateEating plateEating;
    private ict.minesunshineone.grilling.item.SweetPotatoPowder sweetPotatoPowder;
    private ict.minesunshineone.grilling.item.GrillingItemFinishBridge itemFinish;
    private ict.minesunshineone.grilling.recipe.NativeSkewerBookRemainder bookRemainders;
    private final java.util.function.Function<Object,Object> bookRemainderHandler=stack->ict.minesunshineone.grilling.recipe.SkewerBookRecipe.nativeRemainder(this,stack);
    public java.util.function.Function<Object,Object> ictSkewerBookRemainderHandler(){return bookRemainderHandler;}
    private ict.minesunshineone.grilling.recipe.AdvancedRackItems rackItems;
    private ict.minesunshineone.grilling.item.AdvancedRackShortcuts rackShortcuts;
    public ict.minesunshineone.grilling.recipe.AdvancedRackItems rackItems(){return rackItems;}
    public ict.minesunshineone.grilling.item.AdvancedRackShortcuts rackShortcuts(){return rackShortcuts;}
    public java.util.function.BiFunction<org.bukkit.entity.LivingEntity, Object, Object> ictItemFinishHandler() {
        return plateEating==null||seasoningUse==null||sweetPotatoPowder==null||!isEnabled()?null:(actor,stack)->{
            Object result=sweetPotatoPowder.finishNative(actor,stack);
            if(result==null)result=seasoningUse.finishNative(actor,stack);
            return result==null?plateEating.finish(actor,stack):result;
        };
    }
    public boolean cookeryTable(net.momirealms.craftengine.core.block.ImmutableBlockState state) { return cookery != null && cookery.table(state); }
    public java.util.function.BiFunction<String, Object[], Object> ictHotFoodStorageHandler() {
        return hotFoodStorage == null || !isEnabled() || !getConfig().getBoolean("hot-food.smelted-food", false) ? null : hotFoodStorage::handle;
    }
    public java.util.function.BiFunction<String, Object[], Object> ictHotFoodUseHandler() { return hotFood == null || !isEnabled() ? null : hotFood::handle; }
    public java.util.function.BiFunction<Object, Object, Object> ictCookeryControllerFactory() { return cookery == null ? null : cookery::wrap; }
    public java.util.function.BiFunction<Object, Object, Object> ictCookeryOilCapture() { return cookery == null ? null : cookery::captureOil; }
    public java.util.function.Consumer<Object> ictCookeryReset() { return cookery == null ? null : cookery::reset; }
    public java.util.function.BiFunction<Object, Object, Object> ictCookeryServe() { return cookery == null ? null : cookery::serveItem; }
    public java.util.function.Function<Object,Object> ictCookeryChopCapture(){return cookery==null||!isEnabled()?null:cookery::captureChop;}
    public java.util.function.Function<Object[],Object> ictCookeryChopSound(){return cookery==null||!isEnabled()?null:cookery::choppingSound;}
    public java.util.function.BiFunction<Object,Object[],Object> ictCookeryIngredientUse(){return cookery==null||!isEnabled()?null:cookery::ingredientUse;}
    public java.util.function.BiFunction<Object,String,Boolean> ictCookeryIngredientGuard(){return cookery==null||!isEnabled()?null:ict.minesunshineone.grilling.compat.CookeryIngredientTransfers::guarded;}
    public java.util.function.Function<net.momirealms.craftengine.core.util.Key,net.momirealms.craftengine.core.util.Key> ictCookeryIngredientKey(){return cookery==null||!isEnabled()?null:ict.minesunshineone.grilling.compat.CookeryVinegar::canonical;}
    public java.util.function.Function<java.util.List<net.momirealms.craftengine.core.util.Key>,java.util.List<net.momirealms.craftengine.core.util.Key>> ictCookeryIngredientKeys(){return cookery==null||!isEnabled()?null:ict.minesunshineone.grilling.compat.CookeryVinegar::normalize;}
    public java.util.function.BiFunction<Object,Object[],Object> ictCookeryRecipeUse(){return cookery==null||!isEnabled()||!getServer().getPluginManager().isPluginEnabled("KaleidoscopeCookeryPlugin")||!getServer().getPluginManager().isPluginEnabled("CraftEngine")?null:cookery::recipeUse;}
    public java.util.function.Function<Object[],Object> ictCookeryChopRecipe(){return cookery==null||!isEnabled()?null:cookery::choppingRecipe;}
    public OilProfiles oils() { return oils; }
    public SeasoningIngredients seasonings() { return seasonings; }
    public SkewerRecipes skewers() { return skewers; }
    public GrillingEffects effects() { return effects; }
    public Runnable ictDragonHealthSave(org.bukkit.entity.LivingEntity entity){return effects==null?null:effects.prepareHealthSave(entity);}
    public ict.minesunshineone.grilling.item.MachineHud machineHud(){return hotFoodStorage==null?null:hotFoodStorage.machineHud();}
    @Override protected boolean executeCommand(org.bukkit.command.CommandSender sender,String label,String[] args){
        if(args.length>0&&args[0].equalsIgnoreCase("grill")){
            if(args.length!=2||!args[1].equalsIgnoreCase("unlock")&&!args[1].equalsIgnoreCase("unlockall")){sender.sendMessage("/"+label+" grill unlock|unlockall");return true;}
            if(args[1].equalsIgnoreCase("unlockall")){
                if(!sender.hasPermission("kaleidoscope_grilling.admin")){sender.sendMessage("你没有执行此命令的权限");return true;}
                ict.minesunshineone.grilling.api.GrillAutomationApi.forceUnlockAll().thenAccept(count->{if(!isEnabled())return;var message=net.kyori.adventure.text.Component.translatable("command.kaleidoscope_grilling.grill.unlock_all",net.kyori.adventure.text.Component.text(count));if(sender instanceof org.bukkit.entity.Player player)player.getScheduler().run(this,task->player.sendMessage(message),null);else sender.sendMessage("已解除 "+count+" 个烧烤架的自动化占用");});return true;
            }
            if(!(sender instanceof org.bukkit.entity.Player player)){sender.sendMessage("该命令需要玩家执行");return true;}
            player.getScheduler().run(this,task->{var hit=player.rayTraceBlocks(6,org.bukkit.FluidCollisionMode.NEVER);var block=hit==null?null:hit.getHitBlock();String key="not_found";
                if(block!=null){var at=block.getLocation();var origin=player.getLocation();var original=ict.minesunshineone.grilling.api.OilPressApi.controller(at,GrillController.class);var snapshot=ict.minesunshineone.grilling.api.GrillAutomationApi.snapshot(at);if(snapshot!=null&&net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine.instance().antiGriefProvider().test(player,net.momirealms.craftengine.libraries.antigrieflib.Flag.INTERACT,at)&&org.bukkit.Bukkit.isOwnedByCurrentRegion(player)&&player.isValid()&&origin.equals(player.getLocation())&&ict.minesunshineone.grilling.api.OilPressApi.controller(at,GrillController.class)==original)key=ict.minesunshineone.grilling.api.GrillAutomationApi.forceUnlock(at)?"unlocked":"not_locked";}
                player.sendActionBar(net.kyori.adventure.text.Component.translatable("command.kaleidoscope_grilling.grill."+key));
            },null);return true;
        }
        if(args.length>0&&args[0].equalsIgnoreCase("hud")){
            if(!(sender instanceof org.bukkit.entity.Player player)){sender.sendMessage("该命令需要玩家执行");return true;}
            if(args.length!=2||!args[1].equalsIgnoreCase("on")&&!args[1].equalsIgnoreCase("off")){sender.sendMessage("/"+label+" hud <on|off>");return true;}
            boolean enabled=args[1].equalsIgnoreCase("on");player.getScheduler().run(this,task->{var hud=machineHud();if(hud!=null){hud.enabled(player,enabled);player.sendMessage(net.kyori.adventure.text.Component.translatable("hud.kaleidoscope_grilling.ce."+(enabled?"enabled":"disabled")));}},null);return true;
        }
        boolean result=super.executeCommand(sender,label,args);if(args.length==0)sender.sendMessage("/"+label+" hud <on|off>");return result;
    }
    @Override protected java.util.List<String> completeCommand(org.bukkit.command.CommandSender sender,String[] args){
        if(args.length==1)return java.util.stream.Stream.concat(super.completeCommand(sender,args).stream(),java.util.stream.Stream.of("hud","grill")).filter(value->value.startsWith(args[0])).distinct().toList();
        if(args.length==2&&args[0].equalsIgnoreCase("grill"))return java.util.List.of("unlock","unlockall").stream().filter(value->value.startsWith(args[1])).toList();
        if(args.length==2&&args[0].equalsIgnoreCase("hud"))return java.util.List.of("on","off").stream().filter(value->value.startsWith(args[1])).toList();return super.completeCommand(sender,args);
    }
    @Override protected void additionalStatus(org.bukkit.command.CommandSender sender) {
        sender.sendMessage("麻木已接状态/时长/图标；原版客户端的24像素准星环移尚未还原，按部分支持统计");
        if(worldOils!=null)sender.sendMessage("油液原生状态就绪="+worldOils.ready()+", 推动/运动/坠落/物品浮力/呼吸/游泳状态/寻路处理就绪="+worldOils.entityPhysicsReady()+"；下潜输入/玩家预测仍未完成");
        if(pepperWorldgen!=null)sender.sendMessage("花椒森林生成配置="+pepperWorldgen.profileCount()+", 原生植被阶段就绪="+pepperWorldgen.generationReady());
    }
    @Override public void onLoad() {
        super.onLoad();
        net.momirealms.craftengine.core.plugin.config.template.argument.TemplateArguments.register(Key.of("kaleidoscope_grilling:tavern_enabled"),section->(node,arguments)->getServer().getPluginManager().isPluginEnabled("KaleidoscopeTavernPlugin"));
        // AIR makes the kitchen's conditional parser skip this recipe without stopping other recipes.
        net.momirealms.craftengine.core.plugin.config.template.argument.TemplateArguments.register(Key.of("kaleidoscope_grilling:tavern_vinegar"),section->(node,arguments)->getServer().getPluginManager().isPluginEnabled("KaleidoscopeTavernPlugin")?"kaleidoscope_tavern:vinegar|kaleidoscope_grilling:vinegar_ingredient":"minecraft:air");
        ict.minesunshineone.kaleidoscope.util.ConsumptionGuards.register(namespace(),getName());
        ict.minesunshineone.grilling.recipe.ClearSeasoningCrafting.register(this);
        try {
            if(ict.minesunshineone.grilling.recipe.OilPressToolMigration.apply(getDataFolder().toPath().resolve("config.yml"))){reloadConfig();getLogger().info("Updated default press tools to source item tag; original configuration bytes backed up.");}
            int clearRecipes=ict.minesunshineone.grilling.recipe.ClearSeasoningMigration.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("pack.zip"));
            if(clearRecipes>0)getLogger().info("Updated "+clearRecipes+" canonical legacy recipes; original bytes backed up.");
            int cold=ict.minesunshineone.grilling.recipe.ApplianceMigration.restoreSourceColdHouttuynia(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("pack.zip"));
            if(cold>0)getLogger().info("Restored four-slot cold houttuynia without a bowl remainder: "+cold+" stock files updated.");
            int migrated = ict.minesunshineone.grilling.recipe.BowlFoodMigration.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/" + namespace()));
            if (migrated > 0) getLogger().info("Updated bowl rules in " + migrated + " CE files; original bytes preserved in .pre-bowl-fix backups.");
            int racks=ict.minesunshineone.grilling.recipe.AdvancedRackMigration.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()));
            if(racks>0)getLogger().info("Updated advanced rack placement; old GUI furniture and byte-exact backup retained.");
            int threading=ict.minesunshineone.grilling.recipe.ApplianceMigration.threading(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("migrations/threading_legacy.yml"));
            if(threading>0)getLogger().info("Removed "+threading+" canonical prototype workbench skewers; offhand/recipe-book production and original configuration backups retained.");
            int cooking=ict.minesunshineone.grilling.recipe.ApplianceMigration.cooking(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("migrations/cooking_legacy.yml"));
            if(cooking>0)getLogger().info("Removed "+cooking+" canonical prototype cooking definitions; source exact/fuzzy recipes installed and original bytes backed up.");
            int stockpotBuckets=ict.minesunshineone.grilling.recipe.ApplianceMigration.sourceStockpotBuckets(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("pack.zip"));
            if(stockpotBuckets>0)getLogger().info("Updated "+stockpotBuckets+" default source stockpot configurations to bucket IDs; original bytes backed up.");
            int appliances=ict.minesunshineone.grilling.recipe.ApplianceMigration.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("pack.zip"));
            int models=ict.minesunshineone.grilling.recipe.SkewerVisualMigration.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),getResource("pack.zip"));
            if(models>0)getLogger().info("Upgraded "+models+" source skewer model nodes; preserved pre-skewer-models backups.");
            if(appliances>0)getLogger().info("Updated legacy grill/native appliance definitions; original configuration backup retained.");
            int guards=ict.minesunshineone.kaleidoscope.util.ConsumptionGuards.apply(getDataFolder().toPath().getParent().resolve("CraftEngine/resources/"+namespace()),java.util.Set.of(namespace()),namespace());
            if(guards>0)getLogger().info("Protected "+guards+" Java-backed consumables with CE provider guards; original files backed up.");
        } catch (java.io.IOException error) { throw new IllegalStateException("Cannot migrate Grilling configuration; original files or backups preserved", error); }
        if(!getServer().getWorlds().isEmpty())throw new IllegalStateException("Native oil registration requires a cold server start before worlds load");
        try{worldOils=new ict.minesunshineone.grilling.fluid.NativeOilWorld(ict.minesunshineone.grilling.fluid.NativeOilRegistry.register(net.minecraft.world.level.material.Fluid.class.getClassLoader()));}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot register native world oils",error);}
        if (getServer().getPluginManager().getPlugin("KaleidoscopeCookeryPlugin") != null) {
            // Attach before CE can deserialize kitchen blocks, so supplemental saved data is never discarded.
            cookery = new CookeryIntegration(this); cookery.installHooks();
        }
    }
    public String namespace() { return "kaleidoscope_grilling"; }
    public String commandName() { return "kg"; }
    @Override protected void registerCommands(){
        registerCommand(commandName(),"烟火配方与管理",java.util.List.of("kgrilling"),new io.papermc.paper.command.brigadier.BasicCommand(){
            @Override public void execute(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){executeCommand(source.getSender(),commandName(),args);}
            @Override public java.util.Collection<String> suggest(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){return completeCommand(source.getSender(),args);}
        });
        registerCommand("kgrack","选择附近高级厨具架的仓格并借还物品",new io.papermc.paper.command.brigadier.BasicCommand(){
            @Override public void execute(io.papermc.paper.command.brigadier.CommandSourceStack source,String[] args){if(source.getSender() instanceof org.bukkit.entity.Player player&&rackShortcuts!=null)rackShortcuts.openNearest(player);else source.getSender().sendMessage("该命令需要玩家执行");}
        });
    }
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
        grassSeedDrops=new ict.minesunshineone.grilling.crop.GrassSeedDrops();getServer().getPluginManager().registerEvents(grassSeedDrops,this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.grilling.compat.CookeryVinegar(this),this);
        sweetPotatoPowder=new ict.minesunshineone.grilling.item.SweetPotatoPowder(this);getServer().getPluginManager().registerEvents(sweetPotatoPowder,this);
        knifeSources=new ict.minesunshineone.grilling.item.KnifeSources(this);
        fortressWart=new ict.minesunshineone.grilling.worldgen.FortressWartReplacement(this);
        oilParticles=new ict.minesunshineone.grilling.block.entity.render.NativeOilParticles(this);getServer().getPluginManager().registerEvents(oilParticles,this);
        worldOils.installEntityPhysics(getClass().getClassLoader());
        getServer().getPluginManager().registerEvents(worldOils,this);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.grilling.item.OilDispenser(this),this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:world_oil"),(block,section)->{
            Key bucket=section.getNonNullIdentifier("bucket");return new ict.minesunshineone.grilling.block.behavior.NativeOilBlockBehavior(block,()->net.momirealms.craftengine.core.item.Item.byId(bucket),this);
        });
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:world_oil_bucket"),(pack,path,id,section)->new ict.minesunshineone.grilling.item.NativeOilBucketBehavior(section.getNonNullIdentifier("block"),this::worldOilsReady,worldOils));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:oil_residue"),(pack,path,id,section)->new ict.minesunshineone.grilling.item.OilResidueBehavior(()->isEnabled()&&!CraftEngine.instance().isReloading()));
        effects = new GrillingEffects(this);
        effects.start();
        advancements=new ict.minesunshineone.grilling.item.GrillingAdvancements(this);CraftEngine.instance().packManager().registerConfigSectionParser(advancements);
        weddingCandy=new ict.minesunshineone.grilling.item.WeddingCandy(this);CraftEngine.instance().packManager().registerConfigSectionParser(weddingCandy);
        rackShortcuts=new ict.minesunshineone.grilling.item.AdvancedRackShortcuts(this);getServer().getPluginManager().registerEvents(rackShortcuts,this);
        rackItems=new ict.minesunshineone.grilling.recipe.AdvancedRackItems(this);CraftEngine.instance().packManager().registerConfigSectionParser(rackItems);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:advanced_rack"),(block,section)->new ict.minesunshineone.grilling.block.behavior.AdvancedRackBehavior(block,this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:advanced_rack"),(pack,path,id,section)->new ict.minesunshineone.grilling.item.AdvancedRackItemBehavior(this));
        grillAmbience=new ict.minesunshineone.grilling.block.entity.render.GrillAmbience(this);getServer().getPluginManager().registerEvents(grillAmbience,this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:grill"),(block,section)->new ict.minesunshineone.grilling.block.behavior.GrillBehavior(block,this,section));
        grillingShapes=new ict.minesunshineone.grilling.block.behavior.GrillingShapes();getServer().getPluginManager().registerEvents(grillingShapes,this);
        shapeUnload=new ict.minesunshineone.kaleidoscope.block.NativeShapeUnload(grillingShapes::close,worldOils::unload);
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.grilling.item.AdvancedRackListener(this),this);
        pepperWorldgen=new ict.minesunshineone.grilling.worldgen.PepperWorldgen(this,fortressWart::decoration);
        CraftEngine.instance().packManager().registerConfigSectionParser(pepperWorldgen);getServer().getPluginManager().registerEvents(pepperWorldgen,this);pepperWorldgen.install();
        plantNeighborhoods=new ict.minesunshineone.grilling.crop.PlantNeighborhoods(this);
        bookSupport=new ict.minesunshineone.grilling.block.entity.BookSupportPhysics(this);getServer().getPluginManager().registerEvents(bookSupport,this);
        treeCaptures=new ict.minesunshineone.grilling.crop.NativeTreeCapture.Guard(this);getServer().getPluginManager().registerEvents(treeCaptures,this);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:crop"),(block,section)->new ict.minesunshineone.grilling.block.behavior.GrillingCropBehavior(block,section,this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_sapling"), (block,section)->new ict.minesunshineone.grilling.block.behavior.PepperSaplingBehavior(block,section,this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_log"), (block,section)->new ict.minesunshineone.grilling.block.behavior.PepperLogBehavior(block));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:pepper_leaves"), (block,section)->new ict.minesunshineone.grilling.block.behavior.PepperLeavesBehavior(block,this));
        net.momirealms.craftengine.core.loot.function.LootFunctions.register(Key.of("kaleidoscope_grilling:grass_seed"),
                section -> new ict.minesunshineone.grilling.crop.GrassSeedLoot(section.getFloat("chance", .125f)));
        skewers = new SkewerRecipes(this);
        skewerVisuals=new ict.minesunshineone.grilling.recipe.SkewerVisuals(this);CraftEngine.instance().packManager().registerConfigSectionParser(skewerVisuals);
        coldHouttuynia = new ict.minesunshineone.grilling.recipe.ColdHouttuyniaRecipe(this);
        ict.minesunshineone.grilling.recipe.SkewerBookRecipe.register(this);
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:skewer_book"), (pack, path, id, section) -> new ict.minesunshineone.grilling.item.SkewerBookUse(this,
                net.momirealms.craftengine.bukkit.item.behavior.FurnitureItemBehavior.FACTORY.create(pack, path, id, section)));
        net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureBehaviors.register(Key.of("kaleidoscope_grilling:skewer_book"),
                (definition, section) -> new ict.minesunshineone.grilling.block.behavior.SkewerBookBehavior(definition, this));
        seasonings = new SeasoningIngredients(this);
        oils = new OilProfiles(this);
        vatFluids = new ict.minesunshineone.grilling.recipe.VatFluids(this);
        CraftEngine.instance().packManager().registerConfigSectionParser(vatFluids);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:oil_appliance"), (block, section) -> new ict.minesunshineone.grilling.block.behavior.OilApplianceBehavior(block, this, section.getNonEmptyString("station")));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:oil_appliance"), (pack, path, id, section) -> new ict.minesunshineone.grilling.item.OilApplianceItemBehavior(section.getNonNullIdentifier("block"), this));
        getServer().getPluginManager().registerEvents(new ict.minesunshineone.grilling.item.OilApplianceListener(this), this);
        CraftEngine.instance().packManager().registerConfigSectionParser(skewers);
        CraftEngine.instance().packManager().registerConfigSectionParser(seasonings);
        CraftEngine.instance().packManager().registerConfigSectionParser(oils);
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:oil_pot"), (block, section) -> new OilPotBehavior(block, this));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:skewer_plate"), (block, section) -> new SkewerPlateBehavior(block, this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:skewer_plate"), (pack, path, id, section) -> new SkewerPlateItemBehavior(this, section.getBoolean("packed", true)));
        BlockBehaviors.register(Key.of("kaleidoscope_grilling:seasoning_bottle"), (block, section) -> new SeasoningBottleBehavior(block, this));
        ItemBehaviors.register(Key.of("kaleidoscope_grilling:seasoning_bottle"), (pack, path, id, section) -> new SeasoningItemBehavior(section.getNonNullIdentifier("block"), section.getBoolean("pending", false)));
        var seasoningListener = new SeasoningListener(this);
        getServer().getPluginManager().registerEvents(seasoningListener, this);
        var oilListener = new OilPotListener(this);
        getServer().getPluginManager().registerEvents(oilListener, this);
        for (var player : getServer().getOnlinePlayers()) player.getScheduler().run(this, task -> oilListener.hydrate(player), null);
        for (var player : getServer().getOnlinePlayers()) player.getScheduler().run(this, task -> seasoningListener.hydrate(player), null);
        foodReturns=new ict.minesunshineone.kaleidoscope.util.DeferredItemReturns(this,getDataFolder().toPath().resolve("pending-food-containers-v1.tsv"));
        GrillingListener listener = new GrillingListener(this);
        getServer().getPluginManager().registerEvents(listener, this);
        skewerEating=new SkewerEating(this,listener);getServer().getPluginManager().registerEvents(skewerEating,this);CraftEngine.instance().packManager().registerConfigSectionParser(skewerEating);
        bookTooltips=new ict.minesunshineone.grilling.item.SkewerBookTooltips(this);
        foodTooltips=new ict.minesunshineone.grilling.item.GrillingFoodTooltips(this);
        seasoningUse=new ict.minesunshineone.grilling.item.SeasoningUse(this);
        hotFood = new HotFoodConsumption(this, listener::foodEffects);
        registerNativeConsumption(hotFood::nonPlayerFinished, listener::foodEffects);
        hotFood.install();
        grillActions=new ict.minesunshineone.grilling.item.GrillActions(this);
        hotFoodStorage = new HotFoodMaintenance(this); hotFoodStorage.install();
        plateEating = new SkewerPlateEating(this, hotFood);itemFinish=new ict.minesunshineone.grilling.item.GrillingItemFinishBridge((actor,stack)->{
            var handler=ictItemFinishHandler();
            return handler!=null?handler.apply(actor,stack):null;
        });
        bookRemainders=new ict.minesunshineone.grilling.recipe.NativeSkewerBookRemainder(bookRemainderHandler);
        var plateListener = new SkewerPlateListener(this); getServer().getPluginManager().registerEvents(plateListener, this);
        for (var player : getServer().getOnlinePlayers()) player.getScheduler().run(this, task -> plateListener.hydrate(player), null);
        if (getServer().getPluginManager().isPluginEnabled("KaleidoscopeCookeryPlugin")) {
            if (cookery == null) cookery = new CookeryIntegration(this);
            cookery.installHooks(); cookery.activate();
        }
        if (!effects.cursedSkewerSupported()) getLogger().warning("Grilling server datapack is missing; ordinary_skewer consumption is blocked until the supplied datapack is installed and the server restarted.");
    }

    @Override public void onDisable() {
        try (var effectSystems=effects;var knifeDrops=knifeSources;var seeds=grassSeedDrops;var fortress=fortressWart;var unload=shapeUnload;var nativeOilWorld=worldOils;var kitchen=cookery;var nativeFood=hotFood;
             var storage=hotFoodStorage;var seasoningSounds=seasoningUse;var actions=grillActions;var nativeItems=itemFinish;var nativeBook=bookRemainders;var cold=coldHouttuynia;var shapes=grillingShapes;
             var forest=pepperWorldgen;var shortcuts=rackShortcuts;var ambience=grillAmbience;var oilDisplay=oilParticles;var bites=skewerEating;var plantReads=plantNeighborhoods;var treeProposals=treeCaptures;var candyEvent=weddingCandy;var nativeProgress=advancements;var bookPhysics=bookSupport;var recipePreviews=bookTooltips;var foodHints=foodTooltips) {
            // Closing every registered scope must continue if an earlier native reset fails.
        } finally {try{try{ict.minesunshineone.grilling.api.GrillAutomationApi.clearTracking();}finally{ict.minesunshineone.grilling.block.entity.OilPotController.clearPlacements();}}finally{super.onDisable();}}
    }
}
