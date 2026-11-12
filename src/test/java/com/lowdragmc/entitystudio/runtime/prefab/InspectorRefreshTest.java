package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>Instantiating a prefab must not touch the editor.</b>
 *
 * <p>The failure this pins crashed the game, and the path to it is entirely reasonable-looking at
 * every step:
 *
 * <pre>{@code
 * ClientLevel.tickEntities -> ESEntityTicker -> PrefabInstance.create -> ESObject.deepCopy
 *   -> ESComponent.deserialize -> @ConfigSetter -> SkinnedMeshRendererComponent.setRootBoneRef
 *     -> InspectorRefresh.request() -> ESEditor.onObjectSelected -> Inspector.clear()
 *       -> UIElement.removeChild -> ArrayIndexOutOfBoundsException
 * }</pre>
 *
 * <p>The root of it is a property of LDLib2 that is easy to forget: a {@code @ConfigSetter} runs
 * both when a person edits an inspector row and when {@code PersistedParser} reads a value out of
 * NBT. Six components ask the editor to rebuild its panel from such a setter — correctly, for the
 * first case — so every entity that mounted a prefab rebuilt the editor's Inspector, from inside the
 * client's entity tick, for an object that had nothing to do with what was being instantiated.
 *
 * <p>It was reachable the whole time and nothing had reached it, because until prefabs became the
 * editor's document there was no way to have an object selected in the Inspector <i>and</i> a
 * freshly-saved prefab to mount.
 *
 * <p>Asserted headlessly and without an editor: the handler is the inversion point, so a test can be
 * the editor.
 */
class InspectorRefreshTest {

    @BeforeAll
    static void registerAccessorsAndTypes() {
        HeadlessAccessors.registerAll();
        // ⚠️ Without this ESComponents.create returns null, ESObject.copyInto DROPS the component
        // with a warning, and every assertion below passes because nothing was copied. The first
        // version of this file did exactly that and survived its own mutation test.
        ESComponents.register(SKINNED, SkinnedMeshRendererComponent::new);
    }

    private static final String SKINNED = "skinned_mesh_renderer";

    private final int[] refreshes = new int[1];

    @BeforeEach
    void installHandler() {
        refreshes[0] = 0;
        InspectorRefresh.setHandler(() -> refreshes[0]++);
    }

    @AfterEach
    void removeHandler() {
        InspectorRefresh.setHandler(null);
    }

    /** A component carrying two references whose setters both ask for a refresh. */
    private static ESObject skinnedRig() {
        ESObject root = new ESObject("Rig");
        ESObject bone = new ESObject("bone");
        root.addChild(bone);
        SkinnedMeshRendererComponent renderer = new SkinnedMeshRendererComponent();
        renderer.setRootBone(bone);
        renderer.setMeshName("estest:mesh");
        root.addComponent(renderer);
        return root;
    }

    private static SkinnedMeshRendererComponent rendererOf(ESObject object) {
        return object.getComponent(SkinnedMeshRendererComponent.class);
    }

    /** The write a person makes is still an edit, or the panel would stop following its own rows. */
    @Test
    void editingAReferenceStillAsksForARefresh() {
        SkinnedMeshRendererComponent renderer = new SkinnedMeshRendererComponent();
        renderer.setRootBoneRef(new ESObjectRef());
        assertEquals(1, refreshes[0], "an inspector write must still rebuild the panel");
    }

    /**
     * <b>The path really is live.</b> Deserialising this component <i>does</i> reach the editor —
     * which is the whole bug, and asserting it here is what stops the two tests below from passing
     * because nothing happened.
     *
     * <p>Straight to {@code deserializeNBT}, bypassing {@code ESComponent.deserialize}: that is
     * precisely the call the suppression wraps, so this is the un-suppressed control.
     */
    @Test
    void deserialisingThisComponentReallyDoesReachTheEditor() {
        var tag = rendererOf(skinnedRig()).serialize();
        refreshes[0] = 0;

        new SkinnedMeshRendererComponent().deserializeNBT(ESRegistries.lookup(), tag);

        assertTrue(
                refreshes[0] > 0,
                "if this is 0 the fixture reaches no refreshing setter, and "
                        + "everything below is measuring nothing");
    }

