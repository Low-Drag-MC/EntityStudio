package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jetbrains.annotations.Nullable;

/**
 * Works out a {@link PlayerSkinComponent}'s lists from the meshes of its prefab, by the built-in player's bone names
 * ({@code es_player}: {@code head}, {@code chest}, {@code upper_arm_l} …), for a model made to that skeleton.
 *
 * <ul>
 *   <li>A mesh is skin when a material it is drawn with is the wearer's skin; the rest (armour, items) is left alone.
 *       One drawn only blended is the second layer, as vanilla draws it; the others are the base.
 *   <li>A mesh's body parts are those with a large share of its vertex weights (an unskinned mesh: the bone it hangs
 *       under).
 *   <li>Of two meshes of the same layer on the same arm, the thinner across it is slim and the other wide. A single
 *       one is shown whatever the skin.
 * </ul>
 */
public final class PlayerSkinDetection {

    /** The parts of the body the skin settings switch. */
    public enum Part {
        HEAD,
        BODY,
        LEFT_ARM,
        RIGHT_ARM,
        LEFT_LEG,
        RIGHT_LEG
    }

    /** A part with less of a mesh's weight than this is a seam into it (a hip's wedge), not that part. */
    private static final float PART_SHARE = 0.25f;
    /** Arms closer in thickness than this share of the thicker are the same width. */
    private static final float SAME_WIDTH = 0.1f;

    /** What one mesh is, as far as the skin goes. */
    public record Found(ESObject object, boolean layer, List<Part> parts, Map<Part, Float> armWidths) {}

    public record Lists(
            List<ESObject> skin,
            List<ESObject> wideArms,
            List<ESObject> slimArms,
            Map<PlayerModelPart, List<ESObject>> parts) {}

    private PlayerSkinDetection() {}

    /** The part a bone of the built-in player's skeleton belongs to, or null for one of no part (the root, a grip). */
    @Nullable
    public static Part partOf(String bone) {
        return switch (bone) {
            case "head", "neck" -> Part.HEAD;
            case "hips", "spine", "chest" -> Part.BODY;
            case "shoulder_l", "upper_arm_l", "lower_arm_l", "hand_l" -> Part.LEFT_ARM;
            case "shoulder_r", "upper_arm_r", "lower_arm_r", "hand_r" -> Part.RIGHT_ARM;
            case "upper_leg_l", "lower_leg_l", "foot_l" -> Part.LEFT_LEG;
            case "upper_leg_r", "lower_leg_r", "foot_r" -> Part.RIGHT_LEG;
            default -> null;
        };
    }

    /** The material in {@code slot} when it is the wearer's skin; null for any other. */
    @Nullable
    private static MaterialData skinIn(MeshRendererBase renderer, int slot) {
        Material material = renderer.materialForSlot(slot);
        if (material == null) {
            // the engine's player material is the editor's built-in, which a server has no copy of: known by name, so
            // the answer does not depend on the side asking
            String[] assigned = renderer.materials();
            if (slot >= 0
                    && slot < assigned.length
                    && MaterialData.PLAYER.equals(PlayerModelAssets.name(assigned[slot]))) {
                return MaterialData.player();
            }
        }
        return material instanceof MaterialData data && data.usesPlayerSkin() ? data : null;
    }

    /** Whether any of what {@code object} draws is the wearer's skin, rather than a texture of its own. */
    static boolean drawsSkin(ESObject object) {
        MeshRendererBase renderer = object.getComponent(MeshRendererBase.class);
        Mesh mesh = renderer == null ? null : renderer.mesh();
        if (mesh == null) {
            return false;
        }
        for (int i = 0; i < mesh.submeshCount(); i++) {
            if (skinIn(renderer, mesh.submesh(i).materialSlot()) != null) {
                return true;
            }
        }
        return false;
    }

