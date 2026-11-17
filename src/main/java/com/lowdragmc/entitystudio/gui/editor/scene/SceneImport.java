package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneClips;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditSnapshot;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyDimension;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Where a scene's imports come from, and where it is exported to (doc 65 §10.10): a structure file — {@code .nbt},
 * {@code .schem}, {@code .litematic}, another scene — one of the game's structures, a region of a world. Read off the
 * editor's thread — a file on a worker, the rest on the server's — and handed to the scene to paste.
 */
final class SceneImport {

    /** A region of a world asked for by default: this far round where the player came into the scene from. */
    private static final int REGION_REACH = 16;

    private static final int REGION_BELOW = 8;
    private static final int REGION_ABOVE = 23;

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
                .thenAcceptAsync(ids -> pickStructure(session, server, ids), Minecraft.getInstance());
    }

    private static void pickStructure(SceneSession session, MinecraftServer server, List<ResourceLocation> ids) {
        ModularUI ui = session.editor.getModularUI();
        if (ui == null || ids.isEmpty()) {
            return;
        }
        ResourceLocation[] picked = {ids.getFirst()};
        Dialog dialog = new Dialog();
        dialog.setId("es_scene_import_structure");
        dialog.setTitle("es.scene.import.structure");
        dialog.width(TaffyDimension.length(280));
        var search = new SearchComponentConfigurator<ResourceLocation>(
                "es.scene.import.structure.id",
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
                    for (ResourceLocation id : ids) {
                        if (id.toString().contains(lower)) {
                            found.accept(id);
                        }
                    }
                },
                ResourceLocation::toString,
                UIElementProvider.text(id -> Component.literal(id.toString())));
        search.setId("es_scene_import_structure_id");
        search.layout(l -> l.widthPercent(100));
        dialog.addContent(search);
        dialog.addButton(button("es.scene.import.confirm", "es_scene_import_structure_confirm", () -> {
            dialog.close();
            ResourceLocation id = picked[0];
            read(session, server.submit(() -> reading(() -> SceneClips.structure(server, id))));
        }));
        dialog.addButton(button("es.scene.import.cancel", "es_scene_import_structure_cancel", dialog::close));
        dialog.show(ui);
    }

    /** What the dialog for a world's region starts with: the worlds there are, and where the player came in from. */
    private record Home(List<ResourceKey<Level>> worlds, ResourceKey<Level> world, BlockPos at) {}

    static void world(SceneSession session) {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        var player = Minecraft.getInstance().player;
        if (server == null || player == null) {
            return;
        }
        UUID self = player.getUUID();
        server.submit(() -> {
                    List<ResourceKey<Level>> worlds = new ArrayList<>();
                    for (ServerLevel level : server.getAllLevels()) {
                        if (!(level instanceof SandboxLevel)) {
                            worlds.add(level.dimension());
                        }
                    }
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    SceneEditSnapshot snapshot = owner == null ? null : SceneEditing.snapshot(owner);
                    return snapshot == null
                            ? new Home(worlds, Level.OVERWORLD, BlockPos.ZERO)
                            : new Home(worlds, snapshot.dimension(), BlockPos.containing(snapshot.position()));
                })
                .thenAcceptAsync(home -> pickRegion(session, server, home), Minecraft.getInstance());
    }

    private static void pickRegion(SceneSession session, MinecraftServer server, Home home) {
        ModularUI ui = session.editor.getModularUI();
        if (ui == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        ResourceKey<Level>[] world = new ResourceKey[] {home.world()};
        int[] from = {
            home.at().getX() - REGION_REACH,
            home.at().getY() - REGION_BELOW,
            home.at().getZ() - REGION_REACH
        };
        int[] to = {
            home.at().getX() + REGION_REACH - 1,
            home.at().getY() + REGION_ABOVE,
            home.at().getZ() + REGION_REACH - 1
        };
        boolean[] entities = {true};
        Dialog dialog = new Dialog();
        dialog.setId("es_scene_import_world");
        dialog.setTitle("es.scene.import.world");
        dialog.width(TaffyDimension.length(260));
        UIElement rows = new UIElement();
        rows.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(1));
        var worlds = new SelectorConfigurator<>(
                "es.scene.import.world.dimension",
                () -> world[0],
                value -> {
                    if (value != null) {
                        world[0] = value;
                    }
                },
                home.world(),
                true,
                home.worlds(),
                key -> key.location().toString());
        worlds.setId("es_scene_import_world_dimension");
        rows.addChild(worlds);
        String[] fromKeys = {
            "es.scene.import.world.from_x", "es.scene.import.world.from_y", "es.scene.import.world.from_z"
        };
        String[] toKeys = {"es.scene.import.world.to_x", "es.scene.import.world.to_y", "es.scene.import.world.to_z"};
        for (int axis = 0; axis < 3; axis++) {
            int index = axis;
            rows.addChild(number(fromKeys[axis], () -> from[index], v -> from[index] = v));
        }
        for (int axis = 0; axis < 3; axis++) {
            int index = axis;
            rows.addChild(number(toKeys[axis], () -> to[index], v -> to[index] = v));
        }
        rows.addChild(new BooleanConfigurator(
                "es.scene.import.world.entities", () -> entities[0], v -> entities[0] = v, true, true));
        dialog.addContent(rows);
        dialog.addButton(button("es.scene.import.confirm", "es_scene_import_world_confirm", () -> {
            dialog.close();
            ResourceKey<Level> key = world[0];
            BoundingBox box =
                    BoundingBox.fromCorners(new BlockPos(from[0], from[1], from[2]), new BlockPos(to[0], to[1], to[2]));
            boolean withEntities = entities[0];
            // read once its chunks have their entities: the world was left behind, and they unloaded with it
            read(
                    session,
                    server.submit(() -> {
                                ServerLevel level = server.getLevel(key);
                                return level == null
                                        ? CompletableFuture.<SceneClip>failedFuture(new SceneClips.Refused(
                                                Component.translatable("es.scene.import.sandbox")))
                                        : SceneClips.regionWhenLoaded(level, box, withEntities);
                            })
                            .thenCompose(Function.identity()));
        }));
        dialog.addButton(button("es.scene.import.cancel", "es_scene_import_world_cancel", dialog::close));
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

    private static NumberConfigurator number(
            String name, Supplier<Integer> read, java.util.function.IntConsumer write) {
        var row = new NumberConfigurator(name, read::get, value -> write.accept(value.intValue()), 0, true);
        row.setRange(-30_000_000, 30_000_000);
        row.setId(name.replace('.', '_'));
        return row;
    }

    private static Button button(String text, String id, Runnable click) {
        Button button = new Button();
        button.setText(text).setOnClick(e -> click.run());
        button.setId(id);
        return button;
    }
}
