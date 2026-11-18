package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

/**
 * The camera a sequence brings with it ({@link SequenceBinding.Kind#CAMERA}): a tree of two objects, made in code by
 * each client that plays the sequence. The root is what the transform track moves and turns, facing the way an entity
 * faces; the lens below it carries an ordinary {@link CameraComponent}, and is what the property tracks key
 * ({@code camera.fieldOfView}, {@code camera.roll}).
 *
 * <p>The lens is not turned: a lens looks down its own −Z, a prefab's own −Z is the way its body faces (a tree in the
 * level is given the model's half turn, {@code PrefabInstance.hostToWorld}), so a lens left as it is looks where the
 * root faces.
 *
 * <p>A sequence that wants more of a rig spawns a prefab of its own on the client instead
 * ({@code Sequence.Builder.spawnOnClient}): anything with a camera on it can be cut to.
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
     * The light a sequence brings with it ({@link SequenceBinding.Kind#LIGHT}): one object with a {@code light}
     * component, off until a property track gives it an intensity. A spot shines the way its transform track faces
     * it, as the camera looks the way its own does.
     */
    public static ESObject light() {
        ESObject root = new ESObject("Light");
        LightComponent light = new LightComponent();
        light.intensity = 0f;
        root.addComponent(light);
        return root;
    }
}
