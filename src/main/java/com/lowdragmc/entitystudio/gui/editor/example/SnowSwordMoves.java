package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.Nullable;

/**
 * The snow-parting blade's combo graph (doc 57 §11) — every move it has and every way from one to the next, as data:
 * which clip a move plays, which press asks for it, what the body has to hold for it, and where in the move before the
 * press has to come.
 *
 * <pre>
 *   move                  input                              plays
 *   Light chain           tap left ×4                        a1 → a2 → a3 → a4
 *   Heavy chain           R ×4                               h1 → h2 → h3 → h4
 *   Light charge          hold left                          charging → charge
 *   Frost night slash     R while charging, or after a parry r1
 *   War art               tap the back side button ×3        s1 → s2 → s3, or s3s while hot-blooded
 *   Special               hold the back side button          x1 — and hot blood for {@value #HOT_BLOOD_SECONDS} s
 *   Block                 right, held                        block_start → block (loop) → block_end
 *     a blow in its first {@value #PARRY_SECONDS} s       parried: parry1 and parry2 by turns
 *     a blow of {@value #BIG_IMPACT} or more             knocked back: parry3
 *     any other blow                                     block_hit, back into the loop
 *     still held after anything cut it                  straight back into the loop — no parry without a press
 * </pre>
 *
 * <p>One ability, one graph. Every move is a box of one combo graph, run by one ability ({@code SnowSwordExample},
 * "Moves"); every way on is an arrow ({@link #WAYS}): pressed while its move's window is open, with what the body holds
 * meeting its requirements, the combo goes on — at the move's cancel point (a Combo Cancel Point on its montage, at
 * {@link Move#committedUntil}), or past it at once. The block and the three reactions to a blow are abilities of their
 * own.
 *
 * <ul>
 *   <li>A chain goes on in its stage's {@link #NEXT} window — from the stage's last blow to a moment past its cancel
 *       point (user's words, 2026-10-03: "连击的区间…是造成伤害的附近的区域"). A press before it is dropped; one after it
 *       starts the chain over, from the entry.
 *   <li>Another string, pressed during a move that has no way of its own for that press, goes on from the entry at the
 *       move's cancel point: the swing is finished, then the other string starts.
 *   <li>A chain's last stage holds its finishing tag while it plays, which the chain's first way from the entry
 *       refuses: a press then starts nothing until it has played out or been walked out of (user's words, 2026-10-03:
 *       "应该打完了4后才能再触发（至少也要取消了后摇后）") — the other strings follow it as ever.
 *   <li>R is the frost night slash where {@link #R1_READY} is held — over the charge's wind-up, cutting it at once (an
 *       immediate way on), and for {@value #COUNTER_SECONDS} s after a parry — and the heavy chain elsewhere.
 *   <li>The third war art is s3, or s3s while {@link #HOT_BLOOD} is held.
 * </ul>
 *
 * <p>What cuts a move. The block cuts a left-button or R move at once, and waits for a side-button move or the slash to
 * reach its cancel point: those montages carry an Interruptible Window over the rest of the move, from the cancel point
 * on, that lets the block in (doc 57 §4.3) — pressed before it, the block waits for it
 * ({@link #BLOCK_BUFFER_SECONDS}). A move pressed during a parry's deflection or a knock back's slide waits for it the
 * same way: the reaction's montage lets the moves in once it is over ({@link #MOVE_BUFFER_SECONDS}).
 *
 * <p>A stage's cancel point is the frame the next stage begins from — measured off the file, as the queen's were:
 * {@code a2}'s first frame is {@code a1}'s pose at 0.817 s (6° at the most over the 26 joints), {@code a3}'s is
 * {@code a2}'s at 0.667 (exact); {@code h2}, {@code h3} and {@code h4} begin from {@code h1} at 0.783, {@code h2} at
 * 0.833 and {@code h3} at 0.600; {@code s3} from {@code s2} at 1.000 (exact). Where nothing was drawn to follow —
 * {@code a3} into {@code a4}, {@code s1} into {@code s2}, {@code s2} into {@code s3s}, which begin from the idle — it is
 * where the motion has died down, and the next one cross-fades in.
 */
public final class SnowSwordMoves {

    private SnowSwordMoves() {}

    // ---- the input tags the keys press ----

    /** The left button, tapped — the standard attack. */
    public static final String LIGHT = EsGameplayTags.INPUT_ATTACK.name();
    /** The left button held past the hold threshold: the light charge — the sword's own, under the attack. */
    public static final String CHARGE = EsGameplayTags.INPUT_ATTACK.name() + ".charge";
    /** R — the standard heavy attack. */
    public static final String HEAVY = EsGameplayTags.INPUT_ATTACK_HEAVY.name();
    /** The back side button, tapped: the war arts — the standard skill. */
    public static final String SKILL = EsGameplayTags.INPUT_SKILL.name();
    /** The back side button, held: the special — the sword's own, under the skill. */
    public static final String SPECIAL = EsGameplayTags.INPUT_SKILL.name() + ".special";
    /**
     * The player is asking to move — sent every frame the move keys are held, and heard by the block as it is
     * lowered, which ends itself. A move walks out of its recovery by its montage's Input Lock Window instead
     * ({@code ComboGraphExamples.lockWindow}), whoever asks it to move.
     */
    public static final String MOVE = "event.snow.move";

