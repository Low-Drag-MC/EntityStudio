package com.lowdragmc.entitystudio.core.effects;

/**
 * <b>An effect that is currently on somebody</b> — Unreal's {@code FActiveGameplayEffect}
 * ({@code GameplayEffect.h:1489}).
 *
 * <p>{@link EffectDef} is the asset, {@link EffectSpec} is one use of it being prepared, and this is
 * that use <i>living on a body</i>: with a handle, a clock, a stack count, and the modifiers it put
 * into the target's aggregators so that they can be taken out again.
 *
 * <h2>⚠️⚠️⚠️ Three states, not two</h2>
 *
 * <p>Applied, <b>inhibited</b>, removed. Unreal's header is explicit about the middle one
 * ({@code GameplayEffectComponent.h:45-52}): an inhibited effect is <b>not removed</b> — it stays on
 * the body, dormant, with its modifiers pulled out of the aggregators, and may be un-inhibited later
 * without being reapplied. That is how "your regeneration is suspended while you are stunned" works
 * without the regeneration losing its remaining duration, its stacks, or its identity.
 *
 * <p>Treating inhibition as removal is the natural mistake and produces a game where a stun resets
 * every buff's timer.
 */
public final class ActiveEffect {

    private final int handle;
    private final EffectSpec spec;
    /** Who applied it, for {@link Stacking.Type#AGGREGATE_BY_SOURCE}; {@code 0} for nobody. */
    private final int sourceId;

    private float remainingSeconds;
    private float untilNextTick;
    private int stacks = 1;
    private boolean inhibited;
    /**
     * The magnitudes currently installed on the body, for an effect that re-reads its captures
     * ({@link EffectDef#readsLiveAttributes()}).
     *
     * <p>⚠️⚠️ Held so that a live effect can be re-evaluated every tick and <b>reinstalled only when
     * the answer moved</b>. Reinstalling unconditionally would work, and would mark every attribute
     * it touches dirty on every tick — which this layer replicates declaratively, so it would put a
     * packet on the wire per live effect per tick for a number that had not changed.
     *
     * <p>⚠️ Null until the first install, and null for the overwhelming majority of effects, which
     * snapshot and therefore never need it.
     */
    @org.jetbrains.annotations.Nullable
    private float[] installedMagnitudes;

    public ActiveEffect(int handle, EffectSpec spec, int sourceId, float durationSeconds, float periodSeconds) {
        this.handle = handle;
        this.spec = spec;
        this.sourceId = sourceId;
        this.remainingSeconds = durationSeconds;
        this.untilNextTick = periodSeconds;
    }

    public int handle() {
        return handle;
    }

    public EffectSpec spec() {
        return spec;
    }

    public EffectDef def() {
        return spec.def();
    }

    public int sourceId() {
        return sourceId;
    }

    /** Seconds left; meaningless for an infinite effect, which never reads it. */
    public float remainingSeconds() {
        return remainingSeconds;
    }

    public void setRemainingSeconds(float seconds) {
        this.remainingSeconds = seconds;
    }

    public void tickDown(float seconds) {
        remainingSeconds -= seconds;
    }

    /** Seconds until the next periodic execution. */
    public float untilNextTick() {
        return untilNextTick;
    }

    public void setUntilNextTick(float seconds) {
        this.untilNextTick = seconds;
    }

    public int stacks() {
        return stacks;
    }

    public void setStacks(int count) {
        this.stacks = Math.max(0, count);
    }

    /** What is installed right now, or null if nothing has been — see {@link #installedMagnitudes}. */
    @org.jetbrains.annotations.Nullable
    float[] installedMagnitudes() {
        return installedMagnitudes;
    }

    void setInstalledMagnitudes(@org.jetbrains.annotations.Nullable float[] magnitudes) {
        this.installedMagnitudes = magnitudes;
    }

    /**
     * ⚠️ Dormant, not gone. Its modifiers are out of the aggregators and its ticks are suspended,
     * but its duration, its stacks and its handle are all still here.
     */
    public boolean isInhibited() {
        return inhibited;
    }

    public void setInhibited(boolean inhibited) {
        this.inhibited = inhibited;
    }

    @Override
    public String toString() {
        return "ActiveEffect{" + def().id() + " #" + handle
                + (stacks > 1 ? " ×" + stacks : "")
                + (inhibited ? " inhibited" : "")
                + (def().duration() == EffectDuration.HAS_DURATION ? " " + remainingSeconds + "s left" : "")
                + "}";
    }
}
