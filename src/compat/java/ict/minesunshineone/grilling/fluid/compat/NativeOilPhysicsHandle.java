package ict.minesunshineone.grilling.fluid.compat;

import java.util.Collection;
import java.util.UUID;

/** Lifecycle contract for version-specific native oil entity physics implementations. */
public interface NativeOilPhysicsHandle extends AutoCloseable {
    void bindPathStates(Collection<?> values);

    void enabled(boolean value);

    boolean ready();

    void forget(UUID id);

    @Override
    void close();
}
