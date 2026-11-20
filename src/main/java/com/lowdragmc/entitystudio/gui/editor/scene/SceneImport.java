package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneClips;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.TaffyDimension;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Where a scene's imports come from, and where it is exported to (doc 65 §10.10): a structure file — {@code .nbt},
 * {@code .schem}, {@code .litematic}, another scene — or one of the game's structures. Read off the editor's thread — a
 * file on a worker, a structure on the server's — and handed to the scene to paste. A region of a world is no longer
 * asked for here by its corners (doc 65 §10.11): it comes back as a box drawn in the world, with the selection tools.
 */
final class SceneImport {

    private SceneImport() {}

    /** Where structure files are looked for and written: the {@code schematics} folder, as Litematica keeps it. */
    static File folder() {
        return new File(Minecraft.getInstance().gameDirectory, "schematics");
    }

    private interface Reading {
        SceneClip read() throws SceneClips.Refused;
    }

    /** {@code reading} as a future's work, a refusal its failure. */
    private static SceneClip reading(Reading reading) {
        try {
            return reading.read();
        } catch (SceneClips.Refused refused) {
            throw new CompletionException(refused);
        }
    }

    static void file(SceneSession session) {
        ModularUI ui = session.editor.getModularUI();
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (ui == null || server == null) {
            return;
        }
        Dialog.showFileDialog(
                        "es.scene.import.file",
                        folder(),
                        true,
                        Dialog.suffixFilter(
                                SceneClips.NBT, SceneClips.SCHEM, SceneClips.LITEMATIC, SceneFile.EXTENSION),
                        file -> {
                            if (file != null && file.isFile()) {
                                // a file is read on a worker: a big one takes a while, and needs nothing of the world
                                read(
                                        session,
                                        CompletableFuture.supplyAsync(
                                                () -> reading(() -> SceneClips.read(server, file.toPath())),
                                                Util.backgroundExecutor()));
                            }
                        })
                .show(ui);
    }

    static void structure(SceneSession session) {
        ModularUI ui = session.editor.getModularUI();
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (ui == null || server == null) {
            return;
        }
        server.submit(() -> SceneClips.structures(server))
                .thenAcceptAsync(
                        ids -> pick(
                                session,
                                ids,
                                "es_scene_import_structure",
                                "es.scene.import.structure",
                                "es.scene.import.structure.id",
                                id -> read(
                                        session, server.submit(() -> reading(() -> SceneClips.structure(server, id))))),
                        Minecraft.getInstance());
    }

    /**
     * Another scene of the project, as it was last saved: what its bounds hold and its objects — anchors and marks as
     * they are — pasted as a structure is, as a copy that is this scene's from then on (doc 65 §10.20).
     */
    static void scene(SceneSession session) {
        ModularUI ui = session.editor.getModularUI();
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (ui == null || server == null) {
            return;
        }
        List<ResourceLocation> scenes = SceneLoader.list();
        if (scenes.isEmpty()) {
            session.tell(Component.translatable("es.scene.import.scene.none"));
            return;
        }
        pick(
                session,
                scenes,
                "es_scene_import_scene",
                "es.scene.import.scene",
                "es.scene.import.scene.id",
                id -> read(
                        session,
                        CompletableFuture.supplyAsync(
                                () -> reading(() -> SceneClips.scene(server, id)), Util.backgroundExecutor())));
    }

    /** A searchable list of {@code ids}, one picked to be read and pasted. */
    private static void pick(
            SceneSession session,
            List<ResourceLocation> ids,
            String id,
            String title,
            String label,
            Consumer<ResourceLocation> chosen) {
        ModularUI ui = session.editor.getModularUI();
        if (ui == null || ids.isEmpty()) {
            return;
        }
        ResourceLocation[] picked = {ids.getFirst()};
        Dialog dialog = new Dialog();
        dialog.setId(id);
        dialog.setTitle(title);
        dialog.width(TaffyDimension.length(280));
        var search = new SearchComponentConfigurator<ResourceLocation>(
                label,
                () -> picked[0],
                value -> {
                    if (value != null) {
                        picked[0] = value;
                    }
                },
                ids.getFirst(),
                true,
                (word, found) -> {
                    String lower = word.toLowerCase(Locale.ROOT);
                    for (ResourceLocation each : ids) {
                        if (each.toString().contains(lower)) {
                            found.accept(each);
                        }
                    }
                },
                ResourceLocation::toString,
                UIElementProvider.text(value -> Component.literal(value.toString())));
        search.setId(id + "_id");
        search.layout(l -> l.widthPercent(100));
        dialog.addContent(search);
        dialog.addButton(button("es.scene.import.confirm", id + "_confirm", () -> {
            dialog.close();
            chosen.accept(picked[0]);
        }));
        dialog.addButton(button("es.scene.import.cancel", id + "_cancel", dialog::close));
        dialog.show(ui);
    }

    /** The scene as its edit level has it, written as a {@code .nbt} or a {@code .schem}, by the name typed. */
    static void export(SceneSession session, String name) {
        ModularUI ui = session.editor.getModularUI();
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        var player = Minecraft.getInstance().player;
        if (ui == null || server == null || player == null) {
            return;
        }
        UUID self = player.getUUID();
        Dialog.showFileDialog(
                        "es.scene.export",
                        folder(),
                        false,
                        new File(folder(), name + SceneClips.SCHEM),
                        Dialog.suffixFilter(SceneClips.NBT, SceneClips.SCHEM),
                        file -> {
                            if (file == null) {
                                return;
                            }
                            String chosen = file.getName().toLowerCase(Locale.ROOT);
                            Path path = chosen.endsWith(SceneClips.NBT) || chosen.endsWith(SceneClips.SCHEM)
                                    ? file.toPath()
                                    : file.toPath().resolveSibling(file.getName() + SceneClips.SCHEM);
                            server.submit(() -> {
                                        ServerPlayer owner =
                                                server.getPlayerList().getPlayer(self);
                                        return owner == null
                                                ? Component.translatable("es.scene.paste.away")
                                                : SceneEditing.export(owner, path);
                                    })
                                    .whenCompleteAsync(
                                            (refused, failed) -> session.tell(
                                                    failed != null
                                                            ? Component.translatable("es.scene.refused.failed")
                                                            : refused != null
                                                                    ? refused
                                                                    : Component.translatable(
                                                                            "es.scene.export.done",
                                                                            path.getFileName()
                                                                                    .toString())),
                                            Minecraft.getInstance());
                        })
                .show(ui);
    }

    /**
     * What was read handed to the scene, back on the editor's thread: pasted, or why not told — whatever went wrong,
     * running out of memory on a file too big for it too.
     */
    private static void read(SceneSession session, CompletableFuture<SceneClip> reading) {
        reading.whenCompleteAsync(
                (clip, failed) -> {
                    Throwable why = failed instanceof CompletionException && failed.getCause() != null
                            ? failed.getCause()
                            : failed;
                    if (clip != null) {
                        session.startPaste(clip);
                    } else if (why instanceof SceneClips.Refused refused) {
                        session.tell(refused.reason());
                    } else {
                        EntityStudio.LOGGER.error("[es] reading what a scene imports failed", why);
                        session.tell(Component.translatable("es.scene.refused.failed"));
                    }
                },
                Minecraft.getInstance());
    }

    private static Button button(String text, String id, Runnable click) {
        Button button = new Button();
        button.setText(text).setOnClick(e -> click.run());
        button.setId(id);
        return button;
    }
}
