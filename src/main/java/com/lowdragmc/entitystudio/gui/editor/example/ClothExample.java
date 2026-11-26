package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Two cloths built from nothing but code (doc 72 §3): a flag hanging from a pole, and a small walking body wearing a
 * cape that drapes over a capsule on its back. No imported source and no dev assets: the skeletons, the meshes (a
 * {@link GridSheet} each for the cloth), the physics asset and the cloths are made here, through the same asset API an
 * author's code would use — {@link ClothAsset#create} on the mesh, the Max Distance mask painted value by value.
 *
 * <pre>
 * Flag    Pole (one joint)       a pole of 3 blocks and a 13 × 9 sheet off its top, the column at the pole pinned;
 *                                 a breeze along it (a point wind source just upwind), reaching the flag alone
 * Cape    Root └ Body            a box body, a head, and a 9 × 13 sheet off the shoulders, the top row pinned;
 *                                 Body bobs as it walks (a looping clip), a capsule on it keeps the cape off the back
 * </pre>
 *
 * <p>Model {@code +Z} is the body's back (see {@link RibbonExample#ANCHOR_BACK}), so the cape hangs at {@code +Z}.
 * One model unit is one block.
 */
public final class ClothExample {

    /** The flag's sheet: columns along the pole's arm, rows down it. */
    public static final int FLAG_COLUMNS = 13;

    public static final int FLAG_ROWS = 9;
    public static final float FLAG_WIDTH = 1.6f;
    public static final float FLAG_HEIGHT = 1.0f;
    public static final float POLE_HEIGHT = 3f;
    private static final float POLE_HALF = 0.05f;
    /** Where the flag's top edge is, just under the pole's tip. */
    public static final float FLAG_TOP = 2.9f;

    /** The cape's sheet: columns across the shoulders, rows down the back. */
    public static final int CAPE_COLUMNS = 9;

    public static final int CAPE_ROWS = 13;
    public static final float CAPE_WIDTH = 0.6f;
    public static final float CAPE_HEIGHT = 1.2f;
    /** The shoulders, where the cape's top row is pinned. */
    public static final float SHOULDER_HEIGHT = 1.45f;
    /** How far behind the body's middle the cape hangs: on the back of the box. */
    public static final float CAPE_BACK = 0.2f;
    /** The capsule on the back: reaches a little past the cape's rest, so the cape drapes over it. */
    public static final float CAPSULE_RADIUS = 0.24f;

    public static final float CAPSULE_HALF_HEIGHT = 0.45f;

    public static final String POLE = "Pole";
    public static final String ROOT = "Root";
    public static final String BODY = "Body";
    /** Where the body bone stands at rest. */
    public static final float BODY_HEIGHT = 0.75f;

    /** The submesh the cloth is in, on both meshes: the solid part is submesh 0. */
    public static final int CLOTH_SUBMESH = 1;

    private ClothExample() {}

    /** The prefabs it writes, the cloths they wear, and the object on the flag holding its breeze. */
    public record Built(
            ResourceLocation flag, ResourceLocation cape, String flagCloth, String capeCloth, String breeze) {}

