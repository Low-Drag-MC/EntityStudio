package com.lowdragmc.entitystudio.core.controlrig.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikBoneSettings;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikLimitType;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikRootBehavior;
import com.lowdragmc.entitystudio.core.ik.pbik.PbikSolverSettings;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigAxis;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** The values Full Body IK is given: their text, how two are told the same, and the nodes that make them. */
class FullBodyIkTypesTest {

    /** A bone's name with every character the text around a value is made of in it. */
    private static final RigElementKey AWKWARD = RigElementKey.bone("a;b=c[d]\\e) ");

    @Test
    void aGoalIsWrittenByWhatIsNotItsDefaultAndReadBackTheSame() {
        RigType<FullBodyIkEffector> type = FullBodyIkEffector.TYPE;
        assertEquals("", type.format(new FullBodyIkEffector()));
        assertTrue(type.same(new FullBodyIkEffector(), type.parse("")));
        assertEquals(
                "bone=Bone(hand_l); positionAlpha=0.5",
                type.format(new FullBodyIkEffector()
                        .bone(RigElementKey.bone("hand_l"))
                        .positionAlpha(0.5f)));

        Trs goal = new Trs();
        goal.translation.set(0.25f, -1f, 3f);
        goal.rotation.rotationXYZ(0.1f, 0.2f, 0.3f);
        FullBodyIkEffector every = new FullBodyIkEffector()
                .bone(AWKWARD)
                .transform(goal)
                .positionAlpha(0.1f)
                .rotationAlpha(0.2f)
                .strengthAlpha(0.3f)
                .chainDepth(4)
                .pullChainAlpha(0f)
                .pinRotation(0.7f);
        FullBodyIkEffector read = type.parse(type.format(every));
        assertTrue(type.same(every, read), type.format(every) + " read back as " + type.format(read));
        assertEquals(AWKWARD, read.bone);

        // told apart by any one part; nothing and minus nothing are one number
        FullBodyIkEffector other = new FullBodyIkEffector().set(every).chainDepth(5);
        assertFalse(type.same(every, other));
        FullBodyIkEffector zero = new FullBodyIkEffector().pullChainAlpha(0f);
        assertTrue(type.same(zero, new FullBodyIkEffector().pullChainAlpha(-0f)));
        assertThrows(IllegalArgumentException.class, () -> type.parse("bone=Bone(a); reach=2"));
    }

    @Test
    void aBoneSettingIsWrittenByWhatIsNotItsDefaultAndReadBackTheSame() {
        RigType<FullBodyIkBoneSetting> type = FullBodyIkBoneSetting.TYPE;
        FullBodyIkBoneSetting knee = new FullBodyIkBoneSetting()
                .bone(RigElementKey.bone("calf_l"))
                .limit(RigAxis.X, 0f, 150f)
                .lock(RigAxis.Y)
                .lock(RigAxis.Z);
        assertEquals("bone=Bone(calf_l); x=LIMITED; maxX=150; y=LOCKED; z=LOCKED", type.format(knee));
        assertTrue(type.same(knee, type.parse("bone=Bone(calf_l); x=LIMITED; maxX=150; y=LOCKED; z=LOCKED")));

        FullBodyIkBoneSetting every = new FullBodyIkBoneSetting()
                .bone(AWKWARD)
                .rotationStiffness(0.25f)
                .positionStiffness(0.5f)
                .limit(RigAxis.X, -10f, 20f)
                .limit(RigAxis.Y, -30f, 40f)
                .lock(RigAxis.Z)
                .preferredAngles(90f, -5f, 0.5f);
        every.minZ = -1f;
        FullBodyIkBoneSetting read = type.parse(type.format(every));
        assertTrue(type.same(every, read), type.format(every) + " read back as " + type.format(read));
        assertTrue(read.usePreferredAngles);
        assertEquals(new Vector3f(90f, -5f, 0.5f), read.preferredAngles);
        assertFalse(type.same(every, new FullBodyIkBoneSetting().set(every).free(RigAxis.Z)));

        // and what the solver is handed
        PbikBoneSettings solver = new PbikBoneSettings();
        every.copyTo(solver);
        assertEquals(PbikLimitType.LIMITED, solver.y);
        assertEquals(PbikLimitType.LOCKED, solver.z);
        assertEquals(40f, solver.maxY);
        assertEquals(90f, solver.preferredX);
        assertTrue(solver.usePreferredAngles);
    }

