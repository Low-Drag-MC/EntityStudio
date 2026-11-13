package com.lowdragmc.entitystudio.core.navigation;

/**
 * A place on the navigation data — Unreal's {@code FNavLocation}: where a body stands (the centre of its footprint,
 * on the floor) and the cell that is, as its section key and its index there.
 */
public record NavLocation(double x, double y, double z, long section, int cell) {}
