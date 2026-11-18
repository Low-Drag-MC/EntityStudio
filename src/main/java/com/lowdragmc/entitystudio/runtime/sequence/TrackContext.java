package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** What a track is handed to play with: the playback it is part of, and the binding it belongs to, if any. */
public final class TrackContext {

    private final SequencePlayer player;

    @Nullable
    private final SequenceBinding binding;

    TrackContext(SequencePlayer player, @Nullable SequenceBinding binding) {
        this.player = player;
        this.binding = binding;
    }

    public SequencePlayer player() {
        return player;
    }

    public Level level() {
        return player.level();
    }

    public boolean isClient() {
        return player.isClient();
    }

    /** The slot the track belongs to; null for a track of the sequence itself. */
    @Nullable
    public SequenceBinding binding() {
        return binding;
    }

    /** Who that slot stands for in this playback; null for a slot nobody filled, or filled on the other side only. */
    @Nullable
    public SequenceTarget target() {
        return binding == null ? null : player.target(binding.id());
    }

    /** Who another slot stands for: a camera cut's shot names one. */
    @Nullable
    public SequenceTarget target(UUID bindingId) {
        return player.target(bindingId);
    }

    public SequenceOrigin origin() {
        return player.origin();
    }

    /**
     * How far into its tick the frame being evaluated is, on a client; 1 on a server. For a track that reads where
     * something is drawn (a look-at), so that what it writes agrees with the frame.
     */
    public float partialTicks() {
        return player.isClient() ? FrameTime.partialTicks() : 1f;
    }

    /** On a client: whether the camera of this playback is this player's to look through. */
    public boolean isViewer() {
        return player.isViewer();
    }

    /** Says {@code name} to whoever listens to the playback. */
    public void fire(String name, CompoundTag payload) {
        player.fire(name, binding, payload);
    }
}
