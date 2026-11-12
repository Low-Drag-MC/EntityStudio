package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.physics.BodyPairRule;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.Mirror;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.ProfileEdits;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Symmetry</b> (doc 56 §17.14, 2e-3): a change made on one side made on the other in the same step — beyond UE, as
 * Blender's X-axis mirror — and UE's Mirror, made of the same pieces ({@link Mirror}). Only what changed goes over, part by
 * part: a mass typed on the left leaves the right's shapes its own. What a chain makes is the chain's: the chain across is
 * set the same and made again, and only what was edited by hand on its bodies goes over body by body. A change made on both
 * sides at once — both selected — is the author's on each.
 */
public final class Symmetry {

    private Symmetry() {}

    /**
     * An edit's source that makes both sides itself — Mirror: symmetry leaves it alone (followed, it would be mirrored back
     * onto where it came from). A new one for each, so two never run together into one undo step.
     */
    public static final class BothSides {}

    /**
     * What the other side was made from inside one edit or one drag — every frame of a drag measured from where it began, so
     * what the last frame made over must not be taken for the author's change.
     */
    public static final class Written {
        private final Set<String> bodies = new HashSet<>(),
                joints = new HashSet<>(),
                chains = new HashSet<>(),
                rules = new HashSet<>(),
                grouped = new HashSet<>();
    }

    /**
     * What {@link #mirror} made over; the bones it could not, on the middle or with nothing across them; and the chains that
     * are their own mirror image already (both sides, or the middle)
     */
    public record Report(Set<String> made, Set<String> alone, Set<String> both) {}

    // ------------------------------------------------------------------ following

    /** What changed from {@code before} to {@code asset} on one side, made on the other; chains made with {@code fits}. */
    public static void follow(
            PhysicsAsset before,
            PhysicsAsset asset,
            Mirror.Opposites opposites,
            Written written,
            @Nullable ChainGenerator.Fits fits) {
        followChains(before, asset, opposites, written, fits);
        followBodies(before, asset, opposites, written);
        followJoints(before, asset, opposites, written);
        followRules(before, asset, opposites, written);
        followGroups(before, asset, opposites, written);
    }

    private static void followChains(
            PhysicsAsset before,
            PhysicsAsset asset,
            Mirror.Opposites opposites,
            Written written,
            @Nullable ChainGenerator.Fits fits) {
        Set<String> ids = new LinkedHashSet<>();
        before.chains.forEach(chain -> ids.add(chain.id));
        asset.chains.forEach(chain -> ids.add(chain.id));
        boolean reach = false;
        List<PhysicsChain> remake = new ArrayList<>();
        for (String id : ids) {
            PhysicsChain was = before.chain(id), now = asset.chain(id);
            if (written.chains.contains(id) || Objects.equals(was, now)) {
                continue;
            }
            // the chain across is found by where this one started: a new start moves it, it does not make another
            List<String> wasAcross = was == null ? null : Mirror.across(was.roots, opposites);
            List<String> roots = now == null ? null : Mirror.across(now.roots, opposites);
            PhysicsChain other = wasAcross == null ? null : startingAt(asset, wasAcross, id);
            if (other == null && roots != null) {
                other = startingAt(asset, roots, id);
            }
            if (other != null && !written.chains.contains(other.id) && !Objects.equals(before.chain(other.id), other)) {
                continue;
            }
            if (now == null) {
                if (other != null) {
                    ChainGenerator.remove(asset, other, opposites.skeleton());
                    written.chains.add(other.id);
                    reach = true;
                }
                continue;
            }
            if (roots == null) {
                continue;
            }
            if (other == null) {
                other = new PhysicsChain();
                other.id = ChainGenerator.newId(asset);
                asset.chains.add(other);
            }
            boolean moved = setAcross(asset, now, other, roots, opposites);
            written.chains.add(other.id);
            if (moved) {
                reach = true;
            } else {
                remake.add(other);
            }
        }
        if (fits != null) {
            if (reach) {
                ChainGenerator.makeAll(asset, fits);
            } else {
                remake.forEach(chain -> ChainGenerator.make(asset, chain, fits));
            }
        }
        // what they made is theirs, not the author's to make over again body by body
        for (String id : written.chains) {
            String source = Provenance.chain(id);
            asset.bodies.forEach(body -> {
                if (source.equals(body.provenance.source)) {
                    written.bodies.add(body.bone);
                }
            });
            asset.constraints.forEach(joint -> {
                if (source.equals(joint.provenance.source)) {
                    written.joints.add(joint.childBone);
                }
            });
        }
    }

