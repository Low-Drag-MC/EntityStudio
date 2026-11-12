package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.KnockUpExample;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A knock-up on a body that has no mover of its own</b> — the whole chain, in a world, on a pig.
 *
 * <p>The subject is a vanilla pig on purpose, for the reason {@code ESMountGameTest} gives: nobody
 * wrote a line of code for it and it has no prefab. Vanilla's {@code aiStep} subtracts gravity every
 * tick with no seam to suspend, so "a pig that hangs in the air" is not something a knockback can
 * do at all — it needs a {@code MoveState}, which is what {@link TemporaryMovers} lends it and then
 * takes back.
 *
 * <p>⚠️ <b>Driven by a real script graph, not by a Java call.</b> The GameTest beside this one
 * ({@code TemporaryMoverGameTest}) calls {@link TemporaryMovers#start} directly, which proves the
 * lending works and proves nothing about the node an author actually places: its pin defaults, its
 * {@code target} fallback and its authority gate are all in the part a Java call skips. So the pig
 * wears a prefab whose script is
 * {@code Begin Play → Switch Has Authority → Delay → Launch Entity}, and everything below is a
 * reading of what that did.
 *
 * <h2>What is asserted</h2>
 *
 * <ol>
 *   <li>Before anything, vanilla owns the pig — <b>the baseline</b>, without which "it is driven"
 *       says nothing.</li>
 *   <li>The script lends it a mover and the launch is running on it.</li>
 *   <li>It reaches the height the node was given, within a hem's width of it. The arc is authored,
 *       so this is a number the scenario may assert rather than a shape it may only describe.</li>
 *   <li>⚠️⚠️ <b>It HANGS</b>: a long stretch of the flight is spent within a few centimetres of the
 *       peak. This is the one reading that separates this feature from an ordinary knockback, and
 *       it is why the arc is a layered move rather than an impulse.</li>
 *   <li>⚠️⚠️⚠️ <b>The control</b>: the same launch with {@code hang} at zero — a plain parabola —
 *       spends far less of its flight near the peak. Without it, "it was near the top for a while"
 *       is also true of any arc, because every arc is near its top at its top.</li>
 *   <li>It comes down, and <b>vanilla gets the body back</b>: no mount, nothing driving it. A mount
 *       left behind is a mob that pathfinds and never moves again.</li>
 * </ol>
 */
@LDLRegisterClient(
        name = "es_launch",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LaunchScenario implements UIScenario {

    private static final String PREFAB_HANG = "es.launch.prefab_hang";
    private static final String PREFAB_FLAT = "es.launch.prefab_flat";
    private static final String PIG = "es.launch.pig";
    private static final String GROUND_Y = "es.launch.ground_y";
    /** Rolling state for the "has it stopped falling" wait: last tick read, height then, runs equal. */
    private static final String SETTLING_TICK = "es.launch.settling_tick";

    private static final String SETTLING_Y = "es.launch.settling_y";
    private static final String SETTLING_COUNT = "es.launch.settling_count";
    /** The server's height of the pig on the tick its mount came off. */
    private static final String RELEASED_Y = "es.launch.released_y";

    private static final String PEAK = "es.launch.peak";
    private static final String FLIGHT = "es.launch.flight";
    private static final String SAMPLES = "es.launch.samples";
    private static final String HANG_TICKS = "es.launch.hang_ticks";
    private static final String FLAT_TICKS = "es.launch.flat_ticks";

    /** Blocks at the peak of the arc — what the node is told, and what the flight is measured against. */
    private static final float HEIGHT = 2.5f;

    /**
     * Seconds the arc takes.
     *
     * <p>⚠️ <b>Four, which is far longer than a knock-up anybody would author.</b> This is a
     * measurement fixture, not a demonstration of feel: the samples below are taken half a second
     * apart, and over a gameplay-length arc of under a second that would be three readings whose
     * values depended on which frame each landed on. Stretched out, every sample sits well inside
     * the stretch of the arc it is meant to describe and the assertions stop being about timing.
     */
    private static final float DURATION = 4f;

    /** How much of it is spent at the top, for the subject. */
    private static final float HANG = 0.5f;

    /**
     * How close to the peak counts as "at the top", in blocks.
     *
     * <p>Tight, and it can be: these are the <b>server's</b> own numbers, the ones the solver wrote,
     * with no interpolation between them and nothing rounding them. An earlier version of this
     * sampled the client's copy and had to allow half a block — which was not a threshold but a
     * surrender, and it inverted the reading: the client lerps a body that climbs two and a half
     * blocks in a third of a second and then stops dead, so the plateau this file exists to measure
     * arrived as an overshooting spike (peak 3.19 for an authored 2.5) with fewer samples near the
     * top than the plain parabola had.
     */
    private static final float NEAR = 0.1f;

    /** Seconds the script waits after it starts, so the pig has settled before it is thrown. */
    private static final float DELAY = 1.5f;

    /**
     * How many readings to take of one flight, and how far apart. Fifteen at a fifth of a second
     * covers 3s.
     *
     * <p>⚠️⚠️ It was seven at half a second, and that was <b>too coarse to measure what it claims
     * to</b>. The arc is authored now rather than a curve that literally holds at the top
     * ({@code KnockUpExample}): a cubic is merely slow near its root, spending about 45% of the
     * flight there against a parabola's 18%. Over seven samples that is 3 against 2 — a real
     * difference the sampling could barely see, and the count sat one sample from the assertion
     * either way. Denser samples separate the same two arcs as roughly 7 against 3.
     */
    private static final int SAMPLES_PER_FLIGHT = 15;

    private static final int SAMPLE_MS = 200;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "movement")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800)
                .step("author the two launch scripts: one that hangs, one that does not", ctx -> {
                    ctx.put(PREFAB_HANG, writeLaunchPrefab("LaunchHang", 1f));
                    ctx.put(PREFAB_FLAT, writeLaunchPrefab("LaunchFlat", 0f));
                    ctx.log("hanging " + ctx.get(PREFAB_HANG) + ", flat " + ctx.get(PREFAB_FLAT));
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL)
                // ⚠️ Tilted up, and five blocks back rather than three. The subject climbs two and a
                // half blocks, and from three blocks away that is forty degrees above the horizon —
                // out of the top of the frame at the one moment the screenshots exist to show.
                .server("stand the player up, looking slightly up at where the pig will be", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, -15f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("put a pig five blocks in front of it", sc -> {
                    var player = sc.player();
                    var pig = EntityType.PIG.create(sc.level());
                    if (pig == null) {
                        throw new IllegalStateException("no pig");
                    }
                    pig.moveTo(player.getX(), player.getY(), player.getZ() + 5, 0f, 0f);
                    // ⚠️ No AI. A wandering pig is a pig whose height reading is also a reading of
                    // where it decided to walk, and one that walks off the edge of the flat bit
                    // lands somewhere else entirely — which would read exactly like a launch that
                    // did not come back down.
                    pig.setNoAi(true);
                    sc.level().addFreshEntity(pig);
                    sc.put(PIG, pig.getId());
                });
        // ⚠️ First person, because in third person the player's own body sits between the camera and
        // the subject — and it sat exactly over the pig on the ground, so the screenshot that was
        // meant to show it had landed showed an empty field.
        s.step(
                "look at it with nothing in the way",
                ctx -> ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

        s.group("before anything, vanilla owns the pig", g -> {
            g.settleMs(1500).check("it exists on the client too", ctx -> {
                Entity pig = pig(ctx);
                ctx.log("pig = " + pig);
                return pig != null;
            });
            // the baseline the rest of this file is a departure from, and the reason a reading of
            // "it is being driven" further down means the script did it rather than the fixture
            g.check("nothing is driving it, and nothing is lent to it", ctx -> {
                Entity pig = pig(ctx);
                boolean driven = pig != null && DrivenEntities.drivingMover(pig) != null;
                boolean lent = pig != null && TemporaryMovers.isLent(pig);
                ctx.log("driven=" + driven + " lent=" + lent);
                return pig != null && !driven && !lent;
            });
            g.step("remember where the ground is", ctx -> {
                Entity pig = pig(ctx);
                ctx.put(GROUND_Y, pig == null ? 0d : pig.getY());
                ctx.log("ground y = " + ctx.get(GROUND_Y));
            });
            g.screenshot("01_pig_on_the_ground");
        });

        launch(s, "the script throws it up and it hangs there", PREFAB_HANG, HANG_TICKS, "02_hanging");

        s.group("the height and the hang are the ones the node was given", g -> {
            g.check("it reached the authored height", ctx -> {
                double climbed = ctx.<Double>get(PEAK) - ctx.<Double>get(GROUND_Y);
                ctx.log("it climbed " + climbed + " blocks against an authored " + HEIGHT);
                // A quarter of a block, on a server-side reading: the samples are half a second
                // apart so none of them need land exactly on the apex, and the arc is flat there.
                return Math.abs(climbed - HEIGHT) < 0.25;
            });
            g.check("and most of the flight was spent at the top", ctx -> {
                int near = ctx.get(HANG_TICKS);
                int total = ctx.get(SAMPLES);
                ctx.log(near + " of " + total + " samples were within " + NEAR + " of the peak");
                // The cubic is within a tenth of its peak for about 45% of the flight, which over
                // fifteen readings covering three of the four seconds is around seven. Five is the
                // bar, so a sample or two landing on a ramp is not a failure.
                return near >= 5;
            });
        });

        s.group("and vanilla gets the body back", g -> {
            // ⚠️⚠️ Watched on the SERVER, and the height taken on the tick the mount comes off —
            // for the reason NEAR gives. This used to read the client's copy once the client heard
            // of the release, which is the client's lerp of a body arriving at the ground at the
            // arc's fastest, a few ticks late: 0.44 above on one run and 0.68 on the next, against
            // a bar of 0.6. Neither number was about the arc.
            g.timeoutMs(30_000).waitUntilServer("the mount takes itself off once nothing is pushing", sc -> {
                Entity pig = sc.level().getEntity(sc.<Integer>get(PIG));
                if (pig == null || TemporaryMovers.isLent(pig)) {
                    return false;
                }
                sc.put(RELEASED_Y, pig.getY());
                return true;
            });
            g.check("the arc put it down where it started, before letting go of it", ctx -> {
                double above = ctx.<Double>get(RELEASED_Y) - ctx.<Double>get(GROUND_Y);
                ctx.log("released " + above + " blocks above where it started");
                // the arc's own vertical integrates to zero over its duration, so this is exact up
                // to floating point — a body let go of in mid-air is one the arc no longer lands
                return Math.abs(above) < 0.05;
            });
            g.timeoutMs(10_000).waitUntil("the client sees the mount go", ctx -> {
                Entity pig = pig(ctx);
                return pig != null && !TemporaryMovers.isLent(pig);
            });
            g.check("so nothing is driving it any more", ctx -> {
                Entity pig = pig(ctx);
                boolean driven = pig != null && DrivenEntities.drivingMover(pig) != null;
                ctx.log("driven=" + driven);
                return pig != null && !driven;
            });
            // ⚠️⚠️ Landing is WAITED for, and the height is asserted after. Releasing the body is
            // not the same event as reaching the floor — the mount lets go at the top of the fall
            // and vanilla gravity does the rest, so how much of that fall has happened by the time
            // the next step runs is a question about how many frames went by, and this suite runs
            // four clients on one GPU. Asserting straight after the release read 2.4 blocks up on a
            // loaded machine and 0.0 on an idle one, from the same build.
            //
            // ⚠️ Waiting for `onGround` is not waiting for the thing being asserted: a pig that came
            // down somewhere else entirely — off the flat bit, into a hole, still held up by a mover
            // that never let go — is on the ground too, and every one of those still fails below.
            //
            // ⚠️⚠️ Asked of the SERVER's copy, and asked as "its height stopped changing" rather than
            // `onGround`. The client only lerps a non-player entity between the positions it is sent
            // and never runs the collision step that sets that flag, so the client's pig can stand on
            // the floor for ever with `onGround` false — and a pig with no AI does not obviously set
            // it on the server either. Height is the thing this step actually means.
            //
            // ⚠️ Sampled once per SERVER TICK, not once per poll. Polling runs a frame at a time and a
            // frame is shorter than a tick, so two polls inside one tick read the same height and a
            // pig in mid-air would look settled.
            g.timeoutMs(20_000).waitUntilServer("wait for it to finish falling", sc -> {
                Integer id = sc.get(PIG);
                var pig = id == null ? null : sc.level().getEntity(id);
                if (pig == null) {
                    return false;
                }
                long tick = sc.level().getGameTime();
                Long lastTick = sc.get(SETTLING_TICK);
                if (lastTick != null && lastTick == tick) {
                    return false; // same tick as the last reading; nothing new to compare
                }
                Double was = sc.get(SETTLING_Y);
                double now = pig.getY();
                int stable = was != null && Math.abs(now - was) < 1.0E-4
                        ? (sc.<Integer>get(SETTLING_COUNT) == null ? 1 : sc.<Integer>get(SETTLING_COUNT) + 1)
                        : 0;
                sc.put(SETTLING_TICK, tick);
                sc.put(SETTLING_Y, now);
                sc.put(SETTLING_COUNT, stable);
                return stable >= 3;
            });
            g.timeoutMs(10_000).waitUntil("and the client draws it back on the ground", ctx -> {
                Entity pig = pig(ctx);
                return pig != null && Math.abs(pig.getY() - ctx.<Double>get(GROUND_Y)) < 0.05;
            });
            g.screenshot("03_back_on_the_ground");
        });

        // ⚠️⚠️⚠️ THE control, and the whole scenario leans on it. "It was near the peak for eight
        // ticks" is a statement about an arc, not about hanging — every arc is near its peak at its
        // peak, and a longer duration alone would raise that count. The same launch with the hang
        // taken out is the only reading that separates the two, and it is the one that would go red
        // if the time-mapping curve stopped reaching the move.
        s.server("take the hanging script off again", sc -> {
            Entity pig = sc.level().getEntity(sc.<Integer>get(PIG));
            if (pig instanceof IESEntity es) {
                es.removeESMount("body");
            }
        });
        launch(s, "the control: the same launch with no hang", PREFAB_FLAT, FLAT_TICKS, "04_flat_arc");

        s.group("and the hang is what did it", g -> {
            g.check("a plain parabola spends far less of its flight at the top", ctx -> {
                int hanging = ctx.get(HANG_TICKS);
                int flat = ctx.get(FLAT_TICKS);
                ctx.log("hanging " + hanging + " samples at the top against " + flat + " with no hang");
                // ⚠️ The two arcs are the SAME drawing with and without one multiply — see
                // KnockUpExample.graph(float), one at full hang and one at none. A parabola is
                // within a tenth of its peak for about
                // 18% of its flight against the cubic's 45%, so over fifteen readings this is
                // roughly 3 against 7. Half again is the bar.
                return hanging >= flat * 3 / 2 && flat <= 5;
            });
        });
    }

    /**
     * Mounts one of the two scripts, watches the whole flight, and records the peak and how much of
     * it was spent there.
     *
     * <p>Sampled on the client's own copy of the pig, which is what a player sees and what vanilla's
     * entity tracker feeds. The server's number would be a tick cleaner and would not be evidence
     * that any of this reached a screen.
     */
    private void launch(ScenarioBuilder s, String title, String prefabKey, String ticksKey, String shot) {
        s.server("mount " + prefabKey, sc -> {
            Entity pig = sc.level().getEntity(sc.<Integer>get(PIG));
            if (pig instanceof IESEntity es) {
                // ⚠️ `additive`: nothing about the host changes. The prefab carries no mover of its
                // own — it is a script and nothing else — so the pig is still undriven when the
                // script runs, which is exactly the case TemporaryMovers exists for. Mounting it
                // `logic` would hand the pig a mover before the launch and test nothing.
                es.addESMount(new ESMount("body", sc.get(prefabKey), ESMountFlags.ADDITIVE));
            }
        });
        s.group(title, g -> {
            g.timeoutMs(30_000).waitUntil("the script lends it a mover and the launch starts", ctx -> {
                Entity pig = pig(ctx);
                return pig != null && TemporaryMovers.isLent(pig) && DrivenEntities.drivingMover(pig) != null;
            });
            g.step("open a window on the flight", ctx -> ctx.put(FLIGHT, new ArrayList<Double>()));
            // ⚠️⚠️ Read from the SERVER, which is where the solver put the body. The client's copy is
            // whatever vanilla's entity tracker last sent, lerped — see NEAR for what that cost.
            //
            // ⚠️ Every sample kept rather than a running count of "near the peak", because the peak
            // is not known until the flight is over: a running maximum would call the whole climb
            // "near a peak" it had not reached yet, and the count would come out the same for any arc.
            for (int sample = 0; sample < SAMPLES_PER_FLIGHT; sample++) {
                g.settleMs(SAMPLE_MS).server("sample " + sample, sc -> {
                    Entity pig = sc.level().getEntity(sc.<Integer>get(PIG));
                    if (pig != null) {
                        sc.<List<Double>>get(FLIGHT).add(pig.getY());
                    }
                });
                if (sample == SAMPLES_PER_FLIGHT / 2) {
                    g.screenshot(shot);
                }
            }
            g.step("read the peak off it, and how long it was up there", ctx -> {
                List<Double> flight = ctx.get(FLIGHT);
                double peak = ctx.<Double>get(GROUND_Y);
                for (double y : flight) {
                    peak = Math.max(peak, y);
                }
                int near = 0;
                for (double y : flight) {
                    if (peak - y < NEAR) {
                        near++;
                    }
                }
                ctx.put(PEAK, peak);
                ctx.put(SAMPLES, flight.size());
                ctx.put(ticksKey, near);
                ctx.log("peak y = " + peak + ", " + near + " of " + flight.size() + " samples within " + NEAR
                        + " of it");
            });
        });

        // ⚠️⚠️⚠️ <b>The pig has to go, and it has to go from a teardown rather than a last step.</b>
        // This is the one scenario that puts a VANILLA entity in the world, and it leaves it five
        // blocks in front of the player wearing whatever the run last mounted on it. The next
        // scenario to look for a pig finds it by type and distance, not by an id it spawned, so it
        // picks up this one: measured, an aborted run here took `es_mount` down with it on
        // "it carries no EntityStudio content", and then four more scenarios behind that.
        //
        // A last step would not do it. Everything above can abort — that is the case this exists for
        // — and the abort path skips the rest of the queue but always runs teardown.
        s.teardownServer("take the pig away again", sc -> {
            Integer id = sc.get(PIG);
            if (id == null) {
                return;
            }
            var pig = sc.level().getEntity(id);
            if (pig != null) {
                pig.discard();
            }
        });
    }

    /** The client's copy of the pig, or null before it has arrived. */
    @Nullable
    private static Entity pig(TestContext ctx) {
        Integer id = ctx.get(PIG);
        return id == null || ctx.level() == null ? null : ctx.level().getEntity(id);
    }

    /**
     * A prefab that is one script and nothing else:
     * {@code Begin Play → Switch Has Authority → Delay → Launch Entity}.
     *
     * <p>⚠️ The authority switch is not decoration. A script runs on both sides, and
     * {@code Launch Entity} refuses on a client with a warning — correctly, because a layered move
     * a client started on its own is one the next correction removes. Wiring the gate is what an
     * author writes, so it is what this writes.
     *
     * <p>⚠️ {@code Launch Entity}'s {@code target} is left unwired, which outside a hit means
     * <b>this script's own body</b>. That is the pin rule under test as much as the arc is.
     */
    private static ResourceLocation writeLaunchPrefab(String name, float hang) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel authority =
                GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(260, 0));
        GraphAuthoring.wire(model, begin, "next", authority, "trigger");

        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(520, 0));
        GraphAuthoring.setInputConstant(delay, "duration", DELAY);
        GraphAuthoring.wire(model, authority, "authority", delay, "trigger");

        // ⚠️⚠️ The move is an ASSET now, not a node's pins: this writes the drawing an author would
        // have made and the script names it. Which is the whole of M3 — the arc lives in a graph a
        // person can open, and the script has one generic node for running it.
        MoveGraphDocument drawing = KnockUpExample.graph(hang).duration(DURATION);
        String graphRef = CharacterExample.writeAsset(
                MoveGraphResource.INSTANCE,
                name + "Arc",
                MoveGraphResource.INSTANCE.serializeGraphResource(drawing.graph()));

        NodeModel launch =
                GraphAuthoring.addFunction(model, MovementComponent.class, "queueLayeredMove", new Vector2f(780, 0));
        // ⚠️ The option first: setting it redefines the node, and the height pin below does not
        // exist until the graph it mirrors has been named
        GraphAuthoring.setOption(launch, "move", graphRef);
        GraphAuthoring.setInputConstant(launch, PinExpansions.pinId("move", KnockUpExample.HEIGHT), HEIGHT);
        GraphAuthoring.wire(model, delay, "completed", launch, "trigger");

        String scriptRef = CharacterExample.writeAsset(
                ScriptResource.INSTANCE, name, model.serializeNBT(Platform.getFrozenRegistry()));

        ESObject root = new ESObject(name);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return EsFixtures.writePrefab(name, root);
    }
}
