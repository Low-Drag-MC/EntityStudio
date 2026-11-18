package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackType;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrackTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Which of the sequence's cameras the playback's viewers look through, and when. Outside every shot, and when the
 * playback ends, they look through what they looked through before.
 *
 * <p>Played by a client and only for a viewer ({@code SequencePlayback.viewers}): everyone else near sees the same
 * bodies move from wherever they stand.
 *
 * @implNote Unreal's camera cut track, which sets the view target of the local player. A cut here is a cut: blending
 *     between shots and back to the game's camera is not done yet (doc 69 §5.2).
 */
public record CameraCutTrack(List<Shot> shots) implements SequenceTrack {

    /**
     * @param camera the binding looked through: one with a camera on it
     * @param start  seconds into the sequence
     * @param end    seconds into the sequence
     */
    public record Shot(UUID camera, float start, float end) {}

    /** Played by a client alone: what plays it is set from the client's setup. */
    public static final SequenceTrackType<CameraCutTrack> TYPE = SequenceTrackTypes.register(new SequenceTrackType<>(
            "es:camera_cut", CameraCutTrack.class, CameraCutTrack::write, CameraCutTrack::read));

    public CameraCutTrack {
        List<Shot> sorted = new ArrayList<>(shots);
        sorted.sort(Comparator.comparingDouble(Shot::start));
        shots = List.copyOf(sorted);
    }

    @Override
    public SequenceTrackType<?> type() {
        return TYPE;
    }

    /** The shot showing at {@code time}: the latest that has started and not ended. */
    @Nullable
    public Shot shotAt(float time) {
        Shot found = null;
        for (Shot shot : shots) {
            if (shot.start <= time && time < shot.end) {
                found = shot;
            }
        }
        return found;
    }

    private static CompoundTag write(CameraCutTrack track) {
        CompoundTag tag = new CompoundTag();
        ListTag shots = new ListTag();
        for (Shot shot : track.shots) {
            CompoundTag each = new CompoundTag();
            each.putUUID("camera", shot.camera);
            each.putFloat("start", shot.start);
            each.putFloat("end", shot.end);
            shots.add(each);
        }
        tag.put("shots", shots);
        return tag;
    }

    private static CameraCutTrack read(CompoundTag tag) {
        List<Shot> shots = new ArrayList<>();
        ListTag list = tag.getList("shots", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            if (each.hasUUID("camera")) {
                shots.add(new Shot(each.getUUID("camera"), each.getFloat("start"), each.getFloat("end")));
            }
        }
        return new CameraCutTrack(shots);
    }

    /** Shots written out in code. */
    public static final class Builder {

        private final List<Shot> shots = new ArrayList<>();

        /** Looks through the binding named {@code camera} from {@code start} to {@code end}. */
        public Builder shot(String camera, float start, float end) {
            shots.add(new Shot(SequenceBinding.idOf(camera), start, end));
            return this;
        }

        public CameraCutTrack build() {
            return new CameraCutTrack(shots);
        }
    }
}
