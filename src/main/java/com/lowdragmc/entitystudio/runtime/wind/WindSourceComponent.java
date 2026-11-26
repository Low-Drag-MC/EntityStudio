package com.lowdragmc.entitystudio.runtime.wind;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Wind where its object is (doc 72 §4.8): the air every cloth and every physics chain in the level is blown by. A
 * directional wind blows the same way everywhere, along its object's forward (+Z); a point wind blows out from its
 * object every way, weakening to nothing at its radius. Where several reach the same place the wind there is their
 * average, each counting as much as it is strong there — strength is a share, not a gain: one source blows at its own
 * speed however strong it is.
 *
 * <p>Read every frame from its fields and from where its object is, so a script, an animation of its object or a
 * sequence changes the wind by changing them. Switched off, it blows nothing.
 *
 * @implNote Unreal's {@code UWindDirectionalSourceComponent} ({@code WindDirectionalSourceComponent.h},
 *     {@code WindDirectionalSource.cpp}): its fields, defaults and setters, Unreal's metres per second being blocks per
 *     second here. Unreal's forward is its object's +X, ours +Z. Two deviations: the radius starts at 5 blocks rather than
 *     Unreal's 0 (a point wind fresh from the menu reached nothing there), and a strength below 0 is taken as 0 (it is a
 *     weight in an average, where a negative one means nothing). Registered with its level while switched on
 *     ({@link WindSources}), as Unreal's adds itself to its scene on activation.
 */
@ScriptClass(category = "es_wind")
public class WindSourceComponent extends ESComponent {

    public static final String TYPE = "wind_source";

    /** How a wind source blows. */
    public enum Type {
        /** The same way everywhere in the level, along its object's forward */
        DIRECTIONAL,
        /** Out from its object every way, as far as its radius */
        POINT
    }

    /** The radius a point wind starts with, blocks. */
    public static final float DEFAULT_RADIUS = 5f;

    /** The least radius a point wind may have, blocks. */
    public static final float MIN_RADIUS = 0.001f;

    /** Directional blows the same way everywhere along its object's forward; Point blows out from its object. */
    @Configurable(name = "es.wind_source.type", tips = "es.wind_source.type.tips")
    @ScriptProperty(
            name = "windType",
            getter = "windType",
            setter = "setWindType",
            keywords = {"point", "directional"})
    private Type type = Type.DIRECTIONAL;

    /**
     * How much this wind counts where it meets another: the wind at a place is the average of the winds reaching it,
     * each weighted by its strength (a point wind's falling to nothing at its radius). It does not make one wind blow
     * harder: that is its speed.
     */
    @Configurable(name = "es.wind_source.strength", tips = "es.wind_source.strength.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty(
            getter = "strength",
            setter = "setStrength",
            keywords = {"weight"})
    private float strength = 0.1f;

