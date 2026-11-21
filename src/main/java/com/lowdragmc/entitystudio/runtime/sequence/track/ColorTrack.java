package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * A keyed colour on one of a binding's components, e.g. a light going from white to red. Three 0..1 curves blended per
 * channel; the property holds the colour as an int ({@code 0xAARRGGBB}) and is written opaque.
 *
 * @param component which of the binding's components
 * @param property  the property, as a script names it ({@code color})
 * @implNote Unreal's colour property track.
 */
public record ColorTrack(
        ComponentPath component,
        String property,
        RichCurve red,
        RichCurve green,
        RichCurve blue,
        WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<ColorTrack> TYPE = SequenceTrackTypes.register(new SequenceTrackType<>(
                    "es:color", ColorTrack.class, ColorTrack::write, ColorTrack::read)
            .playedBy((track, context) -> track.red.isEmpty()
                    ? null
                    : PropertyTrack.runtime(
                            track.component, track.property, track.whenFinished, true, track::colorAt, context)));

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    public int colorAt(float time) {
        return 0xFF000000 | channel(red, time) << 16 | channel(green, time) << 8 | channel(blue, time);
    }

    private static int channel(RichCurve curve, float time) {
        return Math.round(Mth.clamp(curve.eval(time, 0f), 0f, 1f) * 255f);
    }

    private static CompoundTag write(ColorTrack track) {
        CompoundTag tag = new CompoundTag();
        track.component.write(tag);
        tag.putString("property", track.property);
        TransformTrack.putCurve(tag, "red", track.red);
        TransformTrack.putCurve(tag, "green", track.green);
        TransformTrack.putCurve(tag, "blue", track.blue);
        if (track.whenFinished != WhenFinished.RESTORE) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static ColorTrack read(CompoundTag tag) {
        return new ColorTrack(
                ComponentPath.read(tag),
                tag.getString("property"),
                TransformTrack.getCurve(tag, "red"),
                TransformTrack.getCurve(tag, "green"),
                TransformTrack.getCurve(tag, "blue"),
                "KEEP".equals(tag.getString("whenFinished")) ? WhenFinished.KEEP : WhenFinished.RESTORE);
    }

    public static final class Builder {

        private final ComponentPath component;
        private final String property;
        private final RichCurve red = new RichCurve();
        private final RichCurve green = new RichCurve();
        private final RichCurve blue = new RichCurve();
        private WhenFinished whenFinished = WhenFinished.RESTORE;

        public Builder(ComponentPath component, String property) {
            this.component = component;
            this.property = property;
        }

        /** @param color {@code 0xRRGGBB} */
        public Builder key(float time, int color) {
            red.addKey(time, (color >> 16 & 0xFF) / 255f);
            green.addKey(time, (color >> 8 & 0xFF) / 255f);
            blue.addKey(time, (color & 0xFF) / 255f);
            return this;
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        public ColorTrack build() {
            return new ColorTrack(component, property, red, green, blue, whenFinished);
        }
    }
}
