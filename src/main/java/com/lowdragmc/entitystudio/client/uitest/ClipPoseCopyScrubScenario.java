package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.uitest.PoseCopyChecks.Frame;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.data.model.PhotonMesh;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * An afterimage in the clip editor with FX Scrub on (doc 95): a Play Effect that copies the pose, on a copy of
 * mc_man's walk, replayed for a playhead past it wears the pose the body had when it fired, not the one the playhead
 * shows. Each replay stops what the one before left for good, so an emitter that drew a copy gives its render pass
 * back. Emitters of one effect standing in the same frame draw one copy between them.
 *
 * <p>What is expected is worked out here ({@link PoseCopyChecks}) from the bones the preview drew with at each
 * playhead, every section of mc_man's meshes.
 *
 * <p>Written into the library and taken out again: the effect and the clip.
 */
@LDLRegisterClient(
        name = "es_clip_pose_copy_scrub",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClipPoseCopyScrubScenario implements UIScenario {

    private static final String FX_ID = "es:es_uitest_scrub_ghost";
    private static final String SOURCE = "mc_man";
    private static final String NAME = "UitestClipPoseCopyScrub";
    private static final String GHOST = PoseCopyScenario.GHOST;
    /** In the same frame as the ghost: draws the same copy. */
    private static final String TWIN = "Frozen pose twin";
    /** Half a block to the side of it: a copy of its own. */
    private static final String APART = "Frozen pose apart";

    private static final String CLIP = "es.clip_pose_copy_scrub.clip";
    private static final String FIRED_AT = "es.clip_pose_copy_scrub.fired_at";
    private static final String LATER = "es.clip_pose_copy_scrub.later";
    private static final String AT_FIRING = "es.clip_pose_copy_scrub.at_firing";
    private static final String FIRST = "es.clip_pose_copy_scrub.first";

    private static final double[] ORIGIN = {0.0, 0.0, 0.0};

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "clip", "fx", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("take the clip and the effect out of the library", ctx -> {
            IResourcePath clip = ctx.get(CLIP);
            if (clip instanceof FilePath path) {
                if (path.file.isFile() && !path.file.delete()) {
                    ctx.log("could not delete " + path.file);
                }
                EditorMeta.forget(path);
            }
            try {
                Files.deleteIfExists(effectFile());
            } catch (IOException e) {
                ctx.log("could not delete " + effectFile() + ": " + e);
            }
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
            AssetLookup.invalidate();
        });
        EsUiTest.reimportSources(s);
        EsUiTest.openEditorWithProject(s);
        s.step("write an effect of three model emitters, two in one frame and one half a block aside", ctx -> {
            ParticleEmitter apart = PoseCopyScenario.modelEmitter(APART);
            apart.transform().localPosition(new Vector3f(0.5f, 0f, 0f));
            PoseCopyScenario.writeEffect(
                    effectFile(),
                    List.of(PoseCopyScenario.modelEmitter(GHOST), PoseCopyScenario.modelEmitter(TWIN), apart));
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
            ctx.require(
                    "the effect loads, its model emitters " + FxPickers.modelEmitterNames(FX_ID),
                    FxPickers.modelEmitterNames(FX_ID).equals(List.of(GHOST, TWIN, APART)));
        });
        s.step("a copy of mc_man's walk, its Play Effect a quarter of the way in copying the pose", ctx -> {
            SourceModel source = null;
            String sourceRef = null;
            for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
                if (entry.getValue().equalsIgnoreCase(SOURCE)) {
                    sourceRef = entry.getKey();
                    source = AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
                }
            }
            ctx.require("the library has mc_man", source != null);
            File animations = new File(SourceCache.cacheDir(source.uuid()), "animation");
            File walk = new File(animations, "走路" + ClipFiles.EXTENSION);
            ctx.require("mc_man has its walk", walk.isFile());
            ClipDocument copy = ClipDocument.fromAsset(ClipFiles.readPlayed(walk));
            copy.setPreviewSubject(PreviewSubject.source(sourceRef));
            copy.setPreviewSkeletonRef(PrefabBuilder.skeletonRefOf(source));
            float firedAt = copy.duration() * 0.25f;
            // a quarter of a stride on: not half, where the legs have swapped places and a copy of the one hides in
            // the other
            float later = copy.duration() * 0.5f;
            PlayPhotonFxNotify afterimage = new PlayPhotonFxNotify(FX_ID);
            // placed once, from the moment it fired: where the copy is drawn does not follow the playhead either
            afterimage.setAttached(false);
            afterimage.setLocationOffset(new Vector3f(0.8f, 0f, 0f));
            afterimage.setPoseCopies(List.of(GHOST, TWIN, APART));
            copy.addNotify(firedAt, 0, afterimage);
            File file = new File(ClipFiles.defaultSaveDir(), NAME + ClipFiles.EXTENSION);
            ctx.put(CLIP, new FilePath(file));
            ctx.require("written", ClipFiles.write(file, copy));
            AssetLookup.invalidate();
            ctx.put(FIRED_AT, firedAt);
            ctx.put(LATER, later);
            ctx.log(String.format(
                    Locale.ROOT, "fires at %.3f s of %.3f s; later is %.3f s", firedAt, copy.duration(), later));
        });
        s.step(
                "open it",
                ctx -> EsUiTest.openByRef(ctx, ClipResource.INSTANCE, clip(ctx).getPathWithType()));
        s.timeoutMs(20_000).waitUntil("its tab, the model posed", ctx -> {
            ClipEditorView view = view(ctx);
            return view != null
                    && view.preview().skeleton() != null
                    && body(ctx) != null
                    && !Frame.of(body(ctx), ORIGIN, 1f).bones().isEmpty();
        });

        s.step("paused, FX Scrub on, the playhead where the effect fires", ctx -> {
            ClipEditorView view = view(ctx);
            view.preview().pause();
            view.state().setScrubFx(true);
            view.state().setPlayhead(ctx.<Float>get(FIRED_AT));
        });
        s.settleMs(500);
        s.timeoutMs(10_000).waitUntil("the replay put the ghost up", ctx -> meshOf(ctx, GHOST) != null);
        s.step("record the body as it is drawn there, and the ghost", ctx -> {
            ctx.put(AT_FIRING, Frame.of(body(ctx), ORIGIN, 1f));
            ctx.put(FIRST, emitter(ctx, GHOST));
        });
        s.check("there, the ghost wears the body as drawn", ctx -> offBy(ctx, GHOST, ctx.get(AT_FIRING)) <= 2e-3f);
        s.check("⭐ the two emitters in one frame draw one copy between them; the one aside a copy of its own", ctx -> {
            PhotonMesh ghost = meshOf(ctx, GHOST);
            PhotonMesh twin = meshOf(ctx, TWIN);
            PhotonMesh apart = meshOf(ctx, APART);
            float twinOff = offBy(ctx, TWIN, ctx.get(AT_FIRING));
            float apartOff = offBy(ctx, APART, ctx.get(AT_FIRING));
            ctx.log("same mesh " + (ghost == twin) + ", the one aside its own " + (apart != ghost));
            return ghost != null
                    && ghost == twin
                    && apart != null
                    && apart != ghost
                    && twinOff <= 2e-3f
                    && apartOff <= 2e-3f;
        });
        s.check(
                "control: an emitter drawing a copy holds a render pass of its own",
                ctx -> ctx.<ParticleEmitter>get(FIRST).runtime().hasRenderOverride());

        s.step(
                "the playhead on, past the effect's moment",
                ctx -> view(ctx).state().setPlayhead(ctx.<Float>get(LATER)));
        s.settleMs(500);
        s.timeoutMs(10_000)
                .waitUntil(
                        "the replay put the ghost up again",
                        ctx -> emitter(ctx, GHOST) != null
                                && emitter(ctx, GHOST) != ctx.get(FIRST)
                                && meshOf(ctx, GHOST) != null);
        s.check("⭐ the replayed ghost wears the pose of the moment it fired, not the playhead's", ctx -> {
            Frame now = Frame.of(body(ctx), ORIGIN, 1f);
            Frame then = ctx.get(AT_FIRING);
            float fromThen = offBy(ctx, GHOST, then);
            float fromNow = offBy(ctx, GHOST, now);
            float moved = then.furthestFrom(now);
            ctx.log(String.format(
                    Locale.ROOT,
                    "off the pose it fired in by %.5f, off the playhead's by %.4f; the bones moved up to %.3f",
                    fromThen,
                    fromNow,
                    moved));
            // control: the body moved between the two, so which one the ghost wears shows
            return moved > 0.02f && fromThen <= 2e-3f && fromNow > 0.02f;
        });
        s.check("⭐ the ghost the replay before put up gave its render pass back", ctx -> {
            ParticleEmitter first = ctx.get(FIRST);
            boolean released = !first.runtime().hasRenderOverride();
            boolean current = emitter(ctx, GHOST).runtime().hasRenderOverride();
            ctx.log("the old one released " + released + ", the new one holds one " + current);
            return released && current;
        });
        s.screenshot("es_clip_pose_copy_scrub");
        s.step("the effect saved again, as its editor does", ctx -> {
            ctx.put(FIRST, emitter(ctx, GHOST));
            FXHelper.invalidate(List.of(ResourceLocation.parse(FX_ID)));
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ the playhead still, the replay puts it up as saved",
                        ctx -> emitter(ctx, GHOST) != null
                                && emitter(ctx, GHOST) != ctx.get(FIRST)
                                && meshOf(ctx, GHOST) != null);
    }

    private static Path effectFile() {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/es_uitest_scrub_ghost.fx");
    }

    private static IResourcePath clip(TestContext ctx) {
        return ctx.get(CLIP);
    }

    @Nullable
    private static ClipEditorView view(TestContext ctx) {
        return ClipProviderContainer.openView(clip(ctx));
    }

    @Nullable
    private static ESObject body(TestContext ctx) {
        ClipEditorView view = view(ctx);
        AnimationComponent driver = view == null ? null : view.preview().driver();
        return driver == null ? null : driver.owner();
    }

    /** The named emitter of the effect the replay put up, or null. */
    @Nullable
    private static ParticleEmitter emitter(TestContext ctx, String name) {
        ESObject body = body(ctx);
        PrefabInstance tree = body == null ? null : body.tree();
        LivePhotonFx live = tree == null ? null : LivePhotonFx.existing(tree);
        if (live == null) {
            return null;
        }
        for (PhotonFxInstance instance : live.all()) {
            if (instance.isAlive() && instance.object(name) instanceof ParticleEmitter emitter) {
                return emitter;
            }
        }
        return null;
    }

    @Nullable
    private static PhotonMesh meshOf(TestContext ctx, String name) {
        PhotonMesh mesh = PoseCopyChecks.meshOf(emitter(ctx, name));
        return mesh == null || mesh.isEmpty() ? null : mesh;
    }

    /** How far the named emitter's copy, as drawn, stands from the body as {@code frame} draws every section. */
    private static float offBy(TestContext ctx, String name, Frame frame) {
        ParticleEmitter emitter = emitter(ctx, name);
        PhotonMesh mesh = meshOf(ctx, name);
        if (emitter == null || mesh == null) {
            return Float.POSITIVE_INFINITY;
        }
        float off = PoseCopyChecks.furthest(
                PoseCopyChecks.inWorld(mesh, PoseCopyChecks.drawnBy(emitter, ORIGIN)),
                PoseCopyChecks.expected(frame, body(ctx), (renderer, section) -> true));
        ctx.log(String.format(Locale.ROOT, "%s: %d vertices, off by %.5f", name, mesh.vertexCount(), off));
        return off;
    }
}
