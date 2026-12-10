package ict.minesunshineone.grilling.fluid.compat;

import java.util.Collection;

/** Lifecycle contract for version-specific native oil entity physics implementations. */
public interface NativeOilPhysicsHandle extends AutoCloseable {
    void bindPathStates(Collection<?> values);

    void enabled(boolean value);

    boolean ready();

    @Override
    void close();
}
