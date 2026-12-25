package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.nodes.RigidBodyNode;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsSimulation;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsViewOptions;
import com.lowdragmc.entitystudio.gui.editor.physics.SimulationOptions;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The physics example, opened and simulated</b> ({@code /es example physics}, doc 56 §17.13.5): yunling's
 * every {@code PHY_} part on a body of its own that simulates and the rest following her borrowed walk; simulated where
 * she stands, walking a circle, running and jumping — every body staying with her. The screenshots are what the parts
 * look like doing it.
 */
@LDLRegisterClient(
        name = "es_physics_example",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsExampleScenario implements UIScenario {

    private static final String BUILT = "physics_example_built";
    private static final String PATH = "physics_example_path";
    private static final String STARTED = "physics_example_started";
    private static final String FLUNG = "physics_example_flung_";
    private static final String PEAK = "physics_example_peak_";
    private static final String SPINNING = "physics_example_spinning_";
    /** In blocks a second: the end of the skirt gets to 35 as she turns, 40 after a stalled frame, one flung to 120. */
    private static final float SPEED_LIMIT = 60;

    private static final float SPIN_LIMIT = 200;
    private static final long SPUN_FOR_MS = 100;
    private static final String SHOWN = "physics_example_shown";
    private static final String PREFS = "physics_example_prefs";
    private static final String MC_MAN = "physics_example_mc_man";
    private static final String HIPS = "physics_example_hips";
    private static final String HAND = "physics_example_hand";
    private static final String HAND_AT = "physics_example_hand_at";
    private static final String AWAY = "physics_example_away";
    private static final String WALK = "physics_example_walk";
    private static final String STILL = "physics_example_still";
    private static final String LIFTED = "physics_example_lifted";
    private static final String SINCE = "physics_example_since";
    private static final String FRAMES = "physics_example_frames";
    private static final String MOST = "physics_example_most";
    private static final String POKE = "physics_example_poke";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "physics", "physics_example").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // the simulation's scope, test motion and view are the editor's saved settings: put back whatever happens
        s.step("keep the editor's settings to put back", ctx -> ctx.put(PREFS, EditorPrefs.snapshot()));
        // the shard's library entries for its source files, whichever scenarios ran in it before this one: a fresh
        // shard has only the files, and the step below needs mc_man's entry to put aside
        EsUiTest.reimportSources(s);
        // as a copied project folder has it (how the command first failed for the user): the file, no library entry
        s.step("mc_man's library entry put aside, its file left", ctx -> {
            for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
                SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
                if (found != null && found.fileName().equalsIgnoreCase("mc_man.glb")) {
                    IResourcePath path = IResourcePath.parse(entry.getKey());
                    ctx.put(MC_MAN, new Object[] {path, found});
                    EsUiTest.fileProvider(SourceModelResource.INSTANCE).removeResource(path);
                    AssetLookup.invalidate();
                    return;
                }
            }
            ctx.require("the shard has mc_man to put aside", false);
        });
        s.settleMs(600)
                .timeoutMs(180_000)
                .step(
                        "/es example physics",
                        ctx -> ctx.log("built " + ctx.put(BUILT, PhysicsAssetExample.install("Example"))))
                .check(
                        "she has the snow sword's walk to play",
                        ctx -> !built(ctx).walk().isEmpty())
                .check(
                        "and the ragdoll was made beside her",
                        ctx -> !built(ctx).ragdoll().isEmpty())
                .check("and her twin with the physics backend (doc 61)", ctx -> {
                    String twin = built(ctx).physicsCharacter();
                    return !twin.isEmpty()
                            && PrefabLoader.fileFor(ResourceLocation.parse(twin))
                                    .isFile();
                })
                .step(
                        "her asset, opened",
                        ctx -> ctx.put(
                                PATH,
                                EsUiTest.openByRef(
                                        ctx,
                                        PhysicsAssetResource.INSTANCE,
                                        built(ctx).yunling())))
                .waitUntil(
                        "her tab on her model, playing the walk",
                        ctx -> view(ctx) != null
                                && view(ctx).preview().previewedSkeleton() != null
                                && !view(ctx)
                                        .state()
                                        .document
                                        .previewAnimation()
                                        .isEmpty())
                // a PHY_ bone no vertex is mostly weighted to has nothing to fit a body to: UE makes none there either
                .check("the PHY_ parts bodies that simulate, the rest following the animation", ctx -> {
                    PhysicsAsset asset = view(ctx).state().asset();
                    Set<String> withBodies = new HashSet<>();
                    for (PhysicsBody body : asset.bodies) {
                        boolean isLoose = body.bone.startsWith("PHY_");
                        if (isLoose != (body.physicsType == PhysicsType.SIMULATED) || body.shapes.isEmpty()) {
                            ctx.log(body.bone + " is " + body.physicsType + " with " + body.shapes.size() + " shapes");
                            return false;
                        }
                        withBodies.add(body.bone);
                    }
                    var rig = view(ctx).preview().previewedSkeleton();
                    List<String> without = new ArrayList<>();
                    int bones = 0;
                    for (int i = 0; i < rig.jointCount(); i++) {
                        String bone = rig.joint(i).name();
                        if (bone.startsWith("PHY_")) {
                            bones++;
                            if (!withBodies.contains(bone)) {
                                without.add(bone);
                            }
                        }
                    }
                    ctx.log((bones - without.size()) + " loose bodies of " + bones + " PHY_ bones (none on " + without
                            + "), " + asset.bodies.size() + " bodies, " + asset.constraints.size() + " joints");
                    return bones > 0 && without.size() <= bones / 20;
                })
                .settleMs(800)
                .screenshot("example_01_yunling")
                .step("simulate everything", ctx -> {
                    PhysicsSimulation.setLastScope(PhysicsSimulation.Scope.ALL);
                    view(ctx).preview().simulation().setMotion(PhysicsSimulation.Motion.NONE);
                })
                .click("#es_physics_simulate")
                .waitUntil("simulating", ctx -> view(ctx).preview().simulation().isRunning())
                .waitUntil(
                        "RBAN: in the preview's Rigid Body node, her Default body following the animation and only "
                                + "the PHY_ parts simulating",
                        ctx -> {
                            var simulation = view(ctx).preview().simulation();
                            if (!simulation.inNode()
                                    || view(ctx).preview().driver().physics().instance() != null
                                    || view(ctx).state().asset().solverType != PhysicsAssetSolverType.RBAN) {
                                return false;
                            }
                            boolean[] right = {true};
                            boolean running = simulation.withBodies(bodies -> {
                                for (int i = 0; i < bodies.bodyCount(); i++) {
                                    if (bodies.isSimulating(i)
                                            != bodies.bodySource(i).bone.startsWith("PHY_")) {
                                        ctx.log(bodies.bodySource(i).bone
                                                + (bodies.isSimulating(i) ? " simulates" : " does not"));
                                        right[0] = false;
                                        return;
                                    }
                                }
                            });
                            return running && right[0];
                        })
                .step("the lightest bodies and their joints", PhysicsExampleScenario::logBodies)
                .waitUntil("two and a half seconds of it, nothing flung", ctx -> {
                    flung(ctx, "walk");
                    long started = ctx.<Long>get(STARTED) == null
                            ? ctx.put(STARTED, System.currentTimeMillis())
                            : ctx.get(STARTED);
                    return !view(ctx).preview().simulation().isRunning() || System.currentTimeMillis() - started > 2500;
                })
                .check("still simulating: nothing went unstable", PhysicsExampleScenario::stillRunning)
                .check("nothing flung", ctx -> nothingFlung(ctx, "walk"))
                .check("walking where she stands, everything still on her", PhysicsExampleScenario::together)
                .screenshot("example_02_walking")
                .step("her model alone", ctx -> {
                    ctx.put(SHOWN, new Object[] {PhysicsViewOptions.bodies(true), PhysicsViewOptions.meshShown(true)});
                    PhysicsViewOptions.setBodies(true, PhysicsViewOptions.Bodies.HIDDEN);
                    PhysicsViewOptions.setMeshShown(true, true);
                    // F with nothing selected: her whole model
                    view(ctx).state().clearSelection();
                    view(ctx).preview().focusSelection();
                })
                .settleMs(800)
                .screenshot("example_02_model")
                .step("her bodies again", PhysicsExampleScenario::showAsBefore)
                // the hand on an RBAN asset: what it holds and pushes is the node's (doc 56 §33) — on her reference
                // pose, so that what the hand does is all that moves: the walk swings the pendants further than a poke,
                // and crosses her legs into their way at some steps and not at others
                .step("her reference pose", ctx -> {
                    ctx.put(WALK, view(ctx).state().document.previewAnimation());
                    view(ctx).state().document.setPreviewAnimation("");
                })
                // her long sleeves take many seconds to stop swinging: the pendant is what is waited for
                .timeoutMs(20_000)
                .waitUntil("her left pendant hanging still", PhysicsExampleScenario::pendantStill)
                .step("a pendant's last link grabbed and pulled a block away from her", ctx -> {
                    // a pendant hangs free (nothing pulls it back) within 25° a link: it can go where it is pulled
                    var simulation = view(ctx).preview().simulation();
                    simulation.withBodies(bodies -> {
                        for (int i = 0; i < bodies.bodyCount(); i++) {
                            String bone = bodies.bodySource(i).bone;
                            if (bodies.isSimulating(i)
                                    && bone.startsWith("PHY_BeltPendant_L")
                                    && (ctx.get(HAND) == null || bone.compareTo(ctx.get(HAND)) > 0)) {
                                ctx.put(HAND, bone);
                                ctx.put(HAND_AT, bodies.body(i).position(new Vector3d()));
                            }
                        }
                    });
                    Vector3d from = ctx.get(HAND_AT);
                    Vector3d away = ctx.put(AWAY, awayFromHer(ctx, from));
                    ctx.log("taking " + ctx.get(HAND) + " at " + from + ", away from her along " + away);
                    ctx.require("a body to take", simulation.grab(ctx.get(HAND), from, new Vector3f(0, 0, 1), 3));
                    simulation.grabHandle().setTargetLocation(new Vector3d(from).add(away));
                })
                .waitUntil("it goes where it is pulled", ctx -> {
                    double moved = movedAway(ctx);
                    ctx.log("moved " + moved);
                    return moved > 0.1;
                })
                .step("let go", ctx -> view(ctx).preview().simulation().releaseGrab())
                .check("nothing held", ctx -> !view(ctx).preview().simulation().isGrabbing())
                .step("pinned where it is", ctx -> {
                    ctx.put(HAND_AT, handAt(ctx));
                    view(ctx).preview().simulation().togglePin(ctx.get(HAND));
                    watch(ctx);
                })
                .waitUntil(
                        "0.8 s of it pinned",
                        ctx -> watched(ctx, 800, handAt(ctx).distance(ctx.get(HAND_AT))))
                .check("it stays where it was pinned", ctx -> {
                    ctx.log("strayed at most " + ctx.get(MOST));
                    return view(ctx).preview().simulation().pinned().contains(ctx.<String>get(HAND))
                            && ctx.<Double>get(MOST) < 0.05;
                })
                .step("let go of the pin; a poke away from her, as hard as it comes", ctx -> {
                    var simulation = view(ctx).preview().simulation();
                    simulation.togglePin(ctx.get(HAND));
                    ctx.put(HAND_AT, handAt(ctx));
                    ctx.put(POKE, PhysicsSimulation.OPTIONS.pokeStrength);
                    PhysicsSimulation.OPTIONS.pokeStrength = new SimulationOptions().pokeStrength;
                    Vector3d away = ctx.get(AWAY);
                    Vector3f along = new Vector3f((float) away.x, (float) away.y, (float) away.z);
                    simulation.poke(ctx.get(HAND), ctx.get(HAND_AT), along);
                })
                .waitUntil("the poke knocks it away from her", ctx -> {
                    double moved = movedAway(ctx);
                    ctx.log("knocked " + moved);
                    return moved > 0.1;
                })
                .step("poke as it was", ctx -> PhysicsSimulation.OPTIONS.pokeStrength = ctx.get(POKE))
                .timeoutMs(20_000)
                .waitUntil("hanging still again", PhysicsExampleScenario::pendantStill)
                .step("taken again and lifted", ctx -> {
                    var simulation = view(ctx).preview().simulation();
                    Vector3d from = ctx.put(HAND_AT, handAt(ctx));
                    ctx.require("a body to take", simulation.grab(ctx.get(HAND), from, new Vector3f(0, 0, 1), 3));
                    simulation
                            .grabHandle()
                            .setTargetLocation(new Vector3d(ctx.<Vector3d>get(AWAY))
                                    .mul(0.1)
                                    .add(0, 0.25, 0)
                                    .add(from));
                })
                .waitUntil("lifted", ctx -> handAt(ctx).y - ctx.<Vector3d>get(HAND_AT).y > 0.12)
                // the right button is the hand's: up, it lets go of the hand's grab only
                .check(
                        "still held, taken from code",
                        ctx -> view(ctx).preview().simulation().isGrabbing())
                // let go of on its way up, it would swing back on what speed it has, gravity or none
                .waitUntil("held still up there", PhysicsExampleScenario::pendantStill)
                .step("no gravity; let go", ctx -> {
                    var simulation = view(ctx).preview().simulation();
                    simulation.setGravity(false);
                    simulation.releaseGrab();
                    ctx.put(LIFTED, handAt(ctx).y - ctx.<Vector3d>get(HAND_AT).y);
                    watch(ctx);
                })
                // with gravity it is back down hanging in less than that
                .waitUntil(
                        "a second of it let go",
                        ctx -> watched(
                                ctx, 1000, ctx.<Double>get(LIFTED) - (handAt(ctx).y - ctx.<Vector3d>get(HAND_AT).y)))
                .check("with no gravity it stays up", ctx -> {
                    ctx.log("sank at most " + ctx.get(MOST) + " of " + ctx.get(LIFTED));
                    return ctx.<Double>get(MOST) < 0.5 * ctx.<Double>get(LIFTED);
                })
                // pulled back while B is held, as the author holds it: let go of, it stops at once
                .step("pulled back", ctx -> {
                    ctx.log("off the animation before " + handAt(ctx).distance(animatedAt(ctx, ctx.get(HAND))));
                    view(ctx).preview().simulation().setPullingBack(true);
                })
                .keyDown(GLFW.GLFW_KEY_B)
                .waitUntil("pulled back onto the animation", ctx -> {
                    double off = handAt(ctx).distance(animatedAt(ctx, ctx.get(HAND)));
                    ctx.log("off the animation " + off);
                    return off < 0.03;
                })
                .keyUp(GLFW.GLFW_KEY_B)
                .check(
                        "B up: no longer pulled back",
                        ctx -> !view(ctx).preview().simulation().isPullingBack())
                .step("gravity again; the walk again", ctx -> {
                    view(ctx).preview().simulation().setGravity(true);
                    view(ctx).state().document.setPreviewAnimation(ctx.get(WALK));
                });
        for (PhysicsSimulation.Motion motion : new PhysicsSimulation.Motion[] {
            PhysicsSimulation.Motion.CIRCLE,
            PhysicsSimulation.Motion.RUN,
            PhysicsSimulation.Motion.JUMP,
            PhysicsSimulation.Motion.TURN
        }) {
            String name = motion.name().toLowerCase(Locale.ROOT);
            s.step(name, ctx -> view(ctx).preview().simulation().setMotion(motion))
                    .waitUntil(name + " for a second and a half, nothing flung", ctx -> {
                        flung(ctx, name);
                        ctx.put(
                                STARTED + name,
                                ctx.<Long>get(STARTED + name) == null
                                        ? System.currentTimeMillis()
                                        : ctx.get(STARTED + name));
                        return !view(ctx).preview().simulation().isRunning()
                                || System.currentTimeMillis() - ctx.<Long>get(STARTED + name) > 1500;
                    })
                    .check(name + ": still simulating", PhysicsExampleScenario::stillRunning)
                    .check(name + ": nothing flung", ctx -> nothingFlung(ctx, name))
                    .check(name + ": everything still on her", PhysicsExampleScenario::together)
                    .screenshot("example_03_" + name);
        }
        s.step("her model alone, turning", ctx -> {
                    ctx.put(SHOWN, new Object[] {PhysicsViewOptions.bodies(true), PhysicsViewOptions.meshShown(true)});
                    PhysicsViewOptions.setBodies(true, PhysicsViewOptions.Bodies.HIDDEN);
                    PhysicsViewOptions.setMeshShown(true, true);
                    view(ctx).preview().focusSelection();
                })
                .settleMs(300)
                .screenshot("example_04_turning")
                .step("her bodies again", PhysicsExampleScenario::showAsBefore)
                .step(
                        "back where she stood",
                        ctx -> view(ctx).preview().simulation().setMotion(PhysicsSimulation.Motion.NONE))
                .click("#es_physics_simulate")
                .waitUntil("stopped", ctx -> {
                    ctx.put(FRAMES, 0);
                    return !view(ctx).preview().simulation().isRunning();
                })
                // left running, the node made all her bodies again from the saved asset
                .waitUntil("its Rigid Body node gone a frame or two later, not twenty", ctx -> {
                    int frames = ctx.<Integer>get(FRAMES) + 1;
                    ctx.put(FRAMES, frames);
                    var instance = view(ctx).preview().driver().instance();
                    boolean gone = instance != null
                            && instance.nodesOf(RigidBodyNode.class).isEmpty();
                    ctx.require("gone within five frames, not yet after " + frames, gone || frames < 5);
                    return gone;
                })
                // the same asset as the game's death would have it: her Default body simulating too
                .step("World: as a ragdoll", ctx -> view(ctx)
                        .edit(
                                Component.literal("solver"),
                                null,
                                () -> view(ctx).state().asset().solverType = PhysicsAssetSolverType.WORLD))
                .click("#es_physics_simulate")
                .waitUntil(
                        "simulating as a ragdoll",
                        ctx -> view(ctx).preview().simulation().isRunning())
                .step("where her hips are", ctx -> ctx.put(HIPS, hipsY(ctx)))
                .waitUntil("she falls: her hips a third of a block down", ctx -> {
                    flung(ctx, "ragdoll");
                    return hipsY(ctx) < ctx.<Float>get(HIPS) - 0.3f;
                })
                .waitUntil("two seconds more, down to the floor and lying there", ctx -> {
                    flung(ctx, "ragdoll");
                    long fell = ctx.<Long>get(STARTED + "ragdoll") == null
                            ? ctx.put(STARTED + "ragdoll", System.currentTimeMillis())
                            : ctx.get(STARTED + "ragdoll");
                    return !view(ctx).preview().simulation().isRunning() || System.currentTimeMillis() - fell > 2000;
                })
                .check("still simulating: the fall went through", PhysicsExampleScenario::stillRunning)
                .check("nothing flung as she fell", ctx -> nothingFlung(ctx, "ragdoll"))
                .check("lying on the floor, not through it", ctx -> {
                    ctx.log("hips " + ctx.<Float>get(HIPS) + " -> " + hipsY(ctx));
                    return hipsY(ctx) > 0 && hipsY(ctx) < ctx.<Float>get(HIPS) - 0.3f;
                })
                .screenshot("example_05_ragdoll")
                .click("#es_physics_simulate")
                .waitUntil(
                        "stopped again",
                        ctx -> !view(ctx).preview().simulation().isRunning());

        s.teardown("put the editor's settings back", ctx -> {
            CompoundTag saved = ctx.get(PREFS);
            if (saved != null) {
                EditorPrefs.restore(saved);
            }
            // the options are loaded once and saved by the next change: a run stopped before the poke was put back
            // would keep it
            Float poke = ctx.get(POKE);
            if (poke != null) {
                PhysicsSimulation.OPTIONS.pokeStrength = poke;
            }
        });
        s.teardown("B up", ctx -> ctx.input().keyUp(GLFW.GLFW_KEY_B, 0));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("mc_man's own library entry back", ctx -> {
            Object[] saved = ctx.get(MC_MAN);
            if (saved == null) {
                return;
            }
            IResourcePath path = (IResourcePath) saved[0];
            SourceModel original = (SourceModel) saved[1];
            var provider = EsUiTest.fileProvider(SourceModelResource.INSTANCE);
            // what the example imported in its place: the entry and its cache
            for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
                SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
                if (found != null
                        && found.fileName().equalsIgnoreCase("mc_man.glb")
                        && !found.uuid().equals(original.uuid())) {
                    IResourcePath at = IResourcePath.parse(entry.getKey());
                    if (provider.hasResource(at)) {
                        provider.removeResource(at);
                    }
                    deleteTree(SourceCache.cacheDir(found.uuid()).toPath());
                }
            }
            provider.addResource(path, original);
            AssetLookup.invalidate();
        });
        s.teardown("take the example's assets back out", ctx -> {
            PhysicsAssetExample.Installed built = ctx.get(BUILT);
            if (built == null) {
                return;
            }
            remove(PhysicsAssetResource.INSTANCE, built.yunling());
            remove(PhysicsAssetResource.INSTANCE, built.ragdoll());
            // only the example's own copy: an already held walk is the source's, which stays
            if (built.walk().contains("ExampleYunlingWalk")) {
                remove(ClipResource.INSTANCE, built.walk());
            }
        });
    }

    private static PhysicsAssetExample.Installed built(TestContext ctx) {
        PhysicsAssetExample.Installed built = ctx.get(BUILT);
        ctx.require("the example was built", built != null);
        return built;
    }

    @Nullable
    private static PhysicsAssetEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        return path == null ? null : PhysicsAssetContainer.openOn(path);
    }

    /** The ten lightest simulated bodies, each with its mass, its smallest shape and what it hangs from. */
    private static void logBodies(TestContext ctx) {
        view(ctx).preview().simulation().withBodies(running -> logBodies(ctx, running));
    }

    private static void logBodies(TestContext ctx, PhysicsAssetInstance running) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isSimulating(i)) {
                order.add(i);
            }
        }
        order.sort(Comparator.comparingDouble(i -> running.body(i).mass()));
        for (int k = 0; k < Math.min(10, order.size()); k++) {
            int i = order.get(k);
            var source = running.bodySource(i);
            float smallest = Float.MAX_VALUE;
            for (var shape : source.shapes) {
                smallest = Math.min(
                        smallest,
                        switch (shape.kind) {
                            case SPHERE, CAPSULE -> shape.radius;
                            case BOX ->
                                Math.min(shape.halfExtents.x, Math.min(shape.halfExtents.y, shape.halfExtents.z));
                            default -> Float.NaN;
                        });
            }
            ctx.log(source.bone + " " + running.body(i).mass() + " kg, smallest " + smallest + ", "
                    + source.shapes.size() + " shapes");
        }
        ctx.require("some bodies simulate", !order.isEmpty());
        ctx.log(order.size() + " simulating, the heaviest "
                + running.body(order.getLast()).mass() + " kg");
    }

    /** Where the body the hand took is now, its world held. */
    private static Vector3d handAt(TestContext ctx) {
        Vector3d at = new Vector3d(Double.NaN, Double.NaN, Double.NaN);
        String bone = ctx.get(HAND);
        view(ctx).preview().simulation().withBodies(bodies -> {
            int i = bone == null ? -1 : bodies.indexOf(bone);
            if (i >= 0) {
                bodies.body(i).position(at);
            }
        });
        return at;
    }

    private static void watch(TestContext ctx) {
        ctx.put(SINCE, System.nanoTime());
        ctx.put(MOST, Double.NEGATIVE_INFINITY);
    }

    /** {@code value} kept at its most, frame by frame, until {@code ms} have passed since {@link #watch}. */
    private static boolean watched(TestContext ctx, long ms, double value) {
        ctx.put(MOST, Math.max(ctx.<Double>get(MOST), value));
        return System.nanoTime() - ctx.<Long>get(SINCE) > ms * 1_000_000L;
    }

    /** Each link of her left pendant slower than a tenth of a block a second, ten frames running. */
    private static boolean pendantStill(TestContext ctx) {
        float[] fastest = {0};
        Vector3f velocity = new Vector3f();
        view(ctx).preview().simulation().withBodies(bodies -> {
            for (int i = 0; i < bodies.bodyCount(); i++) {
                if (bodies.isSimulating(i) && bodies.bodySource(i).bone.startsWith("PHY_BeltPendant_L")) {
                    float speed = bodies.body(i).linearVelocity(velocity).length();
                    fastest[0] = Math.max(fastest[0], speed);
                }
            }
        });
        Integer before = ctx.get(STILL);
        int frames = fastest[0] < 0.1f ? (before == null ? 0 : before) + 1 : 0;
        ctx.put(STILL, frames);
        if (frames >= 10) {
            ctx.put(STILL, 0);
            return true;
        }
        return false;
    }

    /** Where the animation the simulation pulls back to has {@code bone}, in the level. */
    private static Vector3d animatedAt(TestContext ctx, String bone) {
        ModelPose target = view(ctx).preview().simulation().animationTarget();
        ESObject root = view(ctx).preview().driver().poseRoot();
        int joint = view(ctx).preview().previewedSkeleton().indexOf(bone);
        if (target == null || root == null || joint < 0) {
            return new Vector3d(Double.NaN);
        }
        Vector3f at = new Matrix4f(root.transform().localToWorld())
                .mul(target.matrix(joint))
                .getTranslation(new Vector3f());
        return new Vector3d(at.x, at.y, at.z);
    }

    /** A block from her pose root out through {@code at}, level: where nothing of her is in the way. */
    private static Vector3d awayFromHer(TestContext ctx, Vector3d at) {
        var root = view(ctx).preview().driver().poseRoot();
        Vector3f from = new Matrix4f(root.transform().localToWorld()).getTranslation(new Vector3f());
        Vector3d away = new Vector3d(at.x - from.x, 0, at.z - from.z);
        return away.lengthSquared() > 1e-6 ? away.normalize() : new Vector3d(1, 0, 0);
    }

    /** How far the body the hand took has gone away from her since {@link #HAND_AT}. */
    private static double movedAway(TestContext ctx) {
        return new Vector3d(handAt(ctx)).sub(ctx.<Vector3d>get(HAND_AT)).dot(ctx.<Vector3d>get(AWAY));
    }

    private static float hipsY(TestContext ctx) {
        Matrix4f hips = view(ctx).preview().boneWorld("Spine_a");
        return hips == null ? Float.NaN : hips.m31();
    }

    private static void showAsBefore(TestContext ctx) {
        Object[] shown = ctx.get(SHOWN);
        if (shown != null && shown.length == 2) {
            PhysicsViewOptions.setBodies(true, (PhysicsViewOptions.Bodies) shown[0]);
            PhysicsViewOptions.setMeshShown(true, (Boolean) shown[1]);
            ctx.put(SHOWN, new Object[0]);
        }
    }

    private static boolean stillRunning(TestContext ctx) {
        if (view(ctx).preview().simulation().failure() != null) {
            ctx.log("stopped: " + view(ctx).preview().simulation().failure());
        }
        return view(ctx).preview().simulation().isRunning();
    }

    /** The first body this phase going faster than anything here should, said once: what came apart first. */
    private static void flung(TestContext ctx, String phase) {
        if (ctx.get(FLUNG + phase) == null) {
            view(ctx).preview().simulation().withBodies(running -> flung(ctx, phase, running));
        }
    }

    /**
     * Only the simulated bodies: the ones following the animation are pushed where it has them, a frame that stalled
     * catching them up faster than anything here moves. Spinning is spinning off only when it lasts — the light end of
     * a ribbon whips past {@link #SPIN_LIMIT} for a frame or three at a landing or after a stalled frame.
     */
    private static void flung(TestContext ctx, String phase, PhysicsAssetInstance running) {
        float[] peak = ctx.get(PEAK + phase) == null ? ctx.put(PEAK + phase, new float[2]) : ctx.get(PEAK + phase);
        long[] spinningSince = ctx.get(SPINNING + phase);
        if (spinningSince == null || spinningSince.length != running.bodyCount()) {
            spinningSince = ctx.put(SPINNING + phase, new long[running.bodyCount()]);
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!running.isSimulating(i)) {
                continue;
            }
            float speed = running.body(i).linearVelocity(new Vector3f()).length();
            float spin = running.body(i).angularVelocity(new Vector3f()).length();
            peak[0] = Math.max(peak[0], speed);
            peak[1] = Math.max(peak[1], spin);
            spinningSince[i] = spin <= SPIN_LIMIT ? 0 : spinningSince[i] == 0 ? now : spinningSince[i];
            if (!Float.isFinite(speed)
                    || speed > SPEED_LIMIT
                    || !Float.isFinite(spin)
                    || spinningSince[i] != 0 && now - spinningSince[i] >= SPUN_FOR_MS) {
                ctx.put(FLUNG + phase, running.bodySource(i).bone);
                ctx.log("first flung: " + running.bodySource(i).bone + " at " + speed + " blocks/s, spinning " + spin
                        + " rad/s, " + running.body(i).mass() + " kg");
                return;
            }
        }
    }

    /** Nothing past the limits this phase — and something was looked at: no bodies is not nothing flung. */
    private static boolean nothingFlung(TestContext ctx, String phase) {
        float[] peak = ctx.get(PEAK + phase);
        if (peak == null) {
            ctx.log(phase + ": no body was ever measured");
            return false;
        }
        ctx.log(phase + ": fastest " + peak[0] + " blocks/s, spinning " + peak[1] + " rad/s at most");
        return ctx.get(FLUNG + phase) == null;
    }

    /** Every body within two blocks of her pose root: nothing left behind, flung off or come apart. */
    private static boolean together(TestContext ctx) {
        var root = view(ctx).preview().driver().poseRoot();
        Vector3f at = new Matrix4f(root.transform().localToWorld()).getTranslation(new Vector3f());
        for (PhysicsBody body : view(ctx).state().asset().bodies) {
            Matrix4f world = view(ctx).preview().boneWorld(body.bone);
            if (world == null) {
                continue;
            }
            float off = world.getTranslation(new Vector3f()).distance(at);
            if (!Float.isFinite(off) || off > 2.5f) {
                ctx.log(body.bone + " is " + off + " from her root");
                return false;
            }
        }
        return true;
    }

    private static void deleteTree(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static <T> void remove(Resource<T> resource, String ref) {
        var provider = EsUiTest.fileProvider(resource);
        IResourcePath path = ref.isEmpty() ? null : IResourcePath.parse(ref);
        if (provider != null && path != null && provider.hasResource(path)) {
            provider.removeResource(path);
        }
    }
}
