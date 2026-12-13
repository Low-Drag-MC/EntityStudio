package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes.ParameterChannelRow;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.ParameterKind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A Material Parameters row has a channel for each parameter its slot's materials have, and a Custom Primitive Data
 * row one for each run of numbers its renderer's materials read, from the moment the row is added: what can be keyed is
 * read off the row, never typed in. A channel with no key is not saved, so the channels are made again on open and
 * after every restore; one keyed for what the materials no longer have stays, keying nothing, for its author to remove.
 *
 * <p>Always in the materials' order, keyed or not, as {@link SequencePostEffects} keeps an effect's.
 *
 * @implNote Unreal lists the same in its tracks' "+ Parameter" menus. Its custom primitive data menu also keys any
 *     index typed in; here every number a material reads is read through a parameter it declares, so the list has
 *     them all.
 */
final class SequenceMaterialRows {

    private SequenceMaterialRows() {}

    /**
     * What one channel keys: a material parameter, or the custom primitive data from {@code index} on (-1 for a
     * material's).
     *
     * @param name what a material's is called; for custom data, the parameters that read it
     * @param own  its value before anything keys it, which a first key starts from
     */
    record Listed(String name, ParameterKind kind, int index, float[] own) {}

    static boolean isTrack(Row row) {
        return row.type == SequenceRowTypes.MATERIAL_PARAMETERS || row.type == SequenceRowTypes.CUSTOM_PRIMITIVE_DATA;
    }

    /** Each mesh renderer of {@code slot}'s body, in the body's order ({@link SequenceProperties#componentsOf}). */
    static List<ComponentPath> renderersOf(@Nullable Slot slot) {
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        List<ComponentPath> found = new ArrayList<>();
        if (body != null) {
            SequenceProperties.walk(body, "", (component, path) -> {
                if (component instanceof MeshRendererBase) {
                    found.add(path);
                }
            });
        }
        return found;
    }

    /** The components a track can key: those with keyable properties, and every mesh renderer, in the body's order. */
    static List<ComponentPath> keyableOf(@Nullable Slot slot) {
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        List<ComponentPath> found = new ArrayList<>();
        if (body != null) {
            SequenceProperties.walk(body, "", (component, path) -> {
                if (component instanceof MeshRendererBase
                        || !SequenceProperties.of(path.kind()).isEmpty()) {
                    found.add(path);
                }
            });
        }
        return found;
    }

    @Nullable
    static MeshRendererBase rendererOf(@Nullable Slot slot, ComponentPath path) {
        ESObject body = slot == null ? null : SequenceProperties.bodyOf(slot);
        return body != null && path.in(body) instanceof MeshRendererBase renderer ? renderer : null;
    }

    /**
     * What the renderer's references are read from. A body here is its prefab's template, in no tree, so its
     * components resolve nothing themselves ({@code ESComponent.assets}).
     */
    private static ESAssets library() {
        return ESAssets.installed(true);
    }

    /** A renderer a row keys, and its material slot there ({@link MeshRendererBase#ALL_SLOTS} for a data row). */
    record Keyed(ComponentPath renderer, int slot) {}

    /**
     * What the rows of {@code type} on {@code slot} other than the one with {@code self} for settings key, each renderer
     * named as {@link #renderersOf} names it: a second row on one of them would only write over the first, so neither
     * the + menu nor Details offers it.
     */
    static Set<Keyed> keyedByOthers(Slot slot, @Nullable Map<String, Object> self, SequenceRowType type) {
        Set<Keyed> keyed = new HashSet<>();
        for (Row row : slot.rows) {
            if (row.type == type && row.settings != self) {
                keyed.add(new Keyed(
                        SequenceProperties.canonical(slot, SequenceRowTypes.componentOf(row.settings)),
                        SequenceRowTypes.materialSlotOf(row)));
            }
        }
        return keyed;
    }

