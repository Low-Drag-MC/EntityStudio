"""Mutation check for the collision layer (doc 28: body_shape's neighbours — colliders and queries).

    python tools/mutate_collision.py             # the JUnit table  (core/collision, seconds each)
    python tools/mutate_collision.py --gametest  # the GameTest table (one full run per entry, ~25 s)
    python tools/mutate_collision.py --mp        # the multi-process table (~90 s per entry)

Same runner as tools/mutate_notify.py; only the tables and the MP verdict-reading are ours.

⚠️ Two things this deliberately does NOT claim to cover, so that a later reader does not take the
green sweep for more than it is:

  * **The origin generation.** ``ColliderComponent.ensureVolume`` compares the collision world's
    origin generation and rebuilds when it moved. The origin only ever moves while the world holds
    no volumes (``CollisionWorld.anchorNear``), and a world with no volumes is one where every
    collider has already released its handle and will rebuild anyway — so there is no state a test
    can put the game in where deleting that comparison changes an answer. It is kept because the
    invariant it protects is one line away from being violated by a future change to anchorNear,
    not because it does something today.
  * **The thread guards.** ``CollisionWorld.onOurThread`` and the ``NATIVE`` lock exist to stop a
    native use-after-free, whose failure mode is the process disappearing rather than an assertion.
    Deleting one does not make a test red; it makes a test *crash*, sometimes.
"""
import importlib.util
import os
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

