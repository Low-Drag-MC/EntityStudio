package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.prefab.CameraOverlay;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.view.ViewportOverlays;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A blended particle that writes no depth, before a mesh and behind it, in the prefab editor's viewport and in a
 * camera's preview: seen over the mesh in the first case, hidden by it in the second. In the viewport the same before
 * a mesh whose shader reads the scene, which waits for the rest of the prefab. What is compared is the same picture
 * with the effect and without.
 */
@LDLRegisterClient(
        name = "es_preview_particles",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PreviewParticlesScenario implements UIScenario {

    private static final String FX = "es_uitest_preview_particle";
    private static final String EMITTER = "Still";

    private static final String WALL = "PpWall";
    private static final String EFFECT = "PpEffect";
    private static final String EYE = "PpEye";
    private static final String SEE_THROUGH = "es_uitest:preview_see_through";

    /** Pixels: the particle covers thousands. */
    private static final int SEEN = 1000;

    private static final int UNSEEN = 20;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("the effect out of the library", ctx -> {
            try {
                Files.deleteIfExists(file());
            } catch (IOException e) {
                ctx.log("could not delete " + file() + ": " + e);
            }
            reload();
        });
        s.teardown("take the graph back", ctx -> ShaderGraphs.unregister(SEE_THROUGH));
        s.teardown("forget the camera's frame", ctx -> ViewportOverlays.forget(CameraOverlay.KIND));
        s.step("write an effect of one particle that stays", ctx -> {
            PoseCopyScenario.writeEffect(file(), List.of(particle()));
            reload();
        });
        EsUiTest.untilFound(s, PoseCopyScenario.effectAsset(id()));
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_preview_particles",
                () -> {
                    ESObject root = new ESObject("PreviewParticles");
                    ESObject effect = new ESObject(EFFECT);
                    PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
                    player.setFx(id());
                    player.setLoop(true);
                    effect.addComponent(player);
                    root.addChild(effect);
                    ESObject eye = new ESObject(EYE);
                    eye.transform().localPosition(0f, 1.5f, 0f);
                    eye.addComponent(new CameraComponent());
                    root.addChild(eye);
                    return root;
                },
                EFFECT);
        s.step("a wall before the viewport's camera", ctx -> {
            ESObject wall = new ESObject(WALL);
            wall.transform().localScale(3f, 3f, 3f);
            MeshRendererComponent mesh = wall.addComponent(new MeshRendererComponent());
            mesh.setMeshName(ShaderGraphScenario.write(
                    ctx, MeshResource.INSTANCE, "PpSphere", IrisPbrScenario.uvSphere("PpSphere", 0.85f, 32, 20)));
            EsUiTest.editor(ctx).prefabRoot().addChild(wall);
            var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
            ctx.require("the viewport has a camera", camera != null);
            stand(ctx, camera.getEyePos(), camera.getLookAt(), 0f);
        });
        s.timeoutMs(10_000).waitUntil("the particle is there", PreviewParticlesScenario::plays);

        s.group("the viewport", g -> {
            compare(g, "before the wall", ctx -> EsUiTest.prefab(ctx).sceneView, true);
            g.step("the effect behind the wall", ctx -> {
                var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
                stand(ctx, camera.getEyePos(), camera.getLookAt(), 6f);
            });
            compare(g, "behind the wall", ctx -> EsUiTest.prefab(ctx).sceneView, false);

            g.step("a wall that reads the scene, the effect before it", ctx -> {
                ShaderGraphs.register(SEE_THROUGH, ShaderGraphScenario.seeThroughGraph());
                wear(
                        ctx,
                        ShaderGraphScenario.write(
                                ctx,
                                MaterialResource.INSTANCE,
                                "PpSeeThrough",
                                MaterialData.defaultMaterial("PpSeeThrough").withShader(SEE_THROUGH)));
                var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
                stand(ctx, camera.getEyePos(), camera.getLookAt(), 0f);
            });
            g.timeoutMs(20_000).waitUntil("its shader is built", ctx -> ShaderGraphs.find(SEE_THROUGH) != null);
            compare(g, "before the wall that reads the scene", ctx -> EsUiTest.prefab(ctx).sceneView, true);
            g.step("the plain wall again", ctx -> wear(ctx, null));
        });

        s.group("a camera's preview", g -> {
            g.step("select the camera, the wall and the effect before it", ctx -> {
                EsUiTest.prefab(ctx).hierarchyView.select(object(ctx, EYE));
                look(ctx, 0f);
            });
            g.timeoutMs(5_000).waitUntil("its preview is up", ctx -> preview(ctx) != null);
            compare(g, "before the wall, through the camera", PreviewParticlesScenario::preview, true);
            g.step("the effect behind the wall", ctx -> look(ctx, 6f));
            compare(g, "behind the wall, through the camera", PreviewParticlesScenario::preview, false);
        });
    }

    /** Takes the picture without the effect and with it, and checks whether they differ. */
    private static void compare(
            ScenarioBuilder s, String what, Function<TestContext, UIElement> element, boolean seen) {
        s.step("hide the effect", ctx -> object(ctx, EFFECT).setVisible(false))
                .settleMs(400)
                .step("photograph " + what + " without it", ctx -> ctx.put(what, picture(ctx, element)));
        s.step("show it", ctx -> object(ctx, EFFECT).setVisible(true)).settleMs(400);
        s.screenshot("es_preview_particles_" + what.replaceAll("[^a-z]+", "_"));
        s.check(what + ": " + (seen ? "seen over it" : "hidden by it"), ctx -> {
            int differing = EsUiTest.pixelsDiffering(ctx.get(what), picture(ctx, element), 24);
            ctx.log(what + ": " + differing + " pixels are the particle's");
            return plays(ctx) && (seen ? differing > SEEN : differing < UNSEEN);
        });
    }

    private static void wear(TestContext ctx, @Nullable String material) {
        object(ctx, WALL)
                .getComponent(MeshRendererComponent.class)
                .setMaterials(material == null ? new String[0] : new String[] {material});
    }

    private static int[] picture(TestContext ctx, Function<TestContext, UIElement> element) {
        UIElement of = element.apply(ctx);
        ctx.require("there is a picture", of != null);
        // the middle, where the particle is: the figures in the viewport's corner change on their own
        ElementBounds all = ElementBounds.of(of);
        return EsUiTest.pixelSnapshot(new ElementBounds(
                all.x() + all.width() / 3,
                all.y() + all.height() / 3,
                all.width() / 3,
                all.height() / 3,
                all.center(),
                all.corners()));
    }

    /** The effect where the camera looks, {@code further} blocks past it, and the wall three behind that point. */
    private static void stand(TestContext ctx, Vector3f eye, Vector3f lookAt, float further) {
        Vector3f away = new Vector3f(lookAt).sub(eye).normalize();
        object(ctx, WALL).transform().localPosition(new Vector3f(away).mul(3f).add(lookAt));
        object(ctx, EFFECT)
                .transform()
                .localPosition(new Vector3f(away).mul(further).add(lookAt));
    }

    /** As {@link #stand}, for what the prefab's camera shows in third person. */
    private static void look(TestContext ctx, float further) {
        CameraView view = object(ctx, EYE).getComponent(CameraComponent.class).restView(true, new CameraView());
        Vector3f eye = view.position.get(new Vector3f());
        stand(ctx, eye, view.forward(new Vector3f()).mul(5f).add(eye), further);
    }

    private static ParticleEmitter particle() {
        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName(EMITTER);
        var config = emitter.config;
        config.setDuration(4000);
        config.setLooping(true);
        config.setStartLifetime(NumberFunction.constant(4000));
        config.setStartSpeed(NumberFunction.constant(0));
        config.setStartSize(new NumberFunction3(1f, 1f, 1f));
        config.emission.setEmissionRate(NumberFunction.constant(0));
        EmissionSetting.Burst burst = new EmissionSetting.Burst();
        burst.setCount(NumberFunction.constant(1));
        burst.cycles = 1;
        config.emission.getBursts().add(burst);
        return emitter;
    }

    private static String id() {
        return "es:" + FX;
    }

    private static Path file() {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/" + FX + ".fx");
    }

    private static void reload() {
        FXHelper.invalidate(List.of(ResourceLocation.parse(id())));
    }

    private static ESObject object(TestContext ctx, String name) {
        return EsUiTest.editor(ctx).prefabRoot().findByName(name);
    }

    private static boolean plays(TestContext ctx) {
        PhotonFxPlayerComponent player = object(ctx, EFFECT).getComponent(PhotonFxPlayerComponent.class);
        return player.fxInstance() != null
                && player.fxInstance().object(EMITTER) instanceof ParticleEmitter emitter
                && emitter.getParticleAmount() > 0;
    }

    @Nullable
    private static UIElement preview(TestContext ctx) {
        var found = ctx.query().select("#" + CameraOverlay.PREVIEW_ID).list();
        return found.isEmpty() ? null : found.getFirst().element();
    }
}
