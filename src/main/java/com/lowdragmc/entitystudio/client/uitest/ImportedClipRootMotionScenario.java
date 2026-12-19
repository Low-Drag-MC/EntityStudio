package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedClips;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Enable Root Motion on a clip of an import, set in the clip editor (doc 95): the two rows are live where the rest of
 * the clip is read only, the bar says what Save does, undo takes a change back, and Save keeps it with the source and
 * writes the clip's one file; a re-import of a changed file writes the clip with it again, and one from a source that
 * keeps nothing writes the first import's file to the byte.
 */
@LDLRegisterClient(
        name = "es_import_clip_root_motion",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ImportedClipRootMotionScenario implements UIScenario {

    private static final String FILE = "es_uitest_root_glide.gltf";
    private static final String SOURCE = "es.icrm_source";
    private static final String RECORD = "es.icrm_record";
    private static final String CLIP = "es.icrm_clip";
    private static final String GUI_SCALE = "es.icrm_gui_scale";
    private static final String AS_IMPORTED = "es.icrm_as_imported";
    private static final String CACHE_BEFORE = "es.icrm_cache_before";
    private static final String PREVIEW = "es.icrm_preview";
    private static final String CLIP_NAME = "glide";
    /** Blocks the root joint travels along the file's +z over the clip's one second. */
    private static final float GLIDE = 3f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "clip", "import")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("put the gui scale back", ctx -> {
            Integer scale = ctx.get(GUI_SCALE);
            if (scale != null && !scale.equals(ctx.mc().options.guiScale().get())) {
                ctx.mc().options.guiScale().set(scale);
                ctx.mc().resizeDisplay();
            }
        });
        s.teardown("take the import out of the library", ctx -> {
            IResourcePath record = ctx.get(RECORD);
            if (record != null) {
                ResourceFolders.library(SourceModelResource.INSTANCE).removeResource(record);
            }
            SourceModel source = ctx.get(SOURCE);
            if (source != null) {
                SourceCache.remove(source);
            }
            new File(SourceCache.sourcesDir(), FILE).delete();
            AssetLookup.invalidate();
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        });
        EsUiTest.openEditorWithProject(s);
        s.step("import a model whose root glides three blocks", ctx -> {
            SourceModel source = SourceModel.create(FILE);
            ctx.put(SOURCE, source);
            importRevision(ctx, source, 0);
            var records = ResourceFolders.library(SourceModelResource.INSTANCE);
            IResourcePath record = records.createSubPath("es_uitest_root_glide");
            ctx.require("its record is written", records.addResource(record, source));
            ctx.put(RECORD, record);
            AssetLookup.invalidate();
            File clip = new File(
                    new File(SourceCache.cacheDir(source), ImportedKind.ANIMATION.folder),
                    CLIP_NAME + ImportedKind.ANIMATION.extension());
            ctx.require("the import wrote its clip", clip.isFile());
            ctx.put(CLIP, new FilePath(clip));
            try {
                ctx.put(AS_IMPORTED, Files.readAllBytes(clip.toPath()));
                ctx.put(CACHE_BEFORE, snapshot(SourceCache.cacheDir(source)));
            } catch (IOException e) {
                ctx.require("the cache reads: " + e, false);
            }
        });
        s.check("control: the import wrote more than the clip, and the clip carries the glide, off", ctx -> {
            Map<String, byte[]> cache = ctx.get(CACHE_BEFORE);
            Clip clip = onDisk(ctx);
            float travel = horizontalTravel(clip);
            ctx.log("cache files " + cache.keySet() + ", travel " + travel);
            return cache.size() > 2 && !clip.enableRootMotion() && travel > 2f;
        });
        s.step(
                "open its clip",
                ctx -> EsUiTest.openByRef(
                        ctx, ClipResource.INSTANCE, clipPath(ctx).getPathWithType()));
        s.timeoutMs(20_000).waitUntil("its tab", ctx -> view(ctx) != null && ctx.exists("#es_clip_root_motion"));

        s.check("⭐ only the two rows can be changed: its keys cannot", ctx -> {
            ClipEditorView view = view(ctx);
            return view.state().importFlagsWritable
                    && !view.state().writable
                    && !rootMotionRow(ctx).toggle.isOn()
                    && ctx.exists("#es_clip_force_root_lock");
        });
        s.check("⭐ the bar says so, and there is nothing to save yet", ctx -> {
            String status = status(ctx);
            ctx.log("bar: " + status);
            return status.equals(Component.translatable("es.clip.status.import").getString())
                    && !saveButton(ctx).isActive();
        });
        s.step("the mouse out of the way", ImportedClipRootMotionScenario::parkMouse);
        s.settleMs(400).screenshot("es_import_clip_root_motion_default");

        EsUiTest.clickPoint(s, "tick Enable Root Motion", ImportedClipRootMotionScenario::rootMotionToggle);
        s.timeoutMs(3_000)
                .waitUntil(
                        "ticked, not saved",
                        ctx -> view(ctx).state().document.enableRootMotion()
                                && view(ctx).isDirty()
                                && saveButton(ctx).isActive()
                                && status(ctx)
                                        .equals(Component.translatable("es.clip.status.unsaved")
                                                .getString()));
        s.check("nothing written before Save", ctx -> !onDisk(ctx).enableRootMotion() && !kept(ctx));

        s.step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ undone: off again, row and clip, and nothing left to save",
                        ctx -> !view(ctx).state().document.enableRootMotion()
                                && !rootMotionRow(ctx).toggle.isOn()
                                && !view(ctx).isDirty()
                                && !saveButton(ctx).isActive());
        s.step("choose another preview", ctx -> {
            ClipEditorView view = view(ctx);
            int version = view.state().document.version();
            ctx.put(PREVIEW, view.state().document.previewSubject());
            view.state().document.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
            ctx.require(
                    "control: choosing it is an edit of the clip",
                    view.state().document.version() != version);
        });
        s.waitMs(200);
        s.check(
                "⭐ which Save does not keep of an import's clip, so it does not ask to",
                ctx -> !view(ctx).isDirty()
                        && !saveButton(ctx).isActive()
                        && status(ctx)
                                .equals(Component.translatable("es.clip.status.import")
                                        .getString()));
        s.step("the preview as it was", ctx -> view(ctx).state().document.setPreviewSubject(ctx.get(PREVIEW)));

        EsUiTest.clickPoint(s, "tick it again", ImportedClipRootMotionScenario::rootMotionToggle);
        s.timeoutMs(3_000).waitUntil("ticked", ctx -> view(ctx).state().document.enableRootMotion());
        EsUiTest.clickPoint(s, "Save", EsUiTest.at("#es_clip_save"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ saved: kept by the source and in the clip",
                        ctx -> !view(ctx).isDirty()
                                && kept(ctx)
                                && onDisk(ctx).enableRootMotion()
                                && status(ctx)
                                        .equals(Component.translatable("es.clip.status.import")
                                                .getString()));
        s.check("⭐ Save rewrote the clip's file alone, by the one flag", ctx -> {
            SourceModel source = ctx.get(SOURCE);
            Map<String, byte[]> before = ctx.get(CACHE_BEFORE);
            try {
                Map<String, byte[]> after = snapshot(SourceCache.cacheDir(source));
                String clipName = file(ctx).getName();
                boolean othersKept = before.keySet().equals(after.keySet());
                for (var entry : before.entrySet()) {
                    if (!entry.getKey().equals(clipName)
                            && !Arrays.equals(entry.getValue(), after.get(entry.getKey()))) {
                        ctx.log("rewritten: " + entry.getKey());
                        othersKept = false;
                    }
                }
                CompoundTag saved = NbtFiles.read(file(ctx).toPath());
                CompoundTag withoutFlag = saved.copy();
                withoutFlag.getCompound("data").remove("enableRootMotion");
                return othersKept
                        && saved.getCompound("data").getBoolean("enableRootMotion")
                        && withoutFlag.equals(tagOf(ctx.get(AS_IMPORTED)));
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });
        s.check("the record keeps its import settings as they were", ctx -> {
            SourceModel stored = stored(ctx);
            return stored != null
                    && stored.settings().equals(ctx.<SourceModel>get(SOURCE).settings());
        });
        s.step("the mouse out of the way", ImportedClipRootMotionScenario::parkMouse);
        s.settleMs(400).screenshot("es_import_clip_root_motion_saved");

        s.step("a narrow window", ctx -> {
            ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
            ctx.mc().options.guiScale().set(4);
            ctx.mc().resizeDisplay();
        });
        s.step("the mouse out of the way", ImportedClipRootMotionScenario::parkMouse);
        s.settleMs(800).screenshot("es_import_clip_root_motion_narrow");
        s.check("the bar's words fit in the narrow window", ctx -> {
            Label label = ctx.el("#es_clip_status").as(Label.class);
            ElementBounds bounds = ctx.el("#es_clip_status").bounds();
            ctx.log("bar at " + bounds);
            return label.isVisible() && bounds.width() > 0;
        });
        s.step("the window as it was", ctx -> {
            ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
            ctx.mc().resizeDisplay();
        });

        s.step("import it again: the file changed", ctx -> {
            SourceModel stored = stored(ctx);
            ctx.require("the record is there", stored != null);
            importRevision(ctx, stored, 1);
        });
        s.check("⭐ the re-import wrote the clip with root motion on", ctx -> {
            try {
                boolean reparsed = !Arrays.equals(
                        ctx.<Map<String, byte[]>>get(CACHE_BEFORE).get("manifest.nbt"),
                        Files.readAllBytes(
                                new File(SourceCache.cacheDir(ctx.<SourceModel>get(SOURCE)), "manifest.nbt").toPath()));
                ctx.log("control: the cache was made again: " + reparsed);
                return reparsed && onDisk(ctx).enableRootMotion();
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });
        // control: what a hand edit of the cache got, and what a source that keeps nothing writes, byte for byte
        s.step(
                "import it again from the source as first imported, which keeps nothing",
                ctx -> importRevision(ctx, ctx.get(SOURCE), 2));
        s.check("⭐ without the source keeping it the clip comes out off, the first import's file to the byte", ctx -> {
            try {
                return !onDisk(ctx).enableRootMotion()
                        && Arrays.equals(
                                ctx.<byte[]>get(AS_IMPORTED),
                                Files.readAllBytes(file(ctx).toPath()));
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });
        s.step("and again from the record that keeps it", ctx -> importRevision(ctx, stored(ctx), 3));
        s.check("⭐ it is on again", ctx -> onDisk(ctx).enableRootMotion());
    }

    /** Writes the model's {@code revision} (a new file to the cache, the same scene) and imports it as {@code source}. */
    private static void importRevision(TestContext ctx, SourceModel source, int revision) {
        try {
            writeModel(new File(SourceCache.sourcesDir(), FILE), revision);
        } catch (IOException e) {
            ctx.require("the model is written: " + e, false);
        }
        for (ImportIssue issue : SourceCache.ensureParsed(source)) {
            ctx.require("imported without errors: " + issue, issue.severity() != ImportIssue.Severity.ERROR);
        }
        ClipResource.INSTANCE.getResourceInstance().clearCache();
    }

    @Nullable
    private static SourceModel stored(TestContext ctx) {
        return AssetLookup.findByRef(
                SourceModelResource.INSTANCE, ctx.<IResourcePath>get(RECORD).getPathWithType());
    }

    private static File file(TestContext ctx) {
        return ((FilePath) clipPath(ctx)).file;
    }

    private static float horizontalTravel(Clip clip) {
        if (clip.rootMotion() == null) {
            return 0f;
        }
        Vector3f start = clip.rootMotion().samplePosition(0f, new Vector3f());
        Vector3f end = clip.rootMotion().samplePosition(clip.duration(), new Vector3f());
        return (float) Math.hypot(end.x - start.x, end.z - start.z);
    }

    private static CompoundTag tagOf(byte[] bytes) throws IOException {
        return NbtFiles.read(new ByteArrayInputStream(bytes), "bytes");
    }

    /** Every file of the cache, by its name, with its bytes. */
    private static Map<String, byte[]> snapshot(File cache) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (var walk = Files.walk(cache.toPath())) {
            for (var path : walk.filter(Files::isRegularFile).toList()) {
                files.put(path.getFileName().toString(), Files.readAllBytes(path));
            }
        }
        return files;
    }

    private static IResourcePath clipPath(TestContext ctx) {
        return ctx.get(CLIP);
    }

    @Nullable
    private static ClipEditorView view(TestContext ctx) {
        return ClipProviderContainer.openView(clipPath(ctx));
    }

    private static BooleanConfigurator rootMotionRow(TestContext ctx) {
        return (BooleanConfigurator) ctx.el("#es_clip_root_motion").element();
    }

    private static float[] rootMotionToggle(TestContext ctx) {
        ElementBounds bounds = ElementBounds.of(rootMotionRow(ctx).toggle.toggleButton);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    private static Button saveButton(TestContext ctx) {
        return ctx.el("#es_clip_save").as(Button.class);
    }

    private static String status(TestContext ctx) {
        return ctx.el("#es_clip_status").as(Label.class).getText().getString();
    }

    /** The clip as the library reads it off the disk now. */
    private static Clip onDisk(TestContext ctx) {
        ClipResource.INSTANCE.getResourceInstance().clearCache();
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipPath(ctx).getPathWithType());
        ctx.require("the clip reads", clip != null);
        return clip;
    }

    /** Whether the source's record keeps root motion on for the clip. */
    private static boolean kept(TestContext ctx) {
        ImportedClips.Owner owner = ImportedClips.ownerOf(file(ctx));
        return owner != null && owner.source().clips().flags(owner.clip()).enableRootMotion();
    }

    private static void parkMouse(TestContext ctx) {
        var window = ctx.mc().getWindow();
        ctx.input().moveTo(window.getGuiScaledWidth() * 0.6f, window.getGuiScaledHeight() * 0.97f);
    }

    /**
     * Root and a child a block up, one triangle skinned to both, and one clip, {@code glide}, whose root moves from
     * the origin to {@link #GLIDE} along +z in a second. {@code revision} pads the file, so each revision is a new
     * file to the cache with the same scene in it.
     */
    private static void writeModel(File file, int revision) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(264).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.put(new byte[] {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0});
        for (int v = 0; v < 3; v++) {
            buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        }
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        buffer.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(0).putFloat(-1).putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(1);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(GLIDE);
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0, 2]}],
                  "nodes": [
                    {"name": "Root", "children": [1]},
                    {"name": "Child", "translation": [0, 1, 0]},
                    {"name": "MeshNode", "mesh": 0, "skin": 0}
                  ],
                  "skins": [{"joints": [0, 1], "inverseBindMatrices": 4}],
                  "meshes": [{"primitives": [{
                    "attributes": {"POSITION": 0, "JOINTS_0": 1, "WEIGHTS_0": 2},
                    "indices": 3
                  }]}],
                  "animations": [{
                    "name": "$CLIP$",
                    "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}],
                    "samplers": [{"input": 5, "interpolation": "LINEAR", "output": 6}]
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5121, "count": 3, "type": "VEC4"},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC4"},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"},
                    {"bufferView": 4, "componentType": 5126, "count": 2, "type": "MAT4"},
                    {"bufferView": 5, "componentType": 5126, "count": 2, "type": "SCALAR",
                     "min": [0], "max": [1]},
                    {"bufferView": 6, "componentType": 5126, "count": 2, "type": "VEC3"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 48, "byteLength": 48},
                    {"buffer": 0, "byteOffset": 96, "byteLength": 6},
                    {"buffer": 0, "byteOffset": 104, "byteLength": 128},
                    {"buffer": 0, "byteOffset": 232, "byteLength": 8},
                    {"buffer": 0, "byteOffset": 240, "byteLength": 24}
                  ],
                  "buffers": [{"byteLength": 264, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$CLIP$", CLIP_NAME)
                        .replace("$B64$", Base64.getEncoder().encodeToString(buffer.array()));
        File parent = file.getParentFile();
        if (parent != null) {
            Files.createDirectories(parent.toPath());
        }
        Files.writeString(file.toPath(), json + " ".repeat(revision));
    }
}
