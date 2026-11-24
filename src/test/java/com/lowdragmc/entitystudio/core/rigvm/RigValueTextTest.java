package com.lowdragmc.entitystudio.core.rigvm;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Arrays as text, and the escaping the parts of a value are written with: whatever an element's own text is, the
 * array's text reads back as the same array.
 */
class RigValueTextTest {

    /** Text that is every character the frame around a part is made of, and the whitespace a separator has. */
    private static final List<String> AWKWARD =
            List.of("a;b", "[x]", "k=v", "back\\slash", "\\", " lead", "trail ", " ", "", ";;", "[]", "\\;", "é");

    @Test
    void escapedTextReadsBackAsItWas() {
        for (String text : AWKWARD) {
            assertEquals(text, RigValueText.unescape(RigValueText.escape(text)), text);
        }
        assertEquals("plain text, with commas", RigValueText.escape("plain text, with commas"));
        assertEquals(
                Map.of("name", "a;b=c", "other", " x "),
                RigValueText.readFields(new RigValueText.Fields()
                        .add("name", "a;b=c")
                        .add("other", " x ")
                        .toString()));
        assertThrows(IllegalArgumentException.class, () -> RigValueText.readFields("no equals here"));
        assertThrows(IllegalArgumentException.class, () -> RigValueText.readFields("a=1; a=2"));
    }

    @Test
    void anArrayOfAnyTypeThatHasTextHasTextItself() {
        RigType<RigArray> strings = RigType.arrayOf(RigType.STRING);
        assertTrue(strings.hasText());
        RigArray array = new RigArray(RigType.STRING);
        for (String text : AWKWARD) {
            array.add(text);
        }
        RigArray read = strings.parse(strings.format(array));
        assertTrue(strings.same(array, read), strings.format(array) + " read back as " + strings.format(read));

        // none, one that is nothing, two that are nothing
        RigArray none = new RigArray(RigType.STRING);
        assertEquals("[]", strings.format(none));
        assertEquals(0, strings.parse("[]").size());
        RigArray oneEmpty = new RigArray(RigType.STRING);
        oneEmpty.add("");
        assertEquals(1, strings.parse(strings.format(oneEmpty)).size());
        oneEmpty.add("");
        assertEquals(2, strings.parse(strings.format(oneEmpty)).size());

        // as an author would type them
        RigArray numbers = RigType.arrayOf(RigType.FLOAT).parse(" [1;  2.5 ;-3] ");
        assertEquals(3, numbers.size());
        assertEquals(2.5f, numbers.getFloat(1));
        assertEquals("[1; 2.5; -3]", RigType.arrayOf(RigType.FLOAT).format(numbers));
        RigArray keys = RigType.arrayOf(RigElementKey.TYPE).parse("[Bone(a); Null(b;c)]".replace(";c", "\\;c"));
        assertEquals(RigElementKey.nul("b;c"), keys.get(1));
        RigArray flags = RigType.arrayOf(RigType.BOOL).parse("[true; false; true]");
        assertEquals(1, flags.getInt(2));
        RigType<RigArray> severities = RigType.arrayOf(RigType.enumOf(RigContext.Severity.class));
        RigArray said = severities.parse("[WARNING; INFO]");
        assertEquals(RigContext.Severity.INFO.ordinal(), said.getInt(1));
        assertEquals("[WARNING; INFO]", severities.format(said));

        // elements whose own text has the separator in it
        RigType<RigArray> places = RigType.arrayOf(RigType.TRANSFORM);
        RigArray transforms = new RigArray(RigType.TRANSFORM);
        Trs t = new Trs();
        t.translation.set(1f, -2f, 0.5f);
        transforms.add(t);
        transforms.add(new Trs());
        assertTrue(places.same(transforms, places.parse(places.format(transforms))));
        RigType<RigArray> vectors = RigType.arrayOf(RigType.VECTOR3);
        RigArray points = vectors.parse("[0, 1, 0; 1, 0, 0]");
        assertEquals(new Vector3f(1f, 0f, 0f), points.get(1));

        assertThrows(IllegalArgumentException.class, () -> strings.parse("a; b"));
        assertThrows(IllegalArgumentException.class, () -> strings.parse("[a\\]"));
        assertThrows(IllegalArgumentException.class, () -> RigType.arrayOf(RigType.FLOAT)
                .parse("[1; x]"));
    }
}
