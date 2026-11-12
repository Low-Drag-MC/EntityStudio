package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A kind with fields no shipped kind has</b> — a colour's {@code int}, a {@code char}, a {@code short}, a vector
 * with a setter of its own, a field on the base class — through a {@link KindExpansion} of its own registry, so the
 * shipped registries are left as they are. What another mod's modifier or effect may declare, each written and each
 * defaulted as it says.
 */
@GameTestHolder(EntityStudio.MODID)
public final class KindExpansionGameTest {

    private KindExpansionGameTest() {}

    /** The registry's base: a field every kind has. */
    @ScriptClass(category = "es_test")
    public static class Kinded {
        /** On every kind. */
        @ScriptProperty
        public int shared = 3;
    }

    /** One kind, with the odd fields. */
    @ScriptClass(category = "es_test")
    public static final class Odd extends Kinded {
        /** A colour, packed. */
        @ScriptProperty(kind = "color")
        public int tint = 0xFF00FF00;
        /** A letter. */
        @ScriptProperty
        public char letter = 'q';
        /** A small number. */
        @ScriptProperty
        public short small = 7;
        /** A direction, made unit length by its setter. */
        @ScriptProperty(setter = "setDirection")
        public Vector3f direction = new Vector3f(0f, 0f, 1f);

        public void setDirection(Vector3f to) {
            direction = new Vector3f(to).normalize();
        }
    }

    /** Pins by name — what a node's pins would carry. */
    private record Pins(Map<String, Object> values) implements PinExpansion.Values {
        @Override
        public boolean has(String name) {
            return values.containsKey(name);
        }

        @Override
        @Nullable
        public Object get(String name) {
            return values.get(name);
        }

        @Override
        public boolean isWired(String name) {
            return false;
        }

        @Override
        @Nullable
        public ScriptContext run() {
            return null;
        }
    }

    /**
     * ⭐ Each field written as it is declared — a colour through its conversion, a {@code char} as itself, a vector
     * through its own setter rather than copied past it — and each pin opening on what a fresh one holds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyFieldIsWrittenAndDefaultedAsItIsDeclared(GameTestHelper helper) {
        KindExpansion<Kinded> expansion = new KindExpansion<>(
                Kinded.class,
                () -> List.of("test:odd"),
                id -> id.equals("test:odd") ? (Supplier<Kinded>) Odd::new : null);

        List<PinExpansion.Pin> pins = expansion.pins("test:odd");
        assertTrue(helper, "the kind has pins", pins != null);
        Map<String, Object> defaults = new HashMap<>();
        for (PinExpansion.Pin pin : pins) {
            defaults.put(pin.name(), pin.defaultValue());
        }
        assertEq(
                helper,
                "its own fields first, then the base's",
                List.of("tint", "letter", "small", "direction", "shared"),
                pins.stream().map(PinExpansion.Pin::name).toList());
        assertEq(
                helper,
                "a colour opens on its colour",
                new com.lowdragmc.lowdraglib2.math.HDRColor(0f, 1f, 0f, 1f, 1f),
                defaults.get("tint"));
        assertEq(helper, "a char on its letter", 'q', defaults.get("letter"));
        assertEq(helper, "a short on its number", (short) 7, defaults.get("small"));
        assertEq(helper, "the base's field on its own", 3, defaults.get("shared"));

        Map<String, Object> given = new HashMap<>();
        given.put("tint", new com.lowdragmc.lowdraglib2.math.HDRColor(1f, 0f, 0f, 1f, 1f));
        given.put("letter", 'z');
        given.put("small", (short) 9);
        given.put("direction", new Vector3f(0f, 0f, 5f));
        given.put("shared", 4);
        Odd made = (Odd) expansion.assemble("test:odd", new Pins(given));
        assertTrue(helper, "one was made", made != null);
        assertEq(helper, "the colour packed, not zero", 0xFFFF0000, made.tint);
        assertEq(helper, "the letter", 'z', made.letter);
        assertEq(helper, "the small number", (short) 9, made.small);
        assertEq(
                helper,
                "the direction through its setter, which made it unit length",
                new Vector3f(0f, 0f, 1f),
                made.direction);
        assertEq(helper, "and the base's field", 4, made.shared);

        Odd untouched = (Odd) expansion.assemble("test:odd", new Pins(Map.of()));
        assertEq(helper, "with no pins, what a fresh one holds", 0xFF00FF00, untouched.tint);
        helper.succeed();
    }

    /** ⭐ A kind registered after a node first asked for it is found then — not remembered as missing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aKindRegisteredLateIsFoundOnceItIs(GameTestHelper helper) {
        List<String> registered = new ArrayList<>();
        KindExpansion<Kinded> expansion = new KindExpansion<>(
                Kinded.class, () -> registered, id -> registered.contains(id) ? (Supplier<Kinded>) Odd::new : null);
        assertTrue(
                helper,
                "before it registers, the node keeps the pins it was saved with",
                expansion.pins("test:late") == null);
        assertTrue(helper, "and makes nothing", expansion.assemble("test:late", new Pins(Map.of())) == null);
        registered.add("test:late");
        assertTrue(helper, "after, it has pins", expansion.pins("test:late") != null);
        assertTrue(helper, "and makes one", expansion.assemble("test:late", new Pins(Map.of())) instanceof Odd);
        helper.succeed();
    }
}
