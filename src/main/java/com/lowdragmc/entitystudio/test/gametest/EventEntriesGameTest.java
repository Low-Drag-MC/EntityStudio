package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>An event entry is a subscription</b> (doc 41 §6.6) — the new entries run on the body they are
 * about, through the same delegates Java subscribes to: the body that <i>walked into</i> something,
 * the body that <i>dealt</i> damage. Both are the halves that had no entry at all.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventEntriesGameTest {

    private EventEntriesGameTest() {}

    private static final String BATCH = "event_entries";
    private static final String SCRIPT_REF = "estest:event_entries";
    private static final String CLOSING_REF = "estest:event_entries_closing";

    /** What the events below said as they were closed. */
    private static final List<String> CLOSED = new ArrayList<>();

    /**
     * Events another mod declares with a subscriber of its own — one whose subscription breaks as it is closed, one
     * that says it was — heard on the script's own body's ability system. Their text is Tag Changed's, so the check that
     * every declared event has its text holds with them registered.
     */
    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> CLOSE_BREAKS =
            closingEvent("estest:close_breaks", () -> {
                throw new UnsubscribeBreaks();
            });

    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> CLOSE_HEARD =
            closingEvent("estest:close_heard", () -> CLOSED.add("the other closed"));

    private static com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> closingEvent(
            String id, Runnable onClose) {
        var like = AbilitySystemComponent.ON_TAG_CHANGED;
        return com.lowdragmc.entitystudio.runtime.event.ESEvent.builder(
                        id, like.label(), AbilitySystemComponent.class, Object.class)
                .docs(like.docs())
                .category(like.category())
                .providedBy(like.providedBy())
                .subscriber((source, listener) -> onClose::run)
                .locator(like.locator())
                .build();
    }

    /** What {@link #CLOSE_BREAKS} breaks with — a class of this file's own. */
    private static final class UnsubscribeBreaks extends IllegalStateException {
        UnsubscribeBreaks() {
            super("an unsubscribe that breaks");
        }
    }

    private static NodeModel set(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel node = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(node, "varName", var);
        GraphAuthoring.wire(model, from, port, node, "value");
        GraphAuthoring.wire(model, from, "next", node, "trigger");
        return node;
    }

    /** {@code On Actor Begin/End Overlap → met / left}, {@code On Instigated Any Damage → dealt / victim}. */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ACTOR_BEGIN_OVERLAP, new Vector2f(0, 0));
        set(model, "met", begin, "other", 300, 0);
        NodeModel end = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ACTOR_END_OVERLAP, new Vector2f(0, 200));
        set(model, "left", end, "other", 300, 200);
        NodeModel dealt = GraphAuthoring.addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.collision.Body.ON_INSTIGATED_ANY_DAMAGE,
                new Vector2f(0, 400));
        NodeModel amount = set(model, "dealt", dealt, "amount", 300, 400);
        NodeModel victim = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 400));
        GraphAuthoring.setOption(victim, "varName", "victim");
        GraphAuthoring.wire(model, dealt, "victim", victim, "value");
        GraphAuthoring.wire(model, amount, "next", victim, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A pig carrying the script and nothing else — no volume of its own. */
    private static ScriptComponent scripted(GameTestHelper helper, Pig pig) {
        // built once: a fresh tag per call reads as "the author saved"
        return scripted(helper, pig, new AtomicReference<>(script()));
    }

    /** The same, with the library answering whatever {@code saved} holds — a new tag is a save. */
    private static ScriptComponent scripted(GameTestHelper helper, Pig pig, AtomicReference<CompoundTag> saved) {
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? saved.get() : null),
                root -> {
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(SCRIPT_REF);
                    root.addComponent(script);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the pig carries its script", script != null);
        // the entries subscribe on the component's first ticks
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "which resolved", script.runner() != null);
        return script;
    }

    /**
     * ⭐⭐⭐ <b>The body that walked in runs its own {@code On Actor Begin Overlap}</b> — with no volume
     * of its own and nothing on the trigger's tree listening for it. Then {@code On Actor End Overlap}
     * when it leaves.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBodyThatWalkedInRunsItsOwnActorOverlap(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig cloud = pig(helper, new BlockPos(4, 2, 4));
        Pig walker = pig(helper, new BlockPos(11, 2, 11));
        ColliderGameTest.mounted(helper, cloud, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 1.5f;
            volume.offset().set(0f, 0f, 0f);
            volume.setProfile(CollisionProfiles.TRIGGER);
            volume.setGenerateOverlapEvents(true);
        });
        ScriptComponent script = scripted(helper, walker);

        walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ());
        for (int i = 0; i < 3; i++) {
            tick(cloud);
            frameThenTick(walker);
        }
        assertEq(
                helper,
                "the walker's script heard what it walked into",
                cloud,
                script.runner().variable("met"));

        walker.moveTo(cloud.getX() + 7, cloud.getY(), cloud.getZ() + 7);
        for (int i = 0; i < 3; i++) {
            tick(cloud);
            frameThenTick(walker);
        }
        assertEq(helper, "and what it left", cloud, script.runner().variable("left"));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The body that dealt damage runs {@code On Instigated Any Damage}</b> — Unreal's
     * {@code OnInstigatedAnyDamage} — for damage dealt by Minecraft's own path, not only ours.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBodyThatDealtDamageRunsOnInstigatedAnyDamage(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = pig(helper, new BlockPos(4, 2, 4));
        Pig victim = pig(helper, new BlockPos(7, 2, 4));
        ScriptComponent script = scripted(helper, attacker);

        assertTrue(helper, "the hurt landed", victim.hurt(victim.damageSources().mobAttack(attacker), 3f));
        assertEq(
                helper,
                "the attacker's script heard how much it dealt",
                3f,
                ((Number) script.runner().variable("dealt")).floatValue(),
                1e-4f);
        assertEq(helper, "and to whom", victim, script.runner().variable("victim"));
        helper.succeed();
    }

    // ---- the gate (doc 41 §17.5 C2): a poison cloud ------------------------------------------------

    private static final String CLOUD_REF = "estest:poison_cloud";
    private static final String CLOUD_VOLUME = "Cloud";

    /**
     * Unreal's {@code APainCausingVolume}, as an author would build it here: {@code Begin Play → Set
     * Timer by Event(pulse, 1 s, looping)}; {@code pulse → For Each(Get Overlapping Actors) → Apply
     * Damage(item, 1, magic)} — a bite a second to whatever the cloud holds (magic, because Minecraft
     * gives poison no knockback and a cloud that shoved its victims out would not be one).
     */
    private static CompoundTag poisonCloud() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel timer = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.TimerLibrary.class,
                "setTimerByEvent",
                new Vector2f(300, 0));
        GraphAuthoring.wire(
                model, GraphAuthoring.addCreateEvent(model, "pulse", new Vector2f(100, 150)), "event", timer, "event");
        GraphAuthoring.setInputConstant(timer, "time", 1f);
        GraphAuthoring.setInputConstant(timer, "looping", true);
        GraphAuthoring.wire(model, begin, "next", timer, "trigger");

        NodeModel pulse = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(pulse, "name", "pulse");
        NodeModel inside = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.class,
                "getOverlappingActors",
                new Vector2f(0, 500));
        NodeModel each = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode.class, new Vector2f(300, 300));
        GraphAuthoring.wire(model, pulse, "next", each, "in");
        GraphAuthoring.wire(
                model, inside, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, each, "list");
        NodeModel bite = GraphAuthoring.addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(600, 300));
        GraphAuthoring.setInputConstant(bite, "baseDamage", 1f);
        GraphAuthoring.setInputConstant(bite, "damageType", "minecraft:magic");
        GraphAuthoring.wire(model, each, "body", bite, "trigger");
        GraphAuthoring.wire(model, each, "item", bite, "damagedActor");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐⭐ <b>The gate: a poison cloud</b> (doc 41 §17.5 C2) — an ordinary pig walks into it and is
     * told so once, loses a heart a second while it stays, and is told once that it left, after which
     * the cloud leaves it alone. Built from the pieces an author has: a trigger, a script, a timer.
     *
     * <p>⚠️ "A second" is read off the ticks the health went down on, not off a total: a total of
     * three passes as easily for three bites in one tick as for one bite every twenty.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPoisonCloudTellsAPigOnceEachWayAndBitesItEverySecond(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig cloud = pig(helper, new BlockPos(4, 2, 4));
        Pig pig = pig(helper, new BlockPos(11, 2, 11));
        cloud.setNoAi(true);
        pig.setNoAi(true);
        CompoundTag tag = poisonCloud();
        var blueprint = giveBlueprint(
                cloud,
                clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true), ref -> CLOUD_REF.equals(ref) ? tag : null),
                root -> {
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(CLOUD_REF);
                    root.addComponent(script);
                    var carrier = new com.lowdragmc.entitystudio.runtime.prefab.ESObject(CLOUD_VOLUME);
                    carrier.addComponent(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.trigger(
                            EsShape.sphere(1.5f)));
                    root.addChild(carrier);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        tick(cloud);
        assertTrue(helper, "the cloud's script resolved", script != null && script.runner() != null);

        List<String> told = new ArrayList<>();
        var in = com.lowdragmc.entitystudio.runtime.collision.Body.of(pig)
                .onBeginOverlap(o -> told.add("+" + o.other().getId()));
        var out = com.lowdragmc.entitystudio.runtime.collision.Body.of(pig)
                .onEndOverlap(o -> told.add("-" + o.other().getId()));
        List<Integer> bitten = new ArrayList<>();
        try {
            pig.moveTo(cloud.getX(), cloud.getY(), cloud.getZ() + 0.5);
            float health = pig.getHealth();
            for (int i = 0; i < 70; i++) {
                tick(cloud);
                tick(pig);
                if (pig.getHealth() < health) {
                    assertEq(helper, "one heart a bite", health - 1f, pig.getHealth(), 1e-4f);
                    bitten.add(i);
                    health = pig.getHealth();
                }
            }
            assertEq(helper, "the pig was told it walked in, once", List.of("+" + cloud.getId()), told);
            assertTrue(helper, "it was bitten while inside, at least three times: " + bitten, bitten.size() >= 3);
            for (int i = 1; i < bitten.size(); i++) {
                assertEq(helper, "a second apart: " + bitten, 20, bitten.get(i) - bitten.get(i - 1));
            }

            pig.moveTo(cloud.getX() + 7, cloud.getY(), cloud.getZ() + 7);
            float outside = pig.getHealth();
            for (int i = 0; i < 50; i++) {
                tick(cloud);
                tick(pig);
            }
            assertEq(helper, "told once that it left", List.of("+" + cloud.getId(), "-" + cloud.getId()), told);
            assertEq(helper, "and the cloud left it alone after that", outside, pig.getHealth(), 1e-4f);
        } finally {
            in.close();
            out.close();
        }
        helper.succeed();
    }

    // ---- entries are subscriptions: when they subscribe, and what they are owed ------------------

    /**
     * ⭐⭐ <b>A script that starts while its body is already inside something is told it is</b> — after
     * its Begin Play, as Unreal tells a freshly spawned actor what it is already touching
     * ({@code UpdateInitialOverlaps}, {@code Actor.cpp:4801}).
     *
     * <p>⚠️ Without it the script hears the end of an overlap it never heard begin — the entity-level
     * begin went out before the script had subscribed, and is never sent again while the two stay.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptThatStartsInsideATriggerIsToldItIsInside(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig cloud = pig(helper, new BlockPos(4, 2, 4));
        Pig walker = pig(helper, new BlockPos(11, 2, 11));
        cloud.setNoAi(true);
        walker.setNoAi(true);
        ColliderGameTest.mounted(helper, cloud, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 1.5f;
            volume.offset().set(0f, 0f, 0f);
            volume.setProfile(CollisionProfiles.TRIGGER);
            volume.setGenerateOverlapEvents(true);
        });
        walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ() + 0.5);
        for (int i = 0; i < 3; i++) {
            tick(cloud);
        }
        assertTrue(
                helper,
                "the two overlap before the walker has any script",
                com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).isOverlapping(cloud));

        ScriptComponent script = scripted(helper, walker);
        assertEq(
                helper,
                "the script was told on starting",
                cloud,
                script.runner().variable("met"));
        helper.succeed();
    }

    /**
     * ⭐ <b>An overlap that ends during Begin Play is heard neither beginning nor ending</b> — it was owed as a
     * begin, told after Begin Play, and its end strikes it off. Told the end alone, a script counting what it
     * stands in went below zero; Unreal has no such case, nothing overlapping before BeginPlay.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlapEndedDuringBeginPlayIsHeardNeitherWay(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        overlapEndedDuringBeginPlay(helper);
    }

    private static void overlapEndedDuringBeginPlay(GameTestHelper helper) {
        buildFloor(helper);
        Pig cloud = pig(helper, new BlockPos(4, 2, 4));
        Pig walker = pig(helper, new BlockPos(11, 2, 11));
        cloud.setNoAi(true);
        walker.setNoAi(true);
        ColliderGameTest.mounted(helper, cloud, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 1.5f;
            volume.offset().set(0f, 0f, 0f);
            volume.setProfile(CollisionProfiles.TRIGGER);
            volume.setGenerateOverlapEvents(true);
        });
        walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ() + 0.5);
        for (int i = 0; i < 3; i++) {
            tick(cloud);
        }
        assertTrue(
                helper,
                "the two overlap before the walker has any script",
                com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).isOverlapping(cloud));
        try {
            ScriptComponent script = scripted(helper, walker, new AtomicReference<>(leavingScript()));
            assertTrue(
                    helper,
                    "Begin Play took the walker out of collision",
                    !com.lowdragmc.entitystudio.runtime.collision.Body.of(walker)
                            .isCollisionEnabled());
            assertEq(helper, "never told it began", null, script.runner().variable("met"));
            assertEq(helper, "nor that it ended", null, script.runner().variable("left"));
        } finally {
            com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).setCollisionEnabled(true);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The tree changing shape under an open overlap does not tell the script it began again</b> — the
     * sources are looked for again, and one still there keeps its subscription and what it was already told.
     *
     * <p>⚠️ Subscribing everything afresh owed every open overlap once more, and a script counting what it
     * stands in counted the one it was in twice.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theTreeChangingShapeDoesNotTellAnOpenOverlapAgain(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.succeed();
            return;
        }
        buildFloor(helper);
        Pig cloud = pig(helper, new BlockPos(4, 2, 4));
        Pig walker = pig(helper, new BlockPos(11, 2, 11));
        cloud.setNoAi(true);
        walker.setNoAi(true);
        ColliderGameTest.mounted(helper, cloud, volume -> {
            volume.shape().kind = EsShape.Kind.SPHERE;
            volume.shape().radius = 1.5f;
            volume.offset().set(0f, 0f, 0f);
            volume.setProfile(CollisionProfiles.TRIGGER);
            volume.setGenerateOverlapEvents(true);
        });
        walker.moveTo(cloud.getX(), cloud.getY(), cloud.getZ() + 0.5);
        for (int i = 0; i < 3; i++) {
            tick(cloud);
        }
        ScriptComponent script = scripted(helper, walker, new AtomicReference<>(countingScript()));
        assertEq(helper, "told once that it is inside", 1f, begins(script), 1e-4f);

        script.owner().root().addChild(new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Late"));
        for (int i = 0; i < 3; i++) {
            tick(cloud);
            frameThenTick(walker);
        }
        assertTrue(
                helper,
                "still inside",
                com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).isOverlapping(cloud));
        assertEq(helper, "the tree grew under the overlap and it was not told again", 1f, begins(script), 1e-4f);
        helper.succeed();
    }

    private static float begins(ScriptComponent script) {
        return script.runner().variable("begins") instanceof Number n ? n.floatValue() : 0f;
    }

    /** {@code On Actor Begin Overlap → begins = begins + 1}. */
    private static CompoundTag countingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ACTOR_BEGIN_OVERLAP, new Vector2f(0, 0));
        var begins = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "begins",
                        float.class,
                        0f,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var read = model.createVariableNode(begins, new Vector2f(0, 200), null, null);
        NodeModel add = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new Vector2f(200, 200));
        model.createWire(
                GraphAuthoring.port(add, com.lowdragmc.kilagraph.graph.core.PortIds.in(1), true), read.getOutputPort());
        GraphAuthoring.setInputConstant(add, com.lowdragmc.kilagraph.graph.core.PortIds.in(2), 1f);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(set, "varName", "begins");
        GraphAuthoring.wire(model, add, "out", set, "value");
        GraphAuthoring.wire(model, begin, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>Every declared event has its text</b> — its name, its filters', its pins' and its description.
     * The Event node draws all of it from the declaration, so the language checks that read node classes
     * never see any of it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void everyDeclaredEventHasItsText(GameTestHelper helper) {
        java.util.Set<String> keys = AnimGraphGameTest.langKeys(helper);
        List<String> missing = new ArrayList<>();
        for (var event : com.lowdragmc.entitystudio.runtime.event.ESEvents.all()) {
            need(keys, event.label(), missing);
            need(keys, event.category(), missing);
            need(keys, event.side().translationKey(), missing);
            if (event.providedBy() == null) {
                missing.add(event.id() + " says nothing of what raises it");
            } else {
                need(keys, event.providedBy(), missing);
            }
            // what an author reads about where the script finds it
            if (event.locator().describe().getContents()
                    instanceof net.minecraft.network.chat.contents.TranslatableContents where) {
                need(keys, where.getKey(), missing);
            }
            // the ? beside the event list opens every pin's and every filter's own line
            for (var filter : event.filters()) {
                need(keys, filter.label(), missing);
                need(keys, event.docs() + ".filter." + filter.name(), missing);
            }
            for (var param : event.params()) {
                need(keys, param.label(), missing);
                need(keys, event.docs() + ".out." + param.name(), missing);
            }
            need(keys, event.docs() + ".tooltip", missing);
        }
        assertTrue(helper, "every event's text is in en_us.json, missing " + missing, missing.isEmpty());
        helper.succeed();
    }

    private static void need(java.util.Set<String> keys, String key, List<String> missing) {
        if (!keys.contains(key) && !missing.contains(key)) {
            missing.add(key);
        }
    }

    /** {@code Begin Play → Set Actor Enable Collision(off)}, and the two overlap entries of {@link #script()}. */
    private static CompoundTag leavingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel play = GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel off = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.collision.Body.class,
                "setActorEnableCollision",
                new Vector2f(300, 0));
        GraphAuthoring.wire(model, play, "next", off, "trigger");
        GraphAuthoring.setInputConstant(off, "enabled", false);
        NodeModel begin = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ACTOR_BEGIN_OVERLAP, new Vector2f(0, 200));
        set(model, "met", begin, "other", 300, 200);
        NodeModel end = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_ACTOR_END_OVERLAP, new Vector2f(0, 400));
        set(model, "left", end, "other", 300, 400);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A script saved over is subscribed once, and a switched-off one not at all</b> — every
     * rebuild of the runner drops what the last one subscribed before subscribing again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptSavedOverListensOnceAndASwitchedOffOneNotAtAll(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = pig(helper, new BlockPos(4, 2, 4));
        Pig victim = pig(helper, new BlockPos(7, 2, 4));
        var saved = new AtomicReference<>(script());
        ScriptComponent script = scripted(helper, attacker, saved);
        var events = com.lowdragmc.entitystudio.runtime.collision.Body.events(attacker);
        assertTrue(helper, "it listens", events != null && events.instigatedAnyDamage.size() == 1);

        saved.set(script()); // a new tag: what the library hands out when the author saves
        frameThenTick(attacker);
        assertEq(helper, "saved over, it listens once, not twice", 1, events.instigatedAnyDamage.size());
        assertTrue(helper, "the hurt landed", victim.hurt(victim.damageSources().mobAttack(attacker), 3f));
        assertEq(helper, "and the new graph heard it", victim, script.runner().variable("victim"));

        script.setEnabled(false);
        assertEq(helper, "switched off, it listens to nothing", 0, events.instigatedAnyDamage.size());
        helper.succeed();
    }

    /**
     * ⭐ <b>The first event after a save runs the saved graph</b> — the handler reads its entries after
     * the runner has resolved, which is where the save is noticed.
     *
     * <p>⚠️ Read before, it held the old graph's nodes, and ran them on the new runner.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theFirstEventAfterASaveRunsTheSavedGraph(GameTestHelper helper) {
        buildFloor(helper);
        Pig attacker = pig(helper, new BlockPos(4, 2, 4));
        Pig victim = pig(helper, new BlockPos(7, 2, 4));
        var saved = new AtomicReference<>(onlyDealt());
        ScriptComponent script = scripted(helper, attacker, saved);

        saved.set(script()); // saved over with a graph that also writes the victim — no tick in between
        assertTrue(helper, "the hurt landed", victim.hurt(victim.damageSources().mobAttack(attacker), 3f));
        assertEq(helper, "the saved graph ran", victim, script.runner().variable("victim"));
        helper.succeed();
    }

    /** {@code On Instigated Any Damage → dealt}, and nothing about the victim. */
    private static CompoundTag onlyDealt() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel dealt = GraphAuthoring.addEvent(
                model, com.lowdragmc.entitystudio.runtime.collision.Body.ON_INSTIGATED_ANY_DAMAGE, new Vector2f(0, 0));
        set(model, "dealt", dealt, "amount", 300, 0);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️ <b>A script switched off lets go of every event it hears whatever one's unsubscribe throws</b> — said once by
     * the side and the event, as Bind Event's are, and the rest go on: the other event let go of, and the script's own
     * going — its tasks — after. One that threw used to leave the rest subscribed and stop the script's going there.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptLetsGoOfEveryEventItHearsWhateverOnesUnsubscribeThrows(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(CLOSE_BREAKS);
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(CLOSE_HEARD);
        CLOSED.clear();
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // the one that breaks first: what is subscribed is let go of in the graph's order
        GraphAuthoring.addEvent(model, CLOSE_BREAKS, new Vector2f(0, 0));
        GraphAuthoring.addEvent(model, CLOSE_HEARD, new Vector2f(0, 200));
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> CLOSING_REF.equals(ref) ? saved : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(CLOSING_REF);
                    root.addComponent(scripted);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "the script resolved", script.runner() != null);
        List<String> told = new ArrayList<>();
        assertTrue(helper, "and holds a task", script.beginTask(() -> told.add("its task let go of")));
        boolean threw = false;
        try {
            script.setEnabled(false);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ nothing came out of its switching off", !threw);
        assertEq(helper, "⭐ the other event let go of", List.of("the other closed"), CLOSED);
        assertEq(helper, "⭐ and the script's going went on", List.of("its task let go of"), told);
        assertTrue(
                helper,
                "the throw said by the side and the event",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("script-event-close-threw-server-"
                        + CLOSE_BREAKS.id() + "#" + UnsubscribeBreaks.class.getName()));
        pig.discard();
        helper.succeed();
    }
}
