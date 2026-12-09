package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipFrames;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigBake;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceFiles;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceProviderContainer;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.LinkedClipSequence;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceClipBake;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Editing a clip in a sequence, the editor's half (doc 70 §13.14): making the link from a clip (a sequence with a body
 * standing in for the clip's character and the clip keyed into a rig over it), keeping both sides of it in step through
 * renames and removals, breaking and mending it, and writing the sequence back into the clip when it is saved.
 *
 * <p>Each side of a link lives in its file's editor segment ({@link ClipLink}) and, while the file is open, in its tab's
 * document as well; every change here writes both, so a tab saving later saves the link it was given. The rest of an
 * open document is left alone: a tab's own edits are never saved for it, and never lost.
 *
 * @implNote Unreal's Edit in Sequencer on an Anim Sequence: {@code FControlRigEditorModule::BakeToControlRig},
 *     {@code UnLinkLevelSequence}, {@code ModifyLevelSequenceLinkSettings} (ControlRigEditorModule.cpp:1259-1617) and
 *     the write-back on save, {@code FCommonAnimationTrackEditor::OnSequencerSaved} (CommonAnimationTrackEditor.cpp:
 *     1735-1859). Unreal makes a new sequence each time it is asked; here a clip already linked offers its sequence
 *     first. Unreal writes into an animation open with edits of its own; here that is refused until the clip is saved.
 */
public final class ClipLinks {

    private ClipLinks() {}

    // ------------------------------------------------------------------------------------------- the two sides

    /** The link a clip keeps: its open tab's, else its file's. */
    @Nullable
    public static ClipLink.OnClip onClip(IResourcePath clip) {
        ClipEditorView open = ClipProviderContainer.openView(clip);
        if (open != null) {
            return open.state().document.sequenceLink();
        }
        return clip instanceof FilePath file ? ClipLink.OnClip.read(segment(file.file)) : null;
    }

    /** The link a sequence keeps: its open tab's, else its file's. */
    @Nullable
    public static ClipLink.OnSequence onSequence(IResourcePath sequence) {
        SequenceEditorView open = SequenceProviderContainer.openView(sequence);
        if (open != null) {
            return open.state().document.clipLink();
        }
        return sequence instanceof FilePath file ? ClipLink.OnSequence.read(segment(file.file)) : null;
    }

    /** A file's editor segment, read again only when the file has changed: a link's bar asks every second. */
    private static final Map<File, Segment> SEGMENTS = new HashMap<>();

    private record Segment(long modified, long length, @Nullable CompoundTag tag) {}

    @Nullable
    private static CompoundTag segment(File file) {
        long modified = AssetFiles.lastModified(file);
        long length = AssetFiles.length(file);
        Segment known = SEGMENTS.get(file);
        if (known != null && known.modified == modified && known.length == length) {
            return known.tag;
        }
        CompoundTag tag = LinkFiles.editorSegment(file);
        if (SEGMENTS.size() > 64) {
            SEGMENTS.clear();
        }
        SEGMENTS.put(file, new Segment(modified, length, tag));
        return tag;
    }

    /** Gives a clip its side of a link (none takes it off): its file, and its tab's document if it is open. */
    static boolean setOnClip(IResourcePath clip, @Nullable ClipLink.OnClip link) {
        ClipEditorView open = ClipProviderContainer.openView(clip);
        if (open != null) {
            open.state().document.setSequenceLink(link);
        }
        boolean written = clip instanceof FilePath file
                && ClipProviderContainer.isWritable(clip)
                && LinkFiles.changeEditorSegment(file.file, editor -> ClipLink.OnClip.write(editor, link));
        if (open != null) {
            open.linkBar().refresh();
        }
        return written;
    }

    /** Gives a sequence its side of a link (none takes it off): its file, and its tab's document if it is open. */
    static boolean setOnSequence(IResourcePath sequence, @Nullable ClipLink.OnSequence link) {
        SequenceEditorView open = SequenceProviderContainer.openView(sequence);
        if (open != null) {
            open.state().document.setClipLink(link);
        }
        boolean written = sequence instanceof FilePath file
                && LinkFiles.changeEditorSegment(file.file, editor -> ClipLink.OnSequence.write(editor, link));
        if (open != null) {
            open.linkBar().refresh();
        }
        return written;
    }

    // ------------------------------------------------------------------------------------------- how a side stands

    /**
     * A link as one side sees it.
     *
     * @param partner the file this side names; null for none
     * @param other   for {@link ClipLink.State#ELSEWHERE}, what the partner names instead; null for nothing
     */
    public record Status(ClipLink.State state, @Nullable IResourcePath partner, @Nullable IResourcePath other) {

        static final Status NONE = new Status(ClipLink.State.NONE, null, null);

        public boolean linked() {
            return state == ClipLink.State.LINKED;
        }
    }

    public static Status ofClip(IResourcePath clip) {
        ClipLink.OnClip link = onClip(clip);
        if (link == null) {
            return Status.NONE;
        }
        IResourcePath sequence = IResourcePath.parse(link.sequence());
        if (sequence == null || !exists(sequence)) {
            IResourcePath moved = followMovedSequence(clip, link);
            if (moved == null) {
                return new Status(ClipLink.State.MISSING, sequence, null);
            }
            sequence = moved;
            link = onClip(clip);
        }
        ClipLink.OnSequence back = onSequence(sequence);
        if (ClipLink.holds(clip.getPathWithType(), link, sequence.getPathWithType(), back)) {
            return new Status(ClipLink.State.LINKED, sequence, null);
        }
        return new Status(ClipLink.State.ELSEWHERE, sequence, back == null ? null : IResourcePath.parse(back.clip()));
    }

