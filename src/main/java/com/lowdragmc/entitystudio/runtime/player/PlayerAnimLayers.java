package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.runtime.animation.AnimLayerInterfaces;
import java.util.List;

/**
 * What the built-in player's Animation Blueprint offers to be changed from outside (doc 76): the animation layers a
 * worn prefab's overlay may implement, and the montage slots an ability may play on. These names are a promise to
 * everyone who builds on {@code es:player}: a layer may be added, never renamed or removed.
 *
 * <p>Each layer is called where the built-in blueprint decides what that part of the body does, and its own
 * implementation is what it did before there were layers; an overlay implementing one replaces only that. Which prefab
 * is meant to implement which, so that prefabs worn together do not compete:
 *
 * <ul>
 *   <li>the stance — the body's poses standing, moving, sneaking, jumping and turning on the spot, and the upper body's
 *       standing pose — is the main hand's;
 *   <li>each hand's grip on what it holds is that hand's;
 *   <li>sitting on what the player rides is the prefab worn for riding it.
 * </ul>
 *
 * <p>Two overlays implementing the same layer: the later one runs it ({@code AnimationBlueprintComponent}).
 *
 * @implNote Lyra's {@code ALI_ItemAnimLayers}: layers called from the main blueprint's states that only supply the
 *           animation, the main blueprint keeping the logic (when a state starts, how long its blend is).
 */
public final class PlayerAnimLayers {

    /** The input pose the layers that take one take, by this name. */
    public static final String IN_POSE = "In Pose";

    /** Standing still. No input. */
    public static final String IDLE = "Idle";
    /** Walking and running, any direction. No input. Reads the main blueprint's {@code Speed} and {@code Direction}. */
    public static final String MOVE = "Move";
    /** Standing still, sneaking. No input. */
    public static final String SNEAK_IDLE = "SneakIdle";
    /** Moving while sneaking. No input. */
    public static final String SNEAK_MOVE = "SneakMove";
    /** Leaving the ground. No input; restarts each jump. */
    public static final String JUMP_START = "JumpStart";
    /** In the air after a jump. No input. */
    public static final String JUMP_AIR = "JumpAir";
    /** Landing. No input; restarts each landing. */
    public static final String JUMP_LAND = "JumpLand";
    /** A step round on the spot. No input. Reads the main blueprint's {@code TurnAngle}. */
    public static final String TURN = "Turn";
    /** The same, sneaking. No input. */
    public static final String SNEAK_TURN = "SneakTurn";
    /** Sitting on what the player rides, unless rowing a boat. No input. */
    public static final String RIDE = "Ride";

    /**
     * The main hand's arm holding what it holds. Takes the built-in hold pose of that arm — the right one, or the left
     * for a player whose main hand is the left ({@code LeftHanded}) — and only that arm of what it gives is used.
     *
     * <p>The built-in hold is laid at half weight over the walking arm, and only while the hand holds an item. Once an
     * overlay implements this layer, its pose is the arm's whole pose whenever the arm is not busy with something else
     * (a swing, eating, a shield), whether or not the hand holds an item: what the overlay draws is held.
     */
    public static final String MAIN_HAND_HOLD = "MainHandHold";
    /** The same for the off hand. */
    public static final String OFF_HAND_HOLD = "OffHandHold";
    /**
     * The upper body's standing pose after the hands — a guard, an aim, a two-handed grip. Takes the body as it is by
     * then, and only the spine and what hangs from it are used: the hips and the legs stay the body's. The montages on
     * {@link #SLOT_UPPER_BODY} and {@link #SLOT_FULL_BODY} play over what it gives.
     */
    public static final String UPPER_BODY_POSE = "UpperBodyPose";
    /**
     * The last say on the whole body, after every montage: small additive changes (leaning when hurt, breathing). Takes
     * the finished pose, before the body is turned to face where it faces.
     */
    public static final String POST_PROCESS = "PostProcess";

    /** Every layer, in the order the blueprint declares them. */
    public static final List<String> ALL = List.of(
            IDLE,
            MOVE,
            SNEAK_IDLE,
            SNEAK_MOVE,
            JUMP_START,
            JUMP_AIR,
            JUMP_LAND,
            TURN,
            SNEAK_TURN,
            RIDE,
            MAIN_HAND_HOLD,
            OFF_HAND_HOLD,
            UPPER_BODY_POSE,
            POST_PROCESS);

    /** Whether {@code layer} takes {@link #IN_POSE}; the rest take nothing. */
    public static boolean takesInPose(String layer) {
        return layer.equals(MAIN_HAND_HOLD)
                || layer.equals(OFF_HAND_HOLD)
                || layer.equals(UPPER_BODY_POSE)
                || layer.equals(POST_PROCESS);
    }

    /**
     * The interface the built-in player's blueprint implements, registered under this id: what an overlay for it
     * implements too, to get every layer's name and inputs right.
     */
    public static final String INTERFACE_ID = "es:player_layers";

    public static final AnimLayerInterface INTERFACE = new AnimLayerInterface(ALL.stream()
            .map(name -> new IRLayer(name, takesInPose(name) ? List.of(IN_POSE) : List.of()))
            .toList());

    /** From {@link PlayerPrefab#register}. */
    static void register() {
        AnimLayerInterfaces.register(INTERFACE_ID, INTERFACE);
    }

    /**
     * Under the hands: what was the only slot. The vanilla hands are drawn over it, so a montage here is seen below the
     * arms of whatever the player is doing with them.
     */
    public static final String SLOT_DEFAULT = "DefaultSlot";
    /**
     * From the spine up, over the hands and {@link #UPPER_BODY_POSE}: a swing or a cast while the legs go on walking.
     * The head still looks where the player looks.
     */
    public static final String SLOT_UPPER_BODY = "UpperBody";
    /** The whole body, head included, over everything but the turn to the facing: a roll, a finisher, a stagger. */
    public static final String SLOT_FULL_BODY = "FullBody";
    /**
     * Over all of those: an additive montage played here is added to whatever the body is doing, a finisher or lying
     * on the ground included — the flinch of a hit ({@code HitReactionComponent}).
     */
    public static final String SLOT_HIT_REACTION = "HitReaction";

    private PlayerAnimLayers() {}
}
