package com.lowdragmc.entitystudio.runtime.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** A body's data told apart and changed a part at a time (doc 65 §10.12). */
class EntityDataTest {

    private static CompoundTag body() {
        CompoundTag body = new CompoundTag();
        body.putFloat("Health", 20f);
        body.putShort("Air", (short) 300);
        body.put("Motion", doubles(0, 0, 0));
        CompoundTag brain = new CompoundTag();
        CompoundTag memories = new CompoundTag();
        memories.putInt("a", 1);
        brain.put("memories", memories);
        body.put("Brain", brain);
        return body;
    }

    private static ListTag doubles(double... values) {
        ListTag list = new ListTag();
        for (double value : values) {
            list.add(DoubleTag.valueOf(value));
        }
        return list;
    }

    @Test
    void nothingChangedIsNoEdit() {
        assertTrue(EntityData.diff(body(), body()).isEmpty());
    }

    @Test
    void aChangedValueIsThatValueAlone() {
        CompoundTag changed = body();
        changed.putFloat("Health", 5f);
        assertEquals(
                List.of(new EntityData.Edit(List.of("Health"), FloatTag.valueOf(5f))),
                EntityData.diff(body(), changed));
    }

    @Test
    void insideACompoundItsOwnParts() {
        CompoundTag changed = body();
        changed.getCompound("Brain").getCompound("memories").putInt("a", 2);
        changed.getCompound("Brain").getCompound("memories").putInt("b", 3);
        Set<EntityData.Edit> edits = new HashSet<>(EntityData.diff(body(), changed));
        assertEquals(
                Set.of(
                        new EntityData.Edit(List.of("Brain", "memories", "a"), IntTag.valueOf(2)),
                        new EntityData.Edit(List.of("Brain", "memories", "b"), IntTag.valueOf(3))),
                edits);
    }

    @Test
    void aKeyTakenOutIsAnEditWithNoValue() {
        CompoundTag changed = body();
        changed.remove("Air");
        assertEquals(List.of(new EntityData.Edit(List.of("Air"), null)), EntityData.diff(body(), changed));
    }

    @Test
    void aListIsReplacedWhole() {
        CompoundTag changed = body();
        changed.put("Motion", doubles(0, 1, 0));
        assertEquals(
                List.of(new EntityData.Edit(List.of("Motion"), doubles(0, 1, 0))), EntityData.diff(body(), changed));
    }

    /** Read, changed in the editor, while the body moved on: what it moved on to stays, the part changed goes in. */
    @Test
    void theRestStaysAsTheBodyHasItNow() {
        CompoundTag read = body();
        CompoundTag changed = body();
        changed.putFloat("Health", 5f);
        changed.putByte("NoAI", (byte) 1);
        CompoundTag now = body();
        now.put("Motion", doubles(1, 0, 0));
        now.putShort("Air", (short) 299);
        EntityData.apply(now, EntityData.diff(read, changed));
        CompoundTag expected = body();
        expected.putFloat("Health", 5f);
        expected.putByte("NoAI", (byte) 1);
        expected.put("Motion", doubles(1, 0, 0));
        expected.put("Air", ShortTag.valueOf((short) 299));
        assertEquals(expected, now);
    }

    @Test
    void aPartSetWhereItsCompoundIsGoneMakesIt() {
        CompoundTag now = new CompoundTag();
        EntityData.apply(now, List.of(new EntityData.Edit(List.of("Brain", "memories", "a"), ByteTag.ONE)));
        assertEquals(
                ByteTag.ONE, now.getCompound("Brain").getCompound("memories").get("a"));
    }

    @Test
    void aPartTakenOutThatIsGoneIsNothingToDo() {
        CompoundTag now = body();
        EntityData.apply(now, List.of(new EntityData.Edit(List.of("Leash", "UUID"), null)));
        assertEquals(body(), now);
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float value : values) {
            list.add(FloatTag.valueOf(value));
        }
        return list;
    }

    @Test
    void wherePosAndRotationPutABody() {
        CompoundTag data = body();
        data.put("Pos", doubles(1.5, 64, -3));
        data.put("Rotation", floats(90f, -10f));
        assertEquals(new EntityData.Place(new Vec3(1.5, 64, -3), 90f, -10f), EntityData.place(data));
        data.put("Rotation", floats(90f));
        assertNull(EntityData.place(data), "a Rotation short of a pitch puts it nowhere");
        data.remove("Rotation");
        assertNull(EntityData.place(data));
    }

    @Test
    void movedByPosOrRotationAloneNotByTheRest() {
        CompoundTag from = body();
        from.put("Pos", doubles(0, 64, 0));
        from.put("Rotation", floats(0f, 0f));
        CompoundTag healed = from.copy();
        healed.putFloat("Health", 5f);
        assertFalse(EntityData.moves(from, healed));
        CompoundTag on = from.copy();
        on.put("Pos", doubles(2, 64, 0));
        assertTrue(EntityData.moves(from, on));
        CompoundTag turned = from.copy();
        turned.put("Rotation", floats(45f, 0f));
        assertTrue(EntityData.moves(from, turned));
    }
}
