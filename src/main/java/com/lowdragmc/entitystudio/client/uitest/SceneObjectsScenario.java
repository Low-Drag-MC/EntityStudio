package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.simulation.GameView;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeCopy;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeEntityInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.RuntimeObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.StructuredTagEditor;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Switch;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>A scene's objects</b> (doc 65 §10.8): a prefab dragged in from the Resources panel is put in the scene, a step of
 * the History that undoes and redoes; deleted, undone, it comes back; saved, the scene opened again has it; and Play
 * runs a copy of the scene with it, Stop going back to editing it, frozen as it was.
 */
@LDLRegisterClient(
        name = "es_scene_objects",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SceneObjectsScenario implements UIScenario {

    private static final ResourceLocation SCENE = ResourceLocation.fromNamespaceAndPath("es", "uitest_scene_objects");
    private static final String PREFAB = "es.scene_objects.prefab";
    private static final String HOME = "es.scene_objects.home";
    private static final String LEVEL = "es.scene_objects.level";
    private static final String BODY = "es.scene_objects.body";
    private static final String PIG = "es.scene_objects.pig";
    private static final String PIG_X = "es.scene_objects.pig_x";
    private static final String ENTRIES = "es.scene_objects.entries";
    private static final String INSPECTOR = "es.scene_objects.inspector";
    private static final String UNFOLDED = "es.scene_objects.unfolded";
    private static final String CAMERA = "es.scene_objects.camera";
    private static final String TREE = "es.scene_objects.tree";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "scene")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("write a prefab to put in: a lamp with a value to set, its speed 1", ctx -> {
            ESObject lamp = new ESObject("Lamp");
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(1f);
            lamp.addComponent(walk);
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_scene_lamp", lamp));
        });
        s.teardown("delete what this wrote", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            for (File file :
                    new File[] {SceneLoader.fileFor(SCENE), prefab == null ? null : PrefabLoader.fileFor(prefab)}) {
                if (file != null && file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
        s.teardownServer("out of any simulation and edit level", sc -> SceneEditing.close(sc.player()));
        EsUiTest.openEditor(s);

        s.step("remember where the player is", ctx -> ctx.put(HOME, level()))
                .step("a new scene", ctx -> EsUiTest.editor(ctx).loadProject(new ESSceneProject(), null))
                .waitUntil("in its edit level, the editor back", ctx -> inLevel(ctx) && !level().equals(ctx.get(HOME)))
                .step("remember the edit level", ctx -> ctx.put(LEVEL, level()))
                .settleMs(300);

        s.group(
                "a prefab dragged in from the Resources panel goes in the scene",
                g -> g.step(
                        "arm a drag of the prefab's file, as the Resources panel's own",
                        ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(PREFAB)), "prefab")));
        EsUiTest.drag(
                s,
                "drag it onto the ground in the picture",
                ctx -> {
                    var source = ElementBounds.of(element(ctx, EsUiTest.DRAG_SOURCE));
                    return new float[] {source.centerX(), source.centerY()};
                },
                ctx -> pictureXY(ctx, 0.5, 0.75));
        s.timeoutMs(5_000)
                .waitUntil("asked how it goes in", ctx -> !ctx.query()
                        .select("#es_simulation_mount_confirm")
                        .list()
                        .isEmpty())
                .step("put it in", ctx -> press(ctx, "#es_simulation_mount_confirm"))
                .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                        .removeSelf());
        s.timeoutMs(10_000)
                .waitUntil("a body wearing it in the edit level", ctx -> {
                    Entity body = carrying(ctx);
                    if (body != null) {
                        ctx.put(BODY, body.getUUID());
                    }
                    return body != null;
                })
                .waitUntil(
                        "putting it in a step of the History, named for the prefab",
                        ctx -> historyIs(ctx, "es.scene.history.place", "uitest_scene_lamp"))
                .settleMs(300)
                .screenshot("01_placed")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("it is gone", ctx -> carrying(ctx) == null)
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .waitUntil("back, the same object", ctx -> sameBody(ctx));

        s.group("deleted, and undone", g -> g.step(
                        "delete it, as its Delete does",
                        ctx -> ClientSimulation.requestRemove(carrying(ctx).getId()))
                .waitUntil("it is gone", ctx -> carrying(ctx) == null)
                .waitUntil(
                        "taking it out a step", ctx -> historyIs(ctx, "es.scene.history.remove", "uitest_scene_lamp"))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("back, the same object", ctx -> sameBody(ctx)));

        s.group("Add Entity in Runtime puts down an entity of any type", g -> g.step(
                        "the Runtime pane forward", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView))
                .settleMs(300)
                .step("press its +", ctx -> press(ctx, "#es_runtime_add_entity"))
                .waitUntil("asked which type", ctx -> !ctx.query()
                        .select("#es_add_entity_dialog")
                        .list()
                        .isEmpty())
                .settleMs(300)
                .screenshot("02_add_entity")
                .step("add the pig it offers", ctx -> press(ctx, "#es_add_entity_confirm"))
                .waitUntil("a pig in the edit level", ctx -> {
                    Pig pig = pig();
                    if (pig != null) {
                        ctx.put(PIG, pig.getUUID());
                    }
                    return pig != null;
                })
                .waitUntil("listed in Runtime, and selected", ctx -> {
                    Pig pig = pig();
                    var runtime = EsUiTest.editor(ctx).runtime;
                    return pig != null
                            && runtime.showsRowForTests(DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING)
                                    .entity(pig.getId()))
                            && runtime.selectedEntity() == pig;
                })
                .waitUntil(
                        "putting it down a step of the History",
                        ctx -> historyIs(
                                ctx,
                                "es.scene.history.place",
                                Component.translatable(EntityType.PIG.getDescriptionId())
                                        .getString()))
                .settleMs(300)
                .screenshot("03_pig_added")
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("it is gone", ctx -> pig() == null)
                .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .waitUntil("back, the same pig", ctx -> samePig(ctx)));

        s.group("its NBT in the Inspector: changed as a draft, given by Apply, a step that undoes", g -> g.step(
                        "select it in Runtime",
                        ctx -> EsUiTest.editor(ctx).runtime.select(pig()))
                .timeoutMs(5_000)
                .waitUntil("the Inspector on it, its data read from the server: Health there, no UUID", ctx -> {
                    CompoundTag data = shownData(ctx);
                    return data != null && data.contains("Health") && !data.contains(Entity.UUID_TAG);
                })
                .waitUntil("unfolded from the start: its Health row drawn", ctx -> dataField(ctx, "Health") != null)
                .settleMs(300)
                .screenshot("03_pig_data")
                .step("note the History", ctx -> ctx.put(ENTRIES, undoCount(ctx)))
                .step("3 typed into its Health field", ctx -> {
                    TextField field = dataField(ctx, "Health");
                    field.focus();
                    field.setText("3.0", true);
                })
                .frames(20)
                .check(
                        "only a draft: the server's pig whole, Apply there to press",
                        ctx -> serverHealth() == 10f && applyButton(ctx).isActive())
                .step("Apply", ctx -> press(ctx, "#es_runtime_entity_data_apply"))
                .waitUntil("the server's pig at 3", ctx -> serverHealth() == 3f)
                .waitUntil(
                        "one step for it",
                        ctx -> historyIs(
                                        ctx,
                                        "es.scene.history.change",
                                        Component.translatable(EntityType.PIG.getDescriptionId())
                                                .getString())
                                && undoCount(ctx) == ctx.<Integer>get(ENTRIES) + 1)
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("the server's pig whole again", ctx -> serverHealth() == 10f)
                .waitUntil(
                        "the Inspector on the pig made again, its data read again: whole",
                        ctx -> shownData(ctx) != null
                                && shownData(ctx).getFloat("Health") == 10f
                                && inspected(ctx).entity() == pig()));

        s.group("an entry added to its data: named, given its value, applied", g -> {
            g.step("right-click the data's top row", ctx -> clickOn(ctx, rootSummary(ctx), Keys.MOUSE_RIGHT));
            EsUiTest.hoverMenuBranch(g, "open Add", "Add");
            EsUiTest.clickMenuLeaf(g, "Add a Boolean", "Boolean");
            g.waitUntil(
                            "a new entry shown, its name being typed, scrolled to",
                            ctx -> renaming(ctx) != null && inView(ctx, renaming(ctx)))
                    .settleMs(200)
                    .screenshot("03b_naming_an_entry")
                    .step("named NoAI", ctx -> renaming(ctx).setText("NoAI", false))
                    .key(GLFW.GLFW_KEY_ENTER)
                    .waitUntil(
                            "in the draft as NoAI, off, its row drawn",
                            ctx -> draft(ctx).contains("NoAI")
                                    && draft(ctx).getByte("NoAI") == 0
                                    && dataRow(ctx, "NoAI") != null)
                    .step(
                            "switched on",
                            ctx -> clickOn(ctx, rowPart(dataRow(ctx, "NoAI"), Switch.class), Keys.MOUSE_LEFT))
                    .waitUntil(
                            "on in the draft, its switch drawn on",
                            ctx -> draft(ctx).getByte("NoAI") == 1
                                    && rowPart(dataRow(ctx, "NoAI"), Switch.class) instanceof Switch on
                                    && on.getValue())
                    .step("Apply", ctx -> press(ctx, "#es_runtime_entity_data_apply"))
                    .waitUntil(
                            "the server's pig without AI",
                            ctx -> serverPig() != null && serverPig().isNoAi())
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "with it again",
                            ctx -> serverPig() != null && !serverPig().isNoAi());
        });

        s.group("an element added to a list in its data, applied", g -> {
            g.waitUntil(
                            "the Inspector read again, on the pig",
                            ctx -> shownData(ctx) != null
                                    && inspected(ctx).entity() == pig()
                                    && !applyButton(ctx).isActive())
                    .step("Paste SNBT of {Tags:[\"a\"],es_unknown:1b}, an entry no pig keeps", ctx -> inspected(ctx)
                            .pasteSnbt("{Tags:[\"a\"],es_unknown:1b}"))
                    .waitUntil("a draft to apply", ctx -> applyButton(ctx).isActive())
                    .step("Apply", ctx -> press(ctx, "#es_runtime_entity_data_apply"))
                    .waitUntil(
                            "the server's pig tagged a",
                            ctx -> serverPig() != null && serverPig().getTags().equals(Set.of("a")))
                    .waitUntil(
                            "read back: the entry it did not keep gone from the editor, its Tags row drawn",
                            ctx -> shownData(ctx) != null
                                    && !shownData(ctx).contains("es_unknown")
                                    && dataRow(ctx, "Tags") != null
                                    && !applyButton(ctx).isActive())
                    .step(
                            "its Tags row scrolled into view",
                            ctx -> dataEditor(ctx).scrollerView.scrollToChild(dataRow(ctx, "Tags")))
                    .frames(2)
                    .step(
                            "right-click it",
                            ctx -> clickOn(ctx, rowPart(dataRow(ctx, "Tags"), Label.class), Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Add a String", "Add String");
            g.waitUntil(
                            "a second element shown, scrolled to",
                            ctx -> dataField(ctx, "[1]") != null && inView(ctx, dataField(ctx, "[1]")))
                    .step("b typed into it", ctx -> {
                        TextField field = dataField(ctx, "[1]");
                        field.focus();
                        field.setText("b", true);
                    })
                    .step("Apply", ctx -> press(ctx, "#es_runtime_entity_data_apply"))
                    .waitUntil(
                            "the server's pig tagged a and b",
                            ctx -> serverPig() != null && serverPig().getTags().equals(Set.of("a", "b")))
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "untagged again: both applies one step, as changes to one object in a row are",
                            ctx -> serverPig() != null && serverPig().getTags().isEmpty());
        });

        s.group(
                "moved and handed a carrot by its data: this client's frozen copy sent again, the Inspector kept on it"
                        + " as it was, undone at once",
                g -> g.waitUntil(
                                "the Inspector read again, on the pig, frozen",
                                ctx -> shownData(ctx) != null
                                        && inspected(ctx).entity() == pig()
                                        && !applyButton(ctx).isActive()
                                        && pig().level().tickRateManager().isEntityFrozen(pig()))
                        .step("remember where this client's copy stands, and the Inspector", ctx -> {
                            ctx.put(PIG_X, pig().getX());
                            ctx.put(INSPECTOR, inspected(ctx));
                        })
                        .step("Paste SNBT of a carrot in its hand", ctx -> inspected(ctx)
                                .pasteSnbt("{HandItems:[{id:\"minecraft:carrot\",count:1},{}]}"))
                        .step("its Pos unfolded", ctx -> dataEditor(ctx)
                                .setExpanded(StructuredTagEditor.ROOT_PATH + ".Pos", true))
                        .waitUntil("its X drawn", ctx -> dataField(ctx, "[0]") != null)
                        .step("two blocks on typed into its X", ctx -> {
                            TextField field = dataField(ctx, "[0]");
                            field.focus();
                            field.setText(Double.toString(ctx.<Double>get(PIG_X) + 2), true);
                        })
                        .waitUntil(
                                "a draft to apply, the server's pig not moved",
                                ctx -> applyButton(ctx).isActive()
                                        && Math.abs(serverX() - ctx.<Double>get(PIG_X)) < 1e-6)
                        .step("Apply", ctx -> press(ctx, "#es_runtime_entity_data_apply"))
                        .waitUntil(
                                "the server's pig two blocks on",
                                ctx -> Math.abs(serverX() - ctx.<Double>get(PIG_X) - 2) < 1e-6)
                        .waitUntil(
                                "this client's copy, frozen, there too",
                                ctx -> pig() != null && Math.abs(pig().getX() - ctx.<Double>get(PIG_X) - 2) < 1e-6)
                        .waitUntil(
                                "and the carrot in its hand",
                                ctx -> pig() != null && pig().getMainHandItem().is(Items.CARROT))
                        .waitUntil(
                                "the Inspector the one it was, on this copy, its Pos still unfolded",
                                ctx -> inspected(ctx) == ctx.<RuntimeEntityInspector>get(INSPECTOR)
                                        && inspected(ctx).entity() == pig()
                                        && dataEditor(ctx).isExpanded(StructuredTagEditor.ROOT_PATH + ".Pos"))
                        .settleMs(200)
                        .screenshot("03c_moved_by_its_data")
                        .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                        .waitUntil(
                                "this client's copy back where it stood, empty-handed",
                                ctx -> pig() != null
                                        && Math.abs(pig().getX() - ctx.<Double>get(PIG_X)) < 1e-6
                                        && pig().getMainHandItem().isEmpty()));

        s.group("moved from the Inspector twice in a row: the server's, one History entry undone at once", g -> g.step(
                        "remember where it stands, and the History", ctx -> {
                            ctx.put(PIG_X, serverX());
                            ctx.put(
                                    ENTRIES,
                                    EsUiTest.editor(ctx)
                                            .historyView
                                            .getUndoStack()
                                            .size());
                        })
                .step("X one block on, as its row writes", ctx -> moveBy(ctx, 1))
                .settleMs(200)
                .step("and another", ctx -> moveBy(ctx, 2))
                .waitUntil(
                        "the server's pig two blocks on",
                        ctx -> Math.abs(serverX() - ctx.<Double>get(PIG_X) - 2) < 1e-6)
                .waitUntil(
                        "one entry for both",
                        ctx -> historyIs(
                                        ctx,
                                        "es.scene.history.change",
                                        Component.translatable(EntityType.PIG.getDescriptionId())
                                                .getString())
                                && EsUiTest.editor(ctx)
                                                .historyView
                                                .getUndoStack()
                                                .size()
                                        == ctx.<Integer>get(ENTRIES) + 1)
                .step("undo once", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("back where it stood", ctx -> Math.abs(serverX() - ctx.<Double>get(PIG_X)) < 1e-6));

        s.group("a body's row double-clicked in Runtime: the Game view's camera onto it, its fold left", g -> g.step(
                        "Edit Mode off, the Runtime pane forward", ctx -> {
                            GameView view = EsUiTest.editor(ctx).gameView;
                            if (view.isEditing()) {
                                view.toggleEditMode();
                            }
                            ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView);
                        })
                .waitUntil(
                        "the row of the body wearing the lamp drawn: a row that folds, the lamp under it",
                        ctx -> bodyRow(ctx) != null
                                && bodyRow(ctx).isDisplayed()
                                && bodyNode(ctx).isBranch())
                .step("note its fold, and where the camera is", ctx -> {
                    ctx.put(UNFOLDED, EsUiTest.editor(ctx).runtime.isUnfoldedForTests(bodyNode(ctx)));
                    ctx.put(CAMERA, ctx.mc().gameRenderer.getMainCamera().getPosition());
                })
                .step("double-click it", ctx -> {
                    var row = ElementBounds.of(bodyRow(ctx));
                    for (int i = 0; i < 2; i++) {
                        ctx.input().moveTo(row.centerX(), row.centerY());
                        ctx.input().mouseDown(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(row.centerX(), row.centerY(), Keys.MOUSE_LEFT);
                    }
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "Edit Mode on, the camera come to rest on it",
                        ctx -> EsUiTest.editor(ctx).gameView.isEditing()
                                && FreeCamera.active()
                                && !FreeCamera.gliding())
                .check("moved from where it was", ctx -> FreeCamera.position().distanceTo(ctx.get(CAMERA)) > 1)
                .check("three blocks from it, as F puts it", ctx -> {
                    double from = FreeCamera.position()
                            .distanceTo(carrying(ctx).getBoundingBox().getCenter());
                    return from > 2.5 && from < 3.5;
                })
                .check("and it in the middle of the picture", ctx -> {
                    double[] at = GameSelection.toPicture(
                            carrying(ctx).getBoundingBox().getCenter());
                    return at != null && Math.abs(at[0] - 0.5) < 0.05 && Math.abs(at[1] - 0.5) < 0.05;
                })
                .check(
                        "its fold as it was",
                        ctx -> EsUiTest.editor(ctx).runtime.isUnfoldedForTests(bodyNode(ctx))
                                == ctx.<Boolean>get(UNFOLDED))
                .settleMs(200)
                .screenshot("04_framed")
                .step("Edit Mode off", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                .check("off", ctx -> !EsUiTest.editor(ctx).gameView.isEditing()));

        s.group("a prefab's value set in the Inspector: the scene's, marked, a step, reverted from its row", g -> {
            g.step("the Runtime pane forward, the lamp's walk component selected in it", ctx -> {
                        ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView);
                        EsUiTest.editor(ctx)
                                .runtime
                                .select(DebugHierarchyNode.of(walk(ctx), DebugHierarchyNode.Listing.EVERYTHING));
                    })
                    .timeoutMs(5_000)
                    .waitUntil(
                            "its object in the Inspector, this client's copy, its speed row drawn",
                            ctx -> speedRow(ctx) != null
                                    && speedRow(ctx).isDisplayed()
                                    && running(ctx).copy() == RuntimeCopy.CLIENT)
                    .check(
                            "the prefab's speed, its row not marked",
                            ctx -> walk(ctx).speed() == 1f && !speedRow(ctx).isOverridden())
                    .step("note its tree and the History", ctx -> {
                        ctx.put(TREE, tree(ctx));
                        ctx.put(ENTRIES, undoCount(ctx));
                    })
                    .step(
                            "type 3 into its speed",
                            ctx -> speedRow(ctx).textField.setText("3", true))
                    .waitUntil("the server's mount sets it to 3", ctx -> serverSpeed(ctx) == 3f)
                    .waitUntil(
                            "its row marked",
                            ctx -> speedRow(ctx) != null && speedRow(ctx).isOverridden())
                    .check(
                            "this client's tree has it, not made again for it",
                            ctx -> tree(ctx) == ctx.get(TREE) && walk(ctx).speed() == 3f)
                    .waitUntil(
                            "one step of the History, a change of the lamp",
                            ctx -> undoCount(ctx) == ctx.<Integer>get(ENTRIES) + 1
                                    && historyIs(ctx, "es.scene.history.change", "uitest_scene_lamp"))
                    .settleMs(200)
                    .screenshot("05_prefab_value_set")
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "the server's mount sets nothing",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).isEmpty())
                    .waitUntil(
                            "this client's lamp made again with the prefab's speed, the Inspector on it, not marked",
                            ctx -> walk(ctx) != null
                                    && walk(ctx).speed() == 1f
                                    && running(ctx) != null
                                    && running(ctx).object() == walk(ctx).owner()
                                    && speedRow(ctx) != null
                                    && !speedRow(ctx).isOverridden())
                    .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                    .waitUntil(
                            "3 again, on both sides, marked",
                            ctx -> serverSpeed(ctx) == 3f
                                    && walk(ctx) != null
                                    && walk(ctx).speed() == 3f
                                    && speedRow(ctx) != null
                                    && speedRow(ctx).isOverridden())
                    .step("right-click its speed row", ctx -> clickOn(ctx, speedRow(ctx).label, Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Revert", "Revert");
            g.waitUntil(
                            "the server's mount sets nothing again",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).isEmpty())
                    .waitUntil(
                            "this client's lamp back to the prefab's speed, its row not marked",
                            ctx -> walk(ctx) != null
                                    && walk(ctx).speed() == 1f
                                    && speedRow(ctx) != null
                                    && !speedRow(ctx).isOverridden())
                    .step(
                            "type 2 into its speed, for the save",
                            ctx -> speedRow(ctx).textField.setText("2", true))
                    .waitUntil("the server's mount sets it to 2", ctx -> serverSpeed(ctx) == 2f)
                    // a row built by hand, naming no field: what it changed taken, nothing else of the component
                    .step("click its Enabled box off", ctx -> clickBox(ctx, enabledToggle(ctx)))
                    .waitUntil(
                            "the server's mount sets it off and the speed, nothing else",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).modified().size() == 2
                                    && serverSays(ctx, "enabled") instanceof NumericTag off
                                    && off.getAsInt() == 0
                                    && serverSpeed(ctx) == 2f)
                    .waitUntil(
                            "its box marked, off",
                            ctx -> enabledToggle(ctx).isOverridden()
                                    && !enabledToggle(ctx).getValue())
                    .step("right-click its Enabled", ctx -> clickOn(ctx, enabledToggle(ctx).label, Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Revert it", "Revert");
            g.waitUntil(
                            "that alone reverted: the speed still 2",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).modified().size() == 1
                                    && serverSpeed(ctx) == 2f)
                    .waitUntil(
                            "this client's on again, not marked",
                            ctx -> walk(ctx) != null
                                    && walk(ctx).isEnabled()
                                    && enabledToggle(ctx) != null
                                    && !enabledToggle(ctx).isOverridden());
        });

        s.group("saved, closed, opened again: still there", g -> g.step("save it as a scene file", ctx -> {
                    try {
                        ESSceneProject.TYPE.saveProjectToFile(
                                EsUiTest.editor(ctx).getCurrentProject(), SceneLoader.fileFor(SCENE));
                    } catch (Exception e) {
                        ctx.require("saved: " + e, false);
                    }
                })
                .check("the file has the body and the pig", ctx -> {
                    CompoundTag file = SceneFile.read(SceneLoader.fileFor(SCENE));
                    if (file == null) {
                        return false;
                    }
                    ListTag objects = SceneFile.objects(file);
                    Set<UUID> ids = new HashSet<>();
                    for (int i = 0; i < objects.size(); i++) {
                        ids.add(objects.getCompound(i).getUUID(Entity.UUID_TAG));
                    }
                    return ids.equals(Set.of(ctx.<UUID>get(BODY), ctx.<UUID>get(PIG)));
                })
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil(
                        "home",
                        ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME)) && ESEditor.current() != null)
                .step("open it again", ctx -> {
                    File file = SceneLoader.fileFor(SCENE);
                    try {
                        EsUiTest.editor(ctx).loadProject(ESSceneProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("opened: " + e, false);
                    }
                })
                .waitUntil("in its edit level", ctx -> inLevel(ctx) && !level().equals(ctx.get(HOME)))
                .step("remember the edit level", ctx -> ctx.put(LEVEL, level()))
                .waitUntil("the body and the pig there, the same objects", ctx -> sameBody(ctx) && samePig(ctx))
                .waitUntil(
                        "the lamp's speed as set for the scene, 2",
                        ctx -> walk(ctx) != null && walk(ctx).speed() == 2f)
                .check("and nothing unsaved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty()));

        s.group("Play runs a copy of the scene, Stop goes back to editing it", g -> g.check(
                        "Play is there for a scene", ctx -> {
                            var play = ctx.query().select("#es_game_play").list();
                            return !play.isEmpty() && play.getFirst().element().isDisplayed();
                        })
                .step("Play", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .timeoutMs(15_000)
                .waitUntil(
                        "simulating the scene, in a copy of its edit level",
                        ctx -> SimulationState.active()
                                && SimulationState.last().stage() == SimulationStage.SCENE
                                && Sandboxes.is(level(), SandboxPurpose.SIMULATION))
                .waitUntil("the body and the pig in the copy too", ctx -> sameBody(ctx) && samePig(ctx))
                .waitUntil(
                        "the lamp's speed as set for the scene in the copy",
                        ctx -> walk(ctx) != null && walk(ctx).speed() == 2f)
                .check(
                        "the copy runs",
                        ctx -> !Minecraft.getInstance().level.tickRateManager().isFrozen())
                .waitUntil("the editor back", ctx -> ESEditor.current() != null)
                .settleMs(300)
                .screenshot("02_simulating")
                .step("Stop", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .waitUntil(
                        "back in the edit level, the editor back",
                        ctx -> !SimulationState.active() && level().equals(ctx.get(LEVEL)) && inLevel(ctx))
                .waitUntil(
                        "frozen again",
                        ctx -> Minecraft.getInstance().level.tickRateManager().isFrozen())
                .waitUntil("the body there as it was", ctx -> sameBody(ctx))
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME))));
    }

    private static ResourceKey<Level> level() {
        return Minecraft.getInstance().level.dimension();
    }

    private static boolean inLevel(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        SceneSession session = editor == null ? null : editor.sceneSession();
        return SceneEditState.editing() && session != null && session.inLevel();
    }

    /** A body here wearing the prefab. */
    @Nullable
    private static Entity carrying(TestContext ctx) {
        ResourceLocation prefab = ctx.get(PREFAB);
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (IESEntity.of(entity).esMounts().stream()
                    .anyMatch(mount -> mount.prefab().equals(prefab))) {
                return entity;
            }
        }
        return null;
    }

    private static boolean sameBody(TestContext ctx) {
        Entity body = carrying(ctx);
        UUID id = ctx.get(BODY);
        return body != null && body.getUUID().equals(id);
    }

    @Nullable
    private static Pig pig() {
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity instanceof Pig pig) {
                return pig;
            }
        }
        return null;
    }

    /** The body the Inspector shows; null for none. */
    @Nullable
    private static RuntimeEntityInspector inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof RuntimeEntityInspector body
                ? body
                : null;
    }

    @Nullable
    private static StructuredTagEditor dataEditor(TestContext ctx) {
        RuntimeEntityInspector body = inspected(ctx);
        return body == null ? null : body.dataEditorForTests();
    }

    /** The rows of the NBT editor: its top row first. */
    private static List<UIElement> dataRows(TestContext ctx) {
        StructuredTagEditor editor = dataEditor(ctx);
        ctx.require("the NBT editor is shown", editor != null);
        return editor.scrollerView.viewContainer.getChildren().getFirst().getChildren();
    }

    /** What the NBT editor's top row says of it: right-clicked for its menu. */
    private static UIElement rootSummary(TestContext ctx) {
        return dataRows(ctx).getFirst().getChildren().getLast();
    }

    /** The NBT editor's row named {@code key}; null while none is drawn. */
    @Nullable
    private static UIElement dataRow(TestContext ctx, String key) {
        for (UIElement row : dataRows(ctx)) {
            if (row.getChildren().size() > 1
                    && rowPart(row.getChildren().get(1), Label.class) instanceof Label label
                    && key.equals(label.getText().getString())) {
                return row;
            }
        }
        return null;
    }

    /** The first element of {@code type} in {@code root}, itself included; null for none. */
    @Nullable
    private static <T extends UIElement> T rowPart(@Nullable UIElement root, Class<T> type) {
        if (root == null) {
            return null;
        }
        if (type.isInstance(root)) {
            return type.cast(root);
        }
        for (UIElement child : root.getChildren()) {
            T found = rowPart(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Whether {@code element} is inside the NBT editor's view as it is scrolled. */
    private static boolean inView(TestContext ctx, @Nullable UIElement element) {
        StructuredTagEditor editor = dataEditor(ctx);
        if (element == null || editor == null) {
            return false;
        }
        var port = ElementBounds.of(editor.scrollerView.viewPort);
        var at = ElementBounds.of(element);
        return at.y() >= port.y() - 0.5f && at.bottom() <= port.bottom() + 0.5f;
    }

    /** The field a key of the NBT editor is being renamed in; null while none is. */
    @Nullable
    private static TextField renaming(TestContext ctx) {
        StructuredTagEditor editor = dataEditor(ctx);
        var ui = editor == null ? null : editor.getModularUI();
        return ui != null && ui.getFocusedElement() instanceof TextField field && editor.isAncestorOf(field)
                ? field
                : null;
    }

    /** What the NBT editor shows: the data, or a draft of it. */
    private static CompoundTag draft(TestContext ctx) {
        return dataEditor(ctx) != null && dataEditor(ctx).getValue() instanceof CompoundTag shown
                ? shown
                : new CompoundTag();
    }

    private static UIElement applyButton(TestContext ctx) {
        return element(ctx, "#es_runtime_entity_data_apply");
    }

    private static void clickOn(TestContext ctx, @Nullable UIElement element, int button) {
        ctx.require("something to click", element != null);
        var at = ElementBounds.of(element);
        ctx.input().moveTo(at.centerX(), at.centerY());
        ctx.input().mouseDown(at.centerX(), at.centerY(), button);
        ctx.input().mouseUp(at.centerX(), at.centerY(), button);
    }

    /** The field of the NBT editor's row named {@code key}; null while none is drawn. */
    @Nullable
    private static TextField dataField(TestContext ctx, String key) {
        StructuredTagEditor editor = dataEditor(ctx);
        if (editor == null) {
            return null;
        }
        for (var ref : ctx.query().type(TextField.class).list()) {
            UIElement field = ref.element();
            UIElement row = field.getParent();
            if (row == null || !editor.isAncestorOf(field)) {
                continue;
            }
            for (UIElement part : row.getChildren()) {
                for (UIElement inner : part.getChildren()) {
                    if (inner instanceof Label label
                            && key.equals(label.getText().getString())) {
                        return (TextField) field;
                    }
                }
            }
        }
        return null;
    }

    /** The data the Inspector's NBT shows; null with none shown, or none read yet. */
    @Nullable
    private static CompoundTag shownData(TestContext ctx) {
        StructuredTagEditor editor = dataEditor(ctx);
        return editor != null && editor.getValue() instanceof CompoundTag data && !data.isEmpty() ? data : null;
    }

    private static int undoCount(TestContext ctx) {
        return EsUiTest.editor(ctx).historyView.getUndoStack().size();
    }

    /** The server's pig; null when there is none, or it did not answer. */
    @Nullable
    private static Pig serverPig() {
        Pig pig = pig();
        var found = pig == null ? null : ServerSide.findEntity(pig.getId());
        return found != null && found.isPresent() && found.get() instanceof Pig there ? there : null;
    }

    private static float serverHealth() {
        Pig there = serverPig();
        return there == null ? Float.NaN : there.getHealth();
    }

    /** The server's pig's X; NaN when it has none, or did not answer. */
    private static double serverX() {
        Pig pig = pig();
        var found = pig == null ? null : ServerSide.findEntity(pig.getId());
        return found == null || found.isEmpty() ? Double.NaN : found.get().getX();
    }

    /** What the Inspector's X row writes: the server's pig put {@code blocks} on from where it was remembered. */
    private static void moveBy(TestContext ctx, double blocks) {
        Pig pig = pig();
        var found = pig == null ? null : ServerSide.findEntity(pig.getId());
        ctx.require("the server's pig", found != null && found.isPresent());
        Entity there = found.get();
        ServerSide.moveBody(
                pig.getId(),
                new Vec3(ctx.<Double>get(PIG_X) + blocks, there.getY(), there.getZ()),
                there.getYRot(),
                there.getXRot());
    }

    /** The tree of the lamp on this client's body wearing it; null while it has none. */
    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        Entity body = carrying(ctx);
        return body == null
                ? null
                : ESEntityRuntime.instance(body, mountOf(body).id());
    }

    private static ESMount mountOf(Entity body) {
        return IESEntity.of(body).esMounts().getFirst();
    }

    /** The lamp's walk component on this client: the value set; null while its tree is not there. */
    @Nullable
    private static WalkForwardComponent walk(TestContext ctx) {
        PrefabInstance tree = tree(ctx);
        return tree == null ? null : tree.root().getComponent(WalkForwardComponent.class);
    }

    /** The object the Inspector shows of a running body; null for none. */
    @Nullable
    private static RuntimeObjectInspector running(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof RuntimeObjectInspector running
                ? running
                : null;
    }

    /** The speed row of the walk component in the Inspector; null while it is not drawn. */
    @Nullable
    private static NumberConfigurator speedRow(TestContext ctx) {
        RuntimeObjectInspector shown = running(ctx);
        WalkForwardComponent walk = shown == null ? null : shown.object().getComponent(WalkForwardComponent.class);
        ConfiguratorGroup group = walk == null ? null : shown.groupOf(walk);
        return group == null ? null : numberRow(group, "speed");
    }

    @Nullable
    private static NumberConfigurator numberRow(UIElement at, String field) {
        if (at instanceof NumberConfigurator row
                && row.getSourceField() != null
                && row.getSourceField().getName().equals(field)) {
            return row;
        }
        for (UIElement child : at.getChildren()) {
            NumberConfigurator found = numberRow(child, field);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** What the server's lamp's mount changes of its prefab; null when the server did not answer. */
    @Nullable
    private static MountOverrides serverOverrides(TestContext ctx) {
        Entity body = carrying(ctx);
        var found = body == null ? null : ServerSide.findEntity(body.getId());
        ESMount mount = found == null || found.isEmpty()
                ? null
                : IESEntity.of(found.get()).esMount(mountOf(body).id());
        return mount == null ? null : mount.overrides();
    }

    /** The speed the server's lamp's mount sets; NaN while it sets none. */
    private static float serverSpeed(TestContext ctx) {
        return serverSays(ctx, "speed") instanceof NumericTag speed ? speed.getAsFloat() : Float.NaN;
    }

    /** What the server's lamp's mount sets a field named {@code key} to; null while it sets none. */
    @Nullable
    private static Tag serverSays(TestContext ctx, String key) {
        MountOverrides overrides = serverOverrides(ctx);
        if (overrides != null) {
            for (var modification : overrides.modified()) {
                if (modification.change().path().getLast().equals(key)) {
                    return modification.change().value();
                }
            }
        }
        return null;
    }

    /** The Enabled box of the walk component in the Inspector — a row built by hand; null while it is not drawn. */
    @Nullable
    private static BooleanConfigurator enabledToggle(TestContext ctx) {
        RuntimeObjectInspector shown = running(ctx);
        WalkForwardComponent walk = shown == null ? null : shown.object().getComponent(WalkForwardComponent.class);
        ConfiguratorGroup group = walk == null ? null : shown.groupOf(walk);
        return group == null
                        || group.getConfigurators().isEmpty()
                        || !(group.getConfigurators().getFirst() instanceof BooleanConfigurator first)
                ? null
                : first;
    }

    private static void clickBox(TestContext ctx, BooleanConfigurator row) {
        var box = ElementBounds.of(row.toggle.toggleButton);
        ctx.input().moveTo(box.centerX(), box.centerY());
        ctx.input().mouseDown(box.centerX(), box.centerY(), Keys.MOUSE_LEFT);
        ctx.input().mouseUp(box.centerX(), box.centerY(), Keys.MOUSE_LEFT);
    }

    /** The Runtime row of the body wearing the lamp. */
    private static DebugHierarchyNode bodyNode(TestContext ctx) {
        Entity body = carrying(ctx);
        return DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING).entity(body == null ? -1 : body.getId());
    }

    @Nullable
    private static UIElement bodyRow(TestContext ctx) {
        return EsUiTest.editor(ctx).runtime.rowForTests(bodyNode(ctx));
    }

    private static boolean samePig(TestContext ctx) {
        Pig pig = pig();
        UUID id = ctx.get(PIG);
        return pig != null && pig.getUUID().equals(id);
    }

    /** The History's latest entry is {@code label} of {@code name}, as a person reads it. */
    private static boolean historyIs(TestContext ctx, String label, String name) {
        var current = EsUiTest.editor(ctx).historyView.getCurrentHistory();
        return current != null
                && current.name()
                        .getString()
                        .equals(Component.translatable(label, name).getString());
    }

    private static UIElement element(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        ctx.require(selector + " is there", !found.isEmpty());
        return found.getFirst().element();
    }

    private static void press(TestContext ctx, String selector) {
        for (var button : ctx.query().select(selector).list()) {
            var bounds = ElementBounds.of(button.element());
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        }
    }

    /** The point at {@code u, v} of the Game view's picture, which keeps the game's aspect inside its frame. */
    private static float[] pictureXY(TestContext ctx, double u, double v) {
        UIElement frame = element(ctx, "#" + GameView.ID + "_frame");
        float aspect = GameFrame.width() / (float) GameFrame.height();
        float width = frame.getContentWidth();
        float height = width / aspect;
        if (height > frame.getContentHeight()) {
            height = frame.getContentHeight();
            width = height * aspect;
        }
        return new float[] {
            frame.getContentX() + (frame.getContentWidth() - width) / 2 + (float) (width * u),
            frame.getContentY() + (frame.getContentHeight() - height) / 2 + (float) (height * v)
        };
    }
}
