package com.lowdragmc.entitystudio.client.render.light;

/**
 * The sections around the camera {@link LevelLightVolume} keeps the light of, and the lookup a vertex makes into them:
 * the CPU's copy of what the GPU reads, and the CPU's way of reading it ({@code es_light_volume.glsl} does the same).
 *
 * <p>A page per section of the window, in the order the GPU's page texture holds them ({@code x + size * (z + size *
 * y)}): 0 where none is kept, otherwise the brick holding it plus one. A brick is {@link LightBricks}' 4096 bytes.
 */
public final class LightWindow {

    /** The window's lowest section. */
    int originX, originY, originZ;
    /** Sections across, along x and z, and up. */
    int sizeXZ, sizeY;

    short[] pages = new short[0];
    byte[] bricks = new byte[0];

    /** Moves the window to start at section ({@code x}, {@code y}, {@code z}), forgetting every page. */
    void place(int x, int y, int z, int sizeXZ, int sizeY) {
        originX = x;
        originY = y;
        originZ = z;
        this.sizeXZ = sizeXZ;
        this.sizeY = sizeY;
        int count = sizeXZ * sizeXZ * sizeY;
        if (pages.length != count) {
            pages = new short[count];
        } else {
            java.util.Arrays.fill(pages, (short) 0);
        }
    }

    /** The page index of a section, or -1 outside the window. */
    int page(int sx, int sy, int sz) {
        int x = sx - originX;
        int y = sy - originY;
        int z = sz - originZ;
        if (x < 0 || y < 0 || z < 0 || x >= sizeXZ || z >= sizeXZ || y >= sizeY) {
            return -1;
        }
        return x + sizeXZ * (z + sizeXZ * y);
    }

    /** The packed light of a block (block light << 4 | sky light), or -1 where none is kept. */
    int cell(int bx, int by, int bz) {
        int page = page(bx >> 4, by >> 4, bz >> 4);
        if (page < 0) {
            return -1;
        }
        int brick = pages[page] - 1;
        if (brick < 0) {
            return -1;
        }
        return bricks[brick * LightBricks.BYTES + ((by & 15) << 8 | (bz & 15) << 4 | (bx & 15))] & 0xFF;
    }

    /**
     * The light at a point on a surface facing {@code (nx, ny, nz)}, as {@link net.minecraft.client.renderer.LightTexture}
     * packs it ({@code block * 16 | sky * 16 << 16}, here with sixteen steps between levels); {@code fallback} where none
     * of the blocks around it are kept.
     *
     * <p>Half a block out along the normal, then blended between the eight blocks around that point. One whose light is
     * 0 on both counts takes no part: a solid block stores 0, and vanilla's smooth lighting takes the face's own
     * neighbour in its place rather than darken a face beside a wall. Only when all eight are 0 is it 0.
     */
    public int sample(double x, double y, double z, float nx, float ny, float nz, int fallback) {
        double px = x + nx * 0.5 - 0.5;
        double py = y + ny * 0.5 - 0.5;
        double pz = z + nz * 0.5 - 0.5;
        int bx = (int) Math.floor(px);
        int by = (int) Math.floor(py);
        int bz = (int) Math.floor(pz);
        double fx = px - bx;
        double fy = py - by;
        double fz = pz - bz;
        double block = 0;
        double sky = 0;
        double weight = 0;
        boolean known = false;
        for (int i = 0; i < 8; i++) {
            int cx = i & 1;
            int cy = i >> 1 & 1;
            int cz = i >> 2;
            int v = cell(bx + cx, by + cy, bz + cz);
            if (v < 0) {
                continue;
            }
            known = true;
            if (v == 0) {
                continue;
            }
            double w = (cx == 0 ? 1 - fx : fx) * (cy == 0 ? 1 - fy : fy) * (cz == 0 ? 1 - fz : fz);
            block += w * LightBricks.block(v);
            sky += w * LightBricks.sky(v);
            weight += w;
        }
        if (!known) {
            return fallback;
        }
        if (weight <= 0) {
            return 0;
        }
        int u = (int) Math.round(block / weight * 16);
        int v = (int) Math.round(sky / weight * 16);
        return u | v << 16;
    }
}
