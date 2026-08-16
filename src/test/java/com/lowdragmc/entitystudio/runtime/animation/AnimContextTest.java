package com.lowdragmc.entitystudio.runtime.animation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The gameplay↔animation seam (design doc 16 §2). */
class AnimContextTest {

    /** Records what a graph instance would have been told, without compiling a graph. */
    private static final class RecordingSink implements AnimContext.ParameterSink {
        private final Map<String, Integer> indices = new LinkedHashMap<>();
        final Map<String, Object> written = new LinkedHashMap<>();

        RecordingSink(String... params) {
            for (int i = 0; i < params.length; i++) {
                indices.put(params[i], i);
            }
        }

        private String nameOf(int index) {
            return indices.entrySet().stream().filter(e -> e.getValue() == index)
                    .map(Map.Entry::getKey).findFirst().orElseThrow();
        }

        @Override
        public int paramIndex(String name) {
            return indices.getOrDefault(name, -1);
        }

        @Override
        public void setFloat(int index, float value) {
            written.put(nameOf(index), value);
        }

        @Override
        public void setBool(int index, boolean value) {
            written.put(nameOf(index), value);
        }

        @Override
        public void setInt(int index, int value) {
            written.put(nameOf(index), value);
        }
    }

    @Test
    void valuesReachMatchingParameters() {
        AnimContext context = new AnimContext();
        context.setFloat(AnimContext.SPEED, 4.5f)
                .setBool(AnimContext.GROUNDED, true)
                .setInt("WeaponIndex", 2);
        RecordingSink sink = new RecordingSink(AnimContext.SPEED, AnimContext.GROUNDED, "WeaponIndex");

        assertEquals(3, context.applyTo(sink));
        assertEquals(4.5f, sink.written.get(AnimContext.SPEED));
        assertEquals(true, sink.written.get(AnimContext.GROUNDED));
        assertEquals(2, sink.written.get("WeaponIndex"));
    }

    /**
     * One context serves every blueprint watching an entity, and a blueprint is entitled to care
     * about only some of what the host offers — an unmatched name is not an error.
     */
    @Test
    void unmatchedNamesAreIgnoredNotReported() {
        AnimContext context = new AnimContext();
        context.setFloat(AnimContext.SPEED, 1f).setFloat("SomethingElse", 9f);
        RecordingSink sink = new RecordingSink(AnimContext.SPEED);

        assertEquals(1, context.applyTo(sink));
        assertEquals(1f, sink.written.get(AnimContext.SPEED));
        assertFalse(sink.written.containsKey("SomethingElse"));
    }

    /** Replication merges authored values in; derived ones are recomputed locally each frame. */
    @Test
    void mergeAuthoredBringsValuesAcross() {
        AnimContext local = new AnimContext().setFloat(AnimContext.SPEED, 3f);
        AnimContext fromServer = new AnimContext().setBool("IsRolling", true);

        local.mergeAuthored(fromServer);
        RecordingSink sink = new RecordingSink(AnimContext.SPEED, "IsRolling", "Hit");
        local.applyTo(sink);

        assertEquals(3f, sink.written.get(AnimContext.SPEED));
        assertEquals(true, sink.written.get("IsRolling"));
    }

    @Test
    void latestWriteWins() {
        AnimContext context = new AnimContext();
        context.setFloat(AnimContext.SPEED, 1f).setFloat(AnimContext.SPEED, 7f);
        RecordingSink sink = new RecordingSink(AnimContext.SPEED);

        context.applyTo(sink);
        assertEquals(7f, sink.written.get(AnimContext.SPEED));
    }
}
