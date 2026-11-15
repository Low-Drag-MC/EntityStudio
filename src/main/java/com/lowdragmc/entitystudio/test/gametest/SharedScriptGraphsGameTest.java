package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HealthBarPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabClass;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/** A saved script graph read once and shared by its runners (doc 66 §6.1); a template copied without re-serializing. */
@GameTestHolder(EntityStudio.MODID)
public class SharedScriptGraphsGameTest {

    /** On Begin Play: {@code name} = Get Object Name of the object it runs on. */
    private static CompoundTag namesItsObject() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f());
        NodeModel name = GraphAuthoring.addFunction(model, ESObject.class, "getObjectName", new Vector2f(200, 120));
        NodeModel set = setFrom(model, "name", name, "returnValue", 400, 0);
        GraphAuthoring.wire(model, begin, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void run(EsScriptRunner runner, ESObject on) {
        runner.execute(
                ScriptContext.of(on, null, 0.05f, null), runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void runnersOverOneSavedGraphShareItAndKeepTheirRunsApart(GameTestHelper helper) {
        CompoundTag saved = namesItsObject();
        EsScriptRunner first = EsScriptRunner.of(saved);
        EsScriptRunner second = EsScriptRunner.of(saved);
        assertTrue(helper, "both runners loaded", first != null && second != null);
        assertTrue(helper, "one graph read for both", first.graph() == second.graph());
        assertTrue(helper, "and marked shared", first.graph().isShared());
        assertTrue(helper, "read on this thread", SharedScriptGraphs.isRead(saved, Thread.currentThread()));

        // interleaved, so a member node's call state left by one run would be what the other reads
        ESObject alpha = new ESObject("alpha");
        ESObject beta = new ESObject("beta");
        run(first, alpha);
        run(second, beta);
        run(first, alpha);
        assertEq(helper, "the first runner read its own object", "alpha", first.variable("name"));
        assertEq(helper, "the second its own", "beta", second.variable("name"));
        assertTrue(helper, "neither gave up", !first.hasFailed() && !second.hasFailed());

        EsScriptRunner resaved = EsScriptRunner.of(saved.copy());
        assertTrue(helper, "a save — a new tag — is read afresh", resaved.graph() != first.graph());
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherThreadReadsACopyOfItsOwn(GameTestHelper helper) {
        CompoundTag saved = namesItsObject();
        EsScriptGraph here = SharedScriptGraphs.get(saved, EsScriptGraph::new);
        EsScriptGraph there;
        try {
            there = CompletableFuture.supplyAsync(() -> SharedScriptGraphs.get(saved, EsScriptGraph::new))
                    .get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        assertTrue(helper, "another thread's copy is its own", there != here);
        assertTrue(
                helper,
                "this thread's stays the one it had",
                SharedScriptGraphs.get(saved, EsScriptGraph::new) == here);
        assertTrue(
                helper,
                "a graph read for a named thread is that thread's",
                SharedScriptGraphs.get(saved, EsScriptGraph::new, Thread.currentThread()) == here);
        helper.succeed();
    }

    /** A Spawn Prefab's class is a choice saved as a plain string: found on the graph read, for a preload to follow. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnedClassIsFoundOnTheReadGraph(GameTestHelper helper) {
        EsScriptGraph authored = new EsScriptGraph();
        var model = authored.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f());
        NodeModel spawn = GraphAuthoring.addFunction(model, ESObject.class, "spawnPrefab", new Vector2f(300, 0));
        GraphAuthoring.setOption(spawn, "prefabClass", "estest:minion");
        GraphAuthoring.wire(model, begin, "next", spawn, "trigger");
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());

        EsScriptGraph read = SharedScriptGraphs.get(saved, EsScriptGraph::new);
        assertEq(
                helper,
                "the spawned class",
                List.of("estest:minion"),
                MemberNodes.choicesFor(read.graphModel, PrefabClass.class));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTemplateCopiesAsItWouldSerialized(GameTestHelper helper) {
        ESObject template = BuiltInPrefabs.instantiate(HealthBarPrefab.PREFAB);
        assertTrue(
                helper,
                "the health bar is built in",
                template != null && !template.components().isEmpty());
        ESObject once = template.copyTemplate();
        ESObject twice = template.copyTemplate();
        assertEq(helper, "a copy reads as the plain copy does", template.copy().serialize(), once.serialize());
        assertEq(helper, "and the second as the first", once.serialize(), twice.serialize());
        assertTrue(
                helper,
                "each copy is its own tree",
                once != twice
                        && once.components().getFirst() != twice.components().getFirst());
        // what a copy is handed is its own: changing one copy leaves the next untouched
        once.setName("changed");
        once.components().getFirst().deserialize(new CompoundTag());
        assertEq(
                helper,
                "a later copy still reads as the template",
                template.copy().serialize(),
                template.copyTemplate().serialize());
        helper.succeed();
    }
}
