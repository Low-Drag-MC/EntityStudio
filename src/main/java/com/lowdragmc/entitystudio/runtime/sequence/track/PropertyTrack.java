package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.script.ScriptCall;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceRestores;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A number on one of a binding's components, keyed: a camera's field of view, a light's brightness — any property a
 * script can set ({@code @ScriptProperty}) whose value is a number or a switch.
 *
 * <p>Written on every side that has the component: a server's write reaches its copies the way the property always
 * does, and a property that never crosses the wire (a camera's lens) is written by each client for itself.
 *
 * @param component the kind of component, as the Add Component menu lists it; the binding's first of that kind
 * @param property  the property, as a script names it
 * @param curve     its value over the sequence; a switch is on above a half, a whole number is rounded
 * @implNote Unreal's property tracks (float, integer, bool), found by name as its {@code FTrackInstancePropertyBindings}
 *     find theirs, through the generated script tables rather than reflection.
 */
public record PropertyTrack(String component, String property, RichCurve curve, WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<PropertyTrack> TYPE = SequenceTrackTypes.register(
            new SequenceTrackType<>("es:property", PropertyTrack.class, PropertyTrack::write, PropertyTrack::read)
                    .playedBy(Runtime::start));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(PropertyTrack track) {
        CompoundTag tag = new CompoundTag();
        tag.putString("component", track.component);
        tag.putString("property", track.property);
        TransformTrack.putCurve(tag, "curve", track.curve);
        if (track.whenFinished != WhenFinished.RESTORE) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static PropertyTrack read(CompoundTag tag) {
        return new PropertyTrack(
                tag.getString("component"),
                tag.getString("property"),
                TransformTrack.getCurve(tag, "curve"),
                "KEEP".equals(tag.getString("whenFinished")) ? WhenFinished.KEEP : WhenFinished.RESTORE);
    }

    /** Whether a property of {@code type} can be keyed. */
    public static boolean canKey(Class<?> type) {
        return type == float.class
                || type == double.class
                || type == int.class
                || type == boolean.class
                || type == Float.class
                || type == Double.class
                || type == Integer.class
                || type == Boolean.class;
    }

    /** Keys written out in code. */
    public static final class Builder {

        private final String component;
        private final String property;
        private final RichCurve curve = new RichCurve();
        private WhenFinished whenFinished = WhenFinished.RESTORE;
        private boolean smooth;

        public Builder(String component, String property) {
            this.component = component;
            this.property = property;
        }

        public Builder key(float time, float value) {
            curve.addKey(time, value);
            return this;
        }

        /** Eased through its keys rather than going straight from one to the next. */
        public Builder smooth() {
            this.smooth = true;
            return this;
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        public PropertyTrack build() {
            if (smooth) {
                TransformTrack.smooth(curve);
            }
            return new PropertyTrack(component, property, curve, whenFinished);
        }
    }

    /** The number a keyed property has at a moment. */
    @FunctionalInterface
    interface Sampler {
        double at(float time);
    }

    /**
     * What plays a property for the tracks of this package: {@code sampler} gives the number, which is written through
     * the property's generated setter.
     *
     * @param whole only a whole-number property will do (a colour packed in one)
     */
    @Nullable
    static TrackRuntime runtime(
            String component,
            String property,
            WhenFinished whenFinished,
            boolean whole,
            Sampler sampler,
            TrackContext context) {
        return context.target() == null
                ? null
                : new Runtime(new Keyed(component, property, whenFinished, whole, sampler), context);
    }

    private record Keyed(
            String component, String property, WhenFinished whenFinished, boolean whole, Sampler sampler) {}

    private static final class Runtime implements TrackRuntime {

        private final Keyed track;
        private final TrackContext context;
        private final Value value = new Value();

        /** The component being written, and the property found on it: found again when the component is another. */
        @Nullable
        private ESComponent bound;

        @Nullable
        private MemberProperty member;

        /** The component whose number this is to put back: the one it was first written on. */
        @Nullable
        private ESComponent capturedOn;

        private Runtime(Keyed track, TrackContext context) {
            this.track = track;
            this.context = context;
        }

        @Nullable
        static TrackRuntime start(PropertyTrack track, TrackContext context) {
            return track.curve.isEmpty()
                    ? null
                    : runtime(
                            track.component,
                            track.property,
                            track.whenFinished,
                            false,
                            time -> track.curve.eval(time),
                            context);
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            ESComponent component = resolve();
            if (component == null || member == null) {
                return;
            }
            if (capturedOn == null && track.whenFinished == WhenFinished.RESTORE) {
                capturedOn = component;
                SequenceRestores.capture(component, restoreKey(), () -> {
                    member.getter().get(component, value);
                    return value.number;
                });
            }
            set(component, track.sampler.at(time));
        }

        @Override
        public void finish() {
            if (capturedOn == null) {
                return;
            }
            // what it was before any playback wrote it, once the last of them is over (SequenceRestores)
            Double before = SequenceRestores.release(capturedOn, restoreKey());
            capturedOn = null;
            ESComponent component = resolve();
            if (before != null && component != null && member != null) {
                set(component, before);
            }
        }

        private String restoreKey() {
            return "property:" + track.property;
        }

        private void set(ESComponent component, double number) {
            value.number = number;
            value.type = member.type();
            member.setter().set(component, value);
        }

        @Nullable
        private ESComponent resolve() {
            SequenceTarget target = context.target();
            ESComponent component = target == null ? null : target.findOfType(track.component);
            if (component == bound) {
                return component;
            }
            bound = component;
            member = component == null ? null : find(component.getClass());
            if (component != null && member == null) {
                WarnOnce.warn(
                        "sequence-property:" + track.component + ":" + track.property,
                        "[es] a sequence keys '{}' on a '{}' component, which has no such number to set",
                        track.property,
                        track.component);
            }
            return component;
        }

        /** The property on the component's class or the nearest class above it that declares it. */
        @Nullable
        private MemberProperty find(Class<?> owner) {
            for (Class<?> each = owner; each != null && each != Object.class; each = each.getSuperclass()) {
                MemberProperty found = ScriptMembers.of(each).property(track.property);
                if (found != null) {
                    boolean fits = track.whole
                            ? found.type() == int.class || found.type() == Integer.class
                            : canKey(found.type());
                    return found.readOnly() || !fits ? null : found;
                }
            }
            return null;
        }
    }

    /** One number, handed to a generated setter as its argument and taken from a generated getter as its result. */
    private static final class Value implements ScriptCall {

        double number;
        Class<?> type = float.class;

        @Override
        public @Nullable Object get(int index) {
            if (type == boolean.class || type == Boolean.class) {
                return getBoolean(index);
            }
            if (type == int.class || type == Integer.class) {
                return getInt(index);
            }
            if (type == double.class || type == Double.class) {
                return number;
            }
            return (float) number;
        }

        @Override
        public boolean getBoolean(int index) {
            return number > 0.5;
        }

        @Override
        public byte getByte(int index) {
            return (byte) getInt(index);
        }

        @Override
        public short getShort(int index) {
            return (short) getInt(index);
        }

        @Override
        public char getChar(int index) {
            return (char) getInt(index);
        }

        @Override
        public int getInt(int index) {
            return (int) Math.round(number);
        }

        @Override
        public long getLong(int index) {
            return Math.round(number);
        }

        @Override
        public float getFloat(int index) {
            return (float) number;
        }

        @Override
        public double getDouble(int index) {
            return number;
        }

        @Override
        public void returnValue(@Nullable Object value) {
            if (value instanceof Number given) {
                number = given.doubleValue();
            } else if (value instanceof Boolean given) {
                number = given ? 1 : 0;
            }
        }

        @Override
        public void returnBoolean(boolean value) {
            number = value ? 1 : 0;
        }

        @Override
        public void returnInt(int value) {
            number = value;
        }

        @Override
        public void returnLong(long value) {
            number = value;
        }

        @Override
        public void returnFloat(float value) {
            number = value;
        }

        @Override
        public void returnDouble(double value) {
            number = value;
        }
    }
}
