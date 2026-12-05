package ict.minesunshineone.kaleidoscope.effect;

import java.util.*;

/** Remaining game ticks, including weaker effects hidden under a stronger dose. */
public final class EffectClock {
    // Heat can double merged cocktails beyond 31 days; match native signed-int duration storage.
    public static final int MAX_TICKS = Integer.MAX_VALUE;
    private final Map<String, List<Layer>> layers = new TreeMap<>();

    private static final class Layer {
        final int amplifier;
        int ticks;
        Layer(int amplifier, int ticks) { this.amplifier = amplifier; this.ticks = ticks; }
    }

    public void add(String id, int ticks, int amplifier) {
        validate(id,ticks,amplifier);
        List<Layer> entries = layers.computeIfAbsent(id, key -> new ArrayList<>());
        for (Layer entry : entries) {
            if (entry.amplifier == amplifier) { entry.ticks = Math.max(entry.ticks, ticks); return; }
        }
        if (layers.values().stream().mapToInt(List::size).sum() >= 128) throw new IllegalArgumentException("Too many effect layers");
        entries.add(new Layer(amplifier, ticks));
    }
    public static void validate(String id,int ticks,int amplifier){
        if (!id.matches("[a-z0-9_]+:[a-z0-9_/]+") || ticks < 1 || ticks > MAX_TICKS || amplifier < 0 || amplifier > 255) {
            throw new IllegalArgumentException("Invalid custom effect: " + id);
        }
    }

    public Set<String> tick() {
        Set<String> expired = new HashSet<>();
        for (Iterator<Map.Entry<String, List<Layer>>> iterator = layers.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<String, List<Layer>> entry = iterator.next();
            entry.getValue().removeIf(layer -> --layer.ticks <= 0);
            if (entry.getValue().isEmpty()) { expired.add(entry.getKey()); iterator.remove(); }
        }
        return expired;
    }

    public Map<String, Integer> active() {
        Map<String, Integer> result = new HashMap<>();
        layers.forEach((id, entries) -> entries.stream().mapToInt(layer -> layer.amplifier).max().ifPresent(level -> result.put(id, level)));
        return Map.copyOf(result);
    }
    public Map<String, Integer> durations() {
        Map<String, Integer> result = new HashMap<>();
        layers.forEach((id, entries) -> entries.stream().max(Comparator.comparingInt(layer -> layer.amplifier)).ifPresent(layer -> result.put(id, layer.ticks)));
        return Map.copyOf(result);
    }
    public int remaining(String id){var entries=layers.get(id);if(entries==null)return 0;Layer selected=null;for(var entry:entries)if(selected==null||entry.amplifier>selected.amplifier)selected=entry;return selected==null?0:selected.ticks;}
    public boolean boostNew(Map<String, Integer> before) {
        boolean changed = false;
        for (var entry : layers.entrySet()) {
            if (entry.getKey().equals("kaleidoscope_grilling:invincible")) continue;
            Layer active = entry.getValue().stream().max(Comparator.comparingInt(layer -> layer.amplifier)).orElseThrow();
            int duration = HotFoodRules.duration(before.getOrDefault(entry.getKey(), 0), active.ticks);
            if (duration == active.ticks) continue;
            active.ticks = duration;
            // Source removes/re-adds the visible effect, dropping hidden weaker instances.
            entry.getValue().clear(); entry.getValue().add(active); changed = true;
        }
        return changed;
    }

    public void remove(String id) { layers.remove(id); }
    public void clear(){layers.clear();}
    public void spend(String id, int ticks) {
        List<Layer> entries = layers.get(id);
        if (entries == null) return;
        Layer active = entries.stream().max(Comparator.comparingInt(layer -> layer.amplifier)).orElse(null);
        if (active != null) active.ticks -= ticks;
        entries.removeIf(layer -> layer.ticks <= 0);
        if (entries.isEmpty()) layers.remove(id);
    }
    public boolean isEmpty() { return layers.isEmpty(); }

    public String encode() {
        List<String> result = new ArrayList<>();
        layers.forEach((id, entries) -> entries.forEach(layer -> result.add(id + "," + layer.amplifier + "," + layer.ticks)));
        return String.join(";", result);
    }

    public static EffectClock decode(String text) {
        EffectClock clock = new EffectClock();
        if (text.isEmpty()) return clock;
        String[] rows = text.split(";", -1);
        if (rows.length > 128) throw new IllegalArgumentException("Too many saved effects");
        for (String row : rows) {
            String[] values = row.split(",", -1);
            if (values.length != 3) throw new IllegalArgumentException("Invalid saved effect");
            clock.add(values[0], Integer.parseInt(values[2]), Integer.parseInt(values[1]));
        }
        return clock;
    }
}
