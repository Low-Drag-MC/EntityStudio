package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import net.minecraft.resources.ResourceLocation;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.List;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * The animation clip editor, end to end on a real imported clip.
 *
 * <p>The chain it walks is the one a user walks, and every link is a place this could be broken
 * while looking fine:
 *
 * <ol>
 *   <li>a cached clip opens at all — before this round, double-clicking one did nothing, twice over
 *       ({@code ClipResource} had no container, and the cache provider refuses {@code canEdit});</li>
 *   <li>it opens <b>read-only</b>, because the folder it lives in is rebuilt by the importer;</li>
 *   <li>the preview finds a subject <b>without the clip naming one</b> — the inference in
 *       {@code PreviewSubjects}, which is the only reason a clip that stores no preview subject is
 *       still previewable;</li>
 *   <li>scrubbing moves the <b>posed skeleton</b>, not just a number;</li>
 *   <li>the copy refuses {@code cache/} and lands where it was told;</li>
 *   <li>a notify authored on the timeline is a real element, and saving puts it on disk;</li>
 *   <li>a source that imported several meshes previews <b>whole</b>, a prefab can stand in for it,
 *       and a cached clip's choice survives in the library sidecar.</li>
 * </ol>
 *
 * <p>The last one is checked by <b>reading the file back</b> rather than by asking the document,
 * which is the only version of the question that could have caught a save that never wrote.
 */
