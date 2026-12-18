package com.lowdragmc.entitystudio.core.animgraph.compile;

/**
 * The stable type-id strings of IR nodes — the contract between the editor front-end and the
 * compiler back-end. Editor node classes map to these; the back-end never sees editor types.
 */
public final class NodeTypeIds {
    // pose nodes (ANIMGRAPH graphs)
    public static final String OUTPUT_POSE = "anim.output_pose";
    public static final String SEQUENCE_PLAYER = "anim.sequence_player";
    public static final String RETARGET_CLIP = "anim.retarget_clip";
    public static final String BLEND = "anim.blend";
    public static final String BLEND_SPACE = "anim.blend_space";
    public static final String LAYERED_BLEND_PER_BONE = "anim.layered_blend_per_bone";
    public static final String STATE_MACHINE = "anim.state_machine";
    public static final String BLEND_BOOL = "anim.blend_bool";
    public static final String BLEND_INT = "anim.blend_int";
    public static final String SAVE_CACHED_POSE = "anim.save_cached_pose";
    public static final String USE_CACHED_POSE = "anim.use_cached_pose";
    /**
     * Answers blend requests from upstream (a layer switching implementation) by fading out the jump (Unreal's
     * Inertialization). Pose input {@code source}; options {@code defaultBlendProfile}, {@code filteredBones},
     * {@code filteredCurves} and {@code InertializationSettings}' fields. Doc 92.
     */
    public static final String INERTIALIZATION = "anim.inertialization";
    /**
     * The same requests answered by carrying the old pose on and cross-fading (Unreal's Dead Blending). As above, plus
     * {@code extrapolationFilteredCurves} and {@code DeadBlendingSettings}' fields. Doc 92 §3.9.
     */
    public static final String DEAD_BLENDING = "anim.dead_blending";
    /**
     * Where montages enter the pose (Unreal's Slot). Option {@code slotName}, default
     * {@code DefaultSlot}; pose input {@code source}.
     */
    public static final String SLOT = "anim.slot";
    /**
     * Adds a delta pose onto a base pose (Unreal's Apply Additive). Pose inputs {@code base} and
     * {@code additive}; value pin {@code alpha}. Doc 30 §3.3.
     */
    public static final String APPLY_ADDITIVE = "anim.apply_additive";
    /** The mesh-space rotation kind of the above (Unreal's Apply Mesh Space Additive). */
    public static final String APPLY_MESH_SPACE_ADDITIVE = "anim.apply_mesh_space_additive";
    /**
     * Makes a delta out of two ordinary poses (Unreal's Make Dynamic Additive). Pose inputs
     * {@code base} and {@code source}; option {@code meshSpace}. Doc 30 §3.3.
     */
    public static final String MAKE_DYNAMIC_ADDITIVE = "anim.make_dynamic_additive";
    /**
     * Aim Offset (Unreal's {@code Rotation Offset Blend Space}): a blend space of mesh-space
     * rotation additives applied to a base pose. Option {@code blendSpace}; pose input {@code base};
     * value pins {@code x}, {@code y}, {@code alpha}. Compiles to the same two runtime nodes an
     * author could wire by hand — doc 30 §3.3.
     */
    public static final String AIM_OFFSET = "anim.aim_offset";
    /**
     * A run of bones that swings (Unreal's Anim Dynamics). Pose input {@code source}, value input
     * {@code alpha}; options {@code rootBone}, {@code tipBone}, the solver's own numbers under
     * {@code AnimDynamicsSettings}' field names, and three packed lists — {@code bodies},
     * {@code sphericalLimits}, {@code planarLimits} — each one String of {@code ;}-separated rows
     * (see {@code AnimDynamicsEditorNode.ROW_SEPARATOR}).
     */
    public static final String ANIM_DYNAMICS = "anim.anim_dynamics";
    /**
     * Reads one bone out of the pose for the author to look at (Unreal's Observe Bone) — the first
     * of the skeletal controls, and the tool every other one is tuned with. Options {@code bone},
     * {@code displaySpace} ({@link com.lowdragmc.entitystudio.core.animgraph.control.BoneControlSpace}
     * by name), {@code relativeToRefPose}.
     *
     * <p>Every skeletal control (this and the ones after it) also carries: pose input
     * {@code source}, value pins {@code alpha} (Float) and {@code enabled} (Bool), and the options
     * of {@link com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha} under their
     * field names, nested ones joined with {@link SettingsOptions#NESTED}
     * ({@code alphaScaleBiasClamp/clampMin}) — read by {@link SettingsOptions}.
     */
    public static final String OBSERVE_BONE = "anim.observe_bone";
    /**
     * Sets or adds to one bone's translation, rotation and scale (Unreal's Modify Bone). Option
     * {@code bone}; {@code ModifyBoneSettings}' fields; vector pins {@code translation},
     * {@code rotation} (Euler degrees XYZ), {@code scale}; the shared skeletal control options.
     */
    public static final String MODIFY_BONE = "anim.modify_bone";
    /**
     * A two-bone limb reaching for a goal (Unreal's Two Bone IK). Options {@code ikBone},
     * {@code lowerBone} (ours: the shin, when the IK bone is a marker at its tail);
     * {@code TwoBoneIKSettings}' fields; vector pins {@code effectorLocation},
     * {@code jointTargetLocation}; the shared skeletal control options.
     */
    public static final String TWO_BONE_IK = "anim.two_bone_ik";
    /**
     * Every leg bent onto its IK foot bone (Unreal's Leg IK). {@code LegIKSettings}' fields; option
     * {@code legs} as one String of {@code ;}-separated {@code LegIKDefinition} rows; the shared
     * skeletal control options.
     */
    public static final String LEG_IK = "anim.leg_ik";
    /**
     * A chain of any length between two bones pulled onto an effector (Unreal's FABRIK). Options
     * {@code tipBone} and {@code rootBone} (the chain's ends); {@code FabrikSettings}' fields;
     * vector pin {@code effectorLocation}; the shared skeletal control options.
     */
    public static final String FABRIK = "anim.fabrik";
    /**
     * The same chain turned joint by joint instead, with a per-joint angle limit (Unreal's CCDIK).
     * Options {@code tipBone} and {@code rootBone}; {@code CcdIkSettings}' fields — including
     * {@code rotationLimits} as one comma-separated String of degrees, root first; vector pin
     * {@code effectorLocation}; the shared skeletal control options.
     */
    public static final String CCDIK = "anim.ccdik";
    /**
     * Bones held within a range of their bind pose (Unreal's Apply Limits). Option {@code limits}
     * as one String of {@code ;}-separated {@code AngularRangeLimit} rows; the shared skeletal
     * control options. No pins: Unreal's {@code AngularOffsets} array pin is an authored field on
     * each row here (doc 36 §4).
     */
    public static final String APPLY_LIMITS = "anim.apply_limits";
    /**
     * A run of bones laid along a curve the author shapes (Unreal's Spline IK). Options
     * {@code startBone}, {@code endBone}; {@code SplineIkSettings}' fields; option
     * {@code controlPoints} as one String of {@code ;}-separated {@code SplineControlPoint} rows,
     * each an offset from the bind pose's point; the shared skeletal control options.
     */
    public static final String SPLINE_IK = "anim.spline_ik";
    /**
     * The ground found under each foot and the IK foot bones put on it (Unreal's Foot Placement).
     * {@code FootPlacementSettings}' fields, the four nested tables joined with
     * {@link SettingsOptions#NESTED} ({@code plantSettings/lockType}); option {@code legs} as one
     * String of {@code ;}-separated {@code FootPlacementLegDefinition} rows; the shared skeletal
     * control options.
     */
    public static final String FOOT_PLACEMENT = "anim.foot_placement";
    /**
     * The stride scaled so the feet cover the ground the body covers (Unreal's Stride Warping).
     * {@code StrideWarpingSettings}' fields, its four nested tables joined with
     * {@link SettingsOptions#NESTED} ({@code floorNormal/mode}, {@code pelvisSolver/pelvisAlpha});
     * option {@code feet} as one String of {@code ;}-separated {@code StrideWarpingFootDefinition}
     * rows; vector pin {@code strideDirection}; value pins {@code strideScale} and
     * {@code locomotionSpeed}; the shared skeletal control options.
     */
    public static final String STRIDE_WARPING = "anim.stride_warping";
    /**
     * One bone turned to point an axis at a target (Unreal's Look At). Option {@code bone};
     * {@code LookAtSettings}' fields (its two axes nested: {@code lookAtAxis/axis}); vector pin
     * {@code lookAtLocation}; the shared skeletal control options.
     */
    public static final String LOOK_AT = "anim.look_at";
    /**
     * The lower body turned onto the direction of travel while the spine is turned back (Unreal's
     * Orientation Warping). {@code OrientationWarpingSettings}' fields, its bone lists as Strings of
     * {@code ;}-separated {@code WarpBoneRow} rows ({@code spineBones}, {@code ikFootBones}); value pins
     * {@code orientationAngle}, {@code locomotionAngle} and {@code clipTime}; vector pins
     * {@code locomotionDirection} and {@code manualRootMotionVelocity}; option {@code currentClip}
     * naming the clip whose root motion is read ahead; the shared skeletal control options.
     */
    public static final String ORIENTATION_WARPING = "anim.orientation_warping";
    /**
     * A physics asset's bodies simulated on the pose (Unreal's Rigid Body, doc 56 §18). {@code RigidBodySettings}' fields;
     * option {@code overridePhysicsAsset} naming an asset, a pin when wired from a reference variable; the shared skeletal
     * control options.
     */
    public static final String RIGID_BODY = "anim.rigid_body";
    /**
     * Runs a Control Rig on the pose (doc 70 §6.9): pose input {@code source}, pose output; option {@code controlRig}
     * naming the rig, a pin when wired from a reference variable; the {@code ControlRigNodeSettings} options; the alpha
     * and LOD options and pins a skeletal control has.
     */
    public static final String CONTROL_RIG = "anim.control_rig";
    /**
     * Calls an animation layer (Unreal's Linked Anim Layer). Option {@code layer} is the layer
     * name; pose inputs are {@code in0..inN}, positional so renaming an input pose is not a
     * structural change.
     */
    public static final String LINKED_ANIM_LAYER = "anim.linked_anim_layer";
    /** The pose a layer's caller passed in. Option {@code index}; only legal inside a LAYER body. */
    public static final String LAYER_INPUT_POSE = "anim.layer_input_pose";
    /** UE's Pose Snapshot node, its Named Snapshot mode. Option {@code snapshotName}. */
    public static final String POSE_SNAPSHOT = "anim.pose_snapshot";
    /**
     * Another rig's pose by joint name (doc 76 §10.5). Pin {@code source}, wired from a component variable; options
     * {@code useAttachedParent}, {@code copyCurves}, {@code useMeshPose}, {@code rootBoneToCopy}.
     */
    public static final String COPY_POSE_FROM_MESH = "anim.copy_pose_from_mesh";

