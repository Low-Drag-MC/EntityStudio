package com.lowdragmc.entitystudio.runtime.animation;

import java.util.Arrays;

/**
 * <b>How often one entity's animation is allowed to be recomputed</b> — Unreal's Update Rate
 * Optimization, {@code FAnimUpdateRateParameters} ({@code Engine/Classes/Engine/EngineTypes.h:2707},
 * {@code SetTrailMode} at {@code Private/Components/SkinnedMeshComponent.cpp:6066}).
 *
 * <p>The premise: at 1726 entities, evaluating every graph every frame cost 5.98 ms of a 6.17 ms
 * frame. Nothing in that work is wasted for the character filling the screen, and almost all of it
 * is for the forty in the distance that move three pixels between frames. So the rate is chosen from
 * <b>how big the thing is on screen</b>, and the frames in between are interpolated rather than
 * dropped.
 *
 * <h2>One of these per entity, not per graph</h2>
 *
 * <p>Unreal shares one tracker across every skinned component of an Actor so a character and the
 * cape on it cannot end up evaluating on different frames — which would show as the cape swimming.
 * {@link com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime} owns ours for the same reason,
 * and every mount on the entity reads it.
 *
 * <h2>The three numbers</h2>
 *
 * <ul>
 *   <li><b>update</b> — the graph is advanced: playheads move, state machines transition, the Event
 *       Graph runs. Skipping it is what saves the 4.27 ms.</li>
 *   <li><b>evaluation</b> — the pose is produced. Unreal keeps this a multiple of the update rate,
 *       because evaluating a graph that was not advanced produces the pose it already had.</li>
 *   <li><b>interpolation</b> — on the frames in between, the displayed pose is blended towards the
 *       last evaluated one. This is why a third of the evaluations does not look like a third of the
 *       frame rate. Off beyond {@link #MAX_RATE_FOR_INTERPOLATION}: interpolating across more than four
 *       frames looks worse than freezing, because the character visibly lags where it is.</li>
 * </ul>
 *
 * <h2>⚠️ The three things that are not obvious and that a from-memory version gets wrong</h2>
 *
 * <ol>
 *   <li><b>The shift.</b> Without it every entity in a crowd evaluates on the same frame — the total
 *       work is the same, but it arrives as a spike every N frames instead of a flat third. The
 *       stagger is the whole reason this is cheaper in practice than in a spreadsheet. Ours is the
 *       entity id, which is as good a spreading key as Unreal's per-Actor counter and needs no
 *       registry.</li>
 *   <li><b>The anti-deadlock.</b> The rate changes as an entity moves, and a naive
 *       {@code frame % rate} can be stepped over indefinitely by a rate that keeps changing. Unreal
 *       forces an update once the skipped run reaches the rate, and so does this.</li>
 *   <li><b>The owed time.</b> Time from a skipped frame is <b>kept and handed over</b> on the frame
 *       that does run ({@link #additionalTime()}). Dropping it makes distant characters walk in slow
 *       motion — an error that grows with distance, looks like an animation problem, and is
 *       invisible in every test that only counts calls.</li>
 * </ol>
 *
 * <p>Free of Minecraft and of the renderer on purpose: it is arithmetic over a frame counter and one
 * measurement, so it can be tested exhaustively rather than looked at.
 */
public final class ESUpdateRate {

    /**
     * Squared screen radii above which an entity gets 0 and 1 frames of skip — Unreal's
     * {@code BaseVisibleDistanceFactorThesholds} defaults, unchanged.
     *
     * <p>⚠️ <b>Squared, and a radius.</b> Unreal compares against {@code MaxDistanceFactor}, which is
     * {@code ComputeBoundsScreenRadiusSquared} — see {@link ESScreenProjection}. Passing a diameter,
     * or a value that has not been squared, silently puts everything in the fastest tier and the only
     * symptom is that this class appears to do nothing.
     */
    public static final float[] DEFAULT_THRESHOLDS = {0.24f, 0.12f};

    /**
     * The rate for something nothing is drawing — 1 frame in 4, not frozen
     * ({@code BaseNonRenderedUpdateRate}).
     *
     * <p>⚠️ Reached only by a component whose type declares
     * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.FrameVisibility#ALWAYS}: the
     * default is that an unseen entity does no frame work at all, which is more aggressive than
     * Unreal. This is the rate for the ones that opted out of that.
     */
    public static final int UNSEEN_RATE = 4;

    /** Beyond this evaluation rate, interpolating looks worse than freezing. Unreal's default is 4. */
    public static final int MAX_RATE_FOR_INTERPOLATION = 4;

