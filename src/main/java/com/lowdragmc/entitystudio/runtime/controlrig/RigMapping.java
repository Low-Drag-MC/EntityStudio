package com.lowdragmc.entitystudio.runtime.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * One object of the prefab tied to one element of the rig a {@link ControlRigComponent} runs: the object's place handed
 * to the element before the rig solves (an input), or the element's handed to the object after (an output).
 *
 * <p>Both ends are measured where they are, through the one object tree they are both in, so a mapping needs no
 * space of its own: an output puts the object where the element is, wherever the object hangs, and an input hands the
 * element where the object is, wherever the rig's object hangs. The offset is in the frame of the end it is added to
 * (the element's for an output, the object's for an input), so "the sword a little out from the hand" stays out from
 * the hand however the hand turns. The weight blends an output from where the object would be without the rig; an
 * input always takes the whole of it.
 *
 * <p>Mutable, as the Inspector edits it in place; saved by {@link #CODEC}.
 *
 * @implNote Unreal's {@code FControlRigComponentMappedElement}. Its {@code Space} is left out: Unreal needs it because
 *     its conversions assume where the components hang (its actor space is the component's relative transform, its
 *     component space no conversion at all), and here each end is placed exactly. Its {@code TransformName} (a bone
 *     of a skeletal mesh as the end) is an object here, since every bone is one, and its {@code TransformIndex} (an
 *     instance of an instanced mesh) has nothing to name. Its offset is applied in the world's frame after the
 *     transform ({@code Transform * Offset}); here it is in the end's own frame, as an offset from a hand is meant.
 */
public final class RigMapping {

    /** Which way the place goes. */
    public enum Direction {
        /** The object's place goes to the element before the rig solves. */
        INPUT,
        /** The element's place goes to the object after the rig solves. */
        OUTPUT
    }

    public static final Codec<RigMapping> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    ESObjectRef.CODEC
                            .optionalFieldOf("object", new ESObjectRef())
                            .forGetter(mapping -> mapping.object),
                    Codec.STRING
                            .optionalFieldOf("element", "")
                            .forGetter(mapping -> mapping.element.isValid() ? mapping.element.toString() : ""),
                    Codec.STRING
                            .optionalFieldOf("direction", "output")
                            .forGetter(mapping -> mapping.direction.name().toLowerCase(Locale.ROOT)),
                    ExtraCodecs.VECTOR3F
                            .optionalFieldOf("offset_position", new Vector3f())
                            .forGetter(mapping -> mapping.offsetPosition),
                    ExtraCodecs.QUATERNIONF
                            .optionalFieldOf("offset_rotation", new Quaternionf())
                            .forGetter(mapping -> mapping.offsetRotation),
                    ExtraCodecs.VECTOR3F
                            .optionalFieldOf("offset_scale", new Vector3f(1f, 1f, 1f))
                            .forGetter(mapping -> mapping.offsetScale),
                    Codec.FLOAT.optionalFieldOf("weight", 1f).forGetter(mapping -> mapping.weight))
            .apply(instance, RigMapping::read));

    public static final StreamCodec<ByteBuf, RigMapping> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    private ESObjectRef object = new ESObjectRef();
    private RigElementKey element = RigElementKey.NONE;

    @Configurable(
            name = "es.control_rig_component.mapping.direction",
            tips = "es.control_rig_component.mapping.direction.tips")
    private Direction direction = Direction.OUTPUT;

    @Configurable(
            name = "es.control_rig_component.mapping.offset_position",
            tips = "es.control_rig_component.mapping.offset_position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f offsetPosition = new Vector3f();

    @Configurable(
            name = "es.control_rig_component.mapping.offset_rotation",
            tips = "es.control_rig_component.mapping.offset_rotation.tips")
    @ConfigNumber(
            range = {-Float.MAX_VALUE, Float.MAX_VALUE},
            wheel = 1)
    private final Quaternionf offsetRotation = new Quaternionf();

    @Configurable(
            name = "es.control_rig_component.mapping.offset_scale",
            tips = "es.control_rig_component.mapping.offset_scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f offsetScale = new Vector3f(1f, 1f, 1f);

    @Configurable(
            name = "es.control_rig_component.mapping.weight",
            tips = "es.control_rig_component.mapping.weight.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    private float weight = 1f;

    public RigMapping() {}

    /** A mapping with no offset, at full weight. */
    public RigMapping(@Nullable ESObject object, RigElementKey element, Direction direction) {
        this.object = new ESObjectRef(object);
        this.element = element == null ? RigElementKey.NONE : element;
        this.direction = direction == null ? Direction.OUTPUT : direction;
    }

    private static RigMapping read(
            ESObjectRef object,
            String element,
            String direction,
            Vector3f offsetPosition,
            Quaternionf offsetRotation,
            Vector3f offsetScale,
            float weight) {
        RigMapping mapping = new RigMapping();
        mapping.object = object;
        RigElementKey key = element.isEmpty() ? null : RigElementKey.parse(element);
        mapping.element = key == null ? RigElementKey.NONE : key;
        mapping.direction = "input".equals(direction) ? Direction.INPUT : Direction.OUTPUT;
        mapping.offsetPosition.set(offsetPosition);
        mapping.offsetRotation.set(offsetRotation);
        mapping.offsetScale.set(offsetScale);
        mapping.weight = weight;
        return mapping;
    }

    public RigMapping copy() {
        RigMapping copy = new RigMapping();
        copy.object = object.copy();
        copy.element = element;
        copy.direction = direction;
        copy.offsetPosition.set(offsetPosition);
        copy.offsetRotation.set(offsetRotation);
        copy.offsetScale.set(offsetScale);
        copy.weight = weight;
        return copy;
    }

    public ESObjectRef object() {
        return object;
    }

    public RigMapping setObject(@Nullable ESObject target) {
        object = new ESObjectRef(target);
        return this;
    }

    public RigElementKey element() {
        return element;
    }

    public RigMapping setElement(@Nullable RigElementKey key) {
        element = key == null ? RigElementKey.NONE : key;
        return this;
    }

    public Direction direction() {
        return direction;
    }

    public RigMapping setDirection(@Nullable Direction value) {
        direction = value == null ? Direction.OUTPUT : value;
        return this;
    }

    public Vector3fc offsetPosition() {
        return offsetPosition;
    }

    public Quaternionfc offsetRotation() {
        return offsetRotation;
    }

    public Vector3fc offsetScale() {
        return offsetScale;
    }

    /** The offset, added in the frame of the end it is added to (see the class comment). */
    public RigMapping setOffset(Vector3fc position, Quaternionfc rotation, Vector3fc scale) {
        offsetPosition.set(position);
        offsetRotation.set(rotation).normalize();
        offsetScale.set(scale);
        return this;
    }

    /** How much of the element's place an output takes, 0 to 1. Ignored by an input. */
    public float weight() {
        return weight;
    }

    public RigMapping setWeight(float value) {
        weight = Math.max(0f, Math.min(1f, value));
        return this;
    }

    /**
     * What makes the rows of a component's list bind as they do: the object, the element and the direction. A
     * change in it binds the outputs again; the offset and the weight are read as the rig runs.
     */
    int bindingHash() {
        return (object.target() == null ? 0 : object.target().hashCode()) * 961
                + element.hashCode() * 31
                + direction.ordinal();
    }

    /**
     * One row of a component's list: the object, picked from the prefab; the element, picked from the rig; and the
     * rest.
     *
     * @param root      the tree the object is picked from
     * @param hierarchy the elements to pick from, or null while there is no rig to pick from
     */
    static Configurator configurator(
            Supplier<RigMapping> row, Supplier<ESObject> root, Supplier<@Nullable RigHierarchy> hierarchy) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.control_rig_component.mapping", false);
        RigMapping mapping = row.get();
        if (mapping == null) {
            return group;
        }
        group.addConfigurators(
                InspectorFields.objectRef(
                                "es.control_rig_component.mapping.object",
                                () -> mapping.object,
                                mapping::setObject,
                                root)
                        .setTips("es.control_rig_component.mapping.object.tips"),
                InspectorFields.rigElement(
                                "es.control_rig_component.mapping.element",
                                () -> mapping.element,
                                mapping::setElement,
                                hierarchy,
                                each -> each.key().type().hasTransform())
                        .setTips("es.control_rig_component.mapping.element.tips"));
        ConfiguratorParser.createConfigurators(group, mapping);
        return group;
    }
}
