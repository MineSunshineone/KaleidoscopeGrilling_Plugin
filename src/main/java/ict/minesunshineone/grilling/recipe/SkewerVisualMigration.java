package ict.minesunshineone.grilling.recipe;

import com.google.gson.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.ZipInputStream;

/** Upgrade only recognized source model nodes, preserving the rest of each installed item. */
public final class SkewerVisualMigration {
    private static final String ITEMS="configuration/item/items.yml",PLATE="configuration/item/skewer_plate.yml",TEMPLATES="configuration/template/skewer_models.yml",VISUALS="configuration/item/grill_contents.yml",EATING="configuration/item/skewer_eating.yml",LEGACY="migrations/skewer-models.json",PROFILE="kaleidoscope_grilling:skewer_visuals.kaleidoscope_grilling:grill";
    private static final Gson GSON=new Gson();
    private SkewerVisualMigration(){ }
    private record Change(Path file,byte[] before,YamlConfiguration after,int count) { }
    public static int apply(Path pack,InputStream input)throws IOException {
        if(input==null)throw new IOException("Missing skewer model templates");var sources=new HashMap<String,String>();
        var required=Set.of(ITEMS,PLATE,TEMPLATES,VISUALS,EATING,LEGACY);
        try(var zip=new ZipInputStream(input)){java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null)if(required.contains(entry.getName())){byte[] bytes=zip.readNBytes(8_388_609);if(bytes.length>8_388_608)throw new IOException("Oversized skewer model template");sources.put(entry.getName(),new String(bytes,StandardCharsets.UTF_8));}}
        if(sources.size()!=required.size())throw new IOException("Incomplete skewer model templates");
        Path root=pack.toRealPath();var expected=JsonParser.parseString(sources.get(LEGACY)).getAsJsonObject();var changes=new ArrayList<Change>();
        for(String name:List.of(ITEMS,PLATE))if(Files.exists(root.resolve(name))){
            Path file=inside(root,name);byte[] before=Files.readAllBytes(file);var current=load(new String(before,StandardCharsets.UTF_8));var defaults=load(sources.get(name));int count=0;
            for(String id:expected.keySet()){
                String path="items."+id+".model";if(!current.contains(path))continue;Object replacement=plain(defaults.get(path));
                if(replacement==null)throw new IOException("Missing composed model: "+id);
                var old=GSON.toJsonTree(plain(current.get(path)));boolean identical=old.equals(GSON.toJsonTree(replacement));
                boolean recognized=identical;String fingerprint=fingerprint(old);for(var model:expected.getAsJsonArray(id))if(model.getAsString().equals(fingerprint))recognized=true;
                if(!recognized)throw new IOException("Customized skewer model requires a merge; original retained: "+id);
                if(!identical){current.set(path,replacement);count++;}
                String components="items."+id+".data.components.";
                for(String key:List.of("minecraft:food","minecraft:consumable"))if(!current.contains(components+key)&&defaults.contains(components+key)){current.createSection(components+key,(Map<?,?>)plain(defaults.get(components+key)));count++;}
                String duration=components+"minecraft:consumable.consume_seconds";double seconds=current.getDouble(duration,-1);
                if((seconds==1.25||seconds==1.6)&&defaults.contains(duration)&&seconds!=defaults.getDouble(duration)){current.set(duration,defaults.getDouble(duration));count++;}
                String sound=components+"minecraft:consumable.sound";
                if(defaults.contains(sound)&&(!current.contains(sound)||current.getString(sound).equals("minecraft:entity.generic.eat"))&&!Objects.equals(current.get(sound),defaults.get(sound))){current.set(sound,defaults.get(sound));count++;}
            }
            if(count>0)changes.add(new Change(file,before,current,count));
        }
        if(Files.exists(root.resolve(TEMPLATES))){
            Path file=inside(root,TEMPLATES);byte[] before=Files.readAllBytes(file);var current=load(new String(before,StandardCharsets.UTF_8));var fresh=load(sources.get(TEMPLATES)).getConfigurationSection("templates");int count=0;
            if(fresh==null)throw new IOException("Missing skewer color templates");
            for(String id:fresh.getKeys(false))if(!current.contains("templates."+id)){current.set("templates."+id,plain(fresh.get(id)));count++;}
            if(count>0)changes.add(new Change(file,before,current,count));
        }
        if(Files.exists(root.resolve(VISUALS))){
            Path file=inside(root,VISUALS);byte[] before=Files.readAllBytes(file);var current=load(new String(before,StandardCharsets.UTF_8));var fresh=load(sources.get(VISUALS));int count=0;
            if(current.getConfigurationSection(PROFILE)==null)throw new IOException("Missing installed skewer visual profile; original retained");
            for(String key:List.of("composed","failed_sources","revision"))if(!current.contains(PROFILE+"."+key)){current.set(PROFILE+"."+key,plain(fresh.get(PROFILE+"."+key)));count++;}
            var models=fresh.getConfigurationSection("items");if(models==null)throw new IOException("Missing skewer display models");
            for(String id:models.getKeys(false))if(!current.contains("items."+id)){current.set("items."+id,plain(models.get(id)));count++;}
            if(count>0)changes.add(new Change(file,before,current,count));
        }
        if(Files.exists(root.resolve(EATING))){
            Path file=inside(root,EATING);byte[] before=Files.readAllBytes(file);var current=load(new String(before,StandardCharsets.UTF_8));var fresh=load(sources.get(EATING)).getConfigurationSection("kaleidoscope_grilling:skewer_eating");int count=0;
            if(fresh==null)throw new IOException("Missing source eating HUD definitions");
            for(String id:fresh.getKeys(false)){
                String path="kaleidoscope_grilling:skewer_eating."+id;
                if(current.contains(path+".profile")&&!current.contains(path+".hud")){current.createSection(path+".hud",(Map<?,?>)plain(fresh.get(id+".hud")));count++;}
            }
            if(count>0)changes.add(new Change(file,before,current,count));
        }
        int changed=0;for(var change:changes){save(change);changed+=change.count;}return changed;
    }
    private static Path inside(Path root,String name)throws IOException {Path file=root.resolve(name).toRealPath();if(!file.startsWith(root))throw new IOException("Skewer configuration points outside pack");return file;}
    private static YamlConfiguration load(String value)throws IOException {return ict.minesunshineone.kaleidoscope.util.CeYaml.load(value);}
    static Object plain(Object value){if(value instanceof ConfigurationSection section)return plain(section.getValues(false));if(value instanceof Map<?,?> map){var result=new LinkedHashMap<String,Object>();map.forEach((key,item)->result.put(key.toString(),plain(item)));return result;}if(value instanceof List<?> list)return list.stream().map(SkewerVisualMigration::plain).collect(java.util.stream.Collectors.toCollection(ArrayList::new));return value;}
    static String fingerprint(JsonElement value){try{var canonical=new StringBuilder();canonical(value,canonical);return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException error){throw new IllegalStateException(error);}}
    private static void canonical(JsonElement value,StringBuilder text){
        if(value.isJsonPrimitive()){var primitive=value.getAsJsonPrimitive();text.append(primitive.isNumber()?new java.math.BigDecimal(primitive.getAsString()).stripTrailingZeros().toPlainString():primitive.toString());}
        else if(value.isJsonArray()){text.append('[');boolean first=true;for(var child:value.getAsJsonArray()){if(!first)text.append(',');first=false;canonical(child,text);}text.append(']');}
        else if(value.isJsonObject()){text.append('{');boolean first=true;for(var key:new TreeSet<>(value.getAsJsonObject().keySet())){if(!first)text.append(',');first=false;text.append(new JsonPrimitive(key)).append(':');canonical(value.getAsJsonObject().get(key),text);}text.append('}');}
        else text.append("null");
    }
    private static void save(Change change)throws IOException {
        String hash;try{hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(change.before)).substring(0,16);}catch(NoSuchAlgorithmException error){throw new IllegalStateException(error);}
        Path backup=change.file.resolveSibling(change.file.getFileName()+".pre-skewer-models-"+hash+".bak");
        if(Files.exists(backup)){if(!Arrays.equals(Files.readAllBytes(backup),change.before))throw new IOException("Conflicting skewer model backup");}else Files.write(backup,change.before,StandardOpenOption.CREATE_NEW);
        Path temporary=Files.createTempFile(change.file.getParent(),"skewer-models-",".tmp");
        try{Files.writeString(temporary,change.after.saveToString(),StandardCharsets.UTF_8);if(!Arrays.equals(Files.readAllBytes(change.file),change.before))throw new IOException("Skewer configuration changed during migration");
            try{Files.move(temporary,change.file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException unavailable){Files.move(temporary,change.file,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temporary);}
    }
}
