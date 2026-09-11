package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * <b>A number animated over a notify window as keyframed curves</b> — the numeric half of
 * {@link FxDrive} (doc 27 §10): a scalar slot, a three-channel one, or the object's own transform,
 * drawn on the timeline under the notify and sampled at the window's {@code 0..1} every tick.
 *
 * <p>⚠️ <b>Our curves, Photon's appliers.</b> The channels are {@link ClipCurve} — the same float
 * curve the clip and montage timelines already edit — and the typed write is Photon's own
 * ({@code AnimatedPropertyType.apply}, reached through {@link FxHandle#drive}), so a
 * {@code NUMBER_FUNCTION} slot receives a {@code NumberFunction} and an {@code INT} slot an
 * {@code Integer} without this class knowing any of it. Photon's {@code NumberFunction} cannot be
 * loaded headless at all (its static init wants a Minecraft registry), so a data model built on it
 * would take every JUnit test of this sampling down with it — which is also why a <b>colour</b>,
 * which is a Photon function and nothing else, is a different class ({@link FxColorDrive}).
 *
 * @param object   the name the author gave the object in the FX editor
 * @param property Photon's own property identity — see {@link FxDrive#property()}
 * @param channels one curve per component, authored over the window's {@code 0..1}
 */
public record FxPropertyDrive(String object, String property, ClipCurve[] channels) implements FxDrive {

    public FxPropertyDrive {
        object = object == null ? "" : object;
        property = property == null ? "" : property;
        channels = channels == null ? new ClipCurve[0] : channels.clone();
    }

    /**
     * A drive holding {@code values} flat — one curve per value, one key each.
     *
     * <p>What a freshly bound row starts as, seeded from the <b>FX's own authored value</b>
     * ({@code AnimatedPropertyType.capture}), so adding a row changes nothing on screen until the
     * author moves a key. It is also what Photon's timeline does when a property is added to a track.
     */
    public static FxPropertyDrive seeded(String object, String property, float[] values, Interpolation interp) {
        ClipCurve[] channels = new ClipCurve[values == null ? 0 : values.length];
        for (int i = 0; i < channels.length; i++) {
            channels[i] = constant(values[i], interp);
        }
        return new FxPropertyDrive(object, property, channels);
    }

    /** One key at the window's start: a constant, and the shape a curve grows from. */
    public static ClipCurve constant(float value, Interpolation interp) {
        return new ClipCurve("", interp, new float[]{0f}, new float[]{value});
    }

    /**
     * ⚠️ A clone: a record hands out its array component by reference, and these curves are the
     * saved state of a notify every body playing the clip shares.
     */
    @Override
    public ClipCurve[] channels() {
        return channels.clone();
    }

    @Override
    public int channelCount() {
        return channels.length;
    }

    public ClipCurve channel(int index) {
        return channels[index];
    }

    /**
     * The same curves, aimed at another object or property — what a picker does when the target
     * moves but the envelope still means the same thing (both are three channels, say).
     */
    @Override
    public FxPropertyDrive retargeted(String object, String property) {
        return new FxPropertyDrive(object, property, channels);
    }

    /** The same drive with one channel replaced — the records are immutable, the editor swaps them. */
    public FxPropertyDrive withChannel(int index, ClipCurve curve) {
        ClipCurve[] copy = channels.clone();
        copy[index] = curve;
        return new FxPropertyDrive(object, property, copy);
    }

    @Override
    public boolean isComplete() {
        return !object.isEmpty() && !property.isEmpty() && channels.length > 0;
    }

    /** Whether this drives a transform component rather than a runtime slot. */
    public boolean isTransform() {
        return FxProperties.isTransform(property);
    }

    /** The slot path behind a {@code config.} property, or {@code ""} for a transform one. */
    public String slotPath() {
        return FxProperties.slotPath(property);
    }

    /**
     * Samples every channel at {@code progress} into the first {@link #channelCount()} cells of
     * {@code out}.
     *
     * <p>{@code progress} is the window's own {@code 0..1} — 0 when it opens, 1 when it closes — and
     * a curve holds its end keys outside its key range ({@code CurveSampling}), so a curve authored
     * over part of the window simply holds before and after.
     *
     * @return {@code out}, for chaining into a write
     */
    public float[] sample(float progress, float[] out) {
        for (int i = 0; i < channels.length && i < out.length; i++) {
            channels[i].sample(progress, 0, scratch);
            out[i] = scratch[0];
        }
        return out;
    }

    /** One shared cell: sampling is synchronous and a drive is only ever read on the client thread. */
    private static final float[] scratch = new float[1];

    /**
     * Drives the property on {@code fx} at {@code progress}. False when nothing was written: an
     * incomplete row, or one whose FX has no such object or property — or has one of another width,
     * because an FX can be re-authored under a notify that names it.
     *
     * <p>⚠️ {@code out} may be longer than this drive and is shared with the other drives of the
     * window, so how many of its cells are this property's is passed along rather than implied. The
     * cell a one-channel drive leaves untouched holds <b>another drive's</b> last value, and a
     * three-channel property handed that would follow a curve on x and something unrelated on y.
     */
    @Override
    public boolean push(FxHandle fx, float progress, float[] out) {
        return isComplete() && out.length >= channels.length
                && fx.drive(object, property, sample(progress, out), channels.length);
    }

    // ---- the file

    @Override
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("object", object);
        tag.putString("property", property);
        ListTag list = new ListTag();
        for (ClipCurve curve : channels) {
            list.add(ClipCodec.writeCurve(curve));
        }
        tag.put("channels", list);
        return tag;
    }

    public static FxPropertyDrive load(CompoundTag tag) {
        ListTag list = tag.getList("channels", Tag.TAG_COMPOUND);
        ClipCurve[] channels = new ClipCurve[list.size()];
        for (int i = 0; i < list.size(); i++) {
            channels[i] = ClipCodec.readCurve(list.getCompound(i));
        }
        return new FxPropertyDrive(tag.getString("object"), tag.getString("property"), channels);
    }

}
