package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot;
import com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The components' script members, through a graph</b> (doc 47) — what the camera, the arm, the renderers and the
 * clip player hand a script, and what a hit's and a damage's run answer. The tables are checked whole in
 * {@link ScriptMembersGameTest}; this is that a call lands on the component it names and does what it says.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComponentMembersGameTest {

    private static final float EPS = 1e-4f;
    private static final GameplayTag HEAVY = GameplayTag.of("attack.heavy");
    private static final GameplayTag LAUNCH = GameplayTag.of("data.launch");

    private ComponentMembersGameTest() {}

    private static StudioEntity body(GameTestHelper helper) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static CompoundTag beginPlay(BiConsumer<CustomGraphModelImpl, NodeModel> build) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        build.accept(model, GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f()));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static EsScriptRunner run(
            GameTestHelper helper, ESObject owner, CompoundTag script, @Nullable Object extra) {
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(owner, null, 0.05f, extra), runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        return runner;
    }

    private static NodeModel set(
            CustomGraphModelImpl model, NodeModel after, Class<?> owner, String property, Object value, float x) {
        NodeModel set = GraphAuthoring.addSetter(model, owner, property, new Vector2f(x, 0));
        GraphAuthoring.setInputConstant(set, MemberNodes.VALUE, value);
        GraphAuthoring.wire(model, after, "next", set, "trigger");
        return set;
    }

    private static NodeModel call(
            CustomGraphModelImpl model, NodeModel after, Class<?> owner, String function, float x) {
        NodeModel call = GraphAuthoring.addFunction(model, owner, function, new Vector2f(x, 0));
        GraphAuthoring.wire(model, after, "next", call, "trigger");
        return call;
    }

    private static NodeModel keep(
            CustomGraphModelImpl model, NodeModel after, String var, NodeModel from, String port, float x) {
        NodeModel kept = setFrom(model, var, from, port, x, 0);
        GraphAuthoring.wire(model, after, "next", kept, "trigger");
        return kept;
    }

    /**
     * ⭐ <b>A graph zooms the arm, widens the lens, picks the slot a renderer draws and holds the clip</b> — each Set
     * on the component of that kind under the script's object, read back off the component itself; and the item a
     * renderer draws comes out as a copy, so the graph holding it cannot change the picture.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphSetsTheArmTheLensTheRenderersAndTheClip(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper);
        ESObject root = entity.movement().owner();
        SpringArmComponent arm = root.addComponent(new SpringArmComponent());
        CameraComponent lens = root.addComponent(new CameraComponent());
        ItemRendererComponent held = root.addComponent(new ItemRendererComponent());
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        held.setStack(sword);
        InventoryRendererComponent worn = root.addComponent(new InventoryRendererComponent());
        AnimationComponent clip = root.addComponent(new AnimationComponent());

        EsScriptRunner runner = run(
                helper,
                root,
                beginPlay((model, begin) -> {
                    NodeModel zoom = set(model, begin, SpringArmComponent.class, "targetArmLength", 7f, 200);
                    NodeModel fixed = set(model, zoom, SpringArmComponent.class, "followViewRotation", false, 400);
                    NodeModel shoulder =
                            set(model, fixed, SpringArmComponent.class, "socketOffset", new Vector3f(1, 2, 3), 600);
                    NodeModel wide = set(model, shoulder, CameraComponent.class, "fieldOfView", 50f, 800);
                    NodeModel slot =
                            set(model, wide, InventoryRendererComponent.class, "slot", EntityItemSlot.CONTAINER, 1000);
                    NodeModel index = set(model, slot, InventoryRendererComponent.class, "containerSlot", 3, 1200);
                    NodeModel rate = set(model, index, AnimationComponent.class, "speed", 2f, 1400);
                    NodeModel pause = call(model, rate, AnimationComponent.class, "pause", 1600);
                    NodeModel scrub = call(model, pause, AnimationComponent.class, "setPosition", 1800);
                    GraphAuthoring.setInputConstant(scrub, "inPos", 0.5f);
                    NodeModel item = GraphAuthoring.addGetter(
                            model, ItemRendererComponent.class, "item", new Vector2f(2000, 200));
                    NodeModel keptItem = keep(model, scrub, "item", item, MemberNodes.VALUE, 2000);
                    NodeModel playing = GraphAuthoring.addFunction(
                            model, AnimationComponent.class, "isPlaying", new Vector2f(2200, 200));
                    NodeModel keptPlaying = keep(model, keptItem, "playing", playing, MemberNodes.RESULT, 2200);
                    NodeModel at = GraphAuthoring.addFunction(
                            model, AnimationComponent.class, "getPosition", new Vector2f(2400, 200));
                    keep(model, keptPlaying, "position", at, MemberNodes.RESULT, 2400);
                }),
                null);

        assertEq(helper, "the arm reaches further", 7f, arm.targetArmLength, EPS);
        assertTrue(helper, "and stopped following the view", !arm.followViewRotation);
        assertEq(helper, "its end sits over the shoulder", new Vector3f(1, 2, 3), arm.socketOffset);
        assertEq(helper, "the lens widened", 50f, lens.fov, EPS);
        assertEq(helper, "the renderer draws a container slot", EntityItemSlot.CONTAINER, worn.slot());
        assertEq(helper, "the fourth", 3, worn.containerSlot());
        assertEq(helper, "the clip plays twice as fast", 2f, clip.playRate(), EPS);
        assertTrue(helper, "held", !clip.isPlaying());
        assertEq(helper, "at half a second", 0.5f, clip.getTime(), EPS);
        assertEq(helper, "which the graph reads back", false, runner.variable("playing"));
        assertEq(helper, "and so is where", 0.5f, ((Number) runner.variable("position")).floatValue(), EPS);
        assertTrue(
                helper,
                "the graph read the sword: " + runner.variable("item"),
                runner.variable("item") instanceof ItemStack read && ItemStack.matches(read, sword));
        ((ItemStack) runner.variable("item")).setCount(5);
        assertEq(
                helper,
                "⚠️ and a copy of it: the picture did not change with it",
                1,
                held.stack().getCount());
        entity.discard();
        helper.succeed();
    }

    /**
     * ⭐ <b>A graph resizes the body it walks in</b> — Set Body Size, the step height and the collision profile,
     * each worn by the entity at once rather than at the mover's next tick, and read back through the getters,
     * the scaled one with the body's own scale in it.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aGraphResizesTheBodyItWalksIn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        net.minecraft.world.entity.animal.Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
            root.addComponent(new BodyShapeComponent());
            return root;
        });
        BodyShapeComponent shape =
                com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(pig, BodyShapeComponent.class);
        assertTrue(helper, "the pig wears the body", shape != null);
        pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE)
                .setBaseValue(2.0);

        run(
                helper,
                shape.owner(),
                beginPlay((model, begin) -> {
                    NodeModel size = call(model, begin, BodyShapeComponent.class, "setBodySize", 200);
                    // a tag pin's constant is the tag's name, as the picker saves it
                    GraphAuthoring.setInputConstant(size, "tag", GameplayTag.NONE.name());
                    GraphAuthoring.setInputConstant(size, "width", 0.8f);
                    GraphAuthoring.setInputConstant(size, "height", 1.1f);
                    GraphAuthoring.setInputConstant(size, "eyeHeight", 0.9f);
                    NodeModel crouch = call(model, size, BodyShapeComponent.class, "setBodyHeight", 400);
                    GraphAuthoring.setInputConstant(
                            crouch, "tag", com.lowdragmc.entitystudio.core.movement.MoverTags.IS_CROUCHING.name());
                    GraphAuthoring.setInputConstant(crouch, "height", 0.7f);
                    NodeModel override = set(model, crouch, BodyShapeComponent.class, "overrideStepHeight", true, 600);
                    NodeModel step = set(model, override, BodyShapeComponent.class, "stepHeight", 1.5f, 800);
                    NodeModel profile = call(model, step, BodyShapeComponent.class, "setCollisionProfileName", 1000);
                    GraphAuthoring.setInputConstant(profile, "profile", CollisionProfiles.NO_COLLISION);
                }),
                null);

        assertEq(helper, "the standing box is the new one, worn at once", 0.8f * 2f, pig.getBbWidth(), EPS);
        assertEq(helper, "its height", 1.1f * 2f, pig.getBbHeight(), EPS);
        assertEq(helper, "its eyes", 0.9f * 2f, pig.getEyeHeight(), EPS);
        assertEq(
                helper,
                "the crouch box changed and left its width alone",
                0.6f,
                shape.getBodyWidth(com.lowdragmc.entitystudio.core.movement.MoverTags.IS_CROUCHING),
                EPS);
        assertEq(
                helper,
                "to the height it was given",
                0.7f,
                shape.getBodyHeight(com.lowdragmc.entitystudio.core.movement.MoverTags.IS_CROUCHING),
                EPS);
        assertEq(
                helper,
                "the scaled height has the body's scale in it",
                2.2f,
                shape.getScaledBodyHeight(GameplayTag.NONE),
                EPS);
        assertEq(
                helper,
                "the body steps the height it was given",
                1.5,
                pig.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT),
                EPS);
        assertEq(
                helper,
                "and answers queries on the profile it was put on",
                CollisionProfiles.NO_COLLISION,
                com.lowdragmc.entitystudio.runtime.collision.Body.profileOf(pig).id());

        CompoundTag reading = beginPlay((model, begin) -> {
            NodeModel height = GraphAuthoring.addFunction(
                    model, BodyShapeComponent.class, "getScaledBodyHeight", new Vector2f(200, 200));
            GraphAuthoring.setInputConstant(height, "tag", GameplayTag.NONE.name());
            NodeModel kept = keep(model, begin, "height", height, MemberNodes.RESULT, 200);
            NodeModel name = GraphAuthoring.addFunction(
                    model, BodyShapeComponent.class, "getCollisionProfileName", new Vector2f(400, 200));
            keep(model, kept, "profile", name, MemberNodes.RESULT, 400);
        });
        EsScriptRunner read = run(helper, shape.owner(), reading, null);
        assertEq(helper, "a graph reads the scaled height", 2.2f, ((Number) read.variable("height")).floatValue(), EPS);
        assertEq(helper, "and the profile", CollisionProfiles.NO_COLLISION, read.variable("profile"));
        pig.discard();
        helper.succeed();
    }

    /**
     * ⭐ <b>A hit's run and a damage's run answer their own questions</b> — the attack's tags and Set By Caller rows
     * from the hit, and Set Damage / Get Damage / Cancel Damage on the damage being offered — and nothing else's: the
     * same graph with no hit behind it answers the defaults.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aHitsAndADamagesRunAnswerTheirOwnQuestions(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = body(helper);
        ESObject root = entity.movement().owner();
        CompoundTag asking = beginPlay((model, begin) -> {
            NodeModel heavy =
                    GraphAuthoring.addFunction(model, CombatLibrary.class, "hitHasAttackTag", new Vector2f(200, 200));
            GraphAuthoring.setInputConstant(heavy, "tagToCheck", "attack");
            NodeModel keptHeavy = keep(model, begin, "heavy", heavy, MemberNodes.RESULT, 200);
            NodeModel launch = GraphAuthoring.addFunction(
                    model, CombatLibrary.class, "getHitSetByCallerMagnitude", new Vector2f(400, 200));
            GraphAuthoring.setInputConstant(launch, "dataTag", LAUNCH.name());
            GraphAuthoring.setInputConstant(launch, "defaultIfNotFound", 1f);
            NodeModel keptLaunch = keep(model, keptHeavy, "launch", launch, MemberNodes.RESULT, 400);
            NodeModel carries = GraphAuthoring.addFunction(
                    model, CombatLibrary.class, "hitHasSetByCallerMagnitude", new Vector2f(600, 200));
            GraphAuthoring.setInputConstant(carries, "dataTag", LAUNCH.name());
            keep(model, keptLaunch, "carries", carries, MemberNodes.RESULT, 600);
        });
        AttackActions actions = new AttackActions().setByCaller(LAUNCH, 8f);
        actions.attackTags.add(HEAVY);
        Hit hit = Hit.on(
                entity,
                null,
                entity.position(),
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(entity, null, "Slam", 1, 0, actions, true));
        EsScriptRunner answered = run(helper, root, asking, hit);
        assertEq(helper, "the attack is heavy, which is an attack", true, answered.variable("heavy"));
        assertEq(helper, "and carries its launch", 8f, ((Number) answered.variable("launch")).floatValue(), EPS);
        assertEq(helper, "and says so", true, answered.variable("carries"));
        EsScriptRunner none = run(helper, root, asking, null);
        assertEq(helper, "no hit behind the run: no tag", false, none.variable("heavy"));
        assertEq(helper, "the default", 1f, ((Number) none.variable("launch")).floatValue(), EPS);
        assertEq(helper, "and no row", false, none.variable("carries"));

        CompoundTag guarding = beginPlay((model, begin) -> {
            NodeModel halve = call(model, begin, DamageEvents.Incoming.class, "setDamage", 200);
            GraphAuthoring.setInputConstant(halve, "amount", 4f);
            NodeModel now =
                    GraphAuthoring.addFunction(model, DamageEvents.Incoming.class, "getDamage", new Vector2f(400, 200));
            NodeModel kept = keep(model, halve, "now", now, MemberNodes.RESULT, 400);
            NodeModel negative = call(model, kept, DamageEvents.Incoming.class, "setDamage", 600);
            GraphAuthoring.setInputConstant(negative, "amount", -3f);
            NodeModel floor =
                    GraphAuthoring.addFunction(model, DamageEvents.Incoming.class, "getDamage", new Vector2f(800, 200));
            NodeModel keptFloor = keep(model, negative, "floor", floor, MemberNodes.RESULT, 800);
            call(model, keptFloor, DamageEvents.Incoming.class, "cancelDamage", 1000);
        });
        var victim = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 1));
        DamageEvents.Incoming incoming = new DamageEvents.Incoming(
                DamageEvents.Info.of(victim, victim.damageSources().generic(), 8f));
        EsScriptRunner guarded = run(helper, root, guarding, incoming);
        assertEq(
                helper,
                "Get Damage reads what Set Damage left",
                4f,
                ((Number) guarded.variable("now")).floatValue(),
                EPS);
        assertEq(
                helper,
                "⚠️ never below zero — a negative blow would heal",
                0f,
                ((Number) guarded.variable("floor")).floatValue(),
                EPS);
        assertTrue(helper, "and it was refused", incoming.cancelled());
        victim.discard();
        entity.discard();
        helper.succeed();
    }
}
