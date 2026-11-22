package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The Wither Queen's combo table — every move she has, as data: which clip it plays, which input asks for it, what it
 * needs to have just happened, and what it leaves behind for the next one.
 *
 * <pre>
 *   move                  input                           plays        then
 *   Normal A              tap attack ×4                   attacka1 → attacka2 → attacka3 → attacka4_b
 *   Normal B              tap ×3, then hold attack        attacka1 → attacka2 → attacka3 → attacka4_a
 *   Double slash          hold attack                     skills4      the next tap is attacka3
 *   Dash attack           tap attack, sprint held         dash
 *   Scythe throw          hold attack, sprint held        skills1      the next tap is attacka3
 *   Small laser           tap attack, crouch held         skills6
 *   Big laser             hold attack, crouch held        skills2      the next tap is attacka3
 *   Skill A               tap skill                       skills3
 *   Skill B (summon)      tap skill, sprint held          skills7
 *   Skill C               tap skill, crouch held          skills5
 *   Ultimate              hold skill                      skillsx
 * </pre>
 *
 * <p>Each row is a move — a box — of one of her two combo graphs (doc 57 §11): the attack key's and the skill
 * key's, each run by one Gameplay Ability ({@link #ATTACK_ABILITY}, {@link #SKILL_ABILITY}). The input context turns
 * "tap the attack key with sprint held" into {@link #SPRINT_ATTACK_TAP}, and the graph's arrows ({@link #WAYS}) say
 * what that press does: from nothing, the entry's arrow for it starts the combo; while a move plays, the move's own
 * arrow for it in its combo window — the chain's {@link #NEXT}; another string's key, the entry's, at the move's cancel
 * point; the move's own key outside its window, nothing until the window and the cancel point are past, then what
 * {@link #LATE_PRESS} says — the chain over, or the move over again. A press before the cancel point waits for it: the
 * press is taken early and the next move starts at the right frame, which is what a queued combo feels like.
 *
 * <p>The ultimate is no box: it is aimed on the ground before it plays, a circle the camera moves, and is its own
 * ability ({@link #ULTIMATE_ABILITY}) under the skill key's.
 *
 * <p>The windows every move carries, on notify tracks of their own — Committed, Next and Attack, and VFX and Cast on a
 * move that has them — because they overlap and a track holds windows that do not:
 *
 * <ul>
 *   <li>Attack — an Attack Window over every stretch the blade swings ({@link Move#blows}): the volume on
 *       {@link #WEAPON_COLLIDER} swept, and whatever it meets hurt by {@link Move#damage}. And a beam's
 *       ({@link Move#beam}), over a box of its own, striking again for as long as something stays in it.</li>
 *   <li>VFX — the Photon FX a move shows ({@link Move#fx}).</li>
 *   <li>Cast — a Montage Notify its ability answers: a heal ({@link Move#heal}).</li>
 *   <li>Committed — from the start to {@link Move#committedUntil}, the move's own {@code state.committed.ares.*} tag:
 *       what the dodge, the block and a parry wait out of a skill, and the ultimate out of anything. Its end is the
 *       move's cancel point, a Combo Cancel Point on the same track. For a combo's move the tag is not a window on its
 *       montage: its box holds it ({@code ComboMove.committedTags}) from the very instant it starts, and lets go of it
 *       at the cancel point before the move waiting there goes on — so what waited goes first, and there is no frame
 *       between one move's and the next's. The ultimate's is on its montage.</li>
 *   <li>Next — a combo window over {@link #CHAIN_OPEN}…{@link Move#chainUntil}: a tap now continues the chain; a tap
 *       after it starts the chain over, from the entry.</li>
 * </ul>
 *
 * <p>Who waits for whom:
 *
 * <pre>
 *   a press in the combo playing           the move's cancel point — the end of its committed part
 *   the other key's combo, while one plays  its recovery: the Interruptible Window from its cancel point (doc 57),
 *                                           waiting up to {@link #MOVE_BUFFER_SECONDS}
 *   either combo, while the dodge, a parry or a stagger plays — their recovery, the same way
 *   state.committed.ares                    the ultimate waits until nothing under it is held
 *     .attack.&lt;move&gt;                       an attack's — the block cuts it; the dodge only in its recovery
 *     .firm.skill.&lt;move&gt; .firm.skill.starting a skill's — the dodge and the block wait for it
 *     .firm.dodge.travel .firm.dodge.starting the dodge's — the block waits for it too
 *     .firm.parry.swing  .firm.parry.starting a parry's — and for this
 *     .firm.hit.stagger  .firm.hit.starting   a blow's stagger — and for this; only the next blow cuts it
 *     .reaction                             a dodge, a block or a parry waiting: the ultimate goes after it
 * </pre>
 *
 * <p>At a cancel point, in this order: the move lets go of its committed tag — a press waiting for a window there goes
 * first (the framework tries those before the change is told: a dodge pressed to take the queued move back), then what
 * waits on the tag (a dodge, a block or a parry behind a skill; the ultimate behind anything), and only if the combo is
 * still going does its queued move go on. Both cut the combo, so a queued move does not come out after them.
 *
 * <p>When a move may be cut short is its montage's (doc 57): Interruptible Windows on every one — on an attack, the
 * block, a parry, a reaction and the boss's own over the whole of it ({@link #CUT_AN_ATTACK_ANY_TIME}), the dodge and
 * the skill key's combo over its recovery, from its cancel point; on a skill, the boss's over the whole of it and the
 * attack key's combo and a reaction over its recovery. A dodge pressed before that waits up to
 * {@link #DODGE_BUFFER_SECONDS} for the recovery to let it in. Her big laser is no exception: committed until the beam
 * has settled (5.72 s of a 6.25 s clip), it may be dodged out of for its last half second.
 *
 * <p>One press waits for a window at a time — the last. The framework keeps one (doc 57 §4.4): a dodge pressed after a
 * skill that waits behind an attack takes the skill back, as it takes back the attack's next stage.
 *
 * <p>The {@code starting} tags close a gap of one frame. A committed window that opens at 0 only opens at the first
 * update after the play — one frame on the player's client, one tick on the server — and in between nothing would be
 * held: what waits behind the window would take that frame and cut the new one on its first. So the dodge, a parry, a
 * stagger and the ultimate hold their {@code starting} tag from the moment they are let go until their own window has
 * opened. The combos' moves need none: each holds its committed tag itself from the instant it starts (see "Committed"
 * above).
 *
 * <p>And a waiter asks again before it goes. One removal tells every waiter in turn — the last to start waiting first —
 * with the count it had when it happened, as Unreal's does: so when a skill's committed part ends with a dodge and the
 * ultimate both waiting, the one told second is told "gone" after the other has already put its own tag there. Every
 * wait here keeps listening and checks the tag is really gone before it plays.
 *
 * <p>The block holds nothing committed: it is a stance, and a move or a dodge made out of it cuts it at once — the
 * combos cancel it, raised or waiting behind a skill, as they start; the key still held raises it again when the combo
 * is over ({@link AresWitherQueenInput}).
 *
 * <p>The committed window of a stage of the chain ends at the frame the next stage begins from. Measured, not chosen:
 * {@code attacka2}'s first frame is exactly {@code attacka1}'s pose at 1.050 s, {@code attacka3}'s is
 * {@code attacka2}'s at 0.800 s, and {@code attacka4_a}'s is {@code attacka3}'s at 0.750 s (by a pose metric over the
 * sixteen body joints and the weapon's two ends, to within 0.003 of a block). Each of those frames is under a tenth of
 * a second after the stage's blow, and a tenth either side of it the weapon is already half a block to a block and a
 * half out — so a queued stage handing over there is seamless, and anywhere else is a cross-fade. The rest of each clip
 * is the swing coming back to the idle, which is what plays when nothing was pressed.
 *
 * <p>The three heavy moves that "continue with the third attack" have no such frame — none of {@code skills1},
 * {@code skills2} or {@code skills4} passes anywhere near {@code attacka3}'s first pose — so they hand over by
 * cross-fade, and their {@link #NEXT} window runs to the end of the clip: a tap anywhere in them asks for the third
 * stage.
 */
public final class AresMoves {

    private AresMoves() {}

    // ---- the input tags her keys press — one per way of pressing a key: the standard attack and skill for the plain
    // tap, her own under them for the rest ----

    public static final String ATTACK_TAP = EsGameplayTags.INPUT_ATTACK.name();
    public static final String ATTACK_HOLD = ATTACK_TAP + ".hold";
    public static final String SPRINT_ATTACK_TAP = ATTACK_TAP + ".sprint_tap";
    public static final String SPRINT_ATTACK_HOLD = ATTACK_TAP + ".sprint_hold";
    public static final String CROUCH_ATTACK_TAP = ATTACK_TAP + ".crouch_tap";
    public static final String CROUCH_ATTACK_HOLD = ATTACK_TAP + ".crouch_hold";
    public static final String SKILL_TAP = EsGameplayTags.INPUT_SKILL.name();
    public static final String SPRINT_SKILL_TAP = SKILL_TAP + ".sprint_tap";
    public static final String CROUCH_SKILL_TAP = SKILL_TAP + ".crouch_tap";
    /**
     * The skill key held: the ultimate — an event, not an input tag ({@link #startsByEvent}), and not under the skill's
     * tag, which a gameplay event would reach the skill's combo through as well.
     */
    public static final String SKILL_HOLD = "event.ares.skill_hold";
    /** The dodge — its magnitude is which way: see {@link #DODGE_SECTIONS}. */
    public static final String DODGE = "event.ares.dodge";
    // ---- the tags ----

    /**
     * Held by every combo, the ultimate, the dodge, the block and a parry while it runs — waiting or playing. The
     * standard {@code state.acting}, as the ability names below are the standard ones: what she is and does is said in
     * the words every project uses, and only what is hers alone is under {@code ares}.
     */
    public static final String ACTING = EsGameplayTags.STATE_ACTING.name();
    /** Under which a move's cooldown is held, {@code cooldown.ares.<move>} — see {@link Move#cooling}. */
    public static final String COOLDOWN = "cooldown.ares";
    /**
     * Held by whatever has her in the air — a combo playing a move that flies, the ultimate — a loose tag each side
     * holds for itself and tells nobody, so that the last of them to let go, and only that one, lands her. See
     * {@link Move#flies}.
     */
    public static final String FLYING = "state.ares.flying";
    /**
     * Every committed window of hers is under this, so "wait for whatever is committed" is one tag — her own part of
     * the standard {@code state.committed}, whose parts are each move set's to name.
     */
    public static final String COMMITTED = EsGameplayTags.STATE_COMMITTED.name() + ".ares";
    /** An attack's committed windows — what the dodge and the block cut. */
    public static final String ATTACK_COMMITTED = COMMITTED + ".attack";
    /**
     * What the dodge and the block wait for instead of cutting: a skill's committed part, the dodge's, a parry's and a
     * stagger's — one tag, so that each of them waits on one thing.
     */
    public static final String FIRM_COMMITTED = COMMITTED + ".firm";

    public static final String SKILL_COMMITTED = FIRM_COMMITTED + ".skill";
    public static final String DODGE_COMMITTED = FIRM_COMMITTED + ".dodge";
    /** The dodge's committed windows — the stretch of each direction its travel is spent over. */
    public static final String DODGE_TRAVEL = DODGE_COMMITTED + ".travel";
    /**
     * A dodge, a block or a parry waiting behind a skill. Under {@link #COMMITTED}, so the ultimate pressed meanwhile
     * waits for it too: a reaction goes first.
     */
    public static final String REACTION_WAITING = COMMITTED + ".reaction";

    /**
     * Held from the play until the run's own committed window has opened — see the class comment. One per kind,
     * beside its windows: under the tag the run's waiters watch, and not under the run's own window, whose opening is
     * what lets it go.
     */
    public static String startingTag(String kindCommitted) {
        return kindCommitted + ".starting";
    }

    /** The attack key's combo — every attack-key move, one ability running its graph. */
    public static final String ATTACK_ABILITY = EsGameplayTags.ABILITY_ATTACK.name();
    /** The skill key's combo — and under it, the ultimate. */
    public static final String SKILL_ABILITY = EsGameplayTags.ABILITY_SKILL.name();
    /** The ultimate: the skill key held, aimed on the ground, its own ability. */
    public static final String ULTIMATE_ABILITY = EsGameplayTags.ABILITY_SKILL_ULTIMATE.name();

    public static final String DODGE_ABILITY = EsGameplayTags.ABILITY_DODGE.name();
    public static final String BLOCK_ABILITY = EsGameplayTags.ABILITY_BLOCK.name();

    /**
     * Held for as long as the block is up — a loose tag from the moment it is raised to the moment the key is let go;
     * not while it waits behind a skill, and not while it comes down.
     */
    public static final String BLOCKING = EsGameplayTags.STATE_GUARD_BLOCKING.name();
    /** The opening of the block — the part a blow landing in would be parried rather than blocked. */
    public static final String PARRY = EsGameplayTags.STATE_GUARD_PARRY_WINDOW.name();

    /**
     * How long a chain window stays open past the frame the next stage starts from. Short: a stage started later than
     * that starts from a pose further and further from the one it was drawn to follow, and past it a tap starts a new
     * chain instead.
     *
     * <p>A chain has one place to wait in: a press made while the next stage already waits for the cancel point does
     * nothing (the first press of a queued combo wins). Four taps are four presses each made while the stage before
     * them plays — and a hold for Normal B's ending made while the third stage still waits does nothing the same way.
     */
    public static final float CHAIN_GRACE = 0.2f;
    /** Where a chain window opens — a tick into the clip, so the window's start is crossed rather than landed on. */
    public static final float CHAIN_OPEN = 0.02f;
    /** {@link Move#chainUntil} for a window that runs to the end of the clip. */
    public static final float TO_THE_END = -1f;
    /** {@link Move#chainUntil} for a move with no {@link #NEXT} window — no chain goes on from it. */
    public static final float NO_CHAIN = 0f;

    /** A tap now continues the chain: {@link #CHAIN_OPEN} to the move's {@link Move#chainUntil}. */
    public static final String NEXT = "next";

    /**
     * How long a combo's press waits for what it would cut to let it in — the other key's combo, the dodge, a parry,
     * a stagger, each in its recovery: as long as the framework keeps one ({@code AbilitySettings.MAX_BUFFER_SECONDS}),
     * which covers every committed part of hers but three: the ultimate's (8.7 s), Normal B's last blow (7.73) and the big
     * laser (5.72) — a press of the other key made early in those is dropped.
     */
    public static final float MOVE_BUFFER_SECONDS = 5f;

    public enum Kind {
        /** An attack-key move: the dodge and the block cut it. */
        ATTACK(ATTACK_ABILITY, ATTACK_COMMITTED),
        /** A skill-key move: the dodge and the block wait for it. */
        SKILL(SKILL_ABILITY, SKILL_COMMITTED);

        final String abilityTag;
        final String committedTag;

        Kind(String abilityTag, String committedTag) {
            this.abilityTag = abilityTag;
            this.committedTag = committedTag;
        }

        /** The ability that runs this key's combo. */
        public String abilityTag() {
            return abilityTag;
        }

        /** What a run of this kind holds between its play and its window — see {@link #startingTag}. */
        public String startingTag() {
            return AresMoves.startingTag(committedTag);
        }
    }

    /**
     * One row.
     *
     * @param name           the asset suffix — {@code "Light1"} is {@code <prefix>Light1}
     * @param clip           the animation, by its name in the file
     * @param kind           attack key or skill key
     * @param event          the tag that asks for it: an input tag, or the event of a move started by one
     * @param committedUntil seconds: the end of the part nothing may cut into — its cancel point, where a
     *                       move pressed during it starts
     * @param chainUntil     where its {@link #NEXT} window closes — it opens at {@link #CHAIN_OPEN};
     *                       {@link #TO_THE_END} for the end of the clip, {@link #NO_CHAIN} for none
     * @param flies          whether its clip rises or falls, so that it is played in flying — Unreal's answer
     *                       to root motion that rises: walking puts a body back on its floor after every move
     *                       and falling leaves the height to gravity
     * @param blendIn        how fast it takes the body over; short for a stage that starts from the
     *                       very pose the one before it hands over at
     * @param turning        whether the camera and the keys may still turn her while it carries her —
     *                       her mover lets them ({@code allowTurnDuringRootMotion}), so every attack can
     *                       be aimed as it swings, and a move that must not be says so on its play
     * @param damage         what one of its blows is worth, to whatever the blade meets
     * @param blows          where the blade swings — see {@link Blow}; none for a move with nothing in
     *                       its hands to hit with
     * @param beam           a beam it casts — see {@link Beam}; null for none
     * @param fx             the Photon FX it shows, each over a stretch of its clip — see {@link Fx}
     * @param heal           the health it gives her back, and when — see {@link Heal}; null for none
     * @param aimed          aimed on the ground before it plays, and what happens where — see {@link Aimed};
     *                       null for a move that is not
     * @param trails         cast, it leaves the ghost trail behind her ({@link #GHOST_TRAIL}) for
     *                       {@link #GHOST_TRAIL_SECONDS} — or that long again, cast while it shows
     * @param cooldown       seconds it cools down for once committed — see {@link #cooling}; 0 for none
     */
    public record Move(
            String name,
            String clip,
            Kind kind,
            String event,
            float committedUntil,
            float chainUntil,
            boolean flies,
            float blendIn,
            RootMotionTurn turning,
            float damage,
            List<Blow> blows,
            @Nullable Beam beam,
            List<Fx> fx,
            @Nullable Heal heal,
            @Nullable Aimed aimed,
            boolean trails,
            float cooldown,
            @Nullable Track track) {

        /** The same move, played with {@code turning}. */
        public Move turning(RootMotionTurn turning) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, aimed on the ground first — see {@link Aimed}. */
        public Move aimed(Aimed aimed) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, turning after its tracked target as it plays — see {@link Track}. */
        public Move tracking(Track track) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, its blade swinging over each {@code from, to} pair, each blow worth {@code damage}. */
        public Move striking(float damage, float... fromTo) {
            List<Blow> windows = new ArrayList<>();
            for (int i = 0; i + 1 < fromTo.length; i += 2) {
                windows.add(new Blow(fromTo[i], fromTo[i + 1]));
            }
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    List.copyOf(windows),
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, casting {@code beam}. */
        public Move beaming(Beam beam) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, showing {@code shown} as well. */
        public Move showing(Fx shown) {
            List<Fx> all = new ArrayList<>(fx);
            all.add(shown);
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    List.copyOf(all),
                    heal,
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, giving her {@code amount} of health back {@code at} seconds in. */
        public Move healing(float at, float amount) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    new Heal(at, amount),
                    aimed,
                    trails,
                    cooldown,
                    track);
        }

        /** The same move, leaving the ghost trail behind her as it is cast. */
        public Move trailing() {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    true,
                    cooldown,
                    track);
        }

        /**
         * The same move, cooling down for {@code seconds} once it starts — a cooldown effect granting
         * {@link #cooldownTag()} for that long, under which no arrow goes to it (doc 52 §4.18.3 item 2).
         */
        public Move cooling(float seconds) {
            return new Move(
                    name,
                    clip,
                    kind,
                    event,
                    committedUntil,
                    chainUntil,
                    flies,
                    blendIn,
                    turning,
                    damage,
                    blows,
                    beam,
                    fx,
                    heal,
                    aimed,
                    trails,
                    seconds,
                    track);
        }

        /** The tag its cooldown holds — {@code cooldown.ares.<move>}. */
        public String cooldownTag() {
            return COOLDOWN + "." + name.toLowerCase(Locale.ROOT);
        }

        /**
         * The window this move holds while it is committed — its own, under its kind's: what the dodge, the block and a
         * parry wait out of a skill, and the ultimate out of anything (and refuses to restart inside, its own).
         */
        public String committedTag() {
            return kind.committedTag + "." + name.toLowerCase(Locale.ROOT);
        }

        /** Whether a chain goes on from it — whether it has a {@link #NEXT} window. */
        public boolean chained() {
            return chainUntil != NO_CHAIN;
        }

        /** Where its {@link #NEXT} window closes, on a clip {@code duration} long. */
        public float nextUntil(float duration) {
            return chainUntil < 0f ? duration : Math.min(duration, chainUntil);
        }
    }

    private static Move move(
            String name,
            String clip,
            Kind kind,
            String event,
            float committedUntil,
            float chainUntil,
            boolean flies,
            float blendIn) {
        return new Move(
                name,
                clip,
                kind,
                event,
                committedUntil,
                chainUntil,
                flies,
                blendIn,
                RootMotionTurn.MOVER_SETTING,
                0f,
                List.of(),
                null,
                List.of(),
                null,
                null,
                false,
                0f,
                null);
    }

    // ---- the blows ----

    /**
     * The object her blade's volume is on, under the {@code Weapon} joint — an Attack Volume the windows light, and the
     * only thing on her that can hurt anything. Its place and size are the ones the blade was fitted with in the
     * editor: half a block square, stretched 2.23 along the blade and 1.31 across it, three quarters of a block out
     * from the socket.
     */
    public static final String WEAPON_COLLIDER = "weapon_collider";
    /** What every blow's Attack Window is called, which is what {@code On Hit} filters on. */
    public static final String BLOW = "Blow";
    /** What a blow is worth, by what kind of press it took. */
    public static final float LIGHT_DAMAGE = 3f;

    public static final float HEAVY_DAMAGE = 6f;
    public static final float SKILL_DAMAGE = 5f;

    /**
     * One stretch of a clip in which the blade swings — an Attack Window over it, sweeping the weapon's volume, on a
     * notify track of its own.
     *
     * <p>Measured, not watched: the stretches of the clip in which some part of the blade — its centre or either end —
     * moves faster than 30 blocks a second in the rig's own space, two hundredths either side, gaps under a tenth
     * closed, and slivers under a twentieth dropped. Standing still the blade does 1–10; a swing does 50–220. Where the
     * blade and the socket disagree the blade wins, because the blade is what the volume is: {@code skills3} swings
     * four times though its socket spikes once.
     *
     * <p>Where the numbers were not the whole story: {@code attacka1} opens with its blade already moving — the clip
     * was authored to be entered from another, and its first 0.45 is that entry, not a blow; {@code attacka2} is one
     * fast stretch holding three blows at 0.26, 0.45 and 0.60, split between them so that each is a window of its own
     * and can land. The two lasers have none: their blade barely moves (15 and 20 at the most), and a beam wants a
     * volume of its own.
     *
     * <p>And where they were fitted by hand afterwards, the fitting wins: the scythe's flight is two windows, out and
     * back, and the catch none; the summon's swipe is not a blow at all.
     */
    public record Blow(float from, float to) {}

    // ---- beams, what a move shows, and what it gives back ----

    /** What a beam's Attack Window is called, which is what {@code On Hit} filters on. */
    public static final String BEAM = "Laser";
    /** What the big laser's beam is worth each time it strikes. */
    public static final float BEAM_DAMAGE = 3f;
    /**
     * How often a beam strikes what stays in it — five times a second, every fourth tick: fifteen a second at
     * {@link #BEAM_DAMAGE}. Nothing else limits it: an effect's damage is past the hurt cooldown
     * ({@code AbilitySystemComponent.damage} and {@code PlainBodyTarget} zero it), so this is the only rate there is —
     * and every strike is a hurt, with its flash and its sound. Not its push: an effect's damage never shoves, or what
     * it strikes would be driven out of the beam.
     */
    public static final float BEAM_REHIT_SECONDS = 0.2f;

    /**
     * A beam — an Attack Window over a box of its own in her space rather than over the blade: whatever stands in it is
     * struck, and struck again every {@code reHitSeconds} for as long as it stays ({@code AttackRules.reHitSeconds}) —
     * damage over time, inside the shape. A wall between her eyes and what it meets stops it, as it stops a blade.
     *
     * @param halfExtents half the box along her across, up and ahead
     * @param centre      where the box's middle is, from her feet, in her own frame
     */
    public record Beam(float from, float to, Vector3f halfExtents, Vector3f centre, float reHitSeconds, float damage) {}

    /**
     * A Photon FX a move shows, placed in her space and following her: {@code offset} from her feet, turned by
     * {@code rotation} (degrees), {@code scale} all round, played at {@code playRate} — either
     * {@linkplain #once fired once} and left to play itself out (Play Effect), or {@linkplain #over over a stretch} of
     * the clip (a Timed Photon FX window, which may stop it as the stretch ends).
     *
     * @param length how long the stretch is; unused for one fired once
     */
    public record Fx(
            String fx,
            float at,
            float length,
            boolean window,
            Vector3f offset,
            Vector3f rotation,
            float scale,
            float playRate,
            boolean destroyAtEnd) {

        /** Fired {@code at} seconds in, and left to play itself out. */
        public static Fx once(String fx, float at, Vector3f offset, Vector3f rotation, float scale, float playRate) {
            return new Fx(fx, at, 0f, false, offset, rotation, scale, playRate, false);
        }

        /** Shown for {@code length} seconds from {@code at}; {@code destroyAtEnd} stops it as they end. */
        public static Fx over(
                String fx,
                float at,
                float length,
                Vector3f offset,
                Vector3f rotation,
                float scale,
                float playRate,
                boolean destroyAtEnd) {
            return new Fx(fx, at, length, true, offset, rotation, scale, playRate, destroyAtEnd);
        }
    }

    /** The slash the chain's blows leave. */
    public static final String SLASH_FX = "photon:ares_wither_queen/slash";
    /** The scythe's cuts along its flight. */
    public static final String SCYTHE_CUT_FX = "photon:ares_wither_queen/slash_circle_2";
    /** How long each of them shows: five frames, as the editor measured them (a hair under 5/30). */
    static final float SCYTHE_CUT_SECONDS = 0.16666663f;

    /** One of the scythe's cuts: where the scythe is at {@code at}, the ring stood on its edge and turned by {@code yaw}. */
    private static Fx scytheCut(float at, float x, float y, float z, float yaw) {
        return Fx.over(
                SCYTHE_CUT_FX,
                at,
                SCYTHE_CUT_SECONDS,
                new Vector3f(x, y, z),
                new Vector3f(0f, yaw, 90f),
                0.8f,
                1f,
                false);
    }

    /**
     * The spark of a blow her block takes — a burst cue on the block's {@code hit} section, so it is seen wherever that
     * section plays: her own client, and everybody watching her, through the montage the server plays. A hair into the
     * section ({@link #BLOCK_HIT_FX_AT}) rather than on its first frame: the end section finishes exactly where the hit
     * begins, and a point there would fire every time the block is lowered. Her own look for the standard
     * {@code cue.hit.blocked}, under it: a library without hers plays its blocked-hit look instead.
     */
    public static final String BLOCK_HIT_CUE = EsGameplayTags.CUE_HIT_BLOCKED.name() + ".ares";
    /** What it looks like: this FX, in front of her chest. */
    public static final String BLOCK_HIT_FX = "photon:ares_wither_queen/hit";

    public static final float BLOCK_HIT_FX_AT = 0.01f;
    /** In front of her chest, where the blade held across her body meets what strikes it. */
    public static final Vector3f BLOCK_HIT_FX_OFFSET = new Vector3f(0f, 1.1f, -0.7f);

    /**
     * The Montage Notify a heal fires — what the move's ability hears ({@code Play Montage And Wait}'s
     * {@code On Notify Begin}) and answers with the heal effect, on the server.
     */
    public static final String HEAL = "Heal";
    /** The Set By Caller name the heal effect reads how much under — the standard one. */
    public static final String HEAL_AMOUNT = EsGameplayTags.DATA_HEALING.name();
    /** What the summon gives back: ten, half a player's health. */
    public static final float SUMMON_HEAL = 10f;

    /** A heal — {@code amount} of her own health back, {@code at} seconds into the move's clip. */
    public record Heal(float at, float amount) {}

    // ---- the ultimate: aimed, carried there, a vortex, a blast ----

    /**
     * A move aimed on the ground before it plays — a circle on the ground (doc 41 §17.10): held down,
     * a circle of {@code radius} follows the camera over the ground no further than {@code range}; the left button
     * puts it down, the right takes it away. Put down, the point is the move's warp target ({@link #WARP_TARGET}),
     * and the point over it another ({@link #WARP_TARGET_ABOVE}), and its clip's root motion is bent over each of
     * {@code warps} to arrive at one of them; and where it was put down, the {@code vortex} is raised and burst.
     *
     * <p>Or started by {@code at}, an event whose target data ends at the point — no circle, nobody's hand on it: what
     * aims for her where no player does, the boss's brain (doc 52 §4.19.10). Unreal's ability started by a gameplay
     * event with its payload.
     */
    public record Aimed(float range, float radius, List<Warp> warps, Vortex vortex, String at) {}

    /** The ultimate, at the point its event's target data ends at: no circle — see {@link Aimed#at}. */
    public static final String ULTIMATE_AT = "event.ares.ultimate.at";
    /** The ultimate's row — its montage's, its ability's and its cooldown's name. */
    public static final String ULTIMATE = "Ultimate";

    /**
     * A stretch of the clip bent toward the aimed point — a Motion Warping window over it (Unreal's
     * {@code AnimNotifyState_MotionWarping}, skew warp): {@code carries} her there, or {@code turns} her to face it,
     * or both. Carried, she arrives at the point itself — or, {@code above}, at the point lifted by as much as the
     * clip has risen by the window's end ({@link #WARP_TARGET_ABOVE}): a clip that rises on its way there still
     * rises, and comes down onto the point in a window after.
     *
     * <p>Never across the ground alone ({@code Ignore Z Axis}) over a clip that rises or falls: Unreal's skew warp
     * ({@code URootMotionModifier_SkewWarp::ProcessRootMotion}) takes that as "end the window at the height it began"
     * and shears the clip's own rise away — hers hovered a block off the ground instead of four and a half up, and the
     * slam never came down.
     *
     * <p>A turn toward the point is best done while she is far from it: facing a point is facing the line from her to
     * it, which has no direction once she is on top of it — Unreal's {@code Facing} snaps there too.
     */
    public record Warp(float from, float to, boolean carries, boolean turns, boolean above) {}

    /**
     * A stretch over which she turns after a target as she plays — a Motion Warping window that turns her and
     * carries her nowhere (Unreal's {@code AnimNotifyState_MotionWarping}: Facing, at a constant rate) on
     * {@link #TRACK_TARGET}, a warp target that follows a body, which whoever plays her keeps on it — the boss on her
     * target, every tick of her fight. Nobody keeping one, the window does nothing, as Unreal's does with no target.
     * She turns {@code rate} degrees a second and no faster: a target running round her can stay ahead of it.
     */
    public record Track(float from, float to, float rate) {}

    /** The warp target a tracking move turns after — see {@link Track}. */
    public static final String TRACK_TARGET = "Track";
    /**
     * How fast the big laser turns after its target, degrees a second — eight blocks out it sweeps some 3.5 blocks a
     * second, short of a player walking across it (4.3), and a sprint leaves it well behind; closer in, slower still.
     * Down from 45, which the user found too quick (10-27: 大激光追踪真的太快了…再慢一点).
     */
    public static final float LASER_TRACK_RATE = 25f;
    /**
     * How fast the camera sweeps her big laser for whoever wears her, degrees a second (45 is doc 57's example) — the
     * Turn Window over the same stretch as {@link Track}, for a player's body only; the user asked for it (2026-10-27:
     * 放 laser 的时候鼠标转就直接控制角色转向).
     */
    public static final float LASER_STEER_RATE = 45f;

    /**
     * The vortex — a prefab raised where she aimed when the montage reaches {@code pullAt}, whose Radial
     * Force pulls everything within {@code radius} but her toward its still eye ({@code eye}) at {@code pull}
     * blocks a second a second. It shows as {@code fx}, and bursts when that does: {@code blastAfter} seconds
     * after it rises, one blow of {@code blastDamage} to every living thing but her within {@code blastRadius},
     * from {@code blastHeight} above the ground there, and one shove of {@code blastImpulse} blocks a second
     * outward; the pull stops, and the vortex goes {@code lifetime} seconds after it rose, as the burst's last
     * wave fades. Its own script does all of it — it is not her montage's: cut her short, and it bursts anyway.
     */
    public record Vortex(
            float pullAt,
            float radius,
            float eye,
            float pull,
            float blastAfter,
            float blastRadius,
            float blastDamage,
            float blastImpulse,
            float blastHeight,
            float lifetime,
            String fx) {}

    /** How far from her the ultimate may be aimed, blocks. */
    public static final float ULTIMATE_RANGE = 16f;
    /** How far the vortex reaches, blocks — and the aiming circle's radius. */
    public static final float VORTEX_RADIUS = 6f;
    /** Its still eye: nothing within a block of the middle is pulled further. */
    public static final float VORTEX_EYE = 1f;
    /**
     * How hard it pulls, blocks a second a second: against ground friction a body is drawn in at about three
     * blocks a second, the whole radius in two or three — well inside the six seconds she hovers.
     */
    public static final float VORTEX_PULL = -30f;
    /**
     * When it bursts, after it rises: its FX's own burst ({@link #VORTEX_FX}'s explosion emitters start 90 ticks in,
     * and are at their height by 4.7 s) — which at her montage's {@code pullAt} of 2.40 is 7.10 into it, before she
     * slams down.
     */
    public static final float VORTEX_BLAST_AFTER = 4.7f;
    /** How long it stands, after it rises: the FX's last burst wave runs 150 ticks from the 90th, twelve seconds in all. */
    public static final float VORTEX_LIFETIME = 12f;
    /** How far the burst reaches: half as far again as the pull. */
    public static final float BLAST_RADIUS = VORTEX_RADIUS * 1.5f;
    /** One blow, the same all through its reach — as much as anything ordinary has: a zombie 20, an iron golem 100. */
    public static final float BLAST_DAMAGE = 40f;
    /** And its shove outward, blocks a second. */
    public static final float BLAST_IMPULSE = 12f;
    /**
     * How far above the aimed point it bursts: a body's middle, not the ground itself. Radial damage looks for what
     * shelters each body along a line from where it bursts, and a point on the ground a hair low is inside the ground —
     * every body sheltered by the block it stands on.
     */
    public static final float BLAST_HEIGHT = 0.5f;
    /** Its look, as the author put it on the vortex in the editor: an FX Player on its root, the rest as it comes. */
    public static final String VORTEX_FX = "photon:ares_wither_queen/skillsx";

    /** The warp target the aimed point is set as. */
    public static final String WARP_TARGET = "Aim";
    /**
     * And the one over it: the aimed point lifted by the clip's own rise at the end of the window that carries her
     * up to it — see {@link Warp#above}.
     */
    public static final String WARP_TARGET_ABOVE = "AimAbove";
    /** The Montage Notify that raises the vortex — what the move's ability answers. It bursts by itself. */
    public static final String PULL = "Pull";

    /** The blend a stage of the chain comes in with: from the pose it was drawn to follow, so it barely has to. */
    static final float CHAIN_BLEND_IN = 0.12f;
    /** Everything else's. */
    static final float MOVE_BLEND_IN = 0.15f;

    /**
     * The table. Every time is seconds into the move's own clip, measured off the file: the committed part of a stage
     * ends at the frame the next stage starts from, and the committed part of anything else ends where its motion has
     * died down (the joints' summed speed under a quarter of its peak) — the rest being the return to idle.
     */
    public static final List<Move> MOVES = List.of(
            // ---- the chain: each stage a tap in the one before's NEXT window (see WAYS) ----
            // (every stage's slash as it was fitted in the editor)
            move("Light1", "attacka1", Kind.ATTACK, ATTACK_TAP, 1.05f, 1.05f + CHAIN_GRACE, true, MOVE_BLEND_IN)
                    .striking(LIGHT_DAMAGE, 0.83f, 1.07f)
                    .showing(Fx.once(
                            SLASH_FX,
                            26f / 30f,
                            new Vector3f(0f, 0.68371987f, 0f),
                            new Vector3f(0f, 0f, -17.357306f),
                            0.7f,
                            1.5f)),
            // the flurry: three blows in one stretch, a window each — see Blow
            move("Light2", "attacka2", Kind.ATTACK, ATTACK_TAP, 0.80f, 0.80f + CHAIN_GRACE, true, CHAIN_BLEND_IN)
                    .striking(LIGHT_DAMAGE, 0.16f, 0.35f, 0.36f, 0.52f, 0.53f, 0.80f)
                    .showing(Fx.once(
                            SLASH_FX,
                            5f / 30f,
                            new Vector3f(-0.020131037f, 0.857561f, 1.4901161e-8f),
                            new Vector3f(-15.775877f, -38.527245f, 152.01753f),
                            0.7f,
                            1.5f)),
            // open a hold's threshold longer than the others: a hold is only known to be one
            // AresWitherQueenInput.HOLD_SECONDS after the key went down, so without it a hold begun in
            // the last of the window would arrive after it and be the double slash instead of Normal
            // B's ending. A tap there gets the same grace
            move(
                            "Light3",
                            "attacka3",
                            Kind.ATTACK,
                            ATTACK_TAP,
                            0.75f,
                            0.75f + CHAIN_GRACE + AresWitherQueenInput.HOLD_SECONDS,
                            true,
                            CHAIN_BLEND_IN)
                    .striking(LIGHT_DAMAGE, 0.21f, 0.42f)
                    .showing(Fx.once(
                            SLASH_FX,
                            0.21f,
                            new Vector3f(0f, 0.533872f, 0f),
                            new Vector3f(0f, 66.111443f, 180f),
                            0.8f,
                            1.5f)),
            // Normal A's last blow. attacka4_b begins mid-swing — its first frame is its fastest —
            // from attacka3's pose a little after 0.75 (0.833 is the closest), so this one hands over
            // with a jolt of speed however it is timed; that is the clip, not the blend
            move("Light4B", "attacka4_b", Kind.ATTACK, ATTACK_TAP, 0.88f, NO_CHAIN, true, CHAIN_BLEND_IN)
                    .striking(LIGHT_DAMAGE, 0.70f, 0.90f)
                    .showing(Fx.once(
                            SLASH_FX,
                            20f / 30f,
                            new Vector3f(0f, 0.81505924f, 0f),
                            new Vector3f(180f, 54.796604f, 0f),
                            0.8f,
                            2f)),
            // Normal B's: the same stage, held instead of tapped
            move("Light4A", "attacka4_a", Kind.ATTACK, ATTACK_HOLD, 7.73f, NO_CHAIN, true, CHAIN_BLEND_IN)
                    .striking(HEAVY_DAMAGE, 4.15f, 4.44f, 6.73f, 7.27f, 7.66f, 7.77f),

            // ---- the attack key held, or with a modifier ----
            // the double slash: any hold that is not Normal B's — the third stage has a way of its own for one
            move("Heavy", "skills4", Kind.ATTACK, ATTACK_HOLD, 2.50f, TO_THE_END, true, MOVE_BLEND_IN)
                    .striking(HEAVY_DAMAGE, 0.61f, 0.99f),
            move("Dash", "dash", Kind.ATTACK, SPRINT_ATTACK_TAP, 0.80f, NO_CHAIN, false, MOVE_BLEND_IN)
                    .striking(LIGHT_DAMAGE, 0.00f, 0.60f, 0.70f, 0.89f)
                    .showing(Fx.over(
                            "photon:ares_wither_queen/slash_circle",
                            1f / 30f,
                            0.7f,
                            new Vector3f(0f, 0.90096223f, 0f),
                            new Vector3f(0f, 0f, 180f),
                            0.6f,
                            2f,
                            false)),
            // the scythe flies at 0.70 and is caught at about 1.75 — a window for the way out and one for
            // the way back, so it can cut the same thing twice; the catch itself cuts nothing. And a cut
            // wherever it is along the way, out on its left and back on its right (all as fitted in the editor)
            move("Scythe", "skills1", Kind.ATTACK, SPRINT_ATTACK_HOLD, 2.48f, TO_THE_END, true, MOVE_BLEND_IN)
                    .striking(HEAVY_DAMAGE, 0.60f, 1.4566667f, 1.4666667f, 1.90f)
                    .showing(scytheCut(18f / 30f, -0.7551680f, 0.78364062f, -1.3344185f, 180f))
                    .showing(scytheCut(23f / 30f, -0.51083905f, 0.78364062f, -3.2720594f, 180f))
                    .showing(scytheCut(28f / 30f, -0.68060642f, 0.78364062f, -3.6766496f, 180f))
                    .showing(scytheCut(34f / 30f, 0.97353035f, 0.95161855f, -4.1326337f, 0f))
                    .showing(scytheCut(1.3f, 1.3296239f, 0.78364062f, -3.9387722f, 0f))
                    .showing(scytheCut(44f / 30f, 0.96045291f, 0.78364062f, -3.0738432f, 0f))
                    .cooling(6f),
            move("SmallLaser", "skills6", Kind.ATTACK, CROUCH_ATTACK_TAP, 1.57f, NO_CHAIN, false, MOVE_BLEND_IN)
                    .cooling(4f),
            // the beam and its FX as they were fitted in the editor: a box a block square and twelve and a
            // half long, reaching from a block and a quarter ahead of her, over 49/30 to 123/30 of the clip —
            // both on her, so that turning her sweeps them; and she turns after her target from the wind-up to the
            // beam's end, at LASER_TRACK_RATE (the user, 10-26: 实时更新朝向着玩家…以一定速率移动过去)
            move("BigLaser", "skills2", Kind.ATTACK, CROUCH_ATTACK_HOLD, 5.72f, TO_THE_END, true, MOVE_BLEND_IN)
                    .tracking(new Track(0f, 123f / 30f, LASER_TRACK_RATE))
                    .beaming(new Beam(
                            49f / 30f,
                            123f / 30f,
                            new Vector3f(0.5f, 0.5f, 6.342624f),
                            new Vector3f(0f, 0.7865934f, -7.5775933f),
                            BEAM_REHIT_SECONDS,
                            BEAM_DAMAGE))
                    .showing(Fx.over(
                            "photon:ares_wither_queen/laser",
                            49f / 30f,
                            123f / 30f - 49f / 30f,
                            new Vector3f(0f, 0.787591f, -1.783398f),
                            new Vector3f(0f, 180f, 0f),
                            1f,
                            1f,
                            true))
                    .cooling(12f),

            // ---- the skill key ----
            move("SkillA", "skills3", Kind.SKILL, SKILL_TAP, 4.38f, NO_CHAIN, true, MOVE_BLEND_IN)
                    .striking(SKILL_DAMAGE, 0.93f, 1.22f, 1.63f, 2.27f, 2.58f, 2.77f, 3.48f, 3.65f)
                    .cooling(8f),
            // the summon: the blow is at 0.82, but it lands from its hop at 2.35. No window: it is a
            // cast, and its blade swipe is not a blow (taken out in the editor). It gives her ten health
            // back as it is cast — at the swipe — and leaves the ghost trail behind her for half a minute
            move("SkillB", "skills7", Kind.SKILL, SPRINT_SKILL_TAP, 2.35f, NO_CHAIN, true, MOVE_BLEND_IN)
                    .healing(0.82f, SUMMON_HEAL)
                    .trailing()
                    .cooling(20f),
            move("SkillC", "skills5", Kind.SKILL, CROUCH_SKILL_TAP, 4.43f, NO_CHAIN, false, MOVE_BLEND_IN)
                    .striking(SKILL_DAMAGE, 1.05f, 1.19f, 1.81f, 1.95f, 2.68f, 2.89f, 3.18f, 3.35f)
                    .cooling(8f),
            // Locked: eight seconds of her own choreography, which the camera does not get to aim — it is aimed
            // before it plays instead. The clip lunges forward 1.27–1.73, rises to 4.45 by 2.40, hovers, and slams
            // down onto the ground at 8.40, drifting 2.4 back as it falls (measured off the file): she turns to the
            // point as the lunge begins, the lunge and the rise are bent to arrive over it, the hover and the slam
            // to stay there. The vortex rises once she is up, and does the damage itself when it bursts: her blade
            // strikes nothing on the way (no window)
            move(ULTIMATE, "skillsx", Kind.SKILL, SKILL_HOLD, 8.70f, NO_CHAIN, true, MOVE_BLEND_IN)
                    .turning(RootMotionTurn.LOCKED)
                    .aimed(new Aimed(
                            ULTIMATE_RANGE,
                            VORTEX_RADIUS,
                            // turned to it; carried up to over it by the top of her rise; held there
                            // through the hover and brought down onto it by the slam
                            List.of(
                                    new Warp(1.25f, 1.55f, false, true, false),
                                    new Warp(1.25f, 2.40f, true, false, true),
                                    new Warp(2.40f, 8.40f, true, false, false)),
                            new Vortex(
                                    2.40f,
                                    VORTEX_RADIUS,
                                    VORTEX_EYE,
                                    VORTEX_PULL,
                                    VORTEX_BLAST_AFTER,
                                    BLAST_RADIUS,
                                    BLAST_DAMAGE,
                                    BLAST_IMPULSE,
                                    BLAST_HEIGHT,
                                    VORTEX_LIFETIME,
                                    VORTEX_FX),
                            ULTIMATE_AT))
                    .cooling(30f));

    /** The moves of the {@code kind} key's combo graph, in the table's order — every one of its rows but the aimed. */
    public static List<Move> comboMoves(Kind kind) {
        return MOVES.stream()
                .filter(move -> move.kind() == kind && move.aimed() == null)
                .toList();
    }

    // ---- the ways on: the combo graphs' arrows ----

    /**
     * One arrow of a combo graph: {@code input} pressed in {@code from} — null for the entry, nothing playing —
     * goes on to {@code to}, in {@code from}'s combo window {@code window} ({@link #NEXT}; empty for the whole move). A
     * move's own arrows for a press are tried in order; another string's press goes on from the entry's at its cancel
     * point; its own key past its windows does what {@link #LATE_PRESS} says.
     */
    public record Way(@Nullable String from, String input, String to, String window) {

        Way in(String window) {
            return new Way(from, input, to, window);
        }
    }

    private static Way entry(String input, String to) {
        return new Way(null, input, to, "");
    }

    private static Way way(String from, String input, String to) {
        return new Way(from, input, to, "");
    }

    /**
     * The ways on, both graphs' — a way belongs to the graph its moves are in: the chain's stages each a tap in the
     * stage before's {@link #NEXT}; Normal B's ending the third stage's hold in its {@code NEXT}; the three heavy
     * moves' tap the third stage, anywhere in them. A press of another string's key goes on from the entry at the
     * move's cancel point; what a move's own key does once its windows are past is {@link #LATE_PRESS}.
     */
    public static final List<Way> WAYS = List.of(
            // ---- the attack key: what a press starts with nothing playing — or, at its cancel point, out of a move it
            // is another string to; and the chain over, for a move set to go back to the entry ----
            entry(ATTACK_TAP, "Light1"),
            entry(ATTACK_HOLD, "Heavy"),
            entry(SPRINT_ATTACK_TAP, "Dash"),
            entry(SPRINT_ATTACK_HOLD, "Scythe"),
            entry(CROUCH_ATTACK_TAP, "SmallLaser"),
            entry(CROUCH_ATTACK_HOLD, "BigLaser"),

            // ---- the chain: each stage in its NEXT window ----
            way("Light1", ATTACK_TAP, "Light2").in(NEXT),
            way("Light2", ATTACK_TAP, "Light3").in(NEXT),
            // the third: a tap is Normal A's ending, a hold Normal B's
            way("Light3", ATTACK_TAP, "Light4B").in(NEXT),
            way("Light3", ATTACK_HOLD, "Light4A").in(NEXT),

            // ---- the heavy moves that continue with the third stage, a tap anywhere in them ----
            way("Heavy", ATTACK_TAP, "Light3").in(NEXT),
            way("Scythe", ATTACK_TAP, "Light3").in(NEXT),
            way("BigLaser", ATTACK_TAP, "Light3").in(NEXT),

            // ---- the skill key ----
            entry(SKILL_TAP, "SkillA"),
            entry(SPRINT_SKILL_TAP, "SkillB"),
            entry(CROUCH_SKILL_TAP, "SkillC"));

    /**
     * What a move's own key does once its windows and its cancel point are past — every other move's nothing:
     * the chain's stages pressed after their next window start the chain over from the entry (the third stage's hold,
     * the double slash); the double slash, the scythe, the lasers, the dash and the three skills pressed again once
     * their swing is spent start over — pressed while it swings, nothing (the user, 2026-10-31: 不算 / 回入口 / 自身).
     */
    public static final Map<String, ComboLatePress> LATE_PRESS = Map.ofEntries(
            Map.entry("Light1", ComboLatePress.ENTRY),
            Map.entry("Light2", ComboLatePress.ENTRY),
            Map.entry("Light3", ComboLatePress.ENTRY),
            Map.entry("Heavy", ComboLatePress.SELF),
            Map.entry("Scythe", ComboLatePress.SELF),
            Map.entry("BigLaser", ComboLatePress.SELF),
            Map.entry("Dash", ComboLatePress.SELF),
            Map.entry("SmallLaser", ComboLatePress.SELF),
            Map.entry("SkillA", ComboLatePress.SELF),
            Map.entry("SkillB", ComboLatePress.SELF),
            Map.entry("SkillC", ComboLatePress.SELF));

    /** The ways of the {@code kind} key's combo graph, in {@link #WAYS}' order. */
    public static List<Way> comboWays(Kind kind) {
        List<String> names = comboMoves(kind).stream().map(Move::name).toList();
        return WAYS.stream().filter(way -> names.contains(way.to())).toList();
    }

    // ---- the dodge ----

    /** The dodge's four sections, in the order the event's magnitude counts them: 0 forward … 3 right. */
    public static final List<String> DODGE_SECTIONS = List.of("F", "B", "L", "R");
    /** Their clips, in the same order. */
    public static final List<String> DODGE_CLIPS = List.of("dodge_f", "dodge_b", "dodge_l", "dodge_r");
    /**
     * Where each dodge's travel is spent — 95% of it — which is its committed part: after it the body is standing back
     * up, and moving walks out of that.
     */
    public static final List<Float> DODGE_COMMITTED_UNTIL = List.of(0.32f, 0.40f, 0.65f, 0.53f);

    // ---- the block ----

    public static final String BLOCK_START = "start";
    public static final String BLOCK_LOOP = "loop";
    public static final String BLOCK_END = "end";
    /** How much of the opening is a parry rather than a block. */
    public static final float PARRY_SECONDS = 0.25f;
    /**
     * The block's input tag — the standard block, pressed by the script rather than the action, since the same key with
     * a side held is a parry instead; the block hears the key go up through it.
     */
    public static final String BLOCK_INPUT = EsGameplayTags.INPUT_BLOCK.name();

    // ---- the parry: the block key with a side held ----

    /**
     * A parry to one side — the block key pressed with left or right held. Its magnitude is the side, counted as the
     * dodge counts its ways: 2 left, 3 right.
     */
    public static final String PARRY_EVENT = "event.ares.parry";

    public static final String PARRY_ABILITY = EsGameplayTags.ABILITY_PARRY.name();
    /**
     * The parry's committed part — the whole swing. Firm, as a skill's is: the dodge and the block wait
     * for it, and a move goes after it.
     */
    public static final String PARRY_COMMITTED = FIRM_COMMITTED + ".parry";
    /** The parry's committed windows. */
    public static final String PARRY_SWING = PARRY_COMMITTED + ".swing";
    /**
     * The two swings, in the order the event's magnitude counts them from 2 — {@code block_l} sweeps the
     * blade up from low right to high left, {@code block_r} is its mirror. Both end mid-swing on no
     * other clip's pose, so they blend out rather than hand over.
     */
    public static final List<String> PARRY_SECTIONS = List.of("L", "R");

    public static final List<String> PARRY_CLIPS = List.of("block_l", "block_r");

    // ---- struck: the guard, and what gets past it ----
    //
    // Decided where damage is — the server, before it lands — by her guard script
    // (AresWitherQueenExample.guardScript), which tells her ability system what happened with an event;
    // what she does about it is the reactions' business, started by those events on the server and
    // mirrored on her player's client (Server Initiated).

    // Her guard is her es:stamina, twenty: a blocked blow costs its damage, from any side, and an empty guard
    // blocks nothing, so every blow lands and staggers her until it has come back.

    /**
     * How hard a blocked blow's striker is pushed back: the strength of a raised shield's push
     * ({@code LivingEntity.blockedByShield}), which vanilla gives the shield's holder instead.
     */
    public static final float BLOCK_PUSH = 0.5f;
    /** How hard a parried one's is: twice the shield's. */
    public static final float PARRY_PUSH = 1.0f;
    /**
     * How long the guard does not recover after a blow it took. Every blocked blow holds
     * {@link #GUARD_SHAKEN} this long again, so under a stream of blows it does not recover at all.
     */
    public static final float GUARD_RECOVERY_DELAY = 1.5f;
    /**
     * How often it recovers, and how much each time — only while the block is down: four a second, so an empty
     * guard is whole in five.
     */
    public static final float GUARD_RECOVERY_PERIOD = 0.25f;

    public static final float GUARD_RECOVERY_STEP = 1f;
    /**
     * The number a blocked blow costs the guard is read under — its damage, as it arrived: the standard
     * {@code data.cost}, a positive amount, which the cost effect takes off.
     */
    public static final String GUARD_COST = EsGameplayTags.DATA_COST.name();

    /** A blow her block took: the block's own reaction ({@link #BLOCKED_ABILITY}). */
    public static final String BLOCKED_EVENT = EsGameplayTags.EVENT_GUARD_BLOCKED.name();
    /** A blow landed: the hit reaction ({@link #HIT_ABILITY}). */
    public static final String HIT_EVENT = EsGameplayTags.EVENT_HIT_TAKEN.name();

    /**
     * Held for {@link #GUARD_RECOVERY_DELAY} after every blow the block took — granted by an effect —
     * and her guard does not recover while it is.
     */
    public static final String GUARD_SHAKEN = "state.ares.guard_shaken";

    // ---- the ghost trail: skill B's wake ----

    /** Held while the trail behind her shows — granted by {@link #GHOST_TRAIL_SECONDS} of an effect skill B applies. */
    public static final String GHOST_TRAIL = "state.ares.ghost_trail";
    /** How long the trail shows after skill B — and again from the start, if she casts it again meanwhile. */
    public static final float GHOST_TRAIL_SECONDS = 30f;
    /**
     * The cue the trail's effect plays — Unreal's way of hanging a look on an effect: the effect names this tag, and
     * the looping notify that answers it streams the trail while the effect is on her.
     */
    public static final String GHOST_TRAIL_CUE = "cue.ares.ghost_trail";
    /** Its look, as the author put it on her in the editor: this FX on each of these bones. */
    public static final String GHOST_TRAIL_FX = "photon:ares_wither_queen/ghost_trail";

    public static final List<String> GHOST_TRAIL_BONES = List.of("Bone091", "Bone093");

    /**
     * The hit reaction's committed part — the stagger. Firm, as a skill's is: the dodge, the block and a parry wait for
     * it, and a move goes after it; nothing cuts it but the next blow.
     */
    public static final String HIT_COMMITTED = FIRM_COMMITTED + ".hit";
    /** The hit reaction's committed window. */
    public static final String HIT_STAGGER = HIT_COMMITTED + ".stagger";

    public static final String BLOCKED_ABILITY = EsGameplayTags.ABILITY_REACTION_BLOCKED.name();
    public static final String HIT_ABILITY = EsGameplayTags.ABILITY_REACTION_HIT.name();
    /** Every reaction of hers is under this: a blow taken on the block, a blow that got through. */
    public static final String REACTION_ABILITIES = EsGameplayTags.ABILITY_REACTION.name();
    /** And every ability the boss adds is under this: her entrance, her turn, her break, her death. */
    public static final String BOSS_ABILITIES = "ability.ares.boss";

    /**
     * What may cut an attack short at any point of it — an Interruptible Window over the whole of every attack: the
     * block, a parry, a reaction, and the boss's turn, break and death, as all of them always could. The dodge is not
     * here: it has a window of its own over the attack's recovery, as the user asked (2026-10-27:
     * 收招段能闪，出伤段闪不出).
     */
    public static final List<String> CUT_AN_ATTACK_ANY_TIME =
            List.of(BLOCK_ABILITY, PARRY_ABILITY, REACTION_ABILITIES, BOSS_ABILITIES);
    /** And over its recovery, from its cancel point: the dodge, and the skill key's combo. */
    public static final List<String> CUT_AN_ATTACK_RECOVERING = List.of(DODGE_ABILITY, SKILL_ABILITY);
    /**
     * What may cut a skill — or the ultimate — short at any point of it: the boss's turn, break and death, as they
     * always could. The dodge, the block and a parry do not cancel a skill: they wait out its committed part by its tag
     * and play over its recovery.
     */
    public static final List<String> CUT_A_SKILL_ANY_TIME = List.of(BOSS_ABILITIES);
    /**
     * And over its recovery: the attack key's combo, the skill key's — the ultimate's recovery, its own — and a
     * reaction. A blow during a skill's committed part is refused by the stagger's own gates.
     */
    public static final List<String> CUT_A_SKILL_RECOVERING =
            List.of(ATTACK_ABILITY, SKILL_ABILITY, REACTION_ABILITIES);
    /**
     * What may cut the dodge, a parry or a stagger short at any point of it: the boss's — and over its recovery, after
     * its committed part, both combos and a reaction (a parry's swing is committed to its end: they wait it out).
     */
    public static final List<String> CUT_A_REACTION_ANY_TIME = List.of(BOSS_ABILITIES);

    public static final List<String> CUT_A_REACTION_RECOVERING =
            List.of(ATTACK_ABILITY, SKILL_ABILITY, REACTION_ABILITIES);
    /**
     * How long a dodge pressed while an attack's blade is still out waits for the attack's recovery to let it in,
     * seconds — later than that, the press is dropped.
     */
    public static final float DODGE_BUFFER_SECONDS = 0.3f;

    /** The block montage's section a blow the block takes plays — {@code block_hit}, back to the loop after. */
    public static final String BLOCK_HIT = "hit";
    /**
     * How long a stagger holds her: {@code stiffness} jolts her back over its first 0.4 s and spends the
     * rest recovering (measured off the file: the joints' summed speed falls under a quarter of its peak
     * at 0.4), so what follows may cut in from here.
     */
    public static final float HIT_STAGGER_SECONDS = 0.45f;
    /** The two clips, by their names in the file. */
    public static final String BLOCK_HIT_CLIP = "block_hit";

    public static final String HIT_CLIP = "stiffness";

    /**
     * Every tag above that is hers alone, declared — what the example writes as its tag table, so the editor's tag
     * pickers and the Tags panel list them with what each one means, as Unreal's project tag list does. A tag used
     * without being declared still works (it is made the first time it is named), but the pickers and the panel do not
     * list it. The standard ones she uses are the framework's to declare ({@link EsGameplayTags}).
     */
    public static List<GameplayTagTable.Entry> tagTable() {
        List<GameplayTagTable.Entry> rows = new ArrayList<>();
        BiConsumer<String, String> row = (name, comment) -> rows.add(new GameplayTagTable.Entry(name, comment));

        // the attack key tapped, and the skill key tapped, are the standard input.attack and input.skill,
        // declared already
        row.accept(ATTACK_HOLD, "The attack key, held past the hold threshold");
        row.accept(SPRINT_ATTACK_TAP, "The attack key tapped with the sprint modifier held");
        row.accept(SPRINT_ATTACK_HOLD, "The attack key held with the sprint modifier held");
        row.accept(CROUCH_ATTACK_TAP, "The attack key tapped with the crouch modifier held");
        row.accept(CROUCH_ATTACK_HOLD, "The attack key held with the crouch modifier held");
        row.accept(SPRINT_SKILL_TAP, "The skill key tapped with the sprint modifier held");
        row.accept(CROUCH_SKILL_TAP, "The skill key tapped with the crouch modifier held");
        row.accept(SKILL_HOLD, "The skill key, held past the hold threshold");
        row.accept(DODGE, "The dodge; its magnitude is the way: 0 forward, 1 back, 2 left, 3 right");
        row.accept(PARRY_EVENT, "The block key with a side held: a parry that way; its magnitude is 2 left, 3 right");
        row.accept(ULTIMATE_AT, "The ultimate, at the point its target data ends at: no circle, nobody aiming it");

        row.accept(FLYING, "A move that leaves the ground is playing; the last to let go of it lands her");
        row.accept(COMMITTED, "Something is in the part nothing may cut into; the ultimate waits for all of it");
        row.accept(ATTACK_COMMITTED, "An attack-key move's committed part: the dodge and the block cut it");
        row.accept(
                FIRM_COMMITTED,
                "What the dodge, the block and a parry wait for instead of cutting: a skill, "
                        + "the dodge, a parry, a stagger");
        row.accept(SKILL_COMMITTED, "A skill's committed part");
        row.accept(DODGE_COMMITTED, "The dodge's committed part, or its start");
        row.accept(DODGE_TRAVEL, "The dodge's committed window: the stretch its travel is spent over");
        row.accept(REACTION_WAITING, "A dodge, a block or a parry waits behind a skill; the ultimate goes after it");
        row.accept(startingTag(REACTION_WAITING), "The block has been let go and its montage is not playing yet");
        row.accept(Kind.SKILL.startingTag(), "The ultimate is played and its committed window has not opened yet");
        row.accept(startingTag(DODGE_COMMITTED), "The dodge is played and its committed window has not opened yet");
        row.accept(PARRY_COMMITTED, "A parry's swing, or its start");
        row.accept(PARRY_SWING, "A parry's committed window: the whole swing");
        row.accept(startingTag(PARRY_COMMITTED), "A parry is played and its committed window has not opened yet");
        row.accept(GUARD_SHAKEN, "Her block took a blow a moment ago: her guard does not recover yet");
        row.accept(BLOCK_HIT_CUE, "A blow her block took, as it looks: the spark where the blade meets it");
        row.accept(GHOST_TRAIL, "Skill B's wake: the ghost trail shows behind her while this is held");
        row.accept(GHOST_TRAIL_CUE, "Skill B's wake, as it looks: the trail streaming from her back bones");
        row.accept(HIT_COMMITTED, "A stagger, or its start");
        row.accept(HIT_STAGGER, "The hit reaction's committed window: the stagger");
        row.accept(startingTag(HIT_COMMITTED), "A hit reaction is played and its committed window has not opened yet");

        row.accept(COOLDOWN, "A move is cooling down");
        for (Move move : MOVES) {
            row.accept(move.committedTag(), move.name() + " (" + move.clip() + ") is committed");
            if (move.cooldown() > 0f) {
                row.accept(move.cooldownTag(), move.name() + " is cooling down: it cannot start again yet");
            }
        }
        return rows;
    }

    /**
     * Whether the move {@code input} presses is started by an event of that tag rather than by the tag itself — the
     * ultimate, which a press starts over once its swing is spent: a trigger starts a running ability again, an input
     * pressed to it only tells it the press.
     */
    public static boolean startsByEvent(String input) {
        for (Move move : MOVES) {
            if (move.aimed() != null && move.event().equals(input)) {
                return true;
            }
        }
        return false;
    }

    /** Every input tag a move is pressed by, in the table's order — one input action each. */
    public static List<String> inputs() {
        List<String> inputs = new ArrayList<>();
        for (Move move : MOVES) {
            if (!inputs.contains(move.event())) {
                inputs.add(move.event());
            }
        }
        return inputs;
    }
}