    // state machine graphs
    public static final String STATE = "sm.state";
    public static final String ENTRY = "sm.entry";

    // transition rule graphs
    public static final String RESULT = "rule.result";
    public static final String STATE_TIME = "rule.state_time";
    public static final String PLAYBACK_RATIO = "rule.playback_ratio";

    // movement graphs: an authored layered move or turn generator
    /**
     * One reading off the movement frame; the {@code reading} option names which.
     *
     * <p>One type rather than one per slot: the editor shows them as separate nodes anyway (each
     * fixing the option) while the IR keeps one shape, and a vector reading differs from a number
     * only in the width the compiler hands back ({@code MoveGraphContext.widthOf}).
     */
    public static final String MOVE_CONTEXT = "move.context";
    /** The proposal a movement graph answers with — velocity, turn, whether it contributed. */
    public static final String MOVE_PROPOSED = "move.proposed_move";
    /** One of the graph's own state variables, as it will be next tick. See {@code MoveGraphResult}. */
    public static final String MOVE_SET_STATE = "move.set_state";
    /** The same variable, as a fresh activation starts with it — {@code ULayeredMoveLogic::OnStart}. */
    public static final String MOVE_INITIAL_STATE = "move.initial_state";

    // expression islands (value pins + rule graphs)
    public static final String VAR_GET = "var.get";
    public static final String EXPR_ADD = "expr.add";
    public static final String EXPR_SUB = "expr.sub";
    public static final String EXPR_MUL = "expr.mul";
    public static final String EXPR_CLAMP = "expr.clamp";
    public static final String EXPR_GT = "expr.gt";
    public static final String EXPR_LT = "expr.lt";
    public static final String EXPR_GE = "expr.ge";
    public static final String EXPR_LE = "expr.le";
    public static final String EXPR_EQ = "expr.eq";
    public static final String EXPR_NE = "expr.ne";
    public static final String EXPR_AND = "expr.and";
    public static final String EXPR_OR = "expr.or";
    public static final String EXPR_NOT = "expr.not";
    public static final String EXPR_SELECT = "expr.select";
    public static final String EXPR_DIV = "expr.div";
    public static final String EXPR_SQRT = "expr.sqrt";
    public static final String EXPR_ABS = "expr.abs";
    public static final String EXPR_SIN = "expr.sin";
    public static final String EXPR_COS = "expr.cos";
    /** {@code atan2(y, x)} in degrees — the heading of a 2D direction. */
    public static final String EXPR_ATAN2 = "expr.atan2";
    /** Wraps an angle to (-180, 180] — what "the difference between two headings" needs. */
    public static final String EXPR_WRAP_DEGREES = "expr.wrap_degrees";

    // vectors: consecutive registers, so most of these lower to one scalar op per component
    public static final String EXPR_MAKE_VECTOR = "expr.make_vector";
    /** Splits a vector; which component a reader gets is decided by the output port it wires from. */
    public static final String EXPR_BREAK_VECTOR = "expr.break_vector";

    public static final String EXPR_VEC_ADD = "expr.vec_add";
    public static final String EXPR_VEC_SUB = "expr.vec_sub";
    public static final String EXPR_VEC_SCALE = "expr.vec_scale";
    public static final String EXPR_DOT = "expr.dot";
    public static final String EXPR_LENGTH = "expr.length";
    public static final String EXPR_NORMALIZE = "expr.normalize";

    /**
     * Calls a registered {@link com.lowdragmc.entitystudio.core.animgraph.expr.NativeFunction}.
     * Option {@code fn} is its name; inputs are {@code arg0..argN} in declaration order.
     */
    public static final String EXPR_CALL = "expr.call";

    private NodeTypeIds() {}
}