@LDLRegisterClient(name = "es_clip_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClipEditorScenario implements UIScenario {

    private static final String SUBJECT = "subject_path";
    private static final String POSE_DELTA = "pose_delta";
    private static final String COPY_FILE = "copy_file";
    private static final String COPY_PATH = "copy_path";
    private static final String MULTI_CLIP = "multi_clip";
    private static final String MULTI_UUID = "multi_uuid";
    private static final String MULTI_MESHES = "multi_meshes";
    /** The sword example's character — the one prefab this repository is sure to have written. */
    private static final String PREFAB_ID = "entitystudio:hfman";

    /** A whole second in — a clean frame at any sane frame rate. */
    private static final float NOTIFY_AT = 1f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "clip", "resource").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- 1. the cached clips are listed, and one of them opens
        s.settleMs(800)
                .step("show the cached animation clips", ctx -> ctx.require("the clip panel opened",
                        EsUiTest.openResourceType(ctx, ClipResource.INSTANCE,
                                EsUiTest.cacheProvider(ClipResource.INSTANCE))))
                .settleMs(600)
                .check("the cache provider has clips in it", ctx -> {
                    var grid = EsUiTest.resourceGrid(ctx, ClipResource.INSTANCE);
                    int cells = grid == null ? 0 : grid.getChildren().size();
                    ctx.log("cached clip cells = " + cells);
                    return cells > 0;
                })
                .step("open the liveliest cached clip through the panel's own edit flow", ctx -> {
                    var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
                    ctx.require("the clip panel is on screen", panel != null);
                    IResourcePath subject = liveliestPath(panel);
                    ctx.require("there is a cached clip with keys in it", subject != null);
                    ctx.log("subject = " + subject.getResourceName());
                    ctx.put(SUBJECT, subject);
                    panel.selectResource(subject);
                    // exactly what UIEvents.DOUBLE_CLICK calls on a resource cell
                    panel.editResource(subject);
                })
                .waitUntil("a clip editor tab opened", ctx -> EsUiTest.clipView(ctx) != null);

        EsUiTest.collapseScene(s, EsUiTest::clipView);

        // ---- 2. read-only, because it is an import product
        s.check("the imported clip opened read-only", ctx -> {
            ClipEditorView view = EsUiTest.clipView(ctx);
            ctx.log("writable = " + view.state().writable);
            return !view.state().writable;
        }).check("and saving it does nothing rather than writing into cache/", ctx -> {
            ClipEditorView view = EsUiTest.clipView(ctx);
            return !view.saveDocument();
        }).check("the cache also refuses plain Copy, which used to be offered and silently fail", ctx -> {
            // CacheResourceProvider locked down every other mutator and left canCopy at its default
            // true, so the menu showed "Copy", ran it, wrote nothing — and pushed an undo entry for
            // the edit that did not happen.
            var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
            return panel != null && !panel.getCanCopy().test(ctx.get(SUBJECT));
        });

        // ---- 3. the preview found a rig the clip never named
        s.waitUntil("the preview inferred a rig from the clip's own joint names", ctx -> {
            ClipEditorView view = EsUiTest.clipView(ctx);
            return view != null && view.preview().skeleton() != null;
        }).check("the inferred rig has joints and the clip's tracks land on it", ctx -> {
            ClipEditorView view = EsUiTest.clipView(ctx);
            var skeleton = view.preview().skeleton();
            int hits = 0;
            for (String joint : view.state().document.animatedJoints()) {
                if (skeleton.indexOf(joint) >= 0) {
                    hits++;
                }
            }
            ctx.log("rig joints = " + skeleton.jointCount() + ", clip joints matched = " + hits
                    + "/" + view.state().document.animatedJoints().size());
            return hits > 0;
        });

        // ---- 4. scrubbing moves the POSE, not just the readout
        s.settleMs(600).step("fingerprint the posed skeleton at two playhead positions", ctx -> {
            ClipEditorView view = EsUiTest.clipView(ctx);
            var driver = view.preview().driver();
            ctx.require("there is a preview driver", driver != null);
            float duration = view.state().document.duration();
            view.state().setPlayhead(0f);
            driver.setTime(0f);
            float atStart = EsUiTest.poseFingerprint(view.preview().previewRoot());
            view.state().setPlayhead(duration * 0.5f);
            driver.setTime(duration * 0.5f);
            float atMiddle = EsUiTest.poseFingerprint(view.preview().previewRoot());
            ctx.log("pose fingerprint start=" + atStart + " middle=" + atMiddle);
            ctx.put(POSE_DELTA, Math.abs(atMiddle - atStart));
        }).check("scrubbing the playhead moved the posed skeleton",
                ctx -> ctx.<Float>get(POSE_DELTA) > 1e-3f)
                .screenshot("94_clip_editor_readonly");

        // ---- 5. the copy: the button is wired, cache/ is refused, and it lands where told
        s.step("ask for an editable copy",
                        ctx -> EsUiTest.pressIn(ctx, EsUiTest.clipViewFor(ctx, ctx.get(SUBJECT)), "es_clip_make_copy"))
                .settleMs(400)
                .check("a place-to-save dialog opened", ctx -> {
                    int dialogs = ctx.query().type(Dialog.class).count();
                    ctx.log("open dialogs = " + dialogs);
                    return dialogs > 0;
                })
                .step("dismiss it — where the copy goes is tested below, without the tree widget",
                        ctx -> pressAt(ctx, ".__cancel-button__"))
                .settleMs(300)
                .check("the dialog closed", ctx -> ctx.query().type(Dialog.class).count() == 0)
                .check("copying into cache/ is refused, because a re-import deletes that folder", ctx -> {
                    ClipEditorView view = EsUiTest.clipViewFor(ctx, ctx.get(SUBJECT));
                    IResourcePath subject = ctx.get(SUBJECT);
                    File inCache = new File(((FilePath) subject).file.getParentFile(), "Refused");
                    IResourcePath refused = ClipProviderContainer.copyTo(
                            view.state().document.toAsset(), inCache);
                    ctx.log("cache target = " + inCache + " -> " + refused);
                    return refused == null && !ClipFiles.withExtension(inCache).exists();
                })
                .step("copy it into the library and open the copy", ctx -> {
                    ClipEditorView view = EsUiTest.clipViewFor(ctx, ctx.get(SUBJECT));
                    File target = new File(ClipFiles.defaultSaveDir(), "UiTestClipCopy");
                    ctx.put(COPY_FILE, ClipFiles.withExtension(target));
                    IResourcePath copy = ClipProviderContainer.copyTo(
                            view.state().document.toAsset(), target);
                    ctx.require("the copy was written", copy != null);
                    ctx.put(COPY_PATH, copy);
                    var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
                    ctx.require("the clip panel is on screen", panel != null);
                    ((ClipProviderContainer) panel).openForEdit(copy);
                })
                .settleMs(600)
                .check("the copy is on disk", ctx -> ctx.<File>get(COPY_FILE).isFile())
                .check("and it opened as a writable document", ctx -> {
                    ClipEditorView view = copyView(ctx);
                    ctx.log("copy view writable = " + (view == null ? "-" : view.state().writable));
                    return view != null && view.state().writable;
                })
                // ⚠️ A freshly opened document is CLEAN, and stays clean while nobody edits it.
                // Nothing checked this before, and the editor shipped permanently dirty: the Basic
                // Settings duration row reads the effective duration and writes the authored floor,
                // so the widget's own rounded display came back as an edit — every rebuild, with no
                // history entry to show for it, and Save cleared the flag for exactly one frame.
                // ⚠️ The wait is its own step. A settle idles AFTER the step it is on and the builder
                // gives it to the NEXT one added, so `settleMs(900).check(..)` idled after asserting
                // and "stays clean while nobody edits it" was decided one frame in.
                .settleMs(900)
                .step("leave it alone for a second", ctx -> { })
                .check("and an untouched document is not dirty", ctx -> {
                    ClipEditorView view = copyView(ctx);
                    ctx.require("the copy is open", view != null);
                    ctx.log("version " + view.documentVersion() + ", saved at " + view.savedVersion());
                    return !view.isDirty();
                })
                .check("while the imported original is still open and still read-only", ctx -> {
                    ClipEditorView original = EsUiTest.clipViewFor(ctx, ctx.get(SUBJECT));
                    return original != null && !original.state().writable;
                });

        // ---- 6. author a notify on the new timeline, save, and read the file back
        s.settleMs(400)
                .step("add a notify at the playhead on the first track", ctx -> {
                    ClipEditorView view = copyView(ctx);
                    ctx.require("the copy is open", view != null);
                    view.state().setPlayhead(NOTIFY_AT);
                    // no children: this stands for the lane only long enough to address its row,
                    // which is by key — what hangs under it is the timeline's business
                    var lane = new com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyLane(0,
                            view.state().document.notifyTrackNames().get(0), java.util.List.of());
                    com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor.INSTANCE.addAt(
                            view.timeline(), lane, view.timeline().stateForTest(lane), NOTIFY_AT);
                })
                .settleMs(400)
                .check("one notify landed on the playhead", ctx -> {
                    var notifies = copyView(ctx).state().document.notifies();
                    ctx.log("notifies = " + notifies.size()
                            + (notifies.isEmpty() ? "" : " at " + notifies.get(0).time()));
                    return notifies.size() == 1
                            && Math.abs(notifies.get(0).time() - NOTIFY_AT) < 1e-3f;
                })
                // ⚠️ Aimed at the marker's TIME rather than looked up by id.
                //
                // A notify IS an element of its own now ({@code es_clip_item_notify_<track>_<i>},
                // see PointLaneEditor), but the point of this step is the gesture a person makes:
                // put the cursor where the marker is drawn and click. The arithmetic that turns the
                // time into an x is {@code timeToScreenX} — the same one the element's layout uses —
                // so the click lands on the element rather than agreeing with it by luck.
                .step("click where the marker is drawn", ctx -> {
                    float[] at = notifyPoint(ctx, copyView(ctx));
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                })
                .settleMs(200)
                .check("it selected the notify under the cursor", ctx -> {
                    var timeline = copyView(ctx).timeline();
                    var lane = notifyRow(ctx, copyView(ctx));
                    var selected = com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                            .selectionOf(timeline.stateForTest(lane));
                    ctx.log("selected notifies = " + selected.size());
                    return selected.size() == 1;
                })
                .check("the document is dirty and the tab says so", ctx -> copyView(ctx).isDirty())
                .step("save it", ctx -> EsUiTest.pressIn(ctx, copyView(ctx), "es_clip_save")).settleMs(500)
                .check("saving cleared the dirty flag", ctx -> {
                    ctx.log("version " + copyView(ctx).documentVersion()
                            + ", saved at " + copyView(ctx).savedVersion());
                    return !copyView(ctx).isDirty();
                })
                // ⚠️ AND IT STAYS CLEAR. A document that bumps its own version every tick reads as
                // "unsaved changes" forever and re-dirties the instant Save finishes — which is
                // what an author sees, and which no check that looks once can tell from a real
                // edit. Nothing between these two reads touched the clip.
                .settleMs(900)
                .step("stand still again", ctx -> { })
                .check("and an idle editor does not dirty itself again", ctx -> {
                    ctx.log("after ~18 idle ticks: version " + copyView(ctx).documentVersion()
                            + ", saved at " + copyView(ctx).savedVersion());
                    return !copyView(ctx).isDirty();
                })
                .check("and the notify is in the FILE, not just in the document", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    ctx.log("on disk: " + fromDisk.notifyCount() + " notify(s), first at "
                            + (fromDisk.notifyCount() == 0 ? "-" : fromDisk.notify(0).time()));
                    return fromDisk.notifyCount() == 1
                            && Math.abs(fromDisk.notify(0).time() - NOTIFY_AT) < 1e-3f;
                })
                .screenshot("95_clip_editor_editable");

        // ---- 6b. the additive rows (doc 30 §3.2): what the poses mean, and what they measure from
        //
        // ⚠️ Asserted by what the ROWS write, not by calling the document's setters: a row wired to
        // nothing looks exactly like a working one from the document's side. The four rows are always
        // shown (doc 30 §3.2 / the panel's own note on why they cannot appear and disappear here).
        s.group("the additive rows write the clip's additive settings", g -> {
            g.check("all four rows are there on an ordinary clip", ctx -> {
                ctx.log("rows: " + additiveRowLabels(ctx));
                return additiveRow(ctx, "es.clip.additive") != null
                        && additiveRow(ctx, "es.clip.additive.base") != null
                        && !copyDoc(ctx).additive().isAdditive();
            });
            g.settleMs(400).step("say its poses are local-space deltas", ctx ->
                    selectAdditive(ctx, "es.clip.additive", AdditiveType.LOCAL_SPACE));
            g.check("the document says so, and the row is what said it", ctx -> {
                ctx.log("document now: " + copyDoc(ctx).additive());
                return copyDoc(ctx).additive().type() == AdditiveType.LOCAL_SPACE
                        && copyDoc(ctx).additive().basePose() == AdditiveBasePose.REF_POSE;
            });
            g.settleMs(400).step("measure it from a frame of itself instead", ctx ->
                    selectAdditive(ctx, "es.clip.additive.base", AdditiveBasePose.LOCAL_ANIM_FRAME));
            g.check("and that row wrote the base pose", ctx -> {
                ctx.log("document now: " + copyDoc(ctx).additive());
                return copyDoc(ctx).additive().basePose() == AdditiveBasePose.LOCAL_ANIM_FRAME;
            });
            g.step("write a base frame", ctx -> setAdditiveFrame(ctx, 3));
            g.settleMs(400).step("save", ctx -> EsUiTest.pressIn(ctx, copyView(ctx), "es_clip_save"))
                    .settleMs(500)
                    .check("and the FILE says the clip is additive against its own frame 3", ctx -> {
                        Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                        ctx.require("the copy re-read from disk", fromDisk != null);
                        ctx.log("on disk: " + fromDisk.additive());
                        return fromDisk.additive().type() == AdditiveType.LOCAL_SPACE
                                && fromDisk.additive().basePose() == AdditiveBasePose.LOCAL_ANIM_FRAME
                                && fromDisk.additive().baseFrame() == 3;
                    });
            // ⚠️ Put back: this clip is in the shared asset library, and a later scenario opening it
            // as an ordinary animation would find a delta.
            g.settleMs(400).step("make it an ordinary clip again", ctx ->
                    selectAdditive(ctx, "es.clip.additive", AdditiveType.NONE));
            g.settleMs(400).step("save", ctx -> EsUiTest.pressIn(ctx, copyView(ctx), "es_clip_save"))
                    .settleMs(500)
                    .check("the file is an ordinary clip again", ctx -> {
                        Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                        return fromDisk != null && !fromDisk.additive().isAdditive();
                    });
        });

        // ---- 6c. Force Root Lock (Unreal's bForceRootLock): the row writes the clip, and the file keeps it
        s.group("the Force Root Lock row writes the clip's lock", g -> {
            g.step("tick it", ctx -> {
                BooleanConfigurator row = booleanRow(ctx, "es.clip.force_root_lock");
                ctx.require("the row is there, and off on an imported clip", row != null && !row.toggle.isOn());
                // the second argument tells the row's writer, which is what a click does
                row.toggle.setOn(true, true);
            });
            g.settleMs(400).check("the document says so", ctx -> copyDoc(ctx).forceRootLock());
            g.step("save", ctx -> EsUiTest.pressIn(ctx, copyView(ctx), "es_clip_save"))
                    .settleMs(500)
                    .check("and the FILE says the root is locked", ctx -> {
                        Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                        ctx.require("the copy re-read from disk", fromDisk != null);
                        return fromDisk.forceRootLock() && !fromDisk.enableRootMotion();
                    });
            // ⚠️ Put back, as the additive rows are: the copy is in the shared library
            g.step("untick it", ctx -> booleanRow(ctx, "es.clip.force_root_lock").toggle.setOn(false, true));
            g.settleMs(400).step("save", ctx -> EsUiTest.pressIn(ctx, copyView(ctx), "es_clip_save"))
                    .settleMs(500)
                    .check("the file is unlocked again", ctx -> {
                        Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                        return fromDisk != null && !fromDisk.forceRootLock();
                    });
        });

        // ---- 7. a source that imported several meshes previews WHOLE, and a prefab can stand in
        //
        // ⚠️ The first shape of this preview held ONE mesh reference, so the hf_man import — a body
        // and a sword — showed whichever file was largest: the sword, alone, and nobody chose that.
        // The subject is the source, and the source is everything it brought.
        s.step("open a clip from the source with the most meshes", ctx -> {
                    var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
                    ctx.require("the clip panel is on screen", panel != null);
                    String uuid = null;
                    int meshes = 1;
                    for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
                        String[] files = new File(SourceCache.cacheDir(entry.getValue().uuid()), "mesh").list();
                        if (files != null && files.length > meshes) {
                            meshes = files.length;
                            uuid = entry.getValue().uuid();
                        }
                    }
                    ctx.require("the library has a source that imported more than one mesh", uuid != null);
                    IResourcePath clip = null;
                    for (var entry : panel.resourceProvider) {
                        if (uuid.equals(PreviewSubjects.cacheUuidOf(entry.getKey()))) {
                            clip = entry.getKey();
                            break;
                        }
                    }
                    ctx.require("that source imported a clip", clip != null);
                    ctx.log("source " + uuid + " has " + meshes + " meshes; opening " + clip.getResourceName());
                    ctx.put(MULTI_UUID, uuid);
                    ctx.put(MULTI_MESHES, meshes);
                    ctx.put(MULTI_CLIP, clip);
                    panel.selectResource(clip);
                    panel.editResource(clip);
                })
                .waitUntil("its editor opened", ctx -> multiView(ctx) != null)
                .waitUntil("the preview built every mesh the source imported",
                        ctx -> multiView(ctx).preview().meshCount() == ctx.<Integer>get(MULTI_MESHES))
                .check("because the subject it inferred is that source, whole", ctx -> {
                    ClipEditorView view = multiView(ctx);
                    PreviewSubject subject = view.state().previewSubject();
                    SourceModel source = AssetLookup.findByRef(SourceModelResource.INSTANCE, subject.sourceRef());
                    ctx.log("subject = " + subject + ", meshes drawn = " + view.preview().meshCount()
                            + ", materials = " + materialsIn(view.preview().previewRoot()));
                    return subject.isSourceModel() && source != null && source.uuid().equals(ctx.get(MULTI_UUID));
                })
                .screenshot("96_clip_editor_whole_source")
                // ⚠️ The other kind of subject: the character as ASSEMBLED — the materials the author
                // gave it, the built-in player skin among them — which no import can show.
                .step("stand the sword example's prefab in for it", ctx -> {
                    ResourceLocation id = ResourceLocation.parse(PREFAB_ID);
                    ctx.require("the prefab " + PREFAB_ID + " is installed", PrefabLoader.list().contains(id));
                    multiView(ctx).state().setPreviewSubject(PreviewSubject.prefab(PREFAB_ID));
                })
                .waitUntil("the prefab's renderers replaced the source's, player skin included",
                        ctx -> multiView(ctx).preview().meshCount() >= 2
                                && materialsIn(multiView(ctx).preview().previewRoot()).contains(MaterialData.PLAYER))
                .check("and the clip still poses it: scrubbing moves the prefab's bones", ctx -> {
                    ClipEditorView view = multiView(ctx);
                    var driver = view.preview().driver();
                    ctx.require("there is a preview driver on the prefab", driver != null);
                    float duration = view.state().document.duration();
                    view.state().setPlayhead(0f);
                    driver.setTime(0f);
                    float atStart = EsUiTest.poseFingerprint(view.preview().previewRoot());
                    view.state().setPlayhead(duration * 0.5f);
                    driver.setTime(duration * 0.5f);
                    float atMiddle = EsUiTest.poseFingerprint(view.preview().previewRoot());
                    ctx.log("prefab pose fingerprint start=" + atStart + " middle=" + atMiddle
                            + ", rig = " + view.preview().skeletonRef()
                            + ", materials = " + materialsIn(view.preview().previewRoot()));
                    return Math.abs(atMiddle - atStart) > 1e-3f;
                })
                .screenshot("97_clip_editor_prefab_subject")
                // ⭐ A cached clip cannot carry the choice — the next import rewrites its file. The
                // library sidecar does, and inference, which is what the next open runs, answers
                // with it instead of guessing again.
                .check("the choice went to the library sidecar, and reopening would find it", ctx -> {
                    IResourcePath clip = ctx.get(MULTI_CLIP);
                    PreviewSubject recorded = EditorMeta.previewSubject(clip);
                    PreviewSubject nextOpen = PreviewSubjects.infer(clip, multiView(ctx).state().document.toAsset(), null, "");
                    ctx.log("sidecar = " + recorded + ", inference now answers " + nextOpen);
                    return recorded.equals(PreviewSubject.prefab(PREFAB_ID)) && nextOpen.equals(recorded);
                });

        s.teardown("remove the copy this scenario wrote, and the sidecar entry it left", ctx -> {
            File copy = ctx.get(COPY_FILE);
            if (copy != null && copy.isFile() && !copy.delete()) {
                ctx.log("could not delete " + copy);
            }
            IResourcePath multi = ctx.get(MULTI_CLIP);
            if (multi != null) {
                EditorMeta.setPreview(multi, PreviewSubject.NONE, "");
            }
        });
    }

    /** The editor for the multi-mesh source's clip — never "whichever tab is in front". */
    @Nullable
    private static ClipEditorView multiView(TestContext ctx) {
        return EsUiTest.clipViewFor(ctx, ctx.get(MULTI_CLIP));
    }

    /** Every material reference the renderers under a root carry, sorted. */
    private static java.util.Set<String> materialsIn(@Nullable ESObject root) {
        java.util.Set<String> found = new java.util.TreeSet<>();
        if (root == null) {
            return found;
        }
        root.forEachInSubtree(object -> {
            MeshRendererBase renderer = object.getComponent(MeshRendererBase.class);
            if (renderer != null) {
                found.addAll(java.util.Arrays.asList(renderer.materials()));
            }
        });
        return found;
    }

    // ------------------------------------------------------------------ helpers

    /** The editor for the copy this scenario made — never "whichever tab is in front". */
    @Nullable
    private static ClipEditorView copyView(TestContext ctx) {
        return EsUiTest.clipViewFor(ctx, ctx.get(COPY_PATH));
    }

    /** The document behind {@link #copyView} — the thing the rows write. */
    private static com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument copyDoc(TestContext ctx) {
        return copyView(ctx).state().document;
    }

    /**
     * One of Basic Settings' selector rows by its label key, or null when the pane is not showing it
     * — which is itself what half the additive assertions are about.
     *
     * <p>Matched on the row's <b>label</b> rather than its position: the pane grows and shrinks as
     * the additive mode changes, so "the third selector" would mean something different each time.
     */
    @Nullable
    private static SelectorConfigurator<?> additiveRow(TestContext ctx, String labelKey) {
        String wanted = net.minecraft.network.chat.Component.translatable(labelKey).getString();
        List<SelectorConfigurator> all = new java.util.ArrayList<>();
        collect(copyView(ctx).basicSettings(), SelectorConfigurator.class, all);
        for (SelectorConfigurator<?> row : all) {
            String label = row.label.getText().getString();
            if (label.equals(wanted) || label.equals(labelKey)) {
                return row;
            }
        }
        return null;
    }

    /** The editable copy's check box whose label is {@code labelKey}'s text. */
    @Nullable
    private static BooleanConfigurator booleanRow(TestContext ctx, String labelKey) {
        String wanted = net.minecraft.network.chat.Component.translatable(labelKey).getString();
        List<BooleanConfigurator> all = new java.util.ArrayList<>();
        collect(copyView(ctx).basicSettings(), BooleanConfigurator.class, all);
        for (BooleanConfigurator row : all) {
            if (row.label.getText().getString().equals(wanted)) {
                return row;
            }
        }
        return null;
    }

    /** Every row the pane is showing, by label — for the log when an assertion about them fails. */
    private static List<String> additiveRowLabels(TestContext ctx) {
        List<String> out = new java.util.ArrayList<>();
        List<UIElement> rows = new java.util.ArrayList<>();
        collect(copyView(ctx).basicSettings(), UIElement.class, rows);
        for (UIElement row : rows) {
            if (row instanceof SelectorConfigurator<?> selector) {
                out.add(selector.label.getText().getString());
            } else if (row instanceof NumberConfigurator number) {
                out.add(number.label.getText().getString());
            }
        }
        return out;
    }

    /**
     * Picks a value on one of those rows, through the widget's own setter so the row's writer runs
     * — which is what a click does, and what makes this a test of the row rather than of the
     * document.
     */
    @SuppressWarnings("unchecked")
    private static void selectAdditive(TestContext ctx, String rowKey, Object value) {
        SelectorConfigurator<Object> row = (SelectorConfigurator<Object>) additiveRow(ctx, rowKey);
        ctx.require("the " + rowKey + " row is on screen", row != null);
        ctx.require("the row offers " + value + ", not " + row.selector.getCandidates(),
                row.selector.getCandidates().contains(value));
        // ⚠️ setSelected, not setValue: setValue moves the widget and leaves the row's writer alone,
        // so the document never hears about it — which is a green-looking way to test nothing.
        row.selector.setSelected(value);
    }

    /** Types a base frame into its row, through the widget so the row's writer runs. */
    private static void setAdditiveFrame(TestContext ctx, int frame) {
        List<NumberConfigurator> all = new java.util.ArrayList<>();
        collect(copyView(ctx).basicSettings(), NumberConfigurator.class, all);
        String wanted = net.minecraft.network.chat.Component
                .translatable("es.clip.additive.base_frame").getString();
        for (NumberConfigurator row : all) {
            if (row.label.getText().getString().equals(wanted)) {
                // the second argument is "tell the responder", which is the row's writer
                row.textField.setText(String.valueOf(frame), true);
                return;
            }
        }
        ctx.require("the base frame row is on screen", false);
    }

    private static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }

    /** The Notifies lane row, so a test can ask it what it has selected. */
    private static com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack notifyRow(
            TestContext ctx, ClipEditorView view) {
        for (var row : view.timeline().visibleRows()) {
            if (row.key().startsWith("notify:")) {
                return row;
            }
        }
        ctx.require("the notify lane row exists", false);
        throw new IllegalStateException();
    }

    /**
     * Where the first notify's marker is drawn on screen.
     *
     * <p>Computed from its time through the timeline's own {@code timeToScreenX}, because that is
     * the same arithmetic the lane draws with — not a re-derivation that could agree by luck.
     */
    private static float[] notifyPoint(TestContext ctx, ClipEditorView view) {
        var notifies = view.state().document.notifies();
        ctx.require("there is a notify to aim at", !notifies.isEmpty());
        var lanes = EsUiTest.descendantsWithIdPrefix(view.timeline(), "es_clip_lane_notify");
        ctx.require("the notify lane is on screen", !lanes.isEmpty());
        UIElement lane = lanes.get(0);
        float x = view.timeline().timeToScreenX(notifies.get(0).time());
        float y = lane.getPositionY() + lane.getSizeHeight() / 2f;
        ctx.log("notify at " + notifies.get(0).time() + "s draws at " + x + "," + y);
        return new float[]{x, y};
    }

    /**
     * Press and release at an element's centre.
     *
     * <p>Not {@code ScenarioBuilder.click}: that hit-tests the target on the release as well as the
     * press, which is exactly wrong for a button whose whole job is to put a modal dialog over
     * itself — the click works and the harness then reports the button as occluded.
     */
    private static void pressAt(TestContext ctx, String selector) {
        var bounds = ctx.el(selector).bounds();
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), 0);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), 0);
    }

    /**
     * The cached clip with the most keyframes.
     *
     * <p>Not simply the first: a single-pose clip is a perfectly valid import product, and a
     * scenario that happened to pick one would assert "scrubbing moved the pose" against an
     * animation that does not move.
     */
    @Nullable
    private static IResourcePath liveliestPath(
            com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer<?> panel) {
        IResourcePath best = null;
        int bestKeys = 0;
        for (var entry : panel.resourceProvider) {
            if (!(entry.getValue() instanceof Clip clip)) {
                continue;
            }
            int keys = 0;
            for (int i = 0; i < clip.trackCount(); i++) {
                keys += clip.track(i).keyCount();
            }
            if (keys > bestKeys) {
                bestKeys = keys;
                best = entry.getKey();
            }
        }
        return best;
    }

}
