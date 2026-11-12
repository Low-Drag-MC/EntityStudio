package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>One predicate decides whether a component may be added, and both callers ask it.</b>
 *
 * <p>{@link ESObject#addComponent} refuses some adds; the Inspector's Add Component list has to know
 * which, or it offers an entry that is picked and then silently dropped. It used to answer that
 * question with a <i>second</i> predicate written in the menu — <b>and the two had already drifted
 * apart</b>: the menu compared {@code getClass()} while the tree compares
 * {@link ESComponent#componentType()}.
 *
 * <p>Those differ in <b>both</b> directions, and this class is the two directions:
 * <ul>
 *   <li>two ids can share a class — the menu withheld the second, though adding it works;</li>
 *   <li>a subclass can keep its parent's id — the menu offered the second, and the add dropped it.</li>
 * </ul>
 *
 * <p>⚠️ What this can pin is that {@link ESObject#addRefusalReason} predicts {@code addComponent}
 * exactly. That the <i>menu</i> asks it rather than reinventing it is not visible from here, and is
 * not covered by an automated test.
 */
class ComponentAddRefusalTest {

    @BeforeAll
    static void registerTypes() {
        // one to an object: the refusal is what these are about
        ESComponents.register(ESComponentType.of("refusal_twin_a", () -> new Twin("refusal_twin_a"))
                .disallowMultiple());
        ESComponents.register(ESComponentType.of("refusal_twin_b", () -> new Twin("refusal_twin_b"))
                .disallowMultiple());
        ESComponents.register(ESComponentType.of("refusal_base", Base::new).disallowMultiple());
    }

    /** The contract the Inspector relies on: the reason is exactly "the add will not happen". */
    private static void assertReasonPredictsTheAdd(ESObject object, ESComponent component) {
        String reason = object.addRefusalReason(component);
        int before = object.components().size();
        object.addComponent(component);
        boolean added = object.components().size() > before;
        assertEquals(reason == null, added, "reason=" + reason + " but the add " + (added ? "happened" : "did not"));
        assertEquals(added, component.owner() == object, "a refused component is handed back unattached");
    }

    @Test
    void aSecondOfTheSameKindIsRefused() {
        ESObject object = new ESObject("body");
        object.addComponent(new Twin("refusal_twin_a"));

        assertReasonPredictsTheAdd(object, new Twin("refusal_twin_a"));
        assertEquals(1, object.components().size());
    }

    /**
     * <b>Two ids sharing one class are two kinds of component.</b>
     *
     * <p>The class-based predicate withheld this one: the object has a {@code Twin} already, so the
     * menu would not offer {@code refusal_twin_b} — while {@code addComponent} would have taken it
     * happily. The entry was missing and nothing said why.
     */
    @Test
    void twoIdsSharingOneClassAreTwoKinds() {
        ESObject object = new ESObject("body");
        object.addComponent(new Twin("refusal_twin_a"));

        Twin other = new Twin("refusal_twin_b");
        assertNull(object.addRefusalReason(other), "a different id is a different kind");
        assertReasonPredictsTheAdd(object, other);
        assertEquals(2, object.components().size());
    }

    /**
     * <b>A subclass that keeps its parent's id is the same kind of component.</b>
     *
     * <p>The other direction of the same drift: the class predicate saw two classes and offered the
     * second, and then {@code addComponent} — which compares types — dropped it. A click that did
     * nothing, with a warning in the log nobody was looking at.
     */
    @Test
    void aSubclassKeepingItsParentsIdIsTheSameKind() {
        ESObject object = new ESObject("body");
        Base first = object.addComponent(new Base());

        Derived second = new Derived();
        assertNotNull(object.addRefusalReason(second), "same id, so the same kind");
        assertReasonPredictsTheAdd(object, second);
        assertEquals(1, object.components().size());
        assertSame(first, object.components().getFirst());
    }

    /** The other refusal, which is about an interface rather than a type — see {@link IPoseSource}. */
    @Test
    void theSecondAnimationSourceIsRefusedForItsOwnReason() {
        ESObject object = new ESObject("body");
        object.addComponent(new SourceA());

        SourceB second = new SourceB();
        String reason = object.addRefusalReason(second);
        assertNotNull(reason);
        assertTrue(
                reason.contains("animation source"),
                "the reason names the actual rule, not 'already has one': " + reason);
        assertReasonPredictsTheAdd(object, second);
    }

    // ---- fixtures ----

    /** One class, whatever id it is told — what the class-based predicate could not tell apart. */
    static final class Twin extends ESComponent {
        private final String id;

        Twin(String id) {
            this.id = id;
        }

        @Override
        public String type() {
            return id;
        }
    }

    static class Base extends ESComponent {
        @Override
        public String type() {
            return "refusal_base";
        }
    }

    /** A different class, deliberately keeping {@code refusal_base} as its id. */
    static final class Derived extends Base {}

    private static class SourceA extends PoseSourceComponent {
        @Override
        public String type() {
            return "refusal_source_a";
        }

        @Override
        public int poseVersion() {
            return 0;
        }

        @Nullable
        @Override
        public Skeleton poseSkeleton() {
            return null;
        }

        @Nullable
        @Override
        public ModelPose modelPose() {
            return null;
        }
    }

    private static final class SourceB extends SourceA {
        @Override
        public String type() {
            return "refusal_source_b";
        }
    }
}
