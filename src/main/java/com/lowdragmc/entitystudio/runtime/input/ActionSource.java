package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;

/**
 * How a component asks what an input action is worth, without knowing where the answer comes from.
 *
 * <p>The same inversion {@code ESAssets} makes, for the same reason and with the same shape:
 * the thing that evaluates input is {@code client/input/ESInputRuntime}, and a component in
 * {@code runtime} may not name {@code net.minecraft.client}. So the client installs an answerer and
 * the component asks through this.
 *
 * <p><b>Answering nothing is correct, not a failure.</b> A dedicated server has no keyboard, a
 * headless fixture has no runtime, and a component on a prefab that is not the local player's is
 * asking about an action nobody is pressing. All three get a silent instance, which is what a
 * blueprint reading it should see.
 */
public interface ActionSource {

    /** Never null: see the class note on why "nothing" is an answer rather than an absence. */
    ActionInstance state(String actionId);

    /**
     * <b>Which perspective the person at this machine is looking through.</b>
     *
     * <p>Here rather than on a component because it is a fact about the <i>machine</i>, exactly as the
     * keyboard is: there is one camera, and a prefab riding somebody else's body has no business
     * reading it. {@link ViewPerspective#NONE} where there is no camera at all — a server, a fixture —
     * and that is an answer rather than a default (see the enum).
     *
     * <p>⚠️ <b>Not a default method</b>, deliberately: a lambda implementing this interface would
     * silently inherit whatever "no camera" answer was written here, and the one implementation that
     * genuinely knows the answer is the one that would have been quietly wrong.
     */
    ViewPerspective perspective();

    /**
     * Which perspective the person at this machine is looking through — first person, over the shoulder, facing the
     * body, or none where there is no camera: a server, a fixture. For the one handler with two behaviours — "left
     * click: a light attack in third person, and nothing of ours in first"; wire it into Switch on View Perspective.
     * Inside an input handler it is the perspective the action fired in. To gate a whole binding on the perspective,
     * filter its input context instead: no node needed.
     *
     * <p>⚠️ This machine's camera, as there is one keyboard: never branch on it to decide anything a server also has
     * to agree with.
     */
    @ScriptCallable(name = "getViewPerspective", pure = true, category = "es_input")
    static ViewPerspective viewPerspective() {
        return Holder.get().perspective();
    }

    /**
     * A shared instance that is not doing anything.
     *
     * <p><b>Read only.</b> Nothing writes to an {@link ActionInstance} except the runtime that owns
     * it, so handing this one out is safe — but it is one object for the whole process, and a node
     * that decided to keep a reference to it would be keeping a reference to everybody's.
     */
    ActionInstance SILENT = new ActionInstance();

    /** What is installed until a client says otherwise. */
    ActionSource NONE = new ActionSource() {

        @Override
        public ActionInstance state(String actionId) {
            return SILENT;
        }

        @Override
        public ViewPerspective perspective() {
            return ViewPerspective.NONE;
        }
    };

    final class Holder {
        private static ActionSource current = NONE;

        private Holder() {
        }

        /** Installed once, by the client, at setup. Passing null uninstalls. */
        public static void install(ActionSource source) {
            current = source == null ? NONE : source;
        }

        public static ActionSource get() {
            return current;
        }
    }
}
