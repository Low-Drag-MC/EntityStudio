package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.EmptyLibrary;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Splitting a component's frame in two</b> — the render-thread half and the half that may run on
 * a worker ({@link ESComponent#evaluateFrame()}).
 *
 * <p>The split is derived from the class, exactly as taking part in either pass is: a component that
 * overrides one hook is unaffected, and one that overrides both is declaring where its own boundary
 * is. Nothing opts in and nothing can disagree with itself.
 *
 * <p>⚠️ The property with teeth is the last one: a component the driver has taken away to run
 * elsewhere must <b>not</b> also have run inline. Getting that wrong would advance every playhead
 * twice a frame — which, as this project has already found out once, looks like nothing at all
 * because the second call gets a delta of about zero.
 */
class ComponentParallelFrameTest {

    private static PrefabInstance adopt(ESObject root) {
        return PrefabInstance.in(new EmptyLibrary()).adopt(root);
    }

    // ---- what is declared ----

    @Test
    void overridingBothHooksDeclaresASplit() {
        assertTrue(new Split().participatesInFrame());
        assertTrue(new Split().participatesInParallelFrame());
    }

    @Test
    void aComponentWithNoWorkerHalfIsUnaffected() {
        ESComponent whole = new WholeOnRenderThread();
        assertTrue(whole.participatesInFrame());
        assertFalse(whole.participatesInParallelFrame(),
                "a component that never asked for a worker must not be handed to one");
    }

    // ---- the serial path ----

    /**
     * With nowhere to put the worker halves, they run immediately and in order. This is the path the
     * renderer's catch-up takes, and every test and editor preview.
     */
    @Test
    void withNoCollectorTheTwoHalvesRunBackToBack() {
        List<String> calls = new ArrayList<>();
        ESObject root = new ESObject("root");
        root.addComponent(new Split(calls));
        PrefabInstance tree = adopt(root);

        tree.updateFrame(0.1f, true);

        assertEquals(List.of("prepare", "evaluate"), calls);
    }

    // ---- the collected path ----

    @Test
    void withACollectorTheWorkerHalfIsHandedOverInsteadOfRun() {
        List<String> calls = new ArrayList<>();
        ESObject root = new ESObject("root");
        Split split = root.addComponent(new Split(calls));
        PrefabInstance tree = adopt(root);
        List<ESComponent> workers = new ArrayList<>();

        tree.updateFrame(0.1f, true, workers);

        assertEquals(List.of("prepare"), calls, "⚠️ it must not ALSO have run here");
        assertEquals(1, workers.size());
        assertSame(split, workers.get(0));

        workers.get(0).evaluateFrame();
        assertEquals(List.of("prepare", "evaluate"), calls);
    }

    /**
     * ⚠️ <b>The escape hatch, and it has to work per instance.</b> Nothing can verify that a
     * component this project did not write really keeps to the {@code evaluateFrame} contract, so an
     * author has to be able to say no — and saying no must mean "runs where it always did", not
     * "does not run".
     */
    @Test
    void theInstanceSwitchKeepsItOffTheWorkerWithoutSkippingIt() {
        List<String> calls = new ArrayList<>();
        ESObject root = new ESObject("root");
        Split split = root.addComponent(new Split(calls));
        PrefabInstance tree = adopt(root);
        List<ESComponent> workers = new ArrayList<>();

        split.setParallelFrameEnabled(false);
        tree.updateFrame(0.1f, true, workers);

        assertTrue(workers.isEmpty(), "it was not handed to a worker");
        assertEquals(List.of("prepare", "evaluate"), calls, "and it still ran, right here");

        split.setParallelFrameEnabled(true);
        calls.clear();
        tree.updateFrame(0.1f, true, workers);
        assertEquals(1, workers.size(), "and back on again");
        assertEquals(List.of("prepare"), calls);
    }

    /** The default is on — a component that says nothing gets the parallelism. */
    @Test
    void theSwitchDefaultsToOn() {
        assertTrue(new Split().isParallelFrameEnabled());
    }

    @Test
    void aComponentWithNoWorkerHalfIsNeverCollected() {
        ESObject root = new ESObject("root");
        root.addComponent(new WholeOnRenderThread());
        List<ESComponent> workers = new ArrayList<>();

        adopt(root).updateFrame(0.1f, true, workers);

        assertTrue(workers.isEmpty());
    }

    /**
     * ⚠️ A component the pass skipped has not decided anything for this frame, so handing its worker
     * half out would run it against whatever the <i>previous</i> frame decided — a frozen entity that
     * carries on animating, which is the opposite of the saving the skip exists for.
     */
    @Test
    void whatTheFramePassSkippedIsNotCollectedEither() {
        ESObject root = new ESObject("root");
        Split split = root.addComponent(new Split());
        PrefabInstance tree = adopt(root);
        List<ESComponent> workers = new ArrayList<>();

        split.setFrameEnabled(false);
        tree.updateFrame(0.1f, true, workers);
        assertTrue(workers.isEmpty(), "switched off");

        split.setFrameEnabled(true);
        root.setEnabled(false);
        tree.updateFrame(0.1f, true, workers);
        assertTrue(workers.isEmpty(), "not running at all");

        root.setEnabled(true);
        tree.updateFrame(0.1f, false, workers);
        assertTrue(workers.isEmpty(), "nothing is looking, and this kind only works when drawn");
    }

    /** Collected in frame order, so a worker slice is still a contiguous run of it. */
    @Test
    void theCollectedListKeepsTheFrameOrder() {
        ESComponents.register(ESComponentType.of("es_test_par_late", () -> new Split("es_test_par_late"))
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        ESComponents.register(ESComponentType.of("es_test_par_early", () -> new Split("es_test_par_early"))
                .frameOrder(ESComponentType.TickOrder.MOVEMENT));
        ESObject root = new ESObject("root");
        root.addComponent(new Split("es_test_par_late"));
        root.addComponent(new Split("es_test_par_early"));
        List<ESComponent> workers = new ArrayList<>();

        adopt(root).updateFrame(0.1f, true, workers);

        assertEquals(List.of("es_test_par_early", "es_test_par_late"),
                workers.stream().map(ESComponent::type).toList());
    }

    // ---- fixtures ----

    /** Overrides both hooks: some of its frame is render-thread work and some is not. */
    static class Split extends ESComponent {
        private final String id;
        private final List<String> calls;

        Split() {
            this("es_test_par_split", new ArrayList<>());
        }

        Split(List<String> calls) {
            this("es_test_par_split", calls);
        }

        Split(String id) {
            this(id, new ArrayList<>());
        }

        Split(String id, List<String> calls) {
            this.id = id;
            this.calls = calls;
        }

        @Override
        public String type() {
            return id;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            calls.add("prepare");
        }

        @Override
        public void evaluateFrame() {
            calls.add("evaluate");
        }
    }

    /** Overrides only {@code updateFrame} — every component in this project did until now. */
    static final class WholeOnRenderThread extends ESComponent {
        @Override
        public String type() {
            return "es_test_par_whole";
        }

        @Override
        public void updateFrame(float deltaSeconds) {
        }
    }
}
