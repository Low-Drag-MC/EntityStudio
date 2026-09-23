package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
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
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * <b>Model prefabs, variants, and a prefab swapped for another</b> — doc 42 §8, by the real gestures:
 * the Hierarchy's Prefab menu, Unity's Ctrl-drop menu, the object picker (the file dialog, a path
 * typed into it), the Overrides list, the asset browser's own menu, Ctrl+Z and Ctrl+Y.
 *
 * <p>What a model prefab refuses is checked where an author meets it: an Apply shown and switched
 * off, in the menu and in the Overrides list, and the model's file untouched after pressing it anyway;
 * opening one hands the model to the system rather than opening a document — here to a stand-in, since
 * a test must not launch a program on the machine it runs on.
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
    private static final String PLAIN_ROOT = "es.variants.plain_root";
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

            ESObject plain = PrefabFile.fromTag(PrefabFile.modelTag(fox, SOURCE_NAME)).copyWithNewIds();
            plain.getComponent(MeshRendererComponent.class).setGpuInstancing(false);
            plain.addChild(new ESObject("Collar"));
            ctx.put(PLAIN, EsFixtures.writePrefab("uitest_variants_plainfox", plain));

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
                });
        EsUiTest.clickMenuLeaf(s, "press the Apply All that is off", "Apply All to Prefab");
        s.settleMs(200)
                .check("the menu stays open", ctx -> leafSaying(ctx, "Open Model") != null)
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
                        !ctx.query().select("#es_overrides_apply_all").one().element().isActive());
        EsUiTest.clickPoint(s, "press it anyway", EsUiTest.at("#es_overrides_apply_all"));
        s.settleMs(200).check("the model's file is still as the import wrote it", ctx -> sameBytes(ctx));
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
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL).key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL);
        s.waitUntil("the knight is as it was opened: the pet's tail is Tail", ctx ->
                        pet(ctx).findByName("Tail") != null && pet(ctx).findByName("Stub") == null)
                .check("and the tree on show is the document's", ctx ->
                        EsUiTest.editor(ctx).documentTree().root() == EsUiTest.editor(ctx).prefabRoot());

        // ---- 5. Reconnect Prefab on a plain copy of the model: it becomes a variant, keeping everything
        open(s, "open the plain copy of the model", PLAIN, "Collar");
        s.step("remember the plain root itself", ctx -> ctx.put(PLAIN_ROOT, root(ctx)));
        EsUiTest.rightClickPoint(s, "right-click its root", EsUiTest.at("#es_hier_Fox"));
        EsUiTest.hoverMenuBranch(s, "open the root's Prefab menu", "Prefab");
        EsUiTest.clickMenuLeaf(s, "reconnect it to the model", "Reconnect Prefab...");
        pick(s, "pick the model", MODEL_ID);
        s.waitUntil("the root is an occurrence of the model: a variant", ctx ->
                        PrefabUtility.isOutermostInstanceRoot(root(ctx))
                                && PrefabUtility.instanceOf(root(ctx)).prefab().equals(ctx.get(MODEL)))
                .check("the collar is an object it adds", ctx -> PrefabOverrides.of(root(ctx)).isAdded(root(ctx).findByName("Collar")))
                .check("and its renderer still draws uninstanced, as an override", ctx ->
                        !root(ctx).getComponent(MeshRendererComponent.class).allowsInstancing()
                                && PrefabOverrides.of(root(ctx)).isOverridden(root(ctx), false));
        s.blur();
        s.key(GLFW.GLFW_KEY_S, Keys.MOD_CONTROL).settleMs(400);
        s.check("saved, its root is a record of the model", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(ctx.get(PLAIN))).readTag();
            CompoundTag rootEntry = file == null ? null : file.getCompound("root");
            ctx.log("the variant's root: " + rootEntry);
            PrefabInstanceRecord record = rootEntry == null ? null : PrefabInstanceRecord.read(rootEntry);
            return record != null && record.prefab().equals(ctx.get(MODEL)) && record.addedObjects().size() == 1;
        });
        // back to where it was opened, with nothing done outside the History: the Open entry finds the
        // document already what its snapshot says, and leaves the very objects in place. ⚠️ The save's
        // notification first — it holds the focus, and a Ctrl+Z pressed into it undoes nothing
        s.step("close the save's notification", ctx -> closeDialogs(ctx));
        s.blur();
        s.key(GLFW.GLFW_KEY_Z, Keys.MOD_CONTROL)
                .waitUntil("Ctrl+Z makes the root the very plain root again", ctx -> root(ctx) == ctx.get(PLAIN_ROOT))
                .check("with no link and its collar", ctx -> root(ctx).prefabLink() == null && root(ctx).findByName("Collar") != null)
                .check("and on show", ctx -> EsUiTest.editor(ctx).documentTree().root() == root(ctx));

        // ---- 6. the asset browser: Create Prefab Variant, and a model prefab opened from there
        s.step("show the prefabs folder in the asset browser", ctx -> {
            var editor = EsUiTest.editor(ctx);
            editor.resourceView.tabView.selectTab(editor.resourceView.getAssetBrowserTab());
            editor.resourceView.getAssetBrowser().openDirectory(PrefabLoader.folderFor(PrefabLoader.DEFAULT_NAMESPACE));
        });
        s.waitUntil("the sword's file is in the grid", ctx -> browserCell(ctx, "uitest_variants_sword.esprefab") != null);
        EsUiTest.rightClickPoint(s, "right-click the sword's file", cell("uitest_variants_sword.esprefab"));
        EsUiTest.clickMenuLeaf(s, "create a variant of it", "Create Prefab Variant");
        s.waitUntil("a variant of the sword is written beside it", ctx -> {
            CompoundTag file = new PrefabFile(PrefabLoader.fileFor(variantId(ctx))).readTag();
            PrefabInstanceRecord record = file == null ? null : PrefabInstanceRecord.read(file.getCompound("root"));
            return record != null && record.prefab().equals(ctx.get(SWORD)) && record.isPristine();
        });
        s.step("show the model folder", ctx -> EsUiTest.editor(ctx).resourceView.getAssetBrowser()
                .openDirectory(PrefabLoader.fileFor(ctx.get(MODEL)).getParentFile()));
        s.waitUntil("the model's file is in the grid", ctx -> browserCell(ctx, "uitest_variants_fox.esprefab") != null)
                .step("remember what is open", ctx -> ctx.put(BEFORE, EsUiTest.editor(ctx).prefabRoot()));
        EsUiTest.doubleClick(s, "double-click the model's file", cell("uitest_variants_fox.esprefab"));
        s.waitUntil("the model's source was handed over again", ctx -> opened(ctx).size() == 2)
                .check("and the document is the one that was open", ctx -> EsUiTest.editor(ctx).prefabRoot() == ctx.get(BEFORE))
                .check("with no dialog asking where to open it", ctx -> ctx.query().type(Dialog.class).count() == 0);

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
            }
            delete(ctx, new File(SourceCache.sourcesDir(), SOURCE_NAME));
        });
    }

    private static ResourceLocation variantId(TestContext ctx) {
        ResourceLocation sword = ctx.get(SWORD);
        return ResourceLocation.fromNamespaceAndPath(sword.getNamespace(), sword.getPath() + "_variant");
    }

    private static void delete(TestContext ctx, File file) {
        if (file.isFile() && !file.delete()) {
            ctx.log("could not delete " + file);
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
