package com.lowdragmc.entitystudio.runtime.navigation;

/**
 * <b>A block state's {@link com.lowdragmc.entitystudio.core.navigation.NavBlockInfo}, kept on the
 * state itself</b> — mixed into {@code BlockBehaviour.BlockStateBase}.
 *
 * <p>A field rather than a table keyed by state id: building a section reads several thousand states,
 * and an id lookup is a hash probe each time where a field is one load. The same trade Lithium's
 * pathing cache and Baritone make, for the same reason.
 *
 * <p>Written only by {@link NavBlockTable}, on the server thread, before any build that could read it
 * is handed to a worker — the hand-off is what makes the write visible there.
 */
public interface NavStateInfo {

    long entitystudio$navInfo();

    void entitystudio$setNavInfo(long info);
}
