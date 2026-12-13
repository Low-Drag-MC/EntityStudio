package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.CameraCutTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FadeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LookAtTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ShakeTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of track a sequence can hold. An add-on registers its own from common setup, on both sides, and its tracks
 * are saved, sent and played beside ours.
 */
public final class SequenceTrackTypes {

    private static final Map<String, SequenceTrackType<?>> TYPES = new ConcurrentHashMap<>();

    private SequenceTrackTypes() {}

    public static <T extends SequenceTrack> SequenceTrackType<T> register(SequenceTrackType<T> type) {
        if (TYPES.putIfAbsent(type.id(), type) != null) {
            throw new IllegalStateException("a sequence track type is registered twice: " + type.id());
        }
        return type;
    }

    /** Null for an id nobody here registered. */
    @Nullable
    public static SequenceTrackType<?> byId(String id) {
        builtins();
        return TYPES.get(id);
    }

    /** Ours, named here so reading a file finds them (their classes loaded) even before any has played. */
    public static List<SequenceTrackType<?>> builtins() {
        return List.of(
                TransformTrack.TYPE,
                AnimationTrack.TYPE,
                PropertyTrack.TYPE,
                EventTrack.TYPE,
                CameraCutTrack.TYPE,
                LookAtTrack.TYPE,
                ShakeTrack.TYPE,
                FadeTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.FocusTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.ColorTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.PostEffectTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.SoundTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.MaterialParameterTrack.TYPE,
                com.lowdragmc.entitystudio.runtime.sequence.track.CustomPrimitiveDataTrack.TYPE);
    }
}
