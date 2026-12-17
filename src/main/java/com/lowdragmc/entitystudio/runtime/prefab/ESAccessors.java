package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkEffector;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkSettings;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet;
import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.rigvm.RigAxisFilter;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.statetree.*;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantRow;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfigs;
import com.lowdragmc.entitystudio.runtime.ai.perception.SenseName;
import com.lowdragmc.entitystudio.runtime.body.TaggedShape;
import com.lowdragmc.entitystudio.runtime.combat.HUDBarRow;
import com.lowdragmc.entitystudio.runtime.combat.WorldBarRow;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.navigation.NavPointLink;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Teaches LDLib2's serializer about EntityStudio's value types.
 *
 * <p>A plain static method rather than an {@code @LDLibPlugin}, so the tests call the very same thing: LDLib2's own
 * {@code AccessorRegistries.init()} cannot run outside a launched game (it scans {@code ModList}, which is null), and a
 * hook that only fires from the mod bus would leave unit tests serializing components differently from the game.
 * Registered from the mod constructor, as KilaGraph does.
 *
 * <p>Priority 100 is LDLib2's band for a unique, standalone value type.
 *
 * <p>A type that is mutable in place needs a copy mark that makes a new instance, or a copy would share it with its
 * template.
 */
public final class ESAccessors {

