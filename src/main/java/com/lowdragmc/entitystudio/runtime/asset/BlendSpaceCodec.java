package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** NBT codec for {@link BlendSpace} assets ({@code .es_blendspace}), mirroring {@code ClipCodec}. */
public final class BlendSpaceCodec {

    private BlendSpaceCodec() {
    }

    public static CompoundTag write(BlendSpace space) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", space.name());
        // no "previewSource": a file from before the editor sidecar carries one, and the editor
        // reads it once for migration (PreviewSubjects.legacySourceOf); the runtime never did
        tag.put("axisX", writeAxis(space.axisX()));
        if (space.axisY() != null) {
            // absent = a 1D blend space; there is no separate dimension flag to fall out of sync
            tag.put("axisY", writeAxis(space.axisY()));
        }
        ListTag samples = new ListTag();
        for (int i = 0; i < space.sampleCount(); i++) {
            BlendSpace.Sample sample = space.sample(i);
            CompoundTag sampleTag = new CompoundTag();
            sampleTag.putString("clip", sample.clipName());
            sampleTag.putFloat("x", sample.x());
            sampleTag.putFloat("y", sample.y());
            samples.add(sampleTag);
        }
        tag.put("samples", samples);
        return tag;
    }

    public static BlendSpace read(CompoundTag tag) {
        BlendSpace.Axis axisX = tag.contains("axisX", Tag.TAG_COMPOUND)
                ? readAxis(tag.getCompound("axisX")) : new BlendSpace.Axis("X", 0f, 1f);
        BlendSpace.Axis axisY = tag.contains("axisY", Tag.TAG_COMPOUND)
                ? readAxis(tag.getCompound("axisY")) : null;
        List<BlendSpace.Sample> samples = new ArrayList<>();
        ListTag samplesTag = tag.getList("samples", Tag.TAG_COMPOUND);
        for (int i = 0; i < samplesTag.size(); i++) {
            CompoundTag sampleTag = samplesTag.getCompound(i);
            samples.add(new BlendSpace.Sample(sampleTag.getString("clip"),
                    sampleTag.getFloat("x"), sampleTag.getFloat("y")));
        }
        return new BlendSpace(tag.getString("name"), axisX, axisY, samples);
    }

    private static CompoundTag writeAxis(BlendSpace.Axis axis) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", axis.name());
        tag.putFloat("min", axis.min());
        tag.putFloat("max", axis.max());
        tag.putInt("gridDivisions", axis.gridDivisions());
        tag.putBoolean("snapToGrid", axis.snapToGrid());
        tag.putBoolean("wrapInput", axis.wrapInput());
        BlendSpace.Smoothing smoothing = axis.smoothing();
        tag.putFloat("smoothing", smoothing.time());
        tag.putString("smoothingType", smoothing.type().name());
        tag.putFloat("dampingRatio", smoothing.dampingRatio());
        tag.putFloat("maxSpeed", smoothing.maxSpeed());
        return tag;
    }

    private static BlendSpace.Axis readAxis(CompoundTag tag) {
        float min = tag.getFloat("min");
        float max = tag.getFloat("max");
        // an empty range would throw in the Axis constructor; a corrupt asset should still open
        if (max <= min) {
            max = min + 1f;
        }
        // an asset written before grid settings existed reads as the same defaults a new axis gets
        int divisions = tag.contains("gridDivisions") ? tag.getInt("gridDivisions") : 4;
        boolean snap = !tag.contains("snapToGrid") || tag.getBoolean("snapToGrid");
        return new BlendSpace.Axis(tag.getString("name"), min, max, divisions, snap,
                tag.getBoolean("wrapInput"), readSmoothing(tag));
    }

    /**
     * ⚠️ <b>A file without {@code smoothingType} is from before smoothing had a type, and its number
     * meant something else.</b> It was the time constant of an exponential approach; Unreal's
     * Smoothing Time is that constant times e ({@code AnimInterpFilter.cpp:218} divides by e). So an
     * old 0.15 reads as an Exponential of 0.15·e ≈ 0.41 — the same response, now in Unreal's units —
     * rather than as 0.15 s of Unreal's default spring, which would quietly make every existing blend
     * space nearly three times snappier. An old 0 was no smoothing and stays none.
     */
    private static BlendSpace.Smoothing readSmoothing(CompoundTag tag) {
        float time = tag.getFloat("smoothing");
        if (!tag.contains("smoothingType", Tag.TAG_STRING)) {
            return time > 0f
                    ? BlendSpace.Smoothing.of(time * (float) Math.E, BlendSpace.SmoothingType.EXPONENTIAL)
                    : BlendSpace.Smoothing.NONE;
        }
        return new BlendSpace.Smoothing(time,
                BlendSpace.SmoothingType.parse(tag.getString("smoothingType"),
                        BlendSpace.Smoothing.NONE.type()),
                tag.contains("dampingRatio") ? tag.getFloat("dampingRatio") : BlendSpace.Smoothing.NONE.dampingRatio(),
                tag.getFloat("maxSpeed"));
    }
}
