package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;

/**
 * How a component asks what an input action is worth, without knowing where the answer comes from.
 *
 * <p>Inverted like {@code ESAssets}: input is evaluated by {@code client/input/ESInputRuntime}, and {@code runtime} may
 * not name {@code net.minecraft.client}, so the client installs an answerer.
 *
 * <p>Answering nothing is correct, not a failure: a dedicated server has no keyboard, a headless fixture no runtime,
 * and a prefab that is not the local player's asks about an action nobody is pressing. All get a silent instance.
 */
public interface ActionSource {

    /** Never null: "nothing" is an answer (see the class note). */
    ActionInstance state(String actionId);

    /**
     * Which perspective the person at this machine is looking through. A fact about the machine, as the keyboard
     * is: one camera, which a prefab riding somebody else's body has no business reading.
     * {@link ViewPerspective#NONE} where there is no camera.
     *
     * <p>Not a default method on purpose: an implementation would silently inherit a "no camera" answer, and the
     * one that knows the real answer could be quietly wrong.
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
     * A shared instance that is not doing anything. Safe to hand out because only the owning runtime writes an
     * {@link ActionInstance}, but it is one object for the whole process: do not keep a reference to it.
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

        private Holder() {}

        /** Installed once, by the client, at setup. Passing null uninstalls. */
        public static void install(ActionSource source) {
            current = source == null ? NONE : source;
        }

        public static ActionSource get() {
            return current;
        }
    }
}
