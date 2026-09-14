package com.lowdragmc.entitystudio.core.mesh.obj;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wavefront OBJ, parsed. <b>Pure: a string in, geometry out</b>, no Minecraft and no files.
 *
 * <h2>Why this is ours rather than Photon's</h2>
 *
 * <p>Photon has a good OBJ parser with its own tests, and two things about it are wrong for a model
 * importer rather than a particle system:
 *
 * <ul>
 *   <li>It <b>ignores {@code usemtl}, {@code o} and {@code g} outright</b> and merges every face
 *       into one mesh. For a particle shape that is correct — one shape, one material. For a model
 *       it throws away the only thing that says which triangles are the face and which are the
 *       cloak, and a renderer with one material slot cannot get it back.
 *   <li>Its output is quad-based, with triangles stored as degenerate quads. That is the right
 *       trade for a system whose geometry is mostly quads; it costs a third more index and vertex
 *       bandwidth on a triangle mesh, which is what every model is.
 * </ul>
 *
 * <p>So this one is triangle-native and splits by material. What it takes from Photon's is the shape
 * of the hard parts, which are the same in every OBJ parser and are all about the format being older
 * than most of its users: four ways to write a face vertex, indices that may be negative, faces with
 * more than three corners, and normals that may simply not be there.
 *
 * <h2>What it does not do</h2>
 *
 * <p>Smoothing groups ({@code s}) are read and ignored — honouring them means re-splitting vertices
 * by shared-edge angle, and the only models that need it are ones exported without normals at all,
 * which already get flat ones here. Lines ({@code l}) and points ({@code p}) are skipped: this
 * produces triangles.
 */
public final class ObjParser {

    private ObjParser() {
    }

    /** What a face vertex refers to: an index into each of the three lists, -1 for absent. */
    private record Corner(int position, int uv, int normal) {
    }

    /** Accumulates one material's triangles, welding face vertices that are identical. */
    private static final class Group {
        private final String material;
        private final List<float[]> vertices = new ArrayList<>();
        private final List<Integer> indices = new ArrayList<>();
        private final Map<Corner, Integer> byCorner = new LinkedHashMap<>();

        private Group(String material) {
            this.material = material;
        }
    }

    /**
     * Parses the text of an {@code .obj}.
     *
     * @param flipV whether to flip the V coordinate. OBJ's origin is bottom-left and most renderers
     *              want top-left; which one a given file assumes is not recorded anywhere in it, so
     *              this is the importer's setting to make rather than something to guess
     */
    public static ObjMesh parse(String text, boolean flipV) {
        List<float[]> positions = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<float[]> normals = new ArrayList<>();
        Map<String, Group> groups = new LinkedHashMap<>();
        Group current = null;
        String mtlLib = null;

        for (String rawLine : text.split("\n")) {
            String line = rawLine.strip();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            int space = line.indexOf(' ');
            String keyword = space < 0 ? line : line.substring(0, space);
            String rest = space < 0 ? "" : line.substring(space + 1).strip();
            switch (keyword) {
                case "v" -> positions.add(floats(rest, 3));
                case "vt" -> {
                    float[] uv = floats(rest, 2);
                    uvs.add(new float[]{uv[0], flipV ? 1f - uv[1] : uv[1]});
                }
                case "vn" -> normals.add(floats(rest, 3));
                case "mtllib" -> mtlLib = rest;
                case "usemtl" -> current = groups.computeIfAbsent(rest, Group::new);
                case "f" -> {
                    if (current == null) {
                        // ⚠️ A file may have faces before any usemtl — a single-material export
                        // usually does. Those are not nameless triangles to be dropped; they are the
                        // whole model, and they go in a group whose name is empty so the importer
                        // gives them an unassigned slot rather than inventing a material.
                        current = groups.computeIfAbsent("", Group::new);
                    }
                    face(current, rest, positions, uvs, normals);
                }
                default -> {
                    // o, g, s, l, p, and anything a later version of the format adds
                }
            }
        }

        List<ObjMesh.ObjGroup> out = new ArrayList<>();
        for (Group group : groups.values()) {
            if (group.indices.isEmpty()) {
                continue;   // a usemtl nothing was drawn with is not a material slot
            }
            out.add(build(group));
        }
        return new ObjMesh(out, mtlLib);
    }

