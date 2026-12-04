package com.lowdragmc.entitystudio.gui.editor.importer;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.Nullable;

/**
 * Packs glTF 2.0 PBR textures and factors into LabPBR 1.3 {@code _n} (normal + AO + height) and {@code _s}
 * (smoothness + F0/metalness + porosity/SSS + emissive) PNGs for Iris shader packs (design doc 74).
 *
 * <p>Channel layout (LabPBR 1.3):
 * <ul>
 *   <li>{@code _n}: R = tangent-space normal X, G = tangent-space normal Y as glTF has it (+Y up the texture), which
 *       is how our meshes' tangents hand it to a pack; LabPBR itself, and Iris on blocks, read green the other way
 *       (doc 77 §8.3), B = ambient occlusion (255 = unoccluded), A = height/displacement (255 = flat).
 *   <li>{@code _s}: R = perceptual smoothness ({@code 1 - roughness}), G = reflectance F0 ({@code 0..229}) or
 *       albedo-tinted metal ({@code 255}), B = porosity/SSS ({@code 0}), A = emissive ({@code 1..254} linear,
 *       {@code 255} = no emission).
 * </ul>
 */
public final class LabPbrPacker {

    /** Dielectric F0 for glTF 2.0's default IOR 1.5 ({@code ((1.5 - 1) / (1.5 + 1))^2 = 0.04}). */
    private static final double DIELECTRIC_F0 = 0.04;

    private LabPbrPacker() {}

    /** Decodes raw image bytes (PNG/JPEG/etc.) into a {@link BufferedImage}, or null if unreadable. */
    @Nullable
    public static BufferedImage decode(@Nullable byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Packs a glTF normal map and/or occlusion map into a LabPBR 1.3 {@code _n} PNG.
     *
     * @throws IOException if PNG encoding fails
     */
    public static byte[] packNormalMap(
            @Nullable BufferedImage normalImg,
            double normalScale,
            @Nullable BufferedImage occlusionImg,
            double occlusionStrength)
            throws IOException {
        int width = Math.max(
                normalImg != null ? normalImg.getWidth() : 1, occlusionImg != null ? occlusionImg.getWidth() : 1);
        int height = Math.max(
                normalImg != null ? normalImg.getHeight() : 1, occlusionImg != null ? occlusionImg.getHeight() : 1);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        double scale = normalScale;
        double occStrength = clamp01(occlusionStrength);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = 128;
                int g = 128;
                if (normalImg != null) {
                    int argb = sample(normalImg, x, y, width, height);
                    double nx = (((argb >> 16) & 0xFF) / 255.0 * 2.0 - 1.0) * scale;
                    double ny = (((argb >> 8) & 0xFF) / 255.0 * 2.0 - 1.0) * scale;
                    double nz = (argb & 0xFF) / 255.0 * 2.0 - 1.0;
                    double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (len > 1e-6) {
                        nx /= len;
                        ny /= len;
                    } else {
                        nx = 0.0;
                        ny = 0.0;
                    }
                    r = toByte(nx * 0.5 + 0.5);
                    g = toByte(ny * 0.5 + 0.5);
                }
                int b = 255;
                if (occlusionImg != null) {
                    int argb = sample(occlusionImg, x, y, width, height);
                    double occ = ((argb >> 16) & 0xFF) / 255.0;
                    b = toByte(1.0 + occStrength * (occ - 1.0));
                }
                int a = 255;
                out.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return encodePng(out);
    }

    /**
     * Packs glTF metallic-roughness and/or emissive data into a LabPBR 1.3 {@code _s} PNG.
     *
     * @throws IOException if PNG encoding fails
     */
    public static byte[] packSpecularMap(
            @Nullable BufferedImage metallicRoughnessImg,
            double roughnessFactor,
            double metallicFactor,
            @Nullable BufferedImage emissiveImg,
            @Nullable double[] emissiveFactor)
            throws IOException {
        int width = Math.max(
                metallicRoughnessImg != null ? metallicRoughnessImg.getWidth() : 1,
                emissiveImg != null ? emissiveImg.getWidth() : 1);
        int height = Math.max(
                metallicRoughnessImg != null ? metallicRoughnessImg.getHeight() : 1,
                emissiveImg != null ? emissiveImg.getHeight() : 1);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        double efR = emissiveFactor != null && emissiveFactor.length > 0
                ? emissiveFactor[0]
                : (emissiveImg != null ? 1.0 : 0.0);
        double efG = emissiveFactor != null && emissiveFactor.length > 1
                ? emissiveFactor[1]
                : (emissiveImg != null ? 1.0 : 0.0);
        double efB = emissiveFactor != null && emissiveFactor.length > 2
                ? emissiveFactor[2]
                : (emissiveImg != null ? 1.0 : 0.0);
        boolean hasEmissive = emissiveImg != null || efR > 0.0 || efG > 0.0 || efB > 0.0;

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double roughness = roughnessFactor;
                double metallic = metallicFactor;
                if (metallicRoughnessImg != null) {
                    int argb = sample(metallicRoughnessImg, x, y, width, height);
                    // glTF 2.0: green = roughness, blue = metalness
                    roughness *= ((argb >> 8) & 0xFF) / 255.0;
                    metallic *= (argb & 0xFF) / 255.0;
                }
                int r = toByte(1.0 - clamp01(roughness));
                int g = encodeMetalness(clamp01(metallic));
                int b = 0;
                int a = 255;
                if (hasEmissive) {
                    double er = efR;
                    double eg = efG;
                    double eb = efB;
                    if (emissiveImg != null) {
                        int argb = sample(emissiveImg, x, y, width, height);
                        er *= ((argb >> 16) & 0xFF) / 255.0;
                        eg *= ((argb >> 8) & 0xFF) / 255.0;
                        eb *= (argb & 0xFF) / 255.0;
                    }
                    double strength = clamp01(Math.max(er, Math.max(eg, eb)));
                    if (strength > 0.002) {
                        a = Math.min(254, Math.max(1, (int) Math.round(strength * 254.0)));
                    }
                }
                out.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return encodePng(out);
    }

    /**
     * LabPBR 1.3 green channel: {@code 0..229} dielectric F0, {@code 255} albedo-tinted metal (230..254 are
     * hardcoded metals like iron/gold and cannot represent arbitrary glTF metals).
     *
     * <p>A threshold, not a blend: a metalness between 0 and 1 is the edge between a metal texel and a dielectric one
     * (doc 77 #11).
     */
    static int encodeMetalness(double metallic) {
        return metallic >= 0.5 ? 255 : toByte(DIELECTRIC_F0);
    }

    private static int sample(BufferedImage img, int x, int y, int dstWidth, int dstHeight) {
        int sx = img.getWidth() == dstWidth ? x : Math.min(img.getWidth() - 1, x * img.getWidth() / dstWidth);
        int sy = img.getHeight() == dstHeight ? y : Math.min(img.getHeight() - 1, y * img.getHeight() / dstHeight);
        return img.getRGB(sx, sy);
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int toByte(double value) {
        return Math.max(0, Math.min(255, (int) Math.round(clamp01(value) * 255.0)));
    }

    private static byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
