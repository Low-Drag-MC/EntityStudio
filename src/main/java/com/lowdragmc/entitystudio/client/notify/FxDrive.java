package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * One property of one FX object, animated over a notify window (doc 27 §10): the author picks an object of the FX,
 * one of its properties, and what the value does over the window's {@code 0..1}. While the window is open, each drive
 * is sampled at the window's progress and written to the property.
 *
 * <p>The shape Photon's own timeline animates FX objects with — a target object, a named property, a value over time —
 * brought to where the FX is fired from, so the envelope belongs to the swing rather than the FX asset (the same FX in
 * two montages wants two envelopes, and a window's length is not the asset's).
 *
 * <p>Two kinds, because a colour is not a number: {@link FxPropertyDrive} animates numbers (a scalar slot, a vector,
 * the object's transform) as keyframed curves on the timeline; {@link FxColorDrive} animates a colour as Photon's own
 * colour or gradient, with Photon's own control (the owner's ruling, see there).
 *
 * <p>Together they replaced two things copied from Unreal's Niagara notify, which the owner threw out because both
 * carry only a float through a middleman:
 *
 * <ul>
 *   <li>Notify Progress: Unreal can only push {@code elapsed/duration} into a Niagara user parameter and let the VFX
 *       artist decide inside the system what it multiplies
 *       ({@code UAnimNotifyState_TimedNiagaraEffectAdvanced::NotifyTick}); the notify cannot reach a property. We
 *       can, so progress is a two-key ramp and needs no field.
 *   <li>Anim Curve → user parameter pairs ({@code FCurveParameterPair}): the value came from a curve in another asset,
 *       matched by a typed-in name, invisible while editing the notify, and float only.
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
     * The colour branch is the only thing here that names a Photon type, reached only by a tag that says
     * {@code color}: {@link FxColorDrive} holds a {@code NumberFunction}, whose static initialiser builds a codec from
     * a Minecraft registry and throws outside a running game. Everything else, and every headless test, stays on the
     * curve side.
     */
    static FxDrive load(CompoundTag tag) {
        return COLOR_KIND.equals(tag.getString(KIND)) ? FxColorDrive.load(tag) : FxPropertyDrive.load(tag);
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