    /**
     * {@code into} set as {@code chain} across: its settings, preset and group, where it starts and what it leaves out (what
     * has nothing across left out of it), and its name the other side's when the name says one. True when which bones it
     * covers changed.
     */
    private static boolean setAcross(
            PhysicsAsset asset, PhysicsChain chain, PhysicsChain into, List<String> roots, Mirror.Opposites opposites) {
        List<String> excluded = new ArrayList<>();
        for (String bone : chain.excluded) {
            String other = opposites.of(bone);
            if (other != null) {
                excluded.add(other);
            }
        }
        boolean moved = !into.roots.equals(roots) || !into.excluded.equals(excluded) || !into.group.equals(chain.group);
        into.setSettings(chain);
        into.preset = chain.preset;
        into.group = chain.group;
        into.roots.clear();
        into.roots.addAll(roots);
        into.excluded.clear();
        into.excluded.addAll(excluded);
        String name = Mirror.mirrorName(chain.name);
        if (name != null && !name.equals(chain.name)) {
            into.name = name;
        } else if (into.name.isEmpty() || into.name.equals(new PhysicsChain().name)) {
            List<String> taken = new ArrayList<>();
            asset.chains.forEach(other -> taken.add(other.name));
            into.name = ProfileEdits.unique(taken, roots.getFirst());
        }
        return moved;
    }

    /** The chain (not {@code except}) starting at exactly {@code roots}. */
    @Nullable
    private static PhysicsChain startingAt(PhysicsAsset asset, List<String> roots, String except) {
        Set<String> wanted = new HashSet<>(roots);
        for (PhysicsChain chain : asset.chains) {
            if (!chain.id.equals(except) && new HashSet<>(chain.roots).equals(wanted)) {
                return chain;
            }
        }
        return null;
    }

    private static void followBodies(
            PhysicsAsset before, PhysicsAsset asset, Mirror.Opposites opposites, Written written) {
        Set<String> bones = new LinkedHashSet<>();
        before.bodies.forEach(body -> bones.add(body.bone));
        asset.bodies.forEach(body -> bones.add(body.bone));
        for (String bone : bones) {
            PhysicsBody was = before.body(bone), now = asset.body(bone);
            if (written.bodies.contains(bone)) {
                continue;
            }
            EnumSet<Mirror.BodyPart> parts = authors(was, now);
            String other = opposites.of(bone);
            if (parts.isEmpty()
                    || other == null
                    || other.equals(bone)
                    || !written.bodies.contains(other)
                            && !authors(before.body(other), asset.body(other)).isEmpty()) {
                continue;
            }
            PhysicsBody there = asset.body(other);
            if (now == null) {
                if (there != null && !chainMade(there.provenance)) {
                    PhysicsAssetEdits.deleteBody(asset, opposites.skeleton(), other);
                    written.bodies.add(other);
                }
                continue;
            }
            if (there == null) {
                there = PhysicsAssetEdits.bodyFor(asset, other, false);
                parts = EnumSet.allOf(Mirror.BodyPart.class);
                // in the group its original is in: made where none is, it would collide with all of that group
                String group = groupName(asset, bone);
                if (group != null) {
                    PhysicsAssetEdits.moveToGroup(asset, List.of(other), group);
                    written.grouped.add(other);
                }
            }
            for (Mirror.BodyPart part : parts) {
                Mirror.across(part, now, there, opposites);
            }
            written.bodies.add(other);
        }
    }

