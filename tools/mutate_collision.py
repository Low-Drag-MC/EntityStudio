"""Mutation check for the collision layer (doc 28: body_shape's neighbours — colliders and queries).

    python tools/mutate_collision.py             # the JUnit table  (core/collision, seconds each)
    python tools/mutate_collision.py --gametest  # the GameTest table (one full run per entry, ~25 s)
    python tools/mutate_collision.py --mp        # the multi-process table (~90 s per entry)
    python tools/mutate_collision.py --uitest    # the scenario table (one client each, ~60 s)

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

#: doc 41 — the query layer.
QUERY = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionQuery.java"
TRACE = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/TraceQuery.java"
COLLISION = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/Collision.java"
BODY = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/Body.java"
#: doc 41 §3.6 — project collision settings.
CHANNELS = "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionChannels.java"
SETTINGS = "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionSettings.java"
TABLES = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionSettingsTables.java"
SETTINGS_DOC = "src/main/java/com/lowdragmc/entitystudio/gui/editor/collision/CollisionSettingsDocument.java"
COLLIDER = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java"
#: doc 41 §13.3 — debug drawing.
DEBUG_DRAW = "src/main/java/com/lowdragmc/entitystudio/runtime/debug/DebugDraw.java"
COLLISION_DEBUG = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionDebug.java"
DEBUG_RENDERER = "src/main/java/com/lowdragmc/entitystudio/client/render/DebugDrawRenderer.java"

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
     "                    : new Channel(each, old.kind, old.defaultResponse, 1L << i, old.source));",
     "                    : old);"),

    ("*CollisionChannelsTest*",
     "an unregistered name answers with a bit instead of zero",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionChannels.java",
     "        return channel == null ? 0L : channel.bit;",
     "        return channel == null ? 1L : channel.bit;"),

    # ---- doc 41: response tables and presets ----
    ("*ResponseTableTest*",
     "a table's fallback is skipped, so 'every channel' leaves a later channel at its own default",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ResponseTable.java",
     "        return fallback != null ? fallback : CollisionChannels.defaultResponse(id);",
     "        return CollisionChannels.defaultResponse(id);"),

    ("*ResponseTableTest*",
     "a table's masks outlive a renumbering, so it filters on another channel's bit",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ResponseTable.java",
     "        if (cached != null && cached.version == version) {",
     "        if (cached != null) {"),

    ("*ResponseTableTest*",
     "an overlap lands in the block mask, so a cape stops an arrow",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ResponseTable.java",
     "            if (response == ChannelResponse.BLOCK) {\n                block |= bit;",
     "            if (response != ChannelResponse.IGNORE) {\n                block |= bit;"),

    (["*ResponseTableTest*", "*CollisionProfilesTest*"],
     "two sides agree on the stronger answer, so a trigger blocks a sword",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ChannelResponse.java",
     "        return a.ordinal() <= b.ordinal() ? a : b;",
     "        return a.ordinal() >= b.ordinal() ? a : b;"),

    ("*CollisionProfilesTest*",
     "the first registration of a preset wins, so a settings table cannot override Java's",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionProfiles.java",
     "        return entries == null || entries.isEmpty() ? null : entries.get(entries.size() - 1).profile;",
     "        return entries == null || entries.isEmpty() ? null : entries.get(0).profile;"),

    ("*CollisionProfilesTest*",
     "removing a table leaves what it registered in effect",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionProfiles.java",
     "            kept.removeIf(entry -> entry.source.equals(source));",
     "            kept.removeIf(entry -> false);"),

    ("*CollisionProfilesTest*",
     "Custom can be registered as a preset, so a volume named Custom follows somebody's table",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionProfiles.java",
     "        if (profile.id().isEmpty() || CUSTOM.equals(profile.id())) {",
     "        if (profile.id().isEmpty()) {"),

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

    # ---- doc 41 §3.6: collision settings tables ----
    ("*CollisionSettingsTablesTest*",
     "a table read again keeps the profile it dropped",
     SETTINGS,
     "        if (replacing) {\n            CollisionProfiles.retainSource(source, ids, profileNames);\n        }",
     "        if (false) {\n            CollisionProfiles.retainSource(source, ids, profileNames);\n        }"),
    ("*CollisionSettingsTablesTest*",
     "a table read again keeps the channel redirect it dropped",
     SETTINGS,
     "        if (replacing) {\n            CollisionChannels.retainRedirects(source, channelNames);\n        }",
     "        if (false) {\n            CollisionChannels.retainRedirects(source, channelNames);\n        }"),
    ("*CollisionSettingsTablesTest*",
     "taking a source back leaves its profile redirects, so a dropped rename still redirects",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionProfiles.java",
     "                kept.removeIf(redirection -> redirection.source.equals(source));",
     "                kept.size();"),
    ("*CollisionSettingsTablesTest*",
     "the Java table lists every redirect in effect, a table's included",
     SETTINGS,
     "                redirects(CollisionProfiles.javaRedirects()));",
     "                redirects(CollisionProfiles.redirects()));"),
    ("*CollisionSettingsTablesTest*",
     "adding replaces, so the editor saving one table takes another's profiles away",
     SETTINGS,
     "    public void addTo(String source) {\n        declare(source, false);",
     "    public void addTo(String source) {\n        declare(source, true);"),
    ("*CollisionSettingsTablesTest*",
     "a table's channels are never claimed, so the profile blocking one resolves to nothing",
     SETTINGS,
     "            CollisionChannels.register(channel.id(), channel.kind(), channel.defaultResponse(), source);",
     "            CollisionChannels.channel(channel.id());"),
    ("*CollisionSettingsTablesTest*",
     "a table may re-declare a channel Java claimed, so a project turns es:attack into a trace",
     CHANNELS,
     "            if (!JAVA.equals(existing.source) && !JAVA.equals(source)",
     "            if (!JAVA.equals(source)"),
    ("*CollisionSettingsTablesTest*",
     "a table's channel keeps its first default, so an edited default waits for a restart",
     CHANNELS,
     "                    && (existing.kind != kind || existing.defaultResponse != defaultResponse)) {",
     "                    && false) {"),
    ("*CollisionSettingsTablesTest*",
     "a moved default does not bump the version, so a cached mask keeps the old one",
     CHANNELS,
     "                snapshot = new Snapshot(Map.copyOf(byId), now.ids, now.redirects, now.version + 1);",
     "                snapshot = new Snapshot(Map.copyOf(byId), now.ids, now.redirects, now.version);"),
    ("*CollisionSettingsTablesTest*",
     "a table deleted from disk keeps its profiles through every later read",
     TABLES,
     "                CollisionProfiles.removeSource(gone);",
     "                CollisionProfiles.get(gone);"),
    ("*CollisionSettingsTablesTest*",
     "tables are read in reverse path order, so which of two wins depends on the walk",
     TABLES,
     "        TreeMap<String, File> byPath = new TreeMap<>();",
     "        TreeMap<String, File> byPath = new TreeMap<>(java.util.Comparator.reverseOrder());"),
    ("*CollisionSettingsTablesTest*",
     "a reload keeps what the editor declared, so a deleted row outlives the save",
     TABLES,
     "        load();\n        CollisionProfiles.removeSource(EDITOR);",
     "        load();"),
    ("*CollisionSettingsTablesTest*",
     "a reload keeps the editor's channel redirects, so a deleted one outlives the save",
     TABLES,
     "        CollisionChannels.removeRedirects(EDITOR);",
     "        CollisionChannels.redirects();"),
    ("*CollisionSettingsTablesTest*",
     "the Java table lists only what is in effect, so a project's override hides Java's preset",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/CollisionProfiles.java",
     "                if (JAVA.equals(entry.source)) {",
     "                if (JAVA.equals(entry.source) && entry == entries.get(entries.size() - 1)) {"),
    ("*CollisionSettingsTablesTest*",
     "a channel's kind is not written, so a trace channel comes back an object channel",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/CollisionSettingsCodec.java",
     "                each.putString(\"kind\", channel.kind().name());",
     "                each.putString(\"kind\", \"OBJECT\");"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    # ---- the two defects this round fixed ----
    # ⚠️ Re-anchored twice — onto doc 32's reusable collector, then onto doc 41's TraceQuery. The
    # rules did not change, only where they are written.
    ("the sink steers the cast again, so BLOCK is decided by tree order rather than distance",
     TRACE,
     "                    return false;   // never stop the traversal: the tree's order is not the ray's",
     "                    return response == ChannelResponse.BLOCK;"),

    ("nothing is truncated, so volumes behind a blocker stay in the answer",
     TRACE,
     "                    out.subList(i + 1, out.size()).clear();",
     "                    out.size();"),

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

    # ⚠️ Was "every volume is visible to vanilla's aiming": a flag of its own once, a row of the table
    # now, and the table is asked in one place for every query there is.
    ("a volume's own table is never asked, so every volume answers every query whatever it says",
     QUERY,
     "            result = ChannelResponse.min(responses.get(channel), queryResponses.get(objectType));",
     "            result = queryResponses.get(objectType);"),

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
     COLLISION,
     "    public static OverlapQuery overlapVolume(ColliderComponent volume) {\n        volume.syncNow();",
     "    public static OverlapQuery overlapVolume(ColliderComponent volume) {\n        volume.isInWorld();"),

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

    # ⚠️ Was "an overlap reports a body once per volume": the query now answers per volume, as
    # Unreal's OverlapMulti does, and "each entity once" is the node's Actors pin.
    ("Sphere Overlap Actors names an entity once per volume it carries",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/OverlapResult.java",
     "            if (each.entity() != null && !out.contains(each.entity())) {",
     "            if (each.entity() != null) {"),

    ("a part entity is left behind when its volume leaves the world",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        boolean wanted = exposePartEntity && isActive() && inWorld && host != null && !level.isClientSide();",
     "        boolean wanted = exposePartEntity && isActive() && host != null && !level.isClientSide();"),

    # ---- doc 41: one set of rules for volumes, bodies and blocks ----
    # ⭐⭐⭐ Precise first, both halves. A volume switched off (or unposed) still counting would leave
    # its entity unhittable exactly when a server is not posing it — the case the rule exists for.
    ("a volume that is out of the world still hides its entity's box",
     BODY,
     "                    if (volume.isActive() && volume.isInWorld()) {",
     "                    if (volume.isActive()) {"),
    ("precise first yields to volumes the query ignores, so an entity goes invisible to it",
     QUERY,
     "        if (mode != Mode.OBJECT_TYPES && Body.answersByVolumes(entity, channel, meetableTypes())) {",
     "        if (mode != Mode.OBJECT_TYPES && Body.answersByVolumes(entity, channel, ~0L)) {"),
    ("an entity switched off is met as its box anyway",
     QUERY,
     "        if (excluded(entity) || !Body.enabled(entity)) {",
     "        if (excluded(entity)) {"),
    ("a query for objects is cut at its first hit, though every hit of one blocks",
     TRACE,
     "        if (mode != Mode.OBJECT_TYPES) {\n            for (int i = 0; i < out.size(); i++) {",
     "        if (true) {\n            for (int i = 0; i < out.size(); i++) {"),
    ("a query for objects asks the volume's table, so a volume ignoring a channel hides from it",
     QUERY,
     "            result = (CollisionChannels.bit(objectType) & objectMask) != 0L ? ChannelResponse.BLOCK\n",
     "            result = (CollisionChannels.bit(objectType) & objectMask) != 0L ? responses.get(channel)\n"),
    ("Only Object Types limits nothing, so a hurt-boxes-only attack cuts a plain pig",
     QUERY,
     "        } else if (typeLimit != 0L && (CollisionChannels.bit(objectType) & typeLimit) == 0L) {",
     "        } else if (false) {"),
    ("a wall does not stop a trace, so a blade cuts through it",
     TRACE,
     "        ChannelResponse response = worldResponse();",
     "        ChannelResponse response = ChannelResponse.IGNORE;"),
    ("a trace never meets an entity's own box, so a vanilla mob cannot be traced",
     TRACE,
     "        if (bodies) {\n            collectBodies(out);",
     "        if (false) {\n            collectBodies(out);"),
    ("a volume that is off asks from where it was last placed",
     COLLISION,
     "        Level level = host == null || !volume.isInWorld() ? null : host.level();\n"
     "        return new OverlapQuery(",
     "        Level level = host == null ? null : host.level();\n"
     "        return new OverlapQuery("),
    ("vanilla's aim is never precise, so it hits a body's box between its hurt boxes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/VanillaHits.java",
     "        return Body.answersByVolumes(entity, CollisionChannels.VANILLA_AIM_ID, ~0L);",
     "        return false;"),

    # ---- doc 41 §3.3 / §4.3: presets and borrowing ----
    ("an edit leaves the volume on its preset, so a changed preset later overwrites the edit",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        applyValues(collisionEnabled, objectType(), responses);\n        becomeCustom();",
     "        applyValues(collisionEnabled, objectType(), responses);"),
    ("borrowing is not counted, so one window closing switches the blade off under another",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        leases++;",
     "        leases = 1;"),
    ("a write during a borrow does not win, so a disarm mid-swing is ignored",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        if (leases > 0) {\n            overridden = true;\n        }",
     "        if (false) {\n            overridden = true;\n        }"),
    ("a disarm outlives its borrows, so the blade stays dark through every later window",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        if (leases == 0) {\n            overridden = false;\n        }",
     "        if (false) {\n            overridden = false;\n        }"),
    ("a window does not borrow its blades, so an Attack Volume is never lit",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackWindow.java",
     "                leases.add(volume.lease());",
     "                leases.size();"),
    ("a window never gives its blades back, so they stay lit after it ends",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackWindow.java",
     "            leases.get(i).close();",
     "            leases.get(i).isOpen();"),

    # ---- doc 41 §13.3: a query drawing itself ----
    ("a persistent line runs out like any other",
     DEBUG_DRAW,
     "                if (each.persistent) {\n                    return false;\n                }",
     "                if (false) {\n                    return false;\n                }"),
    ("a line outlives its frame, so a query asked every tick piles up",
     DEBUG_DRAW,
     "                if (each.remaining <= 0f) {\n                    return true;\n                }",
     "                if (false) {\n                    return true;\n                }"),
    ("a blocked trace is drawn in one colour, so what blocked it cannot be told",
     COLLISION_DEBUG,
     "                DebugDraw.line(level, blocker.impactPoint(), end, traceHitColor, persistent, life);",
     "                DebugDraw.line(level, blocker.impactPoint(), end, traceColor, persistent, life);"),
    ("a multi trace marks an overlap as it marks a block",
     COLLISION_DEBUG,
     "                        hit.blocking() ? traceColor : traceHitColor, persistent, life);",
     "                        traceColor, persistent, life);"),
    ("any tag switched on draws every tagged query",
     COLLISION_DEBUG,
     "        return traceTagAll || (!wanted.isEmpty() && wanted.equals(tag));",
     "        return traceTagAll || (!wanted.isEmpty() && tag != null);"),
    ("an overlap asked to draw draws nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/OverlapQuery.java",
     "            if (debugType != DrawDebugTrace.NONE) {\n                CollisionDebug.drawOverlap(",
     "            if (false) {\n                CollisionDebug.drawOverlap("),
    ("a trace node's debug pins never reach its query",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionQueryNodes.java",
     "            debugged(filtered(query, by, ctx.getInput(\"filter\", String.class, \"\"), self(ctx),\n"
     "                    flag(ctx, \"ignoreSelf\", true)), ctx, node).multi(hits);",
     "            filtered(query, by, ctx.getInput(\"filter\", String.class, \"\"), self(ctx),\n"
     "                    flag(ctx, \"ignoreSelf\", true)).multi(hits);"),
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


# Mutations only a SCENARIO can judge: the editor's side of doc 41 §3.6 — what a tab, a grid and a
# dropdown do while they are open — which no JUnit or GameTest has a pane for. One client each.
#
#     python tools/mutate_collision.py --uitest
#
# (scenario, label, path, old, new)
UITEST_MUTATIONS = [
    ("es_collision_settings_editor",
     "an open dropdown never takes new choices, so a saved profile is missing until the object is picked again",
     COLLIDER,
     "                row.selector.setCandidates(now);",
     "                row.selector.getValue();"),
    ("es_collision_settings_editor",
     "a grid never grows a row, so a channel typed into the tab has no cells until the tab is reopened",
     COLLIDER,
     "            if (!now.equals(built)) {\n                rebuild(now);\n            }",
     "            if (!now.equals(built)) {\n                built = List.copyOf(now);\n            }"),
    ("es_collision_settings_editor",
     "a cell reads the registry's default, so a channel typed a moment ago shows Ignore until the save",
     SETTINGS_DOC,
     "        if (registered == null || !CollisionChannels.JAVA.equals(registered.source())) {",
     "        if (false) {"),
    ("es_collision_settings_editor",
     "a Save does not take the editor's declarations back, so a deleted profile is offered until a restart",
     SETTINGS_DOC,
     "        CollisionSettingsTables.reload();",
     "        CollisionSettingsTables.load();"),
    ("es_collision_settings_editor",
     "a project's profile is labelled by a lang key nobody wrote",
     "src/main/java/com/lowdragmc/entitystudio/core/collision/ProfileName.java",
     "        return id.startsWith(\"es:\") ? \"es.collision.preset.\" + id.substring(3) : id;",
     "        return \"es.collision.preset.\" + id.substring(id.indexOf(':') + 1);"),
    ("es_collision_settings_editor",
     "the Java table is listed once, so a profile a mod registers later never shows in it",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/RegistryBuiltinProvider.java",
     "        if (!java.util.Objects.equals(nowVersion, publishedVersion)) {",
     "        if (false) {"),
    ("es_collision_settings_editor",
     "a pressed cell of a profile's grid writes nothing",
     SETTINGS_DOC,
     "                    get.get().responses.put(channel, value);\n                    set.accept(get.get());\n"
     "                }, RESPONSE_ID));",
     "                    set.accept(get.get());\n                }, RESPONSE_ID));"),
    ("es_collision_settings_editor",
     "a profile's type choices are fixed when its row is built, so a channel added to the table is no type",
     SETTINGS_DOC,
     "        row.addConfigurators(ColliderComponent.liveChoices(type, () -> objectTypes(get.get().objectType)));",
     "        row.addConfigurators(type);"),
    ("es_collision_debug_draw",
     "the hosted server's lines are never drawn, so a server script's debug is invisible to the host",
     DEBUG_RENDERER,
     "                marks.addAll(DebugDraw.marks(hosted));",
     "                DebugDraw.marks(hosted);"),
    # ⚠️ "Debug lines are drawn through walls" was tried here — RenderSystem.disableDepthTest() around the
    # final endBatch — and SURVIVED, correctly: RenderType.lines() carries the default LEQUAL depth-test
    # shard, whose setup switches the test back on as the batch is drawn, so the mutant is the same
    # program. The check behind it (a wall between the camera and the line) stays in the scenario, for
    # the change that would matter: drawing with a render type that has no depth test.
    ("es_collision_debug_draw",
     "the console's flush flushes nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionDebugCommands.java",
     "                            DebugDraw.flushPersistent();",
     "                            context.getSource();"),
    ("es_collision_debug_draw",
     "tracetagall switches nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionDebugCommands.java",
     "                            CollisionDebug.setTraceTagAll(all);",
     "                            CollisionDebug.traceTagAll();"),
    ("es_collision_query_pins",
     "a trace colour pin is a number box, not a colour picker",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionQueryNodes.java",
     "        @InputPort\n        @ConfigColor\n        public int traceColor = DebugDraw.RED;",
     "        @InputPort\n        public int traceColor = DebugDraw.RED;"),
    ("es_collider_outline",
     "F3+B outlines are depth-tested, so a volume inside its body is hidden by it",
     "src/main/java/com/lowdragmc/entitystudio/client/render/ColliderOutlines.java",
     "        VertexConsumer buffer = bufferSource.getBuffer(ESRenderTypes.xrayLines());",
     "        VertexConsumer buffer = bufferSource.getBuffer(RenderType.lines());"),
    ("es_collider_inspector",
     "a pressed cell of a collider's grid writes nothing",
     COLLIDER,
     "        group.addConfigurator(responseGrid(ColliderComponent::registeredChannels, this::responseTo,\n"
     "                this::setResponse, \"es_collider_response_\"));",
     "        group.addConfigurator(responseGrid(ColliderComponent::registeredChannels, this::responseTo,\n"
     "                (channel, value) -> { }, \"es_collider_response_\"));"),
]


def run_uitest(scenario):
    """One run of a scenario, through the parallel runner the suite is verified with.

    ⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the environment — the client sub-builds do not inherit
    Gradle properties, and without it a machine with a display opens a real window and the run
    stalls until the watchdog kills it (see tools/mutate_gas.py, which this mirrors).
    """
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(_mod.launcher()
                          + ["runParTest", "verifyParTest", "-PldTest=" + scenario,
                             "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                             "--console=plain"],
                          capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "parallel test: PASS" in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "parallel test:" in line or "[ASSERT]" in line or "ERROR -" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 1)
    if not table:
        print("no scenario mutation label contains", repr(only))
        return
    for scenario in sorted({entry[0] for entry in table}):
        fails = run_uitest(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
        print("baseline   green  " + scenario)
    _mod.sweep(table, lambda entry: run_uitest(entry[0]), lambda entry: entry[1:])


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
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
