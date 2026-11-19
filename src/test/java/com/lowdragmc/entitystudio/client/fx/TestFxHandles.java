package com.lowdragmc.entitystudio.client.fx;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** FX handles with nothing behind them, for tests outside this package. */
public final class TestFxHandles {

    private TestFxHandles() {}

    /** What "alive" means and what a stop does are the test's; {@code stop} receives the force flag. */
    public static PhotonFxInstance handle(BooleanSupplier alive, Consumer<Boolean> stop) {
        return new PhotonFxInstance(new PhotonFxSource.Script("test"), alive, stop);
    }
}
