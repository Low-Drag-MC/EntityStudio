package com.lowdragmc.entitystudio.runtime.light;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A light where its object is: a point light shining every way, or a spot light shining down its object's −Z (the way
 * a camera on the same object would look). It lights the level and everything in it as it is drawn, on each client,
 * and changes nothing a server knows of: no mob spawns or fails to by it, no crop grows.
 *
 * <p>Moved, turned and dimmed every frame from what its fields are then, so a script, an animation of its object or
 * a sequence's property track changes it by changing them.
 *
 * @implNote Unreal's {@code UPointLightComponent} and {@code USpotLightComponent} as one component with a type, as
 *     Unity's {@code Light}. Drawn by Photon's dynamic lights ({@code PhotonLights}), reached through {@link Lights} so
 *     that a server can load this class.
 */
@ScriptClass(category = "es_light")
public class LightComponent extends ESComponent {

    public static final String TYPE = "light";

    public enum Type {
        POINT,
        SPOT
    }

    /** A point light shines every way; a spot light in a cone down its object's −Z. */
    @Configurable(name = "es.light.type", tips = "es.light.type.tip")
    @ScriptProperty(keywords = {"point", "spot"})
    public Type type = Type.POINT;

    /** The light's colour. */
    @Configurable(name = "es.light.color", tips = "es.light.color.tip")
    @ConfigColor
    @ScriptProperty(keywords = {"colour", "tint"})
    public int color = 0xFFFFFFFF;

    /** How bright it is; 0 is off. A torch is about 4, a floodlight 20 and more. */
    @Configurable(name = "es.light.intensity", tips = "es.light.intensity.tip")
    @ConfigNumber(
            range = {0f, 200f},
            wheel = 0.5f)
    @ScriptProperty(keywords = {"brightness", "strength"})
    public float intensity = 8f;

    /** How far it reaches, in blocks: it fades to nothing there. */
    @Configurable(name = "es.light.range", tips = "es.light.range.tip")
    @ConfigNumber(
            range = {0f, 128f},
            wheel = 0.5f)
    @ScriptProperty(keywords = {"radius", "attenuation", "distance"})
    public float range = 10f;

    /** A spot light's cone, in degrees from its middle: full brightness within this. */
    @Configurable(name = "es.light.inner_angle", tips = "es.light.angle.tip")
    @ConfigNumber(
            range = {0f, 89f},
            wheel = 1f)
    @ScriptProperty(keywords = {"cone", "spot"})
    public float innerAngle = 20f;

    /** A spot light's cone, in degrees from its middle: nothing past this. */
    @Configurable(name = "es.light.outer_angle", tips = "es.light.angle.tip")
    @ConfigNumber(
            range = {0f, 89f},
            wheel = 1f)
    @ScriptProperty(keywords = {"cone", "spot"})
    public float outerAngle = 30f;

    /** How large what gives the light is, in blocks: 0 casts hard shadows, larger softer ones. */
    @Configurable(name = "es.light.source_radius", tips = "es.light.source_radius.tip")
    @ConfigNumber(
            range = {0f, 4f},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"soft shadows", "size"})
    public float sourceRadius = 0.15f;

    /** Whether what stands in its way casts a shadow. Only the brightest few lights in view do, however many ask. */
    @Configurable(name = "es.light.cast_shadows", tips = "es.light.cast_shadows.tip")
    @ScriptProperty(keywords = "shadow")
    public boolean castShadows = true;

    /** How much it shows in the air it crosses, as a halo or a beam: 0 not at all, 1 a light haze. */
    @Configurable(name = "es.light.volumetric", tips = "es.light.volumetric.tip")
    @ConfigNumber(
            range = {0f, 1f},
            wheel = 0.05f)
    @ScriptProperty(keywords = {"haze", "beam", "god rays", "fog"})
    public float volumetric = 0f;

    /** What draws it on this client, while it runs here; null on a server and while it is off. */
    @Nullable
    private Lights.Light drawn;

    @Override
    public String type() {
        return TYPE;
    }

    /** Whether this client is drawing it: it runs here, and a frame has come round since it began to. */
    public boolean isDrawn() {
        return drawn != null;
    }

    @Override
    public void onDisable() {
        if (drawn != null) {
            drawn.remove();
            drawn = null;
        }
    }

    /** The frame's clock, which only a client has: where the light is put for what is about to be drawn. */
    @Override
    public void updateFrame(float deltaSeconds) {
        ESObject object = owner();
        Lights.Backend backend = Lights.current();
        if (object == null || backend == null || !isActive()) {
            return;
        }
        if (drawn == null) {
            drawn = backend.add();
        }
        float partialTicks = FrameTime.partialTicks();
        Vec3 at = object.levelPosition(partialTicks);
        Vector3f down = object.levelMatrix(new Matrix4f(), partialTicks).transformDirection(new Vector3f(0f, 0f, -1f));
        drawn.set(this, at.x, at.y, at.z, down.x, down.y, down.z);
    }
}
