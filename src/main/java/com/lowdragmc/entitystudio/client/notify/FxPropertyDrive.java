package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One property of one FX object, animated over a notify window</b> (doc 27 §10): the author picks
 * an object of the FX, picks one of its properties, and draws the value over the window's
 * {@code 0..1}. Every tick the window is open, the curves are sampled at the window's progress and
 * the property is driven.
 *
 * <p>This is the shape Photon's own timeline already animates FX objects with — a target object, a
 * named property, one keyframed channel per component — brought to where the FX is <i>fired</i> from,
 * so the envelope belongs to the swing rather than to the FX asset (the same FX in two montages wants
 * two envelopes, and a window's length is not the asset's).
 *
 * <h2>What replaced what</h2>
 *
 * <p>It takes the place of two things copied from Unreal's Niagara notify, both of which the author
 * threw out for the same reason — they could only carry a <b>float through a middleman</b>:
 *
 * <ul>
 *   <li><b>Notify Progress</b>: Unreal can only push {@code elapsed/duration} into a Niagara
 *       <i>user parameter</i> and let the VFX artist decide inside the system what it multiplies
 *       ({@code AnimNotifyState_TimedNiagaraEffect.cpp:207-215}) — the notify cannot reach a
 *       property. We can, so progress is expressible as a two-key ramp and needs no field.</li>
 *   <li><b>Anim Curve → user parameter pairs</b> ({@code FCurveParameterPair}): the value came from a
 *       curve in <i>another asset</i>, matched by a typed-in name, invisible while editing the
 *       notify, and float only.</li>
 * </ul>
 *
 * <p>⚠️ <b>Our curves, Photon's appliers.</b> The channels are {@link ClipCurve} — the same float
 * curve the clip and montage timelines already edit — and the typed write is Photon's own
 * ({@code AnimatedPropertyType.apply}, reached through {@link FxHandle#drive}), so a
 * {@code NUMBER_FUNCTION} slot receives a {@code NumberFunction} and an {@code INT} slot an
 * {@code Integer} without this class knowing any of it. Photon's {@code NumberFunction} cannot be
 * loaded headless at all (its static init wants a Minecraft registry), so a data model built on it
 * would take every JUnit test of this sampling down with it.
 *
 * @param object   the name the author gave the object in the FX editor
 * @param property Photon's own property identity: {@code "position"} / {@code "rotation"} /
 *                 {@code "scale"}, or {@code "config." + slot path} for a runtime slot
 * @param channels one curve per component, authored over the window's {@code 0..1}
 */
public record FxPropertyDrive(String object, String property, ClipCurve[] channels) {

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
    public FxPropertyDrive retargeted(String object, String property) {
        return new FxPropertyDrive(object, property, channels);
    }

    /** The same drive with one channel replaced — the records are immutable, the editor swaps them. */
    public FxPropertyDrive withChannel(int index, ClipCurve curve) {
        ClipCurve[] copy = channels.clone();
        copy[index] = curve;
        return new FxPropertyDrive(object, property, copy);
    }

    /** Whether this row names something to drive at all; an unfinished row is skipped, not guessed at. */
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
    public boolean push(FxHandle fx, float progress, float[] out) {
        return isComplete() && out.length >= channels.length
                && fx.drive(object, property, sample(progress, out), channels.length);
    }

    // ---- the file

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

    public static ListTag saveAll(List<FxPropertyDrive> drives) {
        ListTag list = new ListTag();
        for (FxPropertyDrive drive : drives) {
            list.add(drive.save());
        }
        return list;
    }

    public static List<FxPropertyDrive> loadAll(ListTag list) {
        List<FxPropertyDrive> drives = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            drives.add(load(list.getCompound(i)));
        }
        return drives;
    }
}
