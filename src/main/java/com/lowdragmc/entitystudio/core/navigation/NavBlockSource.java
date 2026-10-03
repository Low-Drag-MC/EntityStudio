package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>The blocks a {@link NavSectionBuilder} reads</b>: one section and the edge of its neighbours,
 * as {@link NavBlockInfo}s.
 *
 * <p>Coordinates are the section's own: {@code x} and {@code z} from −1 to 16, {@code y} from −1 to
 * {@code 15 + NavSectionBuilder.HEADROOM_REACH}. Outside the loaded world the answer is
 * {@link NavBlockInfo#UNKNOWN}; above the build height or below the floor of the world it is
 * {@link NavBlockInfo#OUT_OF_WORLD}.
 *
 * <p>⚠️ Built from copies the server thread took, never from the live world: the builder runs on a
 * worker thread (doc 50 §4.3).
 */
@FunctionalInterface
public interface NavBlockSource {

    long info(int x, int y, int z);
}
