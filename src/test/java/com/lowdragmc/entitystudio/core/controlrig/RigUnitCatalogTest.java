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

    /**
     * A text pin that names one of the rig's own things says which set of names it is from, so that an editor
     * offers the names and nobody types one. Every pin that says so is a text input, of a set that is known; and
     * no node of the library takes a control's or a curve's name as text it does not say that of.
     */
    @Test
    void aTextPinThatNamesAControlACurveOrAShapeSaysSo() {
        ControlRigUnits.ensureRegistered();
        assertEquals(RigNameSets.CONTROL, pin("control.get_float", "control").choices());
        assertEquals(RigNameSets.CONTROL, pin("control.set_vector", "control").choices());
        assertEquals(
                RigNameSets.CURVE, pin("hierarchy.get_curve_value", "curve").choices());
        assertEquals(RigNameSets.CURVE, pin("pose.get_curve", "curve").choices());
        assertEquals("", pin("debug.report", "text").choices(), "text that is the author's own names nothing");

        List<String> wrong = new ArrayList<>();
        int saying = 0;
        for (RigUnitInfo unit : RigUnits.all()) {
            for (RigUnitInfo.Pin pin : unit.pins()) {
                if (!pin.choices().isEmpty()) {
                    saying++;
                    if (pin.type() != RigType.STRING || pin.direction() != RigUnitInfo.Direction.INPUT) {
                        wrong.add(unit.id() + "." + pin.name() + ": only a text input names something to choose");
                    }
                    if (RigNameSets.of(
                                    pin.choices(),
                                    new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy())
                            == null) {
                        wrong.add(unit.id() + "." + pin.name() + ": no set of names is called " + pin.choices());
                    }
                } else if (pin.type() == RigType.STRING
                        && pin.direction() == RigUnitInfo.Direction.INPUT
                        && (pin.name().equals("control") || pin.name().equals("curve"))) {
                    wrong.add(
                            unit.id() + "." + pin.name() + ": names one of the rig's own, and does not say which set");
                }
            }
        }
        assertEquals(List.of(), wrong);
        assertTrue(saying >= 30, "the pins that say so: " + saying);
    }

    private static RigUnitInfo.Pin pin(String unit, String name) {
        RigUnitInfo info = RigUnits.get(unit);
        assertNotNull(info, unit);
        for (RigUnitInfo.Pin pin : info.pins()) {
            if (pin.name().equals(name)) {
                return pin;
            }
        }
        throw new AssertionError(unit + " has no pin called " + name);
    }

    @Test
    void aSetOfNamesIsTheRigsOwnThingsOfThatKind() {
        var hierarchy = new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy();
        hierarchy.setControllerEnabled(true);
        var controller = hierarchy.controller();
        controller.addBone("root", null, null);
        controller.addControl(
                "dial",
                null,
                new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings(
                        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType.FLOAT),
                null,
                null,
                null);
        controller.addControl(
                "aim",
                null,
                new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings(
                        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType.POSITION),
                null,
                null,
                null);
        controller.addCurve("Reach", 0f);
        assertEquals(List.of("dial", "aim"), RigNameSets.of(RigNameSets.CONTROL, hierarchy));
        assertEquals(List.of("Reach"), RigNameSets.of(RigNameSets.CURVE, hierarchy));
        assertTrue(RigNameSets.of(RigNameSets.SHAPE, null).contains("Circle"), "the shapes are the library's");
        // a rig's own things need a rig; a set nobody knows is no list at all, and its pin is typed
        assertNull(RigNameSets.of(RigNameSets.CONTROL, null));
        assertNull(RigNameSets.of("no such set", hierarchy));
    }
}
