package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffectExecutor;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Plays a Photon FX at a bone — the {@code SocketName} of Unreal's particle notifies — with an
 * offset, a rotation and a scale in the bone's frame, and follows the bone every frame while
 * {@code attached}.
 *
 * <p>Photon's {@code EntityEffectExecutor} is welded to an entity's eye position; this one asks a
 * {@link BoneLocator} instead, so the same executor serves a body in the world, a body in an editor
 * preview (which has no entity at all) and, with an empty bone name, the body's centre. Nothing in
 * Photon needed changing for it: {@link FXEffectExecutor} is public and abstract, and the root
 * object's {@code updatePos} / {@code updateRotation} are the whole of the attachment.
 *
 * <p>Not entered in {@code EntityEffectExecutor.CACHE}: that map is cleared by a mixin on level
 * change and de-duplicates by FX, and neither is wanted for a notify that may legitimately fire
 * the same effect twice in a swing.
 */
public final class BoneEffectExecutor extends FXEffectExecutor {

    private final BoneLocator bones;
    private final String bone;
    @Nullable
    private final Entity host;
    private final boolean attached;
    private final Matrix4f anchor = new Matrix4f();
    private final Vector3f position = new Vector3f();
    private final Quaternionf orientation = new Quaternionf();

    /**
     * @param bones    where the bones are
     * @param bone     the joint name; empty for the body's centre
     * @param host     the entity the body rides, or null in a preview
     * @param attached whether to follow the bone after spawning, or leave the effect where it spawned
     */
    public BoneEffectExecutor(FX fx, Level level, BoneLocator bones, String bone, @Nullable Entity host,
                              boolean attached) {
        super(fx, level);
        this.bones = bones;
        this.bone = bone == null ? "" : bone;
        this.host = host;
        this.attached = attached;
    }

    @Override
    public void start() {
        resetFinishedNotification();
        runtime = fx.createRuntime();
        locate();
        place(runtime.getRoot());
        runtime.emit(this, delay);
    }

    /** Stops the effect — {@code force} drops what is visible at once, otherwise it drains. */
    public void stop(boolean force) {
        if (runtime != null) {
            runtime.destroy(force);
        }
    }

    public boolean isRunning() {
        return runtime != null && !runtimeEnded();
    }

    @Override
    public void updateFXObjectTick(IFXObject fxObject) {
        if (runtime == null || fxObject != runtime.root) {
            return;
        }
        if (host != null && host.isRemoved()) {
            // the body is gone: as Unreal's attached component goes with its actor
            runtime.destroy(forcedDeath);
            notifyFinished();
        } else if (runtimeEnded()) {
            notifyFinished();
        }
    }

    @Override
    public void updateFXObjectFrame(IFXObject fxObject, float partialTicks) {
        if (attached && runtime != null && fxObject == runtime.root && locate()) {
            place(fxObject);
        }
    }

    /** The bone's world matrix, else the body's centre; false leaves the last anchor in place. */
    private boolean locate() {
        if (!bone.isEmpty() && bones.boneWorld(bone, anchor)) {
            return true;
        }
        if (host != null) {
            Vec3 centre = host.getBoundingBox().getCenter();
            anchor.translation((float) centre.x, (float) centre.y, (float) centre.z);
            return true;
        }
        if (bone.isEmpty() && bones.boneWorld("", anchor)) {
            return true;
        }
        return false;
    }

    /** The offset is in the bone's frame, the rotation composes onto the bone's, the scale is the author's. */
    private void place(IFXObject root) {
        anchor.transformPosition(offset, position);
        anchor.getNormalizedRotation(orientation).mul(rotation);
        root.updatePos(new Vector3f(position));
        root.updateRotation(new Quaternionf(orientation));
        root.updateScale(new Vector3f(scale));
    }
}
