package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugHistory;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugSection;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeFrameEventRow;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeTimelineView;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The state tree debugger on the wither queen</b> (doc 55): her tree opened in the debugger window, read only, her Dormant
 * state ringed as she sleeps and her run on the timeline; a breakpoint on her entrance freezing the world as she wakes, the
 * window looking at it — the state selected, the tick's events — and Resume letting her go on; and the timeline looked back
 * along to where she slept.
 */
@LDLRegisterClient(
        name = "es_state_tree_debugger",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StateTreeDebuggerScenario implements UIScenario {

    private static final String BUILT = "es.st_debugger.built";
    private static final String BOSS = "es.st_debugger.boss";
    private static final String VIEW_AT = "es.st_debugger.view_at";
    private static final String SCRUB_AT = "es.st_debugger.scrub_at";
    /** The run's now when the scrollbar's thumb was taken hold of. */
    private static final String TAKEN_AT = "es.st_debugger.taken_at";

    private static final String NOTED_AT = "es.st_debugger.noted_at";
    private static final double ASLEEP_AT = 30;
    private static final double WAKES_AT = 8;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "ai", "debugger")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500)
                .step(
                        "build the boss",
                        ctx -> ctx.put(
                                BUILT, AresWitherQueenBoss.install().prefabRef().toString()));
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.teardown("close any debugger window", ctx -> DebuggerWindow.closeAll());
        s.teardownServer("her body away, the world never left frozen", sc -> {
            Entity boss = boss(sc);
            if (boss != null) {
                boss.discard();
            }
            sc.server().tickRateManager().setFrozen(false);
        });
        // survival: a creative player is nobody she wakes for
        s.setGameMode(GameType.SURVIVAL)
                .server("open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 600, z = player.getZ() - 300;
                    int bx = Mth.floor(x), bz = Mth.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                })
                .server("set her down " + (int) ASLEEP_AT + " blocks ahead", sc -> {
                    var player = sc.player();
                    StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
                    if (body == null) {
                        throw new IllegalStateException("no studio_living");
                    }
                    Entity self = body.esSelf();
                    Vec3 at = player.position().add(0, 0, ASLEEP_AT);
                    sc.level().getChunk(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z));
                    self.moveTo(at.x, y, at.z, 180f, 0f);
                    ((LivingEntity) self).setYBodyRot(180f);
                    self.setYHeadRot(180f);
                    sc.level().addFreshEntity(self);
                    body.setPrefabRef(ResourceLocation.parse(sc.get(BUILT)));
                    sc.put(BOSS, self.getId());
                });
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(30_000).waitUntilServer("asleep: her tree in Dormant", sc -> {
            Entity boss = boss(sc);
            StateTreeComponent tree = boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
            return tree != null && tree.getActiveStateNames().contains(AresWitherQueenBoss.DORMANT);
        });
        s.timeoutMs(10_000).waitUntil("her copy on this client, her tree on it", ctx -> clientTree(ctx) != null);

        // ---- her tree in the debugger ---------------------------------------------------------------------
        s.step("open the debugger window, as big as the game's", ctx -> {
            DebuggerWindow.open();
            DebuggerWindow.openDebuggers().getFirst().toggleMaximized();
        });
        EsUiTest.openInDebugger(s, "her state tree", StateTreeDebuggerScenario::clientTree);
        s.timeoutMs(20_000)
                .waitUntil("⭐ her tree opened read only in the state tree editor, Dormant ringed, recording", ctx -> {
                    StateTreeDebugSection section = section(ctx);
                    StateTreeEditorView editor = section == null ? null : section.editorForTests();
                    StateTreeEditorState dormant = state(section, AresWitherQueenBoss.DORMANT);
                    StateTreeDebugSnapshot latest =
                            section == null ? null : section.history().latest();
                    return editor != null
                            && !editor.document().writable
                            && dormant != null
                            && section.isStateActive(dormant.id)
                            && latest != null
                            && latest.since() >= 0;
                });
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ her run on the timeline: a window of the states she is in",
                        ctx -> section(ctx) != null
                                && !section(ctx).history().windows().isEmpty());
        s.settleMs(600).screenshotSurface("10_dormant_lit", ctx -> window().surface());
        s.timeoutMs(5_000).waitUntil("the tab's layout holds", ctx -> {
            var problems = window().layoutProblemsForTests(address(ctx));
            ctx.log("problems " + problems);
            return problems.isEmpty();
        });

        // ---- a breakpoint on her entrance ---------------------------------------------------------------------
        s.step("⭐ break on entering her Intro", ctx -> {
            StateTreeDebugSection section = section(ctx);
            StateTreeEditorState intro = state(section, AresWitherQueenBoss.INTRO_STATE);
            ctx.require("her Intro state", intro != null);
            section.toggleBreakpoint(intro.id, StateTreeTrace.Breakpoint.Type.ON_ENTER);
        });
        s.timeoutMs(5_000).waitUntilServer("the server holds it", sc -> {
            StateTreeTrace trace = trace(sc);
            return trace != null && trace.breakpoints().size() == 1;
        });
        s.server("walk up to her, to wake her", sc -> {
            Entity boss = boss(sc);
            double x = boss.getX() - WAKES_AT / Math.sqrt(2), z = boss.getZ() - WAKES_AT / Math.sqrt(2);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
            float yaw = (float) Math.toDegrees(Math.atan2(-(boss.getX() - x), boss.getZ() - z));
            sc.player().connection.teleport(x, y, z, yaw, 10f);
        });
        s.timeoutMs(30_000).waitUntilServer("⭐ she wakes into her Intro, and the world freezes there", sc -> sc.server()
                .tickRateManager()
                .isFrozen());
        s.timeoutMs(10_000).waitUntil("⭐ the window looks at it: stopped, the moment of it, Intro selected", ctx -> {
            StateTreeDebugSection section = section(ctx);
            StateTreeDebugSnapshot latest =
                    section == null ? null : section.history().latest();
            StateTreeEditorView editor = section == null ? null : section.editorForTests();
            StateTreeEditorState intro = state(section, AresWitherQueenBoss.INTRO_STATE);
            return latest != null
                    && latest.hitSeq() != 0
                    && latest.frozen()
                    && !section.live()
                    && editor != null
                    && intro != null
                    && editor.document().selectedStates().contains(intro)
                    && section.isStateActive(intro.id);
        });
        s.timeoutMs(5_000).waitUntil("⭐ and the tick's events, the breakpoint's among them", ctx -> {
            StateTreeFrameEventRow rows = section(ctx).eventsForTests().rowsForTests();
            String outline = rows == null ? "" : rows.outline();
            ctx.log(outline);
            return rows != null && rows.find(section(ctx).history().latest().hitSeq()) != null;
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ nothing missed on the way, the screenshot's pause among it: Dormant's window runs "
                                + "to her entrance",
                        ctx -> {
                            StateTreeDebugHistory history = section(ctx).history();
                            List<StateTreeDebugHistory.Window> windows = history.windows();
                            ctx.log("windows "
                                    + windows.stream()
                                            .map(w -> w.path() + " " + w.start() + ".." + w.end())
                                            .toList() + " gaps " + history.gaps());
                            for (int i = 0; i + 1 < windows.size(); i++) {
                                if (windows.get(i).path().endsWith(AresWitherQueenBoss.DORMANT)
                                        && windows.get(i + 1).path().endsWith(AresWitherQueenBoss.INTRO_STATE)) {
                                    return history.gaps().isEmpty()
                                            && windows.get(i).end()
                                                    == windows.get(i + 1).start();
                                }
                            }
                            return false;
                        });
        s.settleMs(600).screenshotSurface("20_stopped_at_her_entrance", ctx -> window().surface());
        s.step("⭐ Step: a tick on", ctx -> {
            UIElement step =
                    section(ctx).selectId("es_st_debugger_step").findFirst().orElse(null);
            ctx.require("the Step button", step != null);
            ctx.input(window()).moveTo(step).mouseDown(0).mouseUp(0);
        });
        s.timeoutMs(10_000).waitUntil("⭐ a tick on, still waiting — Resume and Step still there to press", ctx -> {
            StateTreeDebugSnapshot latest = section(ctx).history().latest();
            UIElement banner = section(ctx)
                    .selectId("es_st_debugger_breakpoint")
                    .findFirst()
                    .orElse(null);
            return latest != null && latest.hitSeq() == 0 && latest.frozen() && banner != null && banner.isDisplayed();
        });
        s.timeoutMs(5_000).waitUntilServer("the world frozen again after the step", sc -> sc.server()
                .tickRateManager()
                .isFrozen());
        s.step("⭐ Resume", ctx -> {
            UIElement resume =
                    section(ctx).selectId("es_st_debugger_resume").findFirst().orElse(null);
            ctx.require("the Resume button", resume != null);
            ctx.input(window()).moveTo(resume).mouseDown(0).mouseUp(0);
        });
        s.timeoutMs(10_000).waitUntilServer("⭐ the world goes on", sc -> !sc.server()
                .tickRateManager()
                .isFrozen());
        s.timeoutMs(10_000).waitUntil("and the window says it is no longer stopped", ctx -> {
            StateTreeDebugSnapshot latest = section(ctx).history().latest();
            UIElement banner = section(ctx)
                    .selectId("es_st_debugger_breakpoint")
                    .findFirst()
                    .orElse(null);
            return latest != null
                    && latest.hitSeq() == 0
                    && !latest.frozen()
                    && banner != null
                    && !banner.isDisplayed();
        });

        // ---- looked back along the timeline ---------------------------------------------------------------------
        s.step("⭐ back a state change at a time, to where she slept", ctx -> {
            StateTreeDebugSection section = section(ctx);
            UIElement back = section.selectId("es_st_debugger_previous_change")
                    .findFirst()
                    .orElse(null);
            ctx.require("the Previous State Change button", back != null);
            for (int i = 0; i < 6; i++) {
                ctx.input(window()).moveTo(back).mouseDown(0).mouseUp(0);
            }
        });
        s.timeoutMs(5_000).waitUntil("⭐ Dormant ringed again, the view no longer following", ctx -> {
            StateTreeDebugSection section = section(ctx);
            StateTreeEditorState dormant = state(section, AresWitherQueenBoss.DORMANT);
            return !section.live() && dormant != null && section.isStateActive(dormant.id);
        });
        // the scrollbar under the timeline: the view goes where it is put, and comes to the moment looked at only when
        // that moves
        s.timeoutMs(5_000)
                .waitUntil(
                        "the moment looked at brought into the view",
                        ctx -> inView(ctx, section(ctx).scrubTick()));
        s.step("zoomed in to a second", ctx -> timeline(ctx).zoomForTests(20));
        s.timeoutMs(5_000).waitUntil("more recorded than the view shows: the thumb short of the bar", ctx -> {
            var bar = timeline(ctx).scrollbarForTests();
            return bar.scrollBar.getSizeWidth() < bar.scrollContainer.getSizeWidth() * 0.9;
        });
        dragThumb(s, "⭐ drag the thumb to the bar's right end", true);
        s.timeoutMs(5_000)
                // not live the view stays put while the run goes on: its end at least the now the thumb was taken at
                .waitUntil(
                        "⭐ the view at the run's end, the moment looked at out of it",
                        ctx -> !inView(ctx, section(ctx).scrubTick()) && viewEnd(ctx) >= ctx.<Long>get(TAKEN_AT))
                .step("note where the view is", ctx -> {
                    ctx.put(VIEW_AT, timeline(ctx).viewStartForTests());
                    ctx.put(NOTED_AT, System.nanoTime());
                })
                .waitUntil("half a second on", ctx -> halfASecondOn(ctx))
                .check(
                        "⭐ left there, not brought back to the moment looked at",
                        ctx -> timeline(ctx).viewStartForTests() == ctx.<Double>get(VIEW_AT))
                .step(
                        "note the moment looked at",
                        ctx -> ctx.put(SCRUB_AT, section(ctx).scrubTick()))
                // on, not back: stepped back to where she slept, it may be the first moment recorded
                .step("a frame on", ctx -> {
                    UIElement next = section(ctx)
                            .selectId("es_st_debugger_next_frame")
                            .findFirst()
                            .orElse(null);
                    ctx.require("the Next Frame button", next != null);
                    ctx.input(window()).moveTo(next).mouseDown(0).mouseUp(0);
                })
                .timeoutMs(5_000)
                .waitUntil("the moment looked at moved", ctx -> section(ctx).scrubTick() != ctx.<Long>get(SCRUB_AT))
                .timeoutMs(5_000)
                .waitUntil(
                        "⭐ the moment looked at moved: the view brought to it",
                        ctx -> inView(ctx, section(ctx).scrubTick()));
        s.settleMs(600).screenshotSurface("30_looked_back", ctx -> window().surface());
        s.step("live again", ctx -> {
            UIElement live =
                    section(ctx).selectId("es_st_debugger_live").findFirst().orElse(null);
            ctx.require("the Live button", live != null);
            ctx.input(window()).moveTo(live).mouseDown(0).mouseUp(0);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "following the run again, the view at its end",
                        ctx -> section(ctx).live()
                                && timeline(ctx).followingForTests()
                                && viewEnd(ctx) >= section(ctx).history().nowTick());
        dragThumb(s, "⭐ drag the thumb to the bar's left end", false);
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the view at the recording's start, still live, no longer following",
                        ctx -> section(ctx).live()
                                && !timeline(ctx).followingForTests()
                                && timeline(ctx).viewStartForTests()
                                        <= section(ctx).history().firstTick() + 0.5)
                .step("note where the view is", ctx -> {
                    ctx.put(VIEW_AT, timeline(ctx).viewStartForTests());
                    ctx.put(NOTED_AT, System.nanoTime());
                })
                .waitUntil("half a second on", ctx -> halfASecondOn(ctx))
                .check(
                        "⭐ left there while the run goes on",
                        ctx -> section(ctx).live()
                                && timeline(ctx).viewStartForTests() == ctx.<Double>get(VIEW_AT)
                                && viewEnd(ctx) < section(ctx).history().nowTick())
                // the bar longer every tick, the view where it was: the thumb has to move left along it, and at its
                // least size only the value moves it
                .step("zoomed in to a tick: the thumb at its least size", ctx -> timeline(ctx)
                        .zoomForTests(1))
                .timeoutMs(5_000)
                .waitUntil("⭐ the thumb where the view is along the bar, as the run goes on", ctx -> {
                    var bar = timeline(ctx).scrollbarForTests();
                    float along = bar.getValue() / bar.getMaxValue();
                    float room = bar.scrollContainer.getSizeWidth() - bar.scrollBar.getSizeWidth();
                    float expected = bar.scrollContainer.getPositionX() + along * room;
                    return bar.scrollBar.getSizeWidth() <= bar.scrollContainer.getSizeWidth() * 0.06f
                            && section(ctx).history().nowTick() > ctx.<Long>get(TAKEN_AT) + 20
                            && Math.abs(bar.scrollBar.getPositionX() - expected) < 1.5f;
                })
                .step("back to a second", ctx -> timeline(ctx).zoomForTests(20));
        dragThumb(s, "⭐ and back to its right end", true);
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ following the run again",
                        ctx -> timeline(ctx).followingForTests()
                                && viewEnd(ctx) >= section(ctx).history().nowTick());

        // ---- nothing recorded: her tree stopped, the recording forgotten
        // ------------------------------------------------
        s.server("her tree stopped, so nothing more comes to record", sc -> {
            Entity boss = boss(sc);
            StateTreeComponent tree = boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
            if (tree == null) {
                throw new IllegalStateException("her tree is gone");
            }
            tree.stopLogic("the test");
        });
        // the reading with her tree's stopping in it in before the clear, or it would be recorded after it
        s.timeoutMs(5_000).waitUntil("her tree's stopping recorded: nothing active", ctx -> {
            StateTreeDebugSnapshot latest = section(ctx).history().latest();
            return latest != null && latest.active().isEmpty();
        });
        // cleared while the view is away from the end: nothing left to scroll, it follows again
        dragThumb(s, "the view away from the end", false);
        s.timeoutMs(5_000).waitUntil("not following", ctx -> !timeline(ctx).followingForTests());
        s.step("Clear", ctx -> {
            UIElement clear =
                    section(ctx).selectId("es_st_debugger_clear").findFirst().orElse(null);
            ctx.require("the Clear button", clear != null);
            ctx.input(window()).moveTo(clear).mouseDown(0).mouseUp(0);
        });
        s.timeoutMs(5_000).waitUntil("⭐ said once, in the events: nothing recorded — no tick over it", ctx -> {
            StateTreeDebugSection section = section(ctx);
            UIElement tick =
                    section.selectId("es_st_debugger_events_tick").findFirst().orElse(null);
            UIElement empty =
                    section.selectId("es_st_debugger_events_empty").findFirst().orElse(null);
            String said = empty instanceof Label label ? label.getText().getString() : "";
            ctx.log("events say '" + said + "', the tick line shown " + (tick != null && tick.isDisplayed()) + ", "
                    + section.history().events().size() + " events recorded");
            return section.history().spans().isEmpty()
                    && tick != null
                    && !tick.isDisplayed()
                    && empty != null
                    && empty.isDisplayed()
                    && said.equals(Component.translatable("es.state_tree.debugger.nothing_recorded")
                            .getString());
        });
        s.timeoutMs(5_000).waitUntil("⭐ following again", ctx -> timeline(ctx).followingForTests());
        s.step("the mouse off the button, its tooltip not over the bar", ctx -> {
            UIElement events =
                    section(ctx).selectId("es_st_debugger_events").findFirst().orElse(null);
            ctx.require("the events", events != null);
            ctx.input(window()).moveTo(events);
        });
        s.settleMs(600).screenshotSurface("40_nothing_recorded", ctx -> window().surface());
    }

    private static DebuggerWindow window() {
        return DebuggerWindow.openDebuggers().getFirst();
    }

    private static StateTreeTimelineView timeline(TestContext ctx) {
        return section(ctx).timelineForTests();
    }

    private static double viewEnd(TestContext ctx) {
        return timeline(ctx).viewStartForTests() + timeline(ctx).viewSpanForTests();
    }

    private static boolean inView(TestContext ctx, long tick) {
        return tick >= timeline(ctx).viewStartForTests() && tick <= viewEnd(ctx);
    }

    /** The timeline's scrollbar thumb pressed, dragged past one end of its bar, and let go — a hand's drag. */
    private static void dragThumb(ScenarioBuilder s, String label, boolean toRight) {
        float[] y = new float[1];
        // where they are drawn in the window, not where they are laid out: the window draws its content moved
        s.step(label + " :press", ctx -> {
            var thumb = ElementBounds.of(timeline(ctx).scrollbarForTests().scrollBar);
            y[0] = thumb.centerY();
            ctx.put(TAKEN_AT, section(ctx).history().nowTick());
            ctx.input(window()).moveTo(thumb.centerX(), y[0]).mouseDown(0);
        });
        s.step(label + " :drag", ctx -> {
            ctx.require(
                    "the thumb taken hold of", timeline(ctx).scrollbarForTests().isDragging());
            var bar = ElementBounds.of(timeline(ctx).scrollbarForTests().scrollContainer);
            ctx.input(window()).moveTo(toRight ? bar.right() + 40 : bar.x() - 40, y[0]);
        });
        s.step(label, ctx -> ctx.input(window()).mouseUp(0));
    }

    private static boolean halfASecondOn(TestContext ctx) {
        return System.nanoTime() - ctx.<Long>get(NOTED_AT) > 500_000_000L;
    }

    @Nullable
    private static Entity clientBoss(TestContext ctx) {
        Integer id = ctx.get(BOSS);
        return id == null || ctx.mc().level == null ? null : ctx.mc().level.getEntity(id);
    }

    @Nullable
    private static StateTreeComponent clientTree(TestContext ctx) {
        Entity boss = clientBoss(ctx);
        return boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
    }

    private static ComponentAddress address(TestContext ctx) {
        return ComponentAddress.of(clientTree(ctx));
    }

    @Nullable
    private static StateTreeDebugSection section(TestContext ctx) {
        if (DebuggerWindow.openDebuggers().isEmpty() || clientTree(ctx) == null) {
            return null;
        }
        for (var section : window().sectionsForTests(address(ctx))) {
            if (section instanceof StateTreeDebugSection tree) {
                return tree;
            }
        }
        return null;
    }

    /** A state of the tree the section shows, by name. */
    @Nullable
    private static StateTreeEditorState state(@Nullable StateTreeDebugSection section, String name) {
        StateTreeEditorView editor = section == null ? null : section.editorForTests();
        if (editor == null) {
            return null;
        }
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        editor.document().data().forEachState(state -> {
            if (found[0] == null && name.equals(state.name)) {
                found[0] = state;
            }
        });
        return found[0];
    }

    @Nullable
    private static Entity boss(ServerContext sc) {
        Integer id = sc.get(BOSS);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static StateTreeTrace trace(ServerContext sc) {
        Entity boss = boss(sc);
        StateTreeComponent tree = boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
        return tree == null ? null : tree.instanceData().trace();
    }
}
