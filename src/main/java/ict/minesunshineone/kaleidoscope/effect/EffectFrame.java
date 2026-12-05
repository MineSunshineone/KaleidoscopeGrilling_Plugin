package ict.minesunshineone.kaleidoscope.effect;

import java.util.ArrayDeque;
import java.util.function.*;

/** Native-style updates made during effect callbacks are applied after the current decay. */
public final class EffectFrame {
    private final ArrayDeque<Runnable> pending=new ArrayDeque<>();
    private boolean active;
    public boolean active(){return active;}
    public void defer(Runnable update){if(!active)throw new IllegalStateException("Effect update outside a tick");pending.addLast(update);}
    public void run(Runnable tick,Runnable decay,BooleanSupplier valid,Consumer<RuntimeException> errors){
        if(active)throw new IllegalStateException("Recursive effect tick");active=true;
        try{attempt(tick,errors);attempt(decay,errors);}finally{active=false;}
        while(!pending.isEmpty()){if(!valid.getAsBoolean()){pending.clear();return;}attempt(pending.removeFirst(),errors);}
    }
    private static void attempt(Runnable action,Consumer<RuntimeException> errors){try{action.run();}catch(RuntimeException error){errors.accept(error);}}
}
