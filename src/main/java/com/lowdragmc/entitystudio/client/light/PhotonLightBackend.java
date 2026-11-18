package com.lowdragmc.entitystudio.client.light;

import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.light.Lights;
import com.lowdragmc.photon.client.light.DynamicLight;
import com.lowdragmc.photon.client.light.PhotonLights;

/**
 * A {@link LightComponent} drawn as one of Photon's dynamic lights: added once, and its fields written every frame the
 * component runs.
 *
 * <p>Photon keeps a light until it is removed, so every light added here is removed by its component going off
 * ({@code LightComponent.onDisable}), which a tree being destroyed is too.
 */
public final class PhotonLightBackend implements Lights.Backend {

    public static final PhotonLightBackend INSTANCE = new PhotonLightBackend();

    private PhotonLightBackend() {}

    @Override
    public Lights.Light add() {
        DynamicLight light = new DynamicLight();
        light.enabled = false;
        PhotonLights.add(light);
        return new Drawn(light);
    }

    private record Drawn(DynamicLight light) implements Lights.Light {

        @Override
        public void set(LightComponent component, double x, double y, double z, float dirX, float dirY, float dirZ) {
            light.type = component.type == LightComponent.Type.SPOT ? DynamicLight.Type.SPOT : DynamicLight.Type.POINT;
            light.position.set(x, y, z);
            int color = component.color;
            // the picker's colour is what a screen shows; Photon's is linear light
            light.color.set(linear(color >> 16 & 0xFF), linear(color >> 8 & 0xFF), linear(color & 0xFF));
            light.intensity = Math.max(0f, component.intensity);
            light.range = Math.max(0f, component.range);
            if (dirX * dirX + dirY * dirY + dirZ * dirZ > 1e-8f) {
                light.direction.set(dirX, dirY, dirZ);
            }
            light.outerAngle = Math.max(0.1f, component.outerAngle);
            light.innerAngle = Math.min(component.innerAngle, light.outerAngle);
            light.sourceRadius = Math.max(0f, component.sourceRadius);
            light.castShadows = component.castShadows;
            light.volumetric = Math.max(0f, Math.min(1f, component.volumetric));
            light.enabled = light.intensity > 0f && light.range > 0f;
        }

        @Override
        public void remove() {
            PhotonLights.remove(light);
        }

        private static float linear(int channel) {
            return (float) Math.pow(channel / 255.0, 2.2);
        }
    }
}
