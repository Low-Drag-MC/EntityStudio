package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Abilities in a script</b> — Unreal's {@code TryActivateAbilityByClass} and {@code EndAbility},
 * as nodes.
 *
 * <p>An ability is named by its <b>asset id</b> rather than by handle: a handle is the runtime
 * identity of one grant and a graph has no way to have got hold of one, while the id is what an
 * author typed into the component's list. A body granted the same ability twice activates the first
 * grant, which is the one an author means when there is only ever one.
 *
 * <p>⚠️ {@code End Ability} is not a courtesy. An ability that is never ended stays active, and the
 * next activation is refused — so a body whose swing forgot to end it can never swing again. That is
 * Unreal's contract and its sharp edge; making it automatic would break every ability that waits.
 */
public final class EsAbilityNodes {

    public static final String GROUP = "es_abilities";

    /** The pin every node that names an ability carries. */
    public static final String ABILITY_PIN = "ability";

    private EsAbilityNodes() {
    }

    /**
     * The ability pin — an <b>input of the ability asset type</b>, so the library picker is its
     * editor while it is unwired. Same reason as {@code EsEffectNodes.defineEffectPin}: an asset an
     * author chooses is a pin of that asset's type, never a String they have to type exactly.
     */
    static void defineAbilityPin(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
        ctx.addInputPort(ABILITY_PIN, EsAssetTypeHandles
                        .of(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.ABILITY))
                .withDefaultValue("")
                .build();
    }

    /** Loaded by {@link EsScriptGraph}'s static init, like every other node family here. */
    public static void init() {
    }

    @Nullable
    private static AbilitySpec find(@Nullable AbilitySystemComponent system, String id, String node) {
        if (system == null) {
            return null;
        }
        AbilitySpec spec = system.abilityNamed(id);
        if (spec == null) {
            // ⚠️ Said out loud: "granted" and "exists" are different, and a graph activating an
            // ability the body was never given does nothing with nothing to see.
            ESRpc.warnOnce("ability-not-granted:" + node + ":" + id,
                    "{} names the ability '{}', which this body has not been granted", node, id);
        }
        return spec;
    }

