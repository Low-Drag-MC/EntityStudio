package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>The order of an object's components is authored, and four things read it.</b>
 *
 * <p>Objects could be reordered from the day they existed ({@link ESObject#setSiblingIndex}).
 * Components could not be reordered <i>at all</i> — the only way to change the order was to remove
 * one and add it back, which {@linkplain ESComponent#onDestroy() ends} it. Meanwhile the order was
 * quietly deciding things:
 *
 * <ul>
 *   <li>{@link ESObject#getComponent(Class)} answers with the <b>first</b> match;</li>
 *   <li>{@link ESUpdateList} sorts <b>stably</b> by {@link ESComponentType#tickOrder()}, so within one
 *       order this list <i>is</i> the tick order;</li>
 *   <li>it is the order written to NBT, and so the order read back;</li>
 *   <li>it is the order the Inspector stacks the groups in.</li>
 * </ul>
 *
 * <p>Each of those is asserted below, because "reordering works" is only interesting if reordering
 * <i>means</i> something — a test that moved a component and then checked the list would have passed
 * against an implementation that reordered nothing anyone reads.
 */
class ComponentOrderTest {

    @BeforeAll
    static void registerTypes() {
        HeadlessAccessors.registerAll(); // a save writes ESComponent.enabled

        // same tickOrder on purpose: what is being measured is that the stable sort leaves them in
        // the order the object holds them
        ESComponents.register(ESComponentType.of("order_a", () -> new Ordered("order_a")));
        ESComponents.register(ESComponentType.of("order_b", () -> new Ordered("order_b")));
        ESComponents.register(ESComponentType.of("order_c", () -> new Ordered("order_c")));
        ESComponents.register(ESComponentType.of("order_early", () -> new Ordered("order_early"))
                .tickOrder(ESComponentType.TickOrder.MOVEMENT));
    }

    private static ESObject withThree() {
        ESObject object = new ESObject("body");
        object.addComponent(new Ordered("order_a"));
        object.addComponent(new Ordered("order_b"));
        object.addComponent(new Ordered("order_c"));
        return object;
    }

    private static List<String> order(ESObject object) {
        return object.components().stream().map(ESComponent::type).toList();
    }

    @Test
    void movingOneChangesTheList() {
        ESObject object = withThree();

        assertTrue(object.setComponentIndex(object.components().get(2), 0));

        assertEquals(List.of("order_c", "order_a", "order_b"), order(object));
    }

    @Test
    void anIndexOutOfRangeClampsAndAMoveToWhereItAlreadyIsDoesNothing() {
        ESObject object = withThree();
        ESComponent first = object.components().getFirst();

        assertFalse(object.setComponentIndex(first, 0), "already there");
        assertFalse(object.setComponentIndex(first, -5), "clamped to 0, which is where it is");
        assertTrue(object.setComponentIndex(first, 99), "clamped to the end, which is a move");
        assertEquals(List.of("order_b", "order_c", "order_a"), order(object));

        assertFalse(
                object.setComponentIndex(new Ordered("order_a"), 0),
                "a component this object does not hold cannot be moved on it");
    }

    /**
     * ⚠️ The reason this is not cosmetic. Every consumer of {@code getComponent} in the codebase gets
     * the first match, so the order decides which of two candidates the whole codebase sees.
     */
    @Test
    void reorderingChangesWhichComponentEveryLookupFinds() {
        ESObject object = withThree();
        ESComponent last = object.components().get(2);
        assertSame(object.components().getFirst(), object.getComponent(Ordered.class));

        object.setComponentIndex(last, 0);

        assertSame(
                last,
                object.getComponent(Ordered.class),
                "the lookup follows the order, which is the point of being able to change it");
    }

    /** The tick list sorts stably by tickOrder, so within one order this list is the tick order. */
    @Test
    void reorderingChangesTheTickOrderWithinOneTickOrder() {
        ESObject object = withThree();

        assertEquals(List.of("order_a", "order_b", "order_c"), ticked(object));

        object.setComponentIndex(object.components().get(2), 0);

        assertEquals(
                List.of("order_c", "order_a", "order_b"),
                ticked(object),
                "the flat list is rebuilt from the object's order");
    }

    /** But a declared tick order still wins over it — the list is sorted, not merely collected. */
    @Test
    void aDeclaredTickOrderStillOutranksTheAuthoredOne() {
        ESObject object = withThree();
        object.addComponent(new Ordered("order_early"));

        assertEquals(
                List.of("order_early", "order_a", "order_b", "order_c"),
                ticked(object),
                "declared MOVEMENT runs before three DEFAULTs whatever order they sit in");
    }

    /**
     * ⚠️ <b>A reorder has to announce a shape change.</b> The ticking list and the replication slots
     * are both caches keyed on {@code structureEpoch}; a move that did not bump it would be applied
     * to the list the Inspector draws and to nothing else, and the next tick would run the old order.
     */
    @Test
    void aMoveAnnouncesTheShapeChange() {
        ESObject object = withThree();
        int before = object.structureEpoch();

        object.setComponentIndex(object.components().get(2), 0);

        assertTrue(object.structureEpoch() != before, "the ticking list and the state slots rebuild from this");
    }

    @Test
    void theOrderSurvivesASave() {
        ESObject object = withThree();
        object.setComponentIndex(object.components().get(2), 0);

        ESObject reloaded = ESObject.deserialize(object.serialize());

        assertEquals(List.of("order_c", "order_a", "order_b"), order(reloaded));
    }

    /** What the flat ticking list would run this object's components in, in order. */
    private static List<String> ticked(ESObject object) {
        ESUpdateList list = new ESUpdateList(ESUpdateList.Phase.TICK);
        list.begin(object.structureEpoch());
        list.add(object);
        list.end();
        return java.util.stream.IntStream.range(0, list.size())
                .mapToObj(i -> list.get(i).type())
                .toList();
    }

    /** A component that ticks and carries nothing, so only its position can be measured. */
    static final class Ordered extends ESComponent {
        private final String id;

        Ordered(String id) {
            this.id = id;
        }

        @Override
        public String type() {
            return id;
        }

        /** Overridden so it takes part in the tick pass at all — see ESComponent.participatesInTick. */
        @Override
        public void updateTick(float deltaSeconds) {}
    }
}
