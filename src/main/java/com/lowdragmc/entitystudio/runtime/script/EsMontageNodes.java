package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The montage half of a script's vocabulary (doc 24 §4.8, §4.9.3): the calls that play and steer
 * montages on the prefab's animation blueprint component, and the entries its montage events
 * enter — Unreal's {@code PlayMontage} / {@code Montage_*} calls and {@code OnMontageStarted /
 * BlendingOut / BlendedIn / Ended}, {@code OnMontageSectionChanged} and
 * {@code OnPlayMontageNotifyBegin / End}.
 *
 * <p>One event, one entry node (doc 22 §6.5), not Unreal's one latent node with five exec pins;
 * a run is tied to its montage by the instance id the play call returns (§9-19). The steering
 * calls find the player through the script's owner: the first
 * {@link AnimationBlueprintComponent} on the tree, which is where the montages of a character
 * live.
 */
public final class EsMontageNodes {

    public static final String GROUP = "es_montage";

    private EsMontageNodes() {
    }

    /** Class-load trigger — {@code EsScriptGraph} calls it so the registry has seen these nodes. */
    public static void init() {
    }

    /** Which montage event an entry waits on. */
    public enum Kind { STARTED, BLENDING_OUT, BLENDED_IN, ENDED, SECTION_CHANGED, NOTIFY_BEGIN, NOTIFY_END }

    /**
     * What a montage entry's run carries — the {@code extra} on its {@link ScriptContext}.
     *
     * @param montage the montage's own name (the asset's {@code name}, what the entries filter on)
     * @param notifyName the notify's name for the two notify kinds, else empty
     */
    public record MontageEvent(Kind kind, String montage, int instanceId, boolean interrupted, String section,
                               boolean looped, String notifyName) {
    }

    /** What every montage entry node answers, so a component can index and filter them. */
    public interface MontageEntry {
        Kind kind();

        /** The montage name (or notify name) this entry is limited to; empty for any. */
        String filter();
    }

    @Nullable
    static ScriptContext contextOf(ExecContext ctx) {
        EsScriptEnv env = EsScriptEnv.of(ctx.getExecutor());
        return env == null ? null : env.context();
    }

    @Nullable
    static ScriptContext contextOf(EvalContext ctx) {
        EsScriptEnv env = EsScriptEnv.of(ctx.getExecutor());
        return env == null ? null : env.context();
    }

    /**
     * The montages of an object: its own animation blueprint component's, else the first one's
     * below it (a script on the character, the mesh and its blueprint on a child). Null when
     * there is none anywhere under it.
     */
    @Nullable
    public static MontagePlayer playerOn(@Nullable ESObject object) {
        if (object == null) {
            return null;
        }
        AnimationBlueprintComponent component = object.getComponent(AnimationBlueprintComponent.class);
        if (component == null) {
            component = object.getComponentInChildren(AnimationBlueprintComponent.class);
        }
        return component == null ? null : component.montages();
    }

    /**
     * The montages a node acts on: those of its {@code target} pin, which unwired is the script's
     * owner ({@link ScriptTargets}). Null when the target is null or has no blueprint under it.
     */
    @Nullable
    static MontagePlayer playerFor(ExecContext ctx, @Nullable ScriptContext context, String node) {
        return playerOn(ScriptTargets.of(ctx, context, node));
    }

    @Nullable
    static MontagePlayer playerFor(EvalContext ctx, @Nullable ScriptContext context, String node) {
        return playerOn(ScriptTargets.of(ctx, context, node));
    }

    /** The montage a reference names through the tree's library, or null (an empty ref too). */
    @Nullable
    static Montage montageOf(@Nullable ScriptContext context, String ref) {
        if (context == null || context.tree() == null || ref.isEmpty()) {
            return null;
        }
        return context.tree().assets().montage(ref);
    }

