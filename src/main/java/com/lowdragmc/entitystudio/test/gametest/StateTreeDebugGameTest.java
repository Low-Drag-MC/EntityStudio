package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEventType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugBreak;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugCommands;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeReading;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The state tree debugger's server half</b> (doc 55): what a reading of a running tree carries, that a glance at it records
 * nothing and the debugger's Record does, that a recording nobody reads is let go, and that a breakpoint freezes the world
 * where it hits and Resume lets it go on.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StateTreeDebugGameTest {

    private static final String REF = "estest:state_tree_debug";
    private static final GameplayTag GO = GameplayTag.of("Test.StateTree.DebugGo");
    /** The debugger's tab, as the server knows it. */
    private static final UUID TAB = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private StateTreeDebugGameTest() {}

    /** {@code Root → A, B}: waiting for ever in each, A going to B on {@link #GO}. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        forever(a);
        forever(b);
        a.addTransition(TransitionTrigger.ON_EVENT, GO, TransitionType.GOTO_STATE, b);
        return data;
    }

    private static void forever(StateTreeEditorState state) {
        StateTreeEditorNode<StateTreeDelayTask> delay = state.addTask(new StateTreeDelayTask());
        delay.<StateTreeDelayTask.Data>getInstanceData().runForever = true;
    }

    private static StateTreeComponent body(GameTestHelper helper, int x, StateTreeEditorData data) {
        return body(helper, x, data, component -> {});
    }

    private static StateTreeComponent body(
            GameTestHelper helper, int x, StateTreeEditorData data, Consumer<StateTreeComponent> setUp) {
        CompoundTag asset = StateTreeCodec.write(data);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.STATE_TREE, ref -> REF.equals(ref) ? asset : null))
                .build();
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, 2, 2));
        PrefabInstance instance = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Thinker");
            StateTreeComponent component = new StateTreeComponent();
            component.setStateTree(REF);
            setUp.accept(component);
            root.addComponent(component);
            return root;
        });
        helper.assertTrue(instance != null, "the body's tree built");
        StateTreeComponent component = instance.root().getComponent(StateTreeComponent.class);
        helper.assertTrue(component != null, "the component is on it");
        StateTreeLogWatch.watch(helper, entity);
        return component;
    }

    /**
     * {@code step} on each server tick until it says it is done, or the test would long have timed out. ⚠️ On the server's
     * tick, not the test's: a frozen world runs no game test. And gone by itself, not unregistered by the test's last step: a
     * test that fails before it would leave it acting on the tests after.
     */
    private static void onServerTicks(GameTestHelper helper, Predicate<ServerTickEvent.Post> step) {
        long until = helper.getLevel().getServer().getTickCount() + 2000L;
        List<Consumer<ServerTickEvent.Post>> self = new ArrayList<>(1);
        self.add(event -> {
            if (step.test(event) || event.getServer().getTickCount() > until) {
                NeoForge.EVENT_BUS.unregister(self.getFirst());
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post.class, self.getFirst());
    }

    /**
     * The debugger's Resume, pressed as a breakpoint of {@code component}'s freezes the world — what the reading said there
     * kept, for the test to look at.
     */
    private static AtomicReference<StateTreeDebugSnapshot> resumeAtTheBreak(
            GameTestHelper helper, StateTreeComponent component, ServerPlayer debugging) {
        AtomicReference<StateTreeDebugSnapshot> atTheBreak = new AtomicReference<>();
        onServerTicks(helper, event -> {
            StateTreeTrace trace = component.instanceData().trace();
            if (trace == null || !StateTreeDebugBreak.frozenFor(trace)) {
                return false;
            }
            atTheBreak.set(StateTreeReading.INSTANCE.read(component));
            StateTreeDebugCommands.RESUME.run(debugging, component, Unit.INSTANCE);
            return true;
        });
        return atTheBreak;
    }

    private static List<String> active(StateTreeDebugSnapshot snapshot) {
        return snapshot.active().stream()
                .flatMap(frame -> frame.states().stream())
                .map(Element::name)
                .toList();
    }

    /**
     * A reading says where the run is whether or not it is recorded — and records nothing by itself: {@code F3 + E} reads
     * every component of the body under the crosshair. Recorded, it carries what the run did: here A left for B on the
     * event, every step of it, and it crosses the wire whole.
     */
    @GameTest(template = "empty", batch = "state_tree_debug", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReadingRecordsOnlyWhenTheDebuggerAsks(GameTestHelper helper) {
        StateTreeComponent component = body(helper, 2, tree());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "A")),
                        "running in A: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    StateTreeDebugSnapshot glance = StateTreeReading.INSTANCE.read(component);
                    helper.assertTrue(
                            glance != null
                                    && glance.since() == -1
                                    && glance.events().isEmpty(),
                            "a glance records nothing: " + glance);
                    helper.assertTrue(
                            active(glance).equals(List.of("Root", "A")), "but says where it is: " + active(glance));
                    helper.assertTrue(component.instanceData().trace() == null, "and starts no recording");
                    // the debugger's Record, as its tab sends it while open
                    component.startRecording(helper.getLevel().getServer(), TAB);
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        component.getActiveStateNames().equals(List.of("Root", "B")),
                        "in B: " + component.getActiveStateNames()))
                .thenExecute(() -> {
                    StateTreeDebugSnapshot recorded = StateTreeReading.INSTANCE.read(component);
                    helper.assertTrue(recorded != null && recorded.since() >= 0, "recorded: " + recorded);
                    Event applied = recorded.events().stream()
                            .filter(e ->
                                    e.kind() == Kind.TRANSITION && e.type() == StateTreeTraceEventType.ON_TRANSITION)
                            .findFirst()
                            .orElse(null);
                    helper.assertTrue(
                            applied != null
                                    && applied.target() != null
                                    && applied.target().name().equals("B"),
                            "the transition to B applied: " + recorded.events());
                    helper.assertTrue(
                            recorded.events().stream()
                                    .anyMatch(e -> e.kind() == Kind.LOG
                                            && ("Send Event '" + GO.name() + "'").equals(e.text())),
                            "the event sent, as Unreal logs it: "
                                    + recorded.events().stream()
                                            .filter(e -> e.kind() == Kind.LOG)
                                            .map(Event::text)
                                            .toList());
                    RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                            Unpooled.buffer(), helper.getLevel().registryAccess());
                    StateTreeDebugSnapshot.STREAM_CODEC.encode(buffer, recorded);
                    helper.assertTrue(
                            StateTreeDebugSnapshot.STREAM_CODEC.decode(buffer).equals(recorded),
                            "it crosses the wire whole");
                })
                .thenSucceed();
    }

    /**
     * A recording the debugger stops asking for — its client gone without a word — is let go, a sleeping tree's too: ten
     * seconds, and the sweep's second.
     */
    @GameTest(template = "empty", batch = "state_tree_debug", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aRecordingNobodyAsksForIsLetGo(GameTestHelper helper) {
        StateTreeComponent component = body(helper, 6, tree());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> component.startRecording(helper.getLevel().getServer(), TAB))
                .thenExecute(() -> helper.assertTrue(component.instanceData().trace() != null, "recording"))
                .thenWaitUntil(() ->
                        helper.assertTrue(component.instanceData().trace() == null, "let go once nobody asks for it"))
                .thenSucceed();
    }

    /**
     * A tab closing lets go of its hold at once, not ten seconds on — and only of its own: the recording, and the breakpoints
     * every debugger on the run shares, go with the last tab looking at it.
     */
    @GameTest(template = "empty", batch = "state_tree_debug", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRecordingGoesWithTheLastTabLookingAtIt(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        UUID b = data.subTrees.getFirst().children.get(1).id;
        StateTreeComponent component = body(helper, 10, data);
        ServerPlayer debugging = helper.makeMockServerPlayerInLevel();
        UUID other = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
        StateTreeTrace.Breakpoint onB = new StateTreeTrace.Breakpoint(StateTreeTrace.Breakpoint.Type.ON_ENTER, b);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(component.isRunning(), "running"))
                .thenExecute(() -> {
                    StateTreeDebugCommands.RECORD.run(debugging, component, TAB);
                    StateTreeDebugCommands.RECORD.run(debugging, component, other);
                    StateTreeDebugCommands.BREAKPOINT.run(
                            debugging, component, new StateTreeDebugCommands.Toggle(onB, true));
                    StateTreeDebugCommands.STOP.run(debugging, component, TAB);
                    StateTreeTrace trace = component.instanceData().trace();
                    helper.assertTrue(
                            trace != null && trace.breakpoints().equals(List.of(onB)),
                            "the other tab still looks: the recording and its breakpoint stay");
                    StateTreeDebugCommands.STOP.run(debugging, component, other);
                    helper.assertTrue(component.instanceData().trace() == null, "the last one closed: let go at once");
                })
                .thenSucceed();
    }

    /**
     * Unreal's breakpoint on entering a state: hit as B is entered, the world frozen there — as Unreal pauses play — and
     * Resume letting it go on. ⚠️ Resumed from the server's own tick by the test, standing in for the debugger's button: a
     * frozen world runs no game test, and one left frozen would never finish.
     */
    @GameTest(template = "empty", batch = "state_tree_debug_freeze", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBreakpointFreezesTheWorldWhereItHitsAndResumeLetsItGo(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        UUID b = data.subTrees.getFirst().children.get(1).id;
        StateTreeComponent component = body(helper, 2, data);
        ServerPlayer debugging = helper.makeMockServerPlayerInLevel();
        AtomicReference<StateTreeDebugSnapshot> atTheBreak = resumeAtTheBreak(helper, component, debugging);
        helper.startSequence()
                .thenWaitUntil(() ->
                        helper.assertTrue(component.getActiveStateNames().equals(List.of("Root", "A")), "running in A"))
                .thenExecute(() -> {
                    StateTreeDebugCommands.RECORD.run(debugging, component, TAB);
                    StateTreeDebugCommands.BREAKPOINT.run(
                            debugging,
                            component,
                            new StateTreeDebugCommands.Toggle(
                                    new StateTreeTrace.Breakpoint(StateTreeTrace.Breakpoint.Type.ON_ENTER, b), true));
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(() -> helper.assertTrue(atTheBreak.get() != null, "stopped at the breakpoint"))
                .thenExecute(() -> {
                    StateTreeDebugSnapshot stopped = atTheBreak.get();
                    helper.assertTrue(stopped.frozen(), "the world was frozen there");
                    Event hit = stopped.events().stream()
                            .filter(e -> e.seq() == stopped.hitSeq())
                            .findFirst()
                            .orElse(null);
                    helper.assertTrue(
                            hit != null
                                    && hit.kind() == Kind.STATE
                                    && hit.type() == StateTreeTraceEventType.ON_ENTERED
                                    && b.equals(hit.element().id()),
                            "at B's Entered: " + hit);
                    helper.assertTrue(stopped.breakpoints().size() == 1, "the server holds the breakpoint");
                    helper.assertFalse(
                            helper.getLevel().getServer().tickRateManager().isFrozen(), "Resume let it go on");
                    StateTreeTrace trace = component.instanceData().trace();
                    helper.assertTrue(trace != null && trace.hit() == null, "and let go of the breakpoint");
                })
                .thenSucceed();
    }

    /**
     * ⚠️ A body gone at a breakpoint — killed, its prefab saved again, unloaded as its player walked off — does not keep the
     * world frozen: its component destroyed lets its recording go and the freeze with it, and one only unloaded is let go
     * when nobody holds its recording any more. ⚠️ The way out the test keeps for itself (unfreezing after twice the wait) is
     * what it asserts was not needed: a frozen world runs no game test, and one the fix failed would otherwise hang the run
     * rather than fail it.
     */
    @GameTest(template = "empty", batch = "state_tree_debug_freeze_gone", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aBodyGoneAtABreakpointStillLetsTheWorldGo(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        UUID b = data.subTrees.getFirst().children.get(1).id;
        StateTreeComponent component = body(helper, 2, data);
        ServerPlayer debugging = helper.makeMockServerPlayerInLevel();
        AtomicLong goneAt = new AtomicLong(-1);
        AtomicBoolean rescued = new AtomicBoolean();
        onServerTicks(helper, event -> {
            MinecraftServer server = event.getServer();
            StateTreeTrace trace = component.instanceData().trace();
            if (goneAt.get() < 0) {
                if (trace != null && StateTreeDebugBreak.frozenFor(trace)) {
                    component.hostEntity().discard();
                    goneAt.set(server.getTickCount());
                }
                return false;
            }
            if (server.tickRateManager().isFrozen()
                    && server.getTickCount() - goneAt.get() > 2L * StateTreeComponent.TRACE_LEASE_TICKS) {
                server.tickRateManager().setFrozen(false);
                rescued.set(true);
            }
            return !server.tickRateManager().isFrozen();
        });
        helper.startSequence()
                .thenWaitUntil(() ->
                        helper.assertTrue(component.getActiveStateNames().equals(List.of("Root", "A")), "running in A"))
                .thenExecute(() -> {
                    StateTreeDebugCommands.RECORD.run(debugging, component, TAB);
                    StateTreeDebugCommands.BREAKPOINT.run(
                            debugging,
                            component,
                            new StateTreeDebugCommands.Toggle(
                                    new StateTreeTrace.Breakpoint(StateTreeTrace.Breakpoint.Type.ON_ENTER, b), true));
                    component.sendStateTreeEvent(GO);
                })
                .thenWaitUntil(
                        () -> helper.assertTrue(goneAt.get() >= 0, "stopped at the breakpoint, the body gone there"))
                .thenExecute(() -> {
                    helper.assertFalse(
                            rescued.get(), "the server let the world go itself, nobody asking for the recording");
                    helper.assertFalse(
                            helper.getLevel().getServer().tickRateManager().isFrozen(), "the world goes on");
                })
                .thenSucceed();
    }

    /**
     * ⚠️ A recording goes on into a run started under it — the first Start of a tree recorded before it ran, a save over its
     * asset: the run's instance data is made anew, and the recording went with the old one, its breakpoints and a freeze one
     * of them made too, the world frozen for good. Here a breakpoint on entering A, set before the tree ever ran, stops its
     * first start.
     */
    @GameTest(template = "empty", batch = "state_tree_debug_freeze_start", timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aRecordingGoesOnIntoARunStartedUnderIt(GameTestHelper helper) {
        StateTreeEditorData data = tree();
        UUID a = data.subTrees.getFirst().children.getFirst().id;
        StateTreeComponent component = body(helper, 2, data, waiting -> waiting.setStartLogicAutomatically(false));
        ServerPlayer debugging = helper.makeMockServerPlayerInLevel();
        AtomicReference<StateTreeTrace> recording = new AtomicReference<>();
        AtomicReference<StateTreeDebugSnapshot> atTheBreak = resumeAtTheBreak(helper, component, debugging);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertFalse(component.isRunning(), "waiting for Start Logic");
                    StateTreeDebugCommands.RECORD.run(debugging, component, TAB);
                    StateTreeDebugCommands.BREAKPOINT.run(
                            debugging,
                            component,
                            new StateTreeDebugCommands.Toggle(
                                    new StateTreeTrace.Breakpoint(StateTreeTrace.Breakpoint.Type.ON_ENTER, a), true));
                    recording.set(component.instanceData().trace());
                    component.startLogic();
                })
                .thenWaitUntil(() -> helper.assertTrue(atTheBreak.get() != null, "its first start stopped at A"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            recording.get() != null && component.instanceData().trace() == recording.get(),
                            "the same recording, on into the run");
                    StateTreeDebugSnapshot stopped = atTheBreak.get();
                    Event hit = stopped.events().stream()
                            .filter(e -> e.seq() == stopped.hitSeq())
                            .findFirst()
                            .orElse(null);
                    helper.assertTrue(
                            hit != null
                                    && hit.kind() == Kind.STATE
                                    && hit.type() == StateTreeTraceEventType.ON_ENTERED
                                    && a.equals(hit.element().id()),
                            "at A's Entered: " + hit);
                    helper.assertFalse(
                            helper.getLevel().getServer().tickRateManager().isFrozen(), "Resume let it go on");
                })
                .thenSucceed();
    }
}
