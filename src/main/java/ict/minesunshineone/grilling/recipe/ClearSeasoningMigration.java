package ict.minesunshineone.grilling.recipe;

import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.nodes.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Upgrade owned legacy recipes only; preserve operator overrides and unrelated nodes. */
public final class ClearSeasoningMigration {
    private static final String ENTRY="configuration/recipe/crafting.yml",NS="kaleidoscope_grilling:";
    private static final String OLD_EMPTY_POT = NS + "oil_pot_empty";
    private static final Map<String,String> PREPARATIONS=Map.of("prep_beef_chunks","minecraft:beef","prep_chicken_skin","minecraft:chicken","prep_chicken_wing","minecraft:chicken","prep_potato_slice","minecraft:potato","prep_carrot_dice","minecraft:carrot","prep_minced_houttuynia",NS+"houttuynia","prep_canola_powder",NS+"canola_seeds","onion_powder",NS+"onion");
    private ClearSeasoningMigration(){ }
    public static int apply(Path folder,InputStream archive)throws IOException{
        try(InputStream input=archive){
            Path logical=folder.resolve(ENTRY);if(!Files.exists(logical))return 0;Path root=folder.toRealPath(),file=logical.toRealPath();if(!file.startsWith(root))throw new IOException("Clear seasoning configuration leaves pack");
            byte[] original=Files.readAllBytes(file);LoaderOptions options=new LoaderOptions();options.setAllowDuplicateKeys(false);options.setProcessComments(true);options.setCodePointLimit(8_388_608);DumperOptions dump=new DumperOptions();dump.setProcessComments(true);dump.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);dump.setIndent(2);
            var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(options),new org.yaml.snakeyaml.representer.Representer(dump),dump,options);Node tree;
            try{String source=new String(original,StandardCharsets.UTF_8);yaml.load(source);tree=yaml.compose(new StringReader(source));}catch(org.yaml.snakeyaml.error.YAMLException invalid){throw new IOException("Invalid clear recipe configuration; original retained",invalid);}
            if(!(at(tree,"recipes") instanceof MappingNode recipes))return 0;var changes=new HashMap<String,String>();
            var removed=new HashSet<String>();
            // Modified or unindexed packs retain their crafting.yml when the installer writes .new.
            if (stockEmptyPot(at(recipes, OLD_EMPTY_POT))) removed.add(OLD_EMPTY_POT);
            PREPARATIONS.forEach((name,inputItem)->{String result=NS+(name.startsWith("prep_")?name.substring(5):name);if(preparationShortcut(at(recipes,NS+name),inputItem,result))removed.add(NS+name);});
            recipes.getValue().removeIf(entry->removed.contains(text(entry.getKeyNode())));
            for(String kind:List.of("empty","pending","special")){String key=NS+"clear_seasoning_"+kind,item=NS+(kind.equals("empty")?"empty_seasoning_bottle":kind+"_seasoning");if(legacy(at(recipes,key),item))changes.put(key,item);}
            if(changes.isEmpty()&&removed.isEmpty())return 0;if(input==null&&!changes.isEmpty())throw new IOException("Missing clear recipe migration template");Node defaults=null;
            if(!changes.isEmpty())try(var zip=new ZipInputStream(input)){for(ZipEntry entry;(entry=zip.getNextEntry())!=null;)if(entry.getName().equals(ENTRY)){defaults=yaml.compose(new StringReader(new String(zip.readAllBytes(),StandardCharsets.UTF_8)));break;}}
            for(int index=0;index<recipes.getValue().size();index++){NodeTuple entry=recipes.getValue().get(index);String key=text(entry.getKeyNode());if(!changes.containsKey(key))continue;Node replacement=at(at(defaults,"recipes"),key);if(!"shapeless_transform".equals(text(at(replacement,"type")))||!(at(replacement,"transform_processors") instanceof SequenceNode))throw new IOException("Incomplete clear recipe transform template");recipes.getValue().set(index,new NodeTuple(entry.getKeyNode(),replacement));}
            StringWriter output=new StringWriter();yaml.serialize(tree,output);byte[] next=output.toString().getBytes(StandardCharsets.UTF_8);yaml.load(output.toString());
            if(!Arrays.equals(original,Files.readAllBytes(file)))throw new IOException("Clear recipe configuration changed while preparing upgrade");
            String hash;try{hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original)).substring(0,12);}catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
            Path backup=file.resolveSibling(file.getFileName()+".pre-clear-seasoning-"+hash);if(Files.isSymbolicLink(backup))throw new IOException("Clear recipe backup is a link");if(Files.exists(backup)){if(!Arrays.equals(original,Files.readAllBytes(backup)))throw new IOException("Clear recipe backup differs");}else Files.write(backup,original,StandardOpenOption.CREATE_NEW);
            Path temporary=Files.createTempFile(file.getParent(),"clear-seasoning-",".tmp");try{Files.write(temporary,next);if(!Arrays.equals(original,Files.readAllBytes(file)))throw new IOException("Clear recipe configuration changed before commit");Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(temporary);}
            return changes.size()+removed.size();
        }
    }
    private static boolean stockEmptyPot(Node node) {
        return node instanceof MappingNode recipe
                && keys(recipe).equals(Set.of("type", "pattern", "ingredients", "result"))
                && "shaped".equals(text(at(recipe, "type")))
                && at(recipe, "pattern") instanceof SequenceNode pattern
                && pattern.getValue().stream().map(ClearSeasoningMigration::text).toList().equals(List.of("B B", "B B", " B "))
                && at(recipe, "ingredients") instanceof MappingNode ingredients
                && keys(ingredients).equals(Set.of("B")) && "minecraft:brick".equals(text(at(ingredients, "B")))
                && at(recipe, "result") instanceof MappingNode result
                && keys(result).equals(Set.of("id", "count")) && OLD_EMPTY_POT.equals(text(at(result, "id")))
                && at(result, "count") instanceof ScalarNode count && Tag.INT.equals(count.getTag()) && "1".equals(count.getValue());
    }
    private static boolean preparationShortcut(Node node,String input,String resultItem){
        if(!(node instanceof MappingNode map)||!keys(map).equals(Set.of("type","ingredients","result"))||!"shapeless".equals(text(at(map,"type"))))return false;
        if(!(at(map,"ingredients") instanceof SequenceNode ingredients)||ingredients.getValue().size()!=2||!ingredients.getValue().stream().map(ClearSeasoningMigration::text).collect(java.util.stream.Collectors.toSet()).equals(Set.of(input,"minecraft:flint")))return false;
        Node result=at(map,"result");return result instanceof MappingNode output&&keys(output).equals(Set.of("id","count"))&&resultItem.equals(text(at(result,"id")))&&"2".equals(text(at(result,"count")));
    }
    private static boolean legacy(Node node,String item){
        if(!(node instanceof MappingNode map)||!keys(map).equals(Set.of("type","ingredients","result")))return false;String type=text(at(map,"type"));if(type==null||!Set.of("shapeless","minecraft:shapeless","crafting_shapeless").contains(type))return false;
        if(!(at(map,"ingredients") instanceof SequenceNode inputs)||inputs.getValue().size()!=1||!item.equals(text(inputs.getValue().getFirst())))return false;
        if(!(at(map,"result") instanceof MappingNode result)||!Set.of(Set.of("id","count"),Set.of("id")).contains(keys(result))||!(NS+"empty_seasoning_bottle").equals(text(at(result,"id"))))return false;
        Node count=at(result,"count");return count==null||"1".equals(text(count));
    }
    private static Set<String> keys(MappingNode node){var keys=new HashSet<String>();for(NodeTuple entry:node.getValue())keys.add(text(entry.getKeyNode()));return keys;}
    private static String text(Node node){return node instanceof ScalarNode scalar?scalar.getValue():null;}
    private static Node at(Node node,String key){if(node instanceof MappingNode map)for(NodeTuple entry:map.getValue())if(key.equals(text(entry.getKeyNode())))return entry.getValueNode();return null;}
}
