package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Which of a model's assets an import writes: Unity's Import Animation and Material Creation Mode: None switches and
 * its clip list, as one value.
 *
 * <p>Two levels, both needed. A kind that is off writes nothing of that kind, including whatever the file gains later:
 * a source whose clips were switched off stays without clips when the model is re-exported with one more. Within a
 * kind that is on, single assets are left out by name, and an asset the file gains later comes in the way its
 * siblings did.
 *
 * <p>It decides what is written, never what is converted: leaving the meshes out of the conversion would also leave
 * out the skin weights the root motion joint is picked by ({@code GltfImporter.rootMotionJoint}), and the clips would
 * differ depending on whether a mesh was ticked.
 *
 * @param skipped  the kinds written not at all
 * @param excluded per kind that is on, the assets left out by name
 */
public record ImportSelection(Set<ImportedKind> skipped, Map<ImportedKind, Set<String>> excluded) {

    /** Everything the file has. */
    public static final ImportSelection ALL = new ImportSelection(Set.of(), Map.of());

    public ImportSelection {
        EnumSet<ImportedKind> off = skipped.isEmpty() ? EnumSet.noneOf(ImportedKind.class) : EnumSet.copyOf(skipped);
        Map<ImportedKind, Set<String>> out = new EnumMap<>(ImportedKind.class);
        for (var entry : excluded.entrySet()) {
            if (!entry.getValue().isEmpty() && !off.contains(entry.getKey())) {
                out.put(entry.getKey(), Set.copyOf(entry.getValue()));
            }
        }
        skipped = Collections.unmodifiableSet(off);
        excluded = Collections.unmodifiableMap(out);
    }

    /** Only these kinds, all of each. */
    public static ImportSelection only(Collection<ImportedKind> kinds) {
        EnumSet<ImportedKind> skipped = EnumSet.allOf(ImportedKind.class);
        skipped.removeAll(kinds);
        return new ImportSelection(skipped, Map.of());
    }

    public boolean includesKind(ImportedKind kind) {
        return !skipped.contains(kind);
    }

    public boolean includes(ImportedKind kind, String name) {
        return includesKind(kind) && !excluded.getOrDefault(kind, Set.of()).contains(name);
    }

    /** On: every asset of the kind, and any the file gains later. Off: none of them. */
    public ImportSelection withKind(ImportedKind kind, boolean on) {
        Set<ImportedKind> nowSkipped = new HashSet<>(skipped);
        Map<ImportedKind, Set<String>> nowExcluded = new EnumMap<>(ImportedKind.class);
        nowExcluded.putAll(excluded);
        nowExcluded.remove(kind);
        if (on) {
            nowSkipped.remove(kind);
        } else {
            nowSkipped.add(kind);
        }
        return new ImportSelection(nowSkipped, nowExcluded);
    }

    /**
     * One asset in or out. Taking the last one out switches the kind off rather than leaving it on with everything
     * excluded, which would let the next asset the file gains arrive in a kind the author emptied by hand. Putting one
     * in while the kind is off switches it on with only that one.
     *
     * @param all every asset of the kind the file has
     */
    public ImportSelection withItem(ImportedKind kind, String name, boolean on, Collection<String> all) {
        return withItems(kind, List.of(name), item -> on, all);
    }

    /**
     * Several assets in or out at once, each as {@link #withItem} would put it: the import list's select all, none and
     * invert over the rows a filter shows.
     *
     * @param on    per asset, whether it is to be written; asked of each of {@code names} once, against this selection
     * @param all   every asset of the kind the file has
     */
    public ImportSelection withItems(
            ImportedKind kind, Collection<String> names, Predicate<String> on, Collection<String> all) {
        Set<String> out = new HashSet<>(includesKind(kind) ? excluded.getOrDefault(kind, Set.of()) : all);
        for (String name : names) {
            if (on.test(name)) {
                out.remove(name);
            } else {
                out.add(name);
            }
        }
        if (out.containsAll(all)) {
            return withKind(kind, false);
        }
        Set<ImportedKind> nowSkipped = new HashSet<>(skipped);
        nowSkipped.remove(kind);
        Map<ImportedKind, Set<String>> nowExcluded = new EnumMap<>(ImportedKind.class);
        nowExcluded.putAll(excluded);
        nowExcluded.put(kind, out);
        return new ImportSelection(nowSkipped, nowExcluded);
    }

