package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.TwoWayBlendSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.function.Consumer;

/**
 * <b>Two poses mixed by an alpha</b> — Unreal's Two Way Blend ({@code FAnimNode_TwoWayBlend},
 * {@code AnimNode_TwoWayBlend.cpp}): {@code lerp(A, B, alpha)} per channel (rotation nlerp), the alpha made by one of
 * {@link AlphaSettings}' three recipes — a number (through its clamp and scale), a switch faded in and out, or a
 * named curve — and clamped to {@code [0, 1]}.
 *
 * <ul>
 *   <li><b>A side with no weight is not updated</b>, so its time freezes — Unreal's relevance, read off the node's own
 *       alpha ({@code IsFullWeight} / {@code IsRelevant}); unless {@link TwoWayBlendSettings#alwaysUpdateChildren}, which
 *       ticks it at the smallest weight that still counts.</li>
 *   <li>{@link TwoWayBlendSettings#resetChildOnActivation}: a side that becomes relevant again starts from its
 *       beginning.</li>
 * </ul>
 *
 * <p>This is a mixer, not a switch: the alpha is the caller's every frame and can stay at 0.3 for ever. A pick that
 * fades over a time of its own is Blend Poses by Bool ({@link BlendPosesByBoolNode}).
 */
public final class BlendNode extends AnimNode {
    /** {@link BlendListNode}'s reading of Unreal's {@code GetSmallestRelevantWeight}, for the same reason. */
    private static final float SMALLEST_RELEVANT_WEIGHT = 2f * RELEVANCY_EPS;

    private static final TwoWayBlendSettings DEFAULTS = new TwoWayBlendSettings();

    private final AnimNode a;
    private final AnimNode b;
    private final TwoWayBlendSettings settings;
    private final SettingsPins pins;
    private final ValuePin alpha;
    private final ValuePin enabled;

    /** A plain mix by a number, nothing else set — the Java API's two-way blend. */
    public BlendNode(AnimNode a, AnimNode b, ValuePin alpha, int stateSlot) {
        this(a, b, DEFAULTS, SettingsPins.NONE, alpha, ValuePin.constant(1f), stateSlot);
    }

    /**
     * @param pins    the settings an author wired ({@link TwoWayBlendSettings#alwaysUpdateChildren})
     * @param alpha   the {@code Float} recipe's pin
     * @param enabled the {@code Bool} recipe's pin
     */
    public BlendNode(
            AnimNode a,
            AnimNode b,
            TwoWayBlendSettings settings,
            SettingsPins pins,
            ValuePin alpha,
            ValuePin enabled,
            int stateSlot) {
        super(stateSlot);
        this.a = a;
        this.b = b;
        this.settings = settings;
        this.pins = pins;
        this.alpha = alpha;
        this.enabled = enabled;
    }

    static final class State {
        final AlphaSettings.State alphaState = new AlphaSettings.State();
        /** Unreal's {@code InternalBlendAlpha}. */
        float alpha;

        boolean aRelevant;
        boolean bRelevant;
        /** What this instance reads — the compiled settings, or a copy the wired pins write. */
        TwoWayBlendSettings settings;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State state = new State();
        state.settings = (TwoWayBlendSettings) pins.instanceCopy(settings);
        return state;
    }

    /** Unreal's {@code Initialize_AnyThread}: neither side relevant, the fade and the clamp started afresh. */
    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = state(instance);
        s.alpha = 0f;
        s.aRelevant = false;
        s.bRelevant = false;
        s.alphaState.reinitialize();
        s.alphaState.curveIndex = settings.readsCurve() ? instance.internCurve(settings.alphaCurveName) : -1;
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(a);
        visitor.accept(b);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        pins.apply(instance, s.settings);
        // ⚠️ The curve as the previous update finished it, Unreal's GetCurveValue: read now, this update's is still
        // empty of whatever A and B carry — they update after this
        s.alpha = clampAlpha(AlphaPins.alpha(s.settings, s.alphaState, instance, alpha, enabled, true, dt));
        boolean aRelevant = s.alpha < 1f - ZERO_ANIMWEIGHT_THRESH;
        boolean bRelevant = s.alpha > ZERO_ANIMWEIGHT_THRESH;
        if (s.settings.resetChildOnActivation) {
            if (aRelevant && !s.aRelevant) {
                a.initializeSubtree(instance);
            }
            if (bRelevant && !s.bRelevant) {
                b.initializeSubtree(instance);
            }
        }
        s.aRelevant = aRelevant;
        s.bRelevant = bRelevant;
        if (bRelevant) {
            if (aRelevant) {
                a.update(instance, weight * (1f - s.alpha), dt);
                b.update(instance, weight * s.alpha, dt);
            } else {
                if (s.settings.alwaysUpdateChildren) {
                    a.update(instance, weight * SMALLEST_RELEVANT_WEIGHT, dt);
                }
                b.update(instance, weight, dt);
            }
        } else {
            a.update(instance, weight, dt);
            if (s.settings.alwaysUpdateChildren) {
                b.update(instance, weight * SMALLEST_RELEVANT_WEIGHT, dt);
            }
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        if (s.bRelevant && s.aRelevant) {
            a.evaluate(instance, out);
            LocalPose tmp = instance.pool().borrow();
            b.evaluate(instance, tmp);
            out.blendWith(tmp, s.alpha);
            instance.pool().release(tmp);
        } else if (s.bRelevant) {
            b.evaluate(instance, out);
        } else {
            a.evaluate(instance, out);
        }
    }

    /** The alpha the last update made — for tests and the editor's overlay. */
    public float alpha(AnimGraphInstance instance) {
        return state(instance).alpha;
    }
}
