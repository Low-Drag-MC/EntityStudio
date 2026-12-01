package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.line;
import static com.lowdragmc.entitystudio.client.debug.builtin.DebugLinesForTests.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.CharacterMoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Block;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Field;
import com.lowdragmc.entitystudio.core.debug.MoverDebugSnapshot.Vec;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What the shipped debuggers say — the lines {@code F3 + E} and the window both draw, from a reading
 * built by hand. What the readings themselves carry is the GameTests' ({@code MoverDebugGameTest},
 * {@code AbilityDebugGameTest}): the server has the half a unit test cannot reach.
 */
class BuiltInDebuggersTest {

    private static final Vec ZERO = new Vec(0f, 0f, 0f);

    /** The mover sections speak the player's language: read here in the English the game carries. */
    @BeforeAll
    static void english() {
        EsEnglish.speak();
    }

    @AfterAll
    static void languageBack() {
        EsEnglish.restore();
    }

    private static MoverDebugSnapshot mover(
            boolean driving, List<MoverDebugSnapshot.Move> layered, List<MoverDebugSnapshot.Modifier> modifiers) {
        return new MoverDebugSnapshot(
                new MoverDebugSnapshot.Header(driving, "authority", "simulated here", 0),
                new MoverDebugSnapshot.Mode(
                        "es:walking",
                        false,
                        "es:falling",
                        12,
                        List.of("es:walking", "es:falling"),
                        List.of("es:enter_fluid")),
                new MoverDebugSnapshot.Motion(new Vec(1f, 0f, 0f), 6f, 0f, 4.3f, new Vec(0f, 0f, 1f), ZERO, ZERO),
                new MoverDebugSnapshot.Input(
                        42, "move", new Vec(0f, 0f, 1f), MoveFlags.JUMP | MoveFlags.SPRINT, "", ZERO, List.of()),
                layered,
                modifiers,
                List.of("estest.tag"),
                List.of(new Block(
                        "es:character",
                        List.of(
                                new Field("grounded", "true"),
                                new Field("airTicks", "0"),
                                new Field("jumpWasHeld", "false")))),
                new Block("world", List.of(new Field("stance", "standing"))));
    }

    @Test
    void aMoverSaysItsModeHowItMovesAndWhatIsCarryingIt() {
        List<DebugLine> lines = new ArrayList<>();
        MoverDebugger.lines(
                mover(
                        true,
                        List.of(new MoverDebugSnapshot.Move(
                                "es:linear_velocity",
                                "additive velocity",
                                1f,
                                5f,
                                0,
                                "maintain",
                                List.of("estest.debug_push"))),
                        List.of(new MoverDebugSnapshot.Modifier("es:scaled_speed", 7, 2f, -1f, false, List.of()))),
                null,
                lines);
        String text = text(lines);
        // modes, rules and buttons by the names the editor gives them, not their ids
        assertTrue(text.contains("Mode  Walking"), text);
        assertTrue(text.contains("from Falling, 12 ticks ago"), text);
        assertTrue(text.contains("leaves by: Enter Fluid"), text);
        assertTrue(text.contains("held: Jump, Sprint"), text);
        assertTrue(text.contains("es:linear_velocity  additive velocity  1 / 5s  [estest.debug_push]"), text);
        assertTrue(text.contains("es:scaled_speed #7  2s, until cancelled"), text);
        assertTrue(text.contains("grounded=true  airTicks=0"), "two fields to a line:\n" + text);
        assertTrue(!text.contains("[observing]"), "a driving mover does not say it observes:\n" + text);
        // an angle to a tenth, as every debugger writes one (DebugText.degrees)
        assertTrue(text.contains("  facing 0.0  pitch 0.0  roll 0.0\n"), text);
        // faster than its mode lets it go is worth a colour — something else is carrying it
        assertEquals(DebugLine.MODIFIED, line(lines, "speed 6.00").colour());
    }