    /** Whether nothing of {@code contents} would be written. */
    public boolean selectsNothingOf(Map<ImportedKind, List<String>> contents) {
        for (var entry : contents.entrySet()) {
            for (String name : entry.getValue()) {
                if (includes(entry.getKey(), name)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * {@code result} with only what this selection writes. Textures follow the materials that use them: a texture is
     * not an asset of its own here but part of the material that names it.
     *
     * @param baseName the name the skeleton is written under
     */
    public ImportResult apply(ImportResult result, String baseName) {
        boolean skeleton = result.skeleton() != null && includes(ImportedKind.SKELETON, baseName);
        List<Mesh> meshes = result.meshes().stream()
                .filter(mesh -> includes(ImportedKind.MESH, mesh.name()))
                .toList();
        List<MaterialData> materials = result.materials().stream()
                .filter(material -> includes(ImportedKind.MATERIAL, material.name()))
                .toList();
        List<Clip> clips = result.clips().stream()
                .filter(clip -> includes(ImportedKind.ANIMATION, clip.name()))
                .toList();
        Set<String> used = texturesUsedBy(materials);
        Map<String, List<String>> slots = new LinkedHashMap<>();
        Map<String, MeshGroup> groups = new LinkedHashMap<>();
        for (Mesh mesh : meshes) {
            slots.put(mesh.name(), result.meshMaterials().getOrDefault(mesh.name(), List.of()));
            MeshGroup group = result.meshGroups().get(mesh.name());
            if (group != null) {
                groups.put(mesh.name(), group);
            }
        }
        boolean physics = result.physics() != null && includes(ImportedKind.PHYSICS, baseName);
        return new ImportResult(
                skeleton ? result.skeleton() : null,
                meshes,
                materials,
                result.textures().stream()
                        .filter(texture -> used.contains(texture.name()))
                        .toList(),
                clips,
                slots,
                result.issues(),
                physics ? result.physics() : null,
                groups);
    }

    /** The texture names {@code materials} bind: files, not the sources the game supplies. */
    public static Set<String> texturesUsedBy(Collection<MaterialData> materials) {
        Set<String> used = new HashSet<>();
        for (MaterialData material : materials) {
            for (MaterialValue value : material.params().values()) {
                if (value.type() != MaterialParamType.TEXTURE) {
                    continue;
                }
                TextureBinding binding = value.asTexture();
                if (binding.isNamed()) {
                    used.add(binding.ref());
                }
            }
        }
        return used;
    }

    /**
     * Written out because the default is not stable: an enum's hash code is its identity, which changes every launch,
     * and this value is part of a cached import's key ({@code SourceCache.settingsHash}), so every source would
     * re-import on every launch. Names are hashed instead.
     */
    @Override
    public int hashCode() {
        int hash = 0;
        for (ImportedKind kind : ImportedKind.values()) {
            if (skipped.contains(kind)) {
                hash = hash * 31 + kind.folder.hashCode();
            }
            Set<String> names = excluded.get(kind);
            if (names != null) {
                hash = hash * 31 + (kind.folder.hashCode() ^ names.hashCode());
            }
        }
        return hash;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        ListTag off = new ListTag();
        for (ImportedKind kind : ImportedKind.values()) {
            if (skipped.contains(kind)) {
                off.add(StringTag.valueOf(kind.folder));
            }
        }
        tag.put("skipped", off);
        CompoundTag out = new CompoundTag();
        excluded.forEach((kind, names) -> {
            ListTag list = new ListTag();
            names.stream().sorted().forEach(name -> list.add(StringTag.valueOf(name)));
            out.put(kind.folder, list);
        });
        tag.put("excluded", out);
        return tag;
    }

    /** Absent or empty reads as {@link #ALL}. */
    public static ImportSelection fromTag(CompoundTag tag) {
        Set<ImportedKind> skipped = new HashSet<>();
        for (Tag entry : tag.getList("skipped", Tag.TAG_STRING)) {
            ImportedKind kind = ImportedKind.byFolder(entry.getAsString());
            if (kind != null) {
                skipped.add(kind);
            }
        }
        Map<ImportedKind, Set<String>> excluded = new EnumMap<>(ImportedKind.class);
        CompoundTag out = tag.getCompound("excluded");
        for (String key : out.getAllKeys()) {
            ImportedKind kind = ImportedKind.byFolder(key);
            if (kind == null) {
                continue;
            }
            Set<String> names = new HashSet<>();
            for (Tag name : out.getList(key, Tag.TAG_STRING)) {
                names.add(name.getAsString());
            }
            excluded.put(kind, names);
        }
        return new ImportSelection(skipped, excluded);
    }
}
