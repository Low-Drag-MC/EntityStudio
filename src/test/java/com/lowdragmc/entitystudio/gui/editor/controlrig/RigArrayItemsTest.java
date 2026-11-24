package com.lowdragmc.entitystudio.gui.editor.controlrig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkLimitType;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * An array value between what holds it and the list of rows drawn for it: the rows keep their objects while the
 * value is what they make, and every change goes back as a whole new array, an element added included.
 */
class RigArrayItemsTest {

    private static final RigType<RigArray> SETTINGS = RigType.arrayOf(FullBodyIkBoneSetting.TYPE);

    private static RigArray elbow() {
        RigArray array = new RigArray(FullBodyIkBoneSetting.TYPE);
        array.add(new FullBodyIkBoneSetting().bone(RigElementKey.bone("lower")).limit(RigAxis.X, -30f, 110f));
        return array;
    }

    @Test
    void theListIsTheSameObjectsWhileTheArrayIsStillWhatTheyMake() {
        RigArrayItems items = new RigArrayItems(FullBodyIkBoneSetting.TYPE);
        RigArray held = elbow();
        List<Object> first = items.items(held);
        // read again every tick: the same list, so the rows made for its elements stay
        assertSame(first, items.items(held));
        assertSame(first, items.items(SETTINGS.parse(SETTINGS.format(held))));
        // a copy each: a row changing its element changes nothing of what the pin holds
        FullBodyIkBoneSetting element = (FullBodyIkBoneSetting) first.get(0);
        assertNotSame(held.get(0), element);
        element.maxX = 5f;
        assertEquals(110f, held.<FullBodyIkBoneSetting>get(0).maxX);
    }

    @Test
    void anElementAddedIsWrittenBackAndSurvivesTheNextRead() {
        RigArrayItems items = new RigArrayItems(FullBodyIkBoneSetting.TYPE);
        RigArray held = elbow();
        List<Object> listed = new ArrayList<>(items.items(held));
        Object added = items.newElement();
        listed.add(added);
        RigArray written = items.write(listed);
        // a new array, not the one held: whatever holds it sees that it changed
        assertNotSame(held, written);
        assertEquals(2, written.size());
        assertEquals(1, held.size());
        // the next tick reads what was written, and hands the added element back as it is
        List<Object> next = items.items(written);
        assertEquals(2, next.size());
        assertSame(added, next.get(1));
        // and what was written is a copy: the row's element going on changing is another write
        ((FullBodyIkBoneSetting) added).x = FullBodyIkLimitType.LOCKED;
        assertEquals(FullBodyIkLimitType.FREE, written.<FullBodyIkBoneSetting>get(1).x);
    }

    @Test
    void anArrayChangedElsewhereIsReadAnew() {
        RigArrayItems items = new RigArrayItems(FullBodyIkBoneSetting.TYPE);
        List<Object> before = items.items(elbow());
        RigArray undone = new RigArray(FullBodyIkBoneSetting.TYPE);
        List<Object> after = items.items(undone);
        assertNotSame(before, after);
        assertTrue(after.isEmpty());
        // nothing held at all is an empty array
        assertSame(after, items.items(null));
    }

    @Test
    void numbersFlagsAndEnumsAreListedAsTheirValues() {
        RigArrayItems floats = new RigArrayItems(RigType.FLOAT);
        RigArray numbers = RigType.arrayOf(RigType.FLOAT).parse("[1; 2.5]");
        assertEquals(List.of(1f, 2.5f), floats.items(numbers));
        RigArray back = floats.write(List.of(1f, 2.5f, 4f));
        assertEquals("[1; 2.5; 4]", RigType.arrayOf(RigType.FLOAT).format(back));

        RigType<FullBodyIkLimitType> limit = RigType.enumOf(FullBodyIkLimitType.class);
        RigArrayItems limits = new RigArrayItems(limit);
        RigArray kinds = limits.write(List.of(FullBodyIkLimitType.LOCKED, FullBodyIkLimitType.LIMITED));
        assertEquals(
                List.of(FullBodyIkLimitType.LOCKED, FullBodyIkLimitType.LIMITED),
                new RigArrayItems(limit).items(kinds));
        assertEquals(FullBodyIkLimitType.FREE, limits.newElement());

        RigArrayItems flags = new RigArrayItems(RigType.BOOL);
        assertEquals(List.of(true, false), flags.items(flags.write(List.of(true, false))));
    }
}