    /**
     * The turn rate in the facing line's order — yaw, then pitch, then roll — though it arrives as (pitch, yaw, roll):
     * the two lines once named the same three angles in two orders.
     */
    @Test
    void theTurnRateIsSaidInTheFacingLinesOrder() {
        MoverDebugSnapshot base = mover(true, List.of(), List.of());
        MoverDebugSnapshot turning = new MoverDebugSnapshot(
                base.header(),
                base.mode(),
                new MoverDebugSnapshot.Motion(ZERO, 0f, 0f, 4.3f, ZERO, new Vec(90f, 10f, 0f), new Vec(5f, 180f, 0f)),
                base.input(),
                base.layered(),
                base.modifiers(),
                base.tags(),
                base.state(),
                base.world());
        List<DebugLine> lines = new ArrayList<>();
        MoverDebugger.lines(turning, null, lines);
        assertEquals(
                "  facing 90.0  pitch 10.0  roll 0.0", line(lines, "facing").text());
        assertEquals(
                "  turning 180.0  pitch 5.0  roll 0.0 °/s",
                line(lines, "turning").text());
    }

    @Test
    void anObservingMoverSaysSo() {
        List<DebugLine> lines = new ArrayList<>();
        MoverDebugger.lines(mover(false, List.of(), List.of()), null, lines);
        assertEquals("  [observing]", lines.getFirst().text());
        assertEquals(DebugLine.BAD, lines.getFirst().colour());
    }

    /** Nothing from the server yet is nothing to say — the surface says "waiting", not the debugger. */
    @Test
    void noReadingIsNoLines() {
        List<DebugLine> lines = new ArrayList<>();
        MoverDebugger.lines(null, null, lines);
        AbilitySystemDebugger.lines(null, lines);
        CharacterMoverDebugger.lines(null, lines);
        assertEquals(List.of(), lines);
    }

    @Test
    void aCharacterSaysWhatItIsDoingAndItsJumps() {
        List<DebugLine> lines = new ArrayList<>();
        CharacterMoverDebugger.lines(
                new CharacterMoverDebugSnapshot(true, false, 2, 1, List.of("airborne", "falling"), ZERO), lines);
        String text = text(lines);
        assertTrue(text.contains("airborne, falling"), text);
        assertTrue(text.contains("jump not now  air jumps 1 left of 2"), text);
        assertTrue(!text.contains("floor normal"), "no floor in the air:\n" + text);

        lines.clear();
        CharacterMoverDebugger.lines(
                new CharacterMoverDebugSnapshot(false, true, 0, -1, List.of("on ground"), new Vec(0f, 1f, 0f)), lines);
        text = text(lines);
        assertTrue(text.contains("jump left to a hook (handle jump off)"), text);
        assertTrue(text.contains("floor normal 0.00, 1.00, 0.00"), text);
        assertTrue(!text.contains("air jumps"), "none given, none mentioned:\n" + text);
    }

    @Test
    void anAbilitySystemNamesWhatActsOnANumber() {
        AbilityDebugSnapshot snapshot = new AbilityDebugSnapshot(
                AbilityDebugSnapshot.Cheats.NONE,
                EffectReplicationMode.FULL,
                List.of(new AbilityDebugSnapshot.Attribute(
                        "es:max_health",
                        20f,
                        25f,
                        0f,
                        100f,
                        false,
                        true,
                        List.of(new AbilityDebugSnapshot.Modifier(3, ModOp.ADD_BASE, 5f)))),
                List.of(new AbilityDebugSnapshot.Effect(
                        3, "estest:buff", 10f, 30f, 0f, 0f, 2, 1, false, -1, List.of(), List.of())),
                List.of(new AbilityDebugSnapshot.Ability(
                        "estest:swing", 1, 1, "", -1, false, false, List.of(), 0f, 0f, 0, List.of())),
                List.of(new AbilityDebugSnapshot.Tag("state.burning", 1, false)),
                List.of());
        List<DebugLine> lines = new ArrayList<>();
        AbilitySystemDebugger.lines(snapshot, lines);
        String text = text(lines);
        assertTrue(text.contains("es:max_health  25  (base 20)"), text);
        assertTrue(text.contains("add_base 5  ← estest:buff"), text);
        assertTrue(text.contains("estest:buff ×2  10s left"), text);
        assertTrue(text.contains("estest:swing  ▶ running"), text);
        assertTrue(text.contains("state.burning  [server only]"), text);
        assertTrue(!text.contains("Cheats"), "no cheat on, none mentioned:\n" + text);
    }

