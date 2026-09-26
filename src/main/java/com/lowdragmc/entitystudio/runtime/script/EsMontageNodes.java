package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.kilagraph.graph.core.ExecInputPort;
import com.lowdragmc.kilagraph.graph.core.ExecOutputPort;
import com.lowdragmc.kilagraph.graph.core.InputPort;
import com.lowdragmc.kilagraph.graph.core.Option;
import com.lowdragmc.kilagraph.graph.core.OutputPort;
import com.lowdragmc.kilagraph.graph.exec.EvalContext;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.ExecutionFlow;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;


/**
 * The montage half of a script's vocabulary (doc 24 §4.8, §4.9.3): the calls that play and steer
 * montages on the prefab's animation blueprint component, and the entries its montage events
 * enter — Unreal's {@code PlayMontage} / {@code Montage_*} calls and {@code OnMontageStarted /
 * BlendingOut / BlendedIn / Ended}, {@code OnMontageSectionChanged} and
 * {@code OnPlayMontageNotifyBegin / End}.
 *
 * <p>One event, one entry node (doc 22 §6.5), not Unreal's one latent node with five exec pins;
 * a run is tied to its montage by the instance id the play call returns (§9-19). The steering
 * calls act on their {@code target} pin (doc 24 §12.3): the object's own
 * {@link AnimationBlueprintComponent}, else the first below it; unwired, the target is the
 * script's owner, and the entries listen on that same object's montages — so a script hears
 * what it plays on itself, and not what it aims at a weapon.
 */
public final class EsMontageNodes {

    public static final String GROUP = "es_montage";

