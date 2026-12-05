package ict.minesunshineone.grilling.recipe;

import java.util.List;

public final class SkewerPlateRules {
    public static final int CAPACITY = 5, USE_TICKS = 16;
    public static final int COLOR_STRIDE=352,MODEL_COLORS=CAPACITY*COLOR_STRIDE;
    private static final float[][][] LAYOUTS = {{}, {{8,4,6.3f,0}}, {{5.6f,4.15f,5.95f,0},{10.4f,4.2f,5.9f,0}},
            {{5.6f,3.95f,6.35f,0},{10.4f,4,6.3f,0},{8,7.375f,7.65f,-22.5f}},
            {{8,3.95f,6.35f,0},{12.55f,4,6.3f,0},{3.45f,4,6.3f,0},{8,7.325f,7.7f,-45}},
            {{8,3.95f,6.35f,0},{12.55f,4,6.3f,0},{3.45f,4,6.3f,0},{10.4f,7.325f,7.4f,-22.5f},{5.7f,7.375f,7.35f,-22.5f}}};
    private SkewerPlateRules() { }
    public static float[][] slots(int count) {
        if (count < 0 || count > CAPACITY) throw new IllegalArgumentException("Invalid plate slot count");
        float[][] result = new float[count][];
        for (int index = 0; index < count; index++) result[index] = LAYOUTS[count][index].clone();
        return result;
    }
    public static int highest(List<Integer> nutrition) {
        if (nutrition.size() > CAPACITY) throw new IllegalArgumentException("Overfilled skewer plate");
        int selected = -1, value = Integer.MIN_VALUE;
        for (int index = 0; index < nutrition.size(); index++) if (nutrition.get(index) > value) { value = nutrition.get(index); selected = index; }
        return selected;
    }
    public static List<Float> modelFloats(List<Integer> sources) {
        if(sources.size()>CAPACITY)throw new IllegalArgumentException("Invalid plate visual count");
        var values=new java.util.ArrayList<Float>(6);values.add((float)sources.size());
        for(int slot=0;slot<CAPACITY;slot++){
            int source=slot<sources.size()?sources.get(slot):0;if(source<0||source>31)throw new IllegalArgumentException("Invalid plate skewer source");values.add((float)source);
        }
        return values;
    }
    public static List<String> modelStrings(List<String> names,List<Integer> states) {
        if(names.size()>CAPACITY||names.size()!=states.size())throw new IllegalArgumentException("Invalid plate visual count");
        var values=new java.util.ArrayList<String>(10);values.addAll(names);while(values.size()<CAPACITY)values.add("");
        for(int slot=0;slot<CAPACITY;slot++){
            int state=slot<states.size()?states.get(slot):0;if(state<0||state>63)throw new IllegalArgumentException("Invalid plate skewer state");
            // Preserve the original range override's fallback for malformed/gapped saved variants.
            if((state>>4)==0)state=0;else if(((state>>2)&3)==0)state&=48;
            values.add(Integer.toString(state));
        }
        return values;
    }
    public static List<Integer> modelColors(List<List<Integer>> parts) {
        if(parts.size()>CAPACITY)throw new IllegalArgumentException("Invalid plate color count");
        var values=new java.util.ArrayList<>(java.util.Collections.nCopies(MODEL_COLORS,0xFFFFFF));
        for(int slot=0;slot<parts.size();slot++){
            var colors=parts.get(slot);if(!colors.isEmpty()&&colors.size()!=COLOR_STRIDE)throw new IllegalArgumentException("Invalid plated skewer colors");
            for(int cell=0;cell<colors.size();cell++){int rgb=colors.get(cell);if(rgb<0||rgb>0xFFFFFF)throw new IllegalArgumentException("Invalid plate RGB");values.set(slot*COLOR_STRIDE+cell,rgb);}
        }
        return values;
    }
}
