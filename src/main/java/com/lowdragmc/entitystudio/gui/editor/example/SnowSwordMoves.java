package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The snow-parting blade's combo table</b> — every move it has, as data: which clip it plays, which
 * press asks for it, what it needs to have just happened, and what it leaves behind for the next one.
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
 * <h2>How a row becomes a move</h2>
 *
 * <p>The Wither Queen's way ({@link AresMoves}), and the shared pieces of it ({@link ComboGraphs}): each row is
 * one Gameplay Ability, started by the Gameplay Event its press sends; several listen for the same event, and
 * their <b>activation requirements</b> say which of them it is — the second light stage needs
 * {@code next(LIGHT_1)}, which only the first stage's montage holds. So the table has no branches in it: what follows
 * what is which tag a montage holds and which tag an ability asks for.
 *
 * <p>Three rows are told apart only by tags, not by keys:
 * <ul>
 *   <li><b>R</b> asks the four heavy stages and the frost night slash at once. The slash needs
 *       {@link #R1_READY} — held over the charge's wind-up ({@link #R1_FROM_CHARGE}) and for
 *       {@value #COUNTER_SECONDS} s after every parry ({@link #R1_FROM_PARRY}) — and every heavy stage refuses it,
 *       so R is the slash exactly there.</li>
 *   <li><b>The third war art</b> is s3, or s3s while {@link #HOT_BLOOD} is held: one refuses the tag, the other
 *       needs it.</li>
 * </ul>
 *
 * <h2>The windows every move carries</h2>
 *
 * <p>On notify tracks of their own — Committed, Chain and Attack — because they overlap and a track holds
 * windows that do not ({@code AresMoves}' rule). A press during a move's committed part <b>waits</b> for it and
 * starts there; the chain window says a press now continues the chain.
 *
 * <p>⭐ The committed part of a stage ends at the frame the <b>next stage begins from</b> — measured off the
 * file, as the queen's were: {@code a2}'s first frame is {@code a1}'s pose at 0.817 s (6° at the most over the
 * 26 joints), {@code a3}'s is {@code a2}'s at 0.667 (exact); {@code h2}, {@code h3} and {@code h4} begin from
 * {@code h1} at 0.783, {@code h2} at 0.833 and {@code h3} at 0.600; {@code s3} from {@code s2} at 1.000
 * (exact). Where nothing was drawn to follow — {@code a3} into {@code a4}, {@code s1} into {@code s2},
 * {@code s2} into {@code s3s}, which begin from the idle — the committed part ends where the motion has died
 * down, and the next one cross-fades in.
 *
 * <h2>Who waits for whom</h2>
 *
 * <pre>
 *   state.snow.committed                    every move waits until nothing under it is held
 *     .attack.&lt;move&gt;   .attack.starting     a left-button or R move's — the block cuts it
 *     .firm.skill.&lt;move&gt; .firm.skill.starting a side-button move's, or the slash's — the block waits for it
 *     .firm.parry.swing  .firm.parry.starting a parry's deflection — and for this
 *     .firm.knocked.back .firm.knocked.starting a knock back's slide — and for this
 *     .reaction          .reaction.starting  a block waiting — and let go, until it is up; a move goes after it
 *   state.snow.queued                       a move waiting: every other move is refused (first press wins)
 * </pre>
 */
public final class SnowSwordMoves {

    private SnowSwordMoves() {
    }

    // ---- the events the keys send ----

    public static final String LIGHT = "event.snow.light";
    /** The left button held past the hold threshold: the light charge. */
    public static final String CHARGE = "event.snow.charge";
    public static final String HEAVY = "event.snow.heavy";
    /** The back side button, tapped: the war arts. */
    public static final String SKILL = "event.snow.skill";
    /** The back side button, held: the special. */
    public static final String SPECIAL = "event.snow.special";
    /**
     * <b>The player is asking to move</b> — sent every frame the move keys are held, and heard by the block as it is
     * lowered, which ends itself. A move walks out of its recovery by its montage's Input Lock Window instead
     * ({@code ComboGraphs.lockWindow}), whoever asks it to move.
     */
    public static final String MOVE = "event.snow.move";

    // ---- what the guard tells the reactions ----

    /** A blow the block took: the block plays its hit. */
    public static final String BLOCKED_EVENT = "event.snow.blocked";
    /** A blow in the block's opening: a parry; its magnitude is which of the two, 0 or 1 ({@link #PARRY_SECTIONS}). */
    public static final String PARRIED_EVENT = "event.snow.parried";
    /** A blow of {@link #BIG_IMPACT} or more on the raised block: thrown back. */
    public static final String KNOCKED_EVENT = "event.snow.knocked";

    // ---- the tags ----

    /** Held by every move while it runs — waiting or playing — and by a parry and a knock back. */
    public static final String ACTING = "state.snow.acting";
    /** <b>A move is waiting for the committed part of another to end</b> — every other move is refused meanwhile. */
    public static final String QUEUED = "state.snow.queued";
    /** Every committed window is under this, so "wait for whatever is committed" is one tag. */
    public static final String COMMITTED = "state.snow.committed";
    /** A left-button or R move's committed windows — what the block cuts. */
    public static final String ATTACK_COMMITTED = COMMITTED + ".attack";
    /** What the block waits for instead of cutting: a skill's committed part, a parry's, a knock back's. */
    public static final String FIRM_COMMITTED = COMMITTED + ".firm";
    public static final String SKILL_COMMITTED = FIRM_COMMITTED + ".skill";
    public static final String PARRY_COMMITTED = FIRM_COMMITTED + ".parry";
    /** A parry's committed window: the deflection and the slide back. */
    public static final String PARRY_SWING = PARRY_COMMITTED + ".swing";
    public static final String KNOCKED_COMMITTED = FIRM_COMMITTED + ".knocked";
    /** A knock back's committed window: the slide. */
    public static final String KNOCKED_BACK = KNOCKED_COMMITTED + ".back";
    /** <b>A block waiting behind something firm</b>. Under {@link #COMMITTED}, so a move pressed meanwhile waits for it too. */
    public static final String REACTION_WAITING = COMMITTED + ".reaction";

    /** Held from the play until the move's own committed window has opened — see {@code AresMoves.startingTag}. */
    public static String startingTag(String kindCommitted) {
        return kindCommitted + ".starting";
    }

    /**
     * <b>A light stage is playing, or just played</b> — held from its first frame until its chain window closes, and
     * refused by the chain's first stage: a press then never starts the chain over. Which press is the next stage is
     * the narrower window under it, {@link #next}.
     */
    public static final String LIGHT_1 = "state.snow.chain.light.1";
    public static final String LIGHT_2 = "state.snow.chain.light.2";
    public static final String LIGHT_3 = "state.snow.chain.light.3";
    public static final List<String> ANY_LIGHT = List.of(LIGHT_1, LIGHT_2, LIGHT_3);
    public static final String HEAVY_1 = "state.snow.chain.heavy.1";
    public static final String HEAVY_2 = "state.snow.chain.heavy.2";
    public static final String HEAVY_3 = "state.snow.chain.heavy.3";
    public static final List<String> ANY_HEAVY = List.of(HEAVY_1, HEAVY_2, HEAVY_3);
    public static final String SKILL_1 = "state.snow.chain.skill.1";
    public static final String SKILL_2 = "state.snow.chain.skill.2";
    public static final List<String> ANY_SKILL = List.of(SKILL_1, SKILL_2);

    /**
     * <b>A press now is the next stage</b>: the window under a stage's chain tag that opens at its last blow
     * ({@link Move#chainOpens}) and closes with it — what the next stage needs. A press before it is dropped: the chain
     * tag is already held, so the first stage refuses it, and this is not yet, so the next stage does too (user's
     * words, 2026-10-03: "连击的区间…是造成伤害的附近的区域"; and the first version, which held only this, let a press
     * early in the second stage start the first again — "只能连击刀第二段就没了").
     */
    public static String next(String chainTag) {
        return chainTag + ".next";
    }
    /**
     * <b>A chain's last stage is running</b> — held by it for as long as it runs, the recovery included, and refused by
     * the chain's first stage: a press during the finisher does not wait behind it to start the chain over, it is
     * dropped; the chain starts again once the finisher has played out or been walked out of (user's words,
     * 2026-10-03: "应该打完了4后才能再触发（至少也要取消了后摇后）").
     */
    public static final String LIGHT_FINISHING = "state.snow.chain.light.finishing";
    public static final String HEAVY_FINISHING = "state.snow.chain.heavy.finishing";
    public static final String SKILL_FINISHING = "state.snow.chain.skill.finishing";

    /**
     * <b>R is the frost night slash now</b> — the parent of the two windows that make it so, which the slash
     * needs and every heavy stage refuses (a tag requirement matches what is under it).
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

    /** <b>Hot blood</b> (热血难凉) — held while the special's effect lasts: the third war art is s3s. */
    public static final String HOT_BLOOD = "state.snow.hot_blood";
    /** How long it lasts after the special, and from the start again when the special is cast again. */
    public static final float HOT_BLOOD_SECONDS = 30f;

    /** Held for as long as the block is up — not while it waits behind something, and not while it comes down. */
    public static final String BLOCKING = "state.snow.blocking";
    /** The block's opening: a blow landing now is parried rather than blocked. */
    public static final String PARRY_WINDOW = "state.snow.parry";

    public static final String ATTACK_ABILITY = "ability.snow.attack";
    public static final String SKILL_ABILITY = "ability.snow.skill";
    public static final String BLOCK_ABILITY = "ability.snow.block";
    /** The block raised again by the key still held — under the block's tag, so what cuts the one cuts the other. */
    public static final String BLOCK_HELD_ABILITY = BLOCK_ABILITY + ".held";
    public static final String BLOCKED_ABILITY = "ability.snow.reaction.blocked";
    public static final String PARRY_ABILITY = "ability.snow.reaction.parry";
    public static final String KNOCKED_ABILITY = "ability.snow.reaction.knocked";

    // ---- the numbers ----

    /**
     * How long a chain window stays open past the frame the next stage starts from — past it, a press starts a
     * new chain. The queen's ({@link AresMoves#CHAIN_GRACE}).
     */
    public static final float CHAIN_GRACE = AresMoves.CHAIN_GRACE;
    /**
     * Where a window over a move's first clip opens when nothing else says — a tick into the clip, so its start is
     * crossed rather than landed on: the ready window's, and the chain tag's. The {@link #next} window under the chain
     * tag opens at the move's own last blow instead ({@link Move#chainOpens}).
     */
    public static final float CHAIN_OPEN = AresMoves.CHAIN_OPEN;
    /** How much of the block's opening is a parry rather than a block. */
    public static final float PARRY_SECONDS = 0.25f;
    /** A blow at least this heavy, landing on the raised block, throws the body back ({@code parry3}). */
    public static final float BIG_IMPACT = 6f;
    /** How hard a blocked blow's striker is pushed back — a raised shield's push — and a parried one's. */
    public static final float BLOCK_PUSH = 0.5f;
    public static final float PARRY_PUSH = 1.0f;
    /** The block's input id — the one grant in the set a key drives directly, because it has to hear the key go up. */
    public static final int BLOCK_INPUT = 1;
    /**
     * <b>The block raised again, with no press</b> — the key held through something that cut it — on an input id of its
     * own: it goes straight into the loop, past the opening, so only a press opens a parry ("a blow within a quarter
     * second <i>after pressing</i>").
     */
    public static final int BLOCK_HELD_INPUT = 2;

    /** What a blow is worth, by what kind of move struck it. */
    public static final float LIGHT_DAMAGE = 3f;
    public static final float HEAVY_DAMAGE = 6f;
    public static final float SKILL_DAMAGE = 5f;
    public static final float HOT_SKILL_DAMAGE = 6f;
    public static final float SPECIAL_DAMAGE = 8f;
    public static final float SLASH_DAMAGE = 10f;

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
     * <b>The animations the file has that are not moves</b> — eight leftovers of an earlier export, two STEP keys
     * each (a pose held, not an animation): the combat walk, run, jump and fall under their old names. Left out of
     * the import, so the library lists only what the character plays.
     */
    public static final List<String> LEFTOVER_CLIPS = List.of(
            "横刀_向前战斗移动__b_fight_run", "横刀_向右战斗移动__b_fight_run_r",
            "横刀_向后战斗移动__b_fight_run_b", "横刀_向左战斗移动__b_fight_run_l",
            "横刀_战斗疾跑__b_fight_rush", "横刀_空中循环__b_fight_jump_01_loop",
            "横刀_落地__b_fight_jump_01_end", "横刀_起跳_01__b_fight_jump_01_in");

    public enum Kind {
        /** A left-button or R move: the block cuts it. */
        ATTACK(ATTACK_ABILITY, ATTACK_COMMITTED),
        /** A side-button move, or the slash: the block waits for it. */
        SKILL(SKILL_ABILITY, SKILL_COMMITTED);

        final String abilityTag;
        final String committedTag;

        Kind(String abilityTag, String committedTag) {
            this.abilityTag = abilityTag;
            this.committedTag = committedTag;
        }

        /** What a move of this kind holds between its play and its window. */
        public String startingTag() {
            return SnowSwordMoves.startingTag(committedTag);
        }
    }

    /** <b>One stretch of the montage in which the blade swings</b> — an Attack Window over it. Seconds into the montage. */
    public record Blow(float from, float to) {
    }

    /**
     * <b>Where one of a move's blows meets what is in front of it</b>: the moment its blade's tip is furthest out
     * ahead of the body within the blow, montage seconds, and how far out that is, blocks — measured off the file in
     * the rig's own space ({@code .claude-tmp/ss/ss_contact.py}, "FURTHEST": the tip of the blade, 1.26 units up
     * {@code Tool_R}, against the root — the hips — across the ground). A blow whose blade never comes out in front (a
     * draw behind the body, a recovery) has none.
     *
     * <p>A warp window ends at each ({@code SnowSwordExample.writeMoveMontage}): Unreal's Motion Warping brings the
     * body to its target by the end of a window and plays what follows as drawn, so one window per blow puts the body
     * in reach as each blow comes round — where one window to the last blow brought it there only after the first had
     * gone by (the war art's body was still two blocks short as it swung, 2026-10-03), and one to the first let a dash
     * that goes on after it carry the body past what it was aimed at.
     */
    public record Contact(float at, float reach) {
    }

    /**
     * One row.
     *
     * @param name           the asset suffix — {@code "Light1"} is {@code <prefix>Light1}
     * @param clips          the animations, by their names in the file, one after another — two for the charge
     * @param ends           where each of them stops playing, clip seconds: where the pose is back in the stance
     *                       the clip ends on (within 0.15 of a block over the body) — the rest of every clip is
     *                       the idle held
     * @param kind           left button or R, or the side button
     * @param event          the event that asks for it
     * @param committedUntil montage seconds: the end of the part nothing may cut into, which is also where a move
     *                       queued behind it starts
     * @param chainTag       what it holds for its chain, or null: from its first frame to {@code committedUntil + }
     *                       {@link #CHAIN_GRACE}, and {@link #next} of it from {@link #chainOpens} to the same
     * @param readyWindow    a {@link #R1_READY} window it holds over its first clip, or null
     * @param requires       tags it cannot start without
     * @param refuses        tags it will not start under, beyond {@link #QUEUED} and its own committed window
     * @param cuts           abilities it cancels as it starts — Unreal's {@code CancelAbilitiesWithTag}
     * @param restarts       whether pressing it again after its committed part starts it over
     * @param blendIn        how fast it takes the body over
     * @param damage         what one of its blows is worth
     * @param blows          where the blade swings, montage seconds
     * @param heats          whether it leaves {@link #HOT_BLOOD} on the body as it plays
     * @param contacts       where its blows meet what is in front of it, in order — empty when none was measured
     * @param finishing      a tag it holds as it runs, which its chain's first stage refuses — a press then starts
     *                       nothing — or null
     */
    public record Move(String name, List<String> clips, List<Float> ends, Kind kind, String event, float committedUntil,
                       @Nullable String chainTag, @Nullable String readyWindow, List<String> requires,
                       List<String> refuses, List<String> cuts, boolean restarts, float blendIn, float damage,
                       List<Blow> blows, boolean heats, List<Contact> contacts, @Nullable String finishing) {

        /** The same move, its blade swinging over each {@code from, to} pair. */
        public Move striking(float... fromTo) {
            List<Blow> windows = new ArrayList<>();
            for (int i = 0; i + 1 < fromTo.length; i += 2) {
                windows.add(new Blow(fromTo[i], fromTo[i + 1]));
            }
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, readyWindow, requires, refuses,
                    cuts, restarts, blendIn, damage, List.copyOf(windows), heats, contacts, finishing);
        }

        /** The same move, followed in its montage by {@code clip} played up to {@code end}. */
        public Move then(String clip, float end) {
            List<String> all = new ArrayList<>(clips);
            all.add(clip);
            List<Float> stops = new ArrayList<>(ends);
            stops.add(end);
            return new Move(name, List.copyOf(all), List.copyOf(stops), kind, event, committedUntil, chainTag,
                    readyWindow, requires, refuses, cuts, restarts, blendIn, damage, blows, heats, contacts, finishing);
        }

        /** The same move, holding {@code window} over its first clip. */
        public Move readying(String window) {
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, window, requires, refuses, cuts,
                    restarts, blendIn, damage, blows, heats, contacts, finishing);
        }

        /** The same move, cancelling what is under {@code abilityTags} as it starts. */
        public Move cutting(String... abilityTags) {
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, readyWindow, requires, refuses,
                    List.of(abilityTags), restarts, blendIn, damage, blows, heats, contacts, finishing);
        }

        /** The same move, leaving {@link #HOT_BLOOD} as it plays. */
        public Move heating() {
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, readyWindow, requires, refuses,
                    cuts, restarts, blendIn, damage, blows, true, contacts, finishing);
        }

        /**
         * The same move, a chain's last stage: holding {@code tag} as long as it runs, which the chain's first stage
         * refuses — see {@link #LIGHT_FINISHING}.
         */
        public Move finishing(String tag) {
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, readyWindow, requires, refuses,
                    cuts, restarts, blendIn, damage, blows, heats, contacts, tag);
        }

        /**
         * <b>Where its chain window opens</b>, montage seconds: at its last blow — the next press counts only once the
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
            return new Move(name, clips, ends, kind, event, committedUntil, chainTag, readyWindow, requires, refuses,
                    cuts, restarts, blendIn, damage, blows, heats, List.copyOf(measured), finishing);
        }

        /**
         * <b>Where the move should have arrived by first</b>, montage seconds: its first {@link Contact} — the end of
         * its first warp window, and how far its travel is read to for where it would land. A move with no contact
         * measured: the end of its first blow.
         */
        public float landsBy() {
            return !contacts.isEmpty() ? contacts.getFirst().at() : blows.isEmpty() ? 0f : blows.getFirst().to();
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

        /** The window this move holds while it is committed — its own, so it can refuse to restart inside it. */
        public String committedTag() {
            return kind.committedTag + "." + name.toLowerCase(java.util.Locale.ROOT);
        }

        public String abilityTag() {
            return kind.abilityTag + "." + name.toLowerCase(java.util.Locale.ROOT);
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

    private static Move move(String name, String clip, float end, Kind kind, String event, float committedUntil,
                             @Nullable String chainTag, List<String> requires, List<String> refuses, boolean restarts,
                             float blendIn, float damage) {
        return new Move(name, List.of(clip(clip)), List.of(end), kind, event, committedUntil, chainTag, null,
                requires, refuses, List.of(), restarts, blendIn, damage, List.of(), false, List.of(), null);
    }

    /** How long the charge's wind-up is: its whole clip, whose last frame is the charge's first. */
    public static final float CHARGING_LENGTH = 0.9667f;

    /**
     * <b>The table.</b> Every time is seconds into the move's own montage, measured off the file
     * ({@code .claude-tmp/ss}): the blade windows are where the blade's tip or middle moves faster than 30 blocks a
     * second in the rig's own space, two hundredths either side, gaps under a tenth closed, slivers dropped — and, for
     * the two moves whose strike is not a swing, where it travels: h3 is a thrust carried 2.3 blocks by the body, and
     * x1 a draw that snaps from one pose to the next in a single frame (its keys step), which no speed over a frame
     * shows. The ends are where the pose is back in the stance; most clips spend seconds getting there — the blade
     * flourished and brought back to the guard — and then hold the idle.
     */
    public static final List<Move> MOVES = List.of(
            // ---- the light chain: every tap asks all four; a tap during the fourth starts nothing ----
            move("Light1", "a1", 3.50f, Kind.ATTACK, LIGHT, 0.817f, LIGHT_1, List.of(),
                    concat(ANY_LIGHT, List.of(LIGHT_FINISHING)), true, MOVE_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.26f, 0.44f)
                    .reaching(0.350f, 1.62f),
            move("Light2", "a2", 3.83f, Kind.ATTACK, LIGHT, 0.667f, LIGHT_2, List.of(next(LIGHT_1)), List.of(), false,
                    CHAIN_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.31f, 0.44f)
                    .reaching(0.417f, 1.20f),
            // nothing of a4 follows a3: its committed part ends after its last blow, and a4 cross-fades in
            move("Light3", "a3", 4.00f, Kind.ATTACK, LIGHT, 1.33f, LIGHT_3, List.of(next(LIGHT_2)), List.of(), false,
                    CHAIN_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.38f, 0.50f, 0.66f, 0.80f, 1.18f, 1.27f)
                    .reaching(0.433f, 1.60f, 0.750f, 1.52f, 1.200f, 1.48f),
            move("Light4", "a4", 3.83f, Kind.ATTACK, LIGHT, 2.03f, null, List.of(next(LIGHT_3)), List.of(), false,
                    CROSS_BLEND_IN, LIGHT_DAMAGE)
                    .striking(0.02f, 0.37f, 0.66f, 0.79f, 1.68f, 1.77f)
                    // the third swings behind the body: no contact
                    .reaching(0.233f, 1.46f, 0.733f, 0.95f)
                    .finishing(LIGHT_FINISHING),

            // ---- the light charge: the left button held. The wind-up and the charge in one montage, the one's last
            // frame being the other's first — and R during the wind-up is the slash, which cuts it ----
            move("Charge", "charging", CHARGING_LENGTH, Kind.ATTACK, CHARGE, CHARGING_LENGTH + 1.17f, null, List.of(),
                    List.of(), true, MOVE_BLEND_IN, LIGHT_DAMAGE)
                    .then(clip("charge"), 4.75f)
                    .readying(R1_FROM_CHARGE)
                    .striking(0.06f, 0.14f, 0.34f, 0.47f,
                            CHARGING_LENGTH + 0.14f, CHARGING_LENGTH + 0.29f,
                            CHARGING_LENGTH + 0.41f, CHARGING_LENGTH + 0.62f,
                            CHARGING_LENGTH + 0.93f, CHARGING_LENGTH + 1.14f)
                    // the wind-up's first window only raises the blade, off to the side; its second and the charge's
                    // three reach out in front
                    .reaching(0.400f, 1.80f, CHARGING_LENGTH + 0.217f, 1.48f, CHARGING_LENGTH + 0.467f, 1.67f,
                            CHARGING_LENGTH + 1.067f, 1.57f),

            // ---- R: the heavy chain — unless the slash is ready, which every stage refuses ----
            move("Heavy1", "h1", 4.77f, Kind.ATTACK, HEAVY, 0.783f, HEAVY_1, List.of(),
                    concat(ANY_HEAVY, List.of(R1_READY, HEAVY_FINISHING)), true, MOVE_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.39f, 0.52f)
                    .reaching(0.483f, 1.33f),
            move("Heavy2", "h2", 4.95f, Kind.ATTACK, HEAVY, 0.833f, HEAVY_2, List.of(next(HEAVY_1)), List.of(R1_READY),
                    false,
                    CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.05f, 0.30f, 0.53f, 0.65f)
                    .reaching(0.250f, 1.45f, 0.617f, 1.30f),
            move("Heavy3", "h3", 4.80f, Kind.ATTACK, HEAVY, 0.600f, HEAVY_3, List.of(next(HEAVY_2)), List.of(R1_READY),
                    false,
                    CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.15f, 0.45f)
                    .reaching(0.433f, 1.49f),
            move("Heavy4", "h4", 4.27f, Kind.ATTACK, HEAVY, 0.63f, null, List.of(next(HEAVY_3)), List.of(R1_READY), false,
                    CHAIN_BLEND_IN, HEAVY_DAMAGE)
                    .striking(0.46f, 0.55f)
                    .reaching(0.550f, 1.22f)
                    .finishing(HEAVY_FINISHING),
            // the frost night slash: firm, as a skill is; it cuts the charge it was asked for out of, and waits for a
            // parry's deflection like any move
            move("FrostNight", "r1", 5.67f, Kind.SKILL, HEAVY, 0.97f, null, List.of(R1_READY), List.of(), true,
                    MOVE_BLEND_IN, SLASH_DAMAGE)
                    .cutting(ATTACK_ABILITY + ".charge")
                    .striking(0.69f, 0.89f)
                    .reaching(0.800f, 1.70f),

            // ---- the back side button: the war arts, and the special ----
            move("Skill1", "s1", 4.38f, Kind.SKILL, SKILL, 0.92f, SKILL_1, List.of(),
                    concat(ANY_SKILL, List.of(SKILL_FINISHING)), true, MOVE_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.45f, 0.80f)
                    .reaching(0.717f, 1.37f),
            // s2 begins from the idle, not from s1: a cross-fade
            move("Skill2", "s2", 5.77f, Kind.SKILL, SKILL, 1.00f, SKILL_2, List.of(next(SKILL_1)), List.of(), false,
                    CROSS_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.31f, 0.59f, 0.68f, 0.80f)
                    .reaching(0.333f, 1.27f, 0.750f, 1.34f),
            move("Skill3", "s3", 5.25f, Kind.SKILL, SKILL, 0.80f, null, List.of(next(SKILL_2)), List.of(HOT_BLOOD), false,
                    CHAIN_BLEND_IN, SKILL_DAMAGE)
                    .striking(0.23f, 0.39f, 0.49f, 0.77f)
                    .reaching(0.350f, 1.48f, 0.667f, 1.45f)
                    .finishing(SKILL_FINISHING),
            // and while hot-blooded, the forked third: from the idle as well, so a cross-fade out of s2 at 1.000
            move("Skill3S", "s3s", 6.25f, Kind.SKILL, SKILL, 0.93f, null, List.of(next(SKILL_2), HOT_BLOOD), List.of(),
                    false,
                    CROSS_BLEND_IN, HOT_SKILL_DAMAGE)
                    .striking(0.06f, 0.60f, 0.79f, 0.87f)
                    .reaching(0.333f, 1.53f, 0.883f, 1.37f)
                    .finishing(SKILL_FINISHING),
            move("Special", "x1", 5.53f, Kind.SKILL, SPECIAL, 1.60f, null, List.of(), List.of(), true,
                    MOVE_BLEND_IN, SPECIAL_DAMAGE)
                    // ⚠️ the second window runs to 1.30, past where its travel slows (1.22): the blade comes round in
                    // front of the body 1.20 to 1.30, in the rig's own space, which a speed measured over a frame of
                    // keys that step does not show (2026-10-03, ss_contact.py)
                    .striking(0.52f, 0.68f, 1.05f, 1.30f)
                    // a draw: the blade is behind the body through the first window and gone from the rig after it, so
                    // only the second meets anything in front
                    .reaching(1.250f, 0.92f)
                    .heating());

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return List.copyOf(out);
    }

    // ---- aiming: what a move bends its travel toward (Motion Warping) ----

    /**
     * The warp target a thing a move locks onto is set as, as the move plays ({@code ComboGraphs.aim}): followed, and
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
     * at, and the key's way as the facing there. ⚠️ Its own name because its window turns to the target's facing and
     * not toward the point: the body ends its travel <i>on</i> the point, where the way to it has no direction — the
     * dash left ended 42° off left facing it.
     */
    public static final String AIM_WAY = "Way";
    /**
     * How far from <b>where a move would land</b> a target is looked for, blocks — its own travel to its first blow's
     * contact ({@link Move#landsBy}), laid along the movement key or the body's facing. A light swing that barely steps looks in front of the body; the
     * side button's war art, flying six blocks, looks six blocks out (user's words, 2026-10-03: "以本来要飞到的目的地为原点
     * 附近范围内的做root wraping").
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
     * play's lock keeps the facing where it is ({@code ComboGraphs.aimedTurn}).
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
     * <b>The two parries</b>, by turns, in the order the parried event's magnitude counts them: {@code parry1} and
     * {@code parry2}, the blade swept to one side and then the other. Both deflect at a tenth of a second and slide
     * back a block and a half ({@value #PARRY_SLIDE} s, 95% of it), then recover into the idle.
     */
    public static final List<String> PARRY_SECTIONS = List.of("1", "2");
    public static final List<String> PARRY_CLIPS = List.of(clip("parry1"), clip("parry2"));
    public static final List<Float> PARRY_ENDS = List.of(1.52f, 1.52f);
    /** A parry's committed part: the deflection and the slide back. */
    public static final float PARRY_SLIDE = 0.25f;

    /** <b>The knock back</b> — {@code parry3}: thrown five blocks back over 0.6 s, then up again. */
    public static final String KNOCKED_CLIP = clip("parry3");
    public static final float KNOCKED_END = 2.18f;
    public static final float KNOCKED_SLIDE = 0.6f;

    /**
     * <b>Every tag above, declared</b> — the example's tag table, so the editor's tag pickers and the Tags panel list
     * them with what each one means.
     */
    public static List<GameplayTagTable.Entry> tagTable() {
        List<GameplayTagTable.Entry> rows = new ArrayList<>();
        java.util.function.BiConsumer<String, String> row = (name, comment) ->
                rows.add(new GameplayTagTable.Entry(name, comment));

        row.accept(LIGHT, "The left button, tapped");
        row.accept(CHARGE, "The left button, held past the hold threshold: the light charge");
        row.accept(HEAVY, "R: the heavy chain, or the frost night slash when it is ready");
        row.accept(SKILL, "The back side button, tapped: the war arts");
        row.accept(SPECIAL, "The back side button, held: the special");
        row.accept(MOVE, "The player asks to move, every frame the move keys are held");
        row.accept(BLOCKED_EVENT, "The block took a blow: it plays its hit");
        row.accept(PARRIED_EVENT, "A blow in the block's opening: a parry; its magnitude is which, 0 or 1");
        row.accept(KNOCKED_EVENT, "A heavy blow on the raised block: thrown back");

        row.accept(ACTING, "A move, a parry or a knock back is running, waiting or playing");
        row.accept(QUEUED, "A move waits its turn; every other move is refused while it does");
        row.accept(COMMITTED, "Something is in the part nothing may cut into; moves wait for all of it");
        row.accept(ATTACK_COMMITTED, "A left-button or R move's committed part: the block cuts it");
        row.accept(FIRM_COMMITTED, "What the block waits for instead of cutting: a skill, a parry, a knock back");
        row.accept(SKILL_COMMITTED, "A side-button move's committed part, or the slash's");
        row.accept(PARRY_COMMITTED, "A parry's deflection, or its start");
        row.accept(PARRY_SWING, "A parry's committed window: the deflection and the slide back");
        row.accept(KNOCKED_COMMITTED, "A knock back's slide, or its start");
        row.accept(KNOCKED_BACK, "A knock back's committed window: the slide");
        row.accept(REACTION_WAITING, "The block waits behind something firm; a move goes after it");
        row.accept(startingTag(REACTION_WAITING), "The block has been let go and its montage is not playing yet");
        row.accept(Kind.ATTACK.startingTag(), "An attack is played and its committed window has not opened yet");
        row.accept(Kind.SKILL.startingTag(), "A skill is played and its committed window has not opened yet");
        row.accept(startingTag(PARRY_COMMITTED), "A parry is played and its committed window has not opened yet");
        row.accept(startingTag(KNOCKED_COMMITTED), "A knock back is played and its committed window has not opened yet");
        row.accept(LIGHT_1, "The first light stage is playing or just played: a tap starts no new chain");
        row.accept(LIGHT_2, "The second light stage is playing or just played: a tap starts no new chain");
        row.accept(LIGHT_3, "The third light stage is playing or just played: a tap starts no new chain");
        row.accept(HEAVY_1, "The first heavy stage is playing or just played: R starts no new chain");
        row.accept(HEAVY_2, "The second heavy stage is playing or just played: R starts no new chain");
        row.accept(HEAVY_3, "The third heavy stage is playing or just played: R starts no new chain");
        row.accept(SKILL_1, "The first war art is playing or just played: a tap starts no new chain");
        row.accept(SKILL_2, "The second war art is playing or just played: a tap starts no new chain");
        row.accept(next(LIGHT_1), "The first light stage's last blade has landed: a tap now is the second");
        row.accept(next(LIGHT_2), "The second light stage's last blade has landed: a tap now is the third");
        row.accept(next(LIGHT_3), "The third light stage's last blade has landed: a tap now is the fourth");
        row.accept(next(HEAVY_1), "The first heavy stage's last blade has landed: R now is the second");
        row.accept(next(HEAVY_2), "The second heavy stage's last blade has landed: R now is the third");
        row.accept(next(HEAVY_3), "The third heavy stage's last blade has landed: R now is the fourth");
        row.accept(next(SKILL_1), "The first war art's last blade has landed: a tap now is the second");
        row.accept(next(SKILL_2), "The second war art's last blade has landed: a tap now is the third, s3 or s3s");
        row.accept(LIGHT_FINISHING, "The fourth light stage is running: a tap starts no new chain until it is done");
        row.accept(HEAVY_FINISHING, "The fourth heavy stage is running: R starts no new chain until it is done");
        row.accept(SKILL_FINISHING, "The third war art is running: a tap starts no new chain until it is done");
        row.accept(R1_READY, "R is the frost night slash now, not a heavy stage");
        row.accept(R1_FROM_CHARGE, "The light charge's wind-up: R now is the slash");
        row.accept(R1_FROM_PARRY, "Just after a parry: R now is the slash");
        row.accept(HOT_BLOOD, "Hot blood (热血难凉), left by the special: the third war art is s3s");
        row.accept(BLOCKING, "The block is up");
        row.accept(PARRY_WINDOW, "The block's opening: a blow landing now is parried");

        row.accept(ATTACK_ABILITY, "Every left-button and R move");
        row.accept(SKILL_ABILITY, "Every side-button move, and the slash");
        row.accept(BLOCK_ABILITY, "The block");
        row.accept(BLOCK_HELD_ABILITY, "The block raised again by the key still held: straight into the loop, no parry");
        row.accept(BLOCKED_ABILITY, "The block's reaction to a blow it took");
        row.accept(PARRY_ABILITY, "A parry");
        row.accept(KNOCKED_ABILITY, "A knock back");
        for (Move move : MOVES) {
            row.accept(move.committedTag(), move.name() + " (" + String.join(" + ", move.clips()) + ") is committed");
            row.accept(move.abilityTag(), move.name() + " (" + String.join(" + ", move.clips()) + ")");
        }
        return rows;
    }

    /** Every event the keys can send, for the scenario that presses them. */
    public static List<String> events() {
        List<String> events = new ArrayList<>();
        for (Move move : MOVES) {
            if (!events.contains(move.event())) {
                events.add(move.event());
            }
        }
        return events;
    }
}
