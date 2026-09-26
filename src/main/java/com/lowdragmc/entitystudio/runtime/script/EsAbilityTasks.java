package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Function;

/**
 * <b>The one wait an ability task is made of</b> — what {@code EsLatentNodes.awaitTimer} is to a
 * script's {@code Delay}, for the waits that are subscriptions rather than clocks (doc 33 §26).
 *
 * <p>Every task node has the same three-line shape, and it is Unreal's:
 *
 * <ol>
 *   <li>Being <b>resumed</b> for a wait this node started — put the payload on the pins and fire
 *       the one the task named.</li>
 *   <li>Already waiting — do nothing. A task node reached twice while its wait is open is a
 *       re-trigger, and Unreal's tasks do not restart on one either.</li>
 *   <li>Otherwise — start the task and register it under the node, so the activation gives the
 *       subscription back when the ability ends.</li>
 * </ol>
 *
 * <p>⚠️⚠️⚠️ <b>A task node outside an ability does nothing, loudly.</b> These nodes are declared
 * against {@link EsAbilityGraph} so they cannot be placed in a character script at all, but an
 * ability graph can still be run by something that is not an activation — a test harness, a
 * {@code giveBlueprint} tree. Unreal refuses a latent node in a function graph for the same reason,
 * and the alternative here is a wire that looks connected and never fires.
 */
public final class EsAbilityTasks {

    private EsAbilityTasks() {
    }

    /**
     * The run's extra when a task resumes its node: which node, which pin to fire, and whatever the
     * task has to hand over.
     *
     * <p>⚠️ The pin is the task's to choose, not the node's, because one wait has several endings —
     * a montage finishes, blends out or is interrupted, and they are three pins on one node. That is
     * the same shape {@code EsMontageNodes.MontageCallback} already uses.
     */
    public static final class TaskResume {
        private final NodeModel node;
        private final String pin;
        @Nullable
        private final Object value;
        private boolean taken;

        public TaskResume(NodeModel node, String pin, @Nullable Object value) {
            this.node = node;
            this.pin = pin;
            this.value = value;
        }

        public NodeModel node() {
            return node;
        }

        public String pin() {
            return pin;
        }

        @Nullable
        public Object value() {
            return value;
        }

        /**
         * Whether this is {@code node}'s resume to take — <b>once</b>. The run it starts goes on from the node, and
         * a wire that leads back into the same node ({@code Cancelled → Wait Target Data}, to try again) reaches
         * it with this still in the context: taken a second time it would fire the same pin again, for ever.
         */
        public boolean take(NodeModel node) {
            if (taken || this.node != node) {
                return false;
            }
            taken = true;
            return true;
        }
    }

    /** What a task is handed so it can come back — see {@link #await}. */
    public interface Resumer {
        /** Resume the node that started this task and fire {@code pin} — ending the task first, for a one-shot wait. */
        void fire(String pin, @Nullable Object value);

        /**
         * The same, ending the task first even in a wait that keeps waiting: the pin that is its last —
         * {@code Cancelled} on a {@code CustomMulti} {@code Wait Target Data}, after which the node may start anew.
         */
        void finish(String pin, @Nullable Object value);
    }

    /**
     * Fires the pin a resume named, if this execution is one.
     *
     * @return true when the node was resumed and has already flowed — the caller must return
     */
    public static boolean resumed(ExecContext ctx, String valueOutput) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        TaskResume resume = context == null ? null : context.extra(TaskResume.class);
        if (resume == null || !resume.take(ctx.getNode())) {
            return false;
        }
        if (valueOutput != null && resume.value() != null) {
            ctx.setOutput(valueOutput, resume.value());
        }
        ctx.flow(resume.pin());
        return true;
    }

    /**
     * Starts {@code task} under this node unless it is already waiting.
     *
     * <p>{@code start} is handed a {@link Resumer} and returns what to cancel; returning null means
     * the task could not start (nothing to listen to), and nothing is registered.
     *
     * @param what the node's display name, for the one warning this can produce
     */
    public static void await(ExecContext ctx, String what, Function<Resumer, AbilityTask> start) {
        await(ctx, what, true, start);
    }

    /**
     * The same, and with {@code once} false a wait that <b>keeps</b> waiting after it fires — Unreal's
     * {@code OnlyTriggerOnce = false}: every further event resumes the node again, until the ability ends.
     */
    public static void await(ExecContext ctx, String what, boolean once, Function<Resumer, AbilityTask> start) {
        AbilityActivation activation = activationOf(ctx);
        if (activation == null) {
            WarnOnce.warn("ability-task-no-activation:" + what,
                    "[es] {} only works inside an ability that is running; it does nothing here", what);
            return;
        }
        NodeModel node = ctx.getNode();
        UUID id = node.getUid();
        if (activation.hasTask(id)) {
            return;   // already waiting — a re-trigger, which Unreal's tasks ignore too
        }
        // ⚠️ The resumer ends the task BEFORE resuming, not after: the node is about to run again,
        // and a node that finds itself still waiting takes branch 2 above and does nothing. That is
        // the whole failure mode of a one-shot wait that forgot to unsubscribe first.
        Resumer resumer = new Resumer() {
            @Override
            public void fire(String pin, @Nullable Object value) {
                resume(pin, value, once);
            }

            @Override
            public void finish(String pin, @Nullable Object value) {
                resume(pin, value, true);
            }

            private void resume(String pin, @Nullable Object value, boolean end) {
                if (activation.hasEnded()) {
                    return;
                }
                if (end) {
                    activation.endTask(id);
                }
                activation.resume(node, new TaskResume(node, pin, value));
            }
        };
        AbilityTask task = start.apply(resumer);
        if (task == null) {
            // ⚠️⚠️⚠️ Nothing to listen to — an unfilled tag, an empty attribute id. Said out loud,
            // because the alternative is the failure this whole file exists to avoid: the ability
            // starts, stops at this node, never continues, and nothing is logged. A node waiting on
            // something nobody named is a wire that looks connected and is not.
            WarnOnce.warn("ability-task-unset:" + what + ":" + node.getUid(),
                    "[es] {} has nothing to wait on — fill in the tag or attribute it should watch; "
                            + "the ability will stop here for ever", what);
            return;
        }
        activation.beginTask(id, task);
    }

    /** The activation running this graph, or null when something else is. */
    @Nullable
    public static AbilityActivation activationOf(ExecContext ctx) {
        ScriptContext context = EsScriptEnv.contextOf(ctx);
        LatentHost host = context == null ? null : context.latent();
        return host instanceof AbilityActivation activation && !activation.hasEnded() ? activation : null;
    }

    /** The ability system the activation belongs to, or null. */
    @Nullable
    public static AbilitySystemComponent systemOf(ExecContext ctx) {
        AbilityActivation activation = activationOf(ctx);
        return activation == null ? null : activation.system();
    }
}