    /** Every mesh under {@code root} drawn with the wearer's skin, and what it is. */
    public static List<Found> scan(ESObject root) {
        List<Found> out = new ArrayList<>();
        for (MeshRendererBase renderer : root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>())) {
            Mesh mesh = renderer.mesh();
            ESObject object = renderer.owner();
            if (mesh == null || object == null) {
                continue;
            }
            boolean base = false;
            boolean layer = false;
            for (int i = 0; i < mesh.submeshCount(); i++) {
                MaterialData skin = skinIn(renderer, mesh.submesh(i).materialSlot());
                if (skin != null) {
                    if (skin.blend() == BlendMode.TRANSLUCENT) {
                        layer = true;
                    } else {
                        base = true;
                    }
                }
            }
            if (base || layer) {
                Map<Part, Float> weights = new EnumMap<>(Part.class);
                Map<Part, float[]> spans = new EnumMap<>(Part.class);
                measure(mesh.finest(), object, weights, spans);
                float total = 0f;
                for (float weight : weights.values()) {
                    total += weight;
                }
                List<Part> parts = new ArrayList<>();
                for (var entry : weights.entrySet()) {
                    if (total > 0f && entry.getValue() / total >= PART_SHARE) {
                        parts.add(entry.getKey());
                    }
                }
                Map<Part, Float> widths = new EnumMap<>(Part.class);
                for (Part arm : new Part[] {Part.LEFT_ARM, Part.RIGHT_ARM}) {
                    float[] span = spans.get(arm);
                    if (parts.contains(arm) && span != null) {
                        widths.put(arm, span[1] - span[0]);
                    }
                }
                // a mesh that is base and second layer at once is the base: switching its hat off must not take the
                // head with it
                out.add(new Found(object, layer && !base, parts, widths));
            }
        }
        return out;
    }

    /**
     * Each part's weight over the mesh's vertices, and how far across (along x, the model's side to side) the vertices
     * weighted mostly to it reach. An unskinned mesh is all the part of the bone it hangs under.
     */
    private static void measure(Mesh mesh, ESObject object, Map<Part, Float> weights, Map<Part, float[]> spans) {
        Part hung = null;
        for (ESObject at = object; at != null && hung == null; at = at.parent()) {
            hung = partOf(at.name());
        }
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            float[] positions = submesh.positions();
            byte[] joints = submesh.joints();
            float[] influence = submesh.weights();
            for (int v = 0; v < submesh.vertexCount(); v++) {
                Part main = hung;
                if (joints != null && influence != null) {
                    float best = 0f;
                    for (int k = 0; k < 4; k++) {
                        int joint = joints[v * 4 + k] & 0xFF;
                        float weight = influence[v * 4 + k];
                        Part part = joint < mesh.skinJointCount() ? partOf(mesh.skinJointName(joint)) : null;
                        if (part != null && weight > 0f) {
                            weights.merge(part, weight, Float::sum);
                            if (weight > best) {
                                best = weight;
                                main = part;
                            }
                        }
                    }
                } else if (hung != null) {
                    weights.merge(hung, 1f, Float::sum);
                }
                if (main != null) {
                    float x = positions[v * 3];
                    float[] span = spans.computeIfAbsent(main, part -> new float[] {x, x});
                    span[0] = Math.min(span[0], x);
                    span[1] = Math.max(span[1], x);
                }
            }
        }
    }

    public static Lists lists(List<Found> found) {
        List<ESObject> skin = new ArrayList<>();
        Map<PlayerModelPart, List<ESObject>> parts = new LinkedHashMap<>();
        for (PlayerModelPart part : PlayerModelPart.values()) {
            parts.put(part, new ArrayList<>());
        }
        for (Found mesh : found) {
            skin.add(mesh.object());
            if (mesh.layer()) {
                for (Part part : mesh.parts()) {
                    parts.get(modelPart(part)).add(mesh.object());
                }
            }
        }
        // the width of each mesh's arms against the others of its layer on the same arm
        Map<ESObject, Boolean> slim = new LinkedHashMap<>();
        for (boolean layer : new boolean[] {false, true}) {
            for (Part arm : new Part[] {Part.LEFT_ARM, Part.RIGHT_ARM}) {
                List<Found> same = new ArrayList<>();
                float thinnest = Float.MAX_VALUE;
                float thickest = 0f;
                for (Found mesh : found) {
                    Float width = mesh.armWidths().get(arm);
                    if (mesh.layer() == layer && width != null) {
                        same.add(mesh);
                        thinnest = Math.min(thinnest, width);
                        thickest = Math.max(thickest, width);
                    }
                }
                if (same.size() < 2 || thickest - thinnest <= thickest * SAME_WIDTH) {
                    continue;
                }
                for (Found mesh : same) {
                    boolean isSlim = mesh.armWidths().get(arm) - thinnest <= thickest * SAME_WIDTH;
                    // an arm said to be both (wide on one side, slim on the other) is neither
                    slim.merge(mesh.object(), isSlim, (was, now) -> was.equals(now) ? was : null);
                }
            }
        }
        List<ESObject> wideArms = new ArrayList<>();
        List<ESObject> slimArms = new ArrayList<>();
        slim.forEach((object, isSlim) -> {
            if (isSlim != null) {
                (isSlim ? slimArms : wideArms).add(object);
            }
        });
        return new Lists(skin, wideArms, slimArms, parts);
    }

    private static PlayerModelPart modelPart(Part part) {
        return switch (part) {
            case HEAD -> PlayerModelPart.HAT;
            case BODY -> PlayerModelPart.JACKET;
            case LEFT_ARM -> PlayerModelPart.LEFT_SLEEVE;
            case RIGHT_ARM -> PlayerModelPart.RIGHT_SLEEVE;
            case LEFT_LEG -> PlayerModelPart.LEFT_PANTS_LEG;
            case RIGHT_LEG -> PlayerModelPart.RIGHT_PANTS_LEG;
        };
    }
}