    /**
     * Writes both: skeletons, meshes, two materials, a clip, a physics asset, the cloths and the two prefabs.
     *
     * @param name what the assets and the prefabs are named after
     */
    public static Built install(String name) {
        // plain colours, not the untextured default: that draws the missing texture, which on a cloth reads as the
        // cloth
        // editor's colour for a value of 0
        String solid = CharacterExample.writeAsset(MaterialResource.INSTANCE, name, plain(name, 0.72f, 0.72f, 0.7f));
        String cloth = CharacterExample.writeAsset(
                MaterialResource.INSTANCE, name + "Cloth", plain(name + "Cloth", 0.7f, 0.18f, 0.16f));
        String[] material = {solid, cloth};

        // ---- the flag ----
        String flagName = name + "Flag";
        Skeleton flagSkeleton = flagSkeleton();
        String flagSkeletonRef = CharacterExample.writeAsset(SkeletonResource.INSTANCE, flagName, flagSkeleton);
        Mesh flagMesh = flagMesh(flagName);
        String flagMeshRef = CharacterExample.writeAsset(MeshResource.INSTANCE, flagName, flagMesh);
        String flagClothRef =
                CharacterExample.writeAsset(ClothResource.INSTANCE, flagName, flagCloth(flagMeshRef, flagMesh));
        ESObject flag = tree(
                flagName,
                flagSkeleton,
                flagSkeletonRef,
                flagMeshRef,
                material,
                flagClothRef,
                null,
                flagMiddle(new Vector3f()));
        flag.addChild(breeze(flagName));
        ResourceLocation flagPrefab = CharacterExample.writePrefab(flagName, flag);

        // ---- the walker and its cape ----
        String capeName = name + "Cape";
        Skeleton capeSkeleton = capeSkeleton();
        String capeSkeletonRef = CharacterExample.writeAsset(SkeletonResource.INSTANCE, capeName, capeSkeleton);
        Mesh capeMesh = capeMesh(capeName);
        String capeMeshRef = CharacterExample.writeAsset(MeshResource.INSTANCE, capeName, capeMesh);
        String physicsRef = CharacterExample.writeAsset(PhysicsAssetResource.INSTANCE, capeName, backCapsule());
        ClothAsset cape = capeCloth(capeMeshRef, capeMesh);
        cape.physicsAsset = physicsRef;
        String capeClothRef = CharacterExample.writeAsset(ClothResource.INSTANCE, capeName, cape);
        String clipRef = CharacterExample.writeAsset(ClipResource.INSTANCE, capeName, bob());
        ESObject walker = tree(
                capeName, capeSkeleton, capeSkeletonRef, capeMeshRef, material, capeClothRef, clipRef, new Vector3f());
        // something to carry it about: `/es walk` sends it off
        walker.addComponent(new CharacterMovementComponent());
        walker.addComponent(new WalkForwardComponent());
        ResourceLocation capePrefab = CharacterExample.writePrefab(capeName, walker);
        return new Built(flagPrefab, capePrefab, flagClothRef, capeClothRef, windObject(flagName));
    }

    // ---- the flag ----

    public static Skeleton flagSkeleton() {
        LocalPose bind = new LocalPose(1);
        bind.setRotation(0, 0f, 0f, 0f, 1f);
        bind.setScale(0, 1f, 1f, 1f);
        return new Skeleton(new Joint[] {new Joint(POLE, -1)}, bind);
    }

    /** The pole (submesh 0) and the flag (submesh 1), both wholly on the pole's one joint. */
    public static Mesh flagMesh(String name) {
        SubMesh pole = box(0, -POLE_HALF, 0, -POLE_HALF, POLE_HALF, POLE_HEIGHT, POLE_HALF, 0);
        // the sheet's own top edge along the pole's arm: its first column against the pole
        Matrix4f place = new Matrix4f().translation(POLE_HALF + FLAG_WIDTH / 2, FLAG_TOP, 0);
        SubMesh sheet = GridSheet.build(CLOTH_SUBMESH, FLAG_COLUMNS, FLAG_ROWS, FLAG_WIDTH, FLAG_HEIGHT, place, 0);
        return new Mesh(name, new String[] {POLE}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {pole, sheet});
    }

    /**
     * The middle of the flag as it is drawn at rest, the tree's space: where its renderer's object stands, so that the
     * cloth is blown where the flag is rather than at the foot of the pole.
     */
    public static Vector3f flagMiddle(Vector3f dest) {
        return dest.set(POLE_HALF + FLAG_WIDTH / 2, FLAG_TOP - FLAG_HEIGHT / 2, 0);
    }

    /** How fast the flag's breeze blows at its source, blocks per second; less the farther from it. */
    public static final float WIND_SPEED = 8f;

    /** How far the flag's breeze reaches, blocks: past the flag's far end, and no farther. */
    public static final float WIND_RADIUS = 3f;

    /**
     * How far upwind of the flag's middle the breeze's source stands, blocks: where the flag is blown, its speed is
     * {@code 8 · (1 − (1.5 / 3)²) = 6}, a fresh breeze that holds this flag out.
     */
    public static final float WIND_UPWIND = 1.5f;

    /** The object holding the flag's breeze, under the flag's root. */
    public static String windObject(String flagName) {
        return flagName + "Wind";
    }

