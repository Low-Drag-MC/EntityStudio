package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** What a track plays with: its playback, and its binding if it has one. */
public final class TrackContext {

    private final SequencePlayer player;

    @Nullable
    private final SequenceBinding binding;

    /** The frame last followed, kept while what is followed is not here, and the section it was followed in. */
    @Nullable
    private SequenceOrigin followed;

    @Nullable
    private AttachTrack.Section followedIn;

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

    /** Null for a track of the sequence itself, or a slot not filled on this side. */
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
     * What the binding's keys are measured from outside an attach section: an origin of its own (given by its playback,
     * or where it stood as that began), else the playback's ({@link SequencePlayer#originOf}).
     */
    public SequenceOrigin bindingOrigin() {
        return binding == null ? player.origin() : player.originOf(binding.id());
    }

    /** The moment a track looks its sections up at ({@link Sequence#within}). */
    public float within(float time) {
        return player.sequence().within(time);
    }

    /**
     * What a binding's transform keys are measured from at one moment.
     *
     * @param from      where the sequence is laid out, or what the binding follows
     * @param following inside a section of its attach track, measured from what that names
     * @param turned    and turning with it
     * @param awaited   inside a section whose object has not been here yet: there is nowhere to measure from, and the
     *                  binding is left where it is
     */
    public record Frame(SequenceOrigin from, boolean following, boolean turned, boolean awaited) {}

    /**
     * What the binding's transform keys are measured from at {@code time}: its origin ({@link #bindingOrigin}), or inside
     * a section of its attach track what it follows, as that stands this moment (placed first: a follower is played
     * after what it follows). Following the place only, the axes stay its origin's.
     *
     * <p>With what it follows gone since, where that last was: one frame measured from the origin instead would be a
     * jump across the level and back. One that has never been here ({@link Frame#awaited}) is not measured from the
     * origin either: keys meant as an offset from a body would put the binding that far from the origin.
     */
    public Frame frameAt(float time) {
        AttachTrack.Section section = binding == null ? null : AttachTrack.followedAt(player.sequence(), binding, time);
        SequenceOrigin own = bindingOrigin();
        if (section == null) {
            followed = null;
            followedIn = null;
            return new Frame(own, false, false, false);
        }
        if (!section.equals(followedIn)) {
            // another section, of something else: where the last one's stood is not where this one's does
            followed = null;
            followedIn = section;
        }
        SequenceTarget target = player.target(section.target());
        SequenceOrigin frame = target == null ? null : target.frame(section.object(), partialTicks());
        if (frame == null) {
            boolean known = followed != null;
            return new Frame(known ? followed : own, known, known && section.followRotation(), !known);
        }
        if (!section.followRotation()) {
            frame = new SequenceOrigin(frame.position(), own.rotation());
        }
        followed = frame;
        return new Frame(frame, true, section.followRotation(), false);
    }

    /**
     * How far into its tick the frame being evaluated is, on a client; 1 on a server. For a track that reads where
     * something is drawn (a look-at), so that what it writes agrees with the frame.
     */
    public float partialTicks() {
        return player.isClient() ? FrameTime.partialTicks() : 1f;
    }

    public boolean isViewer() {
        return player.isViewer();
    }

    /**
     * Whether a track that says {@code whenFinished} puts back what it wrote. In an editor's preview always: it is
     * played anew on the same bodies at every change of the sequence, and a track taken out must leave nothing on them.
     */
    public boolean restores(SequenceTrack.WhenFinished whenFinished) {
        return whenFinished == SequenceTrack.WhenFinished.RESTORE || player.isPreview();
    }

    /** To the playback's listeners and to the binding's own scripts. */
    public void fire(String name, CompoundTag payload) {
        fire(name, payload, Map.of());
    }

    /**
     * On the server: hears the client steering this context's object claim one of its animations
     * ({@link SequencePayloads.Claim}), until {@link #dropClaims}.
     */
    public void onClaim(Consumer<SequencePayloads.Claim> claimant) {
        if (binding != null) {
            player.claimant(binding.id(), claimant, true);
        }
    }

    public void dropClaims(Consumer<SequencePayloads.Claim> claimant) {
        if (binding != null) {
            player.claimant(binding.id(), claimant, false);
        }
    }

    /**
     * On the client steering this context's object: tells the server it plays an animation section under a key, from
     * {@code position} seconds into it.
     */
    public void claim(int track, int section, int key, float position) {
        if (binding != null && isClient()) {
            PacketDistributor.sendToServer(
                    new SequencePayloads.Claim(player.id(), binding.id(), track, section, key, position));
        }
    }

    /** Whether the sequence puts this context's object somewhere: keys where it stands, or has it follow another. */
    public boolean placesBody() {
        return binding != null && SequenceHold.places(binding);
    }

    /**
     * The same, with the objects a script event's body parameters take, by parameter name
     * ({@link com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack.Key#objects}).
     */
    public void fire(String name, CompoundTag payload, Map<String, UUID> objects) {
        player.fire(name, binding, payload, objects);
    }
}
