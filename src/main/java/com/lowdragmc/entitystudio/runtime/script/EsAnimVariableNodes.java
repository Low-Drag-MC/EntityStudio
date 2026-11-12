package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The animation blueprint's variables, from a script</b> — the half of Unreal's
 * {@code Cast To AnimBP → Set Var} that a character script uses to tell its animation what state
 * the character is in: a weapon drawn, a stance taken, anything the pose graph should switch on
 * that no movement reader can answer.
 *
 * <p>Why a variable of the <i>blueprint</i> and not of the script: the blueprint's variable block
 * is already replicated ({@code AnimationBlueprintComponent}'s {@code vars}, NET and SAVE), so a
 * value written here on the server reaches every copy, arrives whole for a client that joins late,
 * and comes back from a save — none of which a script variable does. The owning client writes it
 * too, ahead of the server, for the same reason it predicts a montage: the pose should not wait a
 * round trip. The server's block overwrites the client's on the next update, which for a value the
 * server is about to set the same way is invisible, and for one it disagrees with is a correction.
 *
 * <p>The event graph's own writes ({@code Set Variable} in the blueprint) go to the running graph;
 * these go to the context the graph is fed from every tick, so a name both write is the event
 * graph's — a script should not fight an event graph over a variable, and does not need to: the
 * event graph reads the mover, and this is for what the mover does not know.
 */
public final class EsAnimVariableNodes {

    /** With the other script nodes: it is the script's way of reaching its animation. */
    public static final String GROUP = "es_script";
    /** The variable's name — a pin: which variable is a value like any other, read when the node runs. */
    public static final String VAR_PIN = "var";
    /** The variable's type — an option: it decides the value pin's type. */
    public static final String TYPE_OPTION = "type";

    private EsAnimVariableNodes() {}

    /** Forces the class to load, so the annotated nodes register. */
    public static void init() {}

    /** The three kinds the context stores — the blueprint's own {@code VarType}s that are not references. */
    public enum VarKind {
        BOOL,
        FLOAT,
        INT;

        TypeHandle handle() {
            return switch (this) {
                case BOOL -> TypeHandles.BOOL;
                case FLOAT -> TypeHandles.FLOAT;
                case INT -> TypeHandles.INT;
            };
        }
    }

    /**
     * The variable context of the blueprint component the pin names, or null when there is none —
     * {@link ScriptTargets} has already said so once by then. The context is the component's, not the
     * graph's, so it is there before a graph is built and on a server that never builds one.
     */
    @Nullable
    private static AnimContext contextOf(@Nullable AnimationBlueprintComponent blueprint) {
        return blueprint == null ? null : blueprint.animContext();
    }

    /**
     * Writes a variable of the target's animation blueprint by name — the value its pose graph and
     * transition rules read from the next tick, on this copy at once and on every other copy when
     * the server's block arrives. {@code ok} is false when the target has no blueprint component
     * under it, or the name is empty.
     *
     * <p>⚠️ A copy that is not the authority writes a <b>prediction</b>: the server's block
     * overwrites it on the next update, and only for the names the server writes — a name the
     * server never sets stays as the client left it. So a script that writes on the owning client
     * writes the same name on the server (the sword example chains this node after the montage on
     * both sides), or writes on the authority alone and accepts a round trip for the pose.
     */
    @NodeAttribute(name = "es_set_anim_variable", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class SetAnimVariable extends AnnotatedNode {
        @InputPort
        public String var = "";

        @Option
        public VarKind type = VarKind.BOOL;

        @ExecInputPort
        public ExecutionFlow trigger;

        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree or the blueprint component itself; unwired, the
         * script's owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            // no build(): an input builder is registered as it is made — see SetScriptVariable
            ctx.addInputPort(
                            "value",
                            optionValue(TYPE_OPTION, VarKind.class, VarKind.BOOL)
                                    .handle())
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.value"));
        }

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getInput(VAR_PIN, String.class, "");
            VarKind kind = ctx.getOption(TYPE_OPTION, VarKind.class, VarKind.BOOL);
            AnimContext vars = name == null || name.isEmpty()
                    ? null
                    : contextOf(ScriptTargets.component(
                            ctx, context, "Set Anim Variable", AnimationBlueprintComponent.class));
            if (vars != null) {
                switch (kind == null ? VarKind.BOOL : kind) {
                    case BOOL -> vars.setBool(name, Boolean.TRUE.equals(ctx.getInput("value", Boolean.class, false)));
                    case FLOAT -> {
                        Float value = ctx.getInput("value", Float.class, 0f);
                        vars.setFloat(name, value == null ? 0f : value);
                    }
                    case INT -> {
                        Integer value = ctx.getInput("value", Integer.class, 0);
                        vars.setInt(name, value == null ? 0 : value);
                    }
                }
            }
            ctx.setOutput("ok", vars != null);
            ctx.flow("next");
        }
    }

    /**
     * Reads a variable of the target's animation blueprint by name — what {@link SetAnimVariable}
     * wrote, on this copy or on the server, which makes it the way a script asks about a state
     * that is decided elsewhere: a proxy's script reading whether the weapon is drawn. A name
     * nothing has written answers the type's zero with {@code ok} true; {@code ok} is false only
     * when there is no blueprint component to ask.
     */
    @NodeAttribute(name = "es_get_anim_variable", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetAnimVariable extends AnnotatedNode {
        @InputPort
        public String var = "";

        @Option
        public VarKind type = VarKind.BOOL;
        /**
         * What to ask: an object of the tree or the blueprint component itself; unwired, the
         * script's owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean ok;

        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            ctx.addOutputPort(
                            "value",
                            optionValue(TYPE_OPTION, VarKind.class, VarKind.BOOL)
                                    .handle())
                    .withDisplayName(net.minecraft.network.chat.Component.translatable("kg.pin.value"))
                    .build();
        }

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            String name = ctx.getInput(VAR_PIN, String.class, "");
            VarKind kind = ctx.getOption(TYPE_OPTION, VarKind.class, VarKind.BOOL);
            if (kind == null) {
                kind = VarKind.BOOL;
            }
            AnimContext vars = contextOf(
                    ScriptTargets.component(ctx, context, "Get Anim Variable", AnimationBlueprintComponent.class));
            String key = name == null ? "" : name;
            Object value =
                    switch (kind) {
                        case BOOL -> vars != null && vars.getBool(key, false);
                        case FLOAT -> vars == null ? 0f : vars.getFloat(key, 0f);
                        case INT -> vars == null ? 0 : vars.getInt(key, 0);
                    };
            ctx.setOutput("value", value);
            ctx.setOutput("ok", vars != null);
        }
    }
}
