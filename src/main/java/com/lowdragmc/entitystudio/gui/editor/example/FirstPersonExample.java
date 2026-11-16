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
import java.util.Map;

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
 * <p>Nothing else: one mover, one set of controls and one blueprint serve both perspectives. Third person has no camera
 * of its own here, so it is Minecraft's.
 *
 * <p>In first person the items are Minecraft's own ({@link VanillaHands#ITEMS_ONLY}), so eating, drawing a bow and
 * blocking move them as Minecraft does; the clips have none of those. The ones on the hand bones are the third-person
 * picture. Turning the camera's hands off and the two item renderers' first-person setting to Layer shows the hand
 * bones' items in first person instead.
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

    private FirstPersonExample() {}

    public static CharacterExample.Installed install(String name) {
        return CharacterExample.install(SOURCE, ClipSet.MC_MAN, name, true, FirstPersonExample::dress);
    }

    static void dress(ESObject root) {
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
