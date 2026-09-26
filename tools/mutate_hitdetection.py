"""Mutation check for hit detection (doc 32: the attack window, its ledger and its sources).

    python tools/mutate_hitdetection.py             # the JUnit table   (seconds each)
    python tools/mutate_hitdetection.py --gametest  # the GameTest table (one full run each, ~35 s)
    python tools/mutate_hitdetection.py --uitest    # es_sword          (one client each, ~90 s)
    python tools/mutate_hitdetection.py --parry     # es_parry          (one client each, ~80 s)

Same runner as tools/mutate_notify.py; only the tables are ours.

⚠️ What this does NOT claim to cover, so a green sweep is not read for more than it is:

  * **The inline shape's offset and rotation.** A window's Shape is a carried volume, and its offset
    and turn are composed onto the bone the same way a collider's are — and every fixture here authors
    both as zero, so the shape sits on the joint. Deleting the composition therefore changes nothing any
    test looks at. Covering it needs a fixture whose volume only reaches its target *because* of the
    offset, which is a second scene for one line; said here rather than left looking covered.
  * **The warnings.** ``ColliderAttackSource.explainAbsence`` and the "no collider on that channel"
    line are diagnostics: deleting them loses the only explanation an author would get, and no
    assertion anywhere reads a log. The states they explain are covered (the window hits nothing);
    the explanation is not.
  * **Concurrency.** ``HitEvents``'s listener list is copy-on-write because a single-player world is
    two threads producing hits at once. A sweep cannot fail that; it fails as a rare exception.
  * **``ColliderAttackSource``'s ``isInWorld`` guard.** Tried, survived, and removed rather than
    dressed up. Without it a blade whose joint has no pose is swung from whatever the collider last
    wrote — which for a volume that was never placed is the collision world's own origin, tens of
    blocks from anything a scene put down. So deleting the guard makes the window sweep a
    meaningless place, and a meaningless place is empty: no assertion can see it until the day
    something happens to be standing there, which is exactly the failure the guard is for. The
    state it guards *is* covered (``aColliderOnAJointTheServerDoesNotPoseIsNotSwung``: the window
    hits nothing); what is not covered is that the guard is what makes it so.
"""
import pathlib
import importlib.util
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

LEDGER = "src/main/java/com/lowdragmc/entitystudio/core/combat/HitLedger.java"
WINDOW = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackWindow.java"
HIT = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/Hit.java"
ACTIONS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActions.java"
ATTACKS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/Attacks.java"
COLLIDER = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java"
COLLISION_WINDOW = "src/main/java/com/lowdragmc/entitystudio/runtime/notify/CollisionWindowNotify.java"
GUARD = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/GuardExample.java"
WITHERED = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/WitheredExample.java"
WITHERED_INPUT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/WitheredInputExample.java"
NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCombatNodes.java"
SCRIPT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java"
SWORD = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/SwordCharacterExample.java"
LEVEL_QUERY = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/LevelSweepQuery.java"
NOTIFY = "src/main/java/com/lowdragmc/entitystudio/runtime/notify/AttackNotify.java"
SOURCE = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/ColliderAttackSource.java"
#: ⚠️ The damage source moved out of ``EsCombatNodes`` when the ability system became its second
#: caller (GAS M3b-1). Same text, its own file — the mutation is unchanged, only re-anchored.
ES_DAMAGE = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/EsDamage.java"
BONE_PLACEMENT = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/BonePlacement.java"
EXCLUSION = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackExclusion.java"
ABP = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java"
OUTLINE = "src/main/java/com/lowdragmc/entitystudio/core/collision/ShapeOutline.java"
INTERACTION = "src/main/java/com/lowdragmc/entitystudio/runtime/input/VanillaInteraction.java"
PERSPECTIVE = "src/main/java/com/lowdragmc/entitystudio/runtime/input/ViewPerspective.java"
RUNTIME = "src/main/java/com/lowdragmc/entitystudio/client/input/ESInputRuntime.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePlayer.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
POSE_SOURCE = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/PoseSourceComponent.java"

