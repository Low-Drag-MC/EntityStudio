package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's model, skeleton and animations, shipped inside the mod: one compressed NBT bundle
 * ({@value #BUNDLE}) of what the glTF importer made of {@code es_player.glb}, in the engine's own codecs. Baked at
 * development time ({@code PlayerBundleBakeTest}); the importer itself cannot run here (it is editor code, and jglTF
 * stays out of the runtime).
 *
 * <p>Served to every library first, on both sides, under references of its own shape: {@code es:player} for the
 * skeleton and {@code es:player/<kind>/<name>} for the rest. The resource browser's spelling of a built-in,
 * {@code built-in(...)} around the same id, is accepted too.
 *
 * <p>Read once, on first use, and kept: the assets are small and every player shares them, and the source contract
 * wants one instance per asset for as long as it does not change, which a bundle in the jar never does. Meshes are
 * decoded only when a mesh is first asked for, which on a dedicated server is never.
 */
public final class PlayerModelAssets implements AssetSource {

    public static final String BUNDLE = "/assets/es/player/es_player.nbt";
    /** The bundle layout this reader understands; the bake writes it, a mismatch is a bake that was not rerun. */
    public static final int FORMAT = 1;

    public static final String NAMESPACE_ID = EntityStudio.MODID + ":player";
    public static final String SKELETON = NAMESPACE_ID;
    private static final String MESH = NAMESPACE_ID + "/mesh/";
    private static final String CLIP = NAMESPACE_ID + "/clip/";
    private static final String MATERIAL = NAMESPACE_ID + "/material/";
    private static final String BLEND_SPACE = NAMESPACE_ID + "/blend/";
    private static final String BUILTIN_PREFIX = "built-in(";

    public static final PlayerModelAssets INSTANCE = new PlayerModelAssets();

    /** What one mesh of the bundle needs besides its geometry: the material each of its slots is filled with. */
    public record MeshEntry(String name, List<String> materialSlots, CompoundTag data) {}

    @Nullable
    private volatile Loaded loaded;

    private final Map<String, Mesh> meshes = new LinkedHashMap<>();
    private final Map<String, Material> materials = new LinkedHashMap<>();
    private final Map<String, BlendSpace> blendSpaces = new LinkedHashMap<>();

    private PlayerModelAssets() {}

    private record Loaded(Skeleton skeleton, Map<String, MeshEntry> meshes, Map<String, Clip> clips) {}

    public static String meshRef(String name) {
        return MESH + name;
    }

    public static String clipRef(String name) {
        return CLIP + name;
    }

    public static String materialRef(String name) {
        return MATERIAL + name;
    }

    public static String blendSpaceRef(String name) {
        return BLEND_SPACE + name;
    }

    public Skeleton skeleton() {
        return load().skeleton;
    }

    /** The bundle's meshes in file order, with their material slots, undecoded. */
    public List<MeshEntry> meshEntries() {
        return List.copyOf(load().meshes.values());
    }

    public Map<String, Clip> clips() {
        return Collections.unmodifiableMap(load().clips);
    }

    @Nullable
    @Override
    public <T> T find(ESAssetKind<T> kind, String ref) {
        String id = ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(")")
                ? ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1)
                : ref;
        if (!id.startsWith(NAMESPACE_ID)) {
            return null;
        }
        if (kind == ESAssetKinds.SKELETON) {
            return id.equals(SKELETON) ? kind.cast(skeleton()) : null;
        }
        if (kind == ESAssetKinds.CLIP && id.startsWith(CLIP)) {
            return kind.cast(load().clips.get(id.substring(CLIP.length())));
        }
        if (kind == ESAssetKinds.MESH && id.startsWith(MESH)) {
            return kind.cast(mesh(id.substring(MESH.length())));
        }
        if (kind == ESAssetKinds.MATERIAL && id.startsWith(MATERIAL)) {
            return kind.cast(material(id.substring(MATERIAL.length())));
        }
        if (kind == ESAssetKinds.BLEND_SPACE && id.startsWith(BLEND_SPACE)) {
            return kind.cast(blendSpace(id.substring(BLEND_SPACE.length())));
        }
        return null;
    }

    @Override
    public List<String> refs(ESAssetKind<?> kind) {
        if (kind == ESAssetKinds.SKELETON) {
            return List.of(SKELETON);
        }
        if (kind == ESAssetKinds.CLIP) {
            return load().clips.keySet().stream()
                    .map(PlayerModelAssets::clipRef)
                    .toList();
        }
        if (kind == ESAssetKinds.MESH) {
            return load().meshes.keySet().stream()
                    .map(PlayerModelAssets::meshRef)
                    .toList();
        }
        return List.of();
    }

    @Nullable
    private synchronized Mesh mesh(String name) {
        Mesh mesh = meshes.get(name);
        if (mesh == null) {
            MeshEntry entry = load().meshes.get(name);
            if (entry == null) {
                return null;
            }
            mesh = MeshCodec.read(entry.data());
            meshes.put(name, mesh);
        }
        return mesh;
    }

    @Nullable
    private synchronized Material material(String name) {
        Material material = materials.get(name);
        if (material == null) {
            material = PlayerMaterials.create(name);
            if (material != null) {
                materials.put(name, material);
            }
        }
        return material;
    }

    @Nullable
    private synchronized BlendSpace blendSpace(String name) {
        BlendSpace space = blendSpaces.get(name);
        if (space == null) {
            space = PlayerBlendSpaces.create(name);
            if (space != null) {
                blendSpaces.put(name, space);
            }
        }
        return space;
    }

    private Loaded load() {
        Loaded done = loaded;
        if (done != null) {
            return done;
        }
        synchronized (this) {
            if (loaded == null) {
                loaded = read();
            }
            return loaded;
        }
    }

    private static Loaded read() {
        CompoundTag root;
        try (InputStream in = PlayerModelAssets.class.getResourceAsStream(BUNDLE)) {
            if (in == null) {
                throw new IllegalStateException("the built-in player bundle is missing from the jar: " + BUNDLE);
            }
            root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            throw new UncheckedIOException("reading the built-in player bundle " + BUNDLE, e);
        }
        int format = root.getInt("format");
        if (format != FORMAT) {
            throw new IllegalStateException(
                    "the built-in player bundle is format " + format + ", this build reads " + FORMAT);
        }
        Skeleton skeleton = SkeletonCodec.read(root.getCompound("skeleton"));
        Map<String, MeshEntry> meshes = new LinkedHashMap<>();
        for (Tag tag : root.getList("meshes", Tag.TAG_COMPOUND)) {
            CompoundTag mesh = (CompoundTag) tag;
            List<String> slots = new ArrayList<>();
            for (Tag slot : mesh.getList("materials", Tag.TAG_STRING)) {
                slots.add(slot.getAsString());
            }
            meshes.put(
                    mesh.getString("name"),
                    new MeshEntry(mesh.getString("name"), List.copyOf(slots), mesh.getCompound("mesh")));
        }
        Map<String, Clip> clips = new LinkedHashMap<>();
        for (Tag tag : root.getList("clips", Tag.TAG_COMPOUND)) {
            Clip clip = ClipCodec.read((CompoundTag) tag);
            clips.put(clip.name(), clip);
        }
        return new Loaded(skeleton, meshes, clips);
    }

    /** The bundle a bake writes: {@code meshes} name → (material slot names, encoded mesh). */
    public static CompoundTag bundle(Skeleton skeleton, List<MeshEntry> meshes, List<Clip> clips) {
        CompoundTag root = new CompoundTag();
        root.putInt("format", FORMAT);
        root.put("skeleton", SkeletonCodec.write(skeleton));
        ListTag meshList = new ListTag();
        for (MeshEntry entry : meshes) {
            CompoundTag mesh = new CompoundTag();
            mesh.putString("name", entry.name());
            ListTag slots = new ListTag();
            entry.materialSlots().forEach(slot -> slots.add(net.minecraft.nbt.StringTag.valueOf(slot)));
            mesh.put("materials", slots);
            mesh.put("mesh", entry.data());
            meshList.add(mesh);
        }
        root.put("meshes", meshList);
        ListTag clipList = new ListTag();
        clips.forEach(clip -> clipList.add(ClipCodec.write(clip)));
        root.put("clips", clipList);
        return root;
    }

    public static CompoundTag encode(Mesh mesh) {
        return MeshCodec.write(mesh);
    }
}