# (suites, label, path, old, new)
MUTATIONS = [
    ("*CollisionChannelsTest*",
     "bits are handed out in registration order instead of sorted id order",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionChannels.java",
     "        ids.sort(null);\n",
     ""),

    ("*CollisionChannelsTest*",
     "a new channel does not renumber the ones already registered",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionChannels.java",
     "        for (int i = 0; i < ids.size(); i++) {\n            BITS.put(ids.get(i), 1L << i);\n        }",
     "        BITS.put(id, 1L << (ids.size() - 1));"),

    ("*CollisionChannelsTest*",
     "an unregistered name answers with a bit instead of zero",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionChannels.java",
     "        return BITS.getOrDefault(id, 0L);",
     "        return BITS.getOrDefault(id, 1L);"),

    ("*ColliderShapeAndRuleTest*",
     "a box's bounding radius is its longest half-extent, not its diagonal",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/EsShape.java",
     "            case BOX -> halfExtents.length();",
     "            case BOX -> Math.max(halfExtents.x, Math.max(halfExtents.y, halfExtents.z));"),

    ("*ColliderShapeAndRuleTest*",
     "a capsule's bounding radius leaves out the caps",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/EsShape.java",
     "            case CAPSULE -> halfHeight + radius;",
     "            case CAPSULE -> halfHeight;"),

    ("*ColliderShapeAndRuleTest*",
     "copying a shape shares its half-extents vector",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/EsShape.java",
     "        dest.halfExtents.set(halfExtents).mul(scale);",
     "        dest.halfExtents = halfExtents;"),

    ("*ColliderShapeAndRuleTest*",
     "a rule splits on the FIRST equals sign, so a channel id loses its namespace",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ChannelRule.java",
     "        int split = text.lastIndexOf('=');",
     "        int split = text.indexOf('=');"),

    ("*ColliderShapeAndRuleTest*",
     "an unknown response name reads as IGNORE, so a row from a newer build goes invisible",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ChannelRule.java",
     "        return ChannelResponse.OVERLAP;\n    }\n\n    public ChannelRule copy()",
     "        return ChannelResponse.IGNORE;\n    }\n\n    public ChannelRule copy()"),

    ("*ColliderShapeAndRuleTest*",
     "a rule with no response at all reads as BLOCK",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ChannelRule.java",
     "            return new ChannelRule(text, ChannelResponse.OVERLAP);",
     "            return new ChannelRule(text, ChannelResponse.BLOCK);"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    # ---- the two defects this round fixed ----
    # ⚠️ Both re-anchored when doc 32's attack window moved the sink onto a reusable collector — the
    # rules did not change, only where they are written.
    ("the sink steers the cast again, so BLOCK is decided by tree order rather than distance",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionQueries.java",
     "            // ⚠️⚠️ NEVER stops the traversal, however blocking this one is — see upToTheFirstBlocker.\n"
     "            return false;\n",
     "            return blocks;\n"),

    ("nothing is truncated, so volumes behind a blocker stay in the answer",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionQueries.java",
     "        upToTheFirstBlocker(found);\n        return found;",
     "        return found;"),

    ("a thrown projectile's vanilla hit is measured to the target's FEET again",
     "src/main/java/com/lowdragmc/entitystudio/mixin/ProjectileUtilMixin.java",
     "        if (inflation < 0f) {\n"
     "            return startVec.distanceToSqr(vanilla.getLocation());   // already the clip point\n"
     "        }\n",
     "        if (true) {\n"
     "            return startVec.distanceToSqr(vanilla.getLocation());\n"
     "        }\n"),

    # ---- the rules that were already there ----
    ("the query filter is one-directional again, so a response table decides nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/Box3DBackend.java",
     "            queryFilter.SetCategoryBits(queryChannel);",
     "            queryFilter.SetCategoryBits(~0L);"),

    ("every volume is visible to vanilla's aiming, whatever its table says",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        return responseTo(CollisionChannels.VANILLA_HIT_ID) != ChannelResponse.IGNORE;",
     "        return true;"),

    ("vanilla's aiming is never refined, so a collider outside the body's box is unhittable",
     "src/main/java/com/lowdragmc/entitystudio/mixin/ProjectileUtilMixin.java",
     "        VanillaHits.Hit ours = VanillaHits.nearest(shooter, startVec, endVec, filter);\n"
     "        if (ours == null) {\n            return;\n        }",
     "        VanillaHits.Hit ours = null;\n        if (ours == null) {\n            return;\n        }"),

    ("a volume is placed from the level's zero rather than the collision world's origin",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        double ox = collisionWorld == null ? 0 : collisionWorld.originX();\n"
     "        double oy = collisionWorld == null ? 0 : collisionWorld.originY();\n"
     "        double oz = collisionWorld == null ? 0 : collisionWorld.originZ();",
     "        double ox = 0;\n        double oy = 0;\n        double oz = 0;"),

    ("a joint with no pose keeps its volume in the world, at the reference pose",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        if (owner.transform().isBoundToJoint() && !owner.transform().isDrivenByPose()) {\n"
     "            return false;   // a reference pose is a matrix, not a place\n        }",
     "        if (false) {\n            return false;\n        }"),

    ("a script's overlap asks against last tick's blade",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionNodes.java",
     "                volume.syncNow();",
     "                ;"),

    ("the filter is not rebuilt when the response table changes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "                && registeredChannel == wantChannel && registeredMask == wantMask && sameScale) {\n"
     "            return;\n        }\n        release();",
     "                ) {\n            return;\n        }\n        release();"),

    # ⚠️ The half that has no second gate: the volume is BUILT from its dimensions, so a scale that
    # changes after it was made has to rebuild it. Without this a collider on an object somebody
    # scaled keeps the size it was first seen at — which is what it did for a while, and what
    # `aScaledObjectScalesItsVolume` is for.
    ("a volume is not rebuilt when its object's scale changes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        boolean sameScale = registeredScale > 0f\n"
     "                && Math.abs(wantScale - registeredScale) <= registeredScale * 1.0E-3f;",
     "        boolean sameScale = registeredScale > 0f;"),

    ("a volume is built at the authored size whatever its object's scale",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        volume = world.add(scaledShape(wantScale), wantChannel, wantMask, this);",
     "        volume = world.add(shape, wantChannel, wantMask, this);"),

    ("an overlap reports a body once per volume it carries",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionQueries.java",
     "            if (entity != null && entity != except && !found.contains(entity)) {",
     "            if (entity != null && entity != except) {"),

    ("a part entity is left behind when its volume leaves the world",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        boolean wanted = exposePartEntity && isActive() && inWorld && host != null;",
     "        boolean wanted = exposePartEntity && isActive() && host != null;"),
]

# Mutations only the MULTI-PROCESS suite can judge: they are about a decision taken on one machine
# and re-checked on another, which neither JUnit nor a GameTest has. One full runMpTest each.
#
#     python tools/mutate_collision.py --mp
MP_MUTATIONS = [
    # ⚠️ Deleting this is invisible in single player, because there the client and the server are
    # the same process and the client's own pick already agreed. It is the entire reason
    # es_mp_collider_hit exists.
    ("the server's reach check knows nothing about colliders",
     "src/main/java/com/lowdragmc/entitystudio/mixin/ServerInteractReachMixin.java",
     "        return target != null && level != null\n"
     "                && VanillaHits.anyColliderWithinReach(self, target, padding);",
     "        return false;"),

    ("vanilla's aiming is never refined, so a thrown snowball passes through the volume",
     "src/main/java/com/lowdragmc/entitystudio/mixin/ProjectileUtilMixin.java",
     "        VanillaHits.Hit ours = VanillaHits.nearest(shooter, startVec, endVec, filter);\n"
     "        if (ours == null) {\n            return;\n        }",
     "        VanillaHits.Hit ours = null;\n        if (ours == null) {\n            return;\n        }"),

]

# ⚠️⚠️ **Two mutations that were written for the placement checks in es_mp_collider_projectile, tried,
# and removed** — recorded here rather than deleted, because the next person to look at those checks
# will have the same two ideas.
#
#   * `PrefabInstance.hostToWorld` measuring from somewhere else. It moves BOTH machines by the same
#     amount, because both run it — so the two sides go on agreeing while every volume in the game is
#     in the wrong place. That is not a hole in those checks; it is what they are: "the two sides
#     agree" and "the placement is right" are different claims, and the second is the GameTest
#     table's ("a volume is placed from the level's zero rather than the collision world's origin").
#   * `ColliderComponent.updateFrame` writing at the wrong partial tick, which would be a genuine
#     one-sided divergence — the server never frames. It survives because **an MP run is headless**:
#     nothing draws, so the frame pass never reaches a remote copy's colliders and the line is not
#     executed at all. Reaching it would need a rendering client, which the sweep will not open.
#
# So the placement checks are a net under a *future* one-sided change rather than something today's
# code can be made to fail. Kept, and said plainly, instead of being dressed up as coverage.


def run_mp(scenario):
    """One run of a collision multi-client scenario.

    ⚠️ No -q. The verdict is written through Gradle's lifecycle logger, which -q silences — and a
    runner that cannot see the verdict reads every run as a failure, which reads as "every mutation
    was killed".

    ⚠️ Both verdict spellings are accepted. LDLib2 used to print "n/n scenarios passed" and now
    prints "multi-process test: PASS (n/n scenarios, ...)"; the older sweep runner still looks for
    the first, so it aborts at its own baseline and has done since that message changed. Reading
    both is what stops this one going the same way at the next rename.

    Headless, as every MP run is: two real client windows are not something a sweep should open.

    ⚠️⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the ENVIRONMENT, not as a ``-P`` property. The client
    sub-builds do not inherit Gradle properties, so the flag has to arrive this way; without it FML's
    early window opens on a machine that has a display, and over SSH the run produces "reports from
    [server]" with no client half at all — which the verdict reader sees as a failure and reports as
    "the scenarios do not pass unmutated". Cost the first attempt at this sweep.
    """
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(_mod.launcher()
                          + ["runMpTest", "-PldMpTest=" + scenario, "-PldTestHeadless",
                             "--console=plain"],
                          capture_output=True, timeout=1800, env=environment,
                          **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    passed = "multi-process test: PASS" in text or "scenarios passed" in text
    if proc.returncode == 0 and passed and "0/1" not in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "scenarios passed" in line or "multi-process test" in line
             or "FAILED scenario" in line or "-> FAIL" in line or "FAIL " in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def run_mp_collision():
    """Both collision scenarios, in one run — they share a server start, which is most of the cost."""
    return run_mp("es_mp_collider_hit,es_mp_collider_projectile")


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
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


def main_mp(only=None):
    table = _mod.select(MP_MUTATIONS, only, 0)
    if not table:
        print("no MP mutation label contains", repr(only))
        return
    fails = run_mp_collision()
    if fails:
        print("ABORTED: the multi-process scenarios do not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_mp_collision(), lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--mp" in sys.argv:
        main_mp(only)
    else:
        main(only)
