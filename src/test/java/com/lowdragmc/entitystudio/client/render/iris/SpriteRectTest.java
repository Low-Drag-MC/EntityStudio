package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** A mesh's UVs written onto a sprite of an atlas, in the two streams a shader pack reads them from. */
class SpriteRectTest {

    private static final ResourceLocation ATLAS = ResourceLocation.withDefaultNamespace("textures/atlas/blocks.png");
    private static final SpriteRect SPRITE = new SpriteRect(0.25f, 0.5f, 0.375f, 0.75f);
    /** Across the texture, in the middle of it, and over its edge. */
    private static final float[] UVS = {0f, 0f, 1f, 1f, 0.5f, 0.25f, 2f, -1f};

    /** Four vertices of one submesh, then the same four again in a second. */
    private static Mesh mesh() {
        float[] positions = {0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0};
        float[] normals = {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
        byte[] colors = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120, 1, 2, 3, 4};
        int[] indices = {0, 1, 2, 0, 2, 3};
        return new Mesh("Quads", new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, UVS, colors, null, null, indices),
            new SubMesh(1, positions, normals, UVS, colors, null, null, indices)
        });
    }

    private static ByteBuffer statics(Mesh mesh) {
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = ByteBuffer.allocateDirect(streams.staticBytes()).order(ByteOrder.nativeOrder());
        streams.writeStatic(mesh, out);
        return out.flip();
    }

    private static ByteBuffer extra(Mesh mesh) {
        ByteBuffer out = ByteBuffer.allocateDirect(IrisExtraStream.bytesFor(8)).order(ByteOrder.nativeOrder());
        IrisExtraStream.write(mesh, out);
        return out.flip();
    }

    @Test
    void aWholeTextureMovesNothing() {
        assertNull(SpriteRect.of(ResolvedTexture.of(ATLAS)));
        assertEquals(
                SPRITE,
                SpriteRect.of(new ResolvedTexture(ATLAS, 0.25f, 0.5f, 0.375f, 0.75f, ResolvedTexture.Filter.AS_IS)));
    }

    @Test
    void everyUvLandsOnTheSprite() {
        ByteBuffer moved = statics(mesh());
        SPRITE.moveStatic(moved);
        for (int v = 0; v < 8; v++) {
            int at = v * MeshStreams.STATIC_STRIDE + MeshStreams.UV0_OFFSET;
            int from = v % 4 * 2;
            assertEquals(0.25f + 0.125f * UVS[from], moved.getFloat(at), 1e-6f, "u of vertex " + v);
            assertEquals(0.5f + 0.25f * UVS[from + 1], moved.getFloat(at + 4), 1e-6f, "v of vertex " + v);
        }
    }

    @Test
    void theColoursAndTangentsStay() {
        Mesh mesh = mesh();
        ByteBuffer statics = statics(mesh);
        ByteBuffer movedStatics = statics(mesh);
        SPRITE.moveStatic(movedStatics);
        ByteBuffer extra = extra(mesh);
        ByteBuffer movedExtra = extra(mesh);
        SPRITE.moveExtra(movedExtra);
        for (int v = 0; v < 8; v++) {
            int color = v * MeshStreams.STATIC_STRIDE + MeshStreams.COLOR_OFFSET;
            assertEquals(statics.getInt(color), movedStatics.getInt(color), "colour of vertex " + v);
            int tangent = v * IrisExtraStream.STRIDE + IrisExtraStream.TANGENT_OFFSET;
            assertEquals(extra.getInt(tangent), movedExtra.getInt(tangent), "tangent of vertex " + v);
        }
        assertEquals(statics.limit(), movedStatics.remaining(), "neither buffer's position moves: it is uploaded next");
        assertEquals(extra.limit(), movedExtra.remaining());
    }

    /** What a pack rebuilds a fragment's UV from (doc 37 §11): the vertex in the same corner of its tile as before. */
    @Test
    void theTileCentreStaysJustPastTheUv() {
        ByteBuffer statics = statics(mesh());
        ByteBuffer extra = extra(mesh());
        SPRITE.moveStatic(statics);
        SPRITE.moveExtra(extra);
        for (int v = 0; v < 8; v++) {
            int uv = v * MeshStreams.STATIC_STRIDE + MeshStreams.UV0_OFFSET;
            int mid = v * IrisExtraStream.STRIDE + IrisExtraStream.MID_TEX_OFFSET;
            assertEquals(
                    IrisExtraStream.TILE_HALF * 0.125f,
                    extra.getFloat(mid) - statics.getFloat(uv),
                    1e-6f,
                    "u of vertex " + v);
            assertEquals(
                    IrisExtraStream.TILE_HALF * 0.25f,
                    extra.getFloat(mid + 4) - statics.getFloat(uv + 4),
                    1e-6f,
                    "v of vertex " + v);
        }
    }
}