    // ---- what the guard tells the reactions ----

    /** A blow the block took: the block plays its hit. */
    public static final String BLOCKED_EVENT = EsGameplayTags.EVENT_GUARD_BLOCKED.name();
    /** A blow in the block's opening: a parry; its magnitude is which of the two, 0 or 1 ({@link #PARRY_SECTIONS}). */
    public static final String PARRIED_EVENT = EsGameplayTags.EVENT_GUARD_PARRIED.name();
    /** A blow of {@link #BIG_IMPACT} or more on the raised block: the guard broken, thrown back. */
    public static final String KNOCKED_EVENT = EsGameplayTags.EVENT_GUARD_BROKEN.name();

    // ---- the tags ----

    /** Held while the moves run — a combo going. The standard {@code state.acting}. */
    public static final String ACTING = EsGameplayTags.STATE_ACTING.name();
    /** Every committed window is under this — the sword's own part of the standard {@code state.committed}. */
    public static final String COMMITTED = EsGameplayTags.STATE_COMMITTED.name() + ".snow";
    /** What the block waits for instead of cutting: a parry's committed part, a knock back's. */
    public static final String FIRM_COMMITTED = COMMITTED + ".firm";

    public static final String PARRY_COMMITTED = FIRM_COMMITTED + ".parry";
    /** A parry's committed window: the deflection and the slide back. */
    public static final String PARRY_SWING = PARRY_COMMITTED + ".swing";

    public static final String KNOCKED_COMMITTED = FIRM_COMMITTED + ".knocked";
    /** A knock back's committed window: the slide. */
    public static final String KNOCKED_BACK = KNOCKED_COMMITTED + ".back";
    /** A block waiting behind something firm — its place in the queue ({@code ComboGraphExamples.waitBehind}). */
    public static final String REACTION_WAITING = COMMITTED + ".reaction";

    /** Held from the play until the reaction's own committed window has opened — see {@code AresMoves.startingTag}. */
    public static String startingTag(String kindCommitted) {
        return kindCommitted + ".starting";
    }

    /**
     * A chain's last stage is playing — held by its move for as long as it plays, the recovery included, and refused
     * by the chain's way from the entry: a press during the finisher is dropped; the chain starts again once the
     * finisher has played out or been walked out of.
     */
    public static final String LIGHT_FINISHING = "state.snow.chain.light.finishing";

    public static final String HEAVY_FINISHING = "state.snow.chain.heavy.finishing";
    public static final String SKILL_FINISHING = "state.snow.chain.skill.finishing";

    /**
     * R is the frost night slash now — the parent of the two windows that make it so, which the slash's ways need and
     * the heavy chain's refuse (a tag requirement matches what is under it).
     */
    public static final String R1_READY = "state.snow.r1_ready";
    /** Over the light charge's wind-up ({@code charging}). */
    public static final String R1_FROM_CHARGE = R1_READY + ".charging";
    /**
     * For {@link #COUNTER_SECONDS} after a parry — granted by an effect the guard applies as it parries, not by a window
     * on the parry's montage: walking out of the parry, or raising the block again over it, ends the montage, and a
     * window on it would close with it.
     */
    public static final String R1_FROM_PARRY = R1_READY + ".counter";
    /** How long after a parry R is the slash. */
    public static final float COUNTER_SECONDS = 0.8f;

    /** Hot blood (热血难凉) — held while the special's effect lasts: the third war art is s3s. */
    public static final String HOT_BLOOD = "state.snow.hot_blood";
    /** How long it lasts after the special, and from the start again when the special is cast again. */
    public static final float HOT_BLOOD_SECONDS = 30f;

    /** Held for as long as the block is up — not while it waits behind something, and not while it comes down. */
    public static final String BLOCKING = EsGameplayTags.STATE_GUARD_BLOCKING.name();
    /** The block's opening: a blow landing now is parried rather than blocked. */
    public static final String PARRY_WINDOW = EsGameplayTags.STATE_GUARD_PARRY_WINDOW.name();

    /** The ability that runs the combo graph — every move. */
    public static final String MOVES_ABILITY = EsGameplayTags.ABILITY_ATTACK.name();

    public static final String BLOCK_ABILITY = EsGameplayTags.ABILITY_BLOCK.name();
    /**
     * The block raised again by the key still held — under the block's tag, so what cuts the one cuts the other; the
     * sword's own part of it.
     */
    public static final String BLOCK_HELD_ABILITY = BLOCK_ABILITY + ".snow.held";

    public static final String BLOCKED_ABILITY = EsGameplayTags.ABILITY_REACTION_BLOCKED.name();
    public static final String PARRY_ABILITY = EsGameplayTags.ABILITY_REACTION_PARRY.name();
    /** Thrown back off a broken guard — a hit reaction, as every flinch and knock back is. */
    public static final String KNOCKED_ABILITY = EsGameplayTags.ABILITY_REACTION_HIT.name();

    // ---- the combo windows ----

    /**
     * A press now is the next stage: from the stage's last blow ({@link Move#chainOpens}) to {@link #CHAIN_GRACE} past
     * its cancel point. Before it a press is dropped; after it, the chain is over and the press starts it again
     * ({@link #LATE_PRESS}).
     */
    public static final String NEXT = "next";

    // ---- the numbers ----

