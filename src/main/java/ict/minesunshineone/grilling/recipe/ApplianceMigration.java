package ict.minesunshineone.grilling.recipe;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.nodes.*;

/** Replace recognized prototype definitions before CE loads them; saved workstation data keeps its key. */
public final class ApplianceMigration {
    private static final String NS="kaleidoscope_grilling:",FILE="configuration/appliance/workstations.yml",CRAFTING="configuration/recipe/crafting.yml";
    private static final String ITEMS = "configuration/item/items.yml";
    private static final String POWDER = NS + "sweet_potato_powder";
    private static final String CONSUMABLE = "minecraft:consumable";
    private static final String VAT="configuration/appliance/big_vat.yml",PRESS="configuration/appliance/oil_press.yml";
    private static final String LEGACY_VAT_LF="f37f36e723c6d629f9f84d57a9db82dc66d9363afb1a13eebdd5b03692cbf97c";
    private static final String LEGACY_PRESS_LF="126fc5e3b3bbbd4461ed0ae77029fb81922bed232b66dd211f284f0ca0f66419";
    private static final String PRESS_CARRIER="minecraft:birch_slab[type=double,waterlogged=false]";
    private ApplianceMigration(){ }
    public static int apply(Path pack,InputStream source)throws IOException {
        if(source==null)throw new IOException("Missing appliance pack template");
        String appliances=null,chopping=null,skewers=null,tags=null,crafting=null,vat=null,press=null,items=null;
        try(var zip=new ZipInputStream(source)){java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null){
            if(!Set.of(FILE,"compat/cookery.yml","configuration/recipe/skewers.yml","migrations/skewer-tags.json",CRAFTING,VAT,PRESS,ITEMS).contains(entry.getName()))continue;
            byte[] bytes=zip.readNBytes(8_388_609);if(bytes.length>8_388_608)throw new IOException("Oversized appliance template");
            String text=new String(bytes,StandardCharsets.UTF_8);
            switch(entry.getName()){case FILE->appliances=text;case "compat/cookery.yml"->chopping=text;case "configuration/recipe/skewers.yml"->skewers=text;case "migrations/skewer-tags.json"->tags=text;case CRAFTING->crafting=text;case VAT->vat=text;case PRESS->press=text;case ITEMS->items=text;}
            if(appliances!=null&&chopping!=null&&skewers!=null&&tags!=null&&crafting!=null&&vat!=null&&press!=null&&items!=null)break;
        }}
        if(appliances==null||chopping==null)throw new IOException("Missing grill configuration template");
        int changed=apply(pack,appliances,tags,items)+chopping(pack.toRealPath(),chopping)+skewerBookTag(pack.toRealPath());
        return changed+(skewers!=null&&tags!=null?skewerIngredients(pack.toRealPath(),skewers,tags):0)
                +(crafting!=null?stockSmokingTiming(pack,crafting):0)+(vat!=null?stockVatCarrier(pack,vat):0)+(press!=null?stockPressCarrier(pack,press):0);
    }
    /** Replace only the previous shipped barrier carrier, never an operator's customized vat. */
    static int stockVatCarrier(Path pack,String replacement)throws IOException {
        return migrateStockCarrier(pack,VAT,LEGACY_VAT_LF,replacement,false);
    }
    static int stockPressCarrier(Path pack,String replacement)throws IOException {
        return migrateStockCarrier(pack,PRESS,LEGACY_PRESS_LF,replacement,true);
    }
    private static int migrateStockCarrier(Path pack,String member,String legacyHash,String replacement,boolean press)throws IOException {
        Path root=pack.toRealPath(),file=root.resolve(member);
        for(Path path=file;!path.equals(root);path=path.getParent())
            if(Files.isSymbolicLink(path))throw new IOException("Symlink in Grilling appliance configuration: "+path);
        if(!Files.isRegularFile(file)||Files.size(file)>65_536)return 0;
        byte[] original=Files.readAllBytes(file);
        String normalized=new String(original,StandardCharsets.UTF_8).replace("\r\n","\n");
        if(!sha256(normalized.getBytes(StandardCharsets.UTF_8)).equals(legacyHash))return 0;
        var defaults=load(replacement);
        if(press){
            var station=defaults.getConfigurationSection("blocks."+NS+"oil_press");
            var appearances=station==null?null:station.getConfigurationSection("states.appearances");
            if(appearances==null||appearances.getKeys(false).size()!=100||
                    !station.getStringList("settings.tags").contains("minecraft:mineable/axe")||
                    !"minecraft:birch_planks".equals(defaults.getString("block_state_mappings."+PRESS_CARRIER)))
                throw new IOException("Missing stock press mining definition");
            for(String facing:List.of("north","east","south","west"))for(int cake=0;cake<=4;cake++)for(int stage=0;stage<=4;stage++){
                String state="facing="+facing+",cake_count="+cake+",press_stage="+stage;
                if(!PRESS_CARRIER.equals(appearances.getString(state+".state"))||!appearances.getBoolean(state+".transparent")||
                        !("show:kaleidoscope_grilling/oil_press/"+cake+"/"+stage).equals(appearances.getString(state+".entity_renderer.item")))
                    throw new IOException("Missing stock press appearance: "+state);
            }
        }else{
            var vat=defaults.getConfigurationSection("blocks."+NS+"big_vat");
            if(vat==null||!"minecraft:brick_slab[type=double,waterlogged=false]".equals(vat.getString("state.state"))||
                    !vat.getBoolean("settings.require_correct_tools")||!vat.getStringList("settings.tags").contains("minecraft:mineable/pickaxe"))
                throw new IOException("Missing stock vat mining definition");
        }
        save(file,original,replacement);
        return 1;
    }
    /** In 26.3 the smoker divides the recipe's work by the ordinary fuel multiplier (2). */
    @SuppressWarnings("unchecked") static int stockSmokingTiming(Path pack,String source)throws IOException {
        Path root=pack.toRealPath(),logical=root.resolve(CRAFTING);
        if(!Files.exists(logical))return 0;
        Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Cooking configuration points outside pack");
        byte[] original=Files.readAllBytes(file);String text=new String(original,StandardCharsets.UTF_8);
        var expected=load(source).getConfigurationSection("recipes");var current=load(text).getConfigurationSection("recipes");
        if(expected==null)throw new IOException("Missing supplied stock smoking definitions");
        if(current==null)return 0;
        var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);
        var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);
        Node tree;
        try{yaml.load(text);tree=yaml.compose(new StringReader(text));}catch(org.yaml.snakeyaml.error.YAMLException invalid){throw new IOException("Invalid cooking configuration; original retained",invalid);}
        int changed=0;
        for(String id:List.of(NS+"roasted_chicken_wing_smoking",NS+"roasted_sweet_potato_smoking")) {
            var spec=expected.getConfigurationSection(id);
            if(spec==null||!"smoking".equals(spec.getString("type"))||spec.getInt("time")!=200)throw new IOException("Invalid supplied smoker timing for "+id);
            var old=(Map<String,Object>)value(spec);old.put("time",100);
            if(!Objects.equals(old,value(current.getConfigurationSection(id))))continue;
            if(!(at(tree,"recipes",id) instanceof MappingNode recipe))throw new IOException("Missing stock smoker mapping: "+id);
            var values=recipe.getValue();
            for(int i=0;i<values.size();i++){
                var entry=values.get(i);
                if(entry.getKeyNode() instanceof ScalarNode key&&key.getValue().equals("time")&&entry.getValueNode() instanceof ScalarNode scalar){
                    var next=new ScalarNode(Tag.INT,"200",null,null,scalar.getScalarStyle());
                    next.setBlockComments(scalar.getBlockComments());next.setInLineComments(scalar.getInLineComments());next.setEndComments(scalar.getEndComments());
                    values.set(i,new NodeTuple(key,next));changed++;break;
                }
            }
        }
        if(changed>0){var out=new StringWriter();yaml.serialize(tree,out);save(file,original,out.toString());}
        return changed;
    }
    static int apply(Path pack,String source)throws IOException {
        return apply(pack,source,null,null);
    }
    private static int apply(Path pack,String source,String tags,String items)throws IOException {
        Path root=pack.toRealPath(),logical=root.resolve(FILE),visualCache=pack.toAbsolutePath().normalize().getParent().getParent().resolve("cache/visual_block_states.json");if(!Files.exists(logical))return itemData(root,tags,items)+pepperSoil(root)+bookView(root)+cropAppearances(root,visualCache);Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Appliance configuration points outside pack");
        byte[] original=Files.readAllBytes(file);var current=load(new String(original,StandardCharsets.UTF_8));var defaults=load(source);int changed=0;
        for(String name:List.of("grill","big_vat","oil_press")) {
            String key="blocks."+NS+name;var old=current.getConfigurationSection(key);if(old==null)continue;
            if(!old.getString("behavior.type","").equals(NS+"workstation"))continue;
            if(!prototype(old,name))throw new IOException("Customized legacy appliance requires a merge; original retained: "+name);
            if(name.equals("grill")) {
                var replacement=defaults.getConfigurationSection(key);var properties=defaults.getConfigurationSection(key+".states.properties");var variants=defaults.getConfigurationSection(key+".states.variants");
                if(replacement==null||!replacement.getString("behavior.type","").equals(NS+name)||properties==null||!properties.getKeys(false).equals(Set.of("facing","legged","lit"))||variants==null||variants.getKeys(false).size()!=16)throw new IOException("Incomplete grill migration template");
                current.set(key,value(replacement));
            } else {
                Path replacement=root.resolve("configuration/appliance/"+name+".yml").toRealPath();if(!replacement.startsWith(root))throw new IOException("Appliance replacement points outside pack");
                var target=load(Files.readString(replacement));if(!target.getString(key+".behavior.type","").equals(NS+"oil_appliance")||!target.getString(key+".behavior.station","").equals(name))throw new IOException("Missing native appliance replacement: "+name);
                current.set(key,null);
            }
            changed++;
        }
        if(changed>0)save(file,original,current.saveToString());
        return changed+itemData(root,tags,items)+pepperSoil(root)+bookView(root)+cropAppearances(root,visualCache);
    }
    public static int threading(Path pack,InputStream source)throws IOException{
        if(source==null)throw new IOException("Missing legacy threading definitions");String template;
        try(source){byte[] bytes=source.readNBytes(8_388_609);if(bytes.length>8_388_608)throw new IOException("Oversized threading definitions");template=new String(bytes,StandardCharsets.UTF_8);}
        var defaults=load(template).getConfigurationSection("recipes");if(defaults==null||defaults.getKeys(false).size()!=20)throw new IOException("Incomplete legacy threading definitions");
        Path root=pack.toRealPath(),logical=root.resolve("configuration/recipe/crafting.yml");if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Threading configuration points outside pack");
        byte[] original=Files.readAllBytes(file);String text=new String(original,StandardCharsets.UTF_8);var current=load(text);
        var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree;
        try{yaml.load(text);tree=yaml.compose(new StringReader(text));}catch(org.yaml.snakeyaml.error.YAMLException invalid){throw new IOException("Invalid threading configuration; original retained",invalid);}
        if(!(at(tree,"recipes") instanceof MappingNode recipes))return 0;int count=0;
        for(String id:defaults.getKeys(false)){
            var old=current.getConfigurationSection("recipes."+id);if(old==null||!id.startsWith(NS+"thread_")||!Objects.equals(value(old),value(defaults.getConfigurationSection(id))))continue;
            recipes.getValue().removeIf(entry->entry.getKeyNode() instanceof ScalarNode key&&key.getValue().equals(id));count++;
        }
        if(count>0){var output=new StringWriter();yaml.serialize(tree,output);save(file,original,output.toString());}return count;
    }
    private static final String SOURCE_COOKING="compat/source_cooking.yml";
    private static final String FLUID_KEY_DEFAULT="7f91fce843c2875d0694ab278493b83c738f564d5bf182e15a9bf4a8f63416c2";

    /** The common pack installer only creates absent files. Upgrade the recognized shipped default, not local recipes. */
    public static int sourceStockpotBuckets(Path pack,InputStream source)throws IOException {
        if(source==null)throw new IOException("Missing source cooking pack");
        byte[] replacement=null;
        try(var zip=new ZipInputStream(source)){
            for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry()){
                if(entry.isDirectory()||!entry.getName().equals(SOURCE_COOKING))continue;
                replacement=zip.readNBytes(65_537);
                if(replacement.length>65_536)throw new IOException("Oversized source cooking default");
                break;
            }
        }
        if(replacement==null||sha256(replacement).equals(FLUID_KEY_DEFAULT))throw new IOException("Missing corrected source cooking default");
        Path root=pack.toRealPath();int changed=0;
        for(String relative:List.of(SOURCE_COOKING,"configuration/"+SOURCE_COOKING)){
            Path path=root.resolve(relative);
            for(Path part=path;!part.equals(root);part=part.getParent()){
                if(Files.isSymbolicLink(part))throw new IOException("Symlink in Grilling source cooking configuration: "+part);
            }
            if(!Files.isRegularFile(path)||Files.size(path)>65_536)continue;
            byte[] original=Files.readAllBytes(path);
            if(sha256(original).equals(FLUID_KEY_DEFAULT)){
                save(path,original,new String(replacement,StandardCharsets.UTF_8));
                changed++;
            }
        }
        return changed;
    }

    private static String sha256(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }

    public static int cooking(Path pack,InputStream source)throws IOException{
        if(source==null)throw new IOException("Missing legacy cooking definitions");String template;
        try(source){byte[] bytes=source.readNBytes(8_388_609);if(bytes.length>8_388_608)throw new IOException("Oversized legacy cooking definitions");template=new String(bytes,StandardCharsets.UTF_8);}
        var defaults=load(template);Path root=pack.toRealPath();int changed=0;
        var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);
        for(String name:List.of("compat/cookery.yml","configuration/compat/cookery.yml")){
            Path logical=root.resolve(name);if(!Files.exists(logical))continue;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Cooking configuration points outside pack");
            byte[] original=Files.readAllBytes(file);String text=new String(original,StandardCharsets.UTF_8);var current=load(text);Node tree;
            try{yaml.load(text);tree=yaml.compose(new StringReader(text));}catch(org.yaml.snakeyaml.error.YAMLException invalid){throw new IOException("Invalid cooking configuration; original retained",invalid);}int count=0;
            for(String section:List.of("pot_flex_foods","stock_flex_foods")){
                var recipes=defaults.getConfigurationSection(section);if(recipes==null||recipes.getKeys(false).size()!=3)throw new IOException("Incomplete legacy cooking definitions");
                if(!(at(tree,section) instanceof MappingNode map))continue;
                for(String id:recipes.getKeys(false)){
                    var old=current.getConfigurationSection(section+"."+id);if(old==null||!id.startsWith(NS+"cook_")||!Objects.equals(value(old),value(recipes.getConfigurationSection(id))))continue;
                    map.getValue().removeIf(entry->entry.getKeyNode() instanceof ScalarNode key&&key.getValue().equals(id));count++;
                }
            }
            if(count>0){var output=new StringWriter();yaml.serialize(tree,output);save(file,original,output.toString());changed+=count;}
        }
        return changed;
    }
    static int chopping(Path root,String source)throws IOException{
        var defaults=load(source).getConfigurationSection("chopping_board_raws");if(defaults==null)throw new IOException("Missing chopping template");
        var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node fresh=yaml.compose(new StringReader(source));int changed=0;
        for(String name:List.of("compat/cookery.yml","configuration/compat/cookery.yml")){
            Path logical=root.resolve(name);if(!Files.exists(logical))continue;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Chopping configuration points outside pack");
            byte[] original=Files.readAllBytes(file);String text=new String(original,StandardCharsets.UTF_8);var current=load(text);Node tree;
            try{yaml.load(text);tree=yaml.compose(new StringReader(text));}catch(org.yaml.snakeyaml.error.YAMLException invalid){throw new IOException("Invalid chopping configuration; original retained",invalid);}int count=0;
            for(String id:defaults.getKeys(false)){
                var recipe=defaults.getConfigurationSection(id);if(recipe==null||!id.startsWith(NS+"chop_")||recipe.getInt("stage")!=5||!recipe.getString("values","").startsWith(NS+"chopping_board/"))continue;
                var legacy=new LinkedHashMap<>((Map<String,Object>)value(recipe));legacy.remove("values");legacy.put("stage",4);
                if(!legacy.equals(value(current.get("chopping_board_raws."+id))))continue;
                tree=put(tree,List.of("chopping_board_raws",id),0,at(fresh,"chopping_board_raws",id),true);count++;
            }
            if(count>0){var output=new StringWriter();yaml.serialize(tree,output);save(file,original,output.toString());changed+=count;}
        }
        return changed;
    }
    static int bookView(Path root)throws IOException{
        Path logical=root.resolve("configuration/appliance/skewer_recipe.yml");if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Book configuration points outside pack");byte[] original=Files.readAllBytes(file);
        var options=new LoaderOptions();options.setProcessComments(true);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree;
        try{tree=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));}catch(org.yaml.snakeyaml.error.YAMLException error){throw new IOException("Invalid book configuration; original retained",error);}
        if(!(at(tree,"items",NS+"skewer_recipe_book") instanceof MappingNode)||at(tree,"items",NS+"skewer_recipe_book","hand_animation_on_swap")!=null||at(tree,"items",NS+"skewer_recipe_book","hand-animation-on-swap")!=null)return 0;
        Node next=put(tree,List.of("items",NS+"skewer_recipe_book","hand_animation_on_swap"),0,new ScalarNode(Tag.BOOL,"false",null,null,DumperOptions.ScalarStyle.PLAIN),false);
        var writer=new StringWriter();yaml.serialize(next,writer);save(file,original,writer.toString());return 1;
    }
    static int pepperSoil(Path root)throws IOException{
        Path logical=root.resolve("configuration/crop/pepper_tree.yml");if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Pepper configuration points outside pack");byte[] original=Files.readAllBytes(file);
        var options=new LoaderOptions();options.setProcessComments(true);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree;
        try{tree=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));}catch(org.yaml.snakeyaml.error.YAMLException error){throw new IOException("Invalid pepper configuration; original retained",error);}
        Node old=at(tree,"blocks",NS+"pepper_sapling","behaviors");if(!(old instanceof SequenceNode list))return 0;var entries=new ArrayList<>(list.getValue());boolean changed=false;
        for(int i=0;i<entries.size();i++){
            Node behavior=entries.get(i),kind=at(behavior,"type"),tags=at(behavior,"bottom_block_tags");
            if(!(kind instanceof ScalarNode type)||!List.of("bush_block","craftengine:bush_block").contains(type.getValue())||!(tags instanceof SequenceNode values)||values.getValue().size()!=1||!(values.getValue().getFirst() instanceof ScalarNode tag)||!tag.getValue().equals("minecraft:dirt"))continue;
            entries.set(i,put(behavior,List.of("bottom_block_tags"),0,new SequenceNode(Tag.SEQ,List.of(text(ict.minesunshineone.grilling.crop.PepperTreePlan.SOIL_TAG)),DumperOptions.FlowStyle.BLOCK),true));changed=true;
        }
        if(!changed)return 0;tree=put(tree,List.of("blocks",NS+"pepper_sapling","behaviors"),0,new SequenceNode(list.getTag(),entries,list.getFlowStyle()),true);var output=new StringWriter();yaml.serialize(tree,output);save(file,original,output.toString());return 1;
    }
    static int cropAppearances(Path root,Path visualCache)throws IOException {
        Path logical=root.resolve("configuration/crop/crops.yml");if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Crop configuration points outside pack");byte[] original=Files.readAllBytes(file);
        var options=new LoaderOptions();options.setProcessComments(true);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree;
        try{tree=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));}catch(org.yaml.snakeyaml.error.YAMLException error){throw new IOException("Invalid crop configuration; original retained",error);}
        int changed=0;var obsolete=new HashSet<String>();
        for(int age=0;age<5;age++)for(String red:List.of("false","true")){
            String state="age="+age+",red_variant="+red,id=NS+"houttuynia_crop/stage"+age;
            Node view=at(tree,"blocks",NS+"houttuynia_crop","states","appearances",state),model=at(view,"model"),allocation=at(view,"auto_state");
            if(!(view instanceof MappingNode map)||map.getValue().size()!=2||!(model instanceof ScalarNode path)||!path.getValue().equals(NS+"block/houttuynia_crop_stage"+age))continue;
            if(allocation instanceof ScalarNode old&&old.getValue().equals("tripwire")){
                Node shared=yaml.compose(new StringReader("type: tripwire\nid: "+id+"\n"));
                tree=put(tree,List.of("blocks",NS+"houttuynia_crop","states","appearances",state,"auto_state"),0,shared,true);changed++;
            }else if(!(allocation instanceof MappingNode shared)||shared.getValue().size()!=2||!(at(shared,"type") instanceof ScalarNode type)||!type.getValue().equals("tripwire")||!(at(shared,"id") instanceof ScalarNode key)||!key.getValue().equals(id))continue;
            obsolete.add(NS+"houttuynia_crop[appearance="+state+"]");
        }
        Path cache=null;byte[] before=null;String cacheOutput=null;int removed=0;
        if(!obsolete.isEmpty()&&Files.exists(visualCache)){
            cache=visualCache.toRealPath();Path parent=visualCache.toAbsolutePath().normalize().getParent().toRealPath();if(!cache.startsWith(parent))throw new IOException("Visual cache points outside its directory");before=Files.readAllBytes(cache);
            if(before.length>8_388_608)throw new IOException("Oversized visual cache; original retained");
            com.google.gson.JsonObject values;
            try{values=com.google.gson.JsonParser.parseString(new String(before,StandardCharsets.UTF_8)).getAsJsonObject();for(var entry:values.entrySet())if(!entry.getValue().isJsonPrimitive()||!entry.getValue().getAsJsonPrimitive().isString())throw new IllegalArgumentException("Expected native visual state strings");}catch(RuntimeException error){throw new IOException("Invalid visual cache; original retained",error);}
            for(String key:obsolete)if(values.remove(key)!=null)removed++;
            if(removed>0)cacheOutput=new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(values)+"\n";
        }
        if(changed>0){var writer=new StringWriter();yaml.serialize(tree,writer);save(file,original,writer.toString());}
        if(cacheOutput!=null)save(cache,before,cacheOutput);
        return changed+removed;
    }
    private static int itemData(Path root,String tags,String items)throws IOException {
        return itemData(root,tags,ITEMS,items)+itemData(root,tags,"configuration/crop/crops.yml",null);
    }
    private static int itemData(Path root,String bundledTags,String relative,String bundledItems)throws IOException {
        Path logical=root.resolve(relative);if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Grill item configuration points outside pack");
        byte[] original=Files.readAllBytes(file);var options=new LoaderOptions();options.setProcessComments(true);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node rootNode;
        try{rootNode=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));}catch(org.yaml.snakeyaml.error.YAMLException error){throw new IOException("Invalid oil item configuration; original retained",error);}int count=0;
        Path tagFile=root.resolve("migrations/skewer-tags.json");
        if(bundledTags!=null||Files.exists(tagFile)){
            if(bundledTags==null){tagFile=tagFile.toRealPath();if(!tagFile.startsWith(root)||Files.size(tagFile)>65_536)throw new IOException("Invalid skewer tag migration path/size");bundledTags=Files.readString(tagFile);}
            try{
                var tags=com.google.gson.JsonParser.parseString(bundledTags).getAsJsonObject();
                for(var entry:tags.entrySet())for(var member:entry.getValue().getAsJsonArray()){
                    String name=entry.getKey();net.momirealms.craftengine.core.util.Key.of(NS+name);
                    String id=member.getAsString();if(!id.startsWith(NS))throw new IOException("Invalid source skewer tag member: "+id);
                    if(!(at(rootNode,"items",id) instanceof MappingNode))continue;
                    Node settings=at(rootNode,"items",id,"settings"),existing=at(rootNode,"items",id,"settings","tags");
                    if(settings!=null&&!(settings instanceof MappingNode)||existing!=null&&!(existing instanceof SequenceNode))throw new IOException("Invalid skewer tag settings: "+id);
                    var values=new ArrayList<Node>();if(existing instanceof SequenceNode sequence)values.addAll(sequence.getValue());
                    if(values.stream().anyMatch(node->node instanceof ScalarNode scalar&&scalar.getValue().equals(NS+name)))continue;
                    values.add(text(NS+name));rootNode=put(rootNode,List.of("items",id,"settings","tags"),0,new SequenceNode(Tag.SEQ,values,DumperOptions.FlowStyle.BLOCK),true);count++;
                }
            }catch(com.google.gson.JsonParseException|IllegalStateException|NullPointerException error){throw new IOException("Invalid skewer tag migration metadata",error);}
        }
        Node lore=at(rootNode,"items",NS+"grill","data","lore");
        if(lore instanceof SequenceNode lines&&lines.getValue().stream().map(node->node instanceof ScalarNode scalar?scalar.getValue():"").toList().equals(List.of("<!i><gray>右键逐件放入材料","<!i><gray>潜行空手右键开始 / 空手取出"))){
            var value=new SequenceNode(Tag.SEQ,List.of(text("<!i><gray><lang:tooltip.kaleidoscope_grilling.grill.usage>")),DumperOptions.FlowStyle.BLOCK);rootNode=put(rootNode,List.of("items",NS+"grill","data","lore"),0,value,true);count++;
        }
        for(String name:List.of("canola_oil_bucket","secret_chili_oil_bucket","premium_chili_oil_bucket"))if(at(rootNode,"items",NS+name) instanceof MappingNode){
            Node next=put(rootNode,List.of("items",NS+name,"data","components","minecraft:max_stack_size"),0,new ScalarNode(Tag.INT,"1",null,null,DumperOptions.ScalarStyle.PLAIN),false);
            if(next!=rootNode){rootNode=next;count++;}
            var behavior=new MappingNode(Tag.MAP,new ArrayList<>(List.of(new NodeTuple(text("type"),text(NS+"world_oil_bucket")),new NodeTuple(text("block"),text(NS+name.substring(0,name.length()-7))))),DumperOptions.FlowStyle.BLOCK);
            next=put(rootNode,List.of("items",NS+name,"behavior"),0,behavior,false);if(next!=rootNode){rootNode=next;count++;}
            if(name.equals("premium_chili_oil_bucket")){next=put(rootNode,List.of("items",NS+name,"settings","craft_remainder"),0,text("minecraft:bucket"),false);if(next!=rootNode){rootNode=next;count++;}}
        }
        for(String name:List.of("braised_chicken_wings","green_pepper_squid_tentacles","houttuynia_stir_fried_pork","potato_beef_stew","red_sweet_potato_porridge","sour_spicy_noodles")){
            if(!(at(rootNode,"items",NS+name) instanceof MappingNode))continue;
            Node next=put(rootNode,List.of("items",NS+name,"data","components","minecraft:max_stack_size"),0,new ScalarNode(Tag.INT,"16",null,null,DumperOptions.ScalarStyle.PLAIN),false);
            if(next!=rootNode){rootNode=next;count++;}
        }
        if(at(rootNode,"items",NS+"oil_residue") instanceof MappingNode){
            Node behavior=yaml.compose(new StringReader("type: kaleidoscope_grilling:oil_residue\n"));
            Node next=put(rootNode,List.of("items",NS+"oil_residue","behavior"),0,behavior,false);
            if(next!=rootNode){rootNode=next;count++;}
        }
        Node next = migratePowder(rootNode, yaml);
        if (next != rootNode) {
            // Only restore packaged bytes if the entire file is exactly the previous migrator's output.
            // Otherwise keep operator edits and use the normal node-level migration and backup.
            if (count == 0 && bundledItems != null && matchesInjectedDefault(original, bundledItems, yaml)) {
                save(file, original, bundledItems);
                return 1;
            }
            rootNode = next;
            count++;
        }
        if(count>0){var writer=new StringWriter();yaml.serialize(rootNode,writer);save(file,original,writer.toString());}return count;
    }

    private static final String OLD_POWDER_USE = """
            consume_seconds: 1.5
            animation: bow
            has_consume_particles: false
            sound: minecraft:intentionally_empty
            """;

    private static Node migratePowder(Node root, Yaml yaml) throws IOException {
        if (!(at(root, "items", POWDER) instanceof MappingNode powder)) return root;
        Node components = at(powder, "data", "components");
        if (components != null && !(components instanceof MappingNode)) return root;
        Node direct = at(components, CONSUMABLE);
        if (direct != null && !OLD_POWDER_USE.equals(serialize(yaml, direct))) return root;
        if (at(components, "consumable") != null || at(components, "food") != null
                || at(components, "minecraft:food") != null) return root;

        // CE merges matching $$ blocks into their parent. Never append an unconditional component.
        if (components instanceof MappingNode map) {
            boolean versioned = map.getValue().stream().anyMatch(entry ->
                    entry.getKeyNode() instanceof ScalarNode key && key.getValue().startsWith("$$"));
            if (versioned) {
                Node guarded = at(map, "$$>=1.21.2", CONSUMABLE);
                if (direct == null || guarded == null || !OLD_POWDER_USE.equals(serialize(yaml, guarded))) return root;
            }
            if (direct != null) {
                var entries = new ArrayList<>(map.getValue());
                entries.removeIf(entry -> entry.getKeyNode() instanceof ScalarNode key && CONSUMABLE.equals(key.getValue()));
                var cleaned = new MappingNode(map.getTag(), entries, map.getFlowStyle());
                root = put(root, List.of("items", POWDER, "data", "components"), 0, cleaned, true);
                if (versioned) return root;
            }
        }

        // Pre-guard packs: preserve other components and upgrade only the shipped or absent use rule.
        Node modern = yaml.compose(new StringReader(OLD_POWDER_USE));
        Node legacy = yaml.compose(new StringReader("nutrition: 0\nsaturation: 0\ncan_always_eat: true\neat_seconds: 1.5\n"));
        Node next = put(root, List.of("items", POWDER, "data", "components", "$$>=1.21.2", CONSUMABLE), 0, modern, false);
        return put(next, List.of("items", POWDER, "data", "components", "$$<1.21.2", "minecraft:food"), 0, legacy, false);
    }

    private static boolean matchesInjectedDefault(byte[] original, String bundledItems, Yaml yaml) throws IOException {
        Node defaults = yaml.compose(new StringReader(bundledItems));
        if (at(defaults, "items", POWDER, "data", "components", "$$>=1.21.2", CONSUMABLE) == null) return false;
        Node injected = put(defaults, List.of("items", POWDER, "data", "components", CONSUMABLE), 0,
                yaml.compose(new StringReader(OLD_POWDER_USE)), false);
        return Arrays.equals(original, serialize(yaml, injected).getBytes(StandardCharsets.UTF_8));
    }

    private static String serialize(Yaml yaml, Node node) {
        var writer = new StringWriter();
        yaml.serialize(node, writer);
        return writer.toString();
    }
    private static int skewerBookTag(Path root)throws IOException {
        int count=0;
        for(String name:List.of("compat/cookery.yml","configuration/compat/cookery.yml")){
            Path logical=root.resolve(name);if(!Files.exists(logical))continue;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Skewer recipe points outside pack");
            byte[] original=Files.readAllBytes(file);var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
            var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));
            String recipe=NS+"record_skewer_recipe";Node type=at(tree,"recipes",recipe,"type"),ingredients=at(tree,"recipes",recipe,"ingredients");
            if(!(type instanceof ScalarNode scalar)||!scalar.getValue().equals("shapeless_transform")||!(ingredients instanceof SequenceNode sequence))continue;
            for(Node ingredient:sequence.getValue()){
                Node source=at(ingredient,"source"),items=at(ingredient,"items"),predicate=at(ingredient,"predicate");
                if(!(source instanceof ScalarNode flag)||!flag.getValue().equals("true")||!(items instanceof SequenceNode values)||!(predicate instanceof SequenceNode tests))continue;
                boolean recordable=false;for(Node test:tests.getValue())if(at(test,"type") instanceof ScalarNode key&&key.getValue().equals(NS+"recordable_skewer"))recordable=true;
                if(!recordable||values.getValue().stream().anyMatch(node->node instanceof ScalarNode value&&value.getValue().equals("#"+NS+"raw_skewers")))continue;
                values.getValue().add(0,text("#"+NS+"raw_skewers"));count++;
                var writer=new StringWriter();yaml.serialize(tree,writer);save(file,original,writer.toString());break;
            }
        }
        return count;
    }
    private static int skewerIngredients(Path root,String source,String tagSource)throws IOException {
        Path logical=root.resolve("configuration/recipe/skewers.yml");if(!Files.exists(logical))return 0;Path file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Skewer ingredients point outside pack");
        var defaults=load(source).getConfigurationSection(NS+"skewers");if(defaults==null)throw new IOException("Missing skewer selector template");var tags=com.google.gson.JsonParser.parseString(tagSource).getAsJsonObject();
        byte[] original=Files.readAllBytes(file);var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree=yaml.compose(new StringReader(new String(original,StandardCharsets.UTF_8)));int count=0;
        for(String id:defaults.getKeys(false)){
            List<String> selectors=defaults.getStringList(id+".ingredients");if(selectors.stream().noneMatch(value->value.contains("#"+NS)))continue;
            if(!(at(tree,NS+"skewers",id,"ingredients") instanceof SequenceNode current)||current.getValue().size()!=selectors.size())continue;
            boolean recognized=true;
            for(int slot=0;slot<selectors.size()&&recognized;slot++){
                if(!(current.getValue().get(slot) instanceof ScalarNode old)){recognized=false;break;}
                var expected=new HashSet<String>();
                for(String selector:selectors.get(slot).split("\\|")){
                    if(selector.startsWith("#"+NS)){
                        String name=selector.substring(NS.length()+1);if(!tags.has(name))throw new IOException("Missing skewer selector members: "+selector);
                        for(var member:tags.getAsJsonArray(name))expected.add(member.getAsString());
                    }else expected.add(selector);
                }
                recognized=expected.equals(new HashSet<>(Arrays.asList(old.getValue().split("\\|"))));
            }
            if(!recognized)continue;
            tree=put(tree,List.of(NS+"skewers",id,"ingredients"),0,new SequenceNode(Tag.SEQ,selectors.stream().map(ApplianceMigration::text).map(value->(Node)value).toList(),DumperOptions.FlowStyle.BLOCK),true);count++;
        }
        if(count>0){var writer=new StringWriter();yaml.serialize(tree,writer);save(file,original,writer.toString());}return count;
    }
    /** Undo only the shipped coupled five-slot + bowl-remainder pair, never a custom recipe. */
    public static int restoreSourceColdHouttuynia(Path pack, InputStream packedDefaults)throws IOException {
        String id=NS+"cold_houttuynia", relative="compat/grilling_bowls.yml";
        try(var zip=new ZipInputStream(Objects.requireNonNull(packedDefaults,"missing Cold Houttuynia template"))){
            for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry())if(entry.getName().equals(relative)){
                String template=new String(zip.readAllBytes(),StandardCharsets.UTF_8);
                return restoreSourceCold(pack,template,id,relative);
            }
        }
        throw new IOException("Missing source Cold Houttuynia template");
    }
    private record ColdEdit(Path file,byte[] before,String after){ }
    @SuppressWarnings("unchecked")
    private static int restoreSourceCold(Path pack,String template,String id,String relative)throws IOException {
        Path root=pack.toRealPath(); String recipePath="recipes."+id;
        var sourceRecipe=load(template).getConfigurationSection(recipePath);
        if(sourceRecipe==null||sourceRecipe.getList("ingredients",List.of()).size()!=4)throw new IOException("Expected source four-slot cold recipe");
        Map<String,Object> fresh=(Map<String,Object>)value(sourceRecipe);
        Map<String,Object> old=new LinkedHashMap<>(fresh);
        var five=new ArrayList<Object>(sourceRecipe.getList("ingredients",List.of()));five.add("minecraft:bowl");old.put("ingredients",five);
        Path itemPath=root.resolve("configuration/item/items.yml");if(!Files.isRegularFile(itemPath))return 0;
        itemPath=itemPath.toRealPath();if(!itemPath.startsWith(root))throw new IOException("Cold Houttuynia item file points outside pack");
        byte[] itemBefore=Files.readAllBytes(itemPath);var itemText=new String(itemBefore,StandardCharsets.UTF_8);
        var item=load(itemText).getConfigurationSection("items."+id+".data");if(item==null)return 0;
        Object refund=value(item.get("use_remainder"));
        if(refund!=null&&!Map.of("id","minecraft:bowl","count",1).equals(refund))return 0;
        if(item.contains("use-remainder"))return 0;

        var options=new LoaderOptions();options.setProcessComments(true);options.setAllowDuplicateKeys(false);options.setCodePointLimit(8_388_608);
        var dump=new DumperOptions();dump.setProcessComments(true);
        var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);
        var edits=new ArrayList<ColdEdit>();boolean found=false;
        for(String name:List.of(relative,"configuration/"+relative)){
            Path path=root.resolve(name);if(!Files.isRegularFile(path))continue;
            path=path.toRealPath();if(!path.startsWith(root))throw new IOException("Cold Houttuynia recipe file points outside pack");
            Path checked=path;if(edits.stream().anyMatch(e->e.file().equals(checked)))continue;
            byte[] original=Files.readAllBytes(path);String text=new String(original,StandardCharsets.UTF_8);
            Object existing=value(load(text).get(recipePath));if(existing==null)continue;
            found=true;if(fresh.equals(existing))continue;if(!old.equals(existing))return 0;
            Node tree=yaml.compose(new StringReader(text));
            var list=(SequenceNode)at(tree,"recipes",id,"ingredients");
            Node trimmed=new SequenceNode(Tag.SEQ,new ArrayList<>(list.getValue().subList(0,4)),list.getFlowStyle());
            var writer=new StringWriter();yaml.serialize(put(tree,List.of("recipes",id,"ingredients"),0,trimmed,true),writer);
            edits.add(new ColdEdit(path,original,writer.toString()));
        }
        if(!found)return 0;
        // Remove the bowl reward first. Even an interruption between writes cannot enable free bowls.
        int count=0;
        if(refund!=null){
            Node tree=yaml.compose(new StringReader(itemText));var data=(MappingNode)at(tree,"items",id,"data");
            var entries=data.getValue().stream().filter(x->!(x.getKeyNode() instanceof ScalarNode k&&k.getValue().equals("use_remainder"))).toList();
            if(entries.size()!=data.getValue().size()-1)throw new IOException("Cannot identify the exact old bowl remainder");
            data.setValue(new ArrayList<>(entries));
            var writer=new StringWriter();yaml.serialize(tree,writer);save(itemPath,itemBefore,writer.toString());count++;
        }
        for(var edit:edits){save(edit.file(),edit.before(),edit.after());count++;}
        return count;
    }
    private static ScalarNode text(String value){return new ScalarNode(Tag.STR,value,null,null,DumperOptions.ScalarStyle.PLAIN);}
    private static Node at(Node node,String... path)throws IOException{for(String name:path){if(!(node instanceof MappingNode map))return null;Node found=null;for(var entry:map.getValue())if(entry.getKeyNode() instanceof ScalarNode key&&key.getValue().equals(name)){if(found!=null)throw new IOException("Duplicate oil item configuration key: "+name);found=entry.getValueNode();}node=found;}return node;}
    private static Node put(Node original,List<String> path,int depth,Node value,boolean replace)throws IOException{
        if(depth==path.size()){if(original!=null&&!replace)return original;if(original!=null){value.setBlockComments(original.getBlockComments());value.setInLineComments(original.getInLineComments());value.setEndComments(original.getEndComments());}return value;}
        if(original!=null&&!(original instanceof MappingNode))return original;
        MappingNode old=original instanceof MappingNode map?map:new MappingNode(Tag.MAP,new ArrayList<>(),DumperOptions.FlowStyle.BLOCK);String name=path.get(depth);Node previous=at(old,name),next=put(previous,path,depth+1,value,replace);if(previous==next)return original;
        var entries=new ArrayList<>(old.getValue());boolean found=false;for(int i=0;i<entries.size();i++)if(entries.get(i).getKeyNode() instanceof ScalarNode key&&key.getValue().equals(name)){entries.set(i,new NodeTuple(key,next));found=true;break;}if(!found)entries.add(new NodeTuple(text(name),next));
        var result=new MappingNode(old.getTag(),entries,old.getFlowStyle());result.setBlockComments(old.getBlockComments());result.setInLineComments(old.getInLineComments());result.setEndComments(old.getEndComments());return result;
    }
    private static void save(Path file,byte[] original,String current)throws IOException {
        String hash=sha256(original).substring(0,16);
        Path backup=file.resolveSibling(file.getFileName()+".pre-native-appliances-"+hash+".bak");if(Files.exists(backup)){if(!Arrays.equals(Files.readAllBytes(backup),original))throw new IOException("Conflicting appliance backup");}else Files.write(backup,original,StandardOpenOption.CREATE_NEW);
        Path temp=Files.createTempFile(file.getParent(),"grilling-appliance-",".tmp");try{Files.writeString(temp,current,StandardCharsets.UTF_8);if(!Arrays.equals(Files.readAllBytes(file),original))throw new IOException("Appliance configuration changed during migration");
            try{Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException unavailable){Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
    private static boolean prototype(ConfigurationSection old,String name) {
        String id=NS+name;
        var settings=Map.of("hardness",1.5d,"resistance",6,"push_reaction","immoveable","item",id);
        var state=Map.of("state","minecraft:barrier","transparent",true,"entity_renderer",Map.of("item",id));
        Object loot=name.equals("big_vat")?Map.of("pools",List.of()):Map.of("pools",List.of(Map.of("rolls",1,"entries",List.of(Map.of("type","item","item",id)))));
        return old.getKeys(false).equals(Set.of("settings","behavior","state","loot"))&&Objects.equals(value(old.get("settings")),settings)&&Objects.equals(value(old.get("state")),state)
                &&Objects.equals(value(old.get("behavior")),Map.of("type",NS+"workstation","station",name))&&Objects.equals(value(old.get("loot")),loot);
    }
    private static YamlConfiguration load(String text)throws IOException {return net.kaleidoscope.lib.util.CeYaml.load(text);}
    private static Object value(Object object){if(object instanceof ConfigurationSection section)return value(section.getValues(false));if(object instanceof Map<?,?> map){var result=new LinkedHashMap<String,Object>();map.forEach((key,item)->result.put(key.toString(),value(item)));return result;}if(object instanceof List<?> list)return list.stream().map(ApplianceMigration::value).collect(java.util.stream.Collectors.toCollection(ArrayList::new));return object;}
}
