package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.VanillaHands;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemDisplay;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The character of {@link CharacterExample}, made to be looked out of as well as at (doc 67).
 *
 * <pre>
 * root
 * ├ mesh                    Skinned Mesh Renderer; First Person: Layer, Hidden In First Person: Head
 * ├ Head
 * │ └ FirstPersonCamera     For: First Person, Anchor: Object, Minecraft's Hands: Items Only
 * ├ Tool_R
 * │ └ RightHandItem         Inventory Renderer, Right Hand, Held; First Person: Hide (as it comes)
 * └ Tool_L
 *   └ LeftHandItem          Inventory Renderer, Left Hand, Held; First Person: Hide (as it comes)
 * </pre>
 *
 * <p>One mover, one set of controls and one blueprint serve both perspectives. Third person has no camera of its own
 * here, so it is Minecraft's. The blueprint poses the arms from the item in use ({@link ItemUsePoses}), and the controls
 * walk at a fifth of the speed while one is, as Minecraft's do.
 *
 * <p>In first person the items are Minecraft's own ({@link VanillaHands#ITEMS_ONLY}), so eating, drawing a bow and
 * blocking move them as Minecraft does. The ones on the hand bones are the third-person picture. The second prefab
 * ({@link #HANDS_SUFFIX}) is the other way round: the camera's hands off and the two item renderers in the
 * first-person layer, so what is held is seen in the posed hands from inside.
 */
public final class FirstPersonExample {

    public static final String SOURCE = "mc_man";
    public static final String HEAD = "Head";
    public static final String RIGHT_HAND = "Tool_R";
    public static final String LEFT_HAND = "Tool_L";
    public static final String CAMERA = "FirstPersonCamera";
    public static final String RIGHT_ITEM = "RightHandItem";
    public static final String LEFT_ITEM = "LeftHandItem";

    /**
     * How far above the head bone, at the neck, the camera is: Minecraft's eye height, measured on the built character
     * ({@code es_first_person_example}), so the view starts where the player's own would.
     */
    public static final float EYES_ABOVE_NECK = 0.25f;

    /**
     * How far in front of the head bone the camera is: at the face rather than Minecraft's centre of the head, or looking
     * down shows nothing but the top of the chest from inside the collar. The bone's −Z is the way the body faces.
     */
    public static final float EYES_FORWARD = 0.2f;

    /** The second prefab's name, after the first's: the hand bones' items in first person, Minecraft's hands off. */
    public static final String HANDS_SUFFIX = "Hands";

    private FirstPersonExample() {}

    /** The two prefabs and the character under them. */
    public record Built(CharacterExample.Installed character, ResourceLocation handsRef) {
        public ResourceLocation prefabRef() {
            return character.prefabRef();
        }
    }

    /**
     * Writes the character twice: as {@code name}, Minecraft drawing what is held in first person, and as
     * {@code name + "Hands"}, the hand bones' items drawn there instead. One blueprint and one set of controls under
     * both, posing the arms from the item in use ({@link ItemUsePoses}) and walking slowly while one is, as Minecraft
     * does.
     */
    public static Built install(String name) {
        ResourceLocation[] hands = new ResourceLocation[1];
        CharacterExample.Installed character = CharacterExample.install(
                SOURCE,
                ClipSet.MC_MAN,
                name,
                true,
                root -> {
                    dress(root);
                    hands[0] = CharacterExample.writePrefab(name + HANDS_SUFFIX, withOwnHands(root.copy()));
                },
                new ItemUsePoses(),
                true);
        return new Built(character, hands[0]);
    }

    /** The hand bones' items drawn in first person, in the layer the body is, and none of Minecraft's hands. */
    private static ESObject withOwnHands(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        joint(byName, CAMERA).getComponent(CameraComponent.class).vanillaHands = VanillaHands.NONE;
        for (String item : List.of(RIGHT_ITEM, LEFT_ITEM)) {
            joint(byName, item).getComponent(InventoryRendererComponent.class).perspectiveSettings().firstPerson =
                    FirstPersonRender.LAYER;
        }
        return root;
    }

    private static void dress(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject head = joint(byName, HEAD);

        SkinnedMeshRendererComponent mesh = root.getComponentInChildren(SkinnedMeshRendererComponent.class);
        if (mesh == null) {
            throw new IllegalStateException("the " + SOURCE + " prefab has no skinned mesh");
        }
        mesh.perspectiveSettings().firstPerson = FirstPersonRender.LAYER;
        // looked out of from inside the head, so the head goes
        mesh.hiddenInFirstPerson().add(new ESObjectRef(head));

        ESObject eyes = new ESObject(CAMERA);
        eyes.transform().localPosition(0f, EYES_ABOVE_NECK, -EYES_FORWARD);
        CameraComponent camera = new CameraComponent();
        camera.perspective = PerspectiveFilter.FIRST_PERSON;
        camera.anchor = CameraAnchor.OBJECT;
        camera.vanillaHands = VanillaHands.ITEMS_ONLY;
        eyes.addComponent(camera);
        head.addChild(eyes);

        holding(joint(byName, RIGHT_HAND), RIGHT_ITEM, EntityItemSlot.RIGHT_HAND);
        holding(joint(byName, LEFT_HAND), LEFT_ITEM, EntityItemSlot.LEFT_HAND);
    }

    private static void holding(ESObject hand, String name, EntityItemSlot slot) {
        ESObject item = new ESObject(name);
        InventoryRendererComponent renderer = new InventoryRendererComponent();
        renderer.setSlot(slot);
        renderer.setDisplayContext(ItemDisplay.HELD);
        // its first-person setting is left hidden: Minecraft draws what is held there itself (the camera's Items Only)
        item.addComponent(renderer);
        hand.addChild(item);
    }

    private static ESObject joint(Map<String, ESObject> byName, String name) {
        ESObject joint = byName.get(name);
        if (joint == null) {
            throw new IllegalStateException(
                    "no joint called '" + name + "' in the " + SOURCE + " rig; it has " + byName.keySet());
        }
        return joint;
    }
}