COMBAT = ["*HitLedgerTest*", "*AttackWindowTest*", "*AttackNotifyTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the ledger: the three counting rules ----
    ("*HitLedgerTest*",
     "a target already hit is admitted again, so one swing hits a body every tick it touches it",
     LEDGER,
     "        float last = lastHit.getFloat(target);\n"
     "        if (!Float.isNaN(last)) {\n"
     "            if (reHitSeconds <= 0f || now - last < reHitSeconds) {\n"
     "                return false;\n"
     "            }\n"
     "        }\n",
     ""),

    ("*HitLedgerTest*",
     "the re-hit interval has to be EXCEEDED rather than reached, so a whirlwind skips a beat",
     LEDGER,
     "            if (reHitSeconds <= 0f || now - last < reHitSeconds) {",
     "            if (reHitSeconds <= 0f || now - last <= reHitSeconds) {"),

    ("*HitLedgerTest*",
     "a re-hit does not restart the clock, so every later tick is a hit",
     LEDGER,
     "        lastHit.put(target, now);\n        hits++;",
     "        lastHit.putIfAbsent(target, now);\n        hits++;"),

    ("*HitLedgerTest*",
     "the cap is one hit too generous",
     LEDGER,
     "        if (maxHits > 0 && hits >= maxHits) {",
     "        if (maxHits > 0 && hits > maxHits) {"),

    ("*HitLedgerTest*",
     "window time runs backwards when a step is negative",
     LEDGER,
     "        now += Math.max(0f, seconds);",
     "        now += seconds;"),

    (["*HitLedgerTest*", "*AttackWindowTest*"],
     "a new window remembers who the last one hit",
     LEDGER,
     "    public void reset() {\n        lastHit.clear();",
     "    public void reset() {\n        if (false) lastHit.clear();"),

    # ---- the window: prime, sweep, sub-step, count ----
    ("*AttackWindowTest*",
     "the window does not prime, so a target already inside the blade is never hit",
     WINDOW,
     "        tracked.previous.set(current);\n"
     "        tracked.primed = true;\n"
     "        report(query.overlap(current.shape, current.x, current.y, current.z, current.rotation),\n"
     "                tracked, 0f, 1f);",
     "        tracked.previous.set(current);\n        tracked.primed = true;"),

    ("*AttackWindowTest*",
     "the tick sweeps from where the blade is to where the blade is",
     WINDOW,
     "            if (sweep) {\n                sweep(tracked);",
     "            if (sweep) {\n                tracked.previous.set(current);\n                sweep(tracked);"),

    ("*AttackWindowTest*",
     "a blade held still is swept through a segment of no length instead of overlapped",
     WINDOW,
     "        if (!moved(from, current)) {",
     "        if (false) {"),

    ("*AttackWindowTest*",
     "a turn is never sub-stepped, so a fast swing cuts the chord of its own arc",
     WINDOW,
     "        int steps = substeps(from.rotation, current.rotation);",
     "        int steps = 1;"),

    ("*AttackWindowTest*",
     "a sub-step's hit reports its fraction within the piece rather than along the tick",
     WINDOW,
     "                    tracked, k * width, width);",
     "                    tracked, 0f, 1f);"),

    ("*AttackWindowTest*",
     "the cap does not stop the remaining sources, only their hits",
     WINDOW,
     # ⚠️ The next line is part of the anchor on purpose: `if (capped()) { return; }` appears TWICE
     # in this file — once in the overlap pass and once in the sweep — and `replace(old, new, 1)`
     # would silently mutate whichever came first, so the label could not say which one it was about.
     # This one is the overlap pass. (Re-anchored 2026-09-25: a window closed from inside its own tick
     # stops there too, which is the same line.)
     "            if (closed || capped()) {\n                return;\n            }\n            if (!tracked.primed) {",
     "            if (closed) {\n                return;\n            }\n            if (!tracked.primed) {"),

    ("*AttackWindowTest*",
     "every hit calls itself the first on its target",
     WINDOW,
     "            boolean first = !ledger.hasHit(target);",
     "            boolean first = true;"),

    ("*AttackWindowTest*",
     "a source that came back sweeps from wherever it was before it vanished",
     WINDOW,
     "                tracked.primed = false;\n                continue;",
     "                continue;"),

    ("*AttackWindowTest*",
     "Sweep off still sweeps",
     WINDOW,
     "            if (sweep) {\n                sweep(tracked);",
     "            if (true) {\n                sweep(tracked);"),

    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): a hit carries the query's HitResult whole, so what it
    # says about the contact is read off that rather than copied field by field.
    ("*AttackWindowTest*",
     "a blocking contact is reported as an ordinary one",
     HIT,
     "        }\n        return result.blocking();\n    }",
     "        }\n        return false;\n    }"),

    ("*AttackWindowTest*",
     "the hit names the volume that swung rather than the one that was hit",
     HIT,
     "    public ColliderComponent targetPart() {\n        return result.volume();",
     "    public ColliderComponent targetPart() {\n        return source != null ? source : result.volume();"),

    ("*AttackWindowTest*",
     "a hit carries none of what its attack does",
     WINDOW,
     "            sink.onHit(new Hit(result, info, tracked.source.collider(), tracked.source.bone(),",
     "            sink.onHit(new Hit(result, new AttackInfo(info.attacker(), info.attackerTree(), info.name(),\n"
     "                    info.windowId(), info.montageInstanceId(), new AttackActions(), info.authority()),\n"
     "                    tracked.source.collider(), tracked.source.bone(),"),

    # ---- what the author wrote on the window ----
    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): the payload's string rows became Set By Caller rows, and
    # a window saved with a payload is migrated on load.
    ("*AttackNotifyTest*",
     "a payload row with no key is migrated anyway",
     NOTIFY,
     "            if (key == null || key.isNone()) {",
     "            if (key == null) {"),

    ("*AttackNotifyTest*",
     "an old payload's numbers are not migrated",
     NOTIFY,
     "                actions.setByCaller(key, Float.parseFloat(entry.getString(\"value\").trim()));",
     "                actions.setByCaller(key, 0f);"),

    ("*AttackNotifyTest*",
     "an old window's effect is not migrated",
     NOTIFY,
     "        if (!effect.isEmpty()) {\n            actions.effect(effect);\n        }",
     "        if (false) {\n            actions.effect(effect);\n        }"),

    ("*AttackNotifyTest*",
     "a window saved since carries its actions and the stale payload beside them is migrated over them",
     NOTIFY,
     "        if (tag.contains(\"actions\", Tag.TAG_COMPOUND)) {\n"
     "            actions.load(tag.getCompound(\"actions\"));\n"
     "        } else {\n"
     "            migratePayload(tag);\n"
     "        }",
     "        if (tag.contains(\"actions\", Tag.TAG_COMPOUND)) {\n"
     "            actions.load(tag.getCompound(\"actions\"));\n"
     "        }\n"
     "        migratePayload(tag);"),

    ("*AttackNotifyTest*",
     "a window saved in Colliders mode opens with no source at all",
     NOTIFY,
     "        if (volume.mode == null) {\n            volume.mode = SourceMode.VOLUMES;",
     "        if (false) {\n            volume.mode = SourceMode.VOLUMES;"),

    ("*AttackNotifyTest*",
     "a Set By Caller row is never found, so every number is the fallback",
     ACTIONS,
     "            if (row.tag == tag) {\n                return row.value;",
     "            if (row.tag == tag) {\n                return fallback;"),

    ("*AttackNotifyTest*",
     "an attack's tags are not saved",
     ACTIONS,
     "            tag.putString(\"attackTags\", attackTags.write());",
     "            ;"),

    ("*AttackNotifyTest*",
     "loading a window merges its actions into whatever was there",
     NOTIFY,
     "        actions = new AttackActions();\n        if (tag == null) {",
     "        if (tag == null) {"),

    ("*AttackNotifyTest*",
     "empty actions are written anyway, so every window saved carries them",
     NOTIFY,
     "        if (!saved.isEmpty()) {",
     "        if (true) {"),

    # ---- the Collision Window (doc 41 §11.1): borrowed for the window, given back at its end ----
    ("*CollisionWindowNotifyTest*",
     "a Collision Window forgets what it borrowed, so its end gives nothing back and the shield stays up",
     COLLISION_WINDOW,
     "            leases.add(volume.lease());",
     "            volume.lease();"),

    ("*CollisionWindowNotifyTest*",
     "a Collision Window's end keeps what it borrowed",
     COLLISION_WINDOW,
     "                lease.close();",
     "                ;"),

    ("*CollisionWindowNotifyTest*",
     "a Collision Window lights every volume of the prefab, whatever object it names",
     COLLISION_WINDOW,
     "        List<ColliderComponent> volumes = ColliderComponent.find(tree, under.name(), objectTypes());",
     "        List<ColliderComponent> volumes = ColliderComponent.find(tree, \"\", objectTypes());"),

    ("*CollisionWindowNotifyTest*",
     "a Collision Window ignores the object types it names",
     COLLISION_WINDOW,
     "        List<ColliderComponent> volumes = ColliderComponent.find(tree, under.name(), objectTypes());",
     "        List<ColliderComponent> volumes = ColliderComponent.find(tree, under.name(), List.of());"),

    ("*AttackNotifyTest*",
     "whether a blocked hit runs the actions is not saved",
     ACTIONS,
     "            tag.putBoolean(\"whenBlocked\", true);",
     "            ;"),

    ("*AttackNotifyTest*",
     "renaming a window to the name it already has reports a change",
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/RelabelableByName.java",
     "        if (next.equals(name())) {\n            return false;\n        }",
     "        if (false) {\n            return false;\n        }"),

    # ---- what the author reads and draws: the outline, the perspective, the cancel window ----

    ("*ShapeOutlineTest*",
     "a capsule is drawn with its rings at the ENDS, so every capsule looks a radius too short",
     OUTLINE,
     "                circle(lines, shape.radius, shape.halfHeight, 0, 2);\n"
     "                circle(lines, shape.radius, -shape.halfHeight, 0, 2);",
     "                circle(lines, shape.radius, shape.halfHeight + shape.radius, 0, 2);\n"
     "                circle(lines, shape.radius, -shape.halfHeight - shape.radius, 0, 2);"),

    ("*VanillaInteractionTest*",
     "a left click at a block is read as an attack on an entity, so the wrong half of the "
     "button is suppressed",
     INTERACTION,
     "        return hit == HitResult.Type.BLOCK ? BREAK_BLOCK : SWING_AT_NOTHING;",
     "        return hit == HitResult.Type.BLOCK ? ATTACK_ENTITY : SWING_AT_NOTHING;"),

    ("*VanillaInteractionTest*",
     "third person means only the camera behind the body, so the second press of F5 drops "
     "the character's controls",
     PERSPECTIVE,
     "        return this == THIRD_PERSON_BACK || this == THIRD_PERSON_FRONT;",
     "        return this == THIRD_PERSON_BACK;"),

    ("*ESInputRuntimeTest*",
     "a context filtered to a perspective is live in every perspective",
     RUNTIME,
     "            if (!context.liveIn(perspective)) {\n                continue;\n            }",
     "            if (false) {\n                continue;\n            }"),

    ("*ESInputRuntimeTest*",
     "a context suppresses vanilla in a perspective it is not live in",
     RUNTIME,
     "            if (!context.liveIn(perspective)) {\n                continue;\n            }\n"
     "            suppressed.addAll(context.suppressed());",
     "            suppressed.addAll(context.suppressed());\n"
     "            if (!context.liveIn(perspective)) {\n                continue;\n            }"),

    ("*MontagePlayerTest*",
     "the first play to leave a named window closes it for every other play as well",
     PLAYER,
     "                openWindows.compute(name, (key, count) -> count == null || count <= 1 ? null : count - 1);",
     "                openWindows.remove(name);"),

    ("*MontagePlayerTest*",
     "an instant Montage Notify opens a window nothing can ever close, so a name stays open for life",
     PLAYER,
     "            if (fire.phase() == NotifyPhase.BEGIN) {",
     "            if (begin) {"),

    # ---- the two contracts a gizmo and a pin promise, which nothing but a clamp keeps ----

    ("*AttackNotifyTest*",
     "the scale gizmo may drag a volume to nothing, so a swing sweeps a point",
     NOTIFY,
     "                shape.radius = EsShape.clampRadius((Math.abs(scale.x) + Math.abs(scale.z)) / 2f);",
     "                shape.radius = (Math.abs(scale.x) + Math.abs(scale.z)) / 2f;"),

    ("*RequestedMoveTest*",
     "the requested move is handed out unclamped, so W+D asks for 1.41 of a stick",
     MOVER,
     "        com.lowdragmc.entitystudio.core.movement.MovementUtils.clampIntent(pending.intent, dest);\n"
     "        return dest;",
     "        return dest.set(pending.intent);"),
]

