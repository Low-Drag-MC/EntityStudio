package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The built-in player, {@value #ID_STRING}: Entity Studio's own player model on a vanilla player, which goes on
 * moving and behaving as vanilla does.
 *
 * <pre>/es mount @s body es:player</pre>
 *
 * <p>Worn as {@code skin} unless told otherwise ({@link ESObject#wornAs}): it hides the vanilla model and takes nothing
 * over; {@code replace} would also make the prefab the player's controller, which this one has nothing to be.
 *
 * <p>The tree, built the same on both sides (object ids come from names): one object per joint of the
 * {@link PlayerModelAssets} skeleton, holding its bind pose; one object per mesh with a skinned renderer; the
 * Animation Blueprint ({@value PlayerModelAssets#BLUEPRINT}, run by {@link VanillaPlayerAnimUpdate}) on the root; the
 * held items under the two grip joints and the head slot's under the head; the wearer's skin settings
 * ({@link PlayerSkinComponent}).
 *
 * <p>Every reference in it is to a built-in, by name, so the same tree saved as a prefab file (the editor's New Prefab
 * menu offers it as a template) resolves wherever Entity Studio is installed.
 */
public final class PlayerPrefab {

    public static final String ID_STRING = "es:player";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "player");

    /** Vanilla draws the player at 15/16 ({@code PlayerRenderer.scale}). */
    private static final float VANILLA_SCALE = 0.9375f;

    /** Vanilla draws the player at 15/16, which the model has baked in: this tall standing. */
    public static final float HEIGHT = 32f / 16f * VANILLA_SCALE;

    public static final String RIGHT_ITEM = "RightHandItem";
    public static final String LEFT_ITEM = "LeftHandItem";
    public static final String HEAD_ITEM = "HeadItem";

    private PlayerPrefab() {}

    /**
     * The prefab and the Java update its blueprint runs, from {@link BuiltInPrefabs#bootstrap}. Its model comes from
     * {@link PlayerModelAssets}, which common setup registers as an asset source; its blueprint from the editor's
     * built-ins ({@link PlayerModelAssets#BLUEPRINT}).
     */
    public static void register() {
        VanillaPlayerAnimUpdate.register();
        BuiltInPrefabs.register(ID, PlayerPrefab::build);
    }

    public static ESObject build() {
        PlayerModelAssets assets = PlayerModelAssets.INSTANCE;
        Skeleton skeleton = assets.skeleton();
        ESObject root = new ESObject("Player");
        root.setUnitHeight(HEIGHT);
        // our model instead of the wearer's, which goes on behaving as vanilla: /es mount without flags and Play as
        // Player wear it so, and so does a prefab started from it
        root.setWornAs(ESMountFlags.SKIN);
        ESObject[] bones = bones(root, skeleton);

        Map<String, ESObject> meshes = new HashMap<>();
        for (PlayerModelAssets.MeshEntry entry : assets.meshEntries()) {
            ESObject object = new ESObject(entry.name());
            SkinnedMeshRendererComponent renderer = object.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(PlayerModelAssets.meshRef(entry.name()));
            renderer.setMaterials(entry.materialSlots().stream()
                    .map(PlayerMaterials::materialFor)
                    .toArray(String[]::new));
            renderer.setRootBone(bones[0]);
            // every mesh is skinned to the whole skeleton, in its order (the model file has one skin)
            renderer.setBones(bones);
            root.addChild(object);
            meshes.put(entry.name(), object);
        }

        AnimationBlueprintComponent animation = new AnimationBlueprintComponent();
        animation.setSkeletonRef(PlayerModelAssets.SKELETON);
        animation.setRootBone(bones[0]);
        animation.setBones(bones);
        animation.setBlueprintRef(PlayerModelAssets.BLUEPRINT);
        root.addComponent(animation);

        Map<String, ESObject> joints = new HashMap<>();
        for (int i = 0; i < bones.length; i++) {
            joints.put(skeleton.joint(i).name(), bones[i]);
        }
        holding(joints.get("grip_r"), RIGHT_ITEM, EntityItemSlot.RIGHT_HAND);
        holding(joints.get("grip_l"), LEFT_ITEM, EntityItemSlot.LEFT_HAND);
        wornOnHead(joints.get("head"));

        root.addComponent(skin(meshes));
        // the wide arms until the wearer's skin says otherwise: a tree with no wearer (the editor's previews, a
        // template being edited) would otherwise draw both pairs, one inside the other
        for (String name : List.of("arms_slim", "layer_sleeve_r_slim", "layer_sleeve_l_slim")) {
            meshes.get(name).setVisible(false);
        }
        return root;
    }

    private static ESObject[] bones(ESObject root, Skeleton skeleton) {
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        Vector3f v = new Vector3f();
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < bones.length; i++) {
            ESObject bone = new ESObject(skeleton.joint(i).name());
            bone.transform().localPosition(bind.getTranslation(i, v));
            bone.transform().localRotation(bind.getRotation(i, q));
            bone.transform().localScale(bind.getScale(i, v));
            int parent = skeleton.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bone);
            bones[i] = bone;
        }
        return bones;
    }

    /**
     * An item drawn where vanilla holds it: the grip joints' rest frame is vanilla's held-item frame, so the item needs
     * no turn of its own. In first person nothing is drawn here; Minecraft draws its own hands and what they hold.
     */
    private static void holding(ESObject grip, String name, EntityItemSlot slot) {
        grip.addChild(item(name, slot, ItemDisplay.HELD));
    }

    /**
     * An item drawn on the head's pivot as vanilla draws the head slot: a mob head, a carved pumpkin; a helmet is the
     * armour meshes'. The head joint is where vanilla's head turns, facing out of the face, so no turn either.
     */
    private static void wornOnHead(ESObject head) {
        head.addChild(item(HEAD_ITEM, EntityItemSlot.HEAD, ItemDisplay.WORN_ON_HEAD));
    }

    private static ESObject item(String name, EntityItemSlot slot, ItemDisplay display) {
        ESObject item = new ESObject(name);
        // vanilla draws the whole player, and so what it holds and wears, at 15/16; the bones have it baked in, an
        // item model does not
        item.transform().localScale(new Vector3f(VANILLA_SCALE));
        InventoryRendererComponent renderer = new InventoryRendererComponent();
        renderer.setSlot(slot);
        renderer.setDisplayContext(display);
        item.addComponent(renderer);
        return item;
    }

    private static PlayerSkinComponent skin(Map<String, ESObject> meshes) {
        PlayerSkinComponent skin = new PlayerSkinComponent();
        for (String name : List.of(
                "body",
                "arms_wide",
                "arms_slim",
                "layer_hat",
                "layer_jacket",
                "layer_sleeve_r_wide",
                "layer_sleeve_l_wide",
                "layer_sleeve_r_slim",
                "layer_sleeve_l_slim",
                "layer_pants_r",
                "layer_pants_l")) {
            skin.skin().add(ref(meshes, name));
        }
        for (String name : List.of("arms_wide", "layer_sleeve_r_wide", "layer_sleeve_l_wide")) {
            skin.wideArms().add(ref(meshes, name));
        }
        for (String name : List.of("arms_slim", "layer_sleeve_r_slim", "layer_sleeve_l_slim")) {
            skin.slimArms().add(ref(meshes, name));
        }
        skin.part(PlayerModelPart.HAT).add(ref(meshes, "layer_hat"));
        skin.part(PlayerModelPart.JACKET).add(ref(meshes, "layer_jacket"));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(ref(meshes, "layer_sleeve_l_wide"));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(ref(meshes, "layer_sleeve_l_slim"));
        skin.part(PlayerModelPart.RIGHT_SLEEVE).add(ref(meshes, "layer_sleeve_r_wide"));
        skin.part(PlayerModelPart.RIGHT_SLEEVE).add(ref(meshes, "layer_sleeve_r_slim"));
        skin.part(PlayerModelPart.LEFT_PANTS_LEG).add(ref(meshes, "layer_pants_l"));
        skin.part(PlayerModelPart.RIGHT_PANTS_LEG).add(ref(meshes, "layer_pants_r"));
        return skin;
    }

    private static ESObjectRef ref(Map<String, ESObject> meshes, String name) {
        ESObject object = meshes.get(name);
        if (object == null) {
            throw new IllegalStateException("the built-in player model has no mesh called " + name);
        }
        return new ESObjectRef(object);
    }
}
