package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A physics asset</b> ({@code es_physics_asset}, doc 56 §17.2) — UE's {@code UPhysicsAsset}: rigid bodies on a
 * skeleton's bones by name, the constraints between them, which pairs collide, and the names of its profiles. An asset of
 * its own, not part of the skeleton (UE); the model the editor shows it on is the editor's sidecar.
 */
public final class PhysicsAsset {

    /** At most one per bone (UE) */
    public final List<PhysicsBody> bodies = new ArrayList<>();

    public final List<PhysicsConstraint> constraints = new ArrayList<>();
    public final List<CollisionGroup> collisionGroups = new ArrayList<>();
    public final List<BodyPairRule> pairRules = new ArrayList<>();
    /** Beyond UE (doc 56 §17.14): what made the bodies and joints that say they came from a chain */
    public final List<PhysicsChain> chains = new ArrayList<>();
    /** The constraint profiles' names, in the order the editor lists them */
    public final List<String> constraintProfiles = new ArrayList<>();

    public final List<String> physicalAnimationProfiles = new ArrayList<>();
    /** UE's: a dedicated server never loads it */
    @Configurable(
            name = "es.physics.asset.not_for_dedicated_server",
            tips = "es.physics.asset.not_for_dedicated_server.tips")
    public boolean notForDedicatedServer;
    /** UE's: what Simulate in the editor shows — the asset as a ragdoll (World, UE's default) or in a Rigid Body node */
    @Configurable(name = "es.physics.asset.solver_type", tips = "es.physics.asset.solver_type.tips")
    public PhysicsAssetSolverType solverType = PhysicsAssetSolverType.WORLD;

    @Nullable
    public PhysicsBody body(String bone) {
        for (PhysicsBody body : bodies) {
            if (body.bone.equals(bone)) {
                return body;
            }
        }
        return null;
    }

    @Nullable
    public PhysicsChain chain(String id) {
        for (PhysicsChain chain : chains) {
            if (chain.id.equals(id)) {
                return chain;
            }
        }
        return null;
    }

    /** The chain a body or joint came from, or null. */
    @Nullable
    public PhysicsChain chainOf(Provenance provenance) {
        String id = Provenance.chainId(provenance.source);
        return id == null ? null : chain(id);
    }

