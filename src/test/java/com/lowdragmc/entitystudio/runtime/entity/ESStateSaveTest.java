package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The disk form: named, so it survives the build that wrote it.
 *
 * <p>The wire is positional because both ends run the same build. A save is not in that position, which is the whole
 * reason this is a second sink rather than the same bytes: with positions, one reordered field silently invalidates
 * every saved value of that component, and the only way to notice is a fingerprint that then throws the lot away.
 * With names, a rename costs exactly the field that was renamed.
 */
class ESStateSaveTest {

    /** Stands in for a component whose declaration changed between builds. */
    private static final class Grower extends ESComponent {
        static boolean extended;
        static boolean renamed;

        String first;
        int second;

        Grower(String first, int second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public String type() {
            return "grower";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            ESStateSchema.Builder<Grower> self = builder.as(Grower.class);
            self.utf(
                    renamed ? "renamed" : "first",
                    ESStateField.NET | ESStateField.SAVE,
                    grower -> grower.first,
                    (grower, value) -> grower.first = value);
            if (extended) {
                self.varInt(
                        "second",
                        ESStateField.NET | ESStateField.SAVE,
                        grower -> grower.second,
                        (grower, value) -> grower.second = value);
            }
        }
    }

    /** One value saved, one only replicated, so the two masks are visibly different on disk. */
    private static final class Probe extends ESComponent {
        String value;
        int count;

        Probe(String value, int count) {
            this.value = value;
            this.count = count;
        }

        @Override
        public String type() {
            return "probe";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Probe.class)
                    .utf(
                            "value",
                            ESStateField.NET | ESStateField.SAVE,
                            probe -> probe.value,
                            (probe, next) -> probe.value = next)
                    .varInt("count", ESStateField.NET, probe -> probe.count, (probe, next) -> probe.count = next);
        }
    }

    private static void reset() {
        Grower.extended = false;
        Grower.renamed = false;
        ESStateSchema.invalidate();
    }

    /**
     * What is on disk is readable. Not a nicety: the alternative was a byte array, and the difference is whether
     * working out why a boss came back in the wrong state is {@code /data get entity} or guesswork.
     */
    @Test
    void theSavedTagIsNamedAndReadable() {
        reset();
        CompoundTag saved = ESStateSync.capture(List.of(new Probe("boss", 42)));
        CompoundTag slot = saved.getCompound("0");
        assertEquals("probe", slot.getString("t"), "the slot records which component wrote it");
        assertEquals("boss", slot.getString("value"));
        assertFalse(slot.contains("count"), "declared NET only, so it has no business on disk");
    }

    @Test
    void aNonPersistingFieldIsLeftOutOfASave() {
        reset();
        CompoundTag saved = ESStateSync.capture(List.of(new Probe("kept", 42)));

        Probe restored = new Probe("", 99);
        assertTrue(ESStateSync.restore(List.of(restored), saved));
        assertEquals("kept", restored.value, "the saved field came back");
        assertEquals(99, restored.count, "and the one that does not save kept what it had");
    }

    /** Appending a field leaves an older save readable — no version number, no fingerprint. */
    @Test
    void appendingAFieldLeavesAnOlderSaveReadable() {
        reset();
        Grower saver = new Grower("saved", 0);
        int before = saver.stateSchema().size();
        CompoundTag old = ESStateSync.capture(List.of(saver));

        Grower.extended = true;
        ESStateSchema.invalidate();
        Grower restored = new Grower("", 7);
        assertEquals(before + 1, restored.stateSchema().size(), "the schema really did grow");
        assertTrue(ESStateSync.restore(List.of(restored), old));
        assertEquals("saved", restored.first, "the field that existed then still reads");
        assertEquals(7, restored.second, "and the one that did not keeps its default");
        reset();
    }

    /**
     * A rename costs one field, not the component: the argument for names over positions, stated as a test. The
     * positional form could only answer a changed shape by discarding every value in the slot.
     */
    @Test
    void aRenamedFieldLosesOnlyItself() {
        reset();
        CompoundTag old = ESStateSync.capture(List.of(new Grower("saved", 0)));

        Grower.renamed = true;
        Grower.extended = true;
        ESStateSchema.invalidate();
        Grower restored = new Grower("default", 5);
        assertTrue(ESStateSync.restore(List.of(restored), old));
        assertEquals("default", restored.first, "the renamed field kept its default");
        assertEquals(5, restored.second, "and every other field is unaffected");
        reset();
    }

    /**
     * A slot whose component is no longer the one that wrote it is skipped.
     *
     * <p>A slot is still a position — there is nothing else a component can be addressed by — so a
     * prefab that has been re-authored can put a different component where the saved one was.
     * Pouring one component's values into another is worse than losing them, and it is silent.
     */
    @Test
    void aSlotHoldingADifferentComponentIsSkipped() {
        reset();
        CompoundTag old = ESStateSync.capture(List.of(new Probe("boss", 1)));

        Grower other = new Grower("untouched", 0);
        assertFalse(
                ESStateSync.restore(List.of(other), old),
                "reported incomplete, so a caller restoring onto a half-built tree tries again");
        assertEquals("untouched", other.first);
    }

    /** A restore leaves everything dirty: what was saved is a subset of what is replicated. */
    @Test
    void aRestoreRepublishesEverything() {
        reset();
        Probe probe = new Probe("boss", 1);
        probe.clearStateDirty();
        ESStateSync.restore(List.of(probe), ESStateSync.capture(List.of(new Probe("other", 2))));
        assertTrue(
                probe.isStateDirty(),
                "the saved half omits the fields that only replicate, so the next tick has to send");
    }

    @Test
    void aComponentThatSavesNothingWritesNoSlot() {
        reset();
        assertTrue(ESStateSync.capture(List.of(new Silent())).isEmpty());
    }

    private static final class Silent extends ESComponent {
        @Override
        public String type() {
            return "silent";
        }
    }

    /** A direction is stored at full precision, not at the three bytes the wire trades for. */
    @Test
    void aDirectionIsStoredAtFullPrecision() {
        reset();
        CompoundTag saved = ESStateSync.capture(List.of(new Facing(0.123456f)));
        var list = saved.getCompound("0").getList("normal", Tag.TAG_FLOAT);
        assertEquals(3, list.size());
        assertEquals(0.123456f, list.getFloat(0), 1e-6f, "a save has no bandwidth to trade");
    }

    private static final class Facing extends ESComponent {
        final Vector3f normal;

        Facing(float x) {
            normal = new Vector3f(x, 0f, 0f);
        }

        @Override
        public String type() {
            return "facing";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            builder.as(Facing.class).unitVec3("normal", ESStateField.NET | ESStateField.SAVE, facing -> facing.normal);
        }
    }
}
