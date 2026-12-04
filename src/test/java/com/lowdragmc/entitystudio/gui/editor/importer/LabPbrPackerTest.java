package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * {@link LabPbrPacker}: glTF 2.0 PBR textures/factors packed into LabPBR 1.3 {@code _n} and {@code _s} PNGs
 * (design doc 74).
 */
class LabPbrPackerTest {

    @Test
    void packNormalMapEncodesNormalScaleAoAndFlatHeight() throws IOException {
        BufferedImage normal = solid(2, 2, 0xFF_FF_80_80); // (+1, 0, 0) in tangent space
        BufferedImage occlusion = solid(2, 2, 0xFF_80_00_00); // R ≈ 0.502

        byte[] png = LabPbrPacker.packNormalMap(normal, 1.0, occlusion, 0.5);
        BufferedImage out = LabPbrPacker.decode(png);
        assertNotNull(out);
        assertEquals(2, out.getWidth());
        assertEquals(2, out.getHeight());

        int argb = out.getRGB(0, 0);
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        assertEquals(255, a, "height defaults to 255 (flat)");
        assertEquals(255, r, "X = +1 encodes to 255");
        assertTrue(Math.abs(g - 128) <= 1, "Y = 0 encodes to ~128, got " + g);
        // ao = 1 + 0.5 * (128/255 - 1) ≈ 0.751 -> 191..192
        assertTrue(b >= 190 && b <= 193, "AO blended with strength 0.5 should be ~191, got " + b);
    }

    @Test
    void packNormalMapTurnsGlTfGreenToLabPbr() throws IOException {
        // glTF's +Y runs up the texture, LabPBR's down: a normal leaning up comes out with its green low
        BufferedImage up = solid(1, 1, 0xFF_80_DA_DA); // (0, 0.71, 0.71)
        BufferedImage out = LabPbrPacker.decode(LabPbrPacker.packNormalMap(up, 1.0, null, 1.0));
        assertNotNull(out);
        int g = (out.getRGB(0, 0) >> 8) & 0xFF;
        assertTrue(Math.abs(g - 37) <= 2, "0.71 up the texture is -0.71 in LabPBR's green, ~37, got " + g);
    }

    @Test
    void packNormalMapWithOcclusionOnlyUsesFlatNormal() throws IOException {
        BufferedImage occlusion = solid(4, 2, 0xFF_00_00_00); // full occlusion
        byte[] png = LabPbrPacker.packNormalMap(null, 1.0, occlusion, 1.0);
        BufferedImage out = LabPbrPacker.decode(png);
        assertNotNull(out);
        assertEquals(4, out.getWidth());
        assertEquals(2, out.getHeight());

        int argb = out.getRGB(3, 1);
        assertEquals(255, (argb >>> 24) & 0xFF);
        assertEquals(128, (argb >> 16) & 0xFF, "flat normal X = 128");
        assertEquals(128, (argb >> 8) & 0xFF, "flat normal Y = 128");
        assertEquals(0, argb & 0xFF, "full occlusion encodes to 0");
    }

    @Test
    void packSpecularMapEncodesSmoothnessMetalnessAndEmissive() throws IOException {
        // 2x1 metallic-roughness: pixel 0 = matte dielectric (G=255 rough, B=0 metal),
        // pixel 1 = mirror metal (G=0 rough, B=255 metal)
        BufferedImage mr = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        mr.setRGB(0, 0, 0xFF_00_FF_00);
        mr.setRGB(1, 0, 0xFF_00_00_FF);

        // 2x1 emissive: pixel 0 = black (no glow), pixel 1 = full white glow
        BufferedImage emissive = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        emissive.setRGB(0, 0, 0xFF_00_00_00);
        emissive.setRGB(1, 0, 0xFF_FF_FF_FF);

        byte[] png = LabPbrPacker.packSpecularMap(mr, 1.0, 1.0, emissive, new double[] {1.0, 1.0, 1.0});
        BufferedImage out = LabPbrPacker.decode(png);
        assertNotNull(out);
        assertEquals(2, out.getWidth());
        assertEquals(1, out.getHeight());

        int p0 = out.getRGB(0, 0);
        assertEquals(0, (p0 >> 16) & 0xFF, "roughness 1 -> smoothness 0");
        assertEquals(10, (p0 >> 8) & 0xFF, "dielectric F0 = 0.04 -> 10");
        assertEquals(0, p0 & 0xFF, "porosity/SSS = 0");
        assertEquals(255, (p0 >>> 24) & 0xFF, "LabPBR 1.3 encodes no-emission as alpha 255");

        int p1 = out.getRGB(1, 0);
        assertEquals(255, (p1 >> 16) & 0xFF, "roughness 0 -> smoothness 255");
        assertEquals(255, (p1 >> 8) & 0xFF, "LabPBR 1.3 encodes albedo-tinted metal as 255");
        assertEquals(0, p1 & 0xFF);
        assertEquals(254, (p1 >>> 24) & 0xFF, "LabPBR 1.3 encodes max emission as alpha 254");
    }

    @Test
    void metalnessIsADielectricBelowHalfAndAMetalFromHalf() {
        assertEquals(10, LabPbrPacker.encodeMetalness(0.0), "a dielectric's F0 = 0.04");
        assertEquals(10, LabPbrPacker.encodeMetalness(0.3), "still a dielectric, not F0 0.56");
        assertEquals(10, LabPbrPacker.encodeMetalness(0.49), "the last dielectric");
        assertEquals(255, LabPbrPacker.encodeMetalness(0.5), "the first metal");
        assertEquals(255, LabPbrPacker.encodeMetalness(1.0));
    }

    @Test
    void packSpecularMapScalarOnlyProducesOneByOneMap() throws IOException {
        byte[] png = LabPbrPacker.packSpecularMap(null, 0.25, 0.0, null, new double[] {0.5, 0.0, 0.0});
        BufferedImage out = LabPbrPacker.decode(png);
        assertNotNull(out);
        assertEquals(1, out.getWidth());
        assertEquals(1, out.getHeight());

        int argb = out.getRGB(0, 0);
        // smoothness = 0.75 -> 191
        assertEquals(191, (argb >> 16) & 0xFF);
        assertEquals(10, (argb >> 8) & 0xFF);
        assertEquals(0, argb & 0xFF);
        // emissive = 0.5 -> 127
        assertEquals(127, (argb >>> 24) & 0xFF);
    }

    private static BufferedImage solid(int w, int h, int argb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, argb);
            }
        }
        return img;
    }
}
