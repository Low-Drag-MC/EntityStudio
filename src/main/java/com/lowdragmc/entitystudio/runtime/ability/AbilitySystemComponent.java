package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.BuiltInEffects;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * <b>The one place gameplay state lives on a body</b> — Unreal's {@code UAbilitySystemComponent}.
 *
 * <p>Deliberately one component and not four services, for the reason Unreal's README gives
 * ({@code GameplayAbilities/README.md:27}): "by funneling all of the functionality through the ASC,
 * we are able to better encapsulate and enforce the rules about activation, replication, prediction,
 * and side-effects". Tags, attributes, effects and abilities each have their own layer beneath this
 * class; what they share is the owner, the wire and the rules, and those are here.
 *
 * <h2>This round: the tag layer</h2>
 *
 * <p>Two counted tag sets, and the questions every gate asks of their union:
 *
 * <ul>
 *   <li><b>Local</b> tags — {@link #addLooseTag}. Held by <i>this copy</i> of the body because
 *       something on this side put them there: a montage window that opened, a predicted ability
 *       that started. Every side that plays the montage opens the window itself, so the tag is never
 *       sent; sending it would add a round trip's lag and a second copy on the side that already has
 *       it. Unreal's loose tags are local for the same reason.</li>
 *   <li><b>Replicated</b> tags — {@link #addReplicatedTag}. Decided by the authority and told to every
 *       watcher: a phase a boss entered, a status a server-side script set. A client cannot add one;
 *       it sees the server's.</li>
 * </ul>
 *
 * <p>{@link #hasTag} is true when either holds it, {@link #tagCount} is the sum, and a listener
 * hears the combined count — so nothing above this class knows there are two, which is the point:
 * an ability blocked by {@code state.stunned} does not care whether the stun came over the wire.
 *
 * <p>⚠️ Unreal's 5.7 answer is per-tag replication <i>state</i> on one container
 * ({@code EGameplayTagReplicationState}); the two-container form is the same idea with the state
 * decided at the call rather than carried on every entry, and it fits a wire that is one
 * {@code custom} field per component.
 */
@ScriptClass(category = "es_abilities")
public class AbilitySystemComponent extends ESComponent
        implements EffectComponent.EffectTarget,
        com.lowdragmc.entitystudio.runtime.combat.HitReceiver {

    public static final String TYPE = "ability_system";

    /** A registration on {@link #addTagListener}, for removal. */
    public record TagRegistration(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
    }

    /** One count change of one tag, as {@link #ON_TAG_CHANGED} hands it over. */
    public record TagCountChanged(GameplayTag tag, int count, int previousCount) {
    }

    /**
     * <b>A tag's count on this body moved</b> — Unreal's {@code RegisterGenericGameplayTagEvent} with
     * {@code AnyCountChange}, heard on the ability system the script's object reaches
     * ({@link AbilitySystems#of}).
     *
     * <p>⚠️ Unreal hands a Blueprint this only through its wait tasks ({@code Wait Gameplay Tag Add/Remove}) — the
     * delegate itself is native. An entry is ours, and older than this framework.
     *
     * <p>⚠️ The filter matches <b>exactly</b>: a change is told once per tag in its chain (the tag, then each
     * ancestor), so an entry on {@code state} takes the {@code state} change and not also the
     * {@code state.stunned} one — hierarchical by virtue of the ancestor changes themselves.
     */
    public static final ESEvent<AbilitySystemComponent, TagCountChanged> ON_TAG_CHANGED = ESEvent
            .builder("entitystudio:ability_system/tag_changed", "es.event.ability_system.tag_changed",
                    AbilitySystemComponent.class, TagCountChanged.class)
            .docs("kg.node.es_on_tag_changed")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .subscriber((system, listener) -> {
                TagRegistration registration = system.addTagListener(EventType.ANY_COUNT_CHANGE,
                        (tag, count, previous) -> listener.accept(new TagCountChanged(tag, count, previous)));
                return () -> system.removeTagListener(registration);
            })
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("tag", "es.node.option.tag_filter", EsTagTypeHandles.TAG,
                    (filter, change) -> change.tag() == GameplayTag.tryOf(filter))
            .param("tag", EsTagTypeHandles.TAG, "es.event.param.tag", change -> change.tag().name())
            .param("count", Integer.class, "es.event.param.count", TagCountChanged::count)
            .param("held", Boolean.class, "es.event.param.held", change -> change.count() > 0)
            .build();

    /**
     * <b>An effect was applied to this body</b> — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}
     * ({@link #onGameplayEffectAppliedToSelf}), heard on the ability system the script's object reaches.
     *
     * <p>⚠️ Unreal hands a Blueprint this only through {@code Wait Gameplay Effect Applied To Self} and its async
     * action — the delegate itself is native. An entry is ours, as {@link #ON_TAG_CHANGED} is.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_GAMEPLAY_EFFECT_APPLIED_TO_SELF = ESEvent
            .builder("entitystudio:ability_system/effect_applied_to_self",
                    "es.event.ability_system.effect_applied_to_self", AbilitySystemComponent.class, EffectApplied.class)
            .docs("kg.node.es_on_effect_applied_to_self")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .side(ESEvent.Side.SIMULATING)
            .delegate(system -> system.appliedToSelf)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                    (filter, applied) -> hasAssetTag(applied.spec(), filter))
            .param("source", Entity.class, "es.event.param.effect_source", EffectApplied::body)
            .param("effect", String.class, "es.event.param.effect", applied -> applied.spec().def().id())
            .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
            .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
            .build();

    /**
     * <b>This body applied an effect to one</b> — Unreal's {@code OnGameplayEffectAppliedDelegateToTarget}
     * ({@link #onGameplayEffectAppliedToTarget}): told on the applier's side, the effect's instigator's.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_GAMEPLAY_EFFECT_APPLIED_TO_TARGET = ESEvent
            .builder("entitystudio:ability_system/effect_applied_to_target",
                    "es.event.ability_system.effect_applied_to_target", AbilitySystemComponent.class,
                    EffectApplied.class)
            .docs("kg.node.es_on_effect_applied_to_target")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .side(ESEvent.Side.SIMULATING)
            .delegate(system -> system.appliedToTarget)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                    (filter, applied) -> hasAssetTag(applied.spec(), filter))
            .param("target", Entity.class, "es.event.param.effect_target", EffectApplied::body)
            .param("effect", String.class, "es.event.param.effect", applied -> applied.spec().def().id())
            .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
            .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
            .build();

    /**
     * <b>An effect's tags and modifiers went on this body</b> — Unreal's
     * {@code OnActiveGameplayEffectAddedDelegateToSelf} ({@link #onActiveGameplayEffectAddedToSelf}): a lasting effect
     * that arrived awake, and every one that wakes.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_ACTIVE_GAMEPLAY_EFFECT_ADDED = ESEvent
            .builder("entitystudio:ability_system/active_effect_added",
                    "es.event.ability_system.active_effect_added", AbilitySystemComponent.class, EffectApplied.class)
            .docs("kg.node.es_on_active_effect_added")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .delegate(system -> system.addedToSelf)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                    (filter, applied) -> hasAssetTag(applied.spec(), filter))
            .param("effect", String.class, "es.event.param.effect", applied -> applied.spec().def().id())
            .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
            .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
            .build();

    /**
     * <b>An effect came off this body</b> — Unreal's {@code OnAnyGameplayEffectRemovedDelegate}
     * ({@link #onAnyGameplayEffectRemoved}).
     */
    public static final ESEvent<AbilitySystemComponent, EffectRemovalInfo> ON_GAMEPLAY_EFFECT_REMOVED = ESEvent
            .builder("entitystudio:ability_system/effect_removed",
                    "es.event.ability_system.effect_removed", AbilitySystemComponent.class, EffectRemovalInfo.class)
            .docs("kg.node.es_on_effect_removed")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .delegate(system -> system.anyRemoved)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                    (filter, info) -> info.activeEffect() != null && hasAssetTag(info.activeEffect().spec(), filter))
            .param("effect", String.class, "es.event.param.effect",
                    info -> info.activeEffect() == null ? "" : info.activeEffect().def().id())
            .param("activeHandle", Integer.class, "es.event.param.active_handle",
                    info -> info.activeEffect() == null ? 0 : info.activeEffect().handle())
            .param("removalInfo", EffectRemovalInfo.class, "es.event.param.removal_info", info -> info)
            .build();

    /**
     * <b>A periodic effect on this body executed</b> — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf}
     * ({@link #onPeriodicGameplayEffectExecuteOnSelf}). The authority's alone: nobody else runs a period.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_PERIODIC_GAMEPLAY_EFFECT_EXECUTED = ESEvent
            .builder("entitystudio:ability_system/periodic_effect_executed",
                    "es.event.ability_system.periodic_effect_executed", AbilitySystemComponent.class,
                    EffectApplied.class)
            .docs("kg.node.es_on_periodic_effect_executed")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .side(ESEvent.Side.SERVER)
            .delegate(system -> system.periodicOnSelf)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                    (filter, applied) -> hasAssetTag(applied.spec(), filter))
            .param("source", Entity.class, "es.event.param.effect_source", EffectApplied::body)
            .param("effect", String.class, "es.event.param.effect", applied -> applied.spec().def().id())
            .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
            .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
            .build();

    /**
     * <b>An immunity on this body turned an effect away</b> — Unreal's {@code OnImmunityBlockGameplayEffectDelegate}
     * ({@link #onImmunityBlockGameplayEffect}).
     */
    public static final ESEvent<AbilitySystemComponent, ImmunityBlocked> ON_GAMEPLAY_EFFECT_BLOCKED_BY_IMMUNITY =
            ESEvent.builder("entitystudio:ability_system/effect_blocked_by_immunity",
                            "es.event.ability_system.effect_blocked_by_immunity", AbilitySystemComponent.class,
                            ImmunityBlocked.class)
                    .docs("kg.node.es_on_effect_blocked_by_immunity")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .side(ESEvent.Side.SIMULATING)
                    .delegate(system -> system.immunityBlocked)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter("assetTag", "es.event.filter.effect_asset_tag", EsTagTypeHandles.TAG,
                            (filter, blocked) -> hasAssetTag(blocked.blockedSpec(), filter))
                    .param("effect", String.class, "es.event.param.effect",
                            blocked -> blocked.blockedSpec().def().id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", ImmunityBlocked::blockedSpec)
                    .param("immunityHandle", Integer.class, "es.event.param.immunity_handle",
                            blocked -> blocked.immunity().handle())
                    .build();

    /** Whether the application carries {@code written}, or a tag under it, among its asset tags — a filter's test. */
    private static boolean hasAssetTag(EffectSpec spec, String written) {
        GameplayTag tag = GameplayTag.tryOf(written);
        return tag != null && spec.allAssetTags().hasTag(tag);
    }

    /**
     * Which attribute sets this body is given when it loads — Unreal's {@code DefaultStartingData}
     * ({@code AbilitySystemComponent.h:208}), except that a set is a name rather than a C++ class.
     *
     * <p>⚠️ Granting the same attribute twice does nothing, by design: sets overlap (everything that
     * fights has health), and a second grant that quietly restored a boss to full health would be a
     * bug that only appears in a boss fight. See {@link AttributeContainer#grant}.
     */
    @Configurable(name = "es.ability_system.attribute_sets", tips = "es.ability_system.attribute_sets.tips")
    @ConfigList(canReorder = false)
    @ESAssetRef(ESAssetKinds.ATTRIBUTE_SET_ID)
    private List<AssetRef> attributeSets = new ArrayList<>(List.of(
            AssetRef.of(AttributeSets.VITALS), AssetRef.of(AttributeSets.COMBAT),
            AssetRef.of(AttributeSets.VANILLA)));

    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);

    {
        effects.setListener(new EffectEvents());
    }
    /** A client's copies of the authority's effects, by the authority's handle — one map per field they come in. */
    private final Map<Integer, ActiveEffect> mirrored = new HashMap<>(0);
    private final Map<Integer, ActiveEffect> ownerMirrored = new HashMap<>(0);
    /** Whether this client's copy was the owner's at the last tick — losing it drops {@link #ownerMirrored}. */
    private boolean wasOwnerCopy;
    /**
     * Each effect's context as it crosses the wire, made once per context: fixed when its spec is made, and new only
     * when a stack lands with a spec of its own — which is why the context it was made from is kept beside it.
     */
    private final Map<Integer, EncodedContext> contextWire = new HashMap<>(0);

    private record EncodedContext(EffectContext context, byte[] bytes) {
    }
    /** For a chance-to-apply — rolled where {@code canApply} runs, the authority's and a predicting client's. */
    private static final java.util.Random RANDOM = new java.util.Random();

    /**
     * Which abilities this body is granted when it loads, with no input — the grants a script, a
     * trigger or another ability starts. A grant a key starts comes from {@link #abilitySetRefs}.
     */
    @Configurable(name = "es.ability_system.abilities", tips = "es.ability_system.abilities.tips")
    @ConfigList(canReorder = false)
    @ESAssetRef(ESAssetKinds.ABILITY_ID)
    private List<AssetRef> abilityRefs = new ArrayList<>();

    /**
     * Which ability sets this body is given when it loads — each row a grant bound to its input.
     * Unreal leaves calling {@code UGameplayAbilitySet::GiveAbilities} to the game's own code; this is
     * the field a prefab calls it from.
     */
    @Configurable(name = "es.ability_system.ability_sets", tips = "es.ability_system.ability_sets.tips")
    @ConfigList(canReorder = false)
    @ESAssetRef(ESAssetKinds.ABILITY_SET_ID)
    private List<AssetRef> abilitySetRefs = new ArrayList<>();

    /** Whether {@link VanillaAttributeBridge} has found a body to bridge to yet. */
    private boolean attributeBridgeInstalled;

    /**
     * The effect every hit on this body is run through, or empty to leave Minecraft's number as
     * Minecraft worked it out.
     */
    @Configurable(name = "es.ability_system.incoming_damage_effect",
            tips = "es.ability_system.incoming_damage_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef incomingDamageEffect = AssetRef.EMPTY;

    /** The same for healing. */
    @Configurable(name = "es.ability_system.incoming_healing_effect",
            tips = "es.ability_system.incoming_healing_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef incomingHealingEffect = AssetRef.EMPTY;

    private final List<AbilitySpec> abilities = new ArrayList<>(0);
    /**
     * The activation running under each grant — Unreal's {@code FGameplayAbilitySpec::ActiveInstance}.
     *
     * <p>⚠️ By handle rather than by ability id, for the reason the handle exists at all: a body can
     * be granted the same ability twice, and the two run and end independently.
     */
    private final Map<Integer, AbilityActivation> activations = new HashMap<>(0);
    /**
     * What the abilities currently running have said may not start — the union of their
     * {@code blockAbilitiesWithTag}, rebuilt whenever one ends.
     *
     * <p>⚠️ Separate from the body's own tags on purpose. These are not something the body
     * <i>holds</i> — nothing should see them in {@code ownedTags()}, no effect should match them,
     * and no author should be able to add one by hand. They are a question one ability asks about
     * another, and Unreal keeps them in their own container for the same reason.
     */
    private final GameplayTagContainer blockedAbilityTags = new GameplayTagContainer();
    private int nextHandle = 1;

    /**
     * <b>The tags, by who is told about them</b> — one container per {@link TagReplicationState}, which is how the
     * authority knows what to send: Unreal 5.8 keeps one map whose entries carry the state, and serializes each
     * connection's view of it ({@code GameplayEffectTypes.cpp:586-675}).
     *
     * <p>On the authority every container is its own, and a tag's count is their sum. On a client only two are
     * used: {@link TagReplicationState#NONE} is what this copy holds of its own — whatever state it asked for —
     * and {@link TagReplicationState#TAG_AND_COUNT_TO_ALL} is what it was told, and the count it sees is the
     * <b>larger</b> of the two: Unreal's client overwrites a told count ({@code SetTagCount}, {@code :732}) rather
     * than adding it to one it predicted.
     */
    private final EnumMap<TagReplicationState, GameplayTagCountContainer> tagLayers = new EnumMap<>(Map.of(
            TagReplicationState.NONE, new GameplayTagCountContainer(),
            TagReplicationState.SIMULATED_TAG_ONLY, new GameplayTagCountContainer(),
            TagReplicationState.TAG_ONLY, new GameplayTagCountContainer(),
            TagReplicationState.COUNT_TO_OWNER, new GameplayTagCountContainer(),
            TagReplicationState.TAG_AND_COUNT_TO_ALL, new GameplayTagCountContainer()));
    private final GameplayTagCountContainer localTags = tagLayers.get(TagReplicationState.NONE);
    private final GameplayTagCountContainer replicatedTags = tagLayers.get(TagReplicationState.TAG_AND_COUNT_TO_ALL);

    /**
     * How much of the effect list reaches clients — Unreal's {@code ReplicationMode}, Full by default. Both copies
     * load it from the prefab, and must agree.
     */
    @Configurable(name = "es.ability_system.replication_mode", tips = "es.ability_system.replication_mode.tips")
    private EffectReplicationMode replicationMode = EffectReplicationMode.FULL;

    /** Outer listeners, per tag; only tags something listens on have an entry. */
    private final Map<GameplayTag, List<TagRegistration>> tagListeners = new HashMap<>(0);
    private final List<TagRegistration> anyTagListeners = new ArrayList<>(0);
    /** Whether the hooks on the containers are in, made when the first outer listener arrives. */
    private boolean hooked;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- reading: every layer together ----

    /**
     * Whether the body holds the tag, or any tag under it — Unreal's {@code HasMatchingGameplayTag}: holding
     * {@code state.stunned.hard} matches {@code state.stunned}. However it came to hold it: an ability's, an effect's,
     * one the server told it about.
     *
     * @param tagToCheck the tag
     */
    @ScriptCallable(name = "hasMatchingGameplayTag", pure = true, category = "es_tags", keywords = "has tag")
    public boolean hasTag(@Nullable GameplayTag tagToCheck) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasTag(tagToCheck)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasTagExact(@Nullable GameplayTag tag) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasTagExact(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the body holds any of the tags, each matched as Has Matching Gameplay Tag matches it — Unreal's
     * {@code HasAnyMatchingGameplayTags}. False for none at all.
     *
     * @param tagContainer the tags
     */
    @ScriptCallable(name = "hasAnyMatchingGameplayTags", pure = true, category = "es_tags", keywords = "has any tags")
    public boolean hasAny(@Nullable GameplayTagContainer tagContainer) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasAny(tagContainer)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the body holds every one of the tags, each matched as Has Matching Gameplay Tag matches it — Unreal's
     * {@code HasAllMatchingGameplayTags}. True for none at all: nothing is asked.
     *
     * @param tagContainer the tags
     */
    @ScriptCallable(name = "hasAllMatchingGameplayTags", pure = true, category = "es_tags", keywords = "has all tags")
    public boolean hasAll(@Nullable GameplayTagContainer tagContainer) {
        if (tagContainer == null) {
            return true;
        }
        for (GameplayTag tag : tagContainer.explicit()) {
            if (!hasTag(tag)) {
                return false;
            }
        }
        return true;
    }

    public boolean hasAnyExact(@Nullable GameplayTagContainer tags) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasAnyExact(tags)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasAllExact(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return true;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (!hasTagExact(tag)) {
                return false;
            }
        }
        return true;
    }

    /**
     * One tag layer — <b>for the debugger and nothing else</b>.
     *
     * <p>⚠️ Gameplay must never ask which layer a tag is in: {@link #hasTag} and friends merge them
     * on purpose, because where a tag came from is a replication detail and a rule that cared would
     * behave differently on the two sides. The debugger is the one caller that has to know, because
     * "a client would not have been told about this one" is exactly what it has to show.
     */
    public GameplayTagCountContainer tagsForDebug(TagReplicationState state) {
        return tagLayers.get(state);
    }

    /**
     * How many times the body holds the tag, the tags under it counted too — Unreal's {@code GetGameplayTagCount}: two
     * effects each granting it hold it twice.
     *
     * @param gameplayTag the tag
     */
    @ScriptCallable(name = "getGameplayTagCount", pure = true, category = "es_tags", keywords = "tag count")
    public int tagCount(@Nullable GameplayTag gameplayTag) {
        // every layer together — see tagLayers for how
        return combine(ownCount(gameplayTag), replicatedTags.count(gameplayTag));
    }

    /** What this copy holds of {@code tag} other than what it was told: every layer but the told one. */
    private int ownCount(@Nullable GameplayTag tag) {
        int count = 0;
        for (var layer : tagLayers.entrySet()) {
            if (layer.getKey() != TagReplicationState.TAG_AND_COUNT_TO_ALL) {
                count += layer.getValue().count(tag);
            }
        }
        return count;
    }

    /** The authority adds its layers; a client takes the larger of its own and what it was told. */
    private int combine(int own, int told) {
        return isAuthority() ? own + told : Math.max(own, told);
    }

    /**
     * Every tag the body holds, as one set — Unreal's {@code GetOwnedGameplayTags}: what a tag query is asked about,
     * and what the tag library's set functions take.
     *
     * @return a set of its own, built for the asking
     */
    @ScriptCallable(name = "getOwnedGameplayTags", pure = true, category = "es_tags", keywords = "owned tags")
    public GameplayTagContainer ownedTags() {
        // built on request: a query is rare next to a hasTag
        GameplayTagContainer owned = new GameplayTagContainer();
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            owned.addAll(layer.explicitTags());
        }
        return owned;
    }

    /**
     * Whether the tags the body holds satisfy a query — Unreal's {@code MatchesGameplayTagQuery}, which its
     * Blueprints reach as Does Container Match Tag Query on Get Owned Gameplay Tags.
     *
     * @param tagQuery the query
     */
    @ScriptCallable(name = "matchesGameplayTagQuery", pure = true, category = "es_tags", keywords = "tag query")
    public boolean matches(GameplayTagQuery tagQuery) {
        return tagQuery.matches(ownedTags());
    }

    public boolean meets(GameplayTagRequirements requirements) {
        if (requirements.isEmpty()) {
            return true;
        }
        return requirements.met(ownedTags());
    }

    /** The local layer — for tests and debug views; write through {@link #addLooseTag}. */
    public GameplayTagCountContainer localTags() {
        return localTags;
    }

    /** The replicated layer — for tests and debug views; write through {@link #addReplicatedTag}. */
    public GameplayTagCountContainer replicatedTags() {
        return replicatedTags;
    }

    // ---- writing ----

    /** Holds {@code tag} on this copy, {@code count} more times, telling nobody — Unreal's {@code AddLooseGameplayTag}. */
    public void addLooseTag(@Nullable GameplayTag tag, int count) {
        addLooseTag(tag, count, TagReplicationState.NONE);
    }

    public void addLooseTag(@Nullable GameplayTag tag) {
        addLooseTag(tag, 1);
    }

    /**
     * Lets go of {@code tag} {@code count} times; never below zero — Unreal's {@code RemoveLooseGameplayTag}, which
     * takes from the one count however the tag was held: an ability's activation-owned tag, told to its owner, is
     * let go of by a Remove Loose Tag in its graph as it always was.
     */
    public void removeLooseTag(@Nullable GameplayTag tag, int count) {
        removeLooseTag(tag, count, TagReplicationState.NONE);
    }

    public void removeLooseTag(@Nullable GameplayTag tag) {
        removeLooseTag(tag, 1);
    }

    /**
     * Sets how many times {@code tag} is held, outright — Unreal's {@code SetLooseGameplayTagCount}: what is missing
     * is added untold, what is over is taken wherever it is held.
     */
    public void setLooseTagCount(@Nullable GameplayTag tag, int count) {
        int held = isAuthority() ? heldExplicitly(tag) : localTags.explicitCount(tag);
        if (count > held) {
            addLooseTag(tag, count - held);
        } else if (count < held) {
            removeLooseTag(tag, held - count);
        }
    }

    /**
     * Holds {@code tag} {@code count} more times, telling clients as {@code state} says — Unreal 5.8's
     * {@code AddLooseGameplayTag(Tag, Count, ReplicationState)}. On a client the state means nothing: the tag is
     * this copy's own.
     */
    public void addLooseTag(@Nullable GameplayTag tag, int count, TagReplicationState state) {
        layerFor(state).updateCount(tag, Math.max(0, count));
        markToldTagsDirty(tag, state);
    }

    /**
     * Lets go of what {@link #addLooseTag(GameplayTag, int, TagReplicationState)} held, under the same state; never
     * below zero. What that state does not hold comes out of the others — Unreal keeps one container of counts
     * beside its replication bookkeeping, so a removal under the wrong state still lets go of the tag.
     */
    public void removeLooseTag(@Nullable GameplayTag tag, int count, TagReplicationState state) {
        int left = takeFrom(layerFor(state), tag, Math.max(0, count));
        markToldTagsDirty(tag, state);
        if (left > 0 && isAuthority()) {
            for (var layer : tagLayers.entrySet()) {
                int was = left;
                left = takeFrom(layer.getValue(), tag, left);
                if (left != was) {
                    markToldTagsDirty(tag, layer.getKey());
                }
            }
        }
    }

    /** Takes up to {@code count} of {@code tag} out of {@code layer}; what it did not hold is returned. */
    private static int takeFrom(GameplayTagCountContainer layer, @Nullable GameplayTag tag, int count) {
        int taken = Math.min(count, layer.explicitCount(tag));
        if (taken > 0) {
            layer.updateCount(tag, -taken);
        }
        return count - taken;
    }

    /** The authority's layer for {@code state}; a client's own layer whatever it is. */
    private GameplayTagCountContainer layerFor(TagReplicationState state) {
        return isAuthority() && state != null ? tagLayers.get(state) : localTags;
    }

    /**
     * Declares a change when what the others are told moved: a telling layer did, or the untold one did under a tag
     * that is told as well — whose count goes out as everything held ({@link #heldExplicitly}).
     */
    private void markToldTagsDirty(@Nullable GameplayTag tag, TagReplicationState state) {
        if (isAuthority() && (state != TagReplicationState.NONE || isTold(tag))) {
            markStateDirty();
        }
    }

    private boolean isTold(@Nullable GameplayTag tag) {
        for (var layer : tagLayers.entrySet()) {
            if (layer.getKey() != TagReplicationState.NONE && layer.getValue().explicitCount(tag) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds {@code tag} for every watcher — the authority's decision, replicated.
     *
     * @return false on a client, where the call is refused: the server's copy is what this side
     *         will be shown, and a local change here would be overwritten by the next update
     */
    public boolean addReplicatedTag(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("add");
            return false;
        }
        replicatedTags.updateCount(tag, Math.max(0, count));
        markStateDirty();
        return true;
    }

    public boolean addReplicatedTag(@Nullable GameplayTag tag) {
        return addReplicatedTag(tag, 1);
    }

    public boolean removeReplicatedTag(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("remove");
            return false;
        }
        replicatedTags.updateCount(tag, -Math.max(0, count));
        markStateDirty();
        return true;
    }

    public boolean removeReplicatedTag(@Nullable GameplayTag tag) {
        return removeReplicatedTag(tag, 1);
    }

    public boolean setReplicatedTagCount(@Nullable GameplayTag tag, int count) {
        if (!isAuthority()) {
            refuse("set");
            return false;
        }
        replicatedTags.setCount(tag, count);
        markStateDirty();
        return true;
    }

    private void refuse(String what) {
        ESRpc.warnOnce("asc-replicated-tag-client:" + what,
                "a client asked to {} a replicated tag; only the server holds those — use a loose tag "
                        + "for this copy, or make the change on the authority", what);
    }

    // ---- loose tags, from a script (doc 47) ----

    /**
     * Holds a tag on the body, {@code count} more times — Unreal's {@code AddLooseGameplayTag}: until Remove Loose
     * Gameplay Tag lets go of it as many times. This copy's alone, unless {@code shouldReplicate}: then the server's,
     * told to everyone who sees the body, and a client asking is refused.
     *
     * @param gameplayTag     the tag
     * @param count           how many times more
     * @param shouldReplicate the server's, told to every watcher, rather than this copy's alone
     * @return whether it is held — false with no tag, or when a client asked for a replicated one
     */
    @ScriptCallable(name = "addLooseGameplayTag", category = "es_tags", keywords = "add tag")
    public boolean addLooseGameplayTag(ScriptContext context, GameplayTag gameplayTag,
                                       @ScriptPin(defaultValue = "1") int count, boolean shouldReplicate) {
        return changeLooseTag(context, gameplayTag, count, shouldReplicate, true);
    }

    /**
     * Lets go of a tag {@code count} times; never below zero — Unreal's {@code RemoveLooseGameplayTag}, and the other
     * half of Add Loose Gameplay Tag: {@code shouldReplicate} as it was added.
     *
     * @param gameplayTag     the tag
     * @param count           how many times
     * @param shouldReplicate it was added as the server's
     * @return whether it was let go of — false with no tag, or when a client asked for a replicated one
     */
    @ScriptCallable(name = "removeLooseGameplayTag", category = "es_tags", keywords = "remove tag")
    public boolean removeLooseGameplayTag(ScriptContext context, GameplayTag gameplayTag,
                                          @ScriptPin(defaultValue = "1") int count, boolean shouldReplicate) {
        return changeLooseTag(context, gameplayTag, count, shouldReplicate, false);
    }

    /**
     * Holds every one of the tags on the body once more — Unreal's {@code AddLooseGameplayTags}, the one its
     * Blueprints have. This copy's alone, unless {@code shouldReplicate}, as Add Loose Gameplay Tag.
     *
     * @param gameplayTags    the tags
     * @param shouldReplicate the server's, told to every watcher, rather than this copy's alone
     * @return whether they are held — false for none, or when a client asked for replicated ones
     */
    @ScriptCallable(name = "addLooseGameplayTags", category = "es_tags", keywords = "add tags")
    public boolean addLooseGameplayTags(ScriptContext context, GameplayTagContainer gameplayTags,
                                        boolean shouldReplicate) {
        boolean all = !gameplayTags.isEmpty();
        for (GameplayTag tag : gameplayTags.explicit()) {
            all &= changeLooseTag(context, tag, 1, shouldReplicate, true);
        }
        return all;
    }

    /**
     * Lets go of every one of the tags once — Unreal's {@code RemoveLooseGameplayTags}.
     *
     * @param gameplayTags    the tags
     * @param shouldReplicate they were added as the server's
     * @return whether they were let go of — false for none, or when a client asked for replicated ones
     */
    @ScriptCallable(name = "removeLooseGameplayTags", category = "es_tags", keywords = "remove tags")
    public boolean removeLooseGameplayTags(ScriptContext context, GameplayTagContainer gameplayTags,
                                           boolean shouldReplicate) {
        boolean all = !gameplayTags.isEmpty();
        for (GameplayTag tag : gameplayTags.explicit()) {
            all &= changeLooseTag(context, tag, 1, shouldReplicate, false);
        }
        return all;
    }

    private boolean changeLooseTag(ScriptContext context, GameplayTag tag, int count, boolean replicated,
                                   boolean add) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        int times = Math.max(1, count);
        if (!replicated) {
            if (add) {
                addLooseTag(tag, times);
            } else {
                removeLooseTag(tag, times);
            }
            return true;
        }
        // an ability's client run leaves a replicated tag to the server's run of the same graph, which sends it here —
        // without the "a client asked" warning (AbilityActivation.isClientRun)
        if (!isAuthority() && AbilityActivation.isClientRun(context)) {
            return false;
        }
        return add ? addReplicatedTag(tag, times) : removeReplicatedTag(tag, times);
    }

    /**
     * Whether this copy decides: the server's, or a tree with no entity under it — the editor, a fixture, one put
     * in the level by itself — which is nobody's copy and its own authority, as {@code ScriptContext.role()} says.
     */
    public boolean isAuthority() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        Entity host = tree == null ? null : tree.host();
        return host == null || !host.level().isClientSide();
    }

    // ---- listening: the combined count ----

    /**
     * Hears changes to a tag's combined count. Unreal's {@code RegisterGameplayTagEvent}; the
     * two flavours are {@link EventType}'s.
     */
    public TagRegistration addTagListener(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(tag, type, listener);
        tagListeners.computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return registration;
    }

    /** Hears every tag — Unreal's {@code RegisterGenericGameplayTagEvent}. */
    public TagRegistration addTagListener(EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(GameplayTag.NONE, type, listener);
        anyTagListeners.add(registration);
        return registration;
    }

    /**
     * How many tag listeners are registered — the reading that makes a leaked subscription visible.
     * It is the count and not "did the graph resume": a second guard already stops an ended ability
     * resuming, so a test asking that stays green with a task's teardown deleted.
     */
    public int tagListenerCount() {
        int total = anyTagListeners.size();
        for (List<TagRegistration> on : tagListeners.values()) {
            total += on.size();
        }
        return total;
    }

    public void removeTagListener(@Nullable TagRegistration registration) {
        if (registration == null) {
            return;
        }
        if (registration.tag.isNone()) {
            anyTagListeners.remove(registration);
            return;
        }
        List<TagRegistration> on = tagListeners.get(registration.tag);
        if (on != null && on.remove(registration) && on.isEmpty()) {
            tagListeners.remove(registration.tag);
        }
    }

    private void ensureHooks() {
        if (hooked) {
            return;
        }
        hooked = true;
        // what is already held is where the first change of each tag moves from — the tags and every parent,
        // which the containers tell of too
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            layer.forEachExplicit((held, count) -> {
                for (GameplayTag tag = held; tag != null && !tag.isNone(); tag = tag.parent()) {
                    reportedCounts.put(tag, tagCount(tag));
                }
            });
        }
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            layer.addListener(EventType.ANY_COUNT_CHANGE, (tag, now, was) -> onLayerChanged(tag));
        }
    }

    /** The count each tag the outside hears about was last told at — what its next change moves from. */
    private final Object2IntOpenHashMap<GameplayTag> reportedCounts = new Object2IntOpenHashMap<>(0);

    /**
     * One layer moved: the outside is told the count {@link #tagCount} says now, against the one it was last told.
     *
     * <p>⚠️ Not worked out from the moving layer's before and after. A listener may move a related tag in the middle
     * of a change — an ability a tag starts, owning a sibling of it, in another layer — and a count read from the
     * layers after that is already the nested one's: the parent's zero crossing was lost, and its removal told twice.
     * Against what was last told, the nested change is told first and the outer one finds nothing left to tell.
     */
    private void onLayerChanged(GameplayTag tag) {
        int newCombined = tagCount(tag);
        int oldCombined = reportedCounts.getInt(tag);
        if (newCombined == oldCombined) {
            return;   // a client's layer moved under the larger one, or a nested change told it already
        }
        if (newCombined == 0) {
            reportedCounts.removeInt(tag);
        } else {
            reportedCounts.put(tag, newCombined);
        }
        boolean significant = (oldCombined == 0) != (newCombined == 0);
        List<TagRegistration> on = tagListeners.get(tag);
        if (on != null) {
            for (TagRegistration registration : on.toArray(new TagRegistration[0])) {
                if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                    registration.listener.onTagCountChanged(tag, newCombined, oldCombined);
                }
            }
        }
        if (!anyTagListeners.isEmpty()) {
            for (TagRegistration registration : anyTagListeners.toArray(new TagRegistration[0])) {
                if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                    registration.listener.onTagCountChanged(tag, newCombined, oldCombined);
                }
            }
        }
        if (significant) {
            tagTriggeredAbilities(tag, newCombined);
        }
    }

    /**
     * <b>The abilities a tag starts, and the ones it stops</b> — Unreal's {@code MonitoredTagChanged}
     * ({@code AbilitySystemComponent_Abilities.cpp:2668-2693}), transcribed.
     *
     * <ul>
     *   <li><b>The count went above zero</b> — try to activate, for <i>both</i> kinds of tag
     *       trigger. The event the graph sees carries the count as its magnitude, which is Unreal's
     *       {@code EventData.EventMagnitude = NewCount}.</li>
     *   <li><b>The count reached zero</b> — cancel, and <b>only</b> for {@code OWNED_TAG_PRESENT}.
     *       That is the whole difference between the two: "when I am set on fire, scream" finishes
     *       on its own, "while stunned, stand there" ends when the stun does.</li>
     * </ul>
     *
     * <p>⚠️ <b>Exact tag, not hierarchical</b> — Unreal compares {@code EventTag == Tag} here, unlike
     * a gameplay event. It is the right reading: a trigger on {@code state.stunned} that also fired
     * for {@code state.stunned.heavy} would activate twice for one stun, because both counts cross
     * zero together.
     *
     * <p>⚠️⚠️ Only on a crossing of zero ({@code significant}), never on a restack. A second
     * application of a stunning effect is not the body becoming stunned, and an ability that
     * re-activated on it would restart its animation every time the stun was refreshed.
     */
    private void tagTriggeredAbilities(GameplayTag tag, int newCount) {
        if (abilities.isEmpty()) {
            return;
        }
        for (AbilitySpec spec : abilities.toArray(new AbilitySpec[0])) {
            if (!hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                continue;
            }
            for (AbilityTrigger trigger : spec.def().settings().triggers()) {
                if (trigger.source() == AbilityTrigger.Source.GAMEPLAY_EVENT
                        || !trigger.tag().equals(tag)) {
                    continue;
                }
                if (newCount > 0) {
                    // the count as the magnitude, and the body as both ends — Unreal's
                    // `EventData.EventMagnitude = NewCount` (AbilitySystemComponent_Abilities.cpp:2679),
                    // with no key: Unreal passes FPredictionKey() here, not the scoped one
                    internalTryActivateAbility(spec.handle(), PredictionKey.NONE, GameplayEventData.of(
                            tag, hostEntity(), hostEntity(), newCount));
                } else if (trigger.source() == AbilityTrigger.Source.OWNED_TAG_PRESENT
                        && spec.isActive()) {
                    endAbility(spec.handle(), true);
                }
                break;   // one answer per ability, however many of its triggers name this tag
            }
        }
    }

    // ---- the attribute layer ----

    /**
     * Grants the configured sets. Structural rather than per-tick, so the numbers exist before the
     * first thing that reads them — an ability gate on the first frame included.
     */
    @Override
    public void onLoaded() {
        super.onLoaded();
        for (String id : attributeSets()) {
            AttributeSetDef set = assets().get(ESAssetKinds.ATTRIBUTE_SET, id);
            if (set == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-set-" + id,
                        "[es] no attribute set called '%s', in the registry or the library — "
                                + "this body has none of its attributes", id);
                continue;
            }
            attributes.grant(set);
        }
        // ⚠️ After every grant, not per set: health's ceiling is max health, and the two can arrive
        // from different sets.
        AttributeSets.installVitalsClamps(attributes);
        // how an additional or overflow effect turns a reference into an effect — the container
        // itself never looks an asset up, so that all of it stays testable without a library
        effects.setResolver(this::resolveEffect);
        effects.setClock(this::gameTick);

        // ⚠️ The server grants and its owner's client is told (the owner-only "abilities" field) —
        // Unreal's GiveAbility refuses on a client, and a client granting its own copy would hand
        // out handles the server never made, which every request below names its grant by.
        for (String ref : isAuthority() ? abilityRefs() : List.<String>of()) {
            AbilityDef ability = resolveAbility(ref);
            if (ability == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-ref-" + ref,
                        "[es] no ability asset called '%s' — this body was not granted it", ref);
                continue;
            }
            grantAbility(ability, 1);
        }
        for (String ref : isAuthority() ? abilitySetRefs() : List.<String>of()) {
            AbilitySetDef set = assets().get(ESAssetKinds.ABILITY_SET, ref);
            if (set == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-set-ref-" + ref,
                        "[es] no ability set asset called '%s' — this body was not given it", ref);
                continue;
            }
            giveAbilities(set);
        }
        // ⚠️ Once, here, and not inside install(): install is retried until the body is in a world,
        // and a listener added per attempt would push the same delta several times per change.
        attributes.addListener((owner, def, oldValue, newValue) ->
                VanillaAttributeBridge.onChanged(this, def.id()));
        attributeBridgeInstalled = VanillaAttributeBridge.install(this);
    }

    /**
     * <b>Every running ability cancelled as the body stops</b> — Unreal's {@code DestroyActiveState} from
     * {@code OnComponentDestroyed} ({@code AbilitySystemComponent_Abilities.cpp:117-119, 1386-1400}). What a run
     * put in the world — a target actor, a reticle, a pushed mapping context — is not on this tree and would
     * outlive it, and its {@code On End} is where the graph takes it back.
     *
     * <p>⚠️ Told nobody: both copies are going, and there is nothing left to answer a request. ⚠️ On
     * {@code onDisable}, the component's release point, where Unreal waits for destruction — so a body switched
     * off loses its running abilities too, which a component that no longer ticks could not have kept anyway.
     */
    @Override
    public void onDisable() {
        for (AbilityActivation run : List.copyOf(activations.values())) {
            run.end(true, false);
        }
        // the vanilla effects its effects hold go with the body that holds them — a body taken off a player must not
        // leave them glowing — and come back if it runs again
        vanillaMobEffects.withdraw();
        // and what its cues keep playing — a trail left in the air by a body that has gone (Unreal's EndGameplayCuesFor)
        GameplayCueManager.endCuesFor(owner());
        super.onDisable();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        vanillaMobEffects.restore();
    }

    // ---- a hit this body landed (doc 33 §21) --------------------------------------------------

    /**
     * <b>An attack of ours hit something</b> — run its actions ({@code AttackActions}, doc 41 §7.5):
     * apply its effects to what it hit, and send its events.
     *
     * <p>⚠️⚠️ <b>This is the shape Unreal's melee has.</b> A hit used to reach the character's script
     * as an event, and the graph had to wire up {@code Apply Damage} with a number the author typed
     * twice. Naming an effect on the attack makes the hit <i>be</i> the gameplay effect: the execution
     * reads both bodies, the conditional effects come along, the tags are granted, and no graph has to
     * be involved.
     *
     * <p>⚠️ <b>We are the attacker here</b> — {@code HitEvents} finds the attacker's receiver. So every
     * effect resolves in our library, which is the right one by construction rather than by anybody
     * remembering; the M2/M3a/M3c bug ("who you hit decides whether your attack exists") cannot be
     * written here.
     *
     * <p>⚠️⚠️⚠️ The attack's <b>Set By Caller</b> numbers go into every spec, and its <b>Attack
     * Tags</b> become each spec's dynamic asset tags: one effect asset serves a light swing and a heavy
     * one, the window saying {@code damage = 3} and the shipped formula reading {@code damage}.
     */
    @Override
    public void onHit(com.lowdragmc.entitystudio.runtime.combat.Hit hit) {
        if (hit == null || !hit.authority() || !isAuthority() || !hit.actions().runFor(hit)) {
            return;
        }
        var actions = hit.actions();
        EffectContext context = EffectContext.from(hostEntity(), hostEntity()).withHit(hit);
        for (var ref : actions.effects) {
            if (!ref.isEmpty()) {
                applyHitEffect(hit, ref.ref(), context);
            }
        }
        sendHitEvent(this, actions.eventToInstigator, hit, context);
        if (actions.eventToTarget.isValid()) {
            AbilitySystemComponent victim = AbilitySystems.of(hit.target());
            if (victim != null) {
                sendHitEvent(victim, actions.eventToTarget, hit, context);
            }
        }
    }

    private void applyHitEffect(com.lowdragmc.entitystudio.runtime.combat.Hit hit, String ref, EffectContext context) {
        EffectDef def = resolveEffect(ref);
        if (def == null) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("hit-effect-" + ref,
                    "[es] the attack '{}' names the effect '{}', which is not in this prefab's library "
                            + "— the hit landed and applied nothing of it", hit.window(), ref);
            return;
        }
        EffectSpec spec = new EffectSpec(def, 1, context, attributes)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags());
        for (var row : hit.actions().setByCaller) {
            spec.setByCaller(row.tag, row.value);
        }
        spec.addDynamicAssetTags(hit.actions().attackTags);
        int sourceId = hostEntity() == null ? 0 : hostEntity().getId();
        AbilitySystemComponent victim = AbilitySystems.of(hit.target());
        if (victim != null) {
            victim.applyEffect(spec, sourceId);
            return;
        }
        // ⚠️⚠️⚠️ And a body with no ability system still takes it — see PlainBodyTarget. Almost
        // nothing a character fights in Minecraft has one, so an effect-on-hit that only worked
        // against other authored characters would be a feature that looks broken the first time
        // anybody swings at a zombie.
        var plain = com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget.of(
                hit.target(), hostEntity());
        if (plain != null) {
            plain.apply(spec, sourceId);
        }
    }

    /**
     * One of an attack's events, to {@code to} — Unreal's {@code SendGameplayEventToActor}: the attack's
     * tags as the instigator's, the struck body's own as the target's, and the hit as its target data —
     * one {@code SingleTargetHit}, so an ability that answers with {@code Apply Effect To Target} gives the
     * body a context holding this very hit.
     */
    private static void sendHitEvent(AbilitySystemComponent to, GameplayTag tag,
                                     com.lowdragmc.entitystudio.runtime.combat.Hit hit, EffectContext context) {
        if (!tag.isValid()) {
            return;
        }
        AbilitySystemComponent victim = AbilitySystems.of(hit.target());
        GameplayTagContainer targetTags = victim == null ? GameplayTagContainer.EMPTY : victim.ownedTags();
        to.handleGameplayEvent(new GameplayEventData(tag, hit.attacker(), hit.target(), 0f,
                hit.actions().attackTags, targetTags, context, TargetDataHandle.fromHit(hit), null, null));
    }

    // ---- how much of Minecraft applies to this body (doc 33 §18) ----

    /**
     * <b>How much of {@code rule}'s behaviour applies to this body right now.</b>
     *
     * <p>1 means "exactly as Minecraft does it", 0 means "not at all", and anything in between or
     * beyond is what an effect made it. Read {@link VanillaRule} for why this is a number.
     *
     * <p>⚠️ Falls back to the rule's own default when the body has not been granted the attribute,
     * so a prefab that never asked for the {@code es:vanilla} set behaves exactly like vanilla
     * rather than like a body with every behaviour switched off. "I did not declare it" must never
     * mean "it is zero".
     */
    public float vanillaFactor(VanillaRule rule) {
        return attributes.has(rule.attribute()) ? attributes.current(rule.attribute()) : rule.defaultValue();
    }

    /** Whether {@code rule} applies at all — the degenerate case, for a behaviour with no dial. */
    public boolean vanillaApplies(VanillaRule rule) {
        return vanillaFactor(rule) > 0f;
    }

    /**
     * ⚠️ The four fields above are {@link AssetRef} so the Inspector gives them a picker, and every
     * accessor here is in plain references — which is what the runtime resolves and what a prefab
     * built in code writes. {@code AssetRef} is a <b>widget type</b>: it serialises as the bare
     * string it wraps, so nothing about storage or the wire changed when they stopped being
     * {@code String}.
     */
    private static List<String> refs(List<AssetRef> values) {
        List<String> out = new ArrayList<>(values.size());
        for (AssetRef value : values) {
            if (value != null && !value.isEmpty()) {
                out.add(value.ref());
            }
        }
        return out;
    }

    private static List<AssetRef> wrap(@Nullable List<String> refs) {
        List<AssetRef> out = new ArrayList<>();
        if (refs != null) {
            for (String ref : refs) {
                out.add(AssetRef.of(ref));
            }
        }
        return out;
    }

    /** The effect an incoming hit is run through, or empty for the built-in damage formula. */
    public String incomingDamageEffect() {
        return incomingDamageEffect.ref();
    }

    public void setIncomingDamageEffect(String ref) {
        this.incomingDamageEffect = AssetRef.of(ref);
    }

    public String incomingHealingEffect() {
        return incomingHealingEffect.ref();
    }

    public void setIncomingHealingEffect(String ref) {
        this.incomingHealingEffect = AssetRef.of(ref);
    }

    // ---- the ability layer ----

    /** Which abilities this body will be granted when it loads — for a prefab built in code. */
    public void setAbilityRefs(List<String> refs) {
        abilityRefs = wrap(refs);
    }

    public List<String> abilityRefs() {
        return refs(abilityRefs);
    }

    /** Which ability sets this body will be given when it loads — for a prefab built in code. */
    public void setAbilitySetRefs(List<String> refs) {
        abilitySetRefs = wrap(refs);
    }

    public List<String> abilitySetRefs() {
        return refs(abilitySetRefs);
    }

    /**
     * <b>Every row of the set granted, at level 1 and bound to its input</b> — Unreal's
     * {@code UGameplayAbilitySet::GiveAbilities} ({@code GameplayAbilitySet.cpp:22-31}). Server only,
     * as every grant is.
     *
     * <p>⚠️ Here rather than on the set, which is where Unreal has it: the set is a plain record in
     * {@code core} and cannot see this component. A row whose ability the library does not have is
     * skipped with a warning, where Unreal skips a row with no class silently.
     */
    public void giveAbilities(AbilitySetDef set) {
        for (AbilitySetDef.Entry entry : set.abilities()) {
            AbilityDef ability = resolveAbility(entry.ability());
            if (ability == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-set-row-" + set.id() + "/" + entry.ability(),
                        "[es] ability set '%s' names an ability '%s' the library does not have — that row "
                                + "was not granted", set.id(), entry.ability());
                continue;
            }
            grantAbility(ability, 1, entry.inputId());
        }
    }

    /** Which attribute sets this body will be given — same, for a prefab built in code. */
    public void setAttributeSets(List<String> sets) {
        attributeSets = wrap(sets);
    }

    /** Which attribute sets this body will be given. */
    public List<String> attributeSets() {
        return refs(attributeSets);
    }

    /** The ability a reference names — a Java registration first, then this body's library. */
    @Nullable
    public AbilityDef resolveAbility(String ref) {
        return assets().get(ESAssetKinds.ABILITY, ref);
    }

    @Nullable
    private EffectDef resolveEffect(String ref) {
        return assets().get(ESAssetKinds.EFFECT, ref);
    }

    /**
     * The world's game time — what an effect's clock is stamped with. Unreal stamps with the server's world time
     * and a client converts ({@code GameplayEffect.cpp:2952-2955}); Minecraft keeps the client's game time in step
     * with the server's itself, so both sides read the same number here. 0 with no world, where nothing replicates.
     */
    private long gameTick() {
        net.minecraft.world.level.Level level = level();
        return level == null ? 0L : level.getGameTime();
    }

    /**
     * <b>A damage formula this body's library holds</b>, as something the effect engine can run.
     *
     * <p>⚠️ Cached per reference and rebuilt when the asset's tag is a different instance — an asset
     * source's own contract for "the author saved". Without the cache a calculation would
     * deserialise its whole graph on every hit.
     */
    @Nullable
    public com.lowdragmc.entitystudio.core.effects.Executions.Execution calculation(String ref) {
        net.minecraft.nbt.CompoundTag graph = assets().get(ESAssetKinds.CALCULATION, ref);
        if (graph == null) {
            return null;
        }
        var cached = calculations.get(ref);
        if (cached == null || !cached.isFor(graph)) {
            // ⚠️ The payload is a document now — a graph AND the class defaults beside it (doc 33
            // §24). `graphOf` also reads a file written in the old bare-graph shape, because an
            // asset that silently becomes empty is a weapon that silently stops hurting.
            cached = com.lowdragmc.entitystudio.runtime.script.CalculationExecution.of(ref, graph,
                    com.lowdragmc.entitystudio.runtime.asset.CalculationCodec.readSettings(
                            graph.getCompound("settings")));
            calculations.put(ref, cached);
        }
        return cached;
    }

    private final Map<String, com.lowdragmc.entitystudio.runtime.script.CalculationExecution> calculations =
            new HashMap<>(0);

    /**
     * Gives this body an ability and hands back the handle that names the grant.
     *
     * <p>⚠️ Granting the same ability twice gives <b>two</b> grants with two handles, on purpose: a
     * weapon and a trinket may both grant it, and revoking one must not take the other's away. The
     * same reason a modifier is removed by source rather than by value.
     */
    public int grantAbility(AbilityDef ability, int level) {
        return grantAbility(ability, level, AbilitySpec.NO_INPUT);
    }

    /**
     * The same, answering to an input — Unreal's {@code GiveAbility(FGameplayAbilitySpec(Class, Level, InputID))}:
     * a press of {@code inputId} ({@link #abilityLocalInputPressed}) starts it, or tells it while it runs.
     */
    public int grantAbility(AbilityDef ability, int level, int inputId) {
        if (!isAuthority()) {
            // Unreal's GiveAbility: "called on ability %s on the client, not allowed!"
            // (AbilitySystemComponent_Abilities.cpp:301-306) — the grant is the server's, and its
            // owner's client is told
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-grant-client-" + ability.id(),
                    "a client asked to grant '{}'; only the server grants abilities — its owner is told", ability.id());
            return 0;
        }
        AbilitySpec spec = new AbilitySpec(nextHandle++, ability, level, inputId);
        abilities.add(spec);
        onGiveAbility(spec);
        markStateDirty();
        return spec.handle();
    }

    /**
     * ⚠️⚠️⚠️ Unreal's OnGiveAbility registering its monitored tags, and it is load-bearing: the tag
     * hooks are installed lazily, by whoever first asks to listen. An ability triggered by a tag is
     * not a listener, so without this it depended on SOMETHING ELSE on the same body happening to
     * want tag events — and answered nothing at all on a body where nothing did. Run for a grant the
     * owner's client was told about too, as Unreal's {@code PostReplicatedAdd} does.
     */
    private void onGiveAbility(AbilitySpec spec) {
        for (AbilityTrigger trigger : spec.def().settings().triggers()) {
            if (trigger.source() != AbilityTrigger.Source.GAMEPLAY_EVENT) {
                ensureHooks();
                break;
            }
        }
    }

    // ---- gameplay events (doc 33 §27): the ability system's own message bus -------------------

    /** What a listener registered against an event tag is told. */
    @FunctionalInterface
    public interface EventListener {
        void onGameplayEvent(GameplayEventData event);
    }

    /**
     * A registration, for removal — the same shape {@link TagRegistration} has.
     *
     * @param exact whether only {@code tag} itself is heard, not its children
     */
    public record EventRegistration(GameplayTag tag, boolean exact, EventListener listener) {
    }

    private final Map<GameplayTag, List<EventRegistration>> eventListeners = new HashMap<>(0);

    /**
     * Hears events sent to this body with {@code tag} or any tag under it — Unreal's
     * {@code AddGameplayEventTagContainerDelegate} in its single-tag form.
     */
    public EventRegistration addEventListener(GameplayTag tag, EventListener listener) {
        return addEventListener(tag, false, listener);
    }

    /**
     * The same, and with {@code exact} only {@code tag} itself — Unreal's
     * {@code GenericGameplayEventCallbacks}, which {@code HandleGameplayEvent} looks up by the event's own
     * tag ({@code AbilitySystemComponent_Abilities.cpp}). What {@code Wait Gameplay Event} uses by default.
     */
    public EventRegistration addEventListener(GameplayTag tag, boolean exact, EventListener listener) {
        EventRegistration registration = new EventRegistration(tag, exact, listener);
        eventListeners.computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return registration;
    }

    public void removeEventListener(@Nullable EventRegistration registration) {
        if (registration == null) {
            return;
        }
        List<EventRegistration> on = eventListeners.get(registration.tag());
        if (on != null && on.remove(registration) && on.isEmpty()) {
            eventListeners.remove(registration.tag());
        }
    }

    /** How many event listeners are registered — the leak reading, as {@link #tagListenerCount}. */
    public int eventListenerCount() {
        int total = 0;
        for (List<EventRegistration> on : eventListeners.values()) {
            total += on.size();
        }
        return total;
    }

    /**
     * <b>Something happened to this body, named by a tag</b> — Unreal's
     * {@code HandleGameplayEvent} / {@code SendGameplayEventToActor}.
     *
     * <p>Two things answer, in Unreal's order: the abilities that declared themselves triggered by
     * the tag start, and then whoever is waiting on it is told. The order matters the way every
     * order in this class matters — an ability triggered by an event should be running by the time
     * anything that was already waiting reacts to the same event.
     *
     * <p>⚠️ <b>Hierarchical</b>, like everything else about tags here: an event sent as
     * {@code event.hit.critical} reaches a listener on {@code event.hit}. That is what makes a tag a
     * tag rather than a string, and Unreal matches the same way.
     *
     * @return how many things answered — abilities started plus listeners told
     */
    public int handleGameplayEvent(GameplayEventData event) {
        if (event == null || event.tag().isNone()) {
            return 0;
        }
        int answered = triggerAbilities(event);
        // ⚠️ Over a copy: a listener is allowed to end the ability it belongs to, which takes its
        // own registration out of the list it is being read from.
        for (var entry : new ArrayList<>(eventListeners.entrySet())) {
            if (!event.tag().matches(entry.getKey())) {
                continue;
            }
            boolean itself = event.tag().equals(entry.getKey());
            for (EventRegistration registration : new ArrayList<>(entry.getValue())) {
                if (registration.exact() && !itself) {
                    continue;
                }
                registration.listener().onGameplayEvent(event);
                answered++;
            }
        }
        return answered;
    }

    /**
     * The abilities whose triggers name this event, started — Unreal's
     * {@code TriggerAbilityFromGameplayEvent} ({@code AbilitySystemComponent_Abilities.cpp:2496–2528}):
     * only on the copy that has the network authority to run it, and under whatever key is in force.
     */
    private int triggerAbilities(GameplayEventData event) {
        int started = 0;
        for (AbilitySpec spec : new ArrayList<>(abilities)) {
            if (!hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                continue;   // "the server or client will handle activating the trigger"
            }
            for (AbilityTrigger trigger : spec.def().settings().triggers()) {
                if (trigger.source() == AbilityTrigger.Source.GAMEPLAY_EVENT
                        && event.tag().matches(trigger.tag())
                        && internalTryActivateAbility(spec.handle(), scopedPredictionKey, event)) {
                    started++;
                    break;   // one activation per ability, however many of its triggers match
                }
            }
        }
        return started;
    }

    /**
     * <b>Whether a trigger may start this ability here</b> — Unreal's
     * {@code HasNetworkAuthorityToActivateTriggeredAbility} ({@code AbilitySystemComponent_Abilities.cpp:2699–2714}):
     * a locally run one where the body is steered, a server-run one on the server.
     *
     * <p>⚠️⚠️ So an ability left at the default ({@code LocalPredicted}) on a <b>player's</b> body is not
     * started by an event the server alone sees — a hit, a server script's {@code Send Gameplay Event} —
     * and that is Unreal's answer, not an oversight: such an ability is marked {@code ServerInitiated}
     * or {@code ServerOnly}, or the event is sent where the player is too.
     */
    public boolean hasNetworkAuthorityToActivateTriggeredAbility(AbilitySpec spec) {
        return switch (spec.def().settings().net().executionPolicy()) {
            case LOCAL_ONLY, LOCAL_PREDICTED -> isLocallyControlled();
            case SERVER_ONLY, SERVER_INITIATED -> isAuthority();
        };
    }

    /** @return true if a grant with that handle was there to take away */
    public boolean revokeAbility(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (!isAuthority()) {
            // Unreal's ClearAbility: "Attempted to call ClearAbility() on the client"
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-revoke-client-" + spec.def().id(),
                    "a client asked to revoke '{}'; only the server takes abilities away", spec.def().id());
            return false;
        }
        markStateDirty();
        // ⚠️ Ended first, and as a CANCEL: an ability revoked while running was taken away rather
        // than finished, and its On End has to be able to tell — it is the same distinction a
        // dispelled buff makes. Without this it would also leave whatever it had claimed held by a
        // spec nothing can reach any more.
        if (spec.isActive()) {
            endAbility(handle, true);
        }
        return abilities.remove(spec);
    }

    /** Every grant on this body, in the order they were given. */
    public List<AbilitySpec> abilities() {
        return List.copyOf(abilities);
    }

    /** The grant with this handle, or null. */
    @Nullable
    public AbilitySpec ability(int handle) {
        for (AbilitySpec spec : abilities) {
            if (spec.handle() == handle) {
                return spec;
            }
        }
        return null;
    }

    /** The first grant of the ability with this id, or null — what a script node's name resolves to. */
    @Nullable
    public AbilitySpec abilityNamed(String id) {
        String wanted = AbilityDef.idOf(id);
        for (AbilitySpec spec : abilities) {
            if (spec.def().id().equals(wanted)) {
                return spec;
            }
        }
        return null;
    }

    /**
     * The first active effect this reference names, or null — the effect half of
     * {@link #abilityNamed}, and for the same reason: a reference an author typed is not an id until
     * it has been through {@link EffectDef#idOf}.
     */
    @Nullable
    public ActiveEffect effectNamed(String ref) {
        String wanted = EffectDef.idOf(ref);
        for (ActiveEffect effect : effects.list()) {
            if (effect.def().id().equals(wanted)) {
                return effect;
            }
        }
        return null;
    }

    /**
     * How many stacks of this effect the body is carrying, {@code 0} for none — Unreal's
     * {@code GetGameplayEffectCount}.
     *
     * <p>⚠️ Summed over every entry, not "the first one's": two casters of the same effect under
     * {@code AGGREGATE_BY_SOURCE} are two entries, and "how many stacks am I carrying" is one number
     * to the body wearing them.
     */
    public int effectStacks(String ref) {
        String wanted = EffectDef.idOf(ref);
        int stacks = 0;
        for (ActiveEffect effect : effects.list()) {
            if (effect.def().id().equals(wanted)) {
                stacks += effect.stacks();
            }
        }
        return stacks;
    }

    /**
     * <b>Runs a granted ability, wherever it is meant to run</b> — Unreal's {@code TryActivateAbility}
     * with remote activation allowed, which is what its Blueprint node passes.
     *
     * <p>⚠️⚠️ <b>Where it runs is the ability's {@link AbilityNetSettings#executionPolicy()}, not the
     * caller's side.</b> Asked on the server for a player's body, a {@code LocalPredicted} ability
     * (the default) is handed to that player's client, which runs it and asks the server to run it
     * too; asked on the client for a {@code ServerInitiated} one, it goes up as a request. Either way
     * the answer here is "it was sent", which is Unreal's {@code true}.
     *
     * <p>⚠️ Refusing a re-activation is Unreal's default too ({@code bRetriggerInstancedAbility} is
     * off): an ability that restarts itself on every press is a specific thing a designer asks for,
     * not what a mashed key should do.
     *
     * <p>⚠️⚠️ <b>Activation does not end it.</b> The graph must reach {@code End Ability}, as
     * Unreal's must — an ability that ended when its flow returned could not wait for anything, and
     * waiting is what most of them do.
     *
     * @return true if it started here or was sent to where it runs
     */
    public boolean tryActivateAbility(int handle) {
        return tryActivateAbility(handle, true);
    }

    /**
     * Runs the ability of a grant, if it may run — Unreal's {@code TryActivateAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:1604–1683}), by the handle Give Ability handed back.
     *
     * @param handle                the grant
     * @param allowRemoteActivation whether an ability that runs on the other side may be sent there;
     *                              without it such an ability is simply refused here
     * @return whether it started, or was sent to where it runs
     */
    @ScriptCallable
    public boolean tryActivateAbility(int handle, @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        // a grant on its way out is not started again (AbilitySystemComponent_Abilities.cpp:1615-1618)
        if (spec.removeAfterActivation()) {
            return false;
        }
        // "This should only come from button presses/local instigation (AI, etc)"
        if (isSimulatedProxy()) {
            return false;
        }
        NetExecutionPolicy policy = spec.def().settings().net().executionPolicy();
        if (!isLocallyControlled() && (policy == NetExecutionPolicy.LOCAL_ONLY
                || policy == NetExecutionPolicy.LOCAL_PREDICTED)) {
            if (allowRemoteActivation) {
                rpc(CLIENT_TRY_ACTIVATE, handle);
                return true;
            }
            return false;
        }
        if (!isAuthority() && (policy == NetExecutionPolicy.SERVER_ONLY
                || policy == NetExecutionPolicy.SERVER_INITIATED)) {
            if (allowRemoteActivation && canActivateAbility(handle)) {
                // no key: the server makes its own for what nobody predicted
                rpc(SERVER_TRY_ACTIVATE, handle, spec.isInputPressed(), 0, new CompoundTag());
                return true;
            }
            return false;
        }
        return internalTryActivateAbility(handle, PredictionKey.NONE, null);
    }

    /**
     * <b>Every granted ability whose asset tags carry all of {@code tags}, tried</b> — Unreal's
     * {@code TryActivateAbilitiesByTag} ({@code AbilitySystemComponent_Abilities.cpp:1562-1584}).
     *
     * <p>Named by what the abilities <i>are</i> rather than which one: {@code ability.attack} starts whichever
     * attack this body has that may start now. Only those whose tag requirements hold are tried — Unreal's
     * default, which is what lets two abilities under one tag choose between themselves by their requirements
     * — and each is then tried as by name ({@link #tryActivateAbility}), so its cooldown, its cost and its
     * execution policy still have their say.
     *
     * @param gameplayTagContainer  the tags every one of them carries
     * @param allowRemoteActivation whether one that runs on the other side may be sent there — Unreal's
     *                              {@code bAllowRemoteActivation}
     * @return whether any of them started, or was sent to where it runs
     */
    @ScriptCallable(keywords = "activate ability by tag")
    public boolean tryActivateAbilitiesByTag(@Nullable GameplayTagContainer gameplayTagContainer,
                                             @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        boolean any = false;
        for (AbilitySpec spec : activatableAbilitiesWithAllTags(gameplayTagContainer, true)) {
            any |= tryActivateAbility(spec.handle(), allowRemoteActivation);
        }
        return any;
    }

    // ---- abilities, from a script (doc 47): Unreal's BlueprintCallable surface on the component ----

    /**
     * Runs a granted ability, if it may run — Unreal's {@code TryActivateAbilityByClass}. Refused when the body has not
     * been granted it, when it is already running, and by its gates (tags, cost, cooldown). Where it runs is its
     * execution policy: asked on the server for a player's body, a locally predicted ability is handed to that
     * player's client.
     *
     * <p>A body granted the same ability twice activates the first grant.
     *
     * @param abilityToActivate     the ability
     * @param allowRemoteActivation whether one that runs on the other side may be sent there — Unreal's
     *                              {@code bAllowRemoteActivation}
     * @return whether it started, or was sent to where it runs
     */
    @ScriptCallable(keywords = "activate ability")
    public boolean tryActivateAbilityByClass(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityToActivate,
                                             @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        AbilitySpec spec = grantNamed(abilityToActivate, "Try Activate Ability By Class");
        return spec != null && tryActivateAbility(spec.handle(), allowRemoteActivation);
    }

    /**
     * Says a granted ability that is running is finished, so that it may be activated again — for an ability of this
     * body named from outside it. Unreal has only the ability's own End Ability; this is that, asked of the body.
     *
     * @param ability the ability
     */
    @ScriptCallable
    public void endAbilityByClass(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String ability) {
        AbilitySpec spec = grantNamed(ability, "End Ability By Class");
        if (spec != null) {
            endAbility(spec.handle());
        }
    }

    /**
     * Whether a granted ability is running right now — Unreal's Is Active on the ability the grant made. An ability the
     * body has not been granted is not.
     *
     * @param ability the ability
     */
    @ScriptCallable(pure = true)
    public boolean isAbilityActive(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String ability) {
        AbilitySpec spec = ability == null || ability.isEmpty() ? null : abilityNamed(ability);
        return spec != null && spec.isActive();
    }

    /** The grant an ability's reference names, or null — said once, as "granted" and "exists" are two questions. */
    @Nullable
    private AbilitySpec grantNamed(@Nullable String ref, String what) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        AbilitySpec spec = abilityNamed(ref);
        if (spec == null) {
            ESRpc.warnOnce("ability-not-granted:" + what + ":" + ref,
                    "{} names the ability '{}', which this body has not been granted", what, ref);
        }
        return spec;
    }

    /**
     * Grants an ability at a level, answering to an input — Unreal's {@code GiveAbility}. The owner's client is told.
     *
     * @param abilityClass the ability
     * @param level        what it is granted at — the number every scalable magnitude it applies reads
     * @param inputID      the input it answers to (Press Input ID); -1 for none
     * @return the grant's handle — what Clear Ability takes; 0 when nothing was granted
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public int giveAbility(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityClass,
                           int level, @ScriptPin(defaultValue = "-1") int inputID) {
        AbilityDef def = abilityClass == null || abilityClass.isEmpty() ? null : resolveAbility(abilityClass);
        if (def == null) {
            if (abilityClass != null && !abilityClass.isEmpty()) {
                ESRpc.warnOnce("give-ability-missing:" + abilityClass,
                        "Give Ability names '{}', which is not an ability", abilityClass);
            }
            return 0;
        }
        return grantAbility(def, level, inputID);
    }

    /**
     * What an effect says it is to a player — its UI Data component's name, description and icon — Unreal's
     * {@code GetGameplayEffectUIData}: what a buff bar reads, so an effect a mod added shows as its author meant.
     * Empty for an effect with none, or one that is not in this body's library.
     *
     * @param gameplayEffectClass the effect
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public EffectComponents.UIData getGameplayEffectUIData(
            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass) {
        EffectDef def = gameplayEffectClass == null || gameplayEffectClass.isEmpty() ? null
                : resolveEffect(gameplayEffectClass);
        EffectComponents.UIData data = def == null ? null : EffectComponents.first(def, EffectComponents.UIData.class);
        return data == null ? EffectComponents.UIData.NONE : data;
    }

    /**
     * Grants an ability, runs it once, and takes the grant away again when it ends — Unreal's
     * {@code K2_GiveAbilityAndActivateOnce}: a scroll read, a shrine's blessing, one use of something the body does not
     * keep. The server's, as every grant is. Refused for an ability that only runs on its player's client, which the
     * server cannot start; one that cannot start now is not granted at all.
     *
     * @param abilityClass the ability
     * @param level        what it is granted at
     * @param inputID      the input it answers to while it runs; -1 for none
     * @return the grant's handle; 0 when it was not granted, or granted and could not start
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public int giveAbilityAndActivateOnce(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityClass,
                                          int level, @ScriptPin(defaultValue = "-1") int inputID) {
        AbilityDef def = abilityClass == null || abilityClass.isEmpty() ? null : resolveAbility(abilityClass);
        if (def == null) {
            if (abilityClass != null && !abilityClass.isEmpty()) {
                ESRpc.warnOnce("give-ability-missing:" + abilityClass,
                        "Give Ability And Activate Once names '{}', which is not an ability", abilityClass);
            }
            return 0;
        }
        return grantAbilityAndActivateOnce(def, level, inputID, null);
    }

    /**
     * Grants {@code ability}, runs it once and takes the grant away when it ends — Unreal's
     * {@code GiveAbilityAndActivateOnce} ({@code AbilitySystemComponent_Abilities.cpp:333-385}): the grant is marked to
     * go once it stops running, then activated here with no prediction key; if it will not start, the grant goes at
     * once and nothing is returned.
     *
     * <p>⚠️ Refused for {@link NetExecutionPolicy#LOCAL_ONLY}, as Unreal refuses it: the server cannot run it. A
     * {@code LocalPredicted} ability of a body a player steers is not refused here, and then does not start, since the
     * server does not start those for a remote player — Unreal's behaviour exactly ({@code :1766-1778}).
     *
     * @param event what it is started with, as a trigger's event would be, or null
     * @return the grant's handle, or 0
     */
    public int grantAbilityAndActivateOnce(AbilityDef ability, int level, int inputId,
                                           @Nullable GameplayEventData event) {
        if (ability.settings().net().executionPolicy() == NetExecutionPolicy.LOCAL_ONLY) {
            ESRpc.warnOnce("give-activate-once-local:" + ability.id(), "Give Ability And Activate Once cannot run '{}', "
                    + "which only ever runs on its player's client", ability.id());
            return 0;
        }
        if (!isAuthority()) {
            ESRpc.warnOnce("give-activate-once-client:" + ability.id(),
                    "a client asked to grant and run '{}'; only the server grants abilities", ability.id());
            return 0;
        }
        int handle = grantAbility(ability, level, inputId);
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return 0;
        }
        spec.setRemoveAfterActivation(true);
        if (!internalTryActivateAbility(handle, PredictionKey.NONE, event)) {
            revokeAbility(handle);
            return 0;
        }
        return handle;
    }

    /**
     * Takes back the grant under a handle — Unreal's {@code ClearAbility}. One running is cancelled first.
     *
     * @param handle the grant, as Give Ability handed it back
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAbility(int handle) {
        revokeAbility(handle);
    }

    /** Takes back every grant — Unreal's {@code ClearAllAbilities}. The running ones are cancelled first. */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAllAbilities() {
        for (AbilitySpec spec : abilities()) {
            revokeAbility(spec.handle());
        }
    }

    /**
     * Takes back every grant answering to an input — Unreal's {@code ClearAllAbilitiesWithInputID}.
     *
     * @param inputID the input
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAllAbilitiesWithInputID(int inputID) {
        revokeAbilitiesWithInputId(inputID);
    }

    /**
     * The handles of every grant on the body — Unreal's {@code GetAllAbilities}. On the owner's client too, which is
     * told each grant.
     */
    @ScriptCallable
    public List<Integer> getAllAbilities() {
        List<Integer> handles = new ArrayList<>(abilities.size());
        for (AbilitySpec spec : abilities) {
            handles.add(spec.handle());
        }
        return handles;
    }

    /**
     * The handles of the grants answering to an input — Unreal's {@code FindAllAbilitiesWithInputID}.
     *
     * @param inputID the input
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesWithInputID(int inputID) {
        List<Integer> handles = new ArrayList<>(1);
        for (AbilitySpec spec : abilitiesWithInputId(inputID)) {
            handles.add(spec.handle());
        }
        return handles;
    }

    /**
     * The handles of the grants whose abilities carry every one of the tags as asset tags — Unreal's
     * {@code FindAllAbilitiesWithTags}. Every grant for no tags at all.
     *
     * @param tags       the tags
     * @param exactMatch a tag matches only itself, not the tags under it
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesWithTags(GameplayTagContainer tags,
                                                  @ScriptPin(defaultValue = "true") boolean exactMatch) {
        List<Integer> handles = new ArrayList<>(1);
        for (AbilitySpec spec : abilities) {
            GameplayTagContainer own = spec.def().settings().assetTags();
            if (exactMatch ? own.hasAllExact(tags) : own.hasAll(tags)) {
                handles.add(spec.handle());
            }
        }
        return handles;
    }

    /**
     * The player pressed the input the grants carrying {@code inputID} answer to — Unreal's {@code PressInputID}: one
     * not running starts; one running is told, and a Wait Input Press in it fires. When it is the body's confirm or
     * cancel input and something waits on a confirm or cancel, that is told instead. What a script calls from the key
     * it bound to that input.
     *
     * @param inputID the input — what the grants were given it as
     */
    @ScriptCallable
    public void pressInputID(int inputID) {
        abilityLocalInputPressed(inputID);
    }

    /**
     * The player let go of the input — Unreal's {@code ReleaseInputID}, the release half of Press Input ID. A release
     * never starts anything.
     *
     * @param inputID the input
     */
    @ScriptCallable
    public void releaseInputID(int inputID) {
        abilityLocalInputReleased(inputID);
    }

    /**
     * The granted abilities whose asset tags carry all of {@code tags}, hierarchically — Unreal's
     * {@code GetActivatableGameplayAbilitySpecsByAllMatchingTags} ({@code :1540-1560}). None for an empty
     * container, as there.
     *
     * @param satisfyingTagRequirements only those whose tag requirements hold right now
     *                                  ({@link #satisfiesTagRequirements}) — Unreal's default
     * @return a list of its own, so activating what it names cannot change it underfoot
     */
    public List<AbilitySpec> activatableAbilitiesWithAllTags(@Nullable GameplayTagContainer tags,
                                                            boolean satisfyingTagRequirements) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        List<AbilitySpec> matching = new ArrayList<>();
        for (AbilitySpec spec : abilities) {
            AbilitySettings settings = spec.def().settings();
            if (settings.assetTags().hasAll(tags) && (!satisfyingTagRequirements || satisfiesTagRequirements(settings))) {
                matching.add(spec);
            }
        }
        return matching;
    }

    /**
     * <b>Whether its tags let it start here, now</b> — Unreal's {@code DoesAbilitySatisfyTagRequirements}
     * ({@code GameplayAbility.cpp:349}) without a source or a target: this body holds what it requires and
     * nothing it refuses, and no running ability blocks it. The tag half of {@link #whyNotActivate}.
     */
    public boolean satisfiesTagRequirements(AbilitySettings settings) {
        return settings.activationRequirements().met(ownedTags()) && !isBlockedByAnother(settings);
    }

    /**
     * Whether an ability that is running named this one's asset tags among those it blocks — or an effect on the body
     * does (Block Ability Tags), which Unreal counts in the same container.
     */
    private boolean isBlockedByAnother(AbilitySettings settings) {
        return blockedAbilityTags.hasAny(settings.assetTags()) || effectBlockedAbilityTags.hasAny(settings.assetTags());
    }

    /**
     * <b>The activation itself</b> — Unreal's {@code InternalTryActivateAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:1704–1987}), in its order: the network checks, the
     * gates, the running-already rule, and then one of two branches.
     *
     * <ul>
     *   <li><b>The server, or an ability that only ever runs locally</b> — a key is settled (the
     *       client's, or a fresh server key when nobody predicted), a window is opened under it, the
     *       owner's client is <b>told first</b> that it succeeded (so a commit that fails a moment
     *       later reaches it as an end, not as a refusal), and then the ability runs.</li>
     *   <li><b>A client predicting</b> — a new key is made, the run is marked as predicting under it,
     *       the request goes up <b>before</b> the ability runs here (so an ability started from inside
     *       this one reaches the server after it, in the order they began), and then it runs.</li>
     * </ul>
     *
     * @param key   what the client predicted it under, when the server is answering one; none otherwise
     * @param event what triggered it, or null — Unreal's {@code TriggerEventData}, stored on the run as
     *              {@code CurrentEventData} ({@code GameplayAbility.cpp:980}) for {@code Get Triggering Event}
     */
    public boolean internalTryActivateAbility(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (isSimulatedProxy()) {
            return false;
        }
        boolean local = isLocallyControlled();
        AbilityNetSettings net = spec.def().settings().net();
        NetExecutionPolicy policy = net.executionPolicy();
        if (!local && (policy == NetExecutionPolicy.LOCAL_ONLY
                || (policy == NetExecutionPolicy.LOCAL_PREDICTED && !key.isValidKey()))) {
            // "If we have a valid prediction key, the ability was started on the local client so it's okay"
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-not-local-" + spec.def().id(),
                    "'{}' is {} and cannot be started on a copy nobody here is steering — its "
                            + "player's client starts it (use Try Activate Ability, which sends it there)",
                    spec.def().id(), policy);
            return false;
        }
        if (!isAuthority() && (policy == NetExecutionPolicy.SERVER_ONLY
                || policy == NetExecutionPolicy.SERVER_INITIATED)) {
            return false;
        }
        if (!canActivateAbility(handle, event)) {
            return false;
        }
        AbilityActivation running = spec.isActive() ? activations.get(handle) : null;
        if (spec.isActive() && (!net.retriggerInstancedAbility() || running == null)) {
            return false;
        }
        AbilityActivation activation = AbilityActivation.of(this, spec);
        if (activation == null || !activation.hasEntry()) {
            // ⚠️ Said out loud and refused rather than "activated" with nothing to run. An ability
            // that reports success and does nothing is the hardest failure in this layer to find:
            // it looks exactly like a working ability whose effect did not apply.
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-no-entry-" + spec.def().id(),
                    "the ability '{}' has no Activate Ability entry in its graph, so there is "
                            + "nothing to run — open the asset and add one", spec.def().id());
            return false;
        }
        // ⚠️ Unreal asks this before CanActivateAbility (AbilitySystemComponent_Abilities.cpp:1800), of the CDO or
        // the instance it keeps. Here it is asked of the cast it would start, and that cast costs a graph to build,
        // so it is asked last of the refusals — every one of them is a plain no with nothing to notify, so the order
        // only decides what is built.
        if (event != null && !activation.shouldRespondToEvent(event)) {
            return false;
        }
        if (running != null) {
            // Unreal's "Ending %s prematurely to retrigger": replicated, not cancelled
            running.end(false, true);
        }
        if (policy == NetExecutionPolicy.LOCAL_ONLY || isAuthority()) {
            boolean serverKey = isAuthority() && (!key.isValidKey()
                    || policy == NetExecutionPolicy.SERVER_INITIATED || policy == NetExecutionPolicy.SERVER_ONLY);
            PredictionKey activationKey = serverKey ? PredictionKey.createNewServerInitiatedKey(true) : key;
            activation.setActivated(isAuthority() ? AbilityActivation.ActivationMode.AUTHORITY
                    : AbilityActivation.ActivationMode.NON_AUTHORITY, activationKey, false);
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, activationKey)) {
                if (!local && policy != NetExecutionPolicy.SERVER_ONLY) {
                    rpc(CLIENT_ACTIVATE_SUCCEED, handle, activationKey.current(), activationKey.isServerInitiated(),
                            GameplayEventWire.writeOptional(event, level()));
                    // "This will get copied into the instanced abilities"
                    activation.setActivated(activation.mode(), activationKey, net.serverRespectsRemoteAbilityCancellation());
                }
                callActivateAbility(spec, activation, event);
            }
            return true;
        }
        // a client predicting a LocalPredicted ability
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(this, true)) {
            PredictionKey predicted = scopedPredictionKey;
            activation.setPredicting(predicted);
            // "This must be called immediately after GeneratePredictionKey to prevent problems with
            // recursively activating abilities"
            rpc(SERVER_TRY_ACTIVATE, handle, spec.isInputPressed(), predicted.current(),
                    GameplayEventWire.writeOptional(event, level()));
            // "When this prediction key is caught up, we better know if the ability was confirmed or rejected"
            PredictionKeyDelegates.newCaughtUpDelegate(predicted.current(),
                    () -> onClientActivateAbilityCaughtUp(handle, predicted.current()));
            callActivateAbility(spec, activation, event);
        }
        return true;
    }

    /**
     * Unreal's {@code OnClientActivateAbilityCaughtUp}: by the time the server has acknowledged the key,
     * its answer about the activation has arrived — a run still predicting means it did not.
     */
    private void onClientActivateAbilityCaughtUp(int handle, int key) {
        AbilityActivation run = activations.get(handle);
        if (run != null && run.activationKey().current() == key
                && run.mode() == AbilityActivation.ActivationMode.PREDICTING) {
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.debug(
                    "[es] {} caught up to prediction key {} but is still predicting", run, key);
        }
    }

    /**
     * <b>Starts the run</b> — Unreal's {@code CallActivateAbility}: {@code PreActivate} (running, the
     * owned tags, the cancel and block sets) and then the body.
     */
    private void callActivateAbility(AbilitySpec spec, AbilityActivation activation, @Nullable GameplayEventData event) {
        int handle = spec.handle();
        activation.setEvent(event);
        AbilitySettings settings = spec.def().settings();
        // ⚠️⚠️ <b>Running first, then the owned tags, then the cancel and block sets</b> — Unreal's
        // order ({@code GameplayAbility.cpp:965} sets `bIsActive` before `:990` adds the owned tags).
        //
        // ⚠️⚠️⚠️ The flag has to be set before `addLooseTag`, not after, now that a tag can START an
        // ability: an ability whose own trigger tag is also in its `activationOwnedTags` re-enters
        // here from inside that loop, finds `isActive()` still false, and runs a SECOND activation
        // whose handle the outer one then overwrites — leaving an activation nothing can ever end,
        // still resuming its own graph. It only became reachable when tag triggers landed.
        //
        // ⚠️ The cancel and block sets stay after it, which is the half that was already right: a
        // cancel set matching this ability's own asset tags must not cancel the ability that is
        // starting, and that is decided by what is running when `applyCancelAndBlock` reads it.
        spec.setActive(true);
        activations.put(handle, activation);
        for (GameplayTag tag : settings.activationOwnedTags()) {
            addLooseTag(tag, 1, activationOwnedTagState());
        }
        applyCancelAndBlock(settings, spec);
        // ⚠️⚠️⚠️ The finally is load-bearing. Everything above — the owned tags, the cancel and
        // block sets, the running flag — is already applied, and a body that throws (an unwired pin
        // in a graph is enough) used to leave all of it in place: the tag stayed on the body for the
        // rest of its life, everything that tag blocked stayed blocked, and the grant stayed
        // "active" so it could never be pressed again. `AbilityActivation.end` already guarded its
        // own callback this way, which is what made the asymmetry look accidental rather than meant.
        //
        // ⚠️ The exception still propagates: swallowing it would turn "a node in your ability is
        // broken" into "your ability quietly does nothing", which is the failure this layer keeps
        // being bitten by. What is cleaned up is the wreckage, not the noise.
        boolean started = false;
        try {
            activation.start();
            started = true;
        } finally {
            // ⚠️ Read back rather than assumed: an ability whose whole body is "apply an effect and
            // end" has already finished by the time start() returns, and saying it is still running
            // would block the next press forever.
            if (!started || activation.hasEnded()) {
                // ⚠️ Only this run's: one that ended itself may already have been followed by a new
                // one under the same grant, and finishing by handle would end that one too
                AbilityActivation current = activations.get(handle);
                if (current == null || current == activation) {
                    finish(handle);
                }
            }
        }
    }

    /**
     * <b>Whether the gates let it start</b> — Unreal's {@code CanActivateAbility}
     * ({@code GameplayAbility.cpp:457}), in its order: <b>cooldown → cost → tags → blocked</b>.
     *
     * <p>⚠️ The order is not cosmetic. It decides which refusal an author is told about when several
     * apply, and "it is on cooldown" is a better answer than "you lack a tag" for an ability that is
     * both. Unreal picked this order for that reason and reports the blocked tag before the missing
     * one inside the tag check for the same reason ({@code :406}).
     *
     * <p>⚠️⚠️ <b>Checking is not committing.</b> The cost is <i>looked at</i> here and <i>spent</i>
     * by {@code Commit Ability} inside the graph — which is Unreal's split, and the whole reason an
     * ability can decide, after it has begun and looked around, that it is not going to happen after
     * all. An ability that never commits never pays.
     */
    public boolean canActivateAbility(int handle) {
        return whyNotActivate(handle) == null;
    }

    /**
     * The same, for an activation an event started: its instigator's and its target's tags are then asked
     * about too — Unreal's {@code CanActivateAbility} with {@code SourceTags} and {@code TargetTags}, which
     * {@code InternalTryActivateAbility} passes only with an event ({@code AbilitySystemComponent_Abilities.cpp:1813}).
     *
     * @param event the event starting it, or null for an activation by name, which skips those two sets
     */
    public boolean canActivateAbility(int handle, @Nullable GameplayEventData event) {
        return whyNotActivate(handle, event) == null;
    }

    /**
     * <b>The same gate, as the reason</b> — {@code null} when it would pass.
     *
     * <p>⚠️⚠️ Not a second implementation: {@link #canActivateAbility} <i>is</i> this method, asked
     * whether it found anything. Two copies of a four-way ordered check is two copies that come to
     * disagree, and the order is the part that matters (see above).
     *
     * <p>The reason is for a person — the attribute debugger's ability panel, where "it is on
     * cooldown" and "something else is blocking it" look identical from outside and are the two
     * answers somebody is actually after.
     */
    @Nullable
    public String whyNotActivate(int handle) {
        return whyNotActivate(handle, null);
    }

    /** {@link #whyNotActivate(int)}, for an activation {@code event} started — see {@link #canActivateAbility(int, GameplayEventData)}. */
    @Nullable
    public String whyNotActivate(int handle, @Nullable GameplayEventData event) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return "not granted";
        }
        AbilitySettings settings = spec.def().settings();
        // Unreal's ShouldActivateAbility, asked first (GameplayAbility.cpp:444–448, 461–465): a
        // watcher's copy never runs anything, and a client does not run what only the server may
        if (isSimulatedProxy()) {
            return "not this copy's to run";
        }
        if (!isAuthority() && settings.net().securityPolicy().refusesClientExecution()) {
            return "only the server runs it";
        }
        if (isOnCooldown(settings)) {
            return "on cooldown";
        }
        if (!canAfford(settings, spec.level())) {
            return "cannot afford the cost";
        }
        if (!settings.activationRequirements().met(ownedTags())) {
            return "tag requirements not met";
        }
        // only with an event: it is what says who caused this and to whom (GameplayAbility.cpp:409-427). An event
        // that names no tags meets no requirement, as in Unreal — a tag trigger's has none to give
        if (event != null && !settings.sourceRequirements().met(event.instigatorTags())) {
            return "the event's instigator does not meet its source tags";
        }
        if (event != null && !settings.targetRequirements().met(event.targetTags())) {
            return "the event's target does not meet its target tags";
        }
        // ⚠️ Blocked by ANOTHER ability that is running and named this one's asset tags. Asked last
        // because it is the only gate that depends on what else the body is doing.
        if (blockedAbilityTags.hasAny(settings.assetTags())) {
            return "blocked by another ability";
        }
        if (effectBlockedAbilityTags.hasAny(settings.assetTags())) {
            return "blocked by an effect";
        }
        // Unreal's IsAbilityInputBlocked, after the tags (GameplayAbility.cpp:538-547)
        if (isAbilityInputBlocked(spec.inputId())) {
            return "its input is blocked";
        }
        return null;
    }

    /**
     * <b>Whether the body could pay</b> — Unreal's {@code CheckCost}
     * ({@code GameplayEffect.cpp:5497-5528}).
     *
     * <p>⚠️⚠️ It is deliberately weaker than it looks, and this is Unreal's weakness copied on
     * purpose: only <b>additive</b> modifiers are pre-checked, and only against zero. A cost that
     * multiplies, or one computed by a custom magnitude, is not predicted — it is simply applied on
     * commit and clamped. Doing better would mean evaluating the whole effect twice, and the answer
     * would still be a guess the moment anything else modifies the same attribute in between.
     */
    /**
     * ⚠️⚠️⚠️ <b>At the ability's level, not at one.</b> Both this and {@code commitAbility} built
     * their specs with a literal {@code 1} while {@code AbilitySpec.level()} sat in the caller's
     * hand. A cost written as a curve — Unreal's ordinary way of making a rank-5 spell cost more —
     * was therefore checked against the rank-1 number and then spent at the rank-1 number, for ever.
     * Unreal passes {@code GetAbilityLevel(Handle, ActorInfo)} to both.
     */
    public boolean canAfford(AbilitySettings settings, int level) {
        for (String ref : settings.allCosts()) {
            EffectDef cost = resolveEffect(ref);
            if (cost == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-cost-missing-" + ref,
                        "[es] an ability's cost names '%s', which is not an effect in the library — "
                                + "it is treated as free", ref);
                continue;
            }
            EffectSpec spec = new EffectSpec(cost, level, EffectContext.NONE, attributes).captureSourceTags(ownedTags());
            for (EffectModifier modifier : cost.modifiers()) {
                if (modifier.op() != ModOp.ADD_BASE) {
                    continue;
                }
                String id = modifier.attribute().id();
                if (attributes.current(id) + spec.magnitudeOf(modifier, attributes) < 0f) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * <b>Whether the cooldown effect is on the body</b> — Unreal asks the cooldown effect for its
     * granted tags and then whether the owner holds any of them.
     *
     * <p>⚠️ Through the <b>tags the effect grants</b> rather than "is that effect on me", which is
     * what lets several abilities share one cooldown by naming the same effect, and what lets a
     * cooldown be cleared by anything that removes the tag.
     */
    public boolean isOnCooldown(AbilitySettings settings) {
        if (!settings.hasCooldown()) {
            return false;
        }
        EffectDef cooldown = resolveEffect(settings.cooldownEffect());
        if (cooldown == null) {
            return false;
        }
        for (var granted : EffectComponents.of(cooldown, EffectComponents.GrantTagsToTarget.class)) {
            if (hasAny(granted.tags())) {
                return true;
            }
        }
        return false;
    }

    /**
     * <b>Starts the cooldown and spends the cost</b> — Unreal's {@code CommitAbility}
     * ({@code GameplayAbility.cpp:592–609}): the commit check, then {@code CommitExecute} — the cooldown,
     * then the cost ({@code :684–689}) — then the ability's own {@code On Commit Execute}, then the
     * body's committed listeners.
     *
     * @return false when the check failed, in which case <b>nothing was applied</b> — the ability is
     *         expected to end itself, as Unreal's is
     */
    public boolean commitAbility(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        AbilitySettings settings = spec.def().settings();
        if (isOnCooldown(settings) || !canAfford(settings, spec.level())) {
            return false;
        }
        applyCommitEffect(settings.cooldownEffect(), spec.level());
        applyCosts(settings, spec.level());
        AbilityActivation activation = activations.get(handle);
        if (activation != null) {
            activation.commitExecute();
        }
        notifyAbilityCommit(spec);
        return true;
    }

    /**
     * <b>Spends the cost, alone</b> — Unreal's {@code K2_CommitAbilityCost}
     * ({@code GameplayAbility.cpp:631–646, 1427–1438}): the last chance to find the body can no longer
     * pay, then the cost. What "the mana goes when the blow lands" is made of — the ability checked the
     * cost to start and spends it on the hit.
     *
     * <p>⚠️ {@code broadcastCommitEvent} tells the committed listeners <b>before</b> the check, so they
     * hear it even when the body could not pay — Unreal's order, kept.
     *
     * @return false when it could not pay, and then nothing was spent
     */
    public boolean commitAbilityCost(int handle, boolean broadcastCommitEvent) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (broadcastCommitEvent) {
            notifyAbilityCommit(spec);
        }
        AbilitySettings settings = spec.def().settings();
        if (!canAfford(settings, spec.level())) {
            return false;
        }
        applyCosts(settings, spec.level());
        return true;
    }

    /**
     * <b>Starts the cooldown, alone</b> — Unreal's {@code K2_CommitAbilityCooldown}
     * ({@code GameplayAbility.cpp:611–629, 1414–1425}); {@code force} starts it even when one is
     * already running. Listeners are told first, as for the cost.
     *
     * @return false when it was already cooling down and not forced
     */
    public boolean commitAbilityCooldown(int handle, boolean broadcastCommitEvent, boolean force) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (broadcastCommitEvent) {
            notifyAbilityCommit(spec);
        }
        AbilitySettings settings = spec.def().settings();
        if (!force && isOnCooldown(settings)) {
            return false;
        }
        applyCommitEffect(settings.cooldownEffect(), spec.level());
        return true;
    }

    /** Unreal's {@code K2_CheckAbilityCost}: whether the body could pay right now. */
    public boolean checkAbilityCost(int handle) {
        AbilitySpec spec = ability(handle);
        return spec != null && canAfford(spec.def().settings(), spec.level());
    }

    /** Unreal's {@code K2_CheckAbilityCooldown}: true when it is <b>not</b> cooling down. */
    public boolean checkAbilityCooldown(int handle) {
        AbilitySpec spec = ability(handle);
        return spec != null && !isOnCooldown(spec.def().settings());
    }

    /**
     * How long is left of something, and how long it was set for — Unreal's {@code TimeRemaining} and
     * {@code CooldownDuration} pair. {@code -1} for both when what matched never runs out.
     */
    public record EffectTime(float remaining, float duration) {
        public static final EffectTime NONE = new EffectTime(0f, 0f);
    }

    /**
     * <b>How long this ability's cooldown has left</b> — Unreal's {@code GetCooldownTimeRemainingAndDuration}
     * ({@code GameplayAbility.cpp:1181-1214}): the effects matching any tag the cooldown effect grants, and of
     * those the one with the most time left. {@link EffectTime#NONE} when it is not cooling down. On a client it
     * reads the copies it holds and its own predictions, so a cooldown bar moves the moment the ability commits.
     */
    public EffectTime cooldownTimeRemaining(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.def().settings().hasCooldown()) {
            return EffectTime.NONE;
        }
        EffectDef cooldown = resolveEffect(spec.def().settings().cooldownEffect());
        GameplayTagContainer tags = new GameplayTagContainer();
        if (cooldown != null) {
            for (var granted : EffectComponents.of(cooldown, EffectComponents.GrantTagsToTarget.class)) {
                tags.addAll(granted.tags());
            }
        }
        return tags.isEmpty() ? EffectTime.NONE : longestEffectTime(tags);
    }

    /**
     * Of the effects whose own or granted tags include any of {@code tags}, the one with the most time left —
     * Unreal's {@code GetActiveEffectsTimeRemainingAndDuration(MatchAnyOwningTags)} reduced as the cooldown query
     * reduces it. {@link EffectTime#NONE} when none match.
     */
    public EffectTime longestEffectTime(GameplayTagContainer tags) {
        EffectTime best = null;
        for (ActiveEffect effect : effects.list()) {
            if (!owningTags(effect).hasAny(tags)) {
                continue;
            }
            float remaining = effects.timeRemaining(effect);
            if (best == null || remaining > best.remaining()) {
                best = new EffectTime(remaining, remaining < 0f ? -1f : effect.durationSeconds());
            }
        }
        return best == null ? EffectTime.NONE : best;
    }

    /**
     * What Unreal calls an effect's owning tags: its asset tags and all it grants — the effect's and the ones its
     * application was given ({@code GetAllAssetTags} + {@code GetAllGrantedTags}, {@code GameplayEffect.cpp:6124-6125}).
     */
    private static GameplayTagContainer owningTags(ActiveEffect effect) {
        GameplayTagContainer owning = new GameplayTagContainer();
        owning.addAll(effect.spec().allAssetTags());
        owning.addAll(effect.spec().allGrantedTags());
        return owning;
    }

    /**
     * ⚠️ Every cost — the extras are not a special case, they are the same loop. An ability whose stamina
     * cost applied and whose charge cost did not would be paid for twice as often as it should be.
     */
    private void applyCosts(AbilitySettings settings, int level) {
        for (String ref : settings.allCosts()) {
            applyCommitEffect(ref, level);
        }
    }

    private final List<Consumer<AbilitySpec>> committedListeners = new ArrayList<>(0);

    /**
     * Hears every commit on this body — Unreal's {@code AbilityCommittedCallbacks}, broadcast by
     * {@code NotifyAbilityCommit}: a whole {@link #commitAbility}, or a partial one that asked to be told.
     */
    public Runnable onAbilityCommitted(Consumer<AbilitySpec> listener) {
        committedListeners.add(listener);
        return () -> committedListeners.remove(listener);
    }

    private void notifyAbilityCommit(AbilitySpec spec) {
        for (Consumer<AbilitySpec> listener : List.copyOf(committedListeners)) {
            listener.accept(spec);
        }
    }

    /** ⚠️ At the ability's level — see {@link #canAfford} for what a literal 1 here cost. */
    private void applyCommitEffect(String ref, int level) {
        if (ref.isEmpty()) {
            return;
        }
        EffectDef def = resolveEffect(ref);
        if (def != null) {
            applyEffectToSelf(def, level);
        }
    }

    /**
     * What an ability does to the others when it starts: cancels the ones it names and blocks the
     * ones it names from starting while it runs.
     */
    /**
     * @param starting the ability doing the cancelling, which must not cancel itself — Unreal's
     *                 {@code RequestingAbility} parameter to {@code ApplyAbilityBlockAndCancelTags}
     *                 ({@code GameplayAbility.cpp:999}). It used to be excluded by running this
     *                 before the ability counted as active, which stopped working when the active
     *                 flag had to move earlier (see {@link #tryActivateAbility}).
     */
    private void applyCancelAndBlock(AbilitySettings settings, @Nullable AbilitySpec starting) {
        if (!settings.cancelAbilitiesWithTag().isEmpty()) {
            cancelAbilitiesWithTags(settings.cancelAbilitiesWithTag(), starting);
        }
        blockedAbilityTags.addAll(settings.blockAbilitiesWithTag());
    }

    /**
     * Ends every <b>running</b> ability whose asset tags match — Unreal's
     * {@code CancelAbilities(WithTags)}.
     *
     * @return how many were cancelled
     */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags) {
        return cancelAbilitiesWithTags(tags, null);
    }

    /** The same, sparing {@code except} — the ability whose own cancel set this is. */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags, @Nullable AbilitySpec except) {
        if (tags == null || tags.isEmpty()) {
            return 0;
        }
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec != except && spec.isActive() && spec.def().settings().assetTags().hasAny(tags)
                    && endAbility(spec.handle(), true)) {
                cancelled++;
            }
        }
        return cancelled;
    }

    /**
     * ⚠️⚠️ <b>Rebuilt from what is running rather than counted down.</b> Two abilities that block the
     * same tag and end in either order would leave a counter wrong; asking "what does everything
     * still running block" cannot be wrong, and it is a walk of a list that is never long.
     */
    private void rebuildBlockedAbilityTags() {
        blockedAbilityTags.clear();
        for (AbilitySpec spec : abilities) {
            if (spec.isActive()) {
                blockedAbilityTags.addAll(spec.def().settings().blockAbilitiesWithTag());
            }
        }
    }

    /**
     * Ends a running ability — the outside's route in ({@code End Ability} named on another body,
     * a revoke, a cancel by tag). The graph's own {@code End Ability} goes through the activation.
     *
     * @return true if it was running
     */
    public boolean endAbility(int handle) {
        return endAbility(handle, false);
    }

    /**
     * @param cancelled whether something took it away rather than it finishing — what the graph's
     *                  {@code On End Ability} reads
     */
    public boolean endAbility(int handle, boolean cancelled) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.isActive()) {
            return false;
        }
        AbilityActivation activation = activations.get(handle);
        if (activation != null) {
            activation.end(cancelled);
        }
        finish(handle);
        return true;
    }

    /**
     * What the activation calls when its <b>own</b> graph ended it — the other direction of
     * {@link #endAbility}, and the reason the two are separate: the graph has already run its end
     * entries by then, and running them twice is what a single method would do.
     */
    void onActivationEnded(AbilityActivation activation) {
        // Unreal's ClearAbilityReplicatedDataCache in EndAbility: what was sent about this run goes with it
        abilityTargetDataMap.remove(new CacheKey(activation.spec().handle(), activation.activationKey()));
        finish(activation.spec().handle());
    }

    /**
     * Drops the activation, gives back what the ability was holding, and marks the grant ready
     * again. Safe to call twice.
     *
     * <p>⚠️ The owned tags come off <b>here</b> rather than in the activation, because they were put
     * on here — and because an ability that ends without an activation (one refused after its tags
     * went on, a grant revoked between the two) still has to give them back. Unreal removes them in
     * {@code EndAbility} for the same reason.
     */
    private void finish(int handle) {
        activations.remove(handle);
        AbilitySpec spec = ability(handle);
        // ⚠️⚠️⚠️ The guard that makes "safe to call twice" true, which it was not.
        //
        // Every end runs this TWICE: endAbility calls activation.end(…), which calls back through
        // onActivationEnded → finish, and then endAbility calls finish itself. Two of the three
        // things below are idempotent — dropping the activation and lowering the flag — and the
        // third is not: removeLooseTag takes a COUNT off, so an ability's owned tags came off twice
        // per end. With one holder the count container clamps at zero and nothing shows; with two
        // abilities holding the same tag, ending either one takes the other's away, and anything
        // gated on that tag opens while the ability that owns it is still running.
        if (spec == null || !spec.isActive()) {
            return;
        }
        for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {
            removeLooseTag(tag, 1, activationOwnedTagState());
        }
        spec.setActive(false);
        // after the flag is down, so what this ability blocked is not counted as still blocked
        rebuildBlockedAbilityTags();
        // a grant that was to go once it stopped running goes now — Unreal's NotifyAbilityEnded, the authority's alone
        // (AbilitySystemComponent_Abilities.cpp:1285-1291)
        if (spec.removeAfterActivation() && isAuthority()) {
            revokeAbility(handle);
        }
    }

    /** The activation running under a grant, or null when it is not running. */
    @Nullable
    public AbilityActivation activation(int handle) {
        return activations.get(handle);
    }

    /** Every attribute this body has, with its base and current values. */
    public AttributeContainer attributes() {
        return attributes;
    }

    /** Every effect currently on this body. */
    public ActiveEffects effects() {
        return effects;
    }

    // ---- what happens to effects, for whoever wants to hear (doc 33 §26) ----------------------

    /**
     * One application, as the ability system tells it — Unreal's {@code FOnGameplayEffectAppliedDelegate}
     * ({@code AbilitySystemComponent.h:120}): the other ability system, the spec, the handle.
     *
     * @param abilitySystem whose, besides this one — on {@link #onGameplayEffectAppliedToSelf} and the periodic
     *                      {@code OnSelf} the applier's (the effect's instigator's, null when it had none); on the
     *                      {@code ToTarget} pair the receiver's; on {@link #onActiveGameplayEffectAddedToSelf} this
     *                      one's own, as Unreal passes its {@code Owner}
     * @param activeHandle  the active effect's handle — {@code 0} for an instant one, which Unreal's invalid
     *                      {@code InstantExecutedHandle} is
     */
    public record EffectApplied(@Nullable AbilitySystemComponent abilitySystem, EffectSpec spec, int activeHandle) {

        /** The other ability system's body, or null. */
        @Nullable
        public Entity body() {
            return abilitySystem == null ? null : abilitySystem.hostEntity();
        }
    }

    /**
     * An application an immunity turned away — Unreal's {@code FImmunityBlockGE} ({@code AbilitySystemComponent.h:74}).
     *
     * @param blockedSpec what was turned away
     * @param immunity    the effect on this body that did it
     */
    public record ImmunityBlocked(EffectSpec blockedSpec, ActiveEffect immunity) {
    }

    private final transient MulticastDelegate<EffectApplied> appliedToSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> appliedToTarget = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> addedToSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> periodicOnSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> periodicOnTarget = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectRemovalInfo> anyRemoved = new MulticastDelegate<>();
    private final transient MulticastDelegate<ImmunityBlocked> immunityBlocked = new MulticastDelegate<>();

    /**
     * An effect was applied to this body — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}
     * ({@code AbilitySystemComponent.cpp:1170}): an instant one, a new lasting one, a stack onto one already here;
     * after the effects it brought with it. Where the application is made — the authority, or the client predicting
     * it — and never for a client's copy of the authority's, as Unreal's replication never calls it.
     *
     * <p>⚠️ Minecraft's own hits and heals are applications too — the vanilla bridge takes each through an effect
     * ({@link com.lowdragmc.entitystudio.core.effects.BuiltInEffects}), as every hit in an Unreal project is one — and
     * carry the asset tag {@code effect.vanilla.damage} or {@code effect.vanilla.healing} to be told apart by.
     */
    public MulticastDelegate<EffectApplied> onGameplayEffectAppliedToSelf() {
        return appliedToSelf;
    }

    /**
     * This body applied an effect to one — Unreal's {@code OnGameplayEffectAppliedDelegateToTarget}
     * ({@code AbilitySystemComponent.cpp:1173-1176}), told on the effect's instigator by the receiver: right after the
     * receiver's own {@link #onGameplayEffectAppliedToSelf}. Nothing when the context names no instigator with an
     * ability system on this side.
     */
    public MulticastDelegate<EffectApplied> onGameplayEffectAppliedToTarget() {
        return appliedToTarget;
    }

    /**
     * An effect's tags and modifiers went on this body — Unreal's {@code OnActiveGameplayEffectAddedDelegateToSelf}
     * ({@code GameplayEffect.cpp:4740}). ⚠️ What that means is narrower than its name: a lasting effect that arrives
     * awake, and <b>every time one wakes</b>; not a stack, not an effect that arrives dormant. Told on every copy,
     * a client's copy of the authority's included, which Unreal's {@code PostReplicatedAdd} goes through too.
     */
    public MulticastDelegate<EffectApplied> onActiveGameplayEffectAddedToSelf() {
        return addedToSelf;
    }

    /**
     * A periodic effect on this body executed — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf}
     * ({@code GameplayEffect.cpp:4788}). The authority's alone: nobody else runs a period.
     */
    public MulticastDelegate<EffectApplied> onPeriodicGameplayEffectExecuteOnSelf() {
        return periodicOnSelf;
    }

    /** And on its instigator — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnTarget} ({@code :4789-4792}). */
    public MulticastDelegate<EffectApplied> onPeriodicGameplayEffectExecuteOnTarget() {
        return periodicOnTarget;
    }

    /**
     * An effect came off this body — Unreal's {@code OnAnyGameplayEffectRemovedDelegate} ({@code GameplayEffect.cpp:4946}),
     * after its tags and modifiers are gone and after the effect's own {@code OnEffectRemoved}. On every copy.
     */
    public MulticastDelegate<EffectRemovalInfo> onAnyGameplayEffectRemoved() {
        return anyRemoved;
    }

    /**
     * An immunity on this body turned an application away — Unreal's {@code OnImmunityBlockGameplayEffectDelegate}.
     */
    public MulticastDelegate<ImmunityBlocked> onImmunityBlockGameplayEffect() {
        return immunityBlocked;
    }

    /**
     * What happens to the effect under {@code handle} — Unreal's {@code OnGameplayEffectRemoved_InfoDelegate},
     * {@code OnGameplayEffectStackChangeDelegate}, {@code OnGameplayEffectTimeChangeDelegate} and
     * {@code OnGameplayEffectInhibitionChangeDelegate} in one ({@code AbilitySystemComponent.cpp:680-708}); null when
     * no effect is on the body under it, as theirs is.
     */
    @Nullable
    public com.lowdragmc.entitystudio.core.effects.ActiveEffectEvents activeEffectEvents(int handle) {
        ActiveEffect effect = effects.byHandle(handle);
        return effect == null ? null : effect.events();
    }

    /** The ability system of the effect's instigator on this side, or null — Unreal's {@code GetInstigatorAbilitySystemComponent}. */
    @Nullable
    private AbilitySystemComponent instigatorOf(EffectSpec spec) {
        Entity instigator = spec.context().instigator(level());
        return instigator == null ? null : AbilitySystems.of(instigator);
    }

    /**
     * The container's half of the delegates above.
     *
     * <p>⚠️ Each tells a <b>copy</b> of the spec, as Unreal's tasks copy it before a script sees it
     * ({@code AbilityTask_WaitGameplayEffectApplied.cpp:102}): the spec an effect on this body is made of is its own,
     * and a script that went on to Add Granted Tag to what it was handed would change an effect already on — its tag
     * never held, and taken off another holder's count when the effect comes off.
     */
    private final class EffectEvents implements ActiveEffects.Listener {

        @Override
        public void applied(EffectSpec spec, int handle) {
            AbilitySystemComponent instigator = instigatorOf(spec);
            EffectSpec told = spec.copy();
            appliedToSelf.broadcast(new EffectApplied(instigator, told, handle));
            if (instigator != null) {
                instigator.appliedToTarget.broadcast(new EffectApplied(AbilitySystemComponent.this, told, handle));
            }
        }

        @Override
        public void added(ActiveEffect effect) {
            if (!addedToSelf.isEmpty()) {
                addedToSelf.broadcast(new EffectApplied(AbilitySystemComponent.this, effect.spec().copy(),
                        effect.handle()));
            }
        }

        @Override
        public void periodicExecuted(ActiveEffect effect) {
            AbilitySystemComponent instigator = instigatorOf(effect.spec());
            EffectSpec told = effect.spec().copy();
            periodicOnSelf.broadcast(new EffectApplied(instigator, told, effect.handle()));
            if (instigator != null) {
                instigator.periodicOnTarget.broadcast(new EffectApplied(AbilitySystemComponent.this, told,
                        effect.handle()));
            }
        }

        @Override
        public void removed(ActiveEffect effect, EffectRemovalInfo info) {
            anyRemoved.broadcast(info);
        }

        @Override
        public void immunityBlocked(EffectSpec blocked, ActiveEffect immunity) {
            AbilitySystemComponent.this.immunityBlocked.broadcast(new ImmunityBlocked(blocked, immunity));
        }

        /**
         * A server's copy plays nothing and sends what its clients cannot see for themselves; every other copy plays it
         * — Unreal's {@code InvokeGameplayCueEvent} and its multicasts ({@code AbilitySystemComponent.cpp:1442-1491},
         * {@code :1652-1658}).
         */
        @Override
        public void gameplayCue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
            if (!GameplayCueManager.playsOn(owner())) {
                if (sent) {
                    sendCue(spec, event, modified);
                } else if (replicationMode != EffectReplicationMode.FULL) {
                    // the clients not sent the effect list hear its cues as cues — Unreal's
                    // AddGameplayCue_MinimalReplication (GameplayEffect.cpp:4714-4723, :5030-5037)
                    minimalCue(spec, event, modified);
                }
                return;
            }
            if (sent && cuePredictionKey != 0) {
                // what the server will send back for this prediction, which this copy has played already
                forgetStalePredictedCues();
                predictedCues.add(new PredictedCue(spec.def().id(), cuePredictionKey, event, gameTick()));
            }
            playCue(spec.def(), spec.level(), spec.context(), event, modified);
        }
    }

    // ---- cues (doc 33 §29) ----

    /** The key the application in hand is made under, on the server — what its sent cues carry. */
    private PredictionKey cueApplyingKey = PredictionKey.NONE;
    /** The key the prediction in hand is made under, on a client — 0 outside one. */
    private int cuePredictionKey;

    /** A cue this client played in a prediction, which the server's copy of the same will not play again. */
    private record PredictedCue(String effect, int key, GameplayCueEvent event, long tick) {
    }

    private final transient List<PredictedCue> predictedCues = new ArrayList<>(0);
    /** How long a predicted cue waits for the server's: the round trip, with room. */
    private static final long PREDICTED_CUE_TICKS = 100L;

    /** Each of the effect's cues, once — Unreal's loop over {@code Spec.Def->GameplayCues}. */
    private void playCue(EffectDef def, int level, EffectContext context, GameplayCueEvent event,
                         Map<String, Float> modified) {
        for (EffectCue cue : def.cues()) {
            GameplayCueManager.handle(owner(), cue.tags(), event, GameplayCueParameters.of(cue, level, context, modified));
        }
    }

    /** One of this body's own cues, played here — Unreal's {@code InvokeGameplayCueEvent(Tag, Event, Parameters)}. */
    private void playCue(GameplayTag tag, GameplayCueEvent event, GameplayCueParameters parameters) {
        GameplayCueManager.handle(owner(), tag, event, parameters);
    }

    /**
     * Holds a cue tag on this copy alone — what each copy counts for itself: an effect's cue tags while it is awake, a
     * cue played on one copy only ({@link GameplayCueManager#addNonReplicated}). Unreal's {@code UpdateTagMap(…, None)}.
     */
    public void addLocalCueTag(GameplayTag tag) {
        addLooseTag(tag, 1, TagReplicationState.NONE);
    }

    public void removeLocalCueTag(GameplayTag tag) {
        removeLooseTag(tag, 1, TagReplicationState.NONE);
    }

    @Override
    public void addCueTag(GameplayTag tag) {
        addLocalCueTag(tag);
    }

    @Override
    public void removeCueTag(GameplayTag tag) {
        removeLocalCueTag(tag);
    }

    // ---- cues on their own: Unreal's ActiveGameplayCues / MinimalReplicationGameplayCues ----

    /**
     * One cue put on by itself — Unreal's {@code FActiveGameplayCue} ({@code GameplayCueInterface.h}): the tag, the key
     * it went on under and what it was told, filed under an id of the authority's.
     */
    private record HeldCue(int id, GameplayTag tag, PredictionKey key, GameplayCueParameters parameters) {
    }

    /** A client's copy of one, by the authority's id — and whether this client predicted it off already. */
    private static final class CopiedCue {
        final GameplayTag tag;
        final GameplayCueParameters parameters;
        /** The owner's copy ignores the minimal list's: it plays its own, from the effects it is sent. */
        final boolean ignored;
        boolean predictivelyRemoved;

        CopiedCue(GameplayTag tag, GameplayCueParameters parameters, boolean ignored) {
            this.tag = tag;
            this.parameters = parameters;
            this.ignored = ignored;
        }
    }

    /** The cues put on by themselves, on the authority — Unreal's {@code ActiveGameplayCues}, sent to everybody. */
    private final List<HeldCue> heldCues = new ArrayList<>(0);
    /**
     * The effects' cues under Mixed and Minimal, on the authority — Unreal's {@code MinimalReplicationGameplayCues}
     * ({@code COND_SkipOwner}, {@code AbilitySystemComponent.cpp:1872}): the owner's copy plays its own from the effects
     * it is sent, so it ignores these.
     */
    private final List<HeldCue> minimalCues = new ArrayList<>(0);
    private int nextCueId = 1;
    private final Map<Integer, CopiedCue> copiedHeldCues = new HashMap<>();
    private final Map<Integer, CopiedCue> copiedMinimalCues = new HashMap<>();

    /**
     * Plays a cue's execution — Unreal's {@code ExecuteGameplayCue} ({@code AbilitySystemComponent.cpp:1516-1526}): the
     * authority sends it to everybody; a client plays it only as a prediction, under the key in force.
     */
    public void executeGameplayCue(@Nullable GameplayTag gameplayCueTag, @Nullable EffectContext effectContext) {
        executeGameplayCue(gameplayCueTag, GameplayCueParameters.of(effectContext));
    }

    /** {@link #executeGameplayCue(GameplayTag, EffectContext)} with the parameters given. */
    public void executeGameplayCue(@Nullable GameplayTag gameplayCueTag, @Nullable GameplayCueParameters parameters) {
        if (gameplayCueTag == null || !gameplayCueTag.isValid()) {
            return;
        }
        GameplayCueParameters told = parameters == null ? GameplayCueParameters.NONE : parameters;
        if (isAuthority()) {
            // Unreal's FlushPendingCues (GameplayCueManager.cpp:1519-1555): the authority multicasts
            sendTagCue(gameplayCueTag, GameplayCueEvent.EXECUTED, told, scopedPredictionKey, false);
        } else if (scopedPredictionKey.isLocalClientKey()) {
            playCue(gameplayCueTag, GameplayCueEvent.EXECUTED, told);
        }
    }

    /**
     * Puts a cue on by itself, until {@link #removeGameplayCue} — Unreal's {@code AddGameplayCue}
     * ({@code AbilitySystemComponent.cpp:1555-1620}): the authority holds it and sends it to everybody (On Active now,
     * While Active to whoever comes into view later); a client holds it as a prediction, taken back when its key
     * resolves.
     */
    public void addGameplayCue(@Nullable GameplayTag gameplayCueTag, @Nullable EffectContext effectContext) {
        addGameplayCue(gameplayCueTag, GameplayCueParameters.of(effectContext == null || effectContext == EffectContext.NONE
                ? scriptEffectContext(null) : effectContext));
    }

    /** {@link #addGameplayCue(GameplayTag, EffectContext)} with the parameters given. */
    public void addGameplayCue(@Nullable GameplayTag gameplayCueTag, @Nullable GameplayCueParameters parameters) {
        if (gameplayCueTag == null || !gameplayCueTag.isValid()) {
            return;
        }
        GameplayCueParameters told = parameters == null ? GameplayCueParameters.NONE : parameters;
        if (isAuthority()) {
            boolean wasHeld = holdsCue(heldCues, gameplayCueTag);
            heldCues.add(new HeldCue(nextCueId++, gameplayCueTag, scopedPredictionKey, told));
            addLocalCueTag(gameplayCueTag);
            markStateDirty();
            // a server key under Mixed is dropped, as Unreal's is (:1585-1590) — it would trip the owner's absorption
            PredictionKey key = replicationMode == EffectReplicationMode.MIXED && scopedPredictionKey.isServerInitiated()
                    ? PredictionKey.NONE : scopedPredictionKey;
            sendTagCue(gameplayCueTag, GameplayCueEvent.ON_ACTIVE, told, key, false);
            if (!wasHeld && GameplayCueManager.playsOn(owner())) {
                playCue(gameplayCueTag, GameplayCueEvent.WHILE_ACTIVE, told);
            }
        } else if (scopedPredictionKey.isLocalClientKey()) {
            // Unreal's PredictiveAdd (GameplayCueInterface.cpp:433-442) and OnPredictiveGameplayCueCatchup
            // (AbilitySystemComponent.cpp:2003-2013): held until the key resolves, Removed then if nothing else holds it
            addLocalCueTag(gameplayCueTag);
            PredictionKeyDelegates.newRejectOrCaughtUpDelegate(scopedPredictionKey.current(), () -> {
                removeLocalCueTag(gameplayCueTag);
                if (!hasTag(gameplayCueTag)) {
                    playCue(gameplayCueTag, GameplayCueEvent.REMOVED, told);
                }
            });
            playCue(gameplayCueTag, GameplayCueEvent.ON_ACTIVE, told);
            playCue(gameplayCueTag, GameplayCueEvent.WHILE_ACTIVE, told);
        }
    }

    /**
     * Takes off every cue put on by itself under this tag — Unreal's {@code RemoveGameplayCue}
     * ({@code AbilitySystemComponent.cpp:1627-1637}): on the authority, for everybody; on a client, a prediction of the
     * first one's removal.
     */
    public void removeGameplayCue(@Nullable GameplayTag gameplayCueTag) {
        if (gameplayCueTag == null || !gameplayCueTag.isValid()) {
            return;
        }
        if (isAuthority()) {
            removeHeld(heldCues, gameplayCueTag, true, true);
        } else if (scopedPredictionKey.isLocalClientKey()) {
            // Unreal's PredictiveRemove (GameplayCueInterface.cpp:408-431): the first copy not already taken back
            for (CopiedCue copy : copiedHeldCues.values()) {
                if (copy.tag.equals(gameplayCueTag) && !copy.predictivelyRemoved) {
                    copy.predictivelyRemoved = true;
                    removeLocalCueTag(gameplayCueTag);
                    playCue(gameplayCueTag, GameplayCueEvent.REMOVED, copy.parameters);
                    return;
                }
            }
        }
    }

    /**
     * Takes off every cue put on by itself — Unreal's {@code RemoveAllGameplayCues}, over the list this copy has: the
     * authority's own, or a client's copy of it (each a predicted removal). The effects' cues stay.
     */
    public void removeAllGameplayCues() {
        List<GameplayTag> tags = new ArrayList<>();
        if (isAuthority()) {
            heldCues.forEach(held -> tags.add(held.tag()));
        } else {
            copiedHeldCues.values().forEach(copy -> tags.add(copy.tag));
        }
        tags.forEach(this::removeGameplayCue);
    }

    /**
     * Whether a cue is on this body — Unreal's {@code IsGameplayCueActive}: an effect's or one put on by itself, by tag.
     *
     * @param gameplayCueTag the cue
     * @return whether the body holds it
     */
    @ScriptCallable(pure = true, category = "es_gameplay_cue")
    public boolean isGameplayCueActive(GameplayTag gameplayCueTag) {
        return hasTag(gameplayCueTag);
    }

    private static boolean holdsCue(List<HeldCue> held, GameplayTag tag) {
        for (HeldCue cue : held) {
            if (cue.tag().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Unreal's {@code FActiveGameplayCueContainer::RemoveCue} ({@code GameplayCueInterface.cpp:336-391}).
     *
     * @param all every entry of the tag, as Unreal's always does; otherwise the last one only
     */
    private void removeHeld(List<HeldCue> held, GameplayTag tag, boolean countTag, boolean all) {
        boolean removed = false;
        for (int i = held.size() - 1; i >= 0; i--) {
            HeldCue cue = held.get(i);
            if (!cue.tag().equals(tag)) {
                continue;
            }
            held.remove(i);
            removed = true;
            if (countTag) {
                removeLocalCueTag(tag);
            }
            if (GameplayCueManager.playsOn(owner())) {
                playCue(tag, GameplayCueEvent.REMOVED, cue.parameters());
            }
            if (!all) {
                break;
            }
        }
        if (removed) {
            markStateDirty();
        }
    }

    /**
     * An effect's cue going on or off, for the clients not sent the effect list — Unreal's
     * {@code AddGameplayCue_MinimalReplication} / {@code RemoveGameplayCue_MinimalReplication}. The tag is already
     * counted here by the effect itself, so the list does not count it again.
     */
    private void minimalCue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified) {
        if (event != GameplayCueEvent.ON_ACTIVE && event != GameplayCueEvent.REMOVED) {
            return;   // While Active comes with the list; an execution is sent anyway
        }
        for (EffectCue cue : spec.def().cues()) {
            GameplayCueParameters told = GameplayCueParameters.of(cue, spec.level(), spec.context(), modified);
            for (GameplayTag tag : cue.tags()) {
                if (event == GameplayCueEvent.ON_ACTIVE) {
                    minimalCues.add(new HeldCue(nextCueId++, tag, PredictionKey.NONE, told));
                    markStateDirty();
                    sendTagCue(tag, GameplayCueEvent.ON_ACTIVE, told, PredictionKey.NONE, true);
                } else {
                    // ⚠️ One entry for the one effect coming off. Unreal's takes off every entry of the tag
                    // (RemoveGameplayCue_MinimalReplication → RemoveCue), so of two effects playing one cue the first to
                    // come off takes it off everybody but the owner
                    removeHeld(minimalCues, tag, false, false);
                }
            }
        }
    }

    /**
     * A cue of this body's own, to everyone who sees it — Unreal's {@code NetMulticast_InvokeGameplayCueExecuted_WithParams}
     * and {@code …Added_WithParams}. A tree with no body in a world has nobody to send to, and plays it itself.
     *
     * @param minimal one of the minimal list's, which the owner's copy under Mixed skips
     */
    private void sendTagCue(GameplayTag tag, GameplayCueEvent event, GameplayCueParameters parameters,
                            PredictionKey key, boolean minimal) {
        if (GameplayCueManager.playsOn(owner())) {
            playCue(tag, event, parameters);
            return;
        }
        Entity host = hostEntity();
        rpc(MULTICAST_TAG_CUE, tag.name(), event.ordinal(), parameters.write(host == null ? null : host.level()),
                key.current(), key.isServerInitiated(), minimal);
    }

    private void multicastTagCue(String tagName, int event, CompoundTag payload, PredictionKey key, boolean minimal) {
        GameplayTag tag = GameplayTag.tryOf(tagName);
        if (isAuthority() || tag == null || !tag.isValid() || event < 0 || event >= GameplayCueEvent.values().length) {
            return;
        }
        boolean owner = isOwnerCopy();
        // the copy that predicted it played it already — Unreal's IsLocalClientKey, true only for the predicting
        // connection's copy (FPredictionKey::NetSerialize)
        if (owner && key.isLocalClientKey()) {
            return;
        }
        // the owner under Mixed plays the effects' cues from the effects it is sent (:1710-1716)
        if (minimal && owner && replicationMode != EffectReplicationMode.FULL) {
            return;
        }
        playCue(tag, GameplayCueEvent.values()[event], GameplayCueParameters.read(payload, level(), owner()));
    }

    private void writeHeldCues(ESStateOut out) {
        writeCueList(out, heldCues);
    }

    private void writeMinimalCues(ESStateOut out) {
        writeCueList(out, replicationMode == EffectReplicationMode.FULL ? List.of() : minimalCues);
    }

    private void writeCueList(ESStateOut out, List<HeldCue> held) {
        out.varInt(held.size());
        Entity host = hostEntity();
        for (HeldCue cue : held) {
            out.varInt(cue.id());
            TagWire.write(out, cue.tag());
            out.varInt(cue.key().current());
            out.bool(cue.key().isServerInitiated());
            byte[] bytes = nbtBytes(cue.parameters().write(host == null ? null : host.level()));
            out.bytes(bytes, 0, bytes.length);
        }
    }

    private void readHeldCues(ESStateIn in) {
        readCueList(in, copiedHeldCues, false);
    }

    private void readMinimalCues(ESStateIn in) {
        readCueList(in, copiedMinimalCues, isOwnerCopy() && replicationMode != EffectReplicationMode.FULL);
    }

    /**
     * Takes the authority's list: a new one is held and heard While Active, one gone is let go and heard Removed —
     * Unreal's {@code FActiveGameplayCue::PostReplicatedAdd} / {@code PreReplicatedRemove}
     * ({@code GameplayCueInterface.cpp:257-304}).
     */
    private void readCueList(ESStateIn in, Map<Integer, CopiedCue> copies, boolean ignored) {
        int count = in.varInt();
        Map<Integer, CopiedCue> kept = new HashMap<>(Math.max(1, count));
        boolean owner = isOwnerCopy();
        for (int i = 0; i < count; i++) {
            int id = in.varInt();
            GameplayTag tag = TagWire.read(in);
            PredictionKey key = new PredictionKey(in.varInt(), 0, in.bool());
            byte[] bytes = in.bytes();
            CopiedCue copy = copies.remove(id);
            if (copy == null) {
                copy = new CopiedCue(tag, GameplayCueParameters.read(nbtOf(bytes), level(), owner()), ignored);
                if (!copy.ignored && tag.isValid()) {
                    addLocalCueTag(tag);
                    if (!(owner && key.isLocalClientKey())) {
                        playCue(tag, GameplayCueEvent.WHILE_ACTIVE, copy.parameters);
                    }
                }
            }
            kept.put(id, copy);
        }
        for (CopiedCue gone : copies.values()) {
            // "We don't check the PredictionKey here like we do in PostReplicatedAdd" (:272-273)
            if (!gone.ignored && !gone.predictivelyRemoved && gone.tag.isValid()) {
                removeLocalCueTag(gone.tag);
                playCue(gone.tag, GameplayCueEvent.REMOVED, gone.parameters);
            }
        }
        copies.clear();
        copies.putAll(kept);
    }

    private static byte[] nbtBytes(CompoundTag tag) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static CompoundTag nbtOf(byte[] bytes) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            return NbtIo.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * To everyone who sees the body — Unreal's {@code NetMulticast_InvokeGameplayCueExecuted_FromSpec} and
     * {@code …AddedAndWhileActive_FromSpec}: the effect by name, its level, its context and what it did, under the key
     * it was applied with.
     */
    private void sendCue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified) {
        CompoundTag payload = new CompoundTag();
        Entity host = hostEntity();
        payload.put("context", GameplayEventWire.writeContext(spec.context(), host == null ? null : host.level()));
        CompoundTag did = new CompoundTag();
        modified.forEach(did::putFloat);
        payload.put("modified", did);
        PredictionKey key = cueApplyingKey;
        rpc(MULTICAST_GAMEPLAY_CUE, spec.def().id(), spec.level(), event.ordinal(), payload, key.current(),
                key.isServerInitiated());
    }

    private void multicastGameplayCue(String effect, int level, int event, CompoundTag payload, PredictionKey key) {
        if (isAuthority() || event < 0 || event >= GameplayCueEvent.values().length) {
            return;   // the server runs its own multicast too, and plays nothing
        }
        GameplayCueEvent what = GameplayCueEvent.values()[event];
        if (key.current() != 0 && !key.isServerInitiated() && takePredictedCue(effect, key.current(), what)) {
            return;   // played already, as it was predicted — Unreal's IsLocalClientKey check
        }
        EffectDef def = resolveEffect(effect);
        if (def == null) {
            return;
        }
        net.minecraft.world.level.Level world = level();
        EffectContext context = world == null ? EffectContext.NONE
                : GameplayEventWire.readContext(payload.getCompound("context"), world);
        CompoundTag did = payload.getCompound("modified");
        Map<String, Float> modified = new HashMap<>();
        for (String attribute : did.getAllKeys()) {
            modified.put(attribute, did.getFloat(attribute));
        }
        playCue(def, level, context, what, modified);
    }

    /** ⚠️ Pruned on both ends: a prediction the server refused is never sent back, and must not be kept for ever. */
    private void forgetStalePredictedCues() {
        long now = gameTick();
        predictedCues.removeIf(cue -> now - cue.tick() > PREDICTED_CUE_TICKS);
    }

    private boolean takePredictedCue(String effect, int key, GameplayCueEvent event) {
        forgetStalePredictedCues();
        for (java.util.Iterator<PredictedCue> it = predictedCues.iterator(); it.hasNext(); ) {
            PredictedCue cue = it.next();
            if (cue.key() == key && cue.event() == event && cue.effect().equals(effect)) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    /**
     * ⚠️⚠️ <b>Both sides tick, and a client's copies only decide whether they are inhibited.</b> A client
     * running the clock would expire its own copy of a buff a fraction before or after the server did,
     * and every difference between the two would show as a number that flickers. The client's list is
     * what the authority last told it.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        super.updateTick(deltaSeconds);
        if (effects.tick(deltaSeconds) && isAuthority()) {
            // ⚠️ A periodic effect moves a base value with nobody calling anything on this
            // component, so this is the only announcement a damage-over-time ever gets.
            markStateDirty();
        }
        if (!isAuthority()) {
            // ⚠️ A client that stops owning the body (a rider who dismounts, under Mixed) is sent none of the owner's
            // fields again — not even that their effects ended — so its copies of them go now. Unreal leaves them.
            boolean owner = isOwnerCopy();
            if (wasOwnerCopy && !owner) {
                ownerMirrored.values().forEach(effects::removeMirror);
                ownerMirrored.clear();
            }
            wasOwnerCopy = owner;
        }
        // ⚠️ Retried here because there is no event for "the body is in a world now". A component
        // built before its entity exists — which is every prefab assembled in code — has nothing to
        // bridge to at onLoaded, and the symptom of giving up there is an attribute takeover that
        // works in the editor's preview and silently does nothing in the game.
        if (!attributeBridgeInstalled) {
            attributeBridgeInstalled = VanillaAttributeBridge.install(this);
        } else if (isAuthority() && hostEntity() instanceof LivingEntity living) {
            VanillaAttributeBridge.reconcileVitals(this, living);
        }
    }

    /**
     * Applies an effect to this body, at a level, from a context.
     *
     * <p>⚠️ <b>Authority only</b> — see {@link #applyEffectToSelf(EffectDef)}.
     *
     * @return the active effect's handle, {@code 0} for an instant one, {@code -1} when refused
     */
    public int applyEffect(EffectSpec spec, int sourceId) {
        return applyEffect(spec, sourceId, predictionKeyForNewAction());
    }

    /**
     * The same, predicted under {@code key} on a client — Unreal's {@code ApplyGameplayEffectSpecToSelf(Spec,
     * PredictionKey)}: the applier's key, which is this body's own window when it applies to itself and the
     * caster's when an ability predicts an effect on somebody else ({@code HasNetworkAuthorityToApplyGameplayEffect}:
     * the authority, or a key more may be predicted under). What a prediction makes is taken back when the key
     * resolves — caught up, because the server's own answer has arrived, or rejected, because it never will.
     */
    public int applyEffect(EffectSpec spec, int sourceId, PredictionKey key) {
        if (!isAuthority()) {
            // ⚠️ Not under a key the server has already answered: nothing would ever take the prediction back
            return key.isValidForMorePrediction() && !isAcknowledged(key.current())
                    ? predictEffect(spec, sourceId, key.current()) : -1;
        }
        PredictionKey outerKey = cueApplyingKey;
        cueApplyingKey = key == null ? PredictionKey.NONE : key;
        int handle;
        try {
            handle = effects.apply(spec, sourceId);
        } finally {
            cueApplyingKey = outerKey;
        }
        // ⚠️ Refused or not: a refusal can come after the components acted (another effect removed, an
        // overflow applied), and the list the clients hold is what that left
        markStateDirty();
        return handle;
    }

    private int predictEffect(EffectSpec spec, int sourceId, int key) {
        int outerKey = cuePredictionKey;
        cuePredictionKey = key;
        try {
            return predictEffectUnder(spec, sourceId, key);
        } finally {
            cuePredictionKey = outerKey;
        }
    }

    private int predictEffectUnder(EffectSpec spec, int sourceId, int key) {
        return effects.applyPredicted(spec, sourceId, new ActiveEffects.PredictionSink() {
            @Override
            public void added(ActiveEffect effect) {
                // "Make sure we remove predicted effects when they are caught up or rejected" (GameplayEffect.cpp:4519-4533)
                PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> effects.remove(effect.handle()));
            }

            @Override
            public void stacked(ActiveEffect effect, int stacks) {
                // ⚠️ Once: a rejection is broadcast and then caught up as well (clientActivateAbilityFailed), and
                // taking the stacks off twice would take off one the prediction did not add
                java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
                PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> {
                    if (done.compareAndSet(false, true)) {
                        effects.unpredictStacks(effect, stacks);
                    }
                });
            }
        });
    }

    /** Takes an effect off by handle. */
    public boolean removeEffect(int handle) {
        if (!isAuthority()) {
            return false;
        }
        boolean removed = effects.remove(handle);
        if (removed) {
            markStateDirty();
        }
        return removed;
    }

    // ---- what a component acts through (EffectComponent.EffectTarget) ------------------------

    // ⚠️ ownedTags() is already what this component answers — the union of its local and replicated
    // tags — so EffectTarget's is satisfied by the method that was already here.

    @Override
    public void addTag(GameplayTag tag, int count) {
        addLooseTag(tag, count, effectGrantedTagState());
    }

    @Override
    public void removeTag(GameplayTag tag, int count) {
        removeLooseTag(tag, count, effectGrantedTagState());
    }

    /**
     * How a tag an effect grants is told — Unreal's {@code GESimOnlyTags} ({@code GameplayEffect.cpp:4658-4664}):
     * under Full nobody is told, since every client re-derives it from the effect list; under Mixed and Minimal the
     * clients that are not sent the list are told it is held.
     */
    private TagReplicationState effectGrantedTagState() {
        return replicationMode == EffectReplicationMode.FULL ? TagReplicationState.NONE
                : TagReplicationState.SIMULATED_TAG_ONLY;
    }

    public EffectReplicationMode replicationMode() {
        return replicationMode;
    }

    /**
     * Unreal's {@code SetReplicationMode}. Set it on both copies alike — Unreal's projects set it in the
     * constructor. Changed while effects are on the body, the tags they grant are filed under the new mode's state
     * at once, so the clients that stop being sent the effects are told the tags instead (and the other way
     * round); Unreal leaves them where they were filed.
     */
    public void setReplicationMode(@Nullable EffectReplicationMode mode) {
        EffectReplicationMode next = mode == null ? EffectReplicationMode.FULL : mode;
        if (next == replicationMode) {
            return;
        }
        TagReplicationState was = effectGrantedTagState();
        replicationMode = next;
        TagReplicationState now = effectGrantedTagState();
        if (was != now && isAuthority()) {
            for (ActiveEffect effect : effects.list()) {
                if (effect.isMirror() || effect.isInhibited()) {
                    continue;   // a dormant effect holds none of its tags
                }
                for (var granted : EffectComponents.of(effect.def(), EffectComponents.GrantTagsToTarget.class)) {
                    for (GameplayTag tag : granted.tags()) {
                        // added before it is taken, so nobody sees the tag go for a moment
                        addLooseTag(tag, 1, now);
                        removeLooseTag(tag, 1, was);
                    }
                }
                // and the ones this application granted on top (EffectSpec.dynamicGrantedTags), held the same way
                for (GameplayTag tag : effect.spec().dynamicGrantedTags()) {
                    addLooseTag(tag, 1, now);
                    removeLooseTag(tag, 1, was);
                }
            }
        }
        markStateDirty();
    }

    /** Unreal's {@code ShouldReplicateActivationOwnedTags} ({@code GameplayAbility.cpp:990}). */
    private static TagReplicationState activationOwnedTagState() {
        return AbilitySystemSettings.replicateActivationOwnedTags ? TagReplicationState.COUNT_TO_OWNER
                : TagReplicationState.NONE;
    }

    @Override
    public boolean apply(EffectSpec spec) {
        return applyEffect(spec, 0) >= 0;
    }

    @Override
    public int removeMatching(GameplayTagQuery query, @Nullable String sparedId) {
        return removeEffectsMatching(query, sparedId);
    }

    /**
     * Takes off every effect whose asset tags match {@code query} — a cure, a dispel. Unreal's
     * {@code RemoveActiveEffects(Query)}; authority only, as every removal is.
     */
    public int removeEffectsMatching(GameplayTagQuery query) {
        return removeEffectsMatching(query, null);
    }

    /** As {@link #removeEffectsMatching(GameplayTagQuery)}, sparing every instance of the effect {@code sparedId}. */
    public int removeEffectsMatching(GameplayTagQuery query, @Nullable String sparedId) {
        if (!isAuthority()) {
            return 0;
        }
        int removed = effects.removeMatching(query, sparedId);
        if (removed > 0) {
            markStateDirty();
        }
        return removed;
    }

    /**
     * Seconds until the effect under {@code handle} runs out — Unreal's
     * {@code GetActiveGameplayEffectRemainingDuration}; -1 for one that never does, 0 for no such effect. On a
     * client it counts from when the authority started the clock.
     */
    public float effectTimeRemaining(int handle) {
        ActiveEffect effect = effects.byHandle(handle);
        return effect == null ? 0f : effects.timeRemaining(effect);
    }

    /**
     * How long the effect under {@code handle} was set to last when its clock last started — Unreal's
     * {@code GetActiveGameplayEffectTotalDuration}; -1 for one that never runs out, 0 for no such effect.
     */
    public float effectDuration(int handle) {
        ActiveEffect effect = effects.byHandle(handle);
        if (effect == null) {
            return 0f;
        }
        return effect.def().duration() == EffectDuration.HAS_DURATION ? effect.durationSeconds() : -1f;
    }

    @Override
    public int cancelAbilities(GameplayTagContainer tags) {
        if (tags == null || tags.isEmpty()) {
            return 0;
        }
        // ⚠️⚠️⚠️ Two bugs lived in this loop and they hid each other.
        //
        // ① It matched the ability's **id read as a tag** — "until M4 gives an ability its own asset
        //    tags", said a comment M4 then made obsolete. A tag segment is [a-z0-9_-]+, so a COLON
        //    is illegal: `GameplayTag.tryOf("es:swing")` is null for every namespaced id, which is
        //    every real one. The component could not match anything, ever, and said nothing.
        // ② It called the one-argument `endAbility`, i.e. cancelled = false, while the sibling
        //    `cancelAbilitiesWithTags` below passes true. Even the local is called `cancelled`.
        //
        // ⇒ Asset tags, like the sibling, and a cancellation, like the sibling. What ② cost is the
        // whole point of the distinction: a stun lands mid-cast, the cast's On End Ability fires
        // with wasCancelled = false, and the graph plays its follow-through as though it had
        // finished — releasing the projectile it was charging.
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.isActive() && spec.def().settings().assetTags().hasAny(tags)
                    && endAbility(spec.handle(), true)) {
                cancelled++;
            }
        }
        return cancelled;
    }

    /**
     * What the effects on this body stop from starting, counted — Unreal keeps these in the same
     * {@code BlockedAbilityTags} as an ability's Block Abilities With Tag ({@code AbilitySystemComponent_Abilities.cpp:1454-1462});
     * here they sit beside {@link #blockedAbilityTags}, which is rebuilt from what runs, and every gate asks both.
     */
    private final GameplayTagCountContainer effectBlockedAbilityTags = new GameplayTagCountContainer();

    @Override
    public void blockAbilitiesWithTags(GameplayTagContainer tags, boolean block) {
        effectBlockedAbilityTags.updateCounts(tags, block ? 1 : -1);
    }

    @Override
    public int grantAbilityFromEffect(String abilityRef, int level, int inputId, ActiveEffect source) {
        AbilityDef def = abilityRef == null || abilityRef.isEmpty() ? null : resolveAbility(abilityRef);
        if (def == null) {
            ESRpc.warnOnce("effect-grants-missing:" + source.def().id() + ":" + abilityRef,
                    "the effect '{}' grants '{}', which is not an ability", source.def().id(), abilityRef);
            return 0;
        }
        int handle = grantAbility(def, level, inputId);
        AbilitySpec spec = ability(handle);
        if (spec != null) {
            spec.setGameplayEffectHandle(source.handle());
        }
        return handle;
    }

    @Override
    public List<Integer> abilitiesGrantedBy(String abilityRef, ActiveEffect source) {
        List<Integer> handles = new ArrayList<>(1);
        String wanted = AbilityDef.idOf(abilityRef);
        for (AbilitySpec spec : abilities) {
            if (spec.gameplayEffectHandle() == source.handle() && spec.def().id().equals(wanted)) {
                handles.add(spec.handle());
            }
        }
        return handles;
    }

    /**
     * Takes the grant under {@code handle} away once it is no longer running — Unreal's {@code SetRemoveAbilityOnEnd}
     * ({@code AbilitySystemComponent_Abilities.cpp:420-434}): at once when it is not running, otherwise when it ends,
     * and meanwhile it is not started again. The server's, as every grant is.
     */
    @Override
    public void setRemoveAbilityOnEnd(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !isAuthority()) {
            return;
        }
        if (spec.isActive()) {
            spec.setRemoveAfterActivation(true);
        } else {
            revokeAbility(handle);
        }
    }

    /** The vanilla effects the effects on this body hold — see {@link VanillaMobEffectHolds}. */
    private final VanillaMobEffectHolds vanillaMobEffects = new VanillaMobEffectHolds(this::hostEntity);

    @Override
    public void addVanillaMobEffect(String effectId, int amplifier, @Nullable ActiveEffect source) {
        vanillaMobEffects.add(effectId, amplifier, source);
    }

    @Override
    public void removeVanillaMobEffect(String effectId, int amplifier, ActiveEffect source) {
        vanillaMobEffects.remove(effectId, amplifier, source);
    }

    /** What the effects on this body hold of vanilla's — what an entity loading back asks before it tidies up. */
    VanillaMobEffectHolds vanillaMobEffects() {
        return vanillaMobEffects;
    }

    @Override
    public boolean hasAuthority() {
        return isAuthority();
    }

    @Override
    public float random() {
        return RANDOM.nextFloat();
    }

    @Override
    public List<ActiveEffect> active() {
        return effects.list();
    }

    @Override
    @Nullable
    public net.minecraft.world.level.Level level() {
        return super.level();
    }

    // ---- health, where Minecraft owns it ------------------------------------------------------

    /**
     * <b>Damage this body</b> — through Minecraft, when Minecraft is what has the health.
     *
     * <p>⚠️⚠️⚠️ <b>Until M3b this wrote {@code es:health} and nothing else</b>, which meant the whole
     * effect layer moved a number that was <i>not</i> the player's health: no death, no death
     * message, no aggro, no armour, no absorption, no invulnerability frames, no enchantments — and
     * a creative player took it anyway. The gameplay example's "20 → 19 → 18 → 17" was a private
     * counter.
     *
     * <p>So for a {@link LivingEntity} the number goes into {@code hurt()} with the attacker's
     * damage source ({@link EsDamage#effectSource}), and {@code es:health} becomes a <b>mirror</b> of what
     * Minecraft decided — which may be less than asked for, or nothing at all. That is the answer
     * being correct, not the hit being lost.
     *
     * <p>Anything else — a {@code StudioEntity}, a body in a test — keeps the old behaviour, because
     * for those {@code es:health} <i>is</i> the health.
     */
    @Override
    public void damage(float amount, EffectSpec spec) {
        Entity host = hostEntity();
        if (!(host instanceof LivingEntity living) || living.level() == null) {
            EffectComponent.EffectTarget.super.damage(amount, spec);
            return;
        }
        // ⚠️⚠️⚠️ <b>Past the melee cooldown.</b> Minecraft gives ten ticks of invulnerability after a
        // hit so a sword cannot be spammed — and that is vanilla's rate limit for vanilla's melee.
        // A gameplay effect already has its own: an ability's cooldown, an effect's period, an
        // attack window's re-hit time. Leaving vanilla's on top means a poison ticking faster than
        // twice a second is <b>silently</b> eaten, and "half my ticks did nothing" is the worst kind
        // of bug to be handed. Measured, not assumed: with it on, the ability tests reported
        // {@code took=false iframes=18} on every hit after the first.
        //
        // ⚠️ doc 33 §4.7 names this: zeroing the timer is this project's answer in place of a
        // {@code bypassCooldown} flag, and it is what the {@code Apply Damage} node already does.
        living.invulnerableTime = 0;
        // ⚠️⚠️⚠️ <b>This number is final.</b> An execution already read the attacker, the victim and
        // their armour and said what the hit is worth; the incoming-damage bridge must let it
        // through rather than working it out a second time off a body that would subtract armour
        // again. The source says so itself (computed), and it carries the effect, its origin and —
        // when a hit on this body applied it — that hit, so a receiving graph can tell an authored
        // effect's bite from a creeper and read which part it landed on.
        EsDamage.deal(living, amount, EsDamage.effectSource(living, spec, null));
        mirrorVanillaHealth(living);
    }

    /** The same, upwards — {@code heal()} so regeneration events and mods see it. */
    @Override
    public void heal(float amount, EffectSpec spec) {
        Entity host = hostEntity();
        if (!(host instanceof LivingEntity living)) {
            EffectComponent.EffectTarget.super.heal(amount, spec);
            return;
        }
        computedHeal = true;
        try {
            living.heal(amount);
        } finally {
            computedHeal = false;
        }
        mirrorVanillaHealth(living);
    }

    /**
     * <b>Writing {@code es:health} writes the health bar.</b>
     *
     * <p>⚠️⚠️⚠️ Without this a plain {@code es:health} modifier is a <b>no-op on every living
     * body</b>: it sets a number that {@link VanillaAttributeBridge#reconcileVitals} brings back in
     * line with Minecraft on the next tick. Silently, and only on the bodies anyone cares about.
     *
     * <p>⚠️ {@code setHealth} and not {@code hurt}: see {@link EffectComponent.EffectTarget#writeBase}.
     * Changing the number and being hit are different events, and only the second one has an
     * attacker.
     */
    @Override
    public void writeBase(String attributeId, float value) {
        if (AttributeSets.HEALTH.equals(attributeId) && hostEntity() instanceof LivingEntity living) {
            living.setHealth(value);
            mirrorVanillaHealth(living);
            return;
        }
        EffectComponent.EffectTarget.super.writeBase(attributeId, value);
    }

    // ---- taking Minecraft's damage sequence over (doc 33 §18) ---------------------------------

    /** The same for healing, where there is no source object to be identified by. */
    private boolean computedHeal;

    /**
     * <b>The author has said what this hit's shove is</b>, so Minecraft's own must stand aside.
     *
     * <p>⚠️⚠️ Set while one execution's meta pass is running and put down by
     * {@link #finishMetaPass()}. It has to span the damage rather than being consumed by it, because
     * the knockback vanilla applies is applied <i>inside</i> {@code hurt()} — there is no moment
     * between "we asked for damage" and "vanilla shoved them" to intervene in.
     */
    private boolean authoredKnockback;

    /**
     * @return whether {@code source} carries a number some effect pipeline has already worked out — this
     *         component's or any other's: the marker is on the source ({@link EsDamage#isComputed}), not on
     *         who is delivering it. The incoming pipeline must then let it through untouched, because the
     *         number on it is already the answer.
     */
    public boolean isOwnComputedHit(DamageSource source) {
        // ⚠️ One marker for the whole project, and it is on the source itself — see EsDamageSource.
        return EsDamage.isComputed(source);
    }

    /** @return whether this component is in the middle of delivering a heal it already worked out */
    public boolean isOwnComputedHeal() {
        return computedHeal;
    }

    /**
     * @return whether an effect has said what this hit's knockback is, in which case Minecraft's own
     *         must not also happen — see {@code AttributeSets#KNOCKBACK}
     */
    public boolean hasAuthoredKnockback() {
        return authoredKnockback;
    }

    @Override
    public void knockback(float amount, EffectSpec spec) {
        if (!(hostEntity() instanceof LivingEntity living) || living.level() == null) {
            return;
        }
        // ⚠️⚠️ Ours goes through FIRST and the refusal is raised after it — the refusal is a flag on
        // this component and the knockback event cannot tell whose call it is answering, so raising
        // it first would make the body refuse the very shove the author asked for. Measured, not
        // reasoned: it read as zero knockback for an effect that asked for 1.2.
        if (amount > 0f) {
            Entity from = spec == null ? null : spec.context().instigator(living.level());
            double dx = from == null ? 0d : from.getX() - living.getX();
            double dz = from == null ? 0d : from.getZ() - living.getZ();
            living.knockback(amount, dx, dz);
        }
        // ⚠️ Up for the rest of the pass: the damage that follows goes through hurt(), which shoves
        // again, and that one has to be refused.
        authoredKnockback = true;
    }

    @Override
    public void finishMetaPass() {
        authoredKnockback = false;
    }

    /**
     * <b>What an incoming hit is worth</b>, according to this body's own effect.
     *
     * <p>⚠️ Run with a {@linkplain ActiveEffects#applyInto sink}: Minecraft is already inside
     * {@code hurt()}, so the effect does everything except move the health, and the number comes
     * back here to be handed to the {@code DamageContainer}.
     *
     * @param raw what Minecraft says the hit is worth before this body has had a say
     * @return what it is worth after; {@code raw} unchanged when there is no usable effect
     */
    public float incomingDamage(@Nullable Entity attacker, float raw) {
        return runIncoming(incomingDamageEffect.ref(), BuiltInEffects.incomingDamage(), AttributeSets.DAMAGE,
                com.lowdragmc.entitystudio.core.effects.DamageExecution.DAMAGE_CALLER,
                attacker, raw, true);
    }

    /**
     * What an incoming heal is worth — {@link #incomingDamage}'s twin, run the same way through the
     * same machinery so that an author writes one kind of thing.
     */
    public float incomingHealing(float raw) {
        return runIncoming(incomingHealingEffect.ref(), BuiltInEffects.incomingHealing(), AttributeSets.HEALING,
                com.lowdragmc.entitystudio.core.effects.IncomingHealingExecution.HEALING_CALLER,
                null, raw, false);
    }

    /**
     * One pass of "Minecraft handed us a number, what is it worth here".
     *
     * @param damage whether the sink's damage or its healing is the answer — the other one is
     *               subtracted, so an incoming-damage effect that also heals nets out, which is
     *               what a lifesteal-on-block effect means
     */
    private float runIncoming(String ref, EffectDef builtIn, String meta, GameplayTag caller,
                              @Nullable Entity attacker, float raw, boolean damage) {
        EffectDef def = ref.isBlank() ? builtIn : resolveEffect(ref);
        if (def == null) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("incoming-effect-" + ref,
                    "[es] no effect asset called '%s' — this body's incoming %s is Minecraft's", ref, meta);
            return raw;
        }
        if (!BuiltInEffects.produces(def, meta)) {
            // ⚠️ Said once and the number left alone, rather than silently becoming zero: an effect
            // with no such output is almost always a mistake, and "everything stopped hurting me"
            // with no message is the worst way to find out.
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("incoming-effect-mute-" + def.id(),
                    "[es] '%s' is this body's incoming effect but writes no %s — "
                            + "leaving the number as Minecraft worked it out", def.id(), meta);
            return raw;
        }
        AbilitySystemComponent from = AbilitySystems.of(attacker);
        EffectSpec spec = new EffectSpec(def, 1,
                EffectContext.from(attacker, attacker),
                from == null ? null : from.attributes())
                // ⚠️ THIS body's library, unusually — an incoming hit's effect is configured on the
                // victim ({@link #incomingDamageEffect}), so the victim is the applier here.
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(from == null ? null : from.ownedTags())
                .setByCaller(caller, raw);
        float[] result = {0f};
        effects.applyInto(spec, attacker == null ? 0 : attacker.getId(), new ActiveEffects.MetaSink() {
            @Override
            public void damage(float amount, EffectSpec ignored) {
                result[0] += damage ? amount : -amount;
            }

            @Override
            public void heal(float amount, EffectSpec ignored) {
                result[0] += damage ? -amount : amount;
            }
        });
        markStateDirty();
        return Math.max(0f, result[0]);
    }

    /** {@link #mirrorVanillaHealth} from outside, once Minecraft has finished with a hit. */
    public void mirrorVanillaHealthNow() {
        if (hostEntity() instanceof LivingEntity living) {
            mirrorVanillaHealth(living);
        }
    }

    /** The tag a body carries once it is dead, when {@code DEATH_CLEANUP} is taken over. */
    public static final String DEAD_TAG = "state.dead";

    /**
     * <b>The teardown when this body dies</b> — every running ability cancelled, every effect gone,
     * {@value #DEAD_TAG} granted.
     *
     * <p>⚠️ Cancelled rather than completed: an ability interrupted by its owner dying did not
     * finish, and an {@code On End} that could not tell the difference would play the follow-through
     * of a swing that never landed.
     *
     * <p>⚠️⚠️ Abilities before effects. An ability's {@code On End} may well remove an effect or
     * read an attribute, and doing it the other way round hands it a body that has already been
     * emptied — the same ordering Unreal's own death handling uses.
     */
    public void onDied() {
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.isActive()) {
                endAbility(spec.handle(), true);
            }
        }
        effects.clear();
        addReplicatedTag(GameplayTag.of(DEAD_TAG));
        markStateDirty();
    }

    /**
     * Copies Minecraft's health onto ours.
     *
     * <p>⚠️ <b>One direction only.</b> For a {@code LivingEntity} vanilla is the truth and this is a
     * view of it; a two-way binding would have to decide which side wins every time they disagree,
     * and they disagree constantly — regeneration, food, potions, {@code /heal}, another mod.
     *
     * <p>⚠️⚠️ <b>Health and not max health here.</b> The ceiling is the other bridge's job
     * ({@link VanillaAttributeBridge#reconcileVitals}), which knows whether we are pushing a
     * modifier onto Minecraft's max health and therefore which part of it is Minecraft's own. Doing
     * it in this method — on every hit, from the whole value — folds our own contribution back in.
     */
    private void mirrorVanillaHealth(LivingEntity living) {
        if (attributes.has(AttributeSets.HEALTH) && attributes.base(AttributeSets.HEALTH) != living.getHealth()) {
            attributes.setBase(AttributeSets.HEALTH, living.getHealth());
        }
    }

    /** The entity this body hangs off, or null before it is in a world. */
    @Nullable
    public Entity hostEntity() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        return tree == null ? null : tree.host();
    }

    /** What gameplay reads — the base seen through every modifier currently on it. */
    public float attribute(String id) {
        return attributes.current(id);
    }

    /**
     * Puts {@code effect} on this body.
     *
     * <p>⚠️ <b>The authority's, or a client's prediction.</b> An attribute is the authority's answer and
     * arrives at every other copy over the wire; a client applies only inside a prediction window, and what
     * it applies there is taken back when the window's key resolves — see
     * {@link #applyEffect(EffectSpec, int, PredictionKey)}. Outside one a client applies nothing, which is
     * Unreal's commit after a latent action: it answers true and changes nothing.
     *
     * @return true if it applied
     */
    public boolean applyEffectToSelf(EffectDef effect) {
        return applyEffectToSelf(effect, 1);
    }

    /**
     * The same, at a level.
     *
     * <p>⚠️ A level is not decoration: every {@code SCALABLE_FLOAT} magnitude with a curve reads it,
     * which is how one cost asset serves a rank-1 and a rank-5 ability. The one-argument form is
     * level 1 because that is what a caller with no ability in hand means; a caller that has one
     * must pass it.
     */
    public boolean applyEffectToSelf(EffectDef effect, int level) {
        return applyEffectToSelf(effect, level, 1);
    }

    /**
     * The same, worth {@code stacks} stacks — Unreal's {@code ApplyGameplayEffectToOwner}'s third
     * argument.
     *
     * <p>⚠️ One application of three stacks, <b>not</b> three applications: the stacking policies
     * are asked once. See {@link EffectSpec#withStacks}.
     */
    public boolean applyEffectToSelf(EffectDef effect, int level, int stacks) {
        return effect != null && applyEffect(makeOutgoingSpec(effect, level, EffectContext.NONE)
                .withStacks(stacks), 0) >= 0;
    }

    /**
     * <b>A spec of {@code effect} from this body</b>, to be filled in and then applied — Unreal's
     * {@code UAbilitySystemComponent::MakeOutgoingSpec}: this body is the source (its numbers, and its
     * library for whatever the effect names in turn), at {@code level}, from {@code context}.
     *
     * <p>What a number only the caller knows goes into first — {@link EffectSpec#setByCaller}, Unreal's
     * {@code AssignTagSetByCallerMagnitude} — and what {@link #applyEffect(EffectSpec, int, PredictionKey)}
     * then puts on whoever it is for.
     */
    public EffectSpec makeOutgoingSpec(EffectDef effect, int level, @Nullable EffectContext context) {
        return new EffectSpec(effect, level, context == null ? EffectContext.NONE : context, attributes)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags());
    }

    // ---- effects, from a script (doc 47): the body the call is made on is the SOURCE ----
    //
    // ⚠️⚠️ As Unreal's ApplyGameplayEffectToTarget: the component the function is called on applies the effect — its
    // numbers, its library — and the target is who receives it. "Damage scales with the attacker's attack power" reads
    // the source's number, so a call that took the receiver for the sender would quietly read the victim's stats.
    // Unwired, the call is the script's own body's, as every one of these was.

    /**
     * Puts an effect on this body, from this body, at a level — Unreal's {@code ApplyGameplayEffectToSelf}. The effect
     * is named by its library reference and read through this body's library.
     *
     * <p>⚠️ Applying is the authority's, as an attribute is the server's answer: on a client it goes on only as a
     * prediction, inside an ability's prediction window, and otherwise does nothing and says so once.
     *
     * @param gameplayEffectClass the effect
     * @param level               the effect's level — what every scalable magnitude in it reads
     * @param stacks              how many stacks this one application is worth; not the same as applying it that many
     *                            times, which asks its stacking rules that many times
     * @return the active effect's handle — what Remove Active Gameplay Effect takes; 0 for an instant one that applied
     *         and left nothing behind, -1 when it did not apply
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectToSelf(ScriptContext context,
                                         @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
                                         @ScriptPin(defaultValue = "1") int level,
                                         @ScriptPin(defaultValue = "1") int stacks) {
        return applyFromScript(context, gameplayEffectClass, this, level, stacks, "Apply Gameplay Effect To Self");
    }

    /**
     * Puts an effect on another body, from this one, at a level — Unreal's {@code ApplyGameplayEffectToTarget}.
     * Unwired, the target is the body the hit this run answers struck — what an On Hit is about; with no hit and no
     * target nothing is applied, as Unreal's does nothing without one.
     *
     * <p>⚠️ Applying is the authority's — see Apply Gameplay Effect To Self. A body with no Ability System component
     * takes nothing, and that is said once.
     *
     * @param gameplayEffectClass the effect
     * @param targetEntity        who receives it
     * @param level               the effect's level — what every scalable magnitude in it reads
     * @param stacks              how many stacks this one application is worth
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectToTarget(ScriptContext context,
                                           @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
                                           @Nullable Entity targetEntity, @ScriptPin(defaultValue = "1") int level,
                                           @ScriptPin(defaultValue = "1") int stacks) {
        AbilitySystemComponent receiver = receiverOf(context, targetEntity, "Apply Gameplay Effect To Target");
        return receiver == null ? -1
                : applyFromScript(context, gameplayEffectClass, receiver, level, stacks, "Apply Gameplay Effect To Target");
    }

    /**
     * Puts one effect on every body in a list, from this body — what an area attack is made of: wire an overlap's, a
     * trace's or a sweep's bodies straight in. Each body gets its own context. A body with no Ability System component
     * takes it too, as a single hit reaches one. Unreal applies to a list through target data: Ability Target Data From
     * Actor Array, then an ability's Apply Gameplay Effect To Target.
     *
     * <p>⚠️ Every body in the list, this one too, as Unreal's: the overlap and trace functions leave it out with Ignore
     * Self, and a list that names it on purpose means it. The server's — or the owning client's inside an ability's
     * prediction window, which predicts it as Unreal's {@code ApplyGameplayEffectSpecToTarget} does; anywhere else a
     * client applies nothing.
     *
     * @param gameplayEffectClass the effect
     * @param targets             the bodies
     * @param level               the effect's level
     * @param stacks              how many stacks each body takes at once
     * @return how many bodies took it
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectToTargets(ScriptContext context,
                                            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
                                            List<Entity> targets, @ScriptPin(defaultValue = "1") int level,
                                            @ScriptPin(defaultValue = "1") int stacks) {
        if (targets.isEmpty() || gameplayEffectClass == null || gameplayEffectClass.isEmpty()) {
            return 0;
        }
        // through THIS body's library: the reference was typed into a graph on this prefab, so the asset is its
        EffectDef effect = GameplayAssets.get(ESAssetKinds.EFFECT, this, gameplayEffectClass);
        if (effect == null) {
            ESRpc.warnOnce("apply-to-targets-missing:" + gameplayEffectClass,
                    "Apply Gameplay Effect To Targets found no effect at '{}'", gameplayEffectClass);
            return 0;
        }
        return applyEffectToTargets(TargetDataHandle.fromActors(targets, false), effect, level, stacks,
                scriptEffectContext(context), null);
    }

    /**
     * A spec of an effect from this body, to be filled in before it is applied — Unreal's {@code MakeOutgoingSpec}:
     * Assign Tag Set By Caller Magnitude, then Apply Gameplay Effect Spec To Target. This body is its source: its
     * numbers, its library, the ability the run is inside and the hit it is answering.
     *
     * @param gameplayEffectClass the effect
     * @param level               the effect's level
     * @return the spec; nothing when the effect is not in the library
     */
    @Nullable
    @ScriptCallable(name = "makeOutgoingSpec", pure = true, category = "es_effects")
    public EffectSpec makeOutgoingSpecFromScript(ScriptContext context,
                                                 @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID)
                                                 String gameplayEffectClass,
                                                 @ScriptPin(defaultValue = "1") int level) {
        if (gameplayEffectClass == null || gameplayEffectClass.isEmpty()) {
            return null;
        }
        EffectDef def = GameplayAssets.get(ESAssetKinds.EFFECT, this, gameplayEffectClass);
        if (def == null) {
            ESRpc.warnOnce("make-spec-missing:" + gameplayEffectClass,
                    "Make Outgoing Spec names '{}', which is not an effect in the library", gameplayEffectClass);
            return null;
        }
        return makeOutgoingSpec(def, level, scriptEffectContext(context));
    }

    /**
     * Puts on this body a spec Make Outgoing Spec made — Unreal's {@code ApplyGameplayEffectSpecToSelf}. The authority
     * rule is Apply Gameplay Effect To Self's.
     *
     * @param specHandle the spec
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectSpecToSelf(ScriptContext context, @Nullable EffectSpec specHandle) {
        return specHandle == null ? -1 : applySpecFromScript(context, specHandle, this, "Apply Gameplay Effect Spec To Self");
    }

    /**
     * Puts on another body a spec Make Outgoing Spec made — Unreal's {@code ApplyGameplayEffectSpecToTarget}. Unwired,
     * the target is the body the hit this run answers struck, else nobody — as Apply Gameplay Effect To Target's.
     *
     * @param specHandle   the spec
     * @param targetEntity who receives it
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectSpecToTarget(ScriptContext context, @Nullable EffectSpec specHandle,
                                               @Nullable Entity targetEntity) {
        AbilitySystemComponent receiver = specHandle == null ? null
                : receiverOf(context, targetEntity, "Apply Gameplay Effect Spec To Target");
        return receiver == null ? -1
                : applySpecFromScript(context, specHandle, receiver, "Apply Gameplay Effect Spec To Target");
    }

    /**
     * Takes one active effect off by the handle an apply gave back — Unreal's {@code RemoveActiveGameplayEffect}. By
     * handle, as that is the only form that can mean this one: two copies of one asset from two casters are two
     * active effects.
     *
     * @param handle the active effect
     * @return whether there was one with that handle to take off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public boolean removeActiveGameplayEffect(int handle) {
        return handle > 0 && removeEffect(handle);
    }

    /**
     * Takes off every active effect whose asset tags match a query — what a cure is made of. Asked of the effect's own
     * asset tags, not of what it grants the body: "cure poison" is about which effects are poisons. Unreal's
     * {@code RemoveActiveEffects} with an asset tag query.
     *
     * @param query the query
     * @return how many came off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY, keywords = "cure")
    public int removeActiveEffectsMatchingQuery(GameplayTagQuery query) {
        return removeEffectsMatching(query);
    }

    /**
     * How many stacks of an effect the body carries — Unreal's {@code GetGameplayEffectCount}, and the "has it?"
     * question too: compare it to zero. A client knows only what the server told it: every client under Full, the
     * owner under Mixed, nobody under Minimal.
     *
     * @param sourceGameplayEffect the effect
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public int getGameplayEffectCount(@ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String sourceGameplayEffect) {
        return sourceGameplayEffect == null || sourceGameplayEffect.isEmpty() ? 0 : effectStacks(sourceGameplayEffect);
    }

    /**
     * How long an active effect has left, in seconds — Unreal's {@code GetActiveGameplayEffectRemainingDuration}. -1
     * for one that never runs out, 0 for no such effect. A handle is this copy's own: a client's predicted one is gone
     * once the server's answer arrives under a handle of its own.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectRemainingDuration(int activeHandle) {
        return effectTimeRemaining(activeHandle);
    }

    /**
     * How long an active effect lasts in all, in seconds — Unreal's {@code GetActiveGameplayEffectTotalDuration}. -1
     * for one that never runs out, 0 for no such effect.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectTotalDuration(int activeHandle) {
        return effectDuration(activeHandle);
    }

    /**
     * The number gameplay reads off one of the body's attributes: its base seen through every modifier on it — Unreal's
     * {@code GetFloatAttribute}. 0 for an attribute the body has not got. A client reads what the server sent.
     *
     * @param attribute the attribute, {@code es:health} style
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public float getFloatAttribute(AttributeRef attribute) {
        return attribute == null ? 0f : attributes.current(attribute.id());
    }

    /**
     * An attribute's base — what permanent changes have left it at, before any modifier: Unreal's
     * {@code GetFloatAttributeBase}.
     *
     * @param attribute the attribute, {@code es:health} style
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public float getFloatAttributeBase(AttributeRef attribute) {
        return attribute == null ? 0f : attributes.base(attribute.id());
    }

    /**
     * Who an effect a script sends lands on: the entity named, else the body the hit this run answers struck, else
     * nobody. A body named that has no ability system is nobody too — quietly applying to the sender because the target
     * cannot take it, or is gone, is the worst of the wrong answers.
     */
    @Nullable
    private AbilitySystemComponent receiverOf(@Nullable ScriptContext context, @Nullable Entity named, String what) {
        if (named == null) {
            com.lowdragmc.entitystudio.runtime.combat.Hit hit = context == null ? null
                    : context.extra(com.lowdragmc.entitystudio.runtime.combat.Hit.class);
            named = hit == null ? null : hit.target();
        }
        if (named == null) {
            // ⚠️ nobody, as Unreal's with no target (AbilitySystemComponent.cpp:611-615) — not this body: a target
            // variable that emptied when its body died must not turn the effect on the one sending it
            ESRpc.warnOnce("apply-effect-no-target:" + what, "{} had no target, and no hit this run answers — nothing "
                    + "was applied; Apply Gameplay Effect To Self is the one for this body", what);
            return null;
        }
        AbilitySystemComponent system = AbilitySystems.of(named);
        if (system == null) {
            ESRpc.warnOnce("apply-effect-victim-no-asc:" + named.getType(),
                    "{} was aimed at a {}, which carries no Ability System component; it has no attributes to change",
                    what, named.getType());
        }
        return system;
    }

    /** One effect from this body onto {@code receiver} — the reference read through this body's library. */
    private int applyFromScript(ScriptContext context, @Nullable String ref, AbilitySystemComponent receiver, int level,
                                int stacks, String what) {
        if (ref == null || ref.isEmpty()) {
            return -1;
        }
        // ⚠️⚠️ Through the SOURCE's library, not the receiver's: the receiver may be a mob from another mod with no
        // library at all, and "who did I hit" must not decide whether the attack exists
        EffectDef def = GameplayAssets.get(ESAssetKinds.EFFECT, this, ref);
        if (def == null) {
            ESRpc.warnOnce("apply-effect-missing:" + ref, "{} names '{}', which is not an effect in the library",
                    what, ref);
            return -1;
        }
        EffectSpec spec = new EffectSpec(def, level, scriptEffectContext(context), attributes)
                // the library it came out of travels with it, so what this one names is looked up where it was
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags())
                .withStacks(stacks);
        return applySpecFromScript(context, spec, receiver, what);
    }

    private int applySpecFromScript(ScriptContext context, EffectSpec spec, AbilitySystemComponent receiver,
                                    String what) {
        // the applier's window: its own key on itself, and on somebody else only when the project predicts effects on
        // targets (Unreal's ApplyGameplayEffectToOwner / ...ToTarget)
        PredictionKey key = receiver == this ? predictionKeyForNewAction() : targetPredictionKey();
        if (!receiver.isAuthority() && !key.isValidForMorePrediction()) {
            // said once, not swallowed — but not for an ability's client run, whose server run applies it
            if (!AbilityActivation.isClientRun(context)) {
                ESRpc.warnOnce("apply-effect-client:" + what, "{} ran on a client outside a prediction window and did "
                        + "nothing: attributes are the server's. Gate the graph on Has Authority.", what);
            }
            return -1;
        }
        Entity body = scriptBody();
        return receiver.applyEffect(spec, body == null ? 0 : body.getId(), key);
    }

    /**
     * Where an effect a script applies came from — Unreal's {@code MakeEffectContext}: this body as instigator and
     * causer, the ability the run is inside (read off the run's activation, so it is right across a wait) and the hit
     * it is answering.
     */
    public EffectContext scriptEffectContext(@Nullable ScriptContext context) {
        Entity body = scriptBody();
        EffectContext made = EffectContext.from(body, body);
        if (context != null && context.latent() instanceof AbilityActivation running) {
            made = made.withAbility(running.spec().def().id(), running.level());
        }
        com.lowdragmc.entitystudio.runtime.combat.Hit hit = context == null ? null
                : context.extra(com.lowdragmc.entitystudio.runtime.combat.Hit.class);
        return hit == null ? made : made.withHit(hit);
    }

    /** The world entity this component's prefab is mounted on, or null when it is not on one. */
    @Nullable
    private Entity scriptBody() {
        PrefabInstance tree = owner() == null ? null : owner().tree();
        ESEntityRuntime runtime = tree == null ? null : tree.entity();
        return runtime == null ? null : runtime.entity();
    }

    /**
     * <b>Puts one effect on everything the aim names</b> — Unreal's
     * {@code FGameplayAbilityTargetData::ApplyGameplayEffectSpec}, and what makes an area attack a
     * thing an author writes once (doc 33 §28).
     *
     * <p><b>This body is the source</b>, every time: an effect that scales with the attacker's
     * numbers reads them from here, not from whoever receives it. That is the same rule
     * {@code Apply Effect} states and the M2/M3a bug it exists to make unwritable — "who you hit
     * decides whether your attack exists".
     *
     * <p>⚠️ <b>Authority only</b>, like every other way of applying one. Attributes are the
     * server's, so an area attack resolved on a client would be a different set of numbers on two
     * machines with nothing saying so.
     *
     * <p>⚠️⚠️ A body among the targets with <b>no ability system</b> still takes it, through
     * {@code PlainBodyTarget} — exactly as a single hit reaches one. Almost nothing a character
     * fights in Minecraft has an ability system, and an area attack that only worked against other
     * authored characters would be a feature that looks broken the first time anybody uses it on a
     * crowd of zombies.
     *
     * <p>⚠️⚠️ <b>Each body gets its own context</b> — Unreal's {@code ApplyGameplayEffectSpec}
     * ({@code GameplayAbilityTargetTypes.cpp:31–66}) duplicates the context per target and writes that
     * entry's target data onto it ({@link TargetData#addTo}), "because otherwise the targeting info gets
     * accumulated and things take damage multiple times". A sweep that met three bodies is three entries,
     * so each body's calculation reads the part <i>it</i> was hit in.
     *
     * <p>⚠️ <b>The caster is not skipped.</b> It used to be, which Unreal does not do: leaving yourself
     * out is {@code Filter Target Data} with {@code No Self}, and every query here already leaves out
     * the body asking. A caster that is in the list on purpose — a heal that includes yourself — is hit.
     *
     * @return how many bodies it was applied to
     */
    public int applyEffectToTargets(TargetDataHandle targets, EffectDef effect, int level) {
        return applyEffectToTargets(targets, effect, level, 1);
    }

    /** The same, each application worth {@code stacks} stacks — Unreal's {@code ApplyGameplayEffectToTarget}. */
    public int applyEffectToTargets(TargetDataHandle targets, EffectDef effect, int level, int stacks) {
        return applyEffectToTargets(targets, effect, level, stacks,
                EffectContext.from(hostEntity(), hostEntity()), null);
    }

    /**
     * The same from a context the caller made — the ability's, carrying its id and level — each
     * application's handle added to {@code handles} when given. Unreal's
     * {@code K2_ApplyGameplayEffectSpecToTarget} answers them the same way.
     *
     * <p>⚠️ A body with no ability system still takes it (see above) but has no handle to give back, so
     * {@code handles} can be shorter than the count.
     */
    public int applyEffectToTargets(TargetDataHandle targets, EffectDef effect, int level, int stacks,
                                    EffectContext context, @Nullable List<Integer> handles) {
        // Unreal's ApplyGameplayEffectSpecToTarget: the server, or a client predicting under this body's window
        PredictionKey key = targetPredictionKey();
        if (targets == null || targets.isEmpty() || effect == null
                || !isAuthority() && !key.isValidForMorePrediction()) {
            return 0;
        }
        int applied = 0;
        int sourceId = hostEntity() == null ? 0 : hostEntity().getId();
        for (TargetData entry : targets.entries()) {
            for (Entity actor : entry.actors()) {
                // ⚠️ One spec PER TARGET, not one shared between them: a spec carries the magnitudes it
                // was captured with and the set-by-caller values it was given, and an effect that
                // snapshots the victim's armour would otherwise read the first victim's for all of them.
                EffectSpec spec = new EffectSpec(effect, level, entry.addTo(context, false), attributes)
                        .fromLibrary(this::resolveEffect, this::calculation)
                        .captureSourceTags(ownedTags())
                        .withStacks(stacks);
                AbilitySystemComponent victim = AbilitySystems.of(actor);
                if (victim != null) {
                    int handle = victim.applyEffect(spec, sourceId, key);
                    if (handle >= 0) {
                        applied++;
                        if (handles != null) {
                            handles.add(handle);
                        }
                    }
                    continue;
                }
                var plain = com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget.of(actor, hostEntity());
                // ⚠️ The answer, not the attempt: this count is the node's output, and an author reading
                // "3" off an effect that landed on nobody has been told the opposite of what happened.
                // A body with no ability system has nothing a client could predict into.
                if (plain != null && isAuthority() && plain.apply(spec, sourceId)) {
                    applied++;
                }
            }
        }
        return applied;
    }

    // ---- the network half (doc 41 §17.10): which copy runs an ability, and how the two agree ----

    static final String SERVER_TRY_ACTIVATE = "server_try_activate";
    static final String CLIENT_TRY_ACTIVATE = "client_try_activate";
    static final String CLIENT_ACTIVATE_SUCCEED = "client_activate_succeed";
    static final String CLIENT_ACTIVATE_FAILED = "client_activate_failed";
    static final String SERVER_END_ABILITY = "server_end_ability";
    static final String SERVER_CANCEL_ABILITY = "server_cancel_ability";
    static final String SERVER_SET_INPUT_PRESSED = "server_set_input_pressed";
    static final String SERVER_SET_INPUT_RELEASED = "server_set_input_released";
    static final String CLIENT_END_ABILITY = "client_end_ability";
    static final String CLIENT_CANCEL_ABILITY = "client_cancel_ability";

    /** How many acknowledgements the owner's client is shown at once — Unreal's {@code KeyRingBufferSize}. */
    public static final int KEY_RING = 32;
    /**
     * How far behind the key just acknowledged a pending one may be before it is given up on —
     * Unreal's {@code AbilitySystem.PredictionKey.MaxStaleKeysBeforeAck}: the ring times four local
     * players ({@code GameplayPrediction.cpp:21–22}).
     */
    public static final int MAX_STALE_KEYS = KEY_RING * 4;

    /** What everything done right now is filed under — Unreal's {@code ScopedPredictionKey}. */
    private PredictionKey scopedPredictionKey = PredictionKey.NONE;
    /**
     * The owner-only acknowledgement ring — Unreal's {@code ReplicatedPredictionKeyMap}: on the server
     * the last key acknowledged in each slot, on the owner's client the last one read there.
     */
    private final int[] acknowledgedKeys = new int[KEY_RING];

    /**
     * An activation the server told this client about before the grant it names arrived — Unreal's
     * {@code FPendingAbilityInfo}.
     *
     * @param partiallyActivated whether it was a confirmation ({@code ClientActivateAbilitySucceed}) rather
     *                           than a request to start it ({@code ClientTryActivateAbility})
     */
    private record PendingActivation(int handle, PredictionKey key, @Nullable GameplayEventData event,
                                     boolean partiallyActivated) {
    }

    private final List<PendingActivation> pendingServerActivatedAbilities = new ArrayList<>(0);

    public PredictionKey scopedPredictionKey() {
        return scopedPredictionKey;
    }

    /** ⚠️ {@link ScopedPredictionWindow}'s alone — a key set by hand is a key nobody puts back. */
    void setScopedPredictionKey(PredictionKey key) {
        scopedPredictionKey = key == null ? PredictionKey.NONE : key;
    }

    /**
     * Unreal's {@code InvalidateClientPredictionKey} ({@code GameplayAbility.cpp:1170–1179}): the key in force is
     * dropped. ⚠️ Not put back when the window closes — the window restores what was there before it
     * opened, which is what Unreal's does too.
     */
    public void invalidateClientPredictionKey() {
        scopedPredictionKey = PredictionKey.NONE;
    }

    /** Unreal's {@code CanPredict}: a key is in force that more may be predicted under. */
    public boolean canPredict() {
        return scopedPredictionKey.isValidForMorePrediction();
    }

    /** Unreal's {@code GetPredictionKeyForNewAction}: the key in force, if more may be predicted under it. */
    public PredictionKey predictionKeyForNewAction() {
        return canPredict() ? scopedPredictionKey : PredictionKey.NONE;
    }

    /**
     * The key an effect this body puts on <b>somebody else</b> is predicted under: its own window's, when the project
     * predicts effects on targets ({@link AbilitySystemSettings#predictTargetGameplayEffects}, on by default as
     * Unreal's is); none otherwise, and the server's answer is the first the client sees of it.
     */
    public PredictionKey targetPredictionKey() {
        PredictionKey key = AbilitySystemSettings.predictTargetGameplayEffects ? predictionKeyForNewAction()
                : PredictionKey.NONE;
        // the caster's key, answered already: the target's copy could never be told to take it back
        return key.isValidKey() && isAcknowledged(key.current()) ? PredictionKey.NONE : key;
    }

    /** Unreal's {@code HasAuthorityOrPredictionKey}: the server's run, or a client inside a window. */
    public boolean hasAuthorityOrPredictionKey(AbilityActivation run) {
        return run.hasAuthority() || canPredict();
    }

    /**
     * Whether this copy is the one being steered — {@link ESEntityRuntime#isLocallyControlled}, and a
     * tree with no entity (the editor, a fixture) is its own authority and its own controller.
     */
    public boolean isLocallyControlled() {
        Entity host = hostEntity();
        return host == null || ESEntityRuntime.isLocallyControlled(host);
    }

    /** A client's copy nobody here steers — Unreal's {@code ROLE_SimulatedProxy}, which never runs an ability. */
    private boolean isSimulatedProxy() {
        return !isAuthority() && !isLocallyControlled();
    }

    /** The server's window closed on a client's key: put it in the ring the owner reads. */
    void acknowledgePredictionKey(PredictionKey key) {
        acknowledgedKeys[Math.floorMod(key.current(), KEY_RING)] = key.current();
        markStateDirty();
    }

    private int serverActivationRequests;

    /**
     * How many activations a client has asked this body's server copy for — <b>for the debugger and tests</b>: a
     * client that refuses a press itself (on cooldown, cannot pay) sends nothing, and this is where that shows.
     */
    public int serverActivationRequests() {
        return serverActivationRequests;
    }

    /** Whether {@code key} is in the ring the owner's client is shown — the reading an acknowledgement has. */
    public boolean isAcknowledged(int key) {
        return key > 0 && acknowledgedKeys[Math.floorMod(key, KEY_RING)] == key;
    }

    /** How many activations are waiting for their grant to arrive — the reading the pending queue has. */
    public int pendingActivationCount() {
        return pendingServerActivatedAbilities.size();
    }

    // -- the requests: a client asking the server, the server telling a client --

    /**
     * <b>A client asks the server to run an ability</b> — Unreal's {@code InternalServerTryActivateAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:2054–2125}).
     *
     * <p>⚠️ Refused <b>before</b> any window for a grant the server does not have and for an ability the
     * client may not start, so those two are never acknowledged; anything refused after that is — the
     * window is already open, as in Unreal.
     */
    public void serverTryActivateAbility(int handle, boolean inputPressed, PredictionKey key,
                                         @Nullable GameplayEventData event) {
        serverActivationRequests++;
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            // "Can potentially happen in race conditions where client tries to activate ability that is
            // removed server side before it is received"
            rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
            return;
        }
        if (spec.def().settings().net().securityPolicy().refusesClientExecution()) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-security-execution-" + spec.def().id(),
                    "a client asked to start '{}', whose security policy lets only the server start it; refused",
                    spec.def().id());
            rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
            return;
        }
        // "Consume any pending target info, to clear out cancels from old executions"
        consumeAllReplicatedData(handle, key);
        // ⚠️ Held, whatever the client sent: Unreal ignores the flag and marks the input pressed for every
        // activation a client asks for (AbilitySystemComponent_Abilities.cpp:2106), and lets go if it is refused
        spec.setInputPressed(true);
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, key)) {
            if (!internalTryActivateAbility(handle, key, event)) {
                spec.setInputPressed(false);
                rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
            }
        }
    }

    /**
     * <b>The server hands this client an ability to start</b> — Unreal's {@code ClientTryActivateAbility}:
     * a locally run ability asked for on the server. Held until the grant arrives when it has not yet.
     */
    public void clientTryActivateAbility(int handle) {
        if (ability(handle) == null) {
            // "Can happen if the client gets told to activate an ability the same frame that abilities
            // are added on the server"
            addPending(new PendingActivation(handle, PredictionKey.NONE, null, false));
            return;
        }
        internalTryActivateAbility(handle, PredictionKey.NONE, null);
    }

    /**
     * <b>The server ran it</b> — Unreal's {@code ClientActivateAbilitySucceedWithEventData}
     * ({@code AbilitySystemComponent_Abilities.cpp:2367–2470}). A run this client predicted is confirmed;
     * one it has not started (a {@code ServerInitiated} ability) starts now — ⚠️ without asking the gates
     * again, as in Unreal: the server has already decided.
     */
    public void clientActivateAbilitySucceed(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            addPending(new PendingActivation(handle, key, event, true));
            return;
        }
        if (spec.def().settings().net().executionPolicy() == NetExecutionPolicy.LOCAL_PREDICTED) {
            AbilityActivation run = activations.get(handle);
            if (run != null && run.activationKey().equals(key)) {
                run.confirmActivateSucceed();
            }
            // otherwise it "was confirmed by server but no longer exists on client" — nothing to do
            return;
        }
        AbilityActivation activation = AbilityActivation.of(this, spec);
        if (activation == null || !activation.hasEntry()) {
            return;
        }
        AbilityActivation running = activations.get(handle);
        if (running != null) {
            // ⚠️ Unreal starts its one instance again on top of itself here. It cannot normally
            // happen — the server's end of the last run arrives first — and when it does, the stale
            // run is let go here rather than having two runs share one grant.
            running.end(false, false);
        }
        activation.setActivated(AbilityActivation.ActivationMode.CONFIRMED,
                key.isServerInitiated() ? key : PredictionKey.NONE, true);
        callActivateAbility(spec, activation, event);
    }

    /**
     * <b>The server refused what this client predicted</b> — Unreal's {@code ClientActivateAbilityFailed}
     * ({@code AbilitySystemComponent_Abilities.cpp:2279–2330}): everything filed under the key is told
     * (a montage stops), and the run is marked rejected and ended — which sends the end up, as Unreal's
     * {@code K2_EndAbility} does, and the server ignores it.
     */
    public void clientActivateAbilityFailed(int handle, int key) {
        if (key > 0) {
            PredictionKeyDelegates.broadcastRejectedDelegate(key);
        }
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return;
        }
        AbilityActivation run = activations.get(handle);
        if (run != null && run.activationKey().current() == key) {
            run.setActivationRejected();
            run.end(false, true);
        }
    }

    private void addPending(PendingActivation pending) {
        if (!pendingServerActivatedAbilities.contains(pending)) {
            pendingServerActivatedAbilities.add(pending);
        }
    }

    /**
     * Runs what was waiting for its grant, once — Unreal's {@code OnRep_ActivateAbilities}: "try to run any
     * pending activations that couldn't run before. If they don't work now, kill them".
     */
    private void handlePendingActivations() {
        if (pendingServerActivatedAbilities.isEmpty()) {
            return;
        }
        List<PendingActivation> pending = List.copyOf(pendingServerActivatedAbilities);
        pendingServerActivatedAbilities.clear();
        for (PendingActivation info : pending) {
            if (info.partiallyActivated()) {
                clientActivateAbilitySucceed(info.handle(), info.key(), info.event());
            } else {
                clientTryActivateAbility(info.handle());
            }
            if (!pendingServerActivatedAbilities.isEmpty()) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-pending-dropped-" + info.handle(),
                        "the server started ability #{} on this client, and its grant still had not arrived "
                                + "when the next ones did; the activation is dropped", info.handle());
                pendingServerActivatedAbilities.clear();
            }
        }
    }

    // -- ending: the other side is told, and a run ended by the other side --

    /**
     * <b>Tells the other side a run ended</b> — Unreal's {@code ReplicateEndOrCancelAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:2127–2160}): only for the two policies that run on
     * both sides; the server tells the owner's client (never itself), a client tells the server unless the
     * ability's security policy keeps ending it to the server.
     */
    void replicateEndOrCancelAbility(AbilityActivation run, boolean cancelled) {
        AbilityNetSettings net = run.spec().def().settings().net();
        if (!net.replicatesEnd()) {
            return;
        }
        int handle = run.spec().handle();
        PredictionKey key = run.activationKey();
        if (isAuthority()) {
            if (!isLocallyControlled()) {
                rpc(cancelled ? CLIENT_CANCEL_ABILITY : CLIENT_END_ABILITY, handle, key.current(), key.isServerInitiated());
            }
        } else if (!net.securityPolicy().refusesClientTermination()) {
            if (cancelled) {
                rpc(SERVER_CANCEL_ABILITY, handle, key.current(), key.isServerInitiated());
            } else {
                // "This passes up the current prediction key if we have one"
                rpc(SERVER_END_ABILITY, handle, key.current(), key.isServerInitiated(), scopedPredictionKey.current());
            }
        }
    }

    /**
     * <b>The other side's run ended</b> — Unreal's {@code RemoteEndOrCancelAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:2163–2209}): the run started under the same key is
     * told its other half has gone, and is ended too if it may be — without telling anybody back.
     */
    public void remoteEndOrCancelAbility(int handle, PredictionKey key, boolean cancelled) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.isActive()) {
            return;
        }
        AbilityActivation run = activations.get(handle);
        if (run == null || !run.activationKey().equals(key)) {
            return;
        }
        // "Let the ability know that the remote instance has ended, even if we aren't about to end it here"
        run.setRemoteInstanceHasEnded();
        if (run.hasEnded() || !run.canBeEndedByOtherInstance()) {
            return;
        }
        if (cancelled) {
            forceCancelAbilityDueToReplication(run);
        } else {
            run.end(false, false);
        }
    }

    /**
     * Unreal's {@code ForceCancelAbilityDueToReplication}: "we do not support 'server says ability was
     * cancelled but client disagrees that it can be'" — cancelled, not told back.
     */
    void forceCancelAbilityDueToReplication(AbilityActivation run) {
        run.end(true, false);
    }

    /** Unreal's {@code ServerEndAbility}: under the client's key, unless only the server may end it. */
    public void serverEndAbility(int handle, PredictionKey activationKey, PredictionKey predictionKey) {
        AbilitySpec spec = ability(handle);
        if (spec == null || spec.def().settings().net().securityPolicy().refusesClientTermination()) {
            return;
        }
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {
            remoteEndOrCancelAbility(handle, activationKey, false);
        }
    }

    /** Unreal's {@code ServerCancelAbility} — no window, as in Unreal. */
    public void serverCancelAbility(int handle, PredictionKey activationKey) {
        AbilitySpec spec = ability(handle);
        if (spec == null || spec.def().settings().net().securityPolicy().refusesClientTermination()) {
            return;
        }
        remoteEndOrCancelAbility(handle, activationKey, true);
    }

    // -- what a client sends about a run: target data, confirm / cancel, generic signals (doc 41 §17.10 G) --

    static final String SERVER_SET_REPLICATED_TARGET_DATA = "server_set_replicated_target_data";
    static final String SERVER_SET_REPLICATED_TARGET_DATA_CANCELLED = "server_set_replicated_target_data_cancelled";
    static final String SERVER_SET_REPLICATED_EVENT = "server_set_replicated_event";
    static final String SERVER_SET_REPLICATED_EVENT_WITH_PAYLOAD = "server_set_replicated_event_with_payload";
    static final String CLIENT_SET_REPLICATED_EVENT = "client_set_replicated_event";

    /** One run's cache is named by its grant and the key it was started under — Unreal's {@code FGameplayAbilitySpecHandleAndPredictionKey}. */
    private record CacheKey(int handle, PredictionKey key) {
    }

    private final Map<CacheKey, AbilityReplicatedDataCache> abilityTargetDataMap = new HashMap<>(0);

    /** What {@link #callOrAddReplicatedDelegate} did: ran it at once, or registered it (and how to take it back). */
    public record Registration(boolean calledNow, Runnable remove) {
    }

    private AbilityReplicatedDataCache findOrAdd(int handle, PredictionKey key) {
        return abilityTargetDataMap.computeIfAbsent(new CacheKey(handle, key), k -> new AbilityReplicatedDataCache());
    }

    /** The cache of one run, or null when nothing was ever sent or waited on for it. */
    @Nullable
    public AbilityReplicatedDataCache replicatedData(int handle, PredictionKey key) {
        return abilityTargetDataMap.get(new CacheKey(handle, key));
    }

    /**
     * ⚠️⚠️ <b>Whether a message about this run should be kept at all</b> — ours, not Unreal's. Unreal files
     * whatever arrives under its (grant, key) and deletes the entry only when that run ends
     * ({@code ClearAbilityReplicatedDataCache}), so a message arriving <i>after</i> the run ended — or for a
     * run the server refused — makes an entry nothing will ever delete. A run the message can belong to is
     * one running now under that key.
     */
    private boolean isRunningUnder(int handle, PredictionKey key) {
        AbilityActivation run = activations.get(handle);
        return run != null && !run.hasEnded() && run.activationKey().equals(key);
    }

    /** Unreal's {@code ConsumeAllReplicatedData}: forget what was sent for the run, keep who waits. */
    public void consumeAllReplicatedData(int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache != null) {
            cache.reset();
        }
    }

    /** Unreal's {@code ConsumeClientReplicatedTargetData}: the data and its confirm / cancel, not the signals. */
    public void consumeClientReplicatedTargetData(int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache != null) {
            cache.targetData = TargetDataHandle.EMPTY;
            cache.targetConfirmed = false;
            cache.targetCancelled = false;
        }
    }

    /** Unreal's {@code ConsumeGenericReplicatedEvent}: one signal is taken, so a later wait does not see it again. */
    public void consumeGenericReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache != null) {
            cache.event(type).triggered = false;
        }
    }

    /** Unreal's {@code GetReplicatedDataOfGenericReplicatedEvent}: whether the signal came, and its payload. */
    @Nullable
    public AbilityReplicatedDataCache.ReplicatedEvent replicatedEvent(GenericReplicatedEvent type, int handle,
                                                                       PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        return cache == null ? null : cache.event(type);
    }

    /** Unreal's {@code CancelAbilityTargetData}: the data is dropped and whoever waits is told it was cancelled. */
    public void cancelAbilityTargetData(int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache != null) {
            cache.reset();
            List.copyOf(cache.targetCancelledListeners).forEach(Runnable::run);
        }
    }

    /** Hears the run's target data arrive — Unreal's {@code AbilityTargetDataSetDelegate}. */
    public Runnable addTargetDataSetListener(int handle, PredictionKey key,
                                             java.util.function.BiConsumer<TargetDataHandle, GameplayTag> listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        cache.targetSetListeners.add(listener);
        return () -> cache.targetSetListeners.remove(listener);
    }

    /** Hears the run's targeting cancelled — Unreal's {@code AbilityTargetDataCancelledDelegate}. */
    public Runnable addTargetDataCancelledListener(int handle, PredictionKey key, Runnable listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        cache.targetCancelledListeners.add(listener);
        return () -> cache.targetCancelledListeners.remove(listener);
    }

    /** Hears one signal about the run — Unreal's {@code AbilityReplicatedEventDelegate}. */
    public Runnable addReplicatedEventListener(GenericReplicatedEvent type, int handle, PredictionKey key,
                                               Runnable listener) {
        AbilityReplicatedDataCache.ReplicatedEvent event = findOrAdd(handle, key).event(type);
        event.listeners.add(listener);
        return () -> event.listeners.remove(listener);
    }

    /**
     * <b>The target data already here, told now</b> — Unreal's {@code CallReplicatedTargetDataDelegatesIfSet}:
     * a task registering after the data arrived still gets it, under the key it came with — installed as
     * the window's, and ⚠️ not acknowledged a second time.
     *
     * @return whether anything was told
     */
    public boolean callReplicatedTargetDataDelegatesIfSet(int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache == null) {
            return false;
        }
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, cache.predictionKey, false)) {
            if (cache.targetConfirmed) {
                TargetDataHandle data = cache.targetData;
                GameplayTag tag = cache.applicationTag;
                List.copyOf(cache.targetSetListeners).forEach(listener -> listener.accept(data, tag));
                return true;
            }
            if (cache.targetCancelled) {
                List.copyOf(cache.targetCancelledListeners).forEach(Runnable::run);
                return true;
            }
        }
        return false;
    }

    /** Unreal's {@code CallReplicatedEventDelegateIfSet}: one signal that already came, told now. */
    public boolean callReplicatedEventDelegateIfSet(GenericReplicatedEvent type, int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache == null || !cache.event(type).triggered) {
            return false;
        }
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, cache.predictionKey, false)) {
            List.copyOf(cache.event(type).listeners).forEach(Runnable::run);
        }
        return true;
    }

    /** Unreal's {@code CallAllReplicatedDelegatesIfSet}: the data or its cancel, then every signal that came. */
    public void callAllReplicatedDelegatesIfSet(int handle, PredictionKey key) {
        AbilityReplicatedDataCache cache = replicatedData(handle, key);
        if (cache == null) {
            return;
        }
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, cache.predictionKey, false)) {
            if (cache.targetConfirmed) {
                TargetDataHandle data = cache.targetData;
                GameplayTag tag = cache.applicationTag;
                List.copyOf(cache.targetSetListeners).forEach(listener -> listener.accept(data, tag));
            } else if (cache.targetCancelled) {
                List.copyOf(cache.targetCancelledListeners).forEach(Runnable::run);
            }
            for (AbilityReplicatedDataCache.ReplicatedEvent event : cache.genericEvents) {
                if (event.triggered) {
                    List.copyOf(event.listeners).forEach(Runnable::run);
                }
            }
        }
    }

    /**
     * <b>Runs {@code listener} now if the signal already came, or waits for it</b> — Unreal's
     * {@code CallOrAddReplicatedDelegate}. What a server-side wait on a client's confirm is made of.
     */
    public Registration callOrAddReplicatedDelegate(GenericReplicatedEvent type, int handle, PredictionKey key,
                                                    Runnable listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        if (cache.event(type).triggered) {
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, cache.predictionKey, false)) {
                listener.run();
            }
            return new Registration(true, () -> {
            });
        }
        cache.event(type).listeners.add(listener);
        return new Registration(false, () -> cache.event(type).listeners.remove(listener));
    }

    /**
     * <b>A signal about a run, recorded and told</b> — Unreal's {@code InvokeReplicatedEvent}: marked as
     * come (so a wait that registers later still sees it), under the key it was sent with.
     *
     * @return whether anybody was waiting
     */
    public boolean invokeReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key,
                                         PredictionKey currentKey) {
        return invokeReplicatedEventWithPayload(type, handle, key, currentKey, null);
    }

    /** The same carrying a vector — Unreal's {@code InvokeReplicatedEventWithPayload}. */
    public boolean invokeReplicatedEventWithPayload(GenericReplicatedEvent type, int handle, PredictionKey key,
                                                    PredictionKey currentKey, @Nullable org.joml.Vector3f payload) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        AbilityReplicatedDataCache.ReplicatedEvent event = cache.event(type);
        event.triggered = true;
        if (payload != null) {
            event.vectorPayload.set(payload);
        }
        cache.predictionKey = currentKey;
        if (event.listeners.isEmpty()) {
            return false;
        }
        List.copyOf(event.listeners).forEach(Runnable::run);
        return true;
    }

    /**
     * <b>A client's aim arrives</b> — Unreal's {@code ServerSetReplicatedTargetData_Implementation}
     * ({@code AbilitySystemComponent_Abilities.cpp:3978–4004}): under the key the client made for it, the
     * data replaces whatever was there (the last sent wins), is marked confirmed, and whoever waits is told.
     */
    public void serverSetReplicatedTargetData(int handle, PredictionKey key, TargetDataHandle data,
                                              GameplayTag applicationTag, PredictionKey currentKey) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, currentKey)) {
            if (!isRunningUnder(handle, key)) {
                return;
            }
            AbilityReplicatedDataCache cache = findOrAdd(handle, key);
            cache.targetData = data == null ? TargetDataHandle.EMPTY : data;
            cache.applicationTag = applicationTag == null ? GameplayTag.NONE : applicationTag;
            cache.targetConfirmed = true;
            cache.targetCancelled = false;
            cache.predictionKey = currentKey;
            TargetDataHandle sent = cache.targetData;
            GameplayTag tag = cache.applicationTag;
            List.copyOf(cache.targetSetListeners).forEach(listener -> listener.accept(sent, tag));
        }
    }

    /**
     * <b>A client cancelled its aim</b> — Unreal's {@code ServerSetReplicatedTargetDataCancelled_Implementation}:
     * everything sent for the run is dropped, the cancel is marked, and whoever waits is told.
     */
    public void serverSetReplicatedTargetDataCancelled(int handle, PredictionKey key, PredictionKey currentKey) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, currentKey)) {
            if (!isRunningUnder(handle, key)) {
                return;
            }
            AbilityReplicatedDataCache cache = findOrAdd(handle, key);
            cache.reset();
            cache.targetCancelled = true;
            cache.predictionKey = currentKey;
            List.copyOf(cache.targetCancelledListeners).forEach(Runnable::run);
        }
    }

    /** Unreal's {@code ServerSetReplicatedEvent_Implementation}: a client's signal, under its key. */
    public void serverSetReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key,
                                         PredictionKey currentKey) {
        serverSetReplicatedEventWithPayload(type, handle, key, currentKey, null);
    }

    /** Unreal's {@code ServerSetReplicatedEventWithPayload_Implementation}. */
    public void serverSetReplicatedEventWithPayload(GenericReplicatedEvent type, int handle, PredictionKey key,
                                                    PredictionKey currentKey, @Nullable org.joml.Vector3f payload) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, currentKey)) {
            if (isRunningUnder(handle, key)) {
                invokeReplicatedEventWithPayload(type, handle, key, currentKey, payload);
            }
        }
    }

    /** Unreal's {@code ClientSetReplicatedEvent_Implementation}: the server's signal, under this client's key in force. */
    public void clientSetReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key) {
        // ⚠️ Or about to run under it: an activation the server told of before its grant arrived starts when the
        // grant does, and a signal the server sent it meanwhile (a Wait Net Sync's) is what its run will wait for
        if (isRunningUnder(handle, key) || isPendingUnder(handle, key)) {
            invokeReplicatedEvent(type, handle, key, scopedPredictionKey);
        }
    }

    /** Whether an activation the server told this client of is waiting for its grant, under {@code key}. */
    private boolean isPendingUnder(int handle, PredictionKey key) {
        for (PendingActivation pending : pendingServerActivatedAbilities) {
            if (pending.handle() == handle && pending.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sends this client's aim for the run up — Unreal's {@code CallServerSetReplicatedTargetData}: what
     * {@code Wait Target Data} does with what the player picked, under the key of the window it opened.
     */
    public void sendServerSetReplicatedTargetData(int handle, PredictionKey key, TargetDataHandle data,
                                                  GameplayTag applicationTag, PredictionKey currentKey) {
        rpc(SERVER_SET_REPLICATED_TARGET_DATA, handle, key.current(), key.isServerInitiated(),
                TargetDataTypes.write(data == null ? TargetDataHandle.EMPTY : data),
                applicationTag == null ? "" : applicationTag.name(), currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedTargetDataCancelled}, sent. */
    public void sendServerSetReplicatedTargetDataCancelled(int handle, PredictionKey key, PredictionKey currentKey) {
        rpc(SERVER_SET_REPLICATED_TARGET_DATA_CANCELLED, handle, key.current(), key.isServerInitiated(),
                currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedEvent}, sent. */
    public void sendServerSetReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key,
                                             PredictionKey currentKey) {
        rpc(SERVER_SET_REPLICATED_EVENT, type.ordinal(), handle, key.current(), key.isServerInitiated(),
                currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedEventWithPayload}, sent. */
    public void sendServerSetReplicatedEventWithPayload(GenericReplicatedEvent type, int handle, PredictionKey key,
                                                        PredictionKey currentKey, org.joml.Vector3f payload) {
        rpc(SERVER_SET_REPLICATED_EVENT_WITH_PAYLOAD, type.ordinal(), handle, key.current(), key.isServerInitiated(),
                currentKey.current(), payload);
    }

    /** Unreal's {@code ClientSetReplicatedEvent}, sent to the owner. */
    public void sendClientSetReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key) {
        rpc(CLIENT_SET_REPLICATED_EVENT, type.ordinal(), handle, key.current(), key.isServerInitiated());
    }

    /** Whether a signal's number off the wire names one — the call is refused otherwise, Unreal's {@code _Validate}. */
    private static boolean validEvent(Object ordinal) {
        return GenericReplicatedEvent.byOrdinal((Integer) ordinal) != null;
    }

    // -- the player's own confirm and cancel, for whatever this body is waiting on --

    private final List<Runnable> genericLocalConfirmCallbacks = new ArrayList<>(0);
    private final List<Runnable> genericLocalCancelCallbacks = new ArrayList<>(0);

    /**
     * Hears the player's next confirm — Unreal's {@code GenericLocalConfirmCallbacks}: once, then it is
     * forgotten ({@link #localInputConfirm} clears the list before telling it).
     */
    public Runnable addGenericLocalConfirmCallback(Runnable callback) {
        genericLocalConfirmCallbacks.add(callback);
        return () -> genericLocalConfirmCallbacks.remove(callback);
    }

    /** The cancel half — Unreal's {@code GenericLocalCancelCallbacks}. */
    public Runnable addGenericLocalCancelCallback(Runnable callback) {
        genericLocalCancelCallbacks.add(callback);
        return () -> genericLocalCancelCallbacks.remove(callback);
    }

    /** Whether anything waits on the player's confirm — Unreal's {@code IsGenericConfirmInputBound} without its input id. */
    public boolean isGenericConfirmBound() {
        return !genericLocalConfirmCallbacks.isEmpty();
    }

    public boolean isGenericCancelBound() {
        return !genericLocalCancelCallbacks.isEmpty();
    }

    /**
     * <b>The player confirmed</b> — Unreal's {@code LocalInputConfirm}: everything waiting is told once and
     * forgotten. ⚠️ The list is emptied <b>before</b> anybody is told, so what a callback binds anew waits
     * for the next confirm rather than hearing this one.
     */
    public void localInputConfirm() {
        List<Runnable> waiting = List.copyOf(genericLocalConfirmCallbacks);
        genericLocalConfirmCallbacks.clear();
        waiting.forEach(Runnable::run);
    }

    /** The player cancelled — Unreal's {@code LocalInputCancel}. */
    public void localInputCancel() {
        List<Runnable> waiting = List.copyOf(genericLocalCancelCallbacks);
        genericLocalCancelCallbacks.clear();
        waiting.forEach(Runnable::run);
    }

    /**
     * Tells whatever on the body is waiting on the player's confirm — a Wait Confirm Cancel, a target actor waiting
     * to be confirmed — once, then it is forgotten: Unreal's {@code InputConfirm}. What a script calls from the key it
     * chose for confirming.
     */
    @ScriptCallable
    public void inputConfirm() {
        localInputConfirm();
    }

    /** The cancel half of Input Confirm — Unreal's {@code InputCancel}. */
    @ScriptCallable
    public void inputCancel() {
        localInputCancel();
    }

    // -- the input a grant answers to: Unreal's InputID --

    private int genericConfirmInputId = AbilitySpec.NO_INPUT;
    private int genericCancelInputId = AbilitySpec.NO_INPUT;
    /** How many things block each input from starting what answers to it — Unreal's owner-only {@code BlockedAbilityBindings}. */
    private final TreeMap<Integer, Integer> blockedInputs = new TreeMap<>();

    /**
     * Which input confirms while something waits on a confirm — Unreal's {@code GenericConfirmInputID}, which
     * {@code BindAbilityActivationToInputComponent} sets; none by default. While nothing waits, the input is an
     * ordinary one.
     */
    public void setGenericConfirmInputId(int inputId) {
        genericConfirmInputId = inputId;
    }

    /** Which input cancels while something waits on a cancel — Unreal's {@code GenericCancelInputID}. */
    public void setGenericCancelInputId(int inputId) {
        genericCancelInputId = inputId;
    }

    public int genericConfirmInputId() {
        return genericConfirmInputId;
    }

    public int genericCancelInputId() {
        return genericCancelInputId;
    }

    /** Unreal's {@code IsGenericConfirmInputBound}: this input confirms, and something waits on a confirm. */
    public boolean isGenericConfirmInputBound(int inputId) {
        return inputId == genericConfirmInputId && isGenericConfirmBound();
    }

    /** Unreal's {@code IsGenericCancelInputBound}. */
    public boolean isGenericCancelInputBound(int inputId) {
        return inputId == genericCancelInputId && isGenericCancelBound();
    }

    /**
     * <b>The player pressed an input</b> — Unreal's {@code AbilityLocalInputPressed}
     * ({@code AbilitySystemComponent_Abilities.cpp:2793-2844}). The confirm or cancel input goes to whatever waits on
     * it; otherwise every grant answering to the input is marked held, and a running one is told —
     * {@link GameplayAbility#onInputPressed}, and the press recorded for a {@code Wait Input Press}, which sends it on
     * itself — while one that is not running is started.
     *
     * <p>⚠️ As in Unreal, an input blocked by {@link #blockAbilityByInputId} still reaches what is running: a block
     * stops the input <b>starting</b> anything, which is where it is checked ({@link #whyNotActivate}).
     */
    public void abilityLocalInputPressed(int inputId) {
        if (isGenericConfirmInputBound(inputId)) {
            localInputConfirm();
            return;
        }
        if (isGenericCancelInputBound(inputId)) {
            localInputCancel();
            return;
        }
        // over a copy: a grant given or taken away by what this starts waits for the next press, as Unreal's
        // ABILITYLIST_SCOPE_LOCK defers it
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.inputId() != inputId) {
                continue;
            }
            spec.setInputPressed(true);
            if (spec.isActive()) {
                if (spec.def().settings().net().replicateInputDirectly() && !isAuthority()) {
                    rpc(SERVER_SET_INPUT_PRESSED, spec.handle());
                }
                abilitySpecInputPressed(spec);
                // "This is not replicated here. If someone is listening, they may replicate the InputPressed event
                // to the server."
                invokeReplicatedEvent(GenericReplicatedEvent.INPUT_PRESSED, spec.handle(), activationKeyOf(spec),
                        PredictionKey.NONE);
            } else {
                tryActivateAbility(spec.handle());
            }
        }
    }

    /**
     * <b>The player let go of an input</b> — Unreal's {@code AbilityLocalInputReleased}
     * ({@code AbilitySystemComponent_Abilities.cpp:2846-2873}): every grant answering to it is marked not held, and
     * a running one is told. A release never starts anything.
     */
    public void abilityLocalInputReleased(int inputId) {
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.inputId() != inputId) {
                continue;
            }
            spec.setInputPressed(false);
            if (spec.isActive()) {
                if (spec.def().settings().net().replicateInputDirectly() && !isAuthority()) {
                    rpc(SERVER_SET_INPUT_RELEASED, spec.handle());
                }
                abilitySpecInputReleased(spec);
                invokeReplicatedEvent(GenericReplicatedEvent.INPUT_RELEASED, spec.handle(), activationKeyOf(spec),
                        PredictionKey.NONE);
            }
        }
    }

    /**
     * A grant's input went down — Unreal's {@code AbilitySpecInputPressed}: marked held, and a running ability told.
     * Called where the player is, and on the server when the ability replicates its input directly.
     */
    public void abilitySpecInputPressed(AbilitySpec spec) {
        spec.setInputPressed(true);
        AbilityActivation run = spec.isActive() ? activations.get(spec.handle()) : null;
        if (run != null) {
            run.inputPressed();
        }
    }

    /** And came up — Unreal's {@code AbilitySpecInputReleased}. */
    public void abilitySpecInputReleased(AbilitySpec spec) {
        spec.setInputPressed(false);
        AbilityActivation run = spec.isActive() ? activations.get(spec.handle()) : null;
        if (run != null) {
            run.inputReleased();
        }
    }

    private PredictionKey activationKeyOf(AbilitySpec spec) {
        AbilityActivation run = activations.get(spec.handle());
        return run == null ? PredictionKey.NONE : run.activationKey();
    }

    /** Unreal's {@code ServerSetInputPressed}: the client pressed while it runs, and the ability wants to hear of it here. */
    private void serverSetInputPressed(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec != null) {
            abilitySpecInputPressed(spec);
        }
    }

    /** Unreal's {@code ServerSetInputReleased}. */
    private void serverSetInputReleased(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec != null) {
            abilitySpecInputReleased(spec);
        }
    }

    /**
     * The grants that answer to {@code inputId} — Unreal's {@code FindAllAbilitiesWithInputID}; none for
     * {@link AbilitySpec#NO_INPUT}, which is no input rather than an input nothing is bound to
     * ({@code AbilitySystemComponent_Abilities.cpp:1041-1056}).
     */
    public List<AbilitySpec> abilitiesWithInputId(int inputId) {
        List<AbilitySpec> found = new ArrayList<>(1);
        if (inputId == AbilitySpec.NO_INPUT) {
            return found;
        }
        for (AbilitySpec spec : abilities) {
            if (spec.inputId() == inputId) {
                found.add(spec);
            }
        }
        return found;
    }

    /** Takes back every grant that answers to {@code inputId} — Unreal's {@code ClearAllAbilitiesWithInputID}. */
    public int revokeAbilitiesWithInputId(int inputId) {
        int revoked = 0;
        for (AbilitySpec spec : abilitiesWithInputId(inputId)) {
            if (revokeAbility(spec.handle())) {
                revoked++;
            }
        }
        return revoked;
    }

    /**
     * Stops {@code inputId} starting anything, once more — Unreal's {@code BlockAbilityByInputID}; each block is
     * taken off by one {@link #unblockAbilityByInputId}. The authority's count reaches the owner's client.
     *
     * <p>⚠️ Unreal counts in an array sized by its input binding, and blocking an input outside it does nothing; with
     * no binding step here, every input can be blocked.
     */
    public void blockAbilityByInputId(int inputId) {
        if (inputId < 0) {
            return;
        }
        blockedInputs.merge(inputId, 1, Integer::sum);
        markStateDirty();
    }

    /** Takes one block off {@code inputId} — Unreal's {@code UnBlockAbilityByInputID}. */
    public void unblockAbilityByInputId(int inputId) {
        Integer count = blockedInputs.get(inputId);
        if (count == null) {
            return;
        }
        if (count <= 1) {
            blockedInputs.remove(inputId);
        } else {
            blockedInputs.put(inputId, count - 1);
        }
        markStateDirty();
    }

    /** Unreal's {@code IsAbilityInputBlocked}. */
    public boolean isAbilityInputBlocked(int inputId) {
        return blockedInputs.getOrDefault(inputId, 0) > 0;
    }

    private void writeBlockedInputs(ESStateOut out) {
        out.varInt(blockedInputs.size());
        blockedInputs.forEach((input, count) -> {
            out.varInt(input);
            out.varInt(count);
        });
    }

    private void readBlockedInputs(ESStateIn in) {
        blockedInputs.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int input = in.varInt();
            int blocks = in.varInt();
            if (input >= 0 && blocks > 0) {
                blockedInputs.put(input, blocks);
            }
        }
    }

    /**
     * The world's time in seconds — Unreal's {@code GetWorld()->GetTimeSeconds()}, in whole game ticks: what a wait
     * on the player times itself by, each side by its own.
     */
    public double worldTimeSeconds() {
        return gameTick() * 0.05;
    }

    // -- the target actors this body's abilities have up (doc 41 §17.10 H) --

    private final List<GameplayAbilityTargetActor> spawnedTargetActors = new ArrayList<>(0);

    /** Unreal's {@code SpawnedTargetActors.Push}, what {@code Wait Target Data} does when it starts one. */
    public void addSpawnedTargetActor(GameplayAbilityTargetActor actor) {
        if (!spawnedTargetActors.contains(actor)) {
            spawnedTargetActors.add(actor);
        }
    }

    /** One went away — Unreal's list forgets a destroyed actor when it is next walked; ours when it goes. */
    public void forgetSpawnedTargetActor(GameplayAbilityTargetActor actor) {
        spawnedTargetActors.remove(actor);
    }

    /** The target actors this body's abilities have up, oldest first. */
    public List<GameplayAbilityTargetActor> spawnedTargetActors() {
        return List.copyOf(spawnedTargetActors);
    }

    /**
     * Confirms every target actor the body's abilities have up, each one that allows a confirm now — Unreal's
     * {@code TargetConfirm}. Not the player's confirm, which only what listens for it hears.
     */
    @ScriptCallable
    public void targetConfirm() {
        // AbilitySystemComponent_Abilities.cpp:2992–3015: a confirmed one stays listed if it does not go away on
        // confirming; the others stay as they were
        var actors = List.copyOf(spawnedTargetActors);
        spawnedTargetActors.clear();
        for (var actor : actors) {
            if (actor.isDestroyed()) {
                continue;
            }
            if (actor.isConfirmTargetingAllowed()) {
                if (!actor.destroyOnConfirmation()) {
                    spawnedTargetActors.add(actor);
                }
                actor.confirmTargeting();
            } else {
                spawnedTargetActors.add(actor);
            }
        }
    }

    /** Cancels every target actor the body's abilities have up — Unreal's {@code TargetCancel}. */
    @ScriptCallable
    public void targetCancel() {
        var actors = List.copyOf(spawnedTargetActors);
        spawnedTargetActors.clear();
        for (var actor : actors) {
            if (!actor.isDestroyed()) {
                actor.cancelTargeting();
            }
        }
    }

    private static PredictionKey key(Object current, Object serverInitiated) {
        return new PredictionKey((Integer) current, 0, (Boolean) serverInitiated);
    }

    @Nullable
    private GameplayEventData eventArg(Object tag) {
        net.minecraft.world.level.Level level = level();
        return level == null ? null : GameplayEventWire.readOptional((CompoundTag) tag, level);
    }

    /**
     * ⚠️ A key travels as its number and whether the server made it — never its base, which is this
     * process's bookkeeping. The activation key needs the second half: a server key and a client key
     * can carry the same number, and a remote end must not stop the wrong run.
     */
    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(AbilitySystemComponent.class)
                .server(SERVER_TRY_ACTIVATE, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT, RpcArgTypes.NBT),
                        (self, args, call) -> self.serverTryActivateAbility((Integer) args[0], (Boolean) args[1],
                                key(args[2], false), self.eventArg(args[3])))
                .client(CLIENT_TRY_ACTIVATE, RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.clientTryActivateAbility((Integer) args[0]))
                .client(CLIENT_ACTIVATE_SUCCEED, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.NBT),
                        (self, args, call) -> self.clientActivateAbilitySucceed((Integer) args[0],
                                key(args[1], args[2]), self.eventArg(args[3])))
                .client(CLIENT_ACTIVATE_FAILED, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT),
                        (self, args, call) -> self.clientActivateAbilityFailed((Integer) args[0], (Integer) args[1]))
                .server(SERVER_END_ABILITY, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) -> self.serverEndAbility((Integer) args[0], key(args[1], args[2]),
                                key(args[3], false)))
                .server(SERVER_CANCEL_ABILITY, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> self.serverCancelAbility((Integer) args[0], key(args[1], args[2])))
                // Unreal's ServerSetInputPressed / Released: reliable, and only for an ability that asks for them
                .server(SERVER_SET_INPUT_PRESSED, RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetInputPressed((Integer) args[0]))
                .server(SERVER_SET_INPUT_RELEASED, RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetInputReleased((Integer) args[0]))
                .client(CLIENT_END_ABILITY, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> self.remoteEndOrCancelAbility((Integer) args[0], key(args[1], args[2]), false))
                .client(CLIENT_CANCEL_ABILITY, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> self.remoteEndOrCancelAbility((Integer) args[0], key(args[1], args[2]), true))
                .server(SERVER_SET_REPLICATED_TARGET_DATA, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL,
                                RpcArgTypes.NBT, RpcArgTypes.STRING, RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedTargetData((Integer) args[0], key(args[1], args[2]),
                                self.targetDataArg(args[3]), tagArg(args[4]), key(args[5], false)))
                .server(SERVER_SET_REPLICATED_TARGET_DATA_CANCELLED,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedTargetDataCancelled((Integer) args[0],
                                key(args[1], args[2]), key(args[3], false)))
                .server(SERVER_SET_REPLICATED_EVENT, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT,
                                RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedEvent(GenericReplicatedEvent.byOrdinal((Integer) args[0]),
                                (Integer) args[1], key(args[2], args[3]), key(args[4], false)),
                        (self, args, call) -> validEvent(args[0]))
                .server(SERVER_SET_REPLICATED_EVENT_WITH_PAYLOAD, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT,
                                RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT, RpcArgTypes.VEC3),
                        (self, args, call) -> self.serverSetReplicatedEventWithPayload(
                                GenericReplicatedEvent.byOrdinal((Integer) args[0]), (Integer) args[1],
                                key(args[2], args[3]), key(args[4], false), (org.joml.Vector3f) args[5]),
                        (self, args, call) -> validEvent(args[0]))
                .client(CLIENT_SET_REPLICATED_EVENT, RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT,
                                RpcArgTypes.BOOL),
                        (self, args, call) -> {
                            if (validEvent(args[0])) {
                                self.clientSetReplicatedEvent(GenericReplicatedEvent.byOrdinal((Integer) args[0]),
                                        (Integer) args[1], key(args[2], args[3]));
                            }
                        })
                .multicast(MULTICAST_GAMEPLAY_CUE, RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.INT, RpcArgTypes.INT,
                                RpcArgTypes.NBT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> self.multicastGameplayCue((String) args[0], (Integer) args[1],
                                (Integer) args[2], (CompoundTag) args[3], key(args[4], args[5])))
                .multicast(MULTICAST_TAG_CUE, RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.INT, RpcArgTypes.NBT,
                                RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.BOOL),
                        (self, args, call) -> self.multicastTagCue((String) args[0], (Integer) args[1],
                                (CompoundTag) args[2], key(args[3], args[4]), (Boolean) args[5]));
    }

    static final String MULTICAST_GAMEPLAY_CUE = "multicast_gameplay_cue";
    static final String MULTICAST_TAG_CUE = "multicast_tag_cue";

    private TargetDataHandle targetDataArg(Object tag) {
        net.minecraft.world.level.Level level = level();
        return level == null ? TargetDataHandle.EMPTY : TargetDataTypes.read((CompoundTag) tag, level);
    }

    /** ⚠️ A client wrote it: a name that is not a tag is no tag, not a thrown handler. */
    private static GameplayTag tagArg(Object name) {
        GameplayTag tag = name instanceof String written && !written.isEmpty() ? GameplayTag.tryOf(written) : null;
        return tag == null ? GameplayTag.NONE : tag;
    }

    // ---- replication: the replicated layer, as one field ----

    /**
     * The replicated tags travel as one {@code custom} field: {@code count}, then per tag its wire
     * form ({@link TagWire}) and its explicit count. NET only — a tag is a decision the world made
     * <i>now</i>, not one it reloads; Unreal saves none of this either.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(AbilitySystemComponent.class)
                .custom("tags", ESStateField.NET, AbilitySystemComponent::writeTags,
                        AbilitySystemComponent::readTags)
                .custom("attributes", ESStateField.NET, AbilitySystemComponent::writeAttributes,
                        AbilitySystemComponent::readAttributes)
                // Unreal's ActiveGameplayEffects under Full: COND_None (GameplayEffect.cpp:5183-5217)
                .custom("effects", ESStateField.NET, AbilitySystemComponent::writeEffects,
                        AbilitySystemComponent::readEffects)
                // Unreal's ActiveGameplayCues (COND_None) and MinimalReplicationGameplayCues (COND_SkipOwner, only
                // under Mixed and Minimal — the owner's copy skips them here), AbilitySystemComponent.cpp:1854-1885
                .custom("cues", ESStateField.NET, AbilitySystemComponent::writeHeldCues,
                        AbilitySystemComponent::readHeldCues)
                .custom("minimalCues", ESStateField.NET, AbilitySystemComponent::writeMinimalCues,
                        AbilitySystemComponent::readMinimalCues)
                // Unreal's ActivatableAbilities, COND_ReplayOrOwner (AbilitySystemComponent.cpp:1861)
                .custom("abilities", ESStateField.OWNER, AbilitySystemComponent::writeAbilities,
                        AbilitySystemComponent::readAbilities)
                // after "tags", whose presence these counts go over: the owner's message follows the shared one
                .custom("ownerTags", ESStateField.OWNER, AbilitySystemComponent::writeOwnerTags,
                        AbilitySystemComponent::readOwnerTags)
                // and under Mixed: COND_OwnerOnly
                .custom("ownerEffects", ESStateField.OWNER, AbilitySystemComponent::writeOwnerEffects,
                        AbilitySystemComponent::readOwnerEffects)
                // Unreal's BlockedAbilityBindings, COND_OwnerOnly (AbilitySystemComponent.cpp:1868-1869)
                .custom("blockedInputs", ESStateField.OWNER, AbilitySystemComponent::writeBlockedInputs,
                        AbilitySystemComponent::readBlockedInputs)
                // ⚠️⚠️ LAST, as Unreal's ReplicatedPredictionKeyMap is ("must come last so that other
                // replicated state is applied before the key is caught up"): an acknowledgement read
                // before the state it covers would drop a prediction a tick before the answer to it
                .custom("predictionKeys", ESStateField.OWNER, AbilitySystemComponent::writeAcknowledgedKeys,
                        AbilitySystemComponent::readAcknowledgedKeys);
    }

    /**
     * The grants, for the owner's client: handle, ability and level. The handle is the server's, and it
     * is what every request above names a grant by.
     */
    private void writeAbilities(ESStateOut out) {
        out.varInt(abilities.size());
        for (AbilitySpec spec : abilities) {
            out.varInt(spec.handle());
            out.utf(spec.def().id());
            out.varInt(spec.level());
            // Unreal's InputID rides with the spec; InputPressed is each side's own
            out.varInt(spec.inputId() + 1);
        }
    }

    /**
     * Takes the server's grants — Unreal's {@code PostReplicatedAdd} / {@code PreReplicatedRemove} /
     * {@code OnRep_ActivateAbilities}: a grant that went away is ended first ({@code OnRemoveAbility}), a
     * new one is given its trigger hooks, and then whatever the server started before its grant arrived
     * gets its second chance.
     *
     * <p>⚠️ Ended as a <b>cancellation</b>, as {@link #revokeAbility} ends the server's run of it — the two
     * copies of one run must tell their {@code On End} the same thing. (Unreal's {@code OnRemoveAbility}
     * ends it as not cancelled on both; ours cancels, which is {@code revokeAbility}'s own choice.)
     *
     * <p>⚠️ An ability this client cannot find is left out and said once: the two sides disagree about
     * the library, and inventing an empty grant would answer "yes, I have that" to a request it cannot run.
     */
    private void readAbilities(ESStateIn in) {
        int count = in.varInt();
        List<AbilitySpec> next = new ArrayList<>(count);
        List<AbilitySpec> added = new ArrayList<>(0);
        for (int i = 0; i < count; i++) {
            int handle = in.varInt();
            String id = in.utf();
            int level = in.varInt();
            int inputId = in.varInt() - 1;
            AbilitySpec existing = ability(handle);
            if (existing != null && existing.def().id().equals(id) && existing.inputId() == inputId) {
                existing.setLevel(level);
                next.add(existing);
                continue;
            }
            AbilityDef def = resolveAbility(id);
            if (def == null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-client-missing-" + id,
                        "the server granted '{}', which this client has no ability called — it cannot run here", id);
                continue;
            }
            AbilitySpec spec = new AbilitySpec(handle, def, level, inputId);
            next.add(spec);
            added.add(spec);
        }
        for (AbilitySpec old : List.copyOf(abilities)) {
            if (!next.contains(old) && old.isActive()) {
                endAbility(old.handle(), true);
            }
        }
        abilities.clear();
        abilities.addAll(next);
        added.forEach(this::onGiveAbility);
        handlePendingActivations();
    }

    private void writeAcknowledgedKeys(ESStateOut out) {
        for (int key : acknowledgedKeys) {
            out.varInt(key);
        }
    }

    /**
     * Unreal's {@code FReplicatedPredictionKeyItem::OnRep} ({@code GameplayPrediction.cpp:594–683}) for
     * every slot that changed: the key is caught up — what was predicted under it and under every key
     * it depends on is let go — and anything pending further back than {@link #MAX_STALE_KEYS} is
     * dropped, Unreal's default for a key that was made and never sent.
     */
    private void readAcknowledgedKeys(ESStateIn in) {
        for (int slot = 0; slot < KEY_RING; slot++) {
            int key = in.varInt();
            if (key == acknowledgedKeys[slot]) {
                continue;
            }
            acknowledgedKeys[slot] = key;
            if (key > 0) {
                PredictionKeyDelegates.catchUpTo(key);
                PredictionKeyDelegates.dropStale(key, MAX_STALE_KEYS);
            }
        }
    }

    /**
     * Every replicated attribute, as {@code id} and <b>base</b> value.
     *
     * <p>⚠️⚠️ <b>The base, not the current.</b> A receiver re-evaluates the current from the base it
     * was told and the modifiers it knows about, which is how Unreal does it
     * ({@code GAMEPLAYATTRIBUTE_REPNOTIFY}) and the only form that survives the day a client holds
     * modifiers of its own: sending the current instead would mean a locally-predicted buff either
     * got counted twice or was wiped by every update.
     *
     * <p>⚠️ Meta attributes are never here — {@link AttributeDef#meta()} forces
     * {@link AttributeDef#replicate()} false, because a meta attribute is a scratchpad that exists
     * only inside one execution and has no meaning to anybody else.
     */
    private void writeAttributes(ESStateOut out) {
        int count = 0;
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate()) {
                count++;
            }
        }
        out.varInt(count);
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate()) {
                out.utf(id);
                out.f32(attributes.base(id));
            }
        }
    }

    /**
     * Takes the authority's bases.
     *
     * <p>⚠️ An attribute this copy has not got is skipped rather than created: the sets are
     * authored on the prefab and both sides load the same one, so an id we do not know means the two
     * sides disagree about the asset — and inventing an attribute with no definition would hide that
     * behind a number with no bounds and no clamp.
     */
    private void readAttributes(ESStateIn in) {
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            float base = in.f32();
            if (attributes.has(id)) {
                attributes.setBase(id, base);
            }
        }
    }

    // ---- the effect list on the wire: Unreal's replicated ActiveGameplayEffects ----

    /** Every client's copy of the list, under {@link EffectReplicationMode#FULL}. */
    private void writeEffects(ESStateOut out) {
        writeEffectList(out, replicationMode == EffectReplicationMode.FULL);
    }

    /** The owner's copy, under {@link EffectReplicationMode#MIXED}; nobody's under Minimal. */
    private void writeOwnerEffects(ESStateOut out) {
        writeEffectList(out, replicationMode == EffectReplicationMode.MIXED);
    }

    private void readEffects(ESStateIn in) {
        readEffectList(in, mirrored);
    }

    private void readOwnerEffects(ESStateIn in) {
        readEffectList(in, ownerMirrored);
    }

    /**
     * What Unreal replicates of each active effect ({@code GameplayEffect.h:1203-1290, 1419-1431}): the effect, its
     * level, its stack count, the clock as a length and the game tick it started, the period, each modifier row's
     * number for one stack, the dynamic asset and granted tags and the context — under the authority's handle, which a client
     * files its copy by and never uses as its own. Not sent, as in Unreal: set-by-caller values, captures, whether
     * it is inhibited.
     */
    private void writeEffectList(ESStateOut out, boolean sent) {
        List<ActiveEffect> list = sent ? effects.list() : List.of();
        contextWire.keySet().removeIf(handle -> effects.byHandle(handle) == null);
        int count = 0;
        for (ActiveEffect effect : list) {
            count += effect.isMirror() ? 0 : 1;
        }
        out.varInt(count);
        for (ActiveEffect effect : list) {
            if (effect.isMirror()) {
                continue;
            }
            out.varInt(effect.handle());
            out.utf(effect.def().id());
            out.varInt(effect.spec().level());
            // who applied it, which a prediction stacking by source compares — Unreal reads it off the context
            out.varInt(effect.sourceId());
            out.varInt(effect.stacks());
            out.f32(effect.durationSeconds());
            out.varLong(effect.startTick());
            out.f32(effect.periodSeconds());
            float[] single = effect.evaluatedMagnitudes();
            out.varInt(single == null ? 0 : single.length);
            for (int i = 0; single != null && i < single.length; i++) {
                out.f32(single[i]);
            }
            TagWire.write(out, effect.spec().dynamicAssetTags());
            // a copy holds them as the authority does, as it holds the effect's own granted tags
            // (DynamicGrantedTags is replicated, GameplayEffect.h:1238-1240)
            TagWire.write(out, effect.spec().dynamicGrantedTags());
            EffectContext made = effect.spec().context();
            EncodedContext encoded = contextWire.get(effect.handle());
            // ⚠️ by identity: a stack that landed brought a spec of its own, and its context with it
            if (encoded == null || encoded.context() != made) {
                encoded = new EncodedContext(made, encodeContext(made));
                contextWire.put(effect.handle(), encoded);
            }
            out.bytes(encoded.bytes(), 0, encoded.bytes().length);
        }
    }

    /**
     * Takes the authority's list as the copies this field brought: new ones are added, changed ones updated,
     * missing ones let go of — Unreal's {@code PostReplicatedAdd / Change} and {@code PreReplicatedRemove}.
     *
     * <p>⚠️ An effect this copy cannot find, or whose rows do not match the authority's, is skipped with a warning:
     * the two sides disagree about the asset, which Unreal meets the same way ({@code GameplayEffect.cpp:2811-2823}).
     */
    private void readEffectList(ESStateIn in, Map<Integer, ActiveEffect> copies) {
        int count = in.varInt();
        Map<Integer, ActiveEffect> kept = new HashMap<>(Math.max(1, count));
        for (int i = 0; i < count; i++) {
            int handle = in.varInt();
            String id = in.utf();
            int level = in.varInt();
            int sourceId = in.varInt();
            int stacks = in.varInt();
            float duration = in.f32();
            long startTick = in.varLong();
            float period = in.f32();
            float[] single = new float[in.varInt()];
            for (int row = 0; row < single.length; row++) {
                single[row] = in.f32();
            }
            GameplayTagContainer assetTags = new GameplayTagContainer();
            TagWire.read(in, assetTags);
            GameplayTagContainer grantedTags = new GameplayTagContainer();
            TagWire.read(in, grantedTags);
            byte[] contextBytes = in.bytes();

            ActiveEffect copy = copies.remove(handle);
            if (copy != null && copy.def().id().equals(id)) {
                // a stack that landed with a spec of its own — another level, other tags, another context — is the
                // same effect made of a new application, taken in place: removed and added again, the copy would play
                // its cues as if it had just gone on.
                //
                // ⚠️ The context compared as the bytes that crossed the wire, not decoded: a context holding a hit
                // decodes to a new hit every time, which compares unequal, and every list would re-make every copy
                EffectSpec held = copy.spec();
                if (held.level() != level || !held.dynamicAssetTags().equals(assetTags)
                        || !held.dynamicGrantedTags().equals(grantedTags)
                        || !java.util.Arrays.equals(copy.replicatedContext(), contextBytes)) {
                    effects.respecMirror(copy, new EffectSpec(copy.def(), level, decodeContext(contextBytes), null)
                            .addDynamicAssetTags(assetTags)
                            .addDynamicGrantedTags(grantedTags));
                    copy.setReplicatedContext(contextBytes);
                }
                effects.updateMirror(copy, stacks, duration, startTick, period, single);
                kept.put(handle, copy);
                continue;
            }
            if (copy != null) {
                effects.removeMirror(copy);
            }
            EffectDef def = resolveEffect(id);
            if (def == null || def.modifiers().size() != single.length) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("effect-mirror-" + id,
                        "the server holds the effect '{}', which this client {}", id,
                        def == null ? "does not have" : "has with different modifiers");
                continue;
            }
            EffectSpec spec = new EffectSpec(def, level, decodeContext(contextBytes), null)
                    .addDynamicAssetTags(assetTags)
                    .addDynamicGrantedTags(grantedTags);
            ActiveEffect added = effects.addMirror(handle, spec, sourceId, stacks, duration, startTick, period, single);
            added.setReplicatedContext(contextBytes);
            kept.put(handle, added);
        }
        for (ActiveEffect gone : copies.values()) {
            effects.removeMirror(gone);
        }
        copies.clear();
        copies.putAll(kept);
        // the new copies' cues, now that the whole list is in (GameplayEffect.cpp:5271-5309)
        effects.flushMirrorCues();
    }

    /** Unreal's {@code FGameplayEffectContext::NetSerialize}, as {@link GameplayEventWire} already writes it. */
    private byte[] encodeContext(EffectContext context) {
        Entity host = hostEntity();
        CompoundTag tag = GameplayEventWire.writeContext(context, host == null ? null : host.level());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private EffectContext decodeContext(byte[] bytes) {
        CompoundTag tag;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            tag = NbtIo.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Entity host = hostEntity();
        if (host == null) {
            tag.remove("hit");   // a hit is read against a world, and a fixture has none
        }
        return GameplayEventWire.readContext(tag, host == null ? null : host.level());
    }

    /**
     * Every tag somebody is told about, each under the highest state it is held with: what everyone reads. Unreal's
     * tag-count serializer for a connection that is not the owner ({@code GameplayEffectTypes.cpp:586-675}): the
     * count is sent only for {@link TagReplicationState#TAG_AND_COUNT_TO_ALL}, and is 1 otherwise — the owner's
     * counts of a {@link TagReplicationState#COUNT_TO_OWNER} tag follow in {@link #writeOwnerTags}.
     */
    private void writeTags(ESStateOut out) {
        Map<GameplayTag, TagReplicationState> told = toldTags();
        out.varInt(told.size());
        for (var entry : told.entrySet()) {
            TagWire.write(out, entry.getKey());
            out.varInt(entry.getValue().ordinal());
            out.varInt(entry.getValue() == TagReplicationState.TAG_AND_COUNT_TO_ALL ? heldExplicitly(entry.getKey()) : 1);
        }
    }

    /** The owner's counts of the tags held as {@link TagReplicationState#COUNT_TO_OWNER} — Unreal's owner view. */
    private void writeOwnerTags(ESStateOut out) {
        List<GameplayTag> counted = new ArrayList<>(0);
        toldTags().forEach((tag, state) -> {
            if (state == TagReplicationState.COUNT_TO_OWNER) {
                counted.add(tag);
            }
        });
        out.varInt(counted.size());
        for (GameplayTag tag : counted) {
            TagWire.write(out, tag);
            out.varInt(heldExplicitly(tag));
        }
    }

    /**
     * Each tag some telling layer holds, with the highest state it is held under — Unreal promotes a tag used under
     * several states to the highest ({@code GameplayEffectTypes.cpp:792-808}). Ordered by name, so the bytes do not
     * move when nothing did.
     */
    private Map<GameplayTag, TagReplicationState> toldTags() {
        Map<GameplayTag, TagReplicationState> told = new TreeMap<>(Comparator.comparing(GameplayTag::name));
        for (var layer : tagLayers.entrySet()) {
            if (layer.getKey() == TagReplicationState.NONE) {
                continue;
            }
            layer.getValue().forEachExplicit((tag, count) -> told.merge(tag, layer.getKey(),
                    (a, b) -> a.ordinal() >= b.ordinal() ? a : b));
        }
        return told;
    }

    /** How many times the authority holds exactly {@code tag}, every layer together — the count Unreal sends. */
    private int heldExplicitly(GameplayTag tag) {
        int held = 0;
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            held += layer.explicitCount(tag);
        }
        return held;
    }

    /**
     * Takes what the authority tells everyone as this copy's told layer: what it holds that we do not is added,
     * what we hold that it does not is dropped, and every difference goes through the container so a listener hears
     * it as the change it is.
     *
     * <p>⚠️ On the owner's copy a {@link TagReplicationState#SIMULATED_TAG_ONLY} tag is skipped — it comes from an
     * effect the owner is sent itself — and a {@link TagReplicationState#COUNT_TO_OWNER} one keeps the count
     * {@link #readOwnerTags} set, rather than dropping to 1 for the moment between the two fields.
     */
    private void readTags(ESStateIn in) {
        boolean owner = isOwnerCopy();
        int count = in.varInt();
        Object2IntOpenHashMap<GameplayTag> incoming = new Object2IntOpenHashMap<>(Math.max(1, count));
        incoming.defaultReturnValue(0);
        for (int i = 0; i < count; i++) {
            GameplayTag tag = TagWire.read(in);
            TagReplicationState state = TagReplicationState.values()[Math.min(in.varInt(), TagReplicationState.values().length - 1)];
            int held = in.varInt();
            if (tag.isNone() || held <= 0 || owner && state == TagReplicationState.SIMULATED_TAG_ONLY) {
                continue;
            }
            int known = replicatedTags.explicitCount(tag);
            incoming.put(tag, owner && state == TagReplicationState.COUNT_TO_OWNER && known > 0 ? known : held);
        }
        List<GameplayTag> gone = new ArrayList<>(0);
        replicatedTags.forEachExplicit((tag, held) -> {
            if (!incoming.containsKey(tag)) {
                gone.add(tag);
            }
        });
        for (GameplayTag tag : gone) {
            replicatedTags.setCount(tag, 0);
        }
        for (var entry : incoming.object2IntEntrySet()) {
            replicatedTags.setCount(entry.getKey(), entry.getIntValue());
        }
    }

    /** The owner's counts, over the presence {@link #readTags} already took. */
    private void readOwnerTags(ESStateIn in) {
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            GameplayTag tag = TagWire.read(in);
            int held = in.varInt();
            if (!tag.isNone() && held > 0) {
                replicatedTags.setCount(tag, held);
            }
        }
    }

    /**
     * Whether this is the owner's client copy — Unreal's owning connection, which a skip-owner property never
     * reaches: the one {@link ESEntityRuntime#owningPlayer} plays on, which is where the owner-only fields go.
     */
    public boolean isOwnerCopy() {
        Entity host = hostEntity();
        return !isAuthority() && host != null && ESEntityRuntime.owningPlayer(host) instanceof Player player
                && player.isLocalPlayer();
    }

    @Override
    public String toString() {
        return "AbilitySystemComponent{local=" + localTags + ", replicated=" + replicatedTags + "}";
    }
}