# (label, path, old, new) — the ones that need real bodies in a real level
GAMETEST_MUTATIONS = [
    # ---- ⭐⭐⭐ the two defects doc 32's round found ----
    ("the server delivers its notifies BEFORE posing the tick, so every blade is a tick behind",
     ABP,
     "        advanceMontagesAlone(montageStep(deltaSeconds), true);",
     "        advanceMontagesAlone(montageStep(deltaSeconds));\n        evaluateServerPose();"),

    ("a rig's bones are only bound when something poses them, so a bone volume sits at the "
     "body's origin on a server that never poses",
     POSE_SOURCE,
     "    @Override\n    public void onEnable() {\n        bindBones();\n    }",
     "    @Override\n    public void onEnable() {\n    }"),

    # ---- the window against real volumes ----
    ("the blade is queried where it was last tick, not where the animation just put it",
     SOURCE,
     "        collider.syncNow();",
     "        ;"),

    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): which volumes an author means by a name is
    # ColliderComponent.find now, for the Attack Window and the Collision Window alike.
    ("every collider on the attacker swings, whatever channel it is on",
     COLLIDER,
     "            if (volume.isActive() && (types.isEmpty() || types.contains(volume.objectType()))) {",
     "            if (volume.isActive()) {"),

    ("the window swings the whole prefab, ignoring the object it was scoped under",
     COLLIDER,
     "        ESObject from = under == null || under.isEmpty() ? tree.root() : tree.root().findByName(under);",
     "        ESObject from = tree.root();"),

    # ---- what F3+B draws: the open window has to be findable, and only while it is open ----

    ("a window that has closed stays in the list, so the debug view draws a sword swinging for ever",
     NOTIFY,
     "            window.close();\n            OpenAttackWindows.closed(window);",
     "            window.close();\n            OpenAttackWindows.opened(window);"),

    ("a volume is drawn three blocks above where it was sampled, so the outline is not the volume",
     WINDOW,
     "                out.volume(at.shape, at.x, at.y, at.z, at.rotation);",
     "                out.volume(at.shape, at.x, at.y + 3.0, at.z, at.rotation);"),

    ("the swinger is not left out of its own swing",
     EXCLUSION,
     "        if (entity == attacker) {\n            return !hitSelf;\n        }",
     "        if (entity == attacker) {\n            return false;\n        }"),

    ("an overlap does not leave anybody out, so the window opens on the attacker's own body",
     LEVEL_QUERY,
     "        if (exclude != null) {\n            query.filter(entity -> !exclude.excludes(entity));\n        }",
     "        if (false) {\n            query.filter(entity -> !exclude.excludes(entity));\n        }"),

    # ⚠️ Re-anchored 2026-09-25 (collider review): the target is worked out in `targetOf`, which also
    # takes a vanilla part to the entity it belongs to.
    ("each volume of a body is its own target, so one swing hits a body once per part",
     WINDOW,
     "        return entity != null ? entity : result.volume();",
     "        return result.volume() != null ? result.volume() : entity;"),

    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): a window's Shape is a carried volume placed by
    # BonePlacement, in the world as any volume is.
    ("a shape on a bone the pose does not have falls back to the body",
     BONE_PLACEMENT,
     "                        + \"Never. The window cannot hit until it does.\", window, bone);\n        return false;",
     "                        + \"Never. The window cannot hit until it does.\", window, bone);\n"
     "        tree.hostToWorld(dest, partialTicks, originX, originY, originZ);\n        return true;"),

    # ⚠️ The precision half. Eleven million blocks out — where a game test's structures are — a float
    # holds a level position to about a block, so a volume smaller than a block cannot be placed from
    # one. Forgetting the origin here is silent near spawn and wrong everywhere a test runs.
    ("a shape on a bone is placed from the level's zero rather than from the body",
     BONE_PLACEMENT,
     "        if (bones.boneWorld(bone, dest, partialTicks, originX, originY, originZ)) {",
     "        if (bones.boneWorld(bone, dest, partialTicks, 0.0, 0.0, 0.0)) {"),

    ("a window's own shape is never taken out of the world, so a blade hangs in the air after the swing",
     WINDOW,
     "            owned.get(i).discard();",
     "            ;"),

    ("a window's own shape is never placed while it is open, so a shield never sees it",
     WINDOW,
     "            owned.get(i).updateTick(seconds);",
     "            ;"),

    # ---- ⭐⭐⭐ a blade does not cut through a wall (doc 41 §7.3) ----
    ("a wall between the attacker and the point struck stops nothing",
     WINDOW,
     "            if (lineOfSight && !seen(result)) {",
     "            if (false) {"),

    ("line of sight cannot be turned off",
     WINDOW,
     "            if (lineOfSight && !seen(result)) {",
     "            if (!seen(result)) {"),

    ("the sweep is cut at the first blocker by the backend's tree order again",
     WINDOW,
     "            if (sweep) {\n                sweep(tracked);",
     "            if (!sweep) {\n                sweep(tracked);"),

    # ---- plain Minecraft bodies: the targets almost every fight is against ----
    # ⚠️ Bodies are met by the one query now (doc 41 §5), so these three are anchored in the query
    # layer and the attack's use of it rather than in a second pass of their own.
    ("a body with no volume of ours cannot be hit at all",
     LEVEL_QUERY,
     "        query.byChannel(channel.isEmpty() ? CollisionChannels.ATTACK_ID : channel);",
     "        query.byChannel(channel.isEmpty() ? CollisionChannels.ATTACK_ID : channel).bodies(false);"),

    ("a body that declares hurt volumes is ALSO hit through its bounding box",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionQuery.java",
     "        if (preciseFirst && volumes && mode != Mode.OBJECT_TYPES && meetsAVolumeOf(entity)) {",
     "        if (false) {"),

    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): the part a hit names is the HitResult's, so the way a
    # plain body comes to look as though it had one is the hit naming the attacker's own volume.
    ("a plain body's hit is reported as though it had a part",
     HIT,
     "    public String targetPartName() {\n        return result.partName();",
     "    public String targetPartName() {\n"
     "        return result.volume() == null && source != null && source.owner() != null\n"
     "                ? source.owner().name() : result.partName();"),

    # ⚠️ Shrunk rather than grown, and the first version of this taught the lesson: growing the
    # per-entity box changes nothing, because the candidate list is already bounded by the swept box.
    # A mutation that cannot be observed is a mutation that says nothing about the tests.
    ("the attack volume's own size is ignored, so only its centre can touch a plain body",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/OverlapQuery.java",
     "                    || !Narrowphase.overlaps(shape, rotation, at.x, at.y, at.z, entity.getBoundingBox())) {",
     "                    || !Narrowphase.overlaps(EsShape.sphere(0.01f), rotation, at.x, at.y, at.z,\n"
     "                    entity.getBoundingBox())) {"),

    # ---- who is left out ----
    ("an ally is hit like anybody else",
     EXCLUSION,
     "        return !hitAllies && allied(attacker, entity);",
     "        return false;"),

    ("the window's Hit Allies switch decides nothing",
     EXCLUSION,
     "        return !hitAllies && allied(attacker, entity);",
     "        return allied(attacker, entity);"),

    # ---- the graph: On Hit, Apply Damage, and the pipeline without a notify ----
    # ⚠️ Re-anchored 2026-09-25 (doc 41 C4): the attacker rides the EsDamageSource, whatever its type.
    ("damage is dealt with nobody on it — no death message, no aggro, no statistic",
     ES_DAMAGE,
     "                .instigator(instigator).causer(causer == null ? instigator : causer)\n"
     "                .hit(hitInfo, direction == null ? travel(hitInfo, instigator) : direction)",
     "                .hit(hitInfo, direction == null ? travel(hitInfo, instigator) : direction)"),

    ("Apply Damage ignores the amount it was given and hurts by one",
     NODES,
     "                float raw = amount == null ? 0f : amount;",
     "                float raw = 1f;"),

    ("Apply Damage cannot find the hit's own target, so an unwired pin hurts nothing",
     NODES,
     "            if (victim == null && hit != null) {\n                victim = taken ? hit.attacker() : hit.target();\n            }",
     "            if (false) {\n                victim = taken ? hit.attacker() : hit.target();\n            }"),

    # ⚠️ Minecraft's own invulnerability window is ten ticks, which is longer than the gap between two
    # stages of a combo: without this the second and third swing of every chain in the game land on
    # nothing, and every other assertion in the suite stays green.
    ("Minecraft's invulnerability window swallows every hit after the first",
     NODES,
     "                if (Boolean.TRUE.equals(ctx.getInput(\"bypassCooldown\", Boolean.class, false))) {",
     "                if (false) {"),

    ("the knockback is not applied",
     NODES,
     "                    living.knockback(knockback, blame.getX() - victim.getX(), blame.getZ() - victim.getZ());",
     "                    living.knockback(0f, 0f, 0f);"),

    ("a script's own attack produces no hits anybody can answer",
     ATTACKS,
     "                into.add(hit);\n                to.onHit(hit);",
     "                into.add(hit);"),

    ("Attack Sweep and Attack Overlap are the same call",
     NODES,
     "        List<Hit> hits = swept\n"
     "                ? attack.sweep(new Vec3(fromX, fromY, fromZ), new Vec3(toX, toY, toZ))\n"
     "                : attack.overlap();",
     "        List<Hit> hits = attack.overlap();"),

    ("every On Hit entry hears every window, whatever its filter says",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/Body.java",
     "                        (window, hit) -> window.equals(hit.window()));",
     "                        (window, hit) -> true);"),

    # ⚠️ Re-anchored 2026-09-24 (doc 41 C2): a script hears its body's hits by subscribing on the
    # attacking entity, not by being found on the attacking tree.
    ("a hit reaches no script on the attacking body",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/HitEvents.java",
     "            attacker.hit.broadcast(hit);",
     "            attacker.hit.size();"),
]

