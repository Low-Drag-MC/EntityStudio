package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.ValueRef;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The text nodes, each called as the method it is. */
class RigTextUnitsTest {

    private static List<String> split(String value, String separator) {
        RigArray result = new RigArray(RigType.STRING);
        result.add("left over from before");
        RigTextUnits.split(value, separator, result);
        List<String> pieces = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) {
            pieces.add(result.get(i));
        }
        return pieces;
    }

    @Test
    void puttingTextTogether() {
        assertEquals("upper_arm", RigTextUnits.concat("upper", "_arm"));
        RigArray names = new RigArray(RigType.STRING);
        names.add("leg");
        names.add("front");
        names.add("l");
        assertEquals("leg_front_l", RigTextUnits.join(names, "_"));
        assertEquals("", RigTextUnits.join(new RigArray(RigType.STRING), "_"));
    }

    @Test
    void cuttingCharactersOffEitherEnd() {
        ValueRef<String> remainder = new ValueRef<>();
        ValueRef<String> chopped = new ValueRef<>();
        RigTextUnits.chop("hand_l", 2, true, remainder, chopped);
        assertEquals("hand", remainder.value);
        assertEquals("_l", chopped.value);
        RigTextUnits.chop("hand_l", 2, false, remainder, chopped);
        assertEquals("nd_l", remainder.value);
        assertEquals("ha", chopped.value);
        RigTextUnits.chop("ab", 5, true, remainder, chopped);
        assertEquals("", remainder.value, "more than there is takes it all");
        assertEquals("ab", chopped.value);
        RigTextUnits.chop("ab", 0, true, remainder, chopped);
        assertEquals("ab", remainder.value);
        assertEquals("", chopped.value);
    }

    @Test
    void whatATextHasInIt() {
        assertEquals("foot_r_ik", RigTextUnits.replace("foot_l_ik", "_l", "_r"));
        assertEquals("foot", RigTextUnits.replace("foot", "", "x"), "nothing to look for changes nothing");
        assertTrue(RigTextUnits.endsWith("foot_l", "_l"));
        assertFalse(RigTextUnits.endsWith("foot_l", "_L"), "a small letter is not its capital");
        assertFalse(RigTextUnits.endsWith("foot_l", ""));
        assertTrue(RigTextUnits.startsWith("foot_l", "foot"));
        assertFalse(RigTextUnits.startsWith("foot_l", "hand"));
        assertTrue(RigTextUnits.contains("foot_l_ik", "_l_"));
        assertFalse(RigTextUnits.contains("foot_l_ik", "_r_"));
        assertEquals(6, RigTextUnits.length("foot_l"));
        BoolRef found = new BoolRef();
        IntRef index = new IntRef();
        RigTextUnits.find("leg_leg", "leg", found, index);
        assertTrue(found.value);
        assertEquals(0, index.value, "the first of them");
        RigTextUnits.find("arm_leg", "leg", found, index);
        assertEquals(4, index.value);
        RigTextUnits.find("arm", "leg", found, index);
        assertFalse(found.value);
        assertEquals(-1, index.value);
    }

    @Test
    void aTextMadeOver() {
        assertEquals("arm l", RigTextUnits.trimWhitespace("  arm l\t"));
        assertEquals("ARM_L", RigTextUnits.toUppercase("Arm_l"));
        assertEquals("arm_l", RigTextUnits.toLowercase("Arm_L"));
        assertEquals("l_mra", RigTextUnits.reverse("arm_l"));
    }

    @Test
    void stretchesOfAText() {
        assertEquals("up", RigTextUnits.left("upper", 2));
        assertEquals("upper", RigTextUnits.left("upper", 9));
        assertEquals("", RigTextUnits.left("upper", -1));
        assertEquals("er", RigTextUnits.right("upper", 2));
        assertEquals("upper", RigTextUnits.right("upper", 9));
        assertEquals("ppe", RigTextUnits.middle("upper", 1, 3));
        assertEquals("pper", RigTextUnits.middle("upper", 1, -1), "below zero for all that follow");
        assertEquals("er", RigTextUnits.middle("upper", 3, 9));
        assertEquals("u", RigTextUnits.middle("upper", -2, 3), "counted from where it was asked to start");
        assertEquals("", RigTextUnits.middle("upper", 9, 2));
    }

    @Test
    void thePiecesOfATextBetweenItsSeparators() {
        assertEquals(List.of("leg", "front", "l"), split("leg_front_l", "_"));
        assertEquals(List.of("a", "", "b"), split("a,,b", ","), "nothing between two separators is a piece");
        assertEquals(List.of("a", "b"), split("a,b,", ","), "nothing after the last is not");
        assertEquals(List.of("abc"), split("abc", ","), "a text with no separator is its one piece");
        assertEquals(List.of("a", "b"), split("a::b", "::"));
        assertEquals(List.of(), split("", ","));
        assertEquals(List.of(), split("abc", ""));
    }

    @Test
    void wholeNumbersInText() {
        assertEquals("0042", RigTextUnits.padInteger(42, 4));
        assertEquals("12345", RigTextUnits.padInteger(12345, 4));
        assertEquals("-042", RigTextUnits.padInteger(-42, 4), "the sign is one of the characters");
        assertEquals("42", RigTextUnits.padInteger(42, 1), "a number of digits it does not pad to");
        assertEquals("42", RigTextUnits.padInteger(42, 17));

        BoolRef success = new BoolRef();
        assertEquals(42, RigTextUnits.toInteger("42", false, false, success));
        assertTrue(success.value);
        assertEquals(-7, RigTextUnits.toInteger("-7", false, false, success));
        assertTrue(success.value);
        assertEquals(-1, RigTextUnits.toInteger("arm_12", false, false, success));
        assertFalse(success.value, "letters are no number");
        assertEquals(12, RigTextUnits.toInteger("arm_12", true, false, success));
        assertTrue(success.value);
        assertEquals(12, RigTextUnits.toInteger("12_arm", false, true, success));
        assertTrue(success.value);
        assertEquals(-1, RigTextUnits.toInteger("arm", true, true, success));
        assertFalse(success.value);
        assertEquals(-1, RigTextUnits.toInteger("", false, false, success));
        assertFalse(success.value);
        assertEquals(-1, RigTextUnits.toInteger("99999999999", false, false, success));
        assertFalse(success.value, "more than a whole number holds");
    }
}