    /**
     * How long a chain window stays open past the frame the next stage starts from — past it, a press starts the chain
     * over. The queen's ({@link AresMoves#CHAIN_GRACE}).
     */
    public static final float CHAIN_GRACE = AresMoves.CHAIN_GRACE;
    /**
     * Where a window over a move's first clip opens when nothing else says — a tick into the clip, so its start is
     * crossed rather than landed on: the ready window's.
     */
    public static final float CHAIN_OPEN = AresMoves.CHAIN_OPEN;
    /** How much of the block's opening is a parry rather than a block. */
    public static final float PARRY_SECONDS = 0.25f;
    /** A blow at least this heavy, landing on the raised block, throws the body back ({@code parry3}). */
    public static final float BIG_IMPACT = 6f;
    /** How hard a blocked blow's striker is pushed back — a raised shield's push — and a parried one's. */
    public static final float BLOCK_PUSH = 0.5f;

    public static final float PARRY_PUSH = 1.0f;
    /** The block's input tag — the standard block: the block hears the key go up through it. */
    public static final String BLOCK_INPUT = EsGameplayTags.INPUT_BLOCK.name();
    /**
     * The block raised again, with no press — the key held through something that cut it — on an input tag of its own,
     * which the script presses: it goes straight into the loop, past the opening, so only a press opens a parry ("a
     * blow within a quarter second after pressing").
     */
    public static final String BLOCK_HELD_INPUT = EsGameplayTags.INPUT_BLOCK.name() + ".held";
    /**
     * How long a block pressed during a side-button move waits for the move's cancel point to let it in — past the
     * longest of them, the special's 1.6 s.
     */
    public static final float BLOCK_BUFFER_SECONDS = 2f;
    /** How long a move pressed during a parry's deflection or a knock back's slide waits for it — past the slide's 0.6 s. */
    public static final float MOVE_BUFFER_SECONDS = 1f;

    /** What a blow is worth, by what kind of move struck it. */
    public static final float LIGHT_DAMAGE = 3f;

    public static final float HEAVY_DAMAGE = 6f;
    public static final float SKILL_DAMAGE = 5f;
    public static final float HOT_SKILL_DAMAGE = 6f;
    public static final float SPECIAL_DAMAGE = 8f;
    public static final float SLASH_DAMAGE = 10f;
    /**
     * How long every blow staggers what it strikes: past the widest gap between two blows of a chain pressed on without
     * a pause (within the fourth light stage, whose last windows open 1.02 s apart and are 0.09 s long), so a chain
     * holds a body to its end. Of the effect's own half second nothing would show — the shove has the body in the air
     * that long.
     */
    public static final float STAGGER_SECONDS = 1.15f;

    /** The blend a stage comes in with from the pose it was drawn to follow, and everything else's. */
    static final float CHAIN_BLEND_IN = 0.12f;

    static final float MOVE_BLEND_IN = 0.15f;
    /** A stage that was not drawn to follow the one before it: a longer cross-fade, since it has to. */
    static final float CROSS_BLEND_IN = 0.2f;

    // ---- the clips, by their names in the file ----

    public static final String CLIP_PREFIX = "snowpartingblade_";

    public static String clip(String suffix) {
        return CLIP_PREFIX + suffix;
    }

    /**
     * The animations the file has that are not moves — eight leftovers of an earlier export, two STEP keys each (a pose
     * held, not an animation): the combat walk, run, jump and fall under their old names. Left out of the import, so
     * the library lists only what the character plays.
     */
    public static final List<String> LEFTOVER_CLIPS = List.of(
            "横刀_向前战斗移动__b_fight_run", "横刀_向右战斗移动__b_fight_run_r",
            "横刀_向后战斗移动__b_fight_run_b", "横刀_向左战斗移动__b_fight_run_l",
            "横刀_战斗疾跑__b_fight_rush", "横刀_空中循环__b_fight_jump_01_loop",
            "横刀_落地__b_fight_jump_01_end", "横刀_起跳_01__b_fight_jump_01_in");

    public enum Kind {
        /** A left-button or R move: the block cuts it. */
        ATTACK,
        /** A side-button move, or the slash: the block waits for its cancel point. */
        SKILL
    }

    /** One stretch of the montage in which the blade swings — an Attack Window over it. Seconds into the montage. */
    public record Blow(float from, float to) {}

    /**
     * Where one of a move's blows meets what is in front of it: the moment its blade's tip is furthest out ahead of the
     * body within the blow, montage seconds, and how far out that is, blocks — measured off the file in the rig's own
     * space (the tip of the blade, 1.26 units up {@code Tool_R}, against the root — the hips — across the ground). A
     * blow whose blade never comes out in front (a draw behind the body, a recovery) has none.
     *
     * <p>A warp window ends at each ({@code SnowSwordExample.writeMoveMontage}): Unreal's Motion Warping brings the
     * body to its target by the end of a window and plays what follows as drawn, so one window per blow puts the body
     * in reach as each blow comes round. One window to the last blow brought it there only after the first had gone by
     * (the war art's body was still two blocks short as it swung), and one to the first let a dash that goes on after
     * it carry the body past what it was aimed at.
     */
    public record Contact(float at, float reach) {}

