package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import org.joml.Vector3f;

/**
 * An editor preview's own wind: one steady breeze, the same everywhere, for a preview that stands in no level and so
 * has no wind sources to be blown by (doc 72 §4.8). Handed to the previewed pose source ({@code setPreviewWind}), which
 * asks it as it asks a level's sources, so what hangs off the preview — a cloth, an Anim Dynamics chain that feels the
 * wind — is blown as it would be in a level. Still air (speed 0) to start with. Not saved; allocates nothing.
 *
 * @implNote Unreal's animation editor puts a wind source in its preview scene when its Wind Strength is raised past
 *     0 ({@code AnimationEditorPreviewScene.cpp:1121-1190}, {@code SAnimationEditorViewport.cpp:2718-2742}): its speed
 *     the strength, blowing along +X until it is turned. Here the direction is a number beside the speed.
 */
public final class PreviewWind implements WindQuery {

    /** The fastest it may blow, blocks per second. */
    public static final float MAX_SPEED = 40f;

    /** Blocks per second; 0 is still air */
    private float speed;
    /** Degrees about the vertical, 0 blowing towards +Z */
    private float yaw;

    public float speed() {
        return speed;
    }

    public void setSpeed(float speed) {
        this.speed = Float.isNaN(speed) ? 0 : Math.clamp(speed, 0f, MAX_SPEED);
    }

    public float yaw() {
        return yaw;
    }

    /** Which way it blows, degrees about the vertical: 0 towards +Z, 90 towards +X. */
    public void setYaw(float degrees) {
        yaw = Float.isFinite(degrees) ? degrees : 0;
    }

    /** Its velocity, blocks per second along the level's axes. */
    public Vector3f velocity(Vector3f out) {
        double radians = Math.toRadians(yaw);
        return out.set((float) Math.sin(radians) * speed, 0, (float) Math.cos(radians) * speed);
    }

    @Override
    public void windAt(double x, double y, double z, WindSample out) {
        out.begin();
        if (speed > 0) {
            double radians = Math.toRadians(yaw);
            out.addDirectional((float) Math.sin(radians), 0, (float) Math.cos(radians), 1, speed, 0, 0);
        }
        out.finish();
    }
}
