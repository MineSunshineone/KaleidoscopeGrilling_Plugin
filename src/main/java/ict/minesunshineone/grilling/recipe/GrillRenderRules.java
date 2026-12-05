package ict.minesunshineone.grilling.recipe;

import net.momirealms.craftengine.core.util.Direction;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.Random;

public final class GrillRenderRules {
    public static final long DURATION_NANOS=700_000_000L;
    public static final long NO_ANIMATION=Long.MIN_VALUE;
    public record Pose(Vector3f translation,Quaternionf rotation,byte context) { }
    private GrillRenderRules(){ }
    public static float progress(long started,long now){return started==NO_ANIMATION?1:Math.clamp((float)(now-started)/DURATION_NANOS,0,1);}
    public static float[] heights(long position,int flips){var random=new Random(position^((long)flips*341873128712L));return new float[]{.28f+random.nextFloat()*.10f,.28f+random.nextFloat()*.10f,.28f+random.nextFloat()*.10f};}
    public static Pose pose(Direction facing,int slot,int flips,float progress,float height,boolean skewer) {
        if(slot<0||slot>=3||flips<0||flips>4||!Float.isFinite(progress)||progress<0||progress>1)throw new IllegalArgumentException("Invalid grill render frame");
        boolean moving=flips>0&&progress<1;float angle=(float)Math.toRadians((moving?flips-1+progress:flips)*180f);
        float lift=moving?height*(float)Math.sin((float)Math.PI*progress):0;
        float yaw=switch(facing){case EAST->-(float)Math.PI/2;case SOUTH->-(float)Math.PI;case WEST->-3*(float)Math.PI/2;default->0;};
        var rotation=new Quaternionf().rotateY(yaw);Vector3f translation;
        if(skewer){var local=new Quaternionf().rotateZ(angle);translation=new Vector3f(0,7/16f,1.75f/16).rotate(local).add((3f+slot*5f)/16-.5f,5/16f+lift-.5f,6.25f/16-.5f).rotate(rotation);rotation.mul(local);}
        else {translation=new Vector3f((3f+slot*5f)/16-.5f,.30f+lift-.5f,0).rotate(rotation);rotation.rotateX((float)Math.PI/2).rotateY(angle);}
        return new Pose(translation,rotation,(byte)(skewer?0:8));
    }
}
