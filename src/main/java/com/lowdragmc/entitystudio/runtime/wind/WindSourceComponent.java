package com.lowdragmc.entitystudio.runtime.wind;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Wind where its object is (doc 72 §4.8): the air every cloth and every Anim Dynamics chain in the level is blown by. A
 * directional wind blows the same way everywhere, along its object's front (−Z); a point wind blows out from its
 * object every way, weakening to nothing at its radius. Where several reach the same place the wind there is their
 * average, each counting as much as it is strong there — strength is a share, not a gain: one source blows at its own
 * speed however strong it is.
 *
 * <p>Read every frame from its fields and from where its object is, so a script, an animation of its object or a
 * sequence changes the wind by changing them. Switched off, it blows nothing.
 *
 * @implNote Unreal's {@code UWindDirectionalSourceComponent} ({@code WindDirectionalSourceComponent.h},
 *     {@code WindDirectionalSource.cpp}): its fields, defaults and setters, Unreal's metres per second being blocks per
 *     second here. Unreal's forward is its object's +X, ours −Z (doc 84). Registered with its level while switched on
 *     ({@link WindSources}), as Unreal's adds itself to its scene on activation. Three deviations: the radius starts at
 *     5 blocks rather than Unreal's 0 (a point wind fresh from the menu reached nothing there); a strength below 0 is
 *     taken as 0 (it is a weight in an average, where a negative one means nothing); and where Unreal's setters take
 *     any number, ours take one that is no number, or infinite, as 0 (a radius as the least or the greatest there is),
 *     as one such value in the average of every source would make the whole level's wind no number — read from a save
 *     as well.
 */
@ScriptClass(category = "es_wind")
public class WindSourceComponent extends ESComponent implements WindSource {

    public static final String TYPE = "wind_source";

    /** The radius a point wind starts with, blocks. */
    public static final float DEFAULT_RADIUS = 5f;

    /** The least radius a point wind may have, blocks. */
    public static final float MIN_RADIUS = 0.001f;

    /**
     * Directional is the world's environment wind, one per world, placed in the scene: the same way everywhere along its
     * object's front (−Z). Point is for local effects: it blows out from its object.
     */
    @Configurable(name = "es.wind_source.type", tips = "es.wind_source.type.tips")
    @ScriptProperty(
            name = "windType",
            getter = "windType",
            setter = "setWindType",
            keywords = {"point", "directional"})
    private WindSourceType type = WindSourceType.DIRECTIONAL;

    /**
     * How much this wind counts where it meets another: the wind at a place is the average of the winds reaching it,
     * each weighted by its strength (a point wind's falling to nothing at its radius). It does not make one wind blow
     * harder: that is its speed. At 0 this wind blows nothing.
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

    /**
     * How far below its speed the wind may gust. Cloth and Anim Dynamics do not use it: they blow at the steady speed.
     * Java code reading the wind gets it.
     */
    @Configurable(name = "es.wind_source.min_gust_amount", tips = "es.wind_source.gust_amount.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty(
            getter = "minimumGustAmount",
            setter = "setMinimumGustAmount",
            keywords = {"gust"})
    private float minGustAmount = 0.1f;

    /**
     * How far above its speed the wind may gust. Cloth and Anim Dynamics do not use it: they blow at the steady speed.
     * Java code reading the wind gets it.
     */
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

    // scratch of addTo
    private final transient Matrix4f placed = new Matrix4f();
    private final transient Quaternionf turn = new Quaternionf();
    private final transient Vector3f along = new Vector3f();

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what it is ----

    public WindSourceType windType() {
        return type;
    }

    /** Directional, or a point wind blowing out from here. */
    public void setWindType(WindSourceType type) {
        this.type = type == null ? WindSourceType.DIRECTIONAL : type;
    }

    public float strength() {
        return strength;
    }

    /** How much this wind counts where it meets another; at least 0, and 0 for what is not a finite number. */
    public void setStrength(float strength) {
        this.strength = Float.isFinite(strength) ? Math.max(0, strength) : 0;
    }

    public float speed() {
        return speed;
    }

    /** Blocks per second; 0 for what is not a finite number. Below 0 it blows the other way. */
    public void setSpeed(float speed) {
        this.speed = finite(speed);
    }

    public float minimumGustAmount() {
        return minGustAmount;
    }

