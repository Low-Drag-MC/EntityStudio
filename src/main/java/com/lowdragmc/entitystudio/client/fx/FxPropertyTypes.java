package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.timeline.AnimatedPropertyType;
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
 * <p>⚠️ <b>One filter, applied in both places:</b> a property with no channels is not offered and
 * cannot be driven. Photon has exactly one — a {@code COLOR} slot, which is a gradient of stops
 * rather than keyframed channels and whose {@code apply(target, float[])} is an empty method. Offered,
 * it would be a row the author fills in that silently does nothing; a colour envelope wants a
 * gradient row of its own (doc 27 §10).
 *
 * @see FxProperties for how a property is spelled
 */
public final class FxPropertyTypes {

    private FxPropertyTypes() {
    }

    /** The properties of this object kind a float-channel drive can write, in Photon's own order. */
    public static List<AnimatedPropertyType> drivable(FXObjectType type) {
        List<AnimatedPropertyType> drivable = new ArrayList<>();
        for (AnimatedPropertyType candidate : type.animatableProperties()) {
            if (candidate.channelCount() > 0) {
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
            if (candidate.channelCount() > 0 && path.equals(candidate.path())) {
                return candidate;
            }
        }
        return null;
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

    /** How many curves the property takes, or 0 for one that is not there. */
    public static int channelCount(String fxId, String object, @Nullable String property) {
        AnimatedPropertyType type = of(fxId, object, property);
        return type == null ? 0 : type.channelCount();
    }

    /**
     * <b>The property's authored value</b>, one float per channel — what a freshly bound drive holds
     * flat, so adding a row changes nothing until the author moves a key. Null for no such property.
     *
     * <p>Read off the <b>asset</b>, which is the only thing an editor row has: for a transform that is
     * what the FX's author placed the object at, and for a slot the authored config value (a function
     * slot's value at its own {@code t=0}). It is what Photon seeds a new timeline property from too.
     */
    public static float @Nullable [] capture(String fxId, String object, @Nullable String property) {
        FXObject target = authored(fxId, object);
        AnimatedPropertyType type = target == null ? null : find(target.getFXObjectType(), property);
        return type == null ? null : type.capture(target);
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