    /**
     * The parts of a body the author changed: all of one made or taken out by hand; of one a chain or the generator made,
     * only what was edited by hand — their own making is theirs (a chain across makes its own; Generate All makes both
     * sides, and would otherwise copy over a side kept as the author's).
     */
    private static EnumSet<Mirror.BodyPart> authors(@Nullable PhysicsBody was, @Nullable PhysicsBody now) {
        if (Objects.equals(was, now)) {
            return EnumSet.noneOf(Mirror.BodyPart.class);
        }
        // made by a chain or the generator is theirs; taken out by a chain is the chain's — by hand is the author's
        if (was == null ? now.provenance.isGenerated() : now == null && chainMade(was.provenance)) {
            return EnumSet.noneOf(Mirror.BodyPart.class);
        }
        if (was == null || now == null) {
            return EnumSet.allOf(Mirror.BodyPart.class);
        }
        EnumSet<Mirror.BodyPart> parts = Mirror.changed(was, now);
        Provenance hand = now.provenance;
        if (chainMade(hand)) {
            parts.removeIf(part -> switch (part) {
                case SHAPES -> !hand.isOverridden(Provenance.SHAPES);
                case TYPE -> !hand.isOverridden(Provenance.TYPE);
                case MASS -> !hand.isOverridden(Provenance.MASS);
                case DAMPING -> !hand.isOverridden(Provenance.DAMPING);
                case GRAVITY -> !hand.isOverridden(Provenance.GRAVITY);
                case OTHER -> false;
            });
        } else if (hand.isGenerated() && !hand.isOverridden(Provenance.SHAPES)) {
            parts.remove(Mirror.BodyPart.SHAPES);
        }
        return parts;
    }

    private static void followJoints(
            PhysicsAsset before, PhysicsAsset asset, Mirror.Opposites opposites, Written written) {
        Map<String, PhysicsConstraint> wasByChild = byChild(before), nowByChild = byChild(asset);
        Set<String> children = new LinkedHashSet<>(wasByChild.keySet());
        children.addAll(nowByChild.keySet());
        for (String child : children) {
            PhysicsConstraint was = wasByChild.get(child), now = nowByChild.get(child);
            if (written.joints.contains(child)) {
                continue;
            }
            EnumSet<Mirror.JointPart> parts = authors(was, now);
            String other = opposites.of(child);
            if (parts.isEmpty()
                    || other == null
                    || other.equals(child)
                    || !written.joints.contains(other)
                            && !authors(wasByChild.get(other), nowByChild.get(other))
                                    .isEmpty()) {
                continue;
            }
            PhysicsConstraint there = Mirror.jointOf(asset, other);
            if (now == null) {
                if (there != null && !chainMade(there.provenance)) {
                    asset.constraints.remove(there);
                    written.joints.add(other);
                }
                continue;
            }
            boolean fresh = there == null;
            if (fresh) {
                if (asset.body(other) == null) {
                    continue;
                }
                there = new PhysicsConstraint(other, now.parentBone);
                there.name =
                        freeJointName(asset, Mirror.mirrorName(now.name) != null ? Mirror.mirrorName(now.name) : other);
                asset.constraints.add(there);
                parts = EnumSet.allOf(Mirror.JointPart.class);
            }
            // the way round the two were written to each other — asked of the frames before the change: a joint turned
            // a
            // quarter (Q) would leave it a toss — and its settings written that way again with its frames
            boolean turned = Mirror.turned(was != null ? was : now, fresh ? null : there, opposites);
            if (parts.contains(Mirror.JointPart.FRAMES)) {
                there.parentBone = parentAcross(asset, opposites, now.parentBone, other);
                if (!chainMade(now.provenance)) {
                    parts.add(Mirror.JointPart.SETTINGS);
                }
            }
            for (Mirror.JointPart part : parts) {
                Mirror.across(part, now, there, opposites, turned);
            }
            written.joints.add(other);
        }
    }

    /** Each joint by the bone it ends at — the first, as {@link Mirror#jointOf} finds it. */
    private static Map<String, PhysicsConstraint> byChild(PhysicsAsset asset) {
        Map<String, PhysicsConstraint> joints = new HashMap<>();
        asset.constraints.forEach(joint -> joints.putIfAbsent(joint.childBone, joint));
        return joints;
    }

