package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Whether a server evaluates a pose for an entity it never draws — Unreal's {@code EVisibilityBasedAnimTickOption} as
 * it applies to a dedicated server (doc 24 §4.6).
 *
 * <p>A server advances montages, fires their notifies and moves the body by their root motion in every setting: none
 * of that needs a pose. What a pose buys is bones: an object bound to a joint ({@code ESTransform.bindToJoint}) has a
 * real matrix on the server only while one is evaluated, and a hit test against a hand or a weapon reads exactly that.
 */
public enum ServerPoseEvaluation {
    /**
     * {@code OnlyTickMontagesWhenNotRendered}, as a server renders nothing: montages advance, nothing is posed, bones
     * stay in the bind pose. The default, unlike {@code ACharacter}'s {@code AlwaysTickPose}, which runs the graph; see
     * the note under the last constant for why not.
     */
    NEVER,
    /**
     * {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}: while a montage plays, the server lays it over the
     * bind pose and refreshes the bones from that. The graph underneath is not run, so the picture differs from the
     * client's during the blend in and out and matches it in between, where the hit windows are.
     */
    WHILE_MONTAGE_PLAYING
    // ALWAYS (the server running the pose graph) is deliberately absent: two sides evaluating the same graph on
    // different inputs disagree in ways nothing reconciles (doc 16 §4.1). Technically it would only need
    // ESAssetKinds.BLUEPRINT_IR not to be client-only.
}