    public int bodyIndex(String bone) {
        for (int i = 0; i < bodies.size(); i++) {
            if (bodies.get(i).bone.equals(bone)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public PhysicsConstraint constraint(String name) {
        for (PhysicsConstraint constraint : constraints) {
            if (constraint.name.equals(name)) {
                return constraint;
            }
        }
        return null;
    }

    /** The constraint joining two bodies, either way round. */
    @Nullable
    public PhysicsConstraint constraintBetween(String boneA, String boneB) {
        for (PhysicsConstraint constraint : constraints) {
            if (constraint.joins(boneA, boneB)) {
                return constraint;
            }
        }
        return null;
    }

    @Nullable
    public CollisionGroup groupOf(String bone) {
        for (CollisionGroup group : collisionGroups) {
            if (group.bones.contains(bone)) {
                return group;
            }
        }
        return null;
    }

    @Nullable
    public BodyPairRule pairRule(String boneA, String boneB) {
        for (BodyPairRule rule : pairRules) {
            if (rule.is(boneA, boneB)) {
                return rule;
            }
        }
        return null;
    }

    /**
     * Whether two of its bodies collide under a constraint profile: never when a constraint joining them says so (UE's
     * {@code bDisableCollision}), then as their pair rule says, then as their group says, otherwise yes.
     */
    public boolean collides(String boneA, String boneB, @Nullable String constraintProfile) {
        return collidesUnder(boneA, boneB, constraint -> constraint.profile(constraintProfile));
    }

    /**
     * {@link #collidesUnder} for many pairs at once: the joints, rules and groups gathered once, so each pair is a few hash
     * lookups — not a pass over every joint and rule, which for every pair of a few hundred bodies is millions of each.
     * Answers for the asset as it is now.
     */
    public BiPredicate<String, String> collisionsUnder(Function<PhysicsConstraint, ConstraintProfile> running) {
        Set<Pair> held = new HashSet<>();
        for (PhysicsConstraint constraint : constraints) {
            if (running.apply(constraint).disableCollision) {
                held.add(Pair.of(constraint.childBone, constraint.parentBone));
            }
        }
        // the first that says, as one at a time asks
        Map<Pair, Boolean> rules = new HashMap<>();
        for (BodyPairRule rule : pairRules) {
            rules.putIfAbsent(Pair.of(rule.boneA(), rule.boneB()), rule.collide());
        }
        Map<String, CollisionGroup> groups = new HashMap<>();
        for (CollisionGroup group : collisionGroups) {
            for (String bone : group.bones) {
                groups.putIfAbsent(bone, group);
            }
        }
        return (boneA, boneB) -> {
            if (boneA.equals(boneB)) {
                return false;
            }
            Pair pair = Pair.of(boneA, boneB);
            if (held.contains(pair)) {
                return false;
            }
            Boolean rule = rules.get(pair);
            if (rule != null) {
                return rule;
            }
            CollisionGroup group = groups.get(boneA);
            return group == null || group != groups.get(boneB) || group.selfCollide;
        };
    }

    private record Pair(String a, String b) {
        static Pair of(String one, String other) {
            return one.compareTo(other) <= 0 ? new Pair(one, other) : new Pair(other, one);
        }
    }

    /** As above, each joint read under the settings {@code running} says it has — a running ragdoll's, profile by joint. */
    public boolean collidesUnder(String boneA, String boneB, Function<PhysicsConstraint, ConstraintProfile> running) {
        if (boneA.equals(boneB)) {
            return false;
        }
        for (PhysicsConstraint constraint : constraints) {
            if (constraint.joins(boneA, boneB) && running.apply(constraint).disableCollision) {
                return false;
            }
        }
        BodyPairRule rule = pairRule(boneA, boneB);
        if (rule != null) {
            return rule.collide();
        }
        CollisionGroup group = groupOf(boneA);
        if (group != null && group == groupOf(boneB)) {
            return group.selfCollide;
        }
        return true;
    }

    /** Says a pair's collision outright, replacing any rule it had. */
    public void setPairRule(String boneA, String boneB, boolean collide) {
        pairRules.removeIf(rule -> rule.is(boneA, boneB));
        pairRules.add(BodyPairRule.of(boneA, boneB, collide));
    }

    public PhysicsAsset set(PhysicsAsset o) {
        bodies.clear();
        o.bodies.forEach(body -> bodies.add(body.copy()));
        constraints.clear();
        o.constraints.forEach(constraint -> constraints.add(constraint.copy()));
        collisionGroups.clear();
        o.collisionGroups.forEach(group -> collisionGroups.add(group.copy()));
        pairRules.clear();
        pairRules.addAll(o.pairRules);
        chains.clear();
        o.chains.forEach(chain -> chains.add(chain.copy()));
        constraintProfiles.clear();
        constraintProfiles.addAll(o.constraintProfiles);
        physicalAnimationProfiles.clear();
        physicalAnimationProfiles.addAll(o.physicalAnimationProfiles);
        notForDedicatedServer = o.notForDedicatedServer;
        solverType = o.solverType;
        return this;
    }

    public PhysicsAsset copy() {
        return new PhysicsAsset().set(this);
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof PhysicsAsset o
                && bodies.equals(o.bodies)
                && constraints.equals(o.constraints)
                && collisionGroups.equals(o.collisionGroups)
                && pairRules.equals(o.pairRules)
                && chains.equals(o.chains)
                && constraintProfiles.equals(o.constraintProfiles)
                && physicalAnimationProfiles.equals(o.physicalAnimationProfiles)
                && notForDedicatedServer == o.notForDedicatedServer
                && solverType == o.solverType;
    }

    @Override
    public int hashCode() {
        return Objects.hash(bodies, constraints);
    }
}
