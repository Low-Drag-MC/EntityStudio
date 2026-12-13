package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceRestores;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The custom primitive data of one of a binding's mesh renderers, keyed: the numbers its materials' parameters read as
 * this object's own, so a body glows or fades in a sequence while others drawn with its material stay as they are and
 * are still drawn with it in one batch (design doc 77 §9).
 *
 * <p>Played by each client for itself, as the data is ({@link MeshRendererBase#setCustomPrimitiveDataFloat}): neither
 * saved nor sent.
 *
 * @param component which of the binding's components: a mesh renderer
 * @param channels  each a run of numbers from an index on
 * @implNote Unreal's {@code UMovieSceneCustomPrimitiveDataTrack}: channels by start index and kind, each number
 *     written on its own and each put back to what it was when first written. Its sections and blending are not here
 *     (ours have one implied section, see {@link SequenceTrack}).
 */
public record CustomPrimitiveDataTrack(ComponentPath component, List<Channel> channels, WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<CustomPrimitiveDataTrack> TYPE =
            SequenceTrackTypes.register(new SequenceTrackType<>(
                            "es:custom_primitive_data",
                            CustomPrimitiveDataTrack.class,
                            CustomPrimitiveDataTrack::write,
                            CustomPrimitiveDataTrack::read)
                    .playedBy(Runtime::start));

    /**
     * @param index    the first number, 0 to 35; those past 35 are dropped
     * @param channels one curve per number of {@code kind}, in order
     */
    public record Channel(int index, ParameterKind kind, List<RichCurve> channels) {

        public Channel {
            index = Math.max(0, Math.min(index, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS - 1));
            channels = kind.fit(channels);
        }

        public boolean keyed() {
            for (RichCurve channel : channels) {
                if (!channel.isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        /** How many of its numbers there is room for. */
        int written() {
            return Math.min(kind.channels(), MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS - index);
        }
    }

    public CustomPrimitiveDataTrack {
        channels = List.copyOf(channels);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(CustomPrimitiveDataTrack track) {
        CompoundTag tag = new CompoundTag();
        track.component.write(tag);
        ListTag channels = new ListTag();
        for (Channel channel : track.channels) {
            CompoundTag saved = new CompoundTag();
            saved.putInt("at", channel.index);
            saved.putString("kind", channel.kind.id());
            MaterialParameterTrack.putChannels(saved, channel.channels);
            channels.add(saved);
        }
        tag.put("channels", channels);
        if (track.whenFinished != WhenFinished.RESTORE) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static CustomPrimitiveDataTrack read(CompoundTag tag) {
        List<Channel> channels = new ArrayList<>();
        for (Tag each : tag.getList("channels", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) each;
            ParameterKind kind = ParameterKind.byId(saved.getString("kind"));
            channels.add(new Channel(saved.getInt("at"), kind, MaterialParameterTrack.getChannels(saved, kind)));
        }
        return new CustomPrimitiveDataTrack(
                ComponentPath.read(tag),
                channels,
                "KEEP".equals(tag.getString("whenFinished")) ? WhenFinished.KEEP : WhenFinished.RESTORE);
    }

    private static final class Runtime implements TrackRuntime {

        private final CustomPrimitiveDataTrack track;
        private final TrackContext context;
        private final List<Channel> keyed;
        private final float[] scratch = new float[4];

        /** The renderer written, whose numbers are put back. */
        @Nullable
        private MeshRendererBase written;

        private Runtime(CustomPrimitiveDataTrack track, TrackContext context, List<Channel> keyed) {
            this.track = track;
            this.context = context;
            this.keyed = keyed;
        }

        @Nullable
        static TrackRuntime start(CustomPrimitiveDataTrack track, TrackContext context) {
            // the data is a client's to draw: a server has nothing to write
            List<Channel> keyed = track.channels.stream().filter(Channel::keyed).toList();
            return context.isClient() && context.target() != null && !keyed.isEmpty()
                    ? new Runtime(track, context, keyed)
                    : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            MeshRendererBase renderer =
                    MaterialParameterTrack.renderer(context, track.component, "custom primitive data");
            if (renderer == null) {
                return;
            }
            if (renderer != written) {
                // another body filled the slot: the one before gets its numbers back
                restore();
                written = renderer;
                if (track.whenFinished == WhenFinished.RESTORE) {
                    for (Channel channel : keyed) {
                        for (int i = 0; i < channel.written(); i++) {
                            int index = channel.index + i;
                            SequenceRestores.capture(renderer, restoreKey(index), () -> {
                                float[] now = renderer.getCustomPrimitiveData();
                                return index < now.length ? now[index] : 0f;
                            });
                        }
                    }
                }
            }
            for (Channel channel : keyed) {
                channel.kind.eval(channel.channels, time, scratch);
                for (int i = 0; i < channel.written(); i++) {
                    renderer.setCustomPrimitiveDataFloat(channel.index + i, scratch[i]);
                }
            }
        }

        @Override
        public void finish() {
            restore();
            written = null;
        }

        private void restore() {
            MeshRendererBase renderer = written;
            if (renderer == null || track.whenFinished != WhenFinished.RESTORE) {
                return;
            }
            for (Channel channel : keyed) {
                for (int i = 0; i < channel.written(); i++) {
                    int index = channel.index + i;
                    // what was there before any playback wrote it, once the last of them is over (SequenceRestores)
                    Float before = SequenceRestores.release(renderer, restoreKey(index));
                    if (before != null) {
                        renderer.setCustomPrimitiveDataFloat(index, before);
                    }
                }
            }
        }

        private static String restoreKey(int index) {
            return "custom_primitive_data:" + index;
        }
    }

    public static final class Builder {

        private final ComponentPath component;
        private final List<Channel> channels = new ArrayList<>();
        private WhenFinished whenFinished = WhenFinished.RESTORE;

        public Builder(ComponentPath component) {
            this.component = component;
        }

        public Builder scalar(int index, float time, float value) {
            return key(index, ParameterKind.SCALAR, time, value);
        }

        public Builder vector2(int index, float time, float x, float y) {
            return key(index, ParameterKind.VECTOR2, time, x, y);
        }

        public Builder vector3(int index, float time, float x, float y, float z) {
            return key(index, ParameterKind.VECTOR3, time, x, y, z);
        }

        /** Four numbers from {@code index} on: red, green, blue and alpha, past 1 brighter than white. */
        public Builder color(int index, float time, float red, float green, float blue, float alpha) {
            return key(index, ParameterKind.COLOR, time, red, green, blue, alpha);
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        private Builder key(int index, ParameterKind kind, float time, float... values) {
            Channel channel = null;
            for (Channel each : channels) {
                if (each.index == index && each.kind == kind) {
                    channel = each;
                }
            }
            if (channel == null) {
                List<RichCurve> curves = new ArrayList<>();
                for (int i = 0; i < kind.channels(); i++) {
                    curves.add(new RichCurve());
                }
                channel = new Channel(index, kind, curves);
                channels.add(channel);
            }
            for (int i = 0; i < values.length; i++) {
                channel.channels.get(i).addKey(time, values[i]);
            }
            return this;
        }

        public CustomPrimitiveDataTrack build() {
            return new CustomPrimitiveDataTrack(component, channels, whenFinished);
        }
    }
}
