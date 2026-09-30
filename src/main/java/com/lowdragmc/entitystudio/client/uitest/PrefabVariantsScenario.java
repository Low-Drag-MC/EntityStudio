package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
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
import java.util.List;
import java.util.function.Function;

/**
 * Variants, Replace, Reconnect, Create Prefab and a source model dragged in (doc 42 §8) through the real
 * gestures: the Prefab menu, the Ctrl-drop menu, the file picker, the Overrides list, the asset browser's
 * menu and drops, Ctrl+Z/Ctrl+Y.
 */
@LDLRegisterClient(name = "es_prefab_variants", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabVariantsScenario implements UIScenario {

    private static final String FOX = "es.variants.fox";
    private static final String SWORD = "es.variants.sword";
    private static final String SABRE = "es.variants.sabre";
    private static final String KNIGHT = "es.variants.knight";
    private static final String PLAIN = "es.variants.plain";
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
    private static final String SKELETON_REF = "es.variants.skeleton_ref";
    /** Every prefab file's bytes before a gesture that must write none. */
    private static final String PREFAB_FILES = "es.variants.prefab_files";
    /** The imported source's own prefabs from earlier builds, set aside for the re-import and put back after. */
    private static final String SET_ASIDE = "es.variants.set_aside";
    private static final String LANTERN = "es.variants.lantern";
    private static final String OLD_PET_8 = "es.variants.old_pet_8";
    /** Fixed, so the picker can be typed the path before the run knows anything. */
    private static final ResourceLocation FOX_ID = PrefabLoader.defaultId("uitest_variants_fox");
    private static final ResourceLocation SWORD_ID = PrefabLoader.defaultId("uitest_variants_sword");
    /** An empty folder for Create Prefab to drop into, and the prefabs it makes there. */
    private static final File CREATE_DIR = new File(PrefabLoader.folderFor(PrefabLoader.DEFAULT_NAMESPACE), "uitest_create");
    private static final ResourceLocation LANTERN_ID = PrefabLoader.defaultId("uitest_create/uitestlantern");
    private static final ResourceLocation PET_VARIANT_ID = PrefabLoader.defaultId("uitest_create/pet");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab", "variant").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        // ---- 0. a fox, a sword, a sabre, a knight holding a sword and the fox, and a kennel holding a plain
        // copy of the fox
        s.step("write the prefabs", ctx -> {
            var library = NestedPrefabEditing.library();
            ctx.require("the editor's library is installed", library != null);
            ESObject fox = new ESObject("Fox");
            fox.addComponent(new MeshRendererComponent());
            fox.addChild(new ESObject("Tail"));
            ctx.require("the fox was written", library.write(FOX_ID, PrefabFile.toTag(fox)));
            ctx.put(FOX, FOX_ID);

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
            ESObject pet = PrefabUtility.instantiatePrefab(knight, FOX_ID, library);
            ctx.require("the fox placed", pet != null);
            pet.setName("Pet");
            // a plain object, to be made a prefab of its own
            ESObject lantern = new ESObject("UitestLantern");
            lantern.addComponent(new MeshRendererComponent());
            knight.addChild(lantern);
            ResourceLocation knightId = PrefabLoader.defaultId("uitest_variants_knight");
            ctx.require("the knight was written", library.write(knightId, PrefabFile.toTag(knight)));
            ctx.put(KNIGHT, knightId);

            // a kennel holding a plain copy of the fox, which the author changed
            ESObject plain = PrefabFile.fromTag(PrefabFile.toTag(fox)).copyWithNewIds();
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
        });
        open(s, "open the knight", KNIGHT, "Hand");

        // ---- 1. an occurrence's Prefab menu, as wide as its longest entry, naming the prefab by its file
        s.step("change the pet's tail, as an author would", ctx -> pet(ctx).findByName("Tail").setName("Stub"));
        s.step("put the pet's row on screen", ctx -> EsUiTest.editor(ctx).hierarchyView.select(pet(ctx)));
        EsUiTest.rightClickPoint(s, "right-click the pet's row", EsUiTest.at("#es_hier_Pet"));
        EsUiTest.hoverMenuBranch(s, "open the Prefab menu", "Prefab");
        s.waitUntil("the Prefab menu is open", ctx -> !EsUiTest.menuLeaves(ctx).isEmpty())
                .check("it offers Open Prefab, named as Unity names an asset", ctx ->
                        leafSaying(ctx, "Open Prefab 'uitest_variants_fox'") != null)
                .check("and an Apply All that can be picked", ctx -> {
                    UIElement applyAll = leafSaying(ctx, "Apply All to Prefab 'uitest_variants_fox'");
                    return applyAll != null && !applyAll.hasClass("__menu_disabled-node__");
                })
                .waitUntil("the menu as wide as its longest entry", ctx ->
                        EsUiTest.fitsItsWords(ctx, leafSaying(ctx, "Open Prefab").getParent()));

        // ---- 2. its Overrides list, as wide as what it lists
        s.step("close the menu, and select the pet", ctx -> {
            closeMenus(ctx);
            EsUiTest.editor(ctx).hierarchyView.select(pet(ctx));
        }).waitUntil("the Inspector shows its prefab header", ctx -> ctx.query().select("#es_prefab_overrides").count() == 1);
        EsUiTest.clickPoint(s, "open the Overrides list", EsUiTest.at("#es_prefab_overrides"));
        s.waitUntil("the Overrides list is open", ctx -> ctx.query().select("#es_overrides_revert_all").count() == 1)
                .check("and its Apply All can be pressed", ctx ->
                        ctx.query().select("#es_overrides_apply_all").one().element().isActive())
                .waitUntil("the list as wide as what it lists", ctx ->
                        EsUiTest.fitsItsWords(ctx, ((Dialog) ctx.query().type(Dialog.class).one().element()).overlay));
        s.step("close the list", ctx -> closeDialogs(ctx));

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
        s.step("close the stand-in's menu", ctx -> closeMenus(ctx));
        EsUiTest.rightClickPoint(s, "right-click the kennel's root", EsUiTest.at("#es_hier_Kennel"));
        EsUiTest.hoverMenuBranch(s, "open the root's Prefab menu", "Prefab");
        EsUiTest.clickMenuLeaf(s, "reconnect the root to the fox", "Reconnect Prefab...");
        pick(s, "pick the fox for the root", FOX_ID);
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
        EsUiTest.clickMenuLeaf(s, "reconnect it to the fox prefab", "Reconnect Prefab...");
        pick(s, "pick the fox prefab", FOX_ID);
        s.waitUntil("the fox is an occurrence of the fox prefab", ctx -> PrefabUtility.isOutermostInstanceRoot(fox(ctx))
                        && PrefabUtility.instanceOf(fox(ctx)).prefab().equals(ctx.get(FOX)))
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
        s.check("saved, the fox is a record of the fox prefab under the kennel", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(ctx.get(PLAIN))).readTag();
            CompoundTag rootEntry = file == null ? null : file.getCompound("root");
            List<CompoundTag> children = rootEntry == null ? List.of() : ESObject.childEntries(rootEntry);
            ctx.log("the kennel's children: " + children);
            PrefabInstanceRecord record = children.size() == 2 ? PrefabInstanceRecord.read(children.getFirst()) : null;
            PrefabInstanceRecord missing = children.size() == 2 ? PrefabInstanceRecord.read(children.get(1)) : null;
            return rootEntry != null && !PrefabInstanceRecord.isRecord(rootEntry)
                    && record != null && record.prefab().equals(ctx.get(FOX)) && record.addedObjects().size() == 1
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
        // the file changed a moment ago, but by this editor's own save: an edit since is not a conflict
        pause(s, "past the editor's once-a-second look at its file", 1500);
        s.check("nothing asks to reload the kennel", ctx -> ctx.query().type(Dialog.class).count() == 0);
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

        // ---- 6. the asset browser: Create Prefab Variant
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
        // the browser polls the folder and rebuilds its grid on a new file: a click aimed before that
        // rebuild lands between the new cells
        s.waitUntil("the grid lists the damaged file too", ctx ->
                browserCell(ctx, PrefabLoader.fileFor(unreadableVariantId(ctx)).getName()) != null);
        EsUiTest.rightClickPoint(s, "right-click the sword's file", cell("uitest_variants_sword.esprefab"));
        EsUiTest.clickMenuLeaf(s, "create a variant of it", "Create Prefab Variant");
        s.waitUntil("a variant of the sword is written beside it, under the next name", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(variantId(ctx))).readTag();
            PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
            return record != null && record.prefab().equals(ctx.get(SWORD)) && record.isPristine();
        }).check("and the damaged file is as it was", ctx ->
                java.util.Arrays.equals(DAMAGED, readBytes(PrefabLoader.fileFor(unreadableVariantId(ctx)))));

        // ---- 6b. a source model dragged in: its tree, as plain objects linked to nothing, and no prefab written
        s.timeoutMs(120_000).step("choose a real source", ctx -> {
            SourceModel[] found = {null};
            AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) -> {
                if ((found[0] == null || source.fileName().equals("fox.glb")) && SourceCache.cacheDir(source.uuid()).isDirectory()) {
                    found[0] = source;
                }
            });
            ctx.require("the seeded library has an imported source", found[0] != null);
            ctx.put(IMPORTED, found[0]);
            ctx.put(PREFAB_FILES, prefabFiles());
            ctx.log("dragging " + found[0].fileName() + " in");
        });
        s.step("arm a drag of the source", ctx -> EsUiTest.armSourceDrag(ctx, ctx.get(IMPORTED), "source"));
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Kennel");
        s.waitUntil("the kennel holds the source's tree", ctx -> sourceTree(ctx) != null)
                .check("linked to no prefab, nor is anything under it", ctx -> {
                    boolean[] linked = {false};
                    sourceTree(ctx).forEachInSubtree(object -> linked[0] |= object.prefabLink() != null);
                    return !linked[0];
                })
                .check("and no prefab file was written or changed", ctx -> samePrefabFiles(ctx));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z takes it away", ctx -> sourceTree(ctx) == null);

        // ---- 6c. a skeleton dragged in: its joints as objects at the bind pose, and nothing else
        s.step("arm a drag of that source's skeleton", ctx -> {
            String ref = PrefabBuilder.skeletonRefOf((SourceModel) ctx.get(IMPORTED));
            ctx.require("the source imported a skeleton", !ref.isEmpty());
            ctx.put(SKELETON_REF, ref);
            ctx.put(PREFAB_FILES, prefabFiles());
            EsUiTest.armAssetDrag(ctx, SkeletonResource.INSTANCE, ref, "skeleton");
        });
        s.drag(EsUiTest.DRAG_SOURCE, "#es_hier_Kennel");
        s.waitUntil("the kennel holds the skeleton's rig", ctx -> skeletonTree(ctx) != null)
                .check("one object per joint, named and parented as the skeleton has them", ctx -> {
                    Skeleton skeleton = skeleton(ctx);
                    ESObject rig = skeletonTree(ctx);
                    int[] objects = {0};
                    rig.forEachInSubtree(object -> objects[0]++);
                    boolean parented = true;
                    for (int i = 0; i < skeleton.jointCount(); i++) {
                        ESObject bone = rig.findByName(skeleton.joint(i).name());
                        int parent = skeleton.joint(i).parent();
                        ESObject expected = parent < 0 ? rig : rig.findByName(skeleton.joint(parent).name());
                        parented &= bone != null && bone.parent() == expected;
                    }
                    ctx.log(skeleton.jointCount() + " joints, " + (objects[0] - 1) + " objects under the rig");
                    return parented && objects[0] - 1 == skeleton.jointCount();
                })
                .check("standing at the bind pose", ctx -> {
                    Skeleton skeleton = skeleton(ctx);
                    var bind = new com.lowdragmc.entitystudio.core.skeleton.LocalPose(skeleton.jointCount());
                    skeleton.copyBindPoseTo(bind);
                    int last = skeleton.jointCount() - 1;
                    ESObject bone = skeletonTree(ctx).findByName(skeleton.joint(last).name());
                    var expected = bind.getTranslation(last, new org.joml.Vector3f());
                    ctx.log(skeleton.joint(last).name() + " at " + bone.transform().localPosition() + ", bind " + expected);
                    return bone.transform().localPosition().distance(expected) < 1e-5f
                            && bone.transform().localRotation().equals(bind.getRotation(last, new org.joml.Quaternionf()), 1e-5f);
                })
                .check("with no component anywhere: no renderer, no animation", ctx -> {
                    boolean[] any = {false};
                    skeletonTree(ctx).forEachInSubtree(object -> any[0] |= !object.components().isEmpty());
                    return !any[0];
                })
                .check("and no prefab file was written or changed", ctx -> samePrefabFiles(ctx));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z takes it away", ctx -> skeletonTree(ctx) == null);

        // ---- 7. importing it again writes no prefab either, not even where earlier builds wrote one
        s.timeoutMs(120_000).step("set aside the source's prefabs from earlier builds, and import it again", ctx -> {
            String base = PrefabLoader.nameFrom(ModelImporter.baseName(((SourceModel) ctx.get(IMPORTED)).fileName()));
            java.util.Map<File, byte[]> setAside = new java.util.LinkedHashMap<>();
            if (base != null) {
                for (ResourceLocation id : List.of(PrefabLoader.defaultId(base), PrefabLoader.defaultId("model/" + base))) {
                    File file = PrefabLoader.fileFor(id);
                    if (file.isFile()) {
                        setAside.put(file, readBytes(file));
                        delete(ctx, file);
                    }
                }
            }
            ctx.put(SET_ASIDE, setAside);
            ctx.put(PREFAB_FILES, prefabFiles());
            SourceCache.ensureParsed(ctx.get(IMPORTED));
        }).check("no prefab file was written or changed", ctx -> samePrefabFiles(ctx));

        // ---- 8. Create Prefab: a Hierarchy row dragged onto a folder of the asset browser. A plain object is
        // saved as it is; an occurrence's top asks, as Unity does, whether the new prefab is a variant
        open(s, "open the knight again", KNIGHT, "Hand");
        s.step("show an empty folder in the asset browser", ctx -> {
            deleteFolder(ctx, CREATE_DIR);
            ctx.require("the folder was made", CREATE_DIR.mkdirs());
            var editor = EsUiTest.editor(ctx);
            editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
            editor.resourceView.getAssetBrowser().openDirectory(CREATE_DIR);
        }).waitUntil("the folder is on show", ctx ->
                CREATE_DIR.equals(EsUiTest.editor(ctx).resourceView.getAssetBrowser().getCurrentDirectory()));
        s.step("put the lantern's row on screen", ctx -> {
            ctx.put(LANTERN, lantern(ctx));
            EsUiTest.editor(ctx).hierarchyView.select(lantern(ctx));
        }).waitUntil("the lantern's row is there", ctx -> ctx.query().select("#es_hier_UitestLantern").count() == 1);
        s.drag("#es_hier_UitestLantern", ".__asset-browser_grid__");
        s.waitUntil("the lantern is written in that folder, named after it", ctx -> PrefabLoader.fileFor(LANTERN_ID).isFile())
                .waitUntil("and it is an occurrence of it now", ctx -> PrefabUtility.isOutermostInstanceRoot(lantern(ctx))
                        && PrefabUtility.instanceOf(lantern(ctx)).prefab().equals(LANTERN_ID))
                .check("overriding nothing", ctx -> !PrefabOverrides.of(lantern(ctx)).hasAnyOverrides(false))
                .check("with no question asked: it was a plain object", ctx -> ctx.query().type(Dialog.class).count() == 0);
        // renamed through the Inspector, so the History holds it: undone all the way, the knight is its file again
        s.step("select the pet's tail", ctx -> EsUiTest.editor(ctx).hierarchyView.select(pet(ctx).findByName("Tail")))
                .waitUntil("the Inspector shows the tail", ctx -> ctx.query().select("#es_object_name").count() == 1);
        s.typeInto("#es_object_name", "Brush").key(GLFW.GLFW_KEY_ENTER);
        s.waitUntil("the pet's tail is called Brush", ctx -> pet(ctx).findByName("Brush") != null);
        s.blur();
        s.step("put the pet's row on screen", ctx -> {
            ctx.put(OLD_PET_8, pet(ctx));
            EsUiTest.editor(ctx).hierarchyView.select(pet(ctx));
        }).waitUntil("the pet's row is there", ctx -> ctx.query().select("#es_hier_Pet").count() == 1);
        s.drag("#es_hier_Pet", ".__asset-browser_grid__");
        s.waitUntil("Unity asks: an original prefab, or a variant", ctx -> ctx.query().select("#es_create_variant").count() == 1);
        EsUiTest.clickPoint(s, "make it a variant", EsUiTest.at("#es_create_variant"));
        s.waitUntil("a variant of the fox is written, carrying the pet's rename", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(PET_VARIANT_ID)).readTag();
            PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
            return record != null && record.prefab().equals(ctx.get(FOX)) && !record.modified().isEmpty();
        }).waitUntil("and the pet is an occurrence of the variant", ctx ->
                        PrefabUtility.instanceOf(pet(ctx)).prefab().equals(PET_VARIANT_ID))
                .check("its tail still Brush, overriding nothing", ctx -> pet(ctx).findByName("Brush") != null
                        && !PrefabOverrides.of(pet(ctx)).hasAnyOverrides(false));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z puts the very pet back, an occurrence of the fox", ctx -> pet(ctx) == ctx.get(OLD_PET_8)
                        && PrefabUtility.isOutermostInstanceRoot(pet(ctx)) && PrefabUtility.instanceOf(pet(ctx)).prefab().equals(ctx.get(FOX)));
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z names the tail Tail again", ctx -> pet(ctx).findByName("Tail") != null);
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("and the very lantern, plain again", ctx -> lantern(ctx) == ctx.get(LANTERN) && lantern(ctx).prefabLink() == null)
                .check("the files made stay, as Unity's do", ctx ->
                        PrefabLoader.fileFor(LANTERN_ID).isFile() && PrefabLoader.fileFor(PET_VARIANT_ID).isFile());

        s.teardown("put the imported source's prefabs back", ctx -> {
            java.util.Map<File, byte[]> setAside = ctx.get(SET_ASIDE);
            if (setAside != null) {
                setAside.forEach((file, bytes) -> restore(ctx, file, bytes));
            }
        });
        s.teardown("delete what this wrote", ctx -> {
            deleteFolder(ctx, CREATE_DIR);
            for (String key : List.of(FOX, SWORD, SABRE, KNIGHT, PLAIN)) {
                ResourceLocation id = ctx.get(key);
                if (id != null) {
                    delete(ctx, PrefabLoader.fileFor(id));
                }
            }
            if (ctx.get(SWORD) != null) {
                delete(ctx, PrefabLoader.fileFor(variantId(ctx)));
                delete(ctx, PrefabLoader.fileFor(unreadableVariantId(ctx)));
            }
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

    /** The tree the dragged source built under the kennel, or null. */
    @Nullable
    /** The skeleton the drag in 6c carried. */
    private static Skeleton skeleton(TestContext ctx) {
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, ctx.get(SKELETON_REF));
        ctx.require("the skeleton resolves", skeleton != null);
        return skeleton;
    }

    /** The rig a skeleton drop built under the kennel, named after the skeleton asset; null until it is there. */
    @Nullable
    private static ESObject skeletonTree(TestContext ctx) {
        var path = com.lowdragmc.lowdraglib2.editor.resource.IResourcePath.parse(ctx.get(SKELETON_REF));
        ESObject kennel = root(ctx).findByName("Kennel");
        if (path == null || kennel == null) {
            return null;
        }
        for (ESObject child : kennel.childObjects()) {
            if (child.name().equals(path.getResourceName())) {
                return child;
            }
        }
        return null;
    }

    private static ESObject sourceTree(TestContext ctx) {
        String name = ModelImporter.baseName(((SourceModel) ctx.get(IMPORTED)).fileName());
        for (ESObject child : root(ctx).childObjects()) {
            if (child.name().equals(name)) {
                return child;
            }
        }
        return null;
    }

    /** Every prefab file under the assets folder, as it is now. */
    private static java.util.Map<File, byte[]> prefabFiles() {
        java.util.Map<File, byte[]> files = new java.util.HashMap<>();
        collectPrefabFiles(PrefabLoader.assetsRoot(), files);
        return files;
    }

    private static void collectPrefabFiles(File dir, java.util.Map<File, byte[]> into) {
        File[] entries = dir.listFiles();
        for (File entry : entries == null ? new File[0] : entries) {
            if (entry.isDirectory()) {
                collectPrefabFiles(entry, into);
            } else if (entry.getName().endsWith(PrefabFile.EXTENSION)) {
                into.put(entry, readBytes(entry));
            }
        }
    }

    /** Whether every prefab file is as {@link #PREFAB_FILES} last saw it, and no other was written. */
    private static boolean samePrefabFiles(TestContext ctx) {
        java.util.Map<File, byte[]> before = ctx.get(PREFAB_FILES);
        java.util.Map<File, byte[]> now = prefabFiles();
        for (var entry : now.entrySet()) {
            if (!java.util.Arrays.equals(before.get(entry.getKey()), entry.getValue())) {
                ctx.log("written: " + entry.getKey());
                return false;
            }
        }
        return before.size() == now.size();
    }

    private static ESObject lantern(TestContext ctx) {
        return root(ctx).findByName("UitestLantern");
    }

    private static void delete(TestContext ctx, File file) {
        if (file.isFile() && !file.delete()) {
            ctx.log("could not delete " + file);
        }
    }

    private static void deleteFolder(TestContext ctx, File dir) {
        File[] entries = dir.listFiles();
        for (File entry : entries == null ? new File[0] : entries) {
            delete(ctx, entry);
        }
        if (dir.isDirectory() && !dir.delete()) {
            ctx.log("could not delete " + dir);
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
        s.step(label + " :here, not in a new editor", ctx -> reject(ctx)).settleMs(300);
        // a document changed since it was saved is asked about next: not saved
        s.step(label + " :without saving the one open", ctx -> reject(ctx));
        s.waitUntil(label + " :read from the file", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            java.util.Optional<ESObject> before = ctx.get(BEFORE);
            return root != null && (before == null || before.isEmpty() || before.get() != root)
                    && root.findByName(childName) != null && ctx.query().type(Dialog.class).count() == 0;
        });
    }

    /** Presses every Reject on screen. */
    private static void reject(TestContext ctx) {
        for (var button : ctx.query().select(".__reject-button__").list()) {
            var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(button.element());
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        }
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

    private static void closeMenus(TestContext ctx) {
        for (var menu : ctx.query().type(com.lowdragmc.lowdraglib2.gui.ui.elements.Menu.class).list()) {
            menu.element().removeSelf();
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
