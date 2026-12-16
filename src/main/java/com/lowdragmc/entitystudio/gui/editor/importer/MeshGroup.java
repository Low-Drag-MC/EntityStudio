package com.lowdragmc.entitystudio.gui.editor.importer;

import org.jetbrains.annotations.Nullable;

/**
 * The node a mesh sits under in its file: what {@link CombineMeshes#BY_GROUP} merges by, and what an import row shows
 * beside the mesh's name so a scene of eleven thousand parts named after their materials can be told apart.
 *
 * @param node the node's index in the file, {@link #TOP} for a mesh under none: two groups of the same name are two
 * @param name the node's own name
 * @param path the node's name and those above it, outermost first, {@link #SEPARATOR} between
 * @param outer the group the node itself is in, {@link #ROOT} for a node at the top of the file; null only for
 *     {@link #ROOT}. A group merged into one mesh sits here, as the node it replaces did.
 */
public record MeshGroup(int node, String name, String path, @Nullable MeshGroup outer) {
    public static final int TOP = -1;

    /** Where a mesh with no node above it is. */
    public static final MeshGroup ROOT = new MeshGroup(TOP, "", "", null);

    public static final String SEPARATOR = " / ";

    /** {@code node} named {@code name}, in {@code outer}. */
    public static MeshGroup of(int node, String name, MeshGroup outer) {
        return new MeshGroup(node, name, outer.node() == TOP ? name : outer.path() + SEPARATOR + name, outer);
    }
}