    /**
     * <b>The one that crashed.</b> Instantiating is a load, and a load is not an edit.
     *
     * <p>The copy is checked for content as well as the counter for zero: a component that failed
     * to register is dropped by {@code copyInto} with only a warning, and an empty copy refreshes
     * nothing either.
     */
    @Test
    void instantiatingAPrefabDoesNotTouchTheInspector() {
        ESObject template = skinnedRig();
        refreshes[0] = 0;

        ESObject copy = template.copy();

        assertEquals(0, refreshes[0], "instantiating a prefab must not rebuild the editor's inspector");
        assertNotNull(rendererOf(copy), "and the component must actually have been copied");
        assertEquals("estest:mesh", rendererOf(copy).meshName(), "carrying its values, so the setters really did run");
    }

    /** Reading a tree back off disk is the same kind of event, and was the same bug. */
    @Test
    void loadingATreeDoesNotTouchTheInspector() {
        ESObject saved = skinnedRig();
        var tag = saved.serialize();
        refreshes[0] = 0;

        ESObject loaded = ESObject.deserialize(tag);

        assertEquals(0, refreshes[0], "loading a prefab must not rebuild the editor's inspector");
        assertNotNull(rendererOf(loaded));
        assertEquals("estest:mesh", rendererOf(loaded).meshName());
    }

    /**
     * The suppression is a depth, not a flag, and it unwinds.
     *
     * <p>Nesting is the ordinary case — a tree loads an object which loads a component — so a flag
     * would be cleared by the innermost scope and let every enclosing one through. And a scope that
     * did not unwind would silence the editor for the rest of the session, which is a much quieter
     * failure than the crash it replaced.
     */
    @Test
    void theSuppressionNestsAndUnwinds() {
        assertFalse(InspectorRefresh.isLoading());
        try (var outer = InspectorRefresh.whileLoading()) {
            assertTrue(InspectorRefresh.isLoading());
            try (var inner = InspectorRefresh.whileLoading()) {
                InspectorRefresh.request();
            }
            assertTrue(InspectorRefresh.isLoading(), "the inner scope must not clear the outer one");
            InspectorRefresh.request();
        }
        assertFalse(InspectorRefresh.isLoading());
        assertEquals(0, refreshes[0]);

        InspectorRefresh.request();
        assertEquals(1, refreshes[0], "and the editor is heard again afterwards");
    }

    /**
     * ⚠️⚠️ <b>A load on another thread is not a load on this one</b> — and it used to be.
     *
     * <p>The depth was a process-wide {@code int}, while <b>both sides of a single-player game
     * deserialize components</b>: the integrated server mounting a prefab on an entity, the client
     * running the editor. So a server-thread load silenced a client-thread edit happening at the same
     * moment — and, because two unsynchronised {@code ++}/{@code --} pairs lose an update, it could
     * leave the depth permanently above zero, which silenced <b>every</b> refresh for the rest of the
     * process. Exactly the quiet failure the test above warns about, reached by a route it did not
     * cover.
     *
     * <p>Found by the {@code es_inspector} UI scenario, which is green on its own and red in a full
     * run — the difference being whether a scenario that spawns entities has gone first.
     */
    @Test
    void aLoadOnAnotherThreadDoesNotSilenceThisOne() throws Exception {
        var inScope = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var other = new Thread(
                () -> {
                    try (var ignored = InspectorRefresh.whileLoading()) {
                        inScope.countDown();
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                },
                "es-test-loader");
        other.start();
        assertTrue(
                inScope.await(5, java.util.concurrent.TimeUnit.SECONDS),
                "the other thread never got into its load scope");

        assertFalse(InspectorRefresh.isLoading(), "the other thread's load is not this thread's");
        InspectorRefresh.request();

        release.countDown();
        other.join();
        assertEquals(1, refreshes[0], "an edit here is still an edit while another thread is reading NBT");
    }

    /**
     * ⚠️ <b>And the mirror of it: only the editor's own thread may rebuild the editor.</b>
     *
     * <p>The handler tears down and rebuilds UI elements, so running it from a simulation thread is
     * the same crash this file was written for, one thread over. The rule used to hold by accident
     * (one process-wide depth silenced everybody during any load); once that became per-thread it had
     * to be said out loud.
     */
    @Test
    void aRequestFromAnotherThreadIsIgnored() throws Exception {
        var elsewhere = new Thread(InspectorRefresh::request, "es-test-simulation");
        elsewhere.start();
        elsewhere.join();

        assertEquals(0, refreshes[0], "the editor is not rebuilt from a thread that is not its own");

        InspectorRefresh.request();
        assertEquals(1, refreshes[0], "and the thread that installed it is still heard");
    }
}