    public static Status ofSequence(IResourcePath sequence) {
        ClipLink.OnSequence link = onSequence(sequence);
        if (link == null) {
            return Status.NONE;
        }
        IResourcePath clip = IResourcePath.parse(link.clip());
        if (clip == null || !exists(clip)) {
            IResourcePath moved = followMovedClip(sequence, link);
            if (moved == null) {
                return new Status(ClipLink.State.MISSING, clip, null);
            }
            clip = moved;
            link = onSequence(sequence);
        }
        ClipLink.OnClip back = onClip(clip);
        if (ClipLink.holds(clip.getPathWithType(), back, sequence.getPathWithType(), link)) {
            return new Status(ClipLink.State.LINKED, clip, null);
        }
        return new Status(ClipLink.State.ELSEWHERE, clip, back == null ? null : IResourcePath.parse(back.sequence()));
    }

    private static boolean exists(IResourcePath path) {
        return path instanceof FilePath file && AssetFiles.isFile(file.file);
    }

    // The folder a clip and its sequence are in can be moved or renamed in the library, which tells neither file: each
    // then names the other where it was. Each also keeps the way to the other from its own folder, and where that finds
    // the other, naming this one back the same way, the two are still linked and are made to name each other again.

    /** See above: the sequence a clip names, found from the clip; null where it is not. */
    @Nullable
    private static IResourcePath followMovedSequence(IResourcePath clip, ClipLink.OnClip link) {
        File clipFile = clip instanceof FilePath file ? file.file : null;
        File found = clipFile == null ? null : ClipLink.follow(clipFile, link.relative());
        if (found == null || !AssetFiles.isFile(found)) {
            return null;
        }
        FilePath sequence = new FilePath(found);
        ClipLink.OnSequence back = onSequence(sequence);
        if (back == null || !sameFile(ClipLink.follow(found, back.relative()), clipFile)) {
            return null;
        }
        setOnClip(clip, naming(clip, sequence));
        setOnSequence(sequence, back.withClip(clip.getPathWithType(), way(sequence, clip)));
        return sequence;
    }

    /** See above: the clip a sequence names, found from the sequence; null where it is not. */
    @Nullable
    private static IResourcePath followMovedClip(IResourcePath sequence, ClipLink.OnSequence link) {
        File sequenceFile = sequence instanceof FilePath file ? file.file : null;
        File found = sequenceFile == null ? null : ClipLink.follow(sequenceFile, link.relative());
        if (found == null || !AssetFiles.isFile(found)) {
            return null;
        }
        FilePath clip = new FilePath(found);
        ClipLink.OnClip back = onClip(clip);
        if (back == null || !sameFile(ClipLink.follow(found, back.relative()), sequenceFile)) {
            return null;
        }
        setOnSequence(sequence, link.withClip(clip.getPathWithType(), way(sequence, clip)));
        setOnClip(clip, naming(clip, sequence));
        return clip;
    }

    private static boolean sameFile(@Nullable File a, @Nullable File b) {
        return a != null
                && b != null
                && a.getAbsoluteFile()
                        .toPath()
                        .normalize()
                        .equals(b.getAbsoluteFile().toPath().normalize());
    }

    static ClipLink.OnClip naming(IResourcePath clip, IResourcePath sequence) {
        return new ClipLink.OnClip(sequence.getPathWithType(), way(clip, sequence));
    }

    /** {@code to} from {@code from}'s folder ({@link ClipLink#relative}); empty for what is not a file. */
    static String way(IResourcePath from, IResourcePath to) {
        return from instanceof FilePath a && to instanceof FilePath b ? ClipLink.relative(a.file, b.file) : "";
    }

    public static String nameOf(@Nullable IResourcePath path) {
        return path == null ? "?" : AssetLookup.displayName(path);
    }

    // ------------------------------------------------------------------------------------------- what a clip is

    /**
     * A clip as it is linked: as the game plays it (its corrections in the keys), what it is previewed on, the skeleton
     * its body is posed on, the rate it is keyed at, whether its keys are all on that rate's frames, and whether it can
     * be written.
     *
     * <p>The rate is the one the clip's keys are on ({@link ClipFrames#keyRate}): read at any other, a key between two
     * frames is lost, and with writing on save a linked sequence saved unedited would change the clip.
     */
    record Subject(
            IResourcePath path,
            Clip clip,
            boolean corrections,
            PreviewSubject preview,
            String skeletonRef,
            int frameRate,
            boolean keysOnFrames,
            boolean writable) {}

    /** From its open tab if there is one, else from its file as a tab would open it; null for nothing at the path. */
    @Nullable
    static Subject subjectOf(IResourcePath path) {
        ClipEditorView open = ClipProviderContainer.openView(path);
        Clip played = path instanceof FilePath file ? ClipFiles.readPlayed(file.file) : null;
        if (played == null) {
            played = ClipResource.INSTANCE.getResourceInstance().getResource(path);
        }
        if (played == null) {
            return null;
        }
        boolean writable = ClipProviderContainer.isWritable(path);
        // the rate the editor shows the clip at, when the keys are on its frames
        int shown = open != null ? open.state().frameRate() : ClipLink.Settings.DEFAULT_RATE;
        int keyed = ClipFrames.keyRate(played, shown);
        int rate = keyed > 0 ? keyed : shown;
        if (open != null) {
            String skeleton = open.preview().skeletonRef();
            if (skeleton.isEmpty()) {
                skeleton = open.state().previewSkeletonRef();
            }
            if (skeleton.isEmpty()) {
                skeleton = PreviewRig.skeletonRefOf(open.state().previewSubject());
            }
            return new Subject(
                    path,
                    played,
                    open.state().document.hasCorrections(),
                    open.state().previewSubject(),
                    skeleton,
                    rate,
                    keyed > 0,
                    writable);
        }
        ClipDocument document = path instanceof FilePath file ? ClipFiles.read(file.file) : null;
        PreviewSubject preview = document != null && !document.previewSubject().isEmpty()
                ? document.previewSubject()
                : PreviewSubjects.infer(path, played, null, "");
        String skeleton = document == null ? "" : document.previewSkeletonRef();
        if (skeleton.isEmpty()) {
            skeleton = EditorMeta.previewSkeleton(path);
        }
        if (skeleton.isEmpty()) {
            skeleton = PreviewRig.skeletonRefOf(preview);
        }
        return new Subject(
                path,
                played,
                document != null && document.hasCorrections(),
                preview,
                skeleton,
                rate,
                keyed > 0,
                writable);
    }

