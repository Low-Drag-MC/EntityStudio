package com.lowdragmc.entitystudio.core.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link TagWire}: by index when the table has it, by name when it does not. */
class TagWireTest {

    @BeforeEach
    void reset() {
        GameplayTags.resetForTests();
    }

    @Test
    void aTagInTheTableTravelsAsTwoBytesAtMost() {
        GameplayTags.define("state.stunned");
        GameplayTags.buildNetTable();
        GameplayTag stunned = GameplayTag.of("state.stunned");
        ESStateBytes bytes = new ESStateBytes();
        TagWire.write(bytes, stunned);
        assertEquals(1, bytes.toByteArray().length, "one varint for a table of two");
        assertSame(stunned, TagWire.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    /**
     * ⚠️ Bound for disk, a tag is named even when the table has it: the next session numbers its
     * table afresh, and an index saved under this one would read back as whatever that one put there.
     */
    @Test
    void aTagBoundForDiskIsNamedEvenInTheTable() {
        GameplayTags.define("state.stunned");
        GameplayTags.buildNetTable();
        GameplayTag stunned = GameplayTag.of("state.stunned");
        ESStateBytes bytes = new ESStateBytes().forDisk();
        TagWire.write(bytes, stunned);
        assertTrue(bytes.toByteArray().length > "state.stunned".length(), "the name is in the bytes");

        // the next session's numbering, where every number this one could have given it — the
        // parent `state` is in the table too — names another tag
        GameplayTags.applyNetTable(List.of("state.other", "state.other2", "state.stunned"));
        assertSame(stunned, TagWire.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    @Test
    void aTagOutsideTheTableTravelsByName() {
        GameplayTags.define("state.stunned");
        GameplayTags.buildNetTable();
        GameplayTag mine = GameplayTag.of("client.only.thing");
        ESStateBytes bytes = new ESStateBytes();
        TagWire.write(bytes, mine);
        assertTrue(bytes.toByteArray().length > "client.only.thing".length(), "the name is in the bytes");
        assertSame(mine, TagWire.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    @Test
    void noneTravelsAsAnEmptyName() {
        ESStateBytes bytes = new ESStateBytes();
        TagWire.write(bytes, GameplayTag.NONE);
        TagWire.write(bytes, (GameplayTag) null);
        ESStateBytes in = ESStateBytes.reading(bytes.toByteArray());
        assertSame(GameplayTag.NONE, TagWire.read(in));
        assertSame(GameplayTag.NONE, TagWire.read(in));
    }

    @Test
    void aStaleIndexIsSentByNameNotAsTheWrongTag() {
        // the tag was numbered under an old table; after the table changed it is not in it
        GameplayTags.define("a.b");
        GameplayTags.buildNetTable();
        GameplayTag ab = GameplayTag.of("a.b");
        GameplayTags.applyNetTable(List.of("c"));
        ESStateBytes bytes = new ESStateBytes();
        TagWire.write(bytes, ab);
        assertSame(ab, TagWire.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    @Test
    void anIndexBeyondTheTableIsAnError() {
        ESStateBytes bytes = new ESStateBytes();
        bytes.varInt(7); // "table entry 6" of an empty table
        assertThrows(IllegalStateException.class, () -> TagWire.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    @Test
    void aContainerRoundTrips() {
        GameplayTags.define("state.stunned");
        GameplayTags.buildNetTable();
        GameplayTagContainer tags =
                GameplayTagContainer.of(GameplayTag.of("state.stunned"), GameplayTag.of("not.in.table"));
        ESStateBytes bytes = new ESStateBytes();
        TagWire.write(bytes, tags);
        GameplayTagContainer read = GameplayTagContainer.of(GameplayTag.of("stale"));
        TagWire.read(ESStateBytes.reading(bytes.toByteArray()), read);
        assertEquals(tags, read, "cleared first, then filled");
    }
}