    /**
     * One move — a box of the graph.
     *
     * @param name           the move's name in the graph, and the asset suffix — {@code "Light1"} is {@code <prefix>Light1}
     * @param clips          the animations, by their names in the file, one after another — two for the charge
     * @param ends           where each of them stops playing, clip seconds: where the pose is back in the stance
     *                       the clip ends on (within 0.15 of a block over the body) — the rest of every clip is
     *                       the idle held
     * @param kind           left button or R, or the side button
     * @param event          the press that starts it from the entry
     * @param committedUntil montage seconds: its cancel point — the end of the part nothing that follows may cut into,
     *                       where a press made before it goes on
     * @param chained        whether a press of its own continues a chain: it has the {@link #NEXT} window
     * @param readyWindow    a {@link #R1_READY} window it holds over its first clip, or null
     * @param blendIn        how fast it takes the body over
     * @param damage         what one of its blows is worth
     * @param blows          where the blade swings, montage seconds
     * @param heats          whether it leaves {@link #HOT_BLOOD} on the body as it starts
     * @param contacts       where its blows meet what is in front of it, in order — empty when none was measured
     * @param finishing      a tag it holds as it plays, which its chain's way from the entry refuses — or null
     */
    public record Move(
            String name,
            List<String> clips,
            List<Float> ends,
            Kind kind,
            String event,
            float committedUntil,
            boolean chained,
            @Nullable String readyWindow,
            float blendIn,
            float damage,
            List<Blow> blows,
            boolean heats,
            List<Contact> contacts,
            @Nullable String finishing) {

        /** The same move, its blade swinging over each {@code from, to} pair. */
        public Move striking(float... fromTo) {
            List<Blow> windows = new ArrayList<>();
            for (int i = 0; i + 1 < fromTo.length; i += 2) {
                windows.add(new Blow(fromTo[i], fromTo[i + 1]));
            }
            return new Move(
                    name,
                    clips,
                    ends,
                    kind,
                    event,
                    committedUntil,
                    chained,
                    readyWindow,
                    blendIn,
                    damage,
                    List.copyOf(windows),
                    heats,
                    contacts,
                    finishing);
        }

        /** The same move, followed in its montage by {@code clip} played up to {@code end}. */
        public Move then(String clip, float end) {
            List<String> all = new ArrayList<>(clips);
            all.add(clip);
            List<Float> stops = new ArrayList<>(ends);
            stops.add(end);
            return new Move(
                    name,
                    List.copyOf(all),
                    List.copyOf(stops),
                    kind,
                    event,
                    committedUntil,
                    chained,
                    readyWindow,
                    blendIn,
                    damage,
                    blows,
                    heats,
                    contacts,
                    finishing);
        }

        /** The same move, holding {@code window} over its first clip. */
        public Move readying(String window) {
            return new Move(
                    name,
                    clips,
                    ends,
                    kind,
                    event,
                    committedUntil,
                    chained,
                    window,
                    blendIn,
                    damage,
                    blows,
                    heats,
                    contacts,
                    finishing);
        }

        /** The same move, leaving {@link #HOT_BLOOD} as it starts. */
        public Move heating() {
            return new Move(
                    name,
                    clips,
                    ends,
                    kind,
                    event,
                    committedUntil,
                    chained,
                    readyWindow,
                    blendIn,
                    damage,
                    blows,
                    true,
                    contacts,
                    finishing);
        }

        /** The same move, a chain's last stage: holding {@code tag} as long as it plays — see {@link #LIGHT_FINISHING}. */
        public Move finishing(String tag) {
            return new Move(
                    name,
                    clips,
                    ends,
                    kind,
                    event,
                    committedUntil,
                    chained,
                    readyWindow,
                    blendIn,
                    damage,
                    blows,
                    heats,
                    contacts,
                    tag);
        }

        /**
         * Where its {@link #NEXT} window opens, montage seconds: at its last blow — the next press counts only once the
         * blade is landing, not from the stage's first frame (user's words, 2026-10-03: "连击的区间有点太快了，现在似乎是
         * 一开始就连击，我觉的是造成伤害的附近的区域"). A press before it is dropped. {@link #CHAIN_OPEN} for a move with no
         * blows.
         */
        public float chainOpens() {
            return blows.isEmpty() ? CHAIN_OPEN : blows.getLast().from();
        }

        /** The same move, its blows meeting what is in front at each {@code at, reach} pair — see {@link Contact}. */
        public Move reaching(float... atReach) {
            List<Contact> measured = new ArrayList<>();
            for (int i = 0; i + 1 < atReach.length; i += 2) {
                measured.add(new Contact(atReach[i], atReach[i + 1]));
            }
            return new Move(
                    name,
                    clips,
                    ends,
                    kind,
                    event,
                    committedUntil,
                    chained,
                    readyWindow,
                    blendIn,
                    damage,
                    blows,
                    heats,
                    List.copyOf(measured),
                    finishing);
        }

        /**
         * Where the move should have arrived by first, montage seconds: its first {@link Contact} — the end of its first
         * warp window, and how far its travel is read to for where it would land. A move with no contact measured: the
         * end of its first blow.
         */
        public float landsBy() {
            return !contacts.isEmpty()
                    ? contacts.getFirst().at()
                    : blows.isEmpty() ? 0f : blows.getFirst().to();
        }

        /** Its last {@link Contact} — what it keeps facing a thing it is aimed at through; {@link #landsBy} for none. */
        public float lastContact() {
            return !contacts.isEmpty() ? contacts.getLast().at() : landsBy();
        }

        /**
         * How far short of a thing it is aimed at the move stops, blocks to the thing's middle: the shortest of its
         * blows' reaches less {@link #AIM_BITE} — so every tip goes that far, and the thing's own half width, into it.
         * {@link #AIM_STOP_SHORT} for a move with no contact measured.
         */
        public float stopShort() {
            if (contacts.isEmpty()) {
                return AIM_STOP_SHORT;
            }
            float shortest = Float.MAX_VALUE;
            for (Contact contact : contacts) {
                shortest = Math.min(shortest, contact.reach());
            }
            return shortest - AIM_BITE;
        }

        /**
         * Where its blade is done — the end of its last blow, montage seconds.
         */
        public float lastBlowEnd() {
            float end = 0f;
            for (Blow blow : blows) {
                end = Math.max(end, blow.to());
            }
            return end;
        }

        /** The montage's length: every clip up to where it stops. */
        public float length() {
            float total = 0f;
            for (Float end : ends) {
                total += end;
            }
            return total;
        }
    }

