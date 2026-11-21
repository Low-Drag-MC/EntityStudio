package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.warp.SwitchOffCondition;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacement;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.HeaderConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * The reference types a script graph passes around: an object of a prefab tree, one of its
 * components, and the supertype of the two that a {@code target} pin is typed as. Unreal's
 * {@code Actor} and {@code ActorComponent} pins, plus the one Unreal does not need because it casts.
 *
 * <p>A node acting on something — playing a montage, pushing a flag — takes the place it acts on
 * through a {@link #TARGET} pin; left unwired, the pin means the script's own owner ({@code self}),
 * see {@link ScriptTargets}. Made with {@code fromType}, the same way KilaGraph makes its
 * {@code Entity} handle, so a node declaring a field of the class gets this handle without naming it.
 *
 * <p>Shown as {@code ESObject} / {@code ESComponent}, with the prefix: the blueprint library already
 * has an {@code Object} (anything at all), and a pin that reads "Object" beside it would be taken
 * for that one.
 */
public final class EsScriptTypeHandles {

    public static final TypeHandle OBJECT = TypeHandleHelpers.fromType(ESObject.class, "ESObject");
    public static final TypeHandle COMPONENT = TypeHandleHelpers.fromType(ESComponent.class, "ESComponent");
    /**
     * What a {@code target} pin is: an object of a tree, or a component on one — see
     * {@link ESTarget}. Both of the two above are assignable to it, which is the whole point: the
     * connection rule is Java's ({@code CustomGraphModelImpl.canAssignTo} → {@code isAssignableFrom}),
     * so a pin typed as the supertype takes either without a cast node, while an {@code Entity} — which
     * is neither — is still refused.
     */
    public static final TypeHandle TARGET = TypeHandleHelpers.fromType(ESTarget.class, "ES Target");
    /** A timer on the tree, by handle — what {@code Set Timer by Event} returns and {@code Clear Timer} takes. */
    public static final TypeHandle TIMER = TypeHandleHelpers.fromType(ESTimers.Handle.class, "Timer Handle");
    /**
     * One of a script's events, to run later — Unreal's delegate pin: what {@code Create Event} makes and
     * {@code Set Timer by Event} takes. Wired only, as Unreal's red pin is.
     */
    public static final TypeHandle EVENT_REF = TypeHandleHelpers.fromType(ScriptEventRef.class, "Event");
    /** One thing a trace or a sweep met — Unreal's {@code FHitResult} (doc 41 §5.2). */
    public static final TypeHandle HIT_RESULT = TypeHandleHelpers.fromType(HitResult.class, "Hit Result");
    /** One thing an overlap found — Unreal's {@code FOverlapResult}. */
    public static final TypeHandle OVERLAP_RESULT = TypeHandleHelpers.fromType(OverlapResult.class, "Overlap Result");
    /**
     * A rigid body of the level's physics — what a hit on a crate names and {@code Add Impulse At Location} pushes; the
     * physics half of Unreal's primitive component pin (doc 56 §19).
     */
    public static final TypeHandle PHYSICS_BODY = TypeHandleHelpers.fromType(PhysicsBody.class, "Physics Body");
    /** A borrowed collision switch — what {@code Borrow Collision} hands back and {@code Return Collision} takes (doc 41 §4.3). */
    public static final TypeHandle COLLISION_LEASE =
            TypeHandleHelpers.fromType(CollisionLease.class, "Collision Lease");
    /** One playing FX — what {@code Spawn FX} returns and {@code Stop FX Instance} takes; null on a server. */
    public static final TypeHandle FX = TypeHandleHelpers.fromType(FxHandle.class, "FX Instance");
    /**
     * One time a scene was put into the level — what {@code Place Scene} hands over and the scene placement nodes take
     * (doc 65 §10.27); none on a client. A variable cannot save it: a script run again after a reload finds a recorded
     * one again by where it is, or by an entity that came with it.
     */
    public static final TypeHandle SCENE_PLACEMENT =
            TypeHandleHelpers.fromType(ScenePlacement.class, "Scene Placement");
    /** A motion warping switch-off condition — what the {@code Switch Off … Condition} nodes make and {@code Add Switch Off Condition} takes. */
    public static final TypeHandle SWITCH_OFF_CONDITION =
            TypeHandleHelpers.fromType(SwitchOffCondition.class, "Switch Off Condition");
    /** Who an ability is aimed at — Unreal's {@code FGameplayAbilityTargetDataHandle} (doc 41 §10.1). */
    public static final TypeHandle TARGET_DATA = TypeHandleHelpers.fromType(TargetDataHandle.class, "Target Data");
    /** Which bodies of a target data to keep — Unreal's {@code FGameplayTargetDataFilterHandle}. */
    public static final TypeHandle TARGET_DATA_FILTER =
            TypeHandleHelpers.fromType(TargetDataFilter.class, "Target Data Filter");
    /** A point, a body or an object to aim from — Unreal's {@code FGameplayAbilityTargetingLocationInfo}. */
    public static final TypeHandle TARGETING_LOCATION =
            TypeHandleHelpers.fromType(TargetingLocation.class, "Targeting Location");
    /** How a target actor is confirmed — Unreal's {@code EGameplayTargetingConfirmation}. */
    public static final TypeHandle TARGETING_CONFIRMATION =
            TypeHandleHelpers.fromType(WaitTargetDataTask.ConfirmationType.class, "Targeting Confirmation");
    /** What a gameplay event carries — Unreal's {@code FGameplayEventData}. */
    public static final TypeHandle GAMEPLAY_EVENT_DATA =
            TypeHandleHelpers.fromType(GameplayEventData.class, "Gameplay Event Data");
    /** Where an effect came from — Unreal's {@code FGameplayEffectContextHandle}. */
    public static final TypeHandle EFFECT_CONTEXT = TypeHandleHelpers.fromType(EffectContext.class, "Effect Context");
    /**
     * An effect made ready to apply, with the numbers only its caller knows — Unreal's
     * {@code FGameplayEffectSpecHandle}: what {@code Make Outgoing Spec} makes, {@code Assign Set By Caller
     * Magnitude} fills in and {@code Apply Effect Spec} applies.
     */
    public static final TypeHandle EFFECT_SPEC = TypeHandleHelpers.fromType(EffectSpec.class, "Effect Spec");

    /** What one {@code Bind Event} bound — what it returns and {@code Unbind Event} takes, as a timer's handle is. */
    public static final TypeHandle EVENT_BINDING =
            TypeHandleHelpers.fromType(BoundEvents.Handle.class, "Event Binding");

    /**
     * A kind of component, by its type id — Unreal's {@code TSubclassOf<UActorComponent>} pin on
     * {@code Get Component By Class}. Edited as the list the Add Component menu offers; empty is any kind.
     */
    public static final TypeHandle COMPONENT_TYPE =
            TypeHandleHelpers.customType(String.class, "ES_COMPONENT_TYPE", "Component Type");

    /** A declared event, by its id — what {@code Unbind All Events} takes; edited as the event list. */
    public static final TypeHandle EVENT = TypeHandleHelpers.customType(String.class, "ES_EVENT", "Event");

    /**
     * An FX, by its Photon id ({@code photon:test}) — Unreal's {@code UNiagaraSystem} pin on
     * {@code Set Niagara System Asset}. Edited as a search over every FX the client can see; the editor is the
     * client's to set ({@code FxPickers}), since only a client knows what FX there are.
     */
    public static final TypeHandle FX_ASSET = TypeHandleHelpers.customType(String.class, "ES_FX_ASSET", "FX Asset");

    /**
     * An attribute, by its id ({@code es:health}) — Unreal's {@code FGameplayAttribute} pin. Edited as a search over
     * every attribute Java registered and the library declares; the editor is the client's to set
     * ({@code AttributeConfigurator.registerPinEditor}), since the authored ones live in its library. A plain
     * {@code String} still wires in, as into a tag pin.
     */
    public static final TypeHandle ATTRIBUTE = TypeHandleHelpers.customType(String.class, "ES_ATTRIBUTE", "Attribute");

    /** The colour a component pin is drawn in — the bare {@code ESComponent} one, and each component class's own. */
    public static final int COMPONENT_COLOR = 0xFF8FD18F;

    /**
     * A label, not a control: a target cannot be typed in, but leaving it alone means something
     * ({@link ScriptTargets}), and a pin whose only editor would be blank said that nowhere but in a tooltip. The
     * {@link #TARGET} type carries it for every hand-written node's target pin; a script member's target pin is typed
     * as its own class, so the member nodes hand it to each pin ({@code MemberNodes}).
     */
    public static final ITypeConfigurable OWN_TARGET = (value, type) -> IConfigurable.create(
            group -> group.addConfigurator(new HeaderConfigurator(Component.translatable("es.node.target.owner"), 0)));

    /** A World UI's tick mode — the pin of {@code Set Tick Mode}, Unreal's {@code ETickMode}. */
    public static final TypeHandle WORLD_UI_TICK_MODE =
            TypeHandleHelpers.fromType(WorldUITickMode.class, "World UI Tick Mode");

    static {
        // a default for the enum, or an unwired pin's constant is null: an enum constant with no default shows its
        // first choice in the editor while emitting null (KilaGraph's own note on DIRECTION), so a "Set Tick Mode"
        // left at what it displays would set nothing
        TypeHandleHelpers.setCustomDefaultValue(WORLD_UI_TICK_MODE, () -> WorldUITickMode.AUTOMATIC);
        TypeHandleHelpers.setCustomDefaultValue(
                TARGETING_CONFIRMATION, () -> WaitTargetDataTask.ConfirmationType.INSTANT);
        TypeHandleHelpers.setCustomColor(OBJECT, 0xFF6FB3E8);
        TypeHandleHelpers.setCustomColor(COMPONENT, COMPONENT_COLOR);
        // between the two it accepts, so a target pin reads as the family it belongs to
        TypeHandleHelpers.setCustomColor(TARGET, 0xFF7FC2BE);
        TypeHandleHelpers.setCustomConfigurable(TARGET, OWN_TARGET);
        TypeHandleHelpers.setCustomColor(TIMER, 0xFFD9B36F);
        // Unreal's delegate red
        TypeHandleHelpers.setCustomColor(EVENT_REF, 0xFFFF3838);
        // a colour's handle is LDLib2's own: asked by class — an rpc argument, a variable — an HDRColor is that one,
        // not a bare handle no colour pin wires to (doc 49)
        KGTypeHandles.registerOverride(HDRColor.class, TypeHandles.HDR_COLOR);
        TypeHandleHelpers.setCustomColor(HIT_RESULT, 0xFF6FD1C8);
        TypeHandleHelpers.setCustomColor(OVERLAP_RESULT, 0xFF6FC0D1);
        TypeHandleHelpers.setCustomColor(PHYSICS_BODY, 0xFFE0C06F);
        TypeHandleHelpers.setCustomColor(COLLISION_LEASE, 0xFF8FD16F);
        TypeHandleHelpers.setCustomColor(FX, 0xFFC79BFF);
        TypeHandleHelpers.setCustomColor(SCENE_PLACEMENT, 0xFF9FC77F);
        TypeHandleHelpers.setCustomColor(SWITCH_OFF_CONDITION, 0xFFE0A66B);
        TypeHandleHelpers.setCustomColor(TARGET_DATA, 0xFFE07A6B);
        TypeHandleHelpers.setCustomColor(TARGET_DATA_FILTER, 0xFFD9906B);
        TypeHandleHelpers.setCustomColor(TARGETING_LOCATION, 0xFFD1B06F);
        TypeHandleHelpers.setCustomColor(GAMEPLAY_EVENT_DATA, 0xFFB98FE0);
        TypeHandleHelpers.setCustomColor(EFFECT_CONTEXT, 0xFF8F9FE0);
        TypeHandleHelpers.setCustomColor(EFFECT_SPEC, 0xFF9F8FE0);
        TypeHandleHelpers.setCustomColor(EVENT_BINDING, 0xFFD98F8F);
        // Unlabelled, as every inline editor here is: the pin draws its own name beside it
        TypeHandleHelpers.setCustomColor(COMPONENT_TYPE, 0xFF8FD18F);
        TypeHandleHelpers.setCustomDefaultValue(COMPONENT_TYPE, () -> "");
        TypeHandleHelpers.setCustomConfigurable(
                COMPONENT_TYPE,
                (value, type) -> IConfigurable.create(group -> {
                    List<String> ids = new ArrayList<>();
                    for (ESComponentType candidate : ESComponents.all()) {
                        ids.add(candidate.id());
                    }
                    Collections.sort(ids);
                    ids.addFirst("");
                    group.addConfigurator(new SelectorConfigurator<>(
                            "",
                            () -> value.getValue() instanceof String id ? id : "",
                            value::setValue,
                            "",
                            false,
                            ids,
                            id -> id.isEmpty() ? "es.node.option.component_type.any" : id));
                }));
        TypeHandleHelpers.setCustomColor(FX_ASSET, 0xFFC79BFF);
        TypeHandleHelpers.setCustomDefaultValue(FX_ASSET, () -> "");
        TypeHandleHelpers.setCustomColor(ATTRIBUTE, 0xFF6FA8E0);
        TypeHandleHelpers.setCustomDefaultValue(ATTRIBUTE, () -> "");
        TypeHandleHelpers.setCustomColor(EVENT, 0xFFE0A0A0);
        TypeHandleHelpers.setCustomDefaultValue(EVENT, () -> "");
        TypeHandleHelpers.setCustomConfigurable(
                EVENT,
                (value, type) -> IConfigurable.create(group -> group.addConfigurator(
                        ESEventDocs.picker(() -> value.getValue() instanceof String id ? id : "", value::setValue))));
    }

    /** Forces the class to load, so the colours are set before the first graph is drawn — and the asset handles with it. */
    public static void init() {
        EsAssetTypeHandles.init();
    }

    private EsScriptTypeHandles() {}
}
