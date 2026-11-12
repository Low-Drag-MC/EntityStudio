package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.test.gametest.PhysicsTestModels;
import java.util.List;
import org.junit.jupiter.api.Test;

/** <b>The Profiles tab's edits</b> (doc 56 §17.12, 2c-3): UE's New, Duplicate, Rename, Delete, Assign and Unassign. */
class ProfileEditsTest {

    private static PhysicsAsset braidAsset() {
        PhysicsTestModels.Model model = PhysicsTestModels.braid();
        GeneratorSettings settings = new GeneratorSettings();
        settings.minBoneSize = 0.01f;
        return PhysicsAssetGenerator.generate(model.skeleton(), model.meshes(), settings);
    }

    @Test
    void newProfilesAreNamedAsUeNamesThemAndHaveNothingInThem() {
        PhysicsAsset asset = braidAsset();
        assertEquals("New", ProfileEdits.newConstraintProfile(asset));
        assertEquals("New_1", ProfileEdits.newConstraintProfile(asset), "UE's SanitizeProfilesHelper");
        assertEquals(List.of("New", "New_1"), asset.constraintProfiles);
        assertTrue(asset.constraints.stream().allMatch(c -> c.profiles.isEmpty()), "no joint is in a new profile");
        assertEquals("New", ProfileEdits.newAnimationProfile(asset), "the two lists name apart");
        assertTrue(asset.bodies.stream().allMatch(b -> b.physicalAnimation.isEmpty()));
    }

    @Test
    void aJointAssignedTakesItsSettingsAsTheyAreAndWhatIsEditedThereLeavesItsDefault() {
        PhysicsAsset asset = braidAsset();
        PhysicsConstraint joint = asset.constraints.getFirst();
        joint.profile.swing1Limit = 33;
        String stiff = ProfileEdits.newConstraintProfile(asset);
        assertNull(ProfileEdits.editable(joint, stiff), "not in it: nothing to edit");
        assertSame(joint.profile, ProfileEdits.shown(joint, stiff), "what it runs on under it: its default");
        assertSame(joint.profile, ProfileEdits.editable(joint, null), "with none, its default is what is edited");

        ProfileEdits.assign(List.of(joint), stiff);
        ConstraintProfile own = ProfileEdits.editable(joint, stiff);
        assertNotNull(own);
        assertNotSame(joint.profile, own, "a copy of its own");
        assertEquals(33, own.swing1Limit, "UE's AddConstraintProfile copies the settings as they are");
        own.swing1Limit = 10;
        assertEquals(33, joint.profile.swing1Limit, "its default as it was");
        assertSame(own, ProfileEdits.shown(joint, stiff));

        ProfileEdits.assign(List.of(joint), stiff);
        assertEquals(10, joint.profiles.get(stiff).swing1Limit, "assigned again keeps what it has there");
        ProfileEdits.unassign(List.of(joint), stiff);
        assertFalse(joint.profiles.containsKey(stiff));
        assertEquals(List.of(stiff), asset.constraintProfiles, "the profile stays on the asset");
    }

    @Test
    void duplicateRenameAndDeleteReachEveryJointThatHasTheProfile() {
        PhysicsAsset asset = braidAsset();
        PhysicsConstraint a = asset.constraints.get(0), b = asset.constraints.get(1), c = asset.constraints.get(2);
        String loose = ProfileEdits.newConstraintProfile(asset);
        assertTrue(ProfileEdits.renameConstraintProfile(asset, loose, "Loose"));
        String stiff = ProfileEdits.newConstraintProfile(asset);
        assertTrue(ProfileEdits.renameConstraintProfile(asset, stiff, "Stiff"));
        ProfileEdits.assign(List.of(a, b), "Loose");
        ProfileEdits.assign(List.of(b), "Stiff");
        a.profiles.get("Loose").swing1Limit = 70;

        String copy = ProfileEdits.duplicateConstraintProfile(asset, "Loose");
        assertEquals("Loose_1", copy);
        assertEquals(List.of("Loose", "Loose_1", "Stiff"), asset.constraintProfiles, "the copy beside the original");
        assertEquals(70, a.profiles.get(copy).swing1Limit);
        assertNotSame(a.profiles.get("Loose"), a.profiles.get(copy), "each its own settings");
        assertTrue(b.profiles.containsKey(copy));
        assertFalse(c.profiles.containsKey(copy), "a joint not in the original is not in the copy");

        assertFalse(ProfileEdits.renameConstraintProfile(asset, "Loose", "Stiff"), "a name another profile has");
        assertFalse(ProfileEdits.renameConstraintProfile(asset, "Loose", ""));
        assertFalse(ProfileEdits.renameConstraintProfile(asset, "Nothing", "Floppy"), "a profile the asset has not");
        assertTrue(ProfileEdits.renameConstraintProfile(asset, "Loose", "Floppy"));
        assertEquals(List.of("Floppy", "Loose_1", "Stiff"), asset.constraintProfiles, "renamed in its place");
        assertEquals(70, a.profiles.get("Floppy").swing1Limit);
        assertEquals(
                List.of("Floppy", "Stiff", "Loose_1"), List.copyOf(b.profiles.keySet()), "each joint's own order kept");

        ProfileEdits.deleteConstraintProfile(asset, "Floppy");
        assertEquals(List.of("Loose_1", "Stiff"), asset.constraintProfiles);
        assertTrue(
                asset.constraints.stream().noneMatch(j -> j.profiles.containsKey("Floppy")), "gone from every joint");
    }

    @Test
    void aBodyAssignedToAPhysicalAnimationProfileStartsWithNoPull() {
        PhysicsAsset asset = braidAsset();
        PhysicsBody head = asset.body("head"), link = asset.body("braid_2");
        assertNotNull(head);
        assertNotNull(link);
        String ragdoll = ProfileEdits.newAnimationProfile(asset);
        ProfileEdits.assignBodies(List.of(head, link), ragdoll);
        PhysicalAnimationSettings pull = head.physicalAnimation.get(ragdoll);
        assertEquals(new PhysicalAnimationSettings(), pull, "UE's Assign: a fresh FPhysicalAnimationData");
        pull.orientation.frequency = 4;
        ProfileEdits.assignBodies(List.of(head), ragdoll);
        assertEquals(4, head.physicalAnimation.get(ragdoll).orientation.frequency, "assigned again keeps its own");

        String copy = ProfileEdits.duplicateAnimationProfile(asset, ragdoll);
        assertEquals(4, head.physicalAnimation.get(copy).orientation.frequency);
        assertNotSame(head.physicalAnimation.get(ragdoll), head.physicalAnimation.get(copy));
        assertTrue(ProfileEdits.renameAnimationProfile(asset, ragdoll, "Hit"));
        assertEquals(4, head.physicalAnimation.get("Hit").orientation.frequency);
        assertFalse(ProfileEdits.renameAnimationProfile(asset, "Hit", copy), "a name another profile has");

        ProfileEdits.unassignBodies(List.of(link), "Hit");
        assertFalse(link.physicalAnimation.containsKey("Hit"));
        ProfileEdits.deleteAnimationProfile(asset, "Hit");
        assertEquals(List.of(copy), asset.physicalAnimationProfiles);
        assertFalse(head.physicalAnimation.containsKey("Hit"), "gone from every body");
    }
}
