package com.lowdragmc.entitystudio.core.skeleton;

/**
 * A single joint in a {@link Skeleton}. Joints are identified at runtime by their index in the skeleton's
 * topologically ordered joint array; other assets (clip tracks, blend profiles, mesh skin tables) name them, and the
 * names are resolved when those are bound to a rig.
 *
 * @param name   unique joint name within the skeleton
 * @param parent index of the parent joint, {@code -1} for the root
 */
public record Joint(String name, int parent) {}
