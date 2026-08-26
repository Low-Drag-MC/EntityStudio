package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * "Re-inspect the current selection" hook.
 *
 * <p>Lives with the prefab framework rather than with the editor because it is an INVERSION point:
 * components call it, the editor installs the handler. Keeping it in the editor package would make
 * the framework depend on the editor, which is the wrong direction (design doc 17 §3).
 *
 * <p>Component configurators that change
 * what the inspector should SHOW (mesh reference resolved -> material rows appear, component
 * added/removed) call {@link #request()}; the active {@link ESEditor} installs the handler
 * that rebuilds the inspector for the last-selected object.
 */
public final class InspectorRefresh {
    private static Runnable handler;

    /**
     * How many nested "this is a load, not an edit" scopes are open <b>on the calling thread</b> —
     * see {@link #whileLoading()}.
     *
     * <p>A depth rather than a flag because the scopes nest: a prefab's tree deserializes an object,
     * which deserializes a component, and a nested prefab expands inside that.
     *
     * <p>⚠️⚠️ <b>Per thread, and that is the bug this used to be.</b> It was one process-wide
     * {@code int}, and <b>both sides of a single-player game deserialize components</b> — the
     * integrated server mounting a prefab on an entity while the client is running the editor. Two
     * unsynchronised {@code ++}/{@code --} pairs lose an update, the depth never comes back to zero,
     * and from that moment {@link #request()} is a <b>no-op for the rest of the process</b>: pick a
     * mesh and the material rows never appear, add a component and the panel never grows it, with
     * nothing logged anywhere. Even without a lost update, a load on the server thread silenced an
     * edit happening on the client thread at the same moment.
     *
     * <p>It is also what the scope <i>means</i>. "The call I am inside is a load rather than an edit"
     * is a fact about <b>one call stack</b>; a server thread reading NBT has no opinion about whether
     * the client's Inspector should redraw.
     */
    private static final ThreadLocal<int[]> LOADING = ThreadLocal.withInitial(() -> new int[1]);

    private InspectorRefresh() {
    }

    public static void setHandler(Runnable h) {
        handler = h;
    }

    public static void request() {
        if (handler != null && LOADING.get()[0] == 0) {
            handler.run();
        }
    }

    /**
     * <b>Deserialising is not editing.</b> Suppresses refreshes until the scope closes.
     *
     * <p>The reason this has to exist is a property of LDLib2 rather than a choice: a
     * {@code @ConfigSetter} is invoked by {@code ConfiguratorParser} when a person edits a row
     * <b>and</b> by {@code PersistedParser.deserializeInternal} when a value is read from NBT. The
     * setter cannot tell those apart — but the caller can, and only one of them is an edit.
     *
     * <p>Without it, every prefab instantiated in the world rebuilt the editor's Inspector: six
     * components call {@link #request()} from a setter, {@code ESObject.deepCopy} deserialises every
     * component of every object, and an entity mounting a prefab does that on the client tick. With
     * the editor open and anything selected, that reached
     * {@code Inspector.clear() -> UIElement.removeChild} from inside {@code ClientLevel.tickEntities}
     * and crashed the game on an out-of-bounds inside LDLib2's element registry.
     *
     * <p>It also rebuilt the panel for an object that has nothing to do with what was instantiated —
     * the handler re-inspects the editor's <i>last selection</i> — so even where it did not crash it
     * was work done for no reason, once per component per spawned entity.
     */
    public static Scope whileLoading() {
        LOADING.get()[0]++;
        return CLOSE;
    }

    /** What {@link #whileLoading()} hands back. One instance: the state is the depth, not the scope. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private static final Scope CLOSE = () -> LOADING.get()[0]--;

    /** Whether <b>this thread</b> is inside a load — for the tests that prove the suppression works. */
    public static boolean isLoading() {
        return LOADING.get()[0] > 0;
    }
}