    @Test
    void theSettingsAreWrittenByWhatIsNotTheirDefaultAndReadBackTheSame() {
        RigType<FullBodyIkSettings> type = FullBodyIkSettings.TYPE;
        assertEquals("", type.format(new FullBodyIkSettings()));
        FullBodyIkSettings settings =
                new FullBodyIkSettings().iterations(40).rootBehavior(FullBodyIkRootBehavior.PIN_TO_INPUT);
        assertEquals("iterations=40; rootBehavior=PIN_TO_INPUT", type.format(settings));
        FullBodyIkSettings every = new FullBodyIkSettings()
                .iterations(7)
                .subIterations(3)
                .massMultiplier(2f)
                .allowStretch(true)
                .rootBehavior(FullBodyIkRootBehavior.FREE)
                .prePullRotation(0.5f, 0f, 1f, 0.25f)
                .prePullPosition(0.75f, 1f, 0f, 0.5f)
                .globalPullChainAlpha(0.3f)
                .maxAngle(12f)
                .overRelaxation(1.6f);
        FullBodyIkSettings read = type.parse(type.format(every));
        assertTrue(type.same(every, read), type.format(every) + " read back as " + type.format(read));
        assertFalse(type.same(every, new FullBodyIkSettings().set(every).maxAngle(13f)));

        PbikSolverSettings solver = new PbikSolverSettings();
        every.copyTo(solver);
        assertEquals(PbikRootBehavior.FREE, solver.rootBehavior);
        assertEquals(0.25f, solver.prePullRotationAlphaZ);
        assertEquals(1.6f, solver.overRelaxation);
    }

    @Test
    void arraysOfThemReadBackTheSameWhateverTheirBonesAreCalled() {
        RigType<RigArray> goals = RigType.arrayOf(FullBodyIkEffector.TYPE);
        RigArray array = new RigArray(FullBodyIkEffector.TYPE);
        array.add(new FullBodyIkEffector().bone(AWKWARD).positionAlpha(0.5f));
        array.add(new FullBodyIkEffector());
        array.add(new FullBodyIkEffector().bone(RigElementKey.bone("[x]")).chainDepth(2));
        RigArray read = goals.parse(goals.format(array));
        assertTrue(goals.same(array, read), goals.format(array) + " read back as " + goals.format(read));

        // a goal with nothing but its defaults has no text: alone in an array it is still one
        RigArray one = new RigArray(FullBodyIkEffector.TYPE);
        one.add(new FullBodyIkEffector());
        assertEquals(1, goals.parse(goals.format(one)).size());

        RigType<RigArray> bones = RigType.arrayOf(FullBodyIkBoneSetting.TYPE);
        RigArray settings = new RigArray(FullBodyIkBoneSetting.TYPE);
        settings.add(new FullBodyIkBoneSetting()
                .bone(AWKWARD)
                .limit(RigAxis.X, 0f, 150f)
                .lock(RigAxis.Y));
        settings.add(
                new FullBodyIkBoneSetting().bone(RigElementKey.bone("thigh")).preferredAngles(30f, 0f, 0f));
        assertTrue(bones.same(settings, bones.parse(bones.format(settings))));
    }

    @Test
    void theMakersAreWorkedOutWhenTheGraphIsCompiled() {
        RigGraphBuilder g = new RigGraphBuilder();
        var settings = g.unit("ik.full_body_settings").set("iterations", 30).set("rootBehavior", "PIN_TO_INPUT");
        var knee = g.unit("ik.full_body_bone_setting")
                .set("bone", RigElementKey.bone("shin"))
                .set("x", "LIMITED")
                .set("maxX", 150f);
        var goal = g.unit("ik.full_body_effector")
                .set("bone", RigElementKey.bone("end"))
                .set("transform", new Trs())
                .set("positionAlpha", 0.5f);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("ik.full_body")
                        .set("root", RigElementKey.bone("root"))
                        .in(
                                "effectors",
                                g.makeArray(FullBodyIkEffector.TYPE, 1)
                                        .in("0", goal.out("effector"))
                                        .out("array"))
                        .in(
                                "boneSettings",
                                g.makeArray(FullBodyIkBoneSetting.TYPE, 1)
                                        .in("0", knee.out("setting"))
                                        .out("array"))
                        .in("settings", settings.out("settings")));
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .hierarchy(h -> h.addBone("root", null, null))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        RigProgram program = definition.program();
        for (int i = 0; i < program.instructionCount(); i++) {
            String label = program.instructionLabel(i);
            assertFalse(
                    label.equals("ik.full_body_settings")
                            || label.equals("ik.full_body_bone_setting")
                            || label.equals("ik.full_body_effector"),
                    "made each run: " + label + "\n" + program.dump());
        }
    }
}
