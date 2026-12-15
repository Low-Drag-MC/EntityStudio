package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.ScenePaste;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneClips;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SchematicFormats;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Importing into a scene (doc 65 §10.10): the import and export file dialogs, a {@code .schem} pasted as one History
 * step that undoes, and a scene made from the current world, also in place of or beside a scene being edited.
 */
@LDLRegisterClient(
        name = "es_scene_import",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SceneImportScenario implements UIScenario {

    private static final String FILE = "uitest_scene_import.schem";
    private static final String HOME = "es.scene_import.home";
    private static final String ANCHOR = "es.scene_import.anchor";
    private static final String AT = "es.scene_import.at";
    private static final String FIRST = "es.scene_import.first";
    private static final String SECOND = "es.scene_import.second";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "scene")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    private static Path file() {
        return new File(new File(Minecraft.getInstance().gameDirectory, "schematics"), FILE).toPath();
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("write a .schem to import", ctx -> {
            try {
                Files.createDirectories(file().getParent());
                NbtIo.writeCompressed(
                        SchematicFormats.toSponge(
                                twoByTwo(),
                                SharedConstants.getCurrentVersion()
                                        .getDataVersion()
                                        .getVersion()),
                        file());
            } catch (Exception e) {
                ctx.require("written: " + e, false);
            }
        });
        s.teardown("delete what this wrote", ctx -> {
            try {
                Files.deleteIfExists(file());
            } catch (Exception e) {
                ctx.log("could not delete " + file());
            }
        });
        s.teardownServer(
                "out of any edit level",
                sc -> com.lowdragmc.entitystudio.runtime.scene.SceneEditing.close(sc.player()));
        EsUiTest.openEditor(s);

        s.step("remember where the player is", ctx -> ctx.put(HOME, level()))
                .step("a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil("in its edit level", ctx -> inLevel() && !level().equals(ctx.get(HOME)))
                .settleMs(300);

        s.group("Import File… opens a file dialog", g -> g.step(
                        "press it", ctx -> press(ctx, "#es_scene_view_import_file"))
                .waitUntil("a file dialog", ctx -> fileDialog(ctx) != null)
                .settleMs(200)
                .screenshot("01_import_file_dialog")
                .step("close it", ctx -> fileDialog(ctx).close())
                .waitUntil("closed", ctx -> fileDialog(ctx) == null));

        s.group("a .schem read is on its way in, drawn where it would go", g -> g.step("read it", ctx -> {
                    MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
                    SceneClip clip = ServerSide.read(
                            () -> {
                                try {
                                    return SceneClips.read(server, file());
                                } catch (SceneClips.Refused refused) {
                                    return null;
                                }
                            },
                            10_000);
                    ctx.require("read", clip != null);
                    session().startPaste(clip);
                })
                .waitUntil("its Paste rows in the scene's view", ctx -> !ctx.query()
                        .select("#es_scene_view_paste_confirm")
                        .list()
                        .isEmpty())
                .check("its blocks drawn", ctx -> session().paste().ghost().drawsBlocks())
                .settleMs(300)
                .waitUntil("the Paste rows fit their words", ctx -> EsUiTest.fitsItsWords(ctx, sceneView(ctx)))
                .screenshot("02_on_its_way_in"));

        s.group("Paste: one step of the History, its armor stand with it; undone", g -> g.step(
                        "remember where it goes", ctx -> {
                            ScenePaste paste = session().paste();
                            ctx.put(ANCHOR, paste.anchor());
                        })
                .step("Paste", ctx -> press(ctx, "#es_scene_view_paste_confirm"))
                .waitUntil("done: the rows gone", ctx -> session().paste() == null)
                .waitUntil("the stone where its corner is", ctx -> Minecraft.getInstance()
                        .level
                        .getBlockState(ctx.<BlockPos>get(ANCHOR))
                        .is(Blocks.STONE))
                .waitUntil("its armor stand with it", ctx -> standAt(ctx) != null)
                .waitUntil(
                        "one step, called a paste of it",
                        ctx -> EsUiTest.editor(ctx).historyView.getCurrentHistory() != null
                                && EsUiTest.editor(ctx)
                                        .historyView
                                        .getCurrentHistory()
                                        .name()
                                        .getString()
                                        .equals(Component.translatable("es.scene.history.paste", "uitest_scene_import")
                                                .getString()))
                .settleMs(300)
                .waitUntil("the Import rows fit their words", ctx -> EsUiTest.fitsItsWords(ctx, sceneView(ctx)))
                .screenshot("03_pasted")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("the stone gone", ctx -> !Minecraft.getInstance()
                        .level
                        .getBlockState(ctx.<BlockPos>get(ANCHOR))
                        .is(Blocks.STONE))
                .waitUntil("the armor stand gone", ctx -> standAt(ctx) == null));

        s.group("Export… opens a file dialog", g -> g.step("press it", ctx -> press(ctx, "#es_scene_view_export"))
                .waitUntil("a file dialog", ctx -> fileDialog(ctx) != null)
                .step("close it", ctx -> fileDialog(ctx).close())
                .waitUntil("closed", ctx -> fileDialog(ctx) == null)
                .step("close the scene", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME)) && placed()));

        s.group("a scene from the current world: a copy of it, the bounds round where the player stands", g -> g.step(
                        "remember where",
                        ctx -> ctx.put(AT, Minecraft.getInstance().player.blockPosition()))
                .step("File → New → Scene → From the Current World", ctx -> {
                    ESEditor editor = EsUiTest.editor(ctx);
                    editor.loadProject(ESSceneProject.fromWorld(), null);
                })
                .waitUntil(
                        "in a copy of the world",
                        ctx -> inLevel() && Sandboxes.is(level(), SandboxPurpose.SCENE_EDIT) && placed())
                .check(
                        "where they stood",
                        ctx -> Minecraft.getInstance().player.blockPosition().equals(ctx.get(AT)))
                .check("the bounds round them", ctx -> {
                    BlockPos at = ctx.get(AT);
                    BoundingBox bounds = session().project.settings().bounds();
                    return bounds.getXSpan() == 32 && bounds.getZSpan() == 32 && bounds.isInside(at);
                })
                .check("unsaved: what the copy has is in no file", ctx -> EsUiTest.editor(ctx)
                        .isCurrentProjectDirty())
                .waitUntil("its status says it is a copy of the world", ctx -> {
                    var status = ctx.query().select("#es_scene_view_status").list();
                    return !status.isEmpty()
                            && status.getFirst().element() instanceof Label label
                            && label.getText()
                                    .getString()
                                    .equals(Component.translatable("es.scene.status.world_copy")
                                            .getString());
                })
                .settleMs(300)
                .screenshot("04_from_the_world")
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME)) && placed()));

        s.group(
                "from the current world in place of a scene being edited: from where they came from, by itself",
                g -> g.step(
                                "remember where",
                                ctx -> ctx.put(
                                        AT, Minecraft.getInstance().player.blockPosition()))
                        .step("a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                        .waitUntil("in its edit level", ctx -> inLevel() && !level().equals(ctx.get(HOME)))
                        .step("From the Current World", ctx -> EsUiTest.editor(ctx)
                                .loadProject(ESSceneProject.fromWorld(), null))
                        .waitUntil(
                                "asked where to open it",
                                ctx -> ctx.query().type(Dialog.class).count() > 0)
                        .step("in this editor", ctx -> press(ctx, dialogButton(ctx, 1)))
                        .waitUntil(
                                "asked whether to save the one being edited: Save, Don't Save, Cancel",
                                ctx -> ctx.query().type(Dialog.class).count() > 0 && dialogButtons(ctx) == 3)
                        .step("don't save", ctx -> press(ctx, dialogButton(ctx, 1)))
                        .timeoutMs(15_000)
                        .waitUntil(
                                "in a copy of the world, nothing pressed",
                                ctx -> inLevel()
                                        && Sandboxes.is(level(), SandboxPurpose.SCENE_EDIT)
                                        && statusIs(ctx, "es.scene.status.world_copy")
                                        && placed())
                        .check(
                                "standing where they came from, the bounds round it",
                                ctx -> Minecraft.getInstance()
                                                .player
                                                .blockPosition()
                                                .equals(ctx.get(AT))
                                        && session().project.settings().bounds().isInside(ctx.get(AT)))
                        .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                        .waitUntil(
                                "home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME)) && placed()));

        s.group(
                "from the current world in a new editor: waits for the one being edited, then goes by itself",
                g -> g.step("remember where, and a new scene", ctx -> {
                            ctx.put(AT, Minecraft.getInstance().player.blockPosition());
                            ctx.put(FIRST, EsUiTest.editor(ctx));
                            EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null);
                        })
                        .waitUntil("in its edit level", ctx -> inLevel() && !level().equals(ctx.get(HOME)))
                        .step("From the Current World", ctx -> EsUiTest.editor(ctx)
                                .loadProject(ESSceneProject.fromWorld(), null))
                        .waitUntil(
                                "asked where to open it",
                                ctx -> ctx.query().type(Dialog.class).count() > 0)
                        .step("in a new editor", ctx -> press(ctx, dialogButton(ctx, 0)))
                        .waitUntil(
                                "a second editor shows it, waiting: told another scene is being edited",
                                ctx -> ESEditor.current() != ctx.get(FIRST)
                                        && session() != null
                                        && session().busy()
                                        && ctx.query().type(Dialog.class).count() > 0)
                        .step("ok", ctx -> press(ctx, dialogButton(ctx, 0)))
                        .waitUntil(
                                "its status says it starts by itself, and offers nothing to press",
                                ctx -> statusIs(ctx, "es.scene.status.from_world_waits") && !enterShown(ctx))
                        .settleMs(200)
                        .screenshot("05_from_the_world_waits")
                        .step("remember the second, back to the first and close its scene", ctx -> {
                            ctx.put(SECOND, ESEditor.current());
                            ESEditor first = ctx.get(FIRST);
                            first.getWindow().showEditor(first);
                            first.closeCurrentProject(false, null);
                        })
                        .timeoutMs(15_000)
                        .waitUntil("the second in a copy of the world, nothing pressed", ctx -> {
                            ESEditor second = ctx.get(SECOND);
                            SceneSession waited =
                                    second.getCurrentProject() instanceof ESSceneProject scene ? scene.session() : null;
                            return waited != null
                                    && waited.inLevel()
                                    && SceneEditState.editing()
                                    && Sandboxes.is(level(), SandboxPurpose.SCENE_EDIT)
                                    && placed();
                        })
                        .waitUntil(
                                "the second editor still there, on screen, showing it",
                                ctx -> ESEditor.current() == ctx.get(SECOND)
                                        && ctx.<ESEditor>get(SECOND).isOnScreen())
                        .check(
                                "standing where they came from, the bounds round it",
                                ctx -> Minecraft.getInstance()
                                                .player
                                                .blockPosition()
                                                .equals(ctx.get(AT))
                                        && ((ESSceneProject) ctx.<ESEditor>get(SECOND)
                                                        .getCurrentProject())
                                                .settings()
                                                .bounds()
                                                .isInside(ctx.get(AT)))
                        .step("close it", ctx -> {
                            ESEditor second = ctx.get(SECOND);
                            second.getWindow().showEditor(second);
                            second.closeCurrentProject(false, null);
                        })
                        .waitUntil(
                                "home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME)) && placed()));
    }

    private static boolean statusIs(TestContext ctx, String key) {
        return inView(ctx, "es_scene_view_status") instanceof Label label
                && label.getText()
                        .getString()
                        .equals(Component.translatable(key).getString());
    }

    private static boolean enterShown(TestContext ctx) {
        UIElement enter = inView(ctx, "es_scene_view_enter");
        return enter != null && enter.isDisplayed();
    }

    /** The element {@code id} of the scene view of the editor on screen: every editor's has its own. */
    @Nullable
    private static UIElement inView(TestContext ctx, String id) {
        SceneSession session = session();
        if (session == null) {
            return null;
        }
        var found = ctx.query()
                .withId(id)
                .where(element -> {
                    for (UIElement at = element; at != null; at = at.getParent()) {
                        if (at == session.view) {
                            return true;
                        }
                    }
                    return false;
                })
                .list();
        return found.isEmpty() ? null : found.getFirst().element();
    }

    private static int dialogButtons(TestContext ctx) {
        var dialogs = ctx.query().type(Dialog.class).list();
        return dialogs.isEmpty()
                ? 0
                : ((Dialog) dialogs.getLast().element())
                        .buttonContainer
                        .getChildren()
                        .size();
    }

    private static UIElement dialogButton(TestContext ctx, int index) {
        var dialogs = ctx.query().type(Dialog.class).list();
        ctx.require("a dialog is up", !dialogs.isEmpty());
        Dialog dialog = (Dialog) dialogs.getLast().element();
        return dialog.buttonContainer.getChildren().get(index);
    }

    private static void press(TestContext ctx, UIElement element) {
        var bounds = ElementBounds.of(element);
        ctx.input().moveTo(bounds.centerX(), bounds.centerY());
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
    }

    /** Two by one by two: stone, stairs, an empty chest and air, with an armor stand in the air. */
    private static CompoundTag twoByTwo() {
        CompoundTag structure = new CompoundTag();
        NbtUtils.addCurrentDataVersion(structure);
        structure.put("size", ints(2, 1, 2));
        ListTag palette = new ListTag();
        palette.add(NbtUtils.writeBlockState(Blocks.STONE.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.OAK_STAIRS.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.CHEST.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.AIR.defaultBlockState()));
        structure.put("palette", palette);
        ListTag blocks = new ListTag();
        int[][] cells = {{0, 0, 0, 0}, {1, 0, 0, 1}, {0, 0, 1, 2}, {1, 0, 1, 3}};
        for (int[] cell : cells) {
            CompoundTag block = new CompoundTag();
            block.put("pos", ints(cell[0], cell[1], cell[2]));
            block.putInt("state", cell[3]);
            if (cell[3] == 2) {
                CompoundTag chest = new CompoundTag();
                chest.putString("id", "minecraft:chest");
                block.put("nbt", chest);
            }
            blocks.add(block);
        }
        structure.put("blocks", blocks);
        CompoundTag stand = new CompoundTag();
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(1.5));
        pos.add(DoubleTag.valueOf(0));
        pos.add(DoubleTag.valueOf(1.5));
        stand.put("pos", pos);
        stand.put("blockPos", ints(1, 0, 1));
        CompoundTag standSave = new CompoundTag();
        standSave.putString("id", "minecraft:armor_stand");
        stand.put("nbt", standSave);
        ListTag entities = new ListTag();
        entities.add(stand);
        structure.put("entities", entities);
        return structure;
    }

    private static ListTag ints(int x, int y, int z) {
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(x));
        list.add(IntTag.valueOf(y));
        list.add(IntTag.valueOf(z));
        return list;
    }

    @Nullable
    private static ArmorStand standAt(TestContext ctx) {
        BlockPos corner = ctx.get(ANCHOR);
        var found = Minecraft.getInstance()
                .level
                .getEntitiesOfClass(
                        ArmorStand.class,
                        new AABB(corner).expandTowards(2, 2, 2).inflate(0.5));
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The scene open in the editor on screen; null while the editor is put away for a trip. */
    @Nullable
    private static SceneSession session() {
        ESEditor editor = ESEditor.current();
        return editor == null ? null : editor.sceneSession();
    }

    private static UIElement sceneView(TestContext ctx) {
        var found = ctx.query().select("#es_scene_view").list();
        ctx.require("the scene's view is there", !found.isEmpty());
        return found.getFirst().element();
    }

    private static ResourceKey<Level> level() {
        return Minecraft.getInstance().level.dimension();
    }

    /**
     * The player stands where the server has them. A player arriving in a level stands at the origin until the server's
     * word of where comes, which can be a tick or more after the level itself.
     */
    private static boolean placed() {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return false;
        }
        UUID self = player.getUUID();
        BlockPos there = ServerSide.read(
                () -> {
                    ServerPlayer onServer = server.getPlayerList().getPlayer(self);
                    return onServer == null ? null : onServer.blockPosition();
                },
                1_000);
        return player.blockPosition().equals(there);
    }

    private static boolean inLevel() {
        ESEditor editor = ESEditor.current();
        SceneSession session = editor == null ? null : editor.sceneSession();
        return SceneEditState.editing()
                && session != null
                && session.inLevel()
                && ClientSceneEditing.editing() == session;
    }

    /** The file dialog open, by one of its tool buttons; null when none is. */
    @Nullable
    private static Dialog fileDialog(TestContext ctx) {
        var found = ctx.query().select(".__file-dialog_jump-to__").list();
        if (found.isEmpty()) {
            return null;
        }
        UIElement at = found.getFirst().element();
        while (at != null && !(at instanceof Dialog)) {
            at = at.getParent();
        }
        return (Dialog) at;
    }

    private static void press(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        ctx.require(selector + " is there", !found.isEmpty());
        var bounds = ElementBounds.of(found.getFirst().element());
        ctx.input().moveTo(bounds.centerX(), bounds.centerY());
        ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
    }
}
