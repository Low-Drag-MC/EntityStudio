package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The sequence editor's preview: the game itself. Switched on, the sequence being edited is played by the server in
 * front of the player ({@link SequencePreviews}) and steered from the timeline — held where the playhead is, dragged
 * with it, played by the transport, and sent again whenever it has been changed. So what is looked at while editing is
 * the real camera on the real level, with the editor in its own window beside it.
 *
 * <p>Nothing is predicted here: the playhead while playing is where this client's copy of the playback is, which is
 * what is on the screen.
 *
 * <p>One at a time. The server shows a player one sequence, so the tab that switches its preview on switches off
 * whichever tab had it.
 */
public final class SequenceEditorPreview implements TimelineHost.Preview {

    /** The preview that is on, of every open tab's. */
    @Nullable
    private static SequenceEditorPreview active;

    /** What numbers this client's askings: each is answered by its number. */
    private static int requests;

    /** A changed sequence is sent again no sooner than this many ticks after the last: a drag is many changes. */
    private static final int RESEND_TICKS = 4;

    private final SequenceEditorState state;

    private boolean on;

    /** The server would not show it: said on the toolbar until the preview is tried again. */
    private boolean refused;

    /** The document and the moment the server was last sent. */
    private int sentVersion = -1;

    private float sentPlayhead = -1f;

    /** The asking not yet answered; -1 when every one has been. */
    private int awaiting = -1;

    private int sinceSent;

    public SequenceEditorPreview(SequenceEditorState state) {
        this.state = state;
    }

    public boolean isOn() {
        return on;
    }

    /** Whether the server refused the last try: this player may not preview here, or the sequence could not be played. */
    public boolean wasRefused() {
        return refused;
    }

    /** Shows the sequence in the level, held where the playhead is; or stops showing it. */
    public void setOn(boolean value) {
        if (value == on) {
            return;
        }
        if (value) {
            if (active != null && active != this) {
                active.dropped();
            }
            active = this;
            on = true;
            refused = false;
            show(false);
        } else {
            dropped();
            PacketDistributor.sendToServer(new SequencePreviews.Close());
        }
    }

    /** Off, with nothing said to the server: another tab has taken the preview, or the server would not give one. */
    private void dropped() {
        on = false;
        state.setPlaying(false);
        awaiting = -1;
        sentVersion = -1;
        if (active == this) {
            active = null;
            SequenceEye.setSuspended(false);
        }
    }

    /**
     * Whether the preview's shots leave the player their own view: the sequence still plays in front of them, and
     * they walk about it and look at it from wherever a camera might go.
     */
    public boolean isFreeView() {
        return on && SequenceEye.isSuspended();
    }

    public void setFreeView(boolean free) {
        if (on) {
            SequenceEye.setSuspended(free);
        }
    }

    /**
     * Keys {@code slot} where this client's player is and looks, at the playhead: a camera or a light at their eyes,
     * a body at their feet, measured from where the preview is laid out. Nothing with no preview showing — there is
     * then nowhere to measure from.
     *
     * @return whether anything was keyed
     */
    public boolean keyFromView(SequenceDocument.Slot slot) {
        SequencePlayer playback = playback();
        var player = Minecraft.getInstance().player;
        if (playback == null || player == null) {
            return false;
        }
        SequenceOrigin origin = playback.origin();
        boolean eyes = slot.kind.isBuiltIn();
        Vector3f at = origin.fromLevel(eyes ? player.getEyePosition() : player.position());
        state.document.keyTransform(
                slot,
                state.playhead(),
                at.x,
                at.y,
                at.z,
                Mth.wrapDegrees(player.getYRot() - origin.yaw()),
                eyes ? player.getXRot() : 0f);
        return true;
    }

    private void show(boolean playing) {
        sentVersion = state.document.version();
        sentPlayhead = state.playhead();
        sinceSent = 0;
        awaiting = ++requests;
        PacketDistributor.sendToServer(
                new SequencePreviews.Show(awaiting, state.document.snapshot(), state.playhead(), playing));
    }

    private void steer(boolean playing) {
        sentPlayhead = state.playhead();
        PacketDistributor.sendToServer(new SequencePreviews.Steer(state.playhead(), playing));
    }

    /** This client's copy of what the server is showing; null before it is told of it, and once it is over. */
    @Nullable
    private SequencePlayer playback() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        SequencePlayer player = Sequences.byId(minecraft.level, SequencePreviews.showing());
        return player == null || player.isFinished() ? null : player;
    }

    @Override
    public void play() {
        if (!on) {
            if (active != null && active != this) {
                active.dropped();
            }
            active = this;
            on = true;
            refused = false;
        }
        // from the top, when it is sitting at its end
        if (state.playhead() >= state.document.duration() - 1e-3f) {
            state.setPlayhead(0f);
        }
        state.setPlaying(true);
        if (awaiting >= 0 || playback() == null || sentVersion != state.document.version()) {
            show(true);
        } else {
            steer(true);
        }
    }

    @Override
    public void pause() {
        if (!state.isPlaying()) {
            return;
        }
        state.setPlaying(false);
        if (!on) {
            return;
        }
        if (awaiting >= 0) {
            // asked to play and not yet answered: asked again, held
            show(false);
        } else if (playback() != null) {
            steer(false);
        }
    }

    @Override
    public void stop() {
        pause();
        state.setPlayhead(0f);
    }

    /** The document changed under the preview: sent again by {@link #tick}, which compares versions. */
    @Override
    public void refresh() {}

    /** Once a tick of the editor's interface. */
    public void tick() {
        if (!on) {
            return;
        }
        if (Minecraft.getInstance().level == null) {
            dropped();
            return;
        }
        sinceSent++;
        if (awaiting >= 0) {
            if (SequencePreviews.answered() != awaiting) {
                return;
            }
            awaiting = -1;
            if (SequencePreviews.showing() < 0) {
                refused = true;
                dropped();
                return;
            }
        }
        SequencePlayer playback = playback();
        boolean changed = sentVersion != state.document.version();
        if (changed && sinceSent < RESEND_TICKS) {
            // in the middle of a drag, or of typing: once it settles
            return;
        }
        if (state.isPlaying()) {
            if (changed) {
                show(true);
            } else if (playback == null) {
                // played out
                state.setPlaying(false);
                state.setPlayhead(state.document.duration());
                sentPlayhead = state.playhead();
            } else {
                state.setPlayhead(playback.time());
                sentPlayhead = state.playhead();
            }
            return;
        }
        boolean moved = Math.abs(state.playhead() - sentPlayhead) > 1e-4f;
        if (changed || playback == null && moved) {
            show(false);
        } else if (playback != null && moved) {
            steer(false);
        }
    }

    /** The tab is gone: whatever it was showing goes with it. */
    public void detach() {
        setOn(false);
    }
}
