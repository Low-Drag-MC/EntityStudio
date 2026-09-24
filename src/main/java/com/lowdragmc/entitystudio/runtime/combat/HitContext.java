package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where the damage happening right now came from</b> — the one thing the receiving side could
 * not ask.
 *
 * <h2>⚠️⚠️⚠️ Why it exists</h2>
 *
 * <p>Because our own damage is <b>spelled exactly like the world's</b>. {@code DamageSources.of}
 * hands Minecraft a {@code playerAttack}, a {@code mobAttack} or a {@code generic}, which is the
 * right thing to do — the author picks the damage type and other mods read it — and it leaves
 * {@code LivingIncomingDamageEvent} with no way to tell an authored sword window from a creeper. A
 * body that wants to parry only real attacks, a boss that ignores fall damage for a phase, a shield
 * that answers a blade and not a poison: none of them could be written.
 *
 * <h2>How</h2>
 *
 * <p>A per-thread static, set for the duration of one synchronous {@code hurt()} call and put down
 * in a {@code finally}. That is not a shortcut and there are two of this exact shape here already —
 * {@code PlainBodyTarget.computing} and {@code AbilitySystemComponent.computedHit}, both of which
 * this absorbs. {@code hurt()} is synchronous and server-side, so the window <i>is</i> the call;
 * a field on an instance would not do, because the code that needs to read it (a Forge event
 * handler) has no way to reach the instance.
 *
 * <p>⚠️ <b>Per thread</b>, because a hit is delivered on both sides: the client's own sweep opens a
 * context on the client thread, and in single player that thread shares this class with the server
 * — one static between them let a client delivery closing its scope overwrite the server's in the
 * middle of a {@code hurt()}, and our computed damage then read as new and lost its armour twice.
 *
 * <p>⚠️ <b>Absence is meaningful</b>: no context means the world did it. That is why
 * {@link #originNow()} answers {@link Origin#VANILLA} rather than null — "nobody said" and "the
 * world" are the same fact, and a null would make every caller write the same ternary.
 *
 * <h2>⚠️⚠️ Nesting inherits the hit</h2>
 *
 * <p>An attack window produces a {@link Hit}, a graph hears it, and the graph applies an effect or
 * an {@code Apply Damage} — so by the time {@code hurt()} is called the hit is two frames up the
 * stack. {@link #enter} therefore carries the outer context's hit into the inner one when the inner
 * has none of its own. Without it a defender could be told "an effect damaged you" and never which
 * swing it was, which is most of what a hit reaction needs.
 *
 * <p>⚠️ <b>Only into damage to the body that hit struck.</b> The defender hears the hit too, and a
 * riposte it deals from inside {@code On Take Hit} is not that swing: carried into it, the attacker
 * would be told it was hit in the defender's shield by its own window.
 */
public final class HitContext {

    /** What produced the damage. */
    public enum Origin {
        /** Nobody here — the world, another mod, fall damage, a creeper. */
        VANILLA,
        /** An attack window swept and found a body: a montage's notify, Attack Overlap, Attack Sweep. */
        ATTACK_WINDOW,
        /** A gameplay effect's damage, whether instant or a periodic bite. */
        EFFECT,
        /** An {@code Apply Damage} node, with no window and no effect behind it. */
        SCRIPT
    }

    /**
     * ⚠️ Static and unguarded, deliberately — see the class note. One synchronous call, opened and
     * closed by {@link #enter}'s try-with-resources, and one per thread.
     */
    private static final ThreadLocal<HitContext> CURRENT = new ThreadLocal<>();

    private final Origin origin;
    @Nullable
    private final DamageSource source;
    @Nullable
    private final Hit hit;
    @Nullable
    private final EffectSpec spec;
    private final boolean computed;

    private HitContext(Origin origin, @Nullable DamageSource source, @Nullable Hit hit,
                       @Nullable EffectSpec spec, boolean computed) {
        this.origin = origin;
        this.source = source;
        this.hit = hit;
        this.spec = spec;
        this.computed = computed;
    }

    /**
     * Opens a context for damage about to be dealt to {@code victim}, for the duration of the block.
     * The hit of the context around it carries in when it struck {@code victim} — see the class note.
     *
     * <p>⚠️ <b>Closed by try-with-resources, and the previous one is restored rather than cleared.</b>
     * These nest — a window's hit delivery wraps a graph run, which wraps an effect, which wraps the
     * {@code hurt()} — and a close that wrote null would end the outer one as well, leaving the rest
     * of a swing looking like the world did it.
     */
    public static Scope enter(Origin origin, @Nullable DamageSource source, @Nullable Entity victim,
                              @Nullable EffectSpec spec, boolean computed) {
        HitContext previous = CURRENT.get();
        Hit outer = previous == null ? null : previous.hit;
        Hit inherited = outer != null && victim != null && outer.target() == victim ? outer : null;
        return open(new HitContext(origin, source, inherited, spec, computed), previous);
    }

    /** Opens a context naming only what produced the damage — a window's delivery, a graph run. */
    public static Scope enter(Origin origin, @Nullable Hit hit) {
        HitContext previous = CURRENT.get();
        Hit carried = hit != null ? hit : (previous == null ? null : previous.hit);
        return open(new HitContext(origin, null, carried, null, false), previous);
    }

    private static Scope open(HitContext context, @Nullable HitContext previous) {
        CURRENT.set(context);
        return () -> CURRENT.set(previous);
    }

    /** What {@link #enter} hands back; closing it restores whatever was in force before. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    /** The context in force, or null when the world is doing the damage. */
    @Nullable
    public static HitContext current() {
        return CURRENT.get();
    }

    /** What produced the damage in force — {@link Origin#VANILLA} when nothing of ours did. */
    public static Origin originNow() {
        HitContext now = CURRENT.get();
        return now == null ? Origin.VANILLA : now.origin;
    }

    /** The attack window's hit behind the damage in force, or null — see the note about nesting. */
    @Nullable
    public static Hit hitNow() {
        HitContext now = CURRENT.get();
        return now == null ? null : now.hit;
    }

    /**
     * <b>Whether the number on {@code source} is already the answer</b>, worked out by a formula
     * that has read this body's own armour.
     *
     * <p>⚠️ This is what {@code PlainBodyTarget.isOurComputedHit} and
     * {@code AbilitySystemComponent.isOwnComputedHit} both were: the incoming pipeline must let such
     * a hit through untouched, or the mitigations come off twice. Measured when it was not: nine
     * damage against three armour arrived as 5.856 instead of 6.
     *
     * <p>⚠️ Compared by <b>identity</b> against the source being delivered, not merely "a context is
     * open": a graph answering a hit may damage somebody else entirely from inside the same window,
     * and that second hit is a fresh one nobody has computed.
     */
    public static boolean isComputed(@Nullable DamageSource against) {
        HitContext now = CURRENT.get();
        return now != null && now.computed && now.source != null && now.source == against;
    }

    public Origin origin() {
        return origin;
    }

    @Nullable
    public Hit hit() {
        return hit;
    }

    @Nullable
    public EffectSpec spec() {
        return spec;
    }

    /** ⚠️ Tests only — a context left open by a throw would otherwise poison every later hit. */
    public static void clearForTests() {
        CURRENT.remove();
    }
}