    @Nullable
    static Skeleton skeleton(String ref) {
        return ref == null || ref.isEmpty() ? null : ESAssets.installed(true).get(ESAssetKinds.SKELETON, ref);
    }

    // ------------------------------------------------------------------------------------------- rigs to edit with

    /** A rig asset a clip can be edited with: it reads a pose back into its controls. */
    public record Rig(String ref, String name, boolean fits) {}

    /**
     * Every rig asset that can read a clip back, by name, each saying whether it fits {@code skeleton}: every bone it
     * was given from a skeleton is one of this one's, or it takes its bones from whatever it is put on.
     */
    public static List<Rig> rigs(@Nullable Skeleton skeleton) {
        List<Rig> rigs = new ArrayList<>();
        ESAssets assets = ESAssets.installed(true);
        for (var entry : AssetLookup.listResourceEntries(ControlRigResource.INSTANCE)) {
            String ref = entry.path().getPathWithType();
            ControlRigDefinition definition;
            try {
                definition = assets.get(ESAssetKinds.CONTROL_RIG, ref);
            } catch (RuntimeException broken) {
                continue;
            }
            if (definition == null || !canBake(definition)) {
                continue;
            }
            rigs.add(new Rig(ref, AssetLookup.displayName(entry.path()), fits(definition, skeleton)));
        }
        rigs.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return rigs;
    }

