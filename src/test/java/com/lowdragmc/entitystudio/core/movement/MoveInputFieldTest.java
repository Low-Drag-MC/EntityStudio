package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.script.MoveInputDocs;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What an author can say through a request, and how each thing combines — the fields a block declares
 * ({@link MoveInputField}), written through {@link MoveIntentBuilder#set}.
 *
 * <p>Each field's rule is a decision that could have gone the other way, so each gets an assertion; so does what
 * makes the fields more than a list of names — that a write is recorded, which lets a cache several frames wrote be
 * handed on field by field instead of guessed from its values.
 */
class MoveInputFieldTest {

    /** A block this package has never heard of: a third party's own buttons and values. */
    static final class AbilityBlock implements MoveIntentBlock {
        static final ESStateSchema<AbilityBlock> SCHEMA = ESStateSchema.<AbilityBlock>builder()
                .bool("dash", ESStateField.NET, b -> b.dash, (b, v) -> b.dash = v)
                .f32("charge", ESStateField.NET, b -> b.charge, (b, v) -> b.charge = v)
                .build();
        static final MoveIntentBlockType<AbilityBlock> TYPE =
                MoveIntentBlocks.register("estest:field_ability", AbilityBlock::new, SCHEMA);
        static final MoveInputField DASH = MoveInputField.button(TYPE, "dash", b -> b.dash, (b, v) -> b.dash = v);
        static final MoveInputField CHARGE = MoveInputField.value(
                TYPE, "charge", MoveInputField.ValueType.FLOAT, 0f, b -> b.charge, (b, v) -> b.charge = v);

        boolean dash;
        float charge;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            AbilityBlock source = (AbilityBlock) other;
            dash = source.dash;
            charge = source.charge;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            AbilityBlock source = (AbilityBlock) other;
            return dash == source.dash && Float.compare(charge, source.charge) == 0;
        }

        @Override
        public void reset() {
            dash = false;
            charge = 0f;
        }
    }

    private static MoveIntentBuilder builder() {
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(0f, 0f);
        return out;
    }

    // ---- the character block's fields ----

    /** Move adds, as the push always has — two half pushes are one full one, clamped once when built. */
    @Test
    void moveAddsUp() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.MOVE, new Vector2f(0.3f, 0f));
        out.set(CharacterIntentBlock.MOVE, new Vector2f(0.4f, 0.5f));
        assertEquals(0.7f, out.forward(), 1e-5f);
        assertEquals(0.5f, out.strafe(), 1e-5f);
    }

    /** A button ors, and never clears: not pressing is said by not saying anything. */
    @Test
    void aButtonOrsAndNeverClears() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.JUMP, true);
        out.set(CharacterIntentBlock.JUMP, false);
        assertTrue(MoveFlags.has(out.flags(), MoveFlags.JUMP), "a later false does not veto an earlier press");
        out.set(CharacterIntentBlock.CROUCH, false);
        assertFalse(MoveFlags.has(out.flags(), MoveFlags.SNEAK), "and false alone presses nothing");
    }

    /** An unwired button pin is true — reaching the node at all means the event fired. */
    @Test
    void aButtonWithNoValueIsPressed() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.PRONE);
        assertTrue(MoveFlags.has(out.flags(), MoveFlags.PRONE));
    }

    /** Each character field lands where the Java call it stands for always put it. */
    @Test
    void theCharacterFieldsWriteWhatTheirCallsWrite() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.CONTROL_ROTATION, 90f, -10f);
        assertEquals(90f, out.yaw(), 1e-5f);
        assertEquals(-10f, out.pitch(), 1e-5f);
        assertTrue(MoveFlags.has(out.flags(), MoveFlags.LOOK), "a control rotation says somebody is looking");

        out.set(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE, MovementModes.FLYING);
        assertEquals(MovementModes.FLYING, out.peekCharacter().suggestedMovementMode);

        out.set(CharacterIntentBlock.VELOCITY, new Vector3f(1f, 2f, 3f));
        assertEquals(MoveInputType.VELOCITY, out.peekCharacter().moveInputType);
        assertEquals(new Vector3f(1f, 2f, 3f), out.peekCharacter().velocity);

        for (MoveInputField button : List.of(
                CharacterIntentBlock.SPRINT, CharacterIntentBlock.DESCEND, CharacterIntentBlock.TOGGLE_FLIGHT)) {
            out.set(button, true);
        }
        int flags = out.flags();
        assertTrue(MoveFlags.has(flags, MoveFlags.SPRINT)
                && MoveFlags.has(flags, MoveFlags.DESCEND)
                && MoveFlags.has(flags, MoveFlags.TOGGLE_FLY));
    }

    /**
     * A zero facing is written, and it is "deliberately do not turn" — a different statement from not
     * writing one, which leaves the producer's policy to decide.
     */
    @Test
    void aZeroFacingIsADecision() {
        MoveIntentBuilder out = builder();
        assertFalse(out.orientationDecided());
        out.set(CharacterIntentBlock.ORIENTATION_INTENT, new Vector3f());
        assertTrue(out.orientationDecided());
        assertEquals(0f, out.peekCharacter().orientationIntent.lengthSquared());
    }

    /**
     * A vector worked out from a place arrives as doubles (a graph's math stays double once a place is in it), and
     * is still the velocity, the facing and the push: not the zero a mistyped value reads as.
     */
    @Test
    void aDoubleVectorIsTakenAsFloats() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.VELOCITY, new Vector3d(1.5, -2.25, 3.125));
        assertEquals(new Vector3f(1.5f, -2.25f, 3.125f), out.peekCharacter().velocity);

        out.set(CharacterIntentBlock.ORIENTATION_INTENT, new Vector3d(0.0, 0.0, 1.0));
        assertEquals(new Vector3f(0f, 0f, 1f), out.peekCharacter().orientationIntent);

        MoveIntentBuilder pushed = builder();
        pushed.set(CharacterIntentBlock.MOVE, new Vector2d(0.5, 0.0));
        pushed.set(CharacterIntentBlock.MOVE, new Vector2f(0.25f, 0.5f));
        assertEquals(0.75f, pushed.forward(), 1e-5f);
        assertEquals(0.5f, pushed.strafe(), 1e-5f);
    }

    // ---- what was written ----

    /** The gather records which fields it wrote, in declaration order, and forgets them on reset. */
    @Test
    void writesAreRecordedFieldByField() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.PRONE, true);
        out.set(CharacterIntentBlock.MOVE, new Vector2f(1f, 0f));
        assertTrue(out.wrote(CharacterIntentBlock.MOVE));
        assertTrue(out.wrote(CharacterIntentBlock.PRONE));
        assertFalse(out.wrote(CharacterIntentBlock.JUMP));

        List<MoveInputField> seen = new ArrayList<>();
        out.forEachWritten((field, block) -> seen.add(field));
        assertEquals(
                List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.PRONE),
                seen,
                "in the block's own order, whatever order they were written in");

        out.reset(0f, 0f);
        assertFalse(out.wrote(CharacterIntentBlock.MOVE), "a reset forgets what was written");
    }

    /**
     * The Java calls record too — a producer that says "walk forward" through {@code move()} wrote Move as
     * surely as a node that ticked it, and a cache written that way must be handed on the same way.
     */
    @Test
    void theJavaCallsRecordTheirFields() {
        MoveIntentBuilder out = builder();
        out.move(1f, 0f);
        out.look(10f, 0f);
        out.flag(MoveFlags.JUMP | MoveFlags.SPRINT, true);
        assertTrue(out.wrote(CharacterIntentBlock.MOVE));
        assertTrue(out.wrote(CharacterIntentBlock.CONTROL_ROTATION));
        assertTrue(out.wrote(CharacterIntentBlock.JUMP));
        assertTrue(out.wrote(CharacterIntentBlock.SPRINT));
        assertFalse(out.wrote(CharacterIntentBlock.CROUCH));

        MoveIntentBuilder looked = builder();
        looked.flag(MoveFlags.LOOK, true);
        assertTrue(
                looked.wrote(CharacterIntentBlock.CONTROL_ROTATION),
                "the look bit is Control Rotation's, however it was raised");
    }

    /** What a field reads back is what was written — what a gathered frame hands on. */
    @Test
    void aFieldReadsBackWhatItWrote() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.MOVE, new Vector2f(0.25f, -0.5f));
        out.set(CharacterIntentBlock.CONTROL_ROTATION, 45f, 5f);
        CharacterIntentBlock block = out.peekCharacter();
        assertEquals(new Vector2f(0.25f, -0.5f), CharacterIntentBlock.MOVE.read(block)[0]);
        Object[] look = CharacterIntentBlock.CONTROL_ROTATION.read(block);
        assertEquals(45f, (Float) look[0], 1e-5f);
        assertEquals(5f, (Float) look[1], 1e-5f);
    }

    // ---- a block another feature declares ----

    /** A third party's block is written, recorded and read back exactly as the character block is. */
    @Test
    void aBlockAnotherFeatureDeclaredIsWrittenTheSameWay() {
        MoveIntentBuilder out = builder();
        out.set(AbilityBlock.DASH, true);
        out.set(AbilityBlock.CHARGE, 0.5); // a double from a graph lands in a float field
        AbilityBlock block = out.build(0).peek(AbilityBlock.TYPE);
        assertNotNull(block);
        assertTrue(block.dash);
        assertEquals(0.5f, block.charge, 1e-6f);
        assertTrue(out.wrote(AbilityBlock.DASH));
        assertTrue(out.contributions() > 0, "writing a block of one's own is steering too");
    }

    /** A block whose declarations the tests below make — so that what they declare touches nothing else. */
    static final class DeclaringBlock implements MoveIntentBlock {
        static final ESStateSchema<DeclaringBlock> SCHEMA = ESStateSchema.<DeclaringBlock>builder()
                .f32("unused", ESStateField.NET, b -> b.unused, (b, v) -> b.unused = v)
                .build();
        static final MoveIntentBlockType<DeclaringBlock> TYPE =
                MoveIntentBlocks.register("estest:field_declaring", DeclaringBlock::new, SCHEMA);

        float unused;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            unused = ((DeclaringBlock) other).unused;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            return Float.compare(unused, ((DeclaringBlock) other).unused) == 0;
        }

        @Override
        public void reset() {
            unused = 0f;
        }
    }

    private static MoveInputField declare(String id, MoveInputField.Merge merge, MoveInputField.Pin... pins) {
        return DeclaringBlock.TYPE.declare(
                id, merge, List.of(pins), (out, values) -> {}, block -> new Object[pins.length]);
    }

    private static MoveInputField.Pin pin(String id, MoveInputField.ValueType type, Object defaultValue) {
        return new MoveInputField.Pin(id, type, defaultValue);
    }

    /**
     * Declaring is strict, and says so where the declaration is: a different field under an id already taken,
     * a button that is not one boolean, an id that could not be a pin, a key or an entry of a list, a default
     * that is not its pin's type, two pins of one name. Each of them, let through, is a pin that writes the wrong
     * thing or nothing.
     */
    @Test
    void aBadDeclarationIsRefusedLoudly() {
        assertThrows(
                IllegalStateException.class,
                () -> AbilityBlock.TYPE.declare(
                        "dash",
                        MoveInputField.Merge.SET,
                        List.of(pin("dash", MoveInputField.ValueType.FLOAT, 0f)),
                        (out, values) -> {},
                        block -> new Object[] {0f}),
                "a different field under a taken id would write the first");
        assertThrows(
                IllegalStateException.class,
                () -> declare(
                        "wrong_button", MoveInputField.Merge.BUTTON, pin("x", MoveInputField.ValueType.FLOAT, 0f)),
                "a button is one BOOL");
        for (String bad : List.of("Jump", "a.b", "a,b", "a/b", "a:b", "", "1st", "trailing ")) {
            assertThrows(
                    IllegalStateException.class,
                    () -> declare(bad, MoveInputField.Merge.SET, pin("v", MoveInputField.ValueType.FLOAT, 0f)),
                    "'" + bad + "' as a field id");
            assertThrows(
                    IllegalStateException.class,
                    () -> declare(
                            "pinned_" + bad.length(),
                            MoveInputField.Merge.SET,
                            pin(bad, MoveInputField.ValueType.FLOAT, 0f),
                            pin("w", MoveInputField.ValueType.FLOAT, 0f)),
                    "'" + bad + "' as a pin id");
        }
        assertThrows(
                IllegalStateException.class,
                () -> declare("level", MoveInputField.Merge.SET, pin("level", MoveInputField.ValueType.INT, 1f)),
                "an INT pin defaulting to a float would be cast later");
        assertThrows(
                IllegalStateException.class,
                () -> declare(
                        "twice",
                        MoveInputField.Merge.SET,
                        pin("a", MoveInputField.ValueType.FLOAT, 0f),
                        pin("a", MoveInputField.ValueType.FLOAT, 0f)));
    }

    /** The same declaration made again — a declaring class initialised twice — is the field made the first time. */
    @Test
    void theSameDeclarationTwiceIsOneField() {
        assertSame(
                AbilityBlock.DASH, MoveInputField.button(AbilityBlock.TYPE, "dash", b -> b.dash, (b, v) -> b.dash = v));
    }

    /**
     * A pin goes by {@code field_pin} outside a field of several, so two fields could give two pins one name — a
     * field {@code aim} with pins {@code x} and {@code y}, and a field called {@code aim_x}. Refused at the second.
     */
    @Test
    void twoFieldsCannotGiveTwoPinsOneName() {
        MoveInputField aim = declare(
                "aim",
                MoveInputField.Merge.SET,
                pin("x", MoveInputField.ValueType.FLOAT, 0f),
                pin("y", MoveInputField.ValueType.FLOAT, 0f));
        assertEquals("aim_x", aim.pinKey(aim.pins().get(0)));
        assertThrows(
                IllegalStateException.class,
                () -> declare("aim_x", MoveInputField.Merge.SET, pin("aim_x", MoveInputField.ValueType.FLOAT, 0f)));
    }

    /**
     * A boolean handed over as null presses nothing — a wire that carries no value has not pressed anything. Left
     * out altogether it is the pin's default, which for a button is pressed: reaching the node means the event fired.
     */
    @Test
    void aNullButtonIsNotAPress() {
        MoveIntentBuilder out = builder();
        out.set(CharacterIntentBlock.JUMP, (Object) null);
        assertFalse(MoveFlags.has(out.flags(), MoveFlags.JUMP));
        out.set(CharacterIntentBlock.JUMP);
        assertTrue(MoveFlags.has(out.flags(), MoveFlags.JUMP));
    }

    /** What the node keeps is qualified ids, and a block reads back only its own of them, in its own order. */
    @Test
    void aBlockReadsItsOwnFieldsBackFromQualifiedIds() {
        String kept = MoveInputField.qualifiedIds(
                List.of(CharacterIntentBlock.PRONE, CharacterIntentBlock.MOVE, AbilityBlock.DASH));
        assertEquals(
                List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.PRONE),
                CharacterIntentBlock.TYPE.fieldsNamed(kept),
                "the character's two, in declaration order");
        assertEquals(
                List.of(AbilityBlock.DASH),
                AbilityBlock.TYPE.fieldsNamed(kept),
                "and another block's field is not ticked on a block that happens to share its name");
        assertEquals(List.of(), CharacterIntentBlock.TYPE.fieldsNamed("es:character/no_such_field"));
    }

    // ---- what the author is offered ----

    /** A block that declared fields is offered; one only code writes is not. */
    @Test
    void onlyBlocksWithFieldsAreOffered() {
        List<MoveIntentBlockType<?>> offered = MoveIntentBlocks.authorable();
        assertTrue(offered.contains(CharacterIntentBlock.TYPE));
        assertFalse(offered.contains(MontageMoveIntentBlock.TYPE), "the montage block is the animation's to write");
        assertSame(CharacterIntentBlock.JUMP, MoveIntentBlocks.field("es:character/jump"));
    }

    /** Every mode a character has declares that it reads the character block — what a mover's inputs are listed by. */
    @Test
    void everyCharacterModeSaysItReadsTheCharacterBlock() {
        ModeTable table = MovementModes.character(new ModeTable());
        for (String id : table.ids()) {
            assertTrue(table.get(id).inputBlocks().contains(CharacterIntentBlock.TYPE), id);
        }
    }

    /**
     * Every field an author is offered, and every mode a picker lists, has a name in the lang file — and every
     * field a meaning. The keys are built from ids, so {@code LangCoverageTest} — which reads literals — cannot see
     * them, and a missing one renders as {@code es.move_input.es_character.jump} in the checklist. Every block this
     * mod ships, not a list of them: the next one added is covered without anybody remembering to add it here.
     */
    /**
     * Another mod names its blocks, fields, modes and rules under its own namespace, in its own lang file; ours keep
     * the keys they have always had.
     */
    @Test
    void anotherModsNamesAreUnderItsOwnNamespace() {
        assertEquals("estest.move_input.field_ability", AbilityBlock.TYPE.labelKey());
        assertEquals("estest.move_input.field_ability.dash", AbilityBlock.DASH.labelKey());
        assertEquals("mymod.movement_mode.hover", MovementModes.labelKey("mymod:hover"));
        assertEquals("mymod.movement_transition.enter_vent", MoveTransition.labelKey("mymod:enter_vent"));
        assertEquals("es.movement_mode.es_walking", MovementModes.labelKey(MovementModes.WALKING));
        assertEquals("es.movement_transition.es_leave_ground", MoveTransition.labelKey("es:leave_ground"));
        assertEquals("es.move_input.es_character", CharacterIntentBlock.TYPE.labelKey());
    }

    @Test
    void everyShippedFieldAndModeHasAName() throws Exception {
        JsonObject lang;
        try (var in = getClass().getResourceAsStream("/assets/es/lang/en_us.json")) {
            assertNotNull(in);
            lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
        MoveIntentBlocks.bootstrap();
        int shipped = 0;
        for (MoveIntentBlockType<?> type : MoveIntentBlocks.authorable()) {
            if (!type.id().startsWith("es:")) {
                continue;
            }
            shipped++;
            assertTrue(lang.has(type.labelKey()), type.labelKey());
            assertTrue(lang.has(type.descriptionKey()), type.descriptionKey());
            for (MoveInputField field : type.fields()) {
                assertTrue(lang.has(field.labelKey()), field.labelKey());
                assertTrue(lang.has(field.descriptionKey()), field.descriptionKey());
                for (MoveInputField.Pin pin : field.pins()) {
                    assertTrue(lang.has(field.pinLabelKey(pin)), field.pinLabelKey(pin));
                }
            }
        }
        assertTrue(shipped > 0, "the character block, at least, is offered");
        for (String mode : MovementModes.ids()) {
            assertTrue(lang.has(MovementModes.labelKey(mode)), MovementModes.labelKey(mode));
        }
        for (MoveInputField.Merge merge : MoveInputField.Merge.values()) {
            String key = MoveInputDocs.mergeKey(merge);
            assertTrue(lang.has(key), key);
        }
    }
}