    /**
     * The parts of a joint the author changed: of one a chain made, what it leaves to the author or was edited by hand; one
     * a chain or the generator made, or a chain took out, theirs.
     */
    private static EnumSet<Mirror.JointPart> authors(@Nullable PhysicsConstraint was, @Nullable PhysicsConstraint now) {
        if (Objects.equals(was, now)) {
            return EnumSet.noneOf(Mirror.JointPart.class);
        }
        if (was == null ? now.provenance.isGenerated() : now == null && chainMade(was.provenance)) {
            return EnumSet.noneOf(Mirror.JointPart.class);
        }
        if (was == null || now == null) {
            return EnumSet.allOf(Mirror.JointPart.class);
        }
        EnumSet<Mirror.JointPart> parts = Mirror.changed(was, now);
        if (chainMade(now.provenance)) {
            Provenance hand = now.provenance;
            if (!hand.isOverridden(Provenance.FRAMES) && was.parentBone.equals(now.parentBone)) {
                parts.remove(Mirror.JointPart.FRAMES);
            }
            boolean angles = hand.isOverridden(Provenance.TWIST)
                    || hand.isOverridden(Provenance.SWING1)
                    || hand.isOverridden(Provenance.SWING2)
                    || hand.isOverridden(Provenance.DRIVE);
            if (!angles && onlyChainsSettings(was, now)) {
                parts.remove(Mirror.JointPart.SETTINGS);
            }
        }
        return parts;
    }

    /** Whether all that changed of a joint's settings is what a chain sets: its angles, its pull back and its collision. */
    private static boolean onlyChainsSettings(PhysicsConstraint was, PhysicsConstraint now) {
        ConstraintProfile probe = was.profile.copy();
        ConstraintProfile made = now.profile;
        probe.twistMotion = made.twistMotion;
        probe.lowerTwistLimit = made.lowerTwistLimit;
        probe.upperTwistLimit = made.upperTwistLimit;
        probe.swing1Motion = made.swing1Motion;
        probe.swing1Limit = made.swing1Limit;
        probe.swing2Motion = made.swing2Motion;
        probe.swing2Limit = made.swing2Limit;
        probe.angularDriveMode = made.angularDriveMode;
        probe.slerpDrive.set(made.slerpDrive);
        probe.disableCollision = made.disableCollision;
        return probe.equals(made) && was.profiles.equals(now.profiles);
    }

    /** The body a joint made over hangs from: the one across from the original's, or what there is above its own bone. */
    private static String parentAcross(PhysicsAsset asset, Mirror.Opposites opposites, String parent, String child) {
        String across = opposites.of(parent);
        if (across != null && asset.body(across) != null) {
            return across;
        }
        String above = PhysicsAssetEdits.bodyAbove(asset, opposites.skeleton(), child);
        return above != null ? above : parent;
    }

    private static String freeJointName(PhysicsAsset asset, String name) {
        if (asset.constraint(name) == null) {
            return name;
        }
        for (int n = 1; ; n++) {
            if (asset.constraint(name + "_" + n) == null) {
                return name + "_" + n;
            }
        }
    }

    private static void followRules(
            PhysicsAsset before, PhysicsAsset asset, Mirror.Opposites opposites, Written written) {
        Map<String, Boolean> was = rules(before), now = rules(asset);
        // a chain writes its own, and its across writes theirs
        Set<String> chains = new HashSet<>();
        before.chains.forEach(chain -> chains.addAll(chain.rules));
        asset.chains.forEach(chain -> chains.addAll(chain.rules));
        Set<String> keys = new LinkedHashSet<>(was.keySet());
        keys.addAll(now.keySet());
        for (String key : keys) {
            if (written.rules.contains(key) || chains.contains(key) || Objects.equals(was.get(key), now.get(key))) {
                continue;
            }
            String[] bones = key.split("\\|", 2);
            String a = opposites.of(bones[0]), b = opposites.of(bones[1]);
            if (a == null || b == null) {
                continue;
            }
            String across = pair(a, b);
            if (across.equals(key)
                    || !written.rules.contains(across) && !Objects.equals(was.get(across), now.get(across))) {
                continue;
            }
            Boolean collide = now.get(key);
            if (collide == null) {
                asset.pairRules.removeIf(rule -> rule.is(a, b));
            } else {
                asset.setPairRule(a, b, collide);
            }
            written.rules.add(across);
        }
    }

    private static Map<String, Boolean> rules(PhysicsAsset asset) {
        Map<String, Boolean> rules = new HashMap<>();
        for (BodyPairRule rule : asset.pairRules) {
            rules.putIfAbsent(pair(rule.boneA(), rule.boneB()), rule.collide());
        }
        return rules;
    }

