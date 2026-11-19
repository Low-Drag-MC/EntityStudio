package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import java.util.IdentityHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The effects a paused preview's replay put on screen ({@link PreviewFxScrub}), held for the notify each stands for
 * until the transport plays again: a notify that fires then takes over the effect already there instead of starting
 * a second one from its first frame.
 *
 * <p>A window fires again on resume because a paused montage reports no notifies, so the dispatch ends every window
 * it was in, as Unreal's does ({@code FAnimMontageInstance::Advance} only handles events while {@code bPlaying}).
 *
 * <p>Keyed by the notify object, not its id: a montage's own notifies and its segment clips' are numbered in separate
 * documents. The document's object is the one its events carry ({@code ClipDocument.NotifyItem.toEvent}).
 */
public final class PreviewFxHandoff {

    /** A replayed effect, and how far into its window the replay brought it ({@code 0} for an instant notify). */
    record Parked(PhotonFxInstance instance, float elapsed) {}

    private final Map<PlaysPhotonFx, Parked> parked = new IdentityHashMap<>();

    void park(PlaysPhotonFx notify, PhotonFxInstance instance, float elapsed) {
        parked.put(notify, new Parked(instance, elapsed));
    }

    /** Handed over once. Dead ones too: a window whose FX already finished must not start it again. */
    @Nullable
    Parked take(PlaysPhotonFx notify) {
        return parked.remove(notify);
    }

    void clear() {
        parked.clear();
    }
}
