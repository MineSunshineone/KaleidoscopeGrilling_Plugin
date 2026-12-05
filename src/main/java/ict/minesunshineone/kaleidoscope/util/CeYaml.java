package ict.minesunshineone.kaleidoscope.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.nodes.*;
import java.io.*;
import java.util.*;

/** CE mapping keys are strings; Bukkit's YAML 1.1 constructor otherwise turns nested `on` into true. */
public final class CeYaml {
    private CeYaml(){ }
    public static YamlConfiguration load(String text)throws IOException{
        var result=new YamlConfiguration();result.options().parseComments(true);
        try{
            var loader=new LoaderOptions();loader.setProcessComments(true);loader.setCodePointLimit(8_388_608);var dumper=new DumperOptions();dumper.setProcessComments(true);
            var yaml=new Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(loader),new org.yaml.snakeyaml.representer.Representer(dumper),dumper,loader);Node root=yaml.compose(new StringReader(text));var output=new StringWriter();
            if(root!=null){keys(root,new IdentityHashMap<>());yaml.serialize(root,output);}result.loadFromString(output.toString());return result;
        }catch(org.yaml.snakeyaml.error.YAMLException|org.bukkit.configuration.InvalidConfigurationException|IllegalArgumentException error){throw new IOException("Invalid CE configuration; original retained",error);}
    }
    private static void keys(Node node,IdentityHashMap<Node,Boolean> visited)throws IOException{
        if(visited.containsKey(node)){if(visited.get(node))throw new IOException("Recursive CE configuration; original retained");return;}visited.put(node,true);
        if(node instanceof MappingNode map){
            var entries=map.getValue();for(int i=0;i<entries.size();i++){
                var entry=entries.get(i);if(!(entry.getKeyNode() instanceof ScalarNode old))throw new IOException("CE mapping key must be a scalar");
                if(!old.getTag().equals(Tag.STR)&&!old.getTag().equals(Tag.MERGE)){
                    var key=new ScalarNode(Tag.STR,old.getValue(),null,null,DumperOptions.ScalarStyle.DOUBLE_QUOTED);key.setBlockComments(old.getBlockComments());key.setInLineComments(old.getInLineComments());key.setEndComments(old.getEndComments());entries.set(i,new NodeTuple(key,entry.getValueNode()));
                }
                keys(entry.getValueNode(),visited);
            }
        }else if(node instanceof SequenceNode list)for(Node item:list.getValue())keys(item,visited);
        visited.put(node,false);
    }
}