    private static String pair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    private static void followGroups(
            PhysicsAsset before, PhysicsAsset asset, Mirror.Opposites opposites, Written written) {
        Map<String, String> wasIn = groups(before), nowIn = groups(asset);
        for (PhysicsBody body : List.copyOf(asset.bodies)) {
            String bone = body.bone;
            String now = nowIn.get(bone);
            // a chain keeps its bodies in its own group
            if (written.grouped.contains(bone)
                    || Objects.equals(wasIn.get(bone), now)
                    || before.body(bone) == null
                    || chainMade(body.provenance)) {
                continue;
            }
            String other = opposites.of(bone);
            PhysicsBody there = other == null ? null : asset.body(other);
            if (there == null
                    || other.equals(bone)
                    || chainMade(there.provenance)
                    || !written.grouped.contains(other) && !Objects.equals(wasIn.get(other), nowIn.get(other))) {
                continue;
            }
            PhysicsAssetEdits.moveToGroup(asset, List.of(other), now);
            nowIn.put(other, now);
            written.grouped.add(other);
        }
    }

    /** The group each bone is in, by name: the first that has it, as {@link PhysicsAsset#groupOf} finds it. */
    private static Map<String, String> groups(PhysicsAsset asset) {
        Map<String, String> in = new HashMap<>();
        for (CollisionGroup group : asset.collisionGroups) {
            group.bones.forEach(bone -> in.putIfAbsent(bone, group.name));
        }
        return in;
    }

    @Nullable
    private static String groupName(PhysicsAsset asset, String bone) {
        CollisionGroup group = asset.groupOf(bone);
        return group == null ? null : group.name;
    }

    private static boolean chainMade(Provenance provenance) {
        return Provenance.chainId(provenance.source) != null;
    }

    // ------------------------------------------------------------------ UE's Mirror

    /**
     * UE's Mirror: the selected bodies and joints made over on the other side, whole — a body or joint made there where there
     * is none, its collision pairs and group with it (UE mirrors the pairs a body collides with). What a chain made is made
     * over as the chain: the chain across set the same and made with {@code fits}, then what was edited by hand on its
     * bodies and joints. One step for the caller to undo.
     *
     * @param joints the selected joints, by the bone they end at
     */
    public static Report mirror(
            PhysicsAsset asset,
            Mirror.Opposites opposites,
            Collection<String> bodies,
            Collection<String> joints,
            @Nullable ChainGenerator.Fits fits) {
        Set<String> made = new LinkedHashSet<>(), alone = new LinkedHashSet<>(), both = new LinkedHashSet<>();
        Set<String> chainIds = new LinkedHashSet<>(),
                loose = new LinkedHashSet<>(),
                looseJoints = new LinkedHashSet<>();
        for (String bone : bodies) {
            PhysicsBody body = asset.body(bone);
            String chain = body == null ? null : Provenance.chainId(body.provenance.source);
            if (chain != null && asset.chain(chain) != null) {
                chainIds.add(chain);
            } else if (body != null) {
                loose.add(bone);
            }
        }
        for (String child : joints) {
            PhysicsConstraint joint = Mirror.jointOf(asset, child);
            String chain = joint == null ? null : Provenance.chainId(joint.provenance.source);
            if (chain != null && asset.chain(chain) != null) {
                chainIds.add(chain);
            } else if (joint != null && !loose.contains(child)) {
                looseJoints.add(child);
            }
        }

        // the chains first: their bodies are theirs to make
        Map<PhysicsChain, PhysicsChain> chains = new HashMap<>();
        for (String id : chainIds) {
            PhysicsChain chain = asset.chain(id);
            List<String> roots = Mirror.across(chain.roots, opposites);
            if (roots == null) {
                if (Mirror.ownMirror(chain.roots, opposites)) {
                    both.add(chain.name);
                } else {
                    alone.addAll(chain.roots);
                }
                continue;
            }
            PhysicsChain other = startingAt(asset, roots, id);
            if (other == null) {
                other = new PhysicsChain();
                other.id = ChainGenerator.newId(asset);
                asset.chains.add(other);
            }
            setAcross(asset, chain, other, roots, opposites);
            chains.put(chain, other);
            made.addAll(roots);
        }
        if (!chains.isEmpty() && fits != null) {
            ChainGenerator.makeAll(asset, fits);
            chains.forEach((chain, other) -> handEditsAcross(asset, chain, other, opposites));
        }

        for (String bone : loose) {
            String other = opposites.of(bone);
            if (other == null || other.equals(bone)) {
                alone.add(bone);
                continue;
            }
            PhysicsBody from = asset.body(bone);
            PhysicsBody there = PhysicsAssetEdits.bodyFor(asset, other, false);
            for (Mirror.BodyPart part : Mirror.BodyPart.values()) {
                Mirror.across(part, from, there, opposites);
            }
            pairsAndGroupAcross(asset, bone, other, opposites);
            made.add(other);
            looseJoints.add(bone);
        }
        for (String child : looseJoints) {
            PhysicsConstraint from = Mirror.jointOf(asset, child);
            String other = opposites.of(child);
            if (from == null) {
                continue;
            }
            if (other == null || other.equals(child) || asset.body(other) == null) {
                alone.add(child);
                continue;
            }
            PhysicsConstraint there = Mirror.jointOf(asset, other);
            boolean turned = Mirror.turned(from, there, opposites);
            if (there == null) {
                there = new PhysicsConstraint(other, from.parentBone);
                String name = Mirror.mirrorName(from.name);
                there.name = freeJointName(asset, name != null ? name : other);
                asset.constraints.add(there);
            }
            there.parentBone = parentAcross(asset, opposites, from.parentBone, other);
            for (Mirror.JointPart part : Mirror.JointPart.values()) {
                Mirror.across(part, from, there, opposites, turned);
            }
            made.add(other);
        }
        return new Report(made, alone, both);
    }

