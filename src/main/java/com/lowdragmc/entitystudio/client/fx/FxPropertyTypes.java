package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.FXObjectType;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Which properties of an FX object a notify can animate</b>, and how wide each one is — asked of
 * Photon, never decided here.
 *
 * <p>Photon already answers "what can be animated on this kind of object": every
 * {@link FXObjectType#animatableProperties()} is the object's local transform plus one entry per
 * declared runtime slot, memoized, and each entry knows its channel count and how to write itself
 * ({@link AnimatedPropertyType#apply}). A drive stores that entry's {@code path()} and finds it again
 * through here — both while authoring (over the <i>asset</i>, before anything plays) and every tick
 * it is pushed (over the playing object).
 *
 * <p>⚠️ <b>Colour is the one Photon does not count in channels.</b> A {@code COLOR} slot
 * ({@code startColor}, {@code colorOverLifetime.color}, a beam's colour…) is a gradient of ARGB
 * stops on Photon's own timeline, so its {@code channelCount()} is 0 and its
 * {@code apply(target, float[])} is an empty method. A notify animates one as <b>curves per
 * component</b> instead — red, green, blue, alpha, and intensity where the slot is HDR — and writes
 * it through the same door Photon's own gradient uses ({@code ColorPropertyType.applyFunction}).
 * {@link #widthOf} is the one place that says how wide a property is, and everything else asks it.
 *
 * @see FxProperties for how a property is spelled
 */
public final class FxPropertyTypes {

    /** Red, green, blue, alpha — what a colour is animated as. */
    public static final int COLOR_CHANNELS = 4;
    /**
     * And its intensity, for an HDR slot: Photon keeps an HDR colour as a base colour plus a
     * multiplier, and writing an LDR colour into such a slot would quietly darken an emitter its
     * author had turned up.
     */
    public static final int HDR_COLOR_CHANNELS = 5;

    private FxPropertyTypes() {
    }

    /** The properties of this object kind a drive can write, in Photon's own order. */
    public static List<AnimatedPropertyType> drivable(FXObjectType type) {
        List<AnimatedPropertyType> drivable = new ArrayList<>();
        for (AnimatedPropertyType candidate : type.animatableProperties()) {
            if (isDrivable(candidate)) {
                drivable.add(candidate);
            }
        }
        return drivable;
    }

    /** The property of {@code type} a drive's stored path names, or null — a different FX, a renamed slot. */
    @Nullable
    public static AnimatedPropertyType find(FXObjectType type, @Nullable String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        for (AnimatedPropertyType candidate : type.animatableProperties()) {
            if (isDrivable(candidate) && path.equals(candidate.path())) {
                return candidate;
            }
        }
        return null;
    }

    /** Whether a drive can write this property at all: it has channels, or it is a colour. */
    private static boolean isDrivable(AnimatedPropertyType type) {
        return type.channelCount() > 0 || type instanceof ColorPropertyType;
    }

    /**
     * <b>How many curves a drive gives this property.</b> Photon's own channel count, except for a
     * colour, which it keyframes as a gradient and we keyframe per component — and whose width
     * depends on the slot: {@link #HDR_COLOR_CHANNELS} for an HDR one, {@link #COLOR_CHANNELS}
     * otherwise. 0 for a property this cannot drive.
     */
    public static int widthOf(@Nullable AnimatedPropertyType type, FXObject target) {
        if (type instanceof ColorPropertyType color) {
            return color.isHDR(target) ? HDR_COLOR_CHANNELS : COLOR_CHANNELS;
        }
        return type == null ? 0 : type.channelCount();
    }

    // ---- over the asset: what an editor row browses, before anything is playing

    /** The drivable property paths of {@code object} in the FX {@code fxId} names; empty for neither. */
    public static List<String> paths(String fxId, String object) {
        FXObject target = authored(fxId, object);
        if (target == null) {
            return List.of();
        }
        List<String> paths = new ArrayList<>();
        for (AnimatedPropertyType type : drivable(target.getFXObjectType())) {
            paths.add(type.path());
        }
        return paths;
    }

    /** The authored property, or null for no such FX, object or property. */
    @Nullable
    public static AnimatedPropertyType of(String fxId, String object, @Nullable String property) {
        FXObject target = authored(fxId, object);
        return target == null ? null : find(target.getFXObjectType(), property);
    }

    /**
     * <b>The property's authored value</b>, one float per channel — what a freshly bound drive holds
     * flat, so adding a row changes nothing until the author moves a key. Null for no such property.
     *
     * <p>Read off the <b>asset</b>, which is the only thing an editor row has: for a transform that is
     * what the FX's author placed the object at, and for a slot the authored config value (a function
     * slot's value at its own {@code t=0}). It is what Photon seeds a new timeline property from too.
     *
     * <p>⚠️ A colour is captured through Photon's HDR reading and split into its components, because
     * that is how a drive animates one — {@code capture} itself answers an empty array for a colour,
     * its channels being a gradient rather than curves.
     */
    public static float @Nullable [] capture(String fxId, String object, @Nullable String property) {
        FXObject target = authored(fxId, object);
        AnimatedPropertyType type = target == null ? null : find(target.getFXObjectType(), property);
        if (type == null) {
            return null;
        }
        if (type instanceof ColorPropertyType color) {
            HDRColor authored = color.captureHDRColor(target);
            return color.isHDR(target)
                    ? new float[]{authored.getR(), authored.getG(), authored.getB(), authored.getA(),
                            authored.getIntensity()}
                    : new float[]{authored.getR(), authored.getG(), authored.getB(), authored.getA()};
        }
        return type.capture(target);
    }

    /**
     * Whether the property holds its value between keys rather than sliding — Photon's
     * {@code stepped()}, true of the discrete slots (an int, a flag). What a new drive's curves start
     * as, so a "particles: 4 then 12" envelope is not 8.7 for half the window.
     */
    public static boolean stepped(String fxId, String object, @Nullable String property) {
        AnimatedPropertyType type = of(fxId, object, property);
        return type != null && type.stepped();
    }

    /**
     * The object as the FX <b>asset</b> holds it — the author's own objects only, which is also the
     * rule the animation system follows when it is playing ({@code PhotonFxInstance.object}).
     */
    @Nullable
    public static FXObject authored(String fxId, @Nullable String object) {
        FX fx = FxPickers.fxOf(fxId);
        if (fx == null || object == null || object.isEmpty()) {
            return null;
        }
        for (IFXObject candidate : fx.getFxData().objects()) {
            if (object.equals(candidate.name()) && candidate instanceof FXObject fxObject) {
                return fxObject;
            }
        }
        return null;
    }
}
