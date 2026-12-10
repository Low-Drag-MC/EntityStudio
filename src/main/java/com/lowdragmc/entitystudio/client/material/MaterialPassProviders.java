package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.UnknownMaterial;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * What each kind of {@link Material} draws, on this side — the client half of {@code MaterialTypes}
 * (design doc 48 §5.2). A shader material draws itself once; any other kind is asked, draw by draw,
 * for its passes, and may answer with none — the slot then draws nothing this frame.
 */
public final class MaterialPassProviders {

    /** Turns one kind of material into the passes one draw makes. */
    @FunctionalInterface
    public interface Provider<M extends Material> {
        void passes(M material, MaterialDrawContext context, Consumer<MaterialPass> out);
    }

    private static final Map<String, Provider<?>> BY_ID = new ConcurrentHashMap<>();
    /** The kinds {@linkplain #registerFixed registered fixed}. */
    private static final Set<String> FIXED = ConcurrentHashMap.newKeySet();

    private static final Set<String> UNDRAWABLE_REPORTED = ConcurrentHashMap.newKeySet();

    private MaterialPassProviders() {}

    /** A kind whose passes may differ from draw to draw: asked every time (the armor in a slot). */
    public static <M extends Material> void register(MaterialType<M> type, Provider<M> provider) {
        BY_ID.put(type.id(), provider);
        FIXED.remove(type.id());
    }

    /**
     * A kind whose passes for a material are the same for every draw and every body, as long as the material is the
     * same object: a slot holding one may be worked out once and kept between frames ({@code MaterialPassCache}, doc
     * 79 §6.9). Kept, it is still worked out afresh every so often.
     */
    public static <M extends Material> void registerFixed(MaterialType<M> type, Provider<M> provider) {
        BY_ID.put(type.id(), provider);
        FIXED.add(type.id());
    }

    /** Whether a material's passes are the same for every draw: a shader material, or one of a fixed kind. */
    public static boolean fixed(Material material) {
        return material instanceof MaterialData
                || !(material instanceof UnknownMaterial)
                        && FIXED.contains(material.materialType().id());
    }

    /**
     * Adds a material's passes for this draw.
     *
     * @param overlay whether the material is one of the renderer's overlays — every pass it makes is one
     * @return false for a kind this client cannot draw, which the caller draws as unassigned
     */
    @SuppressWarnings("unchecked")
    public static boolean collect(
            Material material, MaterialDrawContext context, boolean overlay, List<MaterialPass> out) {
        if (material instanceof MaterialData data) {
            out.add(new MaterialPass(data, overlay, null));
            return true;
        }
        // a material read before its kind was registered stays the stand-in it was read as
        Provider<Material> provider = material instanceof UnknownMaterial
                ? null
                : (Provider<Material>) BY_ID.get(material.materialType().id());
        if (provider == null) {
            if (UNDRAWABLE_REPORTED.add(material.materialType().id())) {
                EntityStudio.LOGGER.warn(
                        "[es] material '{}' is of the kind '{}', which this client cannot draw",
                        material.name(),
                        material.materialType().id());
            }
            return false;
        }
        int before = out.size();
        try {
            provider.passes(material, context, pass -> out.add(overlay ? pass.asOverlay() : pass));
        } catch (RuntimeException e) {
            // an add-on's provider throwing is an unassigned slot and one log line, not a crashed client
            out.subList(before, out.size()).clear();
            if (UNDRAWABLE_REPORTED.add(material.materialType().id() + "#threw")) {
                EntityStudio.LOGGER.warn(
                        "[es] material '{}' of the kind '{}' threw while deciding what to draw",
                        material.name(),
                        material.materialType().id(),
                        e);
            }
            return false;
        }
        return true;
    }
}
