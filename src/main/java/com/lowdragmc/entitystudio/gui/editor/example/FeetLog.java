package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementView;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * {@code /es feetlog <seconds>}: writes the worn character's Foot Placement, every sixth frame, to the
 * client log — what the body does, what the node saw, what the node put out, where the pose says the bones are. For
 * reading a "the legs are in the ground" report off the machine it happened on, when the scenarios cannot reproduce
 * it. Its bone names are the examples' models', so it is a development run's ({@link ExampleCommands}).
 */
@OnlyIn(Dist.CLIENT)
public final class FeetLog {

    private static long until;
    private static int frames;
    private static final String[] BONES = {"Root", "Thigh_L", "Leg_L", "Leg_ik_L", "Head"};

    private FeetLog() {}

    public static void armFor(int seconds) {
        until = System.currentTimeMillis() + seconds * 1000L;
        frames = 0;
        EntityStudio.LOGGER.info("[feet] logging for {} s", seconds);
    }

    /** Called once per rendered frame. */
    public static void onFrame() {
        if (System.currentTimeMillis() > until) {
            return;
        }
        if (++frames % 6 != 0) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        AnimationBlueprintComponent blueprint = ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
        AnimGraphInstance instance = blueprint == null ? null : blueprint.instance();
        if (instance == null) {
            EntityStudio.LOGGER.info("[feet] the player wears no blueprint");
            return;
        }
        StringBuilder out = new StringBuilder("[feet]");
        var motion = player.getDeltaMovement();
        var mover = ESEntityRuntime.drivingMover(player);
        out.append(String.format(
                Locale.ROOT,
                " y=%.3f onGround=%s grounded=%s sprint=%s v=(%.2f,%.2f,%.2f) yaw=%.0f states=%s",
                player.getY(),
                player.onGround(),
                mover instanceof CharacterMovementView legs ? legs.isGrounded() : "?",
                player.isSprinting(),
                motion.x * 20,
                motion.y * 20,
                motion.z * 20,
                player.getYRot(),
                instance.activeStateNames()));
        Matrix4f rig = instance.rigToWorld();
        out.append(String.format(Locale.ROOT, " rigY=%.3f", rig.m31()));
        var tree = blueprint.owner() == null ? null : blueprint.owner().tree();
        Matrix4f m = new Matrix4f();
        if (tree != null) {
            out.append(String.format(
                    Locale.ROOT, " hostY=%.3f", tree.hostToWorld(m, 1f).m31()));
        }
        var poseRoot = blueprint.poseRoot();
        if (poseRoot != null) {
            out.append(String.format(
                    Locale.ROOT,
                    " poseRootY=%.3f",
                    poseRoot.transform().localToWorld().m31()));
        }
        PoseBoneLocator bones = new PoseBoneLocator(blueprint);
        for (String bone : BONES) {
            out.append(' ').append(bone).append("=");
            out.append(bones.boneWorld(bone, m) ? String.format(Locale.ROOT, "%.3f", m.m31()) : "?");
        }
        var nodes = instance.nodesOf(FootPlacementNode.class);
        if (nodes.isEmpty()) {
            out.append(" (no Foot Placement)");
        } else {
            FootPlacementNode.Bound bound = nodes.getFirst().bound(instance);
            Vector3f v = new Vector3f();
            out.append(String.format(
                    Locale.ROOT,
                    " | node onGround=%s pelvisIn=%.3f pelvisOut=%.3f offset=%.3f",
                    bound.isOnGround(),
                    rig.transformPosition(bound.pelvisIn(v)).y,
                    rig.transformPosition(bound.pelvisOut(v)).y,
                    bound.pelvisTranslationOffset(v).y));
            for (int i = 0; i < bound.legCount(); i++) {
                FootPlacementNode.Leg leg = bound.leg(i);
                out.append(String.format(
                        Locale.ROOT,
                        " | leg%d %s speed=%.2f found=%s impact=%.3f in=%.3f out=%.3f toPlant=%.3f align=%.2f",
                        i,
                        leg.plantType(),
                        leg.speed(),
                        leg.groundFound(),
                        leg.impact(v).y,
                        rig.transformPosition(leg.ikFootIn(v)).y,
                        rig.transformPosition(leg.correctedFoot(v)).y,
                        leg.distanceToPlant(),
                        leg.alignmentAlpha()));
            }
        }
        EntityStudio.LOGGER.info(out.toString());
    }
}
