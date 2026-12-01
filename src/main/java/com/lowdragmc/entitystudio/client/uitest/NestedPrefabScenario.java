package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.view.ESObjectTreeNode;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * A nested prefab edited through the real gestures (doc 42 §6): drop from the asset browser, typing in
 * the Inspector, Revert/Apply menus, the Hierarchy menu, the Overrides list, Ctrl+Z/Ctrl+Y. Checks what
 * the author sees and what reaches the files. Objects are selected through {@code HierarchyView.select}.
 */
@LDLRegisterClient(
        name = "es_nested_prefab",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NestedPrefabScenario implements UIScenario {

    private static final String SWORD = "es.nested.sword";
    private static final String KNIGHT = "es.nested.knight";
    /** The blade's id in the knight — the same object across every re-placement an Apply makes. */
    private static final String BLADE = "es.nested.blade";

    private static final String GEM = "es.nested.gem";
    private static final String SWORD_TOP = "es.nested.sword_top";
    private static final String RENDERER_ID = "es.nested.renderer_id";
    private static final String SINCE = "es.nested.since";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "nesting")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        // ---- 0. a sword with a blade and a gem, and a knight with an empty hand
        s.step("write the sword and the knight", ctx -> {
            ESObject sword = new ESObject("Sword");
            sword.addComponent(new MeshRendererComponent());
            sword.addChild(new ESObject("Blade"));
            sword.addChild(new ESObject("Gem"));
            ctx.put(SWORD, EsFixtures.writePrefab("uitest_nested_sword", sword));
            ESObject knight = new ESObject("Knight");
            knight.addChild(new ESObject("Hand"));
            ctx.put(KNIGHT, EsFixtures.writePrefab("uitest_nested_knight", knight));
        });
        openKnight(s, "open the knight");

        // ---- 1. the sword dragged out of the asset browser onto the hand
        s.step(
                "arm a drag of the sword's file",
                ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(SWORD)), "sword"));
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Hand");
        s.waitUntil("the hand holds an occurrence of the sword", ctx -> {
                    ESObject hand = root(ctx).findByName("Hand");
                    ESObject sword = hand == null || hand.childObjects().isEmpty()
                            ? null
                            : hand.childObjects().getFirst();
                    return sword != null && PrefabUtility.isOutermostInstanceRoot(sword);
                })
                .step("remember who is who", ctx -> {
                    ESObject sword = root(ctx).findByName("Hand").childObjects().getFirst();
                    ctx.put(SWORD_TOP, sword.uuid());
                    ctx.put(BLADE, sword.findByName("Blade").uuid());
                    ctx.put(GEM, sword.findByName("Gem").uuid());
                })
                .check(
                        "with the sword's own objects, each linked to where it came from",
                        ctx -> blade(ctx) != null && blade(ctx).prefabLink() != null && gem(ctx) != null)
                .check("and nothing overridden but where it is", ctx -> !overrides(ctx)
                        .hasAnyOverrides(false));

        // ---- 2. an own property: typed, marked, reverted from its row, undone and redone
        s.step("select the blade", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(blade(ctx)))
                .waitUntil("the Inspector shows the blade", ctx -> inspected(ctx) == blade(ctx));
        s.typeInto("#es_object_name", "Edge").key(GLFW.GLFW_KEY_ENTER);
        s.waitUntil("the blade is called Edge", ctx -> "Edge".equals(blade(ctx).name()))
                .waitUntil("its name row is marked", ctx -> configurator(ctx, "#es_own_name")
                        .isOverridden())
                .check("and the occurrence says the blade differs", ctx -> overrides(ctx)
                        .isOverridden(blade(ctx), false))
                .waitUntil("its Hierarchy row reads Edge", ctx -> rowWords(ctx, "#es_hier_Blade", "Edge") != null)
                .check(
                        "and is not bold: Unity's Hierarchy does not embolden an overridden object",
                        ctx -> rowWords(ctx, "#es_hier_Blade", "Edge").toFlatList().stream()
                                .noneMatch(part -> part.getStyle().isBold()));
        // the menu opens on the press, over the row: the builder's own right-click would then refuse
        // the release as occluded, which is the menu doing its job
        EsUiTest.rightClickPoint(s, "right-click the name row", labelOf("#es_own_name"));
        clickMenuLeafExactly(s, "revert the name from its row", "Revert");
        s.waitUntil("the blade is called Blade again", ctx -> "Blade"
                        .equals(blade(ctx).name()))
                .waitUntil("and its row is not marked", ctx -> !configurator(ctx, "#es_own_name")
                        .isOverridden());
        // ⚠️ out of the name field first: a focused text field takes Ctrl+Z for its own text, which is
        // what an author gets too until they click away
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).waitUntil("Ctrl+Z undoes the revert", ctx -> "Edge"
                .equals(blade(ctx).name()));
        s.key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL).waitUntil("Ctrl+Y does it again", ctx -> "Blade"
                .equals(blade(ctx).name()));
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).waitUntil("undo once more, back to Edge", ctx -> "Edge"
                .equals(blade(ctx).name()));
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("and past the typing itself: a row edit is on the History stack too", ctx -> "Blade"
                        .equals(blade(ctx).name()));

        // ---- 3. a component field, marked on its row, applied to the sword's own file
        s.step("select the sword", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(swordTop(ctx)))
                .waitUntil("the Inspector shows the sword", ctx -> inspected(ctx) == swordTop(ctx));
        // a component's rows start folded away for an object shown for the first time: open the
        // group from its bar, as an author does, before reaching for a switch inside it
        s.click("#es_component_icon_mesh_renderer");
        s.waitUntil(
                "the renderer's instancing switch is laid out",
                ctx -> ElementBounds.of(fieldRow(ctx, "gpuInstancing").toggle.toggleButton)
                                .width()
                        > 0);
        // the switch's own button: the rest of a Toggle is its (empty) label
        EsUiTest.clickPoint(s, "click the renderer's instancing switch", ctx -> {
            var bounds = ElementBounds.of(fieldRow(ctx, "gpuInstancing").toggle.toggleButton);
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.waitUntil("the sword draws uninstanced now", ctx -> !renderer(swordTop(ctx))
                        .allowsInstancing())
                .waitUntil("that row is marked", ctx -> fieldRow(ctx, "gpuInstancing")
                        .isOverridden())
                .check(
                        "and so is the component's bar",
                        ctx -> fieldRow(ctx, "gpuInstancing").getParent() != null
                                && groupOf(fieldRow(ctx, "gpuInstancing")) != null
                                && groupOf(fieldRow(ctx, "gpuInstancing")).isOverridden());
        EsUiTest.clickPoint(s, "open the sword's Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil(
                        "the Overrides list is open",
                        ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1)
                // in the list's own lines: the Inspector's row behind it holds the same words
                .check("it names the change by its Inspector row, not by the key it is saved under", ctx -> {
                    String row =
                            Component.translatable("es.renderer.gpu_instancing").getString();
                    List<String> lines = new ArrayList<>();
                    collectLabels(ctx.query().type(Dialog.class).one().element(), lines);
                    ctx.log("the list says: " + lines);
                    return lines.stream().anyMatch(line -> line.contains(" · " + row));
                })
                .step("close it", ctx -> {
                    for (var dialog : ctx.query().type(Dialog.class).list()) {
                        ((Dialog) dialog.element()).close();
                    }
                })
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);
        s.step("right-click the switch's row", ctx -> {
            var bounds = ElementBounds.of(fieldRow(ctx, "gpuInstancing").label);
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_RIGHT);
        });
        EsUiTest.clickMenuLeaf(s, "apply it to the sword", "Apply to Prefab");
        s.waitUntil("the sword's own file says so", ctx -> !renderer(swordFile(ctx))
                        .allowsInstancing())
                .waitUntil(
                        "and it is no override any more", ctx -> !overrides(ctx).isOverridden(swordTop(ctx), false))
                .check("the sword on the hand still draws it uninstanced", ctx -> !renderer(swordTop(ctx))
                        .allowsInstancing());
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z writes the sword's file back", ctx -> renderer(swordFile(ctx))
                        .allowsInstancing())
                .waitUntil("and the knight's override with it", ctx -> overrides(ctx)
                        .isOverridden(swordTop(ctx), false));
        s.key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL).waitUntil("Ctrl+Y applies it again", ctx -> !renderer(swordFile(ctx))
                .allowsInstancing());
        // undone after the sword was saved again elsewhere, the Apply leaves that save alone. In one step, so
        // the refresh the save brings cannot land in between
        s.step("save the sword from elsewhere, and undo the Apply", ctx -> {
            var library = NestedPrefabEditing.library();
            CompoundTag elsewhere = library.read(ctx.get(SWORD)).copy();
            elsewhere.putBoolean("uitest_saved_elsewhere", true);
            library.write(ctx.get(SWORD), elsewhere);
            EsUiTest.editor(ctx).historyView.undo();
        });
        s.waitUntil("the author is told why", ctx -> ctx.query().type(Dialog.class).list().stream()
                        .anyMatch(dialog -> EsUiTest.textOf(dialog.element()).contains("saved again")))
                .check(
                        "and the sword's file is as it was saved elsewhere",
                        ctx -> NestedPrefabEditing.library()
                                        .read(ctx.get(SWORD))
                                        .contains("uitest_saved_elsewhere")
                                && !renderer(swordFile(ctx)).allowsInstancing());
        s.step("close the notice", ctx -> {
            for (var dialog : ctx.query().type(Dialog.class).list()) {
                ((Dialog) dialog.element()).close();
            }
        });
        s.waitUntil(
                "the save reaches the knight",
                ctx -> EsUiTest.editor(ctx).historyView.getRedoStack().isEmpty());

        // ---- 3b. the renderer taken off from its bar's menu and put back by Ctrl+Z: the very component,
        // its id with it — or the occurrence reads one of the sword's taken off and one of the kind added
        s.step(
                "remember the renderer's id",
                ctx -> ctx.put(RENDERER_ID, renderer(swordTop(ctx)).id()));
        EsUiTest.clickPoint(s, "open the renderer's menu", EsUiTest.at("#es_component_menu_mesh_renderer"));
        s.settleMs(300).awaitElement("#es_menu_remove_component");
        EsUiTest.clickPoint(s, "take the renderer off", EsUiTest.at("#es_menu_remove_component"));
        s.waitUntil("the sword has no renderer", ctx -> renderer(swordTop(ctx)) == null)
                .check(
                        "and the occurrence says it took the sword's off",
                        ctx -> overrides(ctx).removedComponents(swordTop(ctx)).size() == 1);
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z puts it back", ctx -> renderer(swordTop(ctx)) != null)
                .check(
                        "the very component: its id with it",
                        ctx -> renderer(swordTop(ctx)).id().equals(ctx.get(RENDERER_ID)))
                .check(
                        "so the occurrence took nothing off and added nothing",
                        ctx -> overrides(ctx).removedComponents(swordTop(ctx)).isEmpty()
                                && !overrides(ctx).isAdded(renderer(swordTop(ctx))));
        s.key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Y takes it off again", ctx -> renderer(swordTop(ctx)) == null);
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "and Ctrl+Z brings it back once more, still itself",
                        ctx -> renderer(swordTop(ctx)) != null
                                && renderer(swordTop(ctx)).id().equals(ctx.get(RENDERER_ID)));

        // ---- 4. structure from the Hierarchy's own menu: an object added under the blade, the gem left out
        s.step(
                "put the blade's row on screen",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(blade(ctx)));
        EsUiTest.rightClickPoint(s, "right-click the blade's row", EsUiTest.at("#es_hier_Blade"));
        EsUiTest.clickMenuLeaf(s, "add a child to the blade", "Add Child Object");
        s.waitUntil(
                        "the blade has a child of the knight's own",
                        ctx -> !blade(ctx).childObjects().isEmpty())
                .check("which the occurrence counts as added", ctx -> overrides(ctx)
                        .isAdded(blade(ctx).childObjects().getFirst()));
        s.step(
                "put the gem's row on screen",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(gem(ctx)));
        EsUiTest.rightClickPoint(s, "right-click the gem's row", EsUiTest.at("#es_hier_Gem"));
        EsUiTest.clickMenuLeaf(s, "take the gem out", "Remove Object");
        s.waitUntil("the gem is gone", ctx -> gem(ctx) == null)
                .check(
                        "and the occurrence says it left it out",
                        ctx -> overrides(ctx).removedObjects().size() == 1);

        // ---- 5. a source object stays where its prefab put it
        s.step(
                "put the blade's row on screen again",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.select(blade(ctx)));
        s.drag("#es_hier_Blade", "#es_hier_Hand");
        s.check(
                "dragging the blade onto the hand did nothing",
                ctx -> blade(ctx).parent() == swordTop(ctx));

        // ---- 6. saved as a record, and read back the same
        s.blur();
        s.key(GLFW.GLFW_KEY_S, Keys.MOD_CONTROL).settleMs(400);
        s.check("the knight's file holds the sword as a record, not as its objects", ctx -> {
            CompoundTag hand = knightFile(ctx)
                    .getCompound("root")
                    .getList("children", Tag.TAG_COMPOUND)
                    .getCompound(0);
            CompoundTag entry = hand.getList("children", Tag.TAG_COMPOUND).getCompound(0);
            ctx.log("the hand's child: " + entry);
            PrefabInstanceRecord record = PrefabInstanceRecord.read(entry);
            return PrefabInstanceRecord.isRecord(entry)
                    && record != null
                    && record.addedObjects().size() == 1
                    && record.removedObjects().size() == 1
                    && !entry.toString().contains("\"Blade\"");
        });
        openKnight(s, "open the knight again");
        s.check("the sword comes back as it was left", ctx -> {
            ESObject sword = root(ctx).findByName("Hand").childObjects().getFirst();
            return PrefabUtility.isOutermostInstanceRoot(sword)
                    && sword.findByName("Gem") == null
                    && sword.findByName("Blade") != null
                    && !sword.findByName("Blade").childObjects().isEmpty();
        });

        // ---- 7. a prefab that would hold itself is refused, and says so
        s.step(
                "arm a drag of the knight's own file",
                ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(KNIGHT)), "knight"));
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Hand");
        s.waitUntil("a dialog says why", ctx -> ctx.query().type(Dialog.class).count() > 0)
                .check(
                        "and nothing was placed",
                        ctx -> root(ctx).findByName("Hand").childObjects().size() == 1);
        s.step("close it", ctx -> {
            for (var dialog : ctx.query().type(Dialog.class).list()) {
                ((Dialog) dialog.element()).close();
            }
        });

        // ---- 8. Revert All, from the Overrides list on the sword's Inspector header
        s.step("select the sword", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(swordTopByName(ctx)))
                .waitUntil(
                        "the Inspector shows its prefab header",
                        ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        s.step(
                "unfold the sword's row, as an author looking into it would",
                ctx -> EsUiTest.prefab(ctx).hierarchyView.treeList.expandNode(treeNode(ctx, swordTopByName(ctx))));
        // both open a dialog as they are pressed, over themselves: raw clicks, not the builder's
        // occlusion-checked ones
        EsUiTest.clickPoint(s, "open the Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil(
                        "the Overrides list is open",
                        ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1)
                .waitUntil(
                        "as wide as what it lists: every row's words whole, every button inside",
                        ctx -> EsUiTest.fitsItsWords(
                                ctx,
                                ((Dialog) ctx.query().type(Dialog.class).one().element()).overlay));
        EsUiTest.clickPoint(s, "revert all", EsUiTest.at("#es_overrides_revert_all"));
        s.waitUntil("the gem is back and the blade holds nothing of the knight's", ctx -> {
                    ESObject sword = swordTopByName(ctx);
                    return sword.findByName("Gem") != null
                            && sword.findByName("Blade").childObjects().isEmpty();
                })
                .check("and the occurrence overrides nothing", ctx -> !PrefabOverrides.of(swordTopByName(ctx))
                        .hasAnyOverrides(false))
                .check(
                        "the list closed, as Unity's does after Revert All",
                        ctx -> ctx.query().type(Dialog.class).count() == 0)
                .check("its row is still unfolded: the same object by id, placed again", ctx -> EsUiTest.prefab(ctx)
                        .hierarchyView
                        .treeList
                        .isNodeExpanded(treeNode(ctx, swordTopByName(ctx))));

        // ---- 9. Unpack, from the Hierarchy's Prefab menu, and undone
        EsUiTest.rightClickPoint(s, "right-click the sword's row", EsUiTest.at("#es_hier_Sword"));
        EsUiTest.hoverMenuBranch(s, "open the Prefab menu", "Prefab");
        clickMenuLeafExactly(s, "unpack it", "Unpack");
        s.waitUntil(
                "the sword is the knight's own now", ctx -> swordTopByName(ctx).prefabLink() == null);
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "Ctrl+Z makes it an occurrence again",
                        ctx -> PrefabUtility.isOutermostInstanceRoot(swordTopByName(ctx)));

        // ---- 10. Ctrl+D, and Copy then Paste as Child: another occurrence each time, undone
        s.step("select the sword", ctx -> EsUiTest.prefab(ctx).hierarchyView.select(swordTopByName(ctx)));
        s.blur();
        s.key(GLFW.GLFW_KEY_D, Keys.MOD_CONTROL);
        s.waitUntil(
                        "Ctrl+D puts a second sword in the hand",
                        ctx -> root(ctx).findByName("Hand").childObjects().size() == 2)
                .check("an occurrence of its own, not the first one's objects again", ctx -> {
                    List<ESObject> swords = root(ctx).findByName("Hand").childObjects();
                    return PrefabUtility.isOutermostInstanceRoot(swords.get(1))
                            && !PrefabUtility.instanceOf(swords.get(0))
                                    .instance()
                                    .equals(PrefabUtility.instanceOf(swords.get(1))
                                            .instance())
                            && !swords.get(0)
                                    .findByName("Blade")
                                    .uuid()
                                    .equals(swords.get(1).findByName("Blade").uuid());
                });
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "Ctrl+Z takes it away",
                        ctx -> root(ctx).findByName("Hand").childObjects().size() == 1);
        EsUiTest.rightClickPoint(s, "right-click the sword's row to copy it", EsUiTest.at("#es_hier_Sword"));
        EsUiTest.clickMenuLeaf(s, "copy it", "Copy");
        EsUiTest.rightClickPoint(s, "right-click the hand's row to paste", EsUiTest.at("#es_hier_Hand"));
        EsUiTest.clickMenuLeaf(s, "paste it into the hand", "Paste as Child");
        s.waitUntil(
                        "the hand holds a pasted sword",
                        ctx -> root(ctx).findByName("Hand").childObjects().size() == 2)
                .check(
                        "an occurrence too",
                        ctx -> PrefabUtility.isOutermostInstanceRoot(
                                root(ctx).findByName("Hand").childObjects().get(1)));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "Ctrl+Z takes the paste away",
                        ctx -> root(ctx).findByName("Hand").childObjects().size() == 1);

        // ---- 11. the sword saved somewhere else reaches the open knight
        s.step("save the sword with its blade renamed, as another tab would", ctx -> {
            var library = NestedPrefabEditing.library();
            ESObject sword = PrefabFile.fromTag(library.read(ctx.get(SWORD)), library);
            sword.findByName("Blade").setName("Longblade");
            library.write(ctx.get(SWORD), PrefabFile.toTag(sword));
        });
        s.waitUntil(
                "the knight's sword has a longblade now",
                ctx -> swordTopByName(ctx).findByName("Longblade") != null);

        // ---- 12. undoing that goes back to what was on screen, and stays there while it can be redone: the
        // sword is not placed again a second later, which would also take the redo away
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "Ctrl+Z puts the sword back as it was on screen",
                        ctx -> swordTopByName(ctx).findByName("Blade") != null);
        s.step("from now", ctx -> ctx.put(SINCE, System.currentTimeMillis()));
        s.waitUntil("two seconds pass — two chances to place it again", ctx -> {
                    long since = ctx.get(SINCE);
                    return System.currentTimeMillis() - since > 2000;
                })
                .check("it stays as it was put back", ctx -> swordTopByName(ctx).findByName("Blade") != null)
                .check(
                        "and the placing again is still there to redo",
                        ctx -> !EsUiTest.editor(ctx).historyView.getRedoStack().isEmpty());
        s.key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Y places it again", ctx -> swordTopByName(ctx).findByName("Longblade") != null);
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil(
                        "Ctrl+Z puts it back once more",
                        ctx -> swordTopByName(ctx).findByName("Blade") != null);
        // a new edit takes the placing again off the redo stack: from then on the sword follows its source
        EsUiTest.rightClickPoint(s, "right-click the hand's row", EsUiTest.at("#es_hier_Hand"));
        EsUiTest.clickMenuLeaf(s, "add a child to the hand", "Add Child Object");
        s.waitUntil(
                "with nothing to redo, the sword follows its source again",
                ctx -> swordTopByName(ctx).findByName("Longblade") != null);

        s.teardown("delete the prefabs this wrote", ctx -> {
            for (String key : List.of(SWORD, KNIGHT)) {
                ResourceLocation id = ctx.get(key);
                if (id != null) {
                    File file = PrefabLoader.fileFor(id);
                    if (file.isFile() && !file.delete()) {
                        ctx.log("could not delete " + file);
                    }
                }
            }
        });
    }

    /** The tree that was open before a re-read, so the wait can tell the re-read one from it. */
    private static final String BEFORE = "es.nested.before";

    private static void openKnight(ScenarioBuilder s, String label) {
        s.step(label, ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(KNIGHT));
                    ctx.put(BEFORE, Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the knight opened: " + e, false);
                    }
                })
                .settleMs(300);
        // with a document already open, the editor asks whether to open this one in a new editor; the
        // answer an author re-reading a file gives is "no — here", which is the dialog's reject button
        s.step(label + " :here, not in a new editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
        });
        // ⚠️ a tree read from the file, not the one that was open: that one has a hand too, and
        // waiting for "a hand" would have passed on it and checked nothing (it did, once)
        s.waitUntil("the knight is read into the editor, hand and all", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            Optional<ESObject> before = ctx.get(BEFORE);
            return root != null
                    && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName("Hand") != null
                    && ctx.query().select("#es_hier_Hand").count() == 1
                    && ctx.query().type(Dialog.class).count() == 0;
        });
    }

    /** The centre of a configurator's label — where a right-click reaches the row rather than its field. */
    private static Function<TestContext, float[]> labelOf(String selector) {
        return ctx -> {
            var bounds = ElementBounds.of(configurator(ctx, selector).label);
            return new float[] {bounds.centerX(), bounds.centerY()};
        };
    }

    /** Clicks the open menu's entry whose text is exactly {@code text} — "Unpack" beside "Unpack Completely". */
    private static void clickMenuLeafExactly(ScenarioBuilder s, String label, String text) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            List<UIElement> hit = new ArrayList<>();
            List<String> said = new ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                String entry = EsUiTest.textOf(ref.element()).trim();
                said.add(entry);
                if (entry.equals(text)) {
                    hit.add(ref.element());
                }
            }
            ctx.log("menu says " + said);
            ctx.require("exactly one entry is '" + text + "' (menu: " + said + ")", hit.size() == 1);
            UIElement element = hit.getFirst();
            at[0] = element.getPositionX() + element.getSizeWidth() / 2f;
            at[1] = element.getPositionY() + element.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    // ---- what is being looked at ----

    private static void collectLabels(UIElement element, List<String> into) {
        if (element instanceof Label label) {
            into.add(EsUiTest.textOf(label));
        }
        for (UIElement child : element.getChildren()) {
            collectLabels(child, into);
        }
    }

    private static ESObject root(TestContext ctx) {
        return EsUiTest.editor(ctx).prefabRoot();
    }

    @Nullable
    private static ESObject byId(TestContext ctx, String key) {
        UUID id = ctx.get(key);
        return id == null ? null : root(ctx).findByUuid(id);
    }

    private static ESObject swordTop(TestContext ctx) {
        return byId(ctx, SWORD_TOP);
    }

    /** After a re-read the ids hold; after an unpack and an undo too. By name, for the steps that follow a reopen. */
    private static ESObject swordTopByName(TestContext ctx) {
        return root(ctx).findByName("Hand").childObjects().getFirst();
    }

    @Nullable
    private static ESObject blade(TestContext ctx) {
        return byId(ctx, BLADE);
    }

    @Nullable
    private static ESObject gem(TestContext ctx) {
        return byId(ctx, GEM);
    }

    private static PrefabOverrides overrides(TestContext ctx) {
        PrefabOverrides overrides = PrefabOverrides.of(swordTop(ctx));
        ctx.require("the sword is an occurrence", overrides != null);
        return overrides;
    }

    @Nullable
    private static ESObject inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable()
                        instanceof ESObjectInspector shown
                ? shown.object()
                : null;
    }

    private static Configurator configurator(TestContext ctx, String selector) {
        return (Configurator) ctx.query().select(selector).one().element();
    }

    /** The words on a Hierarchy row (by the id it was made with) once they say {@code name}, or null. */
    @Nullable
    private static Component rowWords(TestContext ctx, String row, String name) {
        for (var ref : ctx.query().select(row).list()) {
            Component words = textSaying(ref.element(), name);
            if (words != null) {
                return words;
            }
        }
        return null;
    }

    @Nullable
    private static Component textSaying(UIElement element, String name) {
        if (element instanceof TextElement text && text.getText().getString().equals(name)) {
            return text.getText();
        }
        for (UIElement child : element.getChildren()) {
            Component words = textSaying(child, name);
            if (words != null) {
                return words;
            }
        }
        return null;
    }

    /** The Hierarchy's row for {@code object}, as the Hierarchy builds its rows from the root. */
    private static ESObjectTreeNode treeNode(TestContext ctx, ESObject object) {
        var found = findNode(new ESObjectTreeNode(root(ctx)), object);
        ctx.require("the Hierarchy has a row for " + object.name(), found != null);
        return found;
    }

    @Nullable
    private static ESObjectTreeNode findNode(ESObjectTreeNode node, ESObject object) {
        if (node.getKey() == object) {
            return node;
        }
        for (var child : node.getChildren()) {
            var found = findNode(child, object);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The Inspector row made from the field called {@code name}. */
    private static BooleanConfigurator fieldRow(TestContext ctx, String name) {
        for (var ref : ctx.query("*").type(BooleanConfigurator.class).list()) {
            var row = (BooleanConfigurator) ref.element();
            if (row.getSourceField() != null && row.getSourceField().getName().equals(name) && row.isDisplayed()) {
                return row;
            }
        }
        ctx.require("the Inspector has a row for '" + name + "'", false);
        throw new IllegalStateException();
    }

    @Nullable
    private static Configurator groupOf(Configurator row) {
        for (UIElement at = row.getParent(); at != null; at = at.getParent()) {
            if (at instanceof ConfiguratorGroup group) {
                return group;
            }
        }
        return null;
    }

    private static MeshRendererComponent renderer(ESObject object) {
        return object.getComponent(MeshRendererComponent.class);
    }

    private static ESObject swordFile(TestContext ctx) {
        return PrefabFile.fromTag(new PrefabFile(PrefabLoader.fileFor(ctx.get(SWORD))).readTag());
    }

    private static CompoundTag knightFile(TestContext ctx) {
        return new PrefabFile(PrefabLoader.fileFor(ctx.get(KNIGHT))).readTag();
    }
}