    private static Move move(
            String name,
            String clip,
            float end,
            Kind kind,
            String event,
            float committedUntil,
            boolean chained,
            float blendIn,
            float damage) {
        return new Move(
                name,
                List.of(clip(clip)),
                List.of(end),
                kind,
                event,
                committedUntil,
                chained,
                null,
                blendIn,
                damage,
                List.of(),
                false,
                List.of(),
                null);
    }

    /** How long the charge's wind-up is: its whole clip, whose last frame is the charge's first. */
    public static final float CHARGING_LENGTH = 0.9667f;

    /**
     * The moves. Every time is seconds into the move's own montage, measured off the file: the blade windows are where
     * the blade's tip or middle moves faster than 30 blocks a second in the rig's own space, two hundredths either
     * side, gaps under a tenth closed, slivers dropped — and, for the two moves whose strike is not a swing, where it
     * travels: h3 is a thrust carried 2.3 blocks by the body, and x1 a draw that snaps from one pose to the next in a
     * single frame (its keys step), which no speed over a frame shows. The ends are where the pose is back in the
     * stance; most clips spend seconds getting there — the blade flourished and brought back to the guard — and then
     * hold the idle.
     */
    public static final List<Move> MOVES = List.of(
            // ---- the light chain ----
            move("Light1", "a1", 3.50f, Kind.ATTACK, LIGHT, 0.817f, true, MOVE_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.26f, 0.44f)
                    .reaching(0.350f, 1.62f),
            move("Light2", "a2", 3.83f, Kind.ATTACK, LIGHT, 0.667f, true, CHAIN_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.31f, 0.44f)
                    .reaching(0.417f, 1.20f),
            // nothing of a4 follows a3: its cancel point is after its last blow, and a4 cross-fades in
            move("Light3", "a3", 4.00f, Kind.ATTACK, LIGHT, 1.33f, true, CHAIN_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.38f, 0.50f, 0.66f, 0.80f, 1.18f, 1.27f)
                    .reaching(0.433f, 1.60f, 0.750f, 1.52f, 1.200f, 1.48f),
            move("Light4", "a4", 3.83f, Kind.ATTACK, LIGHT, 2.03f, false, CROSS_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.02f, 0.37f, 0.66f, 0.79f, 1.68f, 1.77f)
                    // the third swings behind the body: no contact
                    .reaching(0.233f, 1.46f, 0.733f, 0.95f)
                    .finishing(LIGHT_FINISHING),

            // ---- the light charge: the left button held. The wind-up and the charge in one montage, the one's last
            // frame being the other's first — and R during the wind-up is the slash, which cuts it ----
            move(
                            "Charge",
                            "charging",
                            CHARGING_LENGTH,
                            Kind.ATTACK,
                            CHARGE,
                            CHARGING_LENGTH + 1.17f,
                            false,
                            MOVE_BLEND_IN,
                            LIGHT_DAMAGE)
                    .then(clip("charge"), 4.75f)
                    .readying(R1_FROM_CHARGE)
                    .striking(
                            0.06f,
                            0.14f,
                            0.34f,
                            0.47f,
                            CHARGING_LENGTH + 0.14f,
                            CHARGING_LENGTH + 0.29f,
                            CHARGING_LENGTH + 0.41f,
                            CHARGING_LENGTH + 0.62f,
                            CHARGING_LENGTH + 0.93f,
                            CHARGING_LENGTH + 1.14f)
                    // the wind-up's first window only raises the blade, off to the side; its second and the charge's
                    // three reach out in front
                    .reaching(
                            0.400f,
                            1.80f,
                            CHARGING_LENGTH + 0.217f,
                            1.48f,
                            CHARGING_LENGTH + 0.467f,
                            1.67f,
                            CHARGING_LENGTH + 1.067f,
                            1.57f),

            // ---- R: the heavy chain — unless the slash is ready ----
            move("Heavy1", "h1", 4.77f, Kind.ATTACK, HEAVY, 0.783f, true, MOVE_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.39f, 0.52f)
                    .reaching(0.483f, 1.33f),
            move("Heavy2", "h2", 4.95f, Kind.ATTACK, HEAVY, 0.833f, true, CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.05f, 0.30f, 0.53f, 0.65f)
                    .reaching(0.250f, 1.45f, 0.617f, 1.30f),
            move("Heavy3", "h3", 4.80f, Kind.ATTACK, HEAVY, 0.600f, true, CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.15f, 0.45f)
                    .reaching(0.433f, 1.49f),
            move("Heavy4", "h4", 4.27f, Kind.ATTACK, HEAVY, 0.63f, false, CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.46f, 0.55f)
                    .reaching(0.550f, 1.22f)
                    .finishing(HEAVY_FINISHING),
            // the frost night slash: firm, as a skill is
            move("FrostNight", "r1", 5.67f, Kind.SKILL, HEAVY, 0.97f, false, MOVE_BLEND_IN, SLASH_DAMAGE)
                    .striking(0.69f, 0.89f)
                    .reaching(0.800f, 1.70f),

            // ---- the back side button: the war arts, and the special ----
            move("Skill1", "s1", 4.38f, Kind.SKILL, SKILL, 0.92f, true, MOVE_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.45f, 0.80f)
                    .reaching(0.717f, 1.37f),
            // s2 begins from the idle, not from s1: a cross-fade
            move("Skill2", "s2", 5.77f, Kind.SKILL, SKILL, 1.00f, true, CROSS_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.31f, 0.59f, 0.68f, 0.80f)
                    .reaching(0.333f, 1.27f, 0.750f, 1.34f),
            move("Skill3", "s3", 5.25f, Kind.SKILL, SKILL, 0.80f, false, CHAIN_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.23f, 0.39f, 0.49f, 0.77f)
                    .reaching(0.350f, 1.48f, 0.667f, 1.45f)
                    .finishing(SKILL_FINISHING),
            // and while hot-blooded, the forked third: from the idle as well, so a cross-fade out of s2 at 1.000
            move("Skill3S", "s3s", 6.25f, Kind.SKILL, SKILL, 0.93f, false, CROSS_BLEND_IN, HOT_SKILL_DAMAGE)
                    .striking(0.06f, 0.60f, 0.79f, 0.87f)
                    .reaching(0.333f, 1.53f, 0.883f, 1.37f)
                    .finishing(SKILL_FINISHING),
            move("Special", "x1", 5.53f, Kind.SKILL, SPECIAL, 1.60f, false, MOVE_BLEND_IN, SPECIAL_DAMAGE)
                    // the second window runs to 1.30, past where its travel slows (1.22): the blade comes round in
                    // front of the body 1.20 to 1.30, in the rig's own space, which a speed measured over a frame of
                    // keys that step does not show
                    .striking(0.52f, 0.68f, 1.05f, 1.30f)
                    // a draw: the blade is behind the body through the first window and gone from the rig after it, so
                    // only the second meets anything in front
                    .reaching(1.250f, 0.92f)
                    .heating());

