package com.lowdragmc.entitystudio.runtime.fx;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

/**
 * Where the side's {@link FxPlayback} is kept: the client installs one at client setup, a
 * dedicated server never does. Common code asks {@link #current()} and treats null as "nothing
 * here draws".
 *
 * <p>⚠️ <b>This is process-wide, and {@code ClientNotifies.deliversHere} is per delivery</b> — they
 * are not the same shape and must not be read as one. In a single-player world the client installs
 * a playback that the integrated server's scripts then find, because there is one JVM and one
 * static field. That is exactly why {@code ClientFxPlayback} asks the <i>tree</i> which side it is
 * on before it touches Photon: the answer this class gives is "somebody here draws", not "you do".
 *
 * <p>And what a script does with FX beyond a component's own — spawning one, finding the ones a body is playing,
 * stopping them all — as static functions over whichever playback is installed, the way Unreal's
 * {@code UNiagaraFunctionLibrary} is (doc 47). Every one of them does <b>nothing on a server</b>: a script that runs
 * on both sides gets nothing back on the authority and the real thing on a client, and a server that wants an effect
 * on a body asks a client through {@code es_client_rpc}. Nothing here replicates.
 */
@ScriptClass(category = "es_fx")
public final class FxPlaybacks {

    @Nullable
    private static volatile FxPlayback current;

    private FxPlaybacks() {
    }

    @Nullable
    public static FxPlayback current() {
        return current;
    }

    public static void install(@Nullable FxPlayback playback) {
        current = playback;
    }

    // ---- from a script ----

    /**
     * Plays an FX at an object of the tree, or at a bone of the body that object is animated by — Unreal's
     * {@code SpawnSystemAttached}. Nothing on a server, which draws nothing.
     *
     * @param fx       the Photon FX, {@code namespace:path}
     * @param attachTo what to hang it from
     * @param bone     a bone of the body, by name; empty hangs it from the object itself
     * @param offset   where, from the object or the bone
     * @param rotation Euler degrees, XYZ
     * @param scale    how large
     * @param attached follow the object or the bone after spawning; off leaves it where it spawned
     * @param tag      a name to find it again by, with Get Tagged FX
     * @return the playback; nothing on a server, or when there is no such FX
     * @implNote Unreal's Blueprint attached spawn has no scale (its C++ overload does); its unattached one defaults it
     * to one ({@code SpawnSystemAtLocation}), as this does.
     */
    @Nullable
    @ScriptCallable(name = "spawnFX")
    public static FxHandle spawn(@ScriptPin(kind = "fx") String fx,
                                 @ScriptPin(defaultToSelf = true) @Nullable ESObject attachTo, String bone,
                                 Vector3f offset, Vector3f rotation,
                                 @ScriptPin(defaultValue = "1, 1, 1") Vector3f scale,
                                 @ScriptPin(defaultValue = "true") boolean attached, String tag) {
        FxPlayback playback = current;
        if (playback == null || attachTo == null || fx == null || fx.isEmpty()) {
            return null;
        }
        String named = tag == null ? "" : tag;
        return bone == null || bone.isEmpty()
                ? playback.spawnAt(attachTo, fx, attached, offset, rotation, scale, named)
                : playback.spawnAtBone(attachTo, bone, fx, attached, offset, rotation, scale, named);
    }

    /**
     * The playbacks a notify with this label started on the body and are still playing.
     *
     * @param body  an object of the body
     * @param label the notify's label — an effect notify is labelled by its effect's name
     * @return every one of them; none on a server
     */
    @ScriptCallable(name = "getNotifyFX", pure = true)
    public static List<FxHandle> ofNotify(@ScriptPin(defaultToSelf = true) @Nullable ESObject body, String label) {
        FxPlayback playback = current;
        PrefabInstance tree = body == null ? null : body.tree();
        return playback == null || tree == null || label == null ? List.of() : playback.ofNotify(tree, label);
    }

    /**
     * The playbacks Spawn FX started under this tag on the body and are still playing.
     *
     * @param body an object of the body
     * @param tag  the tag Spawn FX was given
     * @return every one of them; none on a server
     */
    @ScriptCallable(name = "getTaggedFX", pure = true)
    public static List<FxHandle> ofTag(@ScriptPin(defaultToSelf = true) @Nullable ESObject body, String tag) {
        FxPlayback playback = current;
        PrefabInstance tree = body == null ? null : body.tree();
        return playback == null || tree == null || tag == null ? List.of() : playback.ofTag(tree, tag);
    }

    /**
     * Stops every effect on the body — a notify's, a component's, a script's alike.
     *
     * @param body  an object of the body
     * @param force drop what is visible at once, rather than let what is in the air drain
     */
    @ScriptCallable(name = "stopAllFX")
    public static void stopAll(@ScriptPin(defaultToSelf = true) @Nullable ESObject body, boolean force) {
        FxPlayback playback = current;
        PrefabInstance tree = body == null ? null : body.tree();
        if (playback != null && tree != null) {
            playback.stopAll(tree, force);
        }
    }
}
