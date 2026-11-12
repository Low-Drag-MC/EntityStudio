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
 * added/removed) call {@link #request()}; {@code ESEditor} installs the handler — once, because this
 * one overwrites — and it rebuilds the inspector of the editor on screen for that editor's
 * last-selected object.
 */
public final class InspectorRefresh {
    private static Runnable handler;
    /**
     * The thread {@link #setHandler} was called on — the editor's, i.e. the render thread.
     *
     * <p>⚠️ <b>Only that thread may run the handler</b>, because what the handler does is tear down
     * and rebuild UI elements. Running it from anywhere else is the same class of failure this whole
     * file exists to prevent, one thread over: the crash it was written for was
     * {@code Inspector.clear()} reached from inside {@code ClientLevel.tickEntities}.
     *
     * <p>The invariant used to hold by accident — the suppression depth was one process-wide counter,
     * so a load anywhere silenced everyone. Making it per-thread (which it had to be, see
     * {@link #LOADING}) took that away, so the rule is stated instead. It also makes {@link #handler}
     * not needing to be {@code volatile} a fact rather than a hope: the only thread that reads it as
     * non-null is the one that wrote it.
     *
     * <p>Nothing in production reaches {@link #request()} off the render thread today — the one path
     * that could, {@code AnimationBlueprintComponent.resolveNow}, is called by the client's animator
     * and by GameTests, which have no editor. This is the invariant being written down, not a crash
     * being chased.
     */
    private static Thread handlerThread;

    /**
     * How many nested "this is a load, not an edit" scopes are open <b>on the calling thread</b> —
     * see {@link #whileLoading()}.
     *
     * <p>A depth rather than a flag because the scopes nest: a prefab's tree deserializes an object,
     * which deserializes a component, and a nested prefab is placed inside that.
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
        handlerThread = h == null ? null : Thread.currentThread();
    }

    public static void request() {
        if (LOADING.get()[0] != 0) {
            return;
        }
        boolean[] collected = COLLECTED.get();
        if (collected != null) {
            collected[0] = true;
        } else if (handler != null && Thread.currentThread() == handlerThread) {
            handler.run();
        }
    }

    /** A {@link #collecting} scope open on this thread; null with none. */
    private static final ThreadLocal<boolean[]> COLLECTED = new ThreadLocal<>();

    /**
     * Runs an edit made from the editor on another thread — the server's, for its own objects — and says whether it asked
     * for a refresh, for the editor to ask again on its own thread: requested from there, it would be dropped.
     */
    public static boolean collecting(Runnable edit) {
        boolean[] outer = COLLECTED.get();
        boolean[] collected = {false};
        COLLECTED.set(collected);
        try {
            edit.run();
        } finally {
            COLLECTED.set(outer);
        }
        return collected[0];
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
     * components call {@link #request()} from a setter, {@code ESObject.copy} deserialises every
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