    /** The move called {@code name}. */
    public static Move move(String name) {
        for (Move move : MOVES) {
            if (move.name().equals(name)) {
                return move;
            }
        }
        throw new IllegalArgumentException("no snow sword move called " + name);
    }

    // ---- the ways on ----

    /**
     * One way on — an arrow of the graph.
     *
     * @param from      the move it leaves, or null for the entry
     * @param input     the press that takes it
     * @param to        the move it goes on to
     * @param window    the combo window of {@code from}'s montage the press has to come in, or empty for the whole move
     * @param requires  tags the body has to hold
     * @param ignores   tags the body may not hold
     * @param immediate whether it cuts {@code from} at once rather than waiting for its cancel point
     */
    public record Way(
            @Nullable String from,
            String input,
            String to,
            String window,
            List<String> requires,
            List<String> ignores,
            boolean immediate) {

        Way in(String window) {
            return new Way(from, input, to, window, requires, ignores, immediate);
        }

        Way requiring(String tag) {
            return new Way(from, input, to, window, plus(requires, tag), ignores, immediate);
        }

        Way ignoring(String tag) {
            return new Way(from, input, to, window, requires, plus(ignores, tag), immediate);
        }

        Way immediately() {
            return new Way(from, input, to, window, requires, ignores, true);
        }

        private static List<String> plus(List<String> tags, String tag) {
            List<String> out = new ArrayList<>(tags);
            out.add(tag);
            return List.copyOf(out);
        }
    }

    private static Way entry(String input, String to) {
        return new Way(null, input, to, "", List.of(), List.of(), false);
    }

    private static Way way(String from, String input, String to) {
        return new Way(from, input, to, "", List.of(), List.of(), false);
    }