    /** How fast the air moves, blocks per second; a point wind's slows to nothing at its radius. */
    @Configurable(name = "es.wind_source.speed", tips = "es.wind_source.speed.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.1)
    @ScriptProperty(
            getter = "speed",
            setter = "setSpeed",
            keywords = {"velocity", "force"})
    private float speed = 0.1f;

    /** How far below its speed the wind may gust, for what reads gusts; cloth and physics chains blow steadily. */
    @Configurable(name = "es.wind_source.min_gust_amount", tips = "es.wind_source.gust_amount.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty(
            getter = "minimumGustAmount",
            setter = "setMinimumGustAmount",
            keywords = {"gust"})
    private float minGustAmount = 0.1f;

    /** How far above its speed the wind may gust, for what reads gusts; cloth and physics chains blow steadily. */
    @Configurable(name = "es.wind_source.max_gust_amount", tips = "es.wind_source.gust_amount.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty(
            getter = "maximumGustAmount",
            setter = "setMaximumGustAmount",
            keywords = {"gust"})
    private float maxGustAmount = 0.2f;

    /** How far a point wind reaches, blocks: it weakens and slows to nothing there. A directional wind has none. */
    @Configurable(name = "es.wind_source.radius", tips = "es.wind_source.radius.tips")
    @ConfigNumber(
            range = {MIN_RADIUS, 256},
            wheel = 0.5)
    @ScriptProperty(
            getter = "radius",
            setter = "setRadius",
            keywords = {"range", "distance"})
    private float radius = DEFAULT_RADIUS;

    /** The level's sources it is in while switched on there; null otherwise. */
    @Nullable
    private transient WindSources registeredIn;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what it is ----

    public Type windType() {
        return type;
    }

    /** Directional, or a point wind blowing out from here. */
    public void setWindType(Type type) {
        this.type = type == null ? Type.DIRECTIONAL : type;
    }

    public float strength() {
        return strength;
    }

    /** How much this wind counts where it meets another; at least 0. */
    public void setStrength(float strength) {
        this.strength = Float.isNaN(strength) ? 0 : Math.max(0, strength);
    }

    public float speed() {
        return speed;
    }

    /** Blocks per second. */
    public void setSpeed(float speed) {
        this.speed = speed;
    }

    public float minimumGustAmount() {
        return minGustAmount;
    }

    public void setMinimumGustAmount(float amount) {
        minGustAmount = amount;
    }

    public float maximumGustAmount() {
        return maxGustAmount;
    }

    public void setMaximumGustAmount(float amount) {
        maxGustAmount = amount;
    }

    public float radius() {
        return radius;
    }

    /** A point wind's reach, blocks; at least {@value #MIN_RADIUS}. */
    public void setRadius(float radius) {
        this.radius = Float.isNaN(radius) ? MIN_RADIUS : Math.max(MIN_RADIUS, radius);
    }

    // ---- in its level while switched on ----

    @Override
    public void onEnable() {
        Level level = level();
        if (level != null && registeredIn == null) {
            registeredIn = WindSources.of(level);
            registeredIn.add(this);
        }
    }

    @Override
    public void onDisable() {
        leave();
    }

    @Override
    public void onDestroy() {
        leave();
        super.onDestroy();
    }

    private void leave() {
        if (registeredIn != null) {
            registeredIn.remove(this);
            registeredIn = null;
        }
    }

    /** Whether it is in its level's sources now — for a test. */
    public boolean isRegistered() {
        return registeredIn != null;
    }

    /**
     * Adds what it blows at a point into a sample being gathered: where it stands this frame, measured from the point,
     * so the distance is as precise as the two are near. Render thread; allocates nothing.
     */
    void addTo(
            WindSample out,
            double x,
            double y,
            double z,
            float partialTicks,
            Matrix4f placed,
            Quaternionf turn,
            Vector3f along) {
        ESObject object = owner();
        PrefabInstance tree = tree();
        if (object == null || tree == null) {
            return;
        }
        if (tree.host() == null && !tree.isPlaced()) {
            // a tree in no level (a document) stands at the level's zero, which its matrix does not measure from
            placed.translation((float) -x, (float) -y, (float) -z);
        } else {
            tree.hostToWorld(placed, partialTicks, x, y, z, turn);
        }
        placed.mul(object.transform().localToWorld());
        if (type == Type.POINT) {
            // the matrix's translation is the source less the point
            out.addPoint(
                    -placed.m30(), -placed.m31(), -placed.m32(), strength, speed, minGustAmount, maxGustAmount, radius);
        } else {
            // its turn, not its matrix's axis: an object scaled to nothing still faces somewhere
            Rotations.of(placed, turn);
            float length = turn.lengthSquared();
            if (length > 1.0e-12f && Float.isFinite(length)) {
                turn.normalize();
            } else {
                turn.identity();
            }
            turn.transform(0, 0, 1, along);
            out.addDirectional(along.x, along.y, along.z, strength, speed, minGustAmount, maxGustAmount);
        }
    }

    // ---- the Inspector: the radius only for a point wind ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        Configurator typeRow = null, radiusRow = null;
        for (Configurator row : father.getConfigurators()) {
            var field = row.getSourceField();
            if (field == null) {
                continue;
            }
            if (field.getName().equals("type")) {
                typeRow = row;
            } else if (field.getName().equals("radius")) {
                radiusRow = row;
            }
        }
        if (typeRow != null && radiusRow != null) {
            Configurator shown = radiusRow;
            shown.setDisplay(type == Type.POINT);
            // the type row's tick, not the radius row's: a hidden element is not ticked, so it would never come back
            typeRow.addEventListener(UIEvents.TICK, e -> shown.setDisplay(type == Type.POINT));
        }
    }
}
