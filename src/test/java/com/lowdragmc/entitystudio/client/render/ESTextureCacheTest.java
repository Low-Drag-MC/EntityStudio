package com.lowdragmc.entitystudio.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** {@link ESTextureCache#decode}: the images an imported model comes with. */
class ESTextureCacheTest {
    /** Two blocks of a JPEG side by side, so neither bleeds into the other. */
    private static final int WIDTH = 32;

    private static final int HEIGHT = 16;

    /** Red on the left, blue on the right. */
    private static byte[] redAndBlue(String format) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                image.setRGB(x, y, x < WIDTH / 2 ? 0xFF0000 : 0x0000FF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }

    private static void assertRedAndBlue(byte[] file) throws IOException {
        try (NativeImage image = ESTextureCache.decode(new ByteArrayInputStream(file))) {
            assertEquals(WIDTH, image.getWidth());
            assertEquals(HEIGHT, image.getHeight());
            assertColour(0xFFFF0000, image, 4, 3);
            assertColour(0xFF0000FF, image, WIDTH - 4, HEIGHT - 3);
        }
    }

    private static void assertColour(int argb, NativeImage image, int x, int y) {
        int abgr = image.getPixelRGBA(x, y);
        assertEquals(argb >>> 24, abgr >>> 24, "alpha");
        assertEquals(argb >> 16 & 255, abgr & 255, 4, "red");
        assertEquals(argb >> 8 & 255, abgr >> 8 & 255, 4, "green");
        assertEquals(argb & 255, abgr >> 16 & 255, 4, "blue");
    }

    @Test
    void readsAPngAndAJpeg() throws IOException {
        assertRedAndBlue(redAndBlue("png"));
        assertRedAndBlue(redAndBlue("jpg"));
    }

    @Test
    void whatIsNeitherIsRefused() {
        byte[] cutShort = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0};
        assertThrows(IOException.class, () -> ESTextureCache.decode(new ByteArrayInputStream(cutShort)));
        assertThrows(IOException.class, () -> ESTextureCache.decode(new ByteArrayInputStream(new byte[64])));
    }
}
