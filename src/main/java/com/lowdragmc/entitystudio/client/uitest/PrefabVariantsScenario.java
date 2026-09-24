package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.view.ESObjectTreeNode;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Model prefabs, variants and Replace (doc 42 §8) through the real gestures: the Prefab menu, the
 * Ctrl-drop menu, the file picker, the Overrides list, the asset browser's menu, Ctrl+Z/Ctrl+Y. Open
 * Model goes to a stand-in opener, so the test launches nothing.
 */
@LDLRegisterClient(name = "es_prefab_variants", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabVariantsScenario implements UIScenario {

    private static final String MODEL = "es.variants.model";
    private static final String SWORD = "es.variants.sword";
    private static final String SABRE = "es.variants.sabre";
    private static final String KNIGHT = "es.variants.knight";
    private static final String PLAIN = "es.variants.plain";
    /** What Open Model was handed, each time. */
    private static final String OPENED = "es.variants.opened";
    private static final String MODEL_BYTES = "es.variants.model_bytes";
    private static final String BEFORE = "es.variants.before";
    private static final String ORIGINAL = "es.variants.original";
    private static final String REPLACEMENT = "es.variants.replacement";
    private static final String PLAIN_FOX = "es.variants.plain_fox";
    private static final String PLAIN_ROOT = "es.variants.plain_root";
    private static final String PLAIN_COLLAR = "es.variants.plain_collar";
    private static final String NEW_COLLAR = "es.variants.new_collar";
    private static final String OLD_PET = "es.variants.old_pet";
    private static final String PAUSE = "es.variants.pause";
    /** A nested prefab the kennel holds that this machine does not have — its row is a stand-in's. */
    private static final ResourceLocation MISSING_ID = PrefabLoader.defaultId("uitest_variants_missing");
    private static final String STAND_IN_ROW = "#es_hier_" + ("Missing Prefab (" + MISSING_ID + ")").replaceAll("[^A-Za-z0-9_]", "_");
    /** What no prefab file reads as. */
    private static final byte[] DAMAGED = {0x7f, 0x00, 0x13, 0x37};
    private static final String IMPORTED = "es.variants.imported";
    private static final String IMPORTED_DEFAULT_BYTES = "es.variants.imported_default";
    private static final String IMPORTED_MODEL_BYTES = "es.variants.imported_model";
    private static final String IMPORTED_OLD_BYTES = "es.variants.imported_old";
    private static final ResourceLocation HOLDER_ID = PrefabLoader.defaultId("uitest_variants_holder");
    private static final String SOURCE_NAME = "uitest_variants_fox.txt";
    /** Fixed, so the picker can be typed the path before the run knows anything. */
    private static final ResourceLocation MODEL_ID = PrefabLoader.defaultId("model/uitest_variants_fox");
    private static final ResourceLocation SWORD_ID = PrefabLoader.defaultId("uitest_variants_sword");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "variant").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        // ---- 0. a model prefab (as an import writes one), a sword, a sabre, a knight holding a sword
        // and the model, and a prefab that is a plain copy of the model
        s.step("write the prefabs", ctx -> {
            var library = NestedPrefabEditing.library();
            ctx.require("the editor's library is installed", library != null);
            File source = new File(SourceCache.sourcesDir(), SOURCE_NAME);
            try {
                Files.createDirectories(source.getParentFile().toPath());
                Files.writeString(source.toPath(), "a model, as far as Open Model is concerned");
            } catch (Exception e) {
                ctx.require("the model's source could be written: " + e, false);
            }
            ESObject fox = new ESObject("Fox");
            fox.addComponent(new MeshRendererComponent());
            fox.addChild(new ESObject("Tail"));
            ResourceLocation model = MODEL_ID;
            ctx.require("the model prefab was written", library.write(model, PrefabFile.modelTag(fox, SOURCE_NAME)));
            ctx.put(MODEL, model);

            ESObject sword = new ESObject("Sword");
            sword.addComponent(new MeshRendererComponent());
            sword.addChild(new ESObject("Blade"));
            sword.addChild(new ESObject("Gem"));
            ctx.put(SWORD, EsFixtures.writePrefab("uitest_variants_sword", sword));
            ctx.require("the sword is where the picker will be pointed", SWORD_ID.equals(ctx.get(SWORD)));
            ESObject sabre = new ESObject("Sabre");
            sabre.addComponent(new MeshRendererComponent());
            sabre.addChild(new ESObject("Blade"));
            ctx.put(SABRE, EsFixtures.writePrefab("uitest_variants_sabre", sabre));

            ESObject knight = new ESObject("Knight");
            ESObject hand = new ESObject("Hand");
            knight.addChild(hand);
            ctx.require("the sword placed", PrefabUtility.instantiatePrefab(hand, ctx.get(SWORD), library) != null);
            ESObject pet = PrefabUtility.instantiatePrefab(knight, model, library);
            ctx.require("the model placed", pet != null);
            pet.setName("Pet");
            ResourceLocation knightId = PrefabLoader.defaultId("uitest_variants_knight");
            ctx.require("the knight was written", library.write(knightId, PrefabFile.toTag(knight)));
            ctx.put(KNIGHT, knightId);

            // a kennel holding a plain copy of the model, which the author changed
            ESObject plain = PrefabFile.fromTag(PrefabFile.modelTag(fox, SOURCE_NAME)).copyWithNewIds();
            plain.getComponent(MeshRendererComponent.class).setGpuInstancing(false);
            plain.addChild(new ESObject("Collar"));
            ESObject kennel = new ESObject("Kennel");
            kennel.addChild(plain);
            // a reference into the copy from around it, which the Reconnect re-points and its undo puts back
            kennel.addComponent(new SkinnedMeshRendererComponent()).rootBone().set(plain);
            // and a nested prefab this machine does not have: a stand-in, which takes no drop
            CompoundTag kennelFile = PrefabFile.toTag(kennel);
            kennelFile.getCompound("root").getList("children", Tag.TAG_COMPOUND)
                    .add(PrefabInstanceRecord.of(MISSING_ID, java.util.UUID.randomUUID()).write());
            ResourceLocation kennelId = PrefabLoader.defaultId("uitest_variants_plainfox");
            ctx.require("the kennel was written", library.write(kennelId, kennelFile));
            ctx.put(PLAIN, kennelId);

            // a variant of the sword left by an earlier run would push this run's to another name
            File[] stale = PrefabLoader.fileFor(SWORD_ID).getParentFile()
                    .listFiles(file -> file.getName().startsWith("uitest_variants_sword_variant"));
            for (File file : stale == null ? new File[0] : stale) {
                delete(ctx, file);
            }

            List<File> opened = new ArrayList<>();
            ctx.put(OPENED, opened);
            NestedPrefabEditing.setModelOpener(opened::add);
            ctx.put(MODEL_BYTES, readBytes(PrefabLoader.fileFor(model)));
        });
        open(s, "open the knight", KNIGHT, "Hand");

        // ---- 1. a model prefab's occurrence: Apply is there and switched off; Open Model opens the model
        s.step("change the pet's tail, as an author would", ctx -> pet(ctx).findByName("Tail").setName("Stub"));
        s.step("put the pet's row on screen", ctx -> EsUiTest.editor(ctx).hierarchyView.select(pet(ctx)));
        EsUiTest.rightClickPoint(s, "right-click the pet's row", EsUiTest.at("#es_hier_Pet"));
        EsUiTest.hoverMenuBranch(s, "open the Prefab menu", "Prefab");
        s.waitUntil("the Prefab menu is open", ctx -> !EsUiTest.menuLeaves(ctx).isEmpty())
                .check("it offers Open Model, not Open Prefab", ctx -> leafSaying(ctx, "Open Model") != null
                        && leafSaying(ctx, "Open Prefab") == null)
                .check("and an Apply All that is shown and switched off", ctx -> {
                    UIElement applyAll = leafSaying(ctx, "Apply All to Prefab");
                    return applyAll != null && applyAll.hasClass("__menu_disabled-node__");
                })
                .check("naming the model by its file, as Unity names an asset", ctx ->
                        leafSaying(ctx, "Apply All to Prefab 'uitest_variants_fox'") != null)
                .waitUntil("the menu as wide as its longest entry", ctx ->
                        EsUiTest.fitsItsWords(ctx, leafSaying(ctx, "Open Model").getParent()));
        EsUiTest.clickMenuLeaf(s, "press the Apply All that is off", "Apply All to Prefab");
        pause(s, "a moment for anything the press would do", 300);
        s.check("the menu stays open", ctx -> leafSaying(ctx, "Open Model") != null)
                .check("nothing was even tried: no refusal to read", ctx -> ctx.query().type(Dialog.class).count() == 0)
                .check("and the model's file is as the import wrote it", ctx -> sameBytes(ctx));
        EsUiTest.clickMenuLeaf(s, "open the model", "Open Model");
        s.waitUntil("the model's source was handed over", ctx -> opened(ctx).size() == 1)
                .check("the model's own source", ctx -> opened(ctx).getFirst().getName().equals(SOURCE_NAME))
                .check("and no document was opened for it", ctx -> root(ctx).findByName("Hand") != null);

        // ---- 2. the Overrides list of a model prefab's occurrence says Apply is not possible
        s.step("select the pet", ctx -> EsUiTest.editor(ctx).hierarchyView.select(pet(ctx)))
                .waitUntil("the Inspector shows its prefab header", ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        EsUiTest.clickPoint(s, "open the Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil("the Overrides list is open", ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1)
                .check("it says applying is not possible", ctx -> ctx.query().select("#es_overrides_model_note").count() == 1)
                .check("and its Apply All is switched off", ctx ->
                        !ctx.query().select("#es_overrides_apply_all").one().element().isActive())
                .waitUntil("the list as wide as what it lists", ctx ->
                        EsUiTest.fitsItsWords(ctx, ((Dialog) ctx.query().type(Dialog.class).one().element()).overlay));
        EsUiTest.clickPoint(s, "press it anyway", EsUiTest.at("#es_overrides_apply_all"));
        pause(s, "a moment for anything the press would do", 300);
        s.check("nothing was even tried: the list is the only dialog", ctx -> ctx.query().type(Dialog.class).count() == 1)
                .check("the model's file is still as the import wrote it", ctx -> sameBytes(ctx));
        s.step("close the list", ctx -> closeDialogs(ctx));

        // ---- 2b. and so does the Inspector: a row's Apply into the model is shown and switched off
        s.step("select the pet's changed tail", ctx -> EsUiTest.editor(ctx).hierarchyView.select(pet(ctx).findByName("Stub")))
                .waitUntil("the Inspector shows it", ctx -> inspected(ctx) == pet(ctx).findByName("Stub")
                        && ctx.query().select("#es_own_name").count() == 1);
        EsUiTest.rightClickPoint(s, "right-click its name row", labelOf("#es_own_name"));
        s.waitUntil("the row's menu is open", ctx -> leafSaying(ctx, "Revert") != null)
                .check("its Apply into the model is shown and switched off", ctx -> {
                    UIElement apply = leafSaying(ctx, "Apply to Prefab");
                    return apply != null && apply.hasClass("__menu_disabled-node__");
                });
        EsUiTest.clickMenuLeaf(s, "press it anyway", "Apply to Prefab");
        pause(s, "a moment for anything the press would do", 300);
        s.check("the menu stays open", ctx -> leafSaying(ctx, "Revert") != null)
                .check("nothing was even tried: no refusal to read", ctx -> ctx.query().type(Dialog.class).count() == 0)
                .check("and the model's file is as the import wrote it", ctx -> sameBytes(ctx));
        s.step("close the menu", ctx -> {
            for (var menu : ctx.query().type(com.lowdragmc.lowdraglib2.gui.ui.elements.Menu.class).list()) {
                menu.element().removeSelf();
            }
        });

        // ---- 3. Ctrl-drop: the sword replaced by the sabre, keeping what the knight overrides
        s.step("select the sword's blade", ctx -> EsUiTest.editor(ctx).hierarchyView.select(swordTop(ctx).findByName("Blade")))
                .waitUntil("the Inspector shows the blade", ctx -> ctx.query().select("#es_object_name").count() == 1);
        s.typeInto("#es_object_name", "Edge").key(GLFW.GLFW_KEY_ENTER);
        s.waitUntil("the knight's blade is called Edge", ctx -> swordTop(ctx).findByName("Edge") != null);
        s.blur();
        s.step("put the sword's row on screen", ctx -> EsUiTest.editor(ctx).hierarchyView.select(swordTop(ctx)))
                .waitUntil("the sword's row is there", ctx -> ctx.query().select("#es_hier_Sword").count() == 1)
                .step("remember the sword itself", ctx -> ctx.put(ORIGINAL, swordTop(ctx)));
        s.step("arm a drag of the sabre's file", ctx ->
                EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(SABRE)), "sabre"));
        s.keyDown(GLFW.GLFW_KEY_LEFT_CONTROL);
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Sword");
        s.keyUp(GLFW.GLFW_KEY_LEFT_CONTROL);
        s.waitUntil("Unity's drop menu is open", ctx -> leafSaying(ctx, "Add as Child") != null)
                .check("with both Replace entries and a Cancel", ctx -> leafSaying(ctx, "Replace and Keep Overrides...") != null
                        && leafSaying(ctx, "Cancel") != null);
        EsUiTest.clickMenuLeaf(s, "replace, keeping the overrides", "Replace and Keep Overrides...");
        s.waitUntil("the hand holds the sabre now", ctx -> {
            ESObject top = swordTop(ctx);
            return PrefabUtility.isOutermostInstanceRoot(top) && PrefabUtility.instanceOf(top).prefab().equals(ctx.get(SABRE));
        }).check("its blade is still called Edge", ctx -> swordTop(ctx).findByName("Edge") != null)
                .check("and there is no gem: the sabre has none", ctx -> swordTop(ctx).findByName("Gem") == null)
                .step("remember the sabre itself", ctx -> ctx.put(REPLACEMENT, swordTop(ctx)));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z puts the very sword back", ctx -> swordTop(ctx) == ctx.get(ORIGINAL))
                .check("gem and all, blade still Edge", ctx -> swordTop(ctx).findByName("Gem") != null
                        && swordTop(ctx).findByName("Edge") != null);
        s.key(GLFW.GLFW_KEY_Y, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Y puts the very sabre back", ctx -> swordTop(ctx) == ctx.get(REPLACEMENT));

        // ---- 4. Replace... from the Prefab menu, through the picker: back to the sword, overrides cleared
        s.step("put the sabre's row on screen", ctx -> EsUiTest.editor(ctx).hierarchyView.select(swordTop(ctx)));
        EsUiTest.rightClickPoint(s, "right-click the sabre's row", EsUiTest.at("#es_hier_Sabre"));
        EsUiTest.hoverMenuBranch(s, "open its Prefab menu", "Prefab");
        EsUiTest.clickMenuLeaf(s, "replace it, clearing the overrides", "Replace...");
        pick(s, "pick the sword", SWORD_ID);
        s.waitUntil("the hand holds the sword again", ctx ->
                        PrefabUtility.instanceOf(swordTop(ctx)).prefab().equals(ctx.get(SWORD)))
                .check("its blade is the sword's Blade: what the knight overrode was cleared", ctx ->
                        swordTop(ctx).findByName("Blade") != null && swordTop(ctx).findByName("Edge") == null)
                .check("and it overrides nothing but where it is", ctx ->
                        !PrefabOverrides.of(swordTop(ctx)).hasAnyOverrides(false));

        // ---- 4b. undone all the way back to where the knight was opened. The pet's tail was renamed
        // outside the History, so the knight is not what it was then: LDLib2's Open entry reads the
        // document back from its snapshot — and the Hierarchy and the viewport have to be showing that
        // one, or every edit after this goes to a tree Save no longer writes
        s.step("unfold the pet's row, as an author looking into it would", ctx -> {
            EsUiTest.editor(ctx).hierarchyView.treeList.expandNode(treeNode(ctx, pet(ctx)));
            ctx.put(OLD_PET, pet(ctx));
        });
        EsUiTest.clickPoint(s, "hide the pet with its eye", EsUiTest.at("#es_eye_Pet"));
        s.waitUntil("the pet is hidden", ctx -> EditorVisibility.isHidden(pet(ctx)))
                .check("and hiding it chose nothing: the sword is still what is selected", ctx ->
                        EsUiTest.editor(ctx).selectedObject() == swordTop(ctx));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL);
        s.waitUntil("the knight is as it was opened: the pet's tail is Tail", ctx ->
                        pet(ctx).findByName("Tail") != null && pet(ctx).findByName("Stub") == null)
                .check("and the tree on show is the document's", ctx ->
                        EsUiTest.editor(ctx).documentTree().root() == EsUiTest.editor(ctx).prefabRoot())
                .check("the selection followed into the tree read back: the sword, found by its id", ctx ->
                        EsUiTest.editor(ctx).selectedObject() == swordTop(ctx) && swordTop(ctx) != ctx.get(ORIGINAL))
                .check("the pet's row is still unfolded: folds follow the objects by id", ctx ->
                        pet(ctx) != ctx.get(OLD_PET) && unfolded(ctx, pet(ctx)))
                .check("and it is still hidden, while the pet swapped out is forgotten", ctx ->
                        EditorVisibility.isHidden(pet(ctx)) && !EditorVisibility.isHidden(ctx.get(OLD_PET)))
                .check("and nothing is left to redo: what came after acts on objects no longer shown", ctx ->
                        EsUiTest.editor(ctx).historyView.getRedoStack().isEmpty());

        // ---- 5. Reconnect Prefab: refused on the document's root, as Unity refuses it in Prefab Mode —
        // every occurrence of the kennel would lose where it stands. On the plain copy of the model
        // inside, it makes an occurrence of the model that keeps everything the copy says
        open(s, "open the kennel", PLAIN, "Collar");
        s.step("remember the plain root and fox themselves", ctx -> {
            ctx.put(PLAIN_ROOT, root(ctx));
            ctx.put(PLAIN_FOX, fox(ctx));
            ctx.put(PLAIN_COLLAR, fox(ctx).findByName("Collar"));
        });
        // a nested prefab that could not be read saves what it read and nothing more: a prefab dropped on
        // its row goes nowhere — not into it, and not under the root it would fall through to
        s.step("arm a drag of the sword's file", ctx -> EsUiTest.armFileDrag(ctx, PrefabLoader.fileFor(ctx.get(SWORD)), "sword"));
        s.drag(EsUiTest.DRAG_SOURCE, STAND_IN_ROW);
        pause(s, "a moment for the drop to land anywhere", 300);
        s.check("nothing was placed, in the stand-in or under the root", ctx -> root(ctx).childObjects().size() == 2
                && root(ctx).childObjects().get(1).childObjects().isEmpty());
        // nothing of a stand-in can be edited, opened, listed, replaced or unpacked
        s.step("select the stand-in", ctx -> EsUiTest.editor(ctx).hierarchyView.select(root(ctx).childObjects().get(1)))
                .waitUntil("the Inspector says the prefab is missing", ctx ->
                        ctx.query().select("#es_missing_prefab_note").count() == 1)
                .check("and shows no rows to edit", ctx -> ctx.query().select("#es_own_name").count() == 0
                        && ctx.query().select("#es_add_component").count() == 0)
                .check("its Open, Overrides and Replace are switched off", ctx ->
                        !ctx.query().select("#es_prefab_open").one().element().isActive()
                                && !ctx.query().select("#es_prefab_overrides").one().element().isActive()
                                && !ctx.query().select("#es_prefab_replace").one().element().isActive());
        EsUiTest.rightClickPoint(s, "right-click the stand-in", EsUiTest.at(STAND_IN_ROW));
        EsUiTest.hoverMenuBranch(s, "open the stand-in's Prefab menu", "Prefab");
        s.waitUntil("the stand-in's Prefab menu is open", ctx -> leafSaying(ctx, "Open Prefab") != null)
                .check("its Open is switched off", ctx -> leafSaying(ctx, "Open Prefab").hasClass("__menu_disabled-node__"))
                .check("and it offers nothing else", ctx -> leafSaying(ctx, "Unpack") == null
                        && leafSaying(ctx, "Replace") == null && leafSaying(ctx, "Revert") == null);
        s.step("close the stand-in's menu", ctx -> {
            for (var menu : ctx.query().type(com.lowdragmc.lowdraglib2.gui.ui.elements.Menu.class).list()) {
                menu.element().removeSelf();
            }
        });
        EsUiTest.rightClickPoint(s, "right-click the kennel's root", EsUiTest.at("#es_hier_Kennel"));
        EsUiTest.hoverMenuBranch(s, "open the root's Prefab menu", "Prefab");
        EsUiTest.clickMenuLeaf(s, "reconnect the root to the model", "Reconnect Prefab...");
        pick(s, "pick the model for the root", MODEL_ID);
        s.waitUntil("refused, saying why", ctx -> dialogSaying(ctx, "including where they stand"))
                .check("and the kennel is as it was", ctx -> root(ctx) == ctx.get(PLAIN_ROOT)
                        && root(ctx).prefabLink() == null && fox(ctx) == ctx.get(PLAIN_FOX));
        s.step("close the refusal", ctx -> closeDialogs(ctx));
        s.step("select the collar", ctx -> EsUiTest.editor(ctx).hierarchyView.select(fox(ctx).findByName("Collar")))
                .waitUntil("the fox's row is there", ctx -> ctx.query().select("#es_hier_Fox").count() == 1);
        EsUiTest.clickPoint(s, "hide the collar with its eye", EsUiTest.at("#es_eye_Collar"));
        s.waitUntil("the collar is hidden", ctx -> EditorVisibility.isHidden(ctx.get(PLAIN_COLLAR)));
        EsUiTest.rightClickPoint(s, "right-click the fox", EsUiTest.at("#es_hier_Fox"));
        EsUiTest.hoverMenuBranch(s, "open the fox's Prefab menu", "Prefab");
        EsUiTest.clickMenuLeaf(s, "reconnect it to the model", "Reconnect Prefab...");
        pick(s, "pick the model", MODEL_ID);
        s.waitUntil("the fox is an occurrence of the model", ctx -> PrefabUtility.isOutermostInstanceRoot(fox(ctx))
                        && PrefabUtility.instanceOf(fox(ctx)).prefab().equals(ctx.get(MODEL)))
                .check("the collar is an object it adds", ctx -> PrefabOverrides.of(fox(ctx)).isAdded(fox(ctx).findByName("Collar")))
                .check("its renderer still draws uninstanced, as an override", ctx ->
                        !fox(ctx).getComponent(MeshRendererComponent.class).allowsInstancing()
                                && PrefabOverrides.of(fox(ctx)).isOverridden(fox(ctx), false))
                .check("and the collar is still what is selected — the occurrence's", ctx ->
                        EsUiTest.editor(ctx).selectedObject() == fox(ctx).findByName("Collar"))
                .check("the occurrence's collar is the hidden one now, and the plain one is forgotten", ctx ->
                        EditorVisibility.isHidden(fox(ctx).findByName("Collar")) && !EditorVisibility.isHidden(ctx.get(PLAIN_COLLAR)))
                .check("the kennel's renderer names the occurrence now", ctx -> rootBone(ctx) == fox(ctx))
                .step("remember the occurrence's collar", ctx -> ctx.put(NEW_COLLAR, fox(ctx).findByName("Collar")));
        s.blur();
        s.key(GLFW.GLFW_KEY_S, Keys.MOD_CONTROL).settleMs(400);
        s.check("saved, the fox is a record of the model under the kennel", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(ctx.get(PLAIN))).readTag();
            CompoundTag rootEntry = file == null ? null : file.getCompound("root");
            List<CompoundTag> children = rootEntry == null ? List.of() : ESObject.childEntries(rootEntry);
            ctx.log("the kennel's children: " + children);
            PrefabInstanceRecord record = children.size() == 2 ? PrefabInstanceRecord.read(children.getFirst()) : null;
            PrefabInstanceRecord missing = children.size() == 2 ? PrefabInstanceRecord.read(children.get(1)) : null;
            return rootEntry != null && !PrefabInstanceRecord.isRecord(rootEntry)
                    && record != null && record.prefab().equals(ctx.get(MODEL)) && record.addedObjects().size() == 1
                    && missing != null && missing.prefab().equals(MISSING_ID);
        });
        // the kennel's renderer taken off and put back between the Reconnect and its undo: another
        // instance of it, which the undo has to find by its object and id to put its reference back
        s.step("close the save's notification", ctx -> closeDialogs(ctx));
        s.step("select the kennel", ctx -> EsUiTest.editor(ctx).hierarchyView.select(root(ctx)))
                .waitUntil("the Inspector shows its renderer", ctx ->
                        ctx.query().select("#es_component_menu_skinned_mesh_renderer").count() == 1);
        EsUiTest.clickPoint(s, "open the renderer's menu", EsUiTest.at("#es_component_menu_skinned_mesh_renderer"));
        s.settleMs(300).awaitElement("#es_menu_remove_component");
        EsUiTest.clickPoint(s, "take the renderer off", EsUiTest.at("#es_menu_remove_component"));
        s.waitUntil("the kennel has no renderer", ctx -> root(ctx).getComponent(SkinnedMeshRendererComponent.class) == null);
        // back to before the Reconnect: the very objects. ⚠️ The save's notification first — it holds
        // the focus, and a Ctrl+Z pressed into it undoes nothing
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z puts the renderer back, naming the occurrence", ctx ->
                        root(ctx).getComponent(SkinnedMeshRendererComponent.class) != null && rootBone(ctx) == fox(ctx));
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z puts the very plain fox back", ctx -> fox(ctx) == ctx.get(PLAIN_FOX))
                .check("with no link and its collar", ctx -> fox(ctx).prefabLink() == null && fox(ctx).findByName("Collar") != null)
                .check("the kennel is the same root, on show", ctx -> root(ctx) == ctx.get(PLAIN_ROOT)
                        && EsUiTest.editor(ctx).documentTree().root() == root(ctx))
                .check("and its renderer — the one brought back — names the plain fox again", ctx -> rootBone(ctx) == ctx.get(PLAIN_FOX))
                .check("the plain collar is hidden again, and the occurrence's forgotten", ctx ->
                        EditorVisibility.isHidden(ctx.get(PLAIN_COLLAR)) && !EditorVisibility.isHidden(ctx.get(NEW_COLLAR)));

        // ---- 6. the asset browser: Create Prefab Variant, and a model prefab opened from there
        s.step("show the prefabs folder in the asset browser", ctx -> {
            var editor = EsUiTest.editor(ctx);
            editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
            editor.resourceView.getAssetBrowser().openDirectory(PrefabLoader.folderFor(PrefabLoader.DEFAULT_NAMESPACE));
        });
        s.waitUntil("the sword's file is in the grid", ctx -> browserCell(ctx, "uitest_variants_sword.esprefab") != null);
        // the name a variant would take is held by a file that cannot be read: still somebody's file
        s.step("put a damaged file where the variant would go", ctx -> {
            try {
                Files.write(PrefabLoader.fileFor(unreadableVariantId(ctx)).toPath(), DAMAGED);
            } catch (Exception e) {
                ctx.require("the damaged file could be written: " + e, false);
            }
        });
        EsUiTest.rightClickPoint(s, "right-click the sword's file", cell("uitest_variants_sword.esprefab"));
        EsUiTest.clickMenuLeaf(s, "create a variant of it", "Create Prefab Variant");
        s.waitUntil("a variant of the sword is written beside it, under the next name", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(variantId(ctx))).readTag();
            PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
            return record != null && record.prefab().equals(ctx.get(SWORD)) && record.isPristine();
        }).check("and the damaged file is as it was", ctx ->
                java.util.Arrays.equals(DAMAGED, readBytes(PrefabLoader.fileFor(unreadableVariantId(ctx)))));
        s.step("show the model folder", ctx -> EsUiTest.editor(ctx).resourceView.getAssetBrowser()
                .openDirectory(PrefabLoader.fileFor(ctx.get(MODEL)).getParentFile()));
        s.waitUntil("the model's file is in the grid", ctx -> browserCell(ctx, "uitest_variants_fox.esprefab") != null)
                .step("remember what is open", ctx -> ctx.put(BEFORE, EsUiTest.editor(ctx).prefabRoot()));
        EsUiTest.doubleClick(s, "double-click the model's file", cell("uitest_variants_fox.esprefab"));
        s.waitUntil("the model's source was handed over again", ctx -> opened(ctx).size() == 2)
                .check("and the document is the one that was open", ctx -> EsUiTest.editor(ctx).prefabRoot() == ctx.get(BEFORE))
                .check("with no dialog asking where to open it", ctx -> ctx.query().type(Dialog.class).count() == 0);
        s.step("take the model's source away", ctx -> delete(ctx, new File(SourceCache.sourcesDir(), SOURCE_NAME)));
        EsUiTest.doubleClick(s, "double-click the model's file again", cell("uitest_variants_fox.esprefab"));
        s.waitUntil("the author is told the model is not there any more", ctx ->
                        dialogSaying(ctx, "is not in the sources folder any more"))
                .check("and nothing was handed over", ctx -> opened(ctx).size() == 2);
        s.step("close the notice", ctx -> closeDialogs(ctx));

        // ---- 6b. a source imported before there were model prefabs, dragged in: its model prefab is made
        // then and there, and an occurrence of it placed — not a copy of its tree, frozen as it is today
        s.timeoutMs(120_000).step("choose a real source, and take its model prefab away", ctx -> {
            SourceModel[] found = {null};
            AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) -> {
                if (found[0] == null || source.fileName().equals("fox.glb")) {
                    String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
                    if (base != null && SourceCache.modelPrefab(source) != null) {
                        found[0] = source;
                    }
                }
            });
            ctx.require("the seeded library has a source to import again", found[0] != null);
            SourceModel source = found[0];
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
            ctx.put(IMPORTED, source);
            ctx.put(IMPORTED_DEFAULT_BYTES, readBytes(PrefabLoader.fileFor(PrefabLoader.defaultId(base))));
            ctx.put(IMPORTED_MODEL_BYTES, readBytes(PrefabLoader.fileFor(SourceCache.modelPrefabId(base))));
            delete(ctx, PrefabLoader.fileFor(SourceCache.modelPrefabId(base)));
            ctx.log("dragging " + source.fileName() + " in, with no model prefab");
        });
        s.step("arm a drag of the source", ctx -> EsUiTest.armSourceDrag(ctx, ctx.get(IMPORTED), "source"));
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Kennel");
        s.waitUntil("the kennel holds an occurrence of the source's model prefab", ctx -> importedOccurrence(ctx) != null)
                .check("which is there on disk, as a model prefab", ctx ->
                        PrefabFile.isModel(new PrefabFile(PrefabLoader.fileFor(importedModel(ctx))).readTag()));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z takes it away", ctx -> importedOccurrence(ctx) == null);

        // ---- 7. an import's own output from before model prefabs, which nobody saved, is written again
        // as a variant of the model — but not while another prefab says something about its objects,
        // which would answer to other ids
        s.timeoutMs(120_000).step("make the source's default prefab what an import before model prefabs wrote", ctx -> {
            var library = NestedPrefabEditing.library();
            SourceModel source = ctx.get(IMPORTED);
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
            ResourceLocation defaultId = PrefabLoader.defaultId(base);
            ctx.log("importing " + source.fileName() + " again, its default prefab " + defaultId);

            ESObject copy = PrefabFile.fromTag(SourceCache.modelPrefab(source)).copyWithNewIds();
            CompoundTag old = PrefabFile.toTag(copy);
            old.putBoolean("generated", true);
            old.putInt("importGeneration", 0);
            ctx.require("the old default prefab was written", library.write(defaultId, old));
            ESObject holder = new ESObject("Holder");
            ESObject placed = PrefabUtility.instantiatePrefab(holder, defaultId, library);
            ctx.require("the default prefab placed", placed != null);
            placed.transform().localPosition(1, 0, 0);
            ctx.require("a prefab holding it was written", library.write(HOLDER_ID, PrefabFile.toTag(holder)));
            ctx.put(IMPORTED_OLD_BYTES, readBytes(PrefabLoader.fileFor(defaultId)));
        });
        s.timeoutMs(120_000).step("import it again", ctx -> SourceCache.ensureParsed(ctx.get(IMPORTED)))
                .check("its default prefab is left as it was: the holder stands its occurrence somewhere", ctx ->
                        java.util.Arrays.equals(ctx.get(IMPORTED_OLD_BYTES), readBytes(PrefabLoader.fileFor(importedDefault(ctx)))));
        s.timeoutMs(120_000).step("take the holder away, and import it again", ctx -> {
            delete(ctx, PrefabLoader.fileFor(HOLDER_ID));
            SourceCache.ensureParsed(ctx.get(IMPORTED));
        }).check("its default prefab is a variant of the model now, still the import's own", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(importedDefault(ctx))).readTag();
            PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(((SourceModel) ctx.get(IMPORTED)).fileName()));
            return record != null && record.prefab().equals(SourceCache.modelPrefabId(base)) && record.isPristine()
                    && PrefabFile.isGenerated(file);
        });

        s.teardown("put the imported source's prefabs back as they were", ctx -> {
            SourceModel source = ctx.get(IMPORTED);
            if (source == null) {
                return;
            }
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName()));
            restore(ctx, PrefabLoader.fileFor(PrefabLoader.defaultId(base)), ctx.get(IMPORTED_DEFAULT_BYTES));
            restore(ctx, PrefabLoader.fileFor(SourceCache.modelPrefabId(base)), ctx.get(IMPORTED_MODEL_BYTES));
            delete(ctx, PrefabLoader.fileFor(HOLDER_ID));
        });
        s.teardown("put Open Model back, and delete what this wrote", ctx -> {
            NestedPrefabEditing.setModelOpener(null);
            for (String key : List.of(MODEL, SWORD, SABRE, KNIGHT, PLAIN)) {
                ResourceLocation id = ctx.get(key);
                if (id != null) {
                    delete(ctx, PrefabLoader.fileFor(id));
                }
            }
            if (ctx.get(SWORD) != null) {
                delete(ctx, PrefabLoader.fileFor(variantId(ctx)));
                delete(ctx, PrefabLoader.fileFor(unreadableVariantId(ctx)));
            }
            delete(ctx, new File(SourceCache.sourcesDir(), SOURCE_NAME));
        });
    }

    /** Where the variant goes: the next name, the first one being taken by a file that cannot be read. */
    private static ResourceLocation variantId(TestContext ctx) {
        ResourceLocation sword = ctx.get(SWORD);
        return ResourceLocation.fromNamespaceAndPath(sword.getNamespace(), sword.getPath() + "_variant_1");
    }

    private static ResourceLocation unreadableVariantId(TestContext ctx) {
        ResourceLocation sword = ctx.get(SWORD);
        return ResourceLocation.fromNamespaceAndPath(sword.getNamespace(), sword.getPath() + "_variant");
    }

    /** A moment of wall time — a check after it asks about whatever the moment would have brought. */
    private static void pause(ScenarioBuilder s, String label, long ms) {
        s.step(label + " :from now", ctx -> ctx.put(PAUSE, System.currentTimeMillis()));
        s.waitUntil(label, ctx -> {
            long since = ctx.get(PAUSE);
            return System.currentTimeMillis() - since >= ms;
        });
    }

    private static ESObject inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                ? shown.object() : null;
    }

    /** The centre of a configurator's label — where a right-click reaches the row rather than its field. */
    private static Function<TestContext, float[]> labelOf(String selector) {
        return ctx -> {
            var row = (com.lowdragmc.lowdraglib2.configurator.ui.Configurator) ctx.query().select(selector).one().element();
            var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(row.label);
            return new float[]{bounds.centerX(), bounds.centerY()};
        };
    }

    /** The Hierarchy's row for {@code object}, as the Hierarchy builds its rows from the root. */
    private static ESObjectTreeNode treeNode(TestContext ctx, ESObject object) {
        ESObjectTreeNode found = find(new ESObjectTreeNode(root(ctx)), object);
        ctx.require("the Hierarchy has a row for " + object.name(), found != null);
        return found;
    }

    @Nullable
    private static ESObjectTreeNode find(ESObjectTreeNode node, ESObject object) {
        if (node.getKey() == object) {
            return node;
        }
        for (ESObjectTreeNode child : node.getChildren()) {
            ESObjectTreeNode found = find(child, object);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean unfolded(TestContext ctx, ESObject object) {
        return EsUiTest.editor(ctx).hierarchyView.treeList.isNodeExpanded(treeNode(ctx, object));
    }

    private static ResourceLocation importedModel(TestContext ctx) {
        SourceModel source = ctx.get(IMPORTED);
        return SourceCache.modelPrefabId(PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName())));
    }

    /** The kennel's occurrence of the dragged source's model prefab, or null. */
    @Nullable
    private static ESObject importedOccurrence(TestContext ctx) {
        for (ESObject child : root(ctx).childObjects()) {
            if (PrefabUtility.isOutermostInstanceRoot(child) && PrefabUtility.instanceOf(child).prefab().equals(importedModel(ctx))) {
                return child;
            }
        }
        return null;
    }

    private static void delete(TestContext ctx, File file) {
        if (file.isFile() && !file.delete()) {
            ctx.log("could not delete " + file);
        }
    }

    /** {@code file} as it was: those bytes, or no file for none. */
    private static void restore(TestContext ctx, File file, @Nullable byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            delete(ctx, file);
            return;
        }
        try {
            Files.write(file.toPath(), bytes);
        } catch (Exception e) {
            ctx.log("could not put back " + file + ": " + e);
        }
    }

    private static ResourceLocation importedDefault(TestContext ctx) {
        SourceModel source = ctx.get(IMPORTED);
        return PrefabLoader.defaultId(PrefabLoader.nameFrom(ModelImporter.baseName(source.fileName())));
    }

    /**
     * Opens a prefab in the editor, answering the "open it in a new editor?" question with "here", and
     * waits for a tree read from the file — not the one that was open before, which may look alike.
     */
    private static void open(ScenarioBuilder s, String label, String key, String childName) {
        s.step(label, ctx -> {
            var file = PrefabLoader.fileFor(ctx.get(key));
            ctx.put(BEFORE, java.util.Optional.ofNullable(EsUiTest.editor(ctx).prefabRoot()));
            try {
                EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        }).settleMs(300);
        s.step(label + " :here, not in a new editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
        });
        s.waitUntil(label + " :read from the file", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            java.util.Optional<ESObject> before = ctx.get(BEFORE);
            return root != null && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName(childName) != null && ctx.query().type(Dialog.class).count() == 0;
        });
    }

    /**
     * The object picker, as an author uses it: the file dialog it opens, the prefab's path typed into
     * its field (the fixtures' ids are fixed, so the path is known before the run), and its confirm
     * button. The field is given an id to be typed into: the dialog is LDLib2's and names nothing.
     */
    private static void pick(ScenarioBuilder s, String label, ResourceLocation prefab) {
        s.waitUntil(label + " :the picker is open", ctx -> ctx.query().type(Dialog.class).count() == 1)
                .step(label + " :find its field", ctx -> {
                    UIElement dialog = ctx.query().type(Dialog.class).one().element();
                    TextField field = firstOf(dialog, TextField.class);
                    ctx.require("the picker has a field", field != null);
                    field.setId("es_test_picker_field");
                });
        s.typeInto("#es_test_picker_field", PrefabLoader.fileFor(prefab).getAbsolutePath());
        EsUiTest.clickPoint(s, label + " :confirm", EsUiTest.at(".__confirm-button__"));
    }

    @Nullable
    private static <T> T firstOf(UIElement element, Class<T> type) {
        if (type.isInstance(element)) {
            return type.cast(element);
        }
        for (UIElement child : element.getChildren()) {
            T found = firstOf(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    // ---- what is being looked at ----

    private static ESObject root(TestContext ctx) {
        return EsUiTest.editor(ctx).prefabRoot();
    }

    private static ESObject pet(TestContext ctx) {
        return root(ctx).findByName("Pet");
    }

    /** Whatever the hand holds — the sword, or what replaced it. */
    private static ESObject swordTop(TestContext ctx) {
        return root(ctx).findByName("Hand").childObjects().getFirst();
    }

    /** What the kennel holds — the plain copy of the model, or the occurrence it became. */
    private static ESObject fox(TestContext ctx) {
        return root(ctx).childObjects().getFirst();
    }

    /** What the kennel's renderer names as its rig. */
    @Nullable
    private static ESObject rootBone(TestContext ctx) {
        return root(ctx).getComponent(SkinnedMeshRendererComponent.class).rootBone().resolve(root(ctx));
    }

    private static boolean dialogSaying(TestContext ctx, String text) {
        for (var ref : ctx.query().type(Dialog.class).list()) {
            if (EsUiTest.textOf(ref.element()).contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static List<File> opened(TestContext ctx) {
        return ctx.get(OPENED);
    }

    private static boolean sameBytes(TestContext ctx) {
        byte[] before = ctx.get(MODEL_BYTES);
        return java.util.Arrays.equals(before, readBytes(PrefabLoader.fileFor(ctx.get(MODEL))));
    }

    private static byte[] readBytes(File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static void closeDialogs(TestContext ctx) {
        for (var dialog : ctx.query().type(Dialog.class).list()) {
            ((Dialog) dialog.element()).close();
        }
    }

    /** The open menu's leaf whose text contains {@code text}, or null. */
    @Nullable
    private static UIElement leafSaying(TestContext ctx, String text) {
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            if (EsUiTest.textOf(ref.element()).contains(text)) {
                return ref.element();
            }
        }
        return null;
    }

    /** The asset browser's cell for the file called {@code name}, or null while it is not in the grid. */
    @Nullable
    private static UIElement browserCell(TestContext ctx, String name) {
        for (var ref : ctx.query().select(".__asset-browser_entry__").list()) {
            if (ref.element().isDisplayed() && EsUiTest.textOf(ref.element()).equals(name)) {
                return ref.element();
            }
        }
        return null;
    }

    private static Function<TestContext, float[]> cell(String name) {
        return ctx -> {
            UIElement cell = browserCell(ctx, name);
            ctx.require("the grid shows " + name, cell != null);
            var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(cell);
            return new float[]{bounds.centerX(), bounds.centerY()};
        };
    }
}
