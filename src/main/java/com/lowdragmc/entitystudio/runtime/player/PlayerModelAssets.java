package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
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
 * The built-in player's model, skeleton and animations, shipped in the mod as one compressed NBT bundle
 * ({@value #BUNDLE}) of what the glTF importer made of {@code es_player.glb}. Baked at development time
 * ({@code PlayerBundleBakeTest}): the importer is editor code, and jglTF stays out of the runtime.
 *
 * <p>Served to every library first, on both sides, by name: {@value #SKELETON} for the skeleton,
 * {@code es_player_<name>} for a mesh, a clip, a blend space or a montage, {@value #LAYER_MATERIAL} for the skin's
 * second layer, {@value #CLOAK_CLOTH} and {@value #CLOAK_COLLISION} for the cape's cloth and the body it meets ({@link PlayerCape}).
 * The editor lists the same objects in each kind's registered folder, and a picker's spelling
 * ({@code built-in(registered:es_player_idle)}) resolves here too. No colon in a name: a registered asset copied into a
 * project becomes a file of that name.
 *
 * <p>The blueprint, {@value #BLUEPRINT}, is not here: the editor's code assembles it, which the runtime cannot, so only
 * a client's library has it ({@code PlayerBuiltins}). A server runs no pose graph.
 *
 * <p>The bundle is read once and kept (an asset source must give one instance per asset while it does not change). A
 * clip or a mesh is decoded the first time it is asked for, so listing them (the editor does, in every world) decodes
 * nothing, and a dedicated server never decodes a mesh.
 */
public final class PlayerModelAssets implements AssetSource {

    public static final String BUNDLE = "/assets/es/player/es_player.nbt";
    /** The bundle layout this reader understands; the bake writes it, a mismatch is a bake that was not rerun. */
    public static final int FORMAT = 1;

    public static final String SKELETON = EntityStudio.MODID + "_player";
    /** The built-in player's Animation Blueprint, which the editor assembles. */
    public static final String BLUEPRINT = SKELETON;
    /** The skin's second layer; the base layer and the armour are the engine's own built-in materials. */
    public static final String LAYER_MATERIAL = MaterialData.PLAYER + "_layer";

    public static final String PREFIX = SKELETON + "_";

    /** The cape's mesh, named as vanilla names its model part ({@code cape} is the bone it hangs from). */
    public static final String CLOAK = "cloak";
    /** The cloak's parts: the box that is drawn, cut to bend, and the sheet under it the cloth is simulated on. */
    public static final int CLOAK_DRAWN = 0;

    public static final int CLOAK_SHEET = 1;
    /** The cape's cloth, on the cloak ({@link PlayerCape}). */
    public static final String CLOAK_CLOTH = PREFIX + CLOAK;
    /** The body the cape meets, for its cloth: boxes on the torso and the thighs. */
    public static final String CLOAK_COLLISION = PREFIX + CLOAK + "_collision";

    public static final PlayerModelAssets INSTANCE = new PlayerModelAssets();

    /** What one mesh of the bundle needs besides its geometry: the material each of its slots is filled with. */
    public record MeshEntry(String name, List<String> materialSlots, CompoundTag data) {}

    @Nullable
    private volatile Loaded loaded;

    private final Map<String, Mesh> meshes = new LinkedHashMap<>();
    private final Map<String, Material> materials = new LinkedHashMap<>();
    private final Map<String, BlendSpace> blendSpaces = new LinkedHashMap<>();
    private final Map<String, Montage> montages = new LinkedHashMap<>();

    private PlayerModelAssets() {}

    /** The bundle as read: everything but the skeleton still encoded, by name. */
    private record Loaded(Skeleton skeleton, Map<String, MeshEntry> meshes, Map<String, CompoundTag> clips) {}

    private final Map<String, Clip> decodedClips = new LinkedHashMap<>();

    public static String meshRef(String name) {
        return PREFIX + name;
    }

    public static String clipRef(String name) {
        return PREFIX + name;
    }

    public static String blendSpaceRef(String name) {
        return PREFIX + name;
    }

    /** @param name one of {@link PlayerMontages#NAMES} */
    public static String montageRef(String name) {
        return PREFIX + name;
    }

    public Skeleton skeleton() {
        return load().skeleton;
    }

    /** The bundle's meshes in file order, with their material slots, undecoded. */
    public List<MeshEntry> meshEntries() {
        return List.copyOf(load().meshes.values());
    }

    /** Every clip, decoded: for a test or a tool; anything else asks for the one it plays ({@link #find}). */
    public Map<String, Clip> clips() {
        Map<String, Clip> all = new LinkedHashMap<>();
        for (String name : load().clips.keySet()) {
            all.put(name, clip(name));
        }
        return Collections.unmodifiableMap(all);
    }

    @Nullable
    @Override
    public <T> T find(ESAssetKind<T> kind, String ref) {
        String id = name(ref);
        if (!id.startsWith(SKELETON)) {
            return null;
        }
        if (kind == ESAssetKinds.SKELETON) {
            return id.equals(SKELETON) ? kind.cast(skeleton()) : null;
        }
        if (kind == ESAssetKinds.MATERIAL) {
            return id.equals(LAYER_MATERIAL) ? kind.cast(material(id)) : null;
        }
        if (!id.startsWith(PREFIX)) {
            return null;
        }
        String name = id.substring(PREFIX.length());
        if (kind == ESAssetKinds.CLIP) {
            return kind.cast(clip(name));
        }
        if (kind == ESAssetKinds.MESH) {
            return kind.cast(mesh(name));
        }
        if (kind == ESAssetKinds.BLEND_SPACE) {
            return kind.cast(blendSpace(name));
        }
        if (kind == ESAssetKinds.MONTAGE) {
            return kind.cast(montage(name));
        }
        if (kind == ESAssetKinds.CLOTH) {
            return id.equals(CLOAK_CLOTH) ? kind.cast(cloakCloth()) : null;
        }
        if (kind == ESAssetKinds.PHYSICS_ASSET) {
            return id.equals(CLOAK_COLLISION) ? kind.cast(cloakCollision()) : null;
        }
        return null;
    }

    /** A reference as the bare name: a picker stores a registered asset as {@code built-in(registered:<name>)}. */
    static String name(String ref) {
        return RegistryRefs.isPickerRef(ref) ? RegistryRefs.bareId(ref) : ref;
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
        if (kind == ESAssetKinds.BLEND_SPACE) {
            return PlayerBlendSpaces.NAMES.stream()
                    .map(PlayerModelAssets::blendSpaceRef)
                    .toList();
        }
        if (kind == ESAssetKinds.MONTAGE) {
            return PlayerMontages.NAMES.stream()
                    .map(PlayerModelAssets::montageRef)
                    .toList();
        }
        if (kind == ESAssetKinds.MATERIAL) {
            return List.of(LAYER_MATERIAL);
        }
        if (kind == ESAssetKinds.CLOTH) {
            return List.of(CLOAK_CLOTH);
        }
        if (kind == ESAssetKinds.PHYSICS_ASSET) {
            return List.of(CLOAK_COLLISION);
        }
        return List.of();
    }

    @Nullable
    private ClothAsset cloakCloth;

    @Nullable
    private PhysicsAsset cloakCollision;

    /** Made the first time it is asked for, off the decoded cloak: a client wearing the cape, or a tool. */
    @Nullable
    private synchronized ClothAsset cloakCloth() {
        if (cloakCloth == null) {
            Mesh cloak = mesh(CLOAK);
            if (cloak == null) {
                return null;
            }
            cloakCloth = PlayerCape.cloth(meshRef(CLOAK), cloak, CLOAK_COLLISION);
        }
        return cloakCloth;
    }

    private synchronized PhysicsAsset cloakCollision() {
        if (cloakCollision == null) {
            cloakCollision = PlayerCape.collision();
        }
        return cloakCollision;
    }

    @Nullable
    private synchronized Clip clip(String name) {
        Clip clip = decodedClips.get(name);
        if (clip == null) {
            CompoundTag tag = load().clips.get(name);
            if (tag == null) {
                return null;
            }
            clip = PlayerMontages.asPlayed(name, ClipCodec.read(tag));
            decodedClips.put(name, clip);
        }
        return clip;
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

    private synchronized Material material(String name) {
        return materials.computeIfAbsent(name, unused -> PlayerMaterials.layer());
    }

    @Nullable
    private synchronized BlendSpace blendSpace(String name) {
        BlendSpace space = blendSpaces.get(name);
        if (space == null) {
            space = PlayerBlendSpaces.create(name, this::clip);
            if (space != null) {
                blendSpaces.put(name, space);
            }
        }
        return space;
    }

    @Nullable
    private synchronized Montage montage(String name) {
        Montage montage = montages.get(name);
        if (montage == null) {
            montage = PlayerMontages.create(name, this::clip);
            if (montage != null) {
                montages.put(name, montage);
            }
        }
        return montage;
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
        Map<String, CompoundTag> clips = new LinkedHashMap<>();
        for (Tag tag : root.getList("clips", Tag.TAG_COMPOUND)) {
            CompoundTag clip = (CompoundTag) tag;
            clips.put(clip.getString("name"), clip);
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