    /**
     * The global switch — Unreal's {@code a.URO.Enable}.
     *
     * <p>Off means every entity evaluates every frame, which is exactly what this project did before
     * this class existed. It is here for two reasons and both are real: the benchmark has to be able
     * to measure the same scene with and without, and a host that finds the tiers wrong for its game
     * needs a way out that is not "edit the mod".
     */
    private static volatile boolean enabled = true;

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Spreads this entity's update frames away from its neighbours'. See the class javadoc. */
    private final int shift;

    private float[] thresholds = DEFAULT_THRESHOLDS;

    private int updateRate = 1;
    private int evaluationRate = 1;
    /** See {@link #tier()}. */
    private int tier;

    private boolean interpolate;
    private boolean skipUpdate;
    private boolean skipEvaluation;
    private int skippedUpdateFrames;
    private int skippedEvalFrames;

    /** Time skipped and not yet handed over, as a negative number. Unreal's TickedPoseOffestTime. */
    private float owedTime;
    /** What {@link #additionalTime()} hands the graph on the frame that does run. */
    private float additionalTime;

    /** Whether anything drew this entity on the previous pass — a false→true edge forces a full one. */
    private boolean wasSeen;
    /**
     * The first pass is always a full one: nothing has drawn this entity yet, so there is no
     * measurement to choose a tier from and no pose worth trailing towards.
     */
    private boolean forceFull = true;

    public ESUpdateRate(int shift) {
        // & rather than %: a negative id would otherwise stagger the wrong way, and the low bits are
        // exactly as well distributed as the whole number for this purpose
        this.shift = shift & 0xFFFF;
    }

    // ---- policy ----

    /**
     * Replaces the tier boundaries. {@code {}} disables throttling for anything on screen.
     *
     * <p>Must be descending: the first threshold the measurement exceeds decides the tier, so an
     * ascending list would put everything in tier 0 and read as "the feature is off".
     */
    public void setThresholds(float... descendingScreenRadiiSquared) {
        for (int i = 1; i < descendingScreenRadiiSquared.length; i++) {
            if (descendingScreenRadiiSquared[i] >= descendingScreenRadiiSquared[i - 1]) {
                throw new IllegalArgumentException(
                        "thresholds must descend, got " + Arrays.toString(descendingScreenRadiiSquared));
            }
        }
        this.thresholds = descendingScreenRadiiSquared.clone();
    }

    // ---- the decision ----

    /**
     * Chooses this frame's rates. Called once per entity per frame, before anything reads them.
     *
     * @param frameCounter          monotonic; {@code ESFrameDriver.frame()}
     * @param deltaSeconds          this frame's real elapsed time
     * @param seen                  whether anything drew this entity recently
     * @param screenRadiusSquared   how big it is on screen — {@link ESScreenProjection}. Zero for an
     *                              entity nothing has measured yet, which reads as "smallest tier"
     *                              and is why {@code seen} is checked first
     */
    public void advance(int frameCounter, float deltaSeconds, boolean seen, float screenRadiusSquared) {
        boolean force = forceFull || (seen && !wasSeen);
        forceFull = false;
        wasSeen = seen;
        if (force || !enabled) {
            // Not "rate 1 this frame": the counters have to be cleared too, or the very next frame
            // can decide it is already overdue and force a second full one.
            tier = 0;
            setTrailMode(deltaSeconds, 1, 1, false, frameCounter, true);
            return;
        }
        if (!seen) {
            tier = thresholds.length + 1;
            setTrailMode(deltaSeconds, UNSEEN_RATE, UNSEEN_RATE, false, frameCounter, false);
            return;
        }
        int desired = thresholds.length + 1;
        for (int i = 0; i < thresholds.length; i++) {
            if (screenRadiusSquared > thresholds[i]) {
                desired = i + 1;
                break;
            }
        }
        tier = desired - 1;
        setTrailMode(deltaSeconds, desired, desired, true, frameCounter, false);
    }

    /**
     * Re-decides the frame {@link #advance} just decided unseen, because something draws the entity after all (the
     * renderer's catch-up): a full frame, as the unseen-to-seen edge would have forced on the next one. Not a second
     * {@code advance}: the time the unseen decision put by for this frame is taken back first, or the frame would be
     * handed over twice through {@link #additionalTime()}.
     *
     * @param deltaSeconds the same seconds {@code advance} was given for this frame
     */
    public void drawnAfterAll(int frameCounter, float deltaSeconds) {
        if (skipUpdate) {
            owedTime += deltaSeconds;
        }
        forceFull = false;
        wasSeen = true;
        tier = 0;
        setTrailMode(deltaSeconds, 1, 1, false, frameCounter, true);
    }

