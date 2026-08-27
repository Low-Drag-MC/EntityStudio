package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.testsupport.EmptyLibrary;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The frame pass</b> — the second of the two clocks, and the half that had never been built.
 *
 * <p>Per-frame work used to be a client-side side table of singletons ({@code PrefabAnimators}) walked
 * recursively from inside the <i>renderer</i>. That shape gave away four things the tick pass had
 * already been given, and this is what having them back means:
 *
 * <ul>
 *   <li>a class that does no frame work is <b>not in the list</b>, rather than reached and found to
 *       have no animator registered;</li>
 *   <li>the list is flat and sorted by {@link ESComponentType#frameOrder(int)};</li>
 *   <li>there is a per-instance switch, as there is for the tick;</li>
 *   <li>"do nothing for something nobody is looking at" is a <b>declaration</b>
 *       ({@link ESComponentType.FrameVisibility}) rather than a consequence of the call sitting
 *       inside the renderer.</li>
 * </ul>
 *
 * <p>⚠️ The two passes are independent on purpose, and the last test here is the one that says so: a
 * component may be in either, both or neither, and which is decided by which methods its class
 * overrides — never by a declaration that could disagree with the class.
 */
class ComponentFrameTest {

    private static PrefabInstance adopt(ESObject root) {
        return PrefabInstance.in(new EmptyLibrary()).adopt(root);
    }

    // ---- what is in the list ----

    @Test
    void aClassThatOverridesUpdateFrameIsInTheFramePass() {
        ESObject root = new ESObject("root");
        Framer framer = root.addComponent(new Framer("es_test_frame_a"));
        PrefabInstance tree = adopt(root);

        tree.updateFrame(0.5f, true);

        assertEquals(List.of(0.5f), framer.frames);
    }

    @Test
    void aClassThatDoesNotIsNotReachedAtAll() {
        ESObject root = new ESObject("root");
        Ticker ticker = root.addComponent(new Ticker());
        PrefabInstance tree = adopt(root);

        tree.updateFrame(0.5f, true);

        assertTrue(ticker.ticks.isEmpty(), "a tick-only component has nothing to do on a frame");
        assertFalse(ticker.participatesInFrame());
        assertTrue(ticker.participatesInTick());
    }

    /** ⚠️ The two passes do not have to agree, and this is the component that is in both. */
    @Test
    void aComponentCanTakePartInBoth() {
        ESObject root = new ESObject("root");
        Both both = root.addComponent(new Both());
        PrefabInstance tree = adopt(root);

        tree.updateTick();
        tree.updateFrame(0.25f, true);

        assertEquals(1, both.tickCalls);
        assertEquals(1, both.frameCalls);
        assertTrue(both.participatesInTick());
        assertTrue(both.participatesInFrame());
    }

    // ---- order ----

    /**
     * Sorted by {@link ESComponentType#frameOrder(int)}, which is a <b>separate</b> number from the
     * tick's — the two passes do different work and nothing says the right order is the same one.
     */
    @Test
    void theFramePassHasItsOwnOrder() {
        ESComponents.register(ESComponentType.of("es_test_frame_late", () -> new Framer("es_test_frame_late"))
                .tickOrder(ESComponentType.TickOrder.MOVEMENT)
                .frameOrder(ESComponentType.TickOrder.ANIMATION));
        ESComponents.register(ESComponentType.of("es_test_frame_early", () -> new Framer("es_test_frame_early"))
                .tickOrder(ESComponentType.TickOrder.ANIMATION)
                .frameOrder(ESComponentType.TickOrder.MOVEMENT));

        List<String> order = new ArrayList<>();
        ESObject root = new ESObject("root");
        root.addComponent(new Framer("es_test_frame_late", order));
        root.addComponent(new Framer("es_test_frame_early", order));

        adopt(root).updateFrame(0.1f, true);

        assertEquals(List.of("es_test_frame_early", "es_test_frame_late"), order,
                "the frame order decides, and it is the reverse of the tick order here on purpose");
    }

    // ---- the two ways to stand down ----

    @Test
    void theInstanceSwitchSkipsItWithoutTakingItOutOfTheList() {
        ESObject root = new ESObject("root");
        Framer framer = root.addComponent(new Framer("es_test_frame_switch"));
        PrefabInstance tree = adopt(root);

        framer.setFrameEnabled(false);
        tree.updateFrame(0.1f, true);
        assertTrue(framer.frames.isEmpty());

        framer.setFrameEnabled(true);
        tree.updateFrame(0.2f, true);
        assertEquals(List.of(0.2f), framer.frames, "and it is still in the list to be switched back on");
    }

    /**
     * ⚠️ <b>The saving that used to be a side effect.</b> Pose evaluation was called from inside the
     * renderer, so an entity nobody was drawing did none — true, load-bearing (1726 of them cost 5.98
     * of a 6.17 ms frame), and stated nowhere. Moving the pass onto its own driver would have silently
     * given that up, so it became something a kind of component declares.
     */
    @Test
    void aKindThatOnlyWorksWhenDrawnDoesNothingForSomethingUnseen() {
        ESObject root = new ESObject("root");
        Framer framer = root.addComponent(new Framer("es_test_frame_seen"));
        PrefabInstance tree = adopt(root);

        tree.updateFrame(0.1f, false);
        assertTrue(framer.frames.isEmpty(), "WHEN_DRAWN is the default");

        tree.updateFrame(0.2f, true);
        assertEquals(List.of(0.2f), framer.frames);
    }

    @Test
    void aKindThatSaysAlwaysRunsForSomethingUnseen() {
        ESComponents.register(ESComponentType.of("es_test_frame_always", () -> new Framer("es_test_frame_always"))
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS));
        ESObject root = new ESObject("root");
        Framer framer = root.addComponent(new Framer("es_test_frame_always"));

        adopt(root).updateFrame(0.1f, false);

        assertEquals(List.of(0.1f), framer.frames);
    }

    /** Switched off in the tree is switched off for both passes — it is the same flag. */
    @Test
    void aComponentThatIsNotRunningDoesNoFrameWorkEither() {
        ESObject root = new ESObject("root");
        ESObject child = new ESObject("child");
        root.addChild(child);
        Framer framer = child.addComponent(new Framer("es_test_frame_off"));
        PrefabInstance tree = adopt(root);

        child.setEnabled(false);
        tree.updateFrame(0.1f, true);

        assertTrue(framer.frames.isEmpty(), "the same notifiedActive the tick pass gates on");
    }

    // ---- fixtures ----

    /** Records the seconds it is handed. Overrides only {@code updateFrame}. */
    static class Framer extends ESComponent {
        final List<Float> frames = new ArrayList<>();
        private final String id;
        private final List<String> order;

        Framer(String id) {
            this(id, null);
        }

        Framer(String id, List<String> order) {
            this.id = id;
            this.order = order;
        }

        @Override
        public String type() {
            return id;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            frames.add(deltaSeconds);
            if (order != null) {
                order.add(id);
            }
        }
    }

    /** Overrides only {@code updateTick}. */
    static final class Ticker extends ESComponent {
        final List<Float> ticks = new ArrayList<>();

        @Override
        public String type() {
            return "es_test_frame_ticker";
        }

        @Override
        public void updateTick(float deltaSeconds) {
            ticks.add(deltaSeconds);
        }
    }

    /** Overrides both — the case a single hook could not express. */
    static final class Both extends ESComponent {
        int tickCalls;
        int frameCalls;

        @Override
        public String type() {
            return "es_test_frame_both";
        }

        @Override
        public void updateTick(float deltaSeconds) {
            tickCalls++;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            frameCalls++;
        }
    }
}
