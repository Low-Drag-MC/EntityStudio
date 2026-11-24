package com.lowdragmc.entitystudio.gui.editor.controlrig;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkEffector;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkLimitType;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Which rows a value of each type is typed on, wherever in the rig editor it is typed. */
class RigValueRowsTest {

    private static final List<RigValueRows.Factory> STOCK = List.of(
            RigValueRows.ENUM,
            RigValueRows.TRANSFORM,
            RigValueRows.COLOR,
            RigValueRows.ELEMENT,
            RigValueRows.VALUE,
            RigValueRows.TEXT,
            RigValueRows.ARRAY);

    @Test
    void fullBodyIksValuesHaveRowsOfTheirOwnAndTheirArraysAListOfThem() {
        for (RigType<?> type : List.of(FullBodyIkBoneSetting.TYPE, FullBodyIkEffector.TYPE, FullBodyIkSettings.TYPE)) {
            RigValueRows.Factory factory = RigValueRows.factory(type);
            assertNotNull(factory, type.id());
            assertTrue(!STOCK.contains(factory), type.id() + " is typed field by field, not as its text");
            assertSame(RigValueRows.ARRAY, RigValueRows.factory(RigType.arrayOf(type)), type.id());
        }
    }

    @Test
    void theStockRowsGoByWhatAValueIs() {
        assertSame(RigValueRows.ELEMENT, RigValueRows.factory(RigElementKey.TYPE));
        assertSame(RigValueRows.ARRAY, RigValueRows.factory(RigType.arrayOf(RigElementKey.TYPE)));
        assertSame(RigValueRows.ARRAY, RigValueRows.factory(RigType.arrayOf(RigType.FLOAT)));
        assertSame(RigValueRows.TRANSFORM, RigValueRows.factory(RigType.TRANSFORM));
        assertSame(RigValueRows.COLOR, RigValueRows.factory(RigType.COLOR));
        assertSame(RigValueRows.ENUM, RigValueRows.factory(RigType.enumOf(FullBodyIkLimitType.class)));
        assertSame(RigValueRows.VALUE, RigValueRows.factory(RigType.FLOAT));
        assertSame(RigValueRows.VALUE, RigValueRows.factory(RigType.BOX));
    }

    @Test
    void aValueWithNoTextHasNoRowsNorDoesAnArrayOfIt() {
        assertNull(RigValueRows.factory(RigPose.TYPE));
        assertNull(RigValueRows.factory(RigType.arrayOf(RigPose.TYPE)));
    }

    @Test
    void aTypeGivenRowsOfItsOwnHasThemInPlaceOfTheStockOnes() {
        RigType<?> type = RigType.arrayOf(RigType.STRING);
        RigValueRows.Factory own = (name, t, get, set, context) -> null;
        try {
            RigValueRows.register(type, own);
            assertSame(own, RigValueRows.factory(type));
        } finally {
            RigValueRows.register(type, RigValueRows.ARRAY);
        }
    }
}
