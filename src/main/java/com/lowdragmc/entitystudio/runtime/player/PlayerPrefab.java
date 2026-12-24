package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.combat.HitReaction;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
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
 * <p>The tree is built the same on both sides (object ids come from names), and every reference in it is to a
 * built-in by name, so the same tree saved as a prefab file (the editor's New Prefab menu offers it as a template)
 * resolves wherever Entity Studio is installed. Its blueprint runs {@link VanillaPlayerAnimUpdate}.
 */
public final class PlayerPrefab {

    public static final String ID_STRING = "es:player";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "player");

    /** Vanilla draws the player at 15/16 ({@code PlayerRenderer.scale}). */
    private static final float VANILLA_SCALE = 0.9375f;

    /** Standing height, blocks, with vanilla's 15/16 baked in as the model has it. */
    public static final float HEIGHT = 32f / 16f * VANILLA_SCALE;

    public static final String RIGHT_ITEM = "RightHandItem";
    public static final String LEFT_ITEM = "LeftHandItem";
    public static final String HEAD_ITEM = "HeadItem";

    private PlayerPrefab() {}

    /**
     * The prefab and the Java update its blueprint runs, from {@link Prefabs#bootstrap}. Its model comes from
     * {@link PlayerModelAssets}, which common setup registers as an asset source; its blueprint from the editor's
     * built-ins ({@link PlayerModelAssets#BLUEPRINT}).
     */
    public static void register() {
        VanillaPlayerAnimUpdate.register();
        PlayerAnimLayers.register();
        Prefabs.register(ID, PlayerPrefab::build);
    }

    public static ESObject build() {
        PlayerModelAssets assets = PlayerModelAssets.INSTANCE;
        Skeleton skeleton = assets.skeleton();
        ESObject root = new ESObject("Player");
        root.setUnitHeight(HEIGHT);
        // how /es mount without a mode, Play as Player and a prefab started from this template wear it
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
            if (entry.name().equals(PlayerModelAssets.CLOAK)) {
                // the cape is cloth (doc 72 §9), simulated only while it is drawn: a player with no cape costs nothing
                renderer.setCloth(PlayerModelAssets.CLOAK_CLOTH);
            }
            root.addChild(object);
            meshes.put(entry.name(), object);
        }

        AnimationBlueprintComponent animation = new AnimationBlueprintComponent();
        animation.setSkeletonRef(PlayerModelAssets.SKELETON);
        animation.setRootBone(bones[0]);
        animation.setBones(bones);
        animation.setBlueprintRef(PlayerModelAssets.BLUEPRINT);
        // a weapon this body swings has a hand to hang on, on the server, only while the server poses it
        animation.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(animation);

        Map<String, ESObject> joints = new HashMap<>();
        for (int i = 0; i < bones.length; i++) {
            joints.put(skeleton.joint(i).name(), bones[i]);
        }
        holding(joints.get("grip_r"), RIGHT_ITEM, EntityItemSlot.RIGHT_HAND);
        holding(joints.get("grip_l"), LEFT_ITEM, EntityItemSlot.LEFT_HAND);
        wornOnHead(joints.get("head"));

        root.addComponent(skin(meshes));
        // the one ability system of whoever wears this (doc 76): what a weapon or a skill worn beside it grants
        // into, so two mods never each bring their own. Its default sets give the player the standard attributes, and
        // vanilla goes through them unchanged until something moves them (VanillaRule)
        root.addComponent(new AbilitySystemComponent());
        // which way the body faces and how it turns (doc 89): vanilla's rule as drawn here by default, for a weapon or
        // a skill to switch to facing the walk or the view
        root.addComponent(new PlayerFacingComponent());
        root.addComponent(hitReactions());
        // wide arms until a wearer's skin says otherwise: with no wearer (the editor's previews, a template being
        // edited) both pairs would be drawn, one inside the other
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
        // vanilla's 15/16, which the bones have baked in and an item model does not
        item.transform().localScale(new Vector3f(VANILLA_SCALE));
        InventoryRendererComponent renderer = new InventoryRendererComponent();
        renderer.setSlot(slot);
        renderer.setDisplayContext(display);
        item.addComponent(renderer);
        return item;
    }

    /** What this body plays when it is hit: a flinch by the side, and a montage for each state that takes its feet. */
    private static HitReactionComponent hitReactions() {
        HitReactionComponent hit = new HitReactionComponent();
        hit.setFlinch(HitReactionComponent.Side.FRONT, montage(PlayerMontages.FLINCH_FRONT));
        hit.setFlinch(HitReactionComponent.Side.BACK, montage(PlayerMontages.FLINCH_BACK));
        hit.setFlinch(HitReactionComponent.Side.LEFT, montage(PlayerMontages.FLINCH_LEFT));
        hit.setFlinch(HitReactionComponent.Side.RIGHT, montage(PlayerMontages.FLINCH_RIGHT));
        hit.setReactions(List.of(
                new HitReaction(EsGameplayTags.STATE_CC_AIRBORNE, montage(PlayerMontages.AIRBORNE), true),
                new HitReaction(EsGameplayTags.STATE_CC_KNOCKED_DOWN, montage(PlayerMontages.KNOCKED_DOWN), false),
                new HitReaction(EsGameplayTags.STATE_CC_STAGGERED, montage(PlayerMontages.STAGGERED), false)));
        return hit;
    }

    private static AssetRef montage(String name) {
        return AssetRef.of(PlayerModelAssets.montageRef(name));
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
