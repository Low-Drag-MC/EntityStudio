package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * What a clip edited in a sequence and the sequence keep of each other (doc 70 §13.14): each file, in the segment the
 * game never reads, names the other. A link holds only while the two name each other ({@link #holds}): a sequence copied
 * by hand still names the clip, but the clip names the original, so the copy writes nothing into it.
 *
 * @implNote Unreal's {@code UAnimSequenceLevelSequenceLink} on the animation and {@code ULevelSequenceAnimSequenceLink}
 *     on the sequence, with the export settings on the sequence's side as there. Unreal trusts each side alone and
 *     lets a sequence carry several links; here a sequence carries one, and both sides have to agree.
 */
public final class ClipLink {

    public static final String ON_CLIP = "sequenceLink";

    public static final String ON_SEQUENCE = "clipLink";

    private ClipLink() {}

    /**
     * What a clip keeps: the sequence it is edited in.
     *
     * @param sequence the sequence's path, as {@link IResourcePath#getPathWithType()} writes it
     * @param relative the same file from the clip's folder ({@link #relative}): where it is found when the folder the
     *                 two are in is moved or renamed, which nothing tells either of them; empty for not known
     */
    public record OnClip(String sequence, String relative) {

        public OnClip {
            sequence = sequence == null ? "" : sequence;
            relative = relative == null ? "" : relative;
        }

        @Nullable
        public static OnClip read(@Nullable CompoundTag editor) {
            if (editor == null || !editor.contains(ON_CLIP, Tag.TAG_COMPOUND)) {
                return null;
            }
            CompoundTag tag = editor.getCompound(ON_CLIP);
            String sequence = tag.getString("sequence");
            return sequence.isEmpty() ? null : new OnClip(sequence, tag.getString("relative"));
        }

        /** Into an editor segment; none takes it out. */
        public static void write(CompoundTag editor, @Nullable OnClip link) {
            if (link == null) {
                editor.remove(ON_CLIP);
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("sequence", link.sequence);
            if (!link.relative.isEmpty()) {
                tag.putString("relative", link.relative);
            }
            editor.put(ON_CLIP, tag);
        }
    }

    /**
     * How a linked clip is written: at what rate, with how few keys, and whether a save of the sequence writes it.
     *
     * @param frameRate   a key a frame of this rate, 1 to 240
     * @param reduceKeys  whether keys the motion does not need are left out
     * @param tolerance   how far a left-out key may be from the motion: degrees of a bone's turn, the skeleton's units
     *                    of where it is, each number of its scale ({@link com.lowdragmc.entitystudio.core.clip.KeyReduction})
     * @param writeOnSave whether saving the sequence writes the clip
     */
    public record Settings(int frameRate, boolean reduceKeys, float tolerance, boolean writeOnSave) {

        public static final int DEFAULT_RATE = 30;
        /**
         * A hundredth of a degree, and of the skeleton's unit: a centimetre on a person-sized one. One number for both,
         * so not more: the turns could go to a tenth of a degree unseen, but a tenth of a unit is ten centimetres. On
         * mc_man's clips sampled at 30 fps this keeps about half the keys of a moving turn and a fifth of a moving
         * place; the thousandth it was kept three quarters and a third.
         */
        public static final float DEFAULT_TOLERANCE = 0.01f;

        public static final Settings DEFAULT = new Settings(DEFAULT_RATE, false, DEFAULT_TOLERANCE, true);

        public Settings {
            frameRate = Math.max(1, Math.min(240, frameRate));
            tolerance = Float.isFinite(tolerance) ? Math.max(0f, tolerance) : DEFAULT_TOLERANCE;
        }

        public float bakeTolerance() {
            return reduceKeys ? tolerance : 0f;
        }

        public Settings withFrameRate(int rate) {
            return new Settings(rate, reduceKeys, tolerance, writeOnSave);
        }

        public Settings withReduceKeys(boolean reduce) {
            return new Settings(frameRate, reduce, tolerance, writeOnSave);
        }

        public Settings withTolerance(float value) {
            return new Settings(frameRate, reduceKeys, value, writeOnSave);
        }

        public Settings withWriteOnSave(boolean write) {
            return new Settings(frameRate, reduceKeys, tolerance, write);
        }
    }

    /**
     * What a sequence keeps: the clip a save writes, which of its objects is the clip's body, the skeleton that body is
     * posed on, how the clip is written, and whether a write back is still owed.
     *
     * @param clip          the clip's path, as {@link IResourcePath#getPathWithType()} writes it
     * @param relative      the same file from the sequence's folder, as {@link OnClip#relative}
     * @param binding       the object whose rigs are baked into the clip
     * @param skeleton      the skeleton the clip is baked on, a reference to it
     * @param rig           the rig asset the clip was keyed into when it was linked; empty for one control a bone
     * @param writeBackOwed a write back was refused (the clip had edits of its own not yet saved) and not made since:
     *                      kept in the file, so a tab opened on the sequence later still owes it
     */
    public record OnSequence(
            String clip,
            String relative,
            UUID binding,
            String skeleton,
            String rig,
            Settings settings,
            boolean writeBackOwed) {

        public OnSequence {
            clip = clip == null ? "" : clip;
            relative = relative == null ? "" : relative;
            skeleton = skeleton == null ? "" : skeleton;
            rig = rig == null ? "" : rig;
            settings = settings == null ? Settings.DEFAULT : settings;
        }

        /** A link that owes nothing yet. */
        public OnSequence(String clip, String relative, UUID binding, String skeleton, String rig, Settings settings) {
            this(clip, relative, binding, skeleton, rig, settings, false);
        }

        public OnSequence withSettings(Settings value) {
            return new OnSequence(clip, relative, binding, skeleton, rig, value, writeBackOwed);
        }

        public OnSequence withClip(String value, String valueRelative) {
            return new OnSequence(value, valueRelative, binding, skeleton, rig, settings, writeBackOwed);
        }

        public OnSequence withWriteBackOwed(boolean owed) {
            return new OnSequence(clip, relative, binding, skeleton, rig, settings, owed);
        }

        @Nullable
        public static OnSequence read(@Nullable CompoundTag editor) {
            if (editor == null || !editor.contains(ON_SEQUENCE, Tag.TAG_COMPOUND)) {
                return null;
            }
            CompoundTag tag = editor.getCompound(ON_SEQUENCE);
            String clip = tag.getString("clip");
            if (clip.isEmpty() || !tag.hasUUID("binding")) {
                return null;
            }
            Settings settings = new Settings(
                    tag.contains("frameRate") ? tag.getInt("frameRate") : Settings.DEFAULT_RATE,
                    tag.getBoolean("reduceKeys"),
                    tag.contains("tolerance") ? tag.getFloat("tolerance") : Settings.DEFAULT_TOLERANCE,
                    !tag.contains("writeOnSave") || tag.getBoolean("writeOnSave"));
            return new OnSequence(
                    clip,
                    tag.getString("relative"),
                    tag.getUUID("binding"),
                    tag.getString("skeleton"),
                    tag.getString("rig"),
                    settings,
                    tag.getBoolean("writeBackOwed"));
        }

        /** Into an editor segment; none takes it out. */
        public static void write(CompoundTag editor, @Nullable OnSequence link) {
            if (link == null) {
                editor.remove(ON_SEQUENCE);
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("clip", link.clip);
            if (!link.relative.isEmpty()) {
                tag.putString("relative", link.relative);
            }
            tag.putUUID("binding", link.binding);
            if (!link.skeleton.isEmpty()) {
                tag.putString("skeleton", link.skeleton);
            }
            if (!link.rig.isEmpty()) {
                tag.putString("rig", link.rig);
            }
            tag.putInt("frameRate", link.settings.frameRate());
            tag.putBoolean("reduceKeys", link.settings.reduceKeys());
            tag.putFloat("tolerance", link.settings.tolerance());
            tag.putBoolean("writeOnSave", link.settings.writeOnSave());
            if (link.writeBackOwed) {
                tag.putBoolean("writeBackOwed", true);
            }
            editor.put(ON_SEQUENCE, tag);
        }
    }

    /** How a link looks from one side. */
    public enum State {
        /** This side names nothing. */
        NONE,
        /** Both sides name each other. */
        LINKED,
        /** This side names a file that is not there. */
        MISSING,
        /** The file this side names does not name it back. */
        ELSEWHERE
    }

    /** Whether a clip at {@code clipPath} and a sequence at {@code sequencePath} are linked: each names the other. */
    public static boolean holds(
            String clipPath, @Nullable OnClip onClip, String sequencePath, @Nullable OnSequence onSequence) {
        return onClip != null
                && onSequence != null
                && samePath(onClip.sequence(), sequencePath)
                && samePath(onSequence.clip(), clipPath);
    }

    /**
     * Two written paths of one file. Both sides are written from a path's {@link IResourcePath#getPathWithType()}, which
     * is already the one spelling of a file (relative to the game folder); only the slashes are evened out, for a file
     * edited by hand on Windows.
     */
    public static boolean samePath(@Nullable String a, @Nullable String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        return Objects.equals(spelled(a), spelled(b));
    }

    private static String spelled(String path) {
        return path.trim().replace('\\', '/');
    }

    /**
     * {@code to} from the folder {@code from} is in, with {@code /} between names ({@code Walk.es_animation.nbt},
     * {@code ../sequences/Walk.es_sequence.nbt}); empty when there is no way from one to the other.
     */
    public static String relative(File from, File to) {
        File folder = from.getAbsoluteFile().getParentFile();
        if (folder == null) {
            return "";
        }
        try {
            Path way = folder.toPath()
                    .normalize()
                    .relativize(to.getAbsoluteFile().toPath().normalize());
            return way.toString().replace('\\', '/');
        } catch (IllegalArgumentException differentRoots) {
            return "";
        }
    }

    /** The file {@link #relative} names from {@code from}; null for none named. */
    @Nullable
    public static File follow(File from, String relative) {
        File folder = from.getAbsoluteFile().getParentFile();
        if (folder == null || relative == null || relative.isBlank()) {
            return null;
        }
        return folder.toPath().resolve(relative).normalize().toFile();
    }

    public static String freeName(String wanted, Predicate<String> taken) {
        if (!taken.test(wanted)) {
            return wanted;
        }
        for (int n = 2; ; n++) {
            String name = wanted + n;
            if (!taken.test(name)) {
                return name;
            }
        }
    }

    /**
     * A prefab name made of {@code name}: lower case, anything a prefab name cannot hold made {@code _}, runs of it
     * squeezed; empty when nothing of it is left.
     */
    public static String prefabWord(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean fits = c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '.';
            if (fits) {
                out.append(c);
            } else if (out.length() > 0 && out.charAt(out.length() - 1) != '_') {
                out.append('_');
            }
        }
        while (out.length() > 0 && (out.charAt(out.length() - 1) == '_' || out.charAt(out.length() - 1) == '.')) {
            out.setLength(out.length() - 1);
        }
        while (out.length() > 0 && out.charAt(0) == '.') {
            out.deleteCharAt(0);
        }
        return out.toString();
    }
}
