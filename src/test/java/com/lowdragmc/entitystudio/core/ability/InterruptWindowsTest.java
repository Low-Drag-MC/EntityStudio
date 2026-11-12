package com.lowdragmc.entitystudio.core.ability;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.StateNotify;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * <b>When a move may be cut short, and by whom</b> — the rule of doc 57 §4.3, as a montage's windows answer it.
 */
class InterruptWindowsTest {

    /** The test double of {@code es:interrupt_window}: a state notify that is an interruptible window. */
    static final class Window extends StateNotify<Void> implements InterruptWindowSource {
        static final NotifyType<Window> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:interrupt_window", NotifyKind.STATE, () -> new Window(List.of()))
                        .build());
        private final GameplayTagContainer by;

        Window(List<String> by) {
            this.by = GameplayTagContainer.ofNames(by);
        }

        @Override
        public GameplayTagContainer interruptibleBy() {
            return by;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        @Nullable
        public Void begin(NotifyContext ctx) {
            return null;
        }

        @Override
        public void end(NotifyContext ctx, @Nullable Void state) {}

        @Override
        public net.minecraft.nbt.CompoundTag save() {
            return new net.minecraft.nbt.CompoundTag();
        }

        @Override
        public void load(net.minecraft.nbt.CompoundTag tag) {}
    }

    private static Montage montage(NotifyEvent... notifies) {
        return new Montage(
                "swing",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment("c", 0f, 2f)))),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                notifies.length == 0 ? Clip.NO_NOTIFIES : notifies);
    }

    private static final GameplayTagContainer DODGE = GameplayTagContainer.ofNames(List.of("ability.test.dodge"));
    private static final GameplayTagContainer SKILL = GameplayTagContainer.ofNames(List.of("ability.test.skill.fire"));
    private static final GameplayTagContainer REACTION = GameplayTagContainer.ofNames(List.of("ability.test.hit"));

    @Test
    void aMontageWithNoWindowIsCutShortWheneverSomethingCancelsIt() {
        InterruptWindows windows = InterruptWindows.scan(montage());
        assertFalse(windows.managed());
        assertSame(InterruptWindows.NONE, windows);
        assertTrue(windows.allows(0.1f, REACTION, 0f), "as before: GAS's default, always cancellable");
    }

    @Test
    void insideAWindowOnlyWhatItListsAndOutsideNothing() {
        InterruptWindows windows = InterruptWindows.scan(montage(
                NotifyEvent.state(1, 1.2f, 0.8f, 0, new Window(List.of("ability.test.dodge", "ability.test.skill")))));
        assertTrue(windows.managed());

        assertFalse(windows.allows(0.5f, DODGE, 0f), "before the recovery: not even the dodge");
        assertTrue(windows.allows(1.5f, DODGE, 0f), "in it: the dodge");
        assertTrue(windows.allows(1.5f, SKILL, 0f), "and a skill, by the tag above its own");
        assertFalse(
                windows.allows(1.5f, REACTION, 0f),
                "but not what no window lists — a move that never lists the reaction takes every blow");
    }

    /** The server's allowance for a client that started the play first and is ahead of it. */
    @Test
    void slackWidensEveryWindowBothWays() {
        InterruptWindows windows = InterruptWindows.scan(
                montage(NotifyEvent.state(1, 1.2f, 0.4f, 0, new Window(List.of("ability.test.dodge")))));
        assertFalse(windows.allows(1.0f, DODGE, 0f));
        assertTrue(windows.allows(1.0f, DODGE, 0.25f), "0.2 early, within 0.25");
        assertTrue(windows.allows(1.8f, DODGE, 0.25f), "0.2 late, within 0.25");
        assertFalse(windows.allows(0.9f, DODGE, 0.25f));
    }

    @Test
    void severalWindowsEachSayForTheirOwnSpan() {
        InterruptWindows windows = InterruptWindows.scan(montage(
                NotifyEvent.state(1, 0.2f, 0.3f, 0, new Window(List.of("ability.test.hit"))),
                NotifyEvent.state(2, 1.2f, 0.8f, 1, new Window(List.of("ability.test.dodge")))));
        assertTrue(windows.allows(0.3f, REACTION, 0f), "the wind-up may be hit out of");
        assertFalse(windows.allows(0.3f, DODGE, 0f), "but not dodged out of");
        assertTrue(windows.allows(1.3f, DODGE, 0f));
        assertFalse(windows.allows(1.3f, REACTION, 0f), "and the recovery the other way round");
    }

    @Test
    void readOncePerAssetAndClampedToIt() {
        Montage montage = montage(NotifyEvent.state(1, 1.5f, 3f, 0, new Window(List.of("ability.test.dodge"))));
        InterruptWindows first = InterruptWindows.of(montage);
        assertSame(first, InterruptWindows.of(montage), "kept: an asset's windows do not change while it plays");
        assertTrue(first.allows(2f, DODGE, 0f), "a window past the end ends with the montage");
        assertFalse(first.allows(2.1f, DODGE, 0f));
    }
}