    /** 0 for what is not a finite number. */
    public void setMinimumGustAmount(float amount) {
        minGustAmount = finite(amount);
    }

    public float maximumGustAmount() {
        return maxGustAmount;
    }

    /** 0 for what is not a finite number. */
    public void setMaximumGustAmount(float amount) {
        maxGustAmount = finite(amount);
    }

    public float radius() {
        return radius;
    }

    /** A point wind's reach, blocks; at least {@value #MIN_RADIUS}, and finite. */
    public void setRadius(float radius) {
        this.radius = Float.isNaN(radius) ? MIN_RADIUS : Math.min(Float.MAX_VALUE, Math.max(MIN_RADIUS, radius));
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0;
    }

    /**
     * Read straight into the fields, past the setters: what they keep out of a running wind is kept out of a saved one
     * too.
     */
    @Override
    public void deserialize(CompoundTag tag) {
        super.deserialize(tag);
        setWindType(type);
        setStrength(strength);
        setSpeed(speed);
        setMinimumGustAmount(minGustAmount);
        setMaximumGustAmount(maxGustAmount);
        setRadius(radius);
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
     * Whether this is a directional wind on a body's prefab, which the Inspector warns of: it blows the whole world and
     * turns with the body. A body is a tree running on a living entity, or — a document, a tree on any carrier — one
     * whose prefab moves by itself (a movement component anywhere in it). A prop placed in the scene is neither, though
     * an entity carries it too.
     */
    public boolean isDirectionalOnABody() {
        if (type != WindSourceType.DIRECTIONAL) {
            return false;
        }
        PrefabInstance tree = tree();
        if (tree != null && tree.host() instanceof LivingEntity) {
            return true;
        }
        ESObject object = owner();
        return object != null && object.root().getComponentInChildren(MovementComponent.class) != null;
    }

    @Override
    public boolean blowsIn(@Nullable Level level) {
        return isActive() && (level == null || level() == level);
    }

    /**
     * Where it stands this frame is measured from the point, so the distance is as precise as the two are near.
     */
    @Override
    public void addTo(WindSample out, double x, double y, double z, float partialTicks) {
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
        if (type == WindSourceType.POINT) {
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
            turn.transform(0, 0, -1, along);
            out.addDirectional(along.x, along.y, along.z, strength, speed, minGustAmount, maxGustAmount);
        }
    }

    // ---- the Inspector: the radius only for a point wind; a note on a directional one on a body ----

    /** The note's colour: the editor's warnings' */
    private static final int WARNING = 0xFFE8C14A;
    /** Ticks between asking again whether the prefab is a body, as its components change */
    private static final int BODY_CHECK_TICKS = 10;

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
        if (typeRow == null) {
            return;
        }
        Configurator note = bodyNote();
        father.addConfiguratorAt(note, father.getConfigurators().indexOf(typeRow) + 1);
        note.setDisplay(isDirectionalOnABody());
        Configurator radius = radiusRow;
        if (radius != null) {
            radius.setDisplay(type == WindSourceType.POINT);
        }
        WindSourceType[] shownFor = {type};
        int[] ticks = {0};
        // the type row's tick, not the rows it shows: a hidden element is not ticked, so it would never come back
        typeRow.addEventListener(UIEvents.TICK, e -> {
            if (radius != null) {
                radius.setDisplay(type == WindSourceType.POINT);
            }
            // at once when the type changes; whether the prefab is a body only a few times a second
            if (type != shownFor[0] || ++ticks[0] >= BODY_CHECK_TICKS) {
                shownFor[0] = type;
                ticks[0] = 0;
                note.setDisplay(isDirectionalOnABody());
            }
        });
    }

    /** The warning line alone, the width of the Inspector, no name beside it. */
    private static Configurator bodyNote() {
        Configurator row = new Configurator();
        row.label.setDisplay(false);
        row.lineContainer.layout(layout -> layout.widthPercent(100));
        row.inlineContainer.layout(layout -> layout.widthPercent(100));
        Label text = new Label();
        text.textStyle(style -> style.textColor(WARNING)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        text.setText(Component.translatable("es.wind_source.on_a_body"));
        text.layout(layout -> layout.widthPercent(100));
        row.addInlineChild(text);
        return row;
    }
}