    /**
     * What Unreal's {@code showdebug abilitysystem} says that the panel did not: the cheats, an effect's level,
     * grants and modifiers, an ability's cooldown, input, granting effect, runs and their tasks, and the tags nothing
     * may start with, counted.
     */
    @Test
    void anAbilitySystemSaysWhatUnrealsDebugDisplaySays() {
        AbilityDebugSnapshot snapshot = new AbilityDebugSnapshot(
                new AbilityDebugSnapshot.Cheats(true, false, 0.5f),
                EffectReplicationMode.FULL,
                List.of(),
                List.of(new AbilityDebugSnapshot.Effect(
                        7,
                        "estest:frenzy",
                        5f,
                        8f,
                        0f,
                        0f,
                        1,
                        3,
                        false,
                        -1,
                        List.of("state.frenzied"),
                        List.of(new AbilityDebugSnapshot.EffectMod("es:attack_power", ModOp.ADD_BASE, 4f)))),
                List.of(
                        new AbilityDebugSnapshot.Ability(
                                "estest:swing",
                                2,
                                2,
                                "",
                                3,
                                true,
                                false,
                                List.of("input.attack"),
                                0f,
                                0f,
                                7,
                                List.of(
                                        new AbilityDebugSnapshot.Run(
                                                "AUTHORITY", List.of("WaitDelay. Time: 2.00. TimeLeft: 1.50")),
                                        new AbilityDebugSnapshot.Run("NON_AUTHORITY", List.of()))),
                        new AbilityDebugSnapshot.Ability(
                                "estest:sleep",
                                1,
                                0,
                                "on cooldown",
                                -1,
                                false,
                                false,
                                List.of(),
                                -1f,
                                -1f,
                                0,
                                List.of()),
                        new AbilityDebugSnapshot.Ability(
                                "estest:dash", 1, 0, "on cooldown", 4, false, false, List.of(), 1.5f, 3f, 0, List.of()),
                        new AbilityDebugSnapshot.Ability(
                                "estest:block", 1, 0, "", 5, false, true, List.of(), 0f, 0f, 0, List.of())),
                List.of(
                        new AbilityDebugSnapshot.Tag("state.frenzied", 1, false),
                        new AbilityDebugSnapshot.Tag("state.loose", 1, false)),
                List.of(
                        new AbilityDebugSnapshot.BlockedTag("ability.attack", 2, false),
                        new AbilityDebugSnapshot.BlockedTag("ability.cast", 1, true)));
        List<DebugLine> lines = new ArrayList<>();
        AbilitySystemDebugger.lines(snapshot, lines);
        String text = text(lines);
        assertTrue(text.contains("Cheats on the server:  cooldowns ignored  ability scale ×0.50"), text);
        assertTrue(text.contains("estest:frenzy  5s left of 8s  level 3"), text);
        // two runs, told apart by number; the mode said only where it is not the authority every reading's run is
        assertTrue(text.contains("run 1\n") || text.contains("run 1 "), text);
        assertTrue(text.contains("run 2  non authority"), text);
        assertTrue(!text.contains("run 1  authority") && !text.contains("run  authority"), text);
        assertTrue(text.contains("estest:sleep  — on cooldown  cooldown forever"), text);
        assertTrue(text.contains("grants state.frenzied"), text);
        assertTrue(text.contains("es:attack_power  add_base 4"), text);
        assertTrue(
                text.contains("estest:swing  level 2  ▶ running ×2  [input 3, held]  [input.attack]  ← estest:frenzy"),
                text);
        // Full: every client holds the effects, so the list is not the server's alone, nor what an effect grants
        assertTrue(text.contains("Effects\n"), text);
        assertTrue(!text.contains("Effects  [server only]"), text);
        assertTrue(text.contains("state.frenzied  (from effects)"), text);
        assertTrue(text.contains("state.loose  [server only]"), text);
        assertTrue(text.contains("WaitDelay. Time: 2.00. TimeLeft: 1.50"), text);
        assertTrue(text.contains("estest:dash  — on cooldown  cooldown 1.50/3s  [input 4]"), text);
        assertTrue(text.contains("estest:block  — its input is blocked  [input 5]"), text);
        assertTrue(text.contains("ability.attack ×2  by an ability running"), text);
        assertTrue(text.contains("ability.cast  by an effect"), text);
    }
}