    /**
     * What the renderer and slot fields of the row with {@code settings} offer is read from, cheap enough to compare
     * every tick: the row's own choice, the other rows of its kind, and the body, which another stand-in, its prefab
     * saved again or the renderer's mesh imported again changes under fields already listed.
     */
    static List<Object> offeredFrom(Slot slot, Map<String, Object> settings, @Nullable MeshRendererBase renderer) {
        List<Object> from = new ArrayList<>();
        from.add(SequenceRowTypes.componentOf(settings));
        from.add(SequenceRowTypes.materialSlotOf(settings));
        from.add(slot.prefab);
        ResourceLocation prefab = slot.prefab.isEmpty() ? null : ResourceLocation.tryParse(slot.prefab);
        // a built-in body is made by code, the same every time
        from.add(prefab == null || Prefabs.has(prefab) ? null : library().getKnown(ESAssetKinds.PREFAB, slot.prefab));
        from.add(
                renderer == null
                        ? null
                        : library()
                                .getKnown(ESAssetKinds.MESH, renderer.meshRef().ref()));
        SequenceRowType type = null;
        for (Row row : slot.rows) {
            if (row.settings == settings) {
                type = row.type;
            }
        }
        for (Row row : slot.rows) {
            if (row.type == type && row.settings != settings) {
                from.add(SequenceRowTypes.componentOf(row.settings));
                from.add(SequenceRowTypes.materialSlotOf(row));
            }
        }
        return from;
    }

    /** As many as its mesh has; as many as it names materials for while the mesh does not resolve. */
    static int slotCount(MeshRendererBase renderer) {
        Mesh mesh = library().get(ESAssetKinds.MESH, renderer.meshRef().ref());
        return mesh != null ? mesh.materialSlotCount() : renderer.materials().length;
    }

    /** As the menu and the slot field list it: with the slot's material when it has one. */
    static Component slotName(@Nullable MeshRendererBase renderer, int slot) {
        if (slot == MeshRendererBase.ALL_SLOTS) {
            return Component.translatable("es.sequence.material_slot.all");
        }
        String[] materials = renderer == null ? new String[0] : renderer.materials();
        String material = slot < materials.length && materials[slot] != null ? materials[slot] : "";
        return material.isEmpty()
                ? Component.translatable("es.sequence.material_slot.index", slot)
                : Component.translatable(
                        "es.sequence.material_slot.named",
                        slot,
                        SequenceRowTypes.shortName(AssetLookup.displayName(material)));
    }

    /**
     * What the slot's sections are drawn with — its material and the overlays over it — or every slot's; nothing for a
     * slot the mesh has not got, which no section draws.
     */
    static List<MaterialData> materialsOn(MeshRendererBase renderer, int slot) {
        Set<MaterialData> found = Collections.newSetFromMap(new IdentityHashMap<>());
        List<MaterialData> ordered = new ArrayList<>();
        String[] materials = renderer.materials();
        int count = slotCount(renderer);
        int first = slot == MeshRendererBase.ALL_SLOTS ? 0 : slot;
        int end = slot == MeshRendererBase.ALL_SLOTS ? count : Math.min(slot + 1, count);
        for (int i = first; i < end; i++) {
            List<String> drawn = new ArrayList<>();
            drawn.add(i < materials.length ? materials[i] : null);
            // the slot's own overlays when it has any, else the renderer's, as MeshRendererBase.overlaysForSlot
            List<String> own = renderer.getOverlayMaterials(true, i);
            drawn.addAll(own.isEmpty() ? renderer.getOverlayMaterials(false, 0) : own);
            for (String ref : drawn) {
                if (library().get(ESAssetKinds.MATERIAL, ref) instanceof MaterialData data && found.add(data)) {
                    ordered.add(data);
                }
            }
        }
        return ordered;
    }

    /**
     * The parameters keyable on {@code slot}'s materials, in their order: each once by name, a number apart from a
     * vector or colour of the same name, as the renderer keeps them. Not one read from custom primitive data, which is
     * the object's, keyed on its own row.
     */
    static List<Listed> materialParameters(MeshRendererBase renderer, int slot) {
        Map<String, Listed> found = new LinkedHashMap<>();
        for (MaterialData material : materialsOn(renderer, slot)) {
            for (MaterialParam param : material.shader().params()) {
                ParameterKind kind = ParameterKind.of(param.type(), true);
                if (kind != null && !param.usesCustomPrimitiveData()) {
                    found.putIfAbsent(
                            (kind == ParameterKind.SCALAR ? "s:" : "v:") + param.name(),
                            new Listed(param.name(), kind, -1, own(material.param(param.name()), kind)));
                }
            }
        }
        return List.copyOf(found.values());
    }

