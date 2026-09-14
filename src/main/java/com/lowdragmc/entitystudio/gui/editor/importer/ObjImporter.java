package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.mesh.obj.ObjMesh;
import com.lowdragmc.entitystudio.core.mesh.obj.ObjParser;
import org.joml.Matrix4f;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wavefront OBJ, imported as a <b>static</b> model: geometry, materials, textures, and no rig.
 *
 * <p>The format has no skeleton and no animation, which is the whole reason this exists — until now
 * a model with no rig could not be brought in at all, and the renderer had nothing but a skinned
 * path to draw it with anyway. Both halves of that are gone: this produces a mesh with no joint
 * table, {@link PrefabBuilder} gives it a plain {@code MeshRendererComponent}, and the renderer draws
 * it as geometry.
 *
 * <h2>The scale goes into the vertices</h2>
 *
 * <p>⚠️ For a rigged import the scale lands on the root joint's bind transform, because there is a
 * joint to put it on and the vertices are drawn through it. A static mesh has no such joint, so the
 * factor is <b>baked into the positions here</b> — which is where Unreal and Unity both put it, and
 * where this project already decided it goes ({@code entitystudio-model-scale}: writing it onto a
 * prefab's root transform instead was tried and rejected).
 */
public final class ObjImporter implements ModelImporter {

    /**
     * Bumped when what this writes changes.
     *
     * <p>Part of the cache key beside the source hash, so a fix here re-imports every obj already in
     * a project rather than leaving them on the old answer until somebody deletes a folder by hand.
     */
    public static final int FORMAT_VERSION = 1;

    @Override
    public int formatVersion() {
        return FORMAT_VERSION;
    }

    @Override
    public boolean supports(File source) {
        return source.getName().toLowerCase(Locale.ROOT).endsWith(".obj");
    }

    @Override
    public ImportResult importModel(File source, ImportSettings settings) {
        List<ImportIssue> issues = new ArrayList<>();
        String text;
        try {
            text = Files.readString(source.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return ImportResult.failure(List.of(
                    ImportIssue.error("obj_read", "Cannot read " + source.getName() + ": " + e.getMessage())));
        }

        // ⚠️ V is flipped. OBJ's texture origin is bottom-left and every renderer this project
        // touches wants top-left; nothing in the file records which the author meant, so this is a
        // decision rather than a deduction — and it is the one that matches what glTF gives us, so a
        // texture shared between an obj and a glb lands the same way up in both.
        ObjMesh parsed = ObjParser.parse(text, true);
        if (parsed.groups().isEmpty()) {
            return ImportResult.failure(List.of(
                    ImportIssue.error("obj_empty", source.getName() + " has no faces.")));
        }

        Map<String, ObjParser.ObjMaterial> mtl = readMtl(source, parsed, issues);
        Matrix4f bake = bakeTransform(settings, parsed);

        List<SubMesh> submeshes = new ArrayList<>();
        List<String> slotMaterials = new ArrayList<>();
        List<MaterialData> materials = new ArrayList<>();
        List<ImportedTexture> textures = new ArrayList<>();
        Map<String, String> textureNames = new LinkedHashMap<>();

        for (int slot = 0; slot < parsed.groups().size(); slot++) {
            ObjMesh.ObjGroup group = parsed.groups().get(slot);
            submeshes.add(new SubMesh(slot, transformPositions(group.positions(), bake),
                    transformNormals(group.normals(), bake), group.uv0(), null, null, null,
                    group.indices()));
            String name = group.material().isEmpty() ? "" : group.material();
            slotMaterials.add(name);
            if (!name.isEmpty()) {
                materials.add(materialFor(name, mtl.get(name), source, textureNames, textures, issues));
            }
        }

        String meshName = source.getName().replaceAll("(?i)\\.obj$", "");
        Mesh mesh = new Mesh(meshName, new String[0], new Matrix4f[0],
                submeshes.toArray(new SubMesh[0]));
        return new ImportResult(null, List.of(mesh), materials, textures, List.of(),
                Map.of(meshName, slotMaterials), issues);
    }

    /** The mtl beside the obj, or nothing — a file that names one we cannot find is worth saying. */
    private static Map<String, ObjParser.ObjMaterial> readMtl(File source, ObjMesh parsed,
                                                              List<ImportIssue> issues) {
        if (parsed.mtlLib() == null || parsed.mtlLib().isBlank()) {
            return Map.of();
        }
        File file = new File(source.getParentFile(), parsed.mtlLib());
        if (!file.isFile()) {
            issues.add(ImportIssue.warning("mtl_missing", "The material library '" + parsed.mtlLib()
                    + "' named by " + source.getName() + " is not beside it; materials will be white."));
            return Map.of();
        }
        try {
            return ObjParser.parseMtl(Files.readString(file.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            issues.add(ImportIssue.warning("mtl_read", "Cannot read " + file.getName() + ": " + e.getMessage()));
            return Map.of();
        }
    }

    private static MaterialData materialFor(String name, ObjParser.ObjMaterial source, File obj,
                                            Map<String, String> textureNames,
                                            List<ImportedTexture> textures, List<ImportIssue> issues) {
        MaterialData material = MaterialData.defaultMaterial(name);
        if (source == null) {
            issues.add(ImportIssue.warning("mtl_material_missing",
                    "'" + name + "' is used by a face but declared in no material library."));
            return material;
        }
        if (source.texture() != null) {
            String texture = textureNames.computeIfAbsent(source.texture(), file -> {
                String read = readTexture(obj, file, textures, issues);
                return read == null ? "" : read;
            });
            if (!texture.isEmpty()) {
                material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(texture));
            }
        }
        float[] kd = source.diffuse();
        material = material.withParam(BuiltinShaders.TINT,
                MaterialValue.color(kd[0], kd[1], kd[2], source.alpha()));
        // ⚠️ OBJ has no alpha mode. What it has is a transparency value, so anything short of opaque
        // is a blend — a cutout would need a threshold the format cannot express, and guessing one
        // turns a soft edge into a jagged one with no way for the author to see why.
        return source.alpha() < 1f ? material.withBlend(BlendMode.TRANSLUCENT) : material;
    }

    /** Reads a texture named by an mtl, relative to the obj. Null when it is not there. */
    private static String readTexture(File obj, String file, List<ImportedTexture> textures,
                                      List<ImportIssue> issues) {
        File path = new File(obj.getParentFile(), file);
        if (!path.isFile()) {
            issues.add(ImportIssue.warning("texture_missing",
                    "The texture '" + file + "' is not beside " + obj.getName() + "."));
            return null;
        }
        try {
            String name = path.getName().replaceAll("\\.[^.]+$", "");
            textures.add(new ImportedTexture(name, "image/png", Files.readAllBytes(path.toPath())));
            return name;
        } catch (IOException e) {
            issues.add(ImportIssue.warning("texture_read",
                    "Cannot read '" + file + "': " + e.getMessage()));
            return null;
        }
    }

    /**
     * The scale and facing an import bakes into a static mesh's vertices.
     *
     * <p>{@code fitHeight} wins over {@code scale} when it is set, the same way it does for a rigged
     * import: the author asked for a height in blocks and the factor that produces it is arithmetic,
     * not a second opinion.
     */
    private static Matrix4f bakeTransform(ImportSettings settings, ObjMesh parsed) {
        float scale = settings.scale();
        if (settings.fitHeight() > 0f) {
            float height = measuredHeight(parsed);
            if (height > 1e-6f) {
                scale = settings.fitHeight() / height;
            }
        }
        Matrix4f bake = new Matrix4f();
        if (settings.rotateY180()) {
            bake.rotateY((float) Math.PI);
        }
        return bake.scale(scale);
    }

    /** How tall the model is in its own units, before any scaling. */
    private static float measuredHeight(ObjMesh parsed) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (ObjMesh.ObjGroup group : parsed.groups()) {
            float[] positions = group.positions();
            for (int i = 1; i < positions.length; i += 3) {
                min = Math.min(min, positions[i]);
                max = Math.max(max, positions[i]);
            }
        }
        return max > min ? max - min : 0f;
    }

    private static float[] transformPositions(float[] positions, Matrix4f bake) {
        float[] out = new float[positions.length];
        org.joml.Vector3f scratch = new org.joml.Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            scratch.set(positions[i], positions[i + 1], positions[i + 2]);
            bake.transformPosition(scratch);
            out[i] = scratch.x;
            out[i + 1] = scratch.y;
            out[i + 2] = scratch.z;
        }
        return out;
    }

    /**
     * ⚠️ Directions, not points — the translation must not apply, and a non-uniform scale would need
     * the inverse transpose. This bake is a rotation and a uniform scale, so transforming as a
     * direction and renormalising is exact.
     */
    private static float[] transformNormals(float[] normals, Matrix4f bake) {
        float[] out = new float[normals.length];
        org.joml.Vector3f scratch = new org.joml.Vector3f();
        for (int i = 0; i < normals.length; i += 3) {
            scratch.set(normals[i], normals[i + 1], normals[i + 2]);
            bake.transformDirection(scratch);
            if (scratch.lengthSquared() > 1e-12f) {
                scratch.normalize();
            } else {
                scratch.set(0f, 1f, 0f);
            }
            out[i] = scratch.x;
            out[i + 1] = scratch.y;
            out[i + 2] = scratch.z;
        }
        return out;
    }
}
