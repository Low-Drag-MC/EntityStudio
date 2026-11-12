package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** <b>Which pairs collide, asked for all of them at once</b>: the same answer as asking one pair at a time. */
class PhysicsAssetPairsTest {

    @Test
    void everyPairAtOnceIsAnsweredAsOnePairAtATime() {
        PhysicsTestModels.Model braid = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        PhysicsAsset asset = PhysicsAssetGenerator.generate(braid.skeleton(), List.of(braid.mesh()), settings);
        assertTrue(
                asset.bodies.size() >= 4 && !asset.constraints.isEmpty(), "a braid of bodies and joints to ask about");

        List<String> bones = asset.bodies.stream().map(body -> body.bone).toList();
        // a joint that lets its two collide; a named profile that keeps another's apart and lets one more collide
        asset.constraints.getFirst().profile.disableCollision = false;
        ConstraintProfile named = asset.constraints.get(1).profile.copy();
        named.disableCollision = !named.disableCollision;
        asset.constraints.get(1).profiles.put("Named", named);
        // rules over the groups, the first of two for one pair the one that counts, said either way round
        asset.setPairRule(bones.get(0), bones.get(2), true);
        asset.pairRules.add(BodyPairRule.of(bones.get(2), bones.get(0), false));
        asset.setPairRule(bones.get(3), bones.get(1), false);
        // a bone in two groups belongs to the first; a group whose members meet
        CollisionGroup meeting = new CollisionGroup();
        meeting.selfCollide = true;
        meeting.bones.addAll(List.of(bones.get(1), bones.getLast()));
        asset.collisionGroups.add(meeting);

        for (String profile : new String[] {null, "Named"}) {
            Function<PhysicsConstraint, ConstraintProfile> running = constraint -> constraint.profile(profile);
            BiPredicate<String, String> all = asset.collisionsUnder(running);
            for (String a : bones) {
                for (String b : bones) {
                    assertEquals(
                            asset.collidesUnder(a, b, running), all.test(a, b), a + " with " + b + " under " + profile);
                }
            }
        }
    }
}
