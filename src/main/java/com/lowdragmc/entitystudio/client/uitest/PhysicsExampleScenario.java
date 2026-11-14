package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsSimulation;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsViewOptions;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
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
import org.joml.Vector3f;

/**
 * <b>The physics example, opened and simulated</b> ({@code /entitystudio_example physics}, doc 56 §17.13.5): yunling's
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
    private static final String SHOWN = "physics_example_shown";
    private static final String PREFS = "physics_example_prefs";
    private static final String MC_MAN = "physics_example_mc_man";
    private static final String HIPS = "physics_example_hips";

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
                        "/entitystudio_example physics",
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
                .check("RBAN: her Default body follows the animation, only the PHY_ parts simulate", ctx -> {
                    var running = view(ctx).preview().driver().physics().instance();
                    if (running == null || view(ctx).state().asset().solverType != PhysicsAssetSolverType.RBAN) {
                        return false;
                    }
                    for (int i = 0; i < running.bodyCount(); i++) {
                        if (running.isSimulating(i)
                                != running.bodySource(i).bone.startsWith("PHY_")) {
                            ctx.log(running.bodySource(i).bone
                                    + (running.isSimulating(i) ? " simulates" : " does not"));
                            return false;
                        }
                    }
                    return true;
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
                .step("her bodies again", PhysicsExampleScenario::showAsBefore);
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
                .waitUntil("stopped", ctx -> !view(ctx).preview().simulation().isRunning())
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
        });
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
        var running = view(ctx).preview().driver().physics().instance();
        if (running == null) {
            return;
        }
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
        var running = view(ctx).preview().driver().physics().instance();
        if (running == null || ctx.get(FLUNG + phase) != null) {
            return;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            float speed = running.body(i).linearVelocity(new Vector3f()).length();
            float spin = running.body(i).angularVelocity(new Vector3f()).length();
            float[] peak = ctx.get(PEAK + phase) == null ? ctx.put(PEAK + phase, new float[2]) : ctx.get(PEAK + phase);
            peak[0] = Math.max(peak[0], speed);
            peak[1] = Math.max(peak[1], spin);
            if (!Float.isFinite(speed) || speed > 40 || !Float.isFinite(spin) || spin > 200) {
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
