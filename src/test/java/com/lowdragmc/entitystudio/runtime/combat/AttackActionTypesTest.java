package com.lowdragmc.entitystudio.runtime.combat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** <b>Kinds of More Actions, by id</b> — what a file can say about them, and what registering can. */
class AttackActionTypesTest {

    /** Two kinds of action, to register against each other. */
    static final class First extends AttackAction {
        @Override
        public AttackActionTypes.Type<?> type() {
            return AttackActionTypes.byId("estest:clash");
        }

        @Override
        public void run(Hit hit) {
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(@Nullable CompoundTag tag) {
        }
    }

    static final class Second extends AttackAction {
        @Override
        public AttackActionTypes.Type<?> type() {
            return AttackActionTypes.byId("estest:clash");
        }

        @Override
        public void run(Hit hit) {
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(@Nullable CompoundTag tag) {
        }
    }

    /**
     * ⭐ <b>A malformed id in a file costs that action, not the asset</b> — an empty or namespace-less
     * {@code type} loads as an action kept for later, like any kind this build lacks.
     *
     * <p>⚠️ It threw from the kind's constructor, through nothing that caught it, and a clip or montage
     * with {@code more:[{type:"grab"}]} lost every notify it had.
     */
    @Test
    void aMalformedIdLoadsAsAnUnknownAction() {
        CompoundTag file = new CompoundTag();
        ListTag more = new ListTag();
        for (String id : new String[]{"", "grab"}) {
            CompoundTag row = new CompoundTag();
            row.putString("type", id);
            CompoundTag data = new CompoundTag();
            data.putInt("kept", 3);
            row.put("data", data);
            more.add(row);
        }
        file.put("more", more);

        AttackActions actions = new AttackActions();
        actions.load(file);

        assertEquals(2, actions.more.size(), "both rows load");
        assertInstanceOf(UnknownAttackAction.class, actions.more.get(0));
        assertEquals("grab", actions.more.get(1).type().id(), "under the id the file gave");
        assertEquals(3, actions.more.get(1).save().getInt("kept"), "with its bytes, for the next save");
    }

    /**
     * ⭐ <b>An id another class has is refused</b> — handing that kind back would save one class's
     * actions under the id and load them as the other's, their fields gone. The same class twice is the
     * same kind.
     */
    @Test
    void anIdAnotherClassHasIsRefused() {
        var first = AttackActionTypes.register("estest:clash", First::new);
        assertSame(first, AttackActionTypes.register("estest:clash", First::new), "the same class, the same kind");
        assertThrows(IllegalStateException.class, () -> AttackActionTypes.register("estest:clash", Second::new));
        assertThrows(IllegalArgumentException.class, () -> AttackActionTypes.register("no_namespace", First::new),
                "and a registered id is still namespace:path");
    }
}