    /** A place in the world over the wire: its three doubles. */
    private static final StreamCodec<ByteBuf, Vec3> VEC3_STREAM = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, v -> v.x, ByteBufCodecs.DOUBLE, v -> v.y, ByteBufCodecs.DOUBLE, v -> v.z, Vec3::new);

    /** An Enum Input's pair: its constant as {@code StateTreeAnyEnum} writes one, and its score. */
    private static final Codec<StateTreeEnumValueScorePairs.Pair> ENUM_SCORE_PAIR =
            RecordCodecBuilder.create(instance -> instance.group(
                            Codec.STRING.optionalFieldOf("value", "").forGetter(pair -> pair.enumValue.write()),
                            Codec.FLOAT.optionalFieldOf("score", 0.0f).forGetter(pair -> pair.score))
                    .apply(
                            instance,
                            (value, score) ->
                                    new StateTreeEnumValueScorePairs.Pair(StateTreeAnyEnum.parse(value), score)));
    /** An Enum Input's scores: the enum's class name and the pairs in order. */
    private static final Codec<StateTreeEnumValueScorePairs> ENUM_SCORE_PAIRS =
            RecordCodecBuilder.create(instance -> instance.group(
                            Codec.STRING.optionalFieldOf("enum", "").forGetter(StateTreeEnumValueScorePairs::enumName),
                            ENUM_SCORE_PAIR
                                    .listOf()
                                    .optionalFieldOf("data", List.of())
                                    .forGetter(pairs -> pairs.data))
                    .apply(instance, StateTreeEnumValueScorePairs::of));

    private static boolean registered;

    private ESAccessors() {}

    public static synchronized void registerAll() {
        if (registered) {
            return; // the mod constructor and a test's @BeforeAll both call this
        }
        registered = true;

        // mutable: set / clear rewrite it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ESObjectRef.class)
                        .codec(ESObjectRef.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                ESObjectRef::deserialize,
                                ref -> ref.target() == null ? "" : ref.target().toString()))
                        .copyMark(ESObjectRef::copy)
                        .build(),
                100);

        // a component of an object of the prefab: the object's uuid and the component's id, the compound ESReferences
        // re-points. Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ESComponentRef.class)
                        .codec(CompoundTag.CODEC.xmap(ESComponentRef::deserialize, ESComponentRef::serialize))
                        .streamCodec(
                                ByteBufCodecs.COMPOUND_TAG.map(ESComponentRef::deserialize, ESComponentRef::serialize))
                        .copyMark(ESComponentRef::copy)
                        .build(),
                100);

        // an immutable record, so no copy mark
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AssetRef.class)
                        .codec(AssetRef.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(AssetRef::of, AssetRef::ref))
                        .build(),
                100);

        // the bare string a String field wrote, so older files read unchanged
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(BoneName.class)
                        .codec(BoneName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(BoneName::of, BoneName::name))
                        .build(),
                100);

        // a collision channel's name, likewise a bare string; the type exists so every field naming a channel is drawn
        // as a choice among the registered ones rather than a free text box
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ChannelName.class)
                        .codec(ChannelName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(ChannelName::of, ChannelName::id))
                        .build(),
                100);

        // an attribute (Unreal's FGameplayAttribute): drawn as the attribute picker, a bare id on disk
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AttributeRef.class)
                        .codec(Codec.STRING.xmap(AttributeRef::of, AttributeRef::id))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(AttributeRef::of, AttributeRef::id))
                        .build(),
                100);

        // a collision profile's name: a dropdown of the registered profiles, a bare string on disk
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ProfileName.class)
                        .codec(ProfileName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(ProfileName::of, ProfileName::id))
                        .build(),
                100);

        // A collider's response row. Registered for the element, not the list: LDLib2's CollectionAccessor composes
        // a List<X> out of X's accessor, and without this a component holding List<ChannelRule> throws "No payload
        // found" on its first deep copy, i.e. when mounted. Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ChannelRule.class)
                        .codec(ChannelRule.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(ChannelRule::parse, ChannelRule::write))
                        .copyMark(ChannelRule::copy)
                        .build(),
                100);

        // a body shape's row (doc 62 §10), for the element as ChannelRule is: a component holds List<TaggedShape>.
        // Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(TaggedShape.class)
                        .codec(TaggedShape.CODEC)
                        .streamCodec(TaggedShape.STREAM_CODEC)
                        .copyMark(TaggedShape::copy)
                        .build(),
                100);

        // one material slot's overlays (doc 48 §5.5), for the element as ChannelRule is: a renderer holds
        // List<SlotOverlays>, and a bare JUnit run has no accessor for a nested persisted class. Immutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(MeshRendererBase.SlotOverlays.class)
                        .codec(MeshRendererBase.SlotOverlays.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8
                                .apply(ByteBufCodecs.list())
                                .map(MeshRendererBase.SlotOverlays::new, MeshRendererBase.SlotOverlays::materials))
                        .build(),
                100);

        // who of a scene plays a sequence player's role (doc 69 §31), for the element as ChannelRule is: the component
        // holds List<RoleObject>. Immutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(SequencePlayerComponent.RoleObject.class)
                        .codec(SequencePlayerComponent.RoleObject.CODEC)
                        .streamCodec(StreamCodec.composite(
                                ByteBufCodecs.STRING_UTF8,
                                SequencePlayerComponent.RoleObject::role,
                                ByteBufCodecs.STRING_UTF8,
                                SequencePlayerComponent.RoleObject::object,
                                SequencePlayerComponent.RoleObject::new))
                        .build(),
                100);

        // A movement mode's turn generator. Registered for the base type, so a TurnGenerator field persists whichever
        // kind was chosen: the id leads the string and TurnGenerators.parse resolves it, so one accessor covers kinds
        // nobody has written yet.
        //
        // The codec is here rather than beside the type because ArchitectureGuardTest forbids core/movement from
        // naming com/mojang; core declares plain String methods and the Codec is assembled from them here.
        //
        // Mutable: a generator holds the author's dials, and two movers sharing one would be tuned by one slider.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(TurnGenerator.class)
                        .codec(Codec.STRING.xmap(TurnGenerators::parse, TurnGenerators::write))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(TurnGenerators::parse, TurnGenerators::write))
                        .copyMark(generator -> generator == null ? null : generator.copy())
                        .build(),
                100);

        // a gameplay tag: its bare name (the StringTag a montage's tag list wrote before the type existed); interned,
        // so a copy is the same object
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(GameplayTag.class)
                        .codec(GameplayTag.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(GameplayTag::of, GameplayTag::name))
                        .build(),
                100);

        // a set of tags: a list of names on disk. Mutable: the Inspector edits it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(GameplayTagContainer.class)
                        .codec(GameplayTagContainer.CODEC)
                        .streamCodec(
                                ByteBufCodecs.STRING_UTF8.map(GameplayTagContainer::parse, GameplayTagContainer::write))
                        .copyMark(GameplayTagContainer::copy)
                        .build(),
                100);

        // what a body can do as navigation sees it: a list of capability ids on disk. Mutable: the Inspector ticks it
        // in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(NavCapabilitySet.class)
                        .codec(NavCapabilitySet.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(NavCapabilitySet::parse, NavCapabilitySet::write))
                        .copyMark(NavCapabilitySet::copy)
                        .build(),
                100);

        // a query filter's name: a dropdown of the registered filters, a bare string on disk
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(NavFilterName.class)
                        .codec(NavFilterName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(NavFilterName::of, NavFilterName::id))
                        .build(),
                100);

        // a nav link's simple link (doc 60): its own fields. Mutable: the Inspector edits it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(NavPointLink.class)
                        .codec(NavPointLink.CODEC)
                        .streamCodec(NavPointLink.STREAM_CODEC)
                        .copyMark(link -> link == null ? null : link.copy())
                        .build(),
                100);

        // a grant row of an Ability System's list: its own fields, saved as an ability set's row is. Mutable: the
        // Inspector edits it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AbilityGrantRow.class)
                        .codec(AbilityGrantRow.CODEC)
                        .streamCodec(AbilityGrantRow.STREAM_CODEC)
                        .copyMark(row -> row == null ? null : row.copy())
                        .build(),
                100);

        // a row of the bar components. Mutable: the Inspector edits it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(HUDBarRow.class)
                        .codec(HUDBarRow.CODEC)
                        .streamCodec(HUDBarRow.STREAM_CODEC)
                        .copyMark(row -> row == null ? null : row.copy())
                        .build(),
                100);
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(WorldBarRow.class)
                        .codec(WorldBarRow.CODEC)
                        .streamCodec(WorldBarRow.STREAM_CODEC)
                        .copyMark(row -> row == null ? null : row.copy())
                        .build(),
                100);

        // a row of a Control Rig component's mappings: an object tied to an element of its rig. Mutable: the Inspector
        // edits it in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(RigMapping.class)
                        .codec(RigMapping.CODEC)
                        .streamCodec(RigMapping.STREAM_CODEC)
                        .copyMark(row -> row == null ? null : row.copy())
                        .build(),
                100);

        // an area's name: a dropdown of the registered ground areas, a bare string on disk
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(NavAreaName.class)
                        .codec(NavAreaName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(NavAreaName::of, NavAreaName::id))
                        .build(),
                100);

        // a tag query is its text, immutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(GameplayTagQuery.class)
                        .codec(GameplayTagQuery.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(GameplayTagQuery::parse, GameplayTagQuery::write))
                        .build(),
                100);

        // an Anim Dynamics sphere limit: a string on disk. Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AnimPhysSphericalLimit.class)
                        .codec(AnimPhysSphericalLimit.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                AnimPhysSphericalLimit::parse, AnimPhysSphericalLimit::write))
                        .copyMark(AnimPhysSphericalLimit::copy)
                        .build(),
                100);

        // a sense's name (doc 50 §6): a dropdown of the declared senses, a bare string on disk
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(SenseName.class)
                        .codec(SenseName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(SenseName::of, SenseName::id))
                        .build(),
                100);

        // a place in the world, Unreal's FVector, as a state tree node's properties are (doc 52): doubles, for a world
        // millions of blocks wide. Immutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(Vec3.class)
                        .codec(Vec3.CODEC)
                        .streamCodec(VEC3_STREAM)
                        .build(),
                100);

        // a state tree's value of any enum (doc 52, Unreal's FStateTreeAnyEnum): the enum's name and the constant's on
        // disk. Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(StateTreeAnyEnum.class)
                        .codec(Codec.STRING.xmap(StateTreeAnyEnum::parse, StateTreeAnyEnum::write))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(StateTreeAnyEnum::parse, StateTreeAnyEnum::write))
                        .copyMark(StateTreeAnyEnum::copy)
                        .build(),
                100);

        // a state tree's range of numbers and its transform (doc 52 §4.18, Unreal's FFloatInterval and FTransform):
        // what a parameter of one is saved as. Mutable
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(StateTreeFloatInterval.class)
                        .codec(RecordCodecBuilder.create(instance -> instance.group(
                                        Codec.FLOAT.fieldOf("min").forGetter(interval -> interval.min),
                                        Codec.FLOAT.fieldOf("max").forGetter(interval -> interval.max))
                                .apply(instance, StateTreeFloatInterval::new)))
                        .streamCodec(StreamCodec.composite(
                                ByteBufCodecs.FLOAT,
                                interval -> interval.min,
                                ByteBufCodecs.FLOAT,
                                interval -> interval.max,
                                StateTreeFloatInterval::new))
                        .copyMark(interval -> new StateTreeFloatInterval(interval.min, interval.max))
                        .build(),
                100);
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(StateTreeTransform.class)
                        .codec(RecordCodecBuilder.create(instance -> instance.group(
                                        ExtraCodecs.QUATERNIONF
                                                .fieldOf("rotation")
                                                .forGetter(transform -> transform.rotation),
                                        Vec3.CODEC.fieldOf("translation").forGetter(transform -> transform.translation),
                                        Vec3.CODEC.fieldOf("scale").forGetter(transform -> transform.scale3D))
                                .apply(instance, ESAccessors::transform)))
                        .streamCodec(StreamCodec.composite(
                                ByteBufCodecs.QUATERNIONF,
                                transform -> transform.rotation,
                                VEC3_STREAM,
                                transform -> transform.translation,
                                VEC3_STREAM,
                                transform -> transform.scale3D,
                                ESAccessors::transform))
                        .copyMark(transform -> transform(transform.rotation, transform.translation, transform.scale3D))
                        .build(),
                100);

        // a Java class, for a state tree's Object Class Is (doc 52, Unreal's TSubclassOf): its full name on disk; a
        // class this build does not have reads as nothing. Immutable
        AccessorRegistries.registerAccessor(classAccessor(), 100);

        // a curve, held where it is used (doc 53, Unreal's FRichCurve): its packed keys (RichCurveCodec). Mutable: the
        // curve editor moves its keys in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(RichCurve.class)
                        .codec(CompoundTag.CODEC.xmap(RichCurveCodec::readCurve, RichCurveCodec::writeCurve))
                        .streamCodec(
                                ByteBufCodecs.COMPOUND_TAG.map(RichCurveCodec::readCurve, RichCurveCodec::writeCurve))
                        .copyMark(curve -> curve == null ? null : curve.copy())
                        .build(),
                100);

        // an Enum Input's scores (doc 52 §4.18.6, Unreal's FStateTreeEnumValueScorePairs): the enum's class name and
        // each pair's constant (StateTreeAnyEnum's form) and score; an enum or constant this build has not got is kept
        // as written. Mutable: rows are added and scored in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(StateTreeEnumValueScorePairs.class)
                        .codec(ENUM_SCORE_PAIRS)
                        .streamCodec(ByteBufCodecs.fromCodec(ENUM_SCORE_PAIRS))
                        .copyMark(pairs -> pairs == null ? null : StateTreeStructs.copy(pairs))
                        .build(),
                100);

        // a sense's config, registered for the base type as a turn generator's is, so an ai_perception's
        // List<AISenseConfig> keeps whichever kinds it holds: the sense's id and its own fields. Mutable: the
        // Inspector edits its dials in place
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AISenseConfig.class)
                        .codec(AISenseConfigs.CODEC)
                        .streamCodec(AISenseConfigs.STREAM_CODEC)
                        .copyMark(config -> config == null ? null : config.copy())
                        .build(),
                100);

        // What is typed on a rig graph's pins (doc 70), for the kinds of value that are classes of ours: each as
        // its rig type's own text, which is how the graph the game runs holds it too. Without these the graph
        // editor has no way to save such a pin.
        rigValue(RigType.TRANSFORM);
        rigValue(RigType.COLOR);
        rigValue(RigType.BOX);
        rigValue(RigType.RAY);
        rigValue(RigElementKey.TYPE);
        rigValue(RigAxisFilter.TYPE);
        rigValue(FullBodyIkEffector.TYPE);
        rigValue(FullBodyIkBoneSetting.TYPE);
        rigValue(FullBodyIkSettings.TYPE);
    }

    /** A rig value as its type's text; one that is changed in place is copied by making another. */
    private static <T> void rigValue(RigType<T> type) {
        Codec<T> codec = Codec.STRING.comapFlatMap(
                text -> {
                    try {
                        return DataResult.success(type.parse(text));
                    } catch (IllegalArgumentException e) {
                        return DataResult.error(e::getMessage);
                    }
                },
                type::format);
        var accessor = CustomDirectAccessor.builder(type.valueClass())
                .codec(codec)
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(type::parse, type::format));
        if (!type.isImmutable()) {
            accessor.copyMark(value -> {
                if (value == null) {
                    return null;
                }
                T copy = type.create();
                type.copy(copy, value);
                return copy;
            });
        }
        AccessorRegistries.registerAccessor(accessor.build(), 100);
    }

    private static StateTreeTransform transform(Quaternionf rotation, Vec3 translation, Vec3 scale) {
        StateTreeTransform transform = new StateTreeTransform(rotation, translation);
        transform.scale3D = scale;
        return transform;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CustomDirectAccessor<Class> classAccessor() {
        return CustomDirectAccessor.builder(Class.class)
                .codec(Codec.STRING.xmap(ESAccessors::classNamed, Class::getName))
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(ESAccessors::classNamed, Class::getName))
                .build();
    }

    /** The class a file names, or null, as Unreal's missing class reference loads as null rather than failing. */
    @SuppressWarnings("rawtypes")
    @Nullable
    private static Class classNamed(String name) {
        try {
            return Class.forName(name, false, ESAccessors.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
