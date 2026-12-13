package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * Where a mesh takes the level's light from: one place for the whole of it, as vanilla lights an entity, or where each
 * of its vertices is, as vanilla lights the faces of blocks (design doc 82).
 *
 * <p>One place is the light of the block its prefab stands in, or its entity's: right for anything a few blocks across,
 * and wrong for a building or a bridge, whose far end is lit as if it stood where its root does — dark in a cave mouth,
 * or lit all over by one torch at one corner.
 *
 * @implNote Unity's Mesh Renderer {@code Light Probes} (one probe at the bounds' centre, or a Light Probe Proxy Volume
 *     for a large one), Unreal's per-pixel volumetric lightmap for movable primitives. Only the level's light: a mesh
 *     shades nothing of itself, so the inside of an imported building is as lit as the open air the level has there.
 */
public enum LightSampling implements StringRepresentable {

    /** Where each vertex is for a mesh at least {@link #AUTO_SIZE} blocks across, otherwise one place. */
    AUTO("auto"),
    /** The light of one block for the whole mesh: its prefab's place, or its entity's. */
    POINT("point"),
    /** The light where each vertex is, blended between the blocks around it as vanilla's smooth lighting is. */
    PER_VERTEX("per_vertex");

    /**
     * How many blocks long its longest side is, scaled as it is drawn, for a mesh to be lit where each vertex is under
     * AUTO. Its own sides, not the box it fills in the level: a mesh turning does not change how it is lit.
     */
    public static final float AUTO_SIZE = 8f;

    private final String id;

    LightSampling(String id) {
        this.id = id;
    }

    /** What is written to disk: renaming one orphans the setting in every saved prefab. */
    @Override
    public String getSerializedName() {
        return id;
    }

    /** Whether a mesh whose longest side is {@code size} blocks long is lit where each vertex is. */
    public boolean perVertex(float size) {
        return switch (this) {
            case AUTO -> size >= AUTO_SIZE;
            case POINT -> false;
            case PER_VERTEX -> true;
        };
    }
}
