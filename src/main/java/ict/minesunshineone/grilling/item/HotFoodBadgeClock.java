package ict.minesunshineone.grilling.item;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Only immutable identity and numeric owner-published clocks are read from packet threads. */
public final class HotFoodBadgeClock {
    public static final long LEGACY_MILLIS=100_000_000_000L;
    public final Object actor;public final UUID world;
    public volatile boolean active=true;
    private volatile long ticks,millis;
    private volatile boolean prime=true;
    private final AtomicLong nextTick=new AtomicLong(Long.MAX_VALUE),nextMillis=new AtomicLong(Long.MAX_VALUE);
    private final AtomicLong nextFrame=new AtomicLong(Long.MAX_VALUE);
    public HotFoodBadgeClock(Object actor,UUID world,long ticks,long millis){this.actor=actor;this.world=world;publish(ticks,millis);}
    public void publish(long ticks,long millis){if(ticks<this.ticks)prime=true;this.ticks=ticks;this.millis=millis;}
    public long ticks(){return ticks;}
    static long frameBoundary(long ticks){long group=ticks/4;return group>=Long.MAX_VALUE/4?Long.MAX_VALUE:(group+1)*4-(ticks<=-4?3:0);}
    public void requestFrame(long observedTicks){if(active)nextFrame.accumulateAndGet(frameBoundary(observedTicks),Math::min);}
    public boolean frameDue(){return active&&ticks>=nextFrame.get();}
    public void framesRefreshed(){nextFrame.set(Long.MAX_VALUE);}
    public void retryFrames(){nextFrame.set(Long.MIN_VALUE);}
    public boolean observe(long until){if(!active||until<=(until>LEGACY_MILLIS?millis:ticks))return false;(until>LEGACY_MILLIS?nextMillis:nextTick).accumulateAndGet(until,Math::min);return true;}
    public boolean due(){return active&&(prime||ticks>=nextTick.get()||millis>=nextMillis.get());}
    public void refreshed(){prime=false;nextTick.set(Long.MAX_VALUE);nextMillis.set(Long.MAX_VALUE);}
    public void retry(){prime=true;}
}
