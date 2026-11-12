package com.lowdragmc.entitystudio.runtime.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>How the debugger writes a value</b> — {@link DebugText#value}, which two copies of a script are compared by:
 * the same value must come out as the same text, and nothing in it may depend on the reader's language.
 */
class DebugTextTest {

    @Test
    void nothingIsNoneAndNumbersAreShort() {
        assertEquals("none", DebugText.value(null));
        assertEquals("true", DebugText.value(true));
        assertEquals("2", DebugText.value(2f));
        assertEquals("0.25", DebugText.value(0.25f));
        assertEquals("0.25", DebugText.value(0.25d), "a double as a float is, so the two widths cannot differ");
        assertEquals("3", DebugText.value(3));
        assertEquals("milliseconds", DebugText.value(TimeUnit.MILLISECONDS));
    }

    @Test
    void anEmptyStringIsVisible() {
        assertEquals("\"\"", DebugText.value(""));
        assertEquals("hi", DebugText.value("hi"));
    }

    @Test
    void anObjectOfATreeIsItsName() {
        assertEquals("sword", DebugText.value(new ESObject("sword")));
        assertEquals("(unnamed)", DebugText.value(new ESObject("")));
    }

    @Test
    void aReferenceIsItsShortName() {
        assertEquals("swing", DebugText.shortId("file(./ldlib2/assets/anims/swing.es_animation.nbt)"));
        assertEquals(
                "swing on UpperBody x2.50",
                DebugText.shortId(new com.lowdragmc.entitystudio.core.montage.DynamicMontage(
                                "file(./ldlib2/assets/anims/swing.es_animation.nbt)", "UpperBody", 0f, 0f, 2.5f)
                        .ref()),
                "a clip played as a montage: the clip, where, and how many times");
        assertEquals(
                "swing on DefaultSlot",
                DebugText.shortId(new com.lowdragmc.entitystudio.core.montage.DynamicMontage(
                                "file(./ldlib2/assets/anims/swing.es_animation.nbt)", "DefaultSlot", 0f, 0f, 1f)
                        .ref()));
    }

    @Test
    void aVectorIsItsColumns() {
        assertEquals("1.00, 2.50, 0.00", DebugText.value(new Vector3f(1f, 2.5f, 0f)));
    }

    /** Unreal writes {@code Num=N} and the elements as children; a line has room for the size and the first few. */
    @Test
    void aListIsItsSizeAndItsFirstFew() {
        assertEquals("[0]", DebugText.value(List.of()));
        assertEquals("[2] 1, none", DebugText.value(Arrays.asList(1, null)));
        assertEquals("[4] 1, 2, 3, …", DebugText.value(List.of(1, 2, 3, 4)));
        assertEquals("[1] [2]", DebugText.value(List.of(List.of(1, 2))), "one level down only");
    }

    @Test
    void cappedCutsWithAnEllipsis() {
        assertEquals("abc", DebugText.capped("abc", 4));
        assertEquals("abc…", DebugText.capped("abcdef", 4));
        assertEquals(4, DebugText.capped("abcdef", 4).length());
    }
}