    /**
     * <b>Activate Ability</b> — runs a granted ability, if it may run: Unreal's {@code TryActivateAbility}.
     *
     * <p>Refused when the body has not been granted it, when it is already running, and by the gates
     * ({@code AbilitySystemComponent.canActivateAbility}). ⚠️ Where it runs is the ability's execution
     * policy: asked on the server for a player's body, a locally predicted ability is handed to that
     * player's client — which is what {@code allowRemoteActivation} (on by default, as Unreal's) permits.
     */
    @NodeAttribute(name = "es_activate_ability", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ActivateAbility extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** Which ability — an asset-typed pin, defined in {@link #onDefineDynamicPorts}. */
        @SuppressWarnings("unused")
        public String ability = "";

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineAbilityPin(ctx);
        }
        /** Whether an ability that runs on the other side may be sent there — Unreal's {@code bAllowRemoteActivation}. */
        @InputPort
        public boolean allowRemoteActivation = true;
        /** Whether it started, or was sent to where it runs. False when it is not granted, or refused. */
        @OutputPort
        public boolean activated;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Activate Ability");
            String id = ctx.getInput(ABILITY_PIN, String.class, "");
            AbilitySpec spec = find(system, id, "Activate Ability");
            Boolean remote = ctx.getInput("allowRemoteActivation", Boolean.class, true);
            boolean activated = spec != null && system.tryActivateAbility(spec.handle(), remote == null || remote);
            ctx.setOutput("activated", activated);
            ctx.flow("next");
        }
    }

    /**
     * <b>Activate Abilities By Tag</b> — every granted ability whose asset tags carry all of {@code tags} and
     * whose tag requirements hold, tried: Unreal's {@code TryActivateAbilitiesByTag}
     * ({@code AbilitySystemComponent.tryActivateAbilitiesByTag}). Names what the abilities are rather than which.
     */
    @NodeAttribute(name = "es_activate_abilities_by_tag", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ActivateAbilitiesByTag extends AnnotatedNode {
        public static final String TAGS_PIN = "tags";

        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** Whether an ability that runs on the other side may be sent there — Unreal's {@code bAllowRemoteActivation}. */
        @InputPort
        public boolean allowRemoteActivation = true;
        /** Whether any of them started, or was sent to where it runs. */
        @OutputPort
        public boolean activated;

        /** The tags, as a container pin — the tag list editor while it is unwired. */
        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            ctx.addInputPort(TAGS_PIN, EsTagTypeHandles.TAG_CONTAINER).withDefaultValue("").build();
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Activate Abilities By Tag");
            var tags = com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(
                    ctx.getInput(TAGS_PIN, String.class, ""));
            Boolean remote = ctx.getInput("allowRemoteActivation", Boolean.class, true);
            ctx.setOutput("activated", system != null
                    && system.tryActivateAbilitiesByTag(tags, remote == null || remote));
            ctx.flow("next");
        }
    }

    /**
     * <b>End Ability</b> — says the ability is finished, so that it may be activated again.
     *
     * <p>⚠️ An ability's own body calls this. See the class note for what happens when it does not.
     */
    @NodeAttribute(name = "es_end_ability", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class EndAbility extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public String ability = "";
        /** Whether it was running to be ended. */
        @OutputPort
        public boolean ended;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "End Ability");
            String id = ctx.getInput(ABILITY_PIN, String.class, "");
            AbilitySpec spec = find(system, id, "End Ability");
            ctx.setOutput("ended", spec != null && system.endAbility(spec.handle()));
            ctx.flow("next");
        }
    }

    /**
     * <b>Is Ability Active</b> — whether it is running right now.
     *
     * <p>Pure. An ability the body has not been granted reads false, which is the same answer as
     * "granted and not running" on purpose: a graph asking whether it may swing wants one question
     * answered, not two.
     */
    @NodeAttribute(name = "es_is_ability_active", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class IsAbilityActive extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public String ability = "";
        @OutputPort
        public boolean active;
        /** Whether the body has it at all — the other half of a false above. */
        @OutputPort
        public boolean granted;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Is Ability Active");
            AbilitySpec spec = system == null ? null
                    : system.abilityNamed(ctx.getInput(ABILITY_PIN, String.class, ""));
            ctx.setOutput("active", spec != null && spec.isActive());
            ctx.setOutput("granted", spec != null);
        }
    }

    /**
     * <b>Input Confirm</b> — Unreal's {@code InputConfirm}: tells whatever on the body is waiting on the
     * player's confirm (a {@code Wait Confirm Cancel}, a target actor waiting to be confirmed) — once, then
     * it is forgotten. What a script calls from the key it chose for confirming.
     */
    @NodeAttribute(name = "es_input_confirm", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class InputConfirm extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Input Confirm");
            if (system != null) {
                system.inputConfirm();
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Press Input ID</b> — Unreal's {@code PressInputID}: the player pressed the input the grants carrying
     * {@code inputId} answer to. One not running starts; one running is told, and a {@code Wait Input Press} in it
     * fires. What a script calls from the key it bound to that input.
     */
    @NodeAttribute(name = "es_press_input_id", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PressInputId extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        /** Whose; unwired, the script's own body. */
        @InputPort
        public ESTarget target;
        /** The input — what the grants were given it as. */
        @InputPort
        public int inputId;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Press Input ID");
            if (system != null) {
                system.abilityLocalInputPressed(ctx.getInput("inputId", Integer.class, 0));
            }
            ctx.flow("next");
        }
    }

    /** <b>Release Input ID</b> — Unreal's {@code ReleaseInputID}: the release half of {@link PressInputId}. */
    @NodeAttribute(name = "es_release_input_id", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ReleaseInputId extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public int inputId;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Release Input ID");
            if (system != null) {
                system.abilityLocalInputReleased(ctx.getInput("inputId", Integer.class, 0));
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Give Ability</b> — Unreal's {@code K2_GiveAbility}, authority only: grants the ability at a level, answering
     * to an input ({@code -1} for none), and hands back the grant's handle. The owner's client is told.
     */
    @NodeAttribute(name = "es_give_ability", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GiveAbility extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        /** Which ability — an asset-typed pin, defined in {@link #onDefineDynamicPorts}. */
        @SuppressWarnings("unused")
        public String ability = "";
        @InputPort(display = "es.pin.level")
        public int level = 1;
        /** The input it answers to; {@code -1} for none. */
        @InputPort
        public int inputId = AbilitySpec.NO_INPUT;
        /** The grant — what {@code Clear Ability} takes; {@code 0} when nothing was granted (on a client, say). */
        @OutputPort
        public int handle;

        @Override
        protected void onDefineDynamicPorts(
                com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext ctx) {
            defineAbilityPin(ctx);
        }

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Give Ability");
            String id = ctx.getInput(ABILITY_PIN, String.class, "");
            var def = system == null || id == null || id.isEmpty() ? null : system.resolveAbility(id);
            if (system != null && def == null && id != null && !id.isEmpty()) {
                ESRpc.warnOnce("give-ability-missing:" + id, "Give Ability names '{}', which is not an ability", id);
            }
            ctx.setOutput("handle", def == null ? 0 : system.grantAbility(def,
                    ctx.getInput("level", Integer.class, 1), ctx.getInput("inputId", Integer.class, AbilitySpec.NO_INPUT)));
            ctx.flow("next");
        }
    }

    /** <b>Clear Ability</b> — Unreal's {@code ClearAbility}, authority only: takes back the grant under a handle. */
    @NodeAttribute(name = "es_clear_ability", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearAbility extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        /** The grant, as {@code Give Ability} handed it back. */
        @InputPort
        public int handle;
        @OutputPort
        public boolean cleared;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Clear Ability");
            ctx.setOutput("cleared", system != null && system.isAuthority()
                    && system.revokeAbility(ctx.getInput("handle", Integer.class, 0)));
            ctx.flow("next");
        }
    }

    /**
     * <b>Clear All Abilities With Input ID</b> — Unreal's {@code ClearAllAbilitiesWithInputID}, authority only:
     * takes back every grant answering to the input.
     */
    @NodeAttribute(name = "es_clear_all_abilities_with_input_id", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class ClearAllAbilitiesWithInputId extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;
        @InputPort
        public int inputId;
        /** How many were taken back. */
        @OutputPort
        public int cleared;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Clear All Abilities With Input ID");
            ctx.setOutput("cleared", system == null || !system.isAuthority() ? 0
                    : system.revokeAbilitiesWithInputId(ctx.getInput("inputId", Integer.class, 0)));
            ctx.flow("next");
        }
    }

    /**
     * <b>Find All Abilities With Input ID</b> — Unreal's {@code FindAllAbilitiesWithInputID}: the handles of the grants
     * answering to the input. On the owner's client too, which is told each grant's input.
     */
    @NodeAttribute(name = "es_find_all_abilities_with_input_id", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class FindAllAbilitiesWithInputId extends AnnotatedNode {
        @InputPort
        public ESTarget target;
        @InputPort
        public int inputId;
        @OutputPort
        public java.util.List<Integer> handles;

        @Override
        public void evaluate(EvalContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Find All Abilities With Input ID");
            java.util.List<Integer> found = new java.util.ArrayList<>(1);
            if (system != null) {
                for (AbilitySpec spec : system.abilitiesWithInputId(ctx.getInput("inputId", Integer.class, 0))) {
                    found.add(spec.handle());
                }
            }
            ctx.setOutput("handles", found);
        }
    }

    /** <b>Input Cancel</b> — Unreal's {@code InputCancel}: the cancel half of {@link InputConfirm}. */
    @NodeAttribute(name = "es_input_cancel", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class InputCancel extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Input Cancel");
            if (system != null) {
                system.inputCancel();
            }
            ctx.flow("next");
        }
    }

    /**
     * <b>Target Confirm</b> — Unreal's {@code TargetConfirm}: every target actor the body's abilities have up is
     * confirmed, each one that allows a confirm now — not the player's confirm, which only what listens for it hears.
     */
    @NodeAttribute(name = "es_target_confirm", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TargetConfirm extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Target Confirm");
            if (system != null) {
                system.targetConfirm();
            }
            ctx.flow("next");
        }
    }

    /** <b>Target Cancel</b> — Unreal's {@code TargetCancel}: every target actor the body's abilities have up is cancelled. */
    @NodeAttribute(name = "es_target_cancel", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class TargetCancel extends AnnotatedNode {
        @ExecInputPort
        public TypeHandles.ExecutionFlow trigger;
        @ExecOutputPort
        public TypeHandles.ExecutionFlow next;
        @InputPort
        public ESTarget target;

        @Override
        public void execute(ExecContext ctx) {
            AbilitySystemComponent system = ScriptTargets.abilitySystem(
                    ctx, EsScriptEnv.contextOf(ctx), "Target Cancel");
            if (system != null) {
                system.targetCancel();
            }
            ctx.flow("next");
        }
    }
}