# The example the author actually opens — asserted by es_sword, which swings at a pig and watches its
# health. One client run each (~90 s), so this table is short on purpose: what is in it is the four
# ways the example stops being a working example while every other suite stays green.
#
#     python tools/mutate_hitdetection.py --uitest
UITEST_MUTATIONS = [
    ("the blade carries no attack volume, so the character can swing at nothing",
     SWORD,
     "        addBladeVolume(root, upperBodyRoot, bladeJoint);",
     "        ;"),

    ("the server does not pose the montage, so the volume on the joint is never in the world",
     SWORD,
     "        graph.setServerPoseEvaluation(\n"
     "                com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);",
     "        ;"),

    ("the window carries no damage, so the formula falls back to attack power",
     SWORD,
     "                .setByCaller(CharacterExample.DAMAGE_TAG, damage)\n",
     ""),

    # ⚠️ The half that keeps every OLD listener working: an Attack Window is still a montage notify
    # window. The combo markers in es_sword are montage-notify listeners, so this is what says so.
    ("an Attack Window no longer announces itself to the montage's listeners",
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/AttackNotify.java",
     "        MontageNotify.broadcast(ctx, name, true);",
     "        ;"),
]


# doc 41 C3's gate as played — asserted by es_parry: a blow the guard's shield stops, the withered
# thrown back, the guard's counter landing, and the light chain landing a blow from every stage.
#
#     python tools/mutate_hitdetection.py --parry
PARRY_MUTATIONS = [
    ("the guard's stance never raises its shield, so every blow goes through",
     GUARD,
     "                new NotifyEvent[]{NotifyEvent.state(1, GUARD_EDGE, length - 2f * GUARD_EDGE, 0, shield)});",
     "                new NotifyEvent[0]);"),

    ("a blocked blow is never answered",
     GUARD,
     "        wire(model, side, \"authority\", counter, \"trigger\");",
     "        ;"),

    ("a blocked blow throws nothing back",
     WITHERED_INPUT,
     "        wire(model, side, \"authority\", recoil, \"trigger\");",
     "        ;"),

    ("the light chain's blows have no windows, so the chain hits nothing",
     WITHERED,
     "                    notifies.add(blowWindow(at + strike - stage.from(), damageRef, LIGHT_DAMAGE));",
     "                    ;"),

    ("the withered has nothing to swing",
     WITHERED,
     "        addWeaponVolume(root, weaponJoint);",
     "        ;"),
]


def run_parry(_entry=None):
    """One {@code es_parry} through the parallel runner; None when it passed (SURVIVED) — run_sword's shape."""
    import os
    import subprocess
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_parry",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_parry(only=None):
    table = _mod.select(PARRY_MUTATIONS, only, 0)
    if not table:
        print("no parry mutation label contains", repr(only))
        return
    fails = run_parry()
    if fails:
        print("ABORTED: es_parry does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_parry, lambda entry: entry)


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table
                    for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:",
              *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest(only=None):
    table = _mod.select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = _mod.run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_gametests(), lambda entry: entry)


def run_sword(_entry=None):
    """One {@code es_sword} through the parallel runner; None when it passed (SURVIVED).

    Through runParTest like every other uitest sweep in this project — the two runners disagree and
    the one the suite is verified with is the one a sweep has to use (see mutate_notify.run_uitest).
    """
    import os
    import subprocess
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_sword",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_sword()
    if fails:
        print("ABORTED: es_sword does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_sword, lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    elif "--parry" in sys.argv:
        main_parry(only)
    else:
        main(only)
