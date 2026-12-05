package ict.minesunshineone.grilling.item;

import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Injected into the server loader; native elapsed queries only perform a JDK map lookup. */
public final class SkewerUseClock {
    public static final ConcurrentMap<UUID,Integer> offsets=new ConcurrentHashMap<>();
    public static final AtomicBoolean installed=new AtomicBoolean();
    private SkewerUseClock(){ }
    public static int elapsed(UUID actor,int original){return Math.max(0,original-offsets.getOrDefault(actor,0));}
}
