package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>A place on the navigation data</b> — Unreal's {@code FNavLocation}: where a body stands (the centre of
 * its footprint, on the floor) and the cell that is, as its section and its index there.
 */
public record NavLocation(double x, double y, double z, long section, int cell) {
}
