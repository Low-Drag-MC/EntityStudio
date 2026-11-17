package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.client.scene.ScenePasteGhost;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A clip on its way into the scene (doc 65 §10.10): where its box goes, turned and mirrored how, with its entities and
 * its air or not — drawn faint in the edit level, moved by the Game view's gizmo by its middle or by its numbers, until
 * it is pasted or let go of.
 */
public final class ScenePaste implements GameGizmo.Anchor {

    final SceneClip clip;
    /** The smallest corner of the box it fills. */
    BlockPos anchor;

    Rotation rotation = Rotation.NONE;
    Mirror mirror = Mirror.NONE;
    boolean entities = true;
    boolean air = true;

    @Nullable
    private ScenePasteGhost ghost;

    ScenePaste(SceneClip clip, BlockPos anchor) {
        this.clip = clip;
        this.anchor = anchor;
    }

    public SceneClip clip() {
        return clip;
    }

    public BlockPos anchor() {
        return anchor;
    }

    public Rotation rotation() {
        return rotation;
    }

    public Mirror mirror() {
        return mirror;
    }

    public BoundingBox box() {
        return clip.boxAt(anchor, rotation, mirror);
    }

    /** Its box's middle, where the gizmo sits. */
    @Override
    public Vec3 at() {
        BoundingBox box = box();
        return new Vec3(
                box.minX() + box.getXSpan() / 2.0,
                box.minY() + box.getYSpan() / 2.0,
                box.minZ() + box.getZSpan() / 2.0);
    }

    /** Its box's middle put near {@code at}, the box on whole blocks. */
    @Override
    public void moveTo(Vec3 at) {
        BoundingBox box = box();
        anchor = new BlockPos(
                (int) Math.round(at.x - box.getXSpan() / 2.0), (int) Math.round(at.y - box.getYSpan() / 2.0), (int)
                        Math.round(at.z - box.getZSpan() / 2.0));
    }

    void turn(Rotation rotation) {
        if (this.rotation != rotation) {
            this.rotation = rotation;
            forgetGhost();
        }
    }

    void mirror(Mirror mirror) {
        if (this.mirror != mirror) {
            this.mirror = mirror;
            forgetGhost();
        }
    }

    /** Its blocks as they would be placed, built the first time they are drawn after a turn or a mirror. */
    public ScenePasteGhost ghost() {
        if (ghost == null) {
            ghost = ScenePasteGhost.build(clip, rotation, mirror);
        }
        return ghost;
    }

    private void forgetGhost() {
        if (ghost != null) {
            ghost.close();
            ghost = null;
        }
    }

    /** Its buffers let go of: pasted, or given up. */
    void close() {
        forgetGhost();
    }
}
