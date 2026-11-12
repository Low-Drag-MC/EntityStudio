package com.lowdragmc.entitystudio.core.warp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * The switch-off conditions a body has, by the warp target they sit on — Unreal's
 * {@code SwitchOffConditions} array on {@code UMotionWarpingComponent}
 * ({@code MotionWarpingComponent.h:278-279}) and its {@code UpdateSwitchOffConditions}
 * ({@code .cpp:359-424}), which is {@link #evaluate}.
 *
 * <p>Local to the side that runs the solver: the conditions are read each tick against that
 * side's world, and what they change is the targets, which are what travels.
 */
public final class SwitchOffConditions {

    /**
     * <b>What the last pass made of a condition</b> — the {@code TRUE}/{@code FALSE} Unreal's
     * {@code a.MotionWarping.Debug.SwitchOffCondition} writes beside each one
     * ({@code MotionWarpingComponent.cpp:642-662}), and the two ways a condition is passed over without an
     * answer, which Unreal's listing cannot show because it asks {@code Check()} again while it draws.
     */
    public enum Verdict {
        /** The last pass did not reach it: no target of its name, or nothing has judged this side yet. */
        NOT_JUDGED,
        /** It measures nothing — neither its warp target nor an entity — and is skipped ({@code IsConditionValid}). */
        INVALID,
        /** The entity it measures against was not found, so it was skipped. */
        NO_ANSWER,
        FALSE,
        TRUE;

        private static final Verdict[] VALUES = values();

        public static Verdict byOrdinal(int ordinal) {
            return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : NOT_JUDGED;
        }
    }

    /** One condition, the target it sits on, and what the last pass made of it — {@link #judged}. */
    public record Judged(String target, SwitchOffCondition condition, Verdict verdict) {}

    /** The conditions on one target, and what the last pass that reached them made of each. */
    private static final class Attached {
        final List<SwitchOffCondition> conditions = new ArrayList<>(1);
        /**
         * {@link Verdict} ordinals, parallel to {@link #conditions}. ⚠️ Kept for the debugger and nobody else:
         * a condition is immutable and may sit on several bodies, so what it said on this one has to live here.
         * One byte stored per condition judged — the whole of what remembering costs the tick.
         */
        byte[] verdicts = new byte[1];
        /** The {@link #passes} count of the last pass that reached this target. */
        int judgedOn = -1;

        /**
         * ⚠️ Through the field every time rather than a local copy of the array: a script condition's check
         * runs a script, and one that attaches another condition to this target mid-pass grows it.
         */
        void mark(int index, Verdict verdict) {
            verdicts[index] = (byte) verdict.ordinal();
        }

        @Override
        public String toString() {
            return conditions.toString();
        }
    }

    private final Map<String, Attached> byTarget = new LinkedHashMap<>();
    /**
     * How many times {@link #evaluate} has run — what a verdict is dated by, so one left over from a pass
     * that no longer reaches its target (the target went) reads as not judged rather than as a stale answer.
     */
    private int passes;

    /** Attaches a condition to the target of that name — {@code AddSwitchOffCondition}. */
    public void add(String targetName, SwitchOffCondition condition) {
        if (targetName == null || targetName.isEmpty() || condition == null) {
            return;
        }
        Attached attached = byTarget.computeIfAbsent(targetName, k -> new Attached());
        attached.conditions.add(condition);
        if (attached.verdicts.length < attached.conditions.size()) {
            attached.verdicts = Arrays.copyOf(attached.verdicts, attached.conditions.size() * 2);
        }
        // a condition added since the last pass has not been judged by it
        attached.mark(attached.conditions.size() - 1, Verdict.NOT_JUDGED);
    }

    /** Drops every condition of that target — {@code RemoveSwitchOffConditions}. */
    public boolean remove(String targetName) {
        return byTarget.remove(targetName) != null;
    }

    public List<SwitchOffCondition> of(String targetName) {
        Attached found = byTarget.get(targetName);
        return found == null ? List.of() : Collections.unmodifiableList(found.conditions);
    }

    public boolean isEmpty() {
        return byTarget.isEmpty();
    }

    public void clear() {
        byTarget.clear();
    }

    public Iterable<String> targetNames() {
        return Collections.unmodifiableSet(byTarget.keySet());
    }

    /**
     * <b>Every condition with what the last pass made of it</b>, by target in the order they were attached
     * — for a debugger, which shows them the way {@code a.MotionWarping.Debug.SwitchOffCondition} does.
     * A copy; read on the thread that runs {@link #evaluate}.
     */
    public List<Judged> judged() {
        List<Judged> found = new ArrayList<>();
        for (Map.Entry<String, Attached> entry : byTarget.entrySet()) {
            Attached attached = entry.getValue();
            boolean current = attached.judgedOn == passes;
            for (int i = 0; i < attached.conditions.size(); i++) {
                found.add(new Judged(
                        entry.getKey(),
                        attached.conditions.get(i),
                        current ? Verdict.byOrdinal(attached.verdicts[i]) : Verdict.NOT_JUDGED));
            }
        }
        return found;
    }

    /**
     * Judges every condition and applies its effect to its target, in place:
     * <ul>
     *   <li>{@code CANCEL_FOLLOW}: the target stops following, where it is now;</li>
     *   <li>{@code CANCEL_WARPING}: the target and its conditions are removed;</li>
     *   <li>the two pauses: set on the target while the condition holds, cleared when it does
     *       not — Unreal rewrites both bits every update ({@code :420-421}).</li>
     * </ul>
     *
     * @param owner   the warped body's feet, world; the "owner actor" every condition measures from
     * @param locator answers a condition measured against another entity; {@link EntityLocator#NONE} skips those
     * @param scripts answers {@link ScriptCondition}s; null skips those
     */
    public void evaluate(
            WarpTargetSet targets,
            Vector3d owner,
            float ownerYaw,
            EntityLocator locator,
            @Nullable ConditionEvaluator scripts) {
        passes++;
        if (byTarget.isEmpty() || targets.isEmpty()) {
            return;
        }
        double[] other = new double[4];
        int pass = passes;
        targets.replaceAll(target -> {
            Attached attached = byTarget.get(target.name());
            if (attached == null || attached.conditions.isEmpty()) {
                return target;
            }
            List<SwitchOffCondition> conditions = attached.conditions;
            attached.judgedOn = pass;
            boolean cancel = false;
            boolean pauseWarping = false;
            boolean pauseRootMotion = false;
            WarpTarget result = target;
            for (int i = 0; i < conditions.size(); i++) {
                SwitchOffCondition condition = conditions.get(i);
                if (!condition.isValid()) {
                    attached.mark(i, Verdict.INVALID);
                    continue;
                }
                ConditionContext ctx = contextFor(condition, target, owner, ownerYaw, locator, scripts, other);
                if (ctx == null) {
                    attached.mark(i, Verdict.NO_ANSWER);
                    continue;
                }
                boolean holds = condition.check(ctx);
                attached.mark(i, holds ? Verdict.TRUE : Verdict.FALSE);
                if (!holds) {
                    continue;
                }
                switch (condition.effect) {
                    case CANCEL_FOLLOW -> {
                        if (result.isFollowing()) {
                            result = result.withFollow(false);
                        }
                    }
                    case CANCEL_WARPING -> cancel = true;
                    case PAUSE_WARPING -> pauseWarping = true;
                    case PAUSE_ROOT_MOTION -> pauseRootMotion = true;
                }
            }
            if (cancel) {
                byTarget.remove(target.name());
                return null;
            }
            return result.withPaused(pauseWarping, pauseRootMotion);
        });
    }

    /**
     * <b>Whether this body would let go of {@code target} where it stands</b> — a {@code CANCEL_WARPING} condition on
     * its name holds there — asked without judging anything: nothing is cancelled, latched or marked. What a server
     * holds a target the steering client picked to: no further than the move goes for one, as its author put it
     * ({@code MotionWarpingIntentBlock.hold}). Script conditions are not asked — a server does not run the client's
     * scripts on its targets.
     */
    public boolean wouldCancel(WarpTarget target, Vector3d owner, float ownerYaw, EntityLocator locator) {
        Attached attached = byTarget.get(target.name());
        if (attached == null) {
            return false;
        }
        double[] other = new double[4];
        for (SwitchOffCondition condition : attached.conditions) {
            if (condition.effect != SwitchOffEffect.CANCEL_WARPING || !condition.isValid()) {
                continue;
            }
            ConditionContext ctx = contextFor(condition, target, owner, ownerYaw, locator, null, other);
            if (ctx != null && condition.check(ctx)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether anything on the target of that name can let go of it at all — a valid {@code CANCEL_WARPING} condition:
     * what a server holds a place the steering client picked to, a place being bounded by nothing else.
     */
    public boolean canLetGo(String targetName) {
        Attached attached = byTarget.get(targetName);
        if (attached == null) {
            return false;
        }
        for (SwitchOffCondition condition : attached.conditions) {
            if (condition.effect == SwitchOffEffect.CANCEL_WARPING && condition.isValid()) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static ConditionContext contextFor(
            SwitchOffCondition condition,
            WarpTarget target,
            Vector3d owner,
            float ownerYaw,
            EntityLocator locator,
            @Nullable ConditionEvaluator scripts,
            double[] scratch) {
        if (condition.useWarpTargetAsLocation) {
            return new ConditionContext(
                    owner, ownerYaw, new Vector3d(target.x(), target.y(), target.z()), target.yaw(), scripts);
        }
        if (locator == null || !locator.locate(condition.targetEntityId, "", scratch)) {
            return null;
        }
        return new ConditionContext(
                owner, ownerYaw, new Vector3d(scratch[0], scratch[1], scratch[2]), (float) scratch[3], scripts);
    }

    @Override
    public String toString() {
        return byTarget.toString();
    }
}