    private static boolean canBake(ControlRigDefinition definition) {
        try {
            return RigBake.canBake(definition);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    static boolean fits(ControlRigDefinition definition, @Nullable Skeleton skeleton) {
        if (skeleton == null) {
            return false;
        }
        if (definition.importBonesOnBind()) {
            return true;
        }
        RigHierarchy hierarchy = definition.hierarchy();
        boolean any = false;
        for (int i = 0; i < hierarchy.size(); i++) {
            if (hierarchy.get(i) instanceof RigBoneElement bone && bone.boneType() == RigBoneType.IMPORTED) {
                if (skeleton.indexOf(bone.name()) < 0) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    // ------------------------------------------------------------------------------------------- making a link

    /**
     * Edit in Sequence from a clip: with one control a bone ({@code rig} null), or keyed into a rig asset. A clip already
     * linked offers its sequence, or a new one in its place; a clip with edits not yet saved is saved first, if the
     * author says so; one that cannot be written (an import's) is copied and the copy linked.
     *
     * @param from the clip's tab, where what happens is said; null when asked from the library panel
     */
    public static void editInSequence(
            Editor editor, IResourcePath clip, @Nullable String rig, @Nullable ClipEditorView from) {
        ClipEditorView open = ClipProviderContainer.openView(clip);
        if (open != null && open.isDirty() && open.state().writable) {
            confirm(editor, Component.translatable("es.clip_link.save_first"), () -> {
                if (open.saveDocument()) {
                    editInSequence(editor, clip, rig, from);
                }
            });
            return;
        }
        Status status = ofClip(clip);
        if (status.linked() && status.partner() != null) {
            IResourcePath sequence = status.partner();
            choose(
                    editor,
                    Component.translatable("es.clip_link.already", nameOf(sequence)),
                    "es.clip_link.already.open",
                    null,
                    () -> openSequence(editor, sequence),
                    "es.clip_link.already.new",
                    null,
                    () -> {
                        unlinkClip(clip);
                        create(editor, clip, rig, from);
                    });
            return;
        }
        if (status.state() != ClipLink.State.NONE) {
            // this side names a sequence that does not name it back, or is gone: nothing there to break
            setOnClip(clip, null);
        }
        create(editor, clip, rig, from);
    }

    private static void create(
            Editor editor, IResourcePath clipPath, @Nullable String rig, @Nullable ClipEditorView from) {
        Subject subject = subjectOf(clipPath);
        if (subject == null) {
            tell(editor, from, Component.translatable("es.clip_link.fail.no_clip"), true);
            return;
        }
        Skeleton skeleton = skeleton(subject.skeletonRef());
        if (skeleton == null) {
            tell(editor, from, Component.translatable("es.clip_link.fail.no_skeleton"), true);
            return;
        }
        ControlRigDefinition definition = null;
        if (rig != null) {
            definition = ESAssets.installed(true).get(ESAssetKinds.CONTROL_RIG, rig);
            if (definition == null) {
                tell(
                        editor,
                        from,
                        Component.translatable("es.clip_link.fail.no_rig", AssetLookup.displayName(rig)),
                        true);
                return;
            }
            if (!canBake(definition)) {
                tell(
                        editor,
                        from,
                        Component.translatable("es.clip_link.fail.rig_one_way", AssetLookup.displayName(rig)),
                        true);
                return;
            }
        }
        IResourcePath copiedFrom = null;
        if (!subject.writable()) {
            IResourcePath copy = copyToLibrary(subject);
            if (copy == null) {
                tell(editor, from, Component.translatable("es.clip_link.fail.copy"), true);
                return;
            }
            copiedFrom = subject.path();
            subject = new Subject(
                    copy,
                    subject.clip(),
                    false,
                    subject.preview(),
                    subject.skeletonRef(),
                    subject.frameRate(),
                    subject.keysOnFrames(),
                    true);
        }
        File clipFile = ((FilePath) subject.path()).file;
        String clipRef = subject.path().getPathWithType();
        // a copy made for a link that then could not be made is taken back out
        Runnable dropCopy = copiedFrom == null ? () -> {} : () -> deleteQuietly(clipFile);

        ESObject body = PreviewRig.standIn(subject.preview(), subject.skeletonRef());
        ResourceLocation standIn = body == null ? null : freePrefab(standInWord(clipFile, subject.preview()));
        if (body == null || !PrefabLoader.write(standIn, body)) {
            dropCopy.run();
            tell(editor, from, Component.translatable("es.clip_link.fail.stand_in"), true);
            return;
        }
        Sequence sequence;
        RigBake.Check check = null;
        try {
            if (definition == null) {
                sequence = LinkedClipSequence.fk(subject.clip(), skeleton, standIn.toString(), subject.frameRate());
            } else {
                LinkedClipSequence.Linked linked = LinkedClipSequence.rig(
                        subject.clip(),
                        skeleton,
                        standIn.toString(),
                        subject.frameRate(),
                        rig,
                        ESAssets.installed(true),
                        0f);
                sequence = linked.sequence();
                check = linked.check();
            }
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("clip link: could not key {} into a sequence", clipRef, e);
            deleteQuietly(PrefabLoader.fileFor(standIn));
            dropCopy.run();
            tell(editor, from, Component.translatable("es.clip_link.fail.keys", String.valueOf(e.getMessage())), true);
            return;
        }
        File sequenceFile =
                freeFile(clipFile.getParentFile(), ClipFiles.plainName(clipFile) + "Sequence", SequenceFiles.EXTENSION);
        FilePath sequencePath = new FilePath(sequenceFile);
        ClipLink.OnSequence back = new ClipLink.OnSequence(
                clipRef,
                ClipLink.relative(sequenceFile, clipFile),
                SequenceBinding.idOf(LinkedClipSequence.ROLE),
                subject.skeletonRef(),
                rig == null ? "" : rig,
                ClipLink.Settings.DEFAULT.withFrameRate(subject.frameRate()));
        CompoundTag segment = new CompoundTag();
        ClipLink.OnSequence.write(segment, back);
        if (!SequenceFiles.write(sequenceFile, sequence, segment)) {
            deleteQuietly(PrefabLoader.fileFor(standIn));
            dropCopy.run();
            tell(editor, from, Component.translatable("es.clip_link.fail.write", sequenceFile.getName()), true);
            return;
        }
        // listed in the sequence panel beside the clip, wherever the clip is
        ResourceFolders.at(SequenceResource.INSTANCE, sequenceFile.getParentFile());
        setOnClip(subject.path(), naming(subject.path(), sequencePath));
        AssetLookup.invalidate();

        SequenceEditorView tab = SequenceProviderContainer.open(editor, sequencePath);
        if (tab == null) {
            return;
        }
        tab.preview().setOn(true);
        List<Component> said = new ArrayList<>();
        said.add(
                Component.translatable("es.clip_link.made", nameOf(subject.path()), PrefabLoader.displayName(standIn)));
        if (copiedFrom != null) {
            said.add(Component.translatable("es.clip_link.made.copied", nameOf(copiedFrom), nameOf(subject.path())));
        }
        if (subject.corrections()) {
            said.add(Component.translatable("es.clip_link.made.corrections"));
        }
        boolean warn = !subject.keysOnFrames();
        if (warn) {
            said.add(Component.translatable("es.clip_link.made.off_frames", subject.frameRate()));
        }
        if (check != null) {
            int worst = check.worstJoint();
            String joint = worst < 0 ? "-" : check.joints()[worst];
            boolean off = check.maxDistance() > 0.01f || check.maxDegrees() > 1f;
            warn |= off;
            said.add(Component.translatable(
                    off ? "es.clip_link.made.check.off" : "es.clip_link.made.check",
                    format(check.maxDistance(), 3),
                    format(check.maxDegrees(), 1),
                    joint));
        }
        tab.linkBar().say(join(said), warn);
        if (from != null && copiedFrom != null) {
            from.linkBar()
                    .say(
                            Component.translatable(
                                    "es.clip_link.made.copied", nameOf(copiedFrom), nameOf(subject.path())),
                            false);
        }
        ClipEditorView clipTab = ClipProviderContainer.openView(subject.path());
        if (clipTab != null) {
            clipTab.linkBar().refresh();
        }
    }

    /** A clip that cannot be written, copied whole into the library's folder under a name not taken, with its preview. */
    @Nullable
    private static IResourcePath copyToLibrary(Subject subject) {
        String name = subject.path() instanceof FilePath file
                ? ClipFiles.plainName(file.file)
                : subject.clip().name();
        File target = freeFile(ClipFiles.defaultSaveDir(), name, ClipFiles.EXTENSION);
        if (ClipFiles.isInsideCache(target)) {
            return null;
        }
        ClipDocument copy = ClipDocument.fromAsset(subject.clip());
        copy.setPreviewSubject(subject.preview());
        copy.setPreviewSkeletonRef(subject.skeletonRef());
        return ClipFiles.write(target, copy) ? new FilePath(target) : null;
    }

    private static void deleteQuietly(File file) {
        if (file.isFile() && !file.delete()) {
            EntityStudio.LOGGER.warn("clip link: could not take {} back out", file);
        }
    }

    private static String standInWord(File clipFile, PreviewSubject preview) {
        String word = ClipLink.prefabWord(ClipFiles.plainName(clipFile));
        if (word.isEmpty()) {
            word = ClipLink.prefabWord(PreviewSubjects.displayName(preview));
        }
        return (word.isEmpty() ? "clip" : word) + "_body";
    }

    private static ResourceLocation freePrefab(String word) {
        // free in every layer: a name only a mod ships is taken, or the new file would lie over it
        String name = ClipLink.freeName(
                word, taken -> AssetFiles.exists(PrefabLoader.fileFor(PrefabLoader.defaultId(taken))));
        return PrefabLoader.defaultId(name);
    }

    static File freeFile(File dir, String plain, String extension) {
        String name = ClipLink.freeName(plain, taken -> AssetFiles.exists(new File(dir, taken + extension)));
        return new File(dir, name + extension);
    }

    // ------------------------------------------------------------------------------------------- opening, breaking

    public static void openSequence(Editor editor, IResourcePath sequence) {
        SequenceProviderContainer.open(editor, sequence);
    }

    public static void openClip(Editor editor, IResourcePath clip) {
        ClipProviderContainer.open(editor, clip);
    }

    /** Takes a clip's link off, and the sequence's side with it when it names this clip. Neither file's keys change. */
    public static void unlinkClip(IResourcePath clip) {
        ClipLink.OnClip link = onClip(clip);
        setOnClip(clip, null);
        IResourcePath sequence = link == null ? null : IResourcePath.parse(link.sequence());
        ClipLink.OnSequence back = sequence == null ? null : onSequence(sequence);
        if (back != null && ClipLink.samePath(back.clip(), clip.getPathWithType())) {
            setOnSequence(sequence, null);
        }
    }

    /** Takes a sequence's link off, and the clip's side with it when it names this sequence. */
    public static void unlinkSequence(IResourcePath sequence) {
        ClipLink.OnSequence link = onSequence(sequence);
        setOnSequence(sequence, null);
        IResourcePath clip = link == null ? null : IResourcePath.parse(link.clip());
        ClipLink.OnClip back = clip == null ? null : onClip(clip);
        if (back != null && ClipLink.samePath(back.sequence(), sequence.getPathWithType())) {
            setOnClip(clip, null);
        }
    }

    /**
     * Mends a broken link from the clip's side: the sequence it names is made to name it back. A clip the sequence was
     * linked to before is unlinked, once the author has said so.
     */
    public static void relinkClip(Editor editor, IResourcePath clip) {
        ClipLink.OnClip link = onClip(clip);
        IResourcePath sequence = link == null ? null : IResourcePath.parse(link.sequence());
        if (sequence == null || !exists(sequence)) {
            return;
        }
        ClipLink.OnSequence back = onSequence(sequence);
        IResourcePath previous = back == null ? null : IResourcePath.parse(back.clip());
        Runnable relink = () -> {
            if (previous != null && !previous.equals(clip)) {
                ClipLink.OnClip theirs = onClip(previous);
                if (theirs != null && ClipLink.samePath(theirs.sequence(), sequence.getPathWithType())) {
                    setOnClip(previous, null);
                }
            }
            ClipLink.OnSequence mended =
                    back != null ? back.withClip(clip.getPathWithType(), way(sequence, clip)) : fresh(clip, sequence);
            if (mended == null) {
                ClipEditorView tab = ClipProviderContainer.openView(clip);
                tell(editor, tab, Component.translatable("es.clip_link.fail.no_body", nameOf(sequence)), true);
                return;
            }
            setOnSequence(sequence, mended);
        };
        Status before = previous == null || previous.equals(clip) ? Status.NONE : ofClip(previous);
        if (before.linked() && sequence.equals(before.partner())) {
            confirm(
                    editor,
                    Component.translatable("es.clip_link.relink.take_sequence", nameOf(sequence), nameOf(previous)),
                    relink);
        } else {
            relink.run();
        }
    }

    /** Mends a broken link from the sequence's side: the clip it names is made to name it back. */
    public static void relinkSequence(Editor editor, IResourcePath sequence) {
        ClipLink.OnSequence link = onSequence(sequence);
        IResourcePath clip = link == null ? null : IResourcePath.parse(link.clip());
        if (clip == null || !exists(clip)) {
            return;
        }
        if (!ClipProviderContainer.isWritable(clip)) {
            SequenceEditorView tab = SequenceProviderContainer.openView(sequence);
            tell(editor, null, Component.translatable("es.clip_link.fail.read_only", nameOf(clip)), true);
            if (tab != null) {
                tab.linkBar().refresh();
            }
            return;
        }
        ClipLink.OnClip back = onClip(clip);
        IResourcePath previous = back == null ? null : IResourcePath.parse(back.sequence());
        Runnable relink = () -> {
            if (previous != null && !previous.equals(sequence)) {
                ClipLink.OnSequence theirs = onSequence(previous);
                if (theirs != null && ClipLink.samePath(theirs.clip(), clip.getPathWithType())) {
                    setOnSequence(previous, null);
                }
            }
            setOnClip(clip, naming(clip, sequence));
        };
        Status before = previous == null || previous.equals(sequence) ? Status.NONE : ofSequence(previous);
        if (before.linked() && clip.equals(before.partner())) {
            confirm(
                    editor,
                    Component.translatable("es.clip_link.relink.take_clip", nameOf(clip), nameOf(previous)),
                    relink);
        } else {
            relink.run();
        }
    }

    /** A sequence side for a sequence that had none: its body, the clip's skeleton, the default settings. */
    @Nullable
    private static ClipLink.OnSequence fresh(IResourcePath clip, IResourcePath sequence) {
        SequenceFiles.Read read = sequence instanceof FilePath file ? SequenceFiles.read(file.file) : null;
        UUID body = read == null ? null : bodyOf(read.sequence());
        Subject subject = subjectOf(clip);
        if (body == null || subject == null) {
            return null;
        }
        return new ClipLink.OnSequence(
                clip.getPathWithType(),
                way(sequence, clip),
                body,
                subject.skeletonRef(),
                "",
                ClipLink.Settings.DEFAULT.withFrameRate(subject.frameRate()));
    }

    /** The object called as the linked one is, else the first that is a body. */
    @Nullable
    private static UUID bodyOf(Sequence sequence) {
        UUID named = SequenceBinding.idOf(LinkedClipSequence.ROLE);
        if (sequence.binding(named) != null) {
            return named;
        }
        for (SequenceBinding binding : sequence.bindings()) {
            if (!binding.kind().isBuiltIn()) {
                return binding.id();
            }
        }
        return null;
    }

    public static void changeSettings(IResourcePath sequence, ClipLink.Settings settings) {
        ClipLink.OnSequence link = onSequence(sequence);
        if (link != null) {
            setOnSequence(sequence, link.withSettings(settings));
        }
    }

    // ------------------------------------------------------------------------------------------- writing back

    /**
     * Says whether a sequence's tab owes its clip a write back, in its link: in the tab and in the file both, so a tab
     * opened on the sequence later owes it too. Nothing for a sequence that is not linked.
     */
    public static void setWriteBackOwed(SequenceEditorView view, boolean owed) {
        ClipLink.OnSequence link = view.state().document.clipLink();
        if (link == null || link.writeBackOwed() == owed) {
            return;
        }
        ClipLink.OnSequence changed = link.withWriteBackOwed(owed);
        view.state().document.setClipLink(changed);
        if (view.assetPath() instanceof FilePath file) {
            LinkFiles.changeEditorSegment(file.file, editor -> ClipLink.OnSequence.write(editor, changed));
        }
        view.linkBar().refresh();
    }

    /**
     * A sequence's tab closed with nothing unsaved but a write back owed that Save would make: asked about first, as
     * unsaved work is. Written back, the tab closes once the clip is written (if the clip's own tab still has edits, the
     * bar says so and the tab stays); closed anyway, the sequence's file still owes it.
     */
    public static void askBeforeClosing(SequenceEditorView view, Runnable close) {
        Editor editor = view.getEditor();
        IResourcePath sequence = view.assetPath();
        if (editor == null || sequence == null) {
            close.run();
            return;
        }
        choose(
                editor,
                Component.translatable(
                        "es.clip_link.close.owed", nameOf(ofSequence(sequence).partner())),
                "es.clip_link.close.write",
                "es.clip_link.close.write.tips",
                () -> {
                    if (writeBack(view, sequence)) {
                        close.run();
                    }
                },
                "es.clip_link.close.anyway",
                "es.clip_link.close.anyway.tips",
                close);
    }

    /**
     * After a sequence's save: written back when it is linked and writes on save. Also asked by a Save with nothing
     * changed while a write back is owed ({@link ClipLink.OnSequence#writeBackOwed}).
     */
    public static void sequenceSaved(@Nullable SequenceEditorView view, IResourcePath sequence) {
        if (view == null) {
            return;
        }
        ClipLink.OnSequence link = view.state().document.clipLink();
        if (link != null && link.settings().writeOnSave()) {
            writeBack(view, sequence);
        }
        view.linkBar().refresh();
    }

    /**
     * The sequence as its tab has it now, baked into the clip it is linked to, said in the tab's bar. Not when the link
     * is broken, the clip cannot be written, or its own tab has edits not yet saved (they would be lost or the bake
     * thrown away): that one is owed ({@link #setWriteBackOwed}) and made by Write Back Now, or by the next Save when the
     * link writes on save. The clip's tab, with no edits of its own, is reloaded.
     *
     * @return whether the clip was written
     */
    public static boolean writeBack(SequenceEditorView view, IResourcePath sequencePath) {
        SequenceDocument document = view.state().document;
        ClipLink.OnSequence link = document.clipLink();
        if (link == null) {
            return false;
        }
        Status status = ofSequence(sequencePath);
        IResourcePath clip = status.partner();
        if (!status.linked() || clip == null) {
            view.linkBar().say(Component.translatable("es.clip_link.back.broken"), true);
            return false;
        }
        if (!(clip instanceof FilePath file) || !ClipProviderContainer.isWritable(clip)) {
            view.linkBar().say(Component.translatable("es.clip_link.fail.read_only", nameOf(clip)), true);
            return false;
        }
        ClipEditorView clipTab = ClipProviderContainer.openView(clip);
        if (clipTab != null && clipTab.isDirty()) {
            setWriteBackOwed(view, true);
            view.linkBar()
                    .say(
                            Component.translatable(
                                    link.settings().writeOnSave()
                                            ? "es.clip_link.back.unsaved"
                                            : "es.clip_link.back.unsaved.manual",
                                    nameOf(clip)),
                            true);
            return false;
        }
        Skeleton skeleton = skeleton(link.skeleton());
        Clip original = ClipFiles.readPlayed(file.file);
        ClipDocument before = ClipFiles.read(file.file);
        if (skeleton == null || original == null || before == null) {
            view.linkBar()
                    .say(
                            Component.translatable(
                                    skeleton == null ? "es.clip_link.back.no_skeleton" : "es.clip_link.fail.no_clip"),
                            true);
            return false;
        }
        Sequence sequence = document.toSequence();
        Clip baked;
        try {
            baked = SequenceClipBake.bake(
                    sequence,
                    link.binding(),
                    skeleton,
                    original,
                    ESAssets.installed(true),
                    link.settings().frameRate(),
                    link.settings().bakeTolerance());
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("clip link: could not bake {} back into {}", sequencePath, clip, e);
            view.linkBar()
                    .say(Component.translatable("es.clip_link.back.failed", String.valueOf(e.getMessage())), true);
            return false;
        }
        ClipDocument written = ClipDocument.fromAsset(baked);
        PreviewSubject preview = before.previewSubject();
        String previewSkeleton = before.previewSkeletonRef();
        if (preview.isEmpty()) {
            // a file that never recorded one (a copy made in the library): what its tab shows, or would show, is kept
            Subject shown = subjectOf(clip);
            if (shown != null) {
                preview = shown.preview();
                if (previewSkeleton.isEmpty()) {
                    previewSkeleton = shown.skeletonRef();
                }
            }
        }
        written.setPreviewSubject(preview);
        written.setPreviewSkeletonRef(previewSkeleton);
        written.setSequenceLink(before.sequenceLink());
        if (!ClipFiles.write(file.file, written)) {
            view.linkBar().say(Component.translatable("es.clip_link.fail.write", file.file.getName()), true);
            return false;
        }
        setWriteBackOwed(view, false);
        if (clipTab != null) {
            clipTab.reloadFrom(written);
        }
        List<Component> said = new ArrayList<>();
        said.add(Component.translatable(
                "es.clip_link.back.done",
                nameOf(clip),
                joints(baked),
                frames(baked.duration(), link.settings().frameRate()),
                link.settings().frameRate()));
        if (before.hasCorrections()) {
            said.add(Component.translatable("es.clip_link.back.corrections"));
        }
        int left = notWritten(sequence, link.binding());
        if (left > 0) {
            said.add(Component.translatable("es.clip_link.back.left_out", left));
        }
        view.linkBar().say(join(said), false);
        return true;
    }

    static int notWritten(Sequence sequence, UUID binding) {
        SequenceBinding found = sequence.binding(binding);
        if (found == null) {
            return 0;
        }
        int left = 0;
        for (SequenceTrack track : found.tracks()) {
            if (!SequenceClipBake.bakes(track)) {
                left++;
            }
        }
        return left;
    }

    private static int joints(Clip clip) {
        java.util.Set<String> joints = new java.util.HashSet<>();
        for (int i = 0; i < clip.trackCount(); i++) {
            joints.add(clip.track(i).jointName());
        }
        return joints.size();
    }

    private static int frames(float duration, int rate) {
        return ClipFrames.count(duration, rate);
    }

    // ------------------------------------------------------------------------------------------- the other side told

    /** A clip renamed (or its rename undone): the sequence naming it by its old path names the new one. */
    public static void clipMoved(IResourcePath from, IResourcePath to) {
        ClipLink.OnClip link = onClip(to);
        IResourcePath sequence = link == null ? null : IResourcePath.parse(link.sequence());
        ClipLink.OnSequence back = sequence == null ? null : onSequence(sequence);
        if (back != null && ClipLink.samePath(back.clip(), from.getPathWithType())) {
            setOnSequence(sequence, back.withClip(to.getPathWithType(), way(sequence, to)));
            if (!way(to, sequence).equals(link.relative())) {
                setOnClip(to, naming(to, sequence));
            }
        }
        ClipEditorView tab = ClipProviderContainer.openView(to);
        if (tab != null) {
            tab.linkBar().refresh();
        }
    }

    /** A sequence renamed (or its rename undone): the clip naming it by its old path names the new one. */
    public static void sequenceMoved(IResourcePath from, IResourcePath to) {
        ClipLink.OnSequence link = onSequence(to);
        IResourcePath clip = link == null ? null : IResourcePath.parse(link.clip());
        ClipLink.OnClip back = clip == null ? null : onClip(clip);
        if (back != null && ClipLink.samePath(back.sequence(), from.getPathWithType())) {
            setOnClip(clip, naming(clip, to));
            if (!way(to, clip).equals(link.relative())) {
                setOnSequence(to, link.withClip(link.clip(), way(to, clip)));
            }
        }
        SequenceEditorView tab = SequenceProviderContainer.openView(to);
        if (tab != null) {
            tab.linkBar().refresh();
        }
    }

    // A clip or a sequence removed leaves the other side as it is: it names a file that is not there (Unlink offered),
    // and when the removal is undone, a file that does not name it back (Relink offered). The library puts a removed
    // file back without its editor segment, so the removed side's own half of the link cannot come back with it.

    // ------------------------------------------------------------------------------------------- a body baked anew

    /**
     * A body's rigs baked into a new clip, put where the author picks: Unreal's Bake Animation Sequence, or, with
     * {@code link}, Create Linked Animation Sequence, the new clip then written each time this sequence is saved.
     */
    public static void bakeToNewClip(SequenceEditorView view, SequenceDocument.Slot slot, boolean link) {
        Editor editor = view.getEditor();
        if (editor == null) {
            return;
        }
        if (bodySkeleton(view, slot) == null) {
            return;
        }
        IResourcePath sequencePath = view.assetPath();
        String plain = (sequencePath == null ? "Sequence" : AssetLookup.displayName(sequencePath)) + "_" + slot.name;
        File suggested = freeFile(ClipFiles.defaultSaveDir(), plain, ClipFiles.EXTENSION);
        Dialog.showFileDialog(
                        link ? "es.clip_link.bake.linked.title" : "es.clip_link.bake.title",
                        ClipFiles.libraryRoot(),
                        false,
                        suggested,
                        node -> !ClipFiles.isInsideCache(node.getKey()),
                        target -> {
                            File file = ClipFiles.withExtension(target);
                            if (ClipFiles.isInsideCache(file)) {
                                view.linkBar().say(Component.translatable("es.clip_link.bake.in_cache"), true);
                                return;
                            }
                            Runnable bake = () -> bakeToClip(view, slot, file, link);
                            if (AssetFiles.exists(file)) {
                                confirm(
                                        editor,
                                        Component.translatable("es.clip_link.bake.overwrite", file.getName()),
                                        bake);
                            } else {
                                bake.run();
                            }
                        })
                .show(editor);
    }

    /** The skeleton a role's stand-in is posed on, said in the sequence's bar when it has none. */
    @Nullable
    private static Skeleton bodySkeleton(SequenceEditorView view, SequenceDocument.Slot slot) {
        Skeleton skeleton = skeleton(PreviewRig.skeletonRefOf(PreviewSubject.prefab(slot.prefab)));
        if (skeleton == null) {
            view.linkBar().say(Component.translatable("es.clip_link.bake.no_skeleton", slot.name), true);
        }
        return skeleton;
    }

    /**
     * A role's rigs baked into the clip file {@code file}, new or written over, said in the sequence's bar: what Bake to
     * a New Clip does with the file picked. A clip written over is not while its own tab has edits not yet saved; its
     * tab, with none, takes the bake in; and a sequence it was linked to lets go of it.
     *
     * @param link whether this sequence is then linked to the clip, written each time it is saved
     */
    public static void bakeToClip(SequenceEditorView view, SequenceDocument.Slot slot, File file, boolean link) {
        Skeleton skeleton = bodySkeleton(view, slot);
        if (skeleton != null) {
            bakeInto(
                    view,
                    slot,
                    skeleton,
                    PreviewRig.skeletonRefOf(PreviewSubject.prefab(slot.prefab)),
                    ClipFiles.withExtension(file),
                    link);
        }
    }

    private static void bakeInto(
            SequenceEditorView view,
            SequenceDocument.Slot slot,
            Skeleton skeleton,
            String skeletonRef,
            File file,
            boolean link) {
        Editor editor = view.getEditor();
        SequenceDocument document = view.state().document;
        IResourcePath sequencePath = view.assetPath();
        if (link && (sequencePath == null || document.clipLink() != null)) {
            view.linkBar().say(Component.translatable("es.clip_link.bake.linked_already"), true);
            return;
        }
        FilePath clipPath = new FilePath(file);
        // a clip written over is written back into as writeBack does: not over edits of its own not yet saved
        ClipEditorView clipTab = ClipProviderContainer.openView(clipPath);
        if (clipTab != null && clipTab.isDirty()) {
            view.linkBar().say(Component.translatable("es.clip_link.bake.unsaved", nameOf(clipPath)), true);
            return;
        }
        Sequence sequence = document.toSequence();
        int rate = Math.max(1, Math.round(document.frameRate()));
        Clip baked;
        try {
            Clip empty = ClipDocument.empty(ClipFiles.plainName(file)).toAsset();
            baked = SequenceClipBake.bake(sequence, slot.id, skeleton, empty, ESAssets.installed(true), rate);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("clip link: could not bake {} into a clip", slot.name, e);
            view.linkBar()
                    .say(Component.translatable("es.clip_link.back.failed", String.valueOf(e.getMessage())), true);
            return;
        }
        // and the sequence it was linked to lets go of it, as Unlink does: the keys it would write are not there any
        // more
        if (file.isFile() && onClip(clipPath) != null) {
            unlinkClip(clipPath);
        }
        ClipDocument written = ClipDocument.fromAsset(baked);
        written.setPreviewSubject(PreviewSubject.prefab(slot.prefab));
        written.setPreviewSkeletonRef(skeletonRef);
        if (link) {
            written.setSequenceLink(naming(clipPath, sequencePath));
        }
        if (!ClipFiles.write(file, written)) {
            view.linkBar().say(Component.translatable("es.clip_link.fail.write", file.getName()), true);
            return;
        }
        if (clipTab != null) {
            // the link is no part of what a reload takes in
            clipTab.reloadFrom(written);
            clipTab.state().document.setSequenceLink(written.sequenceLink());
            clipTab.linkBar().refresh();
        }
        if (link) {
            setOnSequence(
                    sequencePath,
                    new ClipLink.OnSequence(
                            clipPath.getPathWithType(),
                            way(sequencePath, clipPath),
                            slot.id,
                            skeletonRef,
                            "",
                            ClipLink.Settings.DEFAULT.withFrameRate(rate)));
        }
        AssetLookup.invalidate();
        List<Component> said = new ArrayList<>();
        said.add(Component.translatable(
                link ? "es.clip_link.bake.done.linked" : "es.clip_link.bake.done",
                slot.name,
                nameOf(clipPath),
                joints(baked),
                frames(baked.duration(), rate),
                rate));
        int left = notWritten(sequence, slot.id);
        if (left > 0) {
            said.add(Component.translatable("es.clip_link.back.left_out", left));
        }
        view.linkBar().say(join(said), false);
        if (editor != null) {
            ClipProviderContainer.open(editor, clipPath);
        }
    }

    // ------------------------------------------------------------------------------------------- saying so

    /** In the clip's tab when there is one, else in a notice over the editor. */
    static void tell(Editor editor, @Nullable ClipEditorView tab, Component message, boolean warning) {
        if (tab != null && tab.getEditor() != null) {
            tab.linkBar().say(message, warning);
            return;
        }
        Dialog dialog = new Dialog();
        dialog.setTitle("es.clip_link.title");
        dialog.overlay.getLayout().width(DIALOG_WIDTH);
        dialog.addContent(text(message));
        Button ok = new Button();
        ok.setText("ldlib.gui.tips.confirm").setOnClick(e -> dialog.close());
        dialog.addButton(ok);
        dialog.show(editor);
    }

    private static final float DIALOG_WIDTH = 240;

    private static void confirm(Editor editor, Component question, Runnable yes) {
        Dialog dialog = Dialog.showCheckBox("es.clip_link.title", question, ok -> {
            if (ok) {
                yes.run();
            }
        });
        dialog.overlay.getLayout().width(DIALOG_WIDTH);
        dialog.show(editor);
    }

    /**
     * A question with two answers besides Cancel.
     *
     * @param firstTips  the lang key of what the first answer does, for its tooltip; null for none
     * @param secondTips the same for the second
     */
    private static void choose(
            Editor editor,
            Component question,
            String firstKey,
            @Nullable String firstTips,
            Runnable first,
            String secondKey,
            @Nullable String secondTips,
            Runnable second) {
        Dialog dialog = new Dialog();
        dialog.setId("es_clip_link_choose");
        dialog.setTitle("es.clip_link.title");
        dialog.overlay.getLayout().width(DIALOG_WIDTH);
        dialog.addContent(text(question));
        BiFunction<String, String, Button> button = (key, tips) -> {
            Button made = new Button();
            made.setText(key);
            if (tips != null) {
                made.style(style -> style.tooltips(Component.translatable(tips)));
            }
            return made;
        };
        Button one = button.apply(firstKey, firstTips);
        one.setOnClick(e -> {
                    dialog.close();
                    first.run();
                })
                .setId("es_clip_link_choose_first");
        Button two = button.apply(secondKey, secondTips);
        two.setOnClick(e -> {
                    dialog.close();
                    second.run();
                })
                .setId("es_clip_link_choose_second");
        Button cancel = button.apply("ldlib.gui.tips.cancel", null);
        cancel.setOnClick(e -> dialog.close());
        dialog.addButton(one);
        dialog.addButton(two);
        dialog.addButton(cancel);
        dialog.show(editor);
    }

    private static Label text(Component message) {
        Label label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true));
        label.setText(message);
        label.layout(l -> l.widthPercent(100));
        return label;
    }

    private static Component join(List<Component> parts) {
        var joined = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                joined.append(" ");
            }
            joined.append(parts.get(i));
        }
        return joined;
    }

    private static String format(float value, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", value);
    }
}
