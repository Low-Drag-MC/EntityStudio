package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ESSceneProject;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneView;
import com.lowdragmc.entitystudio.gui.editor.simulation.EditorSimulation;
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
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * A scene's objects (doc 65 §10.8): prefabs and entities put in, edited from Runtime, the Inspector and the gizmo as
 * History steps, anchors and Plays As, saved and opened again, played and stopped, and a saved scene imported into it.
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
    private static final String SENT_AGAIN = "es.scene_objects.sent_again";
    private static final String ENTRIES = "es.scene_objects.entries";
    private static final String INSPECTOR = "es.scene_objects.inspector";
    private static final String UNFOLDED = "es.scene_objects.unfolded";
    private static final String CAMERA = "es.scene_objects.camera";
    private static final String TREE = "es.scene_objects.tree";
    private static final String STEPS = "es.scene_objects.steps";
    private static final String YAW = "es.scene_objects.yaw";
    private static final String PITCH = "es.scene_objects.pitch";
    private static final String PERSPECTIVE = "es.scene_objects.perspective";
    private static final String ANCHOR = "es.scene_objects.anchor";
    private static final String ANCHOR_AT = "es.scene_objects.anchor_at";
    private static final String PIGS = "es.scene_objects.pigs";
    private static final String PIG_AT = "es.scene_objects.pig_at";
    private static final String PIG_CHUNK_TICK = "es.scene_objects.pig_chunk_tick";
    private static final String PIG_TICK = "es.scene_objects.pig_tick";
    private static final String PIG_JOINED_TICK = "es.scene_objects.pig_joined_tick";
    private static final String WATCHING_PIG = "es.scene_objects.watching_pig";
    private static final String LAMPS = "es.scene_objects.lamps";
    private static final String HERO = "es.scene_objects.hero";
    private static final String CAMERA_FROM = "es.scene_objects.camera_from";
    private static final String CAMERA_YAW = "es.scene_objects.camera_yaw";
    private static final String SHADE_ID = "es.scene_objects.shade_id";
    private static final String SHADE_AT = "es.scene_objects.shade_at";
    private static final String DRAGGED_TO = "es.scene_objects.dragged_to";
    private static final String SHADE = "Shade";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "scene")
                .guiScale(2)
                .scenarioTimeoutMs(360_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("write a prefab to put in: a lamp with a value to set, its speed 1, a shade under it", ctx -> {
            ESObject lamp = new ESObject("Lamp");
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(1f);
            lamp.addComponent(walk);
            lamp.addChild(new ESObject(SHADE));
            ctx.put(PREFAB, EsFixtures.writePrefab("uitest_scene_lamp", lamp));
        });
        s.step(
                "and one for the player to play the scene as",
                ctx -> ctx.put(HERO, EsFixtures.writePrefab("uitest_scene_hero", new ESObject("Hero"))));
        s.teardown("delete what this wrote", ctx -> {
            ResourceLocation prefab = ctx.get(PREFAB);
            ResourceLocation hero = ctx.get(HERO);
            for (File file : new File[] {
                SceneLoader.fileFor(SCENE),
                prefab == null ? null : PrefabLoader.fileFor(prefab),
                hero == null ? null : PrefabLoader.fileFor(hero)
            }) {
                if (file != null && file.isFile() && !file.delete()) {
                    ctx.log("could not delete " + file);
                }
            }
        });
        s.teardownServer("out of any simulation and edit level", sc -> SceneEditing.close(sc.player()));
        s.teardown("stop watching for the pig", SceneObjectsScenario::stopWatchingPig);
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

        s.group("Add Entity in Runtime puts down an entity of any type", g -> {
            g.step("the Runtime pane forward", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView))
                    .settleMs(300)
                    .step("press its +", ctx -> press(ctx, "#es_runtime_add_entity"));
            // in a scene the + offers an anchor too (doc 65 §10.20)
            EsUiTest.clickMenuLeaf(g, "Add Entity…", "Add Entity");
            g.waitUntil("asked which type", ctx -> !ctx.query()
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
                                && runtime.showsRowForTests(
                                        DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING)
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
                    .waitUntil("back, the same pig", ctx -> samePig(ctx));
        });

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
                    // two Applies with clicks between are two edits, as two separate edits of one row are; a drag or
                    // edits with no click between are one
                    .waitUntil(
                            "tagged a only: the second Apply a step of its own",
                            ctx -> serverPig() != null && serverPig().getTags().equals(Set.of("a")))
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "untagged again",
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

        // the data an Apply sent stands in for the server's till read back, also while a newer draft is typed. Its name
        // was once read from it every tick, and one that is no JSON threw in the screen's tick
        s.group("a name in its data that is no JSON: the server keeps its own, the name row says that", g -> g.step(
                        "the pig selected in Runtime",
                        ctx -> EsUiTest.editor(ctx).runtime.select(pig()))
                .timeoutMs(5_000)
                .waitUntil(
                        "the Inspector on it, its data read, its name row drawn",
                        ctx -> shownData(ctx) != null
                                && inspected(ctx).entity() == pig()
                                && !applyButton(ctx).isActive()
                                && laidOut(ctx, "#es_runtime_entity_scene_name_field"))
                .step("Babe typed as its name, the field left", ctx -> {
                    TextField field = nameField(ctx);
                    field.focus();
                    field.setText("Babe", false);
                    field.blur();
                })
                .waitUntil(
                        "the server's pig named Babe, read back: its CustomName row drawn, the name row says it",
                        ctx -> serverPigNamed("Babe")
                                && dataField(ctx, "CustomName") != null
                                && !applyButton(ctx).isActive()
                                && nameRowSays(ctx, "Babe"))
                .step("My Pig typed into its CustomName — no JSON — and 3 into its Health", ctx -> {
                    TextField name = dataField(ctx, "CustomName");
                    name.focus();
                    name.setText("My Pig", true);
                    TextField health = dataField(ctx, "Health");
                    health.focus();
                    health.setText("3.0", true);
                })
                .waitUntil("a draft to apply", ctx -> applyButton(ctx).isActive())
                .step("Apply, and 4 typed into its Health before the server has answered", ctx -> {
                    press(ctx, "#es_runtime_entity_data_apply");
                    TextField health = dataField(ctx, "Health");
                    health.focus();
                    health.setText("4.0", true);
                })
                .waitUntil("the Apply taken: the server's pig at 3", ctx -> serverHealth() == 3f)
                .waitMs(500)
                .check(
                        "the server kept its own name, as vanilla's load does one that is no JSON",
                        ctx -> serverPigNamed("Babe"))
                .check(
                        "nothing thrown these ticks: the name row says the server's, Babe",
                        ctx -> nameRowSays(ctx, "Babe"))
                // shown again by Revert, before it reads: the data applied, not read back
                .step("Revert: the editor shows what it held as the server's", ctx -> {
                    press(ctx, "#es_runtime_entity_data_revert");
                    CompoundTag held = draft(ctx);
                    ctx.require(
                            "the data applied, its name no JSON",
                            "My Pig".equals(held.getString("CustomName")) && held.getFloat("Health") == 3f);
                })
                .waitUntil(
                        "read again: the server's name and Health, nothing to apply",
                        ctx -> shownData(ctx) != null
                                && shownData(ctx).getString("CustomName").contains("Babe")
                                && shownData(ctx).getFloat("Health") == 3f
                                && !applyButton(ctx).isActive())
                .check("the name row says Babe still", ctx -> nameRowSays(ctx, "Babe"))
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("the server's pig whole again", ctx -> serverHealth() == 10f));

        // An Apply has the server send the body again, out and back in (EntityData#sendAgain): two packets, which a
        // busy client takes in two frames. A frame drawn between them lists the bodies without it, and the next tick's
        // Runtime rows must not be that list once it is back: its row dropped, the selection with it, and the Inspector
        // emptied for good
        s.group("the pig sent again over two frames, one drawn between: its row and the Inspector kept", g -> g.step(
                        "the pig selected in Runtime",
                        ctx -> EsUiTest.editor(ctx).runtime.select(pig()))
                .timeoutMs(5_000)
                .waitUntil(
                        "the Inspector on it, its name row drawn",
                        ctx -> inspected(ctx) != null
                                && inspected(ctx).entity() == pig()
                                && laidOut(ctx, "#es_runtime_entity_scene_name_field"))
                .step(
                        "out on the server and taken in here, the rows listed as a frame does, in again and taken in",
                        ctx -> {
                            Pig there = serverPig();
                            ctx.require("the server's pig", there != null);
                            int id = there.getId();
                            ServerLevel level = (ServerLevel) there.level();
                            ServerSide.read(
                                    () -> {
                                        level.getChunkSource().removeEntity(there);
                                        return true;
                                    },
                                    2_000);
                            ctx.require(
                                    "gone here",
                                    takeIn(() -> Minecraft.getInstance().level.getEntity(id) == null));
                            // every row's expand arrow asks for its children as it is drawn
                            EsUiTest.editor(ctx)
                                    .runtime
                                    .hierarchyForTests()
                                    .getRoot()
                                    .getChildren();
                            ServerSide.read(
                                    () -> {
                                        level.getChunkSource().addEntity(there);
                                        return true;
                                    },
                                    2_000);
                            ctx.require(
                                    "back here",
                                    takeIn(() -> Minecraft.getInstance().level.getEntity(id) != null));
                        })
                .waitMs(300)
                .check(
                        "the Inspector still on it, its name row there",
                        ctx -> inspected(ctx) != null
                                && inspected(ctx).entity() == pig()
                                && shown(ctx, "#es_runtime_entity_scene_name_field"))
                .check("its row still selected", ctx -> {
                    DebugHierarchyNode row = EsUiTest.editor(ctx).runtime.selectedRow();
                    return row != null && row.entityId() == pig().getId();
                })
                // gone for ticks of its own, the rows re-listed without it: the Inspector stays on the body that went,
                // and the row is taken back when the body is. The grace is in client ticks, and a step that holds the
                // client thread up has the ticks it missed run all at once after: the server is waited on only while
                // the pig is here
                .step("the server's pig", ctx -> {
                    Pig there = serverPig();
                    ctx.require("the server's pig", there != null);
                    ctx.put(SENT_AGAIN, there);
                })
                .step("out on the server", ctx -> {
                    Pig there = ctx.get(SENT_AGAIN);
                    there.getServer().execute(() -> ((ServerLevel) there.level())
                            .getChunkSource()
                            .removeEntity(there));
                })
                .waitUntil(
                        "gone here, its row listed away",
                        ctx -> Minecraft.getInstance()
                                                .level
                                                .getEntity(
                                                        ctx.<Pig>get(SENT_AGAIN).getId())
                                        == null
                                && EsUiTest.editor(ctx).runtime.selectedRow() == null)
                .check(
                        "ticks without it: the Inspector still on the pig that went",
                        ctx -> Minecraft.getInstance()
                                                .level
                                                .getEntity(
                                                        ctx.<Pig>get(SENT_AGAIN).getId())
                                        == null
                                && inspected(ctx) != null
                                && inspected(ctx).entity().getId()
                                        == ctx.<Pig>get(SENT_AGAIN).getId())
                .step("in again on the server and taken in here", ctx -> {
                    Pig there = ctx.get(SENT_AGAIN);
                    ServerSide.read(
                            () -> {
                                ((ServerLevel) there.level()).getChunkSource().addEntity(there);
                                return true;
                            },
                            2_000);
                    ctx.require(
                            "back here",
                            takeIn(() -> Minecraft.getInstance().level.getEntity(there.getId()) != null));
                })
                .waitUntil("its row selected again, the Inspector on the pig back", ctx -> {
                    Pig back = pig();
                    DebugHierarchyNode row = EsUiTest.editor(ctx).runtime.selectedRow();
                    return back != null
                            && row != null
                            && row.entityId() == back.getId()
                            && inspected(ctx) != null
                            && inspected(ctx).entity() == back;
                }));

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
                    // Enabled is a row built by hand, naming no field: only what it changed is taken, nothing else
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

        s.group("a value dragged or typed is said to the server once, when it comes to rest", g -> g.step(
                        "the lamp's own object selected in Runtime", ctx -> {
                            ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView);
                            EsUiTest.editor(ctx)
                                    .runtime
                                    .select(objectNode(tree(ctx).root()));
                        })
                .timeoutMs(5_000)
                .waitUntil(
                        "its object in the Inspector, its speed row drawn",
                        ctx -> running(ctx) != null
                                && running(ctx).object() == tree(ctx).root()
                                && speedRow(ctx) != null
                                && speedRow(ctx).isDisplayed())
                .step("note the server's steps", ctx -> ctx.put(STEPS, serverSteps()))
                .step("press on its speed field and hold", ctx -> {
                    var field = ElementBounds.of(speedRow(ctx).textField);
                    ctx.input().moveTo(field.centerX(), field.centerY());
                    ctx.input().mouseDown(field.centerX(), field.centerY(), Keys.MOUSE_LEFT);
                })
                .step(
                        "6 set while it is held, as a drag sets it",
                        ctx -> speedRow(ctx).textField.setText("6", true))
                .waitMs(700)
                .check("this client's tree has it at once", ctx -> walk(ctx).speed() == 6f)
                .check(
                        "not said while held, however long: the server's still 2, no step",
                        ctx -> serverSpeed(ctx) == 2f && serverSteps() == ctx.<Integer>get(STEPS))
                .step("let go", ctx -> {
                    var field = ElementBounds.of(speedRow(ctx).textField);
                    ctx.input().mouseUp(field.centerX(), field.centerY(), Keys.MOUSE_LEFT);
                })
                .waitUntil("said once let go and come to rest: 6 on the server", ctx -> serverSpeed(ctx) == 6f)
                .check("one step for it", ctx -> serverSteps() == ctx.<Integer>get(STEPS) + 1)
                .step("note the server's steps", ctx -> ctx.put(STEPS, serverSteps()))
                .waitUntil(
                        "the field still has the focus",
                        ctx -> speedRow(ctx).textField.isFocused())
                .key(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL)
                .type("4")
                .waitMs(120)
                .type("5")
                .blur()
                .waitUntil("45 on the server", ctx -> serverSpeed(ctx) == 45f)
                .check("one step for the typing", ctx -> serverSteps() == ctx.<Integer>get(STEPS) + 1));

        s.group("a prefab's parts added and taken off for the scene; the list of all it changes", g -> {
            g.step("Add Component", ctx -> press(ctx, "#es_scene_add_component"))
                    .waitUntil("the picker open, Walk Forward offered", ctx -> shown(ctx, "#es_pick_walk_forward"))
                    // searched for, as a person does: every kind listed, it is far below what the popup shows
                    .typeInto("#es_add_component_search", "walk")
                    .waitUntil("found, at the top", ctx -> laidOut(ctx, "#es_found_walk_forward"))
                    .step("pick Walk Forward", ctx -> {
                        var row = ElementBounds.of(element(ctx, "#es_found_walk_forward"));
                        EsUiTest.doubleClickAt(ctx, row.centerX(), row.centerY());
                    })
                    .waitUntil(
                            "the server's mount adds it",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).addedComponents().size() == 1)
                    .waitUntil(
                            "this client's lamp made again with a second walk, the Inspector on it, its bar marked",
                            ctx -> walksOnLamp(ctx) == 2
                                    && running(ctx) != null
                                    && running(ctx).object() == tree(ctx).root()
                                    && walkGroup(ctx, 1) != null
                                    && walkGroup(ctx, 1).isOverridden())
                    .check(
                            "its values not marked: the whole of it is the scene's, not changed from the prefab",
                            ctx -> numberRow(walkGroup(ctx, 1), "speed") != null
                                    && !numberRow(walkGroup(ctx, 1), "speed").isOverridden())
                    .waitUntil(
                            "a step called after it",
                            ctx -> historySays(
                                    ctx,
                                    Component.translatable(
                                            "es.scene.history.add_component", Component.translatable(WALK_NAME))))
                    .settleMs(200)
                    .screenshot("06_component_added")
                    .step(
                            "right-click the prefab's own walk's bar",
                            ctx -> clickOn(ctx, walkGroup(ctx, 0).label, Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Remove Component", "Remove Component");
            g.waitUntil(
                            "the server's mount takes it off, its typed speed gone with it",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedComponents().size() == 1
                                    && serverOverrides(ctx).modified().isEmpty())
                    .waitUntil(
                            "this client's lamp made again with the added walk alone, a row to restore it",
                            ctx -> walksOnLamp(ctx) == 1
                                    && laidOut(ctx, "#es_scene_restore_" + WalkForwardComponent.TYPE))
                    .step("Revert on its row", ctx -> press(ctx, "#es_scene_restore_" + WalkForwardComponent.TYPE))
                    .waitUntil(
                            "back: two walks, the prefab's own at its speed",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedComponents().isEmpty()
                                    && walksOnLamp(ctx) == 2
                                    && walk(ctx).speed() == 1f)
                    .step(
                            "the shade selected in Runtime",
                            ctx -> EsUiTest.editor(ctx).runtime.select(objectNode(shade(ctx))))
                    .waitUntil("its row drawn", ctx -> laidOut(objectRow(ctx, shade(ctx))))
                    .step("right-click it", ctx -> clickOn(ctx, objectRow(ctx, shade(ctx)), Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Remove Object", "Remove Object");
            g.waitUntil(
                            "the server's mount takes it out",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedObjects().size() == 1)
                    .waitUntil(
                            "this client's lamp made again without it", ctx -> tree(ctx) != null && shade(ctx) == null)
                    .waitUntil(
                            "a step called after it",
                            ctx -> historySays(
                                    ctx,
                                    Component.translatable(
                                            "es.scene.history.remove_object", Component.translatable(SHADE))))
                    .step("the lamp's own row selected", ctx -> EsUiTest.editor(ctx)
                            .runtime
                            .select(objectNode(tree(ctx).root())))
                    .waitUntil(
                            "its row drawn",
                            ctx -> laidOut(objectRow(ctx, tree(ctx).root())))
                    .step(
                            "right-click it",
                            ctx -> clickOn(ctx, objectRow(ctx, tree(ctx).root()), Keys.MOUSE_RIGHT));
            EsUiTest.clickMenuLeaf(g, "Add Child Object", "Add Child Object");
            g.waitUntil(
                            "the server's mount adds an object under it",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).addedObjects().size() == 1)
                    .waitUntil(
                            "this client's lamp made again with it",
                            ctx -> tree(ctx) != null && childNamed(tree(ctx).root(), "Object") != null)
                    .waitUntil(
                            "the Inspector back on the lamp, its Overrides button drawn",
                            ctx -> running(ctx) != null
                                    && running(ctx).object() == tree(ctx).root()
                                    && laidOut(ctx, "#es_scene_overrides_open"))
                    .step("open the list", ctx -> press(ctx, "#es_scene_overrides_open"))
                    .waitUntil(
                            "three rows: the walk added, the object added, the shade taken out",
                            ctx -> laidOut(ctx, "#es_scene_override_2") && !shown(ctx, "#es_scene_override_3"))
                    .settleMs(200)
                    .screenshot("07_overrides_list")
                    .step("Revert the shade's", ctx -> press(ctx, "#es_scene_override_2"))
                    .waitUntil(
                            "the shade back, on the server and here, the list two rows",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedObjects().isEmpty()
                                    && shade(ctx) != null
                                    && laidOut(ctx, "#es_scene_override_1")
                                    && laidOut(ctx, "#es_scene_overrides_revert_all")
                                    && !shown(ctx, "#es_scene_override_2"))
                    .step("Revert All", ctx -> press(ctx, "#es_scene_overrides_revert_all"))
                    .waitUntil(
                            "nothing changed of the prefab on the server",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).isEmpty())
                    .waitUntil(
                            "this client's lamp the prefab again: one walk, the shade, no object added",
                            ctx -> walksOnLamp(ctx) == 1
                                    && shade(ctx) != null
                                    && childNamed(tree(ctx).root(), "Object") == null)
                    // a second Delete once took the owner the Inspector fell back to, and from the top's row the body
                    .step("the prefab's walk's row selected in Runtime", ctx -> EsUiTest.editor(ctx)
                            .runtime
                            .select(DebugHierarchyNode.of(walk(ctx), DebugHierarchyNode.Listing.EVERYTHING)))
                    .waitUntil("its row drawn", ctx -> laidOut(componentRow(ctx, walk(ctx))))
                    .step(
                            "click it, the pane taking the keys",
                            ctx -> clickOn(ctx, componentRow(ctx, walk(ctx)), Keys.MOUSE_LEFT))
                    .key(GLFW.GLFW_KEY_DELETE)
                    .waitUntil(
                            "the server's mount takes it off",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedComponents().size() == 1)
                    .waitUntil("this client's lamp made again without it", ctx -> walksOnLamp(ctx) == 0)
                    .key(GLFW.GLFW_KEY_DELETE)
                    .waitMs(400)
                    .check(
                            "pressed again: the body, its lamp's top and the shade all there, nothing more taken",
                            ctx -> sameBody(ctx)
                                    && tree(ctx) != null
                                    && shade(ctx) != null
                                    && serverOverrides(ctx) != null
                                    && serverOverrides(ctx).removedObjects().isEmpty()
                                    && serverOverrides(ctx).removedComponents().size() == 1)
                    .check(
                            "nothing selected in its place: a third Delete has nothing to take",
                            ctx -> EsUiTest.editor(ctx).runtime.selectedRow() == null)
                    .step("the lamp's own row selected", ctx -> EsUiTest.editor(ctx)
                            .runtime
                            .select(objectNode(tree(ctx).root())))
                    .waitUntil(
                            "the Inspector on the lamp, a row to restore the walk",
                            ctx -> laidOut(ctx, "#es_scene_restore_" + WalkForwardComponent.TYPE))
                    .step("Revert on its row", ctx -> press(ctx, "#es_scene_restore_" + WalkForwardComponent.TYPE))
                    .waitUntil(
                            "back",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).isEmpty()
                                    && walksOnLamp(ctx) == 1)
                    // for what is saved and simulated next: a walk added and the speed set
                    .waitUntil(
                            "the Inspector back on the lamp",
                            ctx -> running(ctx) != null
                                    && running(ctx).object() == tree(ctx).root()
                                    && laidOut(ctx, "#es_scene_add_component"))
                    .step("Add Component", ctx -> press(ctx, "#es_scene_add_component"))
                    .waitUntil("the picker open", ctx -> shown(ctx, "#es_pick_walk_forward"))
                    .typeInto("#es_add_component_search", "walk")
                    .waitUntil("found, at the top", ctx -> laidOut(ctx, "#es_found_walk_forward"))
                    .step("pick Walk Forward", ctx -> {
                        var row = ElementBounds.of(element(ctx, "#es_found_walk_forward"));
                        EsUiTest.doubleClickAt(ctx, row.centerX(), row.centerY());
                    })
                    .waitUntil(
                            "two walks, the Inspector on the lamp as made again",
                            ctx -> walksOnLamp(ctx) == 2
                                    && running(ctx) != null
                                    && running(ctx).object() == tree(ctx).root()
                                    && speedRow(ctx) != null)
                    .step(
                            "type 2 into the prefab's own walk's speed",
                            ctx -> speedRow(ctx).textField.setText("2", true))
                    .waitUntil(
                            "the server's mount adds the walk and sets the speed 2",
                            ctx -> serverOverrides(ctx) != null
                                    && serverOverrides(ctx).addedComponents().size() == 1
                                    && serverSpeed(ctx) == 2f);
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
                .check("the walk added for the scene there too", ctx -> walksOnLamp(ctx) == 2)
                .check("and nothing unsaved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty()));

        // the gizmo writes the object itself, past the Inspector's rows: it once changed only the client's copy, put
        // back by the next build
        s.group("a prefab's object dragged by the gizmo: the scene's, one step once let go, built so again", g -> {
            float[] start = new float[2];
            float[] end = new float[2];
            g.step("the Runtime pane forward, the shade selected in it", ctx -> {
                        ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView);
                        EsUiTest.editor(ctx).runtime.select(objectNode(shade(ctx)));
                    })
                    .timeoutMs(5_000)
                    .waitUntil(
                            "the shade in the Inspector, this client's copy, its Position row drawn",
                            ctx -> running(ctx) != null
                                    && running(ctx).copy() == RuntimeCopy.CLIENT
                                    && running(ctx).object() == shade(ctx)
                                    && positionRow(ctx) != null)
                    .step("note it", ctx -> {
                        ctx.put(SHADE_ID, shade(ctx).uuid());
                        ctx.put(SHADE_AT, new Vector3f(shade(ctx).transform().localPosition()));
                    })
                    .check(
                            "where the prefab has it: its row not marked, the server's mount not placing it",
                            ctx -> !positionRow(ctx).isOverridden() && Boolean.FALSE.equals(serverPlacesShade(ctx)))
                    .step("the move tool; Edit Mode on, the camera onto the lamp's body", ctx -> {
                        EsUiTest.editor(ctx).gizmoTools().setMode(TransformGizmo.Mode.TRANSLATE);
                        EsUiTest.editor(ctx).gameView.frame(carrying(ctx));
                    })
                    .waitUntil(
                            "come to rest, the gizmo on the shade, an arrow along the ground drawn",
                            ctx -> EsUiTest.editor(ctx).gameView.isEditing()
                                    && FreeCamera.active()
                                    && !FreeCamera.gliding()
                                    && EsUiTest.editor(ctx).gameView.gizmo().objectHere() == shade(ctx)
                                    && longerArrow(ctx) >= 0)
                    .step("note the History, the server's steps and the tree; the pointer on the longer arrow", ctx -> {
                        ctx.put(ENTRIES, undoCount(ctx));
                        ctx.put(STEPS, serverSteps());
                        ctx.put(TREE, tree(ctx));
                        // from well out along its shaft, twice its length on: the gizmo is one size on screen
                        int axis = longerArrow(ctx);
                        ctx.require("an arrow to drag", axis >= 0);
                        float[] arrow = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 0.7);
                        ctx.require("its shaft on screen", arrow != null);
                        float out = (float) arrowLength(ctx, axis) * 2;
                        start[0] = arrow[0];
                        start[1] = arrow[1];
                        end[0] = arrow[0] + arrow[2] * out;
                        end[1] = arrow[1] + arrow[3] * out;
                        ctx.input().moveTo(start[0], start[1]);
                    })
                    .step("press on it", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT))
                    .waitUntil(
                            "held", ctx -> EsUiTest.editor(ctx).gameView.gizmo().isDragging())
                    .step("nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT))
                    .step("out along itself", ctx -> ctx.input().dragTo(end[0], end[1], Keys.MOUSE_LEFT))
                    .waitMs(500)
                    .check("the shade out along it here at once", ctx -> shadeMoved(ctx) > 0.1)
                    .check(
                            "not said while held: the server's mount not placing it, no step",
                            ctx -> Boolean.FALSE.equals(serverPlacesShade(ctx))
                                    && serverSteps() == ctx.<Integer>get(STEPS))
                    .step("let go", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT))
                    .waitUntil(
                            "said once let go: the server's mount places the shade",
                            ctx -> Boolean.TRUE.equals(serverPlacesShade(ctx)))
                    .waitUntil("one step for the drag", ctx -> serverSteps() == ctx.<Integer>get(STEPS) + 1)
                    .waitUntil(
                            "its Position row marked",
                            ctx -> positionRow(ctx) != null && positionRow(ctx).isOverridden())
                    .check(
                            "this client's tree not made again for it: the shade where the drag left it",
                            ctx -> tree(ctx) == ctx.get(TREE) && shadeMoved(ctx) > 0.1)
                    .waitUntil(
                            "one entry of the History, a change of the lamp",
                            ctx -> undoCount(ctx) == ctx.<Integer>get(ENTRIES) + 1
                                    && historyIs(ctx, "es.scene.history.change", "uitest_scene_lamp"))
                    .step(
                            "note where the drag left it",
                            ctx -> ctx.put(
                                    DRAGGED_TO,
                                    new Vector3f(shade(ctx).transform().localPosition())))
                    .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .waitUntil(
                            "the server's mount places it no more", ctx -> Boolean.FALSE.equals(serverPlacesShade(ctx)))
                    .waitUntil(
                            "this client's lamp made again, the shade where the prefab has it",
                            ctx -> tree(ctx) != null && tree(ctx) != ctx.get(TREE) && shadeMoved(ctx) < 1e-5)
                    .step("note this tree", ctx -> ctx.put(TREE, tree(ctx)))
                    .step("redo", ctx -> EsUiTest.editor(ctx).historyView.redo())
                    .waitUntil("the server's mount places it again", ctx -> Boolean.TRUE.equals(serverPlacesShade(ctx)))
                    .waitUntil(
                            "this client's lamp made again, the shade where the drag left it",
                            ctx -> tree(ctx) != null
                                    && tree(ctx) != ctx.get(TREE)
                                    && shade(ctx) != null
                                    && shade(ctx).transform().localPosition().distance(ctx.<Vector3f>get(DRAGGED_TO))
                                            < 1e-5)
                    .waitUntil(
                            "the Inspector on it there, its Position row marked",
                            ctx -> running(ctx) != null
                                    && running(ctx).object() == shade(ctx)
                                    && positionRow(ctx) != null
                                    && positionRow(ctx).isOverridden())
                    .step("Edit Mode off", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                    .waitUntil("off", ctx -> !EsUiTest.editor(ctx).gameView.isEditing() && !FreeCamera.active());
        });

        s.group("an anchor added from Runtime's +: named and marked in the Inspector, the scene's spawn", g -> {
            g.step("the Runtime pane forward", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView))
                    .waitUntil("its + drawn", ctx -> laidOut(ctx, "#es_runtime_add_entity"))
                    .settleMs(300)
                    .step("press Runtime's +", ctx -> press(ctx, "#es_runtime_add_entity"));
            EsUiTest.clickMenuLeaf(g, "Add Anchor", "Add Anchor");
            g.waitUntil(
                            "an anchor put down, the Inspector on it",
                            ctx -> inspected(ctx) != null && inspected(ctx).entity() instanceof SceneAnchor)
                    .step("remember it", ctx -> {
                        ctx.put(ANCHOR, inspected(ctx).entity().getUUID());
                        ctx.put(ANCHOR_AT, inspected(ctx).entity().position());
                    })
                    .waitUntil("its scene group drawn", ctx -> laidOut(ctx, "#es_runtime_entity_scene_name_field"))
                    .step("its name typed, the field left", ctx -> {
                        TextField field = (TextField) element(ctx, "#es_runtime_entity_scene_name_field");
                        field.focus();
                        field.setText("start", false);
                        field.blur();
                    })
                    .waitUntil(
                            "the server's anchor named so",
                            ctx -> serverAnchor(ctx) != null
                                    && serverAnchor(ctx).hasCustomName()
                                    && "start"
                                            .equals(serverAnchor(ctx)
                                                    .getCustomName()
                                                    .getString()))
                    .waitUntil("the field says it, read back", ctx -> "start"
                            .equals(((TextField) element(ctx, "#es_runtime_entity_scene_name_field")).getValue()))
                    .step(
                            "Spawned Later on",
                            ctx -> clickBox(
                                    ctx, (BooleanConfigurator) element(ctx, "#es_runtime_entity_scene_spawn_later")))
                    .waitUntil(
                            "the mark on the server's anchor",
                            ctx -> serverAnchor(ctx) != null
                                    && serverAnchor(ctx).getTags().contains(SceneObjects.SPAWN_LATER))
                    .step(
                            "and off again",
                            ctx -> clickBox(
                                    ctx, (BooleanConfigurator) element(ctx, "#es_runtime_entity_scene_spawn_later")))
                    .waitUntil(
                            "the mark gone",
                            ctx -> serverAnchor(ctx) != null
                                    && !serverAnchor(ctx).getTags().contains(SceneObjects.SPAWN_LATER))
                    .step(
                            "Spawn Anchor on",
                            ctx -> clickBox(ctx, (BooleanConfigurator) element(ctx, "#es_runtime_entity_scene_spawn")))
                    .waitUntil(
                            "the scene's spawn", ctx -> session(ctx).spawn().equals(Optional.of(ctx.<UUID>get(ANCHOR))))
                    .step("the scene's settings forward", ctx -> ESEditor.bringForward(session(ctx).view))
                    .waitUntil(
                            "its settings naming it",
                            ctx -> spawnSelector(ctx).getValue() != null
                                    && spawnSelector(ctx)
                                            .getValue()
                                            .name()
                                            .getString()
                                            .contains("start"))
                    .waitUntil(
                            "a step of the History",
                            ctx -> historySays(ctx, Component.translatable("es.scene.history.spawn")))
                    .settleMs(200)
                    .screenshot("09_anchor")
                    // set from the settings too (doc 65 §10.24)
                    .step("None, from the settings' list", ctx -> spawnSelector(ctx)
                            .setValue(spawnSelector(ctx).getCandidates().getFirst(), true))
                    .waitUntil(
                            "the scene has no spawn",
                            ctx -> session(ctx).spawn().isEmpty())
                    .waitUntil(
                            "and the anchor's Inspector says so",
                            ctx -> !((BooleanConfigurator) element(ctx, "#es_runtime_entity_scene_spawn")).getValue())
                    .step("the anchor picked from the list", ctx -> spawnSelector(ctx)
                            .setValue(
                                    spawnSelector(ctx).getCandidates().stream()
                                            .filter(choice -> choice.id().equals(Optional.of(ctx.<UUID>get(ANCHOR))))
                                            .findFirst()
                                            .orElseThrow(),
                                    true))
                    .waitUntil(
                            "the scene's spawn again",
                            ctx -> session(ctx).spawn().equals(Optional.of(ctx.<UUID>get(ANCHOR))))
                    .screenshot("09a_spawn_list")
                    .step(
                            "arm a drag of the hero's file, as the asset browser carries it",
                            ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(HERO)), "hero"));
            g.drag(EsUiTest.DRAG_SOURCE, "#es_scene_view_player_prefab_field");
            g.waitUntil(
                            "dropped on Plays As: the scene is played as the hero",
                            ctx -> session(ctx).player().equals(Optional.of(ctx.<ResourceLocation>get(HERO))))
                    .waitUntil(
                            "a step of the History too",
                            ctx -> historySays(ctx, Component.translatable("es.scene.history.player")))
                    .step("put the drag source away", ctx -> element(ctx, EsUiTest.DRAG_SOURCE)
                            .removeSelf())
                    .settleMs(200)
                    .screenshot("09b_plays_as");
        });

        s.group(
                "Play runs a copy of the scene, Stop goes back to editing it; Edit Mode and its camera kept",
                g -> g.check("Play is there for a scene", ctx -> {
                            var play = ctx.query().select("#es_game_play").list();
                            return !play.isEmpty() && play.getFirst().element().isDisplayed();
                        })
                        // an editor setting: whatever the author last picked, this one starts at the spawn anchor
                        .step("From Spawn", ctx -> EsUiTest.editor(ctx)
                                .simulation
                                .pickSceneStart(EditorSimulation.SceneStart.SPAWN))
                        .step("the pig selected in Runtime", ctx -> EsUiTest.editor(ctx)
                                .runtime
                                .select(DebugHierarchyNode.root(DebugHierarchyNode.Listing.EVERYTHING)
                                        .entity(pig().getId())))
                        .waitUntil(
                                "the Inspector on it",
                                ctx -> inspected(ctx) != null && inspected(ctx).entity() instanceof Pig)
                        .step("Edit Mode on", ctx -> {
                            if (!EsUiTest.editor(ctx).gameView.isEditing()) {
                                EsUiTest.editor(ctx).gameView.toggleEditMode();
                            }
                        })
                        .waitUntil("its camera on", ctx -> FreeCamera.active())
                        .step("the camera turned and moved off the player, noted", ctx -> {
                            FreeCamera.turn(30, 10);
                            ctx.put(CAMERA, FreeCamera.position());
                            ctx.put(YAW, FreeCamera.yaw());
                            ctx.put(PITCH, FreeCamera.pitch());
                            ctx.put(PERSPECTIVE, FreeCamera.perspectiveAfter());
                        })
                        .step("the pig's place noted, and the copy's pig watched for on the server", ctx -> {
                            ctx.put(PIG_AT, pig().position());
                            UUID id = ctx.get(PIG);
                            AtomicInteger joined = new AtomicInteger(-1);
                            Consumer<EntityJoinLevelEvent> listener = event -> {
                                if (!event.getLevel().isClientSide()
                                        && Sandboxes.is(event.getLevel().dimension(), SandboxPurpose.SIMULATION)
                                        && event.getEntity().getUUID().equals(id)) {
                                    joined.compareAndSet(
                                            -1, event.getLevel().getServer().getTickCount());
                                }
                            };
                            NeoForge.EVENT_BUS.addListener(
                                    EventPriority.NORMAL, false, EntityJoinLevelEvent.class, listener);
                            ctx.put(PIG_JOINED_TICK, joined);
                            ctx.put(WATCHING_PIG, (Runnable) () -> NeoForge.EVENT_BUS.unregister(listener));
                        })
                        .step("Play", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                        .timeoutMs(15_000)
                        .waitUntil(
                                "simulating the scene, in a copy of its edit level",
                                ctx -> SimulationState.active()
                                        && SimulationState.last().stage() == SimulationStage.SCENE
                                        && Sandboxes.is(level(), SandboxPurpose.SIMULATION))
                        // what stands in a chunk is sent with it, not once the client next says where the player is
                        // (doc 65 §10.21): for a player standing still that was sometimes a second later. Counted in
                        // the server's ticks, from the later of its chunk here and it on the server: on a busy machine
                        // the client ticks on while the server falls behind, and the copy's pig is read from disk after
                        // its chunk may have gone
                        .waitUntil("the pig's chunk here, then the pig drawn", ctx -> {
                            var level = Minecraft.getInstance().level;
                            int serverTick = ctx.mc().getSingleplayerServer().getTickCount();
                            Vec3 at = ctx.get(PIG_AT);
                            if (ctx.get(PIG_CHUNK_TICK) == null
                                    && level.hasChunk(
                                            SectionPos.blockToSectionCoord(at.x),
                                            SectionPos.blockToSectionCoord(at.z))) {
                                ctx.put(PIG_CHUNK_TICK, serverTick);
                            }
                            if (ctx.get(PIG_TICK) == null && samePig(ctx)) {
                                ctx.put(PIG_TICK, serverTick);
                            }
                            return samePig(ctx)
                                    && Minecraft.getInstance().levelRenderer.isSectionCompiled(pig().blockPosition());
                        })
                        .check("the pig came within 3 server ticks of its chunk, or of the server having it", ctx -> {
                            Integer chunk = ctx.get(PIG_CHUNK_TICK);
                            if (chunk == null) {
                                return false;
                            }
                            int joined = ctx.<AtomicInteger>get(PIG_JOINED_TICK).get();
                            int here = ctx.get(PIG_TICK);
                            ctx.log("server ticks: its chunk here " + chunk + ", the pig on the server " + joined
                                    + ", the pig here " + here);
                            return here - Math.max(chunk, joined) <= 3;
                        })
                        .step("stop watching for the pig", SceneObjectsScenario::stopWatchingPig)
                        .waitUntil("the body and the pig in the copy too", ctx -> sameBody(ctx) && samePig(ctx))
                        .check(
                                "the player put at the spawn anchor",
                                ctx -> Minecraft.getInstance().player.position().distanceTo(ctx.get(ANCHOR_AT)) < 0.01)
                        .waitUntil("playing as the hero", ctx -> playsAsHero(ctx))
                        .waitUntil(
                                "the lamp's speed as set for the scene in the copy",
                                ctx -> walk(ctx) != null && walk(ctx).speed() == 2f)
                        .check("the walk added for the scene in the copy too", ctx -> walksOnLamp(ctx) == 2)
                        .check("the copy runs", ctx -> !Minecraft.getInstance()
                                .level
                                .tickRateManager()
                                .isFrozen())
                        .waitUntil("the editor back", ctx -> ESEditor.current() != null)
                        .waitUntil(
                                "the Inspector still on the pig",
                                ctx -> inspected(ctx) != null
                                        && inspected(ctx).entity().getUUID().equals(ctx.get(PIG))
                                        && inspected(ctx).isCurrent())
                        // a hidden pane's rows are not made: its selection comes back as it is shown
                        .step(
                                "the Runtime pane forward",
                                ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView))
                        .waitUntil("the pig still selected in it", ctx -> pigSelected(ctx))
                        .waitUntil(
                                "Edit Mode still on, looked through from where it was, the same way",
                                ctx -> keptAsNoted(ctx))
                        .settleMs(300)
                        .screenshot("02_simulating")
                        .step("Stop", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                        .waitUntil(
                                "back in the edit level, the editor back",
                                ctx -> !SimulationState.active() && level().equals(ctx.get(LEVEL)) && inLevel(ctx))
                        .check("as themselves again", ctx -> !playsAsHero(ctx))
                        .waitUntil("frozen again", ctx -> Minecraft.getInstance()
                                .level
                                .tickRateManager()
                                .isFrozen())
                        // come back with the camera off the player: what stands there is sent all the same
                        .waitUntil("the body there as it was", ctx -> sameBody(ctx) && samePig(ctx))
                        .step(
                                "the Runtime pane forward again",
                                ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).runtimeView))
                        .waitUntil("the pig selected again", ctx -> pigSelected(ctx))
                        .waitUntil("Edit Mode still on, the camera where it was", ctx -> keptAsNoted(ctx))
                        .step(
                                "Edit Mode off",
                                ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                        .waitUntil(
                                "the player looked through again, as before Play",
                                ctx -> !FreeCamera.active()
                                        && Minecraft.getInstance().getCameraEntity() == Minecraft.getInstance().player
                                        && Minecraft.getInstance().options.getCameraType() == ctx.get(PERSPECTIVE)));

        s.group("Plays As cleared from its row", g -> g.step(
                        "the scene's settings forward", ctx -> ESEditor.bringForward(session(ctx).view))
                .waitUntil("its Clear drawn", ctx -> laidOut(ctx, "#es_scene_view_player_clear"))
                .step("Clear", ctx -> press(ctx, "#es_scene_view_player_clear"))
                .waitUntil(
                        "played as the player again",
                        ctx -> session(ctx).player().isEmpty()));

        s.group("From Camera: Play starts the player where Edit Mode's camera is, looking its way", g -> g.step(
                        "the Game view forward", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .waitUntil(
                        "where it starts on its bar, the stage's place, a scene being simulated on itself",
                        ctx -> laidOut(ctx, "#es_simulation_scene_start") && !laidOut(ctx, "#es_simulation_stage"))
                .step("From Camera", ctx -> startSelector(ctx).setValue(EditorSimulation.SceneStart.CAMERA, true))
                .check(
                        "remembered",
                        ctx -> EsUiTest.editor(ctx).simulation.sceneStart() == EditorSimulation.SceneStart.CAMERA)
                .step("move the pointer off the bar, and its tooltip with it", ctx -> ctx.input()
                        .moveTo(40, 300))
                .screenshot("12_from_camera")
                .step("Edit Mode on", ctx -> {
                    if (!EsUiTest.editor(ctx).gameView.isEditing()) {
                        EsUiTest.editor(ctx).gameView.toggleEditMode();
                    }
                })
                .waitUntil("its camera on", ctx -> FreeCamera.active())
                .step("the camera turned off the way it looked, noted", ctx -> {
                    FreeCamera.turn(-45, 15);
                    ctx.put(CAMERA_FROM, FreeCamera.position());
                    ctx.put(CAMERA_YAW, FreeCamera.yaw());
                })
                .step("Play", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .timeoutMs(15_000)
                .waitUntil(
                        "simulating the scene",
                        ctx -> SimulationState.active()
                                && SimulationState.last().stage() == SimulationStage.SCENE
                                && Sandboxes.is(level(), SandboxPurpose.SIMULATION))
                .waitUntil("the player's eyes where the camera was, looking its way", ctx -> {
                    var player = Minecraft.getInstance().player;
                    Vec3 camera = ctx.get(CAMERA_FROM);
                    // across: a player Play makes fall falls straight down
                    return Math.abs(player.getX() - camera.x) < 0.01
                            && Math.abs(player.getZ() - camera.z) < 0.01
                            && player.getEyeY() <= camera.y + 0.01
                            && Math.abs(Mth.wrapDegrees(player.getYRot() - ctx.<Float>get(CAMERA_YAW))) < 0.5f;
                })
                .waitUntil("the editor back", ctx -> ESEditor.current() != null)
                .step("Stop", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .waitUntil(
                        "back in the edit level",
                        ctx -> !SimulationState.active() && level().equals(ctx.get(LEVEL)) && inLevel(ctx))
                .step("Edit Mode off", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                .waitUntil("the player looked through again", ctx -> !FreeCamera.active())
                .step("From Spawn again, as it was", ctx -> startSelector(ctx)
                        .setValue(EditorSimulation.SceneStart.SPAWN, true)));

        // doc 65 §10.20 rule 12: the scene's edit session lasts through its simulation, and that alone once drew them
        s.group("its anchor drawn in the edit level; in its simulation only with Edit Mode on", g -> g.step(
                        "the Game view forward", ctx -> ESEditor.bringForward(EsUiTest.editor(ctx).gameView))
                .waitUntil(
                        "Edit Mode off, the anchor here",
                        ctx -> !EsUiTest.editor(ctx).gameView.isEditing()
                                && !FreeCamera.active()
                                && clientAnchor(ctx) != null)
                .check("drawn", ctx -> anchorDrawn(ctx))
                .step("Play", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .timeoutMs(15_000)
                .waitUntil(
                        "simulating the scene, its anchor in the copy",
                        ctx -> SimulationState.active()
                                && SimulationState.last().stage() == SimulationStage.SCENE
                                && Sandboxes.is(level(), SandboxPurpose.SIMULATION)
                                && clientAnchor(ctx) != null)
                .waitUntil("the editor back", ctx -> ESEditor.current() != null)
                .check("Edit Mode off", ctx -> !EsUiTest.editor(ctx).gameView.isEditing() && !FreeCamera.active())
                .check("not drawn", ctx -> !anchorDrawn(ctx))
                .step("Edit Mode on", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                .waitUntil("its camera on", ctx -> FreeCamera.active())
                .check("drawn", ctx -> anchorDrawn(ctx))
                .step("Edit Mode off", ctx -> EsUiTest.editor(ctx).gameView.toggleEditMode())
                .waitUntil("its camera off", ctx -> !FreeCamera.active())
                .check("not drawn again", ctx -> !anchorDrawn(ctx))
                .step("Stop", ctx -> EsUiTest.editor(ctx).simulation.playOrStop())
                .timeoutMs(15_000)
                .waitUntil(
                        "back in the edit level, its anchor there",
                        ctx -> !SimulationState.active()
                                && level().equals(ctx.get(LEVEL))
                                && inLevel(ctx)
                                && clientAnchor(ctx) != null)
                .check("drawn there again", ctx -> anchorDrawn(ctx)));

        s.group("the scene saved before imported into it: a copy of all of it, one step", g -> g.step(
                        "the scene's settings forward", ctx -> ESEditor.bringForward(session(ctx).view))
                .waitUntil("its Import Scene drawn", ctx -> laidOut(ctx, "#es_scene_view_import_scene"))
                .settleMs(200)
                .step("Import Scene…", ctx -> press(ctx, "#es_scene_view_import_scene"))
                .waitUntil("its list drawn", ctx -> laidOut(ctx, "#es_scene_import_scene_id"))
                .step("the scene saved before picked", ctx -> {
                    @SuppressWarnings("unchecked")
                    var picker =
                            (SearchComponentConfigurator<ResourceLocation>) element(ctx, "#es_scene_import_scene_id");
                    picker.searchComponent.setValue(SCENE, true);
                })
                .step("Import", ctx -> press(ctx, "#es_scene_import_scene_confirm"))
                .waitUntil(
                        "on its way in, a scene's, named after it",
                        ctx -> session(ctx).paste() != null
                                && session(ctx).paste().clip().isScene()
                                && session(ctx).paste().clip().name().equals(SCENE.getPath()))
                .step("count the pigs and the lamps", ctx -> {
                    ctx.put(PIGS, count(Pig.class::isInstance));
                    ctx.put(LAMPS, count(entity -> wears(ctx, entity)));
                })
                .waitUntil("its Paste drawn", ctx -> laidOut(ctx, "#es_scene_view_paste_confirm"))
                .step("Paste", ctx -> press(ctx, "#es_scene_view_paste_confirm"))
                .waitUntil(
                        "in: a pig and a lamp more, new objects",
                        ctx -> count(Pig.class::isInstance) == ctx.<Integer>get(PIGS) + 1
                                && count(entity -> wears(ctx, entity)) == ctx.<Integer>get(LAMPS) + 1)
                .waitUntil(
                        "a step called after the scene",
                        ctx -> historySays(
                                ctx, Component.translatable("es.scene.history.import_scene", SCENE.getPath())))
                .settleMs(200)
                .screenshot("10_imported")
                .step("close it", ctx -> EsUiTest.editor(ctx).closeCurrentProject(false, null))
                .waitUntil("home", ctx -> !SceneEditState.editing() && level().equals(ctx.get(HOME))));
    }

    private static SceneSession session(TestContext ctx) {
        SceneSession session = EsUiTest.editor(ctx).sceneSession();
        ctx.require("a scene is open", session != null);
        return session;
    }

    /** The anchor remembered, on this client; null while it has none. */
    @Nullable
    private static Entity clientAnchor(TestContext ctx) {
        UUID id = ctx.get(ANCHOR);
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity instanceof SceneAnchor && entity.getUUID().equals(id)) {
                return entity;
            }
        }
        return null;
    }

    /**
     * Whether the anchor remembered is drawn here: its renderer asked as the level's renderer asks it, from beside it
     * and nothing culled — what the camera happens to look at is not what is asked.
     */
    private static boolean anchorDrawn(TestContext ctx) {
        Entity anchor = clientAnchor(ctx);
        ctx.require("the anchor here", anchor != null);
        Vec3 eye = anchor.position().add(0, 1, 0);
        Frustum everything = new Frustum(new Matrix4f(), new Matrix4f().setOrtho(-64, 64, -64, 64, -64, 64));
        everything.prepare(eye.x, eye.y, eye.z);
        return ctx.mc().getEntityRenderDispatcher().shouldRender(anchor, everything, eye.x, eye.y, eye.z);
    }

    /** The anchor remembered, as the server has it; null when it has none. */
    @Nullable
    private static Entity serverAnchor(TestContext ctx) {
        UUID id = ctx.get(ANCHOR);
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                var found = ServerSide.findEntity(entity.getId());
                return found != null && found.isPresent() ? found.get() : null;
            }
        }
        return null;
    }

    /** The pig remembered selected in Runtime, the Inspector on it. */
    private static boolean pigSelected(TestContext ctx) {
        UUID id = ctx.get(PIG);
        DebugHierarchyNode selected = EsUiTest.editor(ctx).runtime.selectedRow();
        Entity row = selected == null ? null : selected.resolveEntity();
        return inspected(ctx) != null
                && inspected(ctx).entity().getUUID().equals(id)
                && row != null
                && row.getUUID().equals(id);
    }

    private static int count(Predicate<Entity> which) {
        int found = 0;
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (which.test(entity)) {
                found++;
            }
        }
        return found;
    }

    private static boolean wears(TestContext ctx, Entity entity) {
        ResourceLocation prefab = ctx.get(PREFAB);
        return IESEntity.of(entity).esMounts().stream()
                .anyMatch(mount -> mount.prefab().equals(prefab));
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

    /** Whether the server's pig is named {@code name}; false too when it did not answer. */
    private static boolean serverPigNamed(String name) {
        Pig there = serverPig();
        return there != null
                && there.getCustomName() != null
                && name.equals(there.getCustomName().getString());
    }

    /** The scene group's name field in the Inspector. */
    private static TextField nameField(TestContext ctx) {
        return (TextField) element(ctx, "#es_runtime_entity_scene_name_field");
    }

    private static boolean nameRowSays(TestContext ctx, String name) {
        return name.equals(nameField(ctx).getValue());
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

    private static void stopWatchingPig(TestContext ctx) {
        if (ctx.state().remove(WATCHING_PIG) instanceof Runnable watching) {
            watching.run();
        }
    }

    private static boolean samePig(TestContext ctx) {
        Pig pig = pig();
        UUID id = ctx.get(PIG);
        return pig != null && pig.getUUID().equals(id);
    }

    @SuppressWarnings("unchecked")
    private static Selector<SceneView.SpawnChoice> spawnSelector(TestContext ctx) {
        return (Selector<SceneView.SpawnChoice>) element(ctx, "#es_scene_view_spawn");
    }

    @SuppressWarnings("unchecked")
    private static Selector<EditorSimulation.SceneStart> startSelector(TestContext ctx) {
        return (Selector<EditorSimulation.SceneStart>) element(ctx, "#es_simulation_scene_start");
    }

    private static boolean playsAsHero(TestContext ctx) {
        ResourceLocation hero = ctx.get(HERO);
        var player = Minecraft.getInstance().player;
        return player != null
                && IESEntity.of(player).esMounts().stream()
                        .anyMatch(mount -> mount.prefab().equals(hero));
    }

    /** The walk component's name, as the History says it. */
    private static final String WALK_NAME =
            ESComponents.of(WalkForwardComponent.TYPE).displayName();

    /** How many walk components the lamp's top has on this client; -1 while its tree is not there. */
    private static int walksOnLamp(TestContext ctx) {
        PrefabInstance tree = tree(ctx);
        if (tree == null) {
            return -1;
        }
        int walks = 0;
        for (var component : tree.root().components()) {
            if (component instanceof WalkForwardComponent) {
                walks++;
            }
        }
        return walks;
    }

    /** The Inspector's group of the {@code index}th walk component of the object it shows; null while none. */
    @Nullable
    private static ConfiguratorGroup walkGroup(TestContext ctx, int index) {
        RuntimeObjectInspector shown = running(ctx);
        if (shown == null) {
            return null;
        }
        int at = 0;
        for (var component : shown.object().components()) {
            if (component instanceof WalkForwardComponent && at++ == index) {
                return shown.groupOf(component);
            }
        }
        return null;
    }

    /** The prefab's shade under the lamp on this client; null once taken out. */
    @Nullable
    private static ESObject shade(TestContext ctx) {
        PrefabInstance tree = tree(ctx);
        return tree == null ? null : childNamed(tree.root(), SHADE);
    }

    /** How far the shade is from where it was noted, in its parent; NaN while it is not there. */
    private static float shadeMoved(TestContext ctx) {
        ESObject shade = shade(ctx);
        return shade == null ? Float.NaN : shade.transform().localPosition().distance(ctx.<Vector3f>get(SHADE_AT));
    }

    /** Whether the server's lamp's mount sets where the shade is; null when the server did not answer. */
    @Nullable
    private static Boolean serverPlacesShade(TestContext ctx) {
        MountOverrides overrides = serverOverrides(ctx);
        return overrides == null ? null : overrides.isOverridden(ctx.get(SHADE_ID), null, List.of("t"));
    }

    /** The Position row of the object the Inspector shows; null while none is drawn. */
    @Nullable
    private static Configurator positionRow(TestContext ctx) {
        return running(ctx) == null ? null : rowOf(EsUiTest.editor(ctx).inspectorView, "localPosition");
    }

    @Nullable
    private static Configurator rowOf(UIElement at, String field) {
        if (at instanceof Configurator row
                && row.getSourceField() != null
                && row.getSourceField().getName().equals(field)) {
            return row;
        }
        for (UIElement child : at.getChildren()) {
            Configurator found = rowOf(child, field);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Of the gizmo's two level arrows, X and Z, the one longer on screen; -1 while neither is drawn long enough. */
    private static int longerArrow(TestContext ctx) {
        double x = arrowLength(ctx, 0);
        double z = arrowLength(ctx, 2);
        return Math.max(x, z) < 10 ? -1 : x >= z ? 0 : 2;
    }

    private static double arrowLength(TestContext ctx, int axis) {
        float[] base = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 0);
        float[] tip = EsUiTest.editor(ctx).gameView.arrowForTests(axis, 1);
        return base == null || tip == null ? 0 : Math.hypot(tip[0] - base[0], tip[1] - base[1]);
    }

    @Nullable
    private static ESObject childNamed(ESObject parent, String name) {
        for (ESObject child : parent.childObjects()) {
            if (child.name().equals(name)) {
                return child;
            }
        }
        return null;
    }

    private static DebugHierarchyNode objectNode(ESObject object) {
        return DebugHierarchyNode.of(object, DebugHierarchyNode.Listing.EVERYTHING);
    }

    @Nullable
    private static UIElement objectRow(TestContext ctx, @Nullable ESObject object) {
        return object == null ? null : EsUiTest.editor(ctx).runtime.rowForTests(objectNode(object));
    }

    @Nullable
    private static UIElement componentRow(TestContext ctx, @Nullable ESComponent component) {
        DebugHierarchyNode node =
                component == null ? null : DebugHierarchyNode.of(component, DebugHierarchyNode.Listing.EVERYTHING);
        return node == null ? null : EsUiTest.editor(ctx).runtime.rowForTests(node);
    }

    /** This client's queued work run — the packets in — till {@code done}, for up to two seconds, within one step. */
    private static boolean takeIn(BooleanSupplier done) {
        Minecraft mc = Minecraft.getInstance();
        long until = System.nanoTime() + 2_000_000_000L;
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > until) {
                return false;
            }
            if (!mc.pollTask()) {
                Thread.onSpinWait();
            }
        }
        return true;
    }

    private static boolean shown(TestContext ctx, String selector) {
        var found = ctx.query().select(selector).list();
        return !found.isEmpty() && found.getFirst().element().isDisplayed();
    }

    /** Shown and laid out: a row just made sits at 0, 0 till its first layout, where a click lands elsewhere. */
    private static boolean laidOut(TestContext ctx, String selector) {
        return shown(ctx, selector) && laidOut(element(ctx, selector));
    }

    private static boolean laidOut(@Nullable UIElement element) {
        return element != null
                && element.isDisplayed()
                && element.getSizeWidth() > 0
                && element.getPositionX() > 0
                && element.getPositionY() > 0;
    }

    /** The steps the server's History of the scene has made; -1 when it did not answer. */
    private static int serverSteps() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        UUID self = Minecraft.getInstance().player.getUUID();
        Integer steps = server == null
                ? null
                : ServerSide.read(
                        () -> {
                            var player = server.getPlayerList().getPlayer(self);
                            return player == null ? -1 : SceneEditing.revision(player);
                        },
                        2_000);
        return steps == null ? -1 : steps;
    }

    /** Edit Mode on, its camera looked through, where and as it was noted. */
    private static boolean keptAsNoted(TestContext ctx) {
        return EsUiTest.editor(ctx).gameView.isEditing()
                && FreeCamera.active()
                && Minecraft.getInstance().getCameraEntity() instanceof Marker
                && FreeCamera.position().distanceTo(ctx.get(CAMERA)) < 1e-6
                && FreeCamera.yaw() == ctx.<Float>get(YAW)
                && FreeCamera.pitch() == ctx.<Float>get(PITCH);
    }

    /** The History's latest entry says {@code name}. */
    private static boolean historySays(TestContext ctx, Component name) {
        var current = EsUiTest.editor(ctx).historyView.getCurrentHistory();
        return current != null && current.name().getString().equals(name.getString());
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
