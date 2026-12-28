package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.Nullable;

/**
 * The part of an atlas a mesh's 0..1 UVs are drawn from (an armor trim, a block's texture), written into the vertices a
 * shader pack is given, as vanilla writes them ({@code SpriteCoordinateExpander}).
 *
 * <p>Not handed over as a texture matrix: some packs' entity programs sample the UVs as they are (Photon, Derivative,
 * Robobo, SEUS) and showed the whole atlas, and no pack moves {@code mc_midTexCoord} by it.
 */
record SpriteRect(float u0, float v0, float u1, float v1) {

    /** Where {@code texture} is on what it is bound with, or null for the whole of it: the UVs are then the mesh's own. */
    @Nullable
    static SpriteRect of(ResolvedTexture texture) {
        return texture.isWhole() ? null : new SpriteRect(texture.u0(), texture.v0(), texture.u1(), texture.v1());
    }

    /** Moves the UVs of a {@linkplain MeshStreams#writeStatic static stream}, whole in {@code out}, onto the sprite. */
    void moveStatic(ByteBuffer out) {
        for (int at = MeshStreams.UV0_OFFSET; at < out.limit(); at += MeshStreams.STATIC_STRIDE) {
            out.putFloat(at, u(out.getFloat(at)));
            out.putFloat(at + Float.BYTES, v(out.getFloat(at + Float.BYTES)));
        }
    }

    /**
     * Likewise the {@code mc_midTexCoord} of an {@link IrisExtraStream}: as far past the vertex's UV as it was, for a
     * texture as large as the sprite.
     */
    void moveExtra(ByteBuffer out) {
        for (int at = IrisExtraStream.MID_TEX_OFFSET; at < out.limit(); at += IrisExtraStream.STRIDE) {
            out.putFloat(at, u(out.getFloat(at)));
            out.putFloat(at + Float.BYTES, v(out.getFloat(at + Float.BYTES)));
        }
    }

    private float u(float u) {
        return u0 + (u1 - u0) * u;
    }

    private float v(float v) {
        return v0 + (v1 - v0) * v;
    }
}