    /**
     * <b>Which size bracket the entity fell in this frame</b>: 0 for the biggest on screen (and for
     * a forced full frame), one more per threshold crossed downwards, and one past the last for an
     * entity nothing is drawing.
     *
     * <p>This is what stands in for a mesh LOD level: a skeletal control's LOD threshold
     * ({@code SkeletalControlAlpha.lodThreshold}) is compared against it, exactly as Unreal
     * compares its against {@code GetPredictedLODLevel()}. The renderer has no mesh LODs; the one
     * per-entity size measurement it does make is this one.
     */
    public int tier() {
        return tier;
    }

    /**
     * Unreal's {@code FAnimUpdateRateParameters::SetTrailMode}, line for line.
     *
     * <p>"Trail" because the displayed pose trails the evaluated one. Unreal's other mode
     * (LookAhead) exists for root motion driven from the animation itself, where trailing would make
     * the character's position lag its own movement; we do not have that case yet, and half of it
     * would be worse than none.
     */
    private void setTrailMode(
            float deltaSeconds,
            int newUpdateRate,
            int newEvaluationRate,
            boolean interpolateSkipped,
            int frameCounter,
            boolean reset) {
        updateRate = Math.max(newUpdateRate, 1);
        // a multiple, so a frame that evaluates has always just been updated — evaluating a graph
        // that was not advanced produces the pose it already had, at the price of producing it
        evaluationRate = Math.max((newEvaluationRate / updateRate) * updateRate, 1);
        interpolate = interpolateSkipped && evaluationRate < MAX_RATE_FOR_INTERPOLATION;

        long counter = Integer.toUnsignedLong(frameCounter) + shift;
        skipUpdate = counter % updateRate > 0;
        skipEvaluation = counter % evaluationRate > 0;

        skippedUpdateFrames = skipUpdate ? skippedUpdateFrames + 1 : 0;
        skippedEvalFrames = skipEvaluation ? skippedEvalFrames + 1 : 0;
        // ⚠️ the anti-deadlock. As the rate changes — because the entity moved — the counter
        // arithmetic can step over the update frame indefinitely.
        if (reset || skippedUpdateFrames >= updateRate || skippedEvalFrames >= evaluationRate) {
            skipUpdate = false;
            skipEvaluation = false;
            skippedUpdateFrames = 0;
            skippedEvalFrames = 0;
        }

        additionalTime = 0f;
        if (skipUpdate) {
            owedTime -= deltaSeconds;
        } else if (owedTime < 0f) {
            additionalTime = -owedTime;
            owedTime = 0f;
        }
    }

    // ---- what the frame pass asks ----

    /** Whether the graph is advanced this frame — playheads, transitions, the Event Graph. */
    public boolean shouldUpdate() {
        return !skipUpdate;
    }

    /** Whether a pose is produced this frame. Never true on a frame that did not update. */
    public boolean shouldEvaluate() {
        return !skipEvaluation;
    }

    /**
     * Extra seconds owed from frames that were skipped, to be added to this frame's step.
     *
     * <p>Only ever non-zero on a frame that updates. See the class javadoc for what dropping it
     * looks like.
     */
    public float additionalTime() {
        return additionalTime;
    }

    /**
     * How far the displayed pose moves towards the evaluated one this frame; 1 means "arrive".
     *
     * <p>{@code 1 / (rate - skipped)} rather than a fixed fraction, so the displayed pose arrives
     * exactly on the frame before the next evaluation instead of easing forever and never getting
     * there ({@code GetInterpolationAlpha}, {@code SkinnedMeshComponent.cpp:6154}).
     */
    public float interpolationAlpha() {
        if (!interpolate || evaluationRate <= 1) {
            return 1f;
        }
        float framesToNextEval = evaluationRate - skippedEvalFrames;
        if (framesToNextEval <= 1f) {
            return 1f;
        }
        return Math.clamp(1f / framesToNextEval, 0f, 1f);
    }

    /** Whether skipped frames are blended rather than frozen. */
    public boolean interpolating() {
        return interpolate && evaluationRate > 1;
    }

    public int updateRate() {
        return updateRate;
    }

    public int evaluationRate() {
        return evaluationRate;
    }

    @Override
    public String toString() {
        return "ESUpdateRate(update=" + updateRate + " eval=" + evaluationRate + " interp=" + interpolate + " skipped="
                + skippedEvalFrames + ")";
    }
}