    /** What was edited by hand on a chain's bodies and joints, made over onto the chain across's — as edited by hand there. */
    private static void handEditsAcross(
            PhysicsAsset asset, PhysicsChain chain, PhysicsChain other, Mirror.Opposites opposites) {
        String source = Provenance.chain(chain.id), otherSource = Provenance.chain(other.id);
        for (PhysicsBody body : List.copyOf(asset.bodies)) {
            String bone = opposites.of(body.bone);
            PhysicsBody there = bone == null ? null : asset.body(bone);
            if (!source.equals(body.provenance.source)
                    || there == null
                    || !otherSource.equals(there.provenance.source)) {
                continue;
            }
            Provenance hand = body.provenance;
            for (Mirror.BodyPart part : Mirror.BodyPart.values()) {
                boolean edited =
                        switch (part) {
                            case SHAPES -> hand.isOverridden(Provenance.SHAPES);
                            case TYPE -> hand.isOverridden(Provenance.TYPE);
                            case MASS -> hand.isOverridden(Provenance.MASS);
                            case DAMPING -> hand.isOverridden(Provenance.DAMPING);
                            case GRAVITY -> hand.isOverridden(Provenance.GRAVITY);
                            case OTHER -> false;
                        };
                if (edited) {
                    Mirror.across(part, body, there, opposites);
                }
            }
        }
        for (PhysicsConstraint joint : List.copyOf(asset.constraints)) {
            String bone = opposites.of(joint.childBone);
            PhysicsConstraint there = bone == null ? null : Mirror.jointOf(asset, bone);
            if (!source.equals(joint.provenance.source)
                    || there == null
                    || !otherSource.equals(there.provenance.source)) {
                continue;
            }
            Provenance hand = joint.provenance;
            boolean turned = Mirror.turned(joint, there, opposites);
            if (hand.isOverridden(Provenance.FRAMES)) {
                Mirror.across(Mirror.JointPart.FRAMES, joint, there, opposites, turned);
            }
            if (hand.isOverridden(Provenance.TWIST)
                    || hand.isOverridden(Provenance.SWING1)
                    || hand.isOverridden(Provenance.SWING2)
                    || hand.isOverridden(Provenance.DRIVE)) {
                Mirror.across(Mirror.JointPart.SETTINGS, joint, there, opposites, turned);
            }
        }
    }

    /** UE's: the pairs {@code bone} has a rule for, the same across (a pair with one on the middle across it too); its group. */
    private static void pairsAndGroupAcross(PhysicsAsset asset, String bone, String other, Mirror.Opposites opposites) {
        for (BodyPairRule rule : List.copyOf(asset.pairRules)) {
            String partner =
                    rule.boneA().equals(bone) ? rule.boneB() : rule.boneB().equals(bone) ? rule.boneA() : null;
            String across = partner == null ? null : opposites.of(partner);
            if (across != null && asset.body(across) != null) {
                asset.setPairRule(other, across, rule.collide());
            }
        }
        String group = groupName(asset, bone);
        if (group != null) {
            PhysicsAssetEdits.moveToGroup(asset, List.of(other), group);
        }
    }
}
