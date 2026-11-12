package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;

/**
 * Teaches LDLib2's serializer about EntityStudio's reference types.
 *
 * <p>A plain static method rather than an {@code @LDLibPlugin}, because the tests have to be able
 * to call the very same thing: LDLib2's own {@code AccessorRegistries.init()} cannot run outside a
 * launched game (it scans {@code ModList}, which is null), so a registration hook that only fires
 * from the mod bus would leave every unit test serializing components the game never would. Same
 * shape KilaGraph uses — registered from the mod constructor.
 *
 * <p>Priority 100 is LDLib2's band for "unique/standalone value type", which is exactly what these
 * are: a uuid and a path, both terminal, neither one a container.
 */
public final class ESAccessors {

    /** A place in the world over the wire: its three doubles. */
    private static final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, net.minecraft.world.phys.Vec3>
            VEC3_STREAM = net.minecraft.network.codec.StreamCodec.composite(
                    ByteBufCodecs.DOUBLE,
                    v -> v.x,
                    ByteBufCodecs.DOUBLE,
                    v -> v.y,
                    ByteBufCodecs.DOUBLE,
                    v -> v.z,
                    net.minecraft.world.phys.Vec3::new);

    /** An Enum Input's pair: its constant as {@code StateTreeAnyEnum} writes one, and its score. */
    private static final com.mojang.serialization.Codec<
                    com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs.Pair>
            ENUM_SCORE_PAIR = com.mojang.serialization.codecs.RecordCodecBuilder.create(instance -> instance.group(
                    com.mojang.serialization.Codec.STRING
                            .optionalFieldOf("value", "")
                            .forGetter(pair -> pair.enumValue.write()),
                    com.mojang.serialization.Codec.FLOAT
                            .optionalFieldOf("score", 0.0f)
                            .forGetter(pair -> pair.score))
            .apply(
                    instance,
                    (value, score) -> new com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs.Pair(
                            com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum.parse(value), score)));
    /** An Enum Input's scores: the enum's class name and the pairs in order. */
    private static final com.mojang.serialization.Codec<
                    com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs>
            ENUM_SCORE_PAIRS = com.mojang.serialization.codecs.RecordCodecBuilder.create(instance -> instance.group(
                    com.mojang.serialization.Codec.STRING
                            .optionalFieldOf("enum", "")
                            .forGetter(
                                    com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs::enumName),
                    ENUM_SCORE_PAIR
                            .listOf()
                            .optionalFieldOf("data", java.util.List.of())
                            .forGetter(pairs -> pairs.data))
            .apply(instance, com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs::of));

    private static boolean registered;

    private ESAccessors() {}