    /**
     * What a node's {@code montage} option means for the calls below: {@code null} is "every
     * montage" and is only ever the answer for an <b>empty</b> option.
     *
     * <p>⚠️ A reference that names a montage the library cannot resolve is NOT "every montage".
     * Collapsing the two is how a Stop Montage whose asset was renamed comes to stop everything
     * the character is playing, and how Montage Is Playing on a missing asset reports true because
     * something unrelated is running. This throws the call away instead, and says so once.
     */
    private record Target(@Nullable Montage montage, boolean valid) {
        static final Target ALL = new Target(null, true);
    }

    private static Target targetOf(@Nullable ScriptContext context, String ref, String what) {
        if (ref.isEmpty()) {
            return Target.ALL;
        }
        Montage montage = montageOf(context, ref);
        if (montage == null) {
            ESRpc.warnOnce("montage-ref:" + what + ":" + ref,
                    "{} names a montage the library cannot resolve: '{}' — the call was dropped", what, ref);
            return new Target(null, false);
        }
        return new Target(montage, true);
    }

    /** The option every steering node carries: a montage reference, picked from the library. */
    static void defineMontageOption(IOptionDefinitionContext ctx) {
        ctx.addOption(MONTAGE_OPTION, TypeHandles.STRING)
                .withDisplayName(net.minecraft.network.chat.Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(InspectorFields.assetRef("es.node.option.montage",
                                InspectorFields.AssetKind.MONTAGE,
                                () -> value.getValue() instanceof String ref ? ref : "",
                                value::setValue))))
                .build();
    }

    public static final String MONTAGE_OPTION = "montage";

    /** Whether {@code section} is a section of the montage being steered (or of the playing one). */
    private static boolean namesASection(MontagePlayer player, @Nullable Montage montage, String section) {
        Montage subject = montage;
        if (subject == null) {
            MontageInstance instance = player.instances().isEmpty() ? null : player.instances().get(0);
            subject = instance == null ? null : instance.montage();
        }
        return subject != null && subject.isValidSectionName(section);
    }

    @Nullable
    private static MontageEvent eventOf(ExecContext ctx) {
        ScriptContext context = contextOf(ctx);
        return context == null ? null : context.extra(MontageEvent.class);
    }

    private static void publish(ExecContext ctx, @Nullable MontageEvent event) {
        ctx.setOutput("montage", event == null ? "" : event.montage());
        ctx.setOutput("instanceId", event == null ? -1 : event.instanceId());
    }

    // ---- steering: Montage_* on the component's player ----

    /**
     * {@code Montage_Play}: starts the montage the reference names on the prefab's animation
     * blueprint, stopping whatever was playing in its group. {@code instanceId} is how the
     * entries below are told apart, and -1 when nothing played — no blueprint component on the
     * tree, no such montage, or one with nothing on its slots.
     */
    @NodeAttribute(name = "es_play_montage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PlayMontage extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;
        @InputPort
        public float playRate = 1f;
        @InputPort
        public float startAt = 0f;
        /**
         * The key this play is made under, for the authority to inherit; 0 on the copy that owns
         * the entity means "make one" — see {@link com.lowdragmc.entitystudio.core.montage.MontageInstance#predictionKey()}.
         * A script sends the {@code key} output up with its Server RPC and feeds it back into this
         * input there, which is how the server's play and the client's are known to be one play.
         */
        @InputPort
        public int predictionKey = 0;
        @OutputPort
        public int instanceId = -1;
        /** The montage's length in seconds, 0 when nothing played. */
        @OutputPort
        public float length;
        /** The prediction key the play was made under — what to send with the request. */
        @OutputPort
        public int key;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = contextOf(ctx);
            String ref = ctx.getOption("montage", String.class, "");
            MontagePlayer player = playerFor(ctx, context, "Play Montage");
            Montage montage = montageOf(context, ref);
            int id = -1;
            float length = 0f;
            Integer given = ctx.getInput("predictionKey", Integer.class, 0);
            int key = given == null ? 0 : given;
            if (player != null && montage != null) {
                Float rate = ctx.getInput("playRate", Float.class, 1f);
                Float start = ctx.getInput("startAt", Float.class, 0f);
                if (key == 0 && context != null && context.isClient() && context.isLocallyControlled()) {
                    // a predicted play: the authority's record confirms it by this rather than
                    // arriving as a second play of the same montage
                    key = MontagePlayer.nextPredictionKey();
                }
                id = player.play(montage, ref, rate == null ? 1f : rate, start == null ? 0f : start, true, key);
                length = montage.length();
            } else if (!ref.isEmpty()) {
                // ⚠️ The key carries which failure it is. Keyed on the reference alone, one
                // entity missing a blueprint component burns the key and the next entity's
                // genuinely unresolvable reference says nothing at all.
                ESRpc.warnOnce((player == null ? "play-montage-no-component:" : "play-montage-missing:") + ref,
                        player == null
                                ? "Play Montage '{}' ran on a prefab with no animation blueprint component"
                                : "Play Montage found no montage at '{}'", ref);
            }
            ctx.setOutput("instanceId", id);
            ctx.setOutput("length", length);
            ctx.setOutput("key", key);
            ctx.flow("next");
        }
    }

    /**
     * {@code Montage_Stop}: blends out the active instance of the named montage, or every active
     * montage when the reference is empty. {@code blendOut < 0} means the montage's own time.
     */
    @NodeAttribute(name = "es_stop_montage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class StopMontage extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;
        @InputPort
        public float blendOut = -1f;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Stop Montage");
            Target target = targetOf(context, ctx.getOption("montage", String.class, ""), "Stop Montage");
            if (player != null && target.valid()) {
                Float time = ctx.getInput("blendOut", Float.class, -1f);
                player.stop(time == null ? -1f : time, target.montage());
            }
            ctx.flow("next");
        }
    }

    /** {@code Montage_JumpToSection}; {@code ok} is false when nothing is playing or the section is unknown. */
    @NodeAttribute(name = "es_montage_jump_to_section", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageJumpToSection extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;
        @InputPort
        public String section = "";
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Jump To Section");
            Target target = targetOf(context, ctx.getOption("montage", String.class, ""),
                    "Montage Jump To Section");
            String section = ctx.getInput("section", String.class, "");
            boolean ok = player != null && target.valid() && section != null && !section.isEmpty()
                    && player.jumpToSection(section, target.montage());
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /** {@code Montage_SetNextSection}: relinks {@code from → to} on the playing instance; an empty {@code to} unlinks. */
    @NodeAttribute(name = "es_montage_set_next_section", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageSetNextSection extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;
        @InputPort
        public String from = "";
        @InputPort
        public String to = "";
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Set Next Section");
            Target target = targetOf(context, ctx.getOption("montage", String.class, ""),
                    "Montage Set Next Section");
            String from = ctx.getInput("from", String.class, "");
            String to = ctx.getInput("to", String.class, "");
            boolean ok = player != null && target.valid() && from != null && !from.isEmpty()
                    && namesASection(player, target.montage(), from)
                    // ⚠️ An empty `to` is a deliberate unlink; a `to` that names nothing is a typo,
                    // and passing it through would unlink too — silently cutting a combo chain and
                    // reporting success. Unreal validates both ends.
                    && (to == null || to.isEmpty() || namesASection(player, target.montage(), to))
                    && player.setNextSection(from, to == null ? "" : to, target.montage());
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /** {@code Montage_IsPlaying}: of the named montage, or of any when the reference is empty. */
    @NodeAttribute(name = "es_montage_is_playing", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageIsPlaying extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;

        @OutputPort
        public boolean playing;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Is Playing");
            Target target = targetOf(context, ctx.getOption("montage", String.class, ""),
                    "Montage Is Playing");
            ctx.setOutput("playing", player != null && target.valid() && player.isPlaying(target.montage()));
        }
    }

    /** {@code Montage_GetPosition} and {@code Montage_GetCurrentSection}: 0 and empty when nothing plays. */
    @NodeAttribute(name = "es_get_montage_position", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMontagePosition extends AnnotatedNode {
        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageOption(ctx);
        }
        /** What to act on: an object of the tree; unwired, the script's owner. See {@link ScriptTargets}. */
        @InputPort
        public ESObject target;

        @OutputPort
        public float position;
        @OutputPort
        public String section = "";

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Get Montage Position");
            Target target = targetOf(context, ctx.getOption("montage", String.class, ""),
                    "Get Montage Position");
            boolean answerable = player != null && target.valid();
            ctx.setOutput("position", answerable ? player.position(target.montage()) : 0f);
            ctx.setOutput("section", answerable ? player.currentSection(target.montage()) : "");
        }
    }

    // ---- entries: what the component's listener fires ----

    /** {@code OnMontageStarted}. {@code filter} limits it to a montage by name; empty is any. */
    @NodeAttribute(name = "es_on_montage_started", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageStarted extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        public Kind kind() {
            return Kind.STARTED;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            publish(ctx, eventOf(ctx));
            ctx.flow("next");
        }
    }

    /** {@code OnMontageBlendingOut}: the montage began to leave; {@code interrupted} says whether something stopped it. */
    @NodeAttribute(name = "es_on_montage_blending_out", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageBlendingOut extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public boolean interrupted;

        @Override
        public Kind kind() {
            return Kind.BLENDING_OUT;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("interrupted", event != null && event.interrupted());
            ctx.flow("next");
        }
    }

    /** {@code OnMontageBlendedIn}: the blend-in reached full weight. */
    @NodeAttribute(name = "es_on_montage_blended_in", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageBlendedIn extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        public Kind kind() {
            return Kind.BLENDED_IN;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            publish(ctx, eventOf(ctx));
            ctx.flow("next");
        }
    }

    /** {@code OnMontageEnded}: the instance is gone, blended out or cut. */
    @NodeAttribute(name = "es_on_montage_ended", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageEnded extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public boolean interrupted;

        @Override
        public Kind kind() {
            return Kind.ENDED;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("interrupted", event != null && event.interrupted());
            ctx.flow("next");
        }
    }

    /** {@code OnMontageSectionChanged}: a boundary crossed or a jump; {@code looped} when it re-entered itself. */
    @NodeAttribute(name = "es_on_montage_section_changed", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageSectionChanged extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public String section = "";
        @OutputPort
        public boolean looped;

        @Override
        public Kind kind() {
            return Kind.SECTION_CHANGED;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("section", event == null ? "" : event.section());
            ctx.setOutput("looped", event != null && event.looped());
            ctx.flow("next");
        }
    }

    /**
     * {@code OnPlayMontageNotifyBegin}: a notify with the {@code es:montage_notify_window} handler
     * opened on a montage — an attack's damage window. {@code filter} is the notify's name.
     */
    @NodeAttribute(name = "es_on_montage_notify_begin", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageNotifyBegin extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String name = "";
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        public Kind kind() {
            return Kind.NOTIFY_BEGIN;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("name", event == null ? "" : event.notifyName());
            ctx.flow("next");
        }
    }

    /** {@code OnPlayMontageNotifyEnd}: the window closed — reached its end, or the montage ended inside it. */
    @NodeAttribute(name = "es_on_montage_notify_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageNotifyEnd extends AnnotatedNode implements MontageEntry {
        @Option
        public String filter = "";
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String name = "";
        @OutputPort
        public String montage = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        public Kind kind() {
            return Kind.NOTIFY_END;
        }

        @Override
        public String filter() {
            return optionValue("filter", String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("name", event == null ? "" : event.notifyName());
            ctx.flow("next");
        }
    }
}
