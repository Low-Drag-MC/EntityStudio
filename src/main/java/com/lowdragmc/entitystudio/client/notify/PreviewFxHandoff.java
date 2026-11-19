package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import java.util.IdentityHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The effects a paused preview's replay put on screen ({@link PreviewFxScrub}), each held for the notify it stands
 * for until the transport plays again: a notify that fires then takes over the effect already there instead of
 * starting a second one from its first frame ({@link PhotonFxNotifies#adopt}).
 *
 * <p>Why a window fires again at all: the montage preview pauses with {@code Montage_Pause}, and a paused montage
 * reports no notifies, so the dispatch ends every window it was in — as Unreal's does
 * ({@code FAnimMontageInstance::Advance} only handles events while {@code bPlaying}). Resuming begins them again. Before
 * this, each one started its FX afresh beside the replay's copy, and the author saw the effect start over. The same
 * goes for a window or an instant the playhead was dragged onto before pressing Play.
 *
 * <p>Keyed by the notify object, not its id: a montage's own notifies and its segment clips' are numbered in separate
 * documents, so one id can name two notifies. The document's object is the one its events carry
 * ({@code ClipDocument.NotifyItem.toEvent}).
 *
 * <p>Offered to the preview's notifies as a {@code NotifyEnvironment} service. Empty except between a paused replay
 * and the first frame played after it.
 */
public final class PreviewFxHandoff {

    /** A replayed effect, and how far into its window the replay brought it ({@code 0} for an instant notify). */
    record Parked(PhotonFxInstance instance, float elapsed) {}

    private final Map<PlaysPhotonFx, Parked> parked = new IdentityHashMap<>();

    void park(PlaysPhotonFx notify, PhotonFxInstance instance, float elapsed) {
        parked.put(notify, new Parked(instance, elapsed));
    }

    /**
     * The effect held for {@code notify}, handed over once. Dead ones too: a window whose FX already finished must
     * not start it again just because the transport resumed.
     */
    @Nullable
    Parked take(PlaysPhotonFx notify) {
        return parked.remove(notify);
    }

    void clear() {
        parked.clear();
    }
}
