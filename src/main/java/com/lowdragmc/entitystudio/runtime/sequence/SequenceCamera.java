package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

/**
 * The camera a sequence brings with it ({@link SequenceBinding.Kind#CAMERA}): a two-object tree made in code by each
 * playing client. The transform track moves the root, which faces the way an entity faces; the lens below it carries an
 * ordinary {@link CameraComponent} keyed by the property tracks ({@code camera.fieldOfView}, {@code camera.roll}).
 *
 * <p>The lens is not turned: a lens looks down its own −Z, and a prefab's −Z is the way its body faces (a tree in the
 * level gets the model's half turn, {@code PrefabInstance.hostToWorld}), so it already looks where the root faces.
 *
 * <p>A sequence that wants more of a rig spawns its own prefab on the client ({@code Sequence.Builder.spawnOnClient}):
 * anything with a camera on it can be cut to.
 */
public final class SequenceCamera {

    private SequenceCamera() {}

    public static ESObject tree() {
        ESObject root = new ESObject("Camera");
        ESObject lens = new ESObject("Lens");
        CameraComponent camera = new CameraComponent();
        camera.anchor = CameraAnchor.OBJECT;
        camera.followViewRotation = false;
        lens.addComponent(camera);
        root.addChild(lens);
        return root;
    }

    /**
     * The light a sequence brings with it ({@link SequenceBinding.Kind#LIGHT}): off until a property track gives it an
     * intensity. A spot shines the way its transform track faces it.
     */
    public static ESObject light() {
        ESObject root = new ESObject("Light");
        LightComponent light = new LightComponent();
        light.intensity = 0f;
        root.addComponent(light);
        return root;
    }
}