    /** How fast a play the server refused fades — Unreal's {@code MONTAGE_PREDICTION_REJECT_FADETIME}. */
    public static final float PREDICTION_REJECT_FADE_SECONDS = 0.25f;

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
     * @param montage the montage's own name (the asset's {@code name} field)
     * @param montageRef the library reference it was played from — the identity replication and a
     *                   {@code Play Montage} pin use, and the one two montages cannot share
     * @param notifyName the notify's name for the two notify kinds, else empty
     */
    public record MontageEvent(Kind kind, String montage, String montageRef, int instanceId, boolean interrupted,
                               String section, boolean looped, String notifyName) {
    }

    /** The option every entry filters on: a {@link MontageFilter}, or a notify name on the two notify kinds. */
    public static final String FILTER_OPTION = "filter";
    /** The extra option the two notify entries carry: which montages their notify has to be on. */
    public static final String MONTAGE_FILTER_OPTION = "montage";

    /** What every montage entry node answers, so a component can index and filter them. */
    public interface MontageEntry extends ScriptHostedEntry {
        Kind kind();

        /**
         * What this entry is limited to: a {@link MontageFilter} for the five lifecycle kinds, and
         * the notify's <b>name</b> for the two notify kinds. Empty for any.
         */
        String filter();

        /**
         * Which montages a <b>notify</b> entry accepts, on top of the notify name — a
         * {@link MontageFilter}. Empty for any, and empty on the kinds whose {@link #filter()} is
         * already the montage.
         */
        default String montageFilter() {
            return "";
        }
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
        // getComponentInChildren looks at the object's own components before its children's
        AnimationBlueprintComponent component = object.getComponentInChildren(AnimationBlueprintComponent.class);
        return component == null ? null : component.montages();
    }

    /**
     * The montages a node's {@code target} pin names — the blueprint component it resolves to, and
     * that component's player. Null when there is none, which {@link ScriptTargets} has already
     * reported by the time this returns: <b>every</b> montage node gets that report, where before
     * only {@code Play Montage} said anything and the other seven quietly did nothing.
     */
    @Nullable
    private static MontagePlayer playerFor(ExecContext ctx, @Nullable ScriptContext context, String what) {
        AnimationBlueprintComponent blueprint =
                ScriptTargets.component(ctx, context, what, AnimationBlueprintComponent.class);
        return blueprint == null ? null : blueprint.montages();
    }

    @Nullable
    private static MontagePlayer playerFor(EvalContext ctx, @Nullable ScriptContext context, String what) {
        AnimationBlueprintComponent blueprint =
                ScriptTargets.component(ctx, context, what, AnimationBlueprintComponent.class);
        return blueprint == null ? null : blueprint.montages();
    }

    /** The name to blame in a warning, without assuming a context has an owner. */
    private static String ownerName(@Nullable ScriptContext context) {
        return context == null || context.owner() == null ? "?" : context.owner().name();
    }

    /** The montage a reference names through the tree's library, or null (an empty ref too). */
    @Nullable
    static Montage montageOf(@Nullable ScriptContext context, String ref) {
        if (context == null || context.tree() == null || ref.isEmpty()) {
            return null;
        }
        return context.tree().assets().get(ESAssetKinds.MONTAGE, ref);
    }

    /**
     * What a node's {@code montage} input pin means for the calls below: {@code null} is "every
     * montage" and is only ever the answer for an <b>empty</b> pin.
     *
     * <p>⚠️ A reference that names a montage the library cannot resolve is NOT "every montage".
     * Collapsing the two is how a Stop Montage whose asset was renamed comes to stop everything
     * the character is playing, and how Montage Is Playing on a missing asset reports true because
     * something unrelated is running. This throws the call away instead, and says so once.
     */
    private record Selection(@Nullable Montage montage, boolean valid) {
        static final Selection ALL = new Selection(null, true);
    }

    private static Selection selectionOf(@Nullable ScriptContext context, String ref, String what) {
        if (ref.isEmpty()) {
            return Selection.ALL;
        }
        Montage montage = montageOf(context, ref);
        if (montage == null) {
            ESRpc.warnOnce("montage-ref:" + what + ":" + ref,
                    "{} names a montage the library cannot resolve: '{}' — the call was dropped", what, ref);
            return new Selection(null, false);
        }
        return new Selection(montage, true);
    }

    /**
     * The montage pin every steering node carries — Unreal's {@code Montage to Play}: an
     * <b>input</b> of the montage asset type ({@link EsAssetTypeHandles}), so a Montage variable or
     * another node can feed it, with the library picker as its editor while it is unwired (the
     * picker comes with the type). The value is the asset's library path.
     */
    static void defineMontagePin(IPortDefinitionContext ctx) {
        ctx.addInputPort(MONTAGE_PIN, EsAssetTypeHandles.of(ESAssetKinds.MONTAGE))
                .withDefaultValue("")
                .build();
    }

    public static final String MONTAGE_PIN = "montage";

    private static String montageRef(ExecContext ctx) {
        String ref = ctx.getInput(MONTAGE_PIN, String.class, "");
        return ref == null ? "" : ref;
    }

    private static String montageRef(EvalContext ctx) {
        String ref = ctx.getInput(MONTAGE_PIN, String.class, "");
        return ref == null ? "" : ref;
    }

    /**
     * A montage event coming back to the {@code Play Montage} node that made the play — Unreal's
     * {@code PlayMontageCallbackProxy} delegates, as the node's latent exec outputs. The component
     * runs the node again with this as the run's extra; the node sees it is being resumed rather
     * than asked to play, publishes the event and fires the matching pin.
     */
    public record MontageCallback(NodeModel node, String pin, int instanceId, String notifyName) {
    }

    /**
     * <b>Is this execution a montage event coming back to the node that made the play?</b> If so,
     * put the payload on the pins, fire the one the event named, and say so.
     *
     * <p>Shared by {@code Play Montage} and the ability task that wraps it, because the road back is
     * the same one — the component tracks the play, the latent host decides where the event lands,
     * and the node is run again with the callback as the run's extra.
     *
     * <p>⚠️ {@code notifyName} is set on every pin, not only the two notify ones: a node whose
     * output still held the last notify's name would hand a stale string to whatever read it after
     * {@code onCompleted}.
     *
     * @return true when the node was resumed and has already flowed — the caller must return
     */
    public static boolean resumedByCallback(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        MontageCallback callback = context == null ? null : context.extra(MontageCallback.class);
        if (callback == null || callback.node() != ctx.getNode()) {
            return false;
        }
        ctx.setOutput("instanceId", callback.instanceId());
        ctx.setOutput("notifyName", callback.notifyName());
        ctx.flow(callback.pin());
        return true;
    }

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
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        return context == null ? null : context.extra(MontageEvent.class);
    }

    private static void publish(ExecContext ctx, @Nullable MontageEvent event) {
        ctx.setOutput("montage", event == null ? "" : event.montage());
        ctx.setOutput("montageRef", event == null ? "" : event.montageRef());
        ctx.setOutput("instanceId", event == null ? -1 : event.instanceId());
    }

    /**
     * The five lifecycle entries' filter: which montages they want to hear about — one asset, one
     * tag, one name, or every one. See {@link MontageFilterOption}.
     */
    private static void defineMontageFilter(IOptionDefinitionContext ctx, AnnotatedNode node) {
        MontageFilterOption.define(ctx, node, FILTER_OPTION, "es.node.option.montage_filter");
    }

    /**
     * The two notify entries' pair of options: <b>which notify</b> and <b>which montage</b>.
     *
     * <p>⚠️ The notify's name is declared here rather than as a plain {@code @Option} field, because
     * a field's option takes its <b>id</b> as its row label — and the id has to stay {@code filter}
     * for every graph on disk to keep its value, while "Filter" is exactly the wrong word for a box
     * you type a notify's name into. It is the only row on these two nodes that is not a filter at
     * all, and it sat next to one called "Which montage".
     */
    private static void defineNotifyOptions(IOptionDefinitionContext ctx, AnnotatedNode node) {
        ctx.addOption(FILTER_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.notify_name"))
                .withDefaultValue("")
                .build();
        MontageFilterOption.define(ctx, node, MONTAGE_FILTER_OPTION, "es.node.option.montage_filter");
    }

    // ---- steering: Montage_* on the component's player ----

    /**
     * {@code Montage_Play}, in the shape of Unreal's {@code Play Montage} node: the montage is a
     * pin, the play starts at {@code startAt} and jumps to {@code startingSection} when one is
     * named, {@code stopAllMontages} ends whatever else plays in the montage's group (Unreal's
     * {@code bStopAllMontages}, whose rule is "one montage per group"), and the montage's later
     * life comes back through the latent pins — {@code onCompleted} when it played through,
     * {@code onBlendOut} when its blend-out starts, {@code onInterrupted} when something cut it
     * short, {@code onNotifyBegin} / {@code onNotifyEnd} for its notify windows with
     * {@code notifyName} set — the way {@code PlayMontageCallbackProxy} calls back. {@code next}
     * continues at once.
     *
     * <p>What Unreal's node does not have: {@code instanceId} (this play, for the On Montage entry
     * nodes, which hear every play on the object), {@code length} as an output rather than a return
     * value, and the prediction key pair — the piece of the Gameplay Ability System's
     * {@code FGameplayAbilityRepAnimMontage} a script here does by hand, since nothing in vanilla
     * Unreal replicates a montage played outside an ability. -1, 0 and 0 when nothing played: a null
     * target, no blueprint component under it, no such montage, or one with nothing on its slots.
     */
    @NodeAttribute(name = "es_play_montage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class PlayMontage extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        /** Continues at once, whether or not anything played — Unreal's {@code Then}. */
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * The montage's blend-in finished and it is fully on — Unreal's {@code OnBlendedIn}.
         *
         * <p>⚠️ Not the same moment as {@code next}, which is the frame the play was asked for. The
         * difference is the blend, and it is the moment anything that trusts what the animation is
         * showing has to wait for.
         */
        @ExecOutputPort
        public ExecutionFlow onBlendedIn;
        /** The montage played to its end. */
        @ExecOutputPort
        public ExecutionFlow onCompleted;
        /** The montage began blending out, by reaching its end or by being stopped. */
        @ExecOutputPort
        public ExecutionFlow onBlendOut;
        /** Something stopped the montage before its end — another play in its group, a Stop Montage. */
        @ExecOutputPort
        public ExecutionFlow onInterrupted;
        /** A notify window of this play opened; {@code notifyName} says which. */
        @ExecOutputPort
        public ExecutionFlow onNotifyBegin;
        /** A notify window of this play closed; {@code notifyName} says which. */
        @ExecOutputPort
        public ExecutionFlow onNotifyEnd;
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public float playRate = 1f;
        @InputPort
        public float startAt = 0f;
        /** Jumps here right after starting, when named — Unreal's {@code Starting Section}. */
        @InputPort
        public String startingSection = "";
        /** Ends the other montages of this montage's group first — Unreal's {@code bStopAllMontages}. */
        @InputPort
        public boolean stopAllMontages = true;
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
        /** The montage's length in seconds, 0 when nothing played — what Unreal's {@code Montage_Play} returns. */
        @OutputPort
        public float length;
        /** The prediction key the play was made under — what to send with the request. */
        @OutputPort
        public int key;
        /** On the two notify pins: the notify's name. Empty on the others. */
        @OutputPort
        public String notifyName = "";

        @Override
        public void execute(ExecContext ctx) {
            if (resumedByCallback(ctx)) {
                return;
            }
            Played played = play(ctx, "Play Montage");
            ctx.setOutput("instanceId", played.instanceId());
            ctx.setOutput("length", played.length());
            ctx.setOutput("key", played.key());
            ctx.setOutput("notifyName", "");
            ctx.flow("next");
        }
    }

    /**
     * What a play answered: the player it went to, this instance, the montage's length, and the
     * prediction key it was made under. {@code instanceId} of -1 means nothing played, and the
     * helper has already said why.
     */
    public record Played(@Nullable MontagePlayer player, int instanceId, float length, int key) {
    }

    /**
     * <b>Plays the montage this node names</b>, starting at the section it names, and hands the play
     * to whoever is watching so the node's latent pins can fire.
     *
     * <p>Shared by {@code Play Montage} and the ability task that wraps it. ⚠️ One copy rather than
     * two because of everything the body below turns out to be about — the predicted key, starting
     * AT a section rather than jumping to it, and finding the tracker on the tree. Each of those was
     * a bug once, and a second copy is a second chance to have only one of them.
     *
     * <p>⚠️⚠️ <b>The calling node must declare every pin this reads</b>, because
     * {@code ExecContext.getInput} <b>throws</b> for a port that is not there rather than answering
     * the fallback beside it:
     * {@code target}, {@link #MONTAGE_PIN}, {@code playRate}, {@code startAt}, {@code stopAllMontages},
     * {@code startingSection}, {@code predictionKey}. Found twice in ten minutes while writing the
     * second caller — the node ran, threw inside the executor, and the only symptom above ground was
     * a montage that never played.
     */
    public static Played play(ExecContext ctx, String what) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        String ref = montageRef(ctx);
        MontagePlayer player = playerFor(ctx, context, what);
        Montage montage = montageOf(context, ref);
        int id = -1;
        float length = 0f;
        Integer given = ctx.getInput("predictionKey", Integer.class, 0);
        int key = given == null ? 0 : given;
        if (player != null && montage != null) {
            Float rate = ctx.getInput("playRate", Float.class, 1f);
            Float start = ctx.getInput("startAt", Float.class, 0f);
            Boolean stopAll = ctx.getInput("stopAllMontages", Boolean.class, true);
            String section = ctx.getInput("startingSection", String.class, "");
            AbilityActivation run = context != null && context.latent() instanceof AbilityActivation a ? a : null;
            if (key == 0 && run != null) {
                // ⚠️ An ability runs on both copies, so both file the play under the key they share —
                // the window's, or the run's own (AbilityActivation.montagePredictionKey)
                key = run.montagePredictionKey();
            }
            if (key == 0 && context != null && context.isClient() && context.isLocallyControlled()) {
                // a predicted play: the authority's record confirms it by this rather than
                // arriving as a second play of the same montage
                key = MontagePlayer.nextPredictionKey();
            }
            float from = start == null ? 0f : start;
            boolean sectionNamed = section != null && !section.isEmpty();
            int sectionIndex = sectionNamed ? montage.sectionIndex(section) : -1;
            if (sectionNamed && sectionIndex >= 0) {
                // ⚠️ Start THERE, rather than at 0 and jump: the root-motion move is anchored
                // where the play starts, and a play that began at the first section for one
                // instant carried that section's travel (a dodge started at its backward section
                // lunged forward first)
                from = montage.sectionStart(sectionIndex);
            }
            id = player.play(montage, ref, rate == null ? 1f : rate, from, stopAll == null || stopAll, key);
            length = montage.length();
            if (id > 0 && run != null && !run.system().isAuthority()
                    && run.system().predictionKeyForNewAction().isValidKey()) {
                // Unreal's OnPredictiveMontageRejected (AbilitySystemComponent_Abilities.cpp:3129–3134):
                // what this client predicted is taken back if the server says no
                int played = id;
                PredictionKeyDelegates.newRejectedDelegate(run.system().predictionKeyForNewAction().current(),
                        () -> {
                            MontageInstance instance = player.instance(played);
                            if (instance != null && instance.isPlaying()) {
                                player.stopInstance(played, PREDICTION_REJECT_FADE_SECONDS);
                            }
                        });
            }
            if (id > 0 && sectionNamed && sectionIndex < 0) {
                ESRpc.warnOnce("play-montage-section:" + ref + ":" + section,
                        "Play Montage '{}' names a starting section it has no section for: '{}'", ref, section);
            }
            if (id > 0 && context != null) {
                // ⚠️⚠️ The tracker is found on the TREE, not taken from the run's component. An
                // ability's run is started by the ability system, not by a script component —
                // and a Play Montage inside an ability whose callback pins never fire is a wire
                // that looks connected and is not. The run's latent host decides where the
                // events land (the activation for an ability, the component for a script).
                ScriptComponent script = context.component() instanceof ScriptComponent own ? own
                        : context.owner() == null ? null
                                : context.owner().getComponentInChildren(ScriptComponent.class);
                if (script != null) {
                    script.trackPlay(player, id, ctx.getNode(), context.latent());
                } else {
                    ESRpc.warnOnce("play-montage-untracked:" + ref,
                            "Play Montage '{}' played, but there is no Script component on this "
                                    + "body to watch it — its callback pins will never fire", ref);
                }
            }
        } else if (player != null) {
            // Only once there IS a player: without one, ScriptTargets has already said which of
            // "nothing to aim at" and "nothing with a blueprint on it" happened, in its own
            // words, and a second line about the montage would bury it.
            if (ref.isEmpty()) {
                // an unwired, unchosen pin — or a script saved when the montage was still an
                // option, which this build reads as nothing chosen: quietly playing nothing is
                // exactly how that migration would go unnoticed
                String owner = ownerName(context);
                ESRpc.warnOnce("play-montage-empty:" + owner,
                        "Play Montage on '{}' has no montage chosen — pick one on the node or wire the pin", owner);
            } else {
                ESRpc.warnOnce("play-montage-missing:" + ref, "Play Montage found no montage at '{}'", ref);
            }
        }
        return new Played(player, id, length, key);
    }

    /**
     * {@code Montage_Stop}: blends out the active instance of the named montage, or every active
     * montage when the reference is empty. {@code blendOut < 0} means the montage's own time.
     */
    @NodeAttribute(name = "es_stop_montage", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class StopMontage extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public float blendOut = -1f;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Stop Montage");
            Selection which = selectionOf(context, montageRef(ctx), "Stop Montage");
            if (player != null && which.valid()) {
                Float time = ctx.getInput("blendOut", Float.class, -1f);
                player.stop(time == null ? -1f : time, which.montage());
            }
            ctx.flow("next");
        }
    }

    /** {@code Montage_JumpToSection}; {@code ok} is false when nothing is playing or the section is unknown. */
    @NodeAttribute(name = "es_montage_jump_to_section", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageJumpToSection extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public String section = "";
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Jump To Section");
            Selection which = selectionOf(context, montageRef(ctx), "Montage Jump To Section");
            String section = ctx.getInput("section", String.class, "");
            // the owning client jumps ahead of the server it is about to ask, exactly as it plays
            // ahead of it: the jump is a prediction, and the authority's older records must not
            // pull it back to the section it left (MontageReplication)
            boolean predicted = context != null && context.isClient() && context.isLocallyControlled();
            boolean ok = player != null && which.valid() && section != null && !section.isEmpty()
                    && player.jumpToSection(section, which.montage(), predicted);
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /** {@code Montage_SetNextSection}: relinks {@code from → to} on the playing instance; an empty {@code to} unlinks. */
    @NodeAttribute(name = "es_montage_set_next_section", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageSetNextSection extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        @InputPort
        public String from = "";
        @InputPort
        public String to = "";
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Set Next Section");
            Selection which = selectionOf(context, montageRef(ctx), "Montage Set Next Section");
            String from = ctx.getInput("from", String.class, "");
            String to = ctx.getInput("to", String.class, "");
            boolean ok = player != null && which.valid() && from != null && !from.isEmpty()
                    && namesASection(player, which.montage(), from)
                    // ⚠️ An empty `to` is a deliberate unlink; a `to` that names nothing is a typo,
                    // and passing it through would unlink too — silently cutting a combo chain and
                    // reporting success. Unreal validates both ends.
                    && (to == null || to.isEmpty() || namesASection(player, which.montage(), to))
                    && player.setNextSection(from, to == null ? "" : to, which.montage());
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /** {@code Montage_IsPlaying}: of the named montage, or of any when the reference is empty. */
    @NodeAttribute(name = "es_montage_is_playing", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageIsPlaying extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean playing;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Montage Is Playing");
            Selection which = selectionOf(context, montageRef(ctx), "Montage Is Playing");
            ctx.setOutput("playing", player != null && which.valid() && player.isPlaying(which.montage()));
        }
    }

    /**
     * <b>Whether a named montage window is open right now</b> — the pull beside
     * {@code On Montage Notify Begin}'s push.
     *
     * <p><b>What it is for: interrupting a montage part-way.</b> An author marks the stretch of a
     * montage that may be cut short with a window notify — the recovery after a heavy swing, the tail
     * of a roll — and then asks this before letting the next action start. A light attack pressed there
     * plays over the roll (a play stops what is in its group, as Unreal's {@code bStopAllMontages}
     * does); movement there stops it with {@code Stop Montage}.
     *
     * <p>⚠️ <b>Unreal has no such window and neither does GAS</b> — the engine has
     * {@code Montage_Stop} and a {@code bInterrupted} flag on the way out, and nothing that says when a
     * montage is <i>willing</i> to be stopped. GAS's equivalent is an ability holding a blocking tag
     * until it is prepared to be cancelled. So the window is ours, and the decision it feeds stays in
     * the graph: the montage says "this part is interruptible", not "anybody may interrupt me".
     *
     * <p>⚠️ <b>Asked of the whole tree, not of one play.</b> "Am I inside a cancel window" is the
     * question, and which play opened it is not part of it — see {@link MontagePlayer#isWindowOpen}.
     *
     * <p>⚠️ <b>A variable fed by the Begin and End entries is not the same thing.</b> That is what this
     * replaces, and it has to be closed on every path a montage can leave a window by — its end, a
     * section jump, a stop, an interruption, the entity going away — which is bookkeeping an author
     * gets right four times out of five. This is closed by the montage runtime itself.
     */
    @NodeAttribute(name = "es_montage_in_window", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageInWindow extends AnnotatedNode {

        /** The notify's name, as {@code On Montage Notify Begin}'s filter spells it. */
        @Option
        public String window = "";

        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public boolean open;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerOn(ScriptTargets.of(ctx, context, "Montage In Window"));
            ctx.setOutput("open", player != null
                    && player.isWindowOpen(ctx.getOption("window", String.class, "")));
        }
    }

    /**
     * {@code Montage_SetPlayRate}: changes the speed of a montage that is <b>already playing</b>,
     * which {@code Play Montage}'s own rate pin can only do at the start.
     *
     * <p>With no montage named it sets every active one, as Unreal's does
     * ({@code AnimInstance.cpp:3100-3111}).
     *
     * <p>⚠️ Runs where it is called and is <b>replicated by state, not by call</b>: the rate is part
     * of a montage's replicated record ({@code MontageReplication}), so a server-side script's
     * change reaches the clients on the next update — and an owning client that changes it alone
     * will be pulled back to the authority's rate. A Timed Photon FX with Follow Animation Rate on
     * follows the new rate on its next tick (doc 27 §9.14).
     */
    @NodeAttribute(name = "es_montage_set_play_rate", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class MontageSetPlayRate extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }

        @ExecInputPort
        public ExecutionFlow trigger;
        @ExecOutputPort
        public ExecutionFlow next;
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;
        /** 1 is normal speed; negative plays backwards, as {@code Montage_SetPlayRate} allows. */
        @InputPort
        public float playRate = 1f;
        /** False when nothing was playing to be sped up. */
        @OutputPort
        public boolean ok;

        @Override
        public void execute(ExecContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Set Montage Play Rate");
            Selection which = selectionOf(context, montageRef(ctx), "Set Montage Play Rate");
            Float rate = ctx.getInput("playRate", Float.class, 1f);
            boolean ok = player != null && which.valid()
                    && player.setPlayRate(rate == null ? 1f : rate, which.montage());
            ctx.setOutput("ok", ok);
            ctx.flow("next");
        }
    }

    /**
     * {@code Montage_GetPlayRate}: the speed the montage is playing at, <b>0 when it is not
     * playing</b> — Unreal's own answer, and what tells "stopped" from "frozen at rate 0".
     */
    @NodeAttribute(name = "es_montage_get_play_rate", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMontagePlayRate extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public float playRate;

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Get Montage Play Rate");
            Selection which = selectionOf(context, montageRef(ctx), "Get Montage Play Rate");
            ctx.setOutput("playRate", player != null && which.valid() ? player.playRate(which.montage()) : 0f);
        }
    }

    /** {@code Montage_GetPosition} and {@code Montage_GetCurrentSection}: 0 and empty when nothing plays. */
    @NodeAttribute(name = "es_get_montage_position", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class GetMontagePosition extends AnnotatedNode {
        @Override
        protected void onDefineDynamicPorts(IPortDefinitionContext ctx) {
            defineMontagePin(ctx);
        }
        /**
         * What to act on: an object of the tree, or its blueprint component; unwired, the script's
         * owner. See {@link ScriptTargets}.
         */
        @InputPort
        public ESTarget target;

        @OutputPort
        public float position;
        @OutputPort
        public String section = "";

        @Override
        public void evaluate(EvalContext ctx) {
            ScriptContext context = EsScriptEnv.contextOf(ctx);
            MontagePlayer player = playerFor(ctx, context, "Get Montage Position");
            Selection which = selectionOf(context, montageRef(ctx), "Get Montage Position");
            boolean answerable = player != null && which.valid();
            ctx.setOutput("position", answerable ? player.position(which.montage()) : 0f);
            ctx.setOutput("section", answerable ? player.currentSection(which.montage()) : "");
        }
    }

    // ---- entries: what the component's listener fires ----

    /** {@code OnMontageStarted}. {@code filter} limits it to a montage by name; empty is any. */
    @NodeAttribute(name = "es_on_montage_started", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageStarted extends AnnotatedNode implements MontageEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        /** The library reference it was played from — what a Play Montage pin and replication use. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageFilter(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.STARTED;
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        /** The library reference it was played from — what a Play Montage pin and replication use. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public boolean interrupted;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageFilter(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.BLENDING_OUT;
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        /** The library reference it was played from — what a Play Montage pin and replication use. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageFilter(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.BLENDED_IN;
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        /** The library reference it was played from — what a Play Montage pin and replication use. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public boolean interrupted;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageFilter(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.ENDED;
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String montage = "";
        /** The library reference it was played from — what a Play Montage pin and replication use. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;
        @OutputPort
        public String section = "";
        @OutputPort
        public boolean looped;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineMontageFilter(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.SECTION_CHANGED;
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
     * opened on a montage — an attack's damage window. It is limited by two rows: <b>Notify</b>, the
     * name of the notify to wait for, and <b>Which montage</b>. Both empty is "every notify window
     * on every montage".
     */
    @NodeAttribute(name = "es_on_montage_notify_begin", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageNotifyBegin extends AnnotatedNode implements MontageEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String name = "";
        @OutputPort
        public String montage = "";
        /** The library reference the montage was played from — how to tell two of the same name apart. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineNotifyOptions(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.NOTIFY_BEGIN;
        }

        @Override
        public String montageFilter() {
            return optionValue(MONTAGE_FILTER_OPTION, String.class, "");
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
        }

        @Override
        public void execute(ExecContext ctx) {
            MontageEvent event = eventOf(ctx);
            publish(ctx, event);
            ctx.setOutput("name", event == null ? "" : event.notifyName());
            ctx.flow("next");
        }
    }

    /**
     * {@code OnPlayMontageNotifyEnd}: the window closed — reached its end, or the montage ended
     * inside it. Limited by the same two rows as {@link OnMontageNotifyBegin}.
     */
    @NodeAttribute(name = "es_on_montage_notify_end", group = GROUP, graphTypes = EsScriptGraph.class)
    public static class OnMontageNotifyEnd extends AnnotatedNode implements MontageEntry {
        @ExecOutputPort
        public ExecutionFlow next;
        @OutputPort
        public String name = "";
        @OutputPort
        public String montage = "";
        /** The library reference the montage was played from — how to tell two of the same name apart. */
        @OutputPort
        public String montageRef = "";
        @OutputPort
        public int instanceId = -1;

        @Override
        protected void onDefineExtraOptions(IOptionDefinitionContext ctx) {
            defineNotifyOptions(ctx, this);
        }

        @Override
        public Kind kind() {
            return Kind.NOTIFY_END;
        }

        @Override
        public String montageFilter() {
            return optionValue(MONTAGE_FILTER_OPTION, String.class, "");
        }

        @Override
        public String filter() {
            return optionValue(FILTER_OPTION, String.class, "");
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