    /**
     * The breeze the flag brings: a point wind on the pole's side of it, at its height, blowing along the flag from the
     * pole to its free end and reaching just past it. Its own: a body standing a few blocks off is not blown by it.
     */
    public static ESObject breeze(String flagName) {
        ESObject wind = new ESObject(windObject(flagName));
        wind.transform().localPosition(flagMiddle(new Vector3f()).sub(WIND_UPWIND, 0, 0));
        WindSourceComponent source = wind.addComponent(new WindSourceComponent());
        source.setWindType(WindSourceType.POINT);
        source.setSpeed(WIND_SPEED);
        source.setRadius(WIND_RADIUS);
        return wind;
    }

    /**
     * How much the air holds the flag back and lifts it (its drag and lift where nothing is painted): more than the
     * cloth default of 0.035, a light fabric's, so that a fresh breeze holds it out against Minecraft's gravity, which
     * is three times the Earth's — at the default the breeze barely stirs it.
     */
    public static final float FLAG_AIR = 0.2f;

    /** The column against the pole held, the rest free to fall up to two blocks from where it is drawn at rest. */
    public static ClothAsset flagCloth(String meshRef, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(meshRef, mesh, CLOTH_SUBMESH, -1);
        asset.config.maxDistance.set(0, 2);
        asset.config.drag.set(FLAG_AIR, 1);
        asset.config.lift.set(FLAG_AIR, 1);
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int row = 0; row < FLAG_ROWS; row++) {
            for (int column = 0; column < FLAG_COLUMNS; column++) {
                maxDistance[GridSheet.vertex(FLAG_COLUMNS, row, column)] = column == 0 ? 0 : 1;
            }
        }
        return asset;
    }

    // ---- the walker ----

    public static Skeleton capeSkeleton() {
        LocalPose bind = new LocalPose(2);
        for (int i = 0; i < 2; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setTranslation(0, 0f, 0f, 0f);
        bind.setTranslation(1, 0f, BODY_HEIGHT, 0f);
        return new Skeleton(new Joint[] {new Joint(ROOT, -1), new Joint(BODY, 0)}, bind);
    }

    /** A box body with a head on it (submesh 0) and the cape (submesh 1), all on the body joint. */
    public static Mesh capeMesh(String name) {
        SubMesh solid = merge(
                box(0, -0.25f, 0f, -0.15f, 0.25f, 1.45f, 0.15f, 1),
                box(0, -0.18f, 1.45f, -0.18f, 0.18f, 1.8f, 0.18f, 1));
        Matrix4f place = new Matrix4f().translation(0, SHOULDER_HEIGHT, CAPE_BACK);
        SubMesh sheet = GridSheet.build(CLOTH_SUBMESH, CAPE_COLUMNS, CAPE_ROWS, CAPE_WIDTH, CAPE_HEIGHT, place, 1);
        return new Mesh(
                name,
                new String[] {ROOT, BODY},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -BODY_HEIGHT, 0)},
                new SubMesh[] {solid, sheet});
    }

    /** The top row held at the shoulders, the rest free to swing a block and a half from where it hangs at rest. */
    public static ClothAsset capeCloth(String meshRef, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(meshRef, mesh, CLOTH_SUBMESH, -1);
        asset.config.maxDistance.set(0, 1.5f);
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int row = 0; row < CAPE_ROWS; row++) {
            for (int column = 0; column < CAPE_COLUMNS; column++) {
                maxDistance[GridSheet.vertex(CAPE_COLUMNS, row, column)] = row == 0 ? 0 : 1;
            }
        }
        return asset;
    }

    /** One body on the body joint: a capsule standing up its middle, a little deeper than the box is. */
    public static PhysicsAsset backCapsule() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = BODY;
        body.shapes.add(PhysicsShape.capsule(CAPSULE_RADIUS, CAPSULE_HALF_HEIGHT));
        asset.bodies.add(body);
        return asset;
    }

    /** The body bobbing up and down twice a second as it goes: something for the pinned row to follow. */
    public static Clip bob() {
        Track lift = new Track(
                BODY, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.25f, 0.5f}, new float[] {
                    0f, BODY_HEIGHT, 0f, 0f, BODY_HEIGHT + 0.05f, 0f, 0f, BODY_HEIGHT, 0f
                });
        return new Clip("bob", 0.5f, true, new Track[] {lift}, Clip.NO_NOTIFIES, null);
    }

    // ---- building ----

    /**
     * The tree an import would make: an object per joint holding the bind pose, a renderer bound to them wearing the
     * cloth, and a clip player posing them.
     *
     * @param drawnAt where the renderer's object stands under the root: where its cloth is blown. The mesh is drawn
     *     from its bones wherever it stands.
     */
    private static ESObject tree(
            String name,
            Skeleton skeleton,
            String skeletonRef,
            String meshRef,
            String[] material,
            String clothRef,
            String clipRef,
            Vector3f drawnAt) {
        ESObject root = new ESObject(name);
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        Vector3f at = new Vector3f();
        for (int i = 0; i < bones.length; i++) {
            ESObject bone = new ESObject(skeleton.joint(i).name());
            bone.transform().localPosition(bind.getTranslation(i, at));
            int parent = skeleton.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bone);
            bones[i] = bone;
        }
        ESObject drawn = new ESObject(name + "Mesh");
        drawn.transform().localPosition(drawnAt);
        root.addChild(drawn);
        SkinnedMeshRendererComponent renderer = drawn.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName(meshRef);
        renderer.setMaterials(material.clone());
        renderer.setRootBone(bones[0]);
        renderer.setBones(bones);
        renderer.setCloth(clothRef);

        AnimationComponent animation = new AnimationComponent();
        animation.setSkeletonRef(skeletonRef);
        if (clipRef != null) {
            animation.setClipName(clipRef);
        }
        animation.setRootBone(bones[0]);
        animation.setBones(bones);
        root.addComponent(animation);
        return root;
    }

    /** Lit, two-sided, one flat colour. */
    private static MaterialData plain(String name, float r, float g, float b) {
        return MaterialData.defaultMaterial(name)
                .withTwoSided(true)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                .withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, 1f));
    }

    /** A Blockbench-style box: six faces of four vertices of their own, wholly on one joint. */
    private static SubMesh box(int slot, float x0, float y0, float z0, float x1, float y1, float z1, int joint) {
        float[][] corners = {
            {x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0},
            {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}
        };
        int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 1, 5, 4}, {3, 7, 6, 2}, {0, 4, 7, 3}, {1, 2, 6, 5}};
        float[][] faceNormals = {{0, 0, -1}, {0, 0, 1}, {0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {1, 0, 0}};
        float[] positions = new float[72];
        float[] normals = new float[72];
        float[] uv = new float[48];
        byte[] joints = new byte[96];
        float[] weights = new float[96];
        int[] indices = new int[36];
        float[][] corner = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        for (int f = 0; f < 6; f++) {
            for (int k = 0; k < 4; k++) {
                int v = 4 * f + k;
                System.arraycopy(corners[faces[f][k]], 0, positions, 3 * v, 3);
                System.arraycopy(faceNormals[f], 0, normals, 3 * v, 3);
                uv[2 * v] = corner[k][0];
                uv[2 * v + 1] = corner[k][1];
                joints[4 * v] = (byte) joint;
                weights[4 * v] = 1;
            }
            int base = 4 * f;
            System.arraycopy(new int[] {base, base + 1, base + 2, base, base + 2, base + 3}, 0, indices, 6 * f, 6);
        }
        return new SubMesh(slot, positions, normals, uv, null, joints, weights, indices);
    }

    /** Two submeshes of one slot as one. */
    private static SubMesh merge(SubMesh a, SubMesh b) {
        int count = a.vertexCount();
        float[] positions = concat(a.positions(), b.positions());
        float[] normals = concat(a.normals(), b.normals());
        float[] uv = concat(a.uv0(), b.uv0());
        float[] weights = concat(a.weights(), b.weights());
        byte[] joints = new byte[a.joints().length + b.joints().length];
        System.arraycopy(a.joints(), 0, joints, 0, a.joints().length);
        System.arraycopy(b.joints(), 0, joints, a.joints().length, b.joints().length);
        int[] indices = new int[a.indices().length + b.indices().length];
        System.arraycopy(a.indices(), 0, indices, 0, a.indices().length);
        for (int i = 0; i < b.indices().length; i++) {
            indices[a.indices().length + i] = b.indices()[i] + count;
        }
        return new SubMesh(a.materialSlot(), positions, normals, uv, null, joints, weights, indices);
    }

    private static float[] concat(float[] a, float[] b) {
        float[] out = new float[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
