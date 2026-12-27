package com.lowdragmc.entitystudio.runtime.far;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * Has the body seen from further than Minecraft sends it (doc 99 §2.3): past its tracking range, past the render
 * distance, and where its chunk is not loaded, as it was when the chunk went. Without one a body is seen as far as
 * Minecraft shows it.
 *
 * <p>The server keeps which bodies carry one and tells the players near enough ({@link FarBodies}); each of them draws a
 * stand-in ({@code client/far/FarCopies}) until the body itself is sent. Anywhere on the body; of several the furthest
 * counts.
 *
 * @implNote Unreal's {@code AActor::NetCullDistanceSquared}, which is how far an actor is sent, on a component as the
 *     entity's own class is not ours to put a field on. Unreal has nothing for what is not loaded but its HLODs, built
 *     ahead from a level's static actors; here the last state stands for it, moving bodies included.
 */
@ScriptClass(category = "es_rendering")
public class FarVisibilityComponent extends ESComponent {

    public static final String TYPE = "far_visibility";

    public static final float DEFAULT_DISTANCE = 512f;
    public static final float MAX_DISTANCE = 4096f;

    /** How far away it is seen, in blocks. It fades into the sky over the last part of the way. */
    @Configurable(name = "es.far_visibility.distance", tips = "es.far_visibility.distance.tips")
    @ConfigNumber(
            range = {0, MAX_DISTANCE},
            wheel = 16)
    @ScriptProperty(
            getter = "distance",
            setter = "setDistance",
            keywords = {"range", "render", "view", "cull"})
    private float distance = DEFAULT_DISTANCE;

    @Override
    public String type() {
        return TYPE;
    }

    /** Set by a script on the server, the distance is what clients draw it by too. */
    @Override
    public boolean replicatesByDefault() {
        return true;
    }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(FarVisibilityComponent.class)
                .f32(
                        "distance",
                        ESStateField.OPT_IN,
                        FarVisibilityComponent::distance,
                        FarVisibilityComponent::setDistance);
    }

    public float distance() {
        return distance;
    }

    public void setDistance(float distance) {
        float now = Float.isNaN(distance) ? 0f : Mth.clamp(distance, 0f, MAX_DISTANCE);
        if (now != this.distance) {
            boolean forgotten = this.distance == 0f;
            this.distance = now;
            markStateDirty();
            if (forgotten) {
                arrived();
            }
        }
    }

    @Override
    public void onEnable() {
        arrived();
    }

    private void arrived() {
        Entity host = hostEntity();
        if (host != null) {
            FarBodies.arrived(host);
        }
    }

    /** How far away {@code entity} is seen as its components say, within what the server allows; 0 for as Minecraft does. */
    public static double distanceOf(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        return runtime == null ? 0 : Math.min(furthest(runtime), ESServerConfig.farVisibilityLimit());
    }

    /** How far {@code runtime}'s components say, whatever the server allows. */
    static float furthest(ESEntityRuntime runtime) {
        List<FarVisibilityComponent> components = runtime.findAllCached(FarVisibilityComponent.class);
        float furthest = 0f;
        for (int i = 0; i < components.size(); i++) {
            FarVisibilityComponent component = components.get(i);
            if (component.isActive()) {
                furthest = Math.max(furthest, component.distance);
            }
        }
        return furthest;
    }
}