    private static float[] own(@Nullable MaterialValue value, ParameterKind kind) {
        float[] given = value == null ? new float[0] : value.floats();
        float[] own = new float[kind.channels()];
        for (int i = 0; i < own.length; i++) {
            own[i] = i < given.length ? given[i] : kind.unkeyed();
        }
        return own;
    }

    /**
     * The runs of custom primitive data the renderer's materials read, by where each starts, then its kind; each named
     * by the parameters that read it, and starting from what the renderer holds there.
     */
    static List<Listed> customData(MeshRendererBase renderer) {
        Map<Long, List<String>> names = new TreeMap<>();
        Map<Long, ParameterKind> kinds = new LinkedHashMap<>();
        for (MaterialData material : materialsOn(renderer, MeshRendererBase.ALL_SLOTS)) {
            for (MaterialParam param : material.shader().params()) {
                ParameterKind kind = ParameterKind.of(param.type(), false);
                if (kind != null && param.usesCustomPrimitiveData()) {
                    long key = (long) param.primitiveDataIndex() * ParameterKind.values().length + kind.ordinal();
                    List<String> named = names.computeIfAbsent(key, k -> new ArrayList<>());
                    if (!named.contains(param.name())) {
                        named.add(param.name());
                    }
                    kinds.put(key, kind);
                }
            }
        }
        float[] data = renderer.getCustomPrimitiveData();
        List<Listed> listed = new ArrayList<>();
        names.forEach((key, named) -> {
            ParameterKind kind = kinds.get(key);
            int index = (int) (key / ParameterKind.values().length);
            float[] own = new float[kind.channels()];
            for (int i = 0; i < own.length; i++) {
                own[i] = index + i < data.length ? data[index + i] : 0f;
            }
            listed.add(new Listed(String.join(", ", named), kind, index, own));
        });
        return listed;
    }

    /** What {@code track}'s renderer has to key; nothing while the renderer cannot be found. */
    static List<Listed> listedOn(Row track, @Nullable Slot slot) {
        MeshRendererBase renderer = rendererOf(slot, SequenceRowTypes.componentOf(track.settings));
        if (renderer == null) {
            return List.of();
        }
        return track.type == SequenceRowTypes.MATERIAL_PARAMETERS
                ? materialParameters(renderer, SequenceRowTypes.materialSlotOf(track))
                : customData(renderer);
    }

    /**
     * Orders {@code track}'s channels: one per thing listed in the materials' order (kept, or new and empty), then the
     * keyed ones for what is not listed. An empty one of those is dropped: it keys nothing and would not be saved.
     *
     * @return whether the channels changed
     */
    static boolean sync(Row track, @Nullable Slot slot) {
        return isTrack(track) && order(track, listedOn(track, slot));
    }

    static boolean order(Row track, List<Listed> listed) {
        boolean customData = track.type == SequenceRowTypes.CUSTOM_PRIMITIVE_DATA;
        boolean renamed = false;
        List<Row> ordered = new ArrayList<>();
        for (Listed each : listed) {
            Row channel = find(track, each, ordered);
            if (channel == null) {
                channel = customData
                        ? SequenceRowTypes.customDataChannel(each.kind(), each.index())
                        : SequenceRowTypes.materialChannel(each.kind(), each.name());
                channel.document = track.document;
            }
            if (customData) {
                renamed |= relabel(channel, "[" + each.index() + "] " + each.name());
            }
            ordered.add(channel);
        }
        for (Row child : track.children) {
            if (child.type instanceof ParameterChannelRow type && !child.points.isEmpty() && !ordered.contains(child)) {
                // nothing reads it now: named by where it starts alone
                if (customData) {
                    renamed |= relabel(child, "[" + type.index(child) + "]");
                }
                ordered.add(child);
            }
        }
        if (ordered.equals(track.children)) {
            return renamed;
        }
        track.children.clear();
        track.children.addAll(ordered);
        return true;
    }