    /**
     * The ways on, in the graph's order — a move's ways for one press are tried in it. A press of another string's
     * key goes on from the entry's at the move's cancel point; one of a move's own keys that no window of its own takes is
     * nothing, until its windows and its cancel point are past — then what {@link #LATE_PRESS} says (the combo's rule,
     * {@code ComboRules}).
     */
    public static final List<Way> WAYS = List.of(
            // ---- the entry: what a press starts with nothing playing — or, at its cancel point, out of a move it is
            // another string to; and the chain over, past a stage's window ----
            entry(LIGHT, "Light1").ignoring(LIGHT_FINISHING),
            entry(CHARGE, "Charge"),
            entry(HEAVY, "FrostNight").requiring(R1_READY),
            entry(HEAVY, "Heavy1").ignoring(HEAVY_FINISHING),
            entry(SKILL, "Skill1").ignoring(SKILL_FINISHING),
            entry(SPECIAL, "Special"),

            // ---- the light chain: each stage in its next window ----
            way("Light1", LIGHT, "Light2").in(NEXT),
            way("Light2", LIGHT, "Light3").in(NEXT),
            way("Light3", LIGHT, "Light4").in(NEXT),

            // ---- the charge: R in its wind-up is the slash, cutting it; R after it, the heavy chain at its cancel
            // point ----
            way("Charge", HEAVY, "FrostNight").requiring(R1_READY).immediately(),
            way("Charge", HEAVY, "Heavy1").ignoring(R1_READY),

            // ---- the slash: R as it swings is nothing while R is still the slash — a way of its own the body cannot
            // take, over the whole move — and the heavy chain at its cancel point once that has run out ----
            way("FrostNight", HEAVY, "Heavy1").ignoring(R1_READY),

            // ---- the heavy chain: the slash whenever it is ready, at the stage's cancel point; else the next stage
            // ----
            way("Heavy1", HEAVY, "FrostNight").requiring(R1_READY),
            way("Heavy1", HEAVY, "Heavy2").in(NEXT).ignoring(R1_READY),
            way("Heavy2", HEAVY, "FrostNight").requiring(R1_READY),
            way("Heavy2", HEAVY, "Heavy3").in(NEXT).ignoring(R1_READY),
            way("Heavy3", HEAVY, "FrostNight").requiring(R1_READY),
            way("Heavy3", HEAVY, "Heavy4").in(NEXT).ignoring(R1_READY),

            // ---- the war arts: the third forks on hot blood ----
            way("Skill1", SKILL, "Skill2").in(NEXT),
            way("Skill2", SKILL, "Skill3S").in(NEXT).requiring(HOT_BLOOD),
            way("Skill2", SKILL, "Skill3").in(NEXT).ignoring(HOT_BLOOD));

    /**
     * What a move's own key does once its windows are past — every other move's nothing, playing out: a chain's
     * stage pressed after its next window starts the chain over from the entry; the charge, the special and the slash
     * pressed again once their swing is spent start over (the user, 2026-10-31: 不算 / 回入口 / 自身).
     */
    public static final Map<String, ComboLatePress> LATE_PRESS = Map.ofEntries(
            Map.entry("Light1", ComboLatePress.ENTRY),
            Map.entry("Light2", ComboLatePress.ENTRY),
            Map.entry("Light3", ComboLatePress.ENTRY),
            Map.entry("Heavy1", ComboLatePress.ENTRY),
            Map.entry("Heavy2", ComboLatePress.ENTRY),
            Map.entry("Heavy3", ComboLatePress.ENTRY),
            Map.entry("Skill1", ComboLatePress.ENTRY),
            Map.entry("Skill2", ComboLatePress.ENTRY),
            Map.entry("Charge", ComboLatePress.SELF),
            Map.entry("Special", ComboLatePress.SELF),
            Map.entry("FrostNight", ComboLatePress.SELF));

    // ---- aiming: what a move bends its travel toward (Motion Warping) ----

    /**
     * The warp target a thing a move locks onto is set as, as the move starts ({@code ComboGraphExamples.aimFunction}): followed, and
     * carried to, stopped short of it ({@link Move#stopShort}).
     */
    public static final String AIM_TARGET = "Target";
    /**
     * And the one the same thing is faced under ({@link #AIM_TURN_RATE}), no offset: Unreal's {@code Facing} turns toward
     * the target's location, and the stopped-short one is a point between the thing and the body — a thing nearer than
     * the stop would have the body turn its back on it. The play hands the facing to the two until it ends.
     */
    public static final String AIM_FACE = "Face";
    /**
     * And the one the way a movement key asks is set as, when nothing is found that way: the point the move would land
     * at, and the key's way as the facing there. Its own name because its window turns to the target's facing and not
     * toward the point: the body ends its travel on the point, where the way to it has no direction — the dash left
     * ended 42° off left facing it.
     */
    public static final String AIM_WAY = "Way";
    /**
     * How far from where a move would land a target is looked for, blocks — its own travel to its first blow's
     * contact ({@link Move#landsBy}), laid along the movement key or the body's facing. A light swing that barely steps
     * looks in front of the body; the side button's war art, flying six blocks, looks six blocks out (user's words,
     * 2026-10-03: "以本来要飞到的目的地为原点附近范围内的做root wraping").
     */
    public static final float AIM_RADIUS = 3.5f;
    /**
     * How far short of a target a move with no {@link Contact} measured stops, on the line back to the body; a move
     * with one stops at its blade's reach less {@link #AIM_BITE} ({@link Move#stopShort}). No further than it already
     * is: a thing already in reach is struck where the body stands, not backed away from.
     */
    public static final float AIM_STOP_SHORT = 1.4f;
    /**
     * How far past a target's middle the tip of the blade reaches at the moment of contact, blocks — plus the thing's
     * own half width: a quarter block into a zombie's middle is more than half a block into its box. A fixed 1.4 had the
     * war art's tip, 1.37 out, short of the middle of everything it was aimed at.
     */
    public static final float AIM_BITE = 0.25f;
    /** How far a target may get, across the ground, before the move lets go of it: past where the farthest looks. */
    public static final float AIM_GIVE_UP = 12f;
    /**
     * How fast an aimed move turns the body to its target, degrees a second — the warp window's
     * {@code ConstantRate} (Unreal's {@code EMotionWarpRotationMethod}): round in a quarter of a second at the most, then
     * held on it, a target that moves included, to its last blow's contact ({@link Move#lastContact}); after that the
     * play's lock keeps the facing where it is (Set Combo Move Turn).
     */
    public static final float AIM_TURN_RATE = 720f;
    /** How much of a movement key counts as a direction asked for. */
    public static final float AIM_INPUT = 0.1f;
    /**
     * How far from the body's facing a movement key may point and still ask for no direction, degrees: W alone. Held
     * with the mouse it steers the move instead, as asked (2026-10-02) — an aimed play would take that from it.
     */
    public static final float AIM_AHEAD_CONE = 30f;

