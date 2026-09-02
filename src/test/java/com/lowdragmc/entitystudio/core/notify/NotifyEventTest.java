package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NotifyEvent}'s defaults, its validation, and the copy discipline on {@code args}. */
class NotifyEventTest {

    @Test
    void aPointHasUnrealsDefaults() {
        NotifyEvent point = NotifyEvent.point(0.5f, "footstep");
        assertFalse(point.isState());
        assertEquals(0.5f, point.endTime(), 1e-6f);
        assertEquals(0, point.track());
        assertNull(point.handler());
        assertEquals(NotifyEvent.DEFAULT_WEIGHT_THRESHOLD, point.triggerWeightThreshold());
        assertEquals(1f, point.triggerChance());
        assertTrue(point.triggerOnDedicatedServer());
        assertFalse(point.triggerOnFollower());
        assertEquals(NotifyTickType.QUEUED, point.tickType());
        assertFalse(point.isBranchingPoint());
    }

    /**
     * The default threshold is the graph's own pruning epsilon. Two literals, pinned together: a
     * threshold below the number the graph never updates a branch under would be a promise the
     * update rule cannot keep.
     */
    @Test
    void theDefaultWeightThresholdIsTheGraphsRelevancyEpsilon() {
        assertEquals(AnimNode.RELEVANCY_EPS, NotifyEvent.DEFAULT_WEIGHT_THRESHOLD);
    }

    @Test
    void aStateIsAPointWithADuration() {
        NotifyEvent state = NotifyEvent.state(0.3f, 0.2f, "window");
        assertTrue(state.isState());
        assertEquals(0.5f, state.endTime(), 1e-6f);
        assertFalse(state.withDuration(0f).isState(), "and zero makes it a point again");
    }

    @Test
    void argsAreCopiedInAndOut() {
        CompoundTag args = new CompoundTag();
        args.putString("surface", "stone");
        NotifyEvent notify = NotifyEvent.point(0.5f, "footstep").withArgs(args);
        args.putString("surface", "grass");
        assertEquals("stone", notify.args().getString("surface"), "the author's later edit did not reach in");
        notify.args().putString("surface", "mud");
        assertEquals("stone", notify.argsView().getString("surface"), "and a reader's edit did not either");
        assertNotSame(notify.args(), notify.args());
    }

    @Test
    void anAbsentArgsCompoundIsEmptyNotNull() {
        assertTrue(NotifyEvent.point(0.5f, "a").withArgs(null).args().isEmpty());
    }

    @Test
    void invalidValuesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> NotifyEvent.point(0f, "a").withDuration(-1f));
        assertThrows(IllegalArgumentException.class, () -> NotifyEvent.point(0f, "a").withTrack(-1));
        assertThrows(IllegalArgumentException.class, () -> NotifyEvent.point(0f, "a").withTriggerChance(1.5f));
        assertThrows(IllegalArgumentException.class, () -> NotifyEvent.point(0f, null));
    }

    @Test
    void aBranchingPointIsTheAuthorsWordOrTheHandlersNature() {
        assertTrue(NotifyEvent.point(0f, "a").withTickType(NotifyTickType.BRANCHING_POINT).isBranchingPoint());
        NotifyHandler always = new NotifyHandler() {
            @Override
            public NotifyHandlerType<?> type() {
                return NotifyHandlers.register("es_test:always_branching", () -> this);
            }

            @Override
            public boolean isNativeBranchingPoint() {
                return true;
            }

            @Override
            public CompoundTag save() {
                return new CompoundTag();
            }

            @Override
            public void load(CompoundTag tag) {
            }
        };
        assertTrue(NotifyEvent.point(0f, "a").withHandler(always).isBranchingPoint());
    }
}
