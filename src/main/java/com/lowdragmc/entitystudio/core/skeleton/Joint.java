package com.lowdragmc.entitystudio.core.skeleton;

/**
 * A single joint in a {@link Skeleton}. Joints are identified at runtime by their index in the
 * skeleton's topologically ordered joint array; the name is used for late binding of clips,
 * masks and mesh skin tables (assets reference joints by name, resolved once at load time).
 *
 * @param name   unique joint name within the skeleton
 * @param parent index of the parent joint, {@code -1} for the root
 */
public record Joint(String name, int parent) {
}