    // ---- the block, and what a blow on it does ----

    public static final String BLOCK_START = "start";
    public static final String BLOCK_LOOP = "loop";
    public static final String BLOCK_END = "end";
    /** The block montage's section a blow the block takes plays — {@code block_hit}, back to the loop after. */
    public static final String BLOCK_HIT = "hit";

    /**
     * The two parries, by turns, in the order the parried event's magnitude counts them: {@code parry1} and
     * {@code parry2}, the blade swept to one side and then the other. Both deflect at a tenth of a second and slide
     * back a block and a half ({@value #PARRY_SLIDE} s, 95% of it), then recover into the idle.
     */
    public static final List<String> PARRY_SECTIONS = List.of("1", "2");

    public static final List<String> PARRY_CLIPS = List.of(clip("parry1"), clip("parry2"));
    public static final List<Float> PARRY_ENDS = List.of(1.52f, 1.52f);
    /** A parry's committed part: the deflection and the slide back. */
    public static final float PARRY_SLIDE = 0.25f;

    /** The knock back — {@code parry3}: thrown five blocks back over 0.6 s, then up again. */
    public static final String KNOCKED_CLIP = clip("parry3");

    public static final float KNOCKED_END = 2.18f;
    public static final float KNOCKED_SLIDE = 0.6f;

    /**
     * Every tag above that is the sword's alone, declared — the example's tag table, so the editor's tag pickers and
     * the Tags panel list them with what each one means. The standard ones it uses are the framework's to declare.
     */
    public static List<GameplayTagTable.Entry> tagTable() {
        List<GameplayTagTable.Entry> rows = new ArrayList<>();
        BiConsumer<String, String> row = (name, comment) -> rows.add(new GameplayTagTable.Entry(name, comment));

        // the standard input tags (the attack, the heavy attack, the skill, the block) are declared already
        row.accept(CHARGE, "The left button, held past the hold threshold: the light charge");
        row.accept(SPECIAL, "The back side button, held: the special");
        row.accept(BLOCK_HELD_INPUT, "The block key, still held as nothing acts: the block raised again");
        row.accept(MOVE, "The player asks to move, every frame the move keys are held");

        row.accept(COMMITTED, "Something is in the part nothing may cut into");
        row.accept(FIRM_COMMITTED, "What the block waits for instead of cutting: a parry, a knock back");
        row.accept(PARRY_COMMITTED, "A parry's deflection, or its start");
        row.accept(PARRY_SWING, "A parry's committed window: the deflection and the slide back");
        row.accept(KNOCKED_COMMITTED, "A knock back's slide, or its start");
        row.accept(KNOCKED_BACK, "A knock back's committed window: the slide");
        row.accept(REACTION_WAITING, "The block waits behind a parry or a knock back");
        row.accept(startingTag(REACTION_WAITING), "The block has been let go and its montage is not playing yet");
        row.accept(startingTag(PARRY_COMMITTED), "A parry is played and its committed window has not opened yet");
        row.accept(
                startingTag(KNOCKED_COMMITTED), "A knock back is played and its committed window has not opened yet");
        row.accept(LIGHT_FINISHING, "The fourth light stage is playing: a tap starts no new chain until it is done");
        row.accept(HEAVY_FINISHING, "The fourth heavy stage is playing: R starts no new chain until it is done");
        row.accept(SKILL_FINISHING, "The third war art is playing: a tap starts no new chain until it is done");
        row.accept(R1_READY, "R is the frost night slash now, not a heavy stage");
        row.accept(R1_FROM_CHARGE, "The light charge's wind-up: R now is the slash, cutting it");
        row.accept(R1_FROM_PARRY, "Just after a parry: R now is the slash");
        row.accept(HOT_BLOOD, "Hot blood (热血难凉), left by the special: the third war art is s3s");

        row.accept(
                BLOCK_HELD_ABILITY, "The block raised again by the key still held: straight into the loop, no parry");
        return rows;
    }

    /**
     * Every input tag a move is pressed by — what the moves' combo ability answers to on its row, since a combo hears an
     * input only through the tags its grant answers to.
     */
    public static GameplayTagContainer inputs() {
        GameplayTagContainer inputs = new GameplayTagContainer();
        for (Move move : MOVES) {
            inputs.add(GameplayTag.of(move.event()));
        }
        return inputs;
    }
}
