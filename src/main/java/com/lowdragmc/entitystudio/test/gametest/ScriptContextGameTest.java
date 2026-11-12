package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.ScriptNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.NetRole;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListSizeNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>What a script knows about where it runs</b> (doc 24 §5): the {@code ScriptContext} behind
 * every run, the {@code ScriptComponent} that starts runs on its lifecycle and tick, and the
 * {@code es:script} notify handler that starts one from a clip.
 *
 * <p>All on the server, which is the one side a GameTest has. Every "is server" here therefore
 * answers yes; the client answers — autonomous versus simulated, the remote exit of
 * {@code Switch Has Authority} — are the multi-client scenario's to make.
 *
 * <p>GameTests rather than JUnit for the same reason as {@link PlayerScriptGameTest}: building a
 * KilaGraph blueprint needs the node registry, which comes from the ModList annotation scan.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptContextGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "script_context");
    private static final String MOUNT = "body";
    private static final String SCRIPT_REF = "estest:context_script";
    private static final float EPS = 1e-4f;

    private ScriptContextGameTest() {}

    // ---- the script every test here observes through its variables ----

    /**
     * {@code Begin Play} records where it ran; {@code Tick} counts; {@code End Play} says so. The
     * variables are the only output a script has that touches nothing in the world, and
     * {@link EsScriptRunner#variable} is the window onto them.
     */
    private static CompoundTag contextScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // Begin Play -> phase="begun" -> role -> server -> host -> hostOk -> Switch Has Authority
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel phaseBegun = setConstant(model, "phase", "begun", 200, 0);
        GraphAuthoring.wire(model, begin, "next", phaseBegun, "trigger");
        // begins = begins + 1, so a second Begin Play is visible even after Tick overwrote phase
        var begins = (VariableDeclarationModelBase) model.createVariable(
                "begins", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readBegins = model.createVariableNode(begins, new Vector2f(200, -150), null, null);
        NodeModel addBegin = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(300, -150));
        model.createWire(GraphAuthoring.port(addBegin, PortIds.in(1), true), readBegins.getOutputPort());
        GraphAuthoring.setInputConstant(addBegin, PortIds.in(2), 1f);
        NodeModel setBegins = setFrom(model, "begins", addBegin, "out", 300, 0);
        GraphAuthoring.wire(model, phaseBegun, "next", setBegins, "trigger");
        NodeModel role = GraphAuthoring.addFunction(model, ScriptContext.class, "getNetRole", new Vector2f(200, 150));
        NodeModel setRole = setFrom(model, "role", role, MemberNodes.RESULT, 400, 0);
        GraphAuthoring.wire(model, setBegins, "next", setRole, "trigger");
        NodeModel server = GraphAuthoring.addFunction(model, ScriptContext.class, "isServer", new Vector2f(400, 150));
        NodeModel setServer = setFrom(model, "server", server, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, setRole, "next", setServer, "trigger");
        NodeModel host =
                GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(600, 150));
        NodeModel setHost = setFrom(model, "host", host, MemberNodes.RESULT, 800, 0);
        GraphAuthoring.wire(model, setServer, "next", setHost, "trigger");
        // a getter has no ok of its own, as Unreal's have none: its result, asked whether there is one
        NodeModel hostOk = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(800, 150));
        GraphAuthoring.wire(model, host, MemberNodes.RESULT, hostOk, "in");
        NodeModel setHostOk = setFrom(model, "hostOk", hostOk, "out", 1000, 0);
        GraphAuthoring.wire(model, setHost, "next", setHostOk, "trigger");
        NodeModel sw = GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(1200, 0));
        GraphAuthoring.wire(model, setHostOk, "next", sw, "trigger");
        NodeModel onAuthority = setConstant(model, "branch", "authority", 1400, -60);
        NodeModel onRemote = setConstant(model, "branch", "remote", 1400, 60);
        GraphAuthoring.wire(model, sw, "authority", onAuthority, "trigger");
        GraphAuthoring.wire(model, sw, "remote", onRemote, "trigger");

        // Tick -> phase="ticked" -> ticks = ticks + 1 -> dt = Delta Seconds
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 400));
        NodeModel phaseTicked = setConstant(model, "phase", "ticked", 200, 400);
        GraphAuthoring.wire(model, tick, "next", phaseTicked, "trigger");
        var ticks = (VariableDeclarationModelBase) model.createVariable(
                "ticks", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readTicks = model.createVariableNode(ticks, new Vector2f(200, 550), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(400, 550));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readTicks.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel setTicks = setFrom(model, "ticks", add, "out", 600, 400);
        GraphAuthoring.wire(model, phaseTicked, "next", setTicks, "trigger");
        NodeModel delta =
                GraphAuthoring.addFunction(model, ScriptContext.class, "deltaSeconds", new Vector2f(600, 550));
        NodeModel setDelta = setFrom(model, "dt", delta, MemberNodes.RESULT, 800, 400);
        GraphAuthoring.wire(model, setTicks, "next", setDelta, "trigger");

        // End Play -> phase="ended"
        NodeModel end = GraphAuthoring.addNode(model, EsScriptNodes.EndPlay.class, new Vector2f(0, 800));
        NodeModel phaseEnded = setConstant(model, "phase", "ended", 200, 800);
        GraphAuthoring.wire(model, end, "next", phaseEnded, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code var = "constant"}. Set Var's value pin is untyped and has no embedded constant, so the
     * constant rides in on a String node's typed input — Trim, which hands it back unchanged.
     */
    private static NodeModel setConstant(CustomGraphModelImpl model, String var, String value, float x, float y) {
        NodeModel literal = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode.class, new Vector2f(x, y + 120));
        GraphAuthoring.setInputConstant(literal, "in", value);
        return setFrom(model, var, literal, "out", x, y);
    }

    /** {@code var = from.port}. */
    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** Whether a member's result is something — its {@code out}: a function has no ok of its own, as Unreal's have none. */
    private static NodeModel some(CustomGraphModelImpl model, NodeModel member, float x, float y) {
        NodeModel check = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(x, y));
        GraphAuthoring.wire(model, member, MemberNodes.RESULT, check, "in");
        return check;
    }

    /** How many a member's list result holds — its {@code size}. */
    private static NodeModel howMany(CustomGraphModelImpl model, NodeModel member, float x, float y) {
        NodeModel size = GraphAuthoring.addNode(model, ListSizeNode.class, new Vector2f(x, y));
        GraphAuthoring.wire(model, member, MemberNodes.RESULT, size, "list");
        return size;
    }

    // ---- an entity wearing the script ----

    /** A library holding one prefab — a mover and the script — and the script itself. */
    /**
     * Exposed variables (design doc 24 §12.3 item 5). A script declares {@code speed} in the
     * blackboard's Exposed scope with a default of 2 and a private {@code hidden}; the instance
     * reads the default until the component is given its own value, which the running script
     * sees on the next read. The value survives the component's NBT, and a component rebuilt from
     * it starts its script with the value in place. The private variable cannot be set from
     * outside.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExposedVariableIsTheInstancesToSet(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(exposedScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent component = scriptOf(helper, entity);
        EsScriptRunner runner = component.runner();
        assertEq(
                helper,
                "the script reads the declaration's default",
                2f,
                ((Number) runner.variable("seen")).floatValue(),
                EPS);
        assertTrue(
                helper,
                "nothing overridden yet",
                component.overriddenVariables().isEmpty());

        component.setVariable("speed", 5f);
        assertEq(
                helper,
                "the component remembers its value",
                5f,
                ((Number) component.variableOverride("speed")).floatValue(),
                EPS);
        ESLevelRuntime.tick(entity);
        assertEq(
                helper,
                "and the running script reads it on the next tick",
                5f,
                ((Number) runner.variable("seen")).floatValue(),
                EPS);

        component.setVariable("hidden", 9f);
        assertTrue(
                helper,
                "a private variable is refused: " + component.overriddenVariables(),
                !component.overriddenVariables().contains("hidden"));
        ESLevelRuntime.tick(entity);
        assertEq(
                helper,
                "and the script still reads its own",
                1f,
                ((Number) runner.variable("hiddenSeen")).floatValue(),
                EPS);

        CompoundTag saved = component.serialize();
        ScriptComponent copy = new ScriptComponent();
        copy.deserialize(saved);
        assertEq(
                helper,
                "the value survives the component's NBT",
                5f,
                ((Number) copy.variableOverride("speed")).floatValue(),
                EPS);

        // a second body whose script component is rebuilt from that NBT starts with the value in place
        StudioEntity rebuilt = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        installServer(new Library(exposedScript(), saved));
        IESEntity.of(rebuilt).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(rebuilt);
        ScriptComponent second = scriptOf(helper, rebuilt);
        assertEq(
                helper,
                "a component rebuilt from the NBT starts its script with the value",
                5f,
                ((Number) second.runner().variable("seen")).floatValue(),
                EPS);

        component.setVariable("speed", null);
        assertTrue(
                helper,
                "cleared, the instance has no value of its own again",
                component.overriddenVariables().isEmpty());
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "and the script is back on the default, as a Float",
                runner.variable("seen") instanceof Float f && Math.abs(f - 2f) < EPS);

        // the editor's undo restores the live component from NBT: the store must follow the
        // restore, both ways — the value comes back, and a restore with no value clears it
        component.deserialize(saved);
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "restored from the NBT that held 5, the running script reads 5 again",
                runner.variable("seen") instanceof Float f && Math.abs(f - 5f) < EPS);
        ScriptComponent blank = new ScriptComponent();
        blank.setScriptRef(SCRIPT_REF); // the same script, no values — what an undo past the edit restores
        component.deserialize(blank.serialize());
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "restored from an NBT with no values, it reads the default again: " + runner.variable("seen"),
                runner.variable("seen") instanceof Float f && Math.abs(f - 2f) < EPS);
        helper.succeed();
    }

    /** Tick → seen = speed (exposed, default 2), hiddenSeen = hidden (private, default 1). */
    private static CompoundTag exposedScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var speed = (VariableDeclarationModelBase) model.createVariable(
                "speed", float.class, 2f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        speed.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        var hidden = (VariableDeclarationModelBase) model.createVariable(
                "hidden", float.class, 1f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        var readSpeed = model.createVariableNode(speed, new Vector2f(200, 150), null, null);
        NodeModel setSeen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(setSeen, "varName", "seen");
        model.createWire(GraphAuthoring.port(setSeen, "value", true), readSpeed.getOutputPort());
        GraphAuthoring.wire(model, tick, "next", setSeen, "trigger");
        var readHidden = model.createVariableNode(hidden, new Vector2f(400, 150), null, null);
        NodeModel setHiddenSeen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(setHiddenSeen, "varName", "hiddenSeen");
        model.createWire(GraphAuthoring.port(setHiddenSeen, "value", true), readHidden.getOutputPort());
        GraphAuthoring.wire(model, setSeen, "next", setHiddenSeen, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A reference variable (design doc 24 §12.3 item 6): an exposed {@code weapon} of type Object.
     * Unset it reads null — no default to fall back to. Given an object of the tree, the running
     * script reads that object; the component keeps it as a reference by uuid, which is what its
     * NBT carries and what follows the prefab's uuid remap when it is copied.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExposedObjectVariableIsAReferenceIntoTheTree(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(referenceScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent component = scriptOf(helper, entity);
        EsScriptRunner runner = component.runner();
        ESObject weapon = new ESObject("weapon");
        component.owner().addChild(weapon);
        ESLevelRuntime.tick(entity);
        // ⚠️ all three at once: KilaGraph used to throw on a variable whose declared default is
        // null (DataResult.result() on a null success), which took the whole script down — the
        // read after it never ran and the runner went silent for good. Fixed in KilaGraph
        // 21.1.0.13.1; this is what would come back.
        assertTrue(
                helper,
                "unset, the script reads null and keeps running (failed=" + runner.hasFailed() + ", label="
                        + runner.variable("seenLabel") + ")",
                runner.variable("seenWeapon") == null
                        && !runner.hasFailed()
                        && "".equals(runner.variable("seenLabel")));

        component.setVariable("weapon", weapon);
        assertTrue(
                helper,
                "the component keeps it as a reference to the object: " + component.variableOverride("weapon"),
                component.variableOverride("weapon")
                                instanceof com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef ref
                        && weapon.uuid().equals(ref.target()));
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "and the running script reads the object itself (store has " + runner.variable("weapon")
                        + ", script saw " + runner.variable("seenWeapon") + ", resolve gives "
                        + ((com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef) component.variableOverride("weapon"))
                                .resolve(component.owner().root())
                        + ")",
                runner.variable("seenWeapon") == weapon);

        CompoundTag saved = component.serialize();
        ScriptComponent copy = new ScriptComponent();
        copy.deserialize(saved);
        assertTrue(
                helper,
                "the reference survives the component's NBT",
                copy.variableOverride("weapon") instanceof com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef ref
                        && weapon.uuid().equals(ref.target()));

        // a reference to an object this tree does not hold — somebody else's, or one that was
        // deleted — reads as nothing rather than as whatever happens to match
        component.setVariable(
                "weapon", new com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef(new ESObject("elsewhere")));
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "a reference no object of this tree answers to reads null",
                runner.variable("seenWeapon") == null);

        component.setVariable("weapon", weapon);
        component.setVariable("weapon", null);
        assertTrue(
                helper,
                "cleared, nothing of its own is left",
                component.overriddenVariables().isEmpty());
        ESLevelRuntime.tick(entity);
        assertTrue(helper, "and the script reads null", runner.variable("seenWeapon") == null);

        // the tree changed shape after the reference was resolved: the store follows
        component.setVariable("weapon", weapon);
        ESLevelRuntime.tick(entity);
        assertTrue(helper, "set again, the script reads the object", runner.variable("seenWeapon") == weapon);
        weapon.setParent(null, false);
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "the object taken out of the tree, the script no longer gets it: " + runner.variable("seenWeapon"),
                runner.variable("seenWeapon") == null);
        component.owner().addChild(weapon);
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "put back, it reads it again without anybody re-setting it",
                runner.variable("seenWeapon") == weapon);
        helper.succeed();
    }

    /**
     * A reference saved in a prefab names the <b>template's</b> object; every instance gets its own
     * copy of the tree, and its script must read its own copy — not the template's object, not null.
     * The copy keeps the ids ({@code ESObject.copy}), so the saved reference already names the
     * instance's own object when resolved against the instance: this is that, end to end.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedReferencePointsAtEachInstancesOwnCopy(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        ESObject templateWeapon = new ESObject("weapon");
        // a live component to author the saved NBT with: a reference to the template's weapon
        StudioEntity author = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(referenceScript()));
        IESEntity.of(author).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(author);
        ScriptComponent authoring = scriptOf(helper, author);
        authoring.setVariable("weapon", new com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef(templateWeapon));
        CompoundTag saved = authoring.serialize();

        StudioEntity instance = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 4));
        installServer(new Library(referenceScript(), saved, root -> root.addChild(templateWeapon), null));
        IESEntity.of(instance).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(instance);
        ScriptComponent component = scriptOf(helper, instance);
        ESObject copy = component.owner().findByName("weapon");
        assertTrue(helper, "the instance has its own copy of the weapon", copy != null && copy != templateWeapon);
        assertTrue(
                helper,
                "and the reference names it: "
                        + ((com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef) component.variableOverride("weapon"))
                                .target(),
                copy.uuid()
                        .equals(((com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef)
                                        component.variableOverride("weapon"))
                                .target()));
        ESLevelRuntime.tick(instance);
        assertTrue(
                helper,
                "so the instance's script reads its own copy, seen="
                        + component.runner().variable("seenWeapon"),
                component.runner().variable("seenWeapon") == copy);
        helper.succeed();
    }

    /**
     * Another object's exposed variable through the target pin (design doc 24 §12.3): a script on
     * the root writes and reads {@code speed} of the script on {@code brain}; the brain's own
     * script reads the written value on its next tick; the brain's private variable is refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherObjectsExposedVariableIsReachedThroughTheTarget(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        // the brain's script goes into the library first: the root's script is authored against
        // it — its Set Script Variable names the asset, and the value pin's type comes from there
        CompoundTag brainTag = brainScript();
        installServer(new Library(new CompoundTag(), null, null, brainTag));
        CompoundTag cross = crossScript();
        installServer(new Library(cross, null, null, brainTag));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        ScriptComponent brain = root.owner().findByName("brain").getComponent(ScriptComponent.class);
        assertTrue(helper, "the brain's script resolved", brain.runner() != null);
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "the root wrote the brain's speed and the brain's own script reads 7: "
                        + brain.runner().variable("seen"),
                brain.runner().variable("seen") instanceof Float f && Math.abs(f - 7f) < EPS);
        assertTrue(
                helper,
                "and the root reads it back through the same target: "
                        + root.runner().variable("peek"),
                root.runner().variable("peek") instanceof Float f && Math.abs(f - 7f) < EPS);
        assertEq(
                helper,
                "a write cast to a script the brain does not run was refused",
                false,
                root.runner().variable("castOk"));
        assertEq(
                helper,
                "the brain's private variable was refused",
                false,
                root.runner().variable("hiddenOk"));
        assertTrue(
                helper,
                "and left alone",
                brain.runner().variable("hiddenSeen") instanceof Float f && Math.abs(f - 1f) < EPS);
        assertTrue(
                helper,
                "the write was for the game, not the asset: nothing was saved on the brain's component",
                brain.overriddenVariables().isEmpty());

        // and the root switches the brain's script off through Get Component → Set Component Enabled
        root.writeVariable("switchOff", true);
        ESLevelRuntime.tick(entity);
        assertTrue(helper, "the brain's script component is off", !brain.isEnabled());
        Object ticks = brain.runner().variable("ticks");
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "and its Tick no longer runs", ticks, brain.runner().variable("ticks"));
        helper.succeed();
    }

    /**
     * The rest of the object and component kit (design doc 24 §12.9): a path into the tree, the
     * list forms, the index among several components of one type, the enabled read, the way back
     * from a component to its object. The tree: root (this script) → brain (two script components)
     * → hand.
     */
    /**
     * The latent nodes (design doc 24 §14) on the tree's timers, on the tick clock, before the
     * components: {@code Delay} completes once its seconds have passed and ignores a trigger while
     * pending; {@code Retriggerable Delay} fed every tick never completes; {@code Delay Until Next
     * Tick} completes on the next tick, before that tick's components. The whole thing on an
     * entity, through the runtime's tick, with nothing hand-fired.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLatentNodesWaitOnTheTreesTimersAndComeBackOnATick(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(latentScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // tick 1: Begin Play arms the 0.3 s delay and the next-tick one
        ScriptComponent root = scriptOf(helper, entity);
        EsScriptRunner runner = root.runner();
        assertTrue(helper, "Begin Play ran", "yes".equals(runner.variable("begun")));
        assertTrue(
                helper,
                "and nothing latent completed in the same run: " + runner.variable("delayed"),
                runner.variable("delayed") == null && runner.variable("nextTickAt") == null);
        // the two Begin Play waits, and the two the first Tick armed
        assertEq(
                helper,
                "the tree holds the four timers the first tick set",
                4,
                root.owner().tree().timers().size());
        ESLevelRuntime.tick(entity); // tick 2: the timers run first, then the components
        assertEq(
                helper,
                "Delay Until Next Tick came back on tick 2, before that tick's Tick ran (ticks was still 1)",
                1f,
                ((Number) runner.variable("nextTickAt")).floatValue(),
                EPS);
        for (int i = 3; i <= 6; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertTrue(helper, "0.25 s in, the 0.3 s delay has not completed", runner.variable("delayed") == null);
        ESLevelRuntime.tick(entity); // tick 7: 0.30 s of timer time since it was set
        assertTrue(helper, "0.30 s in, it has", "yes".equals(runner.variable("delayed")));
        for (int i = 8; i <= 20; i++) {
            ESLevelRuntime.tick(entity);
        }
        // Tick arms a 0.2 s Delay every tick; while one is pending the trigger is ignored, so it
        // completes once per 0.2 s and re-arms on the Tick that follows: ticks 5, 9, 13, 17
        assertEq(
                helper,
                "a Delay triggered every tick completes once per wait, not once per trigger",
                4f,
                ((Number) runner.variable("delayCount")).floatValue(),
                EPS);
        assertTrue(
                helper,
                "a Retriggerable Delay triggered every tick never completes: " + runner.variable("retriggered"),
                runner.variable("retriggered") == null);

        // the Java API the nodes are shells over, on the same tree and the same clock
        Object owner = new Object();
        int[] hits = new int[1];
        com.lowdragmc.entitystudio.runtime.prefab.ESTimers timers =
                root.owner().tree().timers();
        timers.set(owner, 0.1f, () -> hits[0]++);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "not yet", 0, hits[0]);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "a Java timer on the tree fires on the runtime's tick", 1, hits[0]);

        // switching the script off retires its graph, and what it was waiting for with it
        int pending = timers.size();
        root.setEnabled(false);
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "the retired graph's timers were cleared (" + pending + " -> " + timers.size() + ")",
                timers.size() < pending);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A Delay whose Completed leads back into it waits again</b> — Unreal's "every N seconds" loop. The run its
     * wait came back in still carries the resume, and a node that took it a second time completed at once, round
     * and round: the Do Once in the loop is what makes that a failure here rather than a hung server.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDelayLoopedBackIntoItselfWaitsAgain(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(delayLoopScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // Begin Play arms the 0.1 s delay
        EsScriptRunner runner = scriptOf(helper, entity).runner();
        java.util.function.DoubleSupplier loops =
                () -> runner.variable("loops") instanceof Number n ? n.doubleValue() : 0;
        for (int i = 0; i < 20 && loops.getAsDouble() < 1; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(helper, "the first wait came back", 1f, (float) loops.getAsDouble(), EPS);
        for (int i = 0; i < 20 && loops.getAsDouble() < 2; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(helper, "and the wait it went back into came back later", 2f, (float) loops.getAsDouble(), EPS);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        entity.discard();
        helper.succeed();
    }

    /** Begin Play → Delay(0.1) → loops += 1 → Do Once → back into the Delay. */
    private static CompoundTag delayLoopScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var loops = (VariableDeclarationModelBase) model.createVariable(
                "loops", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(delay, "duration", 0.1f);
        GraphAuthoring.wire(model, begin, "next", delay, "trigger");
        var readLoops = model.createVariableNode(loops, new Vector2f(300, 150), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(400, 150));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readLoops.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel count = setFrom(model, "loops", add, "out", 400, 0);
        GraphAuthoring.wire(model, delay, "completed", count, "trigger");
        NodeModel once = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.DoOnceNode.class, new Vector2f(600, 0));
        GraphAuthoring.wire(model, count, "next", once, "in");
        GraphAuthoring.wire(model, once, "out", delay, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Begin Play → begun = "yes" → Delay(0.3) → delayed = "yes"; a second Begin Play → Delay Until
     * Next Tick → nextTickAt = ticks; Tick → ticks += 1 → Delay(0.2) → delayCount += 1;
     * Tick → Retriggerable Delay(0.2) → retriggered = "yes".
     */
    private static CompoundTag latentScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var ticks = (VariableDeclarationModelBase) model.createVariable(
                "ticks", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var delayCount = (VariableDeclarationModelBase) model.createVariable(
                "delayCount",
                float.class,
                0f,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel begun = setConstant(model, "begun", "yes", 200, 0);
        GraphAuthoring.wire(model, begin, "next", begun, "trigger");
        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(400, 0));
        GraphAuthoring.setInputConstant(delay, "duration", 0.3f);
        GraphAuthoring.wire(model, begun, "next", delay, "trigger");
        GraphAuthoring.wire(model, delay, "completed", setConstant(model, "delayed", "yes", 600, 0), "trigger");

        NodeModel beginAgain = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 150));
        NodeModel nextTick = GraphAuthoring.addFunction(
                model, FlowControlLibrary.class, "delayUntilNextTick", new Vector2f(200, 150));
        GraphAuthoring.wire(model, beginAgain, "next", nextTick, "trigger");
        var readTicksThen = model.createVariableNode(ticks, new Vector2f(400, 250), null, null);
        NodeModel setNextTickAt = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 150));
        GraphAuthoring.setOption(setNextTickAt, "varName", "nextTickAt");
        model.createWire(GraphAuthoring.port(setNextTickAt, "value", true), readTicksThen.getOutputPort());
        GraphAuthoring.wire(model, nextTick, "completed", setNextTickAt, "trigger");

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 400));
        var readTicks = model.createVariableNode(ticks, new Vector2f(100, 500), null, null);
        NodeModel addTick = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 500));
        model.createWire(GraphAuthoring.port(addTick, PortIds.in(1), true), readTicks.getOutputPort());
        GraphAuthoring.setInputConstant(addTick, PortIds.in(2), 1f);
        NodeModel setTicks = setFrom(model, "ticks", addTick, "out", 300, 400);
        GraphAuthoring.wire(model, tick, "next", setTicks, "trigger");
        NodeModel tickDelay =
                GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(500, 400));
        GraphAuthoring.setInputConstant(tickDelay, "duration", 0.2f);
        GraphAuthoring.wire(model, setTicks, "next", tickDelay, "trigger");
        var readCount = model.createVariableNode(delayCount, new Vector2f(600, 500), null, null);
        NodeModel addCount = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(700, 500));
        model.createWire(GraphAuthoring.port(addCount, PortIds.in(1), true), readCount.getOutputPort());
        GraphAuthoring.setInputConstant(addCount, PortIds.in(2), 1f);
        NodeModel setCount = setFrom(model, "delayCount", addCount, "out", 800, 400);
        GraphAuthoring.wire(model, tickDelay, "completed", setCount, "trigger");

        NodeModel tickAgain = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 700));
        NodeModel retrig = GraphAuthoring.addFunction(
                model, FlowControlLibrary.class, "retriggerableDelay", new Vector2f(200, 700));
        GraphAuthoring.setInputConstant(retrig, "duration", 0.2f);
        GraphAuthoring.wire(model, tickAgain, "next", retrig, "trigger");
        GraphAuthoring.wire(model, retrig, "completed", setConstant(model, "retriggered", "yes", 400, 700), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * What an entry published stays readable to the chain a {@code Delay} resumes — Unreal's
     * ubergraph frame, kept only while something is pending (design doc 24 §14.4). {@code ping}
     * publishes its arguments and waits 0.3 s; while it waits it is called again with other
     * arguments, and the chain that comes back reads the latest, as Unreal's would. Once nothing
     * is pending the memo is released: a {@code peek} that reads the same pin afterwards gets
     * nothing, where during the wait it read the latest arguments too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChainADelayResumesReadsWhatItsEntryPublishedLast(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(retentionScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        EsScriptRunner runner = root.runner();

        root.callCustomScriptEvent(
                "ping", ESGameTestHelpers.argsOf(1)); // publishes its arguments and arms the 0.3 s delay
        assertTrue(helper, "nothing came back in the same run", runner.variable("seen") == null);
        assertTrue(helper, "and the entry's publication is being kept for the wait", runner.retainedExecOutputs() > 0);
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        root.callCustomScriptEvent(
                "ping",
                ESGameTestHelpers.argsOf(
                        2)); // the delay is pending so the trigger is ignored, but the entry published again
        root.callCustomScriptEvent("peek");
        assertEq(
                helper,
                "while the delay is pending, another chain reads the entry's latest arguments",
                2,
                ESGameTestHelpers.argN(runner.variable("peeked")));
        runner.clearVariable("peeked");
        for (int i = 3; i <= 8; i++) {
            ESLevelRuntime.tick(entity); // past 0.30 s since the first call: the delay came back
        }
        assertEq(
                helper,
                "the resumed chain read the arguments its entry published last, not none",
                2,
                ESGameTestHelpers.argN(runner.variable("seen")));
        assertEq(
                helper,
                "with nothing pending any more the publication was released at once, not at the next run",
                0,
                runner.retainedExecOutputs());
        root.callCustomScriptEvent("peek");
        assertEq(
                helper,
                "so the same pin reads nothing now: " + runner.variable("peeked"),
                -1,
                ESGameTestHelpers.argN(runner.variable("peeked")));
        helper.succeed();
    }

    /** ping(n) → Delay(0.3) → seen = ping.n;  peek → peeked = ping.n. */
    private static CompoundTag retentionScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel ping = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(ping, "name", "ping");
        ESGameTestHelpers.declareIntParam(ping);
        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(delay, "duration", 0.3f);
        GraphAuthoring.wire(model, ping, "next", delay, "trigger");
        GraphAuthoring.wire(model, delay, "completed", setFrom(model, "seen", ping, "p0", 400, 0), "trigger");

        NodeModel peek = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(peek, "name", "peek");
        GraphAuthoring.wire(model, peek, "next", setFrom(model, "peeked", ping, "p0", 200, 300), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A Custom Script Event declares typed parameters — Unreal's user-defined pins — and everything that
     * enters it passes them by name: Call Custom Script Event and Set Timer by Event through pins that
     * mirror the declaration, Java by map or in declaration order; a parameter nobody passed reads
     * its type's default. The declaration is readable from Java and is what a caller's dropdown
     * lists (design doc 24 §14.6).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCustomEventDeclaresTypedParametersAndItsCallersPassThemByName(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(typedEventScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // tick 1: Begin Play calls hit(3, "x") and sets the 0.1 s timer for hit(7, "t")
        ScriptComponent root = scriptOf(helper, entity);
        EsScriptRunner runner = root.runner();
        assertEq(
                helper,
                "Call Custom Script Event passed damage through the mirrored pin",
                3f,
                floatOf(runner.variable("dmg")),
                EPS);
        assertEq(helper, "and the label", "x", runner.variable("lbl"));
        assertEq(
                helper,
                "⭐ the node right after the call read it: the event ran there and then, inside Begin Play",
                3f,
                floatOf(runner.variable("dmgRightAfter")),
                EPS);
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity); // tick 3: 0.1 s
        assertEq(
                helper,
                "the timer by event fired with the values its pins had when it was set",
                7f,
                floatOf(runner.variable("dmg")),
                EPS);
        assertEq(helper, "label included", "t", runner.variable("lbl"));

        // the Java side: by name, in declaration order, and with nothing
        root.callCustomScriptEvent("hit", java.util.Map.of("damage", 5f, "label", "j"));
        assertEq(helper, "called from Java by name", 5f, floatOf(runner.variable("dmg")), EPS);
        assertEq(helper, "with its label", "j", runner.variable("lbl"));
        root.callCustomScriptEvent("hit", 9f, "k");
        assertEq(helper, "called from Java in declaration order", 9f, floatOf(runner.variable("dmg")), EPS);
        assertEq(helper, "with its label", "k", runner.variable("lbl"));
        root.callCustomScriptEvent("hit");
        assertEq(
                helper, "a parameter nobody passed reads its type's default", 0f, floatOf(runner.variable("dmg")), EPS);
        assertTrue(helper, "the label too: " + runner.variable("lbl"), !"k".equals(runner.variable("lbl")));

        // the declaration, as Java and a caller's dropdown read it
        List<EventParams.Param> params = root.customScriptEventParams("hit");
        assertEq(helper, "two parameters declared", 2, params.size());
        assertEq(helper, "the first is damage", "damage", params.get(0).name());
        assertTrue(
                helper,
                "a float: " + params.get(0).type(),
                TypeHandles.FLOAT.equals(params.get(0).type()));
        assertEq(helper, "the second is label", "label", params.get(1).name());
        assertTrue(
                helper,
                "a string: " + params.get(1).type(),
                TypeHandles.STRING.equals(params.get(1).type()));
        assertTrue(
                helper,
                "an undeclared event has none",
                root.customScriptEventParams("nobody").isEmpty());
        var declared = EventParams.declaredIn(runner.graph().graphModel);
        assertTrue(
                helper,
                "the graph's declarations list hit with its two parameters: " + declared,
                declared.containsKey("hit") && declared.get("hit").size() == 2);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    private static float floatOf(@Nullable Object value) {
        return value instanceof Number number ? number.floatValue() : Float.NaN;
    }

    /**
     * hit(damage: float, label: string) → dmg = damage, lbl = label. Begin Play → Call Custom
     * Event hit(3, "x") → Set Timer by Event hit(7, "t") after 0.1 s.
     */
    private static CompoundTag typedEventScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var dmg = (VariableDeclarationModelBase) model.createVariable(
                "dmg", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.FLOAT),
                        new EventParams.Param("label", TypeHandles.STRING))));
        NodeModel setDmg = setFrom(model, "dmg", hit, "p0", 200, 300);
        GraphAuthoring.wire(model, hit, "next", setDmg, "trigger");
        GraphAuthoring.wire(model, setDmg, "next", setFrom(model, "lbl", hit, "p1", 400, 300), "trigger");

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(200, 0));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        GraphAuthoring.setInputConstant(call, "p0", 3f);
        GraphAuthoring.setInputConstant(call, "p1", "x");
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        // dmg read by the node right after the call: hit has run there and then, as Unreal's call (doc 52 §4.15)
        NodeModel rightAfter = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(300, -150));
        GraphAuthoring.setOption(rightAfter, "varName", "dmgRightAfter");
        model.createWire(
                GraphAuthoring.port(rightAfter, "value", true),
                model.createVariableNode(dmg, new Vector2f(200, -250), null, null)
                        .getOutputPort());
        GraphAuthoring.wire(model, call, "next", rightAfter, "trigger");
        NodeModel timer = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.TimerLibrary.class,
                "setTimerByEvent",
                new Vector2f(400, 0));
        NodeModel later = GraphAuthoring.addCreateEvent(model, "hit", new Vector2f(400, 150));
        GraphAuthoring.wire(model, later, "event", timer, "event");
        GraphAuthoring.setInputConstant(timer, "time", 0.1f);
        GraphAuthoring.setInputConstant(later, "p0", 7f);
        GraphAuthoring.setInputConstant(later, "p1", "t");
        GraphAuthoring.wire(model, rightAfter, "next", timer, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Parameter pins are addressed by position and labelled by name, so renaming a parameter keeps
     * the wires on the event's output and on a caller's input alike; adding one grows both; a
     * caller follows the declaration when it is re-defined for it — what the event's parameter
     * list does after every edit (design doc 24 §14.6).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void renamingAParameterKeepsItsWiresAndCallersFollowTheDeclaration(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("damage", TypeHandles.FLOAT))));
        NodeModel reader = setFrom(model, "dmg", hit, "p0", 200, 0);
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        NodeModel source = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(-200, 300));
        GraphAuthoring.wire(model, source, "out", call, "p0");
        int wires = model.getWireModels().size();
        assertEq(
                helper,
                "the event's pin is labelled by the parameter",
                "damage",
                hit.getOutputsById().get("p0").getDisplayName().getString());
        assertEq(
                helper,
                "and so is the caller's",
                "damage",
                call.getInputsById().get("p0").getDisplayName().getString());

        GraphAuthoring.setOption(
                hit, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("dmg", TypeHandles.FLOAT))));
        EventParams.refreshCallers(model, "hit");
        assertEq(
                helper,
                "renamed, the event still has its pin, relabelled",
                "dmg",
                hit.getOutputsById().get("p0").getDisplayName().getString());
        assertEq(
                helper,
                "the caller's too",
                "dmg",
                call.getInputsById().get("p0").getDisplayName().getString());
        assertEq(helper, "and no wire was lost", wires, model.getWireModels().size());
        assertTrue(
                helper,
                "the reader is still wired to the event's pin",
                model.getWireModels().stream()
                        .anyMatch(w -> w.getToPort() == reader.getInputsById().get("value")
                                && w.getFromPort() == hit.getOutputsById().get("p0")));

        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("dmg", TypeHandles.FLOAT),
                        new EventParams.Param("from", TypeHandles.STRING))));
        EventParams.refreshCallers(model, "hit");
        assertTrue(
                helper,
                "a second parameter grew a second pin on the event",
                hit.getOutputsById().containsKey("p1"));
        assertTrue(helper, "and on the caller", call.getInputsById().containsKey("p1"));
        assertTrue(
                helper,
                "of the declared type: " + call.getInputsById().get("p1").getDataTypeHandle(),
                TypeHandles.STRING.equals(call.getInputsById().get("p1").getDataTypeHandle()));
        assertEq(
                helper,
                "the wires before it are untouched",
                wires,
                model.getWireModels().size());
        helper.succeed();
    }

    /**
     * Changing a declaration under wires — Unreal's ReconstructNode on the event and on its
     * callers: removing the middle parameter of three takes its wires with it and moves the third's
     * down onto the pin it now occupies, on the event's outputs and on a caller's inputs alike, an
     * embedded constant included; re-ordering carries them the same way; a rename in place leaves
     * them where they are (design doc 24 §14.6). This is what the parameter list on the node calls.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void removingOrReorderingAParameterCarriesTheWiresWithTheParameters(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        EventParams.Param a = new EventParams.Param("a", TypeHandles.FLOAT);
        EventParams.Param b = new EventParams.Param("b", TypeHandles.STRING);
        EventParams.Param c = new EventParams.Param("c", TypeHandles.FLOAT);
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(hit, EventParams.OPTION, EventParams.write(List.of(a, b, c)));
        NodeModel readA = setFrom(model, "a", hit, "p0", 200, 0);
        NodeModel readB = setFrom(model, "b", hit, "p1", 200, 100);
        NodeModel readC = setFrom(model, "c", hit, "p2", 200, 200);
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(0, 400));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        NodeModel srcA = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(-200, 400));
        GraphAuthoring.wire(model, srcA, "out", call, "p0");
        GraphAuthoring.setInputConstant(call, "p1", "x");
        GraphAuthoring.setInputConstant(call, "p2", 7f);

        // b goes: its wires with it, c's onto the pins c now has
        EventParams.redeclare(model, hit, "hit", List.of(a, b, c), List.of(a, c));
        assertTrue(helper, "the event lost its third pin", !hit.getOutputsById().containsKey("p2"));
        assertTrue(helper, "a's reader is still on p0", wired(model, hit, "p0", readA, "value"));
        assertTrue(helper, "c's reader moved down to p1", wired(model, hit, "p1", readC, "value"));
        assertTrue(
                helper,
                "b's reader is wired to nothing any more",
                model.getWireModels().stream()
                        .noneMatch(w -> w != null
                                && w.getToPort() == readB.getInputsById().get("value")));
        assertTrue(
                helper,
                "the caller lost its third pin too",
                !call.getInputsById().containsKey("p2"));
        assertTrue(helper, "its a is still wired", wired(model, srcA, "out", call, "p0"));
        assertEq(helper, "and c's constant came down with c", 7f, floatOf(constantOf(call, "p1")), EPS);

        // c before a: everything follows
        EventParams.redeclare(model, hit, "hit", List.of(a, c), List.of(c, a));
        assertTrue(helper, "re-ordered, c's reader is on p0", wired(model, hit, "p0", readC, "value"));
        assertTrue(helper, "and a's on p1", wired(model, hit, "p1", readA, "value"));
        assertTrue(helper, "the caller's a moved to p1", wired(model, srcA, "out", call, "p1"));
        assertEq(helper, "and c's constant to p0", 7f, floatOf(constantOf(call, "p0")), EPS);
        assertEq(
                helper,
                "the pins say who they are",
                "c",
                hit.getOutputsById().get("p0").getDisplayName().getString());

        // a renamed in place stays where it is
        EventParams.redeclare(
                model, hit, "hit", List.of(c, a), List.of(c, new EventParams.Param("dmg", TypeHandles.FLOAT)));
        assertTrue(helper, "renamed, a's reader is still on p1", wired(model, hit, "p1", readA, "value"));
        assertTrue(helper, "and the caller's a too", wired(model, srcA, "out", call, "p1"));
        assertEq(
                helper,
                "under its new name",
                "dmg",
                call.getInputsById().get("p1").getDisplayName().getString());
        helper.succeed();
    }

    private static boolean wired(CustomGraphModelImpl model, NodeModel from, String out, NodeModel to, String in) {
        // ⚠️ null-safe: the wire list keeps a hole where a deleted wire was
        return model.getWireModels().stream()
                .anyMatch(w -> w != null
                        && w.getFromPort() == from.getOutputsById().get(out)
                        && w.getToPort() == to.getInputsById().get(in));
    }

    @Nullable
    private static Object constantOf(NodeModel node, String inputId) {
        var port = node.getInputsById().get(inputId);
        var constant = port == null ? null : node.getInputConstantsById().get(port.getUniqueName());
        return constant == null ? null : constant.getValue();
    }

    /**
     * A caller whose script option names the script it is in — an author pointing a call at its
     * own asset, which is a legal way to say "this script's event" — must not send the reader of
     * that script's declarations round in circles: reading the declarations loads the graph,
     * loading the graph defines the caller, and the caller asks for the declarations of the script
     * being read. A real session overflowed the stack on the first save after exactly this, and
     * the server went down the same way a tick later resolving the script.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallAimedAtItsOwnScriptReadsItsDeclarationsWithoutGoingRoundInCircles(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("x", TypeHandles.FLOAT))));
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.SCRIPT_OPTION,
                SCRIPT_REF);
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());
        installServer(new Library(saved));

        var declared = com.lowdragmc.entitystudio.runtime.script.ScriptAssets.customScriptEvents(SCRIPT_REF);
        assertTrue(
                helper,
                "the script's declarations are read, once: " + declared,
                declared.containsKey("hit") && declared.get("hit").size() == 1);
        EsScriptRunner runner = EsScriptRunner.of(saved);
        assertTrue(helper, "and the script loads for a runner", runner != null);
        NodeModel loadedCall = runner.graph()
                .entriesOf(com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class)
                .get(0);
        assertTrue(
                helper,
                "with the caller's pin mirrored from its own script: "
                        + loadedCall.getInputsById().keySet(),
                loadedCall.getInputsById().containsKey("p0"));
        assertTrue(
                helper,
                "and saving it again is still fine",
                !model.serializeNBT(Platform.getFrozenRegistry()).isEmpty());
        helper.succeed();
    }

    /**
     * Deleting the event out from under its callers — the graph model keeps a null hole in its
     * node list where the deleted node was — neither crashes the next save (the first undo
     * snapshot after a delete serialises the graph, which is where a real session crashed) nor
     * strips the callers of the pins they mirrored: they keep what they last wrote down, as
     * Unreal's call nodes keep their pins when the event is gone.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void deletingTheEventLeavesItsCallersStandingAndTheNextSaveIntact(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 0));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("damage", TypeHandles.FLOAT))));
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        model.serializeNBT(Platform.getFrozenRegistry()); // the callers write down what they mirror
        assertTrue(
                helper,
                "the caller mirrored the parameter",
                call.getInputsById().containsKey("p0"));

        model.deleteElements(List.of(hit));
        assertTrue(
                helper,
                "the event is gone from the declarations: "
                        + EventParams.declaredIn(model).keySet(),
                !EventParams.declaredIn(model).containsKey("hit"));
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry()); // crashed here in a real session
        assertTrue(helper, "the graph still saves", saved != null && !saved.isEmpty());
        EventParams.refreshCallers(model, "hit");
        assertTrue(
                helper,
                "the caller keeps the pin it mirrored",
                call.getInputsById().containsKey("p0"));
        assertEq(
                helper,
                "labelled as before",
                "damage",
                call.getInputsById().get("p0").getDisplayName().getString());
        helper.succeed();
    }

    /**
     * A caller saved BEFORE the event it names — the order nodes were added in — still has the
     * mirrored pins, their constants and their wires after the graph is loaded again. The pins
     * follow a declaration that lives on another node, and nothing guarantees which node a load
     * builds first; a caller whose pins only existed once the event was around would lose every
     * wire into them on every load (design doc 24 §14.6).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallerSavedBeforeItsEventKeepsItsPinsWiresAndConstantsThroughALoad(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // the caller first, then a Create Event, then the event they name
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(0, 0));
        NodeModel timer = GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CreateEvent.class, new Vector2f(0, 200));
        NodeModel hit = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 400));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.FLOAT),
                        new EventParams.Param("label", TypeHandles.STRING))));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        GraphAuthoring.setOption(
                timer,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "hit");
        NodeModel source = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(-200, 0));
        GraphAuthoring.wire(model, source, "out", call, "p0");
        GraphAuthoring.setInputConstant(call, "p1", "x");
        GraphAuthoring.wire(model, source, "out", timer, "p0");
        GraphAuthoring.setInputConstant(timer, "p1", "t");
        int wires = model.getWireModels().size();
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        NodeModel callAgain = null;
        NodeModel timerAgain = null;
        for (var node : loaded.graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && node instanceof NodeModel nodeModel) {
                if (custom.getNode()
                        instanceof com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent) {
                    callAgain = nodeModel;
                } else if (custom.getNode()
                        instanceof com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CreateEvent) {
                    timerAgain = nodeModel;
                }
            }
        }
        assertTrue(helper, "both callers loaded", callAgain != null && timerAgain != null);
        assertTrue(
                helper,
                "the call's pins are back: " + callAgain.getInputsById().keySet(),
                callAgain.getInputsById().containsKey("p0")
                        && callAgain.getInputsById().containsKey("p1"));
        assertTrue(
                helper,
                "the timer's pins are back: " + timerAgain.getInputsById().keySet(),
                timerAgain.getInputsById().containsKey("p0")
                        && timerAgain.getInputsById().containsKey("p1"));
        assertEq(
                helper,
                "no wire was lost on the way",
                wires,
                loaded.graphModel.getWireModels().size());
        Object callLabel = callAgain.getInputsById().get("p1").getEmbeddedValue() == null
                ? null
                : callAgain.getInputsById().get("p1").getEmbeddedValue().getValue();
        Object timerLabel = timerAgain.getInputsById().get("p1").getEmbeddedValue() == null
                ? null
                : timerAgain.getInputsById().get("p1").getEmbeddedValue().getValue();
        assertEq(helper, "the call's constant is back", "x", callLabel);
        assertEq(helper, "the timer's constant is back", "t", timerLabel);
        helper.succeed();
    }

    /**
     * A call aimed at another script: with the script asset chosen, the event dropdown lists that
     * script's events and the parameter pins mirror its declaration — Unreal's call on a typed
     * actor reference — and the value arrives on the other object's event (design doc 24 §14.6).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallAimedAtAnotherScriptMirrorsThatScriptsDeclaration(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        CompoundTag brainTag = brainScript();
        installServer(new Library(new CompoundTag(), null, null, brainTag));
        var declared = com.lowdragmc.entitystudio.runtime.script.ScriptAssets.customScriptEvents(Library.BRAIN_REF);
        assertTrue(
                helper,
                "the brain's script declares poke(x): " + declared,
                declared.containsKey("poke")
                        && declared.get("poke").size() == 1
                        && "x".equals(declared.get("poke").get(0).name()));

        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // on Tick, not Begin Play: the root ticks before the brain has resolved its own script
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel brain = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 150));
        GraphAuthoring.setInputConstant(brain, "path", "brain");
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(200, 0));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.SCRIPT_OPTION,
                Library.BRAIN_REF);
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "poke");
        assertTrue(
                helper,
                "the caller mirrored the other script's parameter",
                call.getInputsById().containsKey("p0"));
        assertTrue(
                helper,
                "with its type: " + call.getInputsById().get("p0").getDataTypeHandle(),
                TypeHandles.FLOAT.equals(call.getInputsById().get("p0").getDataTypeHandle()));
        assertEq(
                helper,
                "labelled by its name",
                "x",
                call.getInputsById().get("p0").getDisplayName().getString());
        GraphAuthoring.setInputConstant(call, "p0", 4f);
        GraphAuthoring.wire(model, brain, MemberNodes.RESULT, call, ScriptTargets.PORT);
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        GraphAuthoring.wire(model, call, "next", setFrom(model, "pokeOk", call, "ok", 400, 0), "trigger");
        installServer(new Library(model.serializeNBT(Platform.getFrozenRegistry()), null, null, brainTag));

        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        ScriptComponent brainScript = root.owner().findByName("brain").getComponent(ScriptComponent.class);
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "the call found the brain's event", true, root.runner().variable("pokeOk"));
        assertEq(
                helper,
                "and the brain's poke read x through its own pin",
                4f,
                floatOf(brainScript.runner().variable("poked")),
                EPS);
        helper.succeed();
    }

    /**
     * An event that calls itself runs inside itself no deeper than Unreal's limit ({@code GScriptRecurseLimit}, 120 runs
     * in one another — {@code ScriptCore.cpp:79, 1241}), Begin Play's own run the first of them: there the call is
     * dropped, said once, and the flow that started it goes on; the next outermost run starts afresh (doc 52 §4.15).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventCallingItselfStopsAtTheRecursionLimit(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(recursingScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // Begin Play calls loop, which calls itself
        ScriptComponent root = scriptOf(helper, entity);
        EsScriptRunner runner = root.runner();
        assertEq(
                helper,
                "it ran inside Begin Play as deep as the limit, and no deeper",
                EsScriptRunner.RECURSE_LIMIT - 1f,
                floatOf(runner.variable("depth")),
                EPS);
        assertEq(helper, "Begin Play went on after the call", "yes", runner.variable("beginDone"));
        assertTrue(helper, "and the script did not give up", !runner.hasFailed());
        root.callCustomScriptEvent("loop", java.util.Map.of());
        assertEq(
                helper,
                "called again from outside, it starts afresh: the limit's worth of runs",
                2f * EsScriptRunner.RECURSE_LIMIT - 1f,
                floatOf(runner.variable("depth")),
                EPS);
        helper.succeed();
    }

    /**
     * Two scripts on one object that call each other's events — an unwired call goes to both — share the one limit, as
     * Unreal's is a thread's, not a script's: what each Begin Play sets off stops at 120 runs in one another in all, where
     * a limit of each script's own let every level of one start the other afresh — 120 × 120 runs, and a stack twice as
     * deep (doc 52 §4.15).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void scriptsCallingEachOtherShareTheRecursionLimit(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(
                recursingScript(),
                null,
                owner -> {
                    ScriptComponent second = new ScriptComponent();
                    second.setScriptRef(SCRIPT_REF);
                    owner.addComponent(second);
                },
                null));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // each Begin Play calls loop on both
        float runs = 0f;
        List<String> each = new java.util.ArrayList<>();
        for (ESComponent component : scriptOf(helper, entity).owner().components()) {
            if (component instanceof ScriptComponent script && script.runner() != null) {
                // a loop that never ran never wrote its depth
                Object depth = script.runner().variable("depth");
                each.add(depth + ", Begin Play " + script.runner().variable("beginDone"));
                runs += depth instanceof Number number ? number.floatValue() : 0f;
                assertTrue(helper, "neither gave up", !script.runner().hasFailed());
            }
        }
        assertTrue(
                helper,
                "both scripts' Begin Play ran through: " + each,
                each.size() == 2 && each.stream().allMatch(said -> said.endsWith("Begin Play yes")) && runs > 0f);
        assertTrue(
                helper,
                "⭐ what the two Begin Plays set off stayed within one limit each: " + runs,
                runs <= 2f * EsScriptRunner.RECURSE_LIMIT);
        helper.succeed();
    }

    /** Begin Play → Call loop → beginDone = "yes"; loop → depth = depth + 1 → Call loop. */
    private static CompoundTag recursingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var depth = (VariableDeclarationModelBase) model.createVariable(
                "depth", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel loop = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(loop, "name", "loop");
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 400));
        model.createWire(
                GraphAuthoring.port(add, PortIds.in(1), true),
                model.createVariableNode(depth, new Vector2f(100, 450), null, null)
                        .getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel count = setFrom(model, "depth", add, "out", 300, 300);
        GraphAuthoring.wire(model, loop, "next", count, "trigger");
        NodeModel again = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(500, 300));
        GraphAuthoring.setOption(
                again,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "loop");
        GraphAuthoring.wire(model, count, "next", again, "trigger");
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel first = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(200, 0));
        GraphAuthoring.setOption(
                first,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "loop");
        GraphAuthoring.wire(model, begin, "next", first, "trigger");
        GraphAuthoring.wire(model, first, "next", setConstant(model, "beginDone", "yes", 400, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Unwired in an object's script, a call goes to every script on the owner — the others beside it, not those of the
     * objects under it — where a state tree node's or an ability's graph calls its own (doc 52 §4.13): the root's script
     * calls poke(4), which only the second script on the root declares; the brain's copy of that script, one object down,
     * is not called.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnaimedCallInAnObjectsScriptReachesTheScriptsBesideIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // on Tick: the root ticks before the scripts beside it have read theirs
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(200, 0));
        // no script named and none of this one's own: the pin as the other declares it
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.MIRROR_OPTION,
                EventParams.write(List.of(new EventParams.Param("x", TypeHandles.FLOAT))));
        GraphAuthoring.setOption(
                call,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION,
                "poke");
        GraphAuthoring.setInputConstant(call, "p0", 4f);
        GraphAuthoring.wire(model, tick, "next", call, "trigger");
        GraphAuthoring.wire(model, call, "next", setFrom(model, "pokeOk", call, "ok", 400, 0), "trigger");
        installServer(new Library(
                model.serializeNBT(Platform.getFrozenRegistry()),
                null,
                owner -> {
                    ScriptComponent beside = new ScriptComponent();
                    beside.setScriptRef(Library.BRAIN_REF);
                    owner.addComponent(beside);
                },
                brainScript()));

        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = null;
        ScriptComponent beside = null;
        for (ESComponent component : scriptOf(helper, entity).owner().components()) {
            if (component instanceof ScriptComponent script) {
                if (SCRIPT_REF.equals(script.scriptRef())) {
                    root = script;
                } else {
                    beside = script;
                }
            }
        }
        assertTrue(helper, "the root's two scripts", root != null && beside != null);
        ScriptComponent below = root.owner().findByName("brain").getComponent(ScriptComponent.class);
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        assertEq(
                helper,
                "the call found a script on the owner that declares poke",
                true,
                root.runner().variable("pokeOk"));
        assertEq(
                helper,
                "the one beside it took poke(4)",
                4f,
                floatOf(beside.runner().variable("poked")),
                EPS);
        assertTrue(
                helper,
                "the brain's, one object down, did not: " + below.runner().variable("poked"),
                below.runner().variable("poked") == null);
        helper.succeed();
    }

    /**
     * <b>Out of the tree and back down into another one.</b> The entity is the only thing that sees
     * across mounts (README §3.0), and until now no script node took one: a prefab could reach
     * around inside itself and no further.
     *
     * <p>Two mounts on one entity, a script on the first. It asks for
     * <b>the entity's</b> prefabs and gets both roots and both mount ids; it asks the entity for a
     * component of a kind and finds the one on the <b>other</b> mount, a tree it is not in; and it
     * asks an object which prefab it belongs to and gets the mount and the asset id back.
     *
     * <p>Both ways of naming the entity are asserted to agree: unwired (this script's host) and
     * wired from {@code Get Host Entity}. The wired path is the one anything the {@code mc/} library
     * found arrives on, which is the whole point of the pin.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptReachesTheOtherPrefabsOnItsEntity(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(bridgeScript(), null, null, null));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        // a second mount, of the same prefab: another tree on the same entity, which the script is
        // not part of and could not have reached by any search inside its own
        IESEntity.of(entity).addESMount(new ESMount("held", PREFAB, ESMountFlags.NONE));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        ESLevelRuntime.tick(entity);
        EsScriptRunner runner = root.runner();

        assertEq(
                helper,
                "the entity's prefabs are both mounts",
                2f,
                ((Number) runner.variable("mountCount")).floatValue(),
                EPS);
        assertEq(
                helper,
                "and wiring the entity in gives the same answer as leaving it alone",
                2f,
                ((Number) runner.variable("wiredCount")).floatValue(),
                EPS);
        assertEq(
                helper,
                "naming one mount gives that one",
                1f,
                ((Number) runner.variable("namedCount")).floatValue(),
                EPS);
        assertEq(
                helper,
                "Get Prefab reports which mount the script's own object is on",
                MOUNT,
                runner.variable("ownMount"));
        assertEq(helper, "and which asset it was made from", PREFAB.toString(), runner.variable("ownPrefab"));
        assertEq(helper, "a component search across the entity finds one", true, runner.variable("foundScript"));
        // the second mount carries a script component of its own — the same prefab — so the search
        // across the entity sees more than the one in this script's tree
        assertEq(
                helper,
                "and sees the other mount's as well",
                2f,
                ((Number) runner.variable("scriptCount")).floatValue(),
                EPS);
        helper.succeed();
    }

    /**
     * <b>A component search across an entity answers from the driving mount, whichever mount was
     * attached first.</b>
     *
     * <p>⚠️ The observing mount is attached <b>first</b> here, and that is the whole test: with the
     * driving one first, "ranked by who drives" and "the first one found" give the same answer, and
     * the test above — which attaches them that way — cannot tell them apart. {@code Find ESComponent
     * On Entity} promised the ranking in its javadoc and its tooltip while walking
     * {@link ESEntityRuntime#findAll}, whose contract is the opposite ("mount then document order,
     * deliberately not ranked"), so a body's own prefab lost to a decoration attached before it.
     *
     * <p>Both ways in are asserted, because the node picks by <b>type id</b> rather than by Java
     * type and that is the one that had its own copy of the walk.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComponentSearchAcrossAnEntityPrefersTheDrivingMount(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(bridgeScript(), null, null, null));
        IESEntity.of(entity).addESMount(new ESMount("held", PREFAB, ESMountFlags.NONE));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        assertTrue(
                helper,
                "the entity carries both trees",
                runtime != null && runtime.mountIds().size() == 2);

        ScriptComponent byType = runtime.find(ScriptComponent.class);
        assertTrue(helper, "a script component was found", byType != null);
        assertEq(
                helper,
                "from the driving mount, not the one attached first",
                MOUNT,
                runtime.mountIdOf(byType.owner().tree()));

        var byId = runtime.find(
                com.lowdragmc.entitystudio.runtime.prefab.ESComponent.class,
                candidate -> ScriptComponent.TYPE.equals(candidate.type()));
        assertTrue(helper, "and by type id too", byId != null);
        assertEq(
                helper,
                "with the same ranking",
                MOUNT,
                runtime.mountIdOf(byId.owner().tree()));

        // ⚠️ And through the NODE, which is where the ranking was lost: it walked findAll and took
        // the first. Both scripts on this entity run this graph, so both answers are checked.
        ESLevelRuntime.tick(entity);
        for (String mount : runtime.mountIds()) {
            ScriptComponent scripted = runtime.instance(mount).root().getComponentInChildren(ScriptComponent.class);
            EsScriptRunner running = scripted == null ? null : scripted.runner();
            assertTrue(helper, "the script on '" + mount + "' is running", running != null);
            assertEq(
                    helper,
                    "Find ESComponent On Entity, run on '" + mount + "', answered from the driving mount",
                    MOUNT,
                    running.variable("foundMount"));
        }
        helper.succeed();
    }

    /**
     * Reads every world answer off the transform's getters, then writes one back through
     * {@code Set World Position} and reads the position again after it — a node of its own, pulled after the write.
     */
    private static CompoundTag worldTransformScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));

        NodeModel a =
                setFrom(model, "worldRot", transformGetter(model, "getWorldRotation", 150), MemberNodes.RESULT, 400, 0);
        GraphAuthoring.wire(model, tick, "next", a, "trigger");
        NodeModel b =
                setFrom(model, "fwd", transformGetter(model, "getForwardVector", 250), MemberNodes.RESULT, 700, 0);
        GraphAuthoring.wire(model, a, "next", b, "trigger");
        NodeModel c = setFrom(model, "up", transformGetter(model, "getUpVector", 350), MemberNodes.RESULT, 1000, 0);
        GraphAuthoring.wire(model, b, "next", c, "trigger");
        NodeModel d =
                setFrom(model, "right", transformGetter(model, "getRightVector", 450), MemberNodes.RESULT, 1300, 0);
        GraphAuthoring.wire(model, c, "next", d, "trigger");
        NodeModel e =
                setFrom(model, "worldScale", transformGetter(model, "getWorldScale", 550), MemberNodes.RESULT, 1600, 0);
        GraphAuthoring.wire(model, d, "next", e, "trigger");

        NodeModel put = GraphAuthoring.addFunction(model, ESTransform.class, "setWorldPosition", new Vector2f(1900, 0));
        GraphAuthoring.setInputConstant(put, "position", new Vector3f(WRITE_TO));
        GraphAuthoring.wire(model, e, "next", put, "trigger");
        NodeModel f = setFrom(model, "moveOk", put, MemberNodes.RESULT, 2200, 0);
        GraphAuthoring.wire(model, put, "next", f, "trigger");
        NodeModel g = setFrom(
                model, "worldPos", transformGetter(model, "getWorldPosition", 650), MemberNodes.RESULT, 2500, 0);
        GraphAuthoring.wire(model, f, "next", g, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One of the transform's pure getters, aimed at nothing — the script's own object. */
    private static NodeModel transformGetter(CustomGraphModelImpl model, String name, float y) {
        return GraphAuthoring.addFunction(model, ESTransform.class, name, new Vector2f(0, y));
    }

    /** Where {@code Set World Position} is told to put the object, in the level. */
    private static final Vector3f WRITE_TO = new Vector3f(7.5f, 3.25f, 11.5f);

    /**
     * <b>Every world answer is in the same space, and a world write lands where it was aimed.</b>
     *
     * <p>⚠️ The defect this exists for: World Position came from the level matrix and World Rotation
     * from {@code ESTransform.rotation()}, which stops at the tree's root. On a body that had turned,
     * "spawn something at World Position facing World Rotation" then mixed two spaces and pointed the
     * wrong way — and nothing went red, because on an unturned body the two agree. So the assertion
     * is <b>turn the host and watch the rotation follow</b>, which only the level-space answer does.
     *
     * <p>The axes are asserted against the rotation rather than against fixed numbers: a prefab's
     * space is the host's turned by {@code MODEL_HALF_TURN}, so a hardcoded direction would be
     * asserting that constant rather than that these six outputs agree with each other.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyWorldAnswerIsInTheSameSpaceAndAWorldWriteLandsThere(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(worldTransformScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        EsScriptRunner runner = scriptOf(helper, entity).runner();

        Vector3f forward = (Vector3f) runner.variable("fwd");
        Vector3f up = (Vector3f) runner.variable("up");
        Vector3f right = (Vector3f) runner.variable("right");
        assertEq(helper, "forward is a unit vector", 1f, forward.length(), 1e-3f);
        assertEq(helper, "up is a unit vector", 1f, up.length(), 1e-3f);
        assertEq(helper, "right is a unit vector", 1f, right.length(), 1e-3f);
        assertEq(helper, "and forward is square to up", 0f, forward.dot(up), 1e-3f);
        assertEq(helper, "and right is square to both", 0f, right.dot(forward) + right.dot(up), 1e-3f);

        // the rotation and the axes are two readings of one matrix: rebuilding the rotation the way
        // Set World Rotation would and turning +Z by it has to give back the forward axis
        Vector3f angles = (Vector3f) runner.variable("worldRot");
        Vector3f rebuilt = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(angles.y), (float) Math.toRadians(angles.x), (float)
                        Math.toRadians(angles.z))
                .transform(new Vector3f(0f, 0f, 1f));
        assertEq(helper, "World Rotation and Forward describe the same facing", 0f, rebuilt.distance(forward), 1e-3f);

        assertTrue(helper, "the world write was accepted", Boolean.TRUE.equals(runner.variable("moveOk")));
        // ⚠️ The tolerance is a float's own resolution AT THIS DISTANCE, not a fixed epsilon. A game
        // test's structures live seven million blocks out, where the gap between two representable
        // floats is half a block — and a world position on a pin is a float. So what can be asserted
        // is that the write lands within what the representation can express, which is also exactly
        // what the node promises; a fixed 0.01 here would be asserting that this test runs near
        // spawn. See PrefabInstance.hostToWorld for the same problem and its origin-relative answer.
        float grain = 4f * Math.ulp((float) Math.max(Math.abs(entity.getX()), Math.abs(entity.getZ())));
        Vector3f landed = (Vector3f) runner.variable("worldPos");
        assertEq(
                helper,
                "and it landed where it was aimed: " + landed + ", within " + grain + " of a float at "
                        + entity.position(),
                0f,
                landed.distance(WRITE_TO),
                Math.max(1e-2f, grain));

        // ⚠️ The regression itself. Nothing about the object changed; the body under it turned.
        // ⚠️ Through the MOVER, not setYRot: a driven body's facing is its mover's, and
        // IESEntity.esOrientation asks the mover first — vanilla's yRot is only the fallback for a
        // body nothing is driving, so turning it here would have turned nothing and passed.
        float before = angles.y;
        var mover = ESEntityRuntime.drivingMover(entity);
        assertTrue(helper, "the fixture's body has a mover to turn", mover != null);
        mover.state().yaw = 90f;
        ESLevelRuntime.tick(entity);
        float after = ((Vector3f) runner.variable("worldRot")).y;
        float turned = Math.abs(org.joml.Math.abs((after - before + 540f) % 360f - 180f));
        assertEq(
                helper,
                "turning the body turns what World Rotation answers (" + before + " -> " + after + ")",
                90f,
                turned,
                2f);
        helper.succeed();
    }

    /** Tick → the entity bridge, unwired and wired, plus Get Prefab on the script's own object. */
    private static CompoundTag bridgeScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));

        NodeModel all =
                GraphAuthoring.addFunction(model, ESEntityRuntime.class, "getEntityPrefabs", new Vector2f(0, 150));
        NodeModel host = GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 250));
        NodeModel wired =
                GraphAuthoring.addFunction(model, ESEntityRuntime.class, "getEntityPrefabs", new Vector2f(0, 350));
        GraphAuthoring.wire(model, host, MemberNodes.RESULT, wired, "entity");
        NodeModel named =
                GraphAuthoring.addFunction(model, ESEntityRuntime.class, "getEntityPrefabs", new Vector2f(0, 450));
        GraphAuthoring.setInputConstant(named, "mount", MOUNT);
        NodeModel ownMount = GraphAuthoring.addFunction(model, ESObject.class, "getMountId", new Vector2f(0, 550));
        NodeModel ownPrefab = GraphAuthoring.addFunction(model, ESObject.class, "getPrefabId", new Vector2f(0, 600));
        NodeModel find =
                GraphAuthoring.addFunction(model, ESEntityRuntime.class, "findComponentOnEntity", new Vector2f(0, 650));
        GraphAuthoring.setInputConstant(find, "type", ScriptComponent.TYPE);
        NodeModel findAll = GraphAuthoring.addFunction(
                model, ESEntityRuntime.class, "findComponentsOnEntity", new Vector2f(0, 750));
        GraphAuthoring.setInputConstant(findAll, "type", ScriptComponent.TYPE);

        NodeModel a = setFrom(model, "mountCount", howMany(model, all, 200, 150), "size", 400, 0);
        GraphAuthoring.wire(model, tick, "next", a, "trigger");
        NodeModel b = setFrom(model, "wiredCount", howMany(model, wired, 200, 350), "size", 700, 0);
        GraphAuthoring.wire(model, a, "next", b, "trigger");
        NodeModel c = setFrom(model, "namedCount", howMany(model, named, 200, 450), "size", 1000, 0);
        GraphAuthoring.wire(model, b, "next", c, "trigger");
        NodeModel d = setFrom(model, "ownMount", ownMount, MemberNodes.RESULT, 1300, 0);
        GraphAuthoring.wire(model, c, "next", d, "trigger");
        NodeModel e = setFrom(model, "ownPrefab", ownPrefab, MemberNodes.RESULT, 1600, 0);
        GraphAuthoring.wire(model, d, "next", e, "trigger");
        NodeModel f = setFrom(model, "foundScript", some(model, find, 200, 650), "out", 1900, 0);
        GraphAuthoring.wire(model, e, "next", f, "trigger");
        NodeModel g = setFrom(model, "scriptCount", howMany(model, findAll, 200, 750), "size", 2200, 0);
        GraphAuthoring.wire(model, f, "next", g, "trigger");
        // which mount the found one is on — the observable that tells "ranked by who drives" apart
        // from "whichever mount came first". See aComponentSearchAcrossAnEntityPrefersTheDrivingMount.
        NodeModel whose = GraphAuthoring.addFunction(model, ESObject.class, "getMountId", new Vector2f(0, 850));
        GraphAuthoring.wire(model, find, MemberNodes.RESULT, whose, ScriptTargets.PORT);
        NodeModel h = setFrom(model, "foundMount", whose, MemberNodes.RESULT, 2500, 0);
        GraphAuthoring.wire(model, g, "next", h, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theObjectAndComponentKitReachesEverythingInTheTree(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(
                kitScript(),
                null,
                root -> {
                    ESObject brain = root.findByName("brain");
                    ScriptComponent second = new ScriptComponent();
                    second.setScriptRef(Library.BRAIN_REF);
                    brain.addComponent(second);
                    brain.addChild(new ESObject("hand"));
                },
                brainScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        ESObject brain = root.owner().findByName("brain");
        ESLevelRuntime.tick(entity);
        EsScriptRunner runner = root.runner();
        assertEq(helper, "Find Object walks a path: brain/hand", true, runner.variable("pathOk"));
        assertEq(helper, "and a bare name finds a grandchild", true, runner.variable("bareOk"));
        assertEq(helper, "a wrong path finds nothing", false, runner.variable("wrongOk"));
        assertEq(
                helper,
                "Find Objects with no name lists every object below the root",
                2f,
                ((Number) runner.variable("allBelow")).floatValue(),
                EPS);
        // ⚠️ From itself counts when it carries the name asked for — the rule Find Object already
        // had (findByName answers the root first) and which Find Objects was silently missing, so
        // a search for the object you are standing on came back empty. The empty name above still
        // means "what is below me", and the root is not in that answer; these two are the pair.
        assertEq(
                helper,
                "Find Objects named after the root itself finds it, and only it",
                1f,
                ((Number) runner.variable("rootCount")).floatValue(),
                EPS);
        assertTrue(
                helper,
                "and the root is the object it hands back, first: " + runner.variable("rootNamed"),
                runner.variable("rootNamed") instanceof java.util.List<?> named
                        && !named.isEmpty()
                        && named.getFirst() == root.owner());
        assertEq(
                helper,
                "while a name nothing carries finds nothing — From is counted for its name, " + "not for being From",
                0f,
                ((Number) runner.variable("noneCount")).floatValue(),
                EPS);
        assertEq(
                helper,
                "Get Component index 1 is the brain's second script component",
                brain.components().stream()
                        .filter(c -> c instanceof ScriptComponent)
                        .toList()
                        .get(1),
                runner.variable("secondScript"));
        // ⚠️ An empty type means "any kind", so the index counts EVERY component rather than every
        // component of one type. The root carries the mover first and this script second, so index
        // 1 with no type is the script — and the same index with the script's type would be
        // nothing. A tree whose components were all one kind could not tell those apart.
        assertEq(
                helper,
                "Get Component with an empty type counts every kind: index 1 on the root "
                        + "is the script sitting behind the mover — "
                        + root.owner().components(),
                root,
                runner.variable("anySecond"));
        assertEq(
                helper,
                "and the SAME index with the script's type finds nothing, because the root "
                        + "has only one of those: the type really is a filter",
                false,
                runner.variable("typedSecondOk"));
        assertEq(helper, "Get Components counts both", 2f, ((Number) runner.variable("scriptCount")).floatValue(), EPS);
        assertEq(helper, "index 2 is nothing", false, runner.variable("thirdOk"));
        assertEq(helper, "Is Component Enabled reads the switch", true, runner.variable("firstEnabled"));
        assertEq(helper, "Get Component Owner is the brain", brain, runner.variable("ownerOfSecond"));

        ((ScriptComponent) runner.variable("secondScript")).setEnabled(false);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "switched off, Is Component Enabled says so", false, runner.variable("secondEnabled"));
        helper.succeed();
    }

    /**
     * A timer set by event runs the script's Custom Script Event on the tree's clock, its handle steers
     * it from the Java side and from the handle nodes, a Custom Script Event is called from the graph,
     * and Get Time Since Creation counts the tree's ticks (design doc 24 §14.3).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTimerByEventRunsACustomEventAndItsHandleSteersIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(timerScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity); // tick 1: Begin Play sets the looping timer and calls the event
        ScriptComponent root = scriptOf(helper, entity);
        EsScriptRunner runner = root.runner();
        assertTrue(
                helper,
                "Call Custom Script Event ran the entry in the same tick",
                "yes".equals(runner.variable("greeted")));
        assertEq(helper, "and said it found the event", true, runner.variable("greetOk"));
        assertEq(helper, "calling an event no script declares says so", false, runner.variable("unknownOk"));
        assertTrue(
                helper,
                "the timer's handle is a real one: " + runner.variable("handle"),
                runner.variable("handle") instanceof com.lowdragmc.entitystudio.runtime.prefab.ESTimers.Handle h
                        && h.isSet());
        assertTrue(
                helper,
                "the script declares the two events",
                root.customScriptEventNames().containsAll(java.util.Set.of("pulse", "greet")));
        for (int i = 2; i <= 20; i++) {
            ESLevelRuntime.tick(entity);
        }
        // set at tick 1 with a rate of 0.1 s, so due on ticks 3, 5, 7, …, 19: nine firings by tick 20
        assertEq(
                helper,
                "a looping timer by event fired its Custom Script Event once per rate",
                9f,
                ((Number) runner.variable("pulses")).floatValue(),
                EPS);
        assertEq(helper, "Is Timer Active reads it as active", true, runner.variable("active"));
        float remaining = ((Number) runner.variable("remaining")).floatValue();
        assertTrue(
                helper,
                "Get Timer Remaining is within one rate: " + remaining,
                remaining > 0f && remaining <= 0.1f + EPS);
        assertEq(
                helper,
                "Get Time Since Creation counts the tree's ticks",
                20 * 0.05f,
                ((Number) runner.variable("since")).floatValue(),
                1e-3f);

        // the same handle from Java: pause, unpause, clear — the nodes are shells over these
        var timers = root.owner().tree().timers();
        var handle = (com.lowdragmc.entitystudio.runtime.prefab.ESTimers.Handle) runner.variable("handle");
        timers.pause(handle);
        for (int i = 0; i < 4; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(helper, "paused, it fired no more", 9f, ((Number) runner.variable("pulses")).floatValue(), EPS);
        assertEq(helper, "and Is Timer Active says so", false, runner.variable("active"));
        timers.unpause(handle);
        for (int i = 0; i < 2; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(
                helper,
                "unpaused, it went on from where it stopped",
                10f,
                ((Number) runner.variable("pulses")).floatValue(),
                EPS);
        timers.clear(handle);
        for (int i = 0; i < 10; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(helper, "cleared, it is over", 10f, ((Number) runner.variable("pulses")).floatValue(), EPS);
        assertEq(
                helper,
                "and Get Timer Remaining answers -1 for it",
                -1f,
                ((Number) runner.variable("remaining")).floatValue(),
                EPS);
        helper.succeed();
    }

    /**
     * Begin Play → Set Timer by Event("pulse", 0.1, looping) → handle; → Call Custom Script Event("greet")
     * → greetOk; → Call Custom Script Event("nobody") → unknownOk. Custom Script Event "pulse" → pulses += 1;
     * Custom Script Event "greet" → greeted = "yes". Tick → active = Is Timer Active(handle), remaining =
     * Get Timer Remaining(handle), since = Get Time Since Creation.
     */
    private static CompoundTag timerScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var handleVar = (VariableDeclarationModelBase) model.createVariable(
                "handle",
                com.lowdragmc.entitystudio.runtime.prefab.ESTimers.Handle.class,
                null,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var pulses = (VariableDeclarationModelBase) model.createVariable(
                "pulses", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel setTimer = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.TimerLibrary.class,
                "setTimerByEvent",
                new Vector2f(200, 0));
        GraphAuthoring.wire(
                model, GraphAuthoring.addCreateEvent(model, "pulse", new Vector2f(0, 150)), "event", setTimer, "event");
        GraphAuthoring.setInputConstant(setTimer, "time", 0.1f);
        GraphAuthoring.setInputConstant(setTimer, "looping", true);
        GraphAuthoring.wire(model, begin, "next", setTimer, "trigger");
        NodeModel keepHandle = setFrom(model, "handle", setTimer, MemberNodes.RESULT, 400, 0);
        GraphAuthoring.wire(model, setTimer, "next", keepHandle, "trigger");
        NodeModel greet = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(600, 0));
        GraphAuthoring.setOption(greet, "event", "greet");
        GraphAuthoring.wire(model, keepHandle, "next", greet, "trigger");
        NodeModel greetOk = setFrom(model, "greetOk", greet, "ok", 800, 0);
        GraphAuthoring.wire(model, greet, "next", greetOk, "trigger");
        NodeModel nobody = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CallCustomScriptEvent.class,
                new Vector2f(1000, 0));
        GraphAuthoring.setOption(nobody, "event", "nobody");
        GraphAuthoring.wire(model, greetOk, "next", nobody, "trigger");
        GraphAuthoring.wire(model, nobody, "next", setFrom(model, "unknownOk", nobody, "ok", 1200, 0), "trigger");

        NodeModel pulse = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 300));
        GraphAuthoring.setOption(pulse, "name", "pulse");
        var readPulses = model.createVariableNode(pulses, new Vector2f(100, 400), null, null);
        NodeModel addPulse = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 400));
        model.createWire(GraphAuthoring.port(addPulse, PortIds.in(1), true), readPulses.getOutputPort());
        GraphAuthoring.setInputConstant(addPulse, PortIds.in(2), 1f);
        GraphAuthoring.wire(model, pulse, "next", setFrom(model, "pulses", addPulse, "out", 300, 300), "trigger");

        NodeModel greetEntry = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 500));
        GraphAuthoring.setOption(greetEntry, "name", "greet");
        GraphAuthoring.wire(model, greetEntry, "next", setConstant(model, "greeted", "yes", 200, 500), "trigger");

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 700));
        var readHandle = model.createVariableNode(handleVar, new Vector2f(100, 800), null, null);
        // the tree's timers are script functions, with no target: the run's own tree is the only one there is
        String result = com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT;
        NodeModel isActive = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.prefab.ESTimers.class,
                "isTimerActive",
                new Vector2f(200, 800));
        model.createWire(GraphAuthoring.port(isActive, "handle", true), readHandle.getOutputPort());
        NodeModel setActive = setFrom(model, "active", isActive, result, 300, 700);
        GraphAuthoring.wire(model, tick, "next", setActive, "trigger");
        var readHandleAgain = model.createVariableNode(handleVar, new Vector2f(400, 800), null, null);
        NodeModel remaining = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.prefab.ESTimers.class,
                "getTimerRemaining",
                new Vector2f(500, 800));
        model.createWire(GraphAuthoring.port(remaining, "handle", true), readHandleAgain.getOutputPort());
        NodeModel setRemaining = setFrom(model, "remaining", remaining, result, 600, 700);
        GraphAuthoring.wire(model, setActive, "next", setRemaining, "trigger");
        NodeModel since = GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.prefab.ESTimers.class,
                "getTimeSinceCreation",
                new Vector2f(800, 800));
        GraphAuthoring.wire(model, setRemaining, "next", setFrom(model, "since", since, result, 900, 700), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A stateful flow node from the blueprint library keeps its state per running script, across
     * ticks: {@code Do Once} fed from Tick passes once. What proves the executor's "entered pin"
     * and the node's state reach a script the way they reach any graph.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDoOnceInAScriptPassesOnceAcrossTicks(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(doOnceScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        for (int i = 0; i < 5; i++) {
            ESLevelRuntime.tick(entity);
        }
        EsScriptRunner runner = scriptOf(helper, entity).runner();
        assertEq(
                helper,
                "five Ticks through a Do Once passed exactly once",
                1f,
                ((Number) runner.variable("passes")).floatValue(),
                EPS);
        helper.succeed();
    }

    /** Tick → Do Once → passes += 1. */
    private static CompoundTag doOnceScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var passes = (VariableDeclarationModelBase) model.createVariable(
                "passes", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel once = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.DoOnceNode.class, new Vector2f(200, 0));
        GraphAuthoring.wire(model, tick, "next", once, "in");
        var read = model.createVariableNode(passes, new Vector2f(300, 100), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(400, 100));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), read.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        GraphAuthoring.wire(model, once, "out", setFrom(model, "passes", add, "out", 500, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Tick → the kit's readings into variables. */
    private static CompoundTag kitScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel path = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 150));
        GraphAuthoring.setInputConstant(path, "path", "brain/hand");
        NodeModel bare = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 250));
        GraphAuthoring.setInputConstant(bare, "path", "hand");
        NodeModel wrong = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 350));
        GraphAuthoring.setInputConstant(wrong, "path", "hand/brain");
        NodeModel all = GraphAuthoring.addFunction(model, ESObject.class, "findObjects", new Vector2f(0, 450));
        // the same function asked for the name the root itself carries: the object searched from counts when it
        // matches
        NodeModel rootNamed = GraphAuthoring.addFunction(model, ESObject.class, "findObjects", new Vector2f(0, 480));
        GraphAuthoring.setInputConstant(rootNamed, "name", "Root");
        // ⚠️ …and asked for one nothing in the tree carries, so "it counts itself" cannot be read as "it always
        // counts itself": without the name test that rule would answer this one too
        NodeModel noneNamed = GraphAuthoring.addFunction(model, ESObject.class, "findObjects", new Vector2f(0, 500));
        GraphAuthoring.setInputConstant(noneNamed, "name", "NoSuchObject");
        // and one Get Component left with NO type, which means any kind — so its index counts the
        // mover as well as the script, and index 1 on the root is the script behind it
        NodeModel anySecond = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 480));
        GraphAuthoring.setInputConstant(anySecond, "index", 1);
        // ⚠️ …and the same index WITH the script's type, which must find nothing: the root carries
        // one script and one mover, so this is the reading that says the type is a filter at all.
        // Without it, a search that ignored its type argument would answer every check here.
        NodeModel typedSecond =
                GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 500));
        GraphAuthoring.setInputConstant(typedSecond, "type", ScriptComponent.TYPE);
        GraphAuthoring.setInputConstant(typedSecond, "index", 1);
        NodeModel brain = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 550));
        GraphAuthoring.setInputConstant(brain, "path", "brain");
        NodeModel second = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 550));
        GraphAuthoring.setInputConstant(second, "type", ScriptComponent.TYPE);
        GraphAuthoring.setInputConstant(second, "index", 1);
        GraphAuthoring.wire(model, brain, MemberNodes.RESULT, second, ScriptTargets.PORT);
        NodeModel third = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 650));
        GraphAuthoring.setInputConstant(third, "type", ScriptComponent.TYPE);
        GraphAuthoring.setInputConstant(third, "index", 2);
        GraphAuthoring.wire(model, brain, MemberNodes.RESULT, third, ScriptTargets.PORT);
        NodeModel first = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 750));
        GraphAuthoring.setInputConstant(first, "type", ScriptComponent.TYPE);
        GraphAuthoring.wire(model, brain, MemberNodes.RESULT, first, ScriptTargets.PORT);
        NodeModel scripts = GraphAuthoring.addFunction(model, ESObject.class, "getComponents", new Vector2f(300, 850));
        GraphAuthoring.setInputConstant(scripts, "type", ScriptComponent.TYPE);
        GraphAuthoring.wire(model, brain, MemberNodes.RESULT, scripts, ScriptTargets.PORT);
        NodeModel firstEnabled =
                GraphAuthoring.addFunction(model, ESComponent.class, "isComponentEnabled", new Vector2f(600, 750));
        GraphAuthoring.wire(model, first, MemberNodes.RESULT, firstEnabled, ScriptTargets.PORT);
        NodeModel secondEnabled =
                GraphAuthoring.addFunction(model, ESComponent.class, "isComponentEnabled", new Vector2f(600, 550));
        GraphAuthoring.wire(model, second, MemberNodes.RESULT, secondEnabled, ScriptTargets.PORT);
        NodeModel ownerOfSecond =
                GraphAuthoring.addFunction(model, ESComponent.class, "getComponentOwner", new Vector2f(600, 600));
        GraphAuthoring.wire(model, second, MemberNodes.RESULT, ownerOfSecond, ScriptTargets.PORT);

        NodeModel chain = setFrom(model, "pathOk", some(model, path, 150, 150), "out", 300, 0);
        GraphAuthoring.wire(model, tick, "next", chain, "trigger");
        NodeModel[] steps = {
            setFrom(model, "bareOk", some(model, bare, 150, 250), "out", 500, 0),
            setFrom(model, "wrongOk", some(model, wrong, 150, 350), "out", 700, 0),
            setFrom(model, "allBelow", howMany(model, all, 150, 450), "size", 900, 0),
            setFrom(model, "rootCount", howMany(model, rootNamed, 150, 480), "size", 950, 0),
            setFrom(model, "rootNamed", rootNamed, MemberNodes.RESULT, 1000, 0),
            setFrom(model, "noneCount", howMany(model, noneNamed, 150, 500), "size", 1020, 0),
            setFrom(model, "anySecond", anySecond, MemberNodes.RESULT, 1050, 0),
            setFrom(model, "typedSecondOk", some(model, typedSecond, 450, 500), "out", 1070, 0),
            setFrom(model, "secondScript", second, MemberNodes.RESULT, 1100, 0),
            setFrom(model, "scriptCount", howMany(model, scripts, 450, 850), "size", 1300, 0),
            setFrom(model, "thirdOk", some(model, third, 450, 650), "out", 1500, 0),
            setFrom(model, "firstEnabled", firstEnabled, MemberNodes.RESULT, 1700, 0),
            setFrom(model, "secondEnabled", secondEnabled, MemberNodes.RESULT, 1900, 0),
            setFrom(model, "ownerOfSecond", ownerOfSecond, MemberNodes.RESULT, 2100, 0),
        };
        for (NodeModel step : steps) {
            GraphAuthoring.wire(model, chain, "next", step, "trigger");
            chain = step;
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Root script: Tick → Set Script Variable(target = brain, script = the brain's, "speed", 7 as a
     * typed constant) → Set Script Variable(brain, "hidden", 9) → hiddenOk → Set Script Variable
     * (brain, script = the ROOT's own asset, "speed", 9) → castOk; peek = Get Script Variable
     * (brain, script = the brain's, "speed"); when the exposed {@code switchOff} is true, Set
     * Component Enabled(Get Component(brain, script), false).
     *
     * <p>Authored with the brain's script already in the library: naming it types the value pins,
     * which is what lets 7 sit on the pin as a plain constant — an untyped pin has no constant slot.
     */
    private static CompoundTag crossScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var switchOff = (VariableDeclarationModelBase) model.createVariable(
                "switchOff",
                boolean.class,
                false,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        switchOff.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel brain = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 200));
        GraphAuthoring.setInputConstant(brain, "path", "brain");
        // 9, for the two pins that stay untyped (a private name, a script that does not declare speed)
        NodeModel nine = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(0, 500));
        GraphAuthoring.setInputConstant(nine, PortIds.in(1), 9f);
        GraphAuthoring.setInputConstant(nine, PortIds.in(2), 0f);
        NodeModel setSpeed = GraphAuthoring.addNode(model, EsScriptNodes.SetScriptVariable.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(setSpeed, EsScriptNodes.SCRIPT_OPTION, Library.BRAIN_REF);
        GraphAuthoring.setOption(setSpeed, EsScriptNodes.VARIABLE_OPTION, "speed");
        if (!TypeHandles.FLOAT.equals(
                GraphAuthoring.port(setSpeed, "value", true).getDataTypeHandle())) {
            throw new IllegalStateException("naming the brain's script did not type the value pin: "
                    + GraphAuthoring.port(setSpeed, "value", true).getDataTypeHandle());
        }
        GraphAuthoring.setInputConstant(setSpeed, "value", 7f);
        GraphAuthoring.wire(
                model,
                brain,
                MemberNodes.RESULT,
                setSpeed,
                com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        GraphAuthoring.wire(model, tick, "next", setSpeed, "trigger");
        NodeModel setHidden =
                GraphAuthoring.addNode(model, EsScriptNodes.SetScriptVariable.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(setHidden, EsScriptNodes.SCRIPT_OPTION, Library.BRAIN_REF);
        GraphAuthoring.setOption(setHidden, EsScriptNodes.VARIABLE_OPTION, "hidden");
        GraphAuthoring.wire(
                model,
                brain,
                MemberNodes.RESULT,
                setHidden,
                com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        GraphAuthoring.wire(model, nine, "out", setHidden, "value");
        GraphAuthoring.wire(model, setSpeed, "next", setHidden, "trigger");
        NodeModel setHiddenOk = setFrom(model, "hiddenOk", setHidden, "ok", 900, 0);
        GraphAuthoring.wire(model, setHidden, "next", setHiddenOk, "trigger");
        // the cast: the brain runs BRAIN_REF, not the root's own script, so this one is refused
        NodeModel setWrong =
                GraphAuthoring.addNode(model, EsScriptNodes.SetScriptVariable.class, new Vector2f(600, 350));
        GraphAuthoring.setOption(setWrong, EsScriptNodes.SCRIPT_OPTION, SCRIPT_REF);
        GraphAuthoring.setOption(setWrong, EsScriptNodes.VARIABLE_OPTION, "speed");
        GraphAuthoring.wire(
                model,
                brain,
                MemberNodes.RESULT,
                setWrong,
                com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        GraphAuthoring.wire(model, nine, "out", setWrong, "value");
        GraphAuthoring.wire(model, setHiddenOk, "next", setWrong, "trigger");
        NodeModel setCastOk = setFrom(model, "castOk", setWrong, "ok", 900, 350);
        GraphAuthoring.wire(model, setWrong, "next", setCastOk, "trigger");
        NodeModel peek = GraphAuthoring.addNode(model, EsScriptNodes.GetScriptVariable.class, new Vector2f(900, 200));
        GraphAuthoring.setOption(peek, EsScriptNodes.SCRIPT_OPTION, Library.BRAIN_REF);
        GraphAuthoring.setOption(peek, EsScriptNodes.VARIABLE_OPTION, "speed");
        if (!TypeHandles.FLOAT.equals(GraphAuthoring.port(peek, "value", false).getDataTypeHandle())) {
            throw new IllegalStateException("naming the brain's script did not type Get Script Variable's value pin");
        }
        GraphAuthoring.wire(
                model, brain, MemberNodes.RESULT, peek, com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        NodeModel setPeek = setFrom(model, "peek", peek, "value", 1200, 0);
        GraphAuthoring.wire(model, setCastOk, "next", setPeek, "trigger");
        // switchOff ? Set Component Enabled(Get Component(brain, "script"), false)
        var readSwitch = model.createVariableNode(switchOff, new Vector2f(1200, 350), null, null);
        NodeModel branch = GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(1500, 0));
        model.createWire(GraphAuthoring.port(branch, "cond", true), readSwitch.getOutputPort());
        GraphAuthoring.wire(model, setPeek, "next", branch, "in");
        NodeModel getScript =
                GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(1500, 350));
        GraphAuthoring.setInputConstant(getScript, "type", ScriptComponent.TYPE);
        GraphAuthoring.wire(
                model,
                brain,
                MemberNodes.RESULT,
                getScript,
                com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        NodeModel off =
                GraphAuthoring.addFunction(model, ESComponent.class, "setComponentEnabled", new Vector2f(1800, 0));
        GraphAuthoring.setInputConstant(off, "enabled", false);
        GraphAuthoring.wire(model, getScript, MemberNodes.RESULT, off, ScriptTargets.PORT);
        GraphAuthoring.wire(model, branch, "trueExec", off, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The brain: exposed speed (2), private hidden (1); Tick → seen = speed, hiddenSeen = hidden, ticks + 1; poke(x) → poked = x. */
    private static CompoundTag brainScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var speed = (VariableDeclarationModelBase) model.createVariable(
                "speed", float.class, 2f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        speed.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        var hidden = (VariableDeclarationModelBase) model.createVariable(
                "hidden", float.class, 1f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var ticks = (VariableDeclarationModelBase) model.createVariable(
                "ticks", float.class, 0f, com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        // its own speed through Get Script Variable with the target unwired: the owner's own script.
        // No script named — this script is not in any library while it is being authored — so
        // this is the untyped, match-by-name form
        NodeModel readSpeed =
                GraphAuthoring.addNode(model, EsScriptNodes.GetScriptVariable.class, new Vector2f(200, 150));
        GraphAuthoring.setOption(readSpeed, EsScriptNodes.VARIABLE_OPTION, "speed");
        NodeModel setSeen = setFrom(model, "seen", readSpeed, "value", 400, 0);
        GraphAuthoring.wire(model, tick, "next", setSeen, "trigger");
        var readHidden = model.createVariableNode(hidden, new Vector2f(400, 150), null, null);
        NodeModel setHiddenSeen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(setHiddenSeen, "varName", "hiddenSeen");
        model.createWire(GraphAuthoring.port(setHiddenSeen, "value", true), readHidden.getOutputPort());
        GraphAuthoring.wire(model, setSeen, "next", setHiddenSeen, "trigger");
        var readTicks = model.createVariableNode(ticks, new Vector2f(600, 300), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(800, 300));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readTicks.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel setTicks = setFrom(model, "ticks", add, "out", 1000, 0);
        GraphAuthoring.wire(model, setHiddenSeen, "next", setTicks, "trigger");
        // poke(x: float) → poked = x, for the caller aimed at this script from another object
        NodeModel poke = GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 600));
        GraphAuthoring.setOption(poke, "name", "poke");
        GraphAuthoring.setOption(
                poke, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("x", TypeHandles.FLOAT))));
        GraphAuthoring.wire(model, poke, "next", setFrom(model, "poked", poke, "p0", 200, 600), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * An exposed <b>ESComponent</b> variable: set to the brain's script component, the running
     * script reads that component; the component keeps it as a reference by object uuid and the
     * component's own id, which survives its NBT.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anExposedComponentVariableIsAReferenceToOneComponent(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(
                componentReferenceScript(),
                null,
                root -> {
                    ESObject brain = root.findByName("brain");
                    ScriptComponent second = new ScriptComponent();
                    second.setScriptRef(Library.BRAIN_REF);
                    brain.addComponent(second);
                },
                brainScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        ScriptComponent root = scriptOf(helper, entity);
        ESObject brain = root.owner().findByName("brain");
        java.util.List<ScriptComponent> scripts = brain.components().stream()
                .filter(c -> c instanceof ScriptComponent)
                .map(c -> (ScriptComponent) c)
                .toList();
        assertEq(helper, "the brain carries two script components", 2, scripts.size());
        EsScriptRunner runner = root.runner();
        assertTrue(helper, "unset, the script reads null", runner.variable("seenComponent") == null);

        root.setVariable("brainScript", scripts.get(1));
        Object stored = root.variableOverride("brainScript");
        assertTrue(
                helper,
                "kept as a reference: " + stored,
                stored instanceof com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef ref
                        && brain.uuid().equals(ref.object())
                        && scripts.get(1).id().equals(ref.component()));
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "and the running script reads the second script component itself",
                runner.variable("seenComponent") == scripts.get(1));

        CompoundTag saved = root.serialize();
        ScriptComponent copy = new ScriptComponent();
        copy.deserialize(saved);
        assertTrue(
                helper,
                "the reference survives the component's NBT, readable off any tree",
                copy.variableOverride("brainScript")
                                instanceof com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef ref
                        && scripts.get(1).id().equals(ref.component()));

        ESObject stranger = new ESObject("stranger");
        ScriptComponent strangersScript = stranger.addComponent(new ScriptComponent());
        root.setVariable("brainScript", new com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef(strangersScript));
        ESLevelRuntime.tick(entity);
        assertTrue(
                helper,
                "pointing at no component of this tree, the script reads null",
                runner.variable("seenComponent") == null);
        helper.succeed();
    }

    /** Tick → seenComponent = brainScript (exposed, ESComponent). */
    private static CompoundTag componentReferenceScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var brainScript = (VariableDeclarationModelBase) model.createVariable(
                "brainScript",
                com.lowdragmc.entitystudio.runtime.prefab.ESComponent.class,
                null,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        brainScript.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        var read = model.createVariableNode(brainScript, new Vector2f(200, 150), null, null);
        NodeModel setSeen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(setSeen, "varName", "seenComponent");
        model.createWire(GraphAuthoring.port(setSeen, "value", true), read.getOutputPort());
        GraphAuthoring.wire(model, tick, "next", setSeen, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Tick → seenWeapon = weapon (exposed, Object). */
    private static CompoundTag referenceScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var weapon = (VariableDeclarationModelBase) model.createVariable(
                "weapon",
                ESObject.class,
                null,
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        weapon.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        var readWeapon = model.createVariableNode(weapon, new Vector2f(200, 150), null, null);
        NodeModel setSeen = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(setSeen, "varName", "seenWeapon");
        var wire = model.createWire(GraphAuthoring.port(setSeen, "value", true), readWeapon.getOutputPort());
        if (wire == null) {
            throw new IllegalStateException("the script graph refused an Object variable into Set Var's value ("
                    + readWeapon.getOutputPort().getDataTypeHandle() + " -> "
                    + GraphAuthoring.port(setSeen, "value", true).getDataTypeHandle() + ")");
        }
        GraphAuthoring.wire(model, tick, "next", setSeen, "trigger");
        // a second read behind the first: proves a null reference does not stop the chain
        var label = (VariableDeclarationModelBase) model.createVariable(
                "label", String.class, "", com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readLabel = model.createVariableNode(label, new Vector2f(400, 150), null, null);
        NodeModel setLabel = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, 0));
        GraphAuthoring.setOption(setLabel, "varName", "seenLabel");
        model.createWire(GraphAuthoring.port(setLabel, "value", true), readLabel.getOutputPort());
        GraphAuthoring.wire(model, setSeen, "next", setLabel, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void installServer(AssetSource library) {
        ESAssets.installServer(ESAssets.of(library));
    }

    private record Library(
            CompoundTag script,
            @Nullable CompoundTag savedComponent,
            @Nullable java.util.function.Consumer<ESObject> decorate,
            @Nullable CompoundTag brainScript)
            implements AssetSource {

        /** A second script, on a child object called {@code brain}, when {@code brainScript} is given. */
        static final String BRAIN_REF = "estest:brain_script";

        Library(CompoundTag script) {
            this(script, null, null, null);
        }

        Library(CompoundTag script, @Nullable CompoundTag savedComponent) {
            this(script, savedComponent, null, null);
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            if (kind == ESAssetKinds.SCRIPT) {
                return kind.cast(SCRIPT_REF.equals(ref) ? script : BRAIN_REF.equals(ref) ? brainScript : null);
            }
            return null;
        }

        private ESObject template() {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            ScriptComponent component = new ScriptComponent();
            if (savedComponent != null) {
                component.deserialize(savedComponent); // a saved prefab's component, values and all
            }
            component.setScriptRef(SCRIPT_REF);
            root.addComponent(component);
            if (brainScript != null) {
                ESObject brain = new ESObject("brain");
                ScriptComponent second = new ScriptComponent();
                second.setScriptRef(BRAIN_REF);
                brain.addComponent(second);
                root.addChild(brain);
            }
            if (decorate != null) {
                decorate.accept(root);
            }
            return root;
        }
    }

    private static StudioEntity scripted(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        installServer(new Library(contextScript()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    private static ScriptComponent scriptOf(GameTestHelper helper, StudioEntity entity) {
        ScriptComponent component = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built a script component", component != null);
        assertTrue(helper, "and its script resolved", component.runner() != null);
        return component;
    }

    private static float ticksOf(ScriptComponent component) {
        Object ticks = component.runner().variable("ticks");
        return ticks instanceof Number n ? n.floatValue() : -1f;
    }

    // ---- tests ----

    /**
     * The order of an actor blueprint's life: {@code Begin Play} once, {@code Tick} every tick,
     * {@code End Play} once when the component stops — and {@code Begin Play} again when it is
     * switched back on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void beginPlayThenTicksThenEndPlay(GameTestHelper helper) {
        StudioEntity entity = scripted(helper);
        ScriptComponent component = scriptOf(helper, entity);
        EsScriptRunner runner = component.runner();

        assertEq(helper, "after the first tick the script has begun and ticked", "ticked", runner.variable("phase"));
        assertEq(helper, "one tick, one count", 1f, ticksOf(component), EPS);
        assertEq(
                helper,
                "the tick carries the simulation step",
                0.05f,
                ((Number) runner.variable("dt")).floatValue(),
                EPS);
        for (int i = 0; i < 4; i++) {
            ESLevelRuntime.tick(entity);
        }
        assertEq(helper, "five ticks, five counts", 5f, ticksOf(component), EPS);

        component.setEnabled(false);
        assertEq(helper, "switching it off ended play", "ended", runner.variable("phase"));
        ESLevelRuntime.tick(entity);
        ESLevelRuntime.tick(entity);
        assertEq(helper, "and a disabled script does not tick", 5f, ticksOf(component), EPS);

        assertEq(helper, "one Begin Play so far", 1f, ((Number) runner.variable("begins")).floatValue(), EPS);
        component.setEnabled(true);
        assertEq(
                helper,
                "switching it on does not begin play until the tick that runs it",
                "ended",
                runner.variable("phase"));
        ESLevelRuntime.tick(entity);
        assertEq(helper, "on which it began play again", 2f, ((Number) runner.variable("begins")).floatValue(), EPS);
        assertEq(helper, "and ticked", 6f, ticksOf(component), EPS);
        helper.succeed();
    }

    /**
     * What the context nodes answer on the server: the authority, with the entity the prefab is
     * on — the same {@link net.minecraft.world.entity.Entity} instance, not a lookalike — and the
     * {@code Switch Has Authority} run down its authority exit.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onTheServerAScriptIsTheAuthorityAndSeesItsEntity(GameTestHelper helper) {
        StudioEntity entity = scripted(helper);
        EsScriptRunner runner = scriptOf(helper, entity).runner();

        assertEq(helper, "Get Net Role", NetRole.AUTHORITY, runner.variable("role"));
        assertEq(helper, "Is Server", true, runner.variable("server"));
        assertEq(helper, "Switch Has Authority took the authority exit", "authority", runner.variable("branch"));
        assertEq(helper, "Get Host Entity says there is one", true, runner.variable("hostOk"));
        assertTrue(helper, "and it is THE entity, by identity", runner.variable("host") == entity);
        helper.succeed();
    }

    /**
     * The whole of {@code NetRole.of} — all three branches — which is the rule {@code NetRole} and
     * {@code MovementRole} are two spellings of (doc 24 §5.2).
     *
     * <p>⚠️ This used to read {@code assertEq("same answer from both", mover.role().name(),
     * context.role().name())} on a hand-built context, and that comparison could not fail: on a
     * server both sides are {@code AUTHORITY} by construction — {@code of} does not so much as look
     * at its second argument when the level is not client-side — so it put one constant beside
     * another. The two <i>client</i> roles, the only place the two spellings could disagree, were
     * never reached, and cannot be from a GameTest at all, which has no client level. So this
     * asserts the rule directly; that a real connection's two copies each report the branch this
     * table gives them is {@code es_mp_script_role}'s.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void netRoleIsTheServersAuthorityAndTheClientsTwoRoles(GameTestHelper helper) {
        assertEq(helper, "the server is the authority whoever is steering", NetRole.AUTHORITY, NetRole.of(false, true));
        assertEq(helper, "and over a body nobody is steering", NetRole.AUTHORITY, NetRole.of(false, false));
        assertEq(helper, "the client driving the entity is autonomous", NetRole.AUTONOMOUS, NetRole.of(true, true));
        assertEq(helper, "every other client's copy is simulated", NetRole.SIMULATED, NetRole.of(true, false));
        assertTrue(
                helper,
                "and only the authority has authority",
                NetRole.AUTHORITY.hasAuthority()
                        && !NetRole.AUTONOMOUS.hasAuthority()
                        && !NetRole.SIMULATED.hasAuthority());

        // and a script's context on this server reads that same table, plus what else a server is
        StudioEntity entity = scripted(helper);
        ScriptComponent component = scriptOf(helper, entity);
        ScriptContext context = ScriptContext.of(component.owner(), component, 0f, null);
        assertEq(helper, "which is what a script running on the server is handed", NetRole.AUTHORITY, context.role());
        assertTrue(helper, "and the server is locally controlling its own mob", context.isLocallyControlled());
        assertTrue(helper, "on a game test server, which is not dedicated", !context.isDedicatedServer());
        helper.succeed();
    }

    /**
     * A context with nothing behind it — a test's stub, the editor drawing a pin — is a standalone
     * authority with no entity, and every node answers accordingly rather than throwing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aContextWithNoTreeIsAStandaloneAuthority(GameTestHelper helper) {
        ScriptContext bare = ScriptContext.standalone(null, 0.25f);
        assertEq(helper, "role", "AUTHORITY", bare.role().name());
        assertTrue(helper, "server", bare.isServer());
        assertTrue(helper, "no entity", bare.hostEntity() == null);
        assertTrue(helper, "no level", bare.level() == null);
        assertTrue(helper, "not locally controlled: nothing to control", !bare.isLocallyControlled());
        assertEq(helper, "delta", 0.25f, bare.deltaSeconds(), EPS);

        EsScriptRunner runner = EsScriptRunner.of(contextScript());
        assertTrue(helper, "the script loads without a tree", runner != null);
        runner.execute(bare, runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
        assertTrue(helper, "and runs without throwing", !runner.hasFailed());
        assertEq(helper, "Get Host Entity says no", false, runner.variable("hostOk"));
        assertEq(helper, "Switch Has Authority still takes authority", "authority", runner.variable("branch"));
        helper.succeed();
    }

    // ---- the notify handler ----

    /** {@code Anim Notify -> fired = name -> who = entity}: the notify script's two useful pins. */
    private static CompoundTag notifyScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.AnimNotify.class, new Vector2f(0, 0));
        NodeModel setFired = setFrom(model, "fired", entry, "name", 300, 0);
        GraphAuthoring.wire(model, entry, "next", setFired, "trigger");
        NodeModel setWho = setFrom(model, "who", entry, "entity", 600, 0);
        GraphAuthoring.wire(model, setFired, "next", setWho, "trigger");
        // two more entries, filtered: one for the notify that fires, one for a name that never does
        NodeModel forHit = GraphAuthoring.addNode(model, EsScriptNodes.AnimNotify.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(forHit, "notify", "hit");
        NodeModel setFiltered = setConstant(model, "filtered", "yes", 300, 300);
        GraphAuthoring.wire(model, forHit, "next", setFiltered, "trigger");
        NodeModel forOther = GraphAuthoring.addNode(model, EsScriptNodes.AnimNotify.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(forOther, "notify", "other");
        NodeModel setWrong = setConstant(model, "wrong", "yes", 300, 600);
        GraphAuthoring.wire(model, forOther, "next", setWrong, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static Clip clipWithNotifies(NotifyEvent... notifies) {
        Track track =
                new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        return new Clip("walk", 1f, true, new Track[] {track}, notifies, null);
    }

    /** {@code SequencePlayer(walk) → Output}: enough graph to carry a clip's notifies. */
    private static AnimationBlueprint playerBlueprint() {
        return ESGameTestHelpers.clipBlueprint("walk");
    }

    /**
     * ⭐ <b>The notify blueprint, end to end on an entity</b>: a clip notify whose handler is
     * {@code es:script} enters the script's {@code Anim Notify} entry with the notify's name, its
     * arguments and the animated entity — delivered by the frame's join, on the game thread, with
     * nothing hand-driven in between.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNotifyScriptRunsWithTheAnimatedEntity(GameTestHelper helper) {
        CompoundTag script = notifyScript();
        ScriptNotify handler = new ScriptNotify();
        handler.setScriptRef(SCRIPT_REF);
        handler.setName("hit");

        ESGameTestHelpers.buildFloor(helper);
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var component = ESGameTestHelpers.giveBlueprint(
                pig,
                playerBlueprint(),
                ESGameTestHelpers.clipLibrary(
                        ref -> clipWithNotifies(NotifyEvent.instant(1, 0.5f, 0, handler)),
                        ref -> SCRIPT_REF.equals(ref) ? script : null));
        component.setUpdateRateOptimization(false);

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.frameThenTick(pig); // a third of a second: short of the notify
        }
        EsScriptRunner shared = handler.runner(false);
        assertTrue(helper, "nothing has fired yet", shared == null || shared.variable("fired") == null);

        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.frameThenTick(pig); // past 0.5 s
        }
        shared = handler.runner(false);
        assertTrue(helper, "the handler's runner for this side exists now", shared != null);
        assertEq(helper, "the script was entered with the notify's name", "hit", shared.variable("fired"));
        assertTrue(helper, "and with the animated entity itself", shared.variable("who") == pig);
        assertEq(helper, "an entry filtered to this name ran too", "yes", shared.variable("filtered"));
        assertTrue(helper, "and one filtered to another name did not", shared.variable("wrong") == null);
        assertTrue(helper, "without the script giving up", !shared.hasFailed());
        helper.succeed();
    }
}
