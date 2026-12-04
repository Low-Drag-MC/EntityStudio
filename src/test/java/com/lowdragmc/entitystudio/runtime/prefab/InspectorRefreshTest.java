package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Instantiating a prefab must not touch the editor. It once crashed the game: the client's entity tick copied a
 * prefab, a component's {@code @ConfigSetter} ran during deserialization and called {@code InspectorRefresh.request()},
 * and the editor's Inspector threw while being torn down from inside the entity tick.
 *
 * <p>The root is a property of LDLib2 that is easy to forget: a {@code @ConfigSetter} runs both when a person edits an
 * inspector row and when {@code PersistedParser} reads a value out of NBT. Several components ask the editor to
 * rebuild its panel from such a setter (correctly, for the first case), so every entity that mounted a prefab rebuilt
 * the Inspector for an object unrelated to what was being instantiated.
 *
 * <p>Asserted headlessly: the handler is the inversion point, so a test can be the editor.
 */
class InspectorRefreshTest {

    @BeforeAll
    static void registerAccessorsAndTypes() {
        HeadlessAccessors.registerAll();
        // Without this ESComponents.create returns null, ESObject.copyInto drops the component with a warning, and
        // every assertion below passes because nothing was copied (an earlier version of this file did exactly that).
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
     * The path really is live: deserialising this component does reach the editor, which stops the two tests below
     * from passing because nothing happened. Straight to {@code deserializeNBT}, bypassing
     * {@code ESComponent.deserialize}, which is the call the suppression wraps: this is the un-suppressed control.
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
     * The one that crashed: instantiating is a load, and a load is not an edit. The copy is checked for content as
     * well as the counter for zero, because a component that failed to register is dropped by {@code copyInto} with
     * only a warning, and an empty copy refreshes nothing either.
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
     * A built-in is built by code calling the same setters, and building one is a load too. An Inspector row listing
     * the objects of a pre-mounted built-in player built it on every rebuild, and its refresh rebuilt the row: the
     * stack overflowed on the click that selected the object.
     */
    @Test
    void buildingABuiltInDoesNotTouchTheInspector() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("estest", "inspector_refresh_builtin");
        Prefabs.register(id, InspectorRefreshTest::skinnedRig);
        try {
            ESObject built = Prefabs.instantiate(id);

            assertEquals(0, refreshes[0], "building a built-in must not rebuild the editor's inspector");
            assertNotNull(built);
            assertEquals("estest:mesh", rendererOf(built).meshName(), "and its setters really did run");
        } finally {
            Prefabs.unregister(id);
        }
    }

    /**
     * The suppression is a depth, not a flag, and it unwinds. Nesting is the ordinary case (a tree loads an object
     * which loads a component), so a flag would be cleared by the innermost scope; and a scope that did not unwind
     * would silence the editor for the rest of the session, a much quieter failure than the crash it replaced.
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
     * A load on another thread is not a load on this one. Both sides of a single-player game deserialize components
     * (the integrated server mounting a prefab, the client running the editor). With a process-wide depth, a
     * server-thread load silenced a client-thread edit at the same moment, and two unsynchronised {@code ++}/{@code --}
     * pairs could lose an update and leave the depth above zero for good, silencing every refresh for the rest of the
     * process: the quiet failure the test above warns about.
     */
    @Test
    void aLoadOnAnotherThreadDoesNotSilenceThisOne() throws Exception {
        var inScope = new CountDownLatch(1);
        var release = new CountDownLatch(1);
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
        assertTrue(inScope.await(5, TimeUnit.SECONDS), "the other thread never got into its load scope");

        assertFalse(InspectorRefresh.isLoading(), "the other thread's load is not this thread's");
        InspectorRefresh.request();

        release.countDown();
        other.join();
        assertEquals(1, refreshes[0], "an edit here is still an edit while another thread is reading NBT");
    }

    /**
     * And the mirror of it: only the editor's own thread may rebuild the editor. The handler tears down and rebuilds
     * UI elements, so running it from a simulation thread is the same crash, one thread over. Once the depth became
     * per-thread this no longer held by accident and had to be said out loud.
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
