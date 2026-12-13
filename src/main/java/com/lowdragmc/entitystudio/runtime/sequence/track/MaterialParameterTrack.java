package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceRestores;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import com.lowdragmc.entitystudio.runtime.sequence.TrackContext;
import com.lowdragmc.entitystudio.runtime.sequence.TrackRuntime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Material parameters of one of a binding's mesh renderers, keyed: a glow rising, a dissolve sweeping across, a tint
 * draining away. On every material the renderer draws with, or on one slot's; each parameter a number, a vector or a
 * colour, by its name in the shader.
 *
 * <p>Played by each client for itself: what it writes is the renderer's to draw, neither saved nor sent
 * ({@link MeshRendererBase#setMaterialParameterValue}). A parameter read from custom primitive data is keyed on a
 * {@link CustomPrimitiveDataTrack}: written here it draws nothing.
 *
 * @param component  which of the binding's components: a mesh renderer
 * @param slot       one material slot of its mesh — the slot's material and the overlays over its sections — or
 *                   {@link MeshRendererBase#ALL_SLOTS}
 * @param parameters each keyed parameter once
 * @implNote Unreal's component material track ({@code UMovieSceneComponentMaterialTrack}): one slot's material,
 *     scalar and colour parameters, put back when it finishes. Its sections and blending are not here (ours have one
 *     implied section, see {@link SequenceTrack}), nor its overlay targets: an overlay is keyed with the slot it is
 *     drawn over. Every material at once is ours, as {@code SetScalarParameterValueOnMaterials} reaches them.
 */
public record MaterialParameterTrack(
        ComponentPath component, int slot, List<Parameter> parameters, WhenFinished whenFinished)
        implements SequenceTrack {

    public static final SequenceTrackType<MaterialParameterTrack> TYPE =
            SequenceTrackTypes.register(new SequenceTrackType<>(
                            "es:material_parameter",
                            MaterialParameterTrack.class,
                            MaterialParameterTrack::write,
                            MaterialParameterTrack::read)
                    .playedBy(Runtime::start));

    /**
     * @param name     as the shader names it
     * @param channels one curve per number of {@code kind}, in order: x y z, or red green blue alpha
     */
    public record Parameter(String name, ParameterKind kind, List<RichCurve> channels) {

        public Parameter {
            channels = kind.fit(channels);
        }

        /** Whether anything is keyed on it. */
        public boolean keyed() {
            for (RichCurve channel : channels) {
                if (!channel.isEmpty()) {
                    return true;
                }
            }
            return false;
        }
    }

    public MaterialParameterTrack {
        slot = Math.max(slot, MeshRendererBase.ALL_SLOTS);
        parameters = List.copyOf(parameters);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    private static CompoundTag write(MaterialParameterTrack track) {
        CompoundTag tag = new CompoundTag();
        track.component.write(tag);
        if (track.slot != MeshRendererBase.ALL_SLOTS) {
            tag.putInt("slot", track.slot);
        }
        ListTag parameters = new ListTag();
        for (Parameter parameter : track.parameters) {
            CompoundTag saved = new CompoundTag();
            saved.putString("name", parameter.name);
            saved.putString("kind", parameter.kind.id());
            putChannels(saved, parameter.channels);
            parameters.add(saved);
        }
        tag.put("parameters", parameters);
        if (track.whenFinished != WhenFinished.RESTORE) {
            tag.putString("whenFinished", track.whenFinished.name());
        }
        return tag;
    }

    private static MaterialParameterTrack read(CompoundTag tag) {
        List<Parameter> parameters = new ArrayList<>();
        for (Tag each : tag.getList("parameters", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) each;
            ParameterKind kind = ParameterKind.byId(saved.getString("kind"));
            parameters.add(new Parameter(saved.getString("name"), kind, getChannels(saved, kind)));
        }
        return new MaterialParameterTrack(
                ComponentPath.read(tag),
                tag.contains("slot") ? tag.getInt("slot") : MeshRendererBase.ALL_SLOTS,
                parameters,
                "KEEP".equals(tag.getString("whenFinished")) ? WhenFinished.KEEP : WhenFinished.RESTORE);
    }

    static void putChannels(CompoundTag tag, List<RichCurve> channels) {
        for (int i = 0; i < channels.size(); i++) {
            TransformTrack.putCurve(tag, "c" + i, channels.get(i));
        }
    }

    static List<RichCurve> getChannels(CompoundTag tag, ParameterKind kind) {
        List<RichCurve> channels = new ArrayList<>();
        for (int i = 0; i < kind.channels(); i++) {
            channels.add(TransformTrack.getCurve(tag, "c" + i));
        }
        return channels;
    }

    /** The mesh renderer {@code path} names on the binding, or null: none there, or not a renderer. */
    @Nullable
    static MeshRendererBase renderer(TrackContext context, ComponentPath path, String track) {
        SequenceTarget target = context.target();
        ESComponent component = target == null ? null : target.component(path);
        if (component != null && !(component instanceof MeshRendererBase)) {
            WarnOnce.warn(
                    "sequence-" + track + ":" + path.kind(),
                    "a sequence keys {} on a '{}' component, which is not a mesh renderer",
                    track,
                    path.kind());
        }
        return component instanceof MeshRendererBase renderer ? renderer : null;
    }

    /** What a restore puts back: the value set before, or none (each material's own). */
    private record Before(@Nullable float[] values) {}

    private static final class Runtime implements TrackRuntime {

        private final MaterialParameterTrack track;
        private final TrackContext context;
        private final List<Parameter> keyed;

        /** Per keyed parameter, what it is written as: one number, or four (a vector's last 1). */
        private final float[][] values;

        /** The renderer written, whose values are put back. */
        @Nullable
        private MeshRendererBase written;

        private Runtime(MaterialParameterTrack track, TrackContext context, List<Parameter> keyed) {
            this.track = track;
            this.context = context;
            this.keyed = keyed;
            this.values = new float[keyed.size()][];
            for (int i = 0; i < keyed.size(); i++) {
                values[i] = new float[keyed.get(i).kind == ParameterKind.SCALAR ? 1 : 4];
                Arrays.fill(values[i], 1f);
            }
        }

        @Nullable
        static TrackRuntime start(MaterialParameterTrack track, TrackContext context) {
            // the values are a client's to draw: a server has nothing to write. A material takes no two-number vector
            List<Parameter> keyed = track.parameters.stream()
                    .filter(parameter -> parameter.keyed() && parameter.kind != ParameterKind.VECTOR2)
                    .toList();
            return context.isClient() && context.target() != null && !keyed.isEmpty()
                    ? new Runtime(track, context, keyed)
                    : null;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            MeshRendererBase renderer = renderer(context, track.component, "material parameters");
            if (renderer == null) {
                return;
            }
            if (renderer != written) {
                // another body filled the slot: the one before gets its values back
                restore();
                written = renderer;
                if (track.whenFinished == WhenFinished.RESTORE) {
                    for (Parameter parameter : keyed) {
                        boolean scalar = parameter.kind == ParameterKind.SCALAR;
                        SequenceRestores.capture(
                                renderer,
                                restoreKey(parameter),
                                () -> new Before(
                                        renderer.getMaterialParameterValue(track.slot, parameter.name, scalar)));
                    }
                }
            }
            for (int i = 0; i < keyed.size(); i++) {
                Parameter parameter = keyed.get(i);
                // a vector's fourth stays the 1 it was made with
                parameter.kind.eval(parameter.channels, time, values[i]);
                renderer.setMaterialParameterValue(track.slot, parameter.name, values[i]);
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
            for (Parameter parameter : keyed) {
                // what was there before any playback wrote it, once the last of them is over (SequenceRestores)
                Before before = SequenceRestores.release(renderer, restoreKey(parameter));
                if (before == null) {
                    continue;
                }
                boolean scalar = parameter.kind == ParameterKind.SCALAR;
                if (before.values == null) {
                    renderer.clearMaterialParameterValue(track.slot, parameter.name, scalar);
                } else {
                    renderer.setMaterialParameterValue(track.slot, parameter.name, before.values);
                }
            }
        }

        private String restoreKey(Parameter parameter) {
            return "material:" + track.slot + ":" + (parameter.kind == ParameterKind.SCALAR ? "scalar:" : "vector:")
                    + parameter.name;
        }
    }

    public static final class Builder {

        private final ComponentPath component;
        private int slot = MeshRendererBase.ALL_SLOTS;
        private final List<Parameter> parameters = new ArrayList<>();
        private WhenFinished whenFinished = WhenFinished.RESTORE;

        public Builder(ComponentPath component) {
            this.component = component;
        }

        /** On one slot's materials alone, rather than every material the renderer draws with. */
        public Builder slot(int slot) {
            this.slot = slot;
            return this;
        }

        public Builder scalar(String name, float time, float value) {
            return key(name, ParameterKind.SCALAR, time, value);
        }

        public Builder vector(String name, float time, float x, float y, float z) {
            return key(name, ParameterKind.VECTOR3, time, x, y, z);
        }

        /** Red, green, blue and alpha; past 1 brighter than white. */
        public Builder color(String name, float time, float red, float green, float blue, float alpha) {
            return key(name, ParameterKind.COLOR, time, red, green, blue, alpha);
        }

        public Builder whenFinished(WhenFinished whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        private Builder key(String name, ParameterKind kind, float time, float... values) {
            Parameter parameter = null;
            for (Parameter each : parameters) {
                if (each.name.equals(name) && each.kind == kind) {
                    parameter = each;
                }
            }
            if (parameter == null) {
                List<RichCurve> channels = new ArrayList<>();
                for (int i = 0; i < kind.channels(); i++) {
                    channels.add(new RichCurve());
                }
                parameter = new Parameter(name, kind, channels);
                parameters.add(parameter);
            }
            for (int i = 0; i < values.length; i++) {
                parameter.channels.get(i).addKey(time, values[i]);
            }
            return this;
        }

        public MaterialParameterTrack build() {
            return new MaterialParameterTrack(component, slot, parameters, whenFinished);
        }
    }
}
