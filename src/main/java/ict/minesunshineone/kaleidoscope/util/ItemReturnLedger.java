package ict.minesunshineone.kaleidoscope.util;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Full item bytes awaiting confirmed delivery, without replaying their source action. */
public final class ItemReturnLedger {
    public record Entry(UUID ticket,UUID player,byte[] item){
        public Entry{item=item.clone();if(item.length==0||item.length>2_097_152)throw new IllegalArgumentException("Invalid saved item size");}
        @Override public byte[] item(){return item.clone();}
    }
    private final Path file;
    private final Map<UUID,Entry> entries=new LinkedHashMap<>();
    private final Set<UUID> owners=new HashSet<>();
    public ItemReturnLedger(Path file)throws IOException{
        this.file=file;
        if(!Files.exists(file))return;
        if(Files.size(file)>67_108_864)throw new IOException("Item returns file is too large; retained unchanged");
        var lines=Files.readAllLines(file,java.nio.charset.StandardCharsets.US_ASCII);
        try{
            if(lines.isEmpty()||!lines.getFirst().equals("v1"))throw new IllegalArgumentException("Unknown item return version");
            for(String line:lines.subList(1,lines.size())){
                String[] fields=line.split("\\|",-1);if(fields.length!=3||fields[2].length()>2_796_204)throw new IllegalArgumentException("Invalid item return record");
                var entry=new Entry(UUID.fromString(fields[0]),UUID.fromString(fields[1]),Base64.getDecoder().decode(fields[2]));
                if(!entry.ticket().toString().equals(fields[0])||!entry.player().toString().equals(fields[1])||entries.putIfAbsent(entry.ticket(),entry)!=null)throw new IllegalArgumentException("Duplicate or noncanonical item return");
                owners.add(entry.player());
            }
        }catch(IllegalArgumentException invalid){throw new IOException("Invalid item return file; original retained",invalid);}
    }
    public synchronized Entry first(UUID player){return !owners.contains(player)?null:entries.values().stream().filter(entry->entry.player().equals(player)).findFirst().orElse(null);}
    public synchronized List<Entry> entries(UUID player){return !owners.contains(player)?List.of():entries.values().stream().filter(entry->entry.player().equals(player)).toList();}
    public synchronized boolean contains(Entry entry){return entries.get(entry.ticket())==entry;}
    public synchronized void remember(UUID ticket,UUID player,byte[] item)throws IOException{
        var entry=new Entry(ticket,player,item);var old=entries.putIfAbsent(ticket,entry);
        if(old!=null){if(!old.player().equals(player)||!Arrays.equals(old.item,item))throw new IllegalArgumentException("Return ticket changed contents");return;}
        owners.add(player);
        // Keep an in-memory return if the filesystem fails; the caller reports lost durability.
        save();
    }
    public synchronized boolean acknowledge(Entry entry)throws IOException{return acknowledgeAll(List.of(entry));}
    public synchronized boolean acknowledgeAll(List<Entry> delivered)throws IOException{
        if(delivered.stream().anyMatch(entry->!contains(entry)))return false;
        for(var entry:delivered)entries.remove(entry.ticket());
        try{save();var retained=new HashSet<UUID>();for(var entry:entries.values())retained.add(entry.player());owners.retainAll(retained);return true;}
        catch(IOException error){for(var entry:delivered)entries.put(entry.ticket(),entry);throw error;}
    }
    private void save()throws IOException{
        Files.createDirectories(file.toAbsolutePath().getParent());var text=new StringBuilder("v1\n");
        for(var entry:entries.values())text.append(entry.ticket()).append('|').append(entry.player()).append('|').append(Base64.getEncoder().encodeToString(entry.item)).append('\n');
        Path temporary=file.resolveSibling(file.getFileName()+".tmp");Files.writeString(temporary,text,java.nio.charset.StandardCharsets.US_ASCII);
        Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
}
