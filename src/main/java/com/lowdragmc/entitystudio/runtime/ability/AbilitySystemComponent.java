package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InterruptWindows;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboPress;
import com.lowdragmc.entitystudio.core.combo.ComboStart;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.effects.*;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.modifier.MoveAttributesModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifierGroup;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.Thrown;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.combo.ComboRun;
import com.lowdragmc.entitystudio.runtime.ability.target.GameplayAbilityTargetActor;
import com.lowdragmc.entitystudio.runtime.body.BodyDeath;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.*;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveEnvSampler;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverWatcher;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import com.lowdragmc.entitystudio.runtime.script.CalculationExecution;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The one place gameplay state lives on a body — Unreal's {@code UAbilitySystemComponent}.
 *
 * <p>One component, not four services, for the reason Unreal's GameplayAbilities README gives: "by funneling all of
 * the functionality through the ASC, we are able to better encapsulate and enforce the rules about activation,
 * replication, prediction, and side-effects". Tags, attributes, effects and abilities each have their own layer
 * beneath this class; what they share is the owner, the wire and the rules, and those are here.
 *
 * <p>Tags are counted, in one container per {@link TagReplicationState} — Unreal 5.8's per-tag replication state
 * ({@code EGameplayTagReplicationState}, {@link #addLooseTag(GameplayTag, int, TagReplicationState)}): a tag held only
 * here (a montage window every side opens itself) is never sent; one told to the owner or to everyone is. Every gate
 * asks their union ({@link #hasTag}, {@link #tagCount}), so an ability blocked by {@code state.stunned} does not care
 * whether the stun came over the wire.
 */
@ScriptClass(category = "es_abilities")
public class AbilitySystemComponent extends ESComponent
        implements EffectComponent.EffectTarget, HitReceiver, GameplayTagAssetInterface, BodyDeath, MoverWatcher {

    public static final String TYPE = "ability_system";

    private record TagRegistration(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {}

    /** One count change of one tag, as {@link #ON_TAG_CHANGED} hands it over. */
    public record TagCountChanged(GameplayTag tag, int count, int previousCount) {}

    /**
     * A tag's count on this body moved — every count change of every tag, heard on the ability system the script's
     * object reaches ({@link AbilitySystems#of}). Unreal's {@code RegisterGenericGameplayTagEvent} is told only as a
     * tag comes and goes; every change is what its per-tag {@code AnyCountChange} hears, and this hears it of every
     * tag.
     *
     * <p>Unreal hands a Blueprint this only through its wait tasks ({@code Wait Gameplay Tag Add/Remove}); the
     * delegate itself is native. An entry is ours.
     *
     * <p>The filter matches exactly: a change is told once per tag in its chain (the tag, then each ancestor), so an
     * entry on {@code state} takes the {@code state} change and not also the {@code state.stunned} one.
     */
    public static final ESEvent<AbilitySystemComponent, TagCountChanged> ON_TAG_CHANGED = ESEvent.builder(
                    "es:ability_system/tag_changed",
                    "es.event.ability_system.tag_changed",
                    AbilitySystemComponent.class,
                    TagCountChanged.class)
            .docs("kg.node.es_on_tag_changed")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .subscriber((system, listener) -> system.addTagListener(
                    EventType.ANY_COUNT_CHANGE,
                    (tag, count, previous) -> listener.accept(new TagCountChanged(tag, count, previous))))
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter(
                    "tag",
                    "es.node.option.tag_filter",
                    EsTagTypeHandles.TAG,
                    (filter, change) -> change.tag() == GameplayTag.tryOf(filter))
            .param("tag", EsTagTypeHandles.TAG, "es.event.param.tag", change -> change.tag()
                    .name())
            .param("count", Integer.class, "es.event.param.count", TagCountChanged::count)
            .param("held", Boolean.class, "es.event.param.held", change -> change.count() > 0)
            .build();

    /**
     * An effect was applied to this body — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}
     * ({@link #onGameplayEffectAppliedToSelf}), heard on the ability system the script's object reaches.
     *
     * <p>Unreal hands a Blueprint this only through {@code Wait Gameplay Effect Applied To Self} and its async
     * action; the delegate itself is native. An entry is ours, as {@link #ON_TAG_CHANGED} is.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_GAMEPLAY_EFFECT_APPLIED_TO_SELF =
            ESEvent.builder(
                            "es:ability_system/effect_applied_to_self",
                            "es.event.ability_system.effect_applied_to_self",
                            AbilitySystemComponent.class,
                            EffectApplied.class)
                    .docs("kg.node.es_on_effect_applied_to_self")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .side(ESEvent.Side.SIMULATING)
                    .delegate(system -> system.appliedToSelf)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter(
                            "assetTag",
                            "es.event.filter.effect_asset_tag",
                            EsTagTypeHandles.TAG,
                            (filter, applied) -> hasAssetTag(applied.spec(), filter))
                    .param("source", Entity.class, "es.event.param.effect_source", EffectApplied::body)
                    .param("effect", String.class, "es.event.param.effect", applied -> applied.spec()
                            .def()
                            .id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
                    .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
                    .build();

    /**
     * This body applied an effect to one — Unreal's {@code OnGameplayEffectAppliedDelegateToTarget}
     * ({@link #onGameplayEffectAppliedToTarget}): told on the applier's side, the effect's instigator's.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_GAMEPLAY_EFFECT_APPLIED_TO_TARGET =
            ESEvent.builder(
                            "es:ability_system/effect_applied_to_target",
                            "es.event.ability_system.effect_applied_to_target",
                            AbilitySystemComponent.class,
                            EffectApplied.class)
                    .docs("kg.node.es_on_effect_applied_to_target")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .side(ESEvent.Side.SIMULATING)
                    .delegate(system -> system.appliedToTarget)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter(
                            "assetTag",
                            "es.event.filter.effect_asset_tag",
                            EsTagTypeHandles.TAG,
                            (filter, applied) -> hasAssetTag(applied.spec(), filter))
                    .param("target", Entity.class, "es.event.param.effect_target", EffectApplied::body)
                    .param("effect", String.class, "es.event.param.effect", applied -> applied.spec()
                            .def()
                            .id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
                    .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
                    .build();

    /**
     * An effect's tags and modifiers went on this body — Unreal's {@code OnActiveGameplayEffectAddedDelegateToSelf}
     * ({@link #onActiveGameplayEffectAddedToSelf}): a lasting effect that arrived awake, and every one that wakes.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_ACTIVE_GAMEPLAY_EFFECT_ADDED =
            ESEvent.builder(
                            "es:ability_system/active_effect_added",
                            "es.event.ability_system.active_effect_added",
                            AbilitySystemComponent.class,
                            EffectApplied.class)
                    .docs("kg.node.es_on_active_effect_added")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .delegate(system -> system.addedToSelf)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter(
                            "assetTag",
                            "es.event.filter.effect_asset_tag",
                            EsTagTypeHandles.TAG,
                            (filter, applied) -> hasAssetTag(applied.spec(), filter))
                    .param("effect", String.class, "es.event.param.effect", applied -> applied.spec()
                            .def()
                            .id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
                    .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
                    .build();

    /**
     * An effect came off this body — Unreal's {@code OnAnyGameplayEffectRemovedDelegate}
     * ({@link #onAnyGameplayEffectRemoved}).
     */
    public static final ESEvent<AbilitySystemComponent, EffectRemovalInfo> ON_GAMEPLAY_EFFECT_REMOVED = ESEvent.builder(
                    "es:ability_system/effect_removed",
                    "es.event.ability_system.effect_removed",
                    AbilitySystemComponent.class,
                    EffectRemovalInfo.class)
            .docs("kg.node.es_on_effect_removed")
            .category("es.event.category.ability")
            .providedBy("es.event.provider.ability_system")
            .delegate(system -> system.anyRemoved)
            .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
            .filter(
                    "assetTag",
                    "es.event.filter.effect_asset_tag",
                    EsTagTypeHandles.TAG,
                    (filter, info) -> info.activeEffect() != null
                            && hasAssetTag(info.activeEffect().spec(), filter))
            .param(
                    "effect",
                    String.class,
                    "es.event.param.effect",
                    info -> info.activeEffect() == null
                            ? ""
                            : info.activeEffect().def().id())
            .param(
                    "activeHandle",
                    Integer.class,
                    "es.event.param.active_handle",
                    info -> info.activeEffect() == null
                            ? 0
                            : info.activeEffect().handle())
            .param("removalInfo", EffectRemovalInfo.class, "es.event.param.removal_info", info -> info)
            .build();

    /**
     * A periodic effect on this body executed — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf}
     * ({@link #onPeriodicGameplayEffectExecuteOnSelf}). The authority's alone: nobody else runs a period.
     */
    public static final ESEvent<AbilitySystemComponent, EffectApplied> ON_PERIODIC_GAMEPLAY_EFFECT_EXECUTED =
            ESEvent.builder(
                            "es:ability_system/periodic_effect_executed",
                            "es.event.ability_system.periodic_effect_executed",
                            AbilitySystemComponent.class,
                            EffectApplied.class)
                    .docs("kg.node.es_on_periodic_effect_executed")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .side(ESEvent.Side.SERVER)
                    .delegate(system -> system.periodicOnSelf)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter(
                            "assetTag",
                            "es.event.filter.effect_asset_tag",
                            EsTagTypeHandles.TAG,
                            (filter, applied) -> hasAssetTag(applied.spec(), filter))
                    .param("source", Entity.class, "es.event.param.effect_source", EffectApplied::body)
                    .param("effect", String.class, "es.event.param.effect", applied -> applied.spec()
                            .def()
                            .id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", EffectApplied::spec)
                    .param("activeHandle", Integer.class, "es.event.param.active_handle", EffectApplied::activeHandle)
                    .build();

    /**
     * An immunity on this body turned an effect away — Unreal's {@code OnImmunityBlockGameplayEffectDelegate}
     * ({@link #onImmunityBlockGameplayEffect}).
     */
    public static final ESEvent<AbilitySystemComponent, ImmunityBlocked> ON_GAMEPLAY_EFFECT_BLOCKED_BY_IMMUNITY =
            ESEvent.builder(
                            "es:ability_system/effect_blocked_by_immunity",
                            "es.event.ability_system.effect_blocked_by_immunity",
                            AbilitySystemComponent.class,
                            ImmunityBlocked.class)
                    .docs("kg.node.es_on_effect_blocked_by_immunity")
                    .category("es.event.category.ability")
                    .providedBy("es.event.provider.ability_system")
                    .side(ESEvent.Side.SIMULATING)
                    .delegate(system -> system.immunityBlocked)
                    .locator(ESEventLocators.single(AbilitySystems::of, "es.event.locator.ability_system"))
                    .filter(
                            "assetTag",
                            "es.event.filter.effect_asset_tag",
                            EsTagTypeHandles.TAG,
                            (filter, blocked) -> hasAssetTag(blocked.blockedSpec(), filter))
                    .param("effect", String.class, "es.event.param.effect", blocked -> blocked.blockedSpec()
                            .def()
                            .id())
                    .param("spec", EffectSpec.class, "es.event.param.effect_spec", ImmunityBlocked::blockedSpec)
                    .param(
                            "immunityHandle",
                            Integer.class,
                            "es.event.param.immunity_handle",
                            blocked -> blocked.immunity().handle())
                    .build();

    /** Whether the application carries {@code written}, or a tag under it, among its asset tags — a filter's test. */
    private static boolean hasAssetTag(EffectSpec spec, String written) {
        GameplayTag tag = GameplayTag.tryOf(written);
        return tag != null && spec.allAssetTags().hasTag(tag);
    }

    /**
     * Which attribute sets this body is given when it loads — Unreal's {@code DefaultStartingData}, a set by name
     * rather than C++ class. Granting the same attribute twice does nothing, by design: sets overlap, and a second
     * grant must not restore a boss to full health ({@link AttributeContainer#grant}). So the order is the rule: a set
     * higher in the list decides an attribute two of them declare, and the lower one's declaration of it is said once
     * in the log when it differs.
     */
    @Configurable(name = "es.ability_system.attribute_sets", tips = "es.ability_system.attribute_sets.tips")
    @ConfigList
    @ESAssetRef(ESAssetKinds.ATTRIBUTE_SET_ID)
    private List<AssetRef> attributeSets = new ArrayList<>(List.of(
            AssetRef.of(AttributeSets.VITALS), AssetRef.of(AttributeSets.COMBAT), AssetRef.of(AttributeSets.VANILLA)));

    /**
     * The level its attributes start at — what each attribute's level curve is read at as the sets are granted
     * ({@link AttributeDef#baseCurve}). Unreal's {@code InitAttributeSetDefaults(ASC, Group, Level, true)}, which a
     * project calls itself as a character spawns ({@code AttributeSet.cpp}); {@link #initAttributeSetDefaults} moves it.
     */
    @Configurable(name = "es.ability_system.attribute_level", tips = "es.ability_system.attribute_level.tips")
    @ConfigNumber(range = {1, 10000})
    private int attributeLevel = 1;

    /**
     * Whether the numbers Minecraft keeps of the body start this system's attributes, rather than the sets' starting the
     * body: health and its ceiling, attack, knockback resistance and attack speed. For a system put on whatever body
     * comes, whose set of 20 health is no dragon's. Off by default, as a body with sets is what its sets say.
     */
    @Configurable(name = "es.ability_system.keep_body_numbers", tips = "es.ability_system.keep_body_numbers.tips")
    private boolean keepsBodyNumbers;

    private final AttributeContainer attributes = new AttributeContainer();
    private final ActiveEffects effects = new ActiveEffects(this);

    /** How many attribute set grants hold each attribute a grant added; at none it goes. */
    private final Map<String, Integer> grantedAttributeHolds = new HashMap<>(0);

    /** The authority's: how many {@link #grantAttributeSet} grants there are of each set, in the order they came. */
    private final Map<String, Integer> grantedAttributeSets = new LinkedHashMap<>(0);

    /** A copy's: what it holds for each set the authority was last heard to have granted. */
    private final Map<String, AttributeGrant> copiedAttributeSets = new LinkedHashMap<>(0);

    {
        effects.setListener(new EffectEvents());
    }
    /** A client's copies of the authority's effects, by the authority's handle — one map per field they come in. */
    private final Map<Integer, ActiveEffect> mirrored = new HashMap<>(0);

    private final Map<Integer, ActiveEffect> ownerMirrored = new HashMap<>(0);
    /** Whether this client's copy was the owner's at the last tick — losing it drops {@link #ownerMirrored}. */
    private boolean wasOwnerCopy;
    /** The entity id of the player steering this body when last asked, {@link #NOBODY} for none. */
    private int steeringPlayer = NOBODY;

    private static final int NOBODY = -1;
    /**
     * Each effect's context as it crosses the wire, made once per context: fixed when its spec is made, and new only
     * when a stack lands with a spec of its own — which is why the context it was made from is kept beside it.
     */
    private final Map<Integer, EncodedContext> contextWire = new HashMap<>(0);

    private record EncodedContext(EffectContext context, byte[] bytes) {}

    /**
     * Each grant's source object as it crosses the wire — written once each time it is set
     * ({@link AbilitySpec#sourceObjectReference}): a source collected afterwards does not change what is sent.
     */
    private final Map<Integer, EncodedSource> sourceWire = new HashMap<>(0);

    private record EncodedSource(@Nullable java.lang.ref.WeakReference<Object> reference, @Nullable CompoundTag tag) {}
    /** For a chance-to-apply — rolled where {@code canApply} runs, the authority's and a predicting client's. */
    private static final Random RANDOM = new Random();

    /**
     * Which abilities this body is granted when it loads, each bound to its input as an ability set's row is — the same
     * row ({@link AbilityGrantRow}), for a body whose grants are its own rather than a set's.
     */
    @Configurable(name = "es.ability_system.abilities", tips = "es.ability_system.abilities.tips")
    @ConfigList(configuratorMethod = "grantRow", addDefaultMethod = "newGrantRow", canReorder = false)
    private List<AbilityGrantRow> abilityRows = new ArrayList<>();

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
    /** While set, a base that moves is not written to Minecraft's at once ({@link #writeThrough}). */
    private boolean writeThroughHeld;
    /**
     * The base of {@code es:max_health} this and Minecraft last agreed on, NaN before they first have — what
     * {@link VanillaAttributeBridge#reconcileVitals} merges a change on either side from.
     */
    private float agreedMaxHealthBase = Float.NaN;
    /** Minecraft's armour and toughness as our bases last took them in ({@link VanillaAttributeBridge#reconcileTotals}). */
    private final VanillaAttributeBridge.Totals totals = new VanillaAttributeBridge.Totals();

    /**
     * The effect every hit on this body is run through, ours and Minecraft's, once the armour has had it
     * ({@link #incomingDamage}) — or empty to leave the number as it is.
     */
    @Configurable(
            name = "es.ability_system.incoming_damage_effect",
            tips = "es.ability_system.incoming_damage_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef incomingDamageEffect = AssetRef.EMPTY;

    /** The same for healing. */
    @Configurable(
            name = "es.ability_system.incoming_healing_effect",
            tips = "es.ability_system.incoming_healing_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef incomingHealingEffect = AssetRef.EMPTY;

    /**
     * What the framework puts on this body as its poise runs out ({@link #breakPoise}) — {@code es:poise_broken} unless a
     * project names its own, so a break's length and whatever else it gives are that effect's. A row on the body rather
     * than a parameter of the break: the framework's break passes none. Empty is {@code es:poise_broken} too.
     */
    @Configurable(name = "es.ability_system.poise_break_effect", tips = "es.ability_system.poise_break_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef poiseBreakEffect = AssetRef.of(StandardEffects.POISE_BROKEN);

    /**
     * What the framework puts on this body each time an attack reaches it or it attacks ({@code InCombat}) —
     * {@code es:in_combat} unless a project names its own, so how long a fight lasts after the last blow is that
     * effect's. Empty: this body is never put in combat by the framework, a training dummy's choice.
     */
    @Configurable(name = "es.ability_system.in_combat_effect", tips = "es.ability_system.in_combat_effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef inCombatEffect = AssetRef.of(StandardEffects.IN_COMBAT);

    /**
     * Whether dying runs the teardown ({@link #clearOnDeath}). Off by default, as a death animation that is an ability,
     * or a curse meant to outlive the body, are real designs. A setting and not an attribute: nothing about it is a
     * number an effect would move for a while.
     */
    @Configurable(name = "es.ability_system.clear_on_death", tips = "es.ability_system.clear_on_death.tips")
    private boolean clearsOnDeath;

    /**
     * Whether the input tags of whoever steers this body start its abilities as well as their own body's: for what a
     * player rides and acts through, a dragon breathing fire at a key. Off, a vehicle's abilities are its own affair.
     */
    @Configurable(name = "es.ability_system.driver_input", tips = "es.ability_system.driver_input.tips")
    private boolean takesDriverInput;

    private final List<AbilitySpec> abilities = new ArrayList<>(0);
    /**
     * The instances running under each grant, oldest first — Unreal's {@code GetAbilityInstances}. By handle, not
     * ability id: a body granted the same ability twice runs the two independently.
     */
    private final Map<Integer, List<AbilityActivation>> activations = new HashMap<>(0);
    /**
     * Each Per Actor grant's one instance, made as it is granted and used by every activation — Unreal's primary
     * instance ({@code CreateNewInstanceOfAbility} from {@code GiveAbility} / {@code OnGiveAbility}).
     */
    private final Map<Integer, AbilityActivation> primaryInstances = new HashMap<>(0);
    /**
     * What a Per Execution grant is asked before any run of it exists — what Unreal asks of the class default object.
     * Only for an ability that answers something: a Java one, made as it is given; a graph with a question entry, made
     * when first asked. It keeps nothing it is told, as Unreal's CDO should not.
     */
    private final Map<Integer, AbilityActivation> defaultInstances = new HashMap<>(0);
    /**
     * What the abilities running have said may not start, counted — Unreal's {@code BlockedAbilityTags}: each run's
     * {@code blockAbilitiesWithTag} counted on as it is set up and off as it ends
     * ({@link AbilityActivation#setShouldBlockOtherAbilities}). Counted, not rebuilt from what runs: a rebuild inside
     * a cancel would wipe blocks put on before it.
     *
     * <p>Separate from the body's own tags, as in Unreal. What effects block sits beside it
     * ({@link #effectBlockedAbilityTags}) only so that the debugger can say which; every gate asks both.
     */
    private final GameplayTagCountContainer abilityBlockedTags = new GameplayTagCountContainer();

    private int nextHandle = 1;

    /**
     * The tags, by who is told about them — one container per {@link TagReplicationState}; Unreal 5.8 keeps one map
     * whose entries carry the state.
     *
     * <p>On the authority a tag's count is the sum. On a client only {@link TagReplicationState#NONE} (its own) and
     * {@link TagReplicationState#TAG_AND_COUNT_TO_ALL} (what it was told) are used, and the count it sees is the larger:
     * Unreal's client overwrites a told count ({@code SetTagCount}) rather than adding to a predicted one.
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
     * The body's mover's tags — {@code mover.is_in_air}, a crouch, a running layered move's — held here too, so every
     * rule that reads this body's tags reads them: an ability's "not in the air", an effect paused while swimming, an
     * ability started while gliding (es-builtin-res sheet). Unreal's GAS cannot see its Mover's tags;
     * Lyra copies the movement mode
     * into the ability system under names of its own ({@code Movement.Mode.*}). Here the same names, all of them.
     *
     * <p>A layer of its own, kept in step by the mover's tag changes ({@link #mirroredMover}): told only when a tag comes
     * or goes — a jump, a landing — and otherwise costing nothing, read as every other layer is. Each count is 0 or 1,
     * set rather than added, since the mover says what it holds, not how often. Never told to anyone: each copy's
     * mover says its own, as each copy simulates its own movement.
     */
    private final GameplayTagCountContainer moverTags = new GameplayTagCountContainer();

    /** The mover {@link #moverTags} mirrors — the one describing this body — or null for none. */
    @Nullable
    private MovementComponent mirroredMover;

    /**
     * The mover {@code state.movement_stopped} holds input back on, and the fields it locked there — Lyra's
     * {@code Gameplay.MovementStopped}, which its movement component reads as a max speed of nothing. Here the body's own
     * movement input is held back instead, every lockable field of every move block, as an Input Lock Window holds them
     * ({@code MoveInputLocks}): pushes, launches and gravity still move it, as Lyra's leave them.
     */
    @Nullable
    private MovementComponent stoppedMover;

    private List<MoveInputField> stoppedFields = List.of();

    {
        // one listener a layer, on the one tag: the rest of the tags cost nothing
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            layer.addListener(
                    EsGameplayTags.STATE_MOVEMENT_STOPPED, EventType.NEW_OR_REMOVED, (tag, now, was) -> stopMovement());
        }
    }

    /** Takes the locks or gives them back as the body holds the tag and has a mover — see {@link #stoppedMover}. */
    private void stopMovement() {
        MovementComponent want =
                isActive() && !standingAside && hasTag(EsGameplayTags.STATE_MOVEMENT_STOPPED) ? mirroredMover : null;
        if (want == stoppedMover) {
            return;
        }
        if (stoppedMover != null) {
            for (MoveInputField field : stoppedFields) {
                stoppedMover.inputLocks().lock(field, false);
            }
        }
        stoppedMover = want;
        stoppedFields = List.of();
        if (want != null) {
            List<MoveInputField> locked = new ArrayList<>();
            for (MoveIntentBlockType<?> type : MoveIntentBlocks.authorable()) {
                for (MoveInputField field : type.fields()) {
                    if (field.lockable()) {
                        want.inputLocks().lock(field, true);
                        locked.add(field);
                    }
                }
            }
            stoppedFields = List.copyOf(locked);
        }
    }

    /**
     * The mover {@code es:move_speed} and {@code es:jump_height_scale} scale, the modifier kept queued there and the
     * speed scale and jump speed scale it was queued at — see {@link #scaleMovement}.
     */
    @Nullable
    private MovementComponent scaledMover;

    private int moveAttributesModifier = MovementModifier.NO_HANDLE;
    private float queuedSpeedScale = 1f;
    private float queuedJumpScale = 1f;

    /**
     * Keeps {@code es:move_speed} and {@code es:jump_height_scale} on the mover that describes this body: one
     * {@link MoveAttributesModifier} at those scales, queued again whenever either or the mover changes, none while both
     * are 1. Unreal Mover's own way to change the terms a mode moves under, and mover state: it replicates and rolls
     * back with the rest, so a client's prediction runs the same speeds. The authority's to queue, as every modifier is
     * ({@code MovementComponent.queueMovementModifier}); clients have it with the mover's state. A body Minecraft moves
     * has the same scales on its movement speed and jump strength ({@code VanillaAttributeBridge}).
     *
     * <p>Checked every tick as well: a body's saved state brings its mover's modifiers back and not its effects, so a
     * restored copy would outlive the slow that made it, and the restore drops the one queued since. And the jump's
     * speed scale is worked out again, from the gravity and the authored jump speed as they are now.
     */
    private void scaleMovement() {
        MovementComponent want = isActive() && isAuthority() && !standingAside ? mirroredMover : null;
        float speed = want == null ? 1f : scaleOf(AttributeSets.MOVE_SPEED);
        float jumpHeight = want == null ? 1f : scaleOf(AttributeSets.JUMP_HEIGHT_SCALE);
        float jump = jumpHeight == 1f ? 1f : jumpSpeedScale(want, jumpHeight);
        if (want == scaledMover && speed == queuedSpeedScale && jump == queuedJumpScale && holdsOnlyOurs(want)) {
            return;
        }
        // every one of the kind, ours and any a restore brought back — gone at once: the new one is not taken for the
        // same modifier as it starts (MovementModifier.matches)
        if (scaledMover != null) {
            scaledMover.cancelModifiers(MoveAttributesModifier.TYPE);
        }
        if (want != null && want != scaledMover) {
            want.cancelModifiers(MoveAttributesModifier.TYPE);
        }
        scaledMover = want;
        queuedSpeedScale = speed;
        queuedJumpScale = jump;
        moveAttributesModifier = MovementModifier.NO_HANDLE;
        if (want != null && (speed != 1f || jump != 1f)) {
            moveAttributesModifier = want.queueModifier(MoveAttributesModifier.of(speed, jump));
        }
    }

    /** Whether the attributes' kind on {@code mover} is exactly the one queued here — none, when none is. */
    private boolean holdsOnlyOurs(@Nullable MovementComponent mover) {
        if (mover == null) {
            return true;
        }
        MovementModifierGroup modifiers = mover.state().modifiers;
        int found = 0;
        boolean ours = false;
        for (int i = 0; i < modifiers.activeCount() + modifiers.queuedCount(); i++) {
            MovementModifier modifier = i < modifiers.activeCount()
                    ? modifiers.activeAt(i)
                    : modifiers.queuedAt(i - modifiers.activeCount());
            if (modifier instanceof MoveAttributesModifier) {
                found++;
                ours |= modifier.handle() == moveAttributesModifier;
            }
        }
        return moveAttributesModifier == MovementModifier.NO_HANDLE ? found == 0 : found == 1 && ours;
    }

    /** {@code attribute}'s current value as a scale: never below 0, and 1 on a body not granted it. */
    private float scaleOf(String attribute) {
        return attributes.has(attribute) ? Math.max(0f, attributes.current(attribute)) : 1f;
    }

    /** The scale on {@code mover}'s jump speed that rises {@code heightScale} times as high, read as it is queued. */
    private float jumpSpeedScale(MovementComponent mover, float heightScale) {
        CharacterMovementSettings character = mover.settings().characterMovement();
        Entity body = hostEntity();
        return CharacterMovementComponent.jumpSpeedScale(
                heightScale,
                character == null ? 0f : character.jumpUpwardsSpeed,
                body == null ? MoveEnv.VANILLA_GRAVITY : MoveEnvSampler.gravity(body));
    }

    private final MovementComponent.GameplayTagListener moverTagListener = new MovementComponent.GameplayTagListener() {
        @Override
        public void onGameplayTagAdded(
                MovementComponent mover, GameplayTag tag, MovementComponent.MoverEventContext context, boolean ext) {
            changeTags(() -> moverTags.setCount(tag, 1));
        }

        @Override
        public void onGameplayTagRemoved(
                MovementComponent mover, GameplayTag tag, MovementComponent.MoverEventContext context, boolean ext) {
            changeTags(() -> moverTags.setCount(tag, 0));
        }
    };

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
     * Whether the body holds the tag, or any tag under it: holding {@code state.stunned.hard} matches
     * {@code state.stunned}. However it came to hold it: an ability's, an effect's, one the server told it about.
     *
     * @param tagToCheck the tag
     * @implNote Unreal's {@code HasMatchingGameplayTag}.
     */
    @ScriptCallable(name = "hasMatchingGameplayTag", pure = true, category = "es_tags", keywords = "has tag")
    public boolean hasTag(@Nullable GameplayTag tagToCheck) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasTag(tagToCheck)) {
                return true;
            }
        }
        return moverTags.hasTag(tagToCheck);
    }

    public boolean hasTagExact(@Nullable GameplayTag tag) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasTagExact(tag)) {
                return true;
            }
        }
        return moverTags.hasTagExact(tag);
    }

    /**
     * Whether the body holds any of the tags, each matched as Has Matching Gameplay Tag matches it. False for none at
     * all.
     *
     * @param tagContainer the tags
     * @implNote Unreal's {@code HasAnyMatchingGameplayTags}.
     */
    @ScriptCallable(name = "hasAnyMatchingGameplayTags", pure = true, category = "es_tags", keywords = "has any tags")
    public boolean hasAny(@Nullable GameplayTagContainer tagContainer) {
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            if (layer.hasAny(tagContainer)) {
                return true;
            }
        }
        return moverTags.hasAny(tagContainer);
    }

    /**
     * Whether the body holds every one of the tags, each matched as Has Matching Gameplay Tag matches it. True for none
     * at all: nothing is asked.
     *
     * @param tagContainer the tags
     * @implNote Unreal's {@code HasAllMatchingGameplayTags}.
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
        return moverTags.hasAnyExact(tags);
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
     * One tag layer, for the debugger only. Gameplay must never ask which layer a tag is in: where a tag came from is
     * a replication detail, and a rule that cared would behave differently on the two sides. {@link #hasTag} and
     * friends merge them.
     */
    public GameplayTagCountContainer tagsForDebug(TagReplicationState state) {
        return tagLayers.get(state);
    }

    /** The mover's tags as this body holds them — see {@link #moverTags}. The debugger's, as {@link #tagsForDebug}. */
    public GameplayTagCountContainer moverTagsForDebug() {
        return moverTags;
    }

    /**
     * What may not start, counted — what running abilities block, or with {@code byEffects} what effects on the body do.
     * The debugger's: gameplay asks {@link #areAbilityTagsBlocked}, which asks both.
     */
    public GameplayTagCountContainer blockedAbilityTagsForDebug(boolean byEffects) {
        return byEffects ? effectBlockedAbilityTags : abilityBlockedTags;
    }

    /**
     * How many times the body holds the tag, the tags under it counted too: two effects each granting it hold it
     * twice.
     *
     * @param gameplayTag the tag
     * @implNote Unreal's {@code GetGameplayTagCount}.
     */
    @ScriptCallable(name = "getGameplayTagCount", pure = true, category = "es_tags", keywords = "tag count")
    public int tagCount(@Nullable GameplayTag gameplayTag) {
        // every layer together — see tagLayers for how
        return combine(ownCount(gameplayTag), replicatedTags.count(gameplayTag));
    }

    /** What this copy holds of {@code tag} other than what it was told: every layer but the told one, the mover's too. */
    private int ownCount(@Nullable GameplayTag tag) {
        int count = moverTags.count(tag);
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
     * Every tag the body holds, as one set: what a tag query is asked about, and what the tag library's set functions
     * take.
     *
     * @return a set of its own, built for the asking
     * @implNote Unreal's {@code GetOwnedGameplayTags}.
     */
    @ScriptCallable(name = "getOwnedGameplayTags", pure = true, category = "es_tags", keywords = "owned tags")
    public GameplayTagContainer ownedTags() {
        // built on request: a query is rare next to a hasTag
        GameplayTagContainer owned = new GameplayTagContainer();
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            owned.addAll(layer.explicitTags());
        }
        owned.addAll(moverTags.explicitTags());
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
     * Whether the tags the body holds satisfy a query.
     *
     * @param tagQuery the query
     * @implNote Unreal's {@code MatchesGameplayTagQuery}, which its Blueprints reach as Does Container Match Tag Query
     *           on Get Owned Gameplay Tags.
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
     * takes from the one count however the tag was held.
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
     * below zero. What that state does not hold comes out of the others, as Unreal's one container of counts would.
     */
    public void removeLooseTag(@Nullable GameplayTag tag, int count, TagReplicationState state) {
        if (tag == null || tag.isNone()) {
            return;
        }
        // one move however many layers it takes from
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
        ESRpc.warnOnce(
                "asc-replicated-tag-client:" + what,
                "a client asked to {} a replicated tag; only the server holds those — use a loose tag "
                        + "for this copy, or make the change on the authority",
                what);
    }

    // ---- loose tags, from a script (doc 47) ----

    /**
     * Holds a tag on the body, {@code count} more times, until Remove Loose Gameplay Tag lets go of it as many times.
     * This copy's alone, unless {@code shouldReplicate}: then the server's, told to everyone who sees the body, and a
     * client asking is refused.
     *
     * @param gameplayTag     the tag
     * @param count           how many times more
     * @param shouldReplicate the server's, told to every watcher, rather than this copy's alone
     * @return whether it is held — false with no tag, or when a client asked for a replicated one
     * @implNote Unreal's {@code AddLooseGameplayTag}.
     */
    @ScriptCallable(name = "addLooseGameplayTag", category = "es_tags", keywords = "add tag")
    public boolean addLooseGameplayTag(
            ScriptContext context,
            GameplayTag gameplayTag,
            @ScriptPin(defaultValue = "1") int count,
            boolean shouldReplicate) {
        return changeLooseTag(context, gameplayTag, count, shouldReplicate, true);
    }

    /**
     * Lets go of a tag {@code count} times; never below zero. The other half of Add Loose Gameplay Tag:
     * {@code shouldReplicate} as it was added.
     *
     * @param gameplayTag     the tag
     * @param count           how many times
     * @param shouldReplicate it was added as the server's
     * @return whether it was let go of — false with no tag, or when a client asked for a replicated one
     * @implNote Unreal's {@code RemoveLooseGameplayTag}.
     */
    @ScriptCallable(name = "removeLooseGameplayTag", category = "es_tags", keywords = "remove tag")
    public boolean removeLooseGameplayTag(
            ScriptContext context,
            GameplayTag gameplayTag,
            @ScriptPin(defaultValue = "1") int count,
            boolean shouldReplicate) {
        return changeLooseTag(context, gameplayTag, count, shouldReplicate, false);
    }

    /**
     * Holds every one of the tags on the body once more. This copy's alone, unless {@code shouldReplicate}, as Add
     * Loose Gameplay Tag.
     *
     * @param gameplayTags    the tags
     * @param shouldReplicate the server's, told to every watcher, rather than this copy's alone
     * @return whether they are held — false for none, or when a client asked for replicated ones
     * @implNote Unreal's {@code AddLooseGameplayTags}, the one its Blueprints have.
     */
    @ScriptCallable(name = "addLooseGameplayTags", category = "es_tags", keywords = "add tags")
    public boolean addLooseGameplayTags(
            ScriptContext context, GameplayTagContainer gameplayTags, boolean shouldReplicate) {
        boolean all = !gameplayTags.isEmpty();
        for (GameplayTag tag : gameplayTags.explicit()) {
            all &= changeLooseTag(context, tag, 1, shouldReplicate, true);
        }
        return all;
    }

    /**
     * Lets go of every one of the tags once, as one change: whoever listens is told once all of them are off.
     *
     * @param gameplayTags    the tags
     * @param shouldReplicate they were added as the server's
     * @return whether they were let go of — false for none, or when a client asked for replicated ones
     * @implNote Unreal's {@code RemoveLooseGameplayTags}.
     */
    @ScriptCallable(name = "removeLooseGameplayTags", category = "es_tags", keywords = "remove tags")
    public boolean removeLooseGameplayTags(
            ScriptContext context, GameplayTagContainer gameplayTags, boolean shouldReplicate) {
        boolean[] all = {!gameplayTags.isEmpty()};
        changeTags(() -> {
            for (GameplayTag tag : gameplayTags.explicit()) {
                all[0] &= changeLooseTag(context, tag, 1, shouldReplicate, false);
            }
        });
        return all[0];
    }

    private boolean changeLooseTag(ScriptContext context, GameplayTag tag, int count, boolean replicated, boolean add) {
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
    public Subscription addTagListener(GameplayTag tag, EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(tag, type, listener);
        tagListeners.computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return () -> removeTagListener(registration);
    }

    /**
     * Hears every tag — Unreal's {@code RegisterGenericGameplayTagEvent} with {@link EventType#NEW_OR_REMOVED}, the only
     * way Unreal's is told; with {@link EventType#ANY_COUNT_CHANGE} it is ours, told every count change of every tag
     * ({@link #ON_TAG_CHANGED}'s).
     */
    public Subscription addTagListener(EventType type, GameplayTagCountContainer.Listener listener) {
        ensureHooks();
        TagRegistration registration = new TagRegistration(GameplayTag.NONE, type, listener);
        anyTagListeners.add(registration);
        return () -> removeTagListener(registration);
    }

    /** What an effect's tag requirement re-asks on: {@code tag} coming or going, told once the change is whole. */
    @Override
    public Subscription onTagNewOrRemoved(GameplayTag tag, Runnable changed) {
        return addTagListener(tag, EventType.NEW_OR_REMOVED, (moved, now, was) -> changed.run());
    }

    /**
     * How many tag listeners are registered — what makes a leaked subscription visible.
     */
    public int tagListenerCount() {
        int total = anyTagListeners.size();
        for (List<TagRegistration> on : tagListeners.values()) {
            total += on.size();
        }
        return total;
    }

    /** Harmless twice: taken out by identity, so a second close finds nothing. */
    private void removeTagListener(TagRegistration registration) {
        // a registration on no tag is either one hearing every tag or one the one-tag form filed under no tag (a wait
        // given none): looked for in both, or the second stays for good
        if (registration.tag.isNone() && takeOut(anyTagListeners, registration)) {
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
        List<GameplayTagCountContainer> layers = new ArrayList<>(tagLayers.values());
        layers.add(moverTags);
        for (GameplayTagCountContainer layer : layers) {
            layer.forEachExplicit((held, count) -> {
                for (GameplayTag tag = held; tag != null && !tag.isNone(); tag = tag.parent()) {
                    reportedCounts.put(tag, tagCount(tag));
                }
            });
        }
        for (GameplayTagCountContainer layer : layers) {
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
     * One change of the body's tags, told once it is whole: every count it moves gathers who that tells (the tag's
     * listeners and every parent's), all told after the last move — as Unreal gathers a tag's and its parents'
     * delegates before calling one, and takes a container off as one (one put on goes a tag at a time).
     *
     * <p>A change made while one is told is told where it is made, as Unreal's nested update is. The rest of this one
     * then tells the counts it gathered, by value, as Unreal's does.
     *
     * <p>Nothing it tells throws out of it but an {@code Error} that is not a {@link LinkageError}: a listener's throw
     * is its own ({@link #tell}), a tag-started ability's is said there ({@link #tagTriggeredAbilities}).
     */
    private void changeTags(Runnable change) {
        if (gatheredTagTellings != null || !hooked) {
            change.run(); // a part of the change being gathered — or nothing hears the layers yet
            return;
        }
        List<Runnable> gathered = new ArrayList<>(0);
        gatheredTagTellings = gathered;
        try {
            change.run();
        } finally {
            gatheredTagTellings = null;
        }
        if (!gathered.isEmpty() && (buffered != null || !heldRequests.isEmpty()) && runsChanging == 0) {
            // ours (doc 57): a press waiting for a window is tried again before anyone hears the change — a swing's
            // committed part ending is the moment its recovery lets the waiting dodge in, and also the moment a move
            // queued behind the swing is let go; the press made to take that move back goes first, as it did. Not
            // while a run is being set up or let go of: it would find that run half there; the next tick tries it
            tickBufferedStart(0f);
        }
        for (Runnable telling : gathered) {
            telling.run();
        }
    }

    /**
     * Counts taken from several layers, or moved between them, told as one move each — what each of {@code tags} and
     * its parents is told is where it ends: a removal from two layers is one step, as in Unreal's one container, and a
     * tag filed again under another state (as the replication mode changes) is no step at all.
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
     * An ability a tag or an event started threw as it started — said once for that ability, on this side and where it
     * threw, naming what started it, and let go: the others are started and told, and whoever changed the tag or sent
     * the event goes on, as Unreal's Blueprint error stays in its ability ({@code ThrowScriptException} logs it and the
     * script goes on past it, or stops that frame for an abort). Kept here: an exception and a {@link LinkageError} (an
     * optional mod missing); any other {@code Error} goes on out.
     */
    private void triggeredThrew(AbilitySpec spec, String startedBy, Throwable thrown) {
        WarnOnce.warn(
                "ability-triggered-threw-" + threwAt(spec.def().id(), thrown),
                thrown,
                "'{}', started by {}, threw as it started; the others went on without it",
                spec.def().id(),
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

    private int tagsMovedAt;

    /** A client's: the body's {@code tickCount} as a tag last came or went. */
    public int tagsMovedAt() {
        return tagsMovedAt;
    }

    /**
     * One layer moved a tag, its children included: who that tells is gathered — with the count {@link #tagCount} says
     * now, against the one the outside was last told — and told once the change is whole ({@link #changeTags}).
     *
     * <p>Not worked out from the moving layer's before and after: on a client, a layer moving under the larger one
     * changes nothing anybody hears, and a change made while another is told moves from what that one gathered.
     */
    private void onLayerChanged(GameplayTag tag) {
        if (layersQuiet) {
            return; // a move across layers, told once it is over
        }
        int newCombined = tagCount(tag);
        int oldCombined = reportedCounts.getInt(tag);
        if (newCombined == oldCombined) {
            return; // a client's layer moved under the larger one
        }
        if (newCombined == 0) {
            reportedCounts.removeInt(tag);
        } else {
            reportedCounts.put(tag, newCombined);
        }
        boolean significant = (oldCombined == 0) != (newCombined == 0);
        if (significant && !isAuthority()) {
            Entity body = hostEntity();
            tagsMovedAt = body == null ? 0 : body.tickCount;
        }
        List<Runnable> into = gatheredTagTellings;
        if (into != null) {
            gatherTellings(into, tag, newCombined, oldCombined, significant);
            return;
        }
        // a layer written outside a change (nothing here does; a test or a debug view might): told as it comes
        List<Runnable> alone = new ArrayList<>(4);
        gatherTellings(alone, tag, newCombined, oldCombined, significant);
        alone.forEach(Runnable::run);
    }

    /**
     * Who one tag's move tells, in Unreal's order: those hearing every tag, then the tag's own hearing every count, then
     * its own hearing it come and go, and last the abilities it starts and stops (Unreal's {@code MonitoredTagChanged}).
     * Each list is taken now, and told the last added first, as Unreal's native multicast delegates are.
     *
     * <p>The abilities always last. Unreal binds them with the first grant the tag triggers, so there they come before
     * a listener of the tag that was there before that grant.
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
    private void gather(
            List<Runnable> into,
            List<TagRegistration> from,
            GameplayTag tag,
            int now,
            int was,
            boolean significant,
            @Nullable EventType only) {
        for (int i = from.size() - 1; i >= 0; i--) {
            TagRegistration registration = from.get(i);
            boolean told = only != null
                    ? registration.type == only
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
     * Every listener there as the telling began, the last added first, as Unreal's native multicast delegates are — but not one
     * taken out meanwhile (a task's chain ending and restarting its run), so it does not act on the next run with the
     * last run's state. One added meanwhile is not told this time. Each is told whatever another throws
     * ({@link #listenerThrew}).
     *
     * <p>Unreal's in-place broadcasts skip what was unbound while they ran, the same; its tag and gameplay-event
     * dispatches broadcast copies and skip only garbage (an ended task), so ours is stricter for anything else that
     * listens. Held is by identity: one taken out and added back as the same object meanwhile is told, where Unreal's
     * new binding would not be.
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
                } catch (Exception | LinkageError e) {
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
        WarnOnce.warn(
                "asc-listener-threw-" + threwAt(what, thrown),
                thrown,
                "something waiting on {} threw; the others are told all the same",
                what);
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
     * One listener told — only that one lost if it throws, said once, as a Blueprint's broken handler costs Unreal's
     * broadcast nothing. What is kept is what {@link #triggeredThrew} keeps.
     */
    private void tell(TagRegistration registration, GameplayTag tag, int now, int was) {
        try {
            registration.listener.onTagCountChanged(tag, now, was);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "asc-tag-listener-threw-" + threwAt(tag.name(), e),
                    e,
                    "something listening to '{}' threw; the change goes on without it",
                    tag.name());
        }
    }

    /**
     * The abilities a tag starts, and the ones it stops — Unreal's {@code MonitoredTagChanged}, transcribed.
     *
     * <ul>
     *   <li>The count went above zero — try to activate, for both kinds of tag trigger (and an event trigger beside
     *       one, below), the count as the event's magnitude ({@code EventData.EventMagnitude = NewCount}).</li>
     *   <li>The count reached zero — cancel, and only for {@code OWNED_TAG_PRESENT}: "when set on fire, scream"
     *       finishes on its own, "while stunned, stand there" ends when the stun does.</li>
     * </ul>
     *
     * <p>Exact tag, not hierarchical — Unreal compares {@code EventTag == Tag} here, unlike a gameplay event. Only on a
     * crossing of zero, never on a restack.
     *
     * <p>Only grants a tag trigger names the tag on are looked at — Unreal's {@code OwnedTagTriggeredAbilities[Tag]} —
     * but on each, every trigger naming it answers, an event trigger included (Unreal asks the source only of a
     * cancel), as in Unreal.
     */
    private void tagTriggeredAbilities(GameplayTag tag, int newCount) {
        if (abilities.isEmpty()) {
            return;
        }
        for (AbilitySpec spec : abilities.toArray(new AbilitySpec[0])) {
            if (!monitors(spec, tag) || !hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                continue;
            }
            // every trigger of it that names the tag, the grant's DynamicAbilityTriggers included
            for (AbilityTrigger trigger : spec.triggers()) {
                if (!trigger.tag().equals(tag)) {
                    continue;
                }
                if (newCount > 0) {
                    try {
                        // no key: Unreal passes FPredictionKey() here, not the scoped one
                        internalTryActivateAbility(
                                spec.handle(),
                                PredictionKey.NONE,
                                GameplayEventData.of(tag, hostEntity(), hostEntity(), newCount));
                    } catch (Exception | LinkageError e) {
                        triggeredThrew(spec, "'" + tag.name() + "' coming on", e);
                    }
                } else if (trigger.source() == AbilityTrigger.Source.OWNED_TAG_PRESENT) {
                    // Unreal's "Try to cancel, but only if the type is right"
                    cancelAbilitySpec(spec, null);
                }
            }
        }
    }

    // ---- the attribute layer ----

    /**
     * Grants the configured sets, so the numbers exist before the first thing that reads them. The attribute sets of
     * its ability sets are the body's own as its plain list's are, on both sides; their abilities and effects are the
     * authority's to give.
     */
    @Override
    public void onLoaded() {
        super.onLoaded();
        // one that gives way waits for the entity's other trees, built after it in the same pass (onBeginPlay)
        PrefabInstance tree = tree();
        standingAside = tree != null && tree.yields();
        List<AbilitySetDef> abilitySets = new ArrayList<>();
        Set<String> attributeRefs = new LinkedHashSet<>(attributeSets());
        for (String ref : abilitySetRefs()) {
            AbilitySetDef set = assets().get(ESAssetKinds.ABILITY_SET, ref);
            if (set == null) {
                WarnOnce.warn(
                        "ability-set-ref-" + ref, "no ability set asset called '%s' — this body was not given it", ref);
                continue;
            }
            abilitySets.add(set);
            attributeRefs.addAll(set.attributeSets());
        }
        Map<String, String> grantedBy = new HashMap<>();
        for (String id : attributeRefs) {
            AttributeSetDef set = assets().get(ESAssetKinds.ATTRIBUTE_SET, id);
            if (set == null) {
                WarnOnce.warn(
                        "attribute-set-" + id,
                        "no attribute set called '%s', in the registry or the library — "
                                + "this body has none of its attributes",
                        id);
                continue;
            }
            sayShadowed(set, grantedBy);
            attributes.grant(set);
        }
        // the bases, then the ceilings — after every grant, not per set: health and max health can come from
        // different sets. A base a level curve set holds none of Minecraft's armour any more
        totals.forget(setBasesAtLevel(attributeLevel, true));
        AttributeSets.installCeilings(attributes, isAuthority());
        // now, before a level is gained or the bridge takes Minecraft's ceiling in: the sets' own number
        setsMaxHealthBase =
                attributes.has(AttributeSets.MAX_HEALTH) ? attributes.base(AttributeSets.MAX_HEALTH) : Float.NaN;
        if (keepsBodyNumbers && isAuthority() && hostEntity() instanceof LivingEntity living) {
            VanillaAttributeBridge.seedBodyNumbers(this, living);
        }
        // the container never looks an asset up itself, so it stays testable without a library
        effects.setResolver(this::resolveEffect);
        effects.setClock(this::gameTick);

        // the server grants and its owner's client is told, as Unreal's GiveAbility refuses on a client: a client's
        // own grants would carry handles the server never made
        for (AbilitySetDef.Entry entry : isAuthority() ? abilityEntries() : List.<AbilitySetDef.Entry>of()) {
            AbilityDef ability = resolveAbility(entry.ability());
            if (ability == null) {
                WarnOnce.warn(
                        "ability-ref-" + entry.ability(),
                        "no ability asset called '%s' — this body was not granted it",
                        entry.ability());
                continue;
            }
            grantAbility(grantOf(ability, entry));
        }
        for (AbilitySetDef set : isAuthority() ? abilitySets : List.<AbilitySetDef>of()) {
            giveAbilitiesAndEffects(set, List.of());
        }
        // once, here, not inside install(): install is retried until the body is in a world
        // a replicated number moved, however it moved — a mod's attributes().setBase included, which nothing else here
        // hears: said now, rather than when something else marks this or the sync spot-check finds the difference; and
        // one Minecraft keeps too written into Minecraft's (writeThrough)
        attributes.addBaseListener((owner, def) -> {
            markReplicatedAttributeDirty(def);
            if (!writeThroughHeld && writesThrough()) {
                writeThrough(def.id());
            }
        });
        attributes.addListener((owner, def, oldValue, newValue) -> {
            markReplicatedAttributeDirty(def);
            if (attributeBridgeInstalled) {
                VanillaAttributeBridge.onChanged(this, def.id());
            }
            if (AttributeSets.MOVE_SPEED.equals(def.id()) || AttributeSets.JUMP_HEIGHT_SCALE.equals(def.id())) {
                scaleMovement();
            } else if (AttributeSets.POISE.equals(def.id()) && oldValue > 0f && newValue <= 0f) {
                breakPoise();
            }
        });
        // super armour holds Minecraft's knockback resistance from the moment it comes to the moment it goes: told by
        // each layer itself, as the outer listeners would hook every body for one tag
        GameplayTagCountContainer.Listener firm = (tag, now, was) -> {
            if (attributeBridgeInstalled && hostEntity() instanceof LivingEntity living) {
                VanillaAttributeBridge.reconcileFirm(this, living);
            }
        };
        for (GameplayTagCountContainer layer : tagLayers.values()) {
            layer.addListener(EsGameplayTags.STATE_SUPER_ARMOR, EventType.NEW_OR_REMOVED, firm);
        }
        moverTags.addListener(EsGameplayTags.STATE_SUPER_ARMOR, EventType.NEW_OR_REMOVED, firm);
        if (!standingAside) {
            bridge();
        }
    }

    /** Whether another ability system is the entity's while this is mounted to give way — asked again by {@link #bridge}. */
    private boolean standingAside;

    /** Whether it leaves the body to another ability system: the one {@link AbilitySystems#of} answers with instead. */
    public boolean isStandingAside() {
        return standingAside;
    }

    /**
     * Takes the body's health, armour and the rest as its own ({@link VanillaAttributeBridge#install}), or lets go of
     * them while it stands aside. Asked every tick, as there is no event for "the body is in a world now" (a component
     * built before its entity exists has nothing to bridge to at onLoaded) nor for another system mounted.
     *
     * @return whether it has had them since before this
     */
    private boolean bridge() {
        AbilitySystemComponent instead = insteadOfThis();
        if (standingAside != (instead != null)) {
            standingAside = instead != null;
            stopMovement();
        }
        if (attributeBridgeInstalled && instead == null) {
            return true;
        }
        if (instead == null) {
            attributeBridgeInstalled = VanillaAttributeBridge.install(this);
        } else if (attributeBridgeInstalled) {
            VanillaAttributeBridge.withdraw(this);
            attributeBridgeInstalled = false;
            // both push under one name, so its went too
            if (instead.attributeBridgeInstalled) {
                VanillaAttributeBridge.install(instead);
            }
        }
        return false;
    }

    /**
     * The entity's trees are all built and stand by: on one that does not tick, a killing blow still has to find the
     * body's system where only one that gives way is worn.
     */
    public void standInLevel() {
        PrefabInstance tree = tree();
        if (tree != null && tree.isStandingBy()) {
            standingAside = insteadOfThis() != null;
        }
    }

    @Nullable
    private AbilitySystemComponent insteadOfThis() {
        PrefabInstance tree = tree();
        ESEntityRuntime entity = tree == null || !tree.yields() ? null : tree.entity();
        AbilitySystemComponent bodys = entity == null ? null : entity.findCached(AbilitySystemComponent.class);
        return bodys == null || bodys.tree() == tree ? null : bodys;
    }

    /**
     * Every running ability cancelled as the body stops — the first half of Unreal's {@code DestroyActiveState} from
     * {@code OnComponentDestroyed}; its {@code ClearAllAbilities} half is {@link #onDestroy}. What a run put in the
     * world (a target actor, a pushed mapping context) would outlive the tree; its {@code On End} takes it back. Who is
     * told is {@link #tellsTheOtherSide}'s.
     *
     * <p>On {@code onDisable}, where Unreal waits for destruction — so a body switched off loses its running abilities
     * too, and begins none while it is off ({@link #whyNotActivate}).
     */
    @Override
    public void onDisable() {
        // the side, while the tree can still say: onDestroy comes after the owner is cleared
        wasAuthority = isAuthority();
        if (wasAuthority) {
            // read again once it runs; held while off, a fire long out would still be burning
            vanillaStates.releaseAll(this::holdVanillaState);
        }
        // a press waiting for a window goes too (doc 57), and a client whose request was held hears so
        clearBufferedStart();
        for (AbilityActivation run : allRunning()) {
            // cancelled if it may be, and otherwise ended — Unreal's CancelAbilities, then ClearAllAbilities "because
            // not all abilities CanBeCanceled()"
            if (!run.cancel(true)) {
                run.end(false, true);
            }
        }
        // the vanilla effects its effects hold go with it, and come back if it runs again
        vanillaMobEffects.withdraw();
        // and what its cues keep playing (Unreal's EndGameplayCuesFor)
        GameplayCueManager.endCuesFor(owner());
        // a switched-off body mirrors no mover: off, it finds none
        mirrorMover(null);
        // nor holds an input down: a script that pressed a tag and was stopped never lets go of it
        forgetHeldInputs();
        // nor does it go on scaling Minecraft's attributes; the tick pushes them again once it runs
        if (attributeBridgeInstalled) {
            VanillaAttributeBridge.withdraw(this);
            attributeBridgeInstalled = false;
        }
        super.onDisable();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        vanillaMobEffects.restore();
        mirrorMover(null);
    }

    /**
     * Bridged to the body as it begins play, so a Begin Play reads the body's own health and ceiling, not the sets'
     * — a body loaded from a save is not at its sets' numbers. The tick retries for a body not in a world yet.
     */
    @Override
    public void onBeginPlay() {
        bridge();
    }

    @Override
    public void moversChanged(@Nullable MovementComponent leaving) {
        mirrorMover(leaving);
    }

    /**
     * Settles {@link #moverTags} on the mover that describes this body now, {@code leaving} aside — none while this
     * component is off. Asked as either side starts or stops ({@link MoverWatcher}), never per tick: a new mover's tags
     * replace the old one's in one change, so a tag both hold is never seen to go.
     */
    private void mirrorMover(@Nullable MovementComponent leaving) {
        MovementComponent mover = isActive() ? describingMover(leaving) : null;
        if (mover == mirroredMover) {
            return;
        }
        if (mirroredMover != null) {
            mirroredMover.removeGameplayTagListener(moverTagListener);
        }
        mirroredMover = mover;
        GameplayTagContainer held = new GameplayTagContainer();
        if (mover != null) {
            // the listener first: a first listener sets the baseline the mover's next changes are told against
            mover.addGameplayTagListener(moverTagListener);
            mover.announcedGameplayTags(held);
        }
        changeTags(() -> {
            for (GameplayTag tag : List.copyOf(moverTags.explicitTags().explicit())) {
                if (!held.hasTagExact(tag)) {
                    moverTags.setCount(tag, 0);
                }
            }
            for (GameplayTag tag : held.explicit()) {
                moverTags.setCount(tag, 1);
            }
        });
        // a body stopped goes on being stopped on the mover that describes it now, and a body slowed slowed
        stopMovement();
        scaleMovement();
    }

    /**
     * The running mover that describes this body, {@code leaving} aside — the entity's, ranked as everything else asks
     * it ({@link ESEntityRuntime#mover}), or this tree's own for a tree on no entity.
     */
    @Nullable
    private MovementComponent describingMover(@Nullable MovementComponent leaving) {
        ESObject self = owner();
        if (self == null) {
            return null;
        }
        PrefabInstance tree = self.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        MovementComponent found = entity == null ? null : entity.find(MovementComponent.class, m -> m != leaving);
        return found != null
                ? found
                : self.root().getComponentInChildren(MovementComponent.class, m -> m != leaving && m.isActive());
    }

    /** What {@link #onDisable} found this copy to be — see {@link #onDestroy}. */
    private boolean wasAuthority;

    /**
     * The body is gone, and its grants with it — the rest of Unreal's {@code DestroyActiveState}: on the authority,
     * {@code ClearAllAbilities}, so every ability is told it was taken away ({@code OnRemoveAbility}) and a Java ability
     * lets go of what it took. Its runs ended already, in {@link #onDisable}.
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
        attributes.forgetListeners();
        super.onDestroy();
    }

    // ---- a hit this body landed (doc 33 §21) --------------------------------------------------

    /**
     * An attack of ours hit something — run its actions ({@code AttackActions}, doc 41 §7.5): apply its effects to
     * what it hit, and send its events. Each effect's spec gets that effect's own parameters, and the attack's Attack
     * Tags become each spec's dynamic asset tags.
     *
     * <p>We are the attacker here ({@code HitEvents} finds the attacker's receiver), so every effect resolves in the
     * attacker's library: who you hit never decides whether your attack exists.
     */
    @Override
    public void onHit(Hit hit) {
        if (hit == null || !hit.authority() || !isAuthority() || !hit.actions().runFor(hit)) {
            return;
        }
        var actions = hit.actions();
        EffectContext context = EffectContext.from(hostEntity(), hostEntity()).withHit(hit);
        for (var entry : actions.effects) {
            if (!entry.isEmpty()) {
                applyHitEffect(hit, entry, context);
            }
        }
        sendHitEvent(this, actions.eventToInstigator, hit, context);
        if (actions.eventToTarget.isValid()) {
            AbilitySystemComponent victim = AbilitySystems.of(hit.target());
            if (victim != null) {
                sendHitEvent(victim, actions.eventToTarget, hit, context);
            }
        }
        if (!actions.cues.isEmpty()) {
            // on the attacker, placed at the hit — Lyra's impacts, executed on the owner with the hit as their location
            GameplayCueParameters atHit = GameplayCueParameters.atHit(context);
            for (GameplayTag cue : actions.cues) {
                executeGameplayCue(cue, atHit);
            }
        }
    }

    private void applyHitEffect(Hit hit, EffectEntry entry, EffectContext context) {
        String ref = entry.effect();
        EffectDef def = resolveEffect(ref);
        if (def == null) {
            WarnOnce.warn(
                    "hit-effect-" + ref,
                    "the attack '{}' names the effect '{}', which is not in this prefab's library "
                            + "— the hit landed and applied nothing of it",
                    hit.window(),
                    ref);
            return;
        }
        EffectSpec spec = new EffectSpec(def, 1, context, attributes)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags());
        // only the effect's own: the hit's parameters are for a graph answering the hit, never an effect's
        // (es-builtin-res sheet)
        entry.giveTo(spec);
        spec.addDynamicAssetTags(hit.actions().attackTags);
        int sourceId = hostEntity() == null ? 0 : hostEntity().getId();
        Entity struck = hit.target();
        AbilitySystemComponent victim = AbilitySystems.of(struck);
        if (victim != null) {
            victim.applyEffect(spec, sourceId);
            return;
        }
        // a body with no ability system still takes it — see PlainBodyTarget; almost nothing a character fights in
        // Minecraft has one
        PlainBodyTarget.applyTo(struck, hostEntity(), spec, sourceId);
    }

    /**
     * One of an attack's events, to {@code to} — Unreal's {@code SendGameplayEventToActor}: the attack's tags as the
     * instigator's, the struck body's own as the target's, and the hit as one {@code SingleTargetHit} of target data.
     */
    private static void sendHitEvent(AbilitySystemComponent to, GameplayTag tag, Hit hit, EffectContext context) {
        if (!tag.isValid()) {
            return;
        }
        Entity struck = hit.target();
        to.handleGameplayEvent(new GameplayEventData(
                tag,
                hit.attacker(),
                struck,
                0f,
                hit.actions().attackTags,
                BodyTags.of(struck),
                context,
                TargetDataHandle.fromHit(hit),
                null,
                null));
    }

    // ---- how much of Minecraft applies to this body (doc 33 §18) ----

    /**
     * How much of {@code rule}'s behaviour applies to this body right now: 1 is exactly as Minecraft does it, 0 not at
     * all, anything else what an effect made it ({@link VanillaRule}).
     *
     * <p>Falls back to the rule's own default when the body has not been granted the attribute, so a prefab without
     * the {@code es:vanilla} set behaves exactly like vanilla — "not declared" must never mean "zero".
     */
    public float vanillaFactor(VanillaRule rule) {
        return attributes.has(rule.attribute()) ? attributes.current(rule.attribute()) : rule.defaultValue();
    }

    /**
     * The reference fields above are {@link AssetRef} so the Inspector gives them a picker; every accessor here is in
     * plain references, which is what the runtime resolves and a prefab built in code writes. {@code AssetRef} is a
     * widget type: it serialises as the bare string it wraps.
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

    /** The effect a poise break puts on this body — {@code es:poise_broken} unless one was named. */
    public String poiseBreakEffect() {
        return poiseBreakEffect.isEmpty() ? StandardEffects.POISE_BROKEN : poiseBreakEffect.ref();
    }

    /**
     * Names the effect a poise break puts on this body from now on — one break already on is left to run out. Null or
     * empty is {@code es:poise_broken}.
     */
    public void setPoiseBreakEffect(@Nullable String ref) {
        this.poiseBreakEffect = AssetRef.of(ref);
    }

    /** The effect a fight puts on this body; empty when the framework puts none. */
    public String inCombatEffect() {
        return inCombatEffect.ref();
    }

    /** Names the effect a fight puts on this body from now on; null or empty puts none. */
    public void setInCombatEffect(@Nullable String ref) {
        this.inCombatEffect = AssetRef.of(ref);
    }

    /**
     * Puts this body in combat, or keeps it there: its {@link #inCombatEffect} given again. The authority's, and not a
     * dead body's; nothing with none named, and said once when the one named is not in the library, or does not stack —
     * given on every attack, each would stay its whole duration.
     */
    public void enterCombat() {
        String ref = inCombatEffect.ref();
        if (!isAuthority() || ref.isEmpty() || hasTag(EsGameplayTags.STATE_DEAD)) {
            return;
        }
        EffectDef def = resolveEffect(ref);
        if (def == null) {
            WarnOnce.warn(
                    "in-combat-effect-" + ref,
                    "no effect asset called '{}' — this body fought and is not put in combat",
                    ref);
            return;
        }
        if (def.stacking() == Stacking.Type.NONE) {
            WarnOnce.warn(
                    "in-combat-effect-stacking-" + ref,
                    "the in-combat effect '{}' does not stack: every attack adds another for its whole duration — "
                            + "give it es:in_combat's stacking (aggregate by target, refreshed when given again)",
                    ref);
        }
        applyEffectToSelf(def);
    }

    /** Whether the keys of whoever steers this body start its abilities too. */
    public boolean takesDriverInput() {
        return takesDriverInput;
    }

    /** Read by the client of whoever steers it: set it on that copy. */
    public void setTakesDriverInput(boolean takes) {
        this.takesDriverInput = takes;
    }

    /** Whether dying cancels every running ability and removes every active effect ({@link #clearOnDeath}). */
    public boolean clearsOnDeath() {
        return clearsOnDeath;
    }

    public void setClearsOnDeath(boolean clears) {
        this.clearsOnDeath = clears;
    }

    // ---- the ability layer ----

    /** Which abilities this body will be granted when it loads, no input starting any — for a prefab built in code. */
    public void setAbilityRefs(List<String> refs) {
        List<AbilitySetDef.Entry> entries = new ArrayList<>(refs.size());
        for (String ref : refs) {
            entries.add(new AbilitySetDef.Entry(ref, AbilitySpec.NO_INPUT));
        }
        setAbilityEntries(entries);
    }

    /** Which abilities this body will be granted when it loads, each with its input — for a prefab built in code. */
    public void setAbilityEntries(List<AbilitySetDef.Entry> entries) {
        abilityRows = new ArrayList<>(entries.size());
        for (AbilitySetDef.Entry entry : entries) {
            abilityRows.add(AbilityGrantRow.of(entry));
        }
    }

    public List<AbilitySetDef.Entry> abilityEntries() {
        List<AbilitySetDef.Entry> entries = new ArrayList<>(abilityRows.size());
        for (AbilityGrantRow row : abilityRows) {
            entries.add(row.toEntry());
        }
        return entries;
    }

    public List<String> abilityRefs() {
        List<String> refs = new ArrayList<>(abilityRows.size());
        for (AbilityGrantRow row : abilityRows) {
            refs.add(row.ability());
        }
        return refs;
    }

    private static AbilitySpec.Grant grantOf(AbilityDef ability, AbilitySetDef.Entry entry) {
        return AbilitySpec.Grant.of(ability)
                .withLevel(1)
                .withInputId(entry.inputId())
                .withDynamicSpecSourceTags(entry.inputTags());
    }

    private Configurator grantRow(Supplier<AbilityGrantRow> getter, Consumer<AbilityGrantRow> setter) {
        return AbilityGrantRow.configurator(getter);
    }

    private AbilityGrantRow newGrantRow() {
        return new AbilityGrantRow();
    }

    /** Which ability sets this body will be given when it loads — for a prefab built in code. */
    public void setAbilitySetRefs(List<String> refs) {
        abilitySetRefs = wrap(refs);
    }

    public List<String> abilitySetRefs() {
        return refs(abilitySetRefs);
    }

    /**
     * What giving a set made, to take it back by ({@link #takeAbilitySet}) — Lyra's
     * {@code FLyraAbilitySet_GrantedHandles}: the grants' handles, the handles of the lasting effects it put on, and
     * its attribute sets' grants ({@link #grantAttributeSet}).
     */
    public record AbilitySetHandles(List<Integer> abilities, List<Integer> effects, List<AttributeGrant> attributes) {
        public static final AbilitySetHandles NONE = new AbilitySetHandles(List.of(), List.of(), List.of());

        public AbilitySetHandles {
            abilities = List.copyOf(abilities);
            effects = List.copyOf(effects);
            attributes = List.copyOf(attributes);
        }
    }

    /**
     * One {@link #grantAttributeSet}, to give back by ({@link #removeAttributeSet}): the set, and the attributes this
     * grant holds — those it added, and those another grant had added — not one the body had of its own.
     */
    public record AttributeGrant(String set, List<String> attributes) {
        public static final AttributeGrant NONE = new AttributeGrant("", List.of());

        public AttributeGrant {
            attributes = List.copyOf(attributes);
        }
    }

    /**
     * Gives this body a set, as Lyra's {@code GiveToAbilitySystem} does: its attribute sets
     * ({@link #grantAttributeSet}), then every row granted at level 1 and bound to its input — Unreal's
     * {@code UGameplayAbilitySet::GiveAbilities}, here because the set is a plain {@code core} record — then each of its
     * effects put on with the numbers its row hands it. A row the library lacks is skipped with a warning, where Unreal
     * skips one with no class silently.
     *
     * <p>The authority's, as every grant is: the clients are sent the attribute sets, abilities and effects it made.
     *
     * @return what was made, to take back by; {@link AbilitySetHandles#NONE} on a client
     */
    public AbilitySetHandles giveAbilities(AbilitySetDef set) {
        if (!isAuthority()) {
            WarnOnce.warn(
                    "ability-set-on-copy-" + set.id(),
                    "ability set '%s' given on a client — the server gives it, and its clients are sent what it gave",
                    set.id());
            return AbilitySetHandles.NONE;
        }
        List<AttributeGrant> held = new ArrayList<>();
        for (String ref : set.attributeSets()) {
            AttributeSetDef attributeSet = assets().get(ESAssetKinds.ATTRIBUTE_SET, ref);
            if (attributeSet == null) {
                WarnOnce.warn(
                        "ability-set-attributes-" + set.id() + "/" + ref,
                        "ability set '%s' names an attribute set '%s' the library does not have — it was not given",
                        set.id(),
                        ref);
                continue;
            }
            held.add(grantAttributeSet(attributeSet));
        }
        return giveAbilitiesAndEffects(set, held);
    }

    private AbilitySetHandles giveAbilitiesAndEffects(AbilitySetDef set, List<AttributeGrant> attributes) {
        List<Integer> granted = new ArrayList<>(set.abilities().size());
        for (AbilitySetDef.Entry entry : set.abilities()) {
            AbilityDef ability = resolveAbility(entry.ability());
            if (ability == null) {
                WarnOnce.warn(
                        "ability-set-row-" + set.id() + "/" + entry.ability(),
                        "ability set '%s' names an ability '%s' the library does not have — that row "
                                + "was not granted",
                        set.id(),
                        entry.ability());
                continue;
            }
            granted.add(grantAbility(grantOf(ability, entry)));
        }
        List<Integer> applied = new ArrayList<>(set.effects().size());
        for (EffectEntry entry : set.effects()) {
            if (entry.isEmpty()) {
                continue;
            }
            EffectDef effect = resolveEffect(entry.effect());
            if (effect == null) {
                WarnOnce.warn(
                        "ability-set-effect-" + set.id() + "/" + entry.effect(),
                        "ability set '%s' names an effect '%s' the library does not have — it was not put on",
                        set.id(),
                        entry.effect());
                continue;
            }
            EffectSpec spec = makeOutgoingSpec(effect, 1, EffectContext.NONE);
            entry.giveTo(spec);
            int handle = applyEffect(spec, 0);
            if (handle > 0) {
                applied.add(handle);
            }
        }
        return new AbilitySetHandles(granted, applied, attributes);
    }

    /**
     * Takes back what {@link #giveAbilities} gave — Lyra's {@code TakeFromAbilitySystem}: each grant cleared, each
     * lasting effect it put on removed, then its attributes given back. An instant effect it put on happened and stays
     * happened. On the authority: a client's handles hold nothing.
     */
    public void takeAbilitySet(AbilitySetHandles handles) {
        for (int handle : handles.abilities()) {
            clearAbility(handle);
        }
        for (int handle : handles.effects()) {
            removeActiveGameplayEffect(handle);
        }
        for (AttributeGrant grant : handles.attributes()) {
            removeAttributeSet(grant);
        }
    }

    /**
     * Gives this body an attribute set for a while — what a prefab worn beside it brings ({@code AbilityGrantComponent}).
     * Only the attributes it has not got are added, at their bases for the current {@link #attributeLevel()}, under
     * their ceilings.
     *
     * <p>Two grants of one attribute share it: it goes when the last of them is given back. One the body had of its
     * own is never held, and never goes.
     *
     * <p>The authority's: its clients are sent which sets it holds and add them themselves, finding each by its id —
     * so a set given here has to be one they can find, an asset or registered on both sides.
     *
     * @return what this grant holds — what to hand {@link #removeAttributeSet} to give it back; {@link
     *         AttributeGrant#NONE} on a client
     * @implNote Unreal's {@code UAbilitySystemComponent::AddSpawnedAttribute}, which Lyra's equipment and
     *           {@code GameFeatureAction_AddAbilities} use for their {@code GrantedAttributes}; its
     *           {@code SpawnedAttributes} reach the clients as this list does.
     */
    public AttributeGrant grantAttributeSet(@Nullable AttributeSetDef set) {
        if (set == null) {
            return AttributeGrant.NONE;
        }
        if (!isAuthority()) {
            WarnOnce.warn(
                    "attribute-set-on-copy-" + set.id(),
                    "attribute set '%s' given on a client — the server gives it, and its clients are sent it",
                    set.id());
            return AttributeGrant.NONE;
        }
        if (assets().get(ESAssetKinds.ATTRIBUTE_SET, set.id()) == null) {
            WarnOnce.warn(
                    "attribute-set-unfindable-" + set.id(),
                    "attribute set '%s' given here is neither an asset nor registered — clients cannot find it, and "
                            + "will not have its attributes",
                    set.id());
        }
        grantedAttributeSets.merge(set.id(), 1, Integer::sum);
        markStateDirty();
        return new AttributeGrant(set.id(), holdAttributes(set));
    }

    /**
     * Gives back one {@link #grantAttributeSet}: each attribute it holds goes, with whatever modifies it, unless another
     * grant still holds it. An effect still on the body keeps none of what it did to one that went, should the
     * attribute come back.
     *
     * @implNote Unreal's {@code UAbilitySystemComponent::RemoveSpawnedAttribute}; it drops the aggregator alike
     *           ({@code CleanupAttributeAggregator}).
     */
    public void removeAttributeSet(AttributeGrant grant) {
        Integer grants = grantedAttributeSets.get(grant.set());
        if (grants == null) {
            return;
        }
        if (grants > 1) {
            grantedAttributeSets.put(grant.set(), grants - 1);
        } else {
            grantedAttributeSets.remove(grant.set());
            markStateDirty();
        }
        releaseAttributes(grant.attributes());
    }

    /** Adds what {@code set} has that this body has not, and holds them; returns what it holds. */
    private List<String> holdAttributes(AttributeSetDef set) {
        // the set's own numbers are not writes: Minecraft's health and food stand, taken in at the next tick. What they
        // move of the body's is — food pulled under a ceiling the set brings
        float[] before = writtenBases();
        List<String> added = attributes.grantNew(set);
        List<String> held = new ArrayList<>(set.defs().size());
        for (AttributeDef def : set.defs()) {
            String id = def.id();
            if (added.contains(id)) {
                grantedAttributeHolds.put(id, 1);
                held.add(id);
            } else if (grantedAttributeHolds.containsKey(id) && !held.contains(id)) {
                grantedAttributeHolds.merge(id, 1, Integer::sum);
                held.add(id);
            }
        }
        if (!added.isEmpty()) {
            boolean wasHeld = writeThroughHeld;
            writeThroughHeld = true;
            try {
                totals.forget(setBasesAtLevel(added, true));
                AttributeSets.installCeilings(attributes, isAuthority());
            } finally {
                writeThroughHeld = wasHeld;
            }
            boolean[] moved = movedSince(before);
            for (int i = 0; i < moved.length; i++) {
                if (moved[i] && !writeThroughHeld && writesThrough()) {
                    writeThrough(WRITTEN_THROUGH.get(i));
                }
            }
            markStateDirty();
        }
        return held;
    }

    private void releaseAttributes(List<String> ids) {
        List<String> removed = new ArrayList<>(0);
        for (String id : ids) {
            Integer holds = grantedAttributeHolds.get(id);
            if (holds == null) {
                continue;
            }
            if (holds > 1) {
                grantedAttributeHolds.put(id, holds - 1);
            } else {
                grantedAttributeHolds.remove(id);
                if (attributes.remove(id)) {
                    removed.add(id);
                }
            }
        }
        if (!removed.isEmpty()) {
            markStateDirty();
            // a removed attribute tells no listener: what it pushed onto Minecraft's would stay
            if (attributeBridgeInstalled) {
                VanillaAttributeBridge.released(this, removed);
            } else {
                totals.forget(removed, true);
            }
        }
    }

    /**
     * The attribute sets given to this body for a while ({@link #grantAttributeSet}), each once, in the order they
     * came: the authority's own, or on a client what it was last sent. Not the ones it loads with.
     *
     * @implNote Unreal's {@code UAbilitySystemComponent::GetSpawnedAttributes}.
     */
    public List<String> grantedAttributeSets() {
        List<String> sets = new ArrayList<>(grantedAttributeSets.keySet());
        for (String set : copiedAttributeSets.keySet()) {
            if (!sets.contains(set)) {
                sets.add(set);
            }
        }
        return sets;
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

    /** Whether the body's own numbers start the attributes Minecraft keeps too, set before it loads. */
    public boolean keepsBodyNumbers() {
        return keepsBodyNumbers;
    }

    public void setKeepsBodyNumbers(boolean keeps) {
        keepsBodyNumbers = keeps;
    }

    /**
     * Sets the body's attribute bases to what their level curves give at a level: on a level gained, or, with Initial
     * Init, as a body starts over (respawned, say). An attribute with no level curve is left as it is, and so is one
     * whose curve does not reach the level (a warning is logged once). One marked Initial Only is set only with Initial
     * Init. Each base is kept under its ceiling attribute, and ceilings are set first, so a raised ceiling lets what is
     * under it rise. A level below one sets nothing and logs a warning. Server only: clients are sent the numbers.
     *
     * @param level       the level, one at the least
     * @param initialInit whether to set what is set only at first as well, as a body starts: health refilled
     * @implNote Unreal's {@code InitAttributeSetDefaults}; Initial Only is its {@code ShouldInitProperty}, Initial Init
     *           its {@code bInitialInit}. A node of ours: Unreal's is reached from C++ alone, through the ability
     *           system globals' initter ({@code FAttributeSetInitterDiscreteLevels}). An attribute with no curve is
     *           left as Unreal leaves one its tables do not name; a level below one is skipped as Unreal skips a level
     *           its tables have not got.
     */
    @ScriptCallable(category = "es_attributes", side = ScriptSide.AUTHORITY_ONLY)
    public void initAttributeSetDefaults(int level, boolean initialInit) {
        if (!isAuthority()) {
            return;
        }
        if (level < 1) {
            WarnOnce.warn(
                    "attribute-level-below-one",
                    "Init Attribute Set Defaults at level {}: there is no level below one — nothing set",
                    level);
            return;
        }
        List<String> levelled;
        // written to Minecraft below, in order, once all are set: one by one, a health would meet the old ceiling
        float[] before = writtenBases();
        boolean wasHeld = writeThroughHeld;
        writeThroughHeld = true;
        try {
            levelled = setBasesAtLevel(level, initialInit);
        } finally {
            writeThroughHeld = wasHeld;
        }
        // now, before the ceiling below takes Minecraft's health in: that is not the level moving it
        boolean[] moved = movedSince(before);
        totals.forget(levelled);
        // on a living body the level's numbers are the body's — its ceiling's as Minecraft's base, with whatever else
        // is on the body on top — the ceiling first, so a health the level set is under the new one rather than the old
        if (attributeBridgeInstalled && hostEntity() instanceof LivingEntity living) {
            // and its armour the level's with what it wears on top, now rather than at the next tick
            VanillaAttributeBridge.reconcileTotals(this, living);
            float health = attributes.base(AttributeSets.HEALTH);
            float saturation = attributes.base(AttributeSets.SATURATION);
            if (levelled.contains(AttributeSets.MAX_HEALTH)) {
                VanillaAttributeBridge.setCeilingBase(this, living, attributes.base(AttributeSets.MAX_HEALTH));
            }
            // each the level set, or that moved meanwhile — under a lowered ceiling, by a listener; food before the
            // saturation it bounds
            if (levelled.contains(AttributeSets.HEALTH) || moved[0]) {
                writeBase(AttributeSets.HEALTH, health);
            }
            if (levelled.contains(AttributeSets.FOOD) || moved[1]) {
                writeBase(AttributeSets.FOOD, attributes.base(AttributeSets.FOOD));
            }
            if (levelled.contains(AttributeSets.SATURATION) || moved[2]) {
                writeBase(AttributeSets.SATURATION, saturation);
            }
        }
        markStateDirty();
    }

    /**
     * The bases at {@code level}, outermost ceiling first, so an attribute under one is bounded by its new value
     * (max health under a cap is both). {@code initial} sets the ones set only at first as well.
     *
     * @return the attributes it set
     */
    private List<String> setBasesAtLevel(int level, boolean initial) {
        attributeLevel = Math.max(1, level);
        return setBasesAtLevel(attributes.ids(), initial);
    }

    /** The same for some of the attributes, at the current level: ceilings first, so what is under one fits. */
    private List<String> setBasesAtLevel(Collection<String> ids, boolean initial) {
        Map<String, Integer> depth = new HashMap<>();
        for (String id : ids) {
            depth.put(id, ceilingsOver(id));
        }
        List<String> order = new ArrayList<>(depth.keySet());
        order.sort(Comparator.comparingInt(depth::get));
        List<String> set = new ArrayList<>();
        for (String id : order) {
            AttributeDef def = attributes.def(id);
            if (def == null || def.baseCurve() == null || def.meta() || (def.initialOnly() && !initial)) {
                continue;
            }
            if (!def.hasBaseAt(attributeLevel)) {
                WarnOnce.warn(
                        "attribute-level-" + id,
                        "the attribute '{}' has no base at level {} — its level curve runs from {} to {}; left "
                                + "as it is",
                        id,
                        attributeLevel,
                        def.baseCurve().startTime(),
                        def.baseCurve().endTime());
                continue;
            }
            attributes.setBase(id, def.baseAt(attributeLevel));
            set.add(id);
        }
        return set;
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
     * The world's game time — what an effect's clock is stamped with. Unreal stamps the server's world time and a
     * client converts; Minecraft keeps both sides' game time in step. 0 with no world.
     */
    private long gameTick() {
        Level level = level();
        return level == null ? 0L : level.getGameTime();
    }

    /** A damage formula this body's library holds, as something the effect engine can run. */
    @Nullable
    public Executions.Execution calculation(String ref) {
        return calculations.apply(ref);
    }

    private final Function<String, Executions.Execution> calculations = CalculationExecution.in(this::assets);

    /**
     * Gives this body an ability and hands back the grant's handle. Granting the same ability twice gives two grants,
     * on purpose: revoking a weapon's must not take a trinket's away.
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
     * The same, with triggers of this grant's own beyond its ability's — Unreal's spec {@code DynamicAbilityTriggers},
     * registered with the ability's own as it is given and told to the owner's client with the grant.
     */
    public int grantAbility(AbilityDef ability, int level, int inputId, List<AbilityTrigger> dynamicAbilityTriggers) {
        return grantAbility(AbilitySpec.Grant.of(ability)
                .withLevel(level)
                .withInputId(inputId)
                .withDynamicAbilityTriggers(dynamicAbilityTriggers));
    }

    /**
     * The same, from something — Unreal's {@code GiveAbility(FGameplayAbilitySpec(Class, Level, InputID, SourceObject))}:
     * every effect the ability makes says it came from {@code sourceObject} and carries its tags. Held weakly, as
     * Unreal's is.
     */
    public int grantAbility(AbilityDef ability, int level, int inputId, @Nullable Object sourceObject) {
        return grantAbility(AbilitySpec.Grant.of(ability)
                .withLevel(level)
                .withInputId(inputId)
                .withSourceObject(sourceObject));
    }

    /**
     * Gives this body a grant built in full — Unreal's {@code GiveAbility(FGameplayAbilitySpec)}: everything in place
     * before its ability is told it was given. The server's, as every grant is.
     *
     * @return the grant's handle, or 0 when it was not given
     */
    public int grantAbility(AbilitySpec.Grant grant) {
        return grant(grant, 0);
    }

    /**
     * @param effectHandle the active effect granting it, or 0 — linked before the ability is told it was given, as
     *                     Unreal's {@code OnGiveAbility} links it
     */
    private int grant(AbilitySpec.Grant grant, int effectHandle) {
        AbilityDef ability = grant.ability();
        if (!isAuthority()) {
            // Unreal's GiveAbility: "called on ability %s on the client, not allowed!"
            WarnOnce.warn(
                    "ability-grant-client-" + ability.id(),
                    "a client asked to grant '{}'; only the server grants abilities — its owner is told",
                    ability.id());
            return 0;
        }
        AbilitySpec spec = new AbilitySpec(nextHandle++, ability, grant.level(), grant.inputId());
        spec.setGameplayEffectHandle(effectHandle);
        // the effect says it made this grant — Unreal's OnGiveAbility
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
        // after it was told it was given, as Unreal's — unless that took it away again
        if (ability(spec.handle()) == spec) {
            markAbilitySpecDirty(spec);
        }
        return spec.handle();
    }

    /**
     * A grant arrives — Unreal's {@code OnGiveAbility}, on the server as it grants and on the owner's client as it hears
     * of the grant ({@code PostReplicatedAdd}): a Per Actor grant's instance is made, the tag triggers are hooked, and
     * the ability is told it was given.
     *
     * <p>The hooks are installed lazily, by whoever first asks to listen, and a tag-triggered ability is not a
     * listener — without this it answers nothing on a body where nothing else listens. One that cannot be made is said
     * once and given all the same ({@link #couldNotMake}), as Unreal's instance is an object it always gets.
     */
    private void onGiveAbility(AbilitySpec spec) {
        // first, before any of the ability's own code: its triggers and its grant's — and its combo graph's inputs
        // (doc 57 §11.4)
        giveComboTriggers(spec);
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
            abilitySource(spec); // made, and told it was given (tellGiven)
        } catch (Exception | LinkageError e) {
            couldNotMake(spec, e);
        }
    }

    /** Whether a grant has an instance told it was given and taken away — its Per Actor one, or a Java one's "CDO". */
    private static boolean hearsGiven(AbilitySpec spec) {
        return spec.def().settings().net().instancedPerActor() || AbilityActivation.hearsGiveAndRemove(spec);
    }

    /**
     * Before a start goes on: the grant's own instance — Per Actor, or a Per Execution one's "CDO" — when its give could
     * not make it, made now and told it was given ({@link #tellGiven}), so every start runs an ability told it was
     * given. What making it throws goes to the caller ({@link #couldNotMake}).
     */
    private void madeAsGiven(AbilitySpec spec) {
        if (hearsGiven(spec) && !toldGiven.contains(spec.handle())) {
            abilitySource(spec);
        }
    }

    /**
     * Whether it may start, now — {@link #canActivateAbility}, asked by a start of {@code source}. A gate that throws
     * refuses, said once, so a client that asked is still answered rather than left predicting.
     */
    private boolean mayActivate(
            AbilitySpec spec,
            @Nullable AbilityActivation source,
            @Nullable GameplayEventData event,
            @Nullable GameplayTagContainer relevant) {
        refusedOutsideWindows = false;
        try {
            String why = refusal(
                    spec,
                    source,
                    event == null ? null : event.instigatorTags(),
                    event == null ? null : event.targetTags(),
                    relevant);
            // identity: the one reason a start may wait out (waitForWindow)
            refusedOutsideWindows = why == OUTSIDE_INTERRUPT_WINDOWS;
            return why == null;
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "ability-gate-threw-" + threwAt(spec.def().id(), e),
                    e,
                    "whether '{}' may start could not be asked — what it asks threw; the start is refused",
                    spec.def().id());
            return false;
        }
    }

    /** The grants whose kept instance was told it was given — the only ones whose instance is told it was taken away. */
    private final Set<Integer> toldGiven = new HashSet<>(0);

    /**
     * The kept instance just made for a grant is told it was given, once — as Unreal tells its {@code OnGiveAbility} at
     * the grant; for one that could not be made then ({@link #couldNotMake}), as its next start first makes it
     * ({@link #madeAsGiven}).
     *
     * <p>So made late, it is told inside that start — on the server inside the asking client's window, so what its
     * giving puts on carries that client's key. One that nothing ever starts is never told: ours, as Unreal has no
     * instance it cannot make.
     */
    private void tellGiven(AbilitySpec spec, AbilityActivation instance) {
        if (hearsGiven(spec) && toldGiven.add(spec.handle())) {
            instance.onGiveAbility();
        }
    }

    /**
     * An ability that could not be made (an optional mod missing, a constructor that threw): said once. It is given all
     * the same; a start that cannot make it is refused and every start tries again. What its {@code onActivate} throws
     * still goes to whoever asked for the start ({@link #callActivateAbility}).
     */
    private void couldNotMake(AbilitySpec spec, Throwable thrown) {
        WarnOnce.warn(
                "ability-make-threw-" + threwAt(spec.def().id(), thrown),
                thrown,
                "'{}' could not be made; it is given all the same, and a start that cannot make it is refused",
                spec.def().id());
    }

    /**
     * A grant goes — Unreal's {@code OnRemoveAbility}, on the server as it revokes and on the owner's client as it
     * hears the grant has gone ({@code PreReplicatedRemove}): every run of it is ended and told to the other side
     * ({@code bReplicateEndAbility}), then the ability is told it was taken away, and its instances go.
     *
     * <p>Ended, not cancelled: Unreal's On End hears {@code bWasCancelled = false} for a grant revoked under it, on
     * both copies.
     */
    private void onRemoveAbility(AbilitySpec spec) {
        spec.setPendingRemove(true);
        for (AbilityActivation run : activations(spec.handle())) {
            run.end(false, true);
        }
        // the instance it was told it was given on, never one made now (tellGiven)
        AbilityActivation told = spec.def().settings().net().instancedPerActor()
                ? primaryInstances.get(spec.handle())
                : AbilityActivation.hearsGiveAndRemove(spec) ? defaultInstances.get(spec.handle()) : null;
        if (toldGiven.remove(spec.handle()) && told != null) {
            told.onRemoveAbility();
        }
        primaryInstances.remove(spec.handle());
        defaultInstances.remove(spec.handle());
        askingNothing.remove(spec.handle());
        // the effect that granted it no longer says it did — Unreal's OnRemoveAbility, on the authority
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

    /** @param exact whether only {@code tag} itself is heard, not its children */
    private record EventRegistration(GameplayTag tag, boolean exact, EventListener listener) {}

    /** Those hearing one tag alone, by it — Unreal's {@code GenericGameplayEventCallbacks}. */
    private final Map<GameplayTag, List<EventRegistration>> exactEventListeners = new HashMap<>(0);
    /**
     * Those hearing a tag and every tag under it, by it — Unreal's {@code GameplayEventTagContainerDelegates}: one entry
     * per tag, in the order the first of its listeners came, gone once the last has — so one listened on again comes
     * last.
     */
    private final Map<GameplayTag, List<EventRegistration>> eventListeners = new LinkedHashMap<>(0);

    /**
     * Hears events sent to this body with {@code tag} or any tag under it — Unreal's
     * {@code AddGameplayEventTagContainerDelegate} in its single-tag form; with no tag ({@link GameplayTag#NONE}), every
     * event, as Unreal's empty filter does.
     */
    public Subscription addEventListener(GameplayTag tag, EventListener listener) {
        return addEventListener(tag, false, listener);
    }

    /**
     * The same, and with {@code exact} only {@code tag} itself — Unreal's {@code GenericGameplayEventCallbacks}, which
     * {@code HandleGameplayEvent} looks up by the event's own tag. What {@code Wait Gameplay Event} uses by default.
     */
    public Subscription addEventListener(GameplayTag tag, boolean exact, EventListener listener) {
        EventRegistration registration = new EventRegistration(tag, exact, listener);
        (exact ? exactEventListeners : eventListeners)
                .computeIfAbsent(tag, t -> new ArrayList<>(2))
                .add(registration);
        return () -> removeEventListener(registration);
    }

    /** Harmless twice, as {@link #removeTagListener}. */
    private void removeEventListener(EventRegistration registration) {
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
     * Something happened to this body, named by a tag — Unreal's {@code HandleGameplayEvent} /
     * {@code SendGameplayEventToActor}.
     *
     * <p>In Unreal's order: the abilities triggered by the tag start, then whoever is waiting on it is told.
     * Hierarchical for the abilities it triggers and for a listener that is not exact, as Unreal's; an exact listener
     * (Wait Gameplay Event's default) hears its own tag only.
     *
     * <p>Taken as it is: an event with no instigator or no target is handed on with none. The script node Send
     * Gameplay Event To Actor fills them first — the sending body as the instigator, the body told as the target
     * ({@code AbilitySystemLibrary.eventFor}); a Java caller that wants the same sets them itself.
     *
     * @return how many abilities it started — Unreal's {@code TriggeredCount}; those told are not counted
     */
    public int handleGameplayEvent(GameplayEventData event) {
        if (event == null) {
            return 0;
        }
        // one sent with no tag goes on too, as Unreal's: it starts nothing, and reaches those listening with no tag
        int started = triggerAbilities(event);
        // Unreal's order: those hearing the event's own tag alone, then each tag it is under in the order first
        // listened on — those lists taken once the first are told; one listening with no tag hears every event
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
     * One listener told an event — only that one lost if it throws, as {@link #tell}.
     */
    private void hear(EventRegistration registration, GameplayEventData event) {
        try {
            registration.listener().onGameplayEvent(event);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "asc-event-listener-threw-" + threwAt(event.tag().name(), e),
                    e,
                    "something listening for '{}' threw; the others hear it all the same",
                    event.tag().name());
        }
    }

    /**
     * The abilities whose triggers name this event, started — Unreal's walk up the event's tag: by the tag itself, then
     * each tag above it, in grant order; each tried by {@code TriggerAbilityFromGameplayEvent} on the copy with the
     * network authority to run it, under the key in force.
     *
     * <p>Once per tag it is triggered on, as Unreal lists a grant under every tag its triggers name. The grants as the
     * event came: one given while it is handled is not started by it, as Unreal's ability list lock holds it back.
     */
    private int triggerAbilities(GameplayEventData event) {
        int started = 0;
        AbilitySpec[] granted = abilities.toArray(new AbilitySpec[0]);
        for (AbilitySpec spec : granted) {
            giveComboTriggers(spec);
        }
        // the grants with a combo graph the event has been put to — once, at the nearest tag a link of theirs takes,
        // whether it pressed the combo going or started it: a start at the child's tag is not then pressed again at
        // the parent's, and the start already asked every tag above (ComboAbilityBody.shouldRespondToEvent)
        // (doc 57 §11.4)
        Set<AbilitySpec> combos = null;
        for (GameplayTag level = event.tag(); level != null && !level.isNone(); level = level.parent()) {
            for (AbilitySpec spec : granted) {
                if (!triggeredOn(spec, level) || !hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                    continue; // "the server or client will handle activating the trigger"
                }
                if (spec.def().settings().hasComboGraph()) {
                    if (combos != null && combos.contains(spec)) {
                        continue;
                    }
                    if (combos == null) {
                        combos = new HashSet<>(2);
                    }
                    combos.add(spec);
                    // the event's own tag: a link takes a press of a tag under its own (ComboRules.takes)
                    if (pressGoingCombo(spec, ComboPress.press(event.tag()))) {
                        continue;
                    }
                }
                try {
                    if (internalTryActivateAbility(spec.handle(), scopedPredictionKey, event)) {
                        started++;
                    }
                } catch (Exception | LinkageError e) {
                    triggeredThrew(spec, "event '" + event.tag().name() + "'", e);
                }
            }
        }
        return started;
    }

    /** Whether a tag trigger of the grant names {@code tag} — Unreal's {@code OwnedTagTriggeredAbilities[Tag]} holds it. */
    private static boolean monitors(AbilitySpec spec, GameplayTag tag) {
        for (AbilityTrigger trigger : spec.triggers()) {
            if (trigger.source() != AbilityTrigger.Source.GAMEPLAY_EVENT
                    && trigger.tag().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a gameplay event sent as {@code tag} itself is one of the grant's triggers. */
    private static boolean triggeredOn(AbilitySpec spec, GameplayTag tag) {
        for (AbilityTrigger trigger : spec.triggers()) {
            if (trigger.source() == AbilityTrigger.Source.GAMEPLAY_EVENT
                    && trigger.tag().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a trigger may start this ability here — Unreal's {@code HasNetworkAuthorityToActivateTriggeredAbility}: a
     * locally run one where the body is steered, a server-run one on the server.
     *
     * <p>So a {@code LocalPredicted} ability on a player's body is not started by an event only the server sees; as
     * in Unreal, mark it {@code ServerInitiated} / {@code ServerOnly}, or send the event where the player is too.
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
            WarnOnce.warn(
                    "ability-revoke-client-" + spec.def().id(),
                    "a client asked to revoke '{}'; only the server takes abilities away",
                    spec.def().id());
            return false;
        }
        // once: a run ending on the way out may itself revoke the grant — Unreal's PendingRemove
        if (spec.isPendingRemove()) {
            return false;
        }
        spec.setPendingRemove(true);
        markStateDirty();
        if (spec.isActivating()) {
            // revoked from inside its own activation: Unreal locks the ability list over the whole activation and a
            // ClearAbility made inside waits — the run begins, and ends as the grant goes (callActivateAbility).
            // Unreal's lock covers every grant; this, only one
            spec.setRemovedOnceActivated(true);
            return true;
        }
        removeGrant(spec);
        return true;
    }

    /**
     * The grant goes: its runs ended and the ability told ({@link #onRemoveAbility}), then the spec gone — runs first, as
     * in Unreal. Nothing in that throws past it, so there is no {@code finally}.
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
     * <p>Summed over every entry, not "the first one's": two casters of the same effect under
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
     * Runs a granted ability, wherever it is meant to run — Unreal's {@code TryActivateAbility} with remote activation
     * allowed, which is what its Blueprint node passes.
     *
     * <p>Where it runs is the ability's {@link AbilityNetSettings#executionPolicy()}, not the caller's side; sent to
     * the other side, the answer is Unreal's {@code true}. A second activation while one runs is the instancing
     * policy's to answer. Activation does not end it: the graph must reach {@code End Ability}, as Unreal's must.
     *
     * @return true if it started here or was sent to where it runs
     */
    public boolean tryActivateAbility(int handle) {
        return tryActivateAbility(handle, true);
    }

    /**
     * Runs the ability of a grant, if it may run, by the handle Give Ability handed back.
     *
     * @param handle                the grant
     * @param allowRemoteActivation whether an ability that runs on the other side may be sent there;
     *                              without it such an ability is simply refused here
     * @return whether it started, or was sent to where it runs
     * @implNote Unreal's {@code TryActivateAbility}.
     */
    @ScriptCallable
    public boolean tryActivateAbility(int handle, @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        // a grant on its way out is not started again, as in Unreal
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
        if (!isLocallyControlled()
                && (policy == NetExecutionPolicy.LOCAL_ONLY || policy == NetExecutionPolicy.LOCAL_PREDICTED)) {
            if (allowRemoteActivation) {
                rpc(CLIENT_TRY_ACTIVATE, handle);
                return true;
            }
            return false;
        }
        if (!isAuthority()
                && (policy == NetExecutionPolicy.SERVER_ONLY || policy == NetExecutionPolicy.SERVER_INITIATED)) {
            if (!allowRemoteActivation) {
                return false;
            }
            // asked here first, as Unreal's client does — of the instance that answers for the grant, made (and told it
            // was given) if its give could not make it; one that cannot be made is refused, as a start that cannot
            // make it is
            AbilityActivation source;
            try {
                madeAsGiven(spec);
                if (ability(handle) != spec || !isKept()) {
                    return false;
                }
                source = spec.def().settings().net().instancedPerActor() ? abilitySource(spec) : questionSource(spec);
            } catch (Exception | LinkageError e) {
                couldNotMake(spec, e);
                return false;
            }
            GameplayTagContainer refused = new GameplayTagContainer();
            if (mayActivate(spec, source, null, refused)) {
                // no key: the server makes its own for what nobody predicted
                rpc(SERVER_TRY_ACTIVATE, handle, spec.isInputPressed(), 0, new CompoundTag());
                return true;
            }
            // ours (doc 57): refused here only for what it would cancel being outside its windows, it is sent anyway,
            // as a press that waits — the server, which runs it, holds it until its own play lets it in (waitForWindow)
            if (refusedOutsideWindows && spec.def().settings().buffers()) {
                rpc(SERVER_WAIT_TO_ACTIVATE, handle, 0, new CompoundTag());
                return true;
            }
            // told here, with what the gates said — no tag of Can Activate's stands in for nothing, as Unreal's
            // TryActivateAbility (unlike internalTryActivate below, which adds one, as Unreal's does there)
            notifyAbilityFailed(spec, source, refused);
            return false;
        }
        return internalTryActivateAbility(handle, PredictionKey.NONE, null);
    }

    /**
     * Tries to start every granted ability whose asset tags carry all of the given tags.
     *
     * <p>Named by what the abilities are rather than which one: {@code ability.attack} starts whichever attack this
     * body has that may start now. Only those whose tag requirements hold are tried, which is what lets two abilities
     * under one tag choose between themselves by their requirements, and each is then tried as Try Activate Ability
     * tries it, so its cooldown, its cost and its execution policy still have their say.
     *
     * @param gameplayTagContainer  the tags every one of them carries
     * @param allowRemoteActivation whether one that runs on the other side may be sent there
     * @return whether any of them started, or was sent to where it runs
     * @implNote Unreal's {@code TryActivateAbilitiesByTag}; trying only those whose tag requirements hold is its
     *           default, and Allow Remote Activation its {@code bAllowRemoteActivation}.
     *           <p>Every one of them is tried whatever one throws as it starts — what the first threw goes to the
     *           caller once all are tried, what the others threw kept under it. Then there is no answer: those that
     *           started run on, but the caller has the throw instead of whether any did, and a script calling it reads
     *           false (its call is dropped and logged). Unreal's Blueprint error stays in its ability and the node
     *           answers whether any started.
     */
    @ScriptCallable(keywords = "activate ability by tag")
    public boolean tryActivateAbilitiesByTag(
            @Nullable GameplayTagContainer gameplayTagContainer,
            @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        boolean any = false;
        Throwable thrown = null;
        for (AbilitySpec spec : activatableAbilitiesWithAllTags(gameplayTagContainer, true)) {
            try {
                any |= tryActivateAbility(spec.handle(), allowRemoteActivation);
            } catch (Exception | LinkageError e) {
                thrown = Thrown.first(thrown, e);
            }
        }
        Thrown.handOn(thrown);
        return any;
    }

    // ---- combo graphs (doc 57 §11): ours, Unreal's Gameplay Ability System has none ----

    /**
     * Makes a combo go to a named move now: starts it at that move when it is not going, or jumps the running combo to
     * it. The combo is that of the first granted ability whose asset tags carry all of {@code abilityTags} and whose
     * combo graph has a move named {@code move}. What an AI's brain uses: it picks a move, not a key. A player's press
     * is a gameplay event, as ever. A move no such graph has, one on cooldown or one the body cannot pay for, is
     * refused before anything starts.
     *
     * <p>A combo not going is started as a trigger starts its ability: only on the side with the network authority to,
     * and its activation checks still have their say. The move goes with the start, so a start that waits for a
     * window, or is sent to the other side, still begins at it. A running combo that a player's client predicts cannot
     * be jumped, on either side — the other side would never hear of the jump — and the node answers false.
     *
     * @param abilityTags the asset tags the combo's ability carries — all of them; none for any combo of the body's, the
     *                    one whose graph has the move (as Get Combo Move reads any)
     * @param move        the move's name in its combo graph
     * @return whether the combo started at the move, or went on to it
     * @implNote A combo not going starts as Unreal's {@code TriggerAbilityFromGameplayEvent} starts a triggered
     *           ability.
     */
    @ScriptCallable(keywords = {"combo", "move", "activate combo"})
    public boolean tryActivateComboAt(
            @Nullable GameplayTagContainer abilityTags, @ScriptPin(name = "Move") String move) {
        List<AbilitySpec> candidates = abilityTags == null || abilityTags.isEmpty()
                ? List.copyOf(abilities).stream()
                        .filter(this::satisfiesTagRequirements)
                        .toList()
                : activatableAbilitiesWithAllTags(abilityTags, true);
        for (AbilitySpec spec : candidates) {
            if (!spec.def().settings().hasComboGraph()) {
                continue;
            }
            ComboGraph graph = GameplayAssets.get(
                    ESAssetKinds.COMBO_GRAPH, this, spec.def().settings().comboGraph());
            ComboMove at = graph == null ? null : graph.moveNamed(move);
            if (at == null) {
                continue; // a body may carry several combos — the one whose graph has the move is the one asked
            }
            ComboRun going = goingCombo(spec);
            if (going != null) {
                return going.goTo(move);
            }
            if (!ComboRun.startable(this, spec, at) || !hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
                return false;
            }
            GameplayEventData start = new GameplayEventData(
                    GameplayTag.NONE, hostEntity(), null, 0f, null, null, null, null, new ComboStart(move), null);
            return internalTryActivateAbility(spec.handle(), scopedPredictionKey, start);
        }
        return false;
    }

    /**
     * The move playing in the combo of the first granted ability whose asset tags carry all of {@code abilityTags}
     * — empty when no combo of theirs is going.
     *
     * @param abilityTags the asset tags the combo's ability carries — all of them; none for any combo
     */
    @ScriptCallable(
            pure = true,
            keywords = {"combo", "move"})
    public String getComboMove(@Nullable GameplayTagContainer abilityTags) {
        for (AbilitySpec spec : abilities) {
            if (spec.def().settings().hasComboGraph()
                    && (abilityTags == null || spec.def().settings().assetTags().hasAll(abilityTags))) {
                ComboRun going = goingCombo(spec);
                if (going != null && going.move() != null) {
                    return going.move().name();
                }
            }
        }
        return "";
    }

    /** The combo of one of the grant's runs that is going, or null. */
    @Nullable
    public ComboRun goingCombo(AbilitySpec spec) {
        for (AbilityActivation run : activations(spec.handle())) {
            ComboRun combo = run.combo();
            if (combo != null && combo.isGoing()) {
                return combo;
            }
        }
        return null;
    }

    /**
     * A gameplay event the grant's combo answers to, taken by the combo going rather than starting the ability again
     * ({@code ComboRun.press}).
     *
     * @return whether a combo of the grant is going — the event is its, whether or not it went on
     */
    private boolean pressGoingCombo(AbilitySpec spec, ComboPress input) {
        if (!spec.def().settings().hasComboGraph()) {
            return false;
        }
        ComboRun going = goingCombo(spec);
        if (going == null) {
            return false;
        }
        going.press(input);
        return true;
    }

    /**
     * Tells the server the owner's combo went on (doc 57 §11.5): {@code input} went down, came up after a hold, or was
     * held, in the play begun under {@code from}, {@code position} seconds into it, along {@code link}, the next move
     * predicted under {@code key} — at once, or at the move's cancel point ({@link #sendComboWentOn}).
     */
    public void sendComboPress(
            int handle,
            PredictionKey activationKey,
            PredictionKey key,
            PredictionKey from,
            ComboPress input,
            UUID link,
            float position) {
        rpc(
                SERVER_COMBO_PRESS,
                handle,
                activationKey.current(),
                activationKey.isServerInitiated(),
                key.current(),
                from.current(),
                from.isServerInitiated(),
                position,
                input.input().name(),
                link.toString(),
                input.timing().ordinal(),
                input.heldSeconds(),
                input.exact());
    }

    /**
     * The owner's combo went on — on the server, to its run under {@code activationKey}, which goes on with it as its own
     * play allows, or refuses it ({@code ComboRun.clientPress}). Refused at once when the run is gone or plays no combo.
     */
    public void serverComboPress(
            int handle,
            PredictionKey activationKey,
            PredictionKey key,
            PredictionKey from,
            ComboPress input,
            @Nullable UUID link,
            float position) {
        ComboRun combo = comboHeard(handle, activationKey);
        if (combo == null || link == null || input.input().isNone() || !key.isLocalClientKey()) {
            rejectComboPress(handle, activationKey, key);
            return;
        }
        combo.clientPress(key, input, from, link, position);
    }

    /** Tells the server the owner's combo began the move it waited at the cancel point to go on to under {@code key}. */
    public void sendComboWentOn(int handle, PredictionKey activationKey, PredictionKey key) {
        rpc(SERVER_COMBO_WENT_ON, handle, activationKey.current(), activationKey.isServerInitiated(), key.current());
    }

    /** The owner's combo began a move it waited for — on the server, begun there now too ({@code ComboRun.clientWentOn}). */
    public void serverComboWentOn(int handle, PredictionKey activationKey, PredictionKey key) {
        ComboRun combo = comboHeard(handle, activationKey);
        if (combo != null) {
            combo.clientWentOn(key);
        }
    }

    /**
     * The combo going in the run a client's combo message names, on the server — caught up with what that client sent
     * before ({@link #catchUpCombos}); null for a grant its client does not predict, or a run gone.
     */
    @Nullable
    private ComboRun comboHeard(int handle, PredictionKey activationKey) {
        // a message under a held start's key: the client has started it — so does the server (doc 57 §10.6)
        startIfHeld(activationKey);
        catchUpCombos();
        AbilitySpec spec = ability(handle);
        if (spec == null
                || !activationKey.isValidKey()
                || spec.def().settings().net().executionPolicy() != NetExecutionPolicy.LOCAL_PREDICTED) {
            return null;
        }
        AbilityActivation run = runningUnder(handle, activationKey);
        ComboRun combo = run == null ? null : run.combo();
        return combo != null && combo.isGoing() ? combo : null;
    }

    /**
     * Ours (doc 57 §11.5): on the server, as the owner's client is heard, every combo of its caught up with the presses
     * it sent before — what it sends now it sent after them, its play past where each was made, so what the message is
     * about (an ability whose start asks the windows of the combo's move, a montage request) finds the move the client
     * is in ({@code ComboRun.catchUp}).
     */
    private void catchUpCombos() {
        if (!isAuthority() || abilities.isEmpty()) {
            return;
        }
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (!spec.def().settings().hasComboGraph()) {
                continue;
            }
            ComboRun going = goingCombo(spec);
            if (going != null && going.clientPressesHeld() > 0) {
                going.catchUp();
            }
        }
    }

    /**
     * The server would not go on with the owner's press under {@code key}: told to the owner's client — to the run under
     * {@code activationKey} — and the key acknowledged, as a refused request's is.
     */
    public void rejectComboPress(int handle, PredictionKey activationKey, PredictionKey key) {
        if (key.isValidKey()) {
            rpc(
                    CLIENT_COMBO_REJECTED,
                    handle,
                    activationKey.current(),
                    activationKey.isServerInitiated(),
                    key.current());
            acknowledgeClientKey(key);
        }
    }

    /**
     * The server would not go on with this client's press under {@code key}: told to the run's combo first, which lets a
     * waiting press go or ends on a move it went on with ({@code ComboRun.refused}) — not left to what is filed under the
     * key, whose acknowledgement may have arrived before the refusal did (a key the ability's code made in that move,
     * acknowledged early, catches the move's up with it) — and then what is still filed under it taken back.
     */
    public void clientComboRejected(int handle, PredictionKey activationKey, int key) {
        if (key <= 0) {
            return;
        }
        AbilityActivation run = runningUnder(handle, activationKey);
        ComboRun combo = run == null ? null : run.combo();
        if (combo != null) {
            combo.refused(key);
        }
        PredictionKeyDelegates.broadcastRejectedDelegate(key);
    }

    /**
     * The triggers a combo graph gives its ability: a gameplay event for every input its press links take
     * ({@code AbilitySettings.comboGraph}) — set on the grant as it arrives, on the server and on the owner's client. A
     * release or hold link is reached by the input tags the grant answers to ({@link #abilityInputTagPressed}), not by an
     * event.
     *
     * <p>Asked again as each event is put to the grants ({@link #triggerAbilities}), and read again when the graph was
     * saved since (a saved graph is a new object): an event presses what the graph takes now, as an input does, which
     * reads the graph as it is pressed ({@link #startByInput}) — not what it took when the grant arrived.
     */
    private void giveComboTriggers(AbilitySpec spec) {
        if (!spec.def().settings().hasComboGraph()) {
            return;
        }
        ComboGraph graph = GameplayAssets.get(
                ESAssetKinds.COMBO_GRAPH, this, spec.def().settings().comboGraph());
        if (graph == null) {
            WarnOnce.warn(
                    "combo-graph-missing-" + spec.def().id(),
                    "the ability '{}' names the combo graph '{}', which this library does not have; nothing presses it",
                    spec.def().id(),
                    spec.def().settings().comboGraph());
            return;
        }
        if (graph == spec.comboTriggersFrom()) {
            return;
        }
        List<AbilityTrigger> triggers = new ArrayList<>();
        for (GameplayTag input : graph.pressInputs()) {
            triggers.add(new AbilityTrigger(input, AbilityTrigger.Source.GAMEPLAY_EVENT));
        }
        spec.setComboTriggers(triggers, graph);
    }

    // ---- abilities, from a script (doc 47): Unreal's BlueprintCallable surface on the component ----

    /**
     * Runs a granted ability, if it may run. Refused when the body has not been granted it, by its gates (tags, cost,
     * cooldown), and — for one instanced per actor — when it is already running, unless it has Retrigger Instanced
     * Ability, which ends that run and starts again; one instanced per execution runs again beside the first. Where it
     * runs is its execution policy: asked on the server for a player's body, a locally predicted ability is handed to
     * that player's client.
     *
     * <p>A body granted the same ability twice activates the first grant.
     *
     * @param abilityToActivate     the ability
     * @param allowRemoteActivation whether one that runs on the other side may be sent there
     * @return whether it started, or was sent to where it runs
     * @implNote Unreal's {@code TryActivateAbilityByClass}; Allow Remote Activation is its
     *           {@code bAllowRemoteActivation}.
     */
    @ScriptCallable(keywords = "activate ability")
    public boolean tryActivateAbilityByClass(
            @ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityToActivate,
            @ScriptPin(defaultValue = "true") boolean allowRemoteActivation) {
        AbilitySpec spec = grantNamed(abilityToActivate, "Try Activate Ability By Class");
        return spec != null && tryActivateAbility(spec.handle(), allowRemoteActivation);
    }

    /**
     * Says a granted ability that is running is finished, so that it may be activated again — for an ability of this
     * body named from outside it: the ability's own End Ability, asked of the body.
     *
     * @param ability the ability
     * @implNote Unreal has only the ability's own End Ability.
     */
    @ScriptCallable
    public void endAbilityByClass(@ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String ability) {
        AbilitySpec spec = grantNamed(ability, "End Ability By Class");
        if (spec != null) {
            endAbility(spec.handle());
        }
    }

    /**
     * Whether a granted ability is running right now. An ability the body has not been granted is not.
     *
     * @param ability the ability
     * @implNote Unreal's Is Active on the ability the grant made.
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
            ESRpc.warnOnce(
                    "ability-not-granted:" + what + ":" + ref,
                    "{} names the ability '{}', which this body has not been granted",
                    what,
                    ref);
        }
        return spec;
    }

    /**
     * Grants an ability at a level, answering to an input. The owner's client is told.
     *
     * @param abilityClass the ability
     * @param level        what it is granted at — the level its cost and cooldown are applied at and Get Ability Level
     *                     reads; an effect its graph applies takes the level its own node is given
     * @param inputID      the input it answers to (Press Input ID); -1 for none
     * @return the grant's handle — what Clear Ability takes; 0 when nothing was granted
     * @implNote Unreal's {@code GiveAbility}.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public int giveAbility(
            @ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityClass,
            int level,
            @ScriptPin(defaultValue = "-1") int inputID) {
        AbilityDef def = abilityClass == null || abilityClass.isEmpty() ? null : resolveAbility(abilityClass);
        if (def == null) {
            if (abilityClass != null && !abilityClass.isEmpty()) {
                ESRpc.warnOnce(
                        "give-ability-missing:" + abilityClass,
                        "Give Ability names '{}', which is not an ability",
                        abilityClass);
            }
            return 0;
        }
        return grantAbility(def, level, inputID);
    }

    /**
     * What an effect says it is to a player — its UI Data component's name, description and icon: what a buff bar
     * reads, so an effect a mod added shows as its author meant. Empty for an effect with none, or one that is not in
     * this body's library.
     *
     * @param gameplayEffectClass the effect
     * @implNote Unreal's {@code GetGameplayEffectUIData}.
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public EffectComponents.UIData getGameplayEffectUIData(
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass) {
        EffectDef def = gameplayEffectClass == null || gameplayEffectClass.isEmpty()
                ? null
                : resolveEffect(gameplayEffectClass);
        EffectComponents.UIData data = def == null ? null : EffectComponents.first(def, EffectComponents.UIData.class);
        return data == null ? EffectComponents.UIData.NONE : data;
    }

    /**
     * Grants an ability, runs it once, and takes the grant away again when it ends: a scroll read, a shrine's blessing,
     * one use of something the body does not keep. The server's, as every grant is. Refused for an ability that only
     * runs on its player's client, which the server cannot start; one that cannot start now is not granted at all.
     *
     * @param abilityClass the ability
     * @param level        what it is granted at
     * @param inputID      the input it answers to while it runs; -1 for none
     * @return the grant's handle; 0 when it was not granted, or granted and could not start
     * @implNote Unreal's {@code K2_GiveAbilityAndActivateOnce}.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public int giveAbilityAndActivateOnce(
            @ScriptPin(kind = "asset:" + ESAssetKinds.ABILITY_ID) String abilityClass,
            int level,
            @ScriptPin(defaultValue = "-1") int inputID) {
        AbilityDef def = abilityClass == null || abilityClass.isEmpty() ? null : resolveAbility(abilityClass);
        if (def == null) {
            if (abilityClass != null && !abilityClass.isEmpty()) {
                ESRpc.warnOnce(
                        "give-ability-missing:" + abilityClass,
                        "Give Ability And Activate Once names '{}', which is not an ability",
                        abilityClass);
            }
            return 0;
        }
        return grantAbilityAndActivateOnce(def, level, inputID, null);
    }

    /**
     * Grants {@code ability}, runs it once and takes the grant away when it ends — Unreal's
     * {@code GiveAbilityAndActivateOnce}, activated with no prediction key; if it will not start, the grant goes at
     * once.
     *
     * <p>Refused for {@link NetExecutionPolicy#LOCAL_ONLY}, as Unreal refuses it. A {@code LocalPredicted} ability of a
     * player's body is not refused, and then does not start — Unreal's behaviour exactly.
     *
     * @param event what it is started with, as a trigger's event would be, or null
     * @return the grant's handle, or 0
     */
    public int grantAbilityAndActivateOnce(
            AbilityDef ability, int level, int inputId, @Nullable GameplayEventData event) {
        return grantAbilityAndActivateOnce(
                AbilitySpec.Grant.of(ability).withLevel(level).withInputId(inputId), event);
    }

    /**
     * The same, with a grant built in full — Unreal's {@code GiveAbilityAndActivateOnce} takes its caller's whole spec:
     * its source object, dynamic source tags and set-by-caller numbers go into what the one run makes, as
     * {@link #grantAbility(AbilitySpec.Grant)}'s do.
     */
    public int grantAbilityAndActivateOnce(AbilitySpec.Grant grant, @Nullable GameplayEventData event) {
        AbilityDef ability = grant.ability();
        if (ability.settings().net().executionPolicy() == NetExecutionPolicy.LOCAL_ONLY) {
            ESRpc.warnOnce(
                    "give-activate-once-local:" + ability.id(),
                    "Give Ability And Activate Once cannot run '{}', " + "which only ever runs on its player's client",
                    ability.id());
            return 0;
        }
        if (!isAuthority()) {
            ESRpc.warnOnce(
                    "give-activate-once-client:" + ability.id(),
                    "a client asked to grant and run '{}'; only the server grants abilities",
                    ability.id());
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
     * Takes back the grant under a handle. Every run of it is ended first — ended, not cancelled.
     *
     * @param handle the grant, as Give Ability handed it back
     * @implNote Unreal's {@code ClearAbility}, which ends the runs too rather than cancelling them.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAbility(int handle) {
        revokeAbility(handle);
    }

    /**
     * Takes back every grant. What is running is ended first, not cancelled.
     *
     * @implNote Unreal's {@code ClearAllAbilities}.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAllAbilities() {
        for (AbilitySpec spec : abilities()) {
            revokeAbility(spec.handle());
        }
    }

    /**
     * Takes back every grant answering to an input.
     *
     * @param inputID the input
     * @implNote Unreal's {@code ClearAllAbilitiesWithInputID}.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void clearAllAbilitiesWithInputID(int inputID) {
        revokeAbilitiesWithInputId(inputID);
    }

    /**
     * The handles of every grant on the body. On the owner's client too, which is told each grant.
     *
     * @implNote Unreal's {@code GetAllAbilities}.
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
     * The handles of the grants answering to an input.
     *
     * @param inputID the input
     * @implNote Unreal's {@code FindAllAbilitiesWithInputID}.
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesWithInputID(int inputID) {
        List<Integer> handles = new ArrayList<>(1);
        for (AbilitySpec spec : findAllAbilitySpecsFromInputID(inputID)) {
            handles.add(spec.handle());
        }
        return handles;
    }

    /**
     * The handles of the grants whose abilities carry the tags as asset tags: with Exact Match, every one of them;
     * without, any of them. Either way a tag is matched by itself and by the tags under it — an ability that is
     * {@code ability.attack.heavy} has {@code ability.attack}. No tags at all: every grant with Exact Match, none
     * without.
     *
     * <p>Exact Match means "all of them", not a tag-for-tag match.
     *
     * @param tags       the tags
     * @param exactMatch every one of the tags, rather than any of them
     * @implNote Unreal's {@code FindAllAbilitiesWithTags}; Exact Match is its name for "all of them".
     */
    @ScriptCallable
    public List<Integer> findAllAbilitiesWithTags(
            GameplayTagContainer tags, @ScriptPin(defaultValue = "true") boolean exactMatch) {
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
     * The handles of the grants whose abilities' asset tags match a query. An empty query matches nothing.
     *
     * @param query the query
     * @implNote Unreal's {@code FindAllAbilitiesMatchingQuery}.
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
     * The player pressed the input the grants carrying {@code inputID} answer to: one not running starts; one running
     * is told, and a Wait Input Press in it fires. When it is the body's confirm or cancel input and something waits on
     * a confirm or cancel, that is told instead. What a script calls from the key it bound to that input.
     *
     * @param inputID the input — what the grants were given it as
     * @implNote Unreal's {@code PressInputID}.
     */
    @ScriptCallable
    public void pressInputID(int inputID) {
        abilityLocalInputPressed(inputID);
    }

    /**
     * The player let go of the input: the release half of Press Input ID. A release never starts anything.
     *
     * @param inputID the input
     * @implNote Unreal's {@code ReleaseInputID}.
     */
    @ScriptCallable
    public void releaseInputID(int inputID) {
        abilityLocalInputReleased(inputID);
    }

    /**
     * The input tag went down: every grant answering to it that is not running starts, one running is told (a combo going
     * takes the press), and the confirm or cancel tag goes to whatever waits on it. What an input action carrying the tag
     * does by itself for the player's body; what an AI or a script calls to press it.
     *
     * @param inputTag the input tag — what the grants were given on their rows
     * @implNote Lyra's {@code AbilityInputTagPressed}.
     */
    @ScriptCallable(keywords = {"press input", "input tag"})
    public void pressInputTag(@Nullable GameplayTag inputTag) {
        abilityInputTagPressed(inputTag);
    }

    /**
     * The input tag came up: the release half of Press Input Tag — a running grant is told, a combo going hears the
     * release and how long it was held.
     *
     * @param inputTag the input tag
     * @implNote Lyra's {@code AbilityInputTagReleased}.
     */
    @ScriptCallable(keywords = {"release input", "input tag"})
    public void releaseInputTag(@Nullable GameplayTag inputTag) {
        abilityInputTagReleased(inputTag);
    }

    /**
     * The granted abilities whose asset tags carry all of {@code tags}, hierarchically — Unreal's
     * {@code GetActivatableGameplayAbilitySpecsByAllMatchingTags}. None for an empty container, as there.
     *
     * @param satisfyingTagRequirements only those whose tag requirements hold right now
     *                                  ({@link #satisfiesTagRequirements}) — Unreal's default
     * @return a list of its own, so activating what it names cannot change it underfoot
     */
    public List<AbilitySpec> activatableAbilitiesWithAllTags(
            @Nullable GameplayTagContainer tags, boolean satisfyingTagRequirements) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        List<AbilitySpec> matching = new ArrayList<>();
        for (AbilitySpec spec : List.copyOf(abilities)) {
            AbilitySettings settings = spec.def().settings();
            // Unreal asks its CDO; here the instance the grant keeps, so a Java ability's own answer counts
            if (settings.assetTags().hasAll(tags) && (!satisfyingTagRequirements || satisfiesTagRequirements(spec))) {
                matching.add(spec);
            }
        }
        return matching;
    }

    /**
     * The by-tag filter's question of one grant; one that throws is a no for that grant alone, said once, as
     * {@link #mayActivate} takes it.
     */
    private boolean satisfiesTagRequirements(AbilitySpec spec) {
        try {
            return satisfiesTagRequirements(spec, keptSource(spec), null, null, null);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "ability-gate-threw-" + threwAt(spec.def().id(), e),
                    e,
                    "whether '{}' may start could not be asked — what it asks threw; it is left out",
                    spec.def().id());
            return false;
        }
    }

    /**
     * Whether its tags let it start here, now — Unreal's {@code DoesAbilitySatisfyTagRequirements} without a source or
     * a target.
     */
    public boolean satisfiesTagRequirements(AbilitySettings settings) {
        return tagRequirementsRefusal(settings, null, null, null) == null;
    }

    /**
     * Whether the tags let the grant start — Unreal's {@code DoesAbilitySatisfyTagRequirements}, the built-in one a Java
     * ability's own ({@link GameplayAbility#doesAbilitySatisfyTagRequirements}) goes back to.
     *
     * <p>Every check is made, Unreal's way, and what each found is added to {@code optionalRelevantTags}: blocked
     * first, then missing (a query not matched counts as missing — ours: Unreal's ability has no query). Each kind adds
     * its failure tag once ({@link AbilitySystemSettings#activateFailTagsBlockedTag},
     * {@link AbilitySystemSettings#activateFailTagsMissingTag}), then the tags that blocked or were not held.
     *
     * @param sourceTags what an event's instigator held, or null when no event started it — then nothing is asked of
     *                   the instigator, as Unreal passes {@code nullptr} for an activation by name
     * @param targetTags the same for its target
     */
    public boolean doesAbilitySatisfyTagRequirements(
            AbilitySpec spec,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer optionalRelevantTags) {
        return tagRequirementsRefusal(spec.def().settings(), sourceTags, targetTags, optionalRelevantTags) == null;
    }

    /**
     * The same, asked of the instance that answers for the grant ({@code source}) when there is one — a Java ability may
     * have its own answer — and of the built-in when there is none.
     */
    private boolean satisfiesTagRequirements(
            AbilitySpec spec,
            @Nullable AbilityActivation source,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer optionalRelevantTags) {
        return source != null
                ? source.doesAbilitySatisfyTagRequirements(sourceTags, targetTags, optionalRelevantTags)
                : doesAbilitySatisfyTagRequirements(spec, sourceTags, targetTags, optionalRelevantTags);
    }

    /**
     * What {@link #doesAbilitySatisfyTagRequirements} found first, in Unreal's order — every check made all the same, so
     * {@code relevant} is given everything — or null when nothing stops it.
     */
    @Nullable
    private String tagRequirementsRefusal(
            AbilitySettings settings,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer relevant) {
        TagCheck check = new TagCheck(relevant);
        GameplayTagContainer owned = ownedTags();
        // blocked first, as Unreal's "so OptionalRelevantTags will contain blocked tags first": its own asset tags
        // against what is blocked — by a running ability, or by an effect — then the body's
        check.blocked(settings.assetTags(), abilityBlockedTags.explicitTags(), "blocked by another ability");
        check.blocked(settings.assetTags(), effectBlockedAbilityTags.explicitTags(), "blocked by an effect");
        for (ExceptedBlock block : effectExceptedBlocks) {
            if (block.blocks(settings.assetTags())) {
                check.blocked(settings.assetTags(), block.tags(), "blocked by an effect");
            }
        }
        check.blocked(owned, settings.activationRequirements().ignore(), "tag requirements not met");
        if (sourceTags != null) {
            check.blocked(
                    sourceTags,
                    settings.sourceRequirements().ignore(),
                    "the event's instigator does not meet its source tags");
        }
        if (targetTags != null) {
            check.blocked(
                    targetTags,
                    settings.targetRequirements().ignore(),
                    "the event's target does not meet its target tags");
        }
        // then what is required
        check.missing(owned, settings.activationRequirements(), "tag requirements not met");
        if (sourceTags != null) {
            check.missing(
                    sourceTags, settings.sourceRequirements(), "the event's instigator does not meet its source tags");
        }
        if (targetTags != null) {
            check.missing(
                    targetTags, settings.targetRequirements(), "the event's target does not meet its target tags");
        }
        // and, only when nothing has failed, whether its tags are blocked another way — which a custom Are Ability Tags
        // Blocked is the only way to make true, so it can say no tag but the generic one
        if (check.reason == null && areAbilityTagsBlocked(settings.assetTags())) {
            addFailTag(relevant, AbilitySystemSettings.activateFailTagsBlockedTag);
            check.reason = "blocked by another ability";
        }
        return check.reason;
    }

    /**
     * Unreal's two lambdas in {@code DoesAbilitySatisfyTagRequirements}: each kind of failure adds its tag once, then
     * what it found; the first reason found is kept for {@link #whyNotActivate}.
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
            boolean unmatched =
                    !requirements.query().isEmpty() && !requirements.query().matches(tags);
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
     * Unreal's {@code AppendMatchingTags(A, B)}: each tag of {@code a} that is, or is under, a tag of {@code b}.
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
     * Whether any of {@code tags}, each with the tags above it, is blocked. A block on {@code ability.attack} stops an
     * ability that is {@code ability.attack.heavy}; one on {@code ability.attack.heavy} does not stop one that is only
     * {@code ability.attack}.
     *
     * @param tags an ability's asset tags, or any tags to ask about
     * @implNote Unreal's {@code AreAbilityTagsBlocked}: "expand the passed in tags to get parents, not the blocked
     *           tags".
     */
    @ScriptCallable(pure = true)
    public boolean areAbilityTagsBlocked(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return false;
        }
        if (tags.hasAny(abilityBlockedTags.explicitTags()) || tags.hasAny(effectBlockedAbilityTags.explicitTags())) {
            return true;
        }
        for (ExceptedBlock block : effectExceptedBlocks) {
            if (block.blocks(tags)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What may not start right now, by its asset tags — Unreal's {@code GetBlockedAbilityTags}: what running abilities
     * block and what effects on the body do, one set. A block with an exception is in it whole: the set says what is
     * blocked, not for whom ({@link #areAbilityTagsBlocked} asks that).
     */
    public GameplayTagContainer getBlockedAbilityTags() {
        GameplayTagContainer blocked = new GameplayTagContainer();
        blocked.addAll(abilityBlockedTags.explicitTags());
        blocked.addAll(effectBlockedAbilityTags.explicitTags());
        for (ExceptedBlock block : effectExceptedBlocks) {
            blocked.addAll(block.tags());
        }
        return blocked;
    }

    /**
     * The activation itself — Unreal's {@code InternalTryActivateAbility}, in its order: the network checks, the gates,
     * the running-already rule, and then one of two branches.
     *
     * <ul>
     *   <li>The server, or an ability that only ever runs locally — a key is settled (the client's, or a fresh server
     *       key), a window opened under it, the owner's client told first that it succeeded (so a commit that fails a
     *       moment later reaches it as an end, not a refusal), then the ability runs.</li>
     *   <li>A client predicting — a new key, the run marked as predicting under it, the request sent up before the
     *       ability runs here (so one started from inside this one reaches the server after it), then it runs.</li>
     * </ul>
     *
     * <p>Who hears a refusal ({@link #onAbilityFailed}) is told at Unreal's {@code NotifyAbilityFailed} places: the
     * gates or the ability's own answer said no ({@link #internalTryActivateAbilityFailureTags}), an event was turned
     * down, or — only with
     * {@link AbilitySystemSettings#activateFailNetworkingTag} set — this copy is not where it runs. The rest is refused
     * without a word, as Unreal's is.
     *
     * @param key   what the client predicted it under, when the server is answering one; none otherwise
     * @param event what triggered it, or null — Unreal's {@code TriggerEventData}, stored on the run as
     *              {@code CurrentEventData} for {@code Get Triggering Event}
     */
    public boolean internalTryActivateAbility(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        return internalTryActivate(handle, key, event, Asked.HERE, null);
    }

    /**
     * {@link #internalTryActivateAbility}, told what it answers (doc 57: a press that waits for a window) — that start
     * alone: what its graph starts in turn goes through {@link #internalTryActivateAbility}, as this side's own.
     *
     * @param asked     who it answers
     * @param sentUnder on a client, the key its request already went to the server under, which it is predicted under
     *                  without sending it again; null to make one and send it, as any start does
     */
    private boolean internalTryActivate(
            int handle,
            PredictionKey key,
            @Nullable GameplayEventData event,
            Asked asked,
            @Nullable PredictionKey sentUnder) {
        // "InternalTryActivateAbilityFailureTags.Reset()" — first, so a refusal before anything is asked reads empty
        failureTags.clear();
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return false;
        }
        // before anything is asked of it, as Unreal refuses a body that is gone first thing
        if (!isKept()) {
            return false;
        }
        if (isSimulatedProxy()) {
            return false;
        }
        boolean local = isLocallyControlled();
        AbilityNetSettings net = spec.def().settings().net();
        NetExecutionPolicy policy = net.executionPolicy();
        if (!local
                && (policy == NetExecutionPolicy.LOCAL_ONLY
                        || (policy == NetExecutionPolicy.LOCAL_PREDICTED && !key.isValidKey()))) {
            // "If we have a valid prediction key, the ability was started on the local client so it's okay"
            WarnOnce.warn(
                    "ability-not-local-" + spec.def().id(),
                    "'{}' is {} and cannot be started on a copy nobody here is steering — its "
                            + "player's client starts it (use Try Activate Ability, which sends it there)",
                    spec.def().id(),
                    policy);
            failedOnTheNetwork(spec);
            return false;
        }
        if (!isAuthority()
                && (policy == NetExecutionPolicy.SERVER_ONLY || policy == NetExecutionPolicy.SERVER_INITIATED)) {
            failedOnTheNetwork(spec);
            return false;
        }
        if (spec.isPendingRemove()) {
            return false; // on its way out (Unreal's TryActivateAbility refuses PendingRemove)
        }
        boolean perActor = net.instancedPerActor();
        // Unreal's AbilitySource answers whether to respond to an event and whether it may start. A Per Execution
        // run's own instance is built after the gates, as Unreal's CreateNewInstanceOfAbility is — a refused press
        // builds nothing
        AbilityActivation source;
        try {
            madeAsGiven(spec);
            // and asked again after: what its giving does may have taken the grant away or let the body go — Unreal's
            // ability-list lock keeps a ClearAbility made inside a start from landing, and its OnGiveAbility never
            // runs inside one
            if (ability(handle) != spec || spec.isPendingRemove() || !isKept()) {
                return false;
            }
            source = perActor ? abilitySource(spec) : questionSource(spec);
        } catch (Exception | LinkageError e) {
            couldNotMake(spec, e);
            return false;
        }
        if (perActor && (source == null || !source.hasEntry())) {
            warnNothingToRun(spec);
            return false;
        }
        // Unreal's order: whether to respond to the event, then whether it may start
        if (event != null && source != null && !source.shouldRespondToEvent(event)) {
            // told with nothing to say why, as Unreal's: the tags were just cleared
            notifyAbilityFailed(spec, source, failureTags);
            return false;
        }
        Asked wasAsked = gateAsked;
        gateAsked = asked;
        boolean may;
        try {
            may = mayActivate(spec, source, event, failureTags);
        } finally {
            gateAsked = wasAsked;
        }
        if (!may) {
            // ours (doc 57): refused only for what it would cancel being outside its windows, it waits for one — on
            // every side that has a say: see waitForWindow
            if (refusedOutsideWindows && spec.def().settings().buffers() && !retryingBuffered) {
                waitForWindow(spec, event, asked, policy, local);
            }
            // Unreal's "At least let the user know that the native CanActivateAbility rejected it"
            if (failureTags.isEmpty()) {
                addFailTag(failureTags, AbilitySystemSettings.activateFailCanActivateAbilityTag);
            }
            notifyAbilityFailed(spec, source, failureTags);
            return false;
        }
        if (perActor && source.isStarting()) {
            // not started again on top of the run it is being set up for (a tag it puts on triggering it). The grant
            // is not counted active yet (Unreal's `ActiveCount++` comes last), so Unreal's check below lets it through
            // and runs the instance a second time over itself; refused here, retrigger or not
            return false;
        }
        if (perActor && spec.isActive()) {
            // "If we're InstancedPerActor and we're already active, don't let us activate again as this breaks the
            // graph" — unless it retriggers: the run is ended, told to the other side, not cancelled.
            // Not one already ending: asked from inside its own On End, the instance is still unwinding that run.
            if (!net.retriggerInstancedAbility() || source.hasEnded()) {
                return false;
            }
            source.end(false, true);
            // and not a grant the end took away — Remove After Activation goes as its last run ends — nor on a body its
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
        } catch (Exception | LinkageError e) {
            couldNotMake(spec, e);
            return false;
        }
        if (activation == null || !activation.hasEntry()) {
            warnNothingToRun(spec);
            return false;
        }
        if (policy == NetExecutionPolicy.LOCAL_ONLY || isAuthority()) {
            boolean serverKey = isAuthority()
                    && (!key.isValidKey()
                            || policy == NetExecutionPolicy.SERVER_INITIATED
                            || policy == NetExecutionPolicy.SERVER_ONLY);
            PredictionKey activationKey = serverKey ? PredictionKey.createNewServerInitiatedKey(true) : key;
            activation.setActivated(
                    isAuthority()
                            ? AbilityActivation.ActivationMode.AUTHORITY
                            : AbilityActivation.ActivationMode.NON_AUTHORITY,
                    activationKey,
                    false);
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, activationKey)) {
                if (!local && policy != NetExecutionPolicy.SERVER_ONLY) {
                    rpc(
                            CLIENT_ACTIVATE_SUCCEED,
                            handle,
                            activationKey.current(),
                            activationKey.isServerInitiated(),
                            GameplayEventWire.writeOptional(event, level()));
                    // "This will get copied into the instanced abilities"
                    activation.setActivated(
                            activation.mode(), activationKey, net.serverRespectsRemoteAbilityCancellation());
                }
                callActivateAbility(spec, activation, event);
            }
            markAbilitySpecDirty(spec);
            abilityLastActivatedTime = gameTick() / 20f;
            startedAfterAll(handle);
            return true;
        }
        // a client predicting a LocalPredicted ability — under the key its press was already sent with, when it waited
        // for a window and the server holds that request (waitForWindow): sent once, not again
        try (ScopedPredictionWindow ignored = sentUnder != null
                ? ScopedPredictionWindow.reinstall(this, sentUnder)
                : ScopedPredictionWindow.client(this, true)) {
            PredictionKey predicted = scopedPredictionKey;
            activation.setPredicting(predicted);
            // "This must be called immediately after GeneratePredictionKey to prevent problems with
            // recursively activating abilities"
            if (sentUnder == null) {
                rpc(
                        SERVER_TRY_ACTIVATE,
                        handle,
                        spec.isInputPressed(),
                        predicted.current(),
                        GameplayEventWire.writeOptional(event, level()));
            }
            // "When this prediction key is caught up, we better know if the ability was confirmed or rejected"
            PredictionKeyDelegates.newCaughtUpDelegate(
                    predicted.current(), () -> onClientActivateAbilityCaughtUp(handle, predicted.current()));
            callActivateAbility(spec, activation, event);
        }
        abilityLastActivatedTime = gameTick() / 20f; // after either branch, as Unreal's
        startedAfterAll(handle);
        return true;
    }

    /**
     * What {@link #internalTryActivateAbility} refused for last, and why — Unreal's public
     * {@code InternalTryActivateAbilityFailureTags}: emptied as each one starts, and given the failure tags of
     * {@link AbilitySystemSettings} that are set and the tags that refused it. A view, not a copy.
     */
    public GameplayTagContainer internalTryActivateAbilityFailureTags() {
        return failureTags.immutable();
    }

    private final GameplayTagContainer failureTags = new GameplayTagContainer();

    // ---- interruptible windows and the press that waits for one (doc 57 §4.3–4.4) ----

    /** {@link #refusal}'s reason when what it would cancel is outside its windows — compared by identity. */
    private static final String OUTSIDE_INTERRUPT_WINDOWS = "what it would cancel is outside the windows that let it";

    /** Whether the last {@link #mayActivate} refused for {@link #OUTSIDE_INTERRUPT_WINDOWS} and for nothing before it. */
    private boolean refusedOutsideWindows;

    /**
     * Set while what waits for a window is retried — {@link #tickBufferedStart}, {@link #startHeldRequest} — so a retry
     * refused again does not wait again.
     */
    private boolean retryingBuffered;

    /** Who a start answers, as far as the windows of what it would cancel go. */
    private enum Asked {
        /** This side's own: it waits here, if it may. */
        HERE,
        /**
         * On the server, a client that started it already — Unreal's request: the windows count that client's lead
         * ({@link AbilitySystemSettings#interruptWindowSlackSeconds}), and one they still refuse is refused.
         */
        CLIENT_STARTED,
        /** On the server, a client waiting for its own play to let it in: no lead counted, held until the server's does. */
        CLIENT_WAITS,
        /** Let in by the other side already — the server, or a client acting under it: its windows are not asked again. */
        LET_IN
    }

    /** Who the start being asked of the gates answers, while they are asked ({@link #internalTryActivate}). */
    private Asked gateAsked = Asked.HERE;

    /** Set when the start {@link #answerClientRequest} asked for is held, not refused: its client hears later. */
    private boolean heldForClient;

    /**
     * How many runs are being set up or let go of now — between their first tag and being counted, or uncounted. A press
     * waiting for a window is not tried as their tags change ({@link #changeTags}): it would find them half there.
     */
    private int runsChanging;

    /** The one start waiting here for a window, or null — a newer one replaces it, the last press wins. */
    @Nullable
    private BufferedStart buffered;

    /** On a client, a press it sent as it waited whose time here ran out — kept only for the server's word on it. */
    @Nullable
    private BufferedStart lapsed;

    /**
     * @param left seconds it goes on waiting, counted down by this component's own update
     * @param key  on a client, the key its request went to the server under as it began to wait — the server holds it
     *             too; none for a start nobody else waits on
     */
    private record BufferedStart(int handle, @Nullable GameplayEventData event, float left, PredictionKey key) {

        BufferedStart counted(float seconds) {
            return new BufferedStart(handle, event, left - seconds, key);
        }

        boolean sentUnder(int handle, int key) {
            return key > 0 && this.handle == handle && this.key.current() == key;
        }
    }

    /** At most this many of the clients' requests are held at once; one more that would be held is refused. */
    private static final int MAX_HELD_CLIENT_REQUESTS = 8;

    /**
     * On the server, the clients' requests held for a window, in the order asked — each answered on its own, as its
     * window opens here or its time runs out. A request asked meanwhile is answered as it comes, as Unreal's server
     * answers every request: held ones wait for nothing else, and nothing else waits for them. Who replaces what is the
     * client's to say — it lets go of a press it gave up on ({@link #serverCancelAbility}) — save for one the server runs,
     * which no key names: the newest of those replaces the one before ({@link #askForClient}).
     */
    private final List<HeldRequest> heldRequests = new ArrayList<>(0);

    /** Set while {@link #answerHeldRequests} goes through them, so a start it makes does not go through them again. */
    private boolean answeringHeldRequests;

    /** @param left seconds it is held yet, counted down by this component's own update */
    private record HeldRequest(int handle, PredictionKey key, @Nullable GameplayEventData event, float left) {

        HeldRequest counted(float seconds) {
            return new HeldRequest(handle, key, event, left - seconds);
        }
    }

    /**
     * Whether a start of {@code spec} is refused by the interruptible windows of what it would cancel — see
     * {@link InterruptWindows} for the rule. Asked of the run whose montage is the current one (Unreal's animating
     * ability), the only run whose play says when it may be cut: one that would not be cancelled — not matched by the
     * start's {@code Cancel Abilities With Tag}, or made uncancellable — does not refuse anything.
     *
     * @param slack seconds each window counts wider either side
     */
    private boolean outsideInterruptWindows(AbilitySpec spec, float slack) {
        GameplayTagContainer cancels = spec.def().settings().cancelAbilitiesWithTag();
        AbilityActivation running = animatingAbility;
        if (cancels.isEmpty()
                || running == null
                || !running.isActive()
                || !running.canBeCanceled()
                || !running.spec().def().settings().assetTags().hasAny(cancels)) {
            return false;
        }
        MontageInstance play = activeCurrentMontage();
        if (play == null) {
            // its own play blending out at its end, the run still the one animating — it keeps the body through the
            // blend (Play Montage And Wait's Allow Interrupt After Blend Out; a play of its own): its windows still say
            // what may cut it, as a parry committed to the end of its swing says nothing may
            MontageInstance own = running.currentMontagePlay();
            play = own != null && own.isValid() && !own.isInterrupted() ? own : null;
        }
        if (play == null) {
            return false;
        }
        InterruptWindows windows = InterruptWindows.of(play.montage());
        if (!windows.managed()) {
            return false;
        }
        return !windows.allows(play.position(), spec.def().settings().assetTags(), slack);
    }

    /**
     * How much wider the windows count for the start being asked, either side: on the server answering a client that
     * started it already (Unreal's request, with a key or — one the server runs — without), or anything started under a
     * client's key, {@link AbilitySystemSettings#interruptWindowSlackSeconds} — that client's playhead runs ahead of the
     * server's. None for one the client waits on: it starts it as its own play reaches the window, and so does the server.
     */
    private float interruptWindowSlack() {
        boolean clientsLead = gateAsked == Asked.CLIENT_STARTED
                || (gateAsked != Asked.CLIENT_WAITS
                        && scopedPredictionKey.isValidKey()
                        && !scopedPredictionKey.isServerInitiated());
        return isAuthority() && clientsLead ? Math.max(0f, AbilitySystemSettings.interruptWindowSlackSeconds) : 0f;
    }

    /**
     * Keeps a start refused only by the windows of what it would cancel, for {@link AbilitySettings#bufferSeconds} — on
     * every side that has a say, so that both start it at the same point of the play, ahead of what waits on that same
     * point ({@link #changeTags}):
     * <ul>
     *   <li>the server answering a client that waits on it holds its request unanswered ({@link #heldRequests}), and
     *       starts it as its own play lets it in — or as soon as that client is heard acting under its key
     *       ({@link #startIfHeld});</li>
     *   <li>a client predicting it sends the server that it waits ({@link #serverWaitToActivateAbility}), under a key of
     *       its own, now, and predicts under that key as its play lets it in, without sending it again. The server is
     *       behind by as much as the request took to arrive, so both count the same stretch of the play. Should the
     *       server start it first, this client follows ({@link #clientActivateSucceeded}); should it refuse, this client
     *       lets it go;</li>
     *   <li>anything else — the server's own, a client's that it runs alone — waits here alone, in place of whatever
     *       waited (the last press wins). One the server runs is sent at once, and held there
     *       ({@link #tryActivateAbility}).</li>
     * </ul>
     * A client that started it already ({@link Asked#CLIENT_STARTED}) is not waited for: it runs it, and what it sends
     * about the run would find nothing here — refused, as Unreal's server refuses it.
     */
    private void waitForWindow(
            AbilitySpec spec,
            @Nullable GameplayEventData event,
            Asked asked,
            NetExecutionPolicy policy,
            boolean local) {
        if (asked == Asked.CLIENT_WAITS) {
            heldForClient = true;
            return;
        }
        if (asked != Asked.HERE) {
            return;
        }
        PredictionKey sent = PredictionKey.NONE;
        if (!isAuthority() && local && policy == NetExecutionPolicy.LOCAL_PREDICTED) {
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(this, true)) {
                sent = scopedPredictionKey;
                rpc(
                        SERVER_WAIT_TO_ACTIVATE,
                        spec.handle(),
                        sent.current(),
                        GameplayEventWire.writeOptional(event, level()));
            }
        }
        waitInstead(
                new BufferedStart(spec.handle(), event, spec.def().settings().bufferSeconds(), sent));
    }

    /**
     * {@code next} waits now — what waited before is let go (the last press wins), and so is a press whose time here ran
     * out and still waits for the server's word.
     */
    private void waitInstead(BufferedStart next) {
        BufferedStart before = buffered;
        buffered = next;
        if (before != null) {
            letGo(before);
        }
        letGoOfLapsed();
    }

    /**
     * What waits for a window has its turn now — asked by what is about to go on at a point a window opens at: a
     * combo's next move at its cancel point, which is where the move's recovery lets a waiting dodge in. The press waiting
     * for the window goes first, as it does ahead of what waits on a tag at that point ({@link #changeTags}): it is how a
     * player takes back the press they regret. Not while a run is being set up or let go of, nor from inside a retry.
     */
    public void letWaitingStartsIn() {
        if ((buffered != null || !heldRequests.isEmpty())
                && runsChanging == 0
                && !retryingBuffered
                && !answeringHeldRequests) {
            tickBufferedStart(0f);
        }
    }

    /** A start of that grant went ahead after all — a press of it waiting for a window is spent, not sent again. */
    private void startedAfterAll(int handle) {
        BufferedStart waiting = buffered;
        if (waiting != null && waiting.handle() == handle) {
            buffered = null;
            letGo(waiting);
        }
        BufferedStart ranOut = lapsed;
        if (ranOut != null && ranOut.handle() == handle) {
            letGoOfLapsed();
        }
    }

    /** The press whose time here ran out, given up on for good: the server holding it is told. */
    private void letGoOfLapsed() {
        BufferedStart ranOut = lapsed;
        lapsed = null;
        if (ranOut != null) {
            letGo(ranOut);
        }
    }

    /**
     * A press this client sent as it waited, given up here without the server's word — replaced, cleared, refused here
     * as it was retried: the server holding it is told to let it go, as if what it would have started were cancelled
     * ({@link #serverCancelAbility}). One the server runs went with no key and is not told: a newer one replaces it
     * there. Not from a copy that tells nothing any more.
     */
    private void letGo(BufferedStart waited) {
        if (!isAuthority() && waited.key().isValidKey() && tellsTheOtherSide()) {
            rpc(SERVER_CANCEL_ABILITY, waited.handle(), waited.key().current(), false);
        }
    }

    /** {@link ScopedPredictionWindow#close}'s acknowledgement, given later — only of a key a client made. */
    private void acknowledgeClientKey(PredictionKey key) {
        if (key.isValidKey() && !key.isServerInitiated()) {
            acknowledgePredictionKey(key);
        }
    }

    /**
     * What waits for a window, retried the tick what it would cancel lets it — as this side's own play stands, with no
     * slack: a request held for a client starts where that client's play let it in. The clients' requests first, in the
     * order asked ({@link #answerHeldRequests}), then this side's own. Retried through the whole activation again, so
     * everything else is asked afresh: a cooldown begun meanwhile refuses it for good. Forgotten once its time is up, or
     * its grant gone, and the server told ({@link #letGo}) — but a client's sent press whose time is up here is kept for
     * the server's word, which counts the same stretch of the play: if the server let it in, this client follows.
     */
    private void tickBufferedStart(float deltaSeconds) {
        answerHeldRequests(deltaSeconds);
        BufferedStart waiting = buffered;
        if (waiting == null) {
            return;
        }
        AbilitySpec spec = ability(waiting.handle());
        if (spec == null) {
            buffered = null;
            letGo(waiting);
            return;
        }
        if (waiting.left() < 0f) {
            buffered = null;
            if (!isAuthority() && waiting.key().isValidKey()) {
                letGoOfLapsed();
                lapsed = waiting;
            }
            return;
        }
        if (outsideInterruptWindows(spec, 0f)) {
            // counted after the ask, so a press with time left on this tick is still tried on it
            buffered = waiting.counted(deltaSeconds);
            return;
        }
        buffered = null;
        boolean started;
        retryingBuffered = true;
        try {
            started = internalTryActivate(
                    waiting.handle(),
                    PredictionKey.NONE,
                    waiting.event(),
                    Asked.HERE,
                    waiting.key().isValidKey() ? waiting.key() : null);
        } catch (Exception | LinkageError e) {
            // its body threw as it started: begun, and given up on (AbilityActivation.abandon)
            started = true;
            remoteStartThrew(waiting.handle(), "its buffered press", e);
        } finally {
            retryingBuffered = false;
        }
        if (!started) {
            letGo(waiting);
        }
    }

    /**
     * A client's request, asked now — started there already ({@code waits} false: Unreal's) or waited on there (doc 57).
     * Answered at once, or — one the client waits on, refused here only by the windows — held until the server's own
     * play lets it in ({@link #heldRequests}).
     */
    private void askForClient(int handle, PredictionKey key, @Nullable GameplayEventData event, boolean waits) {
        AbilitySpec spec = ability(handle);
        if (waits && !key.isValidKey()) {
            // a press of one the server runs, which no key lets its client take back: the newest replaces the one
            // before, as a press that waits replaces the last on the client (waitInstead) — refused before this one
            // marks its input held, which refusing the one before lets go
            for (Iterator<HeldRequest> it = heldRequests.iterator(); it.hasNext(); ) {
                HeldRequest before = it.next();
                if (!before.key().isValidKey()) {
                    it.remove();
                    refuseHeldRequest(before);
                }
            }
        }
        // "Consume any pending target info, to clear out cancels from old executions"
        consumeAllReplicatedData(handle, key);
        // held, whatever the client sent, as Unreal ignores the flag
        spec.setInputPressed(true);
        if (!answerClientRequest(handle, key, event, waits ? Asked.CLIENT_WAITS : Asked.CLIENT_STARTED)) {
            return;
        }
        HeldRequest held =
                new HeldRequest(handle, key, event, spec.def().settings().bufferSeconds());
        if (heldRequests.size() >= MAX_HELD_CLIENT_REQUESTS) {
            refuseHeldRequest(held);
            return;
        }
        heldRequests.add(held);
    }

    /**
     * Asks it now — Unreal's {@code InternalServerTryActivateAbility} from its window on: started, or refused and the
     * client told, its key acknowledged either way as the window closes — or, ours (doc 57), held for a window (true):
     * its client told nothing and its key not acknowledged until it is answered.
     */
    private boolean answerClientRequest(int handle, PredictionKey key, @Nullable GameplayEventData event, Asked asked) {
        boolean wasHeld = heldForClient;
        heldForClient = false;
        boolean started = true;
        boolean held = false;
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, key, false)) {
            started = internalTryActivate(handle, key, event, asked, null);
            held = !started && heldForClient;
        } catch (Exception | LinkageError e) {
            // its body threw as it started: given up on, and the client told it ended (AbilityActivation.abandon)
            remoteStartThrew(handle, "its client", e);
        } finally {
            heldForClient = wasHeld;
        }
        if (held) {
            return true;
        }
        if (started) {
            acknowledgeClientKey(key);
        } else {
            // the client's answer carries no reason, as Unreal's
            refuse(handle, key);
        }
        return false;
    }

    /**
     * A client's request answered no — as Unreal's server does: told so, its input let go unless another request of
     * that grant is held, and its key acknowledged.
     */
    private void refuse(int handle, PredictionKey key) {
        rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
        AbilitySpec spec = ability(handle);
        if (spec != null && heldRequests.stream().noneMatch(other -> other.handle() == handle)) {
            spec.setInputPressed(false);
            markAbilitySpecDirty(spec);
        }
        acknowledgeClientKey(key);
    }

    private void refuseHeldRequest(HeldRequest request) {
        refuse(request.handle(), request.key());
    }

    /**
     * The held requests, in the order asked, each on its own: started the tick the server's own play lets it in, and
     * counted down until then; refused once its time is up or its grant gone.
     */
    private void answerHeldRequests(float deltaSeconds) {
        if (answeringHeldRequests || heldRequests.isEmpty()) {
            return;
        }
        answeringHeldRequests = true;
        try {
            for (HeldRequest request : List.copyOf(heldRequests)) {
                int at = heldRequests.indexOf(request);
                if (at < 0) {
                    continue; // let go meanwhile, by what one started before it did
                }
                AbilitySpec spec = ability(request.handle());
                if (spec != null && request.left() >= 0f && outsideInterruptWindows(spec, 0f)) {
                    heldRequests.set(at, request.counted(deltaSeconds));
                    continue;
                }
                heldRequests.remove(at);
                if (spec == null || request.left() < 0f) {
                    refuseHeldRequest(request);
                } else {
                    startHeldRequest(request, Asked.CLIENT_WAITS);
                }
            }
        } finally {
            answeringHeldRequests = false;
        }
    }

    /**
     * Starts a held request, taken off already — its window open here, or ({@link Asked#LET_IN}) its client acting under
     * it — through the whole activation again: started and acknowledged, or refused.
     */
    private void startHeldRequest(HeldRequest request, Asked asked) {
        retryingBuffered = true;
        try {
            answerClientRequest(request.handle(), request.key(), request.event(), asked);
        } finally {
            retryingBuffered = false;
        }
    }

    /**
     * Ours (doc 57): a message under the key of a request held here — its client is acting under it, so it has started
     * it; the server starts it too, now, before the message is read, its windows not asked: the client's play is ahead.
     * Without this, what the message is about would find nothing here, and its window would acknowledge the key early.
     */
    private void startIfHeld(PredictionKey key) {
        if (!key.isValidKey() || key.isServerInitiated()) {
            return;
        }
        for (int i = 0; i < heldRequests.size(); i++) {
            HeldRequest request = heldRequests.get(i);
            if (request.key().current() == key.current()) {
                heldRequests.remove(i);
                startHeldRequest(request, Asked.LET_IN);
                return;
            }
        }
    }

    /** The press this client sent as it waited under {@code key}, taken off as the server answers it, or null. */
    @Nullable
    private BufferedStart answeredSent(int handle, int key) {
        BufferedStart waiting = buffered;
        if (waiting != null && waiting.sentUnder(handle, key)) {
            buffered = null;
            return waiting;
        }
        BufferedStart ranOut = lapsed;
        if (ranOut != null && ranOut.sentUnder(handle, key)) {
            lapsed = null;
            return ranOut;
        }
        return null;
    }

    /** Whether a start is waiting for a window here, or a client's request is held for one — for the debugger and tests. */
    public boolean hasBufferedStart() {
        return buffered != null || !heldRequests.isEmpty();
    }

    /** The grant of the start waiting for a window here, or else of the first client request held, or -1. */
    public int bufferedStartHandle() {
        BufferedStart waiting = buffered;
        return waiting != null
                ? waiting.handle()
                : heldRequests.isEmpty() ? -1 : heldRequests.get(0).handle();
    }

    /**
     * Forgets what waits for a window, if anything — a body that is switched off, an input that should not carry over:
     * the start waiting here, the server told if it holds it too ({@link #letGo}); and the clients' requests held here,
     * each refused.
     */
    public void clearBufferedStart() {
        BufferedStart waiting = buffered;
        buffered = null;
        if (waiting != null) {
            letGo(waiting);
        }
        letGoOfLapsed();
        List<HeldRequest> held = List.copyOf(heldRequests);
        heldRequests.clear();
        if (tellsTheOtherSide()) {
            held.forEach(this::refuseHeldRequest);
        }
    }

    /**
     * Asked of a copy that does not run it — Unreal tells who hears refusals only when its networking failure tag is
     * set, and so does this; then with that tag alone, and of the class's instance, as Unreal hands its class default
     * object.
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
            EntityStudio.LOGGER.debug("[es] {} caught up to prediction key {} but is still predicting", run, key);
        }
    }

    /**
     * Starts the run — Unreal's {@code CallActivateAbility}: {@code PreActivate} (whether it may be cancelled,
     * the owned tags, who hears of starts, the block and cancel sets, the count) and then the body.
     */
    private void callActivateAbility(
            AbilitySpec spec, AbilityActivation activation, @Nullable GameplayEventData event) {
        int handle = spec.handle();
        activation.beginRun(event);
        AbilitySettings settings = spec.def().settings();
        // The count last, as Unreal's: owned tags, block and cancel sets, then `ActiveCount++` — "otherwise the
        // ability runs the risk of cancelling itself inadvertently before it completely activates". Until counted, a
        // cancel does not reach it, an End is refused (AbilityActivation.end) and a revoke waits (revokeAbility).
        // Blocks before cancels, as Unreal's ApplyAbilityBlockAndCancelTags.
        int run = activation.serial();
        spec.beginActivation();
        // The finally is load-bearing: what is applied here must not stay applied when the body throws, or the tag
        // stays for good and the grant can never be pressed again. The body's own exception still propagates to whoever
        // asked for the start (Thrown.first for by-tag and by-input); a start nobody asked for by a call is said where
        // it was made (triggeredThrew, remoteStartThrew, handlePendingActivations).
        boolean begun = false;
        // set up until its own start is over (doc 57: what waits for a window is not tried meanwhile — changeTags): a
        // run's own first steps — a parry taking its place in the queue, then playing — are its setting up too; tried
        // in between, a press waiting for the attack the parry cut found nothing playing and cut the parry
        boolean settingUp = true;
        runsChanging++;
        try {
            // it may be cancelled — told before anything goes on, as Unreal's
            handleChangeAbilityCanBeCanceled(activation, true);
            for (GameplayTag tag : settings.activationOwnedTags()) {
                // counted before it goes on: a throw from what the tag set off comes once the tag is on
                activation.heldOwnedTag();
                addLooseTag(tag, 1, activationOwnedTagState());
            }
            // who hears of starts, once its tags are on and before what it blocks and cancels
            activation.markToldActivated();
            notifyAbilityActivated(activation);
            // what it blocks — unless something told of its start already said it should not
            if (activation.isBlockingOtherAbilities()) {
                countBlocks(activation, true);
            }
            if (!settings.cancelAbilitiesWithTag().isEmpty()) {
                // the run starting is not among the runs yet, so its own cancel set cannot reach it
                cancelAbilitiesWithTags(settings.cancelAbilitiesWithTag(), null);
            }
            // not on a body that went or was switched off while it was being set up: nothing would end the run
            if (ability(handle) == spec && isActive()) {
                spec.addActive();
                activations.computeIfAbsent(handle, h -> new ArrayList<>(1)).add(activation);
                try {
                    activation.start();
                } finally {
                    runsChanging--;
                    settingUp = false;
                }
                begun = true;
            }
        } finally {
            if (settingUp) {
                runsChanging--;
            }
            spec.endActivation();
            // only this run's: a Per Actor instance that ended itself may already be running again
            if (!begun && activation.serial() == run) {
                activation.abandon();
            }
            if (!spec.isActivating() && spec.isRemovedOnceActivated()) {
                // a revoke made while it was being activated — Unreal's AbilityPendingRemoves as its ability list lock
                // is let go
                spec.setRemovedOnceActivated(false);
                removeGrant(spec);
            }
        }
    }

    /**
     * Whether the gates let it start — Unreal's {@code CanActivateAbility}, asked by name: no event, so nothing of an
     * instigator's or a target's.
     *
     * <p>Checking is not committing: the cost is looked at here and spent by {@code Commit Ability} inside the
     * graph, Unreal's split. An ability that never commits never pays.
     *
     * @see #canActivateAbility(int, GameplayTagContainer, GameplayTagContainer, GameplayTagContainer)
     */
    public boolean canActivateAbility(int handle) {
        return canActivateAbility(handle, null, null, null);
    }

    /**
     * The same, for an activation an event started: its instigator's and its target's tags are then asked about too —
     * Unreal's {@code CanActivateAbility} with {@code SourceTags} and {@code TargetTags}, which
     * {@code InternalTryActivateAbility} passes only with an event.
     *
     * @param event the event starting it, or null for an activation by name, which skips those two sets
     */
    public boolean canActivateAbility(int handle, @Nullable GameplayEventData event) {
        return canActivateAbility(
                handle, event == null ? null : event.instigatorTags(), event == null ? null : event.targetTags(), null);
    }

    /**
     * Whether the gates let it start, and what stopped it — Unreal's {@code CanActivateAbility}, in its order, stopping
     * at the first that says no:
     * <ol>
     *   <li>ours: not granted, or its ability system switched off or let go of ({@link #isKept});</li>
     *   <li>this copy may not run it ({@code ShouldActivateAbility});</li>
     *   <li>the user's activation is inhibited ({@link #getUserAbilityActivationInhibited});</li>
     *   <li>it is cooling down, then the body cannot pay — a Java ability's own {@code checkCooldown} /
     *       {@code checkCost} if it has them;</li>
     *   <li>its tags ({@link #doesAbilitySatisfyTagRequirements}) — every tag check made, blocked before missing;</li>
     *   <li>its input is blocked;</li>
     *   <li>and only when all of that passed, the ability's own answer ({@link GameplayAbility#canActivateAbility}, a
     *       graph's {@code Can Activate Ability} entry), adding
     *       {@link AbilitySystemSettings#activateFailCanActivateAbilityTag} when it says no.</li>
     * </ol>
     *
     * <p>Asked of the instance the grant keeps (Unreal's {@code AbilitySource}); what one asks of a Java ability
     * throws to the caller.
     *
     * @param sourceTags           what an event's instigator held, or null for an activation no event started
     * @param targetTags           the same of its target
     * @param optionalRelevantTags given what said no and why: the failure tags of {@link AbilitySystemSettings} that are
     *                             set, and the tags that did it — Unreal's {@code OptionalRelevantTags}
     */
    public boolean canActivateAbility(
            int handle,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer optionalRelevantTags) {
        AbilitySpec spec = ability(handle);
        return spec != null && refusal(spec, keptSource(spec), sourceTags, targetTags, optionalRelevantTags) == null;
    }

    /**
     * The same gate, as the reason — {@code null} when it would pass.
     *
     * <p>Not a second implementation: it is {@link #canActivateAbility}'s own pass, asked what it found first, so the
     * two cannot disagree.
     *
     * <p>The reason is for a person — the debugger's ability panel. It asks what the gate asks, the ability's own
     * answer too, as Unreal's {@code showdebug abilitysystem} asks its {@code CanActivateAbility}; something it asks
     * that throws is a reason too, said once.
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
            return refusal(
                    spec,
                    keptSource(spec),
                    event == null ? null : event.instigatorTags(),
                    event == null ? null : event.targetTags(),
                    null);
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "ability-gate-threw-" + threwAt(spec.def().id(), e),
                    e,
                    "whether '{}' may start could not be asked — what it asks threw",
                    spec.def().id());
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
    private String refusal(
            AbilitySpec spec,
            @Nullable AbilityActivation source,
            @Nullable GameplayTagContainer sourceTags,
            @Nullable GameplayTagContainer targetTags,
            @Nullable GameplayTagContainer relevant) {
        // not on a body switched off or gone, or being let go of (isKept): what it was running ends as it is
        // (onDisable), and a run begun on it would hold its tags and blocks with nothing left to end it. Ours, not
        // Unreal's, whose component switch does not touch abilities: switching off here is where a body is let go of
        if (!isKept()) {
            return "its ability system is switched off";
        }
        AbilitySettings settings = spec.def().settings();
        // Unreal's ShouldActivateAbility, asked first: a watcher's copy never runs anything, and a client does not run
        // what only the server may
        if (isSimulatedProxy()) {
            return "not this copy's to run";
        }
        if (!isAuthority() && settings.net().securityPolicy().refusesClientExecution()) {
            return "only the server runs it";
        }
        // Unreal's "Input is inhibited (UI is pulled up, ...)" — no tag of its own
        if (userAbilityActivationInhibited) {
            return "the user's ability activation is inhibited";
        }
        // ours (es-builtin-res sheet): a dead body starts nothing but its death
        if (hasTag(EsGameplayTags.STATE_DEAD) && !settings.assetTags().hasTag(EsGameplayTags.ABILITY_DEATH)) {
            addFailTag(relevant, AbilitySystemSettings.activateFailIsDeadTag);
            return "the body is dead";
        }
        // neither asked while the cheats say so, as in Unreal
        if (!AbilitySystemCheats.ignoreCooldowns) {
            boolean offCooldown = source != null
                    ? source.checkCooldown(relevant)
                    : checkCooldownTags(
                            cooldownTagsOf(
                                    cooldownGameplayEffectOf(spec), spec.def().settings()),
                            cooldownGameplayEffectOf(spec),
                            relevant);
            if (!offCooldown) {
                return "on cooldown";
            }
        }
        if (!AbilitySystemCheats.ignoreCosts) {
            boolean affordable = source != null
                    ? source.checkCost(relevant)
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
        // Unreal's IsAbilityInputBlocked, after the tags
        if (isAbilityInputBlocked(spec.inputId())) {
            return "its input is blocked";
        }
        // ours (doc 57): what it would cancel says when it may be — its montage's interruptible windows; a block by
        // another name, so it comes with the blocks, before the ability's own answer. Not asked of a start the server
        // let in, which this client follows (clientActivateSucceeded)
        if (gateAsked != Asked.LET_IN && outsideInterruptWindows(spec, interruptWindowSlack())) {
            addFailTag(relevant, AbilitySystemSettings.activateFailInterruptWindowTag);
            return OUTSIDE_INTERRUPT_WINDOWS;
        }
        // and last, only once everything built in passed, the ability's own answer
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
     * The instance that answers for a grant — Unreal's {@code AbilitySource}: a Per Actor grant's own, a Per Execution
     * one's kept for it (the class default object) — or null when there is none to ask, and what is built in answers.
     * Made here only for a graph with a question ({@link #questionSource}); a Java ability's is made, and told it was
     * given, as it is given or before a start ({@link #madeAsGiven}).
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
        } catch (Exception | LinkageError e) {
            couldNotMake(spec, e);
            return null;
        }
    }

    private boolean userAbilityActivationInhibited;

    /**
     * Whether the player may not start abilities right now.
     *
     * @implNote Unreal's {@code GetUserAbilityActivationInhibited}.
     */
    @ScriptCallable(pure = true)
    public boolean getUserAbilityActivationInhibited() {
        return userAbilityActivationInhibited;
    }

    /**
     * Stops the player starting abilities, or lets them again — for what the player's input may do, as while a menu
     * is pulled up. Every start on this copy is refused while it holds — by name, by tag, by input, by an event — and
     * nothing else is: a press told to a running ability, a commit, the server starting one for this player (each side
     * keeps its own, and it is never sent). Not for a silence or a stun: those are effects.
     *
     * <p>It works only on the copy that is steered here; anywhere else it does nothing. It is not counted: set twice
     * and cleared once, it is clear (setting it while already set logs a warning once).
     *
     * @param newInhibit whether to stop the player starting abilities
     * @implNote Unreal's {@code SetUserAbilityActivationInhibited}, "from an input perspective"; only where
     *           {@code IsLocallyControlled}.
     */
    @ScriptCallable
    public void setUserAbilityActivationInhibited(boolean newInhibit) {
        if (!isLocallyControlled()) {
            return;
        }
        if (newInhibit && userAbilityActivationInhibited) {
            WarnOnce.warn(
                    "ability-inhibited-twice-" + side(),
                    "the user's ability activation was inhibited while it already was; it is not counted, so the first "
                            + "lift lets every start through again");
        }
        userAbilityActivationInhibited = newInhibit;
    }

    // ---- cost and cooldown, built in: what a Java ability's own goes back to (doc 33 §35.28 I) ----

    /**
     * Whether the body could pay {@code cost} at {@code level} — Unreal's {@code CanApplyAttributeModifiers}; nothing
     * to pay is paid. As weak as Unreal's, on purpose: only additive modifiers are checked, and only against zero — a
     * cost that multiplies, or a custom magnitude, is applied on commit and clamped.
     *
     * <p>Given the numbers the ability hands it ({@code numbers}), as its application is: a cost that reads its amount
     * from a parameter is checked for that amount. Unreal's check makes a bare spec, and a Set By Caller cost reads 0
     * there and is always affordable — why Lyra-era projects check costs in their own objects.
     */
    private boolean canPay(@Nullable EffectDef cost, EffectEntry numbers, int level, EffectContext context) {
        if (cost == null) {
            return true;
        }
        EffectSpec spec = new EffectSpec(cost, level, context, attributes).captureSourceTags(ownedTags());
        numbers.giveTo(spec);
        for (EffectModifier modifier : cost.modifiers()) {
            if (modifier.op() != ModOp.ADD_BASE) {
                continue;
            }
            String id = modifier.attribute().id();
            if (attributes.current(id) + spec.magnitudeOf(modifier, attributes) < 0f) {
                if (!attributes.has(id)) {
                    // stamina and mana are sets a body is given or not: say why it can never pay
                    WarnOnce.warn(
                            "ability-cost-no-attribute-" + cost.id() + "/" + id,
                            "the cost '%s' spends '%s', which this body has no attribute set for — it can never "
                                    + "pay it",
                            cost.id(),
                            id);
                }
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
            WarnOnce.warn(
                    "ability-cost-missing-" + ref,
                    "an ability's cost names '%s', which is not an effect in the library — " + "it is treated as free",
                    ref);
        }
        return cost;
    }

    /**
     * The grant's cost effect — Unreal's {@code GetCostGameplayEffect}, built in: what its Cost names, or null for
     * none. What a Java ability's {@link GameplayAbility#getCostGameplayEffect} goes back to.
     */
    @Nullable
    public EffectDef costGameplayEffectOf(AbilitySpec spec) {
        AbilitySettings settings = spec.def().settings();
        return settings.hasCost() ? resolveCost(settings.costEffect()) : null;
    }

    /** The grant's cooldown effect — Unreal's {@code GetCooldownGameplayEffect}, built in. */
    @Nullable
    public EffectDef cooldownGameplayEffectOf(AbilitySpec spec) {
        AbilitySettings settings = spec.def().settings();
        return settings.hasCooldown() ? resolveEffect(settings.cooldownEffectRef()) : null;
    }

    /**
     * What a grant cools down by: what its cooldown effect grants, and the ability's own cooldown tags beside it
     * ({@link AbilitySettings#cooldownTags}) — Unreal's {@code GetCooldownTags} as a project overrides it to share one
     * cooldown effect; null for no cooldown effect.
     */
    @Nullable
    public static GameplayTagContainer cooldownTagsOf(@Nullable EffectDef cooldown, AbilitySettings settings) {
        return cooldownTagsOf(cooldown, settings.cooldownTags());
    }

    /** The same for a combo move, or anything else with cooldown tags of its own beside the effect. */
    @Nullable
    public static GameplayTagContainer cooldownTagsOf(@Nullable EffectDef cooldown, GameplayTagContainer own) {
        GameplayTagContainer tags = cooldownTagsOf(cooldown);
        if (tags != null) {
            tags.addAll(own);
        }
        return tags;
    }

    /**
     * What a cooldown effect grants — Unreal's {@code GetCooldownTags}, built in: the tags its Grant Tags To Target
     * components grant, which is what makes an effect a cooldown; null for no effect.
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
     * Whether it is off cooldown — Unreal's {@code CheckCooldown}, built in: cooling down while the body holds any of
     * {@code cooldownTags}. A cooldown effect that grants no tag is never "on" — said once, as Unreal's
     * {@code WarnCooldownEffectWithoutTags} does.
     *
     * @param cooldownEffect the effect they came from, for that warning
     */
    public boolean checkCooldownTags(
            @Nullable GameplayTagContainer cooldownTags,
            @Nullable EffectDef cooldownEffect,
            @Nullable GameplayTagContainer optionalRelevantTags) {
        if (cooldownTags == null) {
            return true;
        }
        if (cooldownTags.isEmpty()) {
            if (cooldownEffect != null) {
                WarnOnce.warn(
                        "ability-cooldown-no-tags-" + cooldownEffect.id(),
                        "the cooldown effect '{}' grants no tags and none were given beside it, so nothing is ever "
                                + "cooling down by it — give the ability a Cooldown Tag (Cooldown Seconds alone does not "
                                + "cool it down), or the effect a Grant Tags To Target component",
                        cooldownEffect.id());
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
     * Whether the body could pay — Unreal's {@code CheckCost}, built in: {@code cost} and the grant's Additional Costs,
     * at its level; a body that cannot gives {@link AbilitySystemSettings#activateFailCostTag} alone, as Unreal's names
     * no attribute.
     */
    public boolean checkCostEffects(
            AbilitySpec spec, @Nullable EffectDef cost, @Nullable GameplayTagContainer optionalRelevantTags) {
        // from the ability's own context, as Unreal's CheckCost asks, with the numbers its Cost rows hand the effects
        // (canPay) — and no tags of the ability, no Edit Spec Values
        EffectContext context = abilityEffectContext(spec);
        AbilitySettings settings = spec.def().settings();
        boolean affordable = canPay(cost, settings.cost(), spec.level(), context);
        for (EffectEntry extra : settings.additionalCosts()) {
            if (affordable && !extra.isEmpty()) {
                affordable = canPay(resolveCost(extra.effect()), extra, spec.level(), context);
            }
        }
        if (!affordable) {
            addFailTag(optionalRelevantTags, AbilitySystemSettings.activateFailCostTag);
        }
        return affordable;
    }

    /**
     * Whether the body could pay {@code cost} for the grant — checked as the grant's own Cost is
     * ({@link #checkCostEffects}): at its level, from its context, with the numbers {@code cost} hands the effect. A combo
     * move's cost is asked this way. Nothing to pay is paid; the cheats are the caller's to ask.
     */
    public boolean canPayCost(AbilitySpec grant, EffectEntry cost) {
        return cost.isEmpty() || canPay(resolveCost(cost.effect()), cost, grant.level(), abilityEffectContext(grant));
    }

    /**
     * Unreal's {@code ApplyCooldown}, built in: {@code cooldown}, at the grant's level, put on by the run as its own
     * effect ({@link AbilityActivation#applyGameplayEffectToOwner}) — its context names the ability, and the ability's
     * Edit Spec Values goes through it.
     */
    public void applyCooldownEffect(AbilityActivation run, @Nullable EffectDef cooldown) {
        if (cooldown == null) {
            return;
        }
        AbilitySettings settings = run.spec().def().settings();
        run.applyGameplayEffectToOwner(
                cooldown,
                run.level(),
                1,
                spec -> fillCooldown(spec, settings.cooldownSeconds(), settings.cooldownTags()));
    }

    /**
     * An ability's or a combo move's own seconds and tags into the one shared cooldown effect, as a project's
     * {@code ApplyCooldown} override does: the seconds as its {@code data.duration}, the tags granted with it.
     */
    public static void fillCooldown(EffectSpec spec, float seconds, GameplayTagContainer tags) {
        if (seconds > 0f) {
            spec.setByCaller(EsGameplayTags.DATA_DURATION, seconds);
        }
        spec.addDynamicGrantedTags(tags);
    }

    /**
     * Unreal's {@code ApplyCost}, built in: {@code cost}, then the grant's Additional Costs, each put on by the run as
     * its cooldown is.
     */
    public void applyCostEffects(AbilityActivation run, @Nullable EffectDef cost) {
        AbilitySettings settings = run.spec().def().settings();
        if (cost != null) {
            // the numbers the ability's Cost row hands it — its amount
            run.applyGameplayEffectToOwner(cost, run.level(), 1, settings.cost()::giveTo);
        }
        for (EffectEntry entry : settings.additionalCosts()) {
            EffectDef extra = entry.isEmpty() ? null : resolveEffect(entry.effect());
            if (extra != null) {
                run.applyGameplayEffectToOwner(extra, run.level(), 1, entry::giveTo);
            }
        }
    }

    /**
     * Starts the cooldown and spends the cost — Unreal's {@code CommitAbility} of a run: {@code CommitCheck} (grant
     * still here, off cooldown, can pay; not the tags nor Can Activate again), then {@code CommitExecute} (cooldown,
     * then cost), the run's own {@code On Commit Execute}, and whoever hears commits ({@link #onAbilityCommitted}).
     * With the cheats ({@link AbilitySystemCheats}) the check skips what they ignore, and both are applied all the
     * same.
     *
     * @return false when the check failed, in which case nothing was applied — the ability is expected to end itself,
     *         as Unreal's is
     */
    public boolean commitAbility(AbilityActivation run) {
        AbilitySpec spec = run.spec();
        if (ability(spec.handle()) != spec
                || (!AbilitySystemCheats.ignoreCooldowns && !run.checkCooldown(null))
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
     * Spends the cost, alone — Unreal's {@code K2_CommitAbilityCost}: the last check that the body can pay, then the
     * cost — "the mana goes when the blow lands".
     *
     * <p>{@code broadcastCommitEvent} tells the committed listeners before the check, so they hear it even when the
     * body could not pay — Unreal's order. With the cheats ignoring costs it goes through paying nothing.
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
     * Starts the cooldown, alone — Unreal's {@code K2_CommitAbilityCooldown}; {@code force} starts it even when one is
     * already running. Listeners are told first, as for the cost. With the cheats ignoring cooldowns it goes through
     * starting none.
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
     * Unreal's {@code K2_CheckAbilityCost}, of a grant: whether the body could pay right now — or the cheats ignore
     * costs.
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
     * Unreal's {@code K2_CheckAbilityCooldown}, of a grant: true when it is not cooling down — or the cheats ignore
     * cooldowns.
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
        return instance != null
                ? instance.checkCooldown(null)
                : checkCooldownTags(cooldownTagsOf(cooldown, spec.def().settings()), cooldown, null);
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
        } catch (Exception | LinkageError e) {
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
     * How long this ability's cooldown has left — Unreal's {@code GetCooldownTimeRemainingAndDuration}: of the effects
     * matching any of its cooldown tags, the one with the most time left. On a client it reads its copies and its own
     * predictions, so a cooldown bar moves as the ability commits.
     */
    public EffectTime cooldownTimeRemaining(int handle) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            return EffectTime.NONE;
        }
        AbilityActivation instance = instanceFor(spec);
        return cooldownTimeRemaining(
                instance != null
                        ? instance.getCooldownTags()
                        : cooldownTagsOf(
                                cooldownGameplayEffectOf(spec), spec.def().settings()));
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
     * application was given ({@code GetAllAssetTags} + {@code GetAllGrantedTags}).
     */
    private static GameplayTagContainer owningTags(ActiveEffect effect) {
        GameplayTagContainer owning = new GameplayTagContainer();
        owning.addAll(effect.spec().allAssetTags());
        owning.addAll(effect.spec().allGrantedTags());
        return owning;
    }

    // ---- who hears what abilities do on this body (doc 33 §35.28 G) ----
    //
    // Unreal's native multicast delegates on the component, none of which a Blueprint can bind — a graph hears two
    // through Wait Ability Activate and Wait For New Ability Commit. Each told by tellEach.

    private final List<Consumer<AbilityActivation>> activatedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityActivation>> committedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityActivation>> endedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityEndedData>> endedWithDataListeners = new ArrayList<>(0);
    private final List<Consumer<AbilityFailed>> failedListeners = new ArrayList<>(0);
    private final List<Consumer<AbilitySpec>> specDirtiedListeners = new ArrayList<>(0);
    private final List<CanBeCanceledListener> canBeCanceledListeners = new ArrayList<>(0);

    /**
     * A run ended — Unreal's {@code FAbilityEndedData}.
     *
     * @param abilityThatEnded     the run
     * @param abilitySpecHandle    its grant
     * @param replicateEndAbility  whether its end was told to the other side — always false from the ability system, as
     *                             Unreal's {@code NotifyAbilityEnded} passes it; a run's own
     *                             {@link AbilityActivation#onGameplayAbilityEndedWithData} has the real answer
     * @param wasCancelled         whether it was cancelled rather than ended
     */
    public record AbilityEndedData(
            AbilityActivation abilityThatEnded,
            int abilitySpecHandle,
            boolean replicateEndAbility,
            boolean wasCancelled) {}

    /**
     * An activation that was refused — what Unreal's {@code AbilityFailedCallbacks} hand over: the ability and why.
     *
     * @param spec          the grant that was refused
     * @param ability       the instance that answered for it (Unreal's {@code AbilitySource}), or null when none has been
     *                      made for the grant, where Unreal hands over its class default object
     * @param failureReason the failure tags of {@link AbilitySystemSettings} that are set, and the tags that refused it —
     *                      empty when none of those is set, or when the event it was asked about was turned down
     */
    public record AbilityFailed(
            AbilitySpec spec, @Nullable AbilityActivation ability, GameplayTagContainer failureReason) {}

    /** Told that a run may now be cancelled, or may not — see {@link #onAbilityCanBeCanceledChanged}. */
    @FunctionalInterface
    public interface CanBeCanceledListener {
        void changed(GameplayTagContainer abilityTags, AbilityActivation requestingAbility, boolean canBeCanceled);
    }

    /** Adds {@code listener} and hands back what takes that one out again — by identity, as it is told. */
    private static <T> Subscription listen(List<T> listeners, T listener) {
        listeners.add(listener);
        return Subscription.once(() -> takeOut(listeners, listener));
    }

    /**
     * Hears every run that starts on this body — Unreal's {@code AbilityActivatedCallbacks}, told by
     * {@code NotifyAbilityActivated} from {@code PreActivate}: once its owned tags are on, before what it blocks and
     * cancels and before its body runs; on every copy that runs it, predictions included.
     */
    public Subscription onAbilityActivated(Consumer<AbilityActivation> listener) {
        return listen(activatedListeners, listener);
    }

    /**
     * Hears every commit on this body — Unreal's {@code AbilityCommittedCallbacks}, broadcast by
     * {@code NotifyAbilityCommit}: a whole {@link #commitAbility}, or a partial one that asked to be told (before it
     * checks, so even when the body could not pay).
     */
    public Subscription onAbilityCommitted(Consumer<AbilityActivation> listener) {
        return listen(committedListeners, listener);
    }

    /**
     * Hears every run that ends on this body — Unreal's {@code AbilityEndedCallbacks}, told by {@code NotifyAbilityEnded}:
     * last of its end. Not a run whose grant was taken away from inside its end, nor one never told it was activated.
     */
    public Subscription onAbilityEnded(Consumer<AbilityActivation> listener) {
        return listen(endedListeners, listener);
    }

    /** The same, with whether it was cancelled — Unreal's {@code OnAbilityEnded}, told right after. */
    public Subscription onAbilityEndedWithData(Consumer<AbilityEndedData> listener) {
        return listen(endedWithDataListeners, listener);
    }

    /**
     * Hears every refused activation Unreal tells of — its {@code AbilityFailedCallbacks}, by {@code NotifyAbilityFailed}
     * — see {@link #internalTryActivateAbility}. Told where it was refused: a client whose request the server refuses
     * hears only that the run it predicted is over.
     */
    public Subscription onAbilityFailed(Consumer<AbilityFailed> listener) {
        return listen(failedListeners, listener);
    }

    /**
     * Hears a grant change on the authority — Unreal's {@code AbilitySpecDirtiedCallbacks}, told by
     * {@code MarkAbilitySpecDirty} on the authority alone.
     */
    public Subscription onAbilitySpecDirtied(Consumer<AbilitySpec> listener) {
        return listen(specDirtiedListeners, listener);
    }

    /**
     * Hears a run become cancellable or not — Unreal's {@code HandleChangeAbilityCanBeCanceled}, an empty virtual a
     * project overrides, as a listener.
     */
    public Subscription onAbilityCanBeCanceledChanged(CanBeCanceledListener listener) {
        return listen(canBeCanceledListeners, listener);
    }

    private void notifyAbilityCommit(AbilityActivation ability) {
        tellEach(
                "the commit of '" + ability.spec().def().id() + "'",
                committedListeners,
                listener -> listener.accept(ability));
    }

    /** Unreal's {@code NotifyAbilityActivated}. */
    void notifyAbilityActivated(AbilityActivation ability) {
        tellEach(
                "the start of '" + ability.spec().def().id() + "'",
                activatedListeners,
                listener -> listener.accept(ability));
    }

    /**
     * Unreal's {@code NotifyAbilityFailed}: every listener told the grant, the instance that answered for it and why.
     */
    public void notifyAbilityFailed(
            AbilitySpec spec, @Nullable AbilityActivation ability, GameplayTagContainer failureReason) {
        AbilityFailed failed =
                new AbilityFailed(spec, ability, failureReason.copy().immutable());
        tellEach("the refusal of '" + spec.def().id() + "'", failedListeners, listener -> listener.accept(failed));
    }

    /**
     * A grant changed — Unreal's {@code MarkAbilitySpecDirty}: call after changing it in place, so its owner's client is
     * sent it again and {@link #onAbilitySpecDirtied} hears.
     */
    public void markAbilitySpecDirty(AbilitySpec spec) {
        if (isAuthority()) {
            markStateDirty();
            tellEach("a change to '" + spec.def().id() + "'", specDirtiedListeners, listener -> listener.accept(spec));
        }
    }

    /**
     * A run's Block Abilities With Tag counted on, or off — as it is set up, as its
     * {@code Set Should Block Other Abilities} changes, and as it ends ({@link #finish}). Only what the run counted is
     * ever taken off.
     */
    void countBlocks(AbilityActivation run, boolean block) {
        if (block ? run.putBlocksOn() : run.takeBlocks()) {
            abilityBlockedTags.updateCounts(run.spec().def().settings().blockAbilitiesWithTag(), block ? 1 : -1);
        }
    }

    /** Unreal's {@code HandleChangeAbilityCanBeCanceled}, as {@link #onAbilityCanBeCanceledChanged} hears it. */
    void handleChangeAbilityCanBeCanceled(AbilityActivation ability, boolean canBeCanceled) {
        GameplayTagContainer tags = ability.spec().def().settings().assetTags();
        tellEach(
                "'" + ability.spec().def().id() + "' becoming " + (canBeCanceled ? "cancellable" : "uncancellable"),
                canBeCanceledListeners,
                listener -> listener.changed(tags, ability, canBeCanceled));
    }

    /**
     * Cancels every running ability whose asset tags match — Unreal's {@code CancelAbilities(WithTags)}: each run that
     * may be cancelled ({@link AbilityActivation#canBeCanceled}); one that may not runs on.
     *
     * @return how many runs were cancelled
     */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags) {
        return cancelAbilitiesWithTags(tags, null);
    }

    /**
     * The same, sparing {@code except} — Unreal's {@code Ignore}, one instance. A run still being set up is never among
     * those cancelled: it is not counted yet ({@link #callActivateAbility}).
     */
    public int cancelAbilitiesWithTags(GameplayTagContainer tags, @Nullable AbilityActivation except) {
        return tags == null || tags.isEmpty() ? 0 : cancelAbilities(tags, null, except);
    }

    /**
     * Cancels every run of a grant that may be cancelled — Unreal's {@code CancelAbilityHandle}.
     *
     * @return how many runs were cancelled
     */
    public int cancelAbilityHandle(int handle) {
        AbilitySpec spec = ability(handle);
        return spec == null ? 0 : cancelAbilitySpec(spec, null);
    }

    /**
     * Cancels every grant of {@code ability} — Unreal's {@code CancelAbility(UGameplayAbility*)}: each run of each that
     * may be cancelled, each grant marked as changed.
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
     * Cancels every running grant whose asset tags match — Unreal's {@code CancelAbilities}: with {@code withTags} null
     * every one, else those with any of them; with {@code withoutTags} null none spared, else those with any of those
     * spared. An empty container is not null: {@code withTags} empty cancels nothing, as Unreal's {@code HasAny} of
     * nothing is false.
     *
     * @param ignore a run spared — Unreal's {@code Ignore}
     * @return how many runs were cancelled
     */
    public int cancelAbilities(
            @Nullable GameplayTagContainer withTags,
            @Nullable GameplayTagContainer withoutTags,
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
     * Cancels every running grant — Unreal's {@code CancelAllAbilities}.
     *
     * @param ignore a run spared
     * @return how many runs were cancelled
     */
    public int cancelAllAbilities(@Nullable AbilityActivation ignore) {
        return cancelAbilities(null, null, ignore);
    }

    /**
     * Stops abilities carrying these tags from starting, counted — Unreal's {@code BlockAbilitiesWithTags}: taken off by
     * as many {@link #unBlockAbilitiesWithTags}. Counted beside what running abilities block, which every gate asks
     * with it ({@link #areAbilityTagsBlocked}).
     */
    public void blockAbilitiesWithTags(GameplayTagContainer tags) {
        if (tags != null) {
            abilityBlockedTags.updateCounts(tags, 1);
        }
    }

    /** Takes one of {@link #blockAbilitiesWithTags}'s counts back — Unreal's {@code UnBlockAbilitiesWithTags}. */
    public void unBlockAbilitiesWithTags(GameplayTagContainer tags) {
        if (tags != null) {
            abilityBlockedTags.updateCounts(tags, -1);
        }
    }

    /**
     * When an ability last started here, in seconds of the world's time — Unreal's {@code GetAbilityLastActivatedTime},
     * set as {@code InternalTryActivateAbility} succeeds; 0 before any has.
     */
    public float getAbilityLastActivatedTime() {
        return abilityLastActivatedTime;
    }

    /** See {@link #getAbilityLastActivatedTime}. */
    private float abilityLastActivatedTime;

    /**
     * The first grant of {@code ability} — Unreal's {@code FindAbilitySpecFromClass}, or null.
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

    /** The first grant answering to {@code inputId} — Unreal's {@code FindAbilitySpecFromInputID}; null for none. */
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

    /** Every grant answering to {@code inputId} — Unreal's {@code FindAllAbilitySpecsFromInputID}. */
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

    /** Every grant answering to the input tag {@code inputTag} — what a press of it reaches. */
    public List<AbilitySpec> findAllAbilitySpecsFromInputTag(@Nullable GameplayTag inputTag) {
        List<AbilitySpec> found = new ArrayList<>(1);
        if (inputTag != null && !inputTag.isNone()) {
            for (AbilitySpec spec : abilities) {
                if (answersTo(spec, inputTag)) {
                    found.add(spec);
                }
            }
        }
        return found;
    }

    /**
     * Whether a grant an event sent as {@code tag} would start could start now — Unreal's
     * {@code HasActivatableTriggeredAbility}: one whose ability's own triggers name the tag exactly, whatever their
     * source, and whose Can Activate passes. As Unreal's, the grant's own triggers are not looked at.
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
     * {@code FindActiveGameplayEffectHandle(FGameplayAbilitySpecHandle)}: the one whose grants include it
     * ({@link ActiveEffect#grantedAbilityHandles}), which a client's copy is told too. On a client the handle is its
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
     * {@code GetCurrentStackCount(FGameplayAbilitySpecHandle)}.
     */
    public int getCurrentStackCount(int abilityHandle) {
        ActiveEffect effect = effects.byHandle(findActiveGameplayEffectHandle(abilityHandle));
        return effect == null ? 0 : effect.stacks();
    }

    /**
     * Unreal's {@code CancelAbilitySpec}: every run of the grant but {@code except} asked to cancel
     * ({@link AbilityActivation#cancel}, which one that may not be cancelled refuses), and the grant marked as changed
     * whatever was cancelled.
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
     * With {@code cancelled}, every run ends as cancelled without being asked whether it may be — as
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
     * Lets go of a run, gives back what it was holding, and marks the grant ready again when it was the last — Unreal's
     * {@code NotifyAbilityEnded} with the tag and block half of {@code EndAbility} before it, in that order: its owned
     * tags, whether it may be cancelled, its blocks; then it no longer counts as running, and who hears of ends is told.
     * Once per run ({@link AbilityActivation#takeFinish}). The owned tags come off here, where they were put on: a run
     * whose start threw never reaches its own end.
     *
     * <p>Off the run's own grant, not the one found by its handle now: a grant revoked from inside the run's end has
     * gone, and a new one may carry the same handle on a client. Such a run's end is told to nobody, as Unreal's
     * {@code NotifyAbilityEnded} finds no spec and returns.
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
        // let go of until uncounted (doc 57: what waits for a window is not tried meanwhile — changeTags)
        runsChanging++;
        try {
            // only those it put on (callActivateAbility), and as one change, Unreal's RemoveLooseGameplayTags in
            // EndAbility: told once all are off
            changeTags(() -> {
                int held = run.ownedTagsHeld();
                for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {
                    if (held-- <= 0) {
                        break;
                    }
                    removeLooseTag(tag, 1, activationOwnedTagState());
                }
            });
            // Unreal's "If we're still cancelable, cancel it now"
            if (run.canBeCanceled()) {
                handleChangeAbilityCanBeCanceled(run, false);
            }
            // "If we're still blocking other abilities, cancel now": what this run counted, uncounted
            countBlocks(run, false);
            // "If AnimatingAbility ended, clear the pointer" — after its tasks have gone, as in Unreal, and whether or
            // not its grant is still here (Unreal's returns before this when the spec is gone)
            clearAnimatingAbility(run);
            if (counted) {
                spec.removeActive();
            }
        } finally {
            runsChanging--;
        }
        boolean granted = ability(spec.handle()) == spec;
        if (granted && run.toldActivated()) {
            // Unreal's AbilityEndedCallbacks then OnAbilityEnded — for every run they were told began, so each start
            // they heard of has its end
            tellEach("the end of '" + spec.def().id() + "'", endedListeners, listener -> listener.accept(run));
            AbilityEndedData data = new AbilityEndedData(run, spec.handle(), false, run.wasCancelled());
            tellEach("the end of '" + spec.def().id() + "'", endedWithDataListeners, listener -> listener.accept(data));
        }
        // a grant that was to go once nothing of it runs goes now; any other is marked changed, as Unreal's — asked
        // again, as a listener may have taken it away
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
     * them all). Unreal's {@code Instances.Last()} where it needs one.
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
     * What stands for a grant's ability where Unreal hands over its class default object —
     * {@code GetGameplayAbilityFromSpecHandle} without a primary instance: the instance the grant keeps for questions,
     * made now when it has none and kept from then on, so it is the same one each time it is asked for — a Java Per
     * Execution grant's told it was given as it is made, as a start would make it ({@link #madeAsGiven}). It never runs.
     * Null for a grant this body has not got, or whose ability cannot be made.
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
        } catch (Exception | LinkageError e) {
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
     * The runs' ticking tasks, ticked — Unreal's ability system ticking as the tasks component it is, on both sides. The
     * runs holding one are gathered first: a tick may end a run or start another.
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
     * The instance a Per Execution grant is asked its questions on — Unreal's class default object: kept once made, and
     * only for a graph with a {@code Should Respond To Event} or {@code Can Activate Ability} entry; null otherwise,
     * found out once. A Java grant's is made, and told it was given, before a start asks anything
     * ({@link #madeAsGiven}).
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
    private final Set<Integer> askingNothing = new HashSet<>(0);

    /**
     * Said out loud and refused rather than "activated" with nothing to run — success that does nothing would look
     * exactly like a working ability whose effect did not apply.
     */
    private static void warnNothingToRun(AbilitySpec spec) {
        WarnOnce.warn(
                "ability-no-entry-" + spec.def().id(),
                "the ability '{}' has no Activate Ability entry in its graph, so there is "
                        + "nothing to run — open the asset and add one",
                spec.def().id());
    }

    /**
     * What a grant is told things on, and a Per Actor grant runs on — Unreal's {@code AbilitySource}: a Per Actor
     * grant's own instance, or a Per Execution grant's kept one (Unreal's CDO). Made when first wanted and told it was
     * given ({@link #tellGiven}); null for an ability with nothing to run. What making it throws goes to the caller.
     */
    @Nullable
    private AbilityActivation abilitySource(AbilitySpec spec) {
        Map<Integer, AbilityActivation> kept =
                spec.def().settings().net().instancedPerActor() ? primaryInstances : defaultInstances;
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
     * The montage this body's abilities last played — Unreal's {@code FGameplayAbilityLocalAnimMontage}: which montage,
     * on which animation blueprint. Never cleared, as Unreal's {@code AnimMontage} is not: {@link #getCurrentMontage}
     * answers for it only while it is active.
     *
     * @param blueprint what it plays on; null on a copy the server told of it, which looks for it ({@link #current})
     * @param montage   the montage; null on a copy told of it, which resolves it when asked
     * @param ref       the montage as the library names it — what the server's records and a client's requests name it by
     */
    private record LocalAnimMontage(
            @Nullable AnimationBlueprintComponent blueprint, @Nullable Montage montage, String ref) {}

    /** What the current-montage calls act on: the current montage and the player it plays on. */
    private record Current(MontagePlayer player, Montage montage, String ref) {}

    @Nullable
    private LocalAnimMontage localAnimMontage;
    /** Unreal's {@code LocalAnimMontageInfo.AnimatingAbility}: the instance whose montage the current one is. */
    @Nullable
    private AbilityActivation animatingAbility;

    static final String SERVER_CURRENT_MONTAGE_SET_NEXT_SECTION_NAME = "server_current_montage_set_next_section_name";
    static final String SERVER_CURRENT_MONTAGE_JUMP_TO_SECTION_NAME = "server_current_montage_jump_to_section_name";
    static final String SERVER_CURRENT_MONTAGE_SET_PLAY_RATE = "server_current_montage_set_play_rate";

    /**
     * Plays a montage for an ability — Unreal's {@code PlayMontage}: on this body's animation blueprint, under the
     * prediction key the run's two copies share, and taken back if the server refuses the run. Once it plays it is the
     * current montage, and {@code animatingAbility} the animating one.
     *
     * <p>Started at its starting section, where Unreal plays it and then jumps there: a root-motion move is anchored
     * where a play starts (doc 24).
     *
     * @param animatingAbility the instance playing it; null plays it as nobody's
     * @param montage          the montage, as the library names it
     * @param playRate         how fast
     * @param startSectionName the section to start at; empty for {@code startTimeSeconds}
     * @param startTimeSeconds where to start, in seconds
     * @return the montage's length, or -1 when nothing played — Unreal's {@code Duration}
     */
    public float playMontage(
            @Nullable AbilityActivation animatingAbility,
            String montage,
            float playRate,
            @Nullable String startSectionName,
            float startTimeSeconds) {
        MontagePlays.Played played = playMontage(
                animatingAbility,
                MontagePlays.blueprintOf(owner()),
                montage,
                playRate,
                startSectionName,
                startTimeSeconds,
                true,
                0,
                RootMotionMix.DEFAULT,
                "Play Montage");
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
    public MontagePlays.Played playMontage(
            @Nullable AbilityActivation animatingAbility,
            @Nullable AnimationBlueprintComponent blueprint,
            @Nullable String montage,
            float playRate,
            @Nullable String startSectionName,
            float startTimeSeconds,
            boolean stopAllMontages,
            int predictionKey,
            RootMotionMix mix,
            String what) {
        ESObject object = owner();
        MontagePlays.Played played = MontagePlays.play(
                object == null ? null : object.tree(),
                animatingAbility,
                !isAuthority() && isLocallyControlled(),
                object == null ? "?" : object.name(),
                blueprint,
                montage,
                playRate,
                startTimeSeconds,
                startSectionName,
                stopAllMontages,
                predictionKey,
                mix,
                what);
        MontagePlayer player = played.player();
        MontageInstance instance = player == null || !played.played() ? null : player.instance(played.instanceId());
        if (instance == null || blueprint == null) {
            return played;
        }
        // Unreal says the ability that was animating "will have already gotten the 'interrupted' callback", unless its
        // montage events are queued just then. Ours always queue it to the next advance, so that ability hears it after
        // this one is recorded — see PlayMontageAndWaitTask.onBlendingOut (doc 33 §35.33)
        localAnimMontage = new LocalAnimMontage(blueprint, instance.montage(), instance.assetRef());
        this.animatingAbility = animatingAbility;
        if (animatingAbility != null) {
            animatingAbility.setCurrentMontage(instance.assetRef(), instance);
        }
        markStateDirty(); // what a watcher is told is current (writeCurrentMontage)
        return played;
    }

    /**
     * Plays a clip as a montage for an ability — Unreal's {@code PlaySlotAnimationAsDynamicMontage}: the montage made
     * of it ({@link DynamicMontage}), played as {@link #playMontage} plays one; every watching copy makes the same
     * montage of its own copy of the clip.
     *
     * @param animAsset the clip, as the library names it
     * @param slotName  the slot it plays on; one must be named, as Unreal's
     * @return the montage's reference — what the current-montage calls and {@link #stopMontageIfCurrent} name it by; null
     *         when it could not be made, or did not play (Unreal hands back the montage it made whether or not it
     *         played)
     */
    @Nullable
    public String playSlotAnimationAsDynamicMontage(
            @Nullable AbilityActivation animatingAbility,
            @Nullable String animAsset,
            @Nullable String slotName,
            float blendInTime,
            float blendOutTime,
            float playRate,
            float startTimeSeconds) {
        return playSlotAnimationAsDynamicMontageWithFractionalLoops(
                animatingAbility, animAsset, slotName, blendInTime, blendOutTime, playRate, startTimeSeconds, 1f);
    }

    /**
     * The same, the clip played {@code playCount} times, a fraction of it included — Unreal's
     * {@code PlaySlotAnimationAsDynamicMontage_WithFractionalLoops}.
     */
    @Nullable
    public String playSlotAnimationAsDynamicMontageWithFractionalLoops(
            @Nullable AbilityActivation animatingAbility,
            @Nullable String animAsset,
            @Nullable String slotName,
            float blendInTime,
            float blendOutTime,
            float playRate,
            float startTimeSeconds,
            float playCount) {
        DynamicMontage recipe = new DynamicMontage(animAsset, slotName, blendInTime, blendOutTime, playCount);
        MontagePlays.Played played = playDynamicMontage(
                animatingAbility, recipe, playRate, startTimeSeconds, "Play Slot Animation As Dynamic Montage");
        return played.played() ? recipe.ref() : null;
    }

    /**
     * {@link #playSlotAnimationAsDynamicMontageWithFractionalLoops} answering with the play itself — what a task listens
     * to. A recipe no montage can be made of is said once and plays nothing, as Unreal says why it makes none.
     *
     * @param what the caller's name, for what is said
     */
    public MontagePlays.Played playDynamicMontage(
            @Nullable AbilityActivation animatingAbility,
            DynamicMontage recipe,
            float playRate,
            float startTimeSeconds,
            String what) {
        String problem = recipe.problem();
        if (problem != null) {
            WarnOnce.warn(
                    "dynamic-montage-invalid:" + what + ":" + recipe.ref(),
                    "{} makes no montage of '{}': {}",
                    what,
                    recipe.clip(),
                    problem);
            return MontagePlays.Played.NONE;
        }
        return playMontage(
                animatingAbility,
                MontagePlays.blueprintOf(owner()),
                recipe.ref(),
                playRate,
                null,
                startTimeSeconds,
                true,
                0,
                RootMotionMix.DEFAULT,
                what);
    }

    /**
     * Stops the current montage — Unreal's {@code CurrentMontageStop}: its active play, over its own blend-out unless
     * {@code overrideBlendOutTime} is zero or more. Only here: Unreal sends no request for a stop.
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
     * Stops the current montage if it is {@code montage} — Unreal's {@code StopMontageIfCurrent}.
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
     * Lets go of {@code ability} as the animating ability, if it still is — Unreal's {@code ClearAnimatingAbility}: its
     * own current montage goes with it. The montage plays on.
     */
    public void clearAnimatingAbility(@Nullable AbilityActivation ability) {
        if (ability != null && animatingAbility == ability) {
            ability.setCurrentMontage(null);
            animatingAbility = null;
        }
    }

    /**
     * Jumps the current montage to a section — Unreal's {@code CurrentMontageJumpToSection}: here, and asked of the
     * server from a client. The client that steers the body jumps ahead of the server it asks, and the server's older
     * records do not pull it back ({@code MontageInstance.isSectionPredicted}).
     *
     * <p>Ours: a client with no active play of it neither jumps nor asks ({@link #asksWithNothingHere}).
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
     * {@code CurrentMontageSetNextSectionName}: here, and asked of the server from a client, with where this copy's
     * playhead is (the server moves there if it is in another section). A next section the montage has not got unlinks,
     * as Unreal's does.
     *
     * <p>Ours: the steering client asks under a prediction key of its own, and holds the link against the server's
     * older records until that key is answered (doc 33 §35.31 F) — Unreal's owner never applies the records. A client
     * with no active play neither relinks nor asks ({@link #asksWithNothingHere}).
     *
     * <p>An ability that runs on both sides relinks on both; a server that has already crossed into the relinked
     * section is moved back to the client's position and replays its end — Unreal's own way.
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
            PredictionKeyDelegates.reject(key.current()); // nobody will answer it: let the link go back to the records
        }
    }

    /**
     * The section the current montage plays after the one it is in — Unreal's {@code CurrentMontageGetNextSectionName};
     * empty when it is not active, or nothing follows.
     */
    public String currentMontageGetNextSectionName() {
        MontageInstance active = activeCurrentMontage();
        return active == null
                ? ""
                : active.montage().sectionName(active.nextSectionIndex(active.currentSectionIndex()));
    }

    /**
     * Changes how fast the current montage plays — Unreal's {@code CurrentMontageSetPlayRate}: here, and asked of the
     * server from a client. Held the way {@link #currentMontageSetNextSectionName} holds a link, and not asked with
     * nothing here ({@link #asksWithNothingHere}).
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
     * <p>Ours. Unreal's client does nothing here (no active instance) and asks anyway, and the server, whose play is a
     * little behind, does it: for a relink it moves to the position sent, which is {@code Montage_GetPosition}'s 0 for
     * a montage not playing, and replays the montage from its start. A client asks only for what it did itself.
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
     * The instance whose montage that play is, while it is still active — {@link #getAnimatingAbility()} asked about
     * one play by its {@code MontageInstance} id, as a montage window knows it ({@code NotifyContext.montageInstanceId}).
     * Null for a play no ability made, or one already blending out.
     */
    @Nullable
    public AbilityActivation abilityPlaying(int montageInstanceId) {
        MontageInstance active = activeCurrentMontage();
        return active != null && active.instanceId() == montageInstanceId ? animatingAbility : null;
    }

    /**
     * The montage this body's abilities are playing, as the library names it, while it is active — empty once it blends
     * out, or before one plays: Unreal's {@code GetCurrentMontage}.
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
     * How long the section the current montage is in lasts — {@code GetCurrentMontageSectionLength}: to the next
     * section's start, or the montage's end; the whole montage when it has no section there; 0 when it is not active.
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
     * How long is left of the section the current montage is in, in its own seconds —
     * {@code GetCurrentMontageSectionTimeLeft}; -1 when it is not active or has no section there.
     */
    public float getCurrentMontageSectionTimeLeft() {
        MontageInstance active = activeCurrentMontage();
        int section = active == null ? -1 : active.currentSectionIndex();
        return section < 0 ? -1f : active.montage().sectionEnd(section) - active.position();
    }

    /**
     * The client relinked its current montage — Unreal's {@code ServerCurrentMontageSetNextSectionName}: only when it
     * names the montage that is current here, whoever is animating; and when this playhead is not in the section the
     * client's was, or not in the section relinked, it is moved to the client's — the server follows the client's
     * chain. Under the client's key, acknowledged as it is done whatever was done (doc 33 §35.31 F).
     *
     * <p>The client's position is kept inside the montage; Unreal moves to it as it is.
     */
    public void serverCurrentMontageSetNextSectionName(
            String clientAnimation,
            float clientPosition,
            String sectionName,
            String nextSectionName,
            PredictionKey predictionKey) {
        catchUpCombos();
        startIfHeld(predictionKey);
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
                // "We are in an invalid section, jump to client's position" — said as a section change, as every way a
                // playhead reaches another section is (MontagePlayer.setPositionOf)
                current.player().setPositionOf(active.instanceId(), position, false);
            }
        }
    }

    /**
     * The client jumped its current montage — Unreal's {@code ServerCurrentMontageJumpToSectionName}: only when it
     * names the montage that is current here.
     */
    public void serverCurrentMontageJumpToSectionName(String clientAnimation, String sectionName) {
        catchUpCombos();
        Current current = current();
        if (current != null && namesCurrent(current, clientAnimation)) {
            current.player().jumpToSection(sectionName, current.montage());
        }
    }

    /**
     * The client changed how fast its current montage plays — Unreal's {@code ServerCurrentMontageSetPlayRate}: only
     * when it names the montage that is current here; under the client's key, acknowledged as it is done.
     */
    public void serverCurrentMontageSetPlayRate(String clientAnimation, float playRate, PredictionKey predictionKey) {
        catchUpCombos();
        startIfHeld(predictionKey);
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {
            Current current = current();
            if (current != null && namesCurrent(current, clientAnimation)) {
                current.player().setPlayRate(playRate, current.montage());
            }
        }
    }

    /**
     * Whether what a client's request names is the montage current here — the montage, or for one made of a clip the
     * clip alone: Unreal's three requests send a dynamic montage's first animation rather than the montage and each
     * handler compares that, so a client whose recipe differs from the server's but plays the same clip is heard. Our
     * client sends the montage's whole reference, the recipe with the clip; compared by the clip here, it comes to the
     * same.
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
            blueprint = object.getComponentInChildren(
                    AnimationBlueprintComponent.class,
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
     * What a copy is told is current — Unreal's {@code PlayMontageSimulated} setting {@code AnimMontage}, the montage
     * itself played by its blueprint's own records. Never an animating ability, as Unreal's simulated proxy has none.
     * The copy that steers the body keeps its own, as Unreal's {@code OnRep_ReplicatedAnimMontage} does nothing for one
     * that is locally controlled.
     */
    private void readCurrentMontage(ESStateIn in) {
        String ref = in.utf();
        if (isLocallyControlled()
                || ref.isEmpty()
                || (localAnimMontage != null && localAnimMontage.ref().equals(ref))) {
            return;
        }
        localAnimMontage = new LocalAnimMontage(null, null, ref);
    }

    // ---- what happens to effects, for whoever wants to hear (doc 33 §26) ----------------------

    /**
     * One application, as the ability system tells it — Unreal's {@code FOnGameplayEffectAppliedDelegate}: the other
     * ability system, the spec, the handle.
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
     * An application an immunity turned away — Unreal's {@code FImmunityBlockGE}.
     *
     * @param blockedSpec what was turned away
     * @param immunity    the effect on this body that did it
     */
    public record ImmunityBlocked(EffectSpec blockedSpec, ActiveEffect immunity) {}

    private final transient MulticastDelegate<EffectApplied> appliedToSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> appliedToTarget = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> addedToSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> periodicOnSelf = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectApplied> periodicOnTarget = new MulticastDelegate<>();
    private final transient MulticastDelegate<EffectRemovalInfo> anyRemoved = new MulticastDelegate<>();
    private final transient MulticastDelegate<ImmunityBlocked> immunityBlocked = new MulticastDelegate<>();

    /**
     * An effect was applied to this body — Unreal's {@code OnGameplayEffectAppliedDelegateToSelf}: an instant one, a
     * new lasting one, a stack; after the effects it brought with it. Where the application is made — never for a
     * client's copy of the authority's, as in Unreal.
     *
     * <p>Every hit is an application too, of the body's incoming damage effect ({@link #incomingDamage}), and so is every
     * heal of Minecraft's; one our own code did not make carries the asset tag {@code effect.damage.vanilla} or
     * {@code effect.healing.vanilla}.
     */
    public MulticastDelegate<EffectApplied> onGameplayEffectAppliedToSelf() {
        return appliedToSelf;
    }

    /**
     * This body applied an effect to one — Unreal's {@code OnGameplayEffectAppliedDelegateToTarget}, told on the
     * effect's instigator right after the receiver's own {@link #onGameplayEffectAppliedToSelf}.
     */
    public MulticastDelegate<EffectApplied> onGameplayEffectAppliedToTarget() {
        return appliedToTarget;
    }

    /**
     * An effect's tags and modifiers went on this body — Unreal's {@code OnActiveGameplayEffectAddedDelegateToSelf}.
     * Narrower than its name: a lasting effect that arrives awake, and every time one wakes; not a stack. Told on every
     * copy, as Unreal's {@code PostReplicatedAdd} goes through it too.
     */
    public MulticastDelegate<EffectApplied> onActiveGameplayEffectAddedToSelf() {
        return addedToSelf;
    }

    /**
     * A periodic effect on this body executed — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnSelf}. The
     * authority's alone: nobody else runs a period.
     */
    public MulticastDelegate<EffectApplied> onPeriodicGameplayEffectExecuteOnSelf() {
        return periodicOnSelf;
    }

    /** And on its instigator — Unreal's {@code OnPeriodicGameplayEffectExecuteDelegateOnTarget}. */
    public MulticastDelegate<EffectApplied> onPeriodicGameplayEffectExecuteOnTarget() {
        return periodicOnTarget;
    }

    /**
     * An effect came off this body — Unreal's {@code OnAnyGameplayEffectRemovedDelegate}, after its tags and modifiers
     * are gone and after the effect's own {@code OnEffectRemoved}. On every copy.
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
     * {@code OnGameplayEffectInhibitionChangeDelegate} in one; null when no effect is on the body under it, as theirs
     * is.
     */
    @Nullable
    public ActiveEffectEvents activeEffectEvents(int handle) {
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
     * <p>Each tells a copy of the spec, as Unreal's tasks copy it before a script sees it: a script that changed what
     * it was handed (Add Granted Tag) would otherwise change an effect already on.
     */
    private final class EffectEvents implements ActiveEffects.Listener {

        @Override
        public void applied(EffectSpec spec, int handle) {
            if (handle != 0) {
                restateMinimalCues(handle);
            }
            AbilitySystemComponent instigator = instigatorOf(spec);
            tell(appliedToSelf, instigator == null ? null : instigator.appliedToTarget, instigator, spec, handle);
        }

        /**
         * Tells this body's delegate and the instigator's one copy of the spec, made only when somebody listens — with
         * what its formula marked this execution with: a critical hit the formula rolled is told as one.
         */
        private void tell(
                MulticastDelegate<EffectApplied> self,
                @Nullable MulticastDelegate<EffectApplied> onTarget,
                @Nullable AbilitySystemComponent instigator,
                EffectSpec spec,
                int handle) {
            boolean toTarget = onTarget != null && !onTarget.isEmpty();
            if (self.isEmpty() && !toTarget) {
                return;
            }
            EffectSpec told = spec.copyAsTold();
            self.broadcast(new EffectApplied(instigator, told, handle));
            if (toTarget) {
                onTarget.broadcast(new EffectApplied(AbilitySystemComponent.this, told, handle));
            }
        }

        @Override
        public void added(ActiveEffect effect) {
            if (!addedToSelf.isEmpty()) {
                addedToSelf.broadcast(new EffectApplied(
                        AbilitySystemComponent.this, effect.spec().copy(), effect.handle()));
            }
        }

        @Override
        public void periodicExecuted(ActiveEffect effect, EffectSpec executed) {
            AbilitySystemComponent instigator = instigatorOf(executed);
            tell(
                    periodicOnSelf,
                    instigator == null ? null : instigator.periodicOnTarget,
                    instigator,
                    executed,
                    effect.handle());
        }

        @Override
        public void removed(ActiveEffect effect, EffectRemovalInfo info) {
            anyRemoved.broadcast(info);
        }

        /** What a tick that changed something announces ({@link #updateTick}), for a change its tags made. */
        @Override
        public void changedByTags() {
            if (isAuthority()) {
                markStateDirty();
            }
        }

        @Override
        public void immunityBlocked(EffectSpec blocked, ActiveEffect immunity) {
            AbilitySystemComponent.this.immunityBlocked.broadcast(new ImmunityBlocked(blocked, immunity));
        }

        /**
         * A server's copy plays nothing and sends what its clients cannot see for themselves; every other copy plays it
         * — Unreal's {@code InvokeGameplayCueEvent} and its multicasts.
         */
        @Override
        public void gameplayCue(
                EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
            if (!GameplayCueManager.playsOn(owner())) {
                if (sent) {
                    sendCue(spec, event, modified);
                } else if (replicationMode != EffectReplicationMode.FULL) {
                    // the clients not sent the effect list hear its cues as cues — Unreal's
                    // AddGameplayCue_MinimalReplication
                    minimalCue(spec, handle, event, modified);
                }
                return;
            }
            if (sent && cuePredictionKey != 0) {
                // what the server will send back for this prediction, which this copy has played already
                forgetStalePredictedCues();
                predictedCues.add(new PredictedCue(spec.def().id(), cuePredictionKey, event, gameTick()));
            }
            playCue(
                    spec.def(),
                    spec.level(),
                    spec.context(),
                    event,
                    modified,
                    spec.aggregatedSourceTags(),
                    spec.capturedTargetTags());
        }
    }

    // ---- cues (doc 33 §29) ----

    /** The key the application in hand is made under, on the server — what its sent cues carry. */
    private PredictionKey cueApplyingKey = PredictionKey.NONE;
    /** The key the prediction in hand is made under, on a client — 0 outside one. */
    private int cuePredictionKey;

    /** A cue this client played in a prediction, which the server's copy of the same will not play again. */
    private record PredictedCue(String effect, int key, GameplayCueEvent event, long tick) {}

    private final transient List<PredictedCue> predictedCues = new ArrayList<>(0);
    /** How long a predicted cue waits for the server's: the round trip, with room. */
    private static final long PREDICTED_CUE_TICKS = 100L;

    /**
     * Each of the effect's cues, once — Unreal's loop over {@code Spec.Def->GameplayCues}.
     *
     * @param sourceTags the spec's aggregated source tags, as this copy has them or as they were sent
     * @param targetTags the target's tags the spec captured
     */
    private void playCue(
            EffectDef def,
            int level,
            EffectContext context,
            GameplayCueEvent event,
            Map<String, Float> modified,
            GameplayTagContainer sourceTags,
            GameplayTagContainer targetTags) {
        // frozen once here, so each cue's parameters share them rather than copy them again
        GameplayTagContainer source = sourceTags.frozenCopy();
        GameplayTagContainer target = targetTags.frozenCopy();
        for (EffectCue cue : def.cues()) {
            GameplayCueManager.handle(
                    owner(),
                    cue.tags(),
                    event,
                    GameplayCueParameters.of(cue, level, context, modified, source, target));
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
     * One cue put on by itself — Unreal's {@code FActiveGameplayCue} ({@code GameplayCueInterface.h}), filed under an
     * id of the authority's; its wire form written once as it goes on, as Unreal sends an item once
     * ({@link #sourceWire}).
     */
    /**
     * @param effect the handle of the effect it is a cue of, on the minimal list; {@code 0} for one put on by itself
     * @param from   the spec of that effect it was told from — a stack that lands brings the effect a new one
     *               ({@link #restateMinimalCues}); null for one put on by itself
     */
    private record HeldCue(
            int id,
            GameplayTag tag,
            PredictionKey key,
            GameplayCueParameters parameters,
            byte[] wire,
            int effect,
            @Nullable EffectSpec from) {}

    private HeldCue heldCue(GameplayTag tag, PredictionKey key, GameplayCueParameters parameters) {
        return heldCue(nextCueId++, tag, key, parameters, 0, null);
    }

    private HeldCue heldCue(
            int id,
            GameplayTag tag,
            PredictionKey key,
            GameplayCueParameters parameters,
            int effect,
            @Nullable EffectSpec from) {
        return new HeldCue(id, tag, key, parameters, nbtBytes(parameters.write(wireLevel())), effect, from);
    }

    /** A client's copy of one, by the authority's id — and whether this client predicted it off already. */
    private static final class CopiedCue {
        final GameplayTag tag;
        /** What it was last sent with: the authority restates an effect's when a stack lands on it. */
        GameplayCueParameters parameters;

        byte[] wire;
        /** The owner's copy ignores the minimal list's: it plays its own, from the effects it is sent. */
        final boolean ignored;

        boolean predictivelyRemoved;

        CopiedCue(GameplayTag tag, GameplayCueParameters parameters, byte[] wire, boolean ignored) {
            this.tag = tag;
            this.parameters = parameters;
            this.wire = wire;
            this.ignored = ignored;
        }
    }

    /** The cues put on by themselves, on the authority — Unreal's {@code ActiveGameplayCues}, sent to everybody. */
    private final List<HeldCue> heldCues = new ArrayList<>(0);
    /**
     * The effects' cues under Mixed and Minimal, on the authority — Unreal's {@code MinimalReplicationGameplayCues}
     * ({@code COND_SkipOwner}): the owner's copy plays its own from the effects it is sent, so it ignores these.
     */
    private final List<HeldCue> minimalCues = new ArrayList<>(0);

    private int nextCueId = 1;
    private final Map<Integer, CopiedCue> copiedHeldCues = new HashMap<>();
    private final Map<Integer, CopiedCue> copiedMinimalCues = new HashMap<>();

    /**
     * Plays a cue's execution — Unreal's {@code ExecuteGameplayCue}: the authority sends it to everybody; a client
     * plays it only as a prediction, under the key in force.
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
            // Unreal's FlushPendingCues: the authority multicasts
            sendTagCue(gameplayCueTag, GameplayCueEvent.EXECUTED, told, scopedPredictionKey, false);
        } else if (scopedPredictionKey.isLocalClientKey()) {
            playCue(gameplayCueTag, GameplayCueEvent.EXECUTED, told);
        }
    }

    /**
     * Puts a cue on by itself, until {@link #removeGameplayCue} — Unreal's {@code AddGameplayCue}: the authority holds
     * it and sends it to everybody; a client holds it as a prediction, taken back when its key resolves.
     */
    public void addGameplayCue(@Nullable GameplayTag gameplayCueTag, @Nullable EffectContext effectContext) {
        addGameplayCue(
                gameplayCueTag,
                GameplayCueParameters.of(
                        effectContext == null || effectContext == EffectContext.NONE
                                ? scriptEffectContext(null)
                                : effectContext));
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
            // a server key under Mixed is dropped, as Unreal's is — it would trip the owner's absorption
            PredictionKey key =
                    replicationMode == EffectReplicationMode.MIXED && scopedPredictionKey.isServerInitiated()
                            ? PredictionKey.NONE
                            : scopedPredictionKey;
            sendTagCue(gameplayCueTag, GameplayCueEvent.ON_ACTIVE, told, key, false);
            if (!wasHeld && GameplayCueManager.playsOn(owner())) {
                playCue(gameplayCueTag, GameplayCueEvent.WHILE_ACTIVE, told);
            }
        } else if (scopedPredictionKey.isLocalClientKey()) {
            // Unreal's PredictiveAdd and OnPredictiveGameplayCueCatchup: held until the key resolves, Removed then if
            // nothing else holds it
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
     * Takes off every cue put on by itself under this tag — Unreal's {@code RemoveGameplayCue}: on the authority, for
     * everybody; on a client, a prediction of the first one's removal.
     */
    public void removeGameplayCue(@Nullable GameplayTag gameplayCueTag) {
        if (gameplayCueTag == null || !gameplayCueTag.isValid()) {
            return;
        }
        if (isAuthority()) {
            removeHeld(heldCues, gameplayCueTag, true, true);
        } else if (scopedPredictionKey.isLocalClientKey()) {
            // Unreal's PredictiveRemove: the first copy not already taken back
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
     * Whether a cue is on this body, by tag: an effect's or one put on by itself.
     *
     * @param gameplayCueTag the cue
     * @return whether the body holds it
     * @implNote Unreal's {@code IsGameplayCueActive}.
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
     * Unreal's {@code FActiveGameplayCueContainer::RemoveCue}.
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
    private void minimalCue(EffectSpec spec, int handle, GameplayCueEvent event, Map<String, Float> modified) {
        if (event == GameplayCueEvent.REMOVED) {
            // This effect's entries and no other's: each says what its own application did. Unreal's takes off every
            // entry of the tag (RemoveGameplayCue_MinimalReplication → RemoveCue), so of two effects playing one cue
            // the first to come off takes it off everybody but the owner
            if (minimalCues.removeIf(held -> held.effect() == handle)) {
                markStateDirty();
            }
            return;
        }
        if (event != GameplayCueEvent.ON_ACTIVE) {
            return; // While Active comes with the list; an execution is sent anyway
        }
        // no more than the owner's copy knows; Unreal's minimal list tells only the context
        GameplayTagContainer sent = GameplayCueParameters.replicatedSourceTags(spec);
        for (EffectCue cue : spec.def().cues()) {
            GameplayCueParameters told =
                    GameplayCueParameters.of(cue, spec.level(), spec.context(), modified, sent, null);
            for (GameplayTag tag : cue.tags()) {
                minimalCues.add(heldCue(nextCueId++, tag, PredictionKey.NONE, told, handle, spec));
                markStateDirty();
                sendTagCue(tag, GameplayCueEvent.ON_ACTIVE, told, PredictionKey.NONE, true);
            }
        }
    }

    /**
     * A stack landed on the effect under {@code handle} and brought it a spec of its own — a level, a context, tags of
     * its application — which the owner's copy is sent with the effect list. The minimal list's entries for it are told
     * the same, so the others hear what the owner does when it comes off, and a client that sees the body only now
     * hears the effect as it is. Nothing plays: Unreal's {@code PostReplicatedChange} of a cue does nothing either.
     */
    private void restateMinimalCues(int handle) {
        if (minimalCues.isEmpty()) {
            return;
        }
        ActiveEffect effect = effects.byHandle(handle);
        if (effect == null) {
            return;
        }
        EffectSpec spec = effect.spec();
        GameplayTagContainer sent = null;
        Map<String, Float> modified = null;
        for (int i = 0; i < minimalCues.size(); i++) {
            HeldCue held = minimalCues.get(i);
            if (held.effect() != handle || held.from() == spec) {
                continue;
            }
            if (sent == null) {
                sent = GameplayCueParameters.replicatedSourceTags(spec);
                modified = ActiveEffects.modifiedBy(effect);
            }
            EffectCue cue = cueOf(spec.def(), held.tag());
            GameplayCueParameters told = cue == null
                    ? held.parameters()
                    : GameplayCueParameters.of(cue, spec.level(), spec.context(), modified, sent, null);
            minimalCues.set(i, heldCue(held.id(), held.tag(), held.key(), told, handle, spec));
            markStateDirty();
        }
    }

    /** The cue row of {@code def} that plays {@code tag}, or null. */
    @Nullable
    private static EffectCue cueOf(EffectDef def, GameplayTag tag) {
        for (EffectCue cue : def.cues()) {
            if (cue.tags().hasTagExact(tag)) {
                return cue;
            }
        }
        return null;
    }

    /**
     * A cue of this body's own, to everyone who sees it — Unreal's {@code NetMulticast_InvokeGameplayCueExecuted_WithParams}
     * and {@code …Added_WithParams}. A tree with no body in a world has nobody to send to, and plays it itself.
     *
     * @param minimal one of the minimal list's, which the owner's copy under Mixed skips
     */
    private void sendTagCue(
            GameplayTag tag,
            GameplayCueEvent event,
            GameplayCueParameters parameters,
            PredictionKey key,
            boolean minimal) {
        if (GameplayCueManager.playsOn(owner())) {
            playCue(tag, event, parameters);
            return;
        }
        Entity host = hostEntity();
        rpc(
                MULTICAST_TAG_CUE,
                tag.name(),
                event.ordinal(),
                parameters.write(host == null ? null : host.level()),
                key.current(),
                key.isServerInitiated(),
                minimal);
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
        // the owner under Mixed plays the effects' cues from the effects it is sent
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
     * Unreal's {@code FActiveGameplayCue::PostReplicatedAdd} / {@code PreReplicatedRemove}.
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
                copy = new CopiedCue(tag, GameplayCueParameters.read(nbtOf(bytes), level(), owner()), bytes, ignored);
                if (!copy.ignored && tag.isValid()) {
                    addLocalCueTag(tag);
                    if (!(owner && key.isLocalClientKey())) {
                        playCue(tag, GameplayCueEvent.WHILE_ACTIVE, copy.parameters);
                    }
                }
            } else if (!Arrays.equals(copy.wire, bytes)) {
                // restated by the authority (a stack landed on its effect): what it comes off with, played nothing now
                copy.parameters = GameplayCueParameters.read(nbtOf(bytes), level(), owner());
                copy.wire = bytes;
            }
            kept.put(id, copy);
        }
        for (CopiedCue gone : copies.values()) {
            // "We don't check the PredictionKey here like we do in PostReplicatedAdd"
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
     * {@code …AddedAndWhileActive_FromSpec}: the effect by name, its level, its context, what it did and its two tag
     * sets ({@code FGameplayEffectSpecForRPC}), under the key it was applied with.
     */
    private void sendCue(EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified) {
        CompoundTag payload = new CompoundTag();
        Entity host = hostEntity();
        payload.put("context", GameplayEventWire.writeContext(spec.context(), host == null ? null : host.level()));
        CompoundTag did = new CompoundTag();
        modified.forEach(did::putFloat);
        payload.put("modified", did);
        // as they are now: an execution's carry what its formula marked it with
        GameplayEventWire.putTags(payload, "sourceTags", spec.aggregatedSourceTags());
        GameplayEventWire.putTags(payload, "targetTags", spec.capturedTargetTags());
        PredictionKey key = cueApplyingKey;
        rpc(
                MULTICAST_GAMEPLAY_CUE,
                spec.def().id(),
                spec.level(),
                event.ordinal(),
                payload,
                key.current(),
                key.isServerInitiated());
    }

    private void multicastGameplayCue(String effect, int level, int event, CompoundTag payload, PredictionKey key) {
        if (isAuthority() || event < 0 || event >= GameplayCueEvent.values().length) {
            return; // the server runs its own multicast too, and plays nothing
        }
        GameplayCueEvent what = GameplayCueEvent.values()[event];
        if (key.current() != 0 && !key.isServerInitiated() && takePredictedCue(effect, key.current(), what)) {
            return; // played already, as it was predicted — Unreal's IsLocalClientKey check
        }
        EffectDef def = resolveEffect(effect);
        if (def == null) {
            return;
        }
        Level world = level();
        EffectContext context = world == null
                ? EffectContext.NONE
                : GameplayEventWire.readContext(payload.getCompound("context"), world);
        CompoundTag did = payload.getCompound("modified");
        Map<String, Float> modified = new HashMap<>();
        for (String attribute : did.getAllKeys()) {
            modified.put(attribute, did.getFloat(attribute));
        }
        playCue(
                def,
                level,
                context,
                what,
                modified,
                GameplayEventWire.getTags(payload, "sourceTags"),
                GameplayEventWire.getTags(payload, "targetTags"));
    }

    /** Pruned on both ends: a prediction the server refused is never sent back, and must not be kept for ever. */
    private void forgetStalePredictedCues() {
        long now = gameTick();
        predictedCues.removeIf(cue -> now - cue.tick() > PREDICTED_CUE_TICKS);
    }

    private boolean takePredictedCue(String effect, int key, GameplayCueEvent event) {
        forgetStalePredictedCues();
        for (Iterator<PredictedCue> it = predictedCues.iterator(); it.hasNext(); ) {
            PredictedCue cue = it.next();
            if (cue.key() == key && cue.event() == event && cue.effect().equals(effect)) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    /**
     * Both sides tick, but a client's copies only decide whether they are inhibited: a client running the clock would
     * expire its copy of a buff a fraction off the server's, and the number would flicker. The client's list is what the
     * authority last told it.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        super.updateTick(deltaSeconds);
        // a hit is kept for the death it turns into inside the same hurt(), and not held on to — it holds its attacker
        lastDamageSource = null;
        if (effects.tick(deltaSeconds) && isAuthority()) {
            // a periodic effect moves a base value with nobody calling anything on this component: this is the only
            // announcement a damage-over-time gets
            markStateDirty();
        }
        if (!isAuthority()) {
            // A client that stops owning the body (a rider who dismounts, under Mixed) is sent none of the owner's
            // fields again — not even that their effects ended — so its copies of them go now. Unreal leaves them.
            boolean owner = isOwnerCopy();
            if (wasOwnerCopy && !owner) {
                ownerMirrored.values().forEach(effects::removeMirror);
                ownerMirrored.clear();
            }
            wasOwnerCopy = owner;
            attributes.setSentEveryModifier(sentEffectList());
        }
        followTheSteeringPlayer();
        tickTasks(deltaSeconds);
        tickBufferedStart(deltaSeconds);
        boolean bridged = bridge();
        scaleMovement();
        if (bridged && isAuthority() && hostEntity() instanceof LivingEntity living) {
            VanillaAttributeBridge.reconcileVitals(this, living);
            if (living instanceof Player player) {
                VanillaAttributeBridge.reconcileHunger(this, player);
            }
            VanillaAttributeBridge.reconcileTotals(this, living);
            VanillaAttributeBridge.reconcileJump(this, living);
            // what takes the resistance to 1 follows another mod's modifiers; and off on a body that died holding it
            VanillaAttributeBridge.reconcileFirm(this, living);
        }
        reconcileVanillaStates();
    }

    /**
     * Applies an effect to this body, at a level, from a context — on the authority, or predicted on a client under the
     * key of the action under way.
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
            // Not under a key the server has already answered: nothing would ever take the prediction back
            return key.isValidForMorePrediction() && !isAcknowledged(key.current())
                    ? predictEffect(spec, sourceId, key.current())
                    : -1;
        }
        PredictionKey outerKey = cueApplyingKey;
        cueApplyingKey = key == null ? PredictionKey.NONE : key;
        int handle;
        try {
            handle = effects.apply(spec, sourceId);
        } finally {
            cueApplyingKey = outerKey;
        }
        // Refused or not: a refusal can come after the components acted (another effect removed, an overflow
        // applied), and the list the clients hold is what that left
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
                // "Make sure we remove predicted effects when they are caught up or rejected"
                PredictionKeyDelegates.newRejectOrCaughtUpDelegate(key, () -> effects.remove(effect.handle()));
            }

            @Override
            public void stacked(ActiveEffect effect, int stacks) {
                // Once: a rejection is broadcast and then caught up as well (clientActivateAbilityFailed), and
                // taking the stacks off twice would take off one the prediction did not add
                AtomicBoolean done = new AtomicBoolean();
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

    // EffectTarget's ownedTags() is this component's own — every layer together.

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
     * How a tag an effect grants is told — Unreal's {@code GESimOnlyTags}: under Full nobody is told, since every
     * client re-derives it from the effect list; under Mixed and Minimal the clients that are not sent the list are
     * told it is held.
     */
    private TagReplicationState effectGrantedTagState() {
        return replicationMode == EffectReplicationMode.FULL
                ? TagReplicationState.NONE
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
                        continue; // a dormant effect holds none of its tags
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

    /** Unreal's {@code ShouldReplicateActivationOwnedTags}. */
    private static TagReplicationState activationOwnedTagState() {
        return AbilitySystemSettings.replicateActivationOwnedTags
                ? TagReplicationState.COUNT_TO_OWNER
                : TagReplicationState.NONE;
    }

    /** Not {@link #applyEffect}: under the prediction key of the application it is part of, and told with it. */
    @Override
    public boolean apply(EffectSpec spec, int sourceId) {
        return effects.apply(spec, sourceId) >= 0;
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
     * What an effect's Cancel Abilities With Tags asks: every run of each grant whose asset tags match, cancelled, but
     * one that matches {@code except} — and, on a mob that also runs its own AI, what it is doing of its own interrupted
     * ({@link VanillaActions#cancel}).
     */
    @Override
    public int cancelAbilities(GameplayTagContainer tags, GameplayTagContainer except) {
        if (tags == null || tags.isEmpty()) {
            return 0;
        }
        return cancelAbilities(tags, except == null || except.isEmpty() ? null : except, null)
                + VanillaActions.cancel(hostEntity(), tags, except);
    }

    /**
     * What the effects on this body stop from starting, counted — Unreal keeps these in the same
     * {@code BlockedAbilityTags} as an ability's Block Abilities With Tag; here they sit beside
     * {@link #abilityBlockedTags}, and every gate asks both ({@link #areAbilityTagsBlocked}).
     */
    private final GameplayTagCountContainer effectBlockedAbilityTags = new GameplayTagCountContainer();

    /**
     * What effects block with an exception (ours, {@code BlockAbilityTags.except}) — one entry per awake effect, since
     * the exception is that effect's alone and cannot be folded into the counts of {@link #effectBlockedAbilityTags}.
     * A few at most at a time — the crowd control on a body — so a list, asked in turn.
     */
    private final List<ExceptedBlock> effectExceptedBlocks = new ArrayList<>(0);

    /** One effect's block with an exception: abilities matching {@code tags} and not {@code except}. */
    public record ExceptedBlock(GameplayTagContainer tags, GameplayTagContainer except) {
        /** Whether it stops an ability with these asset tags — each matched with its parents, as every block is. */
        public boolean blocks(GameplayTagContainer assetTags) {
            return assetTags.hasAny(tags) && !assetTags.hasAny(except);
        }
    }

    @Override
    public void blockAbilitiesWithTags(GameplayTagContainer tags, GameplayTagContainer except, boolean block) {
        if (except == null || except.isEmpty()) {
            effectBlockedAbilityTags.updateCounts(tags, block ? 1 : -1);
        } else if (block) {
            effectExceptedBlocks.add(new ExceptedBlock(tags, except));
        } else {
            effectExceptedBlocks.remove(new ExceptedBlock(tags, except));
        }
    }

    /** The blocks with an exception, for the debugger. */
    public List<ExceptedBlock> exceptedBlocksForDebug() {
        return effectExceptedBlocks;
    }

    @Override
    public int grantAbilityFromEffect(
            String abilityRef, int level, int inputId, GameplayTagContainer inputTags, ActiveEffect source) {
        AbilityDef def = abilityRef == null || abilityRef.isEmpty() ? null : resolveAbility(abilityRef);
        if (def == null) {
            ESRpc.warnOnce(
                    "effect-grants-missing:" + source.def().id() + ":" + abilityRef,
                    "the effect '{}' grants '{}', which is not an ability",
                    source.def().id(),
                    abilityRef);
            return 0;
        }
        // from what the effect came from, with the numbers its spec was given — Unreal's GrantAbilities: its context's
        // source object and its tag set-by-callers, not its named ones
        return grant(
                AbilitySpec.Grant.of(def)
                        .withLevel(level)
                        .withInputId(inputId)
                        // its keys, as an ability set's row binds them (grantOf)
                        .withDynamicSpecSourceTags(inputTags)
                        .withSourceObject(source.spec().context().sourceObject())
                        .withSetByCallerTagMagnitudes(
                                source.spec().callerMagnitudes().byTag()),
                source.handle());
    }

    @Override
    public List<Integer> abilitiesGrantedBy(String abilityRef, ActiveEffect source) {
        List<Integer> handles = new ArrayList<>(1);
        String wanted = AbilityDef.idOf(abilityRef);
        for (AbilitySpec spec : abilities) {
            if (spec.gameplayEffectHandle() == source.handle()
                    && spec.def().id().equals(wanted)) {
                handles.add(spec.handle());
            }
        }
        return handles;
    }

    /**
     * Takes the grant under {@code handle} away once it is no longer running — Unreal's {@code SetRemoveAbilityOnEnd}:
     * at once when it is not running, otherwise when it ends, and meanwhile it is not started again. The server's, as
     * every grant is.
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
    private final VanillaMobEffectHolds vanillaMobEffects =
            new VanillaMobEffectHolds(this::hostEntity, this::reconcileVanillaStates);

    /** Which of Minecraft's own states of the body it holds as replicated tags — see {@link VanillaStates}. */
    private final VanillaStates.Held vanillaStates = new VanillaStates.Held();

    /** Every tick, and at once as an effect here changes vanilla's: {@code es:wither}'s withered as it lands. */
    private void reconcileVanillaStates() {
        if (isAuthority() && hostEntity() instanceof LivingEntity living) {
            vanillaStates.reconcile(living, this::holdVanillaState);
        }
    }

    private void holdVanillaState(GameplayTag tag, boolean held) {
        if (held) {
            addReplicatedTag(tag);
        } else {
            removeReplicatedTag(tag);
        }
    }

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
    public Entity body() {
        return hostEntity();
    }

    @Override
    @Nullable
    public Level level() {
        return super.level();
    }

    /**
     * The instigator's ability system's tags as they are now; none for one that has none, or is gone. Null for a context
     * that names nobody — this body's own Apply To Self — whose capture stands.
     */
    @Override
    @Nullable
    public GameplayTagContainer instigatorTags(EffectContext context) {
        Level level = level();
        if (level == null || context.instigatorId() == 0) {
            return null;
        }
        AbilitySystemComponent from = AbilitySystems.of(context.instigator(level));
        return from == null ? new GameplayTagContainer() : from.ownedTags();
    }

    // ---- health, where Minecraft owns it ------------------------------------------------------

    /**
     * Damage this body — through Minecraft, when Minecraft is what has the health.
     *
     * <p>For a {@link LivingEntity} the number goes into {@code hurt()} with the attacker's damage source
     * ({@link EsDamage#effectSource}) — so death, aggro, armour, absorption and creative mode all apply — and
     * {@code es:health} becomes a mirror of what Minecraft decided, which may be less than asked for, or nothing.
     *
     * <p>Anything else — a {@code StudioEntity}, a body in a test — writes {@code es:health}, which is its health,
     * after the same steps a living body's hit takes inside {@code hurt()}, as nothing else runs them here: refused by
     * the entity itself ({@code isInvulnerableTo}: its Invulnerable flag, a fire-immune kind against burning), a
     * teammate's side ({@code TeamDamageGate}) or {@code state.invulnerable}, then its On Damage Incoming's Set Damage /
     * Cancel, then Minecraft's armour curve over its {@code es:armor} and {@code es:armor_toughness} (scaled by
     * {@code es:vanilla_armor}), then {@code es:damage_taken}, then its Incoming Damage Effect — the last two, and the
     * invulnerability, not for a hit typed as the void's or {@code /kill}'s ({@link VanillaDamageBridge#pastTheBodysSay}).
     * And then what got through is told as a living body's is after its health moved: On Point Damage, On Any Damage,
     * the attacker's On Instigated Any Damage. One sword hits a prop and a zombie in the same armour for the same, and a
     * teammate's hits neither.
     */
    @Override
    public boolean damage(float amount, EffectSpec spec) {
        Entity host = hostEntity();
        if (!(host instanceof LivingEntity living) || living.level() == null) {
            DamageSource source = host == null || host.level() == null ? null : EsDamage.effectSource(host, spec, null);
            float dealt = unlivingDamage(host, source, amount);
            if (Float.isNaN(dealt)) {
                return false;
            }
            EffectComponent.EffectTarget.super.damage(dealt, spec);
            if (source != null && dealt > 0f) {
                // VanillaDamageBridge.onDamaged's, which a body with no hurt() never reaches
                DamageEvents.publishDamaged(DamageEvents.Info.of(host, source, dealt));
            }
            return true;
        }
        // the formula's raw number: Minecraft's armour, resistance and enchantments reduce it inside hurt(), once, as
        // they reduce every hit (VanillaDamageBridge). The source carries the effect, its origin and the hit on this
        // body that applied it, if any. Past the hurt cooldown, which is left as it was (dealPastCooldown)
        EsDamageSource source = EsDamage.effectSource(living, spec, null);
        EsDamage.dealPastCooldown(living, amount, source);
        mirrorVanillaHealth(living);
        return source.accepted();
    }

    /**
     * What an effect's {@code amount} comes to on a body with no {@code hurt()} — see {@link #damage}; NaN when it was
     * refused.
     */
    private float unlivingDamage(@Nullable Entity host, @Nullable DamageSource source, float amount) {
        if (!(amount > 0f)) {
            return amount;
        }
        // the refusals in the living order: the entity's own, as hurt() asks first, then the team's
        // (TeamDamageGate), then state.invulnerable (onIncomingDamageInvulnerable)
        if (source != null && (host.isInvulnerableTo(source) || TeamDamageGate.refuses(source, host))) {
            return Float.NaN;
        }
        boolean pastItsSay = VanillaDamageBridge.pastTheBodysSay(source);
        if (hasTag(EsGameplayTags.STATE_INVULNERABLE) && !pastItsSay) {
            return Float.NaN;
        }
        float dealt = amount;
        if (source != null) {
            // what its graphs make of it, before the armour works on it (VanillaDamageBridge.onIncomingDamageEvents)
            var incoming = new DamageEvents.Incoming(DamageEvents.Info.of(host, source, dealt));
            if (DamageEvents.publishIncoming(incoming)) {
                return Float.NaN;
            }
            dealt = incoming.amount();
            if (!(dealt > 0f)) {
                return 0f;
            }
        }
        if (source == null || !source.is(DamageTypeTags.BYPASSES_ARMOR)) {
            float armour = attributes.current(AttributeSets.ARMOR);
            float toughness = attributes.current(AttributeSets.ARMOR_TOUGHNESS);
            if (host != null) {
                // the numbers Minecraft's armour step reads off a living body: its attributes, held to their ranges
                // (30 armour, 20 toughness, or whatever a mod made them) — past 100 armour the curve's floor passes its
                // ceiling, and a heavier blow would be reduced more. Read off Minecraft's attributes only with a body
                // in a world: one with none (a unit test) has no registries to read them from
                armour = (float) Attributes.ARMOR.value().sanitizeValue(armour);
                toughness = (float) Attributes.ARMOR_TOUGHNESS.value().sanitizeValue(toughness);
            }
            // in whole points, as LivingEntity.getArmorValue gives them
            float after = EsDamage.afterArmor(host, dealt, source, (float) Math.floor(armour), toughness);
            dealt -= (dealt - after) * Math.max(0f, vanillaFactor(VanillaRule.ARMOR));
        }
        if (pastItsSay) {
            return Math.max(0f, dealt);
        }
        dealt *= VanillaDamageBridge.damageTaken(attributes);
        // a hit never heals, whatever an incoming effect that did not run (missing, or writing no damage) left of it
        return Math.max(0f, incomingDamage(source == null ? null : source.getEntity(), dealt, false));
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
            HealsUnderWay.heal(living, amount, spec);
        } finally {
            computedHeal = false;
        }
        mirrorVanillaHealth(living);
    }

    /**
     * Writing {@code es:health} writes the health bar — otherwise {@link VanillaAttributeBridge#reconcileVitals} brings
     * it back in line with Minecraft on the next tick, and a plain {@code es:health} modifier does nothing on a living
     * body. A write straight into the base, an execution's or a mod's, does the same ({@link #writeThrough}).
     *
     * <p>Writing {@code es:max_health}'s base moves Minecraft's ceiling with it at once — a permanent change to the
     * ceiling is the body's (doc 52 §4.18.3 item 4).
     *
     * <p>While it stands aside its numbers are not the body's, and stay its own.
     */
    @Override
    public void writeBase(String attributeId, float value) {
        if (standingAside) {
            EffectComponent.EffectTarget.super.writeBase(attributeId, value);
            return;
        }
        if (AttributeSets.HEALTH.equals(attributeId) && hostEntity() instanceof LivingEntity living) {
            writeHealth(living, value);
            return;
        }
        EffectComponent.EffectTarget.super.writeBase(attributeId, value);
        if (AttributeSets.MAX_HEALTH.equals(attributeId)) {
            // the ceiling's new base is the body's at once, rather than at this body's next tick
            reconcileVitalsNow();
        } else if ((AttributeSets.FOOD.equals(attributeId) || AttributeSets.SATURATION.equals(attributeId))
                && isAuthority()
                && hostEntity() instanceof Player player) {
            writeHunger(player, attributeId);
        }
    }

    /**
     * {@code setHealth} and not {@code hurt} ({@link EffectComponent.EffectTarget#writeBase}): changing the number is
     * not being hit, and has no attacker. Taking the last of it is a death all the same ({@code die}), the kill the
     * writing effect's instigator's ({@link EsDamage#creditKill}), with no totem to save the body: Minecraft's totem
     * answers a hit, and {@code /kill} passes it by the same way.
     *
     * <p>A dead body's is left at nothing, as Minecraft's {@code heal} leaves it: set above it, a dying mob would stop
     * dying, and a dead player is refused its respawn. A NaN is refused: a body at it never dies.
     */
    private void writeHealth(LivingEntity living, float value) {
        float before = living.getHealth();
        if (before <= 0f || Float.isNaN(value)) {
            mirrorVanillaHealth(living);
            return;
        }
        living.setHealth(value);
        mirrorVanillaHealth(living);
        if (living.isDeadOrDying() && !living.level().isClientSide()) {
            // the last of its health taken by a plain write is still a death (doc 52 §4.18.7), as Lyra's health set
            // calls one however Health reached 0 — Minecraft's setHealth(0) alone dies without dying: no death
            // event, no loot, the body gone a second later. From the effect writing it, when one is.
            ActiveEffects.ModCallback writing = effects.currentModCallback(AttributeSets.HEALTH);
            DamageSource source = writing == null
                    ? living.damageSources().generic()
                    : EsDamage.effectSource(living, writing.spec(), null);
            recordDamageTaken(source, before - value);
            EsDamage.creditKill(living, source);
            living.die(source);
        }
    }

    /** The bases {@link #writeThrough} writes into Minecraft's, health first and food before saturation. */
    private static final List<String> WRITTEN_THROUGH =
            List.of(AttributeSets.HEALTH, AttributeSets.FOOD, AttributeSets.SATURATION);

    private boolean writesThrough() {
        return attributeBridgeInstalled && isAuthority();
    }

    /** Each of {@link #WRITTEN_THROUGH}'s bases as it is now, NaN for one this body has not got. */
    private float[] writtenBases() {
        float[] bases = new float[WRITTEN_THROUGH.size()];
        for (int i = 0; i < bases.length; i++) {
            String id = WRITTEN_THROUGH.get(i);
            bases[i] = attributes.has(id) ? attributes.base(id) : Float.NaN;
        }
        return bases;
    }

    private boolean[] movedSince(float[] before) {
        boolean[] moved = new boolean[before.length];
        for (int i = 0; i < before.length; i++) {
            moved[i] = !Float.isNaN(before[i]) && attributes.base(WRITTEN_THROUGH.get(i)) != before[i];
        }
        return moved;
    }

    /**
     * A base Minecraft keeps too, written into Minecraft's the moment it moves, however it moved — an execution's
     * output, a ceiling pulling it down, a mod's {@code attributes().setBase} — or the next tick's reconcile would take
     * Minecraft's back over it. Not {@code es:max_health}: its base is merged at the next tick
     * ({@link VanillaAttributeBridge#reconcileVitals}).
     *
     * <p>Nor a health held at a ceiling of ours that Minecraft's is above: that ceiling has not taken in Minecraft's yet
     * (Health Boost put on this tick), and written now, Minecraft's health would be cut down to it.
     */
    private void writeThrough(String attributeId) {
        // a NaN is not written: the next tick takes Minecraft's back over it. Taken back here, a NaN of Minecraft's
        // would come straight back through this listener
        if (!WRITTEN_THROUGH.contains(attributeId) || Float.isNaN(attributes.base(attributeId))) {
            return;
        }
        Entity host = hostEntity();
        if (AttributeSets.HEALTH.equals(attributeId)) {
            if (host instanceof LivingEntity living) {
                float health = attributes.base(AttributeSets.HEALTH);
                boolean atOurCeiling = attributes.has(AttributeSets.MAX_HEALTH)
                        && health >= attributes.current(AttributeSets.MAX_HEALTH)
                        && living.getHealth() > health;
                if (health != living.getHealth() && !atOurCeiling) {
                    writeHealth(living, health);
                }
            }
        } else if ((AttributeSets.FOOD.equals(attributeId) || AttributeSets.SATURATION.equals(attributeId))
                && host instanceof Player player) {
            writeHunger(player, attributeId);
        }
    }

    /**
     * A write of {@code es:food} or {@code es:saturation} made the player's own at once, as bounded by its ceilings and
     * Minecraft's 20. The food level is whole: it takes the whole points of ours, which keeps its fraction — half a
     * point taken each second is a point every two, not none. Saturation follows a lower food level down.
     *
     * <p>Only what Minecraft made of this write is taken back, and saturation is bounded by our food, not Minecraft's:
     * one of the two can be written while the other's write is still on its way (saturation pulled down by a lower
     * food, a listener's write inside the other's), and Minecraft's would put the old number back over it. A NaN
     * takes Minecraft's.
     */
    void writeHunger(Player player, String attributeId) {
        FoodData food = player.getFoodData();
        float ourFood = attributes.has(AttributeSets.FOOD) ? attributes.base(AttributeSets.FOOD) : Float.NaN;
        int level = Float.isNaN(ourFood)
                ? food.getFoodLevel()
                : Math.min(FoodConstants.MAX_FOOD, (int) Math.floor(ourFood));
        if (AttributeSets.FOOD.equals(attributeId)) {
            food.setFoodLevel(level);
            if (food.getSaturationLevel() > level) {
                food.setSaturation(level);
            }
            if (Float.isNaN(ourFood) || (int) Math.floor(ourFood) != level) {
                attributes.setBase(AttributeSets.FOOD, level);
            }
            if (attributes.has(AttributeSets.SATURATION) && attributes.base(AttributeSets.SATURATION) > level) {
                attributes.setBase(AttributeSets.SATURATION, level);
            }
        } else {
            float saturation = attributes.base(AttributeSets.SATURATION);
            if (!Float.isNaN(saturation)) {
                food.setSaturation(Math.max(0f, Math.min(saturation, level)));
            }
            if (saturation != food.getSaturationLevel()) {
                attributes.setBase(AttributeSets.SATURATION, food.getSaturationLevel());
            }
        }
    }

    /**
     * Says, once, each attribute {@code set} declares differently from a set above it in the list: granting does not
     * replace an attribute the body has ({@link AttributeContainer#grant}), so the lower declaration — its base, its
     * bounds — is never used. One declared the same is not said.
     *
     * @param grantedBy each attribute so far, and the set that gave it; {@code set}'s new ones are added
     */
    private void sayShadowed(AttributeSetDef set, Map<String, String> grantedBy) {
        for (AttributeDef def : set.defs()) {
            String earlier = grantedBy.putIfAbsent(def.id(), set.id());
            AttributeDef kept = earlier == null ? null : attributes.def(def.id());
            if (kept != null && !kept.equals(def)) {
                WarnOnce.warn(
                        "attribute-shadowed-" + set.id() + "-" + def.id() + "-" + earlier,
                        "the attribute set '{}' declares '{}', which '{}' above it in the Attribute Sets list "
                                + "already gave: '{}' decides it, and this declaration is not used — move the set "
                                + "up to use it",
                        set.id(),
                        def.id(),
                        earlier,
                        earlier);
            }
        }
    }

    /** Only the server collects the flag, so a client's change sets it for nothing. */
    private void markReplicatedAttributeDirty(AttributeDef def) {
        if (def.replicate()) {
            markStateDirty();
        }
    }

    /** {@link VanillaAttributeBridge#reconcileVitals} now, on the authority of a living body it is bridged to. */
    private void reconcileVitalsNow() {
        if (attributeBridgeInstalled && isAuthority() && hostEntity() instanceof LivingEntity living) {
            VanillaAttributeBridge.reconcileVitals(this, living);
        }
    }

    /** {@link #agreedMaxHealthBase}, for {@link VanillaAttributeBridge}. */
    float agreedMaxHealthBase() {
        return agreedMaxHealthBase;
    }

    VanillaAttributeBridge.Totals totals() {
        return totals;
    }

    /**
     * {@code es:max_health} as the sets gave it when this loaded, at the authored level: what the body's ceiling follows
     * from one load to the next ({@code VanillaAttributeBridge.startVitals}). NaN with no max health.
     */
    private float setsMaxHealthBase = Float.NaN;

    float setsMaxHealthBase() {
        return setsMaxHealthBase;
    }

    void agreeMaxHealthBase(float base) {
        agreedMaxHealthBase = base;
    }

    // ---- taking Minecraft's damage sequence over (doc 33 §18) ---------------------------------

    /**
     * Whether this component is delivering a heal an effect worked out — a heal has no source object to say so, as a
     * hit's {@link EsDamageSource} does.
     */
    private boolean computedHeal;

    /** @return whether this component is in the middle of delivering a heal it already worked out */
    public boolean isOwnComputedHeal() {
        return computedHeal;
    }

    @Override
    public void knockback(float amount, EffectSpec spec) {
        if (!(hostEntity() instanceof LivingEntity living) || living.level() == null) {
            return;
        }
        if (amount > 0f && !refusesDisplacement() && !standsFirm()) {
            Entity from = spec == null ? null : spec.context().instigator(living.level());
            double dx = from == null ? 0d : from.getX() - living.getX();
            double dz = from == null ? 0d : from.getZ() - living.getZ();
            Vec3 before = living.getDeltaMovement();
            living.knockback(amount, dx, dz);
            // a player is sent their own velocity only when marked (ServerEntity.sendChanges); hurt() marks it, and an
            // effect's shove comes with no hurt(). Only a shove that moved it: marked for nothing, the server's stale
            // velocity would be sent over the player's own
            if (!living.getDeltaMovement().equals(before)) {
                living.hurtMarked = true;
            }
        }
    }

    @Override
    public void knockup(float height, EffectSpec spec) {
        Entity body = hostEntity();
        if (body != null && !refusesDisplacement() && !standsFirm()) {
            Knockups.launch(body, height);
        }
    }

    /**
     * Whether an effect's shove or throw is refused: {@code state.invulnerable} takes no hit, nor does a body Minecraft
     * keeps from harm ({@link Knockups#keptFromHarm}), and Minecraft's own knockback is inside the {@code hurt()} that
     * refuses them ({@link VanillaDamageBridge#onIncomingDamageInvulnerable}) — an effect's, moving the body with no
     * {@code hurt()}, has to be refused here.
     */
    @Override
    public boolean refusesDisplacement() {
        Entity body = hostEntity();
        return hasTag(EsGameplayTags.STATE_INVULNERABLE) || body != null && Knockups.keptFromHarm(body);
    }

    /**
     * Super armour: the blow taken, the push not — an effect's shove or throw skipped while the effect itself lands, its
     * damage with it. Not part of {@link #refusesDisplacement}, which turns a knock-up effect away whole. The knock
     * components ask; every push of Minecraft's that counts knockback resistance is refused too
     * ({@link VanillaAttributeBridge#holdFirm}), a mob's blow, a Punch arrow and a script's push with it; a force or a
     * move a project queues itself checks the tag itself.
     */
    private boolean standsFirm() {
        return hasTag(EsGameplayTags.STATE_SUPER_ARMOR);
    }

    /**
     * What an incoming hit is worth, according to this body's own effect — every hit, ours and Minecraft's, once the
     * armour, resistance and enchantments and {@code es:damage_taken} have had it ({@link VanillaDamageBridge#onDamagePre}),
     * before absorption hearts. Run with a {@linkplain ActiveEffects#applyInto sink}: Minecraft is already inside
     * {@code hurt()}, so the effect does everything except move the health, and the number comes back for the
     * {@code DamageContainer}.
     *
     * <p>A hit our own code did not deal — {@code source} no {@link EsDamageSource} — carries
     * {@link BuiltInEffects#VANILLA_DAMAGE} as an asset tag of this one application, whatever the effect is: a
     * listener can tell a zombie's punch from a sword's effect under an effect the author named too.
     *
     * @param raw what the hit is worth before this body's effect has had a say
     * @return what it is worth after; {@code raw} unchanged when there is no usable effect
     */
    public float incomingDamage(@Nullable DamageSource source, float raw) {
        return incomingDamage(source == null ? null : source.getEntity(), raw, !(source instanceof EsDamageSource));
    }

    /** The same, for a hit with no {@code DamageSource} — an effect's on a body that is not living. */
    private float incomingDamage(@Nullable Entity attacker, float raw, boolean vanilla) {
        return runIncoming(
                incomingDamageEffect.ref(),
                BuiltInEffects.incomingDamage(),
                AttributeSets.DAMAGE,
                DamageExecution.DAMAGE_CALLER,
                attacker,
                raw,
                true,
                vanilla ? BuiltInEffects.VANILLA_DAMAGE : null);
    }

    /**
     * What an incoming heal is worth — {@link #incomingDamage}'s twin. Only Minecraft's heals come here (an effect's
     * is delivered past it, {@link #isOwnComputedHeal}), so every one carries {@link BuiltInEffects#VANILLA_HEALING}.
     */
    public float incomingHealing(float raw) {
        return runIncoming(
                incomingHealingEffect.ref(),
                BuiltInEffects.incomingHealing(),
                AttributeSets.HEALING,
                IncomingHealingExecution.HEALING_CALLER,
                null,
                raw,
                false,
                BuiltInEffects.VANILLA_HEALING);
    }

    /**
     * One pass of "a hit or heal arrived, what is it worth here".
     *
     * @param damage whether the sink's damage or its healing is the answer — the other is subtracted, so an
     *               incoming-damage effect that also heals nets out
     * @param vanilla the asset tag saying our own code did not make it, or null when it did
     */
    private float runIncoming(
            String ref,
            EffectDef builtIn,
            String meta,
            GameplayTag caller,
            @Nullable Entity attacker,
            float raw,
            boolean damage,
            @Nullable GameplayTag vanilla) {
        EffectDef def = ref.isBlank() ? builtIn : resolveEffect(ref);
        if (def == null) {
            WarnOnce.warn(
                    "incoming-effect-" + ref,
                    "no effect asset called '%s' — this body's incoming %s is Minecraft's",
                    ref,
                    meta);
            return raw;
        }
        if (!BuiltInEffects.produces(def, meta)) {
            // said once and the number left alone, rather than silently becoming zero: an effect with no such output is
            // almost always a mistake
            WarnOnce.warn(
                    "incoming-effect-mute-" + def.id(),
                    "'%s' is this body's incoming effect but writes no %s — "
                            + "leaving the number as Minecraft worked it out",
                    def.id(),
                    meta);
            return raw;
        }
        AbilitySystemComponent from = AbilitySystems.of(attacker);
        EffectSpec spec = new EffectSpec(
                        def, 1, EffectContext.from(attacker, attacker), from == null ? null : from.attributes())
                // this body's library: an incoming hit's effect is configured on the victim (incomingDamageEffect)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(from == null ? null : from.ownedTags())
                .setByCaller(caller, raw);
        if (vanilla != null) {
            spec.addDynamicAssetTags(GameplayTagContainer.of(vanilla));
        }
        float[] result = {0f};
        effects.applyInto(spec, attacker == null ? 0 : attacker.getId(), new ActiveEffects.MetaSink() {
            @Override
            public boolean damage(float amount, EffectSpec ignored) {
                result[0] += damage ? amount : -amount;
                return true;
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

    // ---- dying (doc 52 §4.18.7) ----

    /**
     * The last hit Minecraft finished with this tick, and what it took — the killing blow, when the body then died: a death
     * comes inside the same {@code hurt()} as the hit's {@code LivingDamageEvent.Post}.
     */
    @Nullable
    private DamageSource lastDamageSource;

    private float lastDamageTaken;

    /**
     * The body died — the death every Unreal project writes for itself, as Lyra's does: with {@link #clearsOnDeath} on
     * the teardown first ({@link #clearOnDeath}); then {@code state.dead}; then {@code event.death} to this body from its
     * killer, as Lyra's health component sends its {@code GameplayEvent.Death} — so a death ability that event triggers
     * starts after the teardown, on a body already dead. Last, {@code event.kill} to the killer's ability system, the
     * same event the other way round: what Lyra broadcasts as its elimination message, here sent where an ability can
     * be triggered by it. The two events are the body's ability system's to tell, once: one that stands aside only
     * tears down.
     */
    @Override
    public void onBodyDied(DamageSource source) {
        if (!isAuthority()) {
            return;
        }
        // what it was as it died, before the teardown takes its effects' tags away
        GameplayTagContainer wasTags = ownedTags();
        if (clearsOnDeath) {
            clearOnDeath();
        } else {
            // GASDocumentation's Effect.RemoveOnDeath: what says it ends with its body does, whatever else is kept
            removeActiveEffectsWithTags(GameplayTagContainer.of(EsGameplayTags.EFFECT_REMOVE_ON_DEATH));
        }
        addReplicatedTag(EsGameplayTags.STATE_DEAD);
        markStateDirty();
        if (standingAside) {
            return;
        }
        GameplayEventData death =
                deathEvent(source, hostEntity(), source == lastDamageSource ? lastDamageTaken : 0f, wasTags);
        handleGameplayEvent(death);
        AbilitySystemComponent killers = AbilitySystems.of(death.instigator());
        if (killers != null && killers != this) {
            killers.handleGameplayEvent(death.withTag(EsGameplayTags.EVENT_KILL));
        }
    }

    /**
     * {@code event.kill} for a body with no ability system of its own, which {@link #onBodyDied} never hears: a zombie
     * a player struck down. The same event, with no tags of the body's, as it carries none.
     *
     * @param blow the killing blow, as Minecraft took it
     */
    public static void onPlainBodyDied(Entity body, DamageSource source, float blow) {
        AbilitySystemComponent killers = AbilitySystems.of(source.getEntity());
        if (killers != null && killers.isAuthority()) {
            killers.handleGameplayEvent(
                    deathEvent(source, body, blow, GameplayTagContainer.EMPTY).withTag(EsGameplayTags.EVENT_KILL));
        }
    }

    /** While it holds {@code state.dying} — a death ability still playing — its dead body stays. */
    @Override
    public boolean holdsBody() {
        return hasTag(EsGameplayTags.STATE_DYING);
    }

    /**
     * {@code event.death}: the killer as instigator, the body as target, the killing blow as magnitude; the attack's tags
     * — what its attacker held as it was made, and what the effect says of itself — and context when it was an effect of
     * ours, else the killer's own tags.
     */
    private static GameplayEventData deathEvent(
            DamageSource source, Entity body, float blow, GameplayTagContainer targetTags) {
        Entity killer = source.getEntity();
        EffectSpec spec = source instanceof EsDamageSource ours ? ours.spec() : null;
        AbilitySystemComponent killers = AbilitySystems.of(killer);
        GameplayTagContainer killerTags = spec != null
                ? spec.aggregatedSourceTags()
                : killers != null ? killers.ownedTags() : GameplayTagContainer.EMPTY;
        return new GameplayEventData(
                EsGameplayTags.EVENT_DEATH,
                killer,
                body,
                blow,
                killerTags,
                targetTags,
                spec == null ? EffectContext.NONE : spec.context(),
                TargetDataHandle.EMPTY,
                null,
                null);
    }

    /** A hit Minecraft has finished with: what it took, kept for the death it may turn out to be. */
    public void recordDamageTaken(DamageSource source, float amount) {
        lastDamageSource = source;
        lastDamageTaken = amount;
    }

    // ---- poise (the es:poise set, es-builtin-res sheet) ----

    /**
     * Its {@code es:poise} reached 0: broken — its {@link #poiseBreakEffect} put on, and {@code event.poise.broken} told
     * to it, from whoever applied what wore it. The one rule poise has in code, as a death is health's: nothing else can
     * tell the number reached the bottom. Everything round it is effects — the wearing, the refill as the break ends,
     * coming back over time — so what a break does is a game's own (it stops nothing). The authority's, once while
     * broken.
     *
     * <p>A break that does not go on — refused (an immunity to debuffs), the body broken already by something else,
     * whose end refills nothing, or a break effect named that is not in the library — is no break: poise is refilled at
     * once and nobody told, or it would stay at 0 and never break again.
     */
    private void breakPoise() {
        String ref = poiseBreakEffect();
        if (!isAuthority() || getGameplayEffectCount(ref) > 0) {
            return;
        }
        ActiveEffects.ModCallback writing = effects.currentModCallback(AttributeSets.POISE);
        EffectSpec spec = writing == null ? null : writing.spec();
        EffectDef broken = null;
        if (!hasTag(EsGameplayTags.STATE_POISE_BROKEN)) {
            broken = resolveEffect(ref);
            if (broken == null) {
                WarnOnce.warn(
                        "poise-break-effect-" + ref,
                        "no effect asset called '%s' — this body's poise was refilled rather than broken",
                        ref);
            }
        }
        if (broken == null || !applyEffectToSelf(broken)) {
            EffectDef refill = resolveEffect(StandardEffects.POISE_REFILL);
            if (refill != null) {
                applyEffectToSelf(refill);
            }
            return;
        }
        Entity body = hostEntity();
        Entity breaker = spec == null || body == null ? null : spec.context().instigator(body.level());
        handleGameplayEvent(new GameplayEventData(
                EsGameplayTags.EVENT_POISE_BROKEN,
                breaker,
                body,
                0f,
                spec == null ? GameplayTagContainer.EMPTY : spec.aggregatedSourceTags(),
                ownedTags(),
                spec == null ? EffectContext.NONE : spec.context(),
                TargetDataHandle.EMPTY,
                null,
                null));
    }

    /**
     * The teardown {@link #clearsOnDeath} asks for when this body dies — every running ability cancelled but one that
     * says it survives death ({@code ability.behavior.survives_death}), every effect gone. With it off, only effects
     * that say they end with their body ({@code effect.remove_on_death}) go ({@link #onBodyDied}).
     *
     * <p>Cancelled, and only those that may be: Unreal has no death handling of its own, and every cancel it offers —
     * {@code CancelAbilities}, {@code CancelAllAbilities} — leaves an uncancellable run running. Abilities before
     * effects, as a Lyra-style death does it: an ability's {@code On End} may read an attribute.
     */
    public void clearOnDeath() {
        for (AbilitySpec spec : List.copyOf(abilities)) {
            // Lyra's Ability.Behavior.SurvivesDeath: what says it outlives its body is left running
            if (spec.isActive()
                    && !spec.def().settings().assetTags().hasTag(EsGameplayTags.ABILITY_BEHAVIOR_SURVIVES_DEATH)) {
                cancelAbilitySpec(spec, null);
            }
        }
        effects.clear();
        markStateDirty();
    }

    /**
     * Copies Minecraft's health onto ours, after Minecraft has had the last word on a write of ours — it clamps, a totem
     * answers. Health and not max health: the ceiling is {@link VanillaAttributeBridge#reconcileVitals}'s, which knows
     * which part of it is our own modifier.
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
     * Puts {@code effect} on this body. The authority's, or a client's prediction inside a prediction window
     * ({@link #applyEffect(EffectSpec, int, PredictionKey)}); outside one a client applies nothing.
     *
     * @return true if it applied
     */
    public boolean applyEffectToSelf(EffectDef effect) {
        return applyEffectToSelf(effect, 1);
    }

    /**
     * The same, at a level — what every {@code SCALABLE_FLOAT} magnitude with a curve reads. A caller with an ability in
     * hand must pass its level.
     */
    public boolean applyEffectToSelf(EffectDef effect, int level) {
        return applyEffectToSelf(effect, level, 1);
    }

    /**
     * The same, worth {@code stacks} stacks — Unreal's {@code ApplyGameplayEffectToOwner}'s third argument: one
     * application, the stacking policies asked once ({@link EffectSpec#withStacks}).
     */
    public boolean applyEffectToSelf(EffectDef effect, int level, int stacks) {
        return effect != null
                && applyEffect(
                                makeOutgoingSpec(effect, level, EffectContext.NONE)
                                        .withStacks(stacks),
                                0)
                        >= 0;
    }

    /**
     * A spec of {@code effect} from this body, to be filled in and then applied — Unreal's
     * {@code UAbilitySystemComponent::MakeOutgoingSpec}: this body is the source (its numbers, and its library for what
     * the effect names in turn). Set-by-caller numbers go in next ({@link EffectSpec#setByCaller}), then
     * {@link #applyEffect(EffectSpec, int, PredictionKey)}.
     */
    public EffectSpec makeOutgoingSpec(EffectDef effect, int level, @Nullable EffectContext context) {
        return new EffectSpec(effect, level, context == null ? EffectContext.NONE : context, attributes)
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags());
    }

    // ---- effects, from a script (doc 47): the body the call is made on is the SOURCE ----
    //
    // As Unreal's ApplyGameplayEffectToTarget: the component the function is called on applies the effect — its
    // numbers, its library — and the target is who receives it; mixing them up would read the victim's stats. Unwired,
    // the call is the script's own body's.

    /**
     * Puts an effect on this body, from this body, at a level. The effect is named by its library reference and read
     * through this body's library.
     *
     * <p>Applying is the server's, as attributes are the server's: on a client the effect goes on only as a prediction,
     * inside an ability's prediction window; anywhere else nothing happens and a warning is logged once.
     *
     * @param gameplayEffectClass the effect
     * @param level               the effect's level — what every scalable magnitude in it reads
     * @param stacks              how many stacks this one application is worth; not the same as applying it that many
     *                            times, which asks its stacking rules that many times
     * @return the active effect's handle — what Remove Active Gameplay Effect takes; 0 for an instant one that applied
     *         and left nothing behind, -1 when it did not apply
     * @implNote Unreal's {@code ApplyGameplayEffectToSelf}.
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectToSelf(
            ScriptContext context,
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
            @ScriptPin(defaultValue = "1") int level,
            @ScriptPin(defaultValue = "1") int stacks) {
        return applyFromScript(context, gameplayEffectClass, this, level, stacks, "Apply Gameplay Effect To Self");
    }

    /**
     * Puts an effect on another body, from this one, at a level. Unwired, the target is the body the hit this run
     * answers struck — what an On Hit is about; with no hit and no target nothing is applied.
     *
     * <p>Applying is the server's — see Apply Gameplay Effect To Self. A body with no Ability System component takes
     * nothing, and a warning is logged once (Apply Gameplay Effect To Targets reaches such a body).
     *
     * @param gameplayEffectClass the effect
     * @param targetEntity        who receives it
     * @param level               the effect's level — what every scalable magnitude in it reads
     * @param stacks              how many stacks this one application is worth
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     * @implNote Unreal's {@code ApplyGameplayEffectToTarget}, which does nothing without a target either. Titled To
     *           Entity, not To Target: an ability's own Apply Gameplay Effect To Target takes target data.
     */
    @ScriptCallable(displayName = "Apply Gameplay Effect To Entity", category = "es_effects")
    public int applyGameplayEffectToTarget(
            ScriptContext context,
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
            @Nullable Entity targetEntity,
            @ScriptPin(defaultValue = "1") int level,
            @ScriptPin(defaultValue = "1") int stacks) {
        AbilitySystemComponent receiver = receiverOf(context, targetEntity, "Apply Gameplay Effect To Entity");
        return receiver == null
                ? -1
                : applyFromScript(
                        context, gameplayEffectClass, receiver, level, stacks, "Apply Gameplay Effect To Entity");
    }

    /**
     * Puts one effect on every body in a list, from this body — what an area attack is made of: wire an overlap's, a
     * trace's or a sweep's bodies straight in. Each body gets its own context. A body with no Ability System component
     * takes it too, as an attack window's hit effect reaches one; Apply Gameplay Effect To Entity, by contrast, applies
     * nothing to such a body.
     *
     * <p>Every body in the list takes it, this one too: the overlap and trace functions leave it out with Ignore Self,
     * and a list that names it on purpose means it. The server's — or the owning client's inside an ability's
     * prediction window, which predicts it; anywhere else a client applies nothing.
     *
     * @param gameplayEffectClass the effect
     * @param targets             the bodies
     * @param level               the effect's level
     * @param stacks              how many stacks each body takes at once
     * @return how many bodies took it
     * @implNote Unreal applies to a list through target data: Ability Target Data From Actor Array, then an ability's
     *           Apply Gameplay Effect To Target. Self is not left out, as in Unreal; the client predicts it as Unreal's
     *           {@code ApplyGameplayEffectSpecToTarget} does.
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectToTargets(
            ScriptContext context,
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
            List<Entity> targets,
            @ScriptPin(defaultValue = "1") int level,
            @ScriptPin(defaultValue = "1") int stacks) {
        if (targets.isEmpty() || gameplayEffectClass == null || gameplayEffectClass.isEmpty()) {
            return 0;
        }
        // through THIS body's library: the reference was typed into a graph on this prefab, so the asset is its
        EffectDef effect = GameplayAssets.get(ESAssetKinds.EFFECT, this, gameplayEffectClass);
        if (effect == null) {
            ESRpc.warnOnce(
                    "apply-to-targets-missing:" + gameplayEffectClass,
                    "Apply Gameplay Effect To Targets found no effect at '{}'",
                    gameplayEffectClass);
            return 0;
        }
        return applyEffectToTargets(
                TargetDataHandle.fromActors(targets, false), effect, level, stacks, scriptEffectContext(context), null);
    }

    /**
     * A spec of an effect from this body, to be filled in before it is applied: Set Effect Parameter, then Apply
     * Gameplay Effect Spec To Entity. This body is its source: its numbers, its library, the ability the run
     * is inside and the hit it is answering.
     *
     * @param gameplayEffectClass the effect
     * @param level               the effect's level
     * @return the spec; nothing when the effect is not in the library
     * @implNote Unreal's {@code MakeOutgoingSpec}.
     */
    @Nullable
    @ScriptCallable(name = "makeOutgoingSpec", pure = true, category = "es_effects")
    public EffectSpec makeOutgoingSpecFromScript(
            ScriptContext context,
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffectClass,
            @ScriptPin(defaultValue = "1") int level) {
        if (gameplayEffectClass == null || gameplayEffectClass.isEmpty()) {
            return null;
        }
        EffectDef def = GameplayAssets.get(ESAssetKinds.EFFECT, this, gameplayEffectClass);
        if (def == null) {
            ESRpc.warnOnce(
                    "make-spec-missing:" + gameplayEffectClass,
                    "Make Outgoing Spec names '{}', which is not an effect in the library",
                    gameplayEffectClass);
            return null;
        }
        return makeOutgoingSpec(def, level, scriptEffectContext(context));
    }

    /**
     * Puts on this body a spec Make Outgoing Spec made. The authority rule is Apply Gameplay Effect To Self's.
     *
     * @param specHandle the spec
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     * @implNote Unreal's {@code ApplyGameplayEffectSpecToSelf}.
     */
    @ScriptCallable(category = "es_effects")
    public int applyGameplayEffectSpecToSelf(
            ScriptContext context, @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle) {
        return specHandle == null
                ? -1
                : applySpecFromScript(context, specHandle, this, "Apply Gameplay Effect Spec To Self");
    }

    /**
     * Puts on another body a spec Make Outgoing Spec made. Unwired, the target is the body the hit this run answers
     * struck, else nobody — as Apply Gameplay Effect To Entity's.
     *
     * @param specHandle   the spec
     * @param targetEntity who receives it
     * @return the active effect's handle — see Apply Gameplay Effect To Self
     * @implNote Unreal's {@code ApplyGameplayEffectSpecToTarget}; titled To Entity as Apply Gameplay Effect To Entity
     *           is.
     */
    @ScriptCallable(displayName = "Apply Gameplay Effect Spec To Entity", category = "es_effects")
    public int applyGameplayEffectSpecToTarget(
            ScriptContext context,
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle,
            @Nullable Entity targetEntity) {
        AbilitySystemComponent receiver =
                specHandle == null ? null : receiverOf(context, targetEntity, "Apply Gameplay Effect Spec To Entity");
        return receiver == null
                ? -1
                : applySpecFromScript(context, specHandle, receiver, "Apply Gameplay Effect Spec To Entity");
    }

    /**
     * Takes one active effect off by the handle an apply gave back. By handle, as that is the only form that can mean
     * this one: two copies of one asset from two casters are two active effects.
     *
     * @param handle         the active effect
     * @param stacksToRemove how many of its stacks; -1, or as many as it has, for the whole effect — fewer only take the
     *                       count down, which is no removal: nothing that comes with one, its "removed" included, is set
     *                       off
     * @return whether there was such an effect to take stacks off — true for a count taken down too
     * @implNote Unreal's {@code RemoveActiveGameplayEffect}, which answers true for a count taken down too.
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
     * Takes off every active effect of one definition — and with an instigator, only the ones it applied.
     *
     * @param gameplayEffect                   the effect
     * @param instigatorAbilitySystemComponent only what this body applied; unwired, whoever applied it
     * @param stacksToRemove                   how many stacks of each; -1 for all of them
     * @implNote Unreal's {@code RemoveActiveGameplayEffectBySourceEffect}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void removeActiveGameplayEffectBySourceEffect(
            @ScriptPin(kind = "asset:" + ESAssetKinds.EFFECT_ID) String gameplayEffect,
            @Nullable AbilitySystemComponent instigatorAbilitySystemComponent,
            @ScriptPin(defaultValue = "-1") int stacksToRemove) {
        if (gameplayEffect == null || gameplayEffect.isEmpty()) {
            return;
        }
        int instigator = instigatorAbilitySystemComponent == null
                ? 0
                : instigatorAbilitySystemComponent.hostEntity() == null
                        ? -1
                        : instigatorAbilitySystemComponent.hostEntity().getId();
        String id = EffectDef.idOf(gameplayEffect);
        removeActiveEffects(
                EffectQuery.matching(effect -> id.equals(effect.def().id())
                        && (instigatorAbilitySystemComponent == null
                                || effect.spec().context().instigatorId() == instigator)),
                stacksToRemove);
    }

    /**
     * Takes off every active effect that answers {@code query} — Unreal's {@code RemoveActiveEffects}, the authority's
     * alone.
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
     * Takes off every active effect whose asset tags hold any of these.
     *
     * @param tags any of these
     * @return how many came off
     * @implNote Unreal's {@code RemoveActiveEffectsWithTags}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyEffectTags(tags), -1);
    }

    /**
     * Takes off every active effect whose source spec tags hold any of these. Those are the tags its application
     * carries: its effect's asset tags, those added when it was applied, and those passed on to it — an ability's own
     * apply nodes pass on the ability's asset tags.
     *
     * @param tags any of these
     * @return how many came off
     * @implNote Unreal's {@code RemoveActiveEffectsWithSourceTags}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithSourceTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnySourceSpecTags(tags), -1);
    }

    /**
     * Takes off every active effect whose asset or granted tags hold any of these.
     *
     * @param tags any of these
     * @return how many came off
     * @implNote Unreal's {@code RemoveActiveEffectsWithAppliedTags}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithAppliedTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyOwningTags(tags), -1);
    }

    /**
     * Takes off every active effect whose asset or granted tags hold any of these — the same as Remove Active Effects
     * With Applied Tags.
     *
     * @param tags any of these
     * @return how many came off
     * @implNote Unreal's {@code RemoveActiveEffectsWithGrantedTags}, which asks the same query as its
     *           {@code RemoveActiveEffectsWithAppliedTags}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public int removeActiveEffectsWithGrantedTags(GameplayTagContainer tags) {
        return tags == null ? 0 : removeActiveEffects(EffectQuery.matchAnyOwningTags(tags), -1);
    }

    /**
     * The handles of every active effect that answers {@code query}. A client finds the copies it was sent and its own
     * predictions.
     *
     * @param query which; unwired, every one
     * @return their handles, in the order they went on
     * @implNote Unreal's {@code GetActiveEffects}, Get Active Gameplay Effects For Query.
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
     * The handles of every active effect whose asset tags hold all of these.
     *
     * @param tags all of these
     * @return their handles
     * @implNote Unreal's {@code GetActiveEffectsWithAllTags}.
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
            lasts.add(getActiveGameplayEffectTotalDuration(effect.handle()));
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
     * Sets an active effect's level: its modifiers worked out again at it. Its clock is left as it was: how long it
     * lasts and how often it ticks do not change.
     *
     * @param activeHandle the active effect
     * @param newLevel     its level from now on
     * @implNote Unreal's {@code SetActiveGameplayEffectLevel}. Its {@code FGameplayEffectSpec::SetLevel} works the
     *           duration and period out again into the spec while the timers set at application keep running on the
     *           old ones, so what it reports and when it ends disagree; ours keeps both as they were.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void setActiveGameplayEffectLevel(int activeHandle, int newLevel) {
        if (isAuthority() && effects.setLevel(activeHandle, newLevel)) {
            markStateDirty();
        }
    }

    /**
     * Sets the level of every active effect that answers {@code query}, as Set Active Gameplay Effect Level does for
     * one.
     *
     * @param query    which; unwired, every one
     * @param newLevel their level from now on
     * @implNote Unreal's {@code SetActiveGameplayEffectLevelUsingQuery}.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY)
    public void setActiveGameplayEffectLevelUsingQuery(@Nullable EffectQuery query, int newLevel) {
        for (ActiveEffect effect : effects.matching(query == null ? EffectQuery.EMPTY : query)) {
            setActiveGameplayEffectLevel(effect.handle(), newLevel);
        }
    }

    /**
     * Sets one parameter on an active effect: its modifiers worked out again with it.
     *
     * @param activeHandle   the active effect
     * @param setByCallerTag the number's tag
     * @param newValue       the number from now on
     * @implNote Unreal's {@code UpdateActiveGameplayEffectSetByCallerMagnitude}.
     */
    @ScriptCallable(
            category = "es_effects",
            side = ScriptSide.AUTHORITY_ONLY,
            displayName = "Update Active Effect Parameter",
            keywords = "set by caller")
    public void updateActiveGameplayEffectSetByCallerMagnitude(
            int activeHandle, @ScriptPin(name = "Parameter") GameplayTag setByCallerTag, float newValue) {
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
     * What one stack of an active effect's first modifier on {@code attribute} is worth, whatever the modifier's tag
     * requirements: -1 when it has no such modifier or there is no such effect. A client's copy gives what it was sent.
     *
     * @param handle    the active effect
     * @param attribute the attribute its modifier is on
     * @implNote Unreal's {@code GetGameplayEffectMagnitude}.
     */
    @ScriptCallable(category = "es_effects")
    public float getGameplayEffectMagnitude(int handle, AttributeRef attribute) {
        return attribute == null ? -1f : effects.magnitudeOf(handle, attribute.id());
    }

    /**
     * How many stacks an active effect has; 0 for none.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectStackCount}.
     */
    @ScriptCallable(category = "es_effects")
    public int getActiveGameplayEffectStackCount(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0 : effect.stacks();
    }

    /**
     * How many stacks its effect allows; 0 for none.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectStackLimitCount}.
     */
    @ScriptCallable(category = "es_effects")
    public int getActiveGameplayEffectStackLimitCount(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0 : effect.def().stackLimit();
    }

    /**
     * When an active effect's clock last started, in world seconds; 0 for none.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectStartTime} ({@code StartWorldTime}).
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectStartTime(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0f : effect.startTick() / 20f;
    }

    /**
     * When an active effect runs out, in world seconds: -1 for one that never does, 0 for none.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectExpectedEndTime} ({@code GetEndTime}).
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectExpectedEndTime(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        if (effect == null) {
            return 0f;
        }
        float lasts = getActiveGameplayEffectTotalDuration(activeHandle);
        return lasts < 0f ? -1f : effect.startTick() / 20f + lasts;
    }

    /**
     * The effect an active one is; empty for none.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetGameplayEffectFromActiveEffectHandle}.
     */
    @ScriptCallable(category = "es_effects")
    public String getGameplayEffectFromActiveEffectHandle(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? "" : effect.def().id();
    }

    /**
     * A line saying what an active effect is and how it stands: its effect, its stacks, its level and its time.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectDebugString} ({@code GetActiveGEDebugString}).
     */
    @ScriptCallable(category = "es_effects")
    public String getActiveGameplayEffectDebugString(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        if (effect == null) {
            return "";
        }
        return effect.def().id() + " [" + activeHandle + "] stacks " + effect.stacks() + ", level "
                + effect.spec().level() + ", "
                + (getActiveGameplayEffectTotalDuration(activeHandle) < 0f
                        ? "infinite"
                        : String.format(
                                Locale.ROOT,
                                "%.2fs of %.2fs left",
                                effects.timeRemaining(effect),
                                getActiveGameplayEffectTotalDuration(activeHandle)))
                + (effect.isInhibited() ? ", inhibited" : "");
    }

    /**
     * Takes off every active effect whose asset tags match a query — what a cure is made of. Asked of the effect's asset
     * tags, its own and the ones its application was given, not of what it grants the body: "cure poison" is about
     * which effects are poisons.
     *
     * @param query the query
     * @return how many came off
     * @implNote Unreal's {@code RemoveActiveEffects} with an asset tag query.
     */
    @ScriptCallable(category = "es_effects", side = ScriptSide.AUTHORITY_ONLY, keywords = "cure")
    public int removeActiveEffectsMatchingQuery(GameplayTagQuery query) {
        return removeEffectsMatching(query);
    }

    /**
     * How many stacks of an effect the body carries, and the "has it?" question too: compare it to zero. A client knows
     * only what the server told it: every client under Full, the owner under Mixed, nobody under Minimal.
     *
     * @param sourceGameplayEffect the effect
     * @implNote Unreal's {@code GetGameplayEffectCount}.
     */
    @ScriptCallable(pure = true, category = "es_effects")
    public int getGameplayEffectCount(
            @ScriptPin(name = "Effect", kind = "asset:" + ESAssetKinds.EFFECT_ID) String sourceGameplayEffect) {
        return sourceGameplayEffect == null || sourceGameplayEffect.isEmpty() ? 0 : effectStacks(sourceGameplayEffect);
    }

    /**
     * How long an active effect has left, in seconds. -1 for one that never runs out, 0 for no such effect. A handle is
     * this copy's own: a client's predicted one is gone once the server's answer arrives under a handle of its own.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectRemainingDuration}.
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectRemainingDuration(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        return effect == null ? 0f : effects.timeRemaining(effect);
    }

    /**
     * How long an active effect lasts in all, in seconds. -1 for one that never runs out, 0 for no such effect.
     *
     * @param activeHandle the active effect
     * @implNote Unreal's {@code GetActiveGameplayEffectTotalDuration}.
     */
    @ScriptCallable(category = "es_effects")
    public float getActiveGameplayEffectTotalDuration(int activeHandle) {
        ActiveEffect effect = effects.byHandle(activeHandle);
        if (effect == null) {
            return 0f;
        }
        return effect.def().duration() == EffectDuration.HAS_DURATION ? effect.durationSeconds() : -1f;
    }

    /**
     * The number gameplay reads off one of the body's attributes: its base seen through every modifier on it. 0 for an
     * attribute the body has not got. A client reads what the server sent.
     *
     * @param attribute the attribute, {@code es:health} style
     * @implNote Unreal's {@code GetFloatAttribute}.
     */
    @ScriptCallable(pure = true, category = "es_attributes")
    public float getFloatAttribute(AttributeRef attribute) {
        return attribute == null ? 0f : attributes.current(attribute.id());
    }

    /**
     * An attribute's base: what permanent changes have left it at, before any modifier.
     *
     * @param attribute the attribute, {@code es:health} style
     * @implNote Unreal's {@code GetFloatAttributeBase}.
     */
    @ScriptCallable(pure = true, category = "es_attributes")
    public float getFloatAttributeBase(AttributeRef attribute) {
        return attribute == null ? 0f : attributes.base(attribute.id());
    }

    /**
     * Who an effect a script sends lands on: the entity named, else the body the hit this run answers struck, else
     * nobody. A body named that has no ability system is nobody too — never the sender.
     */
    @Nullable
    private AbilitySystemComponent receiverOf(@Nullable ScriptContext context, @Nullable Entity named, String what) {
        if (named == null) {
            Hit hit = context == null ? null : context.extra(Hit.class);
            named = hit == null ? null : hit.target();
        }
        if (named == null) {
            // nobody, as Unreal's with no target — not this body: a target variable that emptied when its body died
            // must not turn the effect on the one sending it
            ESRpc.warnOnce(
                    "apply-effect-no-target:" + what,
                    "{} had no target, and no hit this run answers — nothing "
                            + "was applied; Apply Gameplay Effect To Self is the one for this body",
                    what);
            return null;
        }
        AbilitySystemComponent system = AbilitySystems.of(Body.ownerOf(named));
        if (system == null) {
            ESRpc.warnOnce(
                    "apply-effect-victim-no-asc:" + named.getType(),
                    "{} was aimed at a {}, which carries no Ability System component; it has no attributes to change",
                    what,
                    named.getType());
        }
        return system;
    }

    /** One effect from this body onto {@code receiver} — the reference read through this body's library. */
    private int applyFromScript(
            ScriptContext context,
            @Nullable String ref,
            AbilitySystemComponent receiver,
            int level,
            int stacks,
            String what) {
        if (ref == null || ref.isEmpty()) {
            return -1;
        }
        // through the source's library, not the receiver's: the receiver may be a mob from another mod with no
        // library at all
        EffectDef def = GameplayAssets.get(ESAssetKinds.EFFECT, this, ref);
        if (def == null) {
            ESRpc.warnOnce(
                    "apply-effect-missing:" + ref, "{} names '{}', which is not an effect in the library", what, ref);
            return -1;
        }
        EffectSpec spec = new EffectSpec(def, level, scriptEffectContext(context), attributes)
                // the library it came out of travels with it, so what this one names is looked up where it was
                .fromLibrary(this::resolveEffect, this::calculation)
                .captureSourceTags(ownedTags())
                .withStacks(stacks);
        return applySpecFromScript(context, spec, receiver, what);
    }

    private int applySpecFromScript(
            ScriptContext context, EffectSpec spec, AbilitySystemComponent receiver, String what) {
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
                ESRpc.warnOnce(
                        "apply-effect-client:" + what,
                        "{} ran on a client outside a prediction window and did "
                                + "nothing: attributes are the server's. Gate the graph on Has Authority.",
                        what);
            }
            return null;
        }
        return key;
    }

    /**
     * Whether an effect a script puts on this body could go on now — the authority, or a prediction inside this body's
     * window; said once when not, as {@link #applyGameplayEffectSpecToSelf} says it. What an ability asks before it makes
     * the spec, as Unreal's {@code HasAuthorityOrPredictionKey} comes first.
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
     * authority, or the caster's prediction when the project predicts effects on targets.
     */
    boolean mayApplyToTargets() {
        return isAuthority() || targetPredictionKey().isValidForMorePrediction();
    }

    /**
     * The context an effect a grant's ability makes starts from, asked of the grant — Unreal's
     * {@code MakeEffectContext}: this body as instigator and causer, the ability and the grant's level, and what the
     * grant came from. What its cost is checked with; a run's own is {@link AbilityActivation#makeEffectContext}.
     */
    public EffectContext abilityEffectContext(AbilitySpec grant) {
        Entity body = hostEntity();
        EffectContext context =
                EffectContext.from(body, body).withAbility(grant.def().id(), grant.level());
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
            // and what its grant came from, as the ability's own MakeEffectContext says
            made = running.withGrantSource(made.withAbility(running.spec().def().id(), running.level()));
        }
        Hit hit = context == null ? null : context.extra(Hit.class);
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
     * Puts one effect on everything the aim names — Unreal's {@code FGameplayAbilityTargetData::ApplyGameplayEffectSpec},
     * what makes an area attack a thing an author writes once (doc 33 §28). This body is the source every time. The
     * server's, or a client's predicting under the targeting's key. A body with no ability system still takes it,
     * through {@code PlainBodyTarget}.
     *
     * <p>Each body gets its own context — Unreal's {@code ApplyGameplayEffectSpec} duplicates the context per target
     * and writes that entry's target data onto it ({@link TargetData#addTo}), "because otherwise the targeting info
     * gets accumulated and things take damage multiple times".
     *
     * <p>The caster is not skipped, as in Unreal: leaving yourself out is {@code Filter Target Data} with
     * {@code No Self}.
     *
     * @return how many bodies it was applied to
     */
    public int applyEffectToTargets(TargetDataHandle targets, EffectDef effect, int level) {
        return applyEffectToTargets(targets, effect, level, 1);
    }

    /** The same, each application worth {@code stacks} stacks — Unreal's {@code ApplyGameplayEffectToTarget}. */
    public int applyEffectToTargets(TargetDataHandle targets, EffectDef effect, int level, int stacks) {
        return applyEffectToTargets(
                targets, effect, level, stacks, EffectContext.from(hostEntity(), hostEntity()), null);
    }

    /**
     * The same from a context the caller made — the ability's, carrying its id and level — each
     * application's handle added to {@code handles} when given. Unreal's
     * {@code K2_ApplyGameplayEffectSpecToTarget} answers them the same way.
     *
     * <p>A body with no ability system still takes it (see above) but has no handle to give back, so
     * {@code handles} can be shorter than the count.
     */
    public int applyEffectToTargets(
            TargetDataHandle targets,
            EffectDef effect,
            int level,
            int stacks,
            EffectContext context,
            @Nullable List<Integer> handles) {
        if (effect == null) {
            return 0;
        }
        return applyToTargets(
                targets, handles, entry -> new EffectSpec(effect, level, entry.addTo(context, false), attributes)
                        .fromLibrary(this::resolveEffect, this::calculation)
                        .captureSourceTags(ownedTags())
                        .withStacks(stacks));
    }

    /**
     * A spec a script made, on every body the target data names — Unreal's {@code K2_ApplyGameplayEffectSpecToTarget}:
     * for each body a copy whose context is the spec's with that entry's hit and origin added, so two bodies are never
     * told each other's hit. The same window as {@link #applyEffectToTargets}, and the same bodies.
     *
     * @param handles each application's handle is added to it, when given
     * @return how many bodies it was applied to
     */
    public int applySpecToTargets(
            TargetDataHandle targets, @Nullable EffectSpec spec, @Nullable List<Integer> handles) {
        if (spec == null) {
            return 0;
        }
        return applyToTargets(targets, handles, entry -> spec.copyWithContext(entry.addTo(spec.context(), false)));
    }

    private int applyToTargets(
            @Nullable TargetDataHandle targets,
            @Nullable List<Integer> handles,
            Function<TargetData, EffectSpec> specFor) {
        // Unreal's ApplyGameplayEffectSpecToTarget: the server, or a client predicting under this body's window
        PredictionKey key = targetPredictionKey();
        if (targets == null || targets.isEmpty() || !isAuthority() && !key.isValidForMorePrediction()) {
            return 0;
        }
        int applied = 0;
        int sourceId = hostEntity() == null ? 0 : hostEntity().getId();
        for (TargetData entry : targets.entries()) {
            for (Entity named : entry.actors()) {
                Entity actor = Body.ownerOf(named);
                // one spec per target: a spec carries the magnitudes it captured, and one that snapshots the
                // victim's armour would otherwise read the first victim's for all of them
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
                // counted only when it landed — the count is the node's output. A body with no ability system has
                // nothing a client could predict into
                if (isAuthority() && PlainBodyTarget.applyTo(actor, hostEntity(), spec, sourceId)) {
                    applied++;
                }
            }
        }
        return applied;
    }

    // ---- the network half (doc 41 §17.10): which copy runs an ability, and how the two agree ----

    static final String SERVER_TRY_ACTIVATE = "server_try_activate";
    /** Ours (doc 57): a press that waits for a window, sent as it is pressed ({@link #serverWaitToActivateAbility}). */
    static final String SERVER_WAIT_TO_ACTIVATE = "server_wait_to_activate";

    static final String CLIENT_TRY_ACTIVATE = "client_try_activate";
    static final String CLIENT_ACTIVATE_SUCCEED = "client_activate_succeed";
    static final String CLIENT_ACTIVATE_FAILED = "client_activate_failed";
    static final String SERVER_END_ABILITY = "server_end_ability";
    static final String SERVER_CANCEL_ABILITY = "server_cancel_ability";
    static final String SERVER_SET_INPUT_PRESSED = "server_set_input_pressed";
    static final String SERVER_SET_INPUT_RELEASED = "server_set_input_released";
    static final String CLIENT_END_ABILITY = "client_end_ability";
    static final String CLIENT_CANCEL_ABILITY = "client_cancel_ability";
    /** Ours (doc 57 §11.5): a press the owner's combo went on with, under the key it predicted the next move under. */
    static final String SERVER_COMBO_PRESS = "server_combo_press";
    /** Ours: the owner's combo began the move a press of it waited at the cancel point to go on to. */
    static final String SERVER_COMBO_WENT_ON = "server_combo_went_on";
    /** Ours: the server would not go on with it — the client's run told, and what it predicted under the key taken back. */
    static final String CLIENT_COMBO_REJECTED = "client_combo_rejected";

    /** How many acknowledgements the owner's client is shown at once — Unreal's {@code KeyRingBufferSize}. */
    public static final int KEY_RING = 32;
    /**
     * How far behind the key just acknowledged a pending one may be before it is given up on —
     * Unreal's {@code AbilitySystem.PredictionKey.MaxStaleKeysBeforeAck}: the ring times four local
     * players.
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
    private record PendingActivation(
            int handle, PredictionKey key, @Nullable GameplayEventData event, boolean partiallyActivated) {}

    private final List<PendingActivation> pendingServerActivatedAbilities = new ArrayList<>(0);

    public PredictionKey scopedPredictionKey() {
        return scopedPredictionKey;
    }

    /** {@link ScopedPredictionWindow}'s alone — a key set by hand is a key nobody puts back. */
    void setScopedPredictionKey(PredictionKey key) {
        scopedPredictionKey = key == null ? PredictionKey.NONE : key;
    }

    /**
     * Unreal's {@code InvalidateClientPredictionKey}: the key in force is dropped. Not put back when the window
     * closes — the window restores what was there before it opened, which is what Unreal's does too.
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
     * The key an effect this body puts on somebody else is predicted under: its own window's, when the project
     * predicts effects on targets ({@link AbilitySystemSettings#predictTargetGameplayEffects}, on by default as
     * Unreal's is); none otherwise, and the server's answer is the first the client sees of it.
     */
    public PredictionKey targetPredictionKey() {
        PredictionKey key =
                AbilitySystemSettings.predictTargetGameplayEffects ? predictionKeyForNewAction() : PredictionKey.NONE;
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
     * How many activations a client has asked this body's server copy for — for the debugger and tests: a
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
     * A client asks the server to run an ability — Unreal's {@code InternalServerTryActivateAbility}.
     *
     * <p>Refused before any window for a grant the server does not have and for an ability the client may not start,
     * so those two are never acknowledged; anything refused later is, as in Unreal. What its body throws as it starts
     * is said and gone past ({@link #remoteStartThrew}).
     *
     * <p>Ours (doc 57): the client started it already, so the interruptible windows count its lead
     * ({@link AbilitySystemSettings#interruptWindowSlackSeconds}); one they still refuse is refused. Its combos caught up
     * first ({@link #catchUpCombos}): the windows it asks are those of the move the client is in.
     */
    public void serverTryActivateAbility(
            int handle, boolean inputPressed, PredictionKey key, @Nullable GameplayEventData event) {
        followTheSteeringPlayer(); // who asks may have got on since the last tick
        catchUpCombos();
        serverActivationRequests++;
        if (acceptsClientRequest(handle, key)) {
            askForClient(handle, key, event, false);
        }
    }

    /**
     * A client asks the server to start an ability as the server's play lets it in — ours (doc 57), no Unreal
     * counterpart: a press refused on the client only by the interruptible windows of what it would cancel, and waiting
     * there ({@link AbilitySettings#bufferSeconds}). Sent as it is pressed, under the key the client will predict it
     * under once its own play lets it in — none for one the server runs. The server starts it as its own play reaches
     * the window, with no lead counted, or as soon as the client is heard acting under its key ({@link #startIfHeld}), or
     * refuses it once it waited as long as it may; until then it is held, unanswered and not acknowledged. What the
     * client asks meanwhile is answered as it comes.
     */
    public void serverWaitToActivateAbility(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        followTheSteeringPlayer();
        catchUpCombos();
        serverActivationRequests++;
        if (acceptsClientRequest(handle, key)) {
            askForClient(handle, key, event, true);
        }
    }

    /** Whether a client may ask for this grant at all — refused and told otherwise, before any window. */
    private boolean acceptsClientRequest(int handle, PredictionKey key) {
        AbilitySpec spec = ability(handle);
        if (spec == null) {
            // "Can potentially happen in race conditions where client tries to activate ability that is
            // removed server side before it is received"
            rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
            return false;
        }
        if (spec.def().settings().net().securityPolicy().refusesClientExecution()) {
            WarnOnce.warn(
                    "ability-security-execution-" + spec.def().id(),
                    "a client asked to start '{}', whose security policy lets only the server start it; refused",
                    spec.def().id());
            rpc(CLIENT_ACTIVATE_FAILED, handle, key.current());
            return false;
        }
        return true;
    }

    /**
     * A start the other side asked for threw as it started — said once and gone past, as {@link #triggeredThrew}: nobody
     * here asked for it, so the network's reading goes on. What throws before anything is told (a gate, the making of
     * the instance) refuses the start instead: a client's request is answered so; the server's word on a client is not,
     * as Unreal's client missing its instance answers nothing.
     */
    private void remoteStartThrew(int handle, String startedBy, Throwable thrown) {
        AbilitySpec spec = ability(handle);
        String named = spec == null ? "#" + handle : spec.def().id();
        WarnOnce.warn(
                "ability-remote-threw-" + threwAt(named, thrown),
                thrown,
                "'{}', started by {}, threw as it started; it was gone past",
                named,
                startedBy);
    }

    /**
     * The server hands this client an ability to start — Unreal's {@code ClientTryActivateAbility}:
     * a locally run ability asked for on the server. Held until the grant arrives when it has not yet. What its body
     * throws as it starts is said and gone past ({@link #remoteStartThrew}).
     */
    public void clientTryActivateAbility(int handle) {
        try {
            clientTryActivate(handle);
        } catch (Exception | LinkageError e) {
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
     * The server ran it — Unreal's {@code ClientActivateAbilitySucceedWithEventData}. A run this client predicted is
     * confirmed; one it has not started (a {@code ServerInitiated} ability) starts now — without asking the gates
     * again, as in Unreal: the server has already decided. What its body throws as it starts is said and gone past
     * ({@link #remoteStartThrew}).
     */
    public void clientActivateAbilitySucceed(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        try {
            clientActivateSucceeded(handle, key, event);
        } catch (Exception | LinkageError e) {
            remoteStartThrew(handle, "the server", e);
        }
    }

    /** {@link #clientActivateAbilitySucceed}, what it throws let through — for a start that waited for its grant. */
    private void clientActivateSucceeded(int handle, PredictionKey key, @Nullable GameplayEventData event) {
        if (!isActive()) {
            // switched off here: nothing is made or run for it, and the server is not answered — the run is the
            // server's; Unreal's client returns as quietly when its owner is gone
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
            BufferedStart sent = answeredSent(handle, key.current());
            if (run == null && sent != null) {
                // ours (doc 57): a press that waited for a window here, which the server let in first (waitForWindow) —
                // predicted now under the key it was sent with, its windows not asked again, and confirmed
                internalTryActivate(handle, PredictionKey.NONE, sent.event(), Asked.LET_IN, sent.key());
                run = runningUnder(handle, key.current());
            }
            if (run != null) {
                run.confirmActivateSucceed();
            }
            // otherwise it "was confirmed by server but no longer exists on client" — nothing to do
            return;
        }
        // a server-initiated run starts here now: on the grant's one instance, or a new one
        AbilityActivation activation;
        try {
            madeAsGiven(spec);
            if (ability(handle) != spec || !isActive()) {
                return; // its giving let it go — see internalTryActivateAbility
            }
            activation = net.instancedPerActor() ? abilitySource(spec) : AbilityActivation.of(this, spec);
        } catch (Exception | LinkageError e) {
            couldNotMake(spec, e);
            return;
        }
        if (activation == null || !activation.hasEntry()) {
            return;
        }
        if (net.instancedPerActor() && spec.isActive()) {
            // Unreal starts its one instance again on top of itself here. Normally the server's end of the last run
            // arrives first; when it does not, the stale run is let go rather than two runs sharing one instance — and
            // nothing is started on a body its On End let go of, as the retrigger in internalTryActivateAbility
            activation.end(false, false);
            if (spec.isActive() || !isKept()) {
                return;
            }
        }
        activation.setActivated(
                AbilityActivation.ActivationMode.CONFIRMED, key.isServerInitiated() ? key : PredictionKey.NONE, true);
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
     * The server refused what this client predicted — Unreal's {@code ClientActivateAbilityFailed}: everything filed
     * under the key is told (a montage stops), and the run is marked rejected and ended — which sends the end up, as
     * Unreal's {@code K2_EndAbility} does, and the server ignores it.
     */
    public void clientActivateAbilityFailed(int handle, int key) {
        if (key > 0) {
            PredictionKeyDelegates.broadcastRejectedDelegate(key);
        }
        // ours (doc 57): a press that waited for a window, refused where it was held — it waits here no longer
        answeredSent(handle, key);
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
     * <p>Each one that throws as it starts is said and let go: this runs while reading the server's state, and the
     * rest of the message is still to read. What is kept is what {@link #triggeredThrew} keeps.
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
            } catch (Exception | LinkageError e) {
                AbilitySpec spec = ability(info.handle());
                String named = spec == null ? "#" + info.handle() : spec.def().id();
                WarnOnce.warn(
                        "ability-pending-threw-" + threwAt(named, e),
                        e,
                        "'{}', started by the server and waiting for its grant, threw as it started; the rest of what the "
                                + "server sent is read all the same",
                        named);
            }
            if (!pendingServerActivatedAbilities.isEmpty()) {
                WarnOnce.warn(
                        "ability-pending-dropped-" + info.handle(),
                        "the server started ability #{} on this client, and its grant still had not arrived "
                                + "when the next ones did; the activation is dropped",
                        info.handle());
                pendingServerActivatedAbilities.clear();
            }
        }
    }

    // -- ending: the other side is told, and a run ended by the other side --

    /**
     * Tells the other side a run ended — Unreal's {@code ReplicateEndOrCancelAbility}: only for the two policies that
     * run on both sides, and from a client unless its security policy keeps ending to the server. Whether it is told
     * at all is {@link #tellsTheOtherSide}'s.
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
                rpc(
                        cancelled ? CLIENT_CANCEL_ABILITY : CLIENT_END_ABILITY,
                        handle,
                        key.current(),
                        key.isServerInitiated());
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
     * Whether what this copy's runs do is told to the other side now:
     * <ul>
     *   <li>not as its tree is thrown away, on either side — Unreal's cancels as it destroys without replicating
     *       ({@code CancelAbilitySpec} passing {@code !bDestroyActiveStateInitiated});</li>
     *   <li>not from a client copy being let go of ({@link #isKept});</li>
     *   <li>but from the authority switched off, yes: the switch is not sent, and only this ends the owner's copy.</li>
     * </ul>
     * Stricter than Unreal in the first two, whose Blueprint End Ability inside {@code OnGameplayAbilityCancelled}
     * replicates even as {@code DestroyActiveState} cancels it.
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
     * Whether this body is still kept — its ability system switched on, its object and every one above it, the object
     * still in its tree, and the tree not being thrown away: nothing is started or asked for on one that is not
     * ({@link #whyNotActivate}), and a client copy that is not tells the server nothing ({@link #tellsTheOtherSide}).
     *
     * <p>Read off the tree, not off this component's own flag alone: a switched-off object or a thrown-away tree tells
     * its components one at a time, and what one told before this one sets off comes while this one still reads running.
     *
     * <p>Ours. Unreal refuses an owner that is gone, but a destroyed actor's components are unregistered before it is
     * marked as garbage, so what an unregistering component sets off still starts there; the authority then clears its
     * grants while a client leaves such a start running.
     */
    private boolean isKept() {
        ESObject object = owner();
        PrefabInstance tree = object == null ? null : object.tree();
        return tree != null
                && !tree.isDestroyed()
                && isActive()
                && object.isActiveInTree()
                && object.root() == tree.root();
    }

    /**
     * The other side's run ended — Unreal's {@code RemoteEndOrCancelAbility}: the run started under the same key is
     * told its other half has gone, and is ended too if it may be — without telling anybody back.
     */
    public void remoteEndOrCancelAbility(int handle, PredictionKey key, boolean cancelled) {
        AbilitySpec spec = ability(handle);
        if (spec == null || !spec.isActive()) {
            return;
        }
        // every run started under that key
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
     * Unreal's {@code ForceCancelAbilityDueToReplication}: "we do not support 'server says ability was cancelled but
     * client disagrees that it can be'" — made cancellable (told to who hears that), then cancelled, not told back.
     */
    void forceCancelAbilityDueToReplication(AbilityActivation run) {
        run.setCanBeCanceled(true);
        run.cancel(false);
    }

    /**
     * Unreal's {@code ServerEndAbility}: under the client's key, unless only the server may end it. Ours (doc 57): a
     * request held under either key is started first ({@link #startIfHeld}) — the client ran it, or acts under it — and
     * its combos caught up ({@link #catchUpCombos}).
     */
    public void serverEndAbility(int handle, PredictionKey activationKey, PredictionKey predictionKey) {
        catchUpCombos();
        startIfHeld(activationKey);
        startIfHeld(predictionKey);
        AbilitySpec spec = ability(handle);
        if (spec == null || spec.def().settings().net().securityPolicy().refusesClientTermination()) {
            return;
        }
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {
            remoteEndOrCancelAbility(handle, activationKey, false);
        }
    }

    /**
     * Unreal's {@code ServerCancelAbility} — no window, as in Unreal. Ours (doc 57): a request held under that key is
     * what the client let go of instead ({@link #letGo}), and is let go here — answered, as it was not yet.
     */
    public void serverCancelAbility(int handle, PredictionKey activationKey) {
        catchUpCombos();
        if (activationKey.isValidKey()) {
            for (Iterator<HeldRequest> it = heldRequests.iterator(); it.hasNext(); ) {
                HeldRequest request = it.next();
                if (request.handle() == handle && request.key().current() == activationKey.current()) {
                    it.remove();
                    refuseHeldRequest(request);
                    return;
                }
            }
        }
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
    private record CacheKey(int handle, PredictionKey key) {}

    private final Map<CacheKey, AbilityReplicatedDataCache> abilityTargetDataMap = new HashMap<>(0);

    /** What {@link #callOrAddReplicatedDelegate} did: ran it at once, or registered it (and how to take it back). */
    public record Registration(boolean calledNow, Subscription remove) {}

    private AbilityReplicatedDataCache findOrAdd(int handle, PredictionKey key) {
        return abilityTargetDataMap.computeIfAbsent(new CacheKey(handle, key), k -> new AbilityReplicatedDataCache());
    }

    /** The cache of one run, or null when nothing was ever sent or waited on for it. */
    @Nullable
    public AbilityReplicatedDataCache replicatedData(int handle, PredictionKey key) {
        return abilityTargetDataMap.get(new CacheKey(handle, key));
    }

    /**
     * Whether a message about this run should be kept at all — ours, not Unreal's. Unreal files whatever arrives
     * under its (grant, key) and deletes the entry only when that run ends ({@code ClearAbilityReplicatedDataCache}), so
     * a message arriving after the run ended, or for a run the server refused, makes an entry nothing will ever delete.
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
    public AbilityReplicatedDataCache.ReplicatedEvent replicatedEvent(
            GenericReplicatedEvent type, int handle, PredictionKey key) {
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
    public Subscription addTargetDataSetListener(
            int handle, PredictionKey key, BiConsumer<TargetDataHandle, GameplayTag> listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        cache.targetSetListeners.add(listener);
        return Subscription.once(() -> cache.targetSetListeners.remove(listener));
    }

    /** Hears the run's targeting cancelled — Unreal's {@code AbilityTargetDataCancelledDelegate}. */
    public Subscription addTargetDataCancelledListener(int handle, PredictionKey key, Runnable listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        cache.targetCancelledListeners.add(listener);
        return Subscription.once(() -> cache.targetCancelledListeners.remove(listener));
    }

    /** Hears one signal about the run — Unreal's {@code AbilityReplicatedEventDelegate}. */
    public Subscription addReplicatedEventListener(
            GenericReplicatedEvent type, int handle, PredictionKey key, Runnable listener) {
        AbilityReplicatedDataCache.ReplicatedEvent event =
                findOrAdd(handle, key).event(type);
        event.listeners.add(listener);
        return Subscription.once(() -> event.listeners.remove(listener));
    }

    /**
     * The target data already here, told now — Unreal's {@code CallReplicatedTargetDataDelegatesIfSet}:
     * a task registering after the data arrived still gets it, under the key it came with — installed as
     * the window's, and not acknowledged a second time.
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
     * Runs {@code listener} now if the signal already came, or waits for it — Unreal's
     * {@code CallOrAddReplicatedDelegate}. What a server-side wait on a client's confirm is made of.
     */
    public Registration callOrAddReplicatedDelegate(
            GenericReplicatedEvent type, int handle, PredictionKey key, Runnable listener) {
        AbilityReplicatedDataCache cache = findOrAdd(handle, key);
        if (cache.event(type).triggered) {
            try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, cache.predictionKey, false)) {
                listener.run();
            }
            return new Registration(true, Subscription.NONE);
        }
        cache.event(type).listeners.add(listener);
        return new Registration(
                false, Subscription.once(() -> cache.event(type).listeners.remove(listener)));
    }

    /**
     * A signal about a run, recorded and told — Unreal's {@code InvokeReplicatedEvent}: marked as
     * come (so a wait that registers later still sees it), under the key it was sent with.
     *
     * @return whether anybody was waiting
     */
    public boolean invokeReplicatedEvent(
            GenericReplicatedEvent type, int handle, PredictionKey key, PredictionKey currentKey) {
        return invokeReplicatedEventWithPayload(type, handle, key, currentKey, null);
    }

    /** The same carrying a vector — Unreal's {@code InvokeReplicatedEventWithPayload}. */
    public boolean invokeReplicatedEventWithPayload(
            GenericReplicatedEvent type,
            int handle,
            PredictionKey key,
            PredictionKey currentKey,
            @Nullable Vector3f payload) {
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
     * A client's aim arrives — Unreal's {@code ServerSetReplicatedTargetData_Implementation}: under the key the client
     * made for it, the data replaces whatever was there (the last sent wins), is marked confirmed, and whoever waits is
     * told.
     */
    public void serverSetReplicatedTargetData(
            int handle,
            PredictionKey key,
            TargetDataHandle data,
            GameplayTag applicationTag,
            PredictionKey currentKey) {
        catchUpCombos();
        startIfHeld(key);
        startIfHeld(currentKey);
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
     * A client cancelled its aim — Unreal's {@code ServerSetReplicatedTargetDataCancelled_Implementation}:
     * everything sent for the run is dropped, the cancel is marked, and whoever waits is told.
     */
    public void serverSetReplicatedTargetDataCancelled(int handle, PredictionKey key, PredictionKey currentKey) {
        catchUpCombos();
        startIfHeld(key);
        startIfHeld(currentKey);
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
    public void serverSetReplicatedEvent(
            GenericReplicatedEvent type, int handle, PredictionKey key, PredictionKey currentKey) {
        serverSetReplicatedEventWithPayload(type, handle, key, currentKey, null);
    }

    /** Unreal's {@code ServerSetReplicatedEventWithPayload_Implementation}. */
    public void serverSetReplicatedEventWithPayload(
            GenericReplicatedEvent type,
            int handle,
            PredictionKey key,
            PredictionKey currentKey,
            @Nullable Vector3f payload) {
        catchUpCombos();
        startIfHeld(key);
        startIfHeld(currentKey);
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, currentKey)) {
            if (isRunningUnder(handle, key)) {
                invokeReplicatedEventWithPayload(type, handle, key, currentKey, payload);
            }
        }
    }

    /** Unreal's {@code ClientSetReplicatedEvent_Implementation}: the server's signal, under this client's key in force. */
    public void clientSetReplicatedEvent(GenericReplicatedEvent type, int handle, PredictionKey key) {
        // Or about to run under it: an activation the server told of before its grant arrived starts when the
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
    public void sendServerSetReplicatedTargetData(
            int handle,
            PredictionKey key,
            TargetDataHandle data,
            GameplayTag applicationTag,
            PredictionKey currentKey) {
        rpc(
                SERVER_SET_REPLICATED_TARGET_DATA,
                handle,
                key.current(),
                key.isServerInitiated(),
                TargetDataTypes.write(data == null ? TargetDataHandle.EMPTY : data),
                applicationTag == null ? "" : applicationTag.name(),
                currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedTargetDataCancelled}, sent. */
    public void sendServerSetReplicatedTargetDataCancelled(int handle, PredictionKey key, PredictionKey currentKey) {
        rpc(
                SERVER_SET_REPLICATED_TARGET_DATA_CANCELLED,
                handle,
                key.current(),
                key.isServerInitiated(),
                currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedEvent}, sent. */
    public void sendServerSetReplicatedEvent(
            GenericReplicatedEvent type, int handle, PredictionKey key, PredictionKey currentKey) {
        rpc(
                SERVER_SET_REPLICATED_EVENT,
                type.ordinal(),
                handle,
                key.current(),
                key.isServerInitiated(),
                currentKey.current());
    }

    /** Unreal's {@code ServerSetReplicatedEventWithPayload}, sent. */
    public void sendServerSetReplicatedEventWithPayload(
            GenericReplicatedEvent type, int handle, PredictionKey key, PredictionKey currentKey, Vector3f payload) {
        rpc(
                SERVER_SET_REPLICATED_EVENT_WITH_PAYLOAD,
                type.ordinal(),
                handle,
                key.current(),
                key.isServerInitiated(),
                currentKey.current(),
                payload);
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
    public Subscription addGenericLocalConfirmCallback(Runnable callback) {
        return waitOn(genericLocalConfirmCallbacks, callback);
    }

    /** The cancel half — Unreal's {@code GenericLocalCancelCallbacks}. */
    public Subscription addGenericLocalCancelCallback(Runnable callback) {
        return waitOn(genericLocalCancelCallbacks, callback);
    }

    /**
     * Waiting, and dead once taken back: the confirm clears its list before it tells anybody (as Unreal's), so a
     * callback taken back while it tells is still in the confirm's own copy — switched off here, as Unreal's dynamic
     * delegate calls only what is still bound. The run's own confirm ({@code AbilityActivation.onConfirm}) waits the
     * same way.
     */
    static Subscription waitOn(List<Runnable> waiting, Runnable callback) {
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
     * The player confirmed — Unreal's {@code LocalInputConfirm}: everything waiting is told once and forgotten, first
     * to last as Unreal's dynamic delegates are. The list is emptied before anybody is told, so what a callback binds
     * anew waits for the next confirm. Each told whatever another throws ({@link #listenerThrew}).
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
            } catch (Exception | LinkageError e) {
                listenerThrew(what, e);
            }
        }
    }

    /**
     * Tells whatever on the body is waiting on the player's confirm — a Wait Confirm Cancel, a target actor waiting
     * to be confirmed — once, then it is forgotten. What a script calls from the key it chose for confirming.
     *
     * @implNote Unreal's {@code InputConfirm}.
     */
    @ScriptCallable
    public void inputConfirm() {
        localInputConfirm();
    }

    /**
     * The cancel half of Input Confirm: tells whatever on the body is waiting on the player's cancel, once.
     *
     * @implNote Unreal's {@code InputCancel}.
     */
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
     * The player pressed an input — Unreal's {@code AbilityLocalInputPressed}. The confirm or cancel input goes to
     * whatever waits on it; otherwise every grant answering to the input is marked held, a running one told, one not
     * running started.
     *
     * <p>As in Unreal, an input blocked by {@link #blockAbilityByInputId} still reaches what is running: a block only
     * stops it starting anything ({@link #whyNotActivate}). Every grant on the input has its press whatever one throws;
     * the first throw goes to the caller once all are through ({@link Thrown#first}).
     */
    public void abilityLocalInputPressed(int inputId) {
        // Lyra's Gameplay.AbilityInputBlocked, asked where Lyra asks it (ProcessAbilityInput): no press reaches
        // anything — a cutscene, a dialogue. A release still does, so what was held as it began is let go of
        if (hasTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED)) {
            return;
        }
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
                tellInputPressed(spec);
            } else {
                try {
                    tryActivateAbility(spec.handle());
                } catch (Exception | LinkageError e) {
                    thrown = Thrown.first(thrown, e);
                }
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * The player let go of an input — Unreal's {@code AbilityLocalInputReleased}: every grant answering to it is marked
     * not held, and a running one is told. A release never starts anything.
     */
    public void abilityLocalInputReleased(int inputId) {
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (spec.inputId() != inputId) {
                continue;
            }
            spec.setInputPressed(false);
            if (spec.isActive()) {
                tellInputReleased(spec);
            }
        }
    }

    /**
     * A running grant's input went down, told as Unreal's {@code AbilityLocalInputPressed} tells it: to the server too
     * when the ability replicates its input directly, then to its runs, then to whatever listens for the replicated
     * event.
     */
    private void tellInputPressed(AbilitySpec spec) {
        if (spec.def().settings().net().replicateInputDirectly() && !isAuthority()) {
            rpc(SERVER_SET_INPUT_PRESSED, spec.handle());
        }
        abilitySpecInputPressed(spec);
        // "This is not replicated here. If someone is listening, they may replicate the InputPressed event to the
        // server."
        invokeReplicatedEvent(
                GenericReplicatedEvent.INPUT_PRESSED, spec.handle(), activationKeyOf(spec), PredictionKey.NONE);
    }

    /** And came up — Unreal's {@code AbilityLocalInputReleased}. */
    private void tellInputReleased(AbilitySpec spec) {
        if (spec.def().settings().net().replicateInputDirectly() && !isAuthority()) {
            rpc(SERVER_SET_INPUT_RELEASED, spec.handle());
        }
        abilitySpecInputReleased(spec);
        invokeReplicatedEvent(
                GenericReplicatedEvent.INPUT_RELEASED, spec.handle(), activationKeyOf(spec), PredictionKey.NONE);
    }

    // -- the input tags a grant answers to: Lyra's InputTag --

    /**
     * The input tags down now, each with when it went down ({@link #worldTimeSeconds}, the clock a Wait Input Release
     * times itself by) — on the side the input is made: the player's client for their keys, the server for an AI's.
     * What a release measures its hold by, and what a combo's hold links ask ({@link #heldInputTags}). Neither saved
     * nor replicated.
     */
    private final Map<GameplayTag, Double> heldInputs = new LinkedHashMap<>(0);

    /** {@link #heldInputs}' keys, as a list made again only when they change — read every tick by a going combo. */
    private List<GameplayTag> heldInputList = List.of();

    private GameplayTag genericConfirmInputTag = EsGameplayTags.INPUT_CONFIRM;
    private GameplayTag genericCancelInputTag = EsGameplayTags.INPUT_CANCEL;

    /**
     * Which input tag confirms while something waits on a confirm — the tag form of {@link #setGenericConfirmInputId},
     * {@code input.confirm} unless set otherwise; none to confirm by no tag. While nothing waits, the tag is an ordinary
     * one.
     */
    public void setGenericConfirmInputTag(@Nullable GameplayTag tag) {
        genericConfirmInputTag = tag == null ? GameplayTag.NONE : tag;
    }

    /** Which input tag cancels while something waits on a cancel — {@code input.cancel} unless set otherwise. */
    public void setGenericCancelInputTag(@Nullable GameplayTag tag) {
        genericCancelInputTag = tag == null ? GameplayTag.NONE : tag;
    }

    public GameplayTag genericConfirmInputTag() {
        return genericConfirmInputTag;
    }

    public GameplayTag genericCancelInputTag() {
        return genericCancelInputTag;
    }

    /** Whether the grant answers to {@code inputTag} — carries it among its dynamic tags, exactly, as Lyra matches. */
    private static boolean answersTo(AbilitySpec spec, GameplayTag inputTag) {
        return spec.dynamicSpecSourceTags().hasTagExact(inputTag);
    }

    /**
     * An input tag went down — Lyra's {@code AbilityInputTagPressed}, done as it happens rather than gathered for the
     * frame. What an input action carrying the tag tells the body its player steers as it starts triggering; what an AI
     * or a script calls to press it.
     *
     * <p>As the press of an input id ({@link #abilityLocalInputPressed}): nothing while the body holds
     * {@code state.ability_input_blocked}; the confirm or cancel tag goes to whatever waits on it; otherwise every grant
     * answering to the tag — given it on its row of an ability set or the Ability System's list — is marked held, a
     * running one told (a combo going is pressed as well), one not running started. A combo starts from the entry link
     * the press takes, as a gameplay event of the tag would start it, and only where such an event could
     * ({@link #hasNetworkAuthorityToActivateTriggeredAbility}).
     *
     * @implNote Lyra presses on every frame its action triggers, so a held key presses a running ability every frame;
     *           here a press is the action starting to trigger, once, and its release the action stopping.
     */
    public void abilityInputTagPressed(@Nullable GameplayTag inputTag) {
        if (inputTag == null || inputTag.isNone() || hasTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED)) {
            return;
        }
        if (inputTag.equals(genericConfirmInputTag) && isGenericConfirmBound()) {
            localInputConfirm();
            return;
        }
        if (inputTag.equals(genericCancelInputTag) && isGenericCancelBound()) {
            localInputCancel();
            return;
        }
        if (heldInputs.putIfAbsent(inputTag, worldTimeSeconds()) == null) {
            heldInputList = List.copyOf(heldInputs.keySet());
        }
        ComboPress press = ComboPress.inputPressed(inputTag);
        Throwable thrown = null;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (!answersTo(spec, inputTag)) {
                continue;
            }
            spec.setInputPressed(true);
            try {
                if (spec.isActive()) {
                    tellInputPressed(spec);
                    pressGoingCombo(spec, press);
                } else {
                    startByInput(spec, press);
                }
            } catch (Exception | LinkageError e) {
                thrown = Thrown.first(thrown, e);
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * An input tag came up — Lyra's {@code AbilityInputTagReleased}: every grant answering to it marked not held, a
     * running one told, and a combo going told of the release and how long the tag was held, which its release links
     * choose by. A release starts nothing — but a combo whose entry has a release link for it, which starts as an
     * event would.
     *
     * <p>A combo is told only of the release of a press it could have seen: not while the body holds
     * {@code state.ability_input_blocked}, nor of a press that block or a confirm took. A running ability is told
     * regardless, so nothing waits on a key that is up.
     */
    public void abilityInputTagReleased(@Nullable GameplayTag inputTag) {
        if (inputTag == null || inputTag.isNone()) {
            return;
        }
        Double downAt = heldInputs.remove(inputTag);
        if (downAt != null) {
            heldInputList = List.copyOf(heldInputs.keySet());
        }
        ComboPress release = downAt == null || hasTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED)
                ? null
                : ComboPress.release(inputTag, (float) (worldTimeSeconds() - downAt));
        Throwable thrown = null;
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (!answersTo(spec, inputTag)) {
                continue;
            }
            spec.setInputPressed(false);
            try {
                if (spec.isActive()) {
                    tellInputReleased(spec);
                    if (release != null) {
                        pressGoingCombo(spec, release);
                    }
                } else if (release != null && spec.def().settings().hasComboGraph()) {
                    startByInput(spec, release);
                }
            } catch (Exception | LinkageError e) {
                thrown = Thrown.first(thrown, e);
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * Whether {@code inputTag} is down now, as this side was told ({@link #abilityInputTagPressed}).
     *
     * @param inputTag the input tag
     */
    @ScriptCallable(
            pure = true,
            keywords = {"input tag", "held"})
    public boolean isInputTagHeld(@Nullable GameplayTag inputTag) {
        return inputTag != null && heldInputs.containsKey(inputTag);
    }

    /** The input tags down now, in the order they went down. Read-only. */
    public List<GameplayTag> heldInputTags() {
        return heldInputList;
    }

    private void forgetHeldInputs() {
        if (heldInputs.isEmpty()) {
            return;
        }
        for (AbilitySpec spec : abilities) {
            for (GameplayTag held : heldInputList) {
                if (answersTo(spec, held)) {
                    spec.setInputPressed(false);
                }
            }
        }
        heldInputs.clear();
        heldInputList = List.of();
    }

    /**
     * Starts a grant an input reached while it was not running: a combo from the entry link the input takes, carried
     * on an event as a trigger carries it; anything else as a press of its input id starts it. An input the entry has
     * no link for is not tried, so it is not told as a failed start.
     */
    private void startByInput(AbilitySpec spec, ComboPress input) {
        if (!spec.def().settings().hasComboGraph()) {
            tryActivateAbility(spec.handle());
            return;
        }
        ComboGraph graph = GameplayAssets.get(
                ESAssetKinds.COMBO_GRAPH, this, spec.def().settings().comboGraph());
        if (graph == null || !ComboAbilityBody.entryHasLinkFor(graph, input)) {
            return;
        }
        if (!hasNetworkAuthorityToActivateTriggeredAbility(spec)) {
            boolean serverStarts =
                    switch (spec.def().settings().net().executionPolicy()) {
                        case SERVER_ONLY, SERVER_INITIATED -> true;
                        case LOCAL_ONLY, LOCAL_PREDICTED -> false;
                    };
            WarnOnce.warn(
                    "combo-input-elsewhere-" + spec.def().id() + (serverStarts ? "/server" : "/player"),
                    serverStarts
                            ? "the combo ability '{}' runs on the server, so an input tag pressed on a client cannot "
                                    + "start it — run it locally predicted, or press the tag on the server"
                            : "the combo ability '{}' is started where its player is, so an input tag pressed on the "
                                    + "server cannot start it — press the tag on the player's client",
                    spec.def().id());
            return;
        }
        // the input rides the event (its timing, its hold, its tag taken exactly),
        // so the other side starts at the same entry link
        GameplayEventData start =
                new GameplayEventData(input.input(), hostEntity(), null, 0f, null, null, null, null, input, null);
        internalTryActivateAbility(spec.handle(), scopedPredictionKey, start);
    }

    /**
     * A grant's input went down — Unreal's {@code AbilitySpecInputPressed}: marked held, and a running ability told.
     * Called where the player is, and on the server when the ability replicates its input directly.
     */
    public void abilitySpecInputPressed(AbilitySpec spec) {
        spec.setInputPressed(true);
        // every run of it, as Unreal's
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
     * all a press can name for a Per Execution ability.
     */
    private PredictionKey activationKeyOf(AbilitySpec spec) {
        AbilityActivation run = activation(spec.handle());
        return run == null ? PredictionKey.NONE : run.activationKey();
    }

    /**
     * Every input held comes up, starting nothing: whoever held it steers this body no more, or their keys no longer
     * reach it.
     */
    public void releaseHeldInputs() {
        boolean tellsServer = !isAuthority() && isLocallyControlled();
        for (AbilitySpec spec : List.copyOf(abilities)) {
            if (!spec.isInputPressed()) {
                continue;
            }
            spec.setInputPressed(false);
            boolean direct = spec.def().settings().net().replicateInputDirectly();
            if (direct && tellsServer) {
                rpc(SERVER_SET_INPUT_RELEASED, spec.handle());
            }
            for (AbilityActivation run : activations(spec.handle())) {
                if (direct || !isAuthority()) {
                    run.inputReleased();
                }
                if (!run.hasEnded()) {
                    invokeReplicatedEvent(
                            GenericReplicatedEvent.INPUT_RELEASED,
                            spec.handle(),
                            run.activationKey(),
                            PredictionKey.NONE);
                }
            }
        }
        if (!isAuthority()) {
            forgetHeldInputs();
        }
    }

    /**
     * Once the player who steered this body got off, died or left, nothing passes between their client and the server
     * about it any more. What they held comes up on both sides, and a run of theirs that waits for anything else from
     * them is cancelled ({@link AbilityActivation#setPlayerLeft}).
     */
    private void followTheSteeringPlayer() {
        Entity host = hostEntity();
        Player steering = host == null ? null : ESEntityRuntime.controllingPlayer(host);
        int before = steeringPlayer;
        steeringPlayer = steering == null ? NOBODY : steering.getId();
        if (before == NOBODY || before == steeringPlayer) {
            return;
        }
        clearBufferedStart();
        releaseHeldInputs();
        for (AbilityActivation run : allRunning()) {
            boolean theirs = !isAuthority()
                    || run.activationKey().isLocalClientKey()
                    || run.spec().def().settings().net().executionPolicy() == NetExecutionPolicy.SERVER_INITIATED;
            if (theirs) {
                run.setPlayerLeft();
            } else {
                run.cancelIfATask(AbilityTask::isWaitingOnRemotePlayerData);
            }
        }
    }

    /** Unreal's {@code ServerSetInputPressed}: the client pressed while it runs, and the ability wants to hear of it here. */
    private void serverSetInputPressed(int handle) {
        catchUpCombos();
        AbilitySpec spec = ability(handle);
        if (spec != null) {
            abilitySpecInputPressed(spec);
        }
    }

    /** Unreal's {@code ServerSetInputReleased}. */
    private void serverSetInputReleased(int handle) {
        catchUpCombos();
        AbilitySpec spec = ability(handle);
        if (spec != null) {
            abilitySpecInputReleased(spec);
        }
    }

    /** Takes back every grant that answers to {@code inputId} — Unreal's {@code ClearAllAbilitiesWithInputID}. */
    public int revokeAbilitiesWithInputId(int inputId) {
        int revoked = 0;
        for (AbilitySpec spec : findAllAbilitySpecsFromInputID(inputId)) {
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
     * <p>Unreal counts in an array sized by its input binding, and blocking an input outside it does nothing; with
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
     * Confirms every target actor the body's abilities have up, each one that allows a confirm now. Not the player's
     * confirm, which only what listens for it hears.
     *
     * @implNote Unreal's {@code TargetConfirm}. Every one, whatever another throws — its making of the data, a confirm
     *           of its own — as Unreal's {@code TargetConfirm} walks them all; one still up after it threw stays
     *           listed, so a later Target Cancel reaches it, and the first throw goes to the caller once all are
     *           through. One whose asking whether it may confirm throws is taken as a no and logged once, as when its
     *           player confirms.
     */
    @ScriptCallable
    public void targetConfirm() {
        // as Unreal's: a confirmed one stays listed if it does not go away on confirming; the others stay as they were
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
            } catch (Exception | LinkageError e) {
                thrown = Thrown.first(thrown, e);
                keepListed(actor);
            }
        }
        Thrown.handOn(thrown);
    }

    /**
     * Cancels every target actor the body's abilities have up.
     *
     * @implNote Unreal's {@code TargetCancel}. Every one, whatever another's cancel throws — a cancel of its own, the
     *           going of what else its prefab holds — as Target Confirm does; one still up after it threw stays listed,
     *           so a later Target Cancel reaches it, and the first throw goes to the caller once all are through. (What
     *           listens for its cancel, and its own end of play, are logged where they throw.)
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
                } catch (Exception | LinkageError e) {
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
        Level level = level();
        return level == null ? null : GameplayEventWire.readOptional((CompoundTag) tag, level);
    }

    /**
     * A key travels as its number and whether the server made it — never its base, which is this
     * process's bookkeeping. The activation key needs the second half: a server key and a client key
     * can carry the same number, and a remote end must not stop the wrong run.
     */
    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        super.defineRpcs(builder);
        builder.as(AbilitySystemComponent.class)
                .server(
                        SERVER_TRY_ACTIVATE,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT, RpcArgTypes.NBT),
                        (self, args, call) -> self.serverTryActivateAbility(
                                (Integer) args[0], (Boolean) args[1], key(args[2], false), self.eventArg(args[3])))
                .server(
                        SERVER_WAIT_TO_ACTIVATE,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.NBT),
                        (self, args, call) -> self.serverWaitToActivateAbility(
                                (Integer) args[0], key(args[1], false), self.eventArg(args[2])))
                .client(
                        CLIENT_TRY_ACTIVATE,
                        RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.clientTryActivateAbility((Integer) args[0]))
                .client(
                        CLIENT_ACTIVATE_SUCCEED,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.NBT),
                        (self, args, call) -> self.clientActivateAbilitySucceed(
                                (Integer) args[0], key(args[1], args[2]), self.eventArg(args[3])))
                .client(
                        CLIENT_ACTIVATE_FAILED,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT),
                        (self, args, call) -> self.clientActivateAbilityFailed((Integer) args[0], (Integer) args[1]))
                .server(
                        SERVER_END_ABILITY,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) ->
                                self.serverEndAbility((Integer) args[0], key(args[1], args[2]), key(args[3], false)))
                .server(
                        SERVER_CANCEL_ABILITY,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> self.serverCancelAbility((Integer) args[0], key(args[1], args[2])))
                // Unreal's ServerSetInputPressed / Released: reliable, and only for an ability that asks for them
                .server(
                        SERVER_SET_INPUT_PRESSED,
                        RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetInputPressed((Integer) args[0]))
                .server(
                        SERVER_SET_INPUT_RELEASED,
                        RpcArgs.of(RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetInputReleased((Integer) args[0]))
                .client(
                        CLIENT_END_ABILITY,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) ->
                                self.remoteEndOrCancelAbility((Integer) args[0], key(args[1], args[2]), false))
                .client(
                        CLIENT_CANCEL_ABILITY,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) ->
                                self.remoteEndOrCancelAbility((Integer) args[0], key(args[1], args[2]), true))
                // ours (doc 57 §11.5): reliable, as the montage RPCs are — a press lost is a move the server never
                // plays
                .server(
                        SERVER_COMBO_PRESS,
                        RpcArgs.of(
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL,
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL,
                                RpcArgTypes.FLOAT,
                                RpcArgTypes.STRING,
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT,
                                RpcArgTypes.FLOAT,
                                RpcArgTypes.BOOL),
                        (self, args, call) -> self.serverComboPress(
                                (Integer) args[0],
                                key(args[1], args[2]),
                                key(args[3], false),
                                key(args[4], args[5]),
                                new ComboPress(
                                        tagArg(args[7]), timingArg(args[9]), (Float) args[10], (Boolean) args[11]),
                                uuidArg(args[8]),
                                (Float) args[6]))
                .server(
                        SERVER_COMBO_WENT_ON,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) ->
                                self.serverComboWentOn((Integer) args[0], key(args[1], args[2]), key(args[3], false)))
                .client(
                        CLIENT_COMBO_REJECTED,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) ->
                                self.clientComboRejected((Integer) args[0], key(args[1], args[2]), (Integer) args[3]))
                .server(
                        SERVER_SET_REPLICATED_TARGET_DATA,
                        RpcArgs.of(
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL,
                                RpcArgTypes.NBT,
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedTargetData(
                                (Integer) args[0],
                                key(args[1], args[2]),
                                self.targetDataArg(args[3]),
                                tagArg(args[4]),
                                key(args[5], false)))
                .server(
                        SERVER_SET_REPLICATED_TARGET_DATA_CANCELLED,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedTargetDataCancelled(
                                (Integer) args[0], key(args[1], args[2]), key(args[3], false)))
                .server(
                        SERVER_SET_REPLICATED_EVENT,
                        RpcArgs.of(
                                RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL, RpcArgTypes.INT),
                        (self, args, call) -> self.serverSetReplicatedEvent(
                                GenericReplicatedEvent.byOrdinal((Integer) args[0]),
                                (Integer) args[1],
                                key(args[2], args[3]),
                                key(args[4], false)),
                        (self, args, call) -> validEvent(args[0]))
                .server(
                        SERVER_SET_REPLICATED_EVENT_WITH_PAYLOAD,
                        RpcArgs.of(
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL,
                                RpcArgTypes.INT,
                                RpcArgTypes.VEC3),
                        (self, args, call) -> self.serverSetReplicatedEventWithPayload(
                                GenericReplicatedEvent.byOrdinal((Integer) args[0]),
                                (Integer) args[1],
                                key(args[2], args[3]),
                                key(args[4], false),
                                (Vector3f) args[5]),
                        (self, args, call) -> validEvent(args[0]))
                .client(
                        CLIENT_SET_REPLICATED_EVENT,
                        RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.INT, RpcArgTypes.BOOL),
                        (self, args, call) -> {
                            if (validEvent(args[0])) {
                                self.clientSetReplicatedEvent(
                                        GenericReplicatedEvent.byOrdinal((Integer) args[0]),
                                        (Integer) args[1],
                                        key(args[2], args[3]));
                            }
                        })
                // Unreal's three ServerCurrentMontage* (reliable), the two that hold what the client did carrying the
                // key they hold it under (doc 33 §35.31 F). A rate or a position that is not a number is refused,
                // where Unreal's _Validate says yes to everything
                .server(
                        SERVER_CURRENT_MONTAGE_SET_NEXT_SECTION_NAME,
                        RpcArgs.of(
                                RpcArgTypes.STRING,
                                RpcArgTypes.FLOAT,
                                RpcArgTypes.STRING,
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT),
                        (self, args, call) -> self.serverCurrentMontageSetNextSectionName(
                                (String) args[0],
                                (Float) args[1],
                                (String) args[2],
                                (String) args[3],
                                key(args[4], false)),
                        (self, args, call) -> Float.isFinite((Float) args[1]))
                .server(
                        SERVER_CURRENT_MONTAGE_JUMP_TO_SECTION_NAME,
                        RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.STRING),
                        (self, args, call) ->
                                self.serverCurrentMontageJumpToSectionName((String) args[0], (String) args[1]))
                .server(
                        SERVER_CURRENT_MONTAGE_SET_PLAY_RATE,
                        RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.FLOAT, RpcArgTypes.INT),
                        (self, args, call) -> self.serverCurrentMontageSetPlayRate(
                                (String) args[0], (Float) args[1], key(args[2], false)),
                        (self, args, call) -> Float.isFinite((Float) args[1]))
                .multicast(
                        MULTICAST_GAMEPLAY_CUE,
                        RpcArgs.of(
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT,
                                RpcArgTypes.INT,
                                RpcArgTypes.NBT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL),
                        (self, args, call) -> self.multicastGameplayCue(
                                (String) args[0],
                                (Integer) args[1],
                                (Integer) args[2],
                                (CompoundTag) args[3],
                                key(args[4], args[5])))
                .multicast(
                        MULTICAST_TAG_CUE,
                        RpcArgs.of(
                                RpcArgTypes.STRING,
                                RpcArgTypes.INT,
                                RpcArgTypes.NBT,
                                RpcArgTypes.INT,
                                RpcArgTypes.BOOL,
                                RpcArgTypes.BOOL),
                        (self, args, call) -> self.multicastTagCue(
                                (String) args[0],
                                (Integer) args[1],
                                (CompoundTag) args[2],
                                key(args[3], args[4]),
                                (Boolean) args[5]));
    }

    static final String MULTICAST_GAMEPLAY_CUE = "multicast_gameplay_cue";
    static final String MULTICAST_TAG_CUE = "multicast_tag_cue";

    private TargetDataHandle targetDataArg(Object tag) {
        Level level = level();
        return level == null ? TargetDataHandle.EMPTY : TargetDataTypes.read((CompoundTag) tag, level);
    }

    /** A client wrote it: a name that is not a tag is no tag, not a thrown handler. */
    private static GameplayTag tagArg(Object name) {
        GameplayTag tag = name instanceof String written && !written.isEmpty() ? GameplayTag.tryOf(written) : null;
        return tag == null ? GameplayTag.NONE : tag;
    }

    /** A client wrote it: a number that names no timing is a press. */
    private static ComboTiming timingArg(Object written) {
        ComboTiming[] timings = ComboTiming.values();
        return written instanceof Integer ordinal && ordinal >= 0 && ordinal < timings.length
                ? timings[ordinal]
                : ComboTiming.PRESS;
    }

    /** A client wrote it too: what is not an id is none, not a thrown handler. */
    @Nullable
    private static UUID uuidArg(Object written) {
        if (!(written instanceof String text) || text.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- replication ----

    /**
     * What crosses the wire, field by field: the tags, the attributes' bases, the effects, the grants and the rest. NET
     * only — the world's state now, not one it reloads; Unreal saves none of this either.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(AbilitySystemComponent.class)
                .custom("tags", ESStateField.NET, AbilitySystemComponent::writeTags, AbilitySystemComponent::readTags)
                // Unreal's SpawnedAttributes (COND_None); before the values, so a set's arrive after it is added
                .custom(
                        "attributeSets",
                        ESStateField.NET,
                        AbilitySystemComponent::writeAttributeSets,
                        AbilitySystemComponent::readAttributeSets)
                .custom(
                        "attributes",
                        ESStateField.NET,
                        AbilitySystemComponent::writeAttributes,
                        AbilitySystemComponent::readAttributes)
                // Unreal's ActiveGameplayEffects under Full: COND_None
                .custom(
                        "effects",
                        ESStateField.NET,
                        AbilitySystemComponent::writeEffects,
                        AbilitySystemComponent::readEffects)
                // Unreal's ActiveGameplayCues (COND_None) and MinimalReplicationGameplayCues (COND_SkipOwner, only
                // under Mixed and Minimal — the owner's copy skips them here)
                .custom(
                        "cues",
                        ESStateField.NET,
                        AbilitySystemComponent::writeHeldCues,
                        AbilitySystemComponent::readHeldCues)
                .custom(
                        "minimalCues",
                        ESStateField.NET,
                        AbilitySystemComponent::writeMinimalCues,
                        AbilitySystemComponent::readMinimalCues)
                // Unreal's RepAnimMontageInfo (COND_None) — only which montage is current: the montages themselves
                // travel with the animation blueprint's records (doc 24 §4.5)
                .custom(
                        "currentMontage",
                        ESStateField.NET,
                        AbilitySystemComponent::writeCurrentMontage,
                        AbilitySystemComponent::readCurrentMontage)
                // Unreal's ActivatableAbilities, COND_ReplayOrOwner
                .custom(
                        "abilities",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeAbilities,
                        AbilitySystemComponent::readAbilities)
                // after "tags", whose presence these counts go over: the owner's message follows the shared one
                .custom(
                        "ownerTags",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeOwnerTags,
                        AbilitySystemComponent::readOwnerTags)
                // and under Mixed: COND_OwnerOnly
                .custom(
                        "ownerEffects",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeOwnerEffects,
                        AbilitySystemComponent::readOwnerEffects)
                // the attributes declared owner only: COND_OwnerOnly on their DOREPLIFETIME_CONDITION_NOTIFY
                .custom(
                        "ownerAttributes",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeOwnerAttributes,
                        AbilitySystemComponent::readAttributes)
                // Unreal's BlockedAbilityBindings, COND_OwnerOnly
                .custom(
                        "blockedInputs",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeBlockedInputs,
                        AbilitySystemComponent::readBlockedInputs)
                // last, as Unreal's ReplicatedPredictionKeyMap is ("must come last so that other replicated state is
                // applied before the key is caught up")
                .custom(
                        "predictionKeys",
                        ESStateField.OWNER,
                        AbilitySystemComponent::writeAcknowledgedKeys,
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
            // and its DynamicAbilityTriggers (replicated): what starts it on the owner's side too
            out.varInt(spec.dynamicAbilityTriggers().size());
            for (AbilityTrigger trigger : spec.dynamicAbilityTriggers()) {
                TagWire.write(out, trigger.tag());
                out.varInt(trigger.source().ordinal());
            }
            // its dynamic source tags and what it came from (both UPROPERTYs) — not its set-by-caller numbers, which
            // Unreal does not send either
            TagWire.write(out, spec.dynamicSpecSourceTags());
            writeNbt(out, sourceWire(spec));
        }
    }

    /** How {@code spec}'s source object crosses the wire: written again only when it was set since ({@link #sourceWire}). */
    @Nullable
    private CompoundTag sourceWire(AbilitySpec spec) {
        java.lang.ref.WeakReference<Object> reference = spec.sourceObjectReference();
        EncodedSource encoded = sourceWire.get(spec.handle());
        // by identity: setting it again is a new reference, the same object or not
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
            byte[] written = nbtBytes(tag);
            out.bytes(written, 0, written.length);
        }
    }

    /** What {@link #writeNbt} wrote; null for none, or bytes that are not NBT. */
    @Nullable
    private static CompoundTag readNbt(ESStateIn in) {
        if (!in.bool()) {
            return null;
        }
        try {
            return nbtOf(in.bytes());
        } catch (UncheckedIOException e) {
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
     * {@code OnRep_ActivateAbilities}: a grant that went away is taken away here too ({@code OnRemoveAbility}), a new
     * one is given ({@code OnGiveAbility}), then what the server started before its grant arrived gets its second
     * chance. An ability this client cannot find is left out and said once.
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
            // the grant's own triggers are not compared: Unreal reads them only as it is given (RegisterAbilityTriggers
            // in OnGiveAbility); its level, dynamic source tags and source object are replicated properties
            if (existing != null && existing.def().id().equals(id) && existing.inputId() == inputId) {
                existing.setLevel(level);
                existing.dynamicSpecSourceTags().set(dynamicSourceTags);
                existing.setSourceObject(sourceObject);
                next.add(existing);
                continue;
            }
            AbilityDef def = resolveAbility(id);
            if (def == null) {
                WarnOnce.warn(
                        "ability-client-missing-" + id,
                        "the server granted '{}', which this client has no ability called — it cannot run here",
                        id);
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
     * A grant's own triggers as the server wrote them. A source this side has no such value for, or a name that is not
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
     * Unreal's {@code FReplicatedPredictionKeyItem::OnRep} for every slot that changed: the key is caught up — what was
     * predicted under it and under every key it depends on is let go — and anything pending further back than
     * {@link #MAX_STALE_KEYS} is dropped, Unreal's default for a key that was made and never sent.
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
     * Every attribute replicated to every watching client, as {@code id}, base and current — Unreal's
     * {@code FGameplayAttributeData}, both floats. What a receiver does with them is
     * {@link AttributeContainer#setFromReplication}.
     *
     * <p>Meta attributes are never here — {@link AttributeDef#meta()} forces {@link AttributeDef#replicate()} false.
     */
    private void writeAttributes(ESStateOut out) {
        writeAttributes(out, false);
    }

    /** The same for the attributes only the owner's client is sent ({@link AttributeDef#ownerOnly()}). */
    private void writeOwnerAttributes(ESStateOut out) {
        writeAttributes(out, true);
    }

    private void writeAttributes(ESStateOut out, boolean ownerOnly) {
        int count = 0;
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate() && def.ownerOnly() == ownerOnly) {
                count++;
            }
        }
        out.varInt(count);
        for (String id : attributes.ids()) {
            AttributeDef def = attributes.def(id);
            if (def != null && def.replicate() && def.ownerOnly() == ownerOnly) {
                out.utf(id);
                out.f32(attributes.base(id));
                out.f32(attributes.current(id));
            }
        }
    }

    /**
     * Takes the authority's values, from either field. An attribute this copy has not got is skipped rather than
     * created.
     */
    private void readAttributes(ESStateIn in) {
        attributes.setSentEveryModifier(sentEffectList());
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            String id = in.utf();
            float base = in.f32();
            float current = in.f32();
            if (attributes.has(id)) {
                attributes.setFromReplication(id, base, current);
            }
        }
    }

    private void writeAttributeSets(ESStateOut out) {
        out.varInt(grantedAttributeSets.size());
        for (String set : grantedAttributeSets.keySet()) {
            out.utf(set);
        }
    }

    /**
     * Holds what the authority was sent holding: the sets new to this copy added first, so an attribute moving from a
     * set taken back to one given stays, then the ones it no longer has given back. Unreal's
     * {@code OnRep_SpawnedAttributes}.
     */
    private void readAttributeSets(ESStateIn in) {
        int count = in.varInt();
        List<String> sent = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            sent.add(in.utf());
        }
        for (String ref : sent) {
            if (copiedAttributeSets.containsKey(ref)) {
                continue;
            }
            AttributeSetDef set = assets().get(ESAssetKinds.ATTRIBUTE_SET, ref);
            if (set == null) {
                WarnOnce.warn(
                        "attribute-set-sent-" + ref,
                        "the server gave attribute set '%s', which this client cannot find — register it on both sides",
                        ref);
                continue;
            }
            copiedAttributeSets.put(ref, new AttributeGrant(ref, holdAttributes(set)));
        }
        var held = copiedAttributeSets.entrySet().iterator();
        while (held.hasNext()) {
            var entry = held.next();
            if (!sent.contains(entry.getKey())) {
                releaseAttributes(entry.getValue().attributes());
                held.remove();
            }
        }
    }

    /** Whether this copy is sent the effect list ({@link #writeEffects}, {@link #writeOwnerEffects}). */
    private boolean sentEffectList() {
        return replicationMode == EffectReplicationMode.FULL
                || replicationMode == EffectReplicationMode.MIXED && isOwnerCopy();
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
     * What Unreal replicates of each active effect, under the authority's handle, which a client files its copy by and
     * never uses as its own. Not sent, as in Unreal: set-by-caller values, captures, whether it is inhibited.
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
            // DynamicGrantedTags is replicated
            TagWire.write(out, effect.spec().dynamicGrantedTags());
            // the grants it made (GrantedAbilityHandles is replicated)
            List<Integer> granted = effect.grantedAbilityHandles();
            out.varInt(granted.size());
            for (int grant : granted) {
                out.varInt(grant);
            }
            EffectContext made = effect.spec().context();
            EncodedContext encoded = contextWire.get(effect.handle());
            // by identity: a stack that landed brought a spec of its own, and its context with it
            if (encoded == null || encoded.context() != made) {
                encoded = new EncodedContext(made, encodeContext(made));
                contextWire.put(effect.handle(), encoded);
            }
            out.bytes(encoded.bytes(), 0, encoded.bytes().length);
        }
    }

    /** One effect of the authority's list, as read — what {@link #readEffectList} takes in once the whole list is in. */
    private record ReadEffect(
            int handle,
            String id,
            int level,
            int sourceId,
            int stacks,
            float duration,
            long startTick,
            float period,
            float[] single,
            GameplayTagContainer assetTags,
            GameplayTagContainer grantedTags,
            List<Integer> granted,
            byte[] contextBytes) {}

    /**
     * Takes the authority's list as the copies this field brought: missing ones let go of, new ones added, changed ones
     * updated — in that order, Unreal's ({@code PreReplicatedRemove}, then {@code PostReplicatedAdd}, then
     * {@code PostReplicatedChange}). The order is seen: a copy that one going wakes (asked again as its tags move) is
     * added already awake, and its cues are played once, by {@link ActiveEffects#flushMirrorCues} — added first and
     * woken by the going, they were played twice.
     *
     * <p>An effect this copy cannot find, or whose rows do not match the authority's, is skipped with a warning: the
     * two sides disagree about the asset, which Unreal meets the same way.
     */
    private void readEffectList(ESStateIn in, Map<Integer, ActiveEffect> copies) {
        int count = in.varInt();
        List<ReadEffect> entries = new ArrayList<>(Math.max(1, count));
        Map<Integer, String> idOf = new HashMap<>(Math.max(1, count));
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
            entries.add(new ReadEffect(
                    handle,
                    id,
                    level,
                    sourceId,
                    stacks,
                    duration,
                    startTick,
                    period,
                    single,
                    assetTags,
                    grantedTags,
                    granted,
                    contextBytes));
            idOf.put(handle, id);
        }

        // what went — and what another effect took the place of, under the same handle
        for (var held = copies.entrySet().iterator(); held.hasNext(); ) {
            Map.Entry<Integer, ActiveEffect> copy = held.next();
            if (!copy.getValue().def().id().equals(idOf.get(copy.getKey()))) {
                effects.removeMirror(copy.getValue());
                held.remove();
            }
        }
        // what is new
        Map<Integer, ActiveEffect> kept = new HashMap<>(Math.max(1, count));
        List<ReadEffect> changed = new ArrayList<>(entries.size());
        for (ReadEffect entry : entries) {
            ActiveEffect copy = copies.get(entry.handle());
            if (copy != null) {
                changed.add(entry);
                kept.put(entry.handle(), copy);
                continue;
            }
            EffectDef def = resolveEffect(entry.id());
            if (def == null || def.modifiers().size() != entry.single().length) {
                WarnOnce.warn(
                        "effect-mirror-" + entry.id(),
                        "the server holds the effect '{}', which this client {}",
                        entry.id(),
                        def == null ? "does not have" : "has with different modifiers");
                continue;
            }
            EffectSpec spec = new EffectSpec(def, entry.level(), decodeContext(entry.contextBytes()), null)
                    .addDynamicAssetTags(entry.assetTags())
                    .addDynamicGrantedTags(entry.grantedTags());
            ActiveEffect added = effects.addMirror(
                    entry.handle(),
                    spec,
                    entry.sourceId(),
                    entry.stacks(),
                    entry.duration(),
                    entry.startTick(),
                    entry.period(),
                    entry.single());
            added.setReplicatedContext(entry.contextBytes());
            added.setGrantedAbilityHandles(entry.granted());
            kept.put(entry.handle(), added);
        }
        // what changed
        for (ReadEffect entry : changed) {
            ActiveEffect copy = kept.get(entry.handle());
            // a stack that landed with a spec of its own is taken in place — removed and added again, the copy would
            // replay its cues. The context compared as wire bytes: a decoded hit never compares equal
            EffectSpec held = copy.spec();
            if (held.level() != entry.level()
                    || !held.dynamicAssetTags().equals(entry.assetTags())
                    || !held.dynamicGrantedTags().equals(entry.grantedTags())
                    || !Arrays.equals(copy.replicatedContext(), entry.contextBytes())) {
                effects.respecMirror(
                        copy,
                        new EffectSpec(copy.def(), entry.level(), decodeContext(entry.contextBytes()), null)
                                .addDynamicAssetTags(entry.assetTags())
                                .addDynamicGrantedTags(entry.grantedTags()));
                copy.setReplicatedContext(entry.contextBytes());
            }
            effects.updateMirror(
                    copy, entry.stacks(), entry.duration(), entry.startTick(), entry.period(), entry.single());
            copy.setGrantedAbilityHandles(entry.granted());
        }
        copies.clear();
        copies.putAll(kept);
        // the new copies' cues, now that the whole list is in
        effects.flushMirrorCues();
    }

    /** Unreal's {@code FGameplayEffectContext::NetSerialize}, as {@link GameplayEventWire} already writes it. */
    private byte[] encodeContext(EffectContext context) {
        Entity host = hostEntity();
        return nbtBytes(GameplayEventWire.writeContext(context, host == null ? null : host.level()));
    }

    private EffectContext decodeContext(byte[] bytes) {
        CompoundTag tag = nbtOf(bytes);
        Entity host = hostEntity();
        if (host == null) {
            tag.remove("hit"); // a hit is read against a world, and a fixture has none
        }
        return GameplayEventWire.readContext(tag, host == null ? null : host.level());
    }

    /**
     * Every tag somebody is told about, each under the highest state it is held with: what everyone reads. Unreal's
     * tag-count serializer for a connection that is not the owner: the count is sent only for
     * {@link TagReplicationState#TAG_AND_COUNT_TO_ALL}, and is 1 otherwise — the owner's counts of a
     * {@link TagReplicationState#COUNT_TO_OWNER} tag follow in {@link #writeOwnerTags}.
     */
    private void writeTags(ESStateOut out) {
        Map<GameplayTag, TagReplicationState> told = toldTags();
        out.varInt(told.size());
        for (var entry : told.entrySet()) {
            TagWire.write(out, entry.getKey());
            out.varInt(entry.getValue().ordinal());
            out.varInt(
                    entry.getValue() == TagReplicationState.TAG_AND_COUNT_TO_ALL ? heldExplicitly(entry.getKey()) : 1);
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
     * several states to the highest. Ordered by name, so the bytes do not move when nothing did.
     */
    private Map<GameplayTag, TagReplicationState> toldTags() {
        Map<GameplayTag, TagReplicationState> told = new TreeMap<>(Comparator.comparing(GameplayTag::name));
        for (var layer : tagLayers.entrySet()) {
            if (layer.getKey() == TagReplicationState.NONE) {
                continue;
            }
            layer.getValue()
                    .forEachExplicit((tag, count) ->
                            told.merge(tag, layer.getKey(), (a, b) -> a.ordinal() >= b.ordinal() ? a : b));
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
     * <p>On the owner's copy a {@link TagReplicationState#SIMULATED_TAG_ONLY} tag is skipped — it comes from an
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
            TagReplicationState state =
                    TagReplicationState.values()[Math.min(in.varInt(), TagReplicationState.values().length - 1)];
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
        return !isAuthority()
                && host != null
                && ESEntityRuntime.owningPlayer(host) instanceof Player player
                && player.isLocalPlayer();
    }

    @Override
    public String toString() {
        return "AbilitySystemComponent{tags=" + tagLayers + "}";
    }
}
