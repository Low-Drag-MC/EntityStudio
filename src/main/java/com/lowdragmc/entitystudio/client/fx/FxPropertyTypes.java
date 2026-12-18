package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ColorPropertyType;
import com.lowdragmc.photon.client.gameobject.FXObject;
import com.lowdragmc.photon.client.gameobject.FXObjectType;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Which properties of an FX object a notify can animate, and how wide each one is — asked of Photon, never decided
 * here.
 *
 * <p>Every {@link FXObjectType#animatableProperties()} is the object's local transform plus one entry per declared
 * runtime slot, and each entry knows its channel count and how to write itself ({@link AnimatedPropertyType#apply}). A
 * drive stores that entry's {@code path()} and finds it again through here, both while authoring (over the asset,
 * before anything plays) and every tick it is pushed (over the playing object).
 *
 * <p>Colour is the one Photon does not count in channels. A {@code COLOR} slot ({@code startColor},
 * {@code colorOverLifetime.color}, a beam's colour…) is a gradient of ARGB stops on Photon's timeline, so its
 * {@code channelCount()} is 0 and its {@code apply(target, float[])} does nothing. A notify animates one as Photon's
 * own colour or gradient ({@code FxColorDrive}), sampled at the window's progress and written through
 * {@code ColorPropertyType.applyFunction}, as Photon's own gradient is. The sample has {@link #COLOR_CHANNELS}
 * channels, or {@link #HDR_COLOR_CHANNELS} for an HDR slot. Those two constants are the only place that number is written down, for
 * the producer ({@code FxColorDrive}) and the door ({@code PhotonFxInstance.drive}) both.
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

    private FxPropertyTypes() {}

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
     * The property's authored value, one float per channel — what a freshly bound drive holds flat, so adding a row
     * changes nothing until the author moves a key. Null for no such property.
     *
     * <p>Read off the asset, which is all an editor row has: for a transform where the FX's author placed the object,
     * for a slot the authored config value (a function slot's value at its own {@code t=0}). It is what Photon seeds a
     * new timeline property from too.
     *
     * <p>Null for a colour, whose authored value is a Photon function rather than numbers: a colour drive seeds itself
     * from {@code ColorPropertyType.captureHDRColor} and holds that function.
     */
    public static float @Nullable [] capture(String fxId, String object, @Nullable String property) {
        FXObject target = authored(fxId, object);
        AnimatedPropertyType type = target == null ? null : find(target.getFXObjectType(), property);
        return type == null || type instanceof ColorPropertyType ? null : type.capture(target);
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
     * The object as the FX asset holds it — the author's own objects only, the rule the animation system follows when
     * it is playing too ({@code PhotonFxInstance.object}).
     */
    @Nullable
    public static FXObject authored(String fxId, @Nullable String object) {
        FX fx = FxPickers.fxOf(fxId);
        if (fx == null || object == null || object.isEmpty()) {
            return null;
        }
        for (IFXObject candidate : fx.getFxData().objects()) {
            if (object.equals(candidate.getName()) && candidate instanceof FXObject fxObject) {
                return fxObject;
            }
        }
        return null;
    }
}