    /**
     * Reads one {@code f} line, fanning anything with more than three corners into triangles.
     *
     * <p>⚠️ A fan, not an ear clip. Ear clipping handles a concave n-gon correctly and a fan does
     * not — but an n-gon in an exported model is almost always a quad, and every quad is convex
     * enough for a fan. What a fan cannot do is a concave polygon with five or more sides, which is
     * a thing to fix when a model actually has one rather than to carry the code for now.
     */
    private static void face(Group group, String rest, List<float[]> positions, List<float[]> uvs,
                             List<float[]> normals) {
        String[] tokens = rest.split("\\s+");
        if (tokens.length < 3) {
            return;
        }
        int[] corners = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            corners[i] = corner(group, tokens[i], positions, uvs, normals);
        }
        // a face whose normals were absent gets one computed from its own plane, below, so the fan
        // has to be built before anything is welded across faces
        for (int i = 1; i + 1 < corners.length; i++) {
            group.indices.add(corners[0]);
            group.indices.add(corners[i]);
            group.indices.add(corners[i + 1]);
        }
    }

    /**
     * Resolves one {@code v/vt/vn} token to a vertex in this group, reusing one that matches.
     *
     * <p>All four written forms: {@code v}, {@code v/vt}, {@code v//vn}, {@code v/vt/vn}. And
     * <b>negative indices</b>, which count back from the end of the list as it stands at this line —
     * a form the format has always had and that exporters still emit.
     */
    private static int corner(Group group, String token, List<float[]> positions, List<float[]> uvs,
                              List<float[]> normals) {
        String[] parts = token.split("/", -1);
        int position = index(parts[0], positions.size());
        int uv = parts.length > 1 && !parts[1].isEmpty() ? index(parts[1], uvs.size()) : -1;
        int normal = parts.length > 2 && !parts[2].isEmpty() ? index(parts[2], normals.size()) : -1;

        Corner key = new Corner(position, uv, normal);
        Integer existing = group.byCorner.get(key);
        if (existing != null) {
            return existing;
        }
        float[] p = position >= 0 && position < positions.size() ? positions.get(position)
                : new float[]{0, 0, 0};
        float[] t = uv >= 0 && uv < uvs.size() ? uvs.get(uv) : new float[]{0, 0};
        float[] n = normal >= 0 && normal < normals.size() ? normals.get(normal) : null;
        float[] vertex = {p[0], p[1], p[2], t[0], t[1],
                n == null ? Float.NaN : n[0], n == null ? Float.NaN : n[1],
                n == null ? Float.NaN : n[2]};
        int at = group.vertices.size();
        group.vertices.add(vertex);
        group.byCorner.put(key, at);
        return at;
    }

    /** One index token: 1-based forwards, or negative counting back from the current end. */
    private static int index(String token, int count) {
        int value = Integer.parseInt(token.strip());
        return value > 0 ? value - 1 : count + value;
    }

    private static ObjMesh.ObjGroup build(Group group) {
        int count = group.vertices.size();
        float[] positions = new float[count * 3];
        float[] normals = new float[count * 3];
        float[] uv0 = new float[count * 2];
        boolean[] hasNormal = new boolean[count];
        for (int v = 0; v < count; v++) {
            float[] vertex = group.vertices.get(v);
            positions[v * 3] = vertex[0];
            positions[v * 3 + 1] = vertex[1];
            positions[v * 3 + 2] = vertex[2];
            uv0[v * 2] = vertex[3];
            uv0[v * 2 + 1] = vertex[4];
            hasNormal[v] = !Float.isNaN(vertex[5]);
            if (hasNormal[v]) {
                normals[v * 3] = vertex[5];
                normals[v * 3 + 1] = vertex[6];
                normals[v * 3 + 2] = vertex[7];
            }
        }
        int[] indices = new int[group.indices.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = group.indices.get(i);
        }
        fillMissingNormals(positions, normals, hasNormal, indices);
        return new ObjMesh.ObjGroup(group.material, positions, normals, uv0, indices);
    }

    /**
     * Gives every vertex the file did not supply a normal for the normal of the faces it is part of.
     *
     * <p>⚠️ <b>Not a fallback to "up".</b> A model with no {@code vn} lines is ordinary — plenty of
     * exporters leave them out and expect the importer to do this — and a constant normal would make
     * the whole model one flat shade, which reads as a lighting bug rather than as a missing input.
     * Accumulating the faces' own normals gives flat shading where the file is flat and smooth
     * shading wherever it shares vertices, which is what the geometry itself says.
     */
    private static void fillMissingNormals(float[] positions, float[] normals, boolean[] hasNormal,
                                           int[] indices) {
        boolean anyMissing = false;
        for (boolean has : hasNormal) {
            anyMissing |= !has;
        }
        if (!anyMissing) {
            return;
        }
        for (int i = 0; i + 2 < indices.length; i += 3) {
            int a = indices[i] * 3;
            int b = indices[i + 1] * 3;
            int c = indices[i + 2] * 3;
            float ux = positions[b] - positions[a];
            float uy = positions[b + 1] - positions[a + 1];
            float uz = positions[b + 2] - positions[a + 2];
            float vx = positions[c] - positions[a];
            float vy = positions[c + 1] - positions[a + 1];
            float vz = positions[c + 2] - positions[a + 2];
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            for (int corner = 0; corner < 3; corner++) {
                int v = indices[i + corner];
                if (hasNormal[v]) {
                    continue;
                }
                normals[v * 3] += nx;
                normals[v * 3 + 1] += ny;
                normals[v * 3 + 2] += nz;
            }
        }
        for (int v = 0; v < hasNormal.length; v++) {
            if (hasNormal[v]) {
                continue;
            }
            float x = normals[v * 3];
            float y = normals[v * 3 + 1];
            float z = normals[v * 3 + 2];
            float length = (float) Math.sqrt(x * x + y * y + z * z);
            if (length > 1e-8f) {
                normals[v * 3] = x / length;
                normals[v * 3 + 1] = y / length;
                normals[v * 3 + 2] = z / length;
            } else {
                // a vertex used only by degenerate triangles. Up is as good as anything and beats a
                // zero normal, which lights as pure black wherever it appears
                normals[v * 3 + 1] = 1f;
            }
        }
    }

    private static float[] floats(String rest, int count) {
        String[] tokens = rest.split("\\s+");
        float[] out = new float[count];
        for (int i = 0; i < count && i < tokens.length; i++) {
            out[i] = Float.parseFloat(tokens[i]);
        }
        return out;
    }

    /**
     * The {@code .mtl} beside an obj, as a map from material name to what we can use of it.
     *
     * <p>⚠️ Only three of its fields, and the rest is dropped in silence on purpose: an MTL can carry
     * a specular exponent, an illumination model and half a dozen maps, and this renderer's material
     * has a base colour, a tint and an opacity. Reading more would mean either storing values nothing
     * consumes or inventing a mapping nobody asked for.
     *
     * @return name to material, in file order; empty for a file that declares nothing
     */
    public static Map<String, ObjMaterial> parseMtl(String text) {
        Map<String, ObjMaterial> out = new LinkedHashMap<>();
        String name = null;
        float[] diffuse = {1f, 1f, 1f};
        float alpha = 1f;
        String map = null;
        for (String rawLine : text.split("\n")) {
            String line = rawLine.strip();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            int space = line.indexOf(' ');
            String keyword = space < 0 ? line : line.substring(0, space);
            String rest = space < 0 ? "" : line.substring(space + 1).strip();
            switch (keyword) {
                case "newmtl" -> {
                    if (name != null) {
                        out.put(name, new ObjMaterial(name, diffuse, alpha, map));
                    }
                    name = rest;
                    diffuse = new float[]{1f, 1f, 1f};
                    alpha = 1f;
                    map = null;
                }
                case "Kd" -> diffuse = floats(rest, 3);
                case "d" -> alpha = Float.parseFloat(rest.split("\\s+")[0]);
                // ⚠️ Tr is the INVERSE of d, and a file may use either. Getting this backwards makes
                // every opaque material transparent and every transparent one solid.
                case "Tr" -> alpha = 1f - Float.parseFloat(rest.split("\\s+")[0]);
                case "map_Kd" -> map = lastToken(rest);
                default -> {
                }
            }
        }
        if (name != null) {
            out.put(name, new ObjMaterial(name, diffuse, alpha, map));
        }
        return out;
    }

    /**
     * The filename at the end of a {@code map_Kd} line.
     *
     * <p>⚠️ The last token, not the whole rest: the line may carry options before the filename
     * ({@code map_Kd -s 1 1 1 brick.png}), and taking the rest verbatim would look for a texture
     * whose name begins with a dash.
     */
    private static String lastToken(String rest) {
        String[] tokens = rest.split("\\s+");
        return tokens.length == 0 ? rest : tokens[tokens.length - 1];
    }

    /** What an MTL says that this renderer's material can hold. */
    public record ObjMaterial(String name, float[] diffuse, float alpha, @Nullable String texture) {
    }
}
