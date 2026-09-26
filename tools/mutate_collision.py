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
DELEGATE = "src/main/java/com/lowdragmc/entitystudio/core/util/MulticastDelegate.java"
#: doc 41 C2 — events from both sides.
LEDGER = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/OverlapLedger.java"
TICKER = "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityTicker.java"
HIT_EVENTS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/HitEvents.java"
DAMAGE_EVENTS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/DamageEvents.java"
COMBAT_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCombatNodes.java"
SCRIPT_COMPONENT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java"
BINDINGS = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptEventBindings.java"
#: doc 41 §17.7 — the finishing round.
COLLISION_WORLD = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/CollisionWorld.java"
LEVEL_SWEEP = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/LevelSweepQuery.java"
PART = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderPartEntity.java"
VANILLA_HITS = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/VanillaHits.java"
NARROWPHASE = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/Narrowphase.java"
HIT_RESULT = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/HitResult.java"
ATTACK_ACTIONS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActions.java"
UNKNOWN_ACTION = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/UnknownAttackAction.java"
ATTACKS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/Attacks.java"
COLLISION_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionNodes.java"
QUERY_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionQueryNodes.java"
#: doc 41 §17.8 — the review round.
WINDOW = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackWindow.java"
ES_DAMAGE = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/EsDamage.java"
ESSHAPE = "src/main/java/com/lowdragmc/entitystudio/core/collision/EsShape.java"
RESPONSE_TABLE = "src/main/java/com/lowdragmc/entitystudio/core/collision/ResponseTable.java"
ACTION_TYPES = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActionTypes.java"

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
     "        dest.halfExtents.set(size(halfExtents.x * by), size(halfExtents.y * by), size(halfExtents.z * by));",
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

    # ---- C2: the delegate every event goes out on ----
    ("*MulticastDelegateTest*",
     "C2: a closed subscription is never taken out",
     DELEGATE,
     "        return () -> remove(slot);",
     "        return () -> { };"),
    ("*MulticastDelegateTest*",
     "C2: one listener throwing silences the ones after it",
     DELEGATE,
     "                LOGGER.error(\"[es] a listener threw on {}\", event, e);",
     "                throw e;"),
    ("*MulticastDelegateTest*",
     "C2: a broadcast reads the live list, so a listener unsubscribed mid-broadcast is skipped",
     DELEGATE,
     "        Slot[] told = slots;\n        for (Slot slot : told) {",
     "        for (int i = 0; i < slots.length; i++) {\n            Slot slot = slots[i];"),
    ("*MulticastDelegateTest*",
     "C2: a subscription takes out the listener rather than its own slot, so one added twice loses both",
     DELEGATE,
     "            if (slots[i] == slot) {",
     "            if (slots[i].listener() == slot.listener()) {"),
    # (The per-thread hit context is gone with the context itself, doc 41 C4: where damage came from
    # rides its own DamageSource now — tools/mutate_gas.py, the C4 block.)

    # ---- doc 41 §17.8: the review round (2026-09-25) ----
    ("*ResponseTableTest*",
     "review: a redirect said after a table was built leaves its rows under the old name",
     RESPONSE_TABLE,
     "            if (!id.equals(name)) {\n                out.putIfAbsent(id, response);",
     "            if (false) {\n                out.putIfAbsent(id, response);"),
    ("*AttackActionTypesTest*",
     "review: a malformed id in a file throws, and the asset loses every notify",
     ACTION_TYPES,
     "            Objects.requireNonNull(factory, \"factory\");\n        }",
     "            Objects.requireNonNull(factory, \"factory\");\n"
     "            if (id.indexOf(':') <= 0) {\n                throw new IllegalArgumentException(id);\n            }\n        }"),
    ("*AttackActionTypesTest*",
     "review: an id another class has hands that class's kind back",
     ACTION_TYPES,
     "        if (theirs != ours) {",
     "        if (false) {"),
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
     "        HitResult ours = VanillaHits.nearest(shooter, startVec, endVec, filter, thrown);",
     "        HitResult ours = null;"),

    ("a volume is placed from the level's zero rather than the collision world's origin",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        double ox = collisionWorld == null ? 0 : collisionWorld.originX();\n"
     "        double oy = collisionWorld == null ? 0 : collisionWorld.originY();\n"
     "        double oz = collisionWorld == null ? 0 : collisionWorld.originZ();",
     "        double ox = 0;\n        double oy = 0;\n        double oz = 0;"),

    ("a joint with no pose keeps its volume in the world, at the reference pose",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        if (owner != null && owner.transform().isBoundToJoint() && !owner.transform().isDrivenByPose()) {\n"
     "            return false;   // a reference pose is a matrix, not a place\n        }",
     "        if (false) {\n            return false;\n        }"),

    ("a script's overlap asks against last tick's blade",
     COLLISION,
     "    public static OverlapQuery overlapVolume(ColliderComponent volume) {\n        volume.syncNow();",
     "    public static OverlapQuery overlapVolume(ColliderComponent volume) {\n        volume.isInWorld();"),

    ("the filter is not rebuilt when the response table changes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "                && registeredMask == wantMask && sameScale && shape.sameAs(registeredShape)) {",
     "                && sameScale && shape.sameAs(registeredShape)) {"),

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
     "                    && agree(volume.objectType(), volume.responses()) != ChannelResponse.IGNORE) {",
     "                    ) {"),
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
     "        if (bodies) {\n            collectBodies(out, length);",
     "        if (false) {\n            collectBodies(out, length);"),
    ("a volume that is off asks from where it was last placed",
     COLLISION,
     "        Level level = host == null || !volume.isInWorld() ? null : host.level();\n"
     "        return volume.ignoringWhatItIgnores(new OverlapQuery(",
     "        Level level = host == null ? null : host.level();\n"
     "        return volume.ignoringWhatItIgnores(new OverlapQuery("),
    ("vanilla's aim is never precise, so it hits a body's box between its hurt boxes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/VanillaHits.java",
     "        return Body.answersByVolumes(entity, CollisionChannels.VANILLA_AIM_ID, ~0L);",
     "        return false;"),

    # ---- doc 41 §3.3 / §4.3: presets and borrowing ----
    ("an edit leaves the volume on its preset, so a changed preset later overwrites the edit",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java",
     "        applyValues(collisionEnabled, objectType(), responses, false);\n        becomeCustom();",
     "        applyValues(collisionEnabled, objectType(), responses, false);"),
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

    # ---- C2: overlaps from both sides ----
    ("C2: the other volume of a pair is never told",
     COLLIDER,
     "            otherVolume.sendComponentEvent(new Overlap(otherVolume, contact.other, self, this), true);",
     "            otherVolume.contacts.size();"),
    ("C2: a pair is written on the noticing side only, so the other volume begins it again",
     COLLIDER,
     "            otherVolume.contacts.add(new Contact(contact.other, self, this));",
     "            otherVolume.contacts.size();"),
    ("C2: the entity-level begin is sent for every pair rather than the first",
     COLLIDER,
     "        if (counted != null && self != null && counted.announce(self, contact.other)) {",
     "        if (counted != null && self != null && self != contact.other) {"),
    ("C2: the entity-level end is sent by the first pair to end rather than the last",
     COLLIDER,
     "            lastAnnounced = counted.pairEnded(self, contact.other);",
     "            counted.pairEnded(self, contact.other);\n            lastAnnounced = self != contact.other;"),
    ("C2: an entity begins overlapping itself when two of its volumes do",
     LEDGER,
     "        int[] pair = a == b ? null : pair(a, b);\n        if (pair == null || pair[ANNOUNCED] != 0) {",
     "        int[] pair = pair(a, b);\n        if (pair == null || pair[ANNOUNCED] != 0) {"),
    # ⭐⭐⭐ (review) The pickup: a handler that ends the pair between the count and the announcement.
    # Counted afterwards, the end found nothing to take back and the begin went out for good.
    ("C2: a pair is counted after its handlers ran, so one that ends it leaves the entities overlapping",
     COLLIDER,
     "            counted.pairBegan(self, contact.other);\n        }\n"
     "        OverlapLedger.Ends ends = endsOf(contact);\n"
     "        boolean telling = counted != null && counted.beginTelling(ends);\n"
     "        try {\n"
     "            sendComponentEvent(new Overlap(this, self, contact.other, otherVolume), true);\n"
     "            if (otherVolume != null && self != null) {\n"
     "                otherVolume.sendComponentEvent(new Overlap(otherVolume, contact.other, self, this), true);\n"
     "            }\n",
     "        }\n"
     "        OverlapLedger.Ends ends = endsOf(contact);\n"
     "        boolean telling = counted != null && counted.beginTelling(ends);\n"
     "        try {\n"
     "            sendComponentEvent(new Overlap(this, self, contact.other, otherVolume), true);\n"
     "            if (otherVolume != null && self != null) {\n"
     "                otherVolume.sendComponentEvent(new Overlap(otherVolume, contact.other, self, this), true);\n"
     "            }\n"
     "            if (counted != null && self != null) {\n"
     "                counted.pairBegan(self, contact.other);\n"
     "            }\n"),
    ("C2: the other side is not asked again before a begin, so what a handler took away begins anyway",
     COLLIDER,
     "            if (!contacts.contains(contact) && stillThere(contact)) {",
     "            if (!contacts.contains(contact)) {"),
    # ⭐⭐ (review) Precise-first on the event query: a blade lighting up hid its body from every
    # trigger it stood in — an entity-level end and begin in the middle of standing still.
    ("C2: a volume's events are precise-first, so a lit blade takes its body out of a trigger",
     COLLIDER,
     "                .preciseFirst(false).multi()) {",
     "                .multi()) {"),
    ("C2: a volume overlaps the body it rides",
     COLLIDER,
     "            if (otherVolume == null ? other == self : !otherVolume.isGeneratingOverlapEvents()) {",
     "            if (otherVolume == null ? false : !otherVolume.isGeneratingOverlapEvents()) {"),
    ("C2: an entity leaving the world leaves its overlaps open until something ticks",
     TICKER,
     "        com.lowdragmc.entitystudio.runtime.collision.OverlapLedger.endEverythingWith(entity);\n",
     ""),
    ("C2: an entity its level stops tracking leaves its volumes where it was",
     TICKER,
     "            for (var volume : com.lowdragmc.entitystudio.runtime.collision.Body.of(entity).volumes()) {\n"
     "                volume.leaveWorld();\n"
     "            }\n",
     ""),
    ("C2: switching a body's collision off leaves its overlaps open until the next update",
     BODY,
     "            OverlapLedger.endEverythingWith(entity);\n",
     ""),
    ("C2: overlaps never reach the bus",
     COLLIDER,
     "        BodyEvents.post(begin ? new VolumeOverlapEvent.Begin(overlap) : new VolumeOverlapEvent.End(overlap));\n"
     "    }\n\n    /** Unreal's {@code OnActorBegin/EndOverlap}",
     "    }\n\n    /** Unreal's {@code OnActorBegin/EndOverlap}"),

    # ---- C2: hits and damage from both sides ----
    ("C2: the window's effect lands before the defender is told",
     HIT_EVENTS,
     "        BodyEvents target = Body.events(hit.target());",
     "        HitReceiver early = actionsOf(hit.attacker());\n"
     "        if (early != null) {\n            early.onHit(hit);\n        }\n"
     "        BodyEvents target = Body.events(hit.target());"),
    # (The defending body never being told is tools/mutate_gas.py's "the body that blocked is never
    # told" — the same line, since a block is a hit whose Blocked is set.)
    ("C2: a side's volume is told before its body, the other way round from Unreal",
     HIT_EVENTS,
     "        BodyEvents attacker = Body.events(hit.attacker());\n"
     "        if (attacker != null) {\n"
     "            attacker.hit.broadcast(hit);\n"
     "        }\n"
     "        if (hit.source() != null) {\n"
     "            hit.source().broadcastHit(hit);\n"
     "        }\n",
     "        if (hit.source() != null) {\n"
     "            hit.source().broadcastHit(hit);\n"
     "        }\n"
     "        BodyEvents attacker = Body.events(hit.attacker());\n"
     "        if (attacker != null) {\n"
     "            attacker.hit.broadcast(hit);\n"
     "        }\n"),
    # ⭐⭐ (review) NeoForge's bus rethrows what a listener threw: posted bare from inside a delivery,
    # another mod's bug aborted the window's effect.
    ("C2: a listener throwing on the bus aborts the rest of a delivery",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/BodyEvents.java",
     "        try {\n            NeoForge.EVENT_BUS.post(event);\n        } catch (RuntimeException e) {\n"
     "            EntityStudio.LOGGER.error(\"[es] a listener threw on {}\", event, e);\n        }",
     "        NeoForge.EVENT_BUS.post(event);"),
    ("C2: the attacker never hears the damage it dealt",
     DAMAGE_EVENTS,
     "            attacker.instigatedAnyDamage.broadcast(info);",
     "            attacker.instigatedAnyDamage.size();"),
    ("C2: damage none of which got through is told as damage",
     DAMAGE_EVENTS,
     "        if (info.amount() == 0f) {\n            return;\n        }\n",
     ""),
    # ⭐⭐ (review) Apply Damage answering a hit this body TOOK: unwired, it is the other side.
    ("C2: a defender's unwired Apply Damage hurts the defender",
     COMBAT_NODES,
     "                victim = taken ? hit.attacker() : hit.target();",
     "                victim = hit.target();"),
    ("C2: a defender's Apply Damage is blamed on the attacker it answers",
     COMBAT_NODES,
     "                blame = hit != null && hit.attacker() != null && !taken ? hit.attacker() : self;",
     "                blame = hit != null && hit.attacker() != null ? hit.attacker() : self;"),

    # ---- C2: script entries are subscriptions ----
    ("C2: a script's event entries never subscribe",
     BINDINGS,
     "                kept.add(new Bound(group, source, group.event().listenUnchecked(source, group.key().narrowing(),\n"
     "                        payload -> dispatch(group, source, payload))));\n",
     ""),
    ("C2: a script re-subscribing keeps what it subscribed before, so a save doubles every event",
     BINDINGS,
     "        for (Bound one : bound) {\n            one.subscription().close();\n        }\n",
     ""),
    ("C2: a switched-off script stays subscribed",
     SCRIPT_COMPONENT,
     "        events.unbind();\n        retireRunner();\n",
     "        retireRunner();\n"),
    ("C2: a script starting inside a trigger is never told it is",
     SCRIPT_COMPONENT,
     "        beginIfDue();\n        events.tellOwed();\n",
     "        beginIfDue();\n"),

    ("C2: the tree changing shape subscribes every source afresh, so an open overlap is told again",
     BINDINGS,
     "                if (had != null) {\n                    kept.add(had);\n                    continue;\n                }\n",
     "                if (had != null) {\n                    had.subscription().close();\n                }\n"),
    ("C2: an entry list read before the runner resolves runs the old graph after a save",
     BINDINGS,
     "        int indexed = generation;\n        host.resolve();\n",
     "        int indexed = generation;\n"),

    # ---- doc 41 §17.7: the round that finished the collider framework (2026-09-25) ----
    ("finish: with no backend a volume still says it is in the world",
     COLLISION_WORLD,
     "        if (closed || !holds || !onOurThread(\"placing a collider\")) {",
     "        if (closed || !onOurThread(\"placing a collider\")) {"),
    ("finish: the census counts a switched-off volume as in the world",
     COLLISION_WORLD,
     "                off++;\n                continue;\n",
     "                off++;\n"),
    ("finish: the census counts every volume in the world as noticing overlaps",
     COLLISION_WORLD,
     "            if (volume.component instanceof ColliderComponent collider && collider.isGeneratingOverlapEvents()) {",
     "            if (volume.component instanceof ColliderComponent collider) {"),
    ("finish: a body scan is never counted",
     COLLISION_WORLD,
     "        stats.bodyScans++;",
     ""),
    ("finish: a begun overlap is never counted",
     COLLISION_WORLD,
     "            stats.overlapsBegun++;",
     ""),
    ("finish: a begun overlap marks no time, so F3+B never flashes",
     COLLIDER,
     "            overlapBeganAt = level.getGameTime();",
     ""),
    ("finish: the volume a pair was mirrored into never marks the begin",
     COLLIDER,
     "            otherVolume.overlapBeganAt = overlapBeganAt;",
     ""),
    # ⚠️ Re-anchored 2026-09-25 (review): the query loop's own copy of this check was the redundant one —
    # an ignore ends the open pairs on the spot, so only a begin can ever meet it — and is gone
    ("finish: a volume pairs with a volume that ignores its body",
     COLLIDER,
     "        return other.reportsOverlaps() && !other.ignores(host()) && !other.ignoresVolume(this)",
     "        return other.reportsOverlaps() && !other.ignoresVolume(this)"),
    ("finish: ignoring a body leaves the pair it is already in open",
     COLLIDER,
     "            if (contact.other == entity && contacts.contains(contact)) {\n                endPair(contact);",
     "            if (false) {\n                endPair(contact);"),
    ("finish: a body that stops generating overlap events is found again next update",
     COLLIDER,
     "            if (!Body.generatesOverlapEvents(contact.other)) {\n                return false;\n            }\n",
     ""),
    ("finish: a body switched quiet stays in the triggers it is in",
     BODY,
     "            OverlapLedger.endBodyPairsWith(entity);",
     ""),
    ("finish: a volume's own sweep does not leave out what it ignores",
     COLLISION,
     "        volume.ignoringWhatItIgnores(query);\n",
     ""),
    ("finish: a volume's own overlap does not leave out what it ignores",
     COLLISION,
     "        return volume.ignoringWhatItIgnores(new OverlapQuery(level, volume.worldShape(new EsShape()),\n"
     "                volume.worldRotation(), volume.worldPositionAbsolute(), volume).byVolume(volume));",
     "        return new OverlapQuery(level, volume.worldShape(new EsShape()),\n"
     "                volume.worldRotation(), volume.worldPositionAbsolute(), volume).byVolume(volume);"),
    ("finish: an attack swinging a volume does not leave out what it ignores",
     LEVEL_SWEEP,
     "        return source == null ? query : source.ignoringWhatItIgnores(query);",
     "        return query;"),
    ("finish: the part keeps the numbers on the shape instead of the scale it is placed at",
     PART,
     "        float r = collider.shape().boundingRadius() * collider.placedScale();",
     "        float r = collider.shape().boundingRadius();"),
    ("finish: the part is measured against the size it last asked for, so it wears its host's",
     PART,
     "        if (Math.abs(wanted - getBbWidth()) > 1.0E-4f || Math.abs(wanted - getBbHeight()) > 1.0E-4f) {",
     "        if (Math.abs(wanted - size.width()) > 1.0E-4f) {"),
    ("finish: a vanilla player's swing tells nobody it hit",
     VANILLA_HITS,
     "        dispatch(met != null ? met : bodyHit(target, eye, reach, 0.0), player, player);",
     ""),
    ("finish: a vanilla projectile tells nobody it hit",
     VANILLA_HITS,
     "        dispatch(met, owner != null ? owner : projectile, projectile);",
     ""),
    ("finish: a vanilla hit does not say it is vanilla's",
     VANILLA_HITS,
     "        HitEvents.dispatch(new Hit(met, AttackInfo.vanilla(attacker, causer), null, \"\", met.time(), true));",
     "        HitEvents.dispatch(new Hit(met, new AttackInfo(attacker, null, \"\", 0, 0, null, true), null, \"\","
     " met.time(), true));"),
    ("finish: a ray never meets the volume it starts inside",
     TRACE,
     "        for (Object owner : collisionWorld.overlap(shape == null ? POINT : shape, from.x, from.y, from.z, rotation,",
     "        for (Object owner : shape == null ? java.util.List.of() : collisionWorld.overlap(shape, from.x, from.y, from.z, rotation,"),
    ("finish: a ray told not to find initial overlaps drops them, as only a sweep should",
     TRACE,
     "        if (sweep && !findInitialOverlaps) {",
     "        if (!findInitialOverlaps) {"),
    ("finish: a ray starting inside faces away from the volume's middle, not back along itself",
     TRACE,
     "        Vector3f normal = shape == null ? backwards() : away(from, impact);",
     "        Vector3f normal = away(from, volume.worldPositionAbsolute());"),
    ("finish: a sweep told not to find initial overlaps still meets what it starts in",
     TRACE,
     "        if (sweep && !findInitialOverlaps) {\n            out.removeIf(HitResult::startPenetrating);\n        }\n",
     ""),
    ("finish: a body's impact normal is the direction from its middle again",
     TRACE,
     "                impactNormal = boxFace(box, impact, location);",
     "                impactNormal = away(location, box.getCenter());"),
    ("finish: a box volume's impact normal is the contact's own",
     TRACE,
     "        if (volume.shape().kind != EsShape.Kind.BOX) {\n            return new Vector3f(contact);",
     "        if (true) {\n            return new Vector3f(contact);"),
    ("finish: a sweep's Normal is the surface's, not towards the shape",
     TRACE,
     "                        : towards(impact, location, impactNormal);",
     "                        : new Vector3f(impactNormal);"),
    ("finish: a sweep's Normal on a volume is the face it ran into, not the contact's",
     TRACE,
     "                normal = each.normal();\n",
     "                normal = surfaceOf(volume, each.normal());\n"),
    ("finish: on an edge, no face is ever the one the query ran into",
     NARROWPHASE,
     "        double best = Double.MAX_VALUE;\n        for (int i = 0; i < 3; i++) {",
     "        double best = -Double.MAX_VALUE;\n        for (int i = 0; i < 3; i++) {"),
    ("finish: a kind Java registered never runs",
     HIT_EVENTS,
     "                    action.run(hit);",
     ""),
    ("finish: More Actions run for a hit a shield stopped",
     HIT_EVENTS,
     "        if (hit.authority() && hit.actions().runFor(hit)) {",
     "        if (hit.authority()) {"),
    ("finish: More Actions run for a client's hit",
     HIT_EVENTS,
     "        if (hit.authority() && hit.actions().runFor(hit)) {",
     "        if (hit.actions().runFor(hit)) {"),
    ("finish: More Actions are not saved",
     ATTACK_ACTIONS,
     "            tag.put(\"more\", list);",
     ""),
    ("finish: an action of a kind nobody registered loses its bytes",
     UNKNOWN_ACTION,
     "        return data.copy();",
     "        return new CompoundTag();"),
    ("finish: a source of Java's own is never swung",
     ATTACKS,
     "                sources.add(source);",
     ""),
    ("finish: Set Collision Profile Name sets nothing",
     COLLISION_NODES,
     "                volume.setProfile(profile.trim());",
     ""),
    ("finish: Get Collision Profile Name reads nothing",
     COLLISION_NODES,
     "            ctx.setOutput(\"profile\", volume == null ? \"\" : volume.profile());",
     "            ctx.setOutput(\"profile\", \"\");"),
    ("finish: Set Collision Object Type sets nothing",
     COLLISION_NODES,
     "                volume.setObjectType(type.trim());",
     ""),
    ("finish: Set Collision Response To Channel sets nothing",
     COLLISION_NODES,
     "                volume.setResponse(channel.trim(), response);",
     ""),
    ("finish: Set Collision Response To All Channels sets nothing",
     COLLISION_NODES,
     "                volume.setResponseToAll(response);",
     ""),
    ("finish: Set Generate Overlap Events sets nothing",
     COLLISION_NODES,
     "                volume.setGenerateOverlapEvents(flag(ctx, \"generate\"));",
     ""),
    ("finish: Ignore Actor When Moving ignores nothing",
     COLLISION_NODES,
     "                volume.ignoreWhenOverlapping(actor, flag(ctx, \"shouldIgnore\"));",
     ""),
    ("finish: Set Actor Enable Collision switches nothing",
     COLLISION_NODES,
     "                Body.of(actor).setCollisionEnabled(flag(ctx, \"enabled\"));",
     ""),
    ("finish: Set Body Generate Overlap Events switches nothing",
     COLLISION_NODES,
     "                Body.of(actor).setGenerateOverlapEvents(flag(ctx, \"generate\"));",
     ""),
    ("finish: an unwired actor pin is nobody rather than this body",
     COLLISION_NODES,
     "        return context == null ? null : context.hostEntity();\n    }",
     "        return null;\n    }"),
    ("finish: Get Overlapping Actors (Actor) finds nobody",
     COLLISION_NODES,
     "            List<Entity> found = actor == null ? List.of() : Body.of(actor).overlappingEntities();",
     "            List<Entity> found = List.of();"),
    ("finish: Is Overlapping Actor (Actor) always says no",
     COLLISION_NODES,
     "            ctx.setOutput(\"inside\", actor != null && other != null && Body.of(actor).isOverlapping(other));",
     "            ctx.setOutput(\"inside\", false);"),
    ("finish: nobody is anybody's ally",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackExclusion.java",
     "        return one.isAlliedTo(other) || other.isAlliedTo(one);",
     "        return false;"),
    ("finish: Break Hit Result's impact normal is empty",
     QUERY_NODES,
     "            ctx.setOutput(\"impactNormal\", hit == null ? new Vector3f() : new Vector3f(hit.impactNormal()));",
     "            ctx.setOutput(\"impactNormal\", new Vector3f());"),
    ("finish: Break Hit Result names a bone that is not there",
     QUERY_NODES,
     "            ctx.setOutput(\"bone\", hit == null ? \"\" : hit.bone());",
     "            ctx.setOutput(\"bone\", \"Hand\");"),
    ("finish: Break Hit Result's object type is empty",
     QUERY_NODES,
     "            ctx.setOutput(\"objectType\", hit == null ? \"\" : hit.objectType());",
     "            ctx.setOutput(\"objectType\", \"\");"),
    ("finish: Break Hit Result's trace start is nowhere",
     QUERY_NODES,
     "            ctx.setOutput(\"traceStart\", hit == null ? new Vector3f() : f(hit.traceStart()));",
     "            ctx.setOutput(\"traceStart\", new Vector3f());"),
    ("finish: On Hit and On Take Hit name nobody as the causer",
     BODY,
     "                .param(\"causer\", Entity.class, \"es.event.param.causer\", Hit::causer)",
     "                .param(\"causer\", Entity.class, \"es.event.param.causer\", hit -> null)"),
    ("finish: On Hit and On Take Hit call every hit vanilla's",
     BODY,
     "                .param(\"vanilla\", Boolean.class, \"es.event.param.vanilla\", Hit::vanilla)",
     "                .param(\"vanilla\", Boolean.class, \"es.event.param.vanilla\", hit -> true)"),
    ("finish: a volume rides no joint, whatever its object is bound to",
     COLLIDER,
     "            if (object.transform().isBoundToJoint()) {\n                return object.name();",
     "            if (false) {\n                return object.name();"),
    ("finish: a hit's bone is never the met volume's",
     HIT_RESULT,
     "        return volume == null ? \"\" : volume.bone();",
     "        return \"\";"),
    ("finish: IsOverlappingComponent never finds the pair",
     COLLIDER,
     "            if (contact.otherVolume == volume) {\n                return true;",
     "            if (false) {\n                return true;"),

    # ---- doc 41 §17.8: the review round (2026-09-25) — one row per fix, each killed by its own test ----
    ("review: an end asked for while its begin is being told is told on the spot",
     COLLIDER,
     "        if (counted == null || !counted.holdEnd(endsOf(contact), tell)) {",
     "        if (true) {"),
    ("review: a volume made again ends and begins every pair it holds",
     COLLIDER,
     "            volume.close();\n        } else {\n            release();\n        }",
     "            release();\n        } else {\n            release();\n        }"),
    ("review: an edited shape keeps the volume it was made with",
     COLLIDER,
     "                && registeredMask == wantMask && sameScale && shape.sameAs(registeredShape)) {",
     "                && registeredMask == wantMask && sameScale) {"),
    ("review: a level's world made again leaves the collider on the closed one",
     COLLIDER,
     "        boolean sameWorld = volume != null && registeredWorld == world && registeredIn == level",
     "        boolean sameWorld = volume != null && registeredIn == level"),
    ("review: a volume made again in place is never written, so it stands at the origin",
     COLLIDER,
     "        if (!inWorld || !(writtenPosition.distanceSquared(position) <= 1.0E-10f)",
     "        if (!inWorld || writtenPosition.distanceSquared(position) > 1.0E-10f"),
    ("review: a begin handler that stops answering bodies still lets the rest of them begin",
     COLLIDER,
     "            return ChannelResponse.min(responseTo(body.objectType()), body.responses().get(objectType()))\n"
     "                    == ChannelResponse.OVERLAP;",
     "            return true;"),
    ("review: a switched-off component asked a question is placed again",
     COLLIDER,
     "        if (!live()) {\n            release();\n            return;\n        }\n        ensureVolume(level);",
     "        ensureVolume(level);"),
    ("review: a window closed from inside its tick goes on sampling its sources",
     WINDOW,
     "        if (closed || !tracked.source.sample(current)) {",
     "        if (!tracked.source.sample(current)) {"),
    ("review: a discarded carried volume comes back when asked where it is",
     COLLIDER,
     "        return carriedOn != null ? !discarded : isActive();",
     "        return carriedOn != null || isActive();"),
    ("review: an overlap ended during Begin Play is told as the end of nothing",
     BINDINGS,
     "        if (forgiveOwed(group.event(), payload)) {\n            return;\n        }\n",
     ""),
    ("review: a profile set during a borrow does not win over it",
     COLLIDER,
     "        if (writesSwitch && leases > 0) {",
     "        if (false) {"),
    ("review: a profile nothing registered is kept as a name that applied nothing",
     COLLIDER,
     "            becomeCustom();\n            return;\n        }\n        profile = ProfileName.of(id);",
     "            profile = ProfileName.of(id);\n            return;\n        }\n        profile = ProfileName.of(id);"),
    ("review: a frame writes the collision world again",
     COLLIDER,
     "        drawnThisFrame = inWorld && placeInWorld(world, FrameTime.partialTicks());",
     "        writeTransform();\n        drawnThisFrame = inWorld && placeInWorld(world, FrameTime.partialTicks());"),
    ("review: an ignore list keeps the entities gone for good",
     COLLIDER,
     "        ignoredEntities.removeIf(ColliderComponent::goneForGood);",
     ""),
    ("review: a volume ignoring another volume pairs with it anyway",
     COLLIDER,
     "        return other.reportsOverlaps() && !other.ignores(host()) && !other.ignoresVolume(this)",
     "        return other.reportsOverlaps() && !other.ignores(host())"),
    ("review: an untracked host leaves its part behind",
     COLLIDER,
     "        // its part too: left standing in the level's part table, an explosion there hurt the host through it\n"
     "        dropPart();\n",
     ""),
    ("review: an untracked attacker leaves its Shape in the world",
     TICKER,
     "            com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows.leaveWorld(entity);",
     ""),
    ("review: a ray's normal is the float noise between its location and the backend's point",
     TRACE,
     "                impact = location;\n                impactNormal = each.normal();\n"
     "                normal = new Vector3f(impactNormal);",
     "                impact = collisionWorld.absolute(each.point());\n                impactNormal = each.normal();\n"
     "                normal = towards(impact, location, impactNormal);"),
    ("review: a spectator is met as a body",
     BODY,
     "        if (entity != null && entity.isSpectator()) {\n            return false;\n        }\n",
     ""),
    ("review: the crosshair picks the rider's own mount",
     VANILLA_HITS,
     "            query.filter(entity -> entity.canRiderInteract() || entity.getRootVehicle() != ridden);",
     ""),
    ("review: a thrown thing meets what it starts inside",
     VANILLA_HITS,
     "            query.ignoreWhatItStartsIn();",
     ""),
    ("review: a sweep setting off beside a body starts inside it",
     NARROWPHASE,
     "        return firstContact(shape, rotation, from, to, Math.max(0.0, Math.min(1.0, leaves)), box);",
     "        return Optional.of(0.0);"),
    ("review: a filter that asks a question runs inside the native cast and cuts it short",
     TRACE,
     "                    if (owner instanceof ColliderComponent volume && volume != myVolume) {",
     "                    if (owner instanceof ColliderComponent volume && volume != myVolume && volumeTakesPart(volume)) {"),
    ("review: precise first steps aside for volumes a query leaves out",
     QUERY,
     "        if (preciseFirst && volumes && mode != Mode.OBJECT_TYPES && meetsAVolumeOf(entity)) {",
     "        if (preciseFirst && mode != Mode.OBJECT_TYPES && meetsAVolumeOf(entity)) {"),
    ("review: precise first steps aside for the asking volume and an ignored one",
     QUERY,
     "            if (volume != asker() && !ignoredVolumes.contains(volume)",
     "            if (true"),
    ("review: not-a-number becomes an empty world's origin",
     COLLISION_WORLD,
     "        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {\n"
     "            // ⚠️ an origin of NaN stays while anything is in the world, and puts every volume nowhere\n"
     "            return false;\n        }\n",
     ""),
    ("review: a trace loads, and generates, every chunk it crosses",
     TRACE,
     "        BlockHitResult hit = blocks.clip(from, to);",
     "        BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(from, to,"
     " net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE,"
     " net.minecraft.world.phys.shapes.CollisionContext.empty()));"),
    ("review: a sweep's multi stops at a blocker it starts inside",
     TRACE,
     "                if (hit.blocking() && !(sweep && hit.startPenetrating())) {",
     "                if (hit.blocking()) {"),
    ("review: a sweep's test counts a blocker it starts inside",
     TRACE,
     "        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), shape != null);",
     "        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), false);"),
    ("review: a sweep's single leaves out what it starts inside when told to",
     TRACE,
     "        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), false);\n        if (drawsDebug()) {\n"
     "            draw(blocking == null ? List.of() : List.of(blocking), false);\n        }\n        return blocking;",
     "        HitResult blocking = firstBlocking(collect(new ArrayList<>(4)), shape != null && !findInitialOverlaps);\n"
     "        if (drawsDebug()) {\n"
     "            draw(blocking == null ? List.of() : List.of(blocking), false);\n        }\n        return blocking;"),
    ("review: an attack's sweep goes on past a shield it starts inside",
     LEVEL_SWEEP,
     "            if (met.get(i).blocking()) {\n                met.subList(i + 1, met.size()).clear();",
     "            if (false) {\n                met.subList(i + 1, met.size()).clear();"),
    ("review: an unknown channel finds every body on OverlapAll",
     QUERY,
     "        return mode == Mode.OBJECT_TYPES ? objectMask == 0L : CollisionChannels.bit(channel) == 0L;",
     "        return false;"),
    ("review: a volume answering nothing has no native bit, so an object query cannot find it",
     COLLIDER,
     "            wantMask = ~0L;\n",
     ""),
    ("review: a swing reaches a volume by its bounding sphere",
     VANILLA_HITS,
     "            if (Narrowphase.pointDistanceSqr(collider.worldShape(shape), collider.worldRotation(), at.x, at.y, at.z,\n"
     "                    eye.x, eye.y, eye.z) < reach * reach) {",
     "            if (Math.max(0.0, eye.distanceTo(at) - collider.worldShape(shape).boundingRadius()) < reach) {"),
    ("review: a collider's part is met as a body of its own",
     BODY,
     "        if (entity instanceof ColliderPartEntity) {",
     "        if (false) {"),
    ("review: a negative half extent is taken as it is",
     ESSHAPE,
     "        return Float.isFinite(value) ? Math.abs(value) : 0f;",
     "        return value;"),
    ("review: a ray starting inside a block is met a thousandth of the way along",
     TRACE,
     "        if (hit.isInside()) {",
     "        if (false) {"),
    ("review: a ray of no length meets what it stands in",
     TRACE,
     "        if (shape == null && length < NO_LENGTH) {\n            return out;\n        }\n",
     ""),
    ("review: a shield met at the same instant as the chest blocks only when it came back first",
     WINDOW,
     "            result = shieldIfAsSoon(results, i, target);\n",
     ""),
    ("review: the last lease back switches the blade off on the spot",
     COLLIDER,
     "        leases--;\n        Body.volumesChanged(host());",
     "        boolean wasOn = isCollisionEnabled();\n        leases--;\n        switchChanged(wasOn);"),
    ("review: a dying body's volumes are still met",
     QUERY,
     "        return !excluded(host) && (host == null || Body.enabled(host) && host.isAlive());",
     "        return !excluded(host) && (host == null || Body.enabled(host));"),
    ("review: damage of not-a-number is dealt",
     ES_DAMAGE,
     "        if (Float.isNaN(amount)) {",
     "        if (false) {"),
    ("review: a listener's not-a-number damage is taken",
     DAMAGE_EVENTS,
     "            if (Float.isNaN(amount)) {",
     "            if (false) {"),
    ("review: thorns name the part the thorned player's blade struck",
     ES_DAMAGE,
     "        if (direct instanceof Player && !source.is(DamageTypes.PLAYER_ATTACK)) {",
     "        if (false) {"),
    ("review: an aim at a dragon's part is not the dragon's damage's",
     VANILLA_HITS,
     "        return struck == victim || struck instanceof PartEntity<?> part && part.getParent() == victim ? hit : null;",
     "        return struck == victim ? hit : null;"),
    ("review: each part of a vanilla multipart is its own target",
     WINDOW,
     "        if (entity instanceof PartEntity<?> part) {\n            return part.getParent();\n        }\n",
     ""),
    ("review: an attack that fails to open keeps what it borrowed",
     ATTACKS,
     "                    window.close();\n                    throw e;",
     "                    throw e;"),
    ("review: a blast counts what it cannot hurt",
     ES_DAMAGE,
     "            if (victim.isInvulnerableTo(source)) {\n                continue;\n            }\n",
     ""),
    ("review: Get Move Ignore Actors lists nobody",
     COLLISION_NODES,
     "            ctx.setOutput(\"entities\", volume == null ? new ArrayList<>() : new ArrayList<>(volume.ignoredWhenOverlapping()));",
     "            ctx.setOutput(\"entities\", new ArrayList<>());"),
    ("review: Clear Move Ignore Actors clears nothing",
     COLLISION_NODES,
     "                volume.clearIgnoredWhenOverlapping();",
     ""),
    ("review: Ignore Component When Moving ignores nothing",
     COLLISION_NODES,
     "                volume.ignoreVolumeWhenOverlapping(otherVolume, flag(ctx, \"shouldIgnore\"));",
     ""),
    ("review: Get Move Ignore Components lists nothing",
     COLLISION_NODES,
     "                    : new ArrayList<ESComponent>(volume.ignoredVolumesWhenOverlapping()));",
     "                    : new ArrayList<ESComponent>());"),
    ("review: Clear Move Ignore Components clears nothing",
     COLLISION_NODES,
     "                volume.clearIgnoredVolumesWhenOverlapping();",
     ""),
    ("review: Is Overlapping Component always says no",
     COLLISION_NODES,
     "                    && volume.isOverlapping(otherVolume));",
     "                    && false);"),
    ("review: Get Overlapping Components counts nothing",
     COLLISION_NODES,
     "            ctx.setOutput(\"count\", found.size());\n        }\n    }\n\n    /** <b>Whether one volume is inside another",
     "            ctx.setOutput(\"count\", 0);\n        }\n    }\n\n    /** <b>Whether one volume is inside another"),
    ("review: an overlap entry hands over no Other Comp",
     COLLIDER,
     "                .param(\"otherComp\", ESComponent.class, \"es.event.param.other_component\", Overlap::otherVolume);",
     "                .param(\"otherComp\", ESComponent.class, \"es.event.param.other_component\", overlap -> null);"),
    ("review: an overlap entry hands over no Overlapped Component",
     COLLIDER,
     "                .param(\"overlappedComponent\", ESComponent.class, \"es.event.param.overlapped_component\", Overlap::volume)",
     "                .param(\"overlappedComponent\", ESComponent.class, \"es.event.param.overlapped_component\", overlap -> null)"),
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
     "        HitResult ours = VanillaHits.nearest(shooter, startVec, endVec, filter, thrown);",
     "        HitResult ours = null;"),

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
    ("es_notify_tracks",
     "finish: the More Actions menu lists no kind, so a registered one cannot be added",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActions.java",
     "            for (AttackActionTypes.Type<?> type : AttackActionTypes.all()) {\n                menu.leaf(",
     "            for (AttackActionTypes.Type<?> type : java.util.List.<AttackActionTypes.Type<?>>of()) {\n"
     "                menu.leaf("),
    ("es_notify_tracks",
     "finish: an action's row shows no fields of its own",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActions.java",
     "            action.buildConfigurator(row);",
     ""),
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
    # ⚠️ A worktree's own runs/client library is nearly empty, and a scenario that needs a rig times
    # out on it unmutated: ES_LDTEST_SEED names the library to seed the shard from (the main checkout's)
    seed = os.environ.get("ES_LDTEST_SEED")
    proc = subprocess.run(_mod.launcher()
                          + ["runParTest", "verifyParTest", "-PldTest=" + scenario,
                             "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                             "--console=plain"]
                          + (["-PldMpSeedFrom=" + seed] if seed else []),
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
