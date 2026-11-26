package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredAssetDialog;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What the {@code +} on a trigger or modifier list adds, and the names the input editor shows instead of ids.
 *
 * <p>The {@code +} once added whichever kind sorted first: a Chord, which with no action named refuses the action it
 * is on, so a list grown by {@code +} and left alone made a dead action with nothing on screen to say why.
 */
class InputChainsTest {

    private static final float TICK = 0.05f;

    private static ActionInstance press(InputTrigger trigger) {
        ActionRuntime runtime = new ActionRuntime(new InputActionDef());
        TestContext context = new TestContext();
        runtime.beginEvaluation();
        runtime.feed(context, List.of(trigger), List.of(), InputValue.of(true), TICK);
        return runtime.endEvaluation(context, TICK);
    }

    @Test
    void theTriggerThePlusAddsFiresOnAPress() {
        InputTrigger fresh = InputChains.freshTrigger();
        assertInstanceOf(PressedTrigger.class, fresh);
        assertTrue(press(fresh).fires(TriggerEvent.TRIGGERED), "a key bound with it fires when pressed");
        // what it used to add, for contrast: the same press through it fires nothing
        assertFalse(press(new ChordTrigger()).fires(TriggerEvent.TRIGGERED), "a Chord naming no action blocks");
    }

    /**
     * Switching a binding's Key Source leaves it with no key, as a new row has none: it once landed on the first key of
     * the new kind, so a row left half made bound a real key to its action and took it from every context below.
     */
    @Test
    void switchingTheKeySourceLeavesNoKey() {
        InputMappingDef mapping = new InputMappingDef("es_jump").trigger(new PressedTrigger());
        InputBinding switched =
                InputBinding.withKind(new InputBinding(KeySpec.vanilla("key.jump"), mapping), KeyKind.RAW);
        assertEquals(KeyKind.RAW, switched.key().kind());
        assertTrue(switched.key().isEmpty(), "no key picked for the author: " + switched.key());
        assertEquals("es_jump", switched.actionId(), "the action stays");
        assertEquals(mapping.triggers(), switched.mapping().triggers(), "and so do the chains");
    }

    /**
     * The Type menu goes by the names it shows, so another mod's kinds sit among ours rather than in a block of their
     * namespace; two of one name by id.
     */
    @Test
    void theKindMenuIsInTheOrderOfItsNames() {
        Map<String, String> names = Map.of(
                "es:hold", "Hold",
                "aa:zebra", "Zebra",
                "zz:apple", "apple",
                "mymod:hold", "Hold");
        assertEquals(
                List.of("zz:apple", "es:hold", "mymod:hold", "aa:zebra"),
                InputChains.byName(names.keySet(), names::get));
    }

    /** All three axes, so it negates a key on either side of a Swizzle: a key's value is on X before one, Y after. */
    @Test
    void theModifierThePlusAddsNegatesAKeyEitherSideOfASwizzle() {
        InputModifier fresh = InputChains.freshModifier();
        assertInstanceOf(NegateModifier.class, fresh);
        SwizzleModifier swizzle = new SwizzleModifier();
        InputValue key = InputValue.of(1f);
        assertEquals(-1f, fresh.modify(key, TICK).x(), 1e-6f, "on its own");
        assertEquals(-1f, swizzle.modify(fresh.modify(key, TICK), TICK).y(), 1e-6f, "before a swizzle");
        assertEquals(-1f, fresh.modify(swizzle.modify(key, TICK), TICK).y(), 1e-6f, "and after one");
    }

    /**
     * Every kind the Type menu offers, every Axis Order, every axis and every built-in action and context has a name.
     * The keys are built from ids, which {@code LangCoverageTest} cannot see, so a shipped one left out would show its
     * raw id.
     */
    @Test
    void everythingTheInputEditorListsHasAName() throws IOException {
        HeadlessAccessors.registerAll();
        BuiltinInputs.bootstrap();
        String lang = Files.readString(Path.of("src/main/resources/assets/es/lang/en_us.json"), StandardCharsets.UTF_8);
        List<String> unnamed = new ArrayList<>();
        for (String id : InputTriggers.ids()) {
            need(lang, InputTriggers.labelKey(id), unnamed);
        }
        for (String id : InputModifiers.ids()) {
            need(lang, InputModifiers.labelKey(id), unnamed);
        }
        for (SwizzleModifier.Order order : SwizzleModifier.Order.values()) {
            need(lang, SwizzleModifier.Order.class.getName() + "." + order.name(), unnamed);
        }
        for (String axis : KeyCatalogue.candidates(KeyKind.AXIS)) {
            need(lang, KeyCatalogue.axisLabelKey(axis), unnamed);
        }
        for (String id : builtIns()) {
            need(lang, RegisteredAssetDialog.nameKey(id), unnamed);
        }
        assertTrue(unnamed.isEmpty(), "with no name: " + unnamed);
    }

    /** The built-ins' own ids, not whatever another test registered beside them. */
    private static List<String> builtIns() {
        List<String> ids = new ArrayList<>();
        for (String id : InputActions.ids()) {
            if (id.startsWith("es_")) {
                ids.add(id);
            }
        }
        for (String id : InputContexts.ids()) {
            if (id.startsWith("es_")) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static void need(String lang, String key, List<String> unnamed) {
        if (!lang.contains('"' + key + '"')) {
            unnamed.add(key);
        }
    }
}