    private static boolean relabel(Row channel, String label) {
        boolean changed = !label.equals(channel.label);
        channel.label = label;
        return changed;
    }

    @Nullable
    private static Row find(Row track, Listed listed, List<Row> taken) {
        for (Row child : track.children) {
            if (!taken.contains(child) && matches(child, listed)) {
                return child;
            }
        }
        return null;
    }

    private static boolean matches(Row channel, Listed listed) {
        if (!(channel.type instanceof ParameterChannelRow type) || type.kind != listed.kind()) {
            return false;
        }
        return SequenceRowTypes.isMaterialChannel(channel)
                ? listed.index() < 0 && channel.label.equals(listed.name())
                : type.index(channel) == listed.index();
    }

    /** On open and after every restore. */
    static void syncAll(SequenceDocument document) {
        for (Slot slot : document.slots()) {
            syncSlot(slot);
        }
    }

    /**
     * And when what the object is made from changes: other renderers, other materials.
     *
     * @return whether any row's channels changed
     */
    static boolean syncSlot(Slot slot) {
        boolean changed = false;
        for (Row row : slot.rows) {
            changed |= sync(row, slot);
        }
        return changed;
    }

    /**
     * Adds what {@code track}'s channels are listed from to {@code into}, as the library holds it now: its renderer's
     * mesh, and each material it draws with, with the shader that declares the parameters. Loads nothing
     * ({@link ESAssets#getKnown}); another object for any is a re-save.
     */
    static void readFrom(Row track, @Nullable ESObject body, List<Object> into) {
        ComponentPath path = SequenceRowTypes.componentOf(track.settings);
        into.add(path);
        into.add(SequenceRowTypes.materialSlotOf(track));
        if (body == null || !(path.in(body) instanceof MeshRendererBase renderer)) {
            return;
        }
        Mesh mesh = library().getKnown(ESAssetKinds.MESH, renderer.meshRef().ref());
        into.add(mesh);
        String[] materials = renderer.materials();
        int count = mesh != null ? mesh.materialSlotCount() : materials.length;
        for (int i = 0; i < count; i++) {
            readMaterial(i < materials.length ? materials[i] : null, into);
            for (String overlay : renderer.getOverlayMaterials(true, i)) {
                readMaterial(overlay, into);
            }
        }
        for (String overlay : renderer.getOverlayMaterials(false, 0)) {
            readMaterial(overlay, into);
        }
    }

    private static void readMaterial(@Nullable String ref, List<Object> into) {
        MaterialData material =
                library().getKnown(ESAssetKinds.MATERIAL, ref) instanceof MaterialData data ? data : null;
        into.add(material);
        into.add(material == null ? null : material.shader());
    }

    /** What a channel keys as listed from its renderer's materials; null for one they have not got. */
    @Nullable
    static Listed listedFor(SequenceDocument document, Row channel) {
        if (!(channel.type instanceof ParameterChannelRow)) {
            return null;
        }
        Row track = document.trackOf(channel);
        if (track == null || !isTrack(track)) {
            return null;
        }
        for (Listed each : listedOn(track, document.slotOf(track))) {
            if (matches(channel, each)) {
                return each;
            }
        }
        return null;
    }

    /** Whether the materials have what a channel keys; a channel for what they have not got keys nothing. */
    static boolean isListed(SequenceDocument document, Row channel) {
        return listedFor(document, channel) != null;
    }

    /**
     * What a channel's numbers are while it is unkeyed, which a first key starts from: a key at zero would be a change
     * nobody asked for. Null for a channel the materials do not list.
     */
    @Nullable
    static float[] ownValues(SequenceDocument document, Row channel) {
        Listed listed = listedFor(document, channel);
        return listed == null ? null : listed.own().clone();
    }
}
