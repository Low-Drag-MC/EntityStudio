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
 * One predicate decides whether a component may be added, and both callers ask it. {@link ESObject#addComponent}
 * refuses some adds; the Inspector's Add Component list has to know which, or it offers an entry that is picked and
 * silently dropped. A second predicate in the menu had drifted: it compared {@code getClass()} while the tree compares
 * {@link ESComponent#componentType()}, which differ both ways:
 * <ul>
 *   <li>two ids can share a class (the menu withheld the second, though adding it works);</li>
 *   <li>a subclass can keep its parent's id (the menu offered the second, and the add dropped it).</li>
 * </ul>
 *
 * <p>This pins that {@link ESObject#addRefusalReason} predicts {@code addComponent} exactly. That the menu asks it
 * rather than reinventing it is not visible from here and has no automated test.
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
     * Two ids sharing one class are two kinds of component. A class-based predicate withholds this one (the object
     * already has a {@code Twin}) while {@code addComponent} would take it: an entry missing with nothing saying why.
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
     * A subclass that keeps its parent's id is the same kind of component. The other direction: a class predicate sees
     * two classes and offers the second, then {@code addComponent}, comparing types, drops it, a click that does
     * nothing.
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
