package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.Mirror;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What may shake or fly apart (doc 56 §17.14): each kind found, with what a click on it selects. */
class PhysicsWarningsTest {

    @Test
    void eachKindIsFoundWithWhatItIsAbout() {
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), new GeneratorSettings());
        asset.bodies.forEach(body -> body.physicsType = PhysicsType.KINEMATIC);
        assertTrue(
                PhysicsWarnings.of(asset, model.skeleton(), body -> body.massKg).stream()
                        .allMatch(w -> w.kind() == PhysicsWarnings.Kind.BOTH_KINEMATIC),
                "all kinematic: only that");

        asset.body("body").physicsType = PhysicsType.SIMULATED;
        asset.body("body").massKg = 1;
        asset.body("leftArm").physicsType = PhysicsType.SIMULATED;
        asset.body("leftArm").massKg = 100;
        asset.body("rightArm").physicsType = PhysicsType.SIMULATED;
        asset.body("rightArm").massKg = 1;
        var right = Mirror.jointOf(asset, "rightArm");
        right.profile.swing1Motion = JointMotion.LIMITED;
        right.profile.swing1Limit = 2;
        asset.body("head").shapes.clear();
        asset.constraints.remove(Mirror.jointOf(asset, "rightLeg"));
        asset.body("rightLeg").physicsType = PhysicsType.SIMULATED;
        // a ball on the left arm, inside the right arm, colliding with it (no joint between them to keep them apart)
        asset.body("leftArm").shapes.add(PhysicsShape.sphere(0.1f).at(-0.75f, -0.25f, 0));
        asset.setPairRule("leftArm", "rightArm", true);
        // both arms SLERP driven, only the left's with an angle locked (the humanoid table locks an arm's second swing)
        var left = Mirror.jointOf(asset, "leftArm");
        left.profile.slerpDrive.positionDrive = true;
        left.profile.swing2Motion = JointMotion.LOCKED;
        right.profile.slerpDrive.positionDrive = true;
        right.profile.swing2Motion = JointMotion.FREE;

        Map<PhysicsWarnings.Kind, PhysicsWarnings.Warning> found = new EnumMap<>(PhysicsWarnings.Kind.class);
        PhysicsWarnings.of(asset, model.skeleton(), body -> body.massKg).forEach(w -> found.put(w.kind(), w));
        assertEquals(
                List.of("leftArm ×100"),
                found.get(PhysicsWarnings.Kind.MASS_RATIO).names(),
                found.keySet()::toString);
        assertEquals(
                List.of(right.name), found.get(PhysicsWarnings.Kind.SMALL_LIMIT).names());
        assertEquals(List.of("head"), found.get(PhysicsWarnings.Kind.NO_SHAPES).names());
        assertEquals(
                List.of("rightLeg"), found.get(PhysicsWarnings.Kind.UNJOINED).names());
        assertNotNull(found.get(PhysicsWarnings.Kind.OVERLAP), found.keySet()::toString);
        List<String> overlaps = found.get(PhysicsWarnings.Kind.OVERLAP).names();
        assertTrue(
                overlaps.contains("leftArm ↔ rightArm") || overlaps.contains("rightArm ↔ leftArm"),
                overlaps.toString());
        assertTrue(found.get(PhysicsWarnings.Kind.MASS_RATIO).select().contains(new PhysicsSelection.Body("body")));
        assertTrue(found.get(PhysicsWarnings.Kind.SMALL_LIMIT)
                .select()
                .contains(new PhysicsSelection.Constraint(right.name)));
        assertEquals(
                List.of(left.name), found.get(PhysicsWarnings.Kind.SLERP_LOCKED).names());

        left.profile.angularDriveMode = AngularDriveMode.TWIST_AND_SWING;
        assertTrue(
                PhysicsWarnings.of(asset, model.skeleton(), body -> body.massKg).stream()
                        .noneMatch(w -> w.kind() == PhysicsWarnings.Kind.SLERP_LOCKED),
                "twist and swing drives work on a joint with an angle locked");
    }
}
