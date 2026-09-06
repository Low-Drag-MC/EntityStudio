package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Notify types for the {@code core} unit tests — pure {@code core}, no registry, no LDLib2.
 *
 * <p>{@link Named} and {@link NamedState} do what the runtime's named types do (hand the delivery
 * to the {@link NamedNotifyTarget}); {@link Recording} and {@link RecordingState} write down what
 * they were called with; {@link Bomb} throws. Ids are handed out from one counter so that a
 * fixture's notifies are distinct events without every test having to number them.
 */
public final class TestNotifies {

    private TestNotifies() {
    }

    private static final AtomicInteger IDS = new AtomicInteger(1);

    public static int nextId() {
        return IDS.getAndIncrement();
    }

    /** A named instant notify at its defaults, with a fresh id. */
    public static NotifyEvent point(float time, String name) {
        return NotifyEvent.instant(nextId(), time, 0, new Named(name));
    }

    /** A named window at its defaults, with a fresh id. */
    public static NotifyEvent state(float time, float duration, String name) {
        return NotifyEvent.state(nextId(), time, duration, 0, new NamedState(name));
    }

    public static NotifyEvent point(float time, InstantNotify notify) {
        return NotifyEvent.instant(nextId(), time, 0, notify);
    }

    public static NotifyEvent state(float time, float duration, StateNotify<?> notify) {
        return NotifyEvent.state(nextId(), time, duration, 0, notify);
    }

    /** Persistence for a type whose only setting is a name. */
    abstract static class WithName {
        String name;

        WithName(String name) {
            this.name = name == null ? "" : name;
        }

        CompoundTag saveName() {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            return tag;
        }

        void loadName(CompoundTag tag) {
            name = tag == null ? "" : tag.getString("name");
        }
    }

    /** The test double of {@code es:notify}: goes to the named target. */
    public static final class Named extends InstantNotify {
        public static final NotifyType<Named> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:named", NotifyKind.INSTANT, () -> new Named("")).build());
        private String name;

        public Named(String name) {
            this.name = name == null ? "" : name;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public String label() {
            return name;
        }

        @Override
        public boolean canRelabel() {
            return true;
        }

        @Override
        public boolean relabel(String label) {
            if (label.equals(name)) {
                return false;
            }
            name = label;
            return true;
        }

        @Override
        public void notify(NotifyContext ctx) {
            NamedNotifyTarget target = ctx.namedTarget();
            if (target != null) {
                target.onNamedNotify(ctx);
            }
        }

        @Override
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            return tag;
        }

        @Override
        public void load(CompoundTag tag) {
            name = tag == null ? "" : tag.getString("name");
        }
    }

    /** The test double of {@code es:notify_state}. */
    public static final class NamedState extends StateNotify<Void> {
        public static final NotifyType<NamedState> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:named_state", NotifyKind.STATE, () -> new NamedState("")).build());
        private String name;

        public NamedState(String name) {
            this.name = name == null ? "" : name;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public String label() {
            return name;
        }

        @Override
        public boolean canRelabel() {
            return true;
        }

        @Override
        public boolean relabel(String label) {
            if (label.equals(name)) {
                return false;
            }
            name = label;
            return true;
        }

        @Override
        @Nullable
        public Void begin(NotifyContext ctx) {
            forward(ctx);
            return null;
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable Void state) {
            forward(ctx);
        }

        @Override
        public void end(NotifyContext ctx, @Nullable Void state) {
            forward(ctx);
        }

        private static void forward(NotifyContext ctx) {
            NamedNotifyTarget target = ctx.namedTarget();
            if (target != null) {
                target.onNamedNotify(ctx);
            }
        }

        @Override
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            return tag;
        }

        @Override
        public void load(CompoundTag tag) {
            name = tag == null ? "" : tag.getString("name");
        }
    }

    /** Writes down every call — a third-party instant type. */
    public static final class Recording extends InstantNotify {
        public static final NotifyType<Recording> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:recording", NotifyKind.INSTANT, Recording::new).build());
        public final List<String> calls = new ArrayList<>();
        public final List<NotifyContext> contexts = new ArrayList<>();
        public Object lastHost;
        private String tag = "";

        public Recording() {
        }

        public Recording(String tag) {
            this.tag = tag;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public String label() {
            return tag;
        }

        @Override
        public void notify(NotifyContext ctx) {
            calls.add("POINT:" + ctx.name());
            contexts.add(ctx);
            lastHost = ctx.host();
        }

        @Override
        public CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putString("tag", tag);
            return out;
        }

        @Override
        public void load(CompoundTag in) {
            tag = in == null ? "" : in.getString("tag");
        }
    }

    /** Writes down every phase, and hands a counter through begin → tick → end. */
    public static final class RecordingState extends StateNotify<int[]> {
        public static final NotifyType<RecordingState> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:recording_state", NotifyKind.STATE, RecordingState::new).build());
        public final List<String> calls = new ArrayList<>();
        private String tag = "";

        public RecordingState() {
        }

        public RecordingState(String tag) {
            this.tag = tag;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public String label() {
            return tag;
        }

        @Override
        public int[] begin(NotifyContext ctx) {
            calls.add("BEGIN:" + ctx.name() + ":" + ctx.totalDuration());
            return new int[]{0};
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable int[] state) {
            if (state != null) {
                state[0]++;
            }
            calls.add("TICK:" + ctx.name() + ":" + ctx.frameDelta());
        }

        @Override
        public void end(NotifyContext ctx, @Nullable int[] state) {
            calls.add("END:" + ctx.name() + ":" + ctx.reachedEnd() + ":ticks=" + (state == null ? "-" : state[0]));
        }

        @Override
        public CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putString("tag", tag);
            return out;
        }

        @Override
        public void load(CompoundTag in) {
            tag = in == null ? "" : in.getString("tag");
        }
    }

    /** Throws from every phase, and records that it was asked. */
    public static final class Bomb extends StateNotify<Void> {
        public static final NotifyType<Bomb> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:bomb", NotifyKind.STATE, Bomb::new).build());
        public final List<String> calls = new ArrayList<>();

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public Void begin(NotifyContext ctx) {
            calls.add("BEGIN:" + ctx.name());
            throw new IllegalStateException("boom");
        }

        @Override
        public void tick(NotifyContext ctx, @Nullable Void state) {
            calls.add("TICK:" + ctx.name());
            throw new IllegalStateException("boom");
        }

        @Override
        public void end(NotifyContext ctx, @Nullable Void state) {
            calls.add("END:" + ctx.name() + ":" + ctx.reachedEnd());
            throw new IllegalStateException("boom");
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {
        }
    }

    /** An instant that throws once. */
    public static final class InstantBomb extends InstantNotify {
        public static final NotifyType<InstantBomb> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:instant_bomb", NotifyKind.INSTANT, InstantBomb::new).build());
        public int calls;

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
            calls++;
            throw new IllegalStateException("boom");
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {
        }
    }

    /** A type that only a montage may carry — the test double of a Montage Notify. */
    public static final class MontageOnly extends InstantNotify {
        public static final NotifyType<MontageOnly> TYPE = NotifyTypes.register(
                NotifyType.builder("es_test:montage_only", NotifyKind.INSTANT, MontageOnly::new)
                        .montageOnly().nativeBranchingPoint().build());

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        @Override
        public void notify(NotifyContext ctx) {
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {
        }
    }
}