    public static synchronized void registerAll() {
        if (registered) {
            return; // the mod constructor and a test's @BeforeAll both call this
        }
        registered = true;

        // A copy has to be a NEW ref: ESObjectRef is mutable (set / clear rewrite it in place), so a
        // shared instance would let an edit to a copy reach back into the template.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ESObjectRef.class)
                        .codec(ESObjectRef.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                ESObjectRef::deserialize,
                                ref -> ref.target() == null ? "" : ref.target().toString()))
                        .copyMark(ESObjectRef::copy)
                        .build(),
                100);

        // A component of an object of the prefab: the object's uuid and the component's id, the compound ESReferences
        // re-points. Mutable as ESObjectRef is, so a copy is a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(ESComponentRef.class)
                        .codec(CompoundTag.CODEC.xmap(ESComponentRef::deserialize, ESComponentRef::serialize))
                        .streamCodec(
                                ByteBufCodecs.COMPOUND_TAG.map(ESComponentRef::deserialize, ESComponentRef::serialize))
                        .copyMark(ESComponentRef::copy)
                        .build(),
                100);

        // AssetRef is an immutable record, so it needs no copy mark.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(AssetRef.class)
                        .codec(AssetRef.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(AssetRef::of, AssetRef::ref))
                        .build(),
                100);

        // BoneName persists as the bare string a String field wrote, so older files read unchanged.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.skeleton.BoneName.class)
                        .codec(com.lowdragmc.entitystudio.core.skeleton.BoneName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.skeleton.BoneName::of,
                                com.lowdragmc.entitystudio.core.skeleton.BoneName::name))
                        .build(),
                100);

        // A collision channel's name, likewise the bare string a String field wrote — the type exists
        // so that every field naming a channel is drawn as a choice among the registered ones
        // (ChannelName), rather than one of them being a free text box.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.collision.ChannelName.class)
                        .codec(com.lowdragmc.entitystudio.core.collision.ChannelName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.collision.ChannelName::of,
                                com.lowdragmc.entitystudio.core.collision.ChannelName::id))
                        .build(),
                100);

        // An attribute, the same way (Unreal's FGameplayAttribute): drawn as the attribute picker, a bare id on disk.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.attributes.AttributeRef.class)
                        .codec(com.mojang.serialization.Codec.STRING.xmap(
                                com.lowdragmc.entitystudio.core.attributes.AttributeRef::of,
                                com.lowdragmc.entitystudio.core.attributes.AttributeRef::id))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.attributes.AttributeRef::of,
                                com.lowdragmc.entitystudio.core.attributes.AttributeRef::id))
                        .build(),
                100);

        // A collision profile's name, the same way: a dropdown of the registered profiles, a bare string on disk.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.collision.ProfileName.class)
                        .codec(com.lowdragmc.entitystudio.core.collision.ProfileName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.collision.ProfileName::of,
                                com.lowdragmc.entitystudio.core.collision.ProfileName::id))
                        .build(),
                100);

        // A collider's response row. Registered for the ELEMENT, not for the list: LDLib2's
        // CollectionAccessor composes a List<X> out of X's accessor, and without this one a
        // component holding List<ChannelRule> throws "No payload found" the first time anything
        // serialises it — which for a component is its first deep copy, i.e. being mounted.
        // ⚠️ Mutable, so a copy has to be a new instance, exactly as ESObjectRef above.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.collision.ChannelRule.class)
                        .codec(com.lowdragmc.entitystudio.core.collision.ChannelRule.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.collision.ChannelRule::parse,
                                com.lowdragmc.entitystudio.core.collision.ChannelRule::write))
                        .copyMark(com.lowdragmc.entitystudio.core.collision.ChannelRule::copy)
                        .build(),
                100);

        // A body shape's row (doc 62 §10) — for the element, as ChannelRule: a component holding List<TaggedShape>.
        // Mutable, so a copy is a new instance.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.runtime.body.TaggedShape.class)
                        .codec(com.lowdragmc.entitystudio.runtime.body.TaggedShape.CODEC)
                        .streamCodec(com.lowdragmc.entitystudio.runtime.body.TaggedShape.STREAM_CODEC)
                        .copyMark(com.lowdragmc.entitystudio.runtime.body.TaggedShape::copy)
                        .build(),
                100);

        // One material slot's overlays (doc 48 §5.5) — registered for the element for the same reason
        // ChannelRule is: a renderer holds List<SlotOverlays>, and a bare JUnit run has no accessor
        // for a nested persisted class. Immutable, so no copy mark.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(MeshRendererBase.SlotOverlays.class)
                        .codec(MeshRendererBase.SlotOverlays.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8
                                .apply(ByteBufCodecs.list())
                                .map(MeshRendererBase.SlotOverlays::new, MeshRendererBase.SlotOverlays::materials))
                        .build(),
                100);

        // A movement mode's turn generator. Registered for the BASE type, so a field declared as
        // TurnGenerator persists whichever kind was chosen — the id leads the string and
        // TurnGenerators.parse resolves it, which is how one accessor covers a type nobody has
        // written yet.
        //
        // ⚠️ The codec lives HERE rather than beside the type: ArchitectureGuardTest forbids
        // core/movement from naming com/mojang at all, so what core declares is a pair of plain
        // String methods and the Codec is assembled out of them on this side.
        //
        // ⚠️⚠️ Mutable and shared-by-reference if copied naively — a generator holds the author's
        // dials, and two movers sharing one instance would be two bodies tuned by one slider.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator.class)
                        .codec(com.mojang.serialization.Codec.STRING.xmap(
                                com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators::parse,
                                com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators::write))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators::parse,
                                com.lowdragmc.entitystudio.core.movement.turn.TurnGenerators::write))
                        .copyMark(generator -> generator == null ? null : generator.copy())
                        .build(),
                100);

        // A gameplay tag persists as its bare name — the same StringTag a montage's tag list wrote
        // before the type existed — and is interned, so a copy is the same object.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.tags.GameplayTag.class)
                        .codec(com.lowdragmc.entitystudio.core.tags.GameplayTag.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.tags.GameplayTag::of,
                                com.lowdragmc.entitystudio.core.tags.GameplayTag::name))
                        .build(),
                100);

        // A set of tags: a list of names on disk, and MUTABLE — the Inspector edits it in place —
        // so a copy has to be a new container, exactly as ESObjectRef above.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.class)
                        .codec(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer::parse,
                                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer::write))
                        .copyMark(com.lowdragmc.entitystudio.core.tags.GameplayTagContainer::copy)
                        .build(),
                100);

        // What a body can do as navigation sees it: a list of capability ids on disk, and MUTABLE — the Inspector
        // ticks it in place — so a copy has to be a new set, as the tag container's.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet.class)
                        .codec(com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet::parse,
                                com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet::write))
                        .copyMark(com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet::copy)
                        .build(),
                100);

        // A query filter's name, as a profile's: a dropdown of the registered filters, a bare string on disk.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.navigation.NavFilterName.class)
                        .codec(com.lowdragmc.entitystudio.core.navigation.NavFilterName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.navigation.NavFilterName::of,
                                com.lowdragmc.entitystudio.core.navigation.NavFilterName::id))
                        .build(),
                100);

        // A nav link's simple link (doc 60): its own fields. ⚠️ Mutable — the Inspector edits it in place — so a copy
        // has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.runtime.navigation.NavPointLink.class)
                        .codec(com.lowdragmc.entitystudio.runtime.navigation.NavPointLink.CODEC)
                        .streamCodec(com.lowdragmc.entitystudio.runtime.navigation.NavPointLink.STREAM_CODEC)
                        .copyMark(link -> link == null ? null : link.copy())
                        .build(),
                100);

        // An area's name, the same shape: a dropdown of the registered ground areas, a bare string on disk.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.navigation.NavAreaName.class)
                        .codec(com.lowdragmc.entitystudio.core.navigation.NavAreaName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.navigation.NavAreaName::of,
                                com.lowdragmc.entitystudio.core.navigation.NavAreaName::id))
                        .build(),
                100);

        // A query is its text, immutable.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.tags.GameplayTagQuery.class)
                        .codec(com.lowdragmc.entitystudio.core.tags.GameplayTagQuery.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.tags.GameplayTagQuery::parse,
                                com.lowdragmc.entitystudio.core.tags.GameplayTagQuery::write))
                        .build(),
                100);

        // An Anim Dynamics sphere limit — same shape, same reason, same mutability.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit.class)
                        .codec(com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit::parse,
                                com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit::write))
                        .copyMark(com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit::copy)
                        .build(),
                100);

        // A sense's name (doc 50 §6): a dropdown of the declared senses, a bare string on disk — a filter name's shape.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.runtime.ai.perception.SenseName.class)
                        .codec(com.lowdragmc.entitystudio.runtime.ai.perception.SenseName.CODEC)
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.runtime.ai.perception.SenseName::of,
                                com.lowdragmc.entitystudio.runtime.ai.perception.SenseName::id))
                        .build(),
                100);

        // A place in the world — Unreal's FVector, which a state tree node's properties are (doc 52): doubles, for a
        // world
        // millions of blocks wide. Immutable, so no copy mark.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(net.minecraft.world.phys.Vec3.class)
                        .codec(net.minecraft.world.phys.Vec3.CODEC)
                        .streamCodec(VEC3_STREAM)
                        .build(),
                100);

        // A state tree's value of any enum (doc 52, Unreal's FStateTreeAnyEnum): the enum's name and the constant's on
        // disk. Mutable, so a copy has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum.class)
                        .codec(com.mojang.serialization.Codec.STRING.xmap(
                                com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum::parse,
                                com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum::write))
                        .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                                com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum::parse,
                                com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum::write))
                        .copyMark(com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum::copy)
                        .build(),
                100);

        // A state tree's range of numbers and its transform (doc 52 §4.18, Unreal's FFloatInterval and FTransform):
        // what a
        // parameter of one is saved as. Mutable, so a copy has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval.class)
                        .codec(com.mojang.serialization.codecs.RecordCodecBuilder.create(instance -> instance.group(
                                        com.mojang.serialization.Codec.FLOAT
                                                .fieldOf("min")
                                                .forGetter(interval -> interval.min),
                                        com.mojang.serialization.Codec.FLOAT
                                                .fieldOf("max")
                                                .forGetter(interval -> interval.max))
                                .apply(
                                        instance,
                                        com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval::new)))
                        .streamCodec(net.minecraft.network.codec.StreamCodec.composite(
                                ByteBufCodecs.FLOAT,
                                interval -> interval.min,
                                ByteBufCodecs.FLOAT,
                                interval -> interval.max,
                                com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval::new))
                        .copyMark(interval -> new com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval(
                                interval.min, interval.max))
                        .build(),
                100);
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.statetree.StateTreeTransform.class)
                        .codec(com.mojang.serialization.codecs.RecordCodecBuilder.create(instance -> instance.group(
                                        net.minecraft.util.ExtraCodecs.QUATERNIONF
                                                .fieldOf("rotation")
                                                .forGetter(transform -> transform.rotation),
                                        net.minecraft.world.phys.Vec3.CODEC
                                                .fieldOf("translation")
                                                .forGetter(transform -> transform.translation),
                                        net.minecraft.world.phys.Vec3.CODEC
                                                .fieldOf("scale")
                                                .forGetter(transform -> transform.scale3D))
                                .apply(instance, ESAccessors::transform)))
                        .streamCodec(net.minecraft.network.codec.StreamCodec.composite(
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

        // A Java class — a state tree's Object Class Is (doc 52, Unreal's TSubclassOf): its full name on disk; a class
        // this
        // build does not have reads as nothing. Immutable.
        AccessorRegistries.registerAccessor(classAccessor(), 100);

        // A curve, held where it is used (doc 53, Unreal's FRichCurve): its packed keys (RichCurveCodec). Mutable — the
        // curve
        // editor moves its keys in place — so a copy has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.core.curve.RichCurve.class)
                        .codec(CompoundTag.CODEC.xmap(
                                com.lowdragmc.entitystudio.core.curve.RichCurveCodec::readCurve,
                                com.lowdragmc.entitystudio.core.curve.RichCurveCodec::writeCurve))
                        .streamCodec(ByteBufCodecs.COMPOUND_TAG.map(
                                com.lowdragmc.entitystudio.core.curve.RichCurveCodec::readCurve,
                                com.lowdragmc.entitystudio.core.curve.RichCurveCodec::writeCurve))
                        .copyMark(curve -> curve == null ? null : curve.copy())
                        .build(),
                100);

        // An Enum Input's scores (doc 52 §4.18.6, Unreal's FStateTreeEnumValueScorePairs): the enum's class name and
        // each
        // pair's constant (StateTreeAnyEnum's form) and score; an enum or constant this build has not got is kept as
        // written.
        // Mutable — rows are added and scored in place — so a copy has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(
                                com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs.class)
                        .codec(ENUM_SCORE_PAIRS)
                        .streamCodec(ByteBufCodecs.fromCodec(ENUM_SCORE_PAIRS))
                        .copyMark(pairs -> pairs == null
                                ? null
                                : com.lowdragmc.entitystudio.core.statetree.StateTreeStructs.copy(pairs))
                        .build(),
                100);

        // A sense's config — registered for the BASE type, as a turn generator's is, so an ai_perception's
        // List<AISenseConfig> keeps whichever kinds it holds: the sense's id and its own fields. ⚠️ Mutable — the
        // Inspector edits its dials in place — so a copy has to be a new one.
        AccessorRegistries.registerAccessor(
                CustomDirectAccessor.builder(com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig.class)
                        .codec(com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfigs.CODEC)
                        .streamCodec(com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfigs.STREAM_CODEC)
                        .copyMark(config -> config == null ? null : config.copy())
                        .build(),
                100);
    }

    private static com.lowdragmc.entitystudio.core.statetree.StateTreeTransform transform(
            org.joml.Quaternionf rotation,
            net.minecraft.world.phys.Vec3 translation,
            net.minecraft.world.phys.Vec3 scale) {
        com.lowdragmc.entitystudio.core.statetree.StateTreeTransform transform =
                new com.lowdragmc.entitystudio.core.statetree.StateTreeTransform(rotation, translation);
        transform.scale3D = scale;
        return transform;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CustomDirectAccessor<Class> classAccessor() {
        return CustomDirectAccessor.builder(Class.class)
                .codec(com.mojang.serialization.Codec.STRING.xmap(ESAccessors::classNamed, Class::getName))
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(ESAccessors::classNamed, Class::getName))
                .build();
    }

    /** The class a file names, or nothing — Unreal's missing class reference loads as null; it does not fail the load. */
    @SuppressWarnings("rawtypes")
    @org.jetbrains.annotations.Nullable
    private static Class classNamed(String name) {
        try {
            return Class.forName(name, false, ESAccessors.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
