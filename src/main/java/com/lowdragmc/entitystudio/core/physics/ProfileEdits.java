package com.lowdragmc.entitystudio.core.physics;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The Profiles page's edits — UE's ({@code FPhysicsAssetDetailsCustomization}'s profile commands): a constraint profile
 * is a name the asset lists and a whole set of settings each joint in it keeps under that name; a physical animation
 * profile is a name and the pull each body in it has. New, duplicate, rename and delete work on the name everywhere at
 * once (UE's {@code SanitizeProfilesHelper}); assigning puts a joint or a body in.
 */
public final class ProfileEdits {

    private ProfileEdits() {}

    /** UE's name for a new profile ({@code SanitizeProfilesHelper}) */
    public static final String NEW = "New";

    /** UE's new profile name: the base, then {@code _1}, {@code _2}… until no profile of the list has it. */
    public static String unique(List<String> taken, String base) {
        String name = base;
        for (int i = 1; taken.contains(name); i++) {
            name = base + "_" + i;
        }
        return name;
    }

    // ---- constraint profiles ---------------------------------------------------------------------------------------

    public static String newConstraintProfile(PhysicsAsset asset) {
        String name = unique(asset.constraintProfiles, NEW);
        asset.constraintProfiles.add(name);
        return name;
    }

    /** The profile under a new name, every joint in it in the copy too, with its own settings copied. */
    public static String duplicateConstraintProfile(PhysicsAsset asset, String name) {
        String copy = unique(asset.constraintProfiles, name);
        asset.constraintProfiles.add(asset.constraintProfiles.indexOf(name) + 1, copy);
        for (PhysicsConstraint constraint : asset.constraints) {
            ConstraintProfile settings = constraint.profiles.get(name);
            if (settings != null) {
                constraint.profiles.put(copy, settings.copy());
            }
        }
        return copy;
    }

    /** False when the new name is taken or empty — nothing changes then. */
    public static boolean renameConstraintProfile(PhysicsAsset asset, String from, String to) {
        if (to.isEmpty() || asset.constraintProfiles.contains(to) || !asset.constraintProfiles.contains(from)) {
            return false;
        }
        asset.constraintProfiles.set(asset.constraintProfiles.indexOf(from), to);
        for (PhysicsConstraint constraint : asset.constraints) {
            rename(constraint.profiles, from, to);
        }
        return true;
    }

    public static void deleteConstraintProfile(PhysicsAsset asset, String name) {
        asset.constraintProfiles.remove(name);
        for (PhysicsConstraint constraint : asset.constraints) {
            constraint.profiles.remove(name);
        }
    }

    /**
     * UE's Assign: the joint takes its settings as they are into the profile ({@code AddConstraintProfile} copies the
     * current instance whole). A joint already in it keeps what it has there.
     */
    public static void assign(Collection<PhysicsConstraint> constraints, String name) {
        for (PhysicsConstraint constraint : constraints) {
            constraint.profiles.putIfAbsent(name, constraint.profile.copy());
        }
    }

    public static void unassign(Collection<PhysicsConstraint> constraints, String name) {
        for (PhysicsConstraint constraint : constraints) {
            constraint.profiles.remove(name);
        }
    }

    // ---- physical animation profiles -------------------------------------------------------------------------------

    public static String newAnimationProfile(PhysicsAsset asset) {
        String name = unique(asset.physicalAnimationProfiles, NEW);
        asset.physicalAnimationProfiles.add(name);
        return name;
    }

    public static String duplicateAnimationProfile(PhysicsAsset asset, String name) {
        String copy = unique(asset.physicalAnimationProfiles, name);
        asset.physicalAnimationProfiles.add(asset.physicalAnimationProfiles.indexOf(name) + 1, copy);
        for (PhysicsBody body : asset.bodies) {
            PhysicalAnimationSettings settings = body.physicalAnimation.get(name);
            if (settings != null) {
                body.physicalAnimation.put(copy, settings.copy());
            }
        }
        return copy;
    }

    public static boolean renameAnimationProfile(PhysicsAsset asset, String from, String to) {
        if (to.isEmpty()
                || asset.physicalAnimationProfiles.contains(to)
                || !asset.physicalAnimationProfiles.contains(from)) {
            return false;
        }
        asset.physicalAnimationProfiles.set(asset.physicalAnimationProfiles.indexOf(from), to);
        for (PhysicsBody body : asset.bodies) {
            rename(body.physicalAnimation, from, to);
        }
        return true;
    }

    public static void deleteAnimationProfile(PhysicsAsset asset, String name) {
        asset.physicalAnimationProfiles.remove(name);
        for (PhysicsBody body : asset.bodies) {
            body.physicalAnimation.remove(name);
        }
    }

    /** UE's Assign for a body: a pull of its own in the profile, starting at nothing — no spring pulls until one is set. */
    public static void assignBodies(Collection<PhysicsBody> bodies, String name) {
        for (PhysicsBody body : bodies) {
            body.physicalAnimation.putIfAbsent(name, new PhysicalAnimationSettings());
        }
    }

    public static void unassignBodies(Collection<PhysicsBody> bodies, String name) {
        for (PhysicsBody body : bodies) {
            body.physicalAnimation.remove(name);
        }
    }

    /** Renames a key in place, keeping its place in the map's order. */
    private static <V> void rename(Map<String, V> map, String from, String to) {
        if (!map.containsKey(from)) {
            return;
        }
        LinkedHashMap<String, V> reordered = new LinkedHashMap<>();
        map.forEach((key, value) -> reordered.put(key.equals(from) ? to : key, value));
        map.clear();
        map.putAll(reordered);
    }

    /** The settings shown for a joint while {@code current} is the profile being edited: its own there, else its default. */
    public static ConstraintProfile shown(PhysicsConstraint constraint, @Nullable String current) {
        return constraint.profile(current);
    }

    /** What may be changed for a joint while {@code current} is being edited: null when it is not in that profile (UE). */
    @Nullable
    public static ConstraintProfile editable(PhysicsConstraint constraint, @Nullable String current) {
        return current == null ? constraint.profile : constraint.profiles.get(current);
    }
}
