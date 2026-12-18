package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnBody;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.script.*;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Spawning a prefab with what its class exposes on spawn (doc 41 §17.10.9) — Unreal's {@code Spawn Actor from Class}:
 * an exposed variable of the prefab's script is a pin on the node, and the spawned prefab's {@code Begin Play} already
 * reads what the pin gave it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SpawnPrefabGameTest {

    private SpawnPrefabGameTest() {}

    private static final ResourceLocation SPAWNER = ResourceLocation.fromNamespaceAndPath("estest", "spawner");
    private static final ResourceLocation THING = ResourceLocation.fromNamespaceAndPath("estest", "spawned_thing");
    private static final String SPAWNER_SCRIPT = "estest:spawner_script";
    private static final String THING_SCRIPT = "estest:spawned_thing_script";

    /**
     * {@code Begin Play → seenAtBeginPlay = size}. {@code size} is exposed, default 1; {@code tint} is the script's
     * own.
     */
    private static CompoundTag thingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var size = (VariableDeclarationModelBase) model.createVariable("size", float.class, 1f, VariableKind.LOCAL);
        size.setScope(VariableScope.EXPOSED);
        model.createVariable("tint", float.class, 0f, VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        var readSize = model.createVariableNode(size, new Vector2f(200, 150), null, null);
        NodeModel seen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(seen, "varName", "seenAtBeginPlay");
        model.createWire(GraphAuthoring.port(seen, "value", true), readSize.getOutputPort());
        GraphAuthoring.wire(model, begin, "next", seen, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Begin Play → Spawn Prefab(thing, size = 5, at) → spawned = its root}. */
    private static CompoundTag spawnerScript(Vector3d at) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel spawn = GraphAuthoring.addFunction(model, ESObject.class, "spawnPrefab", new Vector2f(300, 0));
        GraphAuthoring.setOption(spawn, "prefabClass", THING.toString());
        GraphAuthoring.setInputConstant(spawn, PinExpansions.pinId("prefabClass", "size"), 5f);
        GraphAuthoring.setInputConstant(spawn, "location", at);
        GraphAuthoring.wire(model, begin, "next", spawn, "trigger");
        NodeModel keep = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(keep, "varName", "spawned");
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, keep, "value");
        GraphAuthoring.wire(model, spawn, "next", keep, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The two prefabs and their scripts; the spawner's script may be missing while it is being drawn. */
    private record Library(@Nullable CompoundTag spawner, CompoundTag thing) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                if (SPAWNER.toString().equals(ref)) {
                    return kind.cast(scripted("Spawner", SPAWNER_SCRIPT));
                }
                return kind.cast(THING.toString().equals(ref) ? scripted("Thing", THING_SCRIPT) : null);
            }
            if (kind == ESAssetKinds.SCRIPT) {
                return kind.cast(SPAWNER_SCRIPT.equals(ref) ? spawner : THING_SCRIPT.equals(ref) ? thing : null);
            }
            return null;
        }

        private static ESObject scripted(String name, String script) {
            ESObject root = new ESObject(name);
            ScriptComponent component = new ScriptComponent();
            component.setScriptRef(script);
            root.addComponent(component);
            return root;
        }
    }

    /**
     * Picking a class whose script has to be read keeps the pins after the class's. The script's exposed variables are
     * read by loading its graph from inside the Spawn Prefab node's own definition, and the nodes that load defined
     * themselves through the context the outer node was still defining in: Location, Rotation, Server Only and
     * Instigator went to the last of them (fixed in LDLib2 {@code 2.2.41.21}). A fresh script, so nothing has been read
     * of it before.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void pickingAClassWhoseScriptIsReadKeepsThePinsAfterIt(GameTestHelper helper) {
        ESAssets.installServer(ESAssets.of(new Library(null, thingScript())));
        var model = new EsScriptGraph().graphModel;
        NodeModel spawn = GraphAuthoring.addFunction(model, ESObject.class, "spawnPrefab", new Vector2f(0, 0));
        GraphAuthoring.setOption(spawn, "prefabClass", THING.toString());
        List<String> pins = new ArrayList<>();
        for (var port : spawn.getInputsByDisplayOrder()) {
            pins.add(port.getPortId());
        }
        assertEq(
                helper,
                "the class's pin in the class's place, and every pin after it",
                List.of(
                        "trigger",
                        PinExpansions.pinId("prefabClass", "size"),
                        "location",
                        "rotation",
                        "serverOnly",
                        "instigator",
                        "body"),
                pins);
        helper.succeed();
    }

    /**
     * A pin on Spawn Prefab sets the spawned script's variable before its Begin Play — and only an exposed variable is
     * a pin: the script's own stay its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnPinSetsTheVariableBeforeBeginPlay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        CompoundTag thing = thingScript();
        // the thing first: the spawner's node draws its pins from it
        ESAssets.installServer(ESAssets.of(new Library(null, thing)));
        List<String> names = SpawnParameters.of(THING, ESAssets.server()).stream()
                .map(SpawnParameters.Parameter::name)
                .toList();
        assertEq(helper, "⭐ the exposed variable is the class's one parameter", List.of("size"), names);
        assertEq(
                helper,
                "with the declaration's default on it",
                1f,
                SpawnParameters.of(THING, ESAssets.server()).get(0).classDefault());

        Vec3 place = helper.absoluteVec(new Vec3(3.5, 2, 3.5));
        Vector3d at = new Vector3d(place.x, place.y, place.z);
        ESAssets.installServer(ESAssets.of(new Library(spawnerScript(at), thing)));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(entity).addESMount(new ESMount("spawner", SPAWNER, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);

        // on the server it stands on a body of its own
        StudioEntity body = null;
        for (StudioEntity candidate : helper.getLevel()
                .getEntities(ESEntities.STUDIO_ENTITY.get(), candidate -> THING.equals(candidate.prefabRef()))) {
            if (candidate.position().distanceToSqr(at.x, at.y, at.z) < 1e-6) {
                body = candidate;
            }
        }
        assertTrue(helper, "the spawner's Begin Play put one up where it said, on a body of its own", body != null);
        try {
            PrefabInstance spawned = ESEntityRuntime.instance(body, ESMount.BODY);
            assertTrue(helper, "its tree built at once", spawned != null);
            ScriptComponent script = spawned.root().getComponent(ScriptComponent.class);
            assertTrue(helper, "running its script", script != null && script.runner() != null);
            // before its body has ticked at all: Unreal's BeginPlay runs inside SpawnActor
            assertEq(
                    helper,
                    "⭐ its Begin Play has run, and read what the pin gave it",
                    5f,
                    script.runner().variable("seenAtBeginPlay"));
            ScriptComponent spawner = ESEntityRuntime.find(entity, ScriptComponent.class);
            assertEq(
                    helper,
                    "and the node handed back its root",
                    spawned.root(),
                    spawner.runner().variable("spawned"));
        } finally {
            if (body != null) {
                body.discard();
            }
            entity.discard();
        }
        helper.succeed();
    }

    // ---- mounting, and taking a mount off ----

    private static final ResourceLocation WEARER = ResourceLocation.fromNamespaceAndPath("estest", "wearer");
    private static final ResourceLocation WORN = ResourceLocation.fromNamespaceAndPath("estest", "worn");
    private static final ResourceLocation ASKER = ResourceLocation.fromNamespaceAndPath("estest", "asker");
    private static final String WEARER_SCRIPT = "estest:wearer_script";
    private static final String WORN_SCRIPT = "estest:worn_script";
    private static final String ASKER_SCRIPT = "estest:asker_script";

    /** Prefabs of one script each, by id. */
    private record Scripted(Map<ResourceLocation, String> prefabs, Map<String, CompoundTag> scripts)
            implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                ResourceLocation id = ResourceLocation.tryParse(ref);
                String script = id == null ? null : prefabs.get(id);
                return script == null ? null : kind.cast(Library.scripted(id.getPath(), script));
            }
            return kind == ESAssetKinds.SCRIPT ? kind.cast(scripts.get(ref)) : null;
        }
    }

    /** {@code Begin Play → Mount Prefab(this body, "worn", WORN) → mounted = its answer}. */
    private static CompoundTag wearerScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        model.createVariable("mounted", boolean.class, false, VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel mount = GraphAuthoring.addFunction(model, ESMount.class, "mountPrefab", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(mount, "mountId", "worn");
        GraphAuthoring.setInputConstant(mount, "prefab", WORN.toString());
        GraphAuthoring.wire(model, begin, "next", mount, "trigger");
        NodeModel keep = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(keep, "varName", "mounted");
        GraphAuthoring.wire(model, mount, MemberNodes.RESULT, keep, "value");
        GraphAuthoring.wire(model, mount, "next", keep, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Begin Play → Destroy Prefab} — the worn prefab takes itself off the moment it begins. */
    private static CompoundTag wornScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel off = GraphAuthoring.addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(300, 0));
        GraphAuthoring.wire(model, begin, "next", off, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Begin Play → spawnedFor = Get Instigator}. */
    private static CompoundTag askerScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        model.createVariable("spawnedFor", Entity.class, null, VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel who = GraphAuthoring.addFunction(model, ESObject.class, "getInstigator", new Vector2f(200, 150));
        NodeModel keep = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(keep, "varName", "spawnedFor");
        GraphAuthoring.wire(model, who, MemberNodes.RESULT, keep, "value");
        GraphAuthoring.wire(model, begin, "next", keep, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Mount Prefab puts a prefab on a body, and Destroy Prefab from inside it takes it off again — the worn prefab's
     * own Begin Play unmounting it, as a health bar that has shown for long enough would.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountedPrefabIsWornAndDestroyPrefabTakesItOff(GameTestHelper helper) {
        ESAssets.installServer(ESAssets.of(new Scripted(
                Map.of(WEARER, WEARER_SCRIPT, WORN, WORN_SCRIPT),
                Map.of(WEARER_SCRIPT, wearerScript(), WORN_SCRIPT, wornScript()))));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        try {
            IESEntity.of(entity).addESMount(new ESMount("wearer", WEARER, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
            ScriptComponent wearer =
                    ESEntityRuntime.instance(entity, "wearer").root().getComponent(ScriptComponent.class);
            assertEq(
                    helper,
                    "the wearer's Begin Play mounted it",
                    true,
                    wearer.runner().variable("mounted"));
            ESMount worn = IESEntity.of(entity).esMount("worn");
            assertTrue(
                    helper,
                    "⭐ the body wears it, as the node said: " + worn,
                    worn != null && WORN.equals(worn.prefab()) && worn.flags() == ESMountFlags.NONE);
            ESLevelRuntime.tick(entity);
            assertTrue(
                    helper,
                    "⭐ and its own Destroy Prefab took it off again",
                    IESEntity.of(entity).esMount("worn") == null);
            assertTrue(helper, "leaving the wearer on", IESEntity.of(entity).esMount("wearer") != null);
        } finally {
            entity.discard();
        }
        helper.succeed();
    }

    /** Get Instigator answers who the prefab was spawned for — read by its own Begin Play, so set before it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void getInstigatorAnswersWhoItWasSpawnedFor(GameTestHelper helper) {
        ESAssets.installServer(
                ESAssets.of(new Scripted(Map.of(ASKER, ASKER_SCRIPT), Map.of(ASKER_SCRIPT, askerScript()))));
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 3));
        StudioEntity body = StudioEntities.spawn(
                helper.getLevel(),
                ASKER,
                helper.absoluteVec(new Vec3(1.5, 2, 1.5)),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                tree -> tree.setInstigator(pig));
        try {
            assertTrue(helper, "it spawned", body != null);
            ScriptComponent script =
                    ESEntityRuntime.instance(body, ESMount.BODY).root().getComponent(ScriptComponent.class);
            assertEq(
                    helper,
                    "⭐ its Begin Play read the one it was spawned for",
                    pig,
                    script.runner().variable("spawnedFor"));
        } finally {
            if (body != null) {
                body.discard();
            }
        }
        helper.succeed();
    }

    /** A prefab with a child a block up and two ahead, and nothing else. */
    private record Plain(ResourceLocation id) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB && id.toString().equals(ref)) {
                ESObject root = new ESObject("Plain");
                ESObject child = new ESObject("Ahead");
                // ahead along its front, -Z (doc 84)
                child.transform().localPosition().set(0f, 1f, -2f);
                root.addChild(child);
                return kind.cast(root);
            }
            return null;
        }
    }

    private static final ResourceLocation PLAIN = ResourceLocation.fromNamespaceAndPath("estest", "plain");
    private static final ResourceLocation FIGHTER = ResourceLocation.fromNamespaceAndPath("estest", "fighter");

    /** A prefab carrying an Ability System on a child, and nothing else. */
    private record Fighter(ResourceLocation id) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB && id.toString().equals(ref)) {
                ESObject root = new ESObject("Fighter");
                ESObject child = new ESObject("Abilities");
                child.addComponent(new AbilitySystemComponent());
                root.addChild(child);
                return kind.cast(root);
            }
            return null;
        }
    }

    /**
     * Spawn Prefab's Body: Auto stands a prefab with an Ability System on a living body and one without on a plain
     * body; Living and Non-living say so whatever the prefab has. A living one can be hurt and killed, keeps Server
     * Only and is not saved, as a plain one; and Destroy Prefab takes it away whole, not just its prefab.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void spawnPrefabsBodyIsLivingAsItSays(GameTestHelper helper) {
        ESAssets.installServer(ESAssets.of(new Plain(PLAIN), new Fighter(FIGHTER)));
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        List<ESObject> spawned = new ArrayList<>();
        try {
            ESObject fighter = ESObject.spawnPrefab(
                    level, PrefabClass.of(FIGHTER), at, new Quaternionf(), true, null, SpawnBody.AUTO);
            ESObject plain = ESObject.spawnPrefab(
                    level, PrefabClass.of(PLAIN), at, new Quaternionf(), false, null, SpawnBody.AUTO);
            ESObject forcedLiving = ESObject.spawnPrefab(
                    level, PrefabClass.of(PLAIN), at, new Quaternionf(), false, null, SpawnBody.LIVING);
            ESObject forcedPlain = ESObject.spawnPrefab(
                    level, PrefabClass.of(FIGHTER), at, new Quaternionf(), false, null, SpawnBody.NON_LIVING);
            for (ESObject each : List.of(fighter, plain, forcedLiving, forcedPlain)) {
                if (each != null) {
                    spawned.add(each);
                }
            }
            assertEq(helper, "all four spawned", 4, spawned.size());
            Entity fighterBody = fighter.tree().host();
            assertTrue(helper, "⭐ Auto, with an Ability System: living", fighterBody instanceof StudioLivingEntity);
            assertTrue(helper, "⭐ Auto, without: not", plain.tree().host() instanceof StudioEntity);
            assertTrue(helper, "⭐ Living: living", forcedLiving.tree().host() instanceof StudioLivingEntity);
            assertTrue(helper, "⭐ Non-living: not", forcedPlain.tree().host() instanceof StudioEntity);

            StudioLivingEntity living = (StudioLivingEntity) fighterBody;
            assertTrue(helper, "a spawned living body is not saved", !living.shouldBeSaved());
            assertTrue(helper, "and keeps Server Only", living.isServerOnly());
            assertTrue(
                    helper,
                    "a living one spawned without it does not",
                    !((StudioLivingEntity) forcedLiving.tree().host()).isServerOnly());
            living.hurt(level.damageSources().generic(), 1000f);
            assertTrue(helper, "⭐ it can be killed", living.isDeadOrDying());

            Entity standing = forcedLiving.tree().host();
            forcedLiving.destroyPrefab();
            assertTrue(helper, "⭐ Destroy Prefab takes the living body away with it", standing.isRemoved());
        } finally {
            for (ESObject each : spawned) {
                if (each.tree() != null && each.tree().host() != null) {
                    each.tree().host().discard();
                }
            }
        }
        helper.succeed();
    }

    /**
     * A body a spawn puts up stands turned as it was told — pitch and roll too — exactly as a tree put in the level by
     * itself would: its objects are where the same placement would have put them. A body nothing drives has only a yaw
     * of its own; the rest is the tilt it holds.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnedBodyStandsTurnedAsItWasTold(GameTestHelper helper) {
        ESAssets.installServer(ESAssets.of(new Plain(PLAIN)));
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        Quaternionf turned = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(35), (float) Math.toRadians(20), (float) Math.toRadians(-15));
        StudioEntity body =
                StudioEntities.spawn(helper.getLevel(), PLAIN, at, turned, StudioEntities.Options.DEFAULT, null);
        PrefabInstance placed =
                PrefabInstance.placedIn(helper.getLevel(), at, turned).instantiate(PLAIN);
        assertTrue(helper, "it spawned, and a placed twin was made to compare with", body != null && placed != null);
        try {
            ESObject ahead = ESEntityRuntime.instance(body, ESMount.BODY)
                    .root()
                    .childObjects()
                    .get(0);
            ESObject twin = placed.root().childObjects().get(0);
            Vec3 there = ahead.levelPosition();
            Vec3 wanted = twin.levelPosition();
            helper.getLevel()
                    .getServer()
                    .sendSystemMessage(
                            Component.literal("[es] turned body: child at " + there + ", placed twin's at " + wanted));
            assertTrue(
                    helper,
                    "⭐ its child stands where the placement puts it: " + there + " vs " + wanted,
                    there.distanceTo(wanted) < 1e-3);
            float angle = ahead.levelRotation()
                    .difference(twin.levelRotation(), new Quaternionf())
                    .angle();
            assertTrue(
                    helper,
                    "and is turned the same way, off by " + Math.toDegrees(angle) + "°",
                    Math.abs(Math.toDegrees(angle)) < 0.1 || Math.abs(Math.toDegrees(angle) - 360) < 0.1);
            // doc 84: the rotation a spawn is told is its root's, read back as it was given — no half turn on either
            Vector3f offset = turned.transform(new Vector3f(0f, 1f, -2f), new Vector3f());
            Vec3 placedAhead = at.add(offset.x, offset.y, offset.z);
            assertTrue(
                    helper,
                    "⭐ the placement turns its tree by the rotation and nothing more: " + wanted + " vs " + placedAhead,
                    wanted.distanceTo(placedAhead) < 1e-3);
            ESObject[] roots = {ESEntityRuntime.instance(body, ESMount.BODY).root(), placed.root()};
            for (ESObject root : roots) {
                float off = (float) Math.toDegrees(root.levelRotation()
                        .difference(turned, new Quaternionf())
                        .angle());
                assertTrue(
                        helper,
                        "⭐ its root reads back the rotation it was told, off by " + off + "° ("
                                + (root == roots[0] ? "the body" : "the placed twin") + ")",
                        off < 0.1f || Math.abs(off - 360f) < 0.1f);
            }
        } finally {
            if (body != null) {
                body.discard();
            }
            if (placed != null) {
                placed.destroy();
            }
        }
        helper.succeed();
    }

    /**
     * What a spawn keeps: a body a spawn puts up is not written with its chunk unless asked, and one kept on the server
     * is told to no player — Unreal's actor with {@code Replicates} off, the per-body form of {@code Marker}'s
     * type-wide tracking range of 0.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnedBodyIsNotSavedAndOneKeptOnTheServerIsToldToNobody(GameTestHelper helper) {
        ESAssets.installServer(ESAssets.of(new Plain(PLAIN)));
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 3, 2.5));
        StudioEntity seen = StudioEntities.spawn(
                helper.getLevel(), PLAIN, at, new Quaternionf(), StudioEntities.Options.DEFAULT, null);
        StudioEntity kept = StudioEntities.spawn(
                helper.getLevel(),
                PLAIN,
                at,
                new Quaternionf(),
                StudioEntities.Options.DEFAULT.withServerOnly(true).withSaved(true),
                null);
        @SuppressWarnings("removal")
        var player = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "both spawned", seen != null && kept != null);
            assertTrue(helper, "⭐ one a spawn puts up for a moment is not saved", !seen.shouldBeSaved());
            assertTrue(helper, "unless asked", kept.shouldBeSaved());
            assertTrue(helper, "⭐ a player near it is told about it", seen.broadcastToPlayer(player));
            assertTrue(helper, "⭐ but not about one kept on the server", !kept.broadcastToPlayer(player));
            StudioEntity command = ESEntities.STUDIO_ENTITY.get().create(helper.getLevel());
            assertTrue(
                    helper,
                    "and a body made any other way is saved and told about, as it was",
                    command != null && command.isSaved() && !command.isServerOnly());
        } finally {
            if (seen != null) {
                seen.discard();
            }
            if (kept != null) {
                kept.discard();
            }
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Destroy Prefab takes a prefab standing by itself out of the world, a worn one off its wearer, and a body's own
     * with the body — Unreal's Destroy Actor, the object's own function: unwired, the script's own prefab.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void destroyPrefabTakesAPlacedPrefabAwayAndAWornOneOff(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel destroy = GraphAuthoring.addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(300, 0));
        GraphAuthoring.wire(model, begin, "next", destroy, "trigger");
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());

        PrefabInstance placed = PrefabInstance.placedIn(
                        helper.getLevel(), helper.absoluteVec(new Vec3(2, 2, 2)), new Quaternionf())
                .adopt(new ESObject("placed"));
        runBeginPlay(script, placed.root());
        assertTrue(helper, "the prefab standing by itself is gone", placed.isDestroyed());

        ESGameTestHelpers.buildFloor(helper);
        // a pig wearing one: the mount comes off, the pig stays
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        MoverPrefabs.give(pig);
        PrefabInstance onPig = ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT);
        assertTrue(
                helper, "the pig wears it", onPig != null && IESEntity.of(pig).esMount(MoverPrefabs.MOUNT) != null);
        runBeginPlay(script, onPig.root());
        assertTrue(helper, "a worn one is taken off", IESEntity.of(pig).esMount(MoverPrefabs.MOUNT) == null);
        assertTrue(helper, "and its wearer stays", pig.isAlive());
        pig.discard();

        // a body's own — a StudioEntity's body mount — goes with the body, as an actor's root does
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        MoverPrefabs.give(entity);
        runBeginPlay(script, entity.movement().owner());
        assertTrue(helper, "the body went with it", !entity.isAlive());
        helper.succeed();
    }

    private static void runBeginPlay(CompoundTag script, ESObject owner) {
        var runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(owner, null, 0f, null), runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
    }

    /**
     * Taking a tree down never gives its level a runtime back. A level unloading takes its runtime out first, and a
     * tree it destroys may take another down (a target actor its reticle): asking for the runtime there made a fresh
     * one for the level going away, and kept that world alive for the rest of the process.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingATreeDownMakesNoRuntimeForItsLevel(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        assertTrue(helper, "the nether is loaded", nether != null);
        int levels = ESLevelRuntime.activeLevelCount();
        PrefabInstance tree =
                PrefabInstance.placedIn(nether, Vec3.ZERO, new Quaternionf()).adopt(new ESObject("never placed"));
        LocalPrefabs.destroy(tree);
        assertTrue(helper, "it is gone", tree.isDestroyed());
        assertEq(helper, "and no level gained a runtime by it", levels, ESLevelRuntime.activeLevelCount());
        helper.succeed();
    }
}
