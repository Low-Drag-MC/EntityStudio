package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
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
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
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
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Thrown;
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
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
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
        com.lowdragmc.entitystudio.runtime.combat.HitReceiver,
        com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface {

    public static final String TYPE = "ability_system";

    /** A registration on {@link #addTagListener}, for removal. */
    public record TagRegistration(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
    }

    /** One count change of one tag, as {@link #ON_TAG_CHANGED} hands it over. */
    public record TagCountChanged(GameplayTag tag, int count, int previousCount) {
    }

    /**
     * <b>A tag's count on this body moved</b> — every count change of every tag, heard on the ability system the
     * script's object reaches ({@link AbilitySystems#of}). Unreal's {@code RegisterGenericGameplayTagEvent} is told only
     * as a tag comes and goes ({@code GameplayEffectTypes.cpp:872-878}); every change is what its per-tag
     * {@code AnyCountChange} hears, and this one hears it of every tag.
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

    /**
     * The level its attributes start at — what each attribute's level curve is read at as the sets are granted
     * ({@link AttributeDef#baseCurve}). Unreal's {@code InitAttributeSetDefaults(ASC, Group, Level, true)}, which a
     * project calls itself as a character spawns ({@code AttributeSet.cpp}); {@link #initAttributeSetDefaults} moves it.
     */
    @Configurable(name = "es.ability_system.attribute_level", tips = "es.ability_system.attribute_level.tips")
    @ConfigNumber(range = {1, 10000})
    private int attributeLevel = 1;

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

    /**
     * Each grant's source object as it crosses the wire, by the grant's handle — written once each time it is set
     * ({@link AbilitySpec#sourceObjectReference}), as an effect's context is: a source removed or collected afterwards
     * does not change what is sent, which would read as a change nobody declared.
     */
    private final Map<Integer, EncodedSource> sourceWire = new HashMap<>(0);

    private record EncodedSource(@Nullable java.lang.ref.WeakReference<Object> reference, @Nullable CompoundTag tag) {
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
     * The instances running under each grant, oldest first — Unreal's spec instance lists
     * ({@code GetAbilityInstances}): never more than one for a Per Actor grant, any number for a Per Execution one.
     *
     * <p>⚠️ By handle rather than by ability id, for the reason the handle exists at all: a body can
     * be granted the same ability twice, and the two run and end independently.
     */
    private final Map<Integer, List<AbilityActivation>> activations = new HashMap<>(0);
    /**
     * Each Per Actor grant's one instance, made as it is granted and used by every activation — Unreal's primary
     * instance ({@code CreateNewInstanceOfAbility} from {@code GiveAbility} / {@code OnGiveAbility},
     * {@code AbilitySystemComponent_Abilities.cpp:550-556}).
     */
    private final Map<Integer, AbilityActivation> primaryInstances = new HashMap<>(0);
    /**
     * What a Per Execution grant is asked before any run of it exists — whether an event should start it, that it was
     * given or taken away — which Unreal asks of the class default object ({@code :1796-1798}, {@code :580-589},
     * {@code :675-680}). One per grant here, and only for an ability that answers something: a Java one, made as it
     * is given; a graph with a {@code Should Respond To Event} entry, made on its first event. A graph that asks
     * nothing keeps none. What it is told it should not keep, as nothing should be kept on Unreal's CDO.
     */
    private final Map<Integer, AbilityActivation> defaultInstances = new HashMap<>(0);
    /**
     * What the abilities running have said may not start, counted — Unreal's {@code BlockedAbilityTags}
     * ({@code AbilitySystemComponent.h:1865-1866}): each run's {@code blockAbilitiesWithTag} counted once as it is set up
     * and taken off once as it ends, while it still blocks ({@link AbilityActivation#setShouldBlockOtherAbilities}).
     *
     * <p>⚠️ Counted, not rebuilt from what runs: a run may stop blocking while it runs, and a count is what lets its
     * blocks go on before its cancel set runs, as Unreal's do — a rebuild made inside that cancel used to wipe them.
     *
     * <p>⚠️ Separate from the body's own tags on purpose. These are not something the body <i>holds</i> — nothing should
     * see them in {@code ownedTags()}, no effect should match them. They are a question one ability asks about another,
     * and Unreal keeps them in their own container for the same reason. What effects block sits beside it
     * ({@link #effectBlockedAbilityTags}) only so that the debugger can say which; every gate asks both.
     */
    private final GameplayTagCountContainer abilityBlockedTags = new GameplayTagCountContainer();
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
     * What may not start, counted — what running abilities block, or with {@code byEffects} what effects on the body do.
     * The debugger's: gameplay asks {@link #areAbilityTagsBlocked}, which asks both.
     */
    public GameplayTagCountContainer blockedAbilityTagsForDebug(boolean byEffects) {
        return byEffects ? effectBlockedAbilityTags : abilityBlockedTags;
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
     * The same, into a container — Unreal's ability system answering its {@code IGameplayTagAssetInterface}: what a grant
     * whose source object is this body's ability system gives the effects its ability makes.
     */
    @Override
    public void getOwnedGameplayTags(GameplayTagContainer into) {
        if (into != null) {
            into.addAll(ownedTags());
        }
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
        changeTags(() -> layerFor(state).updateCount(tag, Math.max(0, count)));
        markToldTagsDirty(tag, state);
    }

    /**
     * Lets go of what {@link #addLooseTag(GameplayTag, int, TagReplicationState)} held, under the same state; never
     * below zero. What that state does not hold comes out of the others — Unreal keeps one container of counts
     * beside its replication bookkeeping, so a removal under the wrong state still lets go of the tag.
     */
    public void removeLooseTag(@Nullable GameplayTag tag, int count, TagReplicationState state) {
        if (tag == null || tag.isNone()) {
            return;
        }
        // one move however many layers it takes from, as in Unreal's one container: told once all of them have let go
        acrossLayers(List.of(tag), () -> {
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
        });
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
        changeTags(() -> replicatedTags.updateCount(tag, Math.max(0, count)));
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
        changeTags(() -> replicatedTags.updateCount(tag, -Math.max(0, count)));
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
        changeTags(() -> replicatedTags.setCount(tag, count));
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
     * Lets go of every one of the tags once — Unreal's {@code RemoveLooseGameplayTags}: as one change, whoever listens
     * told once all of them are off ({@code AbilitySystemComponent.cpp:830-872}).
     *
     * @param gameplayTags    the tags
     * @param shouldReplicate they were added as the server's
     * @return whether they were let go of — false for none, or when a client asked for replicated ones
     */
    @ScriptCallable(name = "removeLooseGameplayTags", category = "es_tags", keywords = "remove tags")
    public boolean removeLooseGameplayTags(ScriptContext context, GameplayTagContainer gameplayTags,
                                           boolean shouldReplicate) {
        boolean[] all = {!gameplayTags.isEmpty()};
        changeTags(() -> {
            for (GameplayTag tag : gameplayTags.explicit()) {
                all[0] &= changeLooseTag(context, tag, 1, shouldReplicate, false);
            }
        });
        return all[0];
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

    /**
     * Hears every tag — Unreal's {@code RegisterGenericGameplayTagEvent} with {@link EventType#NEW_OR_REMOVED}, the only
     * way Unreal's is told ({@code GameplayEffectTypes.cpp:872-878}); with {@link EventType#ANY_COUNT_CHANGE} it is ours,
     * told every count change of every tag ({@link #ON_TAG_CHANGED}'s).
     */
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
            takeOut(anyTagListeners, registration);
            return;
        }
        List<TagRegistration> on = tagListeners.get(registration.tag);
        if (on != null && takeOut(on, registration) && on.isEmpty()) {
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

    /** Who the change of the tags being made tells, gathered as its counts move — null while none is being made. */
    @Nullable
    private List<Runnable> gatheredTagTellings;
    /** Whether what the layers move goes unheard for now — a move across layers, told once it is over ({@link #acrossLayers}). */
    private boolean layersQuiet;

    /**
     * <b>One change of the body's tags, told once it is whole</b> — every count it moves gathers who that tells (the
     * tag's listeners and every parent's), and all of them are told after the last move: Unreal gathers the delegates of
     * a tag and of every parent before it calls one ({@code GameplayEffectTypes.cpp:847-899}, called at {@code :921-925}),
     * and those of every tag a container takes off together ({@code AbilitySystemComponent.cpp:830-872}) — one put on
     * goes a tag at a time ({@code :818-827}). Told as each count moved, a listener on a tag's parent would find the
     * tag's sibling, taken off with it, still held — and one a listener adds on a parent would be told of the very
     * change that added it.
     *
     * <p>A change made while one is told — a listener's, or an ability a tag started — is one of its own, told where it
     * is made, before the rest of this one: Unreal's nested update runs its delegates where it is made. ⚠️ And as in
     * Unreal, what the rest of this one tells is what it gathered, the counts as they moved
     * ({@code GameplayEffectTypes.cpp:875}, {@code :885}, {@code :893} take them by value): when what hears a tag come on
     * takes it off again, those still to hear its parent are told the parent went, and then that it came — and an
     * ability the parent's presence starts, starts.
     *
     * <p>⚠️ Nothing it tells throws out of it — no exception, no {@link LinkageError}: a listener's throw is its own
     * ({@link #tell}), an ability a tag starts that throws is said there and costs nobody else anything
     * ({@link #tagTriggeredAbilities}), and one it stops keeps its own end's ({@code AbilityActivation.end}) — the others
     * are told, and whoever made the change, a run putting on its owned tags, an effect going on, a script's Add Loose
     * Tag, a client reading what it was told, goes on. Unreal's loop over what it gathered calls every one, and a
     * Blueprint's error stays in its ability. Any other {@code Error} goes on out, the rest of what was gathered untold.
     */
    private void changeTags(Runnable change) {
        if (gatheredTagTellings != null || !hooked) {
            change.run();   // a part of the change being gathered — or nothing hears the layers yet
            return;
        }
        List<Runnable> gathered = new ArrayList<>(0);
        gatheredTagTellings = gathered;
        try {
            change.run();
        } finally {
            gatheredTagTellings = null;
        }
        for (Runnable telling : gathered) {
            telling.run();
        }
    }

    /**
     * <b>Counts taken from several layers, or moved between them, told as one move each</b> — what each of {@code tags}
     * and its parents is told is where it ends: a removal that takes from two layers is one step, as it is in Unreal's one
     * container, and a tag filed again under another state (an effect's, as the replication mode changes) is no step at
     * all.
     */
    private void acrossLayers(Iterable<GameplayTag> tags, Runnable move) {
        changeTags(() -> {
            boolean wasQuiet = layersQuiet;
            layersQuiet = true;
            try {
                move.run();
            } finally {
                layersQuiet = wasQuiet;
            }
            if (!hooked || wasQuiet) {
                return;
            }
            for (GameplayTag moved : tags) {
                for (GameplayTag each = moved; each != null && !each.isNone(); each = each.parent()) {
                    onLayerChanged(each);
                }
            }
        });
    }

    /**
     * <b>An ability a tag or an event started threw as it started</b> — said once for that ability, on this side and where
     * it threw, naming what started it, and let go: the others are started and told, and whoever changed the tag or sent
     * the event goes on, as Unreal's Blueprint error stays in its ability ({@code ThrowScriptException},
     * {@code ScriptCore.cpp:225-250}, logs it — every time, but for "Accessed None", which an editor build says at most
     * sixteen times an object name, {@code :237-241}, {@code :356-378}, {@code BaseEditor.ini:347} — and the script goes
     * on past it, or stops that frame for an abort, {@code :265-269}; whatever set the ability off goes on either way).
     *
     * <p>Kept here: an exception, and a {@link LinkageError} — an ability that reaches a class that is not there as it
     * starts (an optional mod missing), which is that ability broken and nothing else; one that cannot be made at all is
     * refused before it gets here ({@link #couldNotMake}). Any other {@code Error} goes on out.
     */
    private void triggeredThrew(AbilitySpec spec, String startedBy, Throwable thrown) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-triggered-threw-" + threwAt(spec.def().id(), thrown),
                thrown, "'{}', started by {}, threw as it started; the others went on without it", spec.def().id(),
                startedBy);
    }

    /**
     * A warning's key for {@code what} throwing: this side first — a world played alone runs the server's copy and the
     * client's in one game, and the one that threw first would keep the other's quiet — then the class it threw and
     * where, so a second fault in the same thing is said too.
     */
    String threwAt(String what, Throwable thrown) {
        StackTraceElement[] at = thrown.getStackTrace();
        return side() + "-" + what + "#" + thrown.getClass().getName() + "@" + (at.length > 0 ? at[0] : "");
    }

    /** Which copy this is, for a warning's key — {@link #threwAt}. */
    String side() {
        return isAuthority() ? "server" : "client";
    }

    /**
     * One layer moved a tag, its children included: who that tells is gathered — with the count {@link #tagCount} says
     * now, against the one the outside was last told — and told once the change is whole ({@link #changeTags}).
     *
     * <p>⚠️ Not worked out from the moving layer's before and after: on a client, a layer moving under the larger one
     * changes nothing anybody hears, and a change made while another is told moves from what that one gathered.
     */
    private void onLayerChanged(GameplayTag tag) {
        if (layersQuiet) {
            return;   // a move across layers, told once it is over
        }
        int newCombined = tagCount(tag);
        int oldCombined = reportedCounts.getInt(tag);
        if (newCombined == oldCombined) {
            return;   // a client's layer moved under the larger one
        }
        if (newCombined == 0) {
            reportedCounts.removeInt(tag);
        } else {
            reportedCounts.put(tag, newCombined);
        }
        boolean significant = (oldCombined == 0) != (newCombined == 0);
        List<Runnable> into = gatheredTagTellings;
        if (into != null) {
            gatherTellings(into, tag, newCombined, oldCombined, significant);
            return;
        }
        // a layer written outside a change — nothing here writes one so (a test or a debug view might): told as it comes
        List<Runnable> alone = new ArrayList<>(4);
        gatherTellings(alone, tag, newCombined, oldCombined, significant);
        alone.forEach(Runnable::run);
    }

    /**
     * Who one tag's move tells, in Unreal's order ({@code GameplayEffectTypes.cpp:870-897}): those hearing every tag,
     * then the tag's own hearing every count, then its own hearing it come and go, and last the abilities it starts and
     * stops — Unreal's {@code MonitoredTagChanged}, one of the tag's own of that kind. Each list is taken now, and told
     * the last added first, as Unreal's native broadcast is ({@code MulticastDelegateBase.h:299}).
     *
     * <p>⚠️ The abilities always last: Unreal's are bound where the first grant triggered by the tag bound them
     * ({@code AbilitySystemComponent_Abilities.cpp:613-619}), which comes before what a run of it listens with, and so
     * last — but before a listener of the tag that was there before that grant.
     */
    private void gatherTellings(List<Runnable> into, GameplayTag tag, int now, int was, boolean significant) {
        gather(into, anyTagListeners, tag, now, was, significant, null);
        List<TagRegistration> on = tagListeners.get(tag);
        if (on != null) {
            gather(into, on, tag, now, was, significant, EventType.ANY_COUNT_CHANGE);
            if (significant) {
                gather(into, on, tag, now, was, significant, EventType.NEW_OR_REMOVED);
            }
        }
        if (significant && !abilities.isEmpty()) {
            into.add(() -> tagTriggeredAbilities(tag, now));
        }
    }

    /**
     * Those of {@code from} this move tells — of {@code only} kind, or each as its kind asks — the last added first, each
     * told then only if it still listens ({@link #tellEach}).
     */
    private void gather(List<Runnable> into, List<TagRegistration> from, GameplayTag tag, int now, int was,
                        boolean significant, @Nullable EventType only) {
        for (int i = from.size() - 1; i >= 0; i--) {
            TagRegistration registration = from.get(i);
            boolean told = only != null ? registration.type == only
                    : registration.type == EventType.ANY_COUNT_CHANGE || significant;
            if (told) {
                into.add(() -> {
                    if (holds(from, registration)) {
                        tell(registration, tag, now, was);
                    }
                });
            }
        }
    }

    /**
     * <b>Every listener there as the telling began, the last added first — but not one taken out meanwhile</b>: one let
     * go of by a listener told before it (a task's chain ending the run its other waits belonged to, and starting it
     * again) is not told after it went, and does not act on the next run with the last run's state — a press sent to the
     * server under the new run's key, a chain run in it. One added meanwhile is not told this time.
     *
     * <p>⚠️ How that stands to Unreal's:
     * <ul>
     *   <li>the order is its native broadcast's, the last added first ({@code MulticastDelegateBase.h:299});</li>
     *   <li>its broadcasts made in place — an ability committed, a run's replicated signals and target data — skip what
     *       was unbound while they ran ({@code :288-310}): the same;</li>
     *   <li>its tag and gameplay-event dispatches broadcast copies taken first, and skip only what has become garbage —
     *       an ended task ({@code GameplayTask.cpp:220}): the same for a task, and stricter for anything else that
     *       listens (a script's binding another script let go of is not told here);</li>
     *   <li>held is by identity, so one taken out and added back as the same object meanwhile is told, where Unreal's
     *       new binding would not be.</li>
     * </ul>
     *
     * <p>⚠️ And each told whatever another throws ({@link #listenerThrew}).
     *
     * @param what what they are told, for the warning
     */
    private <T> void tellEach(String what, List<T> listeners, Consumer<T> tell) {
        if (!listeners.isEmpty()) {
            tellEach(what, listeners, new ArrayList<>(listeners), tell);
        }
    }

    /** The same, over what was taken from {@code listeners} before — the caller took it with others, before any told. */
    private <T> void tellEach(String what, List<T> listeners, List<T> taken, Consumer<T> tell) {
        for (int i = taken.size() - 1; i >= 0; i--) {
            T listener = taken.get(i);
            if (holds(listeners, listener)) {
                try {
                    tell.accept(listener);
                } catch (RuntimeException | LinkageError e) {
                    listenerThrew(what, e);
                }
            }
        }
    }

    /**
     * One of the things waiting on {@code what} threw as it was told — and only that one lost, said once: the others are
     * told, and whatever told them goes on — a commit, a client's aim or press read off the wire, a confirm — as a
     * Blueprint's broken handler costs Unreal's broadcast nothing. What is kept is what {@link #triggeredThrew} keeps.
     */
    void listenerThrew(String what, Throwable thrown) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("asc-listener-threw-" + threwAt(what, thrown), thrown,
                "something waiting on {} threw; the others are told all the same", what);
    }

    /**
     * Whether {@code listener} is still in {@code listeners} — by identity, as {@link #takeOut} takes one out: a
     * registration is a record, and the same listener registered twice under one tag and kind is two equal ones.
     */
    private static boolean holds(List<?> listeners, Object listener) {
        for (Object held : listeners) {
            if (held == listener) {
                return true;
            }
        }
        return false;
    }

    /** Takes {@code listener} itself out — not the first one equal to it, which {@code remove} would. */
    private static boolean takeOut(List<?> listeners, Object listener) {
        for (int i = 0; i < listeners.size(); i++) {
            if (listeners.get(i) == listener) {
                listeners.remove(i);
                return true;
            }
        }
        return false;
    }

    /**
     * One listener told — and only that one lost if it throws, said once: the others are told, the change goes on to
     * the abilities it starts and stops, and whatever made it finishes — a run letting go of its owned tags, an effect
     * coming off — as a Blueprint's broken handler costs Unreal's broadcast nothing. A listener that threw used to stop
     * a run's end half-way: the rest of its tags held, its grant counted active for good. What is kept is what
     * {@link #triggeredThrew} keeps.
     */
    private void tell(TagRegistration registration, GameplayTag tag, int now, int was) {
        try {
            registration.listener.onTagCountChanged(tag, now, was);
        } catch (RuntimeException | LinkageError e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("asc-tag-listener-threw-" + threwAt(tag.name(), e), e,
                    "something listening to '{}' threw; the change goes on without it", tag.name());
        }
    }

    /**
     * <b>The abilities a tag starts, and the ones it stops</b> — Unreal's {@code MonitoredTagChanged}
     * ({@code AbilitySystemComponent_Abilities.cpp:2668-2693}), transcribed.
     *
     * <ul>
     *   <li><b>The count went above zero</b> — try to activate, for <i>both</i> kinds of tag
     *       trigger (and an event trigger beside one, below). The event the graph sees carries the count as its
     *       magnitude, which is Unreal's {@code EventData.EventMagnitude = NewCount}.</li>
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
     *
     * <p>⚠️ Only grants a tag trigger names the tag on are looked at — Unreal's {@code OwnedTagTriggeredAbilities[Tag]}
     * ({@code :2651-2653}, filed by {@code RegisterAbilityTriggers}, {@code :598-602}) — but on each of those, every
     * trigger naming it answers, an event trigger included ({@code :2668-2683} asks the source only of a cancel): a grant
     * triggered both by the tag coming on and by an event of the same name is tried twice as the tag comes, as in
     * Unreal. One triggered by the event alone is not tried by the tag.
     */
    private void tagTriggeredAbilities(GameplayTag tag, int newCount) {
        if (abilities.isEmpty()) {
            return;
        }
        for (AbilitySpec spec : abilities.toArray(new AbilitySpec[0])) {
            if (!monitors(spec, tag) || !hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                continue;
            }
            // every trigger of it that names the tag, as Unreal's loop over them does (:2668-2692): one put on and one
            // present, both on the tag, try to start it twice as it comes and cancel it as it goes — the grant's own
            // DynamicAbilityTriggers included (:2666-2667)
            for (AbilityTrigger trigger : spec.triggers()) {
                if (!trigger.tag().equals(tag)) {
                    continue;
                }
                if (newCount > 0) {
                    try {
                        // the count as the magnitude, and the body as both ends — Unreal's
                        // `EventData.EventMagnitude = NewCount` (AbilitySystemComponent_Abilities.cpp:2678),
                        // with no key: Unreal passes FPredictionKey() here, not the scoped one
                        internalTryActivateAbility(spec.handle(), PredictionKey.NONE, GameplayEventData.of(
                                tag, hostEntity(), hostEntity(), newCount));
                    } catch (RuntimeException | LinkageError e) {
                        // its own: the others are still started and stopped, and whoever changed the tag goes on
                        triggeredThrew(spec, "'" + tag.name() + "' coming on", e);
                    }
                } else if (trigger.source() == AbilityTrigger.Source.OWNED_TAG_PRESENT) {
                    // "Try to cancel, but only if the type is right" (:2687-2690): each run that may be cancelled — an end
                    // keeps its own throws (AbilityActivation.end)
                    cancelAbilitySpec(spec, null);
                }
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
        // the bases at this body's level first, then the ceilings over what they come to — and ⚠️ after every grant, not
        // per set: health's ceiling is max health, and the two can arrive from different sets
        setBasesAtLevel(attributeLevel, true);
        AttributeSets.installCeilings(attributes, isAuthority());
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
     * <b>Every running ability cancelled as the body stops</b> — the first half of Unreal's {@code DestroyActiveState}
     * from {@code OnComponentDestroyed} ({@code AbilitySystemComponent_Abilities.cpp:117-119, 1386-1400}); its
     * {@code ClearAllAbilities} half is {@link #onDestroy}. What a run
     * put in the world — a target actor, a reticle, a pushed mapping context — is not on this tree and would
     * outlive it, and its {@code On End} is where the graph takes it back.
     *
     * <p>⚠️ Who is told is {@link #tellsTheOtherSide}'s: nobody, as a tree is thrown away — the authority's owner goes
     * with it, and a client's dropped tree leaves the server's runs to the server; a client copy switched off leaves the
     * server's runs to it, and tells nothing of what its runs do as they go; the authority switched off tells its owner
     * each cancel — the switch is not sent, and the owner's copies would run on with nothing to end them. ⚠️ On {@code onDisable}, the component's release point, where Unreal waits for
     * destruction — so a body switched off loses its running abilities too, which a component that no longer ticks
     * could not have kept anyway; and begins none while it is off ({@link #whyNotActivate}), a run being set up as it was
     * switched off included ({@link #callActivateAbility}), nor one the server starts for it
     * ({@link #clientActivateAbilitySucceed}).
     */
    @Override
    public void onDisable() {
        // the side, while the tree can still say: onDestroy comes after the owner is cleared
        wasAuthority = isAuthority();
        for (AbilityActivation run : allRunning()) {
            // cancelled if it may be, and otherwise ended — Unreal's CancelAbilities, then ClearAllAbilities "because not
            // all abilities CanBeCanceled()" (AbilitySystemComponent_Abilities.cpp:1398-1406): a body switched off keeps
            // no run, cancellable or not
            if (!run.cancel(true)) {
                run.end(false, true);
            }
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

    /** What {@link #onDisable} found this copy to be — see {@link #onDestroy}. */
    private boolean wasAuthority;

    /**
     * <b>The body is gone, and its grants with it</b> — the rest of Unreal's {@code DestroyActiveState}: on the
     * authority, {@code ClearAllAbilities} ({@code AbilitySystemComponent_Abilities.cpp:1404-1409}), so every
     * ability is told it was taken away ({@code OnRemoveAbility}, {@code :456-459}) — what a Java ability let go of
     * in {@code onRemoveAbility} it took in {@code onGiveAbility}, and a body that is despawned and made again would
     * otherwise leak it each time. Its runs ended already, in {@link #onDisable}.
     */
    @Override
    public void onDestroy() {
        if (wasAuthority) {
            for (AbilitySpec spec : List.copyOf(abilities)) {
                // one already being taken away — the body despawned from inside its own revoke — is told by that
                if (!spec.isPendingRemove()) {
                    onRemoveAbility(spec);
                }
            }
            abilities.clear();
        }
        super.onDestroy();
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

    /** The level its attributes were last set at — {@link #initAttributeSetDefaults}. */
    public int attributeLevel() {
        return attributeLevel;
    }

    /** The level its attributes start at, set before it loads — the Attribute Level an author sets in the inspector. */
    public void setAttributeLevel(int level) {
        attributeLevel = Math.max(1, level);
    }

    /**
     * Sets its attributes' bases to what their level curves give at {@code level} — Unreal's
     * {@code InitAttributeSetDefaults} ({@code AttributeSet.cpp:674-720}, {@code FAttributeSetInitterDiscreteLevels}): a
     * level gained, or with {@code initialInit} a body starting over — respawned, say — as it started. An attribute with
     * no curve is left as it is, as Unreal leaves one its tables do not name, and so is one whose curve does not reach
     * {@code level} (said once); one that is set only at first ({@link AttributeDef#initialOnly}) is left as it is too
     * unless {@code initialInit} — Unreal's {@code ShouldInitProperty}. Each base is brought under its ceiling, and a
     * ceiling raised lets it rise. A level below one sets nothing and says so, as Unreal's skips a level its tables have
     * not got ({@code :691-696}). The server's: its clients are sent the numbers.
     *
     * <p>⚠️ A node of ours: Unreal's is reached from C++ alone, through the ability system globals' initter.
     *
     * @param level       the level, one at the least
     * @param initialInit whether to set what is set only at first as well — Unreal's {@code bInitialInit}, as a body
     *                    starts: health refilled
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void initAttributeSetDefaults(int level, boolean initialInit) {
        if (!isAuthority()) {
            return;
        }
        if (level < 1) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-level-below-one",
                    "[es] Init Attribute Set Defaults at level {}: there is no level below one — nothing set", level);
            return;
        }
        setBasesAtLevel(level, initialInit);
        markStateDirty();
    }

    /**
     * The bases at {@code level}: a ceiling's before what is under it, and a ceiling's own ceiling before that — so an
     * attribute under one is bounded by its new value. {@code initial} sets the ones set only at first as well.
     *
     * <p>⚠️ Not ceilings and then the rest: max health under a cap is both, and set before the cap it would be held
     * under the cap's old value — a ceiling that rises lets what is under it rise but does not raise it.
     */
    private void setBasesAtLevel(int level, boolean initial) {
        attributeLevel = Math.max(1, level);
        Map<String, Integer> depth = new HashMap<>();
        for (String id : attributes.ids()) {
            depth.put(id, ceilingsOver(id));
        }
        List<String> order = new ArrayList<>(depth.keySet());
        order.sort(Comparator.comparingInt(depth::get));
        for (String id : order) {
            AttributeDef def = attributes.def(id);
            if (def == null || def.baseCurve() == null || def.meta() || (def.initialOnly() && !initial)) {
                continue;
            }
            if (!def.hasBaseAt(attributeLevel)) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("attribute-level-" + id,
                        "[es] the attribute '{}' has no base at level {} — its level curve runs from {} to {}; left "
                                + "as it is", id, attributeLevel, def.baseCurve().startTime(), def.baseCurve().endTime());
                continue;
            }
            attributes.setBase(id, def.baseAt(attributeLevel));
        }
    }

    /** How many ceilings stand over {@code id}, one over another. Ceilings that go round in a circle stop at the count. */
    private int ceilingsOver(String id) {
        int bound = attributes.ids().size();
        int depth = 0;
        AttributeDef def = attributes.def(id);
        while (def != null && def.hasMaxAttribute() && depth < bound) {
            depth++;
            def = attributes.def(def.maxAttribute());
        }
        return depth;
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
        return grantAbility(AbilitySpec.Grant.of(ability).withLevel(level).withInputId(inputId));
    }

    /**
     * The same, with triggers of this grant's own beyond its ability's — Unreal's spec {@code DynamicAbilityTriggers}
     * ({@code GameplayAbilitySpec.h}), registered with the ability's own as it is given
     * ({@code AbilitySystemComponent_Abilities.cpp:577-578}) and told to the owner's client with the grant: a body whose
     * copy of an ability also answers an event the asset does not name.
     */
    public int grantAbility(AbilityDef ability, int level, int inputId, List<AbilityTrigger> dynamicAbilityTriggers) {
        return grantAbility(AbilitySpec.Grant.of(ability).withLevel(level).withInputId(inputId)
                .withDynamicAbilityTriggers(dynamicAbilityTriggers));
    }

    /**
     * The same, from something — Unreal's {@code GiveAbility(FGameplayAbilitySpec(Class, Level, InputID, SourceObject))}
     * ({@code GameplayAbilityTypes.cpp:316-342}): every effect the ability makes says it came from {@code sourceObject}
     * and carries its tags ({@code GameplayAbility.cpp:1392-1399}, {@code :1907-1928}). ⚠️ Held weakly, as Unreal's is:
     * something somebody else keeps alive — a body, an item, an object of a tree.
     */
    public int grantAbility(AbilityDef ability, int level, int inputId, @Nullable Object sourceObject) {
        return grantAbility(AbilitySpec.Grant.of(ability).withLevel(level).withInputId(inputId)
                .withSourceObject(sourceObject));
    }

    /**
     * <b>Gives this body a grant built in full</b> — Unreal's {@code GiveAbility(FGameplayAbilitySpec)}
     * ({@code AbilitySystemComponent_Abilities.cpp:292-331}) with the spec its caller filled in: its level, input,
     * source object, dynamic source tags, set-by-caller numbers and triggers are all in place before its ability is told
     * it was given. The server's, as every grant is.
     *
     * @return the grant's handle, or 0 when it was not given
     */
    public int grantAbility(AbilitySpec.Grant grant) {
        return grant(grant, 0);
    }

    /**
     * @param effectHandle the active effect granting it, or 0 — linked before the ability is told it was given, as
     *                     Unreal's {@code OnGiveAbility} links it ({@code AbilitySystemComponent_Abilities.cpp:560-575})
     */
    private int grant(AbilitySpec.Grant grant, int effectHandle) {
        AbilityDef ability = grant.ability();
        if (!isAuthority()) {
            // Unreal's GiveAbility: "called on ability %s on the client, not allowed!"
            // (AbilitySystemComponent_Abilities.cpp:301-306) — the grant is the server's, and its
            // owner's client is told
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-grant-client-" + ability.id(),
                    "a client asked to grant '{}'; only the server grants abilities — its owner is told", ability.id());
            return 0;
        }
        AbilitySpec spec = new AbilitySpec(nextHandle++, ability, grant.level(), grant.inputId());
        spec.setGameplayEffectHandle(effectHandle);
        // and the effect says it made this grant, which its copies are told — Unreal's OnGiveAbility
        // (AbilitySystemComponent_Abilities.cpp:560-572)
        ActiveEffect granting = effectHandle > 0 ? effects.byHandle(effectHandle) : null;
        if (granting != null) {
            granting.addGrantedAbilityHandle(spec.handle());
        }
        spec.setDynamicAbilityTriggers(grant.dynamicAbilityTriggers());
        spec.setSourceObject(grant.sourceObject());
        spec.dynamicSpecSourceTags().addAll(grant.dynamicSpecSourceTags());
        spec.setByCallerTagMagnitudes().putAll(grant.setByCallerTagMagnitudes());
        abilities.add(spec);
        onGiveAbility(spec);
        markStateDirty();
        // :326, after it was told it was given — unless that took it away again
        if (ability(spec.handle()) == spec) {
            markAbilitySpecDirty(spec);
        }
        return spec.handle();
    }

    /**
     * <b>A grant arrives</b> — Unreal's {@code OnGiveAbility} ({@code AbilitySystemComponent_Abilities.cpp:542-590}),
     * on the server as it grants and on the owner's client as it hears of the grant ({@code PostReplicatedAdd}): a
     * Per Actor grant's instance is made, the tag triggers are hooked, and the ability is told it was given.
     *
     * <p>⚠️⚠️⚠️ The hooks are load-bearing: they are installed lazily, by whoever first asks to listen. An ability
     * triggered by a tag is not a listener, so without this it depended on SOMETHING ELSE on the same body happening
     * to want tag events — and answered nothing at all on a body where nothing did.
     *
     * <p>Told on the Per Actor instance, or for a Per Execution grant on the one it is asked things on (Unreal's CDO)
     * — made for that only when its body hears it: a graph has no such entry, and building one to tell it nothing is
     * the cost Unreal's shared CDO does not pay.
     *
     * <p>⚠️ One that cannot be made — a Java ability reaching a class that is not there (an optional mod missing), a
     * constructor that throws — is said once and given all the same ({@link #couldNotMake}): what gives it goes on, the
     * rest of a body's grants and the rest of the state a client reads included, as Unreal's instance is an object it
     * always gets.
     */
    private void onGiveAbility(AbilitySpec spec) {
        // first: what follows is code of the ability's own. Its own triggers and its grant's, as Unreal registers both
        // (AbilitySystemComponent_Abilities.cpp:577-578)
        for (AbilityTrigger trigger : spec.triggers()) {
            if (trigger.source() != AbilityTrigger.Source.GAMEPLAY_EVENT) {
                ensureHooks();
                break;
            }
        }
        if (!hearsGiven(spec)) {
            return;
        }
        try {
            abilitySource(spec);   // made, and told it was given (tellGiven)
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
        }
    }

    /** Whether a grant has an instance told it was given and taken away — its Per Actor one, or a Java one's "CDO". */
    private static boolean hearsGiven(AbilitySpec spec) {
        return spec.def().settings().net().instancedPerActor() || AbilityActivation.hearsGiveAndRemove(spec);
    }

    /**
     * Before a start goes on: the grant's own instance — Per Actor, or a Per Execution one's "CDO" — when its give could
     * not make it, made now and told it was given ({@link #tellGiven}), before the start asks it anything or runs
     * anything: by name, by input, by an event or by the other side, every start runs an ability told it was given.
     * What making it throws goes to the caller ({@link #couldNotMake}); what its giving did to the grant and the body,
     * the caller asks about after.
     */
    private void madeAsGiven(AbilitySpec spec) {
        if (hearsGiven(spec) && !toldGiven.contains(spec.handle())) {
            abilitySource(spec);
        }
    }

    /**
     * <b>Whether it may start, now</b> — {@link #canActivateAbility}, asked by a start of {@code source}, with why given
     * to {@code relevant}: a gate that cannot be asked — a cost's own calculation that throws (a Java magnitude), a Java
     * ability's own answer that throws — refuses, said once, as an event that cannot be judged does
     * ({@code AbilityActivation.shouldRespondToEvent}); so a client that asked is answered, where a throw from here used
     * to leave its prediction waiting on nothing, and a press on a client is refused there as it is on the server.
     */
    private boolean mayActivate(AbilitySpec spec, @Nullable AbilityActivation source, @Nullable GameplayEventData event,
                                @Nullable GameplayTagContainer relevant) {
        try {
            return refusal(spec, source, event == null ? null : event.instigatorTags(),
                    event == null ? null : event.targetTags(), relevant) == null;
        } catch (RuntimeException | LinkageError e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-gate-threw-" + threwAt(spec.def().id(), e), e,
                    "whether '{}' may start could not be asked — what it asks threw; the start is refused",
                    spec.def().id());
            return false;
        }
    }

    /** The grants whose kept instance was told it was given — the only ones whose instance is told it was taken away. */
    private final java.util.Set<Integer> toldGiven = new java.util.HashSet<>(0);

    /**
     * The kept instance just made for a grant is told it was given, once — as Unreal tells its {@code OnGiveAbility} at
     * the grant ({@code AbilitySystemComponent_Abilities.cpp:580-589}): there, and for one that could not be made then
     * ({@link #couldNotMake}), as its next start first makes it ({@link #madeAsGiven}), before anything is asked of it
     * or run on it.
     *
     * <p>⚠️ So made late, it is told inside that start — on the server inside the window of the client that asked, as
     * Unreal's {@code OnGiveAbility} can be too: what its giving puts on carries that client's key; and what its giving
     * does to the grant is asked about again before the start goes on. A passive that starts itself as it is given starts
     * there: a Per Actor one that does not retrigger then refuses the start that made it (it is running), one that
     * retriggers is ended by it — told to the other side — and run again, and a Per Execution one runs that start beside
     * it. ⚠️ One that nothing ever starts — a passive that only starts itself as it is given —
     * is not made again, and so never told: ours, as Unreal has no instance it cannot make.
     */
    private void tellGiven(AbilitySpec spec, AbilityActivation instance) {
        if (hearsGiven(spec) && toldGiven.add(spec.handle())) {
            instance.onGiveAbility();
        }
    }

    /**
     * <b>An ability that could not be made</b> — its Java class reaches one that is not there (an optional mod
     * missing), or its constructor threw: said once for this side, the ability and where it threw. Given, it is given
     * all the same; a start that cannot make it is refused — as one with nothing to run is ({@link #warnNothingToRun})
     * — and every start tries again. Making it is not its body's start: what its {@code onActivate} throws still goes
     * to whoever asked for the start (see {@link #callActivateAbility}).
     */
    private void couldNotMake(AbilitySpec spec, Throwable thrown) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-make-threw-" + threwAt(spec.def().id(), thrown),
                thrown, "'{}' could not be made; it is given all the same, and a start that cannot make it is refused",
                spec.def().id());
    }

    /**
     * <b>A grant goes</b> — Unreal's {@code OnRemoveAbility} ({@code AbilitySystemComponent_Abilities.cpp:624-739}),
     * on the server as it revokes and on the owner's client as it hears the grant has gone
     * ({@code PreReplicatedRemove}): every run of it is <b>ended</b> — not cancelled, and told to the other side
     * ({@code bReplicateEndAbility} for an ability that does not replicate itself, which none here does) — and then
     * the ability is told it was taken away, and its instances go.
     *
     * <p>⚠️ Not a cancel. It used to be one ("taken away is not finished"), which was ours: Unreal's On End hears
     * {@code bWasCancelled = false} for a grant revoked under it, on both copies.
     */
    private void onRemoveAbility(AbilitySpec spec) {
        spec.setPendingRemove(true);
        for (AbilityActivation run : activations(spec.handle())) {
            run.end(false, true);
        }
        // the instance it was told it was given on — not one made now: nothing anybody wrote is built on the way out,
        // and an ability that was never told it was given is not told it was taken away (tellGiven)
        AbilityActivation told = spec.def().settings().net().instancedPerActor() ? primaryInstances.get(spec.handle())
                : AbilityActivation.hearsGiveAndRemove(spec) ? defaultInstances.get(spec.handle()) : null;
        if (toldGiven.remove(spec.handle()) && told != null) {
            told.onRemoveAbility();
        }
        primaryInstances.remove(spec.handle());
        defaultInstances.remove(spec.handle());
        askingNothing.remove(spec.handle());
        // and the effect that granted it no longer says it did — Unreal's OnRemoveAbility, on the authority
        // (AbilitySystemComponent_Abilities.cpp:721-735); an effect already gone has nothing to say
        ActiveEffect granting = spec.gameplayEffectHandle() > 0 ? effects.byHandle(spec.gameplayEffectHandle()) : null;
        if (granting != null) {
            granting.removeGrantedAbilityHandle(spec.handle());
            markStateDirty();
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

    /** Those hearing one tag alone, by it — Unreal's {@code GenericGameplayEventCallbacks}. */
    private final Map<GameplayTag, List<EventRegistration>> exactEventListeners = new HashMap<>(0);
    /**
     * Those hearing a tag and every tag under it, by it — Unreal's {@code GameplayEventTagContainerDelegates}: one entry
     * per tag, in the order the first of its listeners came, gone once the last has
     * ({@code AbilitySystemComponent_Abilities.cpp:2607-2643}) — so one listened on again comes last.
     */
    private final Map<GameplayTag, List<EventRegistration>> eventListeners = new java.util.LinkedHashMap<>(0);

    /**
     * Hears events sent to this body with {@code tag} or any tag under it — Unreal's
     * {@code AddGameplayEventTagContainerDelegate} in its single-tag form; with no tag ({@link GameplayTag#NONE}), every
     * event, as Unreal's empty filter does ({@code AbilitySystemComponent_Abilities.cpp:2598}).
     */
    public EventRegistration addEventListener(GameplayTag tag, EventListener listener) {
        return addEventListener(tag, false, listener);
    }

    /**
     * The same, and with {@code exact} only {@code tag} itself — Unreal's
     * {@code GenericGameplayEventCallbacks}, which {@code HandleGameplayEvent} looks up by the event's own
     * tag ({@code AbilitySystemComponent_Abilities.cpp:2587-2592}). What {@code Wait Gameplay Event} uses by default.
     */
    public EventRegistration addEventListener(GameplayTag tag, boolean exact, EventListener listener) {
        EventRegistration registration = new EventRegistration(tag, exact, listener);
        (exact ? exactEventListeners : eventListeners).computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return registration;
    }

    public void removeEventListener(@Nullable EventRegistration registration) {
        if (registration == null) {
            return;
        }
        Map<GameplayTag, List<EventRegistration>> by = registration.exact() ? exactEventListeners : eventListeners;
        List<EventRegistration> on = by.get(registration.tag());
        if (on != null && takeOut(on, registration) && on.isEmpty()) {
            by.remove(registration.tag());
        }
    }

    /** How many event listeners are registered — the leak reading, as {@link #tagListenerCount}. */
    public int eventListenerCount() {
        int total = 0;
        for (List<EventRegistration> on : exactEventListeners.values()) {
            total += on.size();
        }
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
     * <p>⚠️ <b>Hierarchical</b> for the abilities it triggers and for a listener that is not exact: an event sent as
     * {@code event.hit.critical} starts an ability triggered by {@code event.hit} and reaches a wait on it with Only
     * Match Exact off — that is what makes a tag a tag rather than a string, and Unreal matches the same way. An exact
     * listener (Wait Gameplay Event's default) hears its own tag only.
     *
     * @return how many abilities it started — Unreal's {@code TriggeredCount}
     *         ({@code AbilitySystemComponent_Abilities.cpp:2566-2604}); those told are not counted
     */
    public int handleGameplayEvent(GameplayEventData event) {
        if (event == null) {
            return 0;
        }
        // ⚠️ one sent with no tag goes on too, as Unreal's (:2564-2604) has no such return: it starts nothing, and reaches
        // those listening with no tag
        int started = triggerAbilities(event);
        // ⚠️ Unreal's order (AbilitySystemComponent_Abilities.cpp:2587-2601): those hearing the event's own tag alone, then
        // each tag it is under in the order those were first listened on — those lists all taken once the first are told,
        // so one added to them by those is told too, and each list told the last added first; one listening with no tag
        // hears every event (:2598). Each told only while it still listens (tellEach): a listener may end the ability it
        // belongs to, taking its run's other waits out
        List<EventRegistration> exact = exactEventListeners.get(event.tag());
        if (exact != null) {
            tellEach("a gameplay event", exact, registration -> hear(registration, event));
        }
        List<List<EventRegistration>> under = new ArrayList<>(0);
        List<List<EventRegistration>> taken = new ArrayList<>(0);
        for (var entry : eventListeners.entrySet()) {
            if (entry.getKey().isNone() || event.tag().matches(entry.getKey())) {
                under.add(entry.getValue());
                taken.add(new ArrayList<>(entry.getValue()));
            }
        }
        for (int i = 0; i < under.size(); i++) {
            tellEach("a gameplay event", under.get(i), taken.get(i), registration -> hear(registration, event));
        }
        return started;
    }

    /**
     * One listener told an event — and only that one lost if it throws, said once, as a tag's listener is ({@link #tell}):
     * the others hear it, and whatever sent it goes on.
     */
    private void hear(EventRegistration registration, GameplayEventData event) {
        try {
            registration.listener().onGameplayEvent(event);
        } catch (RuntimeException | LinkageError e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("asc-event-listener-threw-" + threwAt(event.tag().name(), e),
                    e, "something listening for '{}' threw; the others hear it all the same", event.tag().name());
        }
    }

    /**
     * The abilities whose triggers name this event, started — Unreal's walk up the event's tag
     * ({@code AbilitySystemComponent_Abilities.cpp:2569-2585}): those triggered by the tag itself, then by each tag above
     * it, and on each in the order they were granted; each tried by {@code TriggerAbilityFromGameplayEvent}
     * ({@code :2496-2528}) — only on the copy that has the network authority to run it, and under whatever key is in
     * force.
     *
     * <p>⚠️ Once per tag it is triggered on, as Unreal lists a grant under every tag its triggers name: an ability
     * triggered by both {@code event.hit} and {@code event.hit.crit} is tried twice for an {@code event.hit.crit} — a
     * second run of one instanced per execution, a restart of one per actor that retriggers.
     *
     * <p>⚠️ The grants as the event came: one given while it is handled is not started by it, as Unreal's ability list
     * lock holds a grant back until the event is done ({@code :2568}, {@code :308-314}). And one that throws as it starts
     * costs nobody else anything ({@link #triggeredThrew}): the others are tried, the listeners hear the event, and
     * whoever sent it goes on.
     */
    private int triggerAbilities(GameplayEventData event) {
        int started = 0;
        AbilitySpec[] granted = abilities.toArray(new AbilitySpec[0]);
        for (GameplayTag level = event.tag(); level != null && !level.isNone(); level = level.parent()) {
            for (AbilitySpec spec : granted) {
                if (!triggeredOn(spec, level) || !hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                    continue;   // "the server or client will handle activating the trigger"
                }
                try {
                    if (internalTryActivateAbility(spec.handle(), scopedPredictionKey, event)) {
                        started++;
                    }
                } catch (RuntimeException | LinkageError e) {
                    triggeredThrew(spec, "event '" + event.tag().name() + "'", e);
                }
            }
        }
        return started;
    }

    /** Whether a tag trigger of the grant names {@code tag} — Unreal's {@code OwnedTagTriggeredAbilities[Tag]} holds it. */
    private static boolean monitors(AbilitySpec spec, GameplayTag tag) {
        for (AbilityTrigger trigger : spec.triggers()) {
            if (trigger.source() != AbilityTrigger.Source.GAMEPLAY_EVENT && trigger.tag().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a gameplay event sent as {@code tag} itself is one of the grant's triggers. */
    private static boolean triggeredOn(AbilitySpec spec, GameplayTag tag) {
        for (AbilityTrigger trigger : spec.triggers()) {
            if (trigger.source() == AbilityTrigger.Source.GAMEPLAY_EVENT && trigger.tag().equals(tag)) {
                return true;
            }
        }
        return false;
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
        // ⚠️ Once: a run ending on the way out may itself take the grant away (Remove After Activation, an On End that
        // revokes), and a second removal would tell the ability it was taken away twice — Unreal's PendingRemove
        if (spec.isPendingRemove()) {
            return false;
        }
        spec.setPendingRemove(true);
        markStateDirty();
        if (spec.isActivating()) {
            // ⚠️⚠️ A run of it is being activated — the revoke was made from inside that: from its setting up (a tag it
            // puts on, an ability its cancel set ends) or from its On Activate (an instant ability Remove After
            // Activation takes away as it ends). Unreal locks the ability list over the whole activation
            // (AbilitySystemComponent_Abilities.cpp:1723-1724), and a ClearAbility made inside waits for the lock
            // (:516-524): the run begins, and is ended as the grant goes once its activation is through
            // (callActivateAbility). Nothing starts it meanwhile — it is marked as going. (Unreal's lock covers every grant
            // of the body; this waits only for the grant being activated.)
            spec.setRemovedOnceActivated(true);
            return true;
        }
        removeGrant(spec);
        return true;
    }

    /**
     * <b>The grant goes</b> — what a revoke does past its refusals: its runs ended and the ability told
     * ({@link #onRemoveAbility}), then the spec gone.
     *
     * <p>⚠️ Its runs ended first — Unreal's {@code OnRemoveAbility} before the spec goes: a run left going would keep
     * what it claimed held by a grant nothing can reach any more. Nothing in that throws past it: an end goes on past
     * whatever its teardown runs into ({@code AbilityActivation.letGo}, {@link #tell}), the hook is said once, and
     * nothing anybody wrote is made for it — so there is no {@code finally} to leave a grant marked as going for good.
     */
    private void removeGrant(AbilitySpec spec) {
        onRemoveAbility(spec);
        // already gone when the body went from inside that (onDestroy) — taken away all the same
        abilities.remove(spec);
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
     * <p>⚠️ A second activation while one runs is the instancing policy's to answer, as in Unreal: an
     * {@code InstancedPerExecution} ability (the default) runs again beside the first; an {@code InstancedPerActor}
     * one is refused, unless it retriggers ({@code bRetriggerInstancedAbility}, off) — an ability that restarts
     * itself on every press is a specific thing a designer asks for, not what a mashed key should do.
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
        // nor anything on a body switched off — not even sent to the other side to start (whyNotActivate)
        if (!isKept()) {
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
            if (!allowRemoteActivation) {
                return false;
            }
            // asked here first, as Unreal's client does (AbilitySystemComponent_Abilities.cpp:1660-1676) — of the
            // instance that answers for the grant, made (and told it was given) if its give could not make it; one that
            // cannot be made is refused, as a start that cannot make it is
            AbilityActivation source;
            try {
                madeAsGiven(spec);
                if (ability(handle) != spec || !isKept()) {
                    return false;
                }
                source = spec.def().settings().net().instancedPerActor() ? abilitySource(spec) : questionSource(spec);
            } catch (RuntimeException | LinkageError e) {
                couldNotMake(spec, e);
                return false;
            }
            GameplayTagContainer refused = new GameplayTagContainer();
            if (mayActivate(spec, source, null, refused)) {
                // no key: the server makes its own for what nobody predicted
                rpc(SERVER_TRY_ACTIVATE, handle, spec.isInputPressed(), 0, new CompoundTag());
                return true;
            }
            // told here, with what the gates said — no tag of Can Activate's stands in for nothing (:1673)
            notifyAbilityFailed(spec, source, refused);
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
     * <p>⚠️ Every one of them, whatever one throws as it starts — what the first threw goes to the caller once all are
     * tried, what the others threw kept under it. ⚠️ Then there is no answer: those that started run on, but the caller
     * has the throw instead of whether any did, and a script calling it reads false (its call is dropped and said).
     * Unreal's Blueprint error stays in its ability and the node answers whether any started ({@code :1576-1583}).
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
        Throwable thrown = null;
        for (AbilitySpec spec : activatableAbilitiesWithAllTags(gameplayTagContainer, true)) {
            try {
                any |= tryActivateAbility(spec.handle(), allowRemoteActivation);
            } catch (RuntimeException | LinkageError e) {
                thrown = Thrown.first(thrown, e);
            }
        }
        Thrown.handOn(thrown);
        return any;
    }

    // ---- abilities, from a script (doc 47): Unreal's BlueprintCallable surface on the component ----

    /**
     * Runs a granted ability, if it may run — Unreal's {@code TryActivateAbilityByClass}. Refused when the body has not
     * been granted it, by its gates (tags, cost, cooldown), and — for one instanced per actor — when it is already
     * running; one instanced per execution runs again beside the first. Where it runs is its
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
        return grantAbilityAndActivateOnce(AbilitySpec.Grant.of(ability).withLevel(level).withInputId(inputId), event);
    }

    /**
     * The same, with a grant built in full — Unreal's {@code GiveAbilityAndActivateOnce} takes its caller's whole spec
     * ({@code AbilitySystemComponent_Abilities.cpp:333}): its source object, dynamic source tags and set-by-caller numbers
     * go into what the one run makes, as {@link #grantAbility(AbilitySpec.Grant)}'s do.
     */
    public int grantAbilityAndActivateOnce(AbilitySpec.Grant grant, @Nullable GameplayEventData event) {
        AbilityDef ability = grant.ability();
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
        int handle = grantAbility(grant);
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
     * Takes back the grant under a handle — Unreal's {@code ClearAbility}. Every run of it is ended first — ended,
     * not cancelled, as Unreal ends them.
     *
     * @param handle the grant, as Give Ability handed it back
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAbility(int handle) {
        revokeAbility(handle);
    }

    /** Takes back every grant — Unreal's {@code ClearAllAbilities}. What is running is ended first, not cancelled. */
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
     * The handles of the grants whose abilities carry the tags as asset tags — Unreal's {@code FindAllAbilitiesWithTags}
     * ({@code AbilitySystemComponent_Abilities.cpp:1091-1137}): with Exact Match, every one of them; without, any of
     * them. Either way a tag is matched by itself and by the tags under it — an ability that is
     * {@code ability.attack.heavy} has {@code ability.attack}. No tags at all: every grant with Exact Match, none
     * without.
     *
     * <p>⚠️ Exact Match is Unreal's name for "all of them", not a tag-for-tag match (it was, here, until doc 33 §35.35).
     *
     * @param tags       the tags
     * @param exactMatch every one of the tags, rather than any of them
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesWithTags(GameplayTagContainer tags,
                                                  @ScriptPin(defaultValue = "true") boolean exactMatch) {
        List<Integer> handles = new ArrayList<>(1);
        GameplayTagContainer wanted = tags == null ? GameplayTagContainer.EMPTY : tags;
        for (AbilitySpec spec : abilities) {
            GameplayTagContainer own = spec.def().settings().assetTags();
            if (exactMatch ? own.hasAll(wanted) : own.hasAny(wanted)) {
                handles.add(spec.handle());
            }
        }
        return handles;
    }

    /**
     * The handles of the grants whose abilities' asset tags match a query — Unreal's {@code FindAllAbilitiesMatchingQuery}
     * ({@code AbilitySystemComponent_Abilities.cpp:1140-1167}). An empty query matches nothing.
     *
     * @param query the query
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesMatchingQuery(@Nullable GameplayTagQuery query) {
        List<Integer> handles = new ArrayList<>(1);
        if (query == null || query.isEmpty()) {
            return handles;
        }
        for (AbilitySpec spec : abilities) {
            if (query.matches(spec.def().settings().assetTags())) {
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
        for (AbilitySpec spec : List.copyOf(abilities)) {
            AbilitySettings settings = spec.def().settings();
            // asked as Unreal asks it, of the class (its CDO's DoesAbilitySatisfyTagRequirements, :1554): here of the
            // instance the grant keeps when it has one, so a Java ability's own answer counts
            if (settings.assetTags().hasAll(tags) && (!satisfyingTagRequirements || satisfiesTagRequirements(spec))) {
                matching.add(spec);
            }
        }
        return matching;
    }

    /**
     * The by-tag filter's question of one grant: its own answer when it has one — and one that throws is a no for that
     * grant alone, said once, as the start's gate takes it ({@link #mayActivate}): the others are still listed, and a
     * Try Activate Abilities By Tag still tries them.
     */
    private boolean satisfiesTagRequirements(AbilitySpec spec) {
        try {
            return satisfiesTagRequirements(spec, keptSource(spec), null, null, null);
        } catch (RuntimeException | LinkageError e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-gate-threw-" + threwAt(spec.def().id(), e), e,
                    "whether '{}' may start could not be asked — what it asks threw; it is left out", spec.def().id());
            return false;
        }
    }

    /**
     * <b>Whether its tags let it start here, now</b> — Unreal's {@code DoesAbilitySatisfyTagRequirements}
     * ({@code GameplayAbility.cpp:349}) without a source or a target: this body holds what it requires and
     * nothing it refuses, and nothing blocks it. The tag half of {@link #whyNotActivate}.
     */
    public boolean satisfiesTagRequirements(AbilitySettings settings) {
        return tagRequirementsRefusal(settings, null, null, null) == null;
    }

    /**
     * <b>Whether the tags let the grant start</b> — Unreal's {@code DoesAbilitySatisfyTagRequirements}
     * ({@code GameplayAbility.cpp:349-443}), the built-in one: what a Java ability's own
     * ({@link GameplayAbility#doesAbilitySatisfyTagRequirements}) goes back to when it does not override it.
     *
     * <p>⚠️ <b>Every check is made</b>, Unreal's way, and what each found is added to {@code optionalRelevantTags}:
     * blocked first — the ability's asset tags against what is blocked, the body's tags against Activation Blocked, an
     * event's instigator's and target's against theirs — then missing — the body's, the instigator's and the target's
     * required tags, a query not matched counted as missing (ours: Unreal's ability has no query). Each kind adds its
     * failure tag once ({@link AbilitySystemSettings#activateFailTagsBlockedTag},
     * {@link AbilitySystemSettings#activateFailTagsMissingTag}), then the tags: those of the side asked that matched what
     * blocks it, or the required ones not held.
     *
     * @param sourceTags what an event's instigator held, or null when no event started it — then nothing is asked of
     *                   the instigator, as Unreal passes {@code nullptr} for an activation by name
     * @param targetTags the same for its target
     */
    public boolean doesAbilitySatisfyTagRequirements(AbilitySpec spec, @Nullable GameplayTagContainer sourceTags,
                                                     @Nullable GameplayTagContainer targetTags,
                                                     @Nullable GameplayTagContainer optionalRelevantTags) {
        return tagRequirementsRefusal(spec.def().settings(), sourceTags, targetTags, optionalRelevantTags) == null;
    }

    /**
     * The same, asked of the instance that answers for the grant ({@code source}) when there is one — a Java ability may
     * have its own answer — and of the built-in when there is none.
     */
    private boolean satisfiesTagRequirements(AbilitySpec spec, @Nullable AbilityActivation source,
                                             @Nullable GameplayTagContainer sourceTags,
                                             @Nullable GameplayTagContainer targetTags,
                                             @Nullable GameplayTagContainer optionalRelevantTags) {
        return source != null ? source.doesAbilitySatisfyTagRequirements(sourceTags, targetTags, optionalRelevantTags)
                : doesAbilitySatisfyTagRequirements(spec, sourceTags, targetTags, optionalRelevantTags);
    }

    /**
     * What {@link #doesAbilitySatisfyTagRequirements} found first, in Unreal's order — every check made all the same, so
     * {@code relevant} is given everything — or null when nothing stops it.
     */
    @Nullable
    private String tagRequirementsRefusal(AbilitySettings settings, @Nullable GameplayTagContainer sourceTags,
                                          @Nullable GameplayTagContainer targetTags,
                                          @Nullable GameplayTagContainer relevant) {
        TagCheck check = new TagCheck(relevant);
        GameplayTagContainer owned = ownedTags();
        // blocked first, "so OptionalRelevantTags will contain blocked tags first" (GameplayAbility.cpp:406-416): its
        // own asset tags against what is blocked — by a running ability, or by an effect — then the body's
        check.blocked(settings.assetTags(), abilityBlockedTags.explicitTags(), "blocked by another ability");
        check.blocked(settings.assetTags(), effectBlockedAbilityTags.explicitTags(), "blocked by an effect");
        check.blocked(owned, settings.activationRequirements().ignore(), "tag requirements not met");
        if (sourceTags != null) {
            check.blocked(sourceTags, settings.sourceRequirements().ignore(),
                    "the event's instigator does not meet its source tags");
        }
        if (targetTags != null) {
            check.blocked(targetTags, settings.targetRequirements().ignore(),
                    "the event's target does not meet its target tags");
        }
        // then what is required (:419-427)
        check.missing(owned, settings.activationRequirements(), "tag requirements not met");
        if (sourceTags != null) {
            check.missing(sourceTags, settings.sourceRequirements(), "the event's instigator does not meet its source tags");
        }
        if (targetTags != null) {
            check.missing(targetTags, settings.targetRequirements(), "the event's target does not meet its target tags");
        }
        // and, only when nothing has failed, whether its tags are blocked another way — which a custom Are Ability Tags
        // Blocked is the only way to make true, so it can say no tag but the generic one (:429-439)
        if (check.reason == null && areAbilityTagsBlocked(settings.assetTags())) {
            addFailTag(relevant, AbilitySystemSettings.activateFailTagsBlockedTag);
            check.reason = "blocked by another ability";
        }
        return check.reason;
    }

    /**
     * Unreal's two lambdas in {@code DoesAbilitySatisfyTagRequirements} ({@code GameplayAbility.cpp:351-404}): each kind
     * of failure adds its tag once, then what it found; the first reason found is kept for {@link #whyNotActivate}.
     */
    private static final class TagCheck {
        @Nullable
        private final GameplayTagContainer relevant;
        private boolean blocked;
        private boolean missing;
        @Nullable
        private String reason;

        private TagCheck(@Nullable GameplayTagContainer relevant) {
            this.relevant = relevant;
        }

        /** {@code CheckForBlocked}: whether {@code tags}, each with the tags above it, hold any of {@code blocking}. */
        void blocked(GameplayTagContainer tags, GameplayTagContainer blocking, String why) {
            if (tags.isEmpty() || blocking.isEmpty() || !tags.hasAny(blocking)) {
                return;
            }
            if (relevant != null) {
                if (!blocked) {
                    addFailTag(relevant, AbilitySystemSettings.activateFailTagsBlockedTag);
                }
                appendMatchingTags(relevant, tags, blocking);
            }
            blocked = true;
            if (reason == null) {
                reason = why;
            }
        }

        /**
         * {@code CheckForRequired}: whether {@code tags} hold every one {@code requirements} requires — and, ours, match
         * its query when it has one, which counts as missing and names no tag.
         */
        void missing(GameplayTagContainer tags, GameplayTagRequirements requirements, String why) {
            GameplayTagContainer required = requirements.require();
            boolean lacking = !required.isEmpty() && !tags.hasAll(required);
            boolean unmatched = !requirements.query().isEmpty() && !requirements.query().matches(tags);
            if (!lacking && !unmatched) {
                return;
            }
            if (relevant != null) {
                if (!missing) {
                    addFailTag(relevant, AbilitySystemSettings.activateFailTagsMissingTag);
                }
                if (lacking) {
                    // the required tags not held: Unreal's `Required.RemoveTags(Have.GetGameplayTagParents())`
                    for (GameplayTag tag : required) {
                        if (!tags.hasTag(tag)) {
                            relevant.add(tag);
                        }
                    }
                }
            }
            missing = true;
            if (reason == null) {
                reason = why;
            }
        }
    }

    /**
     * Unreal's {@code AppendMatchingTags(A, B)} ({@code GameplayTagContainer.cpp:795-806}): each tag of {@code a} that is,
     * or is under, a tag of {@code b}.
     */
    private static void appendMatchingTags(GameplayTagContainer into, GameplayTagContainer a, GameplayTagContainer b) {
        for (GameplayTag tag : a) {
            for (GameplayTag wanted : b) {
                if (tag.matches(wanted)) {
                    into.add(tag);
                    break;
                }
            }
        }
    }

    /** A failure tag added only when one is set — Unreal's {@code AddTag} ignores an invalid tag. */
    private static void addFailTag(@Nullable GameplayTagContainer into, @Nullable GameplayTag tag) {
        if (into != null && tag != null && !tag.isNone()) {
            into.add(tag);
        }
    }

    /**
     * Whether any of {@code tags}, each with the tags above it, is blocked — Unreal's {@code AreAbilityTagsBlocked}
     * ({@code AbilitySystemComponent_Abilities.cpp:1448-1452}): "expand the passed in tags to get parents, not the blocked
     * tags". A block on {@code ability.attack} stops an ability that is {@code ability.attack.heavy}; one on
     * {@code ability.attack.heavy} does not stop one that is only {@code ability.attack}.
     *
     * <p>⚠️⚠️ That direction is the whole point, and both of ours had it the other way round — a running ability's
     * blocks and an effect's alike asked the blocked tags whether they held the asset tags, so blocking
     * {@code ability.attack} let {@code ability.attack.heavy} through and blocking {@code ability.attack.heavy} stopped
     * {@code ability.attack}.
     *
     * @param tags an ability's asset tags, or any tags to ask about
     */
    @ScriptCallable(pure = true)
    public boolean areAbilityTagsBlocked(@Nullable GameplayTagContainer tags) {
        return tags != null && (tags.hasAny(abilityBlockedTags.explicitTags())
                || tags.hasAny(effectBlockedAbilityTags.explicitTags()));
    }

    /**
     * What may not start right now, by its asset tags — Unreal's {@code GetBlockedAbilityTags}: what running abilities
     * block and what effects on the body do, one set.
     */
    public GameplayTagContainer getBlockedAbilityTags() {
        GameplayTagContainer blocked = new GameplayTagContainer();
        blocked.addAll(abilityBlockedTags.explicitTags());
        blocked.addAll(effectBlockedAbilityTags.explicitTags());
        return blocked;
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
     * <p>⚠️ Who hears a refusal ({@link #onAbilityFailed}) is Unreal's {@code NotifyAbilityFailed} at its places
     * ({@code :1775, :1790, :1807, :1826}): the gates or the ability's own answer said no — with why
     * ({@link #internalTryActivateAbilityFailureTags}), {@link AbilitySystemSettings#activateFailCanActivateAbilityTag}
     * standing in when nothing said — an event was turned down, or, only when
     * {@link AbilitySystemSettings#activateFailNetworkingTag} is set, this copy is not where it runs. The rest is refused
     * without a word, as Unreal's is.
     *
     * @param key   what the client predicted it under, when the server is answering one; none otherwise
     * @param event what triggered it, or null — Unreal's {@code TriggerEventData}, stored on the run as
     *              {@code CurrentEventData} ({@code GameplayAbility.cpp:980}) for {@code Get Triggering Event}
     */
    public boolean internalTryActivateAbility(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        // "InternalTryActivateAbilityFailureTags.Reset()" — first, so a refusal before anything is asked reads empty
        failureTags.clear();
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        // before anything is asked of it: an event's question, an instance built to ask it on — as Unreal refuses a
        // body that is gone first thing (AbilitySystemComponent_Abilities.cpp:1729-1732); the reason is whyNotActivate's
        if (!isKept()) {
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
            failedOnTheNetwork(spec);
            return false;
        }
        if (!isAuthority() && (policy == NetExecutionPolicy.SERVER_ONLY
                || policy == NetExecutionPolicy.SERVER_INITIATED)) {
            failedOnTheNetwork(spec);
            return false;
        }
        if (spec.isPendingRemove()) {
            return false;   // on its way out (Unreal's TryActivateAbility refuses PendingRemove, :1615-1618)
        }
        boolean perActor = net.instancedPerActor();
        // Unreal's AbilitySource — the instance a Per Actor grant keeps, or the class default object
        // (AbilitySystemComponent_Abilities.cpp:1796-1798) — which answers whether to respond to an event and whether it
        // may start. A Per Execution grant is asked on the one kept for it, and only when it has a question to answer at
        // all (questionSource); the instance a run of it is is built after the gates, as Unreal's
        // CreateNewInstanceOfAbility is (:1915-1919, :1947-1956) — a refused press builds nothing
        AbilityActivation source;
        try {
            madeAsGiven(spec);
            // ⚠️ and asked again after: what its giving does may have taken the grant away or let the body go — Unreal's
            // ability-list lock keeps a ClearAbility made inside a start from landing (:1723-1724, :495-524), and its
            // OnGiveAbility never runs inside one; going on would make a second instance of a grant that is gone, or ask
            // a body switched off about an event. (Pending removal is asked as the first check is: no run of an
            // instance never told it was given can be activating, so a revoke here is never one held back.)
            if (ability(handle) != spec || spec.isPendingRemove() || !isKept()) {
                return false;
            }
            source = perActor ? abilitySource(spec) : questionSource(spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return false;
        }
        if (perActor && (source == null || !source.hasEntry())) {
            warnNothingToRun(spec);
            return false;
        }
        // Unreal's order: whether to respond to the event, then whether it may start (:1799-1829)
        if (event != null && source != null && !source.shouldRespondToEvent(event)) {
            // told with nothing to say why (:1807): the tags were just cleared
            notifyAbilityFailed(spec, source, failureTags);
            return false;
        }
        if (!mayActivate(spec, source, event, failureTags)) {
            // "At least let the user know that the native CanActivateAbility rejected it" (:1819-1823)
            if (failureTags.isEmpty()) {
                addFailTag(failureTags, AbilitySystemSettings.activateFailCanActivateAbilityTag);
            }
            notifyAbilityFailed(spec, source, failureTags);
            return false;
        }
        if (perActor && source.isStarting()) {
            // ⚠️⚠️ Not started again on top of the run it is being set up for — asked from inside that, by a tag it puts
            // on triggering it or an event its cancel set off. The grant is not counted active yet (Unreal's
            // `ActiveCount++` comes last, GameplayAbility.cpp:1012), so Unreal's check below lets it through and runs the
            // instance a second time over itself; refused here, retrigger or not
            return false;
        }
        if (perActor && spec.isActive()) {
            // "If we're InstancedPerActor and we're already active, don't let us activate again as this breaks the
            // graph" (:1831-1852) — unless it retriggers: the run is ended, told to the other side, not cancelled.
            //
            // ⚠️⚠️ Not one already ending: asked from inside its own On End, the instance is still unwinding the run it
            // would restart over.
            if (!net.retriggerInstancedAbility() || source.hasEnded()) {
                return false;
            }
            source.end(false, true);
            // ⚠️ and not a grant the end took away — Remove After Activation goes as its last run ends — nor on a body its
            // On End let go of (an object above switched off, its branch taken out): asked now, it would send for a run
            // the body's own switch-off then gives up on without a word
            if (spec.isActive() || ability(handle) != spec || spec.isPendingRemove() || !isKept()) {
                return false;
            }
        }
        // a Per Actor grant runs its one instance again; a Per Execution one, an instance of its own, made now
        AbilityActivation activation;
        try {
            activation = perActor ? source : AbilityActivation.of(this, spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return false;
        }
        if (activation == null || !activation.hasEntry()) {
            warnNothingToRun(spec);
            return false;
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
            markAbilitySpecDirty(spec);   // :1983, after either branch
            abilityLastActivatedTime = gameTick() / 20f;   // :1984-1988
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
        abilityLastActivatedTime = gameTick() / 20f;   // :1984-1988, after either branch
        return true;
    }

    /**
     * What {@link #internalTryActivateAbility} refused for last, and why — Unreal's public
     * {@code InternalTryActivateAbilityFailureTags} ({@code AbilitySystemComponent.h:1191-1192}): emptied as each one
     * starts, and given the failure tags of {@link AbilitySystemSettings} that are set and the tags that refused it. A
     * view, not a copy.
     */
    public GameplayTagContainer internalTryActivateAbilityFailureTags() {
        return failureTags.immutable();
    }

    private final GameplayTagContainer failureTags = new GameplayTagContainer();

    /**
     * Asked of a copy that does not run it — Unreal tells who hears refusals only when its networking failure tag is set
     * ({@code AbilitySystemComponent_Abilities.cpp:1772-1776, 1787-1791}), and so does this; then with that tag alone,
     * and of the class's instance, as Unreal hands its class default object.
     */
    private void failedOnTheNetwork(AbilitySpec spec) {
        GameplayTag tag = AbilitySystemSettings.activateFailNetworkingTag;
        if (tag != null && !tag.isNone()) {
            failureTags.add(tag);
            notifyAbilityFailed(spec, keptInstance(spec), failureTags);
        }
    }

    /**
     * The instance a grant keeps — its Per Actor one, or a Per Execution one's kept for questions — if it has been made;
     * never made here.
     */
    @Nullable
    private AbilityActivation keptInstance(AbilitySpec spec) {
        AbilityActivation kept = primaryInstances.get(spec.handle());
        return kept != null ? kept : defaultInstances.get(spec.handle());
    }

    /**
     * Unreal's {@code OnClientActivateAbilityCaughtUp}: by the time the server has acknowledged the key,
     * its answer about the activation has arrived — a run still predicting means it did not.
     */
    private void onClientActivateAbilityCaughtUp(int handle, int key) {
        AbilityActivation run = runningUnder(handle, key);
        if (run != null && run.mode() == AbilityActivation.ActivationMode.PREDICTING) {
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.debug(
                    "[es] {} caught up to prediction key {} but is still predicting", run, key);
        }
    }

    /**
     * <b>Starts the run</b> — Unreal's {@code CallActivateAbility}: {@code PreActivate} (whether it may be cancelled,
     * the owned tags, who hears of starts, the block and cancel sets, the count) and then the body.
     */
    private void callActivateAbility(AbilitySpec spec, AbilityActivation activation, @Nullable GameplayEventData event) {
        int handle = spec.handle();
        activation.beginRun(event);
        AbilitySettings settings = spec.def().settings();
        // ⚠️⚠️⚠️ <b>The count last, as Unreal's</b> ({@code GameplayAbility.cpp:963-1013}): the owned tags, the block
        // and cancel sets, and only then `ActiveCount++` (:1012) — "otherwise the ability runs the risk of cancelling
        // itself inadvertently before it completely activates" (:1001). Until it is counted, nothing that its own setting
        // up sets off ends it: a cancel does not reach it (it is not among the runs yet), an End asked of the run is
        // refused (AbilityActivation.end), and a revoke waits for its activation to be through (revokeAbility).
        //
        // It used to be counted first, so that a Per Actor ability its own owned tag triggers would find itself running
        // and be refused — and an ability whose owned tag started one that cancels it was cancelled before it began.
        // The instance being set up refuses to be started again on its own now (internalTryActivateAbility).
        //
        // ⚠️ The block set before the cancel set — Unreal's ApplyAbilityBlockAndCancelTags
        // (AbilitySystemComponent_Abilities.cpp:1431-1446) — so what a cancelled ability's On End starts is already
        // blocked. Its blocks used to be rebuilt from the runs counted, so they went on after the cancel: a block put on
        // before it was wiped by the rebuild of any end inside it. They are counted now (abilityBlockedTags).
        int run = activation.serial();
        spec.beginActivation();
        // ⚠️⚠️⚠️ The finally is load-bearing. What is applied here — the owned tags, the cancel and block sets, the
        // count — stays applied, and a body that throws (a Java one; a graph's throws stay in their flow) used to leave
        // all of it in place: the tag on the body for the rest of its life, everything that tag blocked blocked, and the
        // grant "active" so it could never be pressed again. It covers the setting up too — though what a tag added here
        // starts and throws is said and kept there (tagTriggeredAbilities), as Unreal's PreActivate never hears of it:
        // only an Error that is not a LinkageError gets through.
        //
        // ⚠️ The body's own exception still propagates — to whoever asked for the start (by name; by tag or by input
        // once the rest are tried, Thrown.first): swallowing it would turn "your ability is broken" into "your ability
        // quietly does nothing", which is the failure this layer keeps being bitten by. What is cleaned up is the
        // wreckage, not the noise. A start nobody here asked for by a call is said where it was made and goes no further:
        // a tag's or an event's (triggeredThrew), one the other side asked for (remoteStartThrew), one that waited for
        // its grant (handlePendingActivations).
        boolean begun = false;
        try {
            // it may be cancelled — told before anything goes on (GameplayAbility.cpp:988)
            handleChangeAbilityCanBeCanceled(activation, true);
            for (GameplayTag tag : settings.activationOwnedTags()) {
                // ⚠️ counted before it goes on: what throws here — an Error what the tag set off threw — comes once the
                // tag is on, and a tag the throw kept from going on is not one this run may take off again: another
                // holder has that count
                activation.heldOwnedTag();
                addLooseTag(tag, 1, activationOwnedTagState());
            }
            // who hears of starts, once its tags are on and before what it blocks and cancels (:997)
            activation.markToldActivated();
            notifyAbilityActivated(activation);
            // what it blocks — unless something told of its start already said it should not, or put them on itself
            // (:999); a run given up on as it is set up takes them off again as it is let go of (finish)
            if (activation.isBlockingOtherAbilities()) {
                countBlocks(activation, true);
            }
            if (!settings.cancelAbilitiesWithTag().isEmpty()) {
                // the run starting is not among the runs yet, so its own cancel set cannot reach it
                cancelAbilitiesWithTags(settings.cancelAbilitiesWithTag(), null);
            }
            // ⚠️ and not at all on a body that went or was switched off while it was being set up — its grant gone with
            // it on the authority (onDestroy), its runs ended as it was switched off (onDisable): a run begun now would
            // hold its tags and blocks with nothing left to end it
            if (ability(handle) == spec && isActive()) {
                spec.addActive();
                activations.computeIfAbsent(handle, h -> new ArrayList<>(1)).add(activation);
                activation.start();
                begun = true;
            }
        } finally {
            spec.endActivation();
            // ⚠️ Only this run's: a Per Actor instance that ended itself may already be running again, and its next
            // run is not this one to give up on
            if (!begun && activation.serial() == run) {
                // what it put on and set going is let go of and the other side told, as an end does
                activation.abandon();
            }
            if (!spec.isActivating() && spec.isRemovedOnceActivated()) {
                // a revoke made while it was being activated, now that that is through — begun, or given up on: Unreal's
                // AbilityPendingRemoves as its ability list lock is let go (AbilitySystemComponent_Abilities.cpp:516-524),
                // ending what runs as the grant goes
                spec.setRemovedOnceActivated(false);
                removeGrant(spec);
            }
        }
    }

    /**
     * <b>Whether the gates let it start</b> — Unreal's {@code CanActivateAbility} ({@code GameplayAbility.cpp:457-576}),
     * asked by name: no event, so nothing of an instigator's or a target's.
     *
     * <p>⚠️⚠️ <b>Checking is not committing.</b> The cost is <i>looked at</i> here and <i>spent</i>
     * by {@code Commit Ability} inside the graph — which is Unreal's split, and the whole reason an
     * ability can decide, after it has begun and looked around, that it is not going to happen after
     * all. An ability that never commits never pays.
     *
     * @see #canActivateAbility(int, GameplayTagContainer, GameplayTagContainer, GameplayTagContainer)
     */
    public boolean canActivateAbility(int handle) {
        return canActivateAbility(handle, null, null, null);
    }

    /**
     * The same, for an activation an event started: its instigator's and its target's tags are then asked
     * about too — Unreal's {@code CanActivateAbility} with {@code SourceTags} and {@code TargetTags}, which
     * {@code InternalTryActivateAbility} passes only with an event ({@code AbilitySystemComponent_Abilities.cpp:1813}).
     *
     * @param event the event starting it, or null for an activation by name, which skips those two sets
     */
    public boolean canActivateAbility(int handle, @Nullable GameplayEventData event) {
        return canActivateAbility(handle, event == null ? null : event.instigatorTags(),
                event == null ? null : event.targetTags(), null);
    }

    /**
     * <b>Whether the gates let it start, and what stopped it</b> — Unreal's {@code CanActivateAbility}
     * ({@code GameplayAbility.cpp:457-576}), in its order, stopping at the first that says no:
     * <ol>
     *   <li>ours: not granted, or its ability system switched off or let go of ({@link #isKept});</li>
     *   <li>this copy may not run it — a watcher's, or a client's of what only the server runs
     *       ({@code ShouldActivateAbility});</li>
     *   <li>the user's activation is inhibited ({@link #getUserAbilityActivationInhibited});</li>
     *   <li>it is cooling down, then the body cannot pay — asked of the instance that answers for the grant, a Java
     *       ability's own {@code checkCooldown} / {@code checkCost} if it has them;</li>
     *   <li>its tags ({@link #doesAbilitySatisfyTagRequirements}) — every tag check made, blocked before missing;</li>
     *   <li>its input is blocked;</li>
     *   <li>and only when all of that passed, the ability's own answer — a graph's {@code Can Activate Ability} entry,
     *       a Java ability's {@link GameplayAbility#canActivateAbility} — which adds
     *       {@link AbilitySystemSettings#activateFailCanActivateAbilityTag} and the tags it gave when it says no.</li>
     * </ol>
     *
     * <p>⚠️ The order is not cosmetic. It decides which refusal an author is told about when several apply, and "it is
     * on cooldown" is a better answer than "you lack a tag" for an ability that is both.
     *
     * <p>⚠️ Asked of the instance the grant keeps — Unreal's {@code AbilitySource}, a Per Actor grant's own instance or
     * the class default object — which is made here only for a graph that has a question to answer; what one asks of a
     * Java ability throws to the caller.
     *
     * @param sourceTags           what an event's instigator held, or null for an activation no event started
     * @param targetTags           the same of its target
     * @param optionalRelevantTags given what said no and why: the failure tags of {@link AbilitySystemSettings} that are
     *                             set, and the tags that did it — Unreal's {@code OptionalRelevantTags}
     */
    public boolean canActivateAbility(int handle, @Nullable GameplayTagContainer sourceTags,
                                      @Nullable GameplayTagContainer targetTags,
                                      @Nullable GameplayTagContainer optionalRelevantTags) {
        AbilitySpec spec = ability(handle);
        return spec != null && refusal(spec, keptSource(spec), sourceTags, targetTags, optionalRelevantTags) == null;
    }

    /**
     * <b>The same gate, as the reason</b> — {@code null} when it would pass.
     *
     * <p>⚠️⚠️ Not a second implementation: it is {@link #canActivateAbility}'s own pass, asked what it found first. Two
     * copies of an ordered check is two copies that come to disagree, and the order is the part that matters.
     *
     * <p>The reason is for a person — the attribute debugger's ability panel, where "it is on cooldown" and "something
     * else is blocking it" look identical from outside and are the two answers somebody is actually after. So it asks
     * what the gate asks — the ability's own answer too, as Unreal's {@code showdebug abilitysystem} asks its
     * {@code CanActivateAbility} ({@code AbilitySystemComponent.cpp:3019}) — and something it asks that throws is a
     * reason too, said once, rather than a throw out of a panel.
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
        try {
            return refusal(spec, keptSource(spec), event == null ? null : event.instigatorTags(),
                    event == null ? null : event.targetTags(), null);
        } catch (RuntimeException | LinkageError e) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-gate-threw-" + threwAt(spec.def().id(), e), e,
                    "whether '{}' may start could not be asked — what it asks threw", spec.def().id());
            return "what it asks threw";
        }
    }

    /**
     * {@link #canActivateAbility}'s one pass: the first reason it may not start, or null — with what said no and why
     * given to {@code relevant}, Unreal's way.
     *
     * @param source the instance that answers for the grant (Unreal's {@code AbilitySource}), or null when it has none
     *               — then what is built in answers for it
     */
    @Nullable
    private String refusal(AbilitySpec spec, @Nullable AbilityActivation source, @Nullable GameplayTagContainer sourceTags,
                           @Nullable GameplayTagContainer targetTags, @Nullable GameplayTagContainer relevant) {
        // ⚠️ Not on a body switched off or gone, or being let go of (isKept): what it was running ends as it is
        // (onDisable), and a run begun on it would hold its tags and blocks with nothing left to end it. Ours, not
        // Unreal's, whose component switch does not touch abilities: switching off here is where a body is let go of
        if (!isKept()) {
            return "its ability system is switched off";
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
        // "Input is inhibited (UI is pulled up, ...)" — no tag of its own (GameplayAbility.cpp:486-504)
        if (userAbilityActivationInhibited) {
            return "the user's ability activation is inhibited";
        }
        // neither asked while the cheats say so (GameplayAbility.cpp:508, 518)
        if (!AbilitySystemCheats.ignoreCooldowns) {
            boolean offCooldown = source != null ? source.checkCooldown(relevant)
                    : checkCooldownTags(cooldownTagsOf(cooldownGameplayEffectOf(spec)), cooldownGameplayEffectOf(spec),
                    relevant);
            if (!offCooldown) {
                return "on cooldown";
            }
        }
        if (!AbilitySystemCheats.ignoreCosts) {
            boolean affordable = source != null ? source.checkCost(relevant)
                    : checkCostEffects(spec, costGameplayEffectOf(spec), relevant);
            if (!affordable) {
                return "cannot afford the cost";
            }
        }
        if (!satisfiesTagRequirements(spec, source, sourceTags, targetTags, relevant)) {
            // what the built-in finds first — asked again, as it changes nothing; a Java ability that answered no for a
            // reason of its own is said to as one
            String why = tagRequirementsRefusal(settings, sourceTags, targetTags, null);
            return why != null ? why : "its own tag requirements are not met";
        }
        // Unreal's IsAbilityInputBlocked, after the tags (GameplayAbility.cpp:538-547)
        if (isAbilityInputBlocked(spec.inputId())) {
            return "its input is blocked";
        }
        // and last, only once everything built in passed, the ability's own answer (:549-573)
        if (source != null) {
            GameplayTagContainer said = new GameplayTagContainer();
            if (!source.ownCanActivateAbility(said)) {
                addFailTag(relevant, AbilitySystemSettings.activateFailCanActivateAbilityTag);
                if (relevant != null) {
                    relevant.addAll(said);
                }
                return "its Can Activate Ability said no";
            }
        }
        return null;
    }

    /**
     * <b>The instance that answers for a grant</b> — Unreal's {@code AbilitySource}
     * ({@code AbilitySystemComponent_Abilities.cpp:1796-1798}): a Per Actor grant's own, a Per Execution one's kept for
     * it (the class default object) — or null when there is none to ask: one that could not be made, or a graph with no
     * question to answer, for which what is built in answers. Made here only for such a graph ({@link #questionSource}),
     * as nothing is told it was given by being asked: a Java ability's is made, and told, as it is given or before a
     * start asks it anything ({@link #madeAsGiven}).
     */
    @Nullable
    private AbilityActivation keptSource(AbilitySpec spec) {
        if (spec.def().settings().net().instancedPerActor()) {
            return primaryInstances.get(spec.handle());
        }
        if (AbilityActivation.hearsGiveAndRemove(spec)) {
            return defaultInstances.get(spec.handle());
        }
        try {
            return questionSource(spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return null;
        }
    }

    private boolean userAbilityActivationInhibited;

    /**
     * Whether the player may not start abilities right now — Unreal's {@code GetUserAbilityActivationInhibited}
     * ({@code AbilitySystemComponent_Abilities.cpp:2530-2533}).
     */
    @ScriptCallable(pure = true)
    public boolean getUserAbilityActivationInhibited() {
        return userAbilityActivationInhibited;
    }

    /**
     * Stops the player starting abilities, or lets them again — Unreal's {@code SetUserAbilityActivationInhibited}
     * ({@code AbilitySystemComponent_Abilities.cpp:2535-2547}): "from an input perspective", a menu pulled up. Every start
     * on this copy is refused while it holds — by name, by tag, by input, by an event — and nothing else is: a press told
     * to a running ability, a commit, the server starting one for this player (each side keeps its own, and it is never
     * sent). Not for a silence or a stun: those are effects.
     *
     * <p>⚠️ Only on the copy that is steered here — Unreal's {@code IsLocallyControlled}; anywhere else it does nothing.
     * Not counted: set twice and cleared once, it is clear — said once when set while already set.
     *
     * @param newInhibit whether to stop the player starting abilities
     */
    @ScriptCallable
    public void setUserAbilityActivationInhibited(boolean newInhibit) {
        if (!isLocallyControlled()) {
            return;
        }
        if (newInhibit && userAbilityActivationInhibited) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-inhibited-twice-" + side(),
                    "the user's ability activation was inhibited while it already was; it is not counted, so the first "
                            + "lift lets every start through again");
        }
        userAbilityActivationInhibited = newInhibit;
    }

    // ---- cost and cooldown, built in: what a Java ability's own goes back to (doc 33 §35.28 I) ----

    /**
     * <b>Whether the body could pay</b> what a settings costs at a level — the cost and the extras — by Unreal's
     * {@code CheckCost} ({@code GameplayAbility.cpp:1115-1136}) over {@code CanApplyAttributeModifiers}
     * ({@code GameplayEffect.cpp:5497-5528}).
     *
     * <p>⚠️⚠️ It is deliberately weaker than it looks, and this is Unreal's weakness copied on
     * purpose: only <b>additive</b> modifiers are pre-checked, and only against zero. A cost that
     * multiplies, or one computed by a custom magnitude, is not predicted — it is simply applied on
     * commit and clamped. Doing better would mean evaluating the whole effect twice, and the answer
     * would still be a guess the moment anything else modifies the same attribute in between.
     *
     * <p>⚠️⚠️⚠️ <b>At the ability's level, not at one.</b> Both this and {@code commitAbility} built
     * their specs with a literal {@code 1} while {@code AbilitySpec.level()} sat in the caller's
     * hand. A cost written as a curve — Unreal's ordinary way of making a rank-5 spell cost more —
     * was therefore checked against the rank-1 number and then spent at the rank-1 number, for ever.
     * Unreal passes {@code GetAbilityLevel(Handle, ActorInfo)} to both.
     */
    public boolean canAfford(AbilitySettings settings, int level) {
        for (String ref : settings.allCosts()) {
            if (!canPay(resolveCost(ref), level)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the body could pay {@code cost} at {@code level} — see {@link #canAfford}. Nothing to pay is paid. */
    private boolean canPay(@Nullable EffectDef cost, int level) {
        return canPay(cost, level, EffectContext.NONE);
    }

    private boolean canPay(@Nullable EffectDef cost, int level, EffectContext context) {
        if (cost == null) {
            return true;
        }
        EffectSpec spec = new EffectSpec(cost, level, context, attributes).captureSourceTags(ownedTags());
        for (EffectModifier modifier : cost.modifiers()) {
            if (modifier.op() != ModOp.ADD_BASE) {
                continue;
            }
            String id = modifier.attribute().id();
            if (attributes.current(id) + spec.magnitudeOf(modifier, attributes) < 0f) {
                return false;
            }
        }
        return true;
    }

    /** A cost an ability names — said once when it names nothing in the library, and then it is free. */
    @Nullable
    private EffectDef resolveCost(String ref) {
        EffectDef cost = resolveEffect(ref);
        if (cost == null) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-cost-missing-" + ref,
                    "[es] an ability's cost names '%s', which is not an effect in the library — "
                            + "it is treated as free", ref);
        }
        return cost;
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
        GameplayTagContainer tags = cooldownTagsOf(settings.hasCooldown() ? resolveEffect(settings.cooldownEffect()) : null);
        return tags != null && !tags.isEmpty() && hasAny(tags);
    }

    /**
     * The grant's cost effect — Unreal's {@code GetCostGameplayEffect} ({@code GameplayAbility.cpp:1052-1062}), built in:
     * what its Cost names, or null for none. What a Java ability's {@link GameplayAbility#getCostGameplayEffect} goes
     * back to.
     */
    @Nullable
    public EffectDef costGameplayEffectOf(AbilitySpec spec) {
        AbilitySettings settings = spec.def().settings();
        return settings.hasCost() ? resolveCost(settings.costEffect()) : null;
    }

    /** The grant's cooldown effect — Unreal's {@code GetCooldownGameplayEffect} ({@code :1040-1050}), built in. */
    @Nullable
    public EffectDef cooldownGameplayEffectOf(AbilitySpec spec) {
        AbilitySettings settings = spec.def().settings();
        return settings.hasCooldown() ? resolveEffect(settings.cooldownEffect()) : null;
    }

    /**
     * What a cooldown effect grants — Unreal's {@code GetCooldownTags} ({@code GameplayAbility.cpp:1216-1220}), built in:
     * the tags its Grant Tags To Target components grant, which is what makes an effect a cooldown; null for no effect.
     */
    @Nullable
    public static GameplayTagContainer cooldownTagsOf(@Nullable EffectDef cooldown) {
        if (cooldown == null) {
            return null;
        }
        GameplayTagContainer tags = new GameplayTagContainer();
        for (var granted : EffectComponents.of(cooldown, EffectComponents.GrantTagsToTarget.class)) {
            tags.addAll(granted.tags());
        }
        return tags;
    }

    /**
     * <b>Whether it is off cooldown</b> — Unreal's {@code CheckCooldown} ({@code GameplayAbility.cpp:1064-1104}), built
     * in: cooling down while the body holds any of {@code cooldownTags}, and then
     * {@link AbilitySystemSettings#activateFailCooldownTag} and those of the body's tags that matched are given to
     * {@code optionalRelevantTags}.
     *
     * <p>⚠️ A cooldown effect that grants no tag is never "on" — said once, as Unreal's
     * {@code WarnCooldownEffectWithoutTags} says it (on by default, {@code :1096-1101}).
     *
     * @param cooldownEffect the effect they came from, for that warning
     */
    public boolean checkCooldownTags(@Nullable GameplayTagContainer cooldownTags, @Nullable EffectDef cooldownEffect,
                                     @Nullable GameplayTagContainer optionalRelevantTags) {
        if (cooldownTags == null) {
            return true;
        }
        if (cooldownTags.isEmpty()) {
            if (cooldownEffect != null) {
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-cooldown-no-tags-" + cooldownEffect.id(),
                        "the cooldown effect '{}' grants no tags, so nothing is ever cooling down by it — an effect is "
                                + "a cooldown by the tags its Grant Tags To Target component grants", cooldownEffect.id());
            }
            return true;
        }
        if (!hasAny(cooldownTags)) {
            return true;
        }
        addFailTag(optionalRelevantTags, AbilitySystemSettings.activateFailCooldownTag);
        if (optionalRelevantTags != null) {
            // "Let the caller know which tags were blocking"
            appendMatchingTags(optionalRelevantTags, ownedTags(), cooldownTags);
        }
        return false;
    }

    /**
     * <b>Whether the body could pay</b> — Unreal's {@code CheckCost} ({@code GameplayAbility.cpp:1115-1136}), built in:
     * {@code cost} and the grant's Additional Costs, at its level; a body that cannot gives
     * {@link AbilitySystemSettings#activateFailCostTag} alone, as Unreal's names no attribute.
     */
    public boolean checkCostEffects(AbilitySpec spec, @Nullable EffectDef cost,
                                    @Nullable GameplayTagContainer optionalRelevantTags) {
        // from the ability's own context, as Unreal's CheckCost asks (:1123) — a bare spec all the same: no tags of the
        // ability, no set-by-caller numbers, no Edit Spec Values (GameplayEffect.cpp:5497-5527)
        EffectContext context = abilityEffectContext(spec);
        boolean affordable = canPay(cost, spec.level(), context);
        for (String ref : spec.def().settings().additionalCosts()) {
            if (affordable && !ref.isEmpty()) {
                affordable = canPay(resolveCost(ref), spec.level(), context);
            }
        }
        if (!affordable) {
            addFailTag(optionalRelevantTags, AbilitySystemSettings.activateFailCostTag);
        }
        return affordable;
    }

    /**
     * Unreal's {@code ApplyCooldown} ({@code GameplayAbility.cpp:1106-1113}), built in: {@code cooldown}, at the grant's
     * level, put on by the run as its own effect ({@link AbilityActivation#applyGameplayEffectToOwner}) — its context
     * names the ability, and the ability's Edit Spec Values goes through it.
     */
    public void applyCooldownEffect(AbilityActivation run, @Nullable EffectDef cooldown) {
        if (cooldown != null) {
            run.applyGameplayEffectToOwner(cooldown, run.level(), 1);
        }
    }

    /**
     * Unreal's {@code ApplyCost} ({@code GameplayAbility.cpp:1138-1145}), built in: {@code cost}, then the grant's
     * Additional Costs, each put on by the run as its cooldown is — ⚠️ every one: an ability whose stamina cost applied
     * and whose charge cost did not would be paid for twice as often as it should be.
     */
    public void applyCostEffects(AbilityActivation run, @Nullable EffectDef cost) {
        if (cost != null) {
            run.applyGameplayEffectToOwner(cost, run.level(), 1);
        }
        for (String ref : run.spec().def().settings().additionalCosts()) {
            EffectDef extra = ref.isEmpty() ? null : resolveEffect(ref);
            if (extra != null) {
                run.applyGameplayEffectToOwner(extra, run.level(), 1);
            }
        }
    }

    /**
     * <b>Starts the cooldown and spends the cost</b> — Unreal's {@code CommitAbility} ({@code GameplayAbility.cpp:592-609})
     * of a run: its commit check — its grant still here, off cooldown, can pay, asked of the run (Unreal's
     * {@code CommitCheck}, {@code :648-682}, which asks neither the tags nor the ability's own Can Activate again) — then
     * {@code CommitExecute}: the cooldown, then the cost ({@code :684-689}); then the run's own {@code On Commit Execute};
     * then whoever hears commits on this body ({@link #onAbilityCommitted}).
     *
     * <p>⚠️ With the cheats ignoring cooldowns or costs ({@link AbilitySystemCheats}) the check does not ask them, and
     * the cooldown and the cost are applied all the same — Unreal's {@code CommitCheck} and {@code CommitExecute}
     * ({@code :671, 676, 684-689}).
     *
     * @return false when the check failed, in which case <b>nothing was applied</b> — the ability is
     *         expected to end itself, as Unreal's is
     */
    public boolean commitAbility(AbilityActivation run) {
        AbilitySpec spec = run.spec();
        if (ability(spec.handle()) != spec || (!AbilitySystemCheats.ignoreCooldowns && !run.checkCooldown(null))
                || (!AbilitySystemCheats.ignoreCosts && !run.checkCost(null))) {
            return false;
        }
        run.applyCooldown();
        run.applyCost();
        run.commitExecute();
        notifyAbilityCommit(run);
        return true;
    }

    /**
     * The same, of a grant — ours, as Unreal commits only on an ability: on the run of it started last, or else the
     * instance it keeps ({@link #committingInstance}). False when it has neither and none can be made.
     */
    public boolean commitAbility(int handle) {
        AbilitySpec spec = ability(handle);
        AbilityActivation instance = spec == null ? null : committingInstance(spec);
        return instance != null && commitAbility(instance);
    }

    /**
     * <b>Spends the cost, alone</b> — Unreal's {@code K2_CommitAbilityCost}
     * ({@code GameplayAbility.cpp:631–646, 1427–1438}): the last chance to find the body can no longer
     * pay, then the cost. What "the mana goes when the blow lands" is made of — the ability checked the
     * cost to start and spends it on the hit.
     *
     * <p>⚠️ {@code broadcastCommitEvent} tells the committed listeners <b>before</b> the check, so they
     * hear it even when the body could not pay — Unreal's order, kept. With the cheats ignoring costs it goes through
     * paying nothing ({@code :633-636}).
     *
     * @return false when it could not pay, and then nothing was spent
     */
    public boolean commitAbilityCost(AbilityActivation run, boolean broadcastCommitEvent) {
        if (broadcastCommitEvent) {
            notifyAbilityCommit(run);
        }
        if (AbilitySystemCheats.ignoreCosts) {
            return true;
        }
        if (!run.checkCost(null)) {
            return false;
        }
        run.applyCost();
        return true;
    }

    /** The same, of a grant — see {@link #commitAbility(int)} for which instance it is made on. */
    public boolean commitAbilityCost(int handle, boolean broadcastCommitEvent) {
        AbilitySpec spec = ability(handle);
        AbilityActivation instance = spec == null ? null : committingInstance(spec);
        return instance != null && commitAbilityCost(instance, broadcastCommitEvent);
    }

    /**
     * <b>Starts the cooldown, alone</b> — Unreal's {@code K2_CommitAbilityCooldown}
     * ({@code GameplayAbility.cpp:611–629, 1414–1425}); {@code force} starts it even when one is
     * already running. Listeners are told first, as for the cost. With the cheats ignoring cooldowns it goes through
     * starting none ({@code :613-616}).
     *
     * @return false when it was already cooling down and not forced
     */
    public boolean commitAbilityCooldown(AbilityActivation run, boolean broadcastCommitEvent, boolean force) {
        if (broadcastCommitEvent) {
            notifyAbilityCommit(run);
        }
        if (AbilitySystemCheats.ignoreCooldowns) {
            return true;
        }
        if (!force && !run.checkCooldown(null)) {
            return false;
        }
        run.applyCooldown();
        return true;
    }

    /** The same, of a grant — see {@link #commitAbility(int)} for which instance it is made on. */
    public boolean commitAbilityCooldown(int handle, boolean broadcastCommitEvent, boolean force) {
        AbilitySpec spec = ability(handle);
        AbilityActivation instance = spec == null ? null : committingInstance(spec);
        return instance != null && commitAbilityCooldown(instance, broadcastCommitEvent, force);
    }

    /**
     * Unreal's {@code K2_CheckAbilityCost}, of a grant: whether the body could pay right now — or the cheats ignore costs
     * ({@code GameplayAbility.cpp:1446-1450}).
     */
    public boolean checkAbilityCost(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (AbilitySystemCheats.ignoreCosts) {
            return true;
        }
        AbilityActivation instance = instanceFor(spec);
        return instance != null ? instance.checkCost(null) : checkCostEffects(spec, costGameplayEffectOf(spec), null);
    }

    /**
     * Unreal's {@code K2_CheckAbilityCooldown}, of a grant: true when it is <b>not</b> cooling down — or the cheats ignore
     * cooldowns ({@code :1440-1444}).
     */
    public boolean checkAbilityCooldown(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        if (AbilitySystemCheats.ignoreCooldowns) {
            return true;
        }
        AbilityActivation instance = instanceFor(spec);
        EffectDef cooldown = instance == null ? cooldownGameplayEffectOf(spec) : null;
        return instance != null ? instance.checkCooldown(null) : checkCooldownTags(cooldownTagsOf(cooldown), cooldown, null);
    }

    /**
     * What a question about a grant's cost or cooldown is asked of: the run of it started last, or else the instance it
     * keeps — never one made for the asking, as a graph's answer is the built-in one anyway — or null.
     */
    @Nullable
    private AbilityActivation instanceFor(AbilitySpec spec) {
        AbilityActivation running = activation(spec.handle());
        return running != null ? running : keptInstance(spec);
    }

    /**
     * What a commit of a grant is made on, which its listeners are handed: {@link #instanceFor}, or else the instance the
     * grant keeps, made now — what Unreal's class default object always is ({@link #abilitySource}); null when it cannot
     * be made (said once, {@link #couldNotMake}) or has nothing to run.
     */
    @Nullable
    private AbilityActivation committingInstance(AbilitySpec spec) {
        AbilityActivation instance = instanceFor(spec);
        if (instance != null) {
            return instance;
        }
        try {
            return abilitySource(spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return null;
        }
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
     * ({@code GameplayAbility.cpp:1181-1214}): the effects matching any of its cooldown tags — what its cooldown effect
     * grants, or what a Java ability's own {@code getCooldownTags} says, asked of the instance {@link #instanceFor}
     * finds — and of those the one with the most time left. {@link EffectTime#NONE} when it is not cooling down. On a
     * client it reads the copies it holds and its own predictions, so a cooldown bar moves the moment the ability commits.
     */
    public EffectTime cooldownTimeRemaining(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return EffectTime.NONE;
        }
        AbilityActivation instance = instanceFor(spec);
        return cooldownTimeRemaining(instance != null ? instance.getCooldownTags()
                : cooldownTagsOf(cooldownGameplayEffectOf(spec)));
    }

    /** The same, by the cooldown tags — {@link EffectTime#NONE} for none. */
    public EffectTime cooldownTimeRemaining(@Nullable GameplayTagContainer cooldownTags) {
        return cooldownTags == null || cooldownTags.isEmpty() ? EffectTime.NONE : longestEffectTime(cooldownTags);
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

    // ---- who hears what abilities do on this body (doc 33 §35.28 G) ----
    //
    // Unreal's native multicast delegates on the component (AbilitySystemComponent.h:541-557), none of which a Blueprint
    // can bind — a graph hears two of them through Wait Ability Activate and Wait For New Ability Commit. Each told as
    // Unreal's native broadcast tells (tellEach): the last added first, not one taken out meanwhile, each whatever another
    // throws.

    private final List<Consumer<AbilityActivation>> activatedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityActivation>> committedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityActivation>> endedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityEndedData>> endedWithDataListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityFailed>> failedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilitySpec>> specDirtiedListeners = new ArrayList<>(0);
    private final List<CanBeCanceledListener> canBeCanceledListeners = new ArrayList<>(0);

    /**
     * A run ended — Unreal's {@code FAbilityEndedData} ({@code GameplayAbilityTypes.h:277-313}).
     *
     * @param abilityThatEnded     the run
     * @param abilitySpecHandle    its grant
     * @param replicateEndAbility  whether its end was told to the other side — always false from the ability system, as
     *                             Unreal's {@code NotifyAbilityEnded} passes it ({@code :1254}); a run's own
     *                             {@link AbilityActivation#onGameplayAbilityEndedWithData} has the real answer
     * @param wasCancelled         whether it was cancelled rather than ended
     */
    public record AbilityEndedData(AbilityActivation abilityThatEnded, int abilitySpecHandle,
                                   boolean replicateEndAbility, boolean wasCancelled) {
    }

    /**
     * An activation that was refused — what Unreal's {@code AbilityFailedCallbacks} hand over: the ability and why.
     *
     * @param spec          the grant that was refused
     * @param ability       the instance that answered for it — Unreal's {@code AbilitySource}, a Per Actor grant's own or
     *                      the one a Per Execution grant keeps — or null when none has been made for the grant (a graph
     *                      with nothing to answer, until something such as a commit by grant needs one), where Unreal
     *                      hands over its class default object
     * @param failureReason the failure tags of {@link AbilitySystemSettings} that are set, and the tags that refused it —
     *                      empty when none of those is set, or when the event it was asked about was turned down
     */
    public record AbilityFailed(AbilitySpec spec, @Nullable AbilityActivation ability,
                                GameplayTagContainer failureReason) {
    }

    /** Told that a run may now be cancelled, or may not — see {@link #onAbilityCanBeCanceledChanged}. */
    @FunctionalInterface
    public interface CanBeCanceledListener {
        void changed(GameplayTagContainer abilityTags, AbilityActivation requestingAbility, boolean canBeCanceled);
    }

    /** Adds {@code listener} and hands back what takes that one out again — by identity, as it is told. */
    private static <T> Runnable listen(List<T> listeners, T listener) {
        listeners.add(listener);
        return () -> takeOut(listeners, listener);
    }

    /**
     * Hears every run that starts on this body — Unreal's {@code AbilityActivatedCallbacks}, told by
     * {@code NotifyAbilityActivated} from {@code PreActivate} ({@code GameplayAbility.cpp:997}): once its owned tags are
     * on, before what it blocks and cancels, before it counts as running and before its body runs; on every copy that
     * runs it, a client's prediction the server may yet refuse included.
     */
    public Runnable onAbilityActivated(Consumer<AbilityActivation> listener) {
        return listen(activatedListeners, listener);
    }

    /**
     * Hears every commit on this body — Unreal's {@code AbilityCommittedCallbacks}, broadcast by
     * {@code NotifyAbilityCommit}: a whole {@link #commitAbility}, or a partial one that asked to be told — before it
     * checks, so even when the body could not pay. Handed the run that committed, as Unreal hands the ability.
     */
    public Runnable onAbilityCommitted(Consumer<AbilityActivation> listener) {
        return listen(committedListeners, listener);
    }

    /**
     * Hears every run that ends on this body — Unreal's {@code AbilityEndedCallbacks}, told by {@code NotifyAbilityEnded}
     * ({@code AbilitySystemComponent_Abilities.cpp:1253}): last of its end, once it no longer counts as running. Not a run
     * whose grant was taken away from inside its end, as Unreal's finds no spec and returns ({@code :1228-1233}); not one
     * never told it was activated.
     */
    public Runnable onAbilityEnded(Consumer<AbilityActivation> listener) {
        return listen(endedListeners, listener);
    }

    /** The same, with whether it was cancelled — Unreal's {@code OnAbilityEnded} ({@code :1254}), told right after. */
    public Runnable onAbilityEndedWithData(Consumer<AbilityEndedData> listener) {
        return listen(endedWithDataListeners, listener);
    }

    /**
     * Hears every refused activation Unreal tells of — its {@code AbilityFailedCallbacks}, by {@code NotifyAbilityFailed}
     * ({@code AbilitySystemComponent_Abilities.cpp:1673, 1775, 1790, 1807, 1826}): an ability's own gates said no, an
     * event it was asked about was turned down, or — only when {@link AbilitySystemSettings#activateFailNetworkingTag} is
     * set — it was asked of a copy that does not run it. Told where it was refused: a client's request the server refuses
     * is told on the server, and its client hears only that the run it predicted is over.
     */
    public Runnable onAbilityFailed(Consumer<AbilityFailed> listener) {
        return listen(failedListeners, listener);
    }

    /**
     * Hears a grant change on the authority — Unreal's {@code AbilitySpecDirtiedCallbacks}, told by
     * {@code MarkAbilitySpecDirty} on the authority alone ({@code AbilitySystemComponent_Abilities.cpp:1008-1024}): as it
     * is given, as a start goes through, as a run of it ends (unless that took it away), as it is cancelled by grant, and
     * as a client's request for it is refused.
     */
    public Runnable onAbilitySpecDirtied(Consumer<AbilitySpec> listener) {
        return listen(specDirtiedListeners, listener);
    }

    /**
     * Hears a run become cancellable or not — Unreal's {@code HandleChangeAbilityCanBeCanceled}, an empty virtual a
     * project overrides ({@code AbilitySystemComponent.h:1078-1079}), as a listener: told as a run is set up (yes), as
     * its {@code Set Can Be Canceled} changes it, and as it ends while still cancellable (no) — {@code GameplayAbility.cpp
     * :988, :711, :879-883}.
     */
    public Runnable onAbilityCanBeCanceledChanged(CanBeCanceledListener listener) {
        return listen(canBeCanceledListeners, listener);
    }

    private void notifyAbilityCommit(AbilityActivation ability) {
        tellEach("the commit of '" + ability.spec().def().id() + "'", committedListeners,
                listener -> listener.accept(ability));
    }

    /** Unreal's {@code NotifyAbilityActivated}. */
    void notifyAbilityActivated(AbilityActivation ability) {
        tellEach("the start of '" + ability.spec().def().id() + "'", activatedListeners,
                listener -> listener.accept(ability));
    }

    /**
     * Unreal's {@code NotifyAbilityFailed} ({@code AbilitySystemComponent_Abilities.cpp:2559-2562}): every listener told
     * the grant, the instance that answered for it and why.
     */
    public void notifyAbilityFailed(AbilitySpec spec, @Nullable AbilityActivation ability,
                                    GameplayTagContainer failureReason) {
        AbilityFailed failed = new AbilityFailed(spec, ability, failureReason.copy().immutable());
        tellEach("the refusal of '" + spec.def().id() + "'", failedListeners, listener -> listener.accept(failed));
    }

    /**
     * A grant changed — Unreal's {@code MarkAbilitySpecDirty} ({@code AbilitySystemComponent.h:1126-1129}): what its
     * changer calls after changing it in place (its {@link AbilitySpec#dynamicSpecSourceTags}, as Unreal's caller does), so
     * its owner's client is sent it again and the authority's listeners hear ({@link #onAbilitySpecDirtied}).
     */
    public void markAbilitySpecDirty(AbilitySpec spec) {
        if (isAuthority()) {
            markStateDirty();
            tellEach("a change to '" + spec.def().id() + "'", specDirtiedListeners, listener -> listener.accept(spec));
        }
    }

    /**
     * A run's Block Abilities With Tag counted on, or off — as it is set up, if it still blocks then (Unreal's
     * {@code ApplyAbilityBlockAndCancelTags} from {@code PreActivate}, {@code GameplayAbility.cpp:999}), and as its
     * {@code Set Should Block Other Abilities} changes that ({@code :727-739}); taken off as it ends ({@link #finish}).
     * Only what the run counted is ever taken off.
     */
    void countBlocks(AbilityActivation run, boolean block) {
        if (block ? run.putBlocksOn() : run.takeBlocks()) {
            abilityBlockedTags.updateCounts(run.spec().def().settings().blockAbilitiesWithTag(), block ? 1 : -1);
        }
    }

    /** Unreal's {@code HandleChangeAbilityCanBeCanceled}, as {@link #onAbilityCanBeCanceledChanged} hears it. */
    void handleChangeAbilityCanBeCanceled(AbilityActivation ability, boolean canBeCanceled) {
        GameplayTagContainer tags = ability.spec().def().settings().assetTags();
        tellEach("'" + ability.spec().def().id() + "' becoming " + (canBeCanceled ? "cancellable" : "uncancellable"),
                canBeCanceledListeners, listener -> listener.changed(tags, ability, canBeCanceled));
    }

    /**
     * Cancels every <b>running</b> ability whose asset tags match — Unreal's {@code CancelAbilities(WithTags)}
     * ({@code AbilitySystemComponent_Abilities.cpp:1329-1348}): each run that may be cancelled
     * ({@link AbilityActivation#canBeCanceled}); one that may not runs on.
     *
     * @return how many runs were cancelled
     */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags) {
        return cancelAbilitiesWithTags(tags, null);
    }

    /**
     * The same, sparing {@code except} — Unreal's {@code Ignore}, one instance
     * ({@code AbilitySystemComponent_Abilities.cpp:1350-1365}). A run still being set up is never among those cancelled:
     * it is not counted yet ({@link #callActivateAbility}).
     */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags, @Nullable AbilityActivation except) {
        if (tags == null || tags.isEmpty()) {
            return 0;
        }
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.isActive() && spec.def().settings().assetTags().hasAny(tags)) {
                cancelled += cancelAbilitySpec(spec, except);
            }
        }
        return cancelled;
    }

    /**
     * Cancels every run of a grant that may be cancelled — Unreal's {@code CancelAbilityHandle}
     * ({@code AbilitySystemComponent_Abilities.cpp:1316-1327}).
     *
     * @return how many runs were cancelled
     */
    public int cancelAbilityHandle(int handle) {
        AbilitySpec spec = ability(handle);
        return spec == null ? 0 : cancelAbilitySpec(spec, null);
    }

    /**
     * Cancels every grant of {@code ability} — Unreal's {@code CancelAbility(UGameplayAbility*)}
     * ({@code AbilitySystemComponent_Abilities.cpp:1304-1314}): each run of each that may be cancelled, each grant marked
     * as changed.
     *
     * @return how many runs were cancelled
     */
    public int cancelAbility(AbilityDef ability) {
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (ability != null && spec.def().id().equals(ability.id())) {
                cancelled += cancelAbilitySpec(spec, null);
            }
        }
        return cancelled;
    }

    /**
     * Cancels every <b>running</b> grant whose asset tags match — Unreal's {@code CancelAbilities}
     * ({@code AbilitySystemComponent_Abilities.cpp:1329-1348}): with {@code withTags} null every one, else those with any
     * of them; with {@code withoutTags} null none spared, else those with any of those spared. ⚠️ An empty container is
     * not null: {@code withTags} empty cancels nothing, as Unreal's {@code HasAny} of nothing is false.
     *
     * @param ignore a run spared — Unreal's {@code Ignore}
     * @return how many runs were cancelled
     */
    public int cancelAbilities(@Nullable GameplayTagContainer withTags, @Nullable GameplayTagContainer withoutTags,
                               @Nullable AbilityActivation ignore) {
        int cancelled = 0;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (!spec.isActive()) {
                continue;
            }
            GameplayTagContainer tags = spec.def().settings().assetTags();
            if ((withTags == null || tags.hasAny(withTags)) && (withoutTags == null || !tags.hasAny(withoutTags))) {
                cancelled += cancelAbilitySpec(spec, ignore);
            }
        }
        return cancelled;
    }

    /**
     * Cancels every running grant — Unreal's {@code CancelAllAbilities} ({@code AbilitySystemComponent_Abilities.cpp:1374-1384}).
     *
     * @param ignore a run spared
     * @return how many runs were cancelled
     */
    public int cancelAllAbilities(@Nullable AbilityActivation ignore) {
        return cancelAbilities(null, null, ignore);
    }

    /**
     * Stops abilities carrying these tags from starting, counted — Unreal's {@code BlockAbilitiesWithTags}
     * ({@code AbilitySystemComponent_Abilities.cpp:1454-1457}): taken off by as many {@link #unBlockAbilitiesWithTags}.
     * Counted beside what running abilities block, which every gate asks with it ({@link #areAbilityTagsBlocked}).
     */
    public void blockAbilitiesWithTags(GameplayTagContainer tags) {
        if (tags != null) {
            abilityBlockedTags.updateCounts(tags, 1);
        }
    }

    /** Takes one of {@link #blockAbilitiesWithTags}'s counts back — Unreal's {@code UnBlockAbilitiesWithTags} ({@code :1459-1462}). */
    public void unBlockAbilitiesWithTags(GameplayTagContainer tags) {
        if (tags != null) {
            abilityBlockedTags.updateCounts(tags, -1);
        }
    }

    /**
     * When an ability last started here, in seconds of the world's time — Unreal's {@code GetAbilityLastActivatedTime}
     * ({@code AbilitySystemComponent.h:1113}), set as {@code InternalTryActivateAbility} succeeds
     * ({@code AbilitySystemComponent_Abilities.cpp:1984-1988}); 0 before any has.
     */
    public float getAbilityLastActivatedTime() {
        return abilityLastActivatedTime;
    }

    /** See {@link #getAbilityLastActivatedTime}. */
    private float abilityLastActivatedTime;

    /**
     * The first grant of {@code ability} — Unreal's {@code FindAbilitySpecFromClass}
     * ({@code AbilitySystemComponent_Abilities.cpp:986-1004}), or null.
     */
    @Nullable
    public AbilitySpec findAbilitySpecFromClass(@Nullable AbilityDef ability) {
        if (ability != null) {
            for (AbilitySpec spec : abilities) {
                if (spec.def().id().equals(ability.id())) {
                    return spec;
                }
            }
        }
        return null;
    }

    /** The first grant answering to {@code inputId} — Unreal's {@code FindAbilitySpecFromInputID} ({@code :1026-1039}); null for none. */
    @Nullable
    public AbilitySpec findAbilitySpecFromInputID(int inputId) {
        if (inputId != AbilitySpec.NO_INPUT) {
            for (AbilitySpec spec : abilities) {
                if (spec.inputId() == inputId) {
                    return spec;
                }
            }
        }
        return null;
    }

    /** Every grant answering to {@code inputId} — Unreal's {@code FindAllAbilitySpecsFromInputID} ({@code :1041-1056}). */
    public List<AbilitySpec> findAllAbilitySpecsFromInputID(int inputId) {
        List<AbilitySpec> found = new ArrayList<>(1);
        if (inputId != AbilitySpec.NO_INPUT) {
            for (AbilitySpec spec : abilities) {
                if (spec.inputId() == inputId) {
                    found.add(spec);
                }
            }
        }
        return found;
    }

    /**
     * Whether a grant an event sent as {@code tag} would start could start now — Unreal's
     * {@code HasActivatableTriggeredAbility} ({@code AbilitySystemComponent_Abilities.cpp:2473-2494}): one whose ability's
     * own triggers name the tag exactly, whatever their source, and whose Can Activate passes. ⚠️ As Unreal's, the grant's
     * own triggers are not looked at.
     */
    public boolean hasActivatableTriggeredAbility(@Nullable GameplayTag tag) {
        if (tag == null || !tag.isValid()) {
            return false;
        }
        for (AbilitySpec spec : List.copyOf(abilities)) {
            for (AbilityTrigger trigger : spec.def().settings().triggers()) {
                if (trigger.tag().equals(tag) && canActivateAbility(spec.handle(), null, null, null)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The active effect that granted the grant under {@code abilityHandle}, or 0 — Unreal's
     * {@code FindActiveGameplayEffectHandle(FGameplayAbilitySpecHandle)} ({@code AbilitySystemComponent.cpp:1401-1423}): the
     * one whose grants include it ({@link ActiveEffect#grantedAbilityHandles}), which a client's copy of the effect is told
     * — so the owner's client, holding copies of the effects, finds it as the server does. On a client the handle is its
     * copy's.
     */
    public int findActiveGameplayEffectHandle(int abilityHandle) {
        for (ActiveEffect effect : effects.list()) {
            if (effect.grantedAbilityHandles().contains(abilityHandle)) {
                return effect.handle();
            }
        }
        return 0;
    }

    /**
     * How many stacks the effect that granted the grant under {@code abilityHandle} has, or 0 — Unreal's
     * {@code GetCurrentStackCount(FGameplayAbilitySpecHandle)} ({@code AbilitySystemComponent.cpp:1378-1386}).
     */
    public int getCurrentStackCount(int abilityHandle) {
        ActiveEffect effect = effects.byHandle(findActiveGameplayEffectHandle(abilityHandle));
        return effect == null ? 0 : effect.stacks();
    }

    /**
     * Unreal's {@code CancelAbilitySpec} ({@code AbilitySystemComponent_Abilities.cpp:1350-1372}): every run of the grant
     * but {@code except} asked to cancel ({@link AbilityActivation#cancel}, which one that may not be cancelled refuses),
     * and the grant marked as changed whatever was cancelled.
     *
     * @return how many runs were cancelled
     */
    private int cancelAbilitySpec(AbilitySpec spec, @Nullable AbilityActivation except) {
        int cancelled = 0;
        for (AbilityActivation run : activations(spec.handle())) {
            if (run != except && run.cancel(true)) {
                cancelled++;
            }
        }
        markAbilitySpecDirty(spec);
        return cancelled;
    }

    /**
     * Ends every run of a grant — the outside's route in ({@code End Ability By Class}, Java). A run's own
     * {@code End Ability} goes through the activation; a revoke and a cancel by tag end each run themselves.
     *
     * @return true if it was running
     */
    public boolean endAbility(int handle) {
        return endAbility(handle, false);
    }

    /**
     * ⚠️ With {@code cancelled}, every run ends as cancelled <b>without being asked</b> whether it may be — as
     * {@link AbilityActivation#end(boolean)}; {@link #cancelAbilityHandle} is the cancel that asks.
     *
     * @param cancelled whether something took it away rather than it finishing — what the graph's
     *                  {@code On End Ability} reads
     * @return true if any run of it was going — every one is ended
     */
    public boolean endAbility(int handle, boolean cancelled) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.isActive()) {
            return false;
        }
        for (AbilityActivation run : activations(handle)) {
            run.end(cancelled);
        }
        return true;
    }

    /**
     * What a run calls as it ends — last, once its own end entries have run: the ability system lets go of it.
     */
    void onActivationEnded(AbilityActivation activation) {
        // Unreal's ClearAbilityReplicatedDataCache in EndAbility: what was sent about this run goes with it
        abilityTargetDataMap.remove(new CacheKey(activation.spec().handle(), activation.activationKey()));
        finish(activation);
    }

    /**
     * <b>Lets go of a run</b>, gives back what it was holding, and marks the grant ready again when it was the last —
     * Unreal's {@code NotifyAbilityEnded} ({@code AbilitySystemComponent_Abilities.cpp:1225-1297}) with the tag and
     * block half of {@code EndAbility} before it ({@code GameplayAbility.cpp:868-889}), in that order: its owned tags,
     * whether it may be cancelled, its blocks; then it no longer counts as running, and who hears of ends is told. Once
     * per run, however it is reached ({@link AbilityActivation#takeFinish}).
     *
     * <p>⚠️ The owned tags come off <b>here</b> rather than in the activation, because they were put
     * on here — and because a run whose start threw never reaches its own end and still has to give them back.
     * Unreal removes them in {@code EndAbility} for the same reason.
     *
     * <p>⚠️ Off the run's own grant, not the one found by its handle now: a grant revoked from inside the run's end has
     * already gone, and a new one may carry the same handle on a client that heard of both. Such a run's end is told to
     * nobody, as Unreal's {@code NotifyAbilityEnded} finds no spec and returns ({@code :1228-1233}).
     */
    private void finish(AbilityActivation run) {
        if (!run.takeFinish()) {
            return;
        }
        AbilitySpec spec = run.spec();
        // counted as it began (callActivateAbility): a run given up on while it was being set up never was
        boolean counted = false;
        List<AbilityActivation> running = activations.get(spec.handle());
        if (running != null) {
            counted = running.remove(run);
            if (running.isEmpty()) {
                activations.remove(spec.handle());
            }
        }
        // only those it put on — all of them, unless an Error that is not a LinkageError, out of what one set off, stopped
        // the rest (callActivateAbility) — and as one change, Unreal's RemoveLooseGameplayTags in EndAbility
        // (GameplayAbility.cpp:870): told once all are off
        changeTags(() -> {
            int held = run.ownedTagsHeld();
            for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {
                if (held-- <= 0) {
                    break;
                }
                removeLooseTag(tag, 1, activationOwnedTagState());
            }
        });
        // "If we're still cancelable, cancel it now" (GameplayAbility.cpp:879-883)
        if (run.canBeCanceled()) {
            handleChangeAbilityCanBeCanceled(run, false);
        }
        // "If we're still blocking other abilities, cancel now" (:885-889): what this run counted, uncounted
        countBlocks(run, false);
        // NotifyAbilityEnded, first: "If AnimatingAbility ended, clear the pointer" (AbilitySystemComponent_Abilities.cpp
        // :1240-1244) — once its tasks have gone (GameplayAbility.cpp:857 before :894), so a Play Montage And Wait that
        // stops its montage as the run ends still found it animating. ⚠️ Whether or not its grant is still here: Unreal
        // returns first for one that is not (:1228-1233), by when the instance is garbage and its weak pointer reads empty
        clearAnimatingAbility(run);
        if (counted) {
            spec.removeActive();
        }
        boolean granted = ability(spec.handle()) == spec;
        if (granted && run.toldActivated()) {
            // Unreal's AbilityEndedCallbacks then OnAbilityEnded (AbilitySystemComponent_Abilities.cpp:1253-1254) — of
            // every run they were told began, one given up on as it was set up included, so that each start they heard
            // of has its end; ours, as every run of Unreal's that begins is counted
            tellEach("the end of '" + spec.def().id() + "'", endedListeners, listener -> listener.accept(run));
            AbilityEndedData data = new AbilityEndedData(run, spec.handle(), false, run.wasCancelled());
            tellEach("the end of '" + spec.def().id() + "'", endedWithDataListeners, listener -> listener.accept(data));
        }
        // a grant that was to go once nothing of it runs goes now, the authority's alone; any other is marked changed
        // (AbilitySystemComponent_Abilities.cpp:1285-1296) — asked again, as what was told may have taken it away
        if (!granted || ability(spec.handle()) != spec) {
            return;
        }
        if (spec.removeAfterActivation() && !spec.isActive() && !spec.isPendingRemove() && isAuthority()) {
            revokeAbility(spec.handle());
        } else if (counted) {
            markAbilitySpecDirty(spec);
        }
    }

    /**
     * The run of a grant started last that is still going, or null when none is — for a Per Actor grant the one run
     * there can be; for a Per Execution grant, which may run several at once, the newest ({@link #activations} has
     * them all). Unreal's {@code Instances.Last()} where it needs one ({@code AbilitySystemComponent_Abilities.cpp:2831}).
     */
    @Nullable
    public AbilityActivation activation(int handle) {
        List<AbilityActivation> running = activations.get(handle);
        return running == null || running.isEmpty() ? null : running.get(running.size() - 1);
    }

    /** Every run of a grant still going, oldest first — Unreal's {@code GetAbilityInstances} of an active spec. */
    public List<AbilityActivation> activations(int handle) {
        List<AbilityActivation> running = activations.get(handle);
        return running == null ? List.of() : List.copyOf(running);
    }

    /**
     * The instance a Per Actor grant keeps — running or waiting for its next activation — or null for a Per
     * Execution grant, or one whose ability has nothing to run. Unreal's {@code GetPrimaryInstance}.
     */
    @Nullable
    public AbilityActivation primaryInstance(int handle) {
        return primaryInstances.get(handle);
    }

    /**
     * What stands for a grant's ability where Unreal hands over its class default object — {@code GetGameplayAbilityFromSpecHandle}
     * without a primary instance ({@code AbilitySystemBlueprintLibrary.cpp:1513-1520}): the instance the grant keeps for
     * questions, made now when it has none and kept from then on, so it is the same one each time it is asked for — a
     * Java Per Execution grant's told it was given as it is made, as a start would make it ({@link #madeAsGiven}). It never
     * runs. Null for a grant this body has not got, or whose ability cannot be made.
     */
    @Nullable
    public AbilityActivation defaultInstance(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return null;
        }
        AbilityActivation kept = defaultInstances.get(handle);
        if (kept != null) {
            return kept;
        }
        try {
            if (!spec.def().settings().net().instancedPerActor() && AbilityActivation.hearsGiveAndRemove(spec)) {
                return abilitySource(spec);
            }
            kept = AbilityActivation.of(this, spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return null;
        }
        if (kept != null) {
            defaultInstances.put(handle, kept);
        }
        return kept;
    }

    /** Whether {@code instance} is what {@link #defaultInstance} hands over — Unreal's {@code !IsInstantiated()}. */
    public boolean isDefaultInstance(@Nullable AbilityActivation instance) {
        return instance != null && defaultInstances.get(instance.spec().handle()) == instance;
    }

    /**
     * The runs' ticking tasks, ticked — Unreal's ability system ticking as the tasks component it is
     * ({@code AbilitySystemComponent_Abilities.cpp:139-159} → {@code GameplayTasksComponent.cpp:258-307}), on both sides.
     * The runs holding one are gathered first: a tick may end a run or start another.
     */
    private void tickTasks(float deltaSeconds) {
        List<AbilityActivation> ticking = null;
        for (List<AbilityActivation> running : activations.values()) {
            for (AbilityActivation run : running) {
                if (run.hasTickingTasks()) {
                    if (ticking == null) {
                        ticking = new ArrayList<>(1);
                    }
                    ticking.add(run);
                }
            }
        }
        if (ticking != null) {
            for (AbilityActivation run : ticking) {
                run.tickTasks(deltaSeconds);
            }
        }
    }

    /** Every run on this body still going — over a copy, since ending one may start or end others. */
    private List<AbilityActivation> allRunning() {
        List<AbilityActivation> all = new ArrayList<>();
        for (List<AbilityActivation> running : activations.values()) {
            all.addAll(running);
        }
        return all;
    }

    /**
     * The instance a Per Execution grant is asked its questions on — whether to respond to an event, whether it may
     * start — Unreal's class default object: kept for the grant once made, and only by an ability that has a question to
     * answer (a Java one, a graph with a {@code Should Respond To Event} or a {@code Can Activate Ability} entry). Null
     * for one that has none, which then costs a start nothing before the gates; found out once, on its first start.
     *
     * <p>⚠️ What this makes is only ever a graph's, which is told nothing as it is given: a Java grant's is made, and
     * told it was given, before a start asks anything ({@link #madeAsGiven}).
     */
    @Nullable
    private AbilityActivation questionSource(AbilitySpec spec) {
        if (askingNothing.contains(spec.handle())) {
            return null;
        }
        AbilityActivation kept = defaultInstances.get(spec.handle());
        if (kept == null) {
            kept = AbilityActivation.of(this, spec);
            if (kept == null || !kept.asksAnything()) {
                askingNothing.add(spec.handle());
                return null;
            }
            defaultInstances.put(spec.handle(), kept);
        }
        return kept;
    }

    /** The Per Execution grants found to have no question to answer — see {@link #questionSource}. */
    private final java.util.Set<Integer> askingNothing = new java.util.HashSet<>(0);

    /**
     * ⚠️ Said out loud and refused rather than "activated" with nothing to run. An ability that reports success and does
     * nothing is the hardest failure in this layer to find: it looks exactly like a working ability whose effect did not
     * apply.
     */
    private static void warnNothingToRun(AbilitySpec spec) {
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-no-entry-" + spec.def().id(),
                "the ability '{}' has no Activate Ability entry in its graph, so there is "
                        + "nothing to run — open the asset and add one", spec.def().id());
    }

    /**
     * <b>What a grant is told things on, and a Per Actor grant runs on</b> — Unreal's {@code AbilitySource}
     * ({@code AbilitySystemComponent_Abilities.cpp:1796-1798}): a Per Actor grant's own instance, or, for a Per
     * Execution grant, the one kept for it (Unreal's class default object) — what is told it was given or taken away.
     * Made when first wanted — told it was given as it is ({@link #tellGiven}) — and null for an ability with nothing to
     * run. What making it throws goes to the caller ({@link #couldNotMake}).
     */
    @Nullable
    private AbilityActivation abilitySource(AbilitySpec spec) {
        Map<Integer, AbilityActivation> kept = spec.def().settings().net().instancedPerActor()
                ? primaryInstances : defaultInstances;
        AbilityActivation instance = kept.get(spec.handle());
        if (instance == null) {
            instance = AbilityActivation.of(this, spec);
            if (instance != null) {
                kept.put(spec.handle(), instance);
                tellGiven(spec, instance);
            }
        }
        return instance;
    }

    /** Every attribute this body has, with its base and current values. */
    public AttributeContainer attributes() {
        return attributes;
    }

    /** Every effect currently on this body. */
    public ActiveEffects effects() {
        return effects;
    }

    // ---- montages: what this body's abilities play (doc 33 §35.31) -----------------------------

    /**
     * The montage this body's abilities last played — Unreal's {@code FGameplayAbilityLocalAnimMontage}
     * ({@code AbilitySystemComponent.h:1794}): which montage, and on which animation blueprint (which play of it is the
     * animating ability's own, {@code AbilityActivation.currentMontagePlay}). Never cleared, as Unreal's
     * {@code AnimMontage} is not: {@link #getCurrentMontage} answers for it only while it is active.
     *
     * @param blueprint what it plays on; null on a copy the server told of it, which looks for it ({@link #current})
     * @param montage   the montage; null on a copy told of it, which resolves it when asked
     * @param ref       the montage as the library names it — what the server's records and a client's requests name it by
     */
    private record LocalAnimMontage(@Nullable AnimationBlueprintComponent blueprint, @Nullable Montage montage,
                                    String ref) {
    }

    /** What the current-montage calls act on: the current montage and the player it plays on. */
    private record Current(MontagePlayer player, Montage montage, String ref) {
    }

    @Nullable
    private LocalAnimMontage localAnimMontage;
    /** Unreal's {@code LocalAnimMontageInfo.AnimatingAbility}: the instance whose montage the current one is. */
    @Nullable
    private AbilityActivation animatingAbility;

    static final String SERVER_CURRENT_MONTAGE_SET_NEXT_SECTION_NAME = "server_current_montage_set_next_section_name";
    static final String SERVER_CURRENT_MONTAGE_JUMP_TO_SECTION_NAME = "server_current_montage_jump_to_section_name";
    static final String SERVER_CURRENT_MONTAGE_SET_PLAY_RATE = "server_current_montage_set_play_rate";

    /**
     * Plays a montage for an ability — Unreal's {@code PlayMontage} ({@code AbilitySystemComponent_Abilities.cpp:3035-3140}):
     * on this body's animation blueprint, under the prediction key the run's two copies share, and taken back if the
     * server refuses the run. Once it plays it is the current montage, {@code animatingAbility} the animating ability, and
     * the run's own current montage too.
     *
     * <p>⚠️ Started <b>at</b> its starting section, where Unreal plays it and then jumps there ({@code :3080-3084}): a
     * root-motion move is anchored where a play starts (doc 24).
     *
     * @param animatingAbility the instance playing it; null plays it as nobody's
     * @param montage          the montage, as the library names it
     * @param playRate         how fast
     * @param startSectionName the section to start at; empty for {@code startTimeSeconds}
     * @param startTimeSeconds where to start, in seconds
     * @return the montage's length, or -1 when nothing played — Unreal's {@code Duration}
     */
    public float playMontage(@Nullable AbilityActivation animatingAbility, String montage, float playRate,
                             @Nullable String startSectionName, float startTimeSeconds) {
        MontagePlays.Played played = playMontage(animatingAbility, MontagePlays.blueprintOf(owner()), montage, playRate,
                startSectionName, startTimeSeconds, true, 0, RootMotionMix.DEFAULT, "Play Montage");
        return played.played() ? played.length() : -1f;
    }

    /**
     * {@link #playMontage(AbilityActivation, String, float, String, float)} on a chosen blueprint, with what
     * {@code Play Montage And Wait} adds over Unreal's: whether what else plays in the montage's group stops, the
     * prediction key, and how its root motion mixes with the movement mode's.
     *
     * @param blueprint     what it plays on; null plays nothing, and says so
     * @param predictionKey the key to file it under; 0 for the run's own
     * @param what          the caller's name, for what is said
     * @return the play — the player and the instance to listen to
     */
    public MontagePlays.Played playMontage(@Nullable AbilityActivation animatingAbility,
                                           @Nullable AnimationBlueprintComponent blueprint, @Nullable String montage,
                                           float playRate, @Nullable String startSectionName, float startTimeSeconds,
                                           boolean stopAllMontages, int predictionKey, RootMotionMix mix, String what) {
        ESObject object = owner();
        MontagePlays.Played played = MontagePlays.play(object == null ? null : object.tree(), animatingAbility,
                !isAuthority() && isLocallyControlled(), object == null ? "?" : object.name(), blueprint, montage,
                playRate, startTimeSeconds, startSectionName, stopAllMontages, predictionKey, mix, what);
        MontagePlayer player = played.player();
        MontageInstance instance = player == null || !played.played() ? null : player.instance(played.instanceId());
        if (instance == null || blueprint == null) {
            return played;
        }
        // :3071-3078. ⚠️ Unreal's comment at :3054-3057 says the ability that was animating "will have already gotten the
        // 'interrupted' callback": a play from gameplay code fires the blend-out of what it cuts at once — unless the anim
        // instance's montage events are queued just then (AnimInstance.cpp:2275-2579: an ability started from an anim
        // notify). Ours always queue it to the next advance, so that ability hears it after this one is recorded — see
        // PlayMontageAndWaitTask.onBlendingOut (doc 33 §35.33)
        localAnimMontage = new LocalAnimMontage(blueprint, instance.montage(), instance.assetRef());
        this.animatingAbility = animatingAbility;
        if (animatingAbility != null) {
            animatingAbility.setCurrentMontage(instance.assetRef(), instance);
        }
        markStateDirty();   // what a watcher is told is current (writeCurrentMontage)
        return played;
    }

    /**
     * Plays a clip as a montage for an ability — Unreal's {@code PlaySlotAnimationAsDynamicMontage}
     * ({@code AbilitySystemComponent_Abilities.cpp:3741-3746}): the montage made of it ({@link DynamicMontage}), played as
     * {@link #playMontage} plays one — the current montage, the ability animating, its prediction, and every copy that
     * watches the body making the same montage of its own copy of the clip.
     *
     * @param animAsset the clip, as the library names it
     * @param slotName  the slot it plays on; one must be named, as Unreal's
     * @return the montage's reference — what the current-montage calls and {@link #stopMontageIfCurrent} name it by; null
     *         when it could not be made, or did not play. ⚠️ Unreal hands back the montage it made whether or not it
     *         played ({@code :3762-3769})
     */
    @Nullable
    public String playSlotAnimationAsDynamicMontage(@Nullable AbilityActivation animatingAbility, @Nullable String animAsset,
                                                    @Nullable String slotName, float blendInTime, float blendOutTime,
                                                    float playRate, float startTimeSeconds) {
        return playSlotAnimationAsDynamicMontageWithFractionalLoops(animatingAbility, animAsset, slotName, blendInTime,
                blendOutTime, playRate, startTimeSeconds, 1f);
    }

    /**
     * The same, the clip played {@code playCount} times, a fraction of it included — Unreal's
     * {@code PlaySlotAnimationAsDynamicMontage_WithFractionalLoops} ({@code :3762-3770}).
     */
    @Nullable
    public String playSlotAnimationAsDynamicMontageWithFractionalLoops(@Nullable AbilityActivation animatingAbility,
                                                                       @Nullable String animAsset,
                                                                       @Nullable String slotName, float blendInTime,
                                                                       float blendOutTime, float playRate,
                                                                       float startTimeSeconds, float playCount) {
        DynamicMontage recipe = new DynamicMontage(animAsset, slotName, blendInTime, blendOutTime, playCount);
        MontagePlays.Played played = playDynamicMontage(animatingAbility, recipe, playRate, startTimeSeconds,
                "Play Slot Animation As Dynamic Montage");
        return played.played() ? recipe.ref() : null;
    }

    /**
     * {@link #playSlotAnimationAsDynamicMontageWithFractionalLoops} answering with the play itself — what a task listens
     * to. A recipe no montage can be made of is said once and plays nothing, as Unreal says why it makes none
     * ({@code AnimMontage.cpp:3169-3172, 3222-3235}).
     *
     * @param what the caller's name, for what is said
     */
    public MontagePlays.Played playDynamicMontage(@Nullable AbilityActivation animatingAbility, DynamicMontage recipe,
                                                  float playRate, float startTimeSeconds, String what) {
        String problem = recipe.problem();
        if (problem != null) {
            com.lowdragmc.entitystudio.core.util.WarnOnce.warn("dynamic-montage-invalid:" + what + ":" + recipe.ref(),
                    "[es] {} makes no montage of '{}': {}", what, recipe.clip(), problem);
            return MontagePlays.Played.NONE;
        }
        return playMontage(animatingAbility, MontagePlays.blueprintOf(owner()), recipe.ref(), playRate, null,
                startTimeSeconds, true, 0, RootMotionMix.DEFAULT, what);
    }

    /**
     * Stops the current montage — Unreal's {@code CurrentMontageStop} ({@code :3504-3521}): its active play, over its own
     * blend-out unless {@code overrideBlendOutTime} is zero or more. Only here: Unreal sends no request for a stop.
     * "Expectation is caller should only be stopping it if they are the current animating ability (or have good reason
     * not to check)".
     *
     * @param overrideBlendOutTime the blend-out, in seconds; below zero, the montage's own
     */
    public void currentMontageStop(float overrideBlendOutTime) {
        Current current = current();
        // "!Montage_GetIsStopped": an active play of it
        if (current != null && current.player().activeInstance(current.montage()) != null) {
            current.player().stop(overrideBlendOutTime >= 0f ? overrideBlendOutTime : -1f, current.montage());
        }
    }

    /** {@link #currentMontageStop(float)} over the montage's own blend-out. */
    public void currentMontageStop() {
        currentMontageStop(-1f);
    }

    /**
     * Stops the current montage if it is {@code montage} — Unreal's {@code StopMontageIfCurrent} ({@code :3523-3529}).
     *
     * @param montage              the montage, as the library names it
     * @param overrideBlendOutTime the blend-out, in seconds; below zero, the montage's own
     */
    public void stopMontageIfCurrent(String montage, float overrideBlendOutTime) {
        LocalAnimMontage local = localAnimMontage;
        if (local != null && local.ref().equals(montage)) {
            currentMontageStop(overrideBlendOutTime);
        }
    }

    /**
     * Lets go of {@code ability} as the animating ability, if it still is — Unreal's {@code ClearAnimatingAbility}
     * ({@code :3531-3538}): its own current montage goes with it. The montage plays on.
     */
    public void clearAnimatingAbility(@Nullable AbilityActivation ability) {
        if (ability != null && animatingAbility == ability) {
            ability.setCurrentMontage(null);
            animatingAbility = null;
        }
    }

    /**
     * Jumps the current montage to a section — Unreal's {@code CurrentMontageJumpToSection} ({@code :3540-3574}): here,
     * and asked of the server from a client. The client that steers the body jumps ahead of the server it asks, and
     * the server's older records do not pull it back ({@code MontageInstance.isSectionPredicted}).
     *
     * <p>⚠️ Ours: a client with no active play of the current montage — it has blended out here — neither jumps nor
     * asks ({@link #asksWithNothingHere}).
     */
    public void currentMontageJumpToSection(String sectionName) {
        Current current = current();
        if (sectionName == null || sectionName.isEmpty() || current == null || asksWithNothingHere(current)) {
            return;
        }
        current.player().jumpToSection(sectionName, current.montage(), !isAuthority() && isLocallyControlled());
        if (!isAuthority()) {
            // "If we are NOT the authority, then let the server handling jumping the montage"
            rpc(SERVER_CURRENT_MONTAGE_JUMP_TO_SECTION_NAME, current.ref(), sectionName);
        }
    }

    /**
     * Relinks which section of the current montage plays after another — Unreal's
     * {@code CurrentMontageSetNextSectionName} ({@code :3576-3596}): here, and asked of the server from a client, with
     * where this copy's playhead is (the server moves there if it is in another section). A next section the montage has
     * not got unlinks, as Unreal's does ({@code AnimMontage.cpp:1839-1873}).
     *
     * <p>⚠️ Ours: the client that steers the body asks under a prediction key of its own, and holds the link against the
     * server's older records until that key is answered (doc 33 §35.31 F) — Unreal's owner never applies the records.
     * And a client with no active play of the current montage neither relinks nor asks ({@link #asksWithNothingHere}).
     *
     * <p>⚠️ An ability that runs on both sides relinks on both, and the client's request may then reach a server that has
     * already crossed into the section relinked: moved back to where the client was, it plays the end of that section
     * again — Unreal's own way.
     */
    public void currentMontageSetNextSectionName(String fromSectionName, String toSectionName) {
        Current current = current();
        if (current == null || asksWithNothingHere(current)) {
            return;
        }
        String from = fromSectionName == null ? "" : fromSectionName;
        String to = toSectionName == null ? "" : toSectionName;
        if (isAuthority()) {
            current.player().setNextSection(from, to, current.montage());
            return;
        }
        PredictionKey key = isLocallyControlled() ? PredictionKey.createNewPredictionKey(false) : PredictionKey.NONE;
        current.player().setNextSection(from, to, current.montage(), key.current());
        float position = current.player().position(current.montage());
        if (!rpc(SERVER_CURRENT_MONTAGE_SET_NEXT_SECTION_NAME, current.ref(), position, from, to, key.current())
                && key.isValidKey()) {
            PredictionKeyDelegates.reject(key.current());   // nobody will answer it: let the link go back to the records
        }
    }

    /**
     * The section the current montage plays after the one it is in — Unreal's {@code CurrentMontageGetNextSectionName}
     * ({@code :3598-3611}); empty when it is not active, or nothing follows.
     */
    public String currentMontageGetNextSectionName() {
        MontageInstance active = activeCurrentMontage();
        return active == null ? "" : active.montage().sectionName(active.nextSectionIndex(active.currentSectionIndex()));
    }

    /**
     * Changes how fast the current montage plays — Unreal's {@code CurrentMontageSetPlayRate} ({@code :3613-3632}): here,
     * and asked of the server from a client. ⚠️ Held the way {@link #currentMontageSetNextSectionName} holds a link, and
     * not asked with nothing here ({@link #asksWithNothingHere}).
     */
    public void currentMontageSetPlayRate(float playRate) {
        Current current = current();
        if (current == null || asksWithNothingHere(current)) {
            return;
        }
        if (isAuthority()) {
            current.player().setPlayRate(playRate, current.montage());
            return;
        }
        PredictionKey key = isLocallyControlled() ? PredictionKey.createNewPredictionKey(false) : PredictionKey.NONE;
        current.player().setPlayRate(playRate, current.montage(), key.current());
        if (!rpc(SERVER_CURRENT_MONTAGE_SET_PLAY_RATE, current.ref(), playRate, key.current()) && key.isValidKey()) {
            PredictionKeyDelegates.reject(key.current());
        }
    }

    /**
     * Whether a client would ask the server about a montage it has no active play of — and so asks nothing.
     *
     * <p>⚠️ Ours. Unreal's client does nothing to it here (no active instance) and asks anyway
     * ({@code :3540-3632}), and the server — whose own play is a little behind and still going — does it to that: it
     * jumps a montage the client has let go of, and for a relink it moves to the position the client sent, which is
     * {@code Montage_GetPosition}'s 0 for a montage not playing ({@code :3591}, {@code :3657-3662}), and plays the montage
     * again from its start, every window in it. A client asks only for what it did itself.
     */
    private boolean asksWithNothingHere(Current current) {
        return !isAuthority() && current.player().activeInstance(current.montage()) == null;
    }

    /** Whether {@code ability} is the one whose montage is the current one — Unreal's {@code IsAnimatingAbility}. */
    public boolean isAnimatingAbility(@Nullable AbilityActivation ability) {
        return animatingAbility == ability;
    }

    /** The instance whose montage is the current one, or null — Unreal's {@code GetAnimatingAbility}. */
    @Nullable
    public AbilityActivation getAnimatingAbility() {
        return animatingAbility;
    }

    /**
     * The montage this body's abilities are playing, as the library names it, while it is active — empty once it blends
     * out, or before one plays: Unreal's {@code GetCurrentMontage} ({@code :3772-3781}).
     */
    public String getCurrentMontage() {
        LocalAnimMontage local = localAnimMontage;
        return local != null && activeCurrentMontage() != null ? local.ref() : "";
    }

    /** The section the current montage is in, by index; -1 when it is not active — {@code GetCurrentMontageSectionID}. */
    public int getCurrentMontageSectionID() {
        MontageInstance active = activeCurrentMontage();
        return active == null ? -1 : active.currentSectionIndex();
    }

    /** The section the current montage is in; empty when it is not active — {@code GetCurrentMontageSectionName}. */
    public String getCurrentMontageSectionName() {
        MontageInstance active = activeCurrentMontage();
        return active == null ? "" : active.currentSection();
    }

    /**
     * How long the section the current montage is in lasts — {@code GetCurrentMontageSectionLength}
     * ({@code :3813-3841}): to the next section's start, or the montage's end; the whole montage when it has no
     * section there; 0 when it is not active.
     */
    public float getCurrentMontageSectionLength() {
        MontageInstance active = activeCurrentMontage();
        if (active == null) {
            return 0f;
        }
        int section = active.currentSectionIndex();
        return section < 0 ? active.montage().length() : active.montage().sectionLength(section);
    }

    /**
     * How long is left of the section the current montage is in, in its own seconds — {@code GetCurrentMontageSectionTimeLeft}
     * ({@code :3843-3854}); -1 when it is not active or has no section there.
     */
    public float getCurrentMontageSectionTimeLeft() {
        MontageInstance active = activeCurrentMontage();
        int section = active == null ? -1 : active.currentSectionIndex();
        return section < 0 ? -1f : active.montage().sectionEnd(section) - active.position();
    }

    /**
     * The client relinked its current montage — Unreal's {@code ServerCurrentMontageSetNextSectionName}
     * ({@code :3639-3672}): only when it names the montage that is current here, whoever is animating; and when this
     * playhead is not in the section the client's was, or not in the section relinked, it is moved to the client's —
     * the server follows the client's chain. Under the client's key, acknowledged as it is done whatever was done (doc
     * 33 §35.31 F).
     *
     * <p>⚠️ The client's position is kept inside the montage — Unreal moves to it as it is ({@code AnimMontage.h:558}).
     */
    public void serverCurrentMontageSetNextSectionName(String clientAnimation, float clientPosition, String sectionName,
                                                       String nextSectionName, PredictionKey predictionKey) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {
            Current current = current();
            if (current == null || !namesCurrent(current, clientAnimation)) {
                return;
            }
            current.player().setNextSection(sectionName, nextSectionName, current.montage());
            MontageInstance active = current.player().activeInstance(current.montage());
            if (active == null) {
                return;
            }
            Montage montage = active.montage();
            float position = Math.max(0f, Math.min(clientPosition, montage.length()));
            String here = active.currentSection();
            String there = montage.sectionName(montage.sectionIndexFromPosition(position));
            if (!here.equals(there) || !here.equals(sectionName)) {
                // "We are in an invalid section, jump to client's position" (:3657-3662) — said as a section change, as
                // every way a playhead reaches another section is (MontagePlayer.setPositionOf)
                current.player().setPositionOf(active.instanceId(), position, false);
            }
        }
    }

    /**
     * The client jumped its current montage — Unreal's {@code ServerCurrentMontageJumpToSectionName}
     * ({@code :3679-3712}): only when it names the montage that is current here.
     */
    public void serverCurrentMontageJumpToSectionName(String clientAnimation, String sectionName) {
        Current current = current();
        if (current != null && namesCurrent(current, clientAnimation)) {
            current.player().jumpToSection(sectionName, current.montage());
        }
    }

    /**
     * The client changed how fast its current montage plays — Unreal's {@code ServerCurrentMontageSetPlayRate}
     * ({@code :3719-3739}): only when it names the montage that is current here; under the client's key, acknowledged
     * as it is done.
     */
    public void serverCurrentMontageSetPlayRate(String clientAnimation, float playRate, PredictionKey predictionKey) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {
            Current current = current();
            if (current != null && namesCurrent(current, clientAnimation)) {
                current.player().setPlayRate(playRate, current.montage());
            }
        }
    }

    /**
     * Whether what a client's request names is the montage current here — the montage, or for one made of a clip the
     * clip alone: Unreal's three requests send a dynamic montage's first animation rather than the montage
     * ({@code AbilitySystemComponent_Abilities.cpp:3570, 3592, 3628}) and each handler compares that
     * ({@code :3644-3645, 3684-3685, 3724-3725}), so a client whose recipe differs from the server's but plays the same
     * clip is heard. ⚠️ Our client sends the montage's whole reference, the recipe with the clip; compared by the clip
     * here, it comes to the same.
     */
    private static boolean namesCurrent(Current current, @Nullable String clientAnimation) {
        return clientAnimation != null && animationOf(current.ref()).equals(animationOf(clientAnimation));
    }

    /** What Unreal names a montage by in those requests: a dynamic montage's clip, any other montage itself. */
    private static String animationOf(String montage) {
        String clip = DynamicMontage.clipOf(montage);
        return clip != null ? clip : montage;
    }

    /**
     * The current montage and the player it plays on, or null before one has played — or on a copy told of one this
     * side cannot resolve. A copy told of it finds the blueprint playing it, else the body's own (Unreal's simulated
     * proxy has one anim instance).
     */
    @Nullable
    private Current current() {
        LocalAnimMontage local = localAnimMontage;
        if (local == null) {
            return null;
        }
        Montage montage = local.montage();
        ESObject object = owner();
        if (montage == null) {
            PrefabInstance tree = object == null ? null : object.tree();
            montage = tree == null ? null : tree.assets().get(ESAssetKinds.MONTAGE, local.ref());
        }
        if (montage == null) {
            return null;
        }
        AnimationBlueprintComponent blueprint = local.blueprint();
        if (blueprint == null && object != null) {
            Montage playing = montage;
            blueprint = object.getComponentInChildren(AnimationBlueprintComponent.class,
                    candidate -> candidate.montages().activeInstance(playing) != null);
            if (blueprint == null) {
                blueprint = MontagePlays.blueprintOf(object);
            }
        }
        return blueprint == null ? null : new Current(blueprint.montages(), montage, local.ref());
    }

    /** The current montage's active play — Unreal's {@code GetActiveInstanceForMontage(AnimMontage)}; null when none. */
    @Nullable
    private MontageInstance activeCurrentMontage() {
        Current current = current();
        return current == null ? null : current.player().activeInstance(current.montage());
    }

    /** The current montage's name, for every copy — Unreal's {@code RepAnimMontageInfo.Animation} (COND_None). */
    private void writeCurrentMontage(ESStateOut out) {
        LocalAnimMontage local = localAnimMontage;
        out.utf(local == null ? "" : local.ref());
    }

    /**
     * What a copy is told is current — Unreal's {@code PlayMontageSimulated} setting {@code AnimMontage}
     * ({@code :3142-3156}), the montage itself played by its blueprint's own records. Never an animating ability, as
     * Unreal's simulated proxy has none. ⚠️ The copy that steers the body keeps its own, as Unreal's
     * {@code OnRep_ReplicatedAnimMontage} does nothing for one that is locally controlled ({@code :3303}).
     */
    private void readCurrentMontage(ESStateIn in) {
        String ref = in.utf();
        if (isLocallyControlled() || ref.isEmpty()
                || (localAnimMontage != null && localAnimMontage.ref().equals(ref))) {
            return;
        }
        localAnimMontage = new LocalAnimMontage(null, null, ref);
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

    @Override
    public void removeCueTags(GameplayTagContainer tags) {
        changeTags(() -> {
            for (GameplayTag tag : tags) {
                removeLocalCueTag(tag);
            }
        });
    }

    // ---- cues on their own: Unreal's ActiveGameplayCues / MinimalReplicationGameplayCues ----

    /**
     * One cue put on by itself — Unreal's {@code FActiveGameplayCue} ({@code GameplayCueInterface.h}): the tag, the key
     * it went on under and what it was told, filed under an id of the authority's — and what it was told as it crosses
     * the wire, written once as it goes on, as Unreal sends an item once as it is added: a source object removed or
     * collected afterwards does not change what is sent ({@link #sourceWire}).
     */
    private record HeldCue(int id, GameplayTag tag, PredictionKey key, GameplayCueParameters parameters, byte[] wire) {
    }

    private HeldCue heldCue(GameplayTag tag, PredictionKey key, GameplayCueParameters parameters) {
        return new HeldCue(nextCueId++, tag, key, parameters, nbtBytes(parameters.write(wireLevel())));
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
            heldCues.add(heldCue(gameplayCueTag, scopedPredictionKey, told));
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
                    minimalCues.add(heldCue(tag, PredictionKey.NONE, told));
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
        for (HeldCue cue : held) {
            out.varInt(cue.id());
            TagWire.write(out, cue.tag());
            out.varInt(cue.key().current());
            out.bool(cue.key().isServerInitiated());
            out.bytes(cue.wire(), 0, cue.wire().length);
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
        tickTasks(deltaSeconds);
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

    /** As one change ({@link #changeTags}): an effect's granted tags coming off are told once all of them are off. */
    @Override
    public void removeTags(GameplayTagContainer tags) {
        changeTags(() -> {
            for (GameplayTag tag : tags) {
                removeTag(tag, 1);
            }
        });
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
            // filed again, not held again: the count each tag ends at is where it started, and nobody hears it move
            List<GameplayTag> moved = new ArrayList<>();
            acrossLayers(moved, () -> {
                for (ActiveEffect effect : effects.list()) {
                    if (effect.isMirror() || effect.isInhibited()) {
                        continue;   // a dormant effect holds none of its tags
                    }
                    for (var granted : EffectComponents.of(effect.def(), EffectComponents.GrantTagsToTarget.class)) {
                        for (GameplayTag tag : granted.tags()) {
                            moved.add(tag);
                            addLooseTag(tag, 1, now);
                            removeLooseTag(tag, 1, was);
                        }
                    }
                    // and the ones this application granted on top (EffectSpec.dynamicGrantedTags), held the same way
                    for (GameplayTag tag : effect.spec().dynamicGrantedTags()) {
                        moved.add(tag);
                        addLooseTag(tag, 1, now);
                        removeLooseTag(tag, 1, was);
                    }
                }
            });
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

    /** What Remove Other Effects asks — every effect {@code query} names, sparing every instance of {@code sparedId}. */
    @Override
    public int removeMatching(EffectQuery query, @Nullable String sparedId) {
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
     * Takes off every effect whose asset tags match {@code query} — a cure, a dispel. Unreal's
     * {@code RemoveActiveEffects(Query)} with an effect tag query; authority only, as every removal is.
     */
    public int removeEffectsMatching(GameplayTagQuery query) {
        return query == null || query.isEmpty() ? 0 : removeMatching(EffectQuery.ofEffectTags(query), null);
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
        //
        // ⇒ And now the sibling itself, which cancels every run of each grant that matches, counted by run.
        return cancelAbilitiesWithTags(tags);
    }

    /**
     * What the effects on this body stop from starting, counted — Unreal keeps these in the same
     * {@code BlockedAbilityTags} as an ability's Block Abilities With Tag ({@code AbilitySystemComponent_Abilities.cpp:1454-1462});
     * here they sit beside {@link #abilityBlockedTags}, and every gate asks both ({@link #areAbilityTagsBlocked}).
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
        // from what the effect came from, with the numbers its spec was given — Unreal's GrantAbilities
        // (AbilitiesGameplayEffectComponent.cpp:93-96): its context's source object and its tag set-by-callers, not its
        // named ones
        return grant(AbilitySpec.Grant.of(def).withLevel(level).withInputId(inputId)
                .withSourceObject(source.spec().context().sourceObject())
                .withSetByCallerTagMagnitudes(source.spec().callerMagnitudes().byTag()), source.handle());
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

    /**
     * The instigator's ability system's tags as they are now; none for one that has none, or is gone. Null for a context
     * that names nobody — this body's own Apply To Self — whose capture stands.
     */
    @Override
    @Nullable
    public GameplayTagContainer instigatorTags(EffectContext context) {
        net.minecraft.world.level.Level level = level();
        if (level == null || context.instigatorId() == 0) {
            return null;
        }
        AbilitySystemComponent from = AbilitySystems.of(context.instigator(level));
        return from == null ? new GameplayTagContainer() : from.ownedTags();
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
     * of a swing that never landed. ⚠️ And only those that may be: Unreal's engine has no death handling of its own,
     * and every cancel it offers a game for one — {@code CancelAbilities}, {@code CancelAllAbilities} — leaves a run that
     * made itself uncancellable running ({@code AbilitySystemComponent_Abilities.cpp:1329-1384},
     * {@code GameplayAbility.cpp:743}).
     *
     * <p>⚠️⚠️ Abilities before effects. An ability's {@code On End} may well remove an effect or
     * read an attribute, and doing it the other way round hands it a body that has already been
     * emptied — the same ordering Unreal's own death handling uses.
     */
    public void onDied() {
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.isActive()) {
                cancelAbilitySpec(spec, null);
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
     * @param handle         the active effect
     * @param stacksToRemove how many of its stacks; -1, or as many as it has, for the whole effect — fewer only take the
     *                       count down, which is no removal: nothing that comes with one, its "removed" included, is set
     *                       off ({@code GameplayEffect.cpp:4834-4840})
     * @return whether there was such an effect to take stacks off — true for a count taken down too, as Unreal's
     *         ({@code GameplayEffect.cpp:4751-4754})
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public boolean removeActiveGameplayEffect(int handle, @ScriptPin(defaultValue = "-1") int stacksToRemove) {
        if (handle <= 0 || !isAuthority() || effects.byHandle(handle) == null) {
            return false;
        }
        effects.remove(handle, stacksToRemove);
        markStateDirty();
        return true;
    }

    /** {@link #removeActiveGameplayEffect(int, int)}, the whole effect. */
    public boolean removeActiveGameplayEffect(int handle) {
        return removeActiveGameplayEffect(handle, -1);
    }

    /**
     * Takes off every active effect of one definition — and with an instigator, only the ones it applied — Unreal's
     * {@code RemoveActiveGameplayEffectBySourceEffect} ({@code AbilitySystemComponent.cpp:1292-1318}).
     *
     * @param gameplayEffect                   the effect
     * @param instigatorAbilitySystemComponent only what this body applied; unwired, whoever applied it
     * @param stacksToRemove                   how many stacks of each; -1 for all of them
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void removeActiveGameplayEffectBySourceEffect(
            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffect,
            @Nullable AbilitySystemComponent instigatorAbilitySystemComponent,
            @ScriptPin(defaultValue = "-1") int stacksToRemove) {
        if (gameplayEffect == null || gameplayEffect.isEmpty()) {
            return;
        }
        int instigator = instigatorAbilitySystemComponent == null ? 0
                : instigatorAbilitySystemComponent.hostEntity() == null ? -1
                : instigatorAbilitySystemComponent.hostEntity().getId();
        String id = EffectDef.idOf(gameplayEffect);
        removeActiveEffects(EffectQuery.matching(effect -> id.equals(effect.def().id())
                && (instigatorAbilitySystemComponent == null
                || effect.spec().context().instigatorId() == instigator)), stacksToRemove);
    }

    /**
     * Takes off every active effect that answers {@code query} — Unreal's {@code RemoveActiveEffects}
     * ({@code AbilitySystemComponent.cpp:1832-1839}), the authority's alone.
     *
     * @param stacksToRemove how many stacks of each; -1 for all of them
     * @return how many answered it
     */
    public int removeActiveEffects(EffectQuery query, int stacksToRemove) {
        if (query == null || !isAuthority()) {
            return 0;
        }
        int matched = effects.removeMatching(query, stacksToRemove);
        if (matched > 0) {
            markStateDirty();
        }
        return matched;
    }

    /**
     * Takes off every active effect whose asset tags hold any of these — Unreal's {@code RemoveActiveEffectsWithTags}
     * ({@code :1796-1803}).
     *
     * @param tags any of these
     * @return how many came off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyEffectTags(tags), -1);
    }

    /**
     * Takes off every active effect whose application said any of these about itself — Unreal's
     * {@code RemoveActiveEffectsWithSourceTags} ({@code :1805-1812}).
     *
     * @param tags any of these
     * @return how many came off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithSourceTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnySourceSpecTags(tags), -1);
    }

    /**
     * Takes off every active effect whose asset or granted tags hold any of these — Unreal's
     * {@code RemoveActiveEffectsWithAppliedTags} ({@code :1814-1821}).
     *
     * @param tags any of these
     * @return how many came off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithAppliedTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyOwningTags(tags), -1);
    }

    /**
     * The same as {@link #removeActiveEffectsWithAppliedTags}, as Unreal's {@code RemoveActiveEffectsWithGrantedTags} is
     * ({@code :1823-1830} asks the same query).
     *
     * @param tags any of these
     * @return how many came off
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithGrantedTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyOwningTags(tags), -1);
    }

    /**
     * The handles of every active effect that answers {@code query} — Unreal's {@code GetActiveEffects}, Get Active
     * Gameplay Effects For Query. A client finds the copies it was sent and its own predictions.
     *
     * @param query which; unwired, every one
     * @return their handles, in the order they went on
     */
    @ScriptCallable(category = "es_effects")
    public List<Integer> getActiveEffects(@Nullable EffectQuery query) {
        List<Integer> handles = new ArrayList<>();
        for (ActiveEffect effect : effects.matching(query == null ? EffectQuery.EMPTY : query)) {
            handles.add(effect.handle());
        }
        return handles;
    }

    /**
     * The handles of every active effect whose asset tags hold all of these — Unreal's {@code GetActiveEffectsWithAllTags}.
     *
     * @param tags all of these
     * @return their handles
     */
    @ScriptCallable(category = "es_effects")
    public List<Integer> getActiveEffectsWithAllTags(GameplayTagContainer tags) {
        return tags == null ? List.of() : getActiveEffects(EffectQuery.matchAllEffectTags(tags));
    }

    /** Seconds left of each active effect that answers {@code query} — Unreal's {@code GetActiveEffectsTimeRemaining}. */
    public List<Float> getActiveEffectsTimeRemaining(EffectQuery query) {
        List<Float> left = new ArrayList<>();
        for (ActiveEffect effect : effects.matching(query)) {
            left.add(effects.timeRemaining(effect));
        }
        return left;
    }

    /** How long each active effect that answers {@code query} lasts — Unreal's {@code GetActiveEffectsDuration}. */
    public List<Float> getActiveEffectsDuration(EffectQuery query) {
        List<Float> lasts = new ArrayList<>();
        for (ActiveEffect effect : effects.matching(query)) {
            lasts.add(effectDuration(effect.handle()));
        }
        return lasts;
    }

    /**
     * When the last of the effects that answer {@code query} ends, in world seconds — Unreal's
     * {@code GetActiveEffectsEndTime}: -1 when one of them never does, 0 when none answers.
     */
    public float getActiveEffectsEndTime(EffectQuery query) {
        float end = 0f;
        for (ActiveEffect effect : effects.matching(query)) {
            float ends = getActiveGameplayEffectExpectedEndTime(effect.handle());
            if (ends < 0f) {
                return -1f;
            }
            end = Math.max(end, ends);
        }
        return end;
    }

    /**
     * Sets an active effect's level — Unreal's {@code SetActiveGameplayEffectLevel}: its modifiers worked out again at
     * it. ⚠️ Its clock is left as it was, where Unreal's reports one worked out at the new level and still ends on the
     * old (doc 33 §38.2).
     *
     * @param activeHandle the active effect
     * @param newLevel     its level from now on
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void setActiveGameplayEffectLevel(int activeHandle, int newLevel) {
        if (isAuthority() && effects.setLevel(activeHandle, newLevel)) {
            markStateDirty();
        }
    }

    /**
     * The same for every active effect that answers {@code query} — Unreal's {@code SetActiveGameplayEffectLevelUsingQuery}.
     *
     * @param query    which; unwired, every one
     * @param newLevel their level from now on
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void setActiveGameplayEffectLevelUsingQuery(@Nullable EffectQuery query, int newLevel) {
        for (ActiveEffect effect : effects.matching(query == null ? EffectQuery.EMPTY : query)) {
            setActiveGameplayEffectLevel(effect.handle(), newLevel);
        }
    }

    /**
     * Sets one Set By Caller number on an active effect — Unreal's {@code UpdateActiveGameplayEffectSetByCallerMagnitude}:
     * its modifiers worked out again with it.
     *
     * @param activeHandle   the active effect
     * @param setByCallerTag the number's tag
     * @param newValue       the number from now on
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void updateActiveGameplayEffectSetByCallerMagnitude(int activeHandle, GameplayTag setByCallerTag,
                                                               float newValue) {
        if (setByCallerTag != null && !setByCallerTag.isNone()) {
            updateActiveGameplayEffectSetByCallerMagnitudes(activeHandle, Map.of(setByCallerTag, newValue));
        }
    }

    /** Several at once — Unreal's {@code UpdateActiveGameplayEffectSetByCallerMagnitudes}. */
    public void updateActiveGameplayEffectSetByCallerMagnitudes(int activeHandle, Map<GameplayTag, Float> newValues) {
        if (isAuthority() && newValues != null && effects.setSetByCaller(activeHandle, newValues)) {
            markStateDirty();
        }
    }

    /**
     * What one stack of an active effect's first modifier on {@code attribute} is worth — Unreal's
     * {@code GetGameplayEffectMagnitude} ({@code GameplayEffect.cpp:3833-3857}), whatever the modifier's tag requirements:
     * -1 when it has no such modifier or there is no such effect. A client's copy gives what it was sent.
     *
     * @param handle    the active effect
     * @param attribute the attribute its modifier is on
     */
    @ScriptCallable(category = "es_effects")
    public float getGameplayEffectMagnitude(int handle, AttributeRef attribute) {
        return attribute == null ? -1f : effects.magnitudeOf(handle, attribute.id());
    }

    /**
     * How many stacks an active effect has — Unreal's {@code GetActiveGameplayEffectStackCount}; 0 for none.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public int getActiveGameplayEffectStackCount(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0 : effect.stacks();
    }

    /**
     * How many stacks its effect allows — Unreal's {@code GetActiveGameplayEffectStackLimitCount}; 0 for none.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public int getActiveGameplayEffectStackLimitCount(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0 : effect.def().stackLimit();
    }

    /**
     * When an active effect's clock last started, in world seconds — Unreal's {@code GetActiveGameplayEffectStartTime}
     * ({@code StartWorldTime}); 0 for none.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectStartTime(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0f : effect.startTick() / 20f;
    }

    /**
     * When an active effect runs out, in world seconds — Unreal's {@code GetActiveGameplayEffectExpectedEndTime}
     * ({@code GetEndTime}): -1 for one that never does, 0 for none.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectExpectedEndTime(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        if (effect == null) {
            return 0f;
        }
        float lasts = effectDuration(activeHandle);
        return lasts < 0f ? -1f : effect.startTick() / 20f + lasts;
    }

    /**
     * The effect an active one is — Unreal's {@code GetGameplayEffectFromActiveEffectHandle}; empty for none.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public String getGameplayEffectFromActiveEffectHandle(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? "" : effect.def().id();
    }

    /**
     * A line saying what an active effect is and how it stands — Unreal's {@code GetActiveGameplayEffectDebugString}
     * ({@code GetActiveGEDebugString}): its effect, its stacks, its level and its time.
     *
     * @param activeHandle the active effect
     */
    @ScriptCallable(category = "es_effects")
    public String getActiveGameplayEffectDebugString(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        if (effect == null) {
            return "";
        }
        return effect.def().id() + " [" + activeHandle + "] stacks " + effect.stacks() + ", level "
                + effect.spec().level() + ", " + (effectDuration(activeHandle) < 0f ? "infinite"
                : String.format(java.util.Locale.ROOT, "%.2fs of %.2fs left", effects.timeRemaining(effect),
                effectDuration(activeHandle))) + (effect.isInhibited() ? ", inhibited" : "");
    }

    /**
     * Takes off every active effect whose asset tags match a query — what a cure is made of. Asked of the effect's asset
     * tags, its own and the ones its application was given, not of what it grants the body: "cure poison" is about
     * which effects are poisons. Unreal's {@code RemoveActiveEffects} with an asset tag query.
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
        PredictionKey key = applyingKey(context, receiver, what);
        if (key == null) {
            return -1;
        }
        Entity body = scriptBody();
        return receiver.applyEffect(spec, body == null ? 0 : body.getId(), key);
    }

    /**
     * The key an application from a script goes on under, or null — said once — when it cannot go on at all.
     */
    @Nullable
    private PredictionKey applyingKey(ScriptContext context, AbilitySystemComponent receiver, String what) {
        // the applier's window: its own key on itself, and on somebody else only when the project predicts effects on
        // targets (Unreal's ApplyGameplayEffectToOwner / ...ToTarget)
        PredictionKey key = receiver == this ? predictionKeyForNewAction() : targetPredictionKey();
        if (!receiver.isAuthority() && !key.isValidForMorePrediction()) {
            // said once, not swallowed — but not for an ability's client run, whose server run applies it
            if (!AbilityActivation.isClientRun(context)) {
                ESRpc.warnOnce("apply-effect-client:" + what, "{} ran on a client outside a prediction window and did "
                        + "nothing: attributes are the server's. Gate the graph on Has Authority.", what);
            }
            return null;
        }
        return key;
    }

    /**
     * Whether an effect a script puts on this body could go on now — the authority, or a prediction inside this body's
     * window; said once when not, as {@link #applyGameplayEffectSpecToSelf} says it. What an ability asks before it makes
     * the spec, as Unreal's {@code HasAuthorityOrPredictionKey} comes first ({@code GameplayAbility.cpp:2042}).
     */
    boolean mayApplyFromScript(ScriptContext context, String what) {
        return applyingKey(context, this, what) != null;
    }

    /** The same, from Java and unsaid — what an ability's own cost and cooldown ask. */
    boolean mayApplyToSelf() {
        return isAuthority() || predictionKeyForNewAction().isValidForMorePrediction();
    }

    /**
     * Whether an effect from this body could go on somebody else now — {@link #applyEffectToTargets}'s window: the
     * authority, or the caster's prediction when the project predicts effects on targets
     * ({@code GameplayAbility.cpp:2091-2095}).
     */
    boolean mayApplyToTargets() {
        return isAuthority() || targetPredictionKey().isValidForMorePrediction();
    }

    /**
     * The context an effect a grant's ability makes starts from, asked of the grant — Unreal's {@code MakeEffectContext}
     * ({@code GameplayAbility.cpp:1907-1928}): this body as instigator and causer, the ability and the grant's level, and
     * what the grant came from. What its cost is checked with; a run's own is {@link AbilityActivation#makeEffectContext}.
     */
    public EffectContext abilityEffectContext(AbilitySpec grant) {
        Entity body = hostEntity();
        EffectContext context = EffectContext.from(body, body).withAbility(grant.def().id(), grant.level());
        Object source = grant.sourceObject();
        return source == null ? context : context.withSourceObject(source);
    }

    /**
     * Where an effect a script applies came from — Unreal's {@code MakeEffectContext}: this body as instigator and
     * causer, the ability the run is inside (read off the run's activation, so it is right across a wait) and what its
     * grant came from, and the hit it is answering.
     */
    public EffectContext scriptEffectContext(@Nullable ScriptContext context) {
        Entity body = scriptBody();
        EffectContext made = EffectContext.from(body, body);
        if (context != null && context.latent() instanceof AbilityActivation running) {
            // and what its grant came from, as the ability's own MakeEffectContext says (GameplayAbility.cpp:1907-1928)
            made = running.withGrantSource(made.withAbility(running.spec().def().id(), running.level()));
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
        if (effect == null) {
            return 0;
        }
        return applyToTargets(targets, handles, entry -> new EffectSpec(effect, level, entry.addTo(context, false), attributes)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags())
                .withStacks(stacks));
    }

    /**
     * A spec a script made, on every body the target data names — Unreal's {@code K2_ApplyGameplayEffectSpecToTarget}
     * ({@code GameplayAbility.cpp:2131-2151}, {@code GameplayAbilityTargetTypes.cpp:31-63}): for each body a copy whose
     * context is the spec's with that entry's hit and origin added, so two bodies are never told each other's hit. The
     * same window as {@link #applyEffectToTargets}, and the same bodies.
     *
     * @param handles each application's handle is added to it, when given
     * @return how many bodies it was applied to
     */
    public int applySpecToTargets(TargetDataHandle targets, @Nullable EffectSpec spec, @Nullable List<Integer> handles) {
        if (spec == null) {
            return 0;
        }
        return applyToTargets(targets, handles, entry -> spec.copyWithContext(entry.addTo(spec.context(), false)));
    }

    private int applyToTargets(@Nullable TargetDataHandle targets, @Nullable List<Integer> handles,
                               java.util.function.Function<TargetData, EffectSpec> specFor) {
        // Unreal's ApplyGameplayEffectSpecToTarget: the server, or a client predicting under this body's window
        PredictionKey key = targetPredictionKey();
        if (targets == null || targets.isEmpty() || !isAuthority() && !key.isValidForMorePrediction()) {
            return 0;
        }
        int applied = 0;
        int sourceId = hostEntity() == null ? 0 : hostEntity().getId();
        for (TargetData entry : targets.entries()) {
            for (Entity actor : entry.actors()) {
                // ⚠️ One spec PER TARGET, not one shared between them: a spec carries the magnitudes it
                // was captured with and the set-by-caller values it was given, and an effect that
                // snapshots the victim's armour would otherwise read the first victim's for all of them.
                EffectSpec spec = specFor.apply(entry);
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
     *
     * <p>⚠️ What its body throws as it starts is said here and gone past ({@link #remoteStartThrew}): the client asked,
     * nobody here did.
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
                // why is told here (internalTryActivateAbility), not to the client: its answer carries no reason
                // (:2109-2123)
                rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
                spec.setInputPressed(false);
                markAbilitySpecDirty(spec);
            }
        } catch (RuntimeException | LinkageError e) {
            // its body threw as it started: given up on, and the client told the run it had started ended
            // (AbilityActivation.abandon) — what is asked before the client is told is refused there instead (a gate
            // that throws, an instance that cannot be made), so the client is answered
            remoteStartThrew(handle, "its client", e);
        }
    }

    /**
     * <b>A start the other side asked for threw as it started</b> — a Java body's own throw, as a request or an answer
     * from the other side was read: said once for this side, the ability and where it threw, and gone past, as the start
     * a tag or an event made is ({@link #triggeredThrew}). Nobody here asked for it, so there is nobody to hand it to,
     * and the network's reading goes on; the run was given up on, and the other side told it ended where it had been
     * told it started ({@code AbilityActivation.abandon}). What throws before anything is told — a gate, the making of
     * the instance — refuses the start instead: a client's request is answered so ({@code CLIENT_ACTIVATE_FAILED}); the
     * server's word on a client is not, as Unreal's client missing its instance answers nothing
     * ({@code AbilitySystemComponent_Abilities.cpp:2459-2463}).
     */
    private void remoteStartThrew(int handle, String startedBy, Throwable thrown) {
        AbilitySpec spec = ability(handle);
        String named = spec == null ? "#" + handle : spec.def().id();
        com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-remote-threw-" + threwAt(named, thrown), thrown,
                "'{}', started by {}, threw as it started; it was gone past", named, startedBy);
    }

    /**
     * <b>The server hands this client an ability to start</b> — Unreal's {@code ClientTryActivateAbility}:
     * a locally run ability asked for on the server. Held until the grant arrives when it has not yet. What its body
     * throws as it starts is said and gone past ({@link #remoteStartThrew}).
     */
    public void clientTryActivateAbility(int handle) {
        try {
            clientTryActivate(handle);
        } catch (RuntimeException | LinkageError e) {
            remoteStartThrew(handle, "the server", e);
        }
    }

    /** {@link #clientTryActivateAbility}, what it throws let through — for a start that waited for its grant. */
    private void clientTryActivate(int handle) {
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
     * again, as in Unreal: the server has already decided. What its body throws as it starts is said and gone past
     * ({@link #remoteStartThrew}).
     */
    public void clientActivateAbilitySucceed(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        try {
            clientActivateSucceeded(handle, key, event);
        } catch (RuntimeException | LinkageError e) {
            remoteStartThrew(handle, "the server", e);
        }
    }

    /** {@link #clientActivateAbilitySucceed}, what it throws let through — for a start that waited for its grant. */
    private void clientActivateSucceeded(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        if (!isActive()) {
            // ⚠️ switched off here: nothing is made or run for it, and the server is not answered — the run is the
            // server's; Unreal's client returns as quietly when its owner is gone (AbilitySystemComponent_Abilities.cpp
            // :2389-2394)
            return;
        }
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            addPending(new PendingActivation(handle, key, event, true));
            return;
        }
        AbilityNetSettings net = spec.def().settings().net();
        if (net.executionPolicy() == NetExecutionPolicy.LOCAL_PREDICTED) {
            AbilityActivation run = runningUnder(handle, key);
            if (run != null) {
                run.confirmActivateSucceed();
            }
            // otherwise it "was confirmed by server but no longer exists on client" — nothing to do
            return;
        }
        // a server-initiated run starts here now: on the grant's one instance, or a new one (:2441-2470)
        AbilityActivation activation;
        try {
            madeAsGiven(spec);
            if (ability(handle) != spec || !isActive()) {
                return;   // its giving let it go — see internalTryActivateAbility
            }
            activation = net.instancedPerActor() ? abilitySource(spec) : AbilityActivation.of(this, spec);
        } catch (RuntimeException | LinkageError e) {
            couldNotMake(spec, e);
            return;
        }
        if (activation == null || !activation.hasEntry()) {
            return;
        }
        if (net.instancedPerActor() && spec.isActive()) {
            // ⚠️ Unreal starts its one instance again on top of itself here. It cannot normally
            // happen — the server's end of the last run arrives first — and when it does, the stale
            // run is let go here rather than having two runs share one instance — and nothing is started after it
            // on a body its On End let go of, as the retrigger in internalTryActivateAbility
            activation.end(false, false);
            if (spec.isActive() || !isKept()) {
                return;
            }
        }
        activation.setActivated(AbilityActivation.ActivationMode.CONFIRMED,
                key.isServerInitiated() ? key : PredictionKey.NONE, true);
        callActivateAbility(spec, activation, event);
    }

    /** The run of a grant started under {@code key}, still going — what a message about a run names it by. */
    @Nullable
    private AbilityActivation runningUnder(int handle, PredictionKey key) {
        for (AbilityActivation run : activations(handle)) {
            if (run.activationKey().equals(key)) {
                return run;
            }
        }
        return null;
    }

    /** The same, by the key's number alone — what a refusal and a catch-up carry. */
    @Nullable
    private AbilityActivation runningUnder(int handle, int key) {
        for (AbilityActivation run : activations(handle)) {
            if (run.activationKey().current() == key) {
                return run;
            }
        }
        return null;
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
        for (AbilityActivation run : activations(handle)) {
            if (run.activationKey().current() == key) {
                run.setActivationRejected();
                run.end(false, true);
            }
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
     *
     * <p>⚠️ Each one that throws as it starts (a Java body's own throw) is said and let go: this is reached reading the
     * state the server sent, which has the rest of the message — and the other waiting starts — still to read. What is
     * kept is what {@link #triggeredThrew} keeps.
     */
    private void handlePendingActivations() {
        if (pendingServerActivatedAbilities.isEmpty()) {
            return;
        }
        List<PendingActivation> pending = List.copyOf(pendingServerActivatedAbilities);
        pendingServerActivatedAbilities.clear();
        for (PendingActivation info : pending) {
            try {
                if (info.partiallyActivated()) {
                    clientActivateSucceeded(info.handle(), info.key(), info.event());
                } else {
                    clientTryActivate(info.handle());
                }
            } catch (RuntimeException | LinkageError e) {
                AbilitySpec spec = ability(info.handle());
                String named = spec == null ? "#" + info.handle() : spec.def().id();
                com.lowdragmc.entitystudio.core.util.WarnOnce.warn("ability-pending-threw-" + threwAt(named, e), e,
                        "'{}', started by the server and waiting for its grant, threw as it started; the rest of what the "
                                + "server sent is read all the same", named);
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
     *
     * <p>⚠️ Whether it is told at all is {@link #tellsTheOtherSide}'s — nothing from a client copy being let go of, or
     * from either copy as its tree is thrown away, and that covers what its runs do as they go: an On Interrupted that a
     * cancel sets off reaching End Ability, as the examples wire it, and a run given up on while it was set up
     * ({@code AbilityActivation.abandon}).
     */
    void replicateEndOrCancelAbility(AbilityActivation run, boolean cancelled) {
        AbilityNetSettings net = run.spec().def().settings().net();
        if (!net.replicatesEnd() || !tellsTheOtherSide()) {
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
     * <b>Whether what this copy's runs do is told to the other side now</b>:
     * <ul>
     *   <li>not as its tree is thrown away, on either side — the authority's goes with its entity or mount, whose
     *       owner's copy goes with it, and a client's that is dropped (out of tracking range, its entity gone here) leaves
     *       the server's runs to the server. Unreal's cancels as it destroys without replicating ({@code CancelAbilitySpec}
     *       passing {@code !bDestroyActiveStateInitiated}, {@code AbilitySystemComponent_Abilities.cpp:1362});</li>
     *   <li>not from a client copy being let go of ({@link #isKept}): a client that stopped keeping the body does not end
     *       the server's runs;</li>
     *   <li>⚠️ but from the authority switched off, yes: the switch is not sent, the owner's copy keeps what it was told
     *       started — its owned tags held, a montage playing, a Per Actor ability refusing every press — and only this
     *       ends it.</li>
     * </ul>
     * Stricter than Unreal in the first two, whose Blueprint End Ability inside {@code OnGameplayAbilityCancelled}
     * replicates even as {@code DestroyActiveState} cancels it ({@code GameplayAbility.cpp:761}, {@code :864-867}).
     */
    private boolean tellsTheOtherSide() {
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        if (tree == null || tree.isDestroyed()) {
            return false;
        }
        return isAuthority() || isKept();
    }

    /**
     * <b>Whether this body is still kept</b> — its ability system switched on, its object and every one above it, the
     * object still in its tree, and the tree not being thrown away: nothing is started or asked for on one that is not
     * ({@link #whyNotActivate}, a retrigger's own end included), and a client copy that is not tells the server nothing
     * ({@link #tellsTheOtherSide}).
     *
     * <p>⚠️ Read off the tree, not off this component's own flag alone: a whole object switched off, a tree thrown away or
     * a branch taken out tells its components one at a time, and what one told before this one sets off — an animation
     * blueprint stopping a montage, On Interrupted reaching End Ability and then Try Activate — comes while this one still
     * reads running. The set-up's last gate ({@link #callActivateAbility}) and the first gate of a start the server sent
     * ({@link #clientActivateAbilitySucceed}) read the flag: each letting go has run to the end before either is reached —
     * unless a component's own {@code onDisable} threw part-way, which leaves the ones after it reading running. That
     * start's going again over a stale run of its own reads this: the stale run's end may let the body go.
     *
     * <p>⚠️ Ours, all three. Unreal refuses an owner that is gone ({@code AbilitySystemComponent_Abilities.cpp:1729-1732}),
     * but a destroyed actor's components are unregistered — {@code DestroyActiveState} among them
     * ({@code AbilitySystemComponent.cpp:236-251}) — before the actor is marked as garbage ({@code LevelActor.cpp:1052},
     * {@code :1055}): what an unregistering component sets off still starts there — cancelled when the ability system's
     * turn comes, if that component came before it. After it, the authority has cleared its grants
     * ({@code ClearAllAbilities}, {@code AbilitySystemComponent_Abilities.cpp:1404-1408}) — unless the actor is destroyed
     * from inside an ability-list lock (an ability destroying its own body as it starts), which puts the clear off to
     * the lock's end ({@code :438-445}, {@code :880-884}) — while a client keeps its grants and leaves such a start
     * running (its instances only marked as garbage, {@code :1410-1427}, and a second {@code DestroyActiveState} doing
     * nothing, {@code :1389-1392}).
     */
    private boolean isKept() {
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        return tree != null && !tree.isDestroyed() && isActive() && object.isActiveInTree()
                && object.root() == tree.root();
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
        // every run started under that key (AbilitySystemComponent_Abilities.cpp:2181-2208)
        for (AbilityActivation run : activations(handle)) {
            if (!run.activationKey().equals(key)) {
                continue;
            }
            // "Let the ability know that the remote instance has ended, even if we aren't about to end it here"
            run.setRemoteInstanceHasEnded();
            if (run.hasEnded() || !run.canBeEndedByOtherInstance()) {
                continue;
            }
            if (cancelled) {
                forceCancelAbilityDueToReplication(run);
            } else {
                run.end(false, false);
            }
        }
    }

    /**
     * Unreal's {@code ForceCancelAbilityDueToReplication} ({@code AbilitySystemComponent_Abilities.cpp:2213-2220}): "we
     * do not support 'server says ability was cancelled but client disagrees that it can be'" — made cancellable (told to
     * who hears that), then cancelled, not told back.
     */
    void forceCancelAbilityDueToReplication(AbilityActivation run) {
        run.setCanBeCanceled(true);
        run.cancel(false);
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
        AbilityActivation run = runningUnder(handle, key);
        return run != null && !run.hasEnded();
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
            tellEach(targetingCancelled(handle), cache.targetCancelledListeners, Runnable::run);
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
                tellEach(targetData(handle), cache.targetSetListeners, listener -> listener.accept(data, tag));
                return true;
            }
            if (cache.targetCancelled) {
                tellEach(targetingCancelled(handle), cache.targetCancelledListeners, Runnable::run);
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
            tellEach(signal(type, handle), cache.event(type).listeners, Runnable::run);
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
                tellEach(targetData(handle), cache.targetSetListeners, listener -> listener.accept(data, tag));
            } else if (cache.targetCancelled) {
                tellEach(targetingCancelled(handle), cache.targetCancelledListeners, Runnable::run);
            }
            GenericReplicatedEvent[] types = GenericReplicatedEvent.values();
            for (int i = 0; i < cache.genericEvents.length; i++) {
                AbilityReplicatedDataCache.ReplicatedEvent event = cache.genericEvents[i];
                if (event.triggered) {
                    tellEach(signal(types[i], handle), event.listeners, Runnable::run);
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
        tellEach(signal(type, handle), event.listeners, Runnable::run);
        return true;
    }

    /** What the warning of a listener that threw names: a grant's runs' target data, its cancel, one of its signals. */
    private String targetData(int handle) {
        return "the target data of " + named(handle);
    }

    private String targetingCancelled(int handle) {
        return "the targeting of " + named(handle) + " cancelled";
    }

    private String signal(GenericReplicatedEvent type, int handle) {
        return "the " + type.name() + " of " + named(handle);
    }

    /** The ability a grant is of, for a warning — its handle when it is gone. */
    private String named(int handle) {
        AbilitySpec spec = ability(handle);
        return spec == null ? "#" + handle : "'" + spec.def().id() + "'";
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
            tellEach(targetData(handle), cache.targetSetListeners, listener -> listener.accept(sent, tag));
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
            tellEach(targetingCancelled(handle), cache.targetCancelledListeners, Runnable::run);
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
        return waitOn(genericLocalConfirmCallbacks, callback);
    }

    /** The cancel half — Unreal's {@code GenericLocalCancelCallbacks}. */
    public Runnable addGenericLocalCancelCallback(Runnable callback) {
        return waitOn(genericLocalCancelCallbacks, callback);
    }

    /**
     * ⚠️ Waiting, and dead once taken back: the confirm clears its list before it tells anybody (Unreal's copies and
     * clears too, {@code AbilitySystemComponent_Abilities.cpp:2962-2964}), so a callback taken back while it tells — a
     * wait let go of by one told before it — is not in any list to be missing from, and is still in the confirm's own
     * copy. Unreal's dynamic delegate calls only what is still bound ({@code ScriptDelegates.h:1443}), and an ended task
     * is garbage ({@code GameplayTask.cpp:220}); this one is switched off as it is taken back. The run's own confirm
     * ({@code AbilityActivation.onConfirm}) waits the same way.
     */
    static Runnable waitOn(List<Runnable> waiting, Runnable callback) {
        boolean[] taken = {false};
        Runnable told = () -> {
            if (!taken[0]) {
                callback.run();
            }
        };
        waiting.add(told);
        return () -> {
            taken[0] = true;
            waiting.remove(told);
        };
    }

    /** Whether anything waits on the player's confirm — Unreal's {@code IsGenericConfirmInputBound} without its input id. */
    public boolean isGenericConfirmBound() {
        return !genericLocalConfirmCallbacks.isEmpty();
    }

    public boolean isGenericCancelBound() {
        return !genericLocalCancelCallbacks.isEmpty();
    }

    /**
     * <b>The player confirmed</b> — Unreal's {@code LocalInputConfirm} ({@code AbilitySystemComponent_Abilities.cpp:2960-2965}):
     * everything waiting is told once and forgotten, in the order it came — Unreal's are dynamic delegates, whose
     * broadcast goes first to last ({@code ScriptDelegates.h:1441}). ⚠️ The list is emptied <b>before</b> anybody is
     * told, so what a callback binds anew waits for the next confirm rather than hearing this one. Each told whatever
     * another throws ({@link #listenerThrew}).
     */
    public void localInputConfirm() {
        List<Runnable> waiting = List.copyOf(genericLocalConfirmCallbacks);
        genericLocalConfirmCallbacks.clear();
        tellInOrder("the confirm input", waiting);
    }

    /** The player cancelled — Unreal's {@code LocalInputCancel}. */
    public void localInputCancel() {
        List<Runnable> waiting = List.copyOf(genericLocalCancelCallbacks);
        genericLocalCancelCallbacks.clear();
        tellInOrder("the cancel input", waiting);
    }

    /** Each of {@code waiting}, first to last, whatever another throws ({@link #listenerThrew}). */
    private void tellInOrder(String what, List<Runnable> waiting) {
        for (Runnable callback : waiting) {
            try {
                callback.run();
            } catch (RuntimeException | LinkageError e) {
                listenerThrew(what, e);
            }
        }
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
     *
     * <p>⚠️ Every grant on the input has its press, whatever one of them throws as it starts — what the first threw goes
     * to the caller once all are through ({@link Thrown#first}). A running one's {@code onInputPressed} that throws is
     * said and gone past where it is told ({@code AbilityActivation.inputPressed}).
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
        Throwable thrown = null;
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
                try {
                    tryActivateAbility(spec.handle());
                } catch (RuntimeException | LinkageError e) {
                    thrown = Thrown.first(thrown, e);
                }
            }
        }
        Thrown.handOn(thrown);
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
        // every run of it (AbilitySystemComponent_Abilities.cpp:2914-2935)
        for (AbilityActivation run : activations(spec.handle())) {
            run.inputPressed();
        }
    }

    /** And came up — Unreal's {@code AbilitySpecInputReleased}. */
    public void abilitySpecInputReleased(AbilitySpec spec) {
        spec.setInputPressed(false);
        for (AbilityActivation run : activations(spec.handle())) {
            run.inputReleased();
        }
    }

    /**
     * The key the newest run of the grant was started under — Unreal's {@code Instances.Last()}, which it warns is
     * all a press can name for a Per Execution ability ({@code AbilitySystemComponent_Abilities.cpp:2826-2831}).
     */
    private PredictionKey activationKeyOf(AbilitySpec spec) {
        AbilityActivation run = activation(spec.handle());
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
     *
     * <p>⚠️ Every one, whatever another throws — its making of the data, a confirm of its own — as Unreal walks them all
     * ({@code AbilitySystemComponent_Abilities.cpp:2984-3021}); one still up after it threw stays listed, so a later
     * Target Cancel reaches it, and the first throw goes to the caller once all are through. One whose asking whether it
     * may confirm throws is taken as a no and said once, as when its player confirms.
     */
    @ScriptCallable
    public void targetConfirm() {
        // AbilitySystemComponent_Abilities.cpp:2993-3005: a confirmed one stays listed if it does not go away on
        // confirming; the others stay as they were
        var actors = List.copyOf(spawnedTargetActors);
        spawnedTargetActors.clear();
        Throwable thrown = null;
        for (var actor : actors) {
            if (actor.isDestroyed()) {
                continue;
            }
            try {
                if (actor.mayConfirm()) {
                    if (!actor.destroyOnConfirmation()) {
                        spawnedTargetActors.add(actor);
                    }
                    actor.confirmTargeting();
                } else {
                    spawnedTargetActors.add(actor);
                }
            } catch (RuntimeException | LinkageError e) {
                thrown = Thrown.first(thrown, e);
                keepListed(actor);
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * Cancels every target actor the body's abilities have up — Unreal's {@code TargetCancel}: every one, whatever
     * another's cancel throws — a cancel of its own, the going of what else its prefab holds — as Target Confirm does;
     * one still up after it threw stays listed, so a later Target Cancel reaches it, and the first throw goes to the
     * caller once all are through. (What listens for its cancel, and its own end of play, are said where they throw.)
     */
    @ScriptCallable
    public void targetCancel() {
        var actors = List.copyOf(spawnedTargetActors);
        spawnedTargetActors.clear();
        Throwable thrown = null;
        for (var actor : actors) {
            if (!actor.isDestroyed()) {
                try {
                    actor.cancelTargeting();
                } catch (RuntimeException | LinkageError e) {
                    thrown = Thrown.first(thrown, e);
                    keepListed(actor);
                }
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * One a confirm or cancel threw on, listed again if it is still up — a subclass's own {@code confirmTargeting} or
     * {@code cancelTargeting} that threw before it went — so what comes next can still reach it.
     */
    private void keepListed(GameplayAbilityTargetActor actor) {
        if (!actor.isDestroyed() && !spawnedTargetActors.contains(actor)) {
            spawnedTargetActors.add(actor);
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
                // Unreal's three ServerCurrentMontage* (reliable, AbilitySystemComponent.h:1802-1812), the two that hold
                // what the client did carrying the key they hold it under (doc 33 §35.31 F). ⚠️ A rate or a position that
                // is not a number is refused, where Unreal's _Validate says yes to everything (:3634-3637, :3714-3717)
                .server(SERVER_CURRENT_MONTAGE_SET_NEXT_SECTION_NAME, RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.FLOAT,
                                RpcArgTypes.STRING, RpcArgTypes.STRING, RpcArgTypes.INT),
                        (self, args, call) -> self.serverCurrentMontageSetNextSectionName((String) args[0],
                                (Float) args[1], (String) args[2], (String) args[3], key(args[4], false)),
                        (self, args, call) -> Float.isFinite((Float) args[1]))
                .server(SERVER_CURRENT_MONTAGE_JUMP_TO_SECTION_NAME, RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.STRING),
                        (self, args, call) -> self.serverCurrentMontageJumpToSectionName((String) args[0],
                                (String) args[1]))
                .server(SERVER_CURRENT_MONTAGE_SET_PLAY_RATE, RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.FLOAT,
                                RpcArgTypes.INT),
                        (self, args, call) -> self.serverCurrentMontageSetPlayRate((String) args[0], (Float) args[1],
                                key(args[2], false)),
                        (self, args, call) -> Float.isFinite((Float) args[1]))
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
                // Unreal's RepAnimMontageInfo (COND_None, AbilitySystemComponent.cpp:1852-1855) — only which montage is
                // current: the montages themselves travel with the animation blueprint's records (doc 24 §4.5)
                .custom("currentMontage", ESStateField.NET, AbilitySystemComponent::writeCurrentMontage,
                        AbilitySystemComponent::readCurrentMontage)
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
        sourceWire.keySet().removeIf(handle -> ability(handle) == null);
        out.varInt(abilities.size());
        for (AbilitySpec spec : abilities) {
            out.varInt(spec.handle());
            out.utf(spec.def().id());
            out.varInt(spec.level());
            // Unreal's InputID rides with the spec; InputPressed is each side's own
            out.varInt(spec.inputId() + 1);
            // and its DynamicAbilityTriggers (replicated, GameplayAbilitySpec.h): what starts it on the owner's side too
            out.varInt(spec.dynamicAbilityTriggers().size());
            for (AbilityTrigger trigger : spec.dynamicAbilityTriggers()) {
                TagWire.write(out, trigger.tag());
                out.varInt(trigger.source().ordinal());
            }
            // its dynamic source tags and what it came from (both UPROPERTYs, GameplayAbilitySpec.h:209-211, 241-249) —
            // not its set-by-caller numbers, which Unreal does not send either (:271-272)
            TagWire.write(out, spec.dynamicSpecSourceTags());
            writeNbt(out, sourceWire(spec));
        }
    }

    /** How {@code spec}'s source object crosses the wire: written again only when it was set since ({@link #sourceWire}). */
    @Nullable
    private CompoundTag sourceWire(AbilitySpec spec) {
        java.lang.ref.WeakReference<Object> reference = spec.sourceObjectReference();
        EncodedSource encoded = sourceWire.get(spec.handle());
        // ⚠️ by identity: setting it again is a new reference, the same object or not
        if (encoded == null || encoded.reference() != reference) {
            encoded = new EncodedSource(reference, NetObjects.write(spec.sourceObject()));
            sourceWire.put(spec.handle(), encoded);
        }
        return encoded.tag();
    }

    /** A tag of NBT, or none, on the wire. */
    private static void writeNbt(ESStateOut out, @Nullable CompoundTag tag) {
        out.bool(tag != null);
        if (tag != null) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream data = new DataOutputStream(bytes)) {
                NbtIo.write(tag, data);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            byte[] written = bytes.toByteArray();
            out.bytes(written, 0, written.length);
        }
    }

    /** What {@link #writeNbt} wrote; null for none, or bytes that are not NBT. */
    @Nullable
    private static CompoundTag readNbt(ESStateIn in) {
        if (!in.bool()) {
            return null;
        }
        byte[] bytes = in.bytes();
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            return NbtIo.read(data);
        } catch (IOException e) {
            return null;
        }
    }

    /** The level what crosses is found again in — the body's; none for a body on none. */
    @Nullable
    private Level wireLevel() {
        Entity host = hostEntity();
        return host == null ? null : host.level();
    }

    /**
     * Takes the server's grants — Unreal's {@code PostReplicatedAdd} / {@code PreReplicatedRemove} /
     * {@code OnRep_ActivateAbilities}: a grant that went away is taken away here too ({@code OnRemoveAbility} — its
     * runs ended, not cancelled, as {@link #revokeAbility} ends the server's), a new one is given
     * ({@code OnGiveAbility}), and then whatever the server started before its grant arrived gets its second chance.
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
            List<AbilityTrigger> dynamicTriggers = readDynamicTriggers(in);
            GameplayTagContainer dynamicSourceTags = new GameplayTagContainer();
            TagWire.read(in, dynamicSourceTags);
            Object sourceObject = NetObjects.read(readNbt(in), wireLevel());
            AbilitySpec existing = ability(handle);
            // ⚠️ the grant's own triggers are not compared: they are its from the moment it is given, as Unreal reads them
            // only then (RegisterAbilityTriggers in OnGiveAbility). Its level, dynamic source tags and source object are
            // replicated properties, so a change reaches the owner's grant
            if (existing != null && existing.def().id().equals(id) && existing.inputId() == inputId) {
                existing.setLevel(level);
                existing.dynamicSpecSourceTags().set(dynamicSourceTags);
                existing.setSourceObject(sourceObject);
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
            spec.setDynamicAbilityTriggers(dynamicTriggers);
            spec.dynamicSpecSourceTags().set(dynamicSourceTags);
            spec.setSourceObject(sourceObject);
            next.add(spec);
            added.add(spec);
        }
        for (AbilitySpec old : List.copyOf(abilities)) {
            if (!next.contains(old)) {
                onRemoveAbility(old);
            }
        }
        abilities.clear();
        abilities.addAll(next);
        added.forEach(this::onGiveAbility);
        handlePendingActivations();
    }

    /**
     * A grant's own triggers as the server wrote them. ⚠️ A source this side has no such value for, or a name that is not
     * a tag, is left out: a broken frame is not a trigger.
     */
    private static List<AbilityTrigger> readDynamicTriggers(ESStateIn in) {
        int count = Math.max(0, Math.min(in.varInt(), in.remaining()));
        if (count == 0) {
            return List.of();
        }
        List<AbilityTrigger> triggers = new ArrayList<>(count);
        AbilityTrigger.Source[] sources = AbilityTrigger.Source.values();
        for (int i = 0; i < count; i++) {
            GameplayTag tag = TagWire.read(in);
            int source = in.varInt();
            if (tag != null && tag.isValid() && source >= 0 && source < sources.length) {
                triggers.add(new AbilityTrigger(tag, sources[source]));
            }
        }
        return triggers;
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
     *
     * <p>⚠️ Taken as they are ({@link AttributeContainer#setBaseFromReplication}), not bounded again by this copy's
     * ceilings: they are read one by one, and a base read before the ceiling that rose with it would be held under the
     * old one.
     */
    private void readAttributes(ESStateIn in) {
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            float base = in.f32();
            if (attributes.has(id)) {
                attributes.setBaseFromReplication(id, base);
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
            // the grants it made (GrantedAbilityHandles is replicated, GameplayEffect.h:1425-1427)
            List<Integer> granted = effect.grantedAbilityHandles();
            out.varInt(granted.size());
            for (int grant : granted) {
                out.varInt(grant);
            }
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
            int grants = Math.max(0, Math.min(in.varInt(), in.remaining()));
            List<Integer> granted = new ArrayList<>(grants);
            for (int grant = 0; grant < grants; grant++) {
                granted.add(in.varInt());
            }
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
                copy.setGrantedAbilityHandles(granted);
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
            added.setGrantedAbilityHandles(granted);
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
        // each tag a change of its own, as Unreal's client sets each count it is told (SetTagMapCount)
        for (GameplayTag tag : gone) {
            setToldTagCount(tag, 0);
        }
        for (var entry : incoming.object2IntEntrySet()) {
            setToldTagCount(entry.getKey(), entry.getIntValue());
        }
    }

    private void setToldTagCount(GameplayTag tag, int count) {
        changeTags(() -> replicatedTags.setCount(tag, count));
    }

    /** The owner's counts, over the presence {@link #readTags} already took. */
    private void readOwnerTags(ESStateIn in) {
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            GameplayTag tag = TagWire.read(in);
            int held = in.varInt();
            if (!tag.isNone() && held > 0) {
                setToldTagCount(tag, held);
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
