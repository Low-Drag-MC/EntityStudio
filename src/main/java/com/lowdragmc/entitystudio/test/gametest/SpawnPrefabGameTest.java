package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsSpawnNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.SpawnClassPins;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Spawning a prefab with what its class exposes on spawn</b> (doc 41 §17.10.9) — Unreal's
 * {@code Spawn Actor from Class}: an exposed variable of the prefab's script is a pin on the node, and the
 * spawned prefab's {@code Begin Play} already reads what the pin gave it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SpawnPrefabGameTest {

    private SpawnPrefabGameTest() {
    }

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
    private static CompoundTag spawnerScript(Vector3f at) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel spawn = GraphAuthoring.addNode(model, EsSpawnNodes.SpawnPrefab.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(spawn, SpawnClassPins.CLASS_OPTION, THING.toString());
        GraphAuthoring.setInputConstant(spawn, "size", 5f);
        GraphAuthoring.setInputConstant(spawn, "location", at);
        GraphAuthoring.wire(model, begin, "next", spawn, "trigger");
        NodeModel keep = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(keep, "varName", "spawned");
        GraphAuthoring.wire(model, spawn, "spawned", keep, "value");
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
     * ⭐⭐ <b>A pin on Spawn Prefab sets the spawned script's variable before its Begin Play</b> — and only an
     * exposed variable is a pin: the script's own stay its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnPinSetsTheVariableBeforeBeginPlay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        CompoundTag thing = thingScript();
        // the thing first: the spawner's node draws its pins from it
        ESAssets.installServer(ESAssets.of(new Library(null, thing)));
        List<String> names = SpawnParameters.of(THING, ESAssets.server()).stream()
                .map(SpawnParameters.Parameter::name).toList();
        assertEq(helper, "⭐ the exposed variable is the class's one parameter", List.of("size"), names);
        assertEq(helper, "with the declaration's default on it", 1f,
                SpawnParameters.of(THING, ESAssets.server()).get(0).classDefault());

        Vector3f at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(3.5, 2, 3.5)).toVector3f();
        ESAssets.installServer(ESAssets.of(new Library(spawnerScript(at), thing)));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(entity).addESMount(new ESMount("spawner", SPAWNER, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);

        PrefabInstance spawned = null;
        for (PrefabInstance placed : LocalPrefabs.in(helper.getLevel())) {
            if (THING.equals(placed.prefabRef()) && placed.placedPosition().distanceToSqr(at.x, at.y, at.z) < 1e-6) {
                spawned = placed;
            }
        }
        assertTrue(helper, "the spawner's Begin Play put one up where it said", spawned != null);
        try {
            ScriptComponent script = spawned.root().getComponent(ScriptComponent.class);
            assertTrue(helper, "running its script", script != null && script.runner() != null);
            assertEq(helper, "⭐ its Begin Play read what the pin gave it", 5f,
                    script.runner().variable("seenAtBeginPlay"));
            ScriptComponent spawner = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(entity,
                    ScriptComponent.class);
            assertEq(helper, "and the node handed back its root", spawned.root(),
                    spawner.runner().variable("spawned"));
        } finally {
            LocalPrefabs.destroy(spawned);
            entity.discard();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Taking a tree down never gives its level a runtime back</b> — a level unloading takes its runtime out
     * first, and a tree it destroys may take another down (a target actor its reticle): asking for the runtime there
     * made a fresh one for the level going away, and kept that world alive for the rest of the process.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takingATreeDownMakesNoRuntimeForItsLevel(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        assertTrue(helper, "the nether is loaded", nether != null);
        int levels = ESLevelRuntime.activeLevelCount();
        PrefabInstance tree = PrefabInstance.placedIn(nether, Vec3.ZERO, new Quaternionf())
                .adopt(new ESObject("never placed"));
        LocalPrefabs.destroy(tree);
        assertTrue(helper, "it is gone", tree.isDestroyed());
        assertEq(helper, "and no level gained a runtime by it", levels, ESLevelRuntime.activeLevelCount());
        helper.succeed();
    }
}
