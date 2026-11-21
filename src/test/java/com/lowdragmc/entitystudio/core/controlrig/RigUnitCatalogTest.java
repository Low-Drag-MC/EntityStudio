package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.units.ControlRigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The node library as a whole: every node a rig's graph can use is registered without complaint and has what an
 * editor shows of it. A node with no title, no place in the list or nothing said about what it does is one nobody can
 * find or use, and nothing else would say so.
 */
class RigUnitCatalogTest {

    @Test
    void everyNodeHasAnIdOfTheAgreedShapeATitleACategoryAndADescription() {
        ControlRigUnits.ensureRegistered();
        List<String> wrong = new ArrayList<>();
        int library = 0;
        for (RigUnitInfo unit : RigUnits.all()) {
            if (unit.id().startsWith("test.") || unit.id().startsWith("probe.")) {
                // another test's own
                continue;
            }
            library++;
            if (!unit.id().matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")) {
                wrong.add(unit.id() + ": an id is lower case words with dots between");
            }
            if (unit.name().isBlank() || unit.name().equals(unit.id())) {
                wrong.add(unit.id() + ": no title");
            }
            if (unit.category().isBlank()) {
                wrong.add(unit.id() + ": no category");
            }
            if (unit.doc().isBlank()) {
                wrong.add(unit.id() + ": nothing said about what it does");
            }
            for (RigUnitInfo.Pin pin : unit.pins()) {
                if (pin.direction() == RigUnitInfo.Direction.INPUT
                        && pin.constant()
                        && !pin.type().hasText()) {
                    wrong.add(unit.id() + "." + pin.name() + ": typed and never wired, of a type that cannot be typed");
                }
                // nobody can type it back in an editor, and a saved number that is one is not equal to itself, so
                // a rig with the node in it would count as changed for ever
                if (pin.defaultValue() instanceof Float number && number.isNaN()) {
                    wrong.add(unit.id() + "." + pin.name() + ": starts as not a number; say it with a switch");
                }
            }
        }
        for (RigUnitFactory factory : RigUnits.factories()) {
            library++;
            if (factory.name().isBlank()
                    || factory.category().isBlank()
                    || factory.doc().isBlank()) {
                wrong.add(factory.id() + ": a family needs a title, a category and a description");
            }
            // and it has a member for a type of each lane it is for: every one of them, unless it is a family for
            // enums only or for types that can be written as text
            int members = 0;
            for (RigType<?> type : List.of(
                    RigType.FLOAT,
                    RigType.BOOL,
                    RigType.VECTOR3,
                    RigType.STRING,
                    RigType.enumOf(RigContext.Severity.class),
                    RigType.arrayOf(RigType.FLOAT))) {
                try {
                    RigUnitInfo member = RigUnits.resolve(factory.id(), List.of(type));
                    assertNotNull(member);
                    assertEquals(factory.id(), member.id());
                    assertFalse(member.doc().isBlank(), factory.id() + " of " + type);
                    members++;
                } catch (IllegalArgumentException refused) {
                    assertFalse(refused.getMessage().isBlank(), "a family that has no member for a type says why");
                }
            }
            if (members == 0) {
                wrong.add(factory.id() + ": a family with no member for any type");
            }
        }
        assertEquals(List.of(), wrong);
        assertTrue(library > 80, "the library registered: " + library + " nodes");
    }
}
