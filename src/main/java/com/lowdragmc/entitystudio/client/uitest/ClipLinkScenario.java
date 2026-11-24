package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.controlrig.FkRig;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLink;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinks;
import com.lowdragmc.entitystudio.gui.editor.cliplink.LinkFiles;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceFiles;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowTypes;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigs;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.LinkedClipSequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

/**
 * <b>A clip edited in a sequence and written back</b> (doc 70 §13.14), through the editor as an author goes: Edit in
 * Sequence on a clip's toolbar makes the sequence (a stand-in body, a control for every bone), a key changed there and
 * the sequence saved rewrites the clip's keys with only that bone changed, and the clip's tab takes it in. The link
 * follows a rename, reopens from the clip, and is broken from the sequence's bar. A clip from an import is copied into
 * the library and the copy linked; removing the copy takes the sequence's side of the link with it.
 *
 * <p>Written into the library and taken out again: a copy of mc_man's walk, the sequences and stand-ins Edit in
 * Sequence makes, and the copy an import's clip gets.
 */
@LDLRegisterClient(
        name = "es_clip_link",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClipLinkScenario implements UIScenario {

    private static final String SOURCE = "mc_man";
    private static final String NAME = "UitestClipLink";
    private static final String RENAMED = "UitestClipLinkMoved";
    private static final String BONE = "Head";
    private static final String RIG = "es:uitest_clip_link_fk";
    private static final String CORRECTED = "Arm_R";

    private static final String CLIP = "es.clip_link.clip";
    private static final String CACHE_CLIP = "es.clip_link.cache_clip";
    private static final String SKELETON = "es.clip_link.skeleton";
    private static final String BEFORE = "es.clip_link.before";
    private static final String KEYED_AT = "es.clip_link.keyed_at";
    private static final String GUI_SCALE = "es.clip_link.gui_scale";
    /** Everything written, for the teardown: files, and prefab ids. */
    private static final String WRITTEN = "es.clip_link.written";

    private static final String STAND_INS = "es.clip_link.stand_ins";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "sequence", "clip")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("stop whatever plays", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> server.getPlayerList().getPlayers().forEach(SequencePreviews::close));
            }
        });
        s.teardown("put the gui scale back", ctx -> {
            Integer scale = ctx.get(GUI_SCALE);
            if (scale != null && !scale.equals(ctx.mc().options.guiScale().get())) {
                ctx.mc().options.guiScale().set(scale);
                ctx.mc().resizeDisplay();
            }
        });
        s.teardown("take out every file this wrote", ctx -> {
            List<File> files = ctx.get(WRITTEN, new ArrayList<>());
            for (File file : files) {
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
                EditorMeta.forget(new FilePath(file));
            }
            List<ResourceLocation> standIns = ctx.get(STAND_INS, new ArrayList<>());
            for (ResourceLocation id : standIns) {
                File file = PrefabLoader.fileFor(id);
                if (file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
            AssetLookup.invalidate();
        });
        EsUiTest.openEditorWithProject(s);
        s.step("a copy of mc_man's walk the editor can change", ctx -> {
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
            if (!walk.isFile()) {
                File[] any = animations.listFiles(file -> file.getName().endsWith(ClipFiles.EXTENSION));
                ctx.require("mc_man has clips", any != null && any.length > 0);
                walk = any[0];
            }
            String skeletonRef = PrefabBuilder.skeletonRefOf(source);
            Skeleton skeleton = ESAssets.installed(true).get(ESAssetKinds.SKELETON, skeletonRef);
            ctx.require("mc_man's skeleton has a " + BONE, skeleton != null && skeleton.indexOf(BONE) >= 0);
            ClipDocument copy = ClipDocument.fromAsset(ClipFiles.readPlayed(walk));
            copy.setPreviewSubject(PreviewSubject.source(sourceRef));
            copy.setPreviewSkeletonRef(skeletonRef);
            // a correction on the right arm, kept apart from its keys as the clip editor keeps one
            ClipDocument.AdditiveChannel corrected =
                    copy.ensureAdditiveChannel(CORRECTED, ClipDocument.AdditivePath.ROTATION);
            copy.insertKey(corrected, 0f, new float[] {20f, 0f, 0f});
            copy.insertKey(corrected, copy.duration(), new float[] {20f, 0f, 0f});
            File file = new File(ClipFiles.defaultSaveDir(), NAME + ClipFiles.EXTENSION);
            written(ctx, file);
            ctx.require("written", ClipFiles.write(file, copy));
            AssetLookup.invalidate();
            ctx.put(CLIP, new FilePath(file));
            ctx.put(CACHE_CLIP, new FilePath(walk));
            ctx.put(SKELETON, skeleton);
            // as the game plays it: the correction in the keys
            ctx.put(BEFORE, ClipFiles.readPlayed(file));
        });
        s.check("the copy keeps its correction apart from its keys", ctx -> {
            CompoundTag segment = LinkFiles.editorSegment(((FilePath) clipPath(ctx)).file);
            return segment != null && !segment.getList("additive", 10).isEmpty();
        });
        s.step(
                "open it",
                ctx -> EsUiTest.openByRef(
                        ctx, ClipResource.INSTANCE, clipPath(ctx).getPathWithType()));
        s.timeoutMs(20_000).waitUntil("its tab, the model posed", ctx -> {
            ClipEditorView view = clipView(ctx, clipPath(ctx));
            return view != null && view.preview().skeleton() != null;
        });
        s.check(
                "not linked yet: no line under the toolbar",
                ctx -> !clipView(ctx, clipPath(ctx)).linkBar().shownForTests());

        // ---- Edit in Sequence ▸ Edit Bone by Bone
        openMenu(s, "open Edit in Sequence");
        s.step("the mouse on the menu's first entry", ClipLinkScenario::hoverFirstEntry);
        s.settleMs(600).screenshot("es_clip_link_menu");
        EsUiTest.hoverMenuBranch(s, "the rig assets", "Edit With a Rig Asset");
        s.settleMs(300).screenshot("es_clip_link_menu_rigs");
        EsUiTest.clickMenuLeaf(s, "Edit Bone by Bone", "Edit Bone by Bone (FK)");
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ a sequence tab opens",
                        ctx -> ctx.exists("#es_sequence_view")
                                && sequenceView(ctx).assetPath() != null);
        s.step("note what was made", ctx -> {
            IResourcePath sequence = sequenceView(ctx).assetPath();
            written(ctx, ((FilePath) sequence).file);
            standIn(ctx, sequenceView(ctx));
        });
        s.check("⭐ the clip and the sequence name each other, in both files", ctx -> {
            IResourcePath clip = clipPath(ctx);
            IResourcePath sequence = sequenceView(ctx).assetPath();
            ClipLink.OnClip onClip = ClipLink.OnClip.read(LinkFiles.editorSegment(((FilePath) clip).file));
            ClipLink.OnSequence onSequence =
                    ClipLink.OnSequence.read(LinkFiles.editorSegment(((FilePath) sequence).file));
            ctx.log("clip names " + onClip + ", sequence names " + onSequence);
            return onClip != null
                    && onSequence != null
                    && ClipLink.holds(clip.getPathWithType(), onClip, sequence.getPathWithType(), onSequence)
                    && ClipLinks.ofClip(clip).linked()
                    && ClipLinks.ofSequence(sequence).linked();
        });
        s.check("⭐ its body is a stand-in of only a model and a skeleton, holding the clip still", ctx -> {
            SequenceDocument.Slot body = sequenceView(ctx).state().document.slot(LinkedClipSequence.ROLE);
            ESObject template = new PrefabLoader.Cache().template(ResourceLocation.parse(body.prefab));
            List<ESComponent> components = new ArrayList<>();
            template.forEachInSubtree(object -> components.addAll(object.components()));
            List<PoseSourceComponent> poses = new ArrayList<>();
            boolean onlyModel = true;
            for (ESComponent component : components) {
                if (component instanceof PoseSourceComponent pose) {
                    poses.add(pose);
                } else if (!(component instanceof BoundedRenderer)) {
                    ctx.log("the stand-in has a " + component.getClass().getSimpleName());
                    onlyModel = false;
                }
            }
            boolean renderers = components.stream().anyMatch(c -> c instanceof BoundedRenderer);
            return onlyModel
                    && renderers
                    && poses.size() == 1
                    && poses.getFirst() instanceof AnimationComponent clip
                    && clip.clipName().equals(clipPath(ctx).getPathWithType())
                    && clip.playRate() == 0f;
        });
        s.check("⭐ one Control Rig track on it, with a control for every bone", ctx -> {
            SequenceDocument.Row rig = rigRow(ctx);
            long controls = rig.children.stream()
                    .filter(row -> row.type != SequenceRowTypes.RIG_WEIGHT)
                    .count();
            ctx.log(controls + " controls for " + skeleton(ctx).jointCount() + " bones");
            return controls == skeleton(ctx).jointCount() && controlRow(ctx, BONE) != null;
        });
        s.check("its preview is on", ctx -> sequenceView(ctx).preview().isOn());
        s.timeoutMs(20_000).waitUntil("⭐ the stand-in shows in the level", ctx -> {
            SequencePlayer shown = shown(ctx);
            return shown != null && shown.entity(LinkedClipSequence.ROLE) != null;
        });
        s.check("⭐ its bar says it is linked and what saving does", ctx -> {
            String said = EsUiTest.textOf(ctx.el("#es_sequence_link_text").element());
            ctx.log("bar: " + said + " / " + sequenceView(ctx).linkBar().saidForTests());
            String made = sequenceView(ctx).linkBar().saidForTests();
            return sequenceView(ctx).linkBar().shownForTests()
                    && said.contains(NAME)
                    && said.contains("written back on save")
                    && made.contains("Made from the clip")
                    && made.contains("The clip's corrections are in these keys");
        });
        s.check("its Control Rig track is not marked: it is what is written back", ctx -> notWrittenMarks(ctx) == 0);
        s.step("the mouse out of the way", ClipLinkScenario::parkMouse);
        s.settleMs(500).screenshot("es_clip_link_sequence_bar");
        s.step("an event track on the body, first among its tracks", ctx -> {
            SequenceEditorView view = sequenceView(ctx);
            SequenceDocument document = view.state().document;
            view.edit("es.sequence.edit.add_track", () -> {
                SequenceDocument.Row events = SequenceRowTypes.create(SequenceRowTypes.EVENT);
                document.addRow(document.slot(LinkedClipSequence.ROLE), events);
                document.moveRow(events, 0);
            });
        });
        s.timeoutMs(5_000)
                .waitUntil("⭐ it is marked as not written back to the clip", ctx -> notWrittenMarks(ctx) == 1);
        s.step("the mouse on the mark", ctx -> {
            UIElement mark = findMark(sequenceView(ctx));
            ctx.input()
                    .moveTo(
                            mark.getPositionX() + mark.getSizeWidth() / 2f,
                            mark.getPositionY() + mark.getSizeHeight() / 2f);
        });
        s.settleMs(800).screenshot("es_clip_link_not_written");
        s.step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo());
        s.timeoutMs(5_000)
                .waitUntil(
                        "gone with it",
                        ctx -> notWrittenMarks(ctx) == 0
                                && sequenceView(ctx)
                                                .state()
                                                .document
                                                .slot(LinkedClipSequence.ROLE)
                                                .rows
                                                .size()
                                        == 1);

        // ---- a key changed and the sequence saved
        s.step("turn the head 30° about X at the key nearest half a second", ctx -> {
            SequenceEditorView view = sequenceView(ctx);
            SequenceDocument.Row head = controlRow(ctx, BONE);
            SequenceDocument.Point nearest = head.points.getFirst();
            for (SequenceDocument.Point point : head.points) {
                if (Math.abs(point.time - 0.5f) < Math.abs(nearest.time - 0.5f)) {
                    nearest = point;
                }
            }
            SequenceDocument.Point key = nearest;
            float was = key.number(SequenceRowTypes.rigChannel(3));
            ctx.put(KEYED_AT, key.time);
            view.edit("es.sequence.edit.setting", () -> {
                key.values.put(SequenceRowTypes.rigChannel(3), was + 30f);
                view.state().document.touch();
            });
            ctx.log("keyed " + BONE + " at " + key.time + " from " + was + " to " + (was + 30f));
        });
        s.check("the sequence has unsaved changes", ctx -> sequenceView(ctx).isDirty());
        EsUiTest.clickPoint(s, "Save", EsUiTest.at("#es_sequence_save"));
        s.timeoutMs(10_000).waitUntil("⭐ written back: the head turned there, every other bone as it was", ctx -> {
            if (sequenceView(ctx).isDirty()) {
                return false;
            }
            Clip after = ClipFiles.readPlayed(((FilePath) clipPath(ctx)).file);
            Skeleton skeleton = skeleton(ctx);
            float at = ctx.get(KEYED_AT);
            float[] head = new float[1];
            float worstOther = worstOtherBone(ctx.get(BEFORE), after, skeleton, at, head);
            ctx.log("head turned " + head[0] + "°, every other bone within " + worstOther + "° / blocks");
            return head[0] > 20f && worstOther < 0.01f;
        });
        s.check("⭐ the sequence's bar says what was written", ctx -> {
            String said = sequenceView(ctx).linkBar().saidForTests();
            ctx.log("said: " + said);
            return said.contains("Written back into " + NAME)
                    && said.contains("Its corrections are now part of its keys");
        });
        s.check("⭐ the correction is in the keys now and kept apart no more", ctx -> {
            CompoundTag segment = LinkFiles.editorSegment(((FilePath) clipPath(ctx)).file);
            ctx.log("written clip's segment: " + segment);
            return segment != null
                    && segment.getList("additive", 10).isEmpty()
                    && !segment.contains("source")
                    && segment.contains(ClipLink.ON_CLIP)
                    && !segment.getString("previewSkeleton").isEmpty();
        });
        s.check("⭐ the clip's tab took it in and has nothing unsaved", ctx -> {
            ClipEditorView view = clipView(ctx, clipPath(ctx));
            Clip file = ClipFiles.readPlayed(((FilePath) clipPath(ctx)).file);
            float[] head = new float[1];
            float off = worstOtherBone(file, view.state().document.toAsset(), skeleton(ctx), ctx.get(KEYED_AT), head);
            ctx.log("tab against file: head " + head[0] + ", others " + off);
            return !view.isDirty() && head[0] < 0.01f && off < 0.01f;
        });
        s.check("still linked after the write", ctx -> ClipLinks.ofClip(clipPath(ctx))
                .linked());

        // ---- the clip's own bar, and both bars narrow
        s.step("the clip's tab in front", ctx -> EsUiTest.bringToFront(clipView(ctx, clipPath(ctx))));
        s.settleMs(400).check("⭐ the clip's bar says saving that sequence overwrites its keys", ctx -> {
            ClipEditorView view = clipView(ctx, clipPath(ctx));
            String said = EsUiTest.textOf(
                    EsUiTest.descendantsWithIdPrefix(view, "es_clip_link_text").getFirst());
            ctx.log("clip bar: " + said);
            return view.linkBar().shownForTests() && said.contains("saving that sequence overwrites");
        });
        s.step("the mouse out of the way", ClipLinkScenario::parkMouse);
        s.settleMs(300).screenshot("es_clip_link_clip_bar");
        s.step("a narrow window", ctx -> {
            ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
            ctx.mc().options.guiScale().set(4);
            ctx.mc().resizeDisplay();
        });
        s.step("the mouse out of the way", ClipLinkScenario::parkMouse);
        s.settleMs(800).screenshot("es_clip_link_clip_bar_narrow");
        openMenu(s, "open Edit in Sequence, narrow");
        s.step("the mouse on the menu's first entry", ClipLinkScenario::hoverFirstEntry);
        s.settleMs(600).screenshot("es_clip_link_menu_narrow");
        EsUiTest.clickPoint(s, "close the menu: a click on the bar's words", ctx -> {
            UIElement text = EsUiTest.descendantsWithIdPrefix(clipView(ctx, clipPath(ctx)), "es_clip_link_text")
                    .getFirst();
            return new float[] {text.getPositionX() + 4, text.getPositionY() + text.getSizeHeight() / 2f};
        });
        s.waitUntil(
                "the menu closed",
                ctx -> ctx.query().select(".__menu_leaf-node__").list().isEmpty());
        s.step("the sequence's tab in front", ctx -> {
            EsUiTest.bringToFront(sequenceView(ctx));
            parkMouse(ctx);
        });
        s.settleMs(600).screenshot("es_clip_link_sequence_bar_narrow");
        s.step("the window as it was", ctx -> {
            ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
            ctx.mc().resizeDisplay();
        });
        s.settleMs(500);

        // ---- renamed, followed
        s.step("rename the clip", ctx -> {
            IResourcePath renamed = clipContainer(ctx).renameResourceTo(clipPath(ctx), RENAMED);
            ctx.require("renamed", renamed != null && !renamed.equals(clipPath(ctx)));
            written(ctx, ((FilePath) renamed).file);
            ctx.put(CLIP, renamed);
        });
        s.check("⭐ the sequence names the clip where it went, and the clip kept its link and preview", ctx -> {
            IResourcePath clip = clipPath(ctx);
            CompoundTag segment = LinkFiles.editorSegment(((FilePath) clip).file);
            ctx.log("renamed clip's segment: " + segment);
            return ClipLinks.ofSequence(sequenceView(ctx).assetPath()).linked()
                    && clip.equals(
                            ClipLinks.ofSequence(sequenceView(ctx).assetPath()).partner())
                    && segment != null
                    && !segment.getString("previewSkeleton").isEmpty()
                    && clipView(ctx, clip) != null;
        });
        s.step("rename it back", ctx -> {
            IResourcePath back = clipContainer(ctx).renameResourceTo(clipPath(ctx), NAME);
            ctx.require("renamed back", back != null);
            ctx.put(CLIP, back);
        });
        s.check("linked under its first name again", ctx -> ClipLinks.ofClip(clipPath(ctx))
                .linked());

        // ---- link settings: written back only when asked
        openMenu(s, "open Edit in Sequence for the link's settings");
        EsUiTest.clickMenuLeaf(s, "Link Settings", "Link Settings...");
        s.timeoutMs(5_000).waitUntil("the settings dialog", ctx -> ctx.exists("#es_clip_link_settings"));
        s.step("the mouse out of the way", ClipLinkScenario::parkMouse);
        s.settleMs(400).screenshot("es_clip_link_settings");
        EsUiTest.clickPoint(s, "Write Back on Save off", ctx -> {
            var toggle = ctx.el("#es_clip_link_settings_on_save")
                    .as(com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator.class)
                    .toggle
                    .toggleButton;
            return new float[] {
                toggle.getPositionX() + toggle.getSizeWidth() / 2f, toggle.getPositionY() + toggle.getSizeHeight() / 2f
            };
        });
        EsUiTest.clickPoint(s, "Save the settings", EsUiTest.at("#es_clip_link_settings_save"));
        s.timeoutMs(5_000).waitUntil("⭐ the sequence keeps it, and both bars say so", ctx -> {
            ClipLink.OnSequence link = ClipLinks.onSequence(sequenceView(ctx).assetPath());
            ClipLink.OnSequence inFile = ClipLink.OnSequence.read(
                    LinkFiles.editorSegment(((FilePath) sequenceView(ctx).assetPath()).file));
            String sequenceBar =
                    EsUiTest.textOf(ctx.el("#es_sequence_link_text").element());
            String clipBar =
                    EsUiTest.textOf(EsUiTest.descendantsWithIdPrefix(clipView(ctx, clipPath(ctx)), "es_clip_link_text")
                            .getFirst());
            ctx.log("sequence bar: " + sequenceBar + " / clip bar: " + clipBar);
            return !ctx.exists("#es_clip_link_settings")
                    && link != null
                    && !link.settings().writeOnSave()
                    && inFile != null
                    && !inFile.settings().writeOnSave()
                    && sequenceBar.contains("only with Write Back Now")
                    && clipBar.contains("when Write Back Now is pressed");
        });
        s.step("written back on save again", ctx -> {
            IResourcePath sequence = sequenceView(ctx).assetPath();
            ClipLinks.changeSettings(
                    sequence, ClipLinks.onSequence(sequence).settings().withWriteOnSave(true));
        });

        // ---- closed and opened again from the clip
        s.step("close the sequence's tab", ctx -> {
            sequenceView(ctx).preview().setOn(false);
            sequenceView(ctx).removeSelf();
        });
        s.waitUntil("gone", ctx -> !ctx.exists("#es_sequence_view"));
        openMenu(s, "open Edit in Sequence again");
        EsUiTest.clickMenuLeaf(s, "Open Linked Sequence", "Open Linked Sequence");
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ the linked sequence opens again",
                        ctx -> ctx.exists("#es_sequence_view")
                                && sequenceView(ctx).state().document.clipLink() != null
                                && ClipLinks.ofSequence(sequenceView(ctx).assetPath())
                                        .linked());

        // ---- unlinked from the sequence's bar
        s.settleMs(300);
        EsUiTest.clickPoint(s, "Unlink in the sequence's bar", EsUiTest.at("#es_sequence_link_unlink"));
        s.timeoutMs(5_000).waitUntil("⭐ both sides are clear, in both files, and nothing else changed", ctx -> {
            File clip = ((FilePath) clipPath(ctx)).file;
            File sequence = ((FilePath) sequenceView(ctx).assetPath()).file;
            CompoundTag clipSegment = LinkFiles.editorSegment(clip);
            CompoundTag sequenceSegment = LinkFiles.editorSegment(sequence);
            return clipSegment != null
                    && !clipSegment.contains(ClipLink.ON_CLIP)
                    && sequenceSegment != null
                    && !sequenceSegment.contains(ClipLink.ON_SEQUENCE)
                    && sequenceView(ctx).state().document.clipLink() == null
                    && clipView(ctx, clipPath(ctx)).state().document.sequenceLink() == null
                    && SequenceFiles.read(sequence) != null
                    && SequenceFiles.read(sequence)
                                    .sequence()
                                    .binding(com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding.idOf(
                                            LinkedClipSequence.ROLE))
                            != null;
        });
        s.waitUntil(
                "and the bars are gone",
                ctx -> !sequenceView(ctx).linkBar().shownForTests()
                        && !clipView(ctx, clipPath(ctx)).linkBar().shownForTests());
        s.step("close both tabs", ctx -> {
            sequenceView(ctx).preview().setOn(false);
            sequenceView(ctx).removeSelf();
            clipView(ctx, clipPath(ctx)).removeSelf();
        });

        // ---- a clip from an import: copied, the copy linked
        s.step(
                "open mc_man's walk itself, an import's",
                ctx -> EsUiTest.openByRef(
                        ctx,
                        ClipResource.INSTANCE,
                        ctx.<IResourcePath>get(CACHE_CLIP).getPathWithType()));
        s.timeoutMs(20_000).waitUntil("its tab, the model posed, read-only", ctx -> {
            ClipEditorView view = clipView(ctx, ctx.get(CACHE_CLIP));
            return view != null && view.preview().skeleton() != null && !view.state().writable;
        });
        openMenuOf(s, "open Edit in Sequence on the import's clip", CACHE_CLIP);
        EsUiTest.clickMenuLeaf(s, "Edit Bone by Bone, the import's clip", "Edit Bone by Bone (FK)");
        s.timeoutMs(20_000)
                .waitUntil(
                        "a sequence tab opens",
                        ctx -> ctx.exists("#es_sequence_view")
                                && sequenceView(ctx).assetPath() != null
                                && sequenceView(ctx).state().document.clipLink() != null);
        s.step("note what was made", ctx -> {
            SequenceEditorView view = sequenceView(ctx);
            written(ctx, ((FilePath) view.assetPath()).file);
            IResourcePath copy =
                    IResourcePath.parse(view.state().document.clipLink().clip());
            written(ctx, ((FilePath) copy).file);
            ctx.put(CLIP, copy);
            standIn(ctx, view);
        });
        s.check("⭐ a copy in the library is linked, and the import's file is left as it was", ctx -> {
            IResourcePath copy = clipPath(ctx);
            File imported = ctx.<FilePath>get(CACHE_CLIP).file;
            CompoundTag importedSegment = LinkFiles.editorSegment(imported);
            String said = sequenceView(ctx).linkBar().saidForTests();
            ctx.log("copy " + copy.getPathWithType() + "; said: " + said);
            return ClipProviderContainer.isWritable(copy)
                    && !ClipFiles.isInsideCache(((FilePath) copy).file)
                    && ClipLinks.ofClip(copy).linked()
                    && (importedSegment == null || !importedSegment.contains(ClipLink.ON_CLIP))
                    && said.contains("comes from an import");
        });
        s.step("remove the copy from the library", ctx -> clipContainer(ctx).removeResource(clipPath(ctx), false));
        s.timeoutMs(5_000).waitUntil("⭐ the sequence's side of the link went with it", ctx -> {
            File sequence = ((FilePath) sequenceView(ctx).assetPath()).file;
            CompoundTag segment = LinkFiles.editorSegment(sequence);
            return !((FilePath) clipPath(ctx)).file.exists()
                    && segment != null
                    && !segment.contains(ClipLink.ON_SEQUENCE)
                    && sequenceView(ctx).state().document.clipLink() == null;
        });
        s.step("close the tabs", ctx -> {
            sequenceView(ctx).preview().setOn(false);
            sequenceView(ctx).removeSelf();
            ClipEditorView imported = clipView(ctx, ctx.get(CACHE_CLIP));
            if (imported != null) {
                imported.removeSelf();
            }
        });

        // ---- through a rig asset: a rig of a control a bone, registered from Java for mc_man's skeleton
        s.teardown("take the rig out", ctx -> ControlRigs.unregister(RIG));
        s.step("register a rig for mc_man, and open the walk copy again", ctx -> {
            ControlRigs.register(RIG, FkRig.definition(skeleton(ctx)));
            IResourcePath walk = new FilePath(new File(ClipFiles.defaultSaveDir(), NAME + ClipFiles.EXTENSION));
            ctx.put(CLIP, walk);
            ctx.put(BEFORE, ClipFiles.readPlayed(((FilePath) walk).file));
            EsUiTest.openByRef(ctx, ClipResource.INSTANCE, walk.getPathWithType());
        });
        s.timeoutMs(20_000).waitUntil("its tab, the model posed", ctx -> {
            ClipEditorView view = clipView(ctx, clipPath(ctx));
            return view != null && view.preview().skeleton() != null;
        });
        openMenu(s, "open Edit in Sequence for a rig");
        EsUiTest.hoverMenuBranch(s, "the rig assets, the new one among them", "Edit With a Rig Asset");
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "the rig", RIG.substring(RIG.indexOf(':') + 1));
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ a sequence keyed into the rig",
                        ctx -> ctx.exists("#es_sequence_view")
                                && sequenceView(ctx).state().document.clipLink() != null
                                && !sequenceView(ctx)
                                        .state()
                                        .document
                                        .clipLink()
                                        .rig()
                                        .isEmpty());
        s.step("note what was made", ctx -> {
            written(ctx, ((FilePath) sequenceView(ctx).assetPath()).file);
            standIn(ctx, sequenceView(ctx));
        });
        s.check("⭐ the clip one control a bone under the rig, and the rig's check said in the bar", ctx -> {
            long rigs = sequenceView(ctx).state().document.slot(LinkedClipSequence.ROLE).rows.stream()
                    .filter(row -> row.type == SequenceRowTypes.CONTROL_RIG)
                    .count();
            String said = sequenceView(ctx).linkBar().saidForTests();
            ctx.log(rigs + " Control Rig tracks; said: " + said);
            return rigs == 2 && said.contains("The rig gives the clip back within");
        });
        s.step("the mouse out of the way", ClipLinkScenario::parkMouse);
        s.settleMs(500).screenshot("es_clip_link_rig_check");
        EsUiTest.clickPoint(s, "Write Back Now", EsUiTest.at("#es_sequence_link_write"));
        s.timeoutMs(10_000).waitUntil("⭐ written back through the rig, unedited: the clip as it was", ctx -> {
            String said = sequenceView(ctx).linkBar().saidForTests();
            if (!said.contains("Written back into " + NAME)) {
                return false;
            }
            Clip after = ClipFiles.readPlayed(((FilePath) clipPath(ctx)).file);
            float off = worstBone(ctx.get(BEFORE), after, skeleton(ctx));
            ctx.log("through the rig, every bone within " + off + "° / blocks");
            return off < 0.01f;
        });
        s.step("close the tabs", ctx -> {
            sequenceView(ctx).preview().setOn(false);
            sequenceView(ctx).removeSelf();
            clipView(ctx, clipPath(ctx)).removeSelf();
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ------------------------------------------------------------------------------------------- helpers

    /** How many track headers in the sequence's timeline carry the not-written-back mark. */
    private static int notWrittenMarks(TestContext ctx) {
        int[] count = {0};
        countMarks(sequenceView(ctx), count);
        return count[0];
    }

    @Nullable
    private static UIElement findMark(UIElement element) {
        String id = element.getId();
        if (id != null && id.endsWith("_not_written")) {
            return element;
        }
        for (UIElement child : element.getChildren()) {
            UIElement found = findMark(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** On the open menu's first entry, for its tooltip to show. */
    private static void hoverFirstEntry(TestContext ctx) {
        UIElement first =
                ctx.query().select(".__menu_leaf-node__").list().getFirst().element();
        ctx.input()
                .moveTo(
                        first.getPositionX() + first.getSizeWidth() / 2f,
                        first.getPositionY() + first.getSizeHeight() / 2f);
    }

    /** Over the library panel's empty floor: no tooltip in a screenshot. */
    private static void parkMouse(TestContext ctx) {
        var window = ctx.mc().getWindow();
        ctx.input().moveTo(window.getGuiScaledWidth() * 0.6f, window.getGuiScaledHeight() * 0.97f);
    }

    private static void countMarks(UIElement element, int[] count) {
        String id = element.getId();
        if (id != null && id.endsWith("_not_written")) {
            count[0]++;
        }
        for (UIElement child : element.getChildren()) {
            countMarks(child, count);
        }
    }

    private static void written(TestContext ctx, File file) {
        List<File> files = ctx.get(WRITTEN, new ArrayList<>());
        files.add(file);
        ctx.put(WRITTEN, files);
    }

    private static void standIn(TestContext ctx, SequenceEditorView view) {
        SequenceDocument.Slot body = view.state().document.slot(LinkedClipSequence.ROLE);
        List<ResourceLocation> standIns = ctx.get(STAND_INS, new ArrayList<>());
        standIns.add(ResourceLocation.parse(body.prefab));
        ctx.put(STAND_INS, standIns);
    }

    private static IResourcePath clipPath(TestContext ctx) {
        return ctx.get(CLIP);
    }

    private static Skeleton skeleton(TestContext ctx) {
        return ctx.get(SKELETON);
    }

    @Nullable
    private static ClipEditorView clipView(TestContext ctx, IResourcePath path) {
        return ClipProviderContainer.openView(path);
    }

    private static SequenceEditorView sequenceView(TestContext ctx) {
        return ctx.el("#es_sequence_view").as(SequenceEditorView.class);
    }

    @SuppressWarnings("unchecked")
    private static ResourceProviderContainer<Clip> clipContainer(TestContext ctx) {
        IResourceProvider<Clip> provider = EsUiTest.fileProvider(ClipResource.INSTANCE);
        ResourceProviderContainer<Clip> container = ClipResource.INSTANCE.createResourceProviderContainer(provider);
        container.setEditor(EsUiTest.editor(ctx));
        return container;
    }

    /** The menu button of the tab open on the clip being worked on, pressed. */
    private static void openMenu(ScenarioBuilder s, String label) {
        openMenuOf(s, label, CLIP);
    }

    private static void openMenuOf(ScenarioBuilder s, String label, String clipKey) {
        s.step(label + ": the clip's tab in front", ctx -> EsUiTest.bringToFront(clipView(ctx, ctx.get(clipKey))));
        s.settleMs(200);
        EsUiTest.clickPoint(s, label, ctx -> {
            ClipEditorView view = clipView(ctx, ctx.get(clipKey));
            UIElement button =
                    EsUiTest.descendantsWithIdPrefix(view, "es_clip_link_menu").getFirst();
            return new float[] {
                button.getPositionX() + button.getSizeWidth() / 2f, button.getPositionY() + button.getSizeHeight() / 2f
            };
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        label + ": open",
                        ctx -> !ctx.query().select(".__menu_leaf-node__").list().isEmpty());
    }

    private static SequenceDocument.Row rigRow(TestContext ctx) {
        for (SequenceDocument.Row row : sequenceView(ctx).state().document.slot(LinkedClipSequence.ROLE).rows) {
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                return row;
            }
        }
        throw new IllegalStateException("no Control Rig row");
    }

    @Nullable
    private static SequenceDocument.Row controlRow(TestContext ctx, String control) {
        for (SequenceDocument.Row row : rigRow(ctx).children) {
            if (row.label.equals(control)) {
                return row;
            }
        }
        return null;
    }

    @Nullable
    private static SequencePlayer shown(TestContext ctx) {
        if (ctx.mc().level == null) {
            return null;
        }
        SequencePlayer shown = Sequences.byId(ctx.mc().level, SequencePreviews.showing());
        return shown == null || shown.isFinished() ? null : shown;
    }

    /**
     * How far apart two clips are at every frame of 30 a second: the most any bone but {@link #BONE} is turned (degrees)
     * or moved (blocks) from the one to the other; {@code head[0]} the most {@link #BONE} is turned at {@code at}.
     */
    private static float worstOtherBone(Clip a, Clip b, Skeleton skeleton, float at, float[] head) {
        return worst(a, b, skeleton, skeleton.indexOf(BONE), at, head);
    }

    /** The most any bone is turned or moved from the one clip to the other, at any frame. */
    private static float worstBone(Clip a, Clip b, Skeleton skeleton) {
        return worst(a, b, skeleton, -1, 0f, new float[1]);
    }

    private static float worst(Clip a, Clip b, Skeleton skeleton, int bone, float at, float[] head) {
        LocalPose pa = new LocalPose(skeleton.jointCount());
        LocalPose pb = new LocalPose(skeleton.jointCount());
        ClipBinding ba = ClipBinding.bind(a, skeleton);
        ClipBinding bb = ClipBinding.bind(b, skeleton);
        SampleCursors ca = new SampleCursors(a);
        SampleCursors cb = new SampleCursors(b);
        float worst = 0f;
        int frames = ClipFrames.count(a.duration(), 30f);
        for (int frame = 0; frame < frames; frame++) {
            float time = ClipFrames.time(frame, a.duration(), 30f);
            ClipFrames.authoredPose(a, ba, ca, skeleton, time, pa);
            ClipFrames.authoredPose(b, bb, cb, skeleton, time, pb);
            for (int joint = 0; joint < skeleton.jointCount(); joint++) {
                float turn = degrees(pa, pb, joint);
                if (joint == bone) {
                    if (Math.abs(time - at) < 1e-3f) {
                        head[0] = turn;
                    }
                    continue;
                }
                float moved = (float) Math.sqrt(sq(pa.tx(joint) - pb.tx(joint))
                        + sq(pa.ty(joint) - pb.ty(joint))
                        + sq(pa.tz(joint) - pb.tz(joint)));
                worst = Math.max(worst, Math.max(turn, moved));
            }
        }
        return worst;
    }

    /**
     * The turn from one to the other, from the sine of the half angle in doubles: {@code acos} of a float dot product
     * cannot say less than about 0.04°, which is the step of a float just under 1.
     */
    private static float degrees(LocalPose a, LocalPose b, int joint) {
        Quaterniond qa = new Quaterniond(a.rx(joint), a.ry(joint), a.rz(joint), a.rw(joint)).normalize();
        Quaterniond qb = new Quaterniond(b.rx(joint), b.ry(joint), b.rz(joint), b.rw(joint)).normalize();
        Quaterniond difference = qa.conjugate().mul(qb);
        double sine =
                Math.sqrt(difference.x * difference.x + difference.y * difference.y + difference.z * difference.z);
        return (float) Math.toDegrees(2 * Math.atan2(sine, Math.abs(difference.w)));
    }

    private static float sq(float value) {
        return value * value;
    }
}
