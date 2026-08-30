package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * The clip editor's side of {@link AssetFiles}: the {@code .es_animation.nbt} extension, the
 * document's editor-only segment, and the one rule that belongs to clips alone — {@code cache/}.
 *
 * <p><b>Saving always writes the file, never {@code provider.addResource}</b>; see
 * {@link AssetFiles} for why.
 */
public final class ClipFiles {

    /** {@code .es_animation.nbt}, derived from the resource name rather than written out. */
    public static final String EXTENSION = ClipResource.INSTANCE.getFileExtension();

    private ClipFiles() {
    }

    /** {@code <gamedir>/ldlib2/assets} — everything the library can address lives under here. */
    public static File libraryRoot() {
        return AssetFiles.libraryRoot();
    }

    /**
     * Where the copy dialog starts: the writable provider's own folder, so the default lands
     * somewhere the {@code es_animation} panel will list it.
     */
    public static File defaultSaveDir() {
        return AssetFiles.defaultSaveDir(ClipResource.INSTANCE);
    }

    /**
     * True for anything under a {@code cache/} folder of the derived-import library.
     *
     * <p>⚠️ The reason the copy dialog refuses these: {@code SourceCache.ensureParsed} deletes the
     * whole {@code cache/<uuid>} folder and re-parses whenever the source model or its import
     * settings change. A clip edited in there disappears at the next re-import with nothing to
     * show for it — a loss that is impossible to explain after the fact.
     */
    public static boolean isInsideCache(@Nullable File file) {
        for (File at = file; at != null; at = at.getParentFile()) {
            if ("cache".equals(at.getName())) {
                return true;
            }
        }
        return false;
    }

    /** Appends the resource extension unless the name already carries it. */
    public static File withExtension(File file) {
        return AssetFiles.withExtension(ClipResource.INSTANCE, file);
    }

    /** {@code Walk.es_animation.nbt -> Walk} — the name to suggest when copying. */
    public static String plainName(File file) {
        return AssetFiles.plainName(ClipResource.INSTANCE, file);
    }

    /**
     * The document behind a file, layer and all.
     *
     * <p>⚠️ <b>Read off disk, not out of the library.</b> The resource instance hands back a parsed
     * {@link Clip}, and a {@link Clip} has no editor segment by construction — that is the whole
     * point of the segment. Opening through the library alone would therefore silently drop every
     * correction the moment an author re-opened their own file, and the clip would look right,
     * because the baked tracks are right. Only the ability to edit or remove the correction would be
     * gone.
     *
     * @return null when the file cannot be read as one; the caller falls back to the parsed clip.
     */
    @Nullable
    public static ClipDocument read(File file) {
        CompoundTag data = AssetFiles.readData(file);
        return data == null ? null : ClipDocument.fromFileTag(data);
    }

    /**
     * Writes a clip as {@code {type, data}} — {@link FileResourceProvider}'s own on-disk wrapper,
     * so every reader in the library (the file providers, the direct-file fallback, the pack tier,
     * a dropped-file import) accepts it without knowing who wrote it.
     *
     * @return false when it could not be written; the caller reports it, this logs the cause.
     */
    public static boolean write(File file, Clip clip) {
        return write(file, ClipCodec.write(clip));
    }

    /**
     * Writes a document — the baked clip plus its editor-only segment.
     *
     * <p>The segment travels <b>inside</b> the {@code data} compound, where {@code ClipCodec.read}
     * simply does not look for it. So the game loads the file as an ordinary clip and the editor
     * gets its layer back, out of one file, with no version flag and no second reader.
     */
    public static boolean write(File file, ClipDocument document) {
        return write(file, document.toFileTag());
    }

    private static boolean write(File file, CompoundTag data) {
        return AssetFiles.write(ClipResource.INSTANCE, file, data);
    }
}
