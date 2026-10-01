package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinTextureSources;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.AtlasSpriteSource;
import com.lowdragmc.entitystudio.runtime.material.EquippedArmorMaterial;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.List;

/**
 * <b>The material editor: rows generated from the shader, edits that land only on Save.</b>
 * Design doc 26 §C.3.5.
 *
 * <ul>
 *   <li>a material in the project opens in its own tab, with one row per parameter the lit shader
 *       declares and the three render-state rows a material may override;</li>
 *   <li>the rows show the asset's values — the base color name in its field;</li>
 *   <li>choosing Player Skin as a texture's source is an edit: the tab is dirty, the library is
 *       not, and Save moves it into the library and the file in the current shape;</li>
 *   <li>a texture name is <b>typed</b>, character by character, and lands on Enter;</li>
 *   <li>switching the shader rebuilds the rows from the new schema;</li>
 *   <li>the built-in {@code es_player} opens read-only, with its source already Player Skin.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_material_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MaterialEditorScenario implements UIScenario {

    private static final String NAME = "ScenarioMaterial";
    private static final String PATH = "es.material.path";
    private static final String TEXTURE = "hf_murasama";
    private static final String TYPED = "sword";
    /** The Source choice that binds the wearer's skin — a registered kind like any other. */
    private static final MaterialDocument.SourceChoice PLAYER_SKIN =
            new MaterialDocument.SourceChoice(BuiltinTextureSources.PLAYER_SKIN.id());
    private static final MaterialDocument.SourceChoice GAME_TEXTURE =
            new MaterialDocument.SourceChoice(GameTextureSource.TYPE.id());
    private static final ResourceLocation IRON_LAYER =
            ResourceLocation.withDefaultNamespace("textures/models/armor/iron_layer_1.png");

    @Override
    public void configure(ScenarioOptions options) {
        options.settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // first, so every row below is built after it: what an add-on registers is offered like the built-ins
        s.step("register an add-on's texture source and material kind", ctx -> EsTestMaterialKinds.register());
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write a textured material into the project", ctx -> {
            IResourceProvider<Material> materials = EsUiTest.fileProvider(MaterialResource.INSTANCE);
            ctx.require("the project has a writable material library", materials != null);
            IResourcePath path = materials.createSubPath(NAME);
            materials.addResource(path, MaterialData.defaultMaterial(NAME)
                    .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TEXTURE)));
            ctx.put(PATH, path);
        });

        // ---- 1. the rows come from the shader ----
        s.group("double-clicking a material opens rows generated from its shader", g -> {
            g.step("show the materials", ctx -> EsUiTest.openResourceType(ctx, MaterialResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the material is in the grid", ctx -> EsAssetGrid.hasCell(ctx, MaterialResource.INSTANCE, NAME));
            EsAssetGrid.doubleClickCell(g, "double-click the material", MaterialResource.INSTANCE, NAME);
            g.settleMs(600)
                    .check("an editor tab opened over a material document", ctx ->
                            view(ctx) != null && view(ctx).working() instanceof MaterialDocument)
                    .check("and it opened writable and clean", ctx -> view(ctx).isWritable() && !view(ctx).isDirty())
                    .check("the shader row offers every built-in", ctx -> {
                        List<?> shaders = candidatesOf(ctx, String.class);
                        ctx.log("shaders offered: " + shaders);
                        return shaders.contains(BuiltinShaders.LIT_ID) && shaders.contains(BuiltinShaders.UNLIT_ID);
                    })
                    // ⚠️ Counted by kind, against the lit shader's declaration — not "some rows exist".
                    // Two textures (source + name each), two colours, and the three state rows.
                    .check("one row per lit parameter: two textures, two colours", ctx -> {
                        int sources = candidateSelectors(ctx, MaterialDocument.SourceChoice.class).size();
                        int names = rows(ctx, StringConfigurator.class).size();
                        int colours = rows(ctx, HDRColorConfigurator.class).size();
                        ctx.log("texture sources " + sources + ", texture names " + names + ", colours " + colours);
                        return sources == 2 && names == 2 && colours == 2;
                    })
                    .check("and the three render-state rows", ctx -> {
                        List<?> blends = candidatesOf(ctx, BlendMode.class);
                        int flags = rows(ctx, BooleanConfigurator.class).size();
                        int numbers = rows(ctx, NumberConfigurator.class).size();
                        ctx.log("blend candidates " + blends + ", booleans " + flags + ", numbers " + numbers);
                        return blends.size() == BlendMode.values().length && flags == 1 && numbers == 1;
                    })
                    .check("the rows show the asset's values: the texture name in its field", ctx ->
                            TEXTURE.equals(baseColorField(ctx).textField.getText())
                                    && TEXTURE.equals(document(ctx).toData().baseColor().ref()))
                    .screenshot("97_material_editor");
        });

        // ---- 2. an edit is dirty, Save is what moves it ----
        s.group("choosing Player Skin is an edit, and Save is what moves it", g -> {
            g.step("choose Player Skin for the base color", ctx ->
                            candidateSelectors(ctx, MaterialDocument.SourceChoice.class).get(0).selector
                                    .setValue(PLAYER_SKIN, true))
                    .settleMs(400)
                    .check("the tab says it has unsaved changes", ctx -> view(ctx).isDirty())
                    .check("the document now binds the wearer's skin", ctx -> document(ctx).toData().usesPlayerSkin())
                    .check("and the library still holds the texture", ctx -> TEXTURE.equals(stored(ctx).baseColor().ref()));
            g.step("and a translucent blend", ctx ->
                            candidateSelectors(ctx, BlendMode.class).get(0).selector.setValue(BlendMode.TRANSLUCENT, true))
                    .settleMs(300)
                    .check("the document's render state follows", ctx -> document(ctx).toData().blend() == BlendMode.TRANSLUCENT);
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the tab is clean again", ctx -> !view(ctx).isDirty())
                    .check("the library has the skin binding and the blend", ctx -> {
                        MaterialData saved = stored(ctx);
                        ctx.log("library: " + saved);
                        return saved.usesPlayerSkin() && saved.blend() == BlendMode.TRANSLUCENT
                                && saved.state().blend() == BlendMode.TRANSLUCENT;
                    })
                    // ⚠️ and the file, in the current shape: a version, a shader, only the overrides
                    .check("and so does the file on disk, in the current shape", ctx -> {
                        CompoundTag data = payloadOnDisk(ctx);
                        ctx.log("on disk: " + data);
                        return data != null && data.getInt("version") == MaterialCodec.VERSION
                                && "es:shader".equals(data.getString("type"))
                                && BuiltinShaders.LIT_ID.equals(data.getCompound("settings").getString("shader"))
                                && MaterialCodec.read(data) instanceof MaterialData read && read.usesPlayerSkin()
                                && !data.contains("baseColorTex");
                    });
        });

        // ---- 3. a texture name is typed ----
        s.group("a texture name is typed, character by character, and lands on Enter", g -> {
            g.step("back to a texture source", ctx ->
                            candidateSelectors(ctx, MaterialDocument.SourceChoice.class).get(0).selector
                                    .setValue(MaterialDocument.SourceChoice.FILE, true))
                    .settleMs(300)
                    .check("the name it had is back in the field", ctx -> TEXTURE.equals(baseColorField(ctx).textField.getText()));
            g.step("click into the field and clear it", ctx -> {
                UIElement field = baseColorField(ctx).textField;
                float x = field.getPositionX() + field.getSizeWidth() - 4f;
                float y = field.getPositionY() + field.getSizeHeight() / 2f;
                ctx.input().moveTo(x, y);
                ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                // ⚠️ Backspaces, not Ctrl+A: select-all does not reach an LDLib2 text field
                int length = baseColorField(ctx).textField.getText().length();
                for (int i = 0; i < length + 2; i++) {
                    ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                }
                ctx.require("the field is empty", baseColorField(ctx).textField.getText().isEmpty());
            });
            g.step("type the new name, one character at a time", ctx -> {
                StringBuilder typed = new StringBuilder();
                for (char c : TYPED.toCharArray()) {
                    ctx.input().charTyped(c, 0);
                    typed.append(c);
                    // per character, not at the end: a field rebuilt under the cursor would drop
                    // the characters typed before it and still show the last one
                    String shown = baseColorField(ctx).textField.getText();
                    ctx.require("after '" + c + "' the field reads '" + typed + "', not '" + shown + "'",
                            typed.toString().equals(shown));
                }
                ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
            });
            g.settleMs(300)
                    .check("Enter put it on the document", ctx -> TYPED.equals(document(ctx).toData().baseColor().ref()))
                    .check("and the library still has the skin binding", ctx -> stored(ctx).usesPlayerSkin());
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the library has the typed name", ctx -> TYPED.equals(stored(ctx).baseColor().ref()));
        });

        // ---- 4. the shader decides the rows ----
        s.group("switching the shader rebuilds the rows", g -> {
            g.step("choose the unlit shader", ctx ->
                            candidateSelectors(ctx, String.class).get(0).selector.setValue(BuiltinShaders.UNLIT_ID, true))
                    .settleMs(500)
                    .check("the document is on it", ctx -> BuiltinShaders.UNLIT_ID.equals(document(ctx).shaderRef()))
                    .check("and it is an edit", ctx -> view(ctx).isDirty())
                    .check("the rows are the unlit shader's: one texture, one colour", ctx -> {
                        int sources = candidateSelectors(ctx, MaterialDocument.SourceChoice.class).size();
                        int colours = rows(ctx, HDRColorConfigurator.class).size();
                        ctx.log("texture sources " + sources + ", colours " + colours);
                        return sources == 1 && colours == 1;
                    })
                    .check("the typed name survived the switch", ctx -> TYPED.equals(document(ctx).toData().baseColor().ref()));
            g.step("and back to lit", ctx ->
                            candidateSelectors(ctx, String.class).get(0).selector.setValue(BuiltinShaders.LIT_ID, true))
                    .settleMs(500)
                    .check("the lit rows are back", ctx ->
                            candidateSelectors(ctx, MaterialDocument.SourceChoice.class).size() == 2
                                    && rows(ctx, HDRColorConfigurator.class).size() == 2);
            g.step("close the tab, discarding", ctx -> view(ctx).removeSelf())
                    .settleMs(400)
                    .check("the tab is gone", ctx -> view(ctx) == null)
                    .check("and the library kept the saved material", ctx ->
                            BuiltinShaders.LIT_ID.equals(stored(ctx).shaderRef()) && TYPED.equals(stored(ctx).baseColor().ref()));
        });

        // ---- 5. the built-in ----
        s.group("the built-in player material opens read-only, already bound to the skin", g -> {
            g.step("show the built-in materials", ctx -> EsUiTest.openResourceType(ctx, MaterialResource.INSTANCE,
                            EsAssetGrid.builtinProvider(MaterialResource.INSTANCE)))
                    .settleMs(500)
                    .waitUntil("the built-in is in the grid", ctx ->
                            EsAssetGrid.hasCell(ctx, MaterialResource.INSTANCE, MaterialData.PLAYER));
            EsAssetGrid.doubleClickCell(g, "double-click it", MaterialResource.INSTANCE, MaterialData.PLAYER);
            g.settleMs(600)
                    .check("it opened", ctx -> view(ctx) != null)
                    .check("and says it cannot be written", ctx -> !view(ctx).isWritable())
                    .check("with the base color's source already Player Skin", ctx ->
                            PLAYER_SKIN.equals(candidateSelectors(ctx, MaterialDocument.SourceChoice.class).get(0).selector.getValue()))
                    .check("and the way out is Create Editable Copy", ctx -> ctx.count("#es_input_make_copy") > 0)
                    .screenshot("98_material_builtin_player")
                    .step("close it", ctx -> view(ctx).removeSelf());
        });

        // ---- 6. a source of a registered kind draws its own rows (doc 48 §5.1) ----
        s.group("a Game Texture source shows its own rows, and its setting reaches the library", g -> {
            g.step("show the materials", ctx -> EsUiTest.openResourceType(ctx, MaterialResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the material is in the grid", ctx -> EsAssetGrid.hasCell(ctx, MaterialResource.INSTANCE, NAME));
            EsAssetGrid.doubleClickCell(g, "double-click the material", MaterialResource.INSTANCE, NAME);
            g.settleMs(600)
                    .check("it opened", ctx -> view(ctx) != null)
                    .check("the Source row offers every registered kind, an add-on's too", ctx -> {
                        List<?> sources = candidatesOf(ctx, MaterialDocument.SourceChoice.class);
                        ctx.log("sources offered: " + sources);
                        return sources.contains(MaterialDocument.SourceChoice.FILE) && sources.contains(PLAYER_SKIN)
                                && sources.contains(GAME_TEXTURE)
                                && sources.contains(new MaterialDocument.SourceChoice(AtlasSpriteSource.TYPE.id()))
                                && sources.contains(new MaterialDocument.SourceChoice(
                                        EsTestMaterialKinds.DiamondBlockSource.TYPE.id()));
                    })
                    .step("choose Game Texture for the base color", ctx ->
                            candidateSelectors(ctx, MaterialDocument.SourceChoice.class).get(0).selector.setValue(GAME_TEXTURE, true))
                    .settleMs(400)
                    .check("the base color's next row is the source's own Location, at its default", ctx -> {
                        String shown = baseColorField(ctx).textField.getText();
                        ctx.log("first text row: " + shown);
                        return "minecraft:textures/block/stone.png".equals(shown);
                    })
                    .step("point it at the iron armor's texture", ctx ->
                            baseColorField(ctx).textField.setText(IRON_LAYER.toString(), true))
                    .settleMs(300)
                    .check("the document binds that texture", ctx ->
                            document(ctx).toData().baseColor().source() instanceof GameTextureSource source
                                    && IRON_LAYER.equals(source.location()));
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the library has the source with its setting", ctx -> {
                        MaterialData saved = stored(ctx);
                        ctx.log("library: " + saved);
                        return saved != null && saved.baseColor().source() instanceof GameTextureSource source
                                && IRON_LAYER.equals(source.location());
                    });
        });

        // ---- 7. another kind of material (doc 48 §5.2) ----
        s.group("the Type row makes it an Equipped Armor material, with that kind's rows", g -> {
            g.check("the Type row offers every registered kind with rows, an add-on's too", ctx -> {
                        List<?> kinds = candidatesOf(ctx, MaterialDocument.KindChoice.class);
                        ctx.log("kinds offered: " + kinds);
                        return kinds.contains(new MaterialDocument.KindChoice(MaterialTypes.SHADER.id()))
                                && kinds.contains(new MaterialDocument.KindChoice(EquippedArmorMaterial.TYPE.id()))
                                && kinds.contains(new MaterialDocument.KindChoice(EsTestMaterialKinds.FlatMaterial.TYPE.id()));
                    })
                    .step("choose Equipped Armor", ctx -> candidateSelectors(ctx, MaterialDocument.KindChoice.class).get(0)
                            .selector.setValue(new MaterialDocument.KindChoice(EquippedArmorMaterial.TYPE.id()), true))
                    .settleMs(500)
                    .check("the rows are the armor kind's: a slot of the four", ctx ->
                            candidatesOf(ctx, ArmorSlot.class).size() == ArmorSlot.values().length)
                    .check("and the shader's rows are gone", ctx -> candidatesOf(ctx, String.class).isEmpty()
                            && candidateSelectors(ctx, MaterialDocument.SourceChoice.class).isEmpty())
                    .screenshot("99_material_armor_kind")
                    .step("the leggings", ctx ->
                            candidateSelectors(ctx, ArmorSlot.class).get(0).selector.setValue(ArmorSlot.LEGS, true))
                    .settleMs(300);
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the library has an armor material for the leggings", ctx -> {
                        Material saved = storedMaterial(ctx);
                        ctx.log("library: " + saved);
                        return saved instanceof EquippedArmorMaterial armor && armor.slot() == ArmorSlot.LEGS;
                    })
                    .step("back to a shader material", ctx -> candidateSelectors(ctx, MaterialDocument.KindChoice.class)
                            .get(0).selector.setValue(new MaterialDocument.KindChoice("es:shader"), true))
                    .settleMs(500)
                    .check("its shader part is where it was left", ctx ->
                            document(ctx).toData().baseColor().source() instanceof GameTextureSource source
                                    && IRON_LAYER.equals(source.location()));

            // an add-on's kind is chosen, saved and read back like any of ours
            g.step("choose the add-on's kind", ctx -> candidateSelectors(ctx, MaterialDocument.KindChoice.class).get(0)
                            .selector.setValue(new MaterialDocument.KindChoice(EsTestMaterialKinds.FlatMaterial.TYPE.id()), true))
                    .settleMs(400);
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the library has the add-on's material", ctx -> {
                        Material saved = storedMaterial(ctx);
                        ctx.log("library: " + saved);
                        return saved instanceof EsTestMaterialKinds.FlatMaterial;
                    })
                    .step("close it, discarding", ctx -> view(ctx).removeSelf());
        });
    }

    // ---- reading ----

    @Nullable
    private static com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView<?> view(TestContext ctx) {
        return EsAssetGrid.assetEditorView(ctx);
    }

    private static MaterialDocument document(TestContext ctx) {
        return (MaterialDocument) view(ctx).working();
    }

    private static MaterialData stored(TestContext ctx) {
        return storedMaterial(ctx) instanceof MaterialData data ? data : null;
    }

    private static Material storedMaterial(TestContext ctx) {
        return EsUiTest.fileProvider(MaterialResource.INSTANCE).getResource(ctx.<IResourcePath>get(PATH));
    }

    private static <T> List<T> rows(TestContext ctx, Class<T> type) {
        return EsAssetGrid.allOfType(view(ctx), type);
    }

    /** The selector rows whose candidates are of the type — the shader (String), texture sources, blend modes. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> List<SelectorConfigurator<T>> candidateSelectors(TestContext ctx, Class<T> candidateType) {
        List<SelectorConfigurator<T>> found = new java.util.ArrayList<>();
        for (SelectorConfigurator selector : rows(ctx, SelectorConfigurator.class)) {
            List<?> candidates = selector.selector.getCandidates();
            if (!candidates.isEmpty() && candidateType.isInstance(candidates.get(0))) {
                found.add(selector);
            }
        }
        return found;
    }

    private static List<?> candidatesOf(TestContext ctx, Class<?> candidateType) {
        var selectors = candidateSelectors(ctx, candidateType);
        return selectors.isEmpty() ? List.of() : selectors.get(0).selector.getCandidates();
    }

    /** The first texture-name row: the base color's, the lit shader's first parameter. */
    private static StringConfigurator baseColorField(TestContext ctx) {
        return rows(ctx, StringConfigurator.class).get(0);
    }

    /** The material's payload as the file holds it — under the library's {@code data} wrapper. */
    @Nullable
    private static CompoundTag payloadOnDisk(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        if (!(path instanceof FilePath filePath) || !filePath.file.isFile()) {
            return null;
        }
        try {
            CompoundTag tag = NbtIo.read(filePath.file.toPath());
            return tag == null ? null : tag.getCompound("data");
        } catch (IOException e) {
            ctx.log("could not read " + filePath.file + ": " + e);
            return null;
        }
    }
}
