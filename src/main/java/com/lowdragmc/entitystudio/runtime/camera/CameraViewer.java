package com.lowdragmc.entitystudio.runtime.camera;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3dc;

/**
 * <b>Who is looking, and from where</b> — everything a camera rig is placed from that is not
 * authored: the eyes, the view, the perspective and the clock.
 *
 * <p>The game fills one from the body being looked through (the eyes Minecraft places, the view it
 * hands its angle event, the perspective the player picked); the editor fills one for a body standing
 * still at the prefab's origin ({@link CameraComponent#restView}). The rig is placed the same way from
 * either, which is what makes the editor's picture the game's.
 */
public final class CameraViewer {

    /** Where the eyes are, in the rig's space. */
    public double eyeX;

    public double eyeY;
    public double eyeZ;
    /** Where the view looks — the body's control rotation, measured against its up. */
    public float viewYaw;

    public float viewPitch;
    public float partialTicks = 1f;
    /** Third person: arms reach out. In first person they fold away onto their pivot. */
    public boolean detached = true;
    /** Third person from the front: arms turn round, as vanilla turns its own camera round. */
    public boolean reversed;
    /** What an arm's length is multiplied by — the body's scale, as vanilla scales its own arm. */
    public float armScale = 1f;
    /**
     * The frame the angles are measured in, when the body's up is not the level's (doc 43) — or null
     * for the level's. Positions are in the rig's space already; this turns the aim.
     */
    @Nullable
    public Quaternionfc frame;
    /**
     * <b>This is the frame being drawn</b>: lagging arms ease along by {@link #lagSeconds} and remember
     * where they got to. Anything else — the editor, a test, a body nobody is looking through — asks
     * where the rig would be and leaves it as it was.
     */
    public boolean live;
    /** Real seconds since the last live placement, to ease lagging arms by. */
    public float lagSeconds;
    /** What an arm may not reach through, or null for nothing. */
    @Nullable
    public Sweep sweep;
    /**
     * <b>Minecraft pulls a camera with no arm back itself.</b> True where {@code Camera.setup} is about
     * to (the game: its turn-round and its pull-back are left to run, so the distance event and every
     * mod listening to it still apply); false for anyone asking where such a camera ends up — the
     * editor, a test — for whom the placement does what vanilla would.
     */
    public boolean vanillaPullsBack;

    /**
     * <b>How far an arm reaches before something is in the way</b> — Unreal's sweep from the arm's
     * origin to where it wants the end ({@code SpringArmComponent.cpp:191-213}).
     */
    @FunctionalInterface
    public interface Sweep {
        /** How far along {@code from → to} is clear, from 0 to the whole length. */
        double reach(Vector3dc from, Vector3dc to);
    }

    public CameraViewer eyes(double x, double y, double z) {
        eyeX = x;
        eyeY = y;
        eyeZ = z;
        return this;
    }

    public CameraViewer view(float yaw, float pitch) {
        viewYaw = yaw;
        viewPitch = pitch;
        return this;
    }

    /** Turns a lens aimed against the body's up into the rig's space by {@link #frame}, when there is one. */
    public Quaternionf inFrame(Quaternionf lens) {
        return frame == null ? lens : lens.premul(frame);
    }
}
