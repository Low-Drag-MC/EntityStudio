package com.lowdragmc.entitystudio.runtime.input;


/**
 * How a component asks what an input action is worth, without knowing where the answer comes from.
 *
 * <p>The same inversion {@code PrefabAssets} makes, for the same reason and with the same shape:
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
     * A shared instance that is not doing anything.
     *
     * <p><b>Read only.</b> Nothing writes to an {@link ActionInstance} except the runtime that owns
     * it, so handing this one out is safe — but it is one object for the whole process, and a node
     * that decided to keep a reference to it would be keeping a reference to everybody's.
     */
    ActionInstance SILENT = new ActionInstance();

    /** What is installed until a client says otherwise. */
    ActionSource NONE = actionId -> SILENT;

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
