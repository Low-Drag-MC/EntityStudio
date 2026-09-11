package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One property of one FX object, animated over a notify window</b> (doc 27 §10): the author picks
 * an object of the FX, picks one of its properties, and says what the value does over the window's
 * {@code 0..1}. Every tick the window is open, each drive is sampled at the window's progress and
 * written to the property.
 *
 * <p>This is the shape Photon's own timeline already animates FX objects with — a target object, a
 * named property, a value over time — brought to where the FX is <i>fired</i> from, so the envelope
 * belongs to the swing rather than to the FX asset (the same FX in two montages wants two envelopes,
 * and a window's length is not the asset's).
 *
 * <h2>Two kinds, because a colour is not a number</h2>
 *
 * <p>{@link FxPropertyDrive} animates numbers — a scalar slot, a vector, the object's transform — as
 * <b>keyframed curves</b> on the timeline, beside the rest of the animation's keys.
 *
 * <p>{@link FxColorDrive} animates a colour as <b>Photon's own colour or gradient</b>, authored with
 * Photon's own control. ⚠️ It used to be four curves, one per channel, and the author threw that out:
 * <i>"curve 设置颜色太反直觉了吧。你不能都直接复用 photon 的组件吗？"</i> — and they were right. A
 * gradient <b>is</b> a function of {@code 0..1} ({@code Gradient.get(t)}), which is exactly the
 * window's progress, so the reuse is total: no channels, no conversion, the same widget an FX author
 * already edits {@code startColor} with.
 *
 * <h2>What replaced what</h2>
 *
 * <p>Together they took the place of two things copied from Unreal's Niagara notify, both of which
 * the author threw out for the same reason — they could only carry a <b>float through a middleman</b>:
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
 */
public interface FxDrive {

    /** The name the author gave the object in the FX editor. */
    String object();

    /**
     * Photon's own property identity: {@code "transform.position"} / {@code "transform.rotation"}
     * (degrees) / {@code "transform.scale"}, or {@code "config." + } the runtime slot's dotted key.
     */
    String property();

    /** Whether this row names something to drive at all; an unfinished row is skipped, not guessed at. */
    boolean isComplete();

    /**
     * How many cells of {@code out} {@link #push} needs — a property's channel count, and for a
     * colour the four or five a colour takes ({@code r, g, b, a} and an HDR one's intensity).
     */
    int channelCount();

    /**
     * Writes the property on {@code fx} as of {@code progress} through the window, sampling into
     * {@code out}.
     *
     * @param out shared with the other drives of the same window, so a drive reads back only the
     *            cells it filled; see {@link FxPropertyDrive#push}
     * @return false when nothing was written — an unfinished row, or one whose FX has no such object
     *         or property
     */
    boolean push(FxHandle fx, float progress, float[] out);

    /** The same animation, aimed at another object or property. */
    FxDrive retargeted(String object, String property);

    CompoundTag save();

    /** What {@link #save} writes to say which kind of drive a tag is. */
    String KIND = "kind";
    String COLOR_KIND = "color";

    /**
     * ⚠️ The colour branch is the only thing here that names a Photon type, and it is reached only
     * by a tag that says {@code color}: {@link FxColorDrive} holds a {@code NumberFunction}, whose
     * static initialiser builds a codec from a Minecraft registry and throws outside a running game.
     * Everything else — and every headless test — stays on the curve side.
     */
    static FxDrive load(CompoundTag tag) {
        return COLOR_KIND.equals(tag.getString(KIND))
                ? FxColorDrive.load(tag) : FxPropertyDrive.load(tag);
    }

    static ListTag saveAll(List<FxDrive> drives) {
        ListTag list = new ListTag();
        for (FxDrive drive : drives) {
            list.add(drive.save());
        }
        return list;
    }

    static List<FxDrive> loadAll(ListTag list) {
        List<FxDrive> drives = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            drives.add(load(list.getCompound(i)));
        }
        return drives;
    }
}
