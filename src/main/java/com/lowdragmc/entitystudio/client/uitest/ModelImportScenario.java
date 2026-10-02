package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettingsEditor;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.browser.FileOps;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * <b>The import dialog, end to end</b>: a model file dropped on the animation, material, mesh and
 * source panels, what each offers and writes, and the report after it. A type's panel offers that
 * type alone, as separate assets, with only the settings that reach it; the source panel offers all.
 *
 * <p>The file is written by the scenario and has <b>no skin</b>: a rigid part hanging under a node
 * the two clips turn, the shape a Blockbench export has. Before the node skeleton, such a file
 * imported as a static model and dropped both clips — so every step that finds a clip here also
 * says that the file's animations survive without a skin.
 *
 * <p>Every asset it writes carries the {@code EsImport} / {@code es_import_} prefix and is removed in
 * the teardown, before and after, so a library a previous run was aborted in starts clean.
 */
@LDLRegisterClient(name = "es_model_import", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ModelImportScenario implements UIScenario {

    private static final String FILE = "fixture";
    private static final String SOURCE = "source";
    private static final String SOURCE_PATH = "source_path";
    private static final String OLD_UUID = "old_uuid";

    private static final String BASE = "es_import_probe";
    private static final String WAVE = "EsImportWave";
    private static final String SPIN = "EsImportSpin";
    static final String HAND = "EsImportHand";
    private static final String PAINT = "EsImportPaint";
    private static final String TEXTURE = "es_import_paint";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "resource", "import").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.step("start from a library without the fixture's assets", ctx -> cleanUp());
        s.step("write a model with no skin: a part under a node that two clips turn",
                ctx -> ctx.put(FILE, writeFixture()));

        // ------------------------------------------------ clips, on the clip panel's read-only tab
        s.settleMs(400).step("show the clips on the read-only cache tab", ctx -> EsUiTest.openResourceType(ctx,
                ClipResource.INSTANCE, EsUiTest.cacheProvider(ClipResource.INSTANCE)));
        s.settleMs(300).step("drop the file on the clip panel",
                ctx -> drop(ctx, ClipResource.INSTANCE, EsUiTest.cacheProvider(ClipResource.INSTANCE)));
        s.waitUntil("the import dialog opened, not a read-only refusal", ctx -> ctx.exists("#es_import_dialog"))
                .check("the clip panel offers no choice between a source model and separate assets",
                        ctx -> !ctx.exists("#es_import_mode_source") && !ctx.exists("#es_import_mode_assets"))
                .check("and lists the clips, ticked, and no other kind", ctx -> ticked(ctx, "#es_import_kind_animation")
                        && !ctx.exists("#es_import_group_mesh") && !ctx.exists("#es_import_group_material")
                        && !ctx.exists("#es_import_group_skeleton"))
                .check("with the settings that reach clips", ctx -> ctx.exists("#es_import_fit_height")
                        && ctx.exists("#es_import_rotate_y180") && ctx.exists("#es_import_default_loop")
                        && ctx.exists("#es_import_extract_root_motion")
                        && ctx.exists("#es_import_extract_vertical_root_motion")
                        && ctx.exists("#es_import_extract_root_motion_turn"))
                .check("and both clips of a file with no skin are listed",
                        ctx -> ctx.exists(item(ImportedKind.ANIMATION, WAVE)) && ctx.exists(item(ImportedKind.ANIMATION, SPIN)))
                .check("the dialog holds its words inside its box", ctx -> fits(ctx, "#es_import_dialog"));
        clickToggle(s, "untick Spin", item(ImportedKind.ANIMATION, SPIN));
        s.waitUntil("Spin is unticked", ctx -> !ticked(ctx, item(ImportedKind.ANIMATION, SPIN))
                && ticked(ctx, item(ImportedKind.ANIMATION, WAVE)));
        confirm(s);
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("Wave is written into the library's folder", ctx -> asset(ImportedKind.ANIMATION, WAVE).isFile())
                .check("and nothing that was not ticked", ctx -> !asset(ImportedKind.ANIMATION, SPIN).exists()
                        && !asset(ImportedKind.MESH, HAND).exists() && !asset(ImportedKind.MATERIAL, PAINT).exists()
                        && !asset(ImportedKind.SKELETON, BASE).exists())
                .check("Wave turns the animated node, which is a joint now", ctx -> {
                    Clip clip = (Clip) read(ImportedKind.ANIMATION, WAVE);
                    ctx.log("Wave tracks: " + clip.trackCount() + ", first on " + clip.track(0).jointName());
                    return clip.trackCount() == 1 && clip.track(0).jointName().equals("Arm");
                })
                .check("the report holds its words inside its box", ctx -> fits(ctx, "#es_import_report"))
                .screenshot("10_clips_report")
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        // ------------------------------------------------ the same file again: the name is taken
        s.settleMs(300).step("drop the file on the clip panel again",
                ctx -> drop(ctx, ClipResource.INSTANCE, EsUiTest.cacheProvider(ClipResource.INSTANCE)));
        s.waitUntil("the dialog opened", ctx -> ctx.exists("#es_import_dialog"))
                .check("Wave's row says it would be kept beside the one there", ctx -> {
                    String label = label(ctx, item(ImportedKind.ANIMATION, WAVE));
                    ctx.log("Wave's row: " + label);
                    return label.contains(WAVE + "_1");
                })
                .check("and the conflict choice holds its words too", ctx -> fits(ctx, "#es_import_dialog"))
                .screenshot("20_conflict");
        clickToggle(s, "replace instead", "#es_import_conflict_replace");
        s.waitUntil("Wave's row now says it replaces the one there",
                ctx -> !label(ctx, item(ImportedKind.ANIMATION, WAVE)).contains(WAVE + "_1")
                        && label(ctx, item(ImportedKind.ANIMATION, WAVE)).contains("replaces"));
        confirm(s);
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("Wave was written over, not beside", ctx -> asset(ImportedKind.ANIMATION, WAVE).isFile()
                        && !asset(ImportedKind.ANIMATION, WAVE + "_1").exists())
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        // ------------------------------------------------ a material, its texture beside it
        s.settleMs(300).step("show the materials", ctx -> EsUiTest.openResourceType(ctx, MaterialResource.INSTANCE));
        s.settleMs(300).step("drop the file on the material panel",
                ctx -> drop(ctx, MaterialResource.INSTANCE, EsUiTest.fileProvider(MaterialResource.INSTANCE)));
        s.waitUntil("the dialog opened", ctx -> ctx.exists("#es_import_dialog"))
                .check("only the materials are listed, and no setting, since none reaches a material",
                        ctx -> ticked(ctx, "#es_import_kind_material") && !ctx.exists("#es_import_group_animation")
                                && !ctx.exists("#es_import_mode_source") && !ctx.exists("#es_import_settings"))
                .check("and nothing asks to list the folder: it is the panel's own", ctx -> !ctx.exists("#es_import_list_folder"));
        // ⚠️ a dialog closes itself when the focus leaves it, and the folder picker is another dialog
        EsUiTest.clickPoint(s, "open the folder picker", EsUiTest.at("#es_import_browse"));
        s.waitUntil("the folder picker came up", ctx -> ctx.query().type(Dialog.class).count() >= 2)
                .check("and the import dialog is still there under it", ctx -> ctx.exists("#es_import_dialog"))
                .step("cancel the folder picker", ctx -> {
                    for (var ref : ctx.query().type(Dialog.class).list()) {
                        if (!"es_import_dialog".equals(ref.element().getId())) {
                            ((Dialog) ref.element()).close();
                        }
                    }
                })
                .settleMs(200)
                .check("the import dialog is still open", ctx -> ctx.exists("#es_import_dialog"));
        confirm(s);
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("the material and its texture are side by side", ctx -> asset(ImportedKind.MATERIAL, PAINT).isFile()
                        && texture().isFile())
                .check("the material names that file, and it draws", ctx -> {
                    MaterialData material = (MaterialData) read(ImportedKind.MATERIAL, PAINT);
                    String ref = material.baseColor().ref();
                    IResourcePath path = IResourcePath.parse(ref);
                    boolean bound = path instanceof FilePath file && sameFile(file.file, texture());
                    var location = ESTextureCache.get(ref);
                    ctx.log("base color " + ref + " -> " + location);
                    return bound && !MissingTextureAtlasSprite.getLocation().equals(location);
                })
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        // ------------------------------------------------ a mesh: size and facing, nothing about clips
        s.settleMs(300).step("show the meshes", ctx -> EsUiTest.openResourceType(ctx, MeshResource.INSTANCE));
        s.settleMs(300).step("drop the file on the mesh panel",
                ctx -> drop(ctx, MeshResource.INSTANCE, EsUiTest.fileProvider(MeshResource.INSTANCE)));
        s.waitUntil("the dialog opened", ctx -> ctx.exists("#es_import_dialog"))
                .check("the meshes are listed with the size and facing, and no clip setting",
                        ctx -> ticked(ctx, "#es_import_kind_mesh") && !ctx.exists("#es_import_group_animation")
                                && ctx.exists("#es_import_fit_height") && ctx.exists("#es_import_rotate_y180")
                                && !ctx.exists("#es_import_default_loop") && !ctx.exists("#es_import_extract_root_motion"));
        EsUiTest.clickPoint(s, "cancel", EsUiTest.at("#es_import_cancel"));
        s.waitUntil("cancelling closed it and wrote nothing", ctx -> !ctx.exists("#es_import_dialog")
                && !asset(ImportedKind.MESH, HAND).exists());

        // ------------------------------------------------ a source model, its clips switched off
        s.settleMs(300).step("show the source models", ctx -> EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE));
        s.settleMs(300).step("drop the file on the source panel",
                ctx -> drop(ctx, SourceModelResource.INSTANCE, EsUiTest.fileProvider(SourceModelResource.INSTANCE)));
        s.waitUntil("the dialog opened", ctx -> ctx.exists("#es_import_dialog"))
                .check("it starts as a source model with everything ticked", ctx -> ticked(ctx, "#es_import_mode_source")
                        && ticked(ctx, "#es_import_kind_animation") && ticked(ctx, "#es_import_kind_mesh"))
                .check("and offers every kind and every setting", ctx -> ctx.exists("#es_import_mode_assets")
                        && ctx.exists("#es_import_group_material") && ctx.exists("#es_import_group_skeleton")
                        && ctx.exists("#es_import_fit_height") && ctx.exists("#es_import_default_loop"));
        clickToggle(s, "switch the animations off", "#es_import_kind_animation");
        s.waitUntil("the animations are off", ctx -> !ticked(ctx, "#es_import_kind_animation")
                && !ticked(ctx, item(ImportedKind.ANIMATION, WAVE)));
        confirm(s);
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("the source is in the library", ctx -> {
                    for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
                        if (entry.getValue().fileName().startsWith(BASE)) {
                            ctx.put(SOURCE, entry.getValue());
                            ctx.put(SOURCE_PATH, entry.getKey());
                            return true;
                        }
                    }
                    return false;
                })
                .check("its cache holds the rig, the part and the material, and no clip", ctx -> {
                    File dir = SourceCache.cacheDir(((SourceModel) ctx.get(SOURCE)).uuid());
                    List<String> present = new ArrayList<>();
                    for (ImportedKind kind : ImportedKind.values()) {
                        String[] files = new File(dir, kind.folder).list();
                        present.add(kind.folder + "=" + (files == null ? 0 : files.length));
                    }
                    ctx.log("cache: " + present);
                    return present.equals(List.of("skeleton=1", "mesh=1", "material=1", "animation=0"));
                })
                // ⭐ By path, into this source's own cache: by name the texture was looked for in every cache,
                // and two models with a texture of the same name drew whichever was listed first
                .check("its material names its texture by path, in its own cache, and it draws", ctx -> {
                    File dir = SourceCache.cacheDir(((SourceModel) ctx.get(SOURCE)).uuid());
                    MaterialData material = (MaterialData) decode(ImportedKind.MATERIAL,
                            new File(new File(dir, ImportedKind.MATERIAL.folder), PAINT + ImportedKind.MATERIAL.extension()));
                    String ref = material.baseColor().ref();
                    boolean bound = IResourcePath.parse(ref) instanceof FilePath file
                            && sameFile(file.file, new File(new File(dir, "textures"), TEXTURE + ".png"));
                    var location = ESTextureCache.get(ref);
                    ctx.log("cached base color " + ref + " -> " + location);
                    return bound && !MissingTextureAtlasSprite.getLocation().equals(location);
                })
                .check("the clips it leaves out are still on record", ctx -> SourceCache.contentsOf(ctx.get(SOURCE))
                        .get(ImportedKind.ANIMATION).equals(List.of(WAVE, SPIN)))
                .check("and the part rides on the node above it", ctx -> {
                    File mesh = new File(new File(SourceCache.cacheDir(((SourceModel) ctx.get(SOURCE)).uuid()),
                            ImportedKind.MESH.folder), HAND + ImportedKind.MESH.extension());
                    Mesh hand = (Mesh) decode(ImportedKind.MESH, mesh);
                    return hand.isSkinned() && hand.skinJointCount() == 1 && hand.skinJointName(0).equals("Arm");
                })
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        s.settleMs(300).step("select the source", ctx -> sourcePanel(ctx).selectResource(ctx.get(SOURCE_PATH), true));
        s.waitUntil("its Inspector lists the clips, left out", ctx -> ctx.exists(item(ImportedKind.ANIMATION, WAVE))
                        && !ticked(ctx, item(ImportedKind.ANIMATION, WAVE)))
                .screenshot("30_source_inspector");

        // ------------------------------------------------ a double-click's report fits too
        s.step("double-click the source", ctx -> sourcePanel(ctx).editResource(ctx.get(SOURCE_PATH)));
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("it holds its words inside its box", ctx -> fits(ctx, "#es_import_report"))
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        // ------------------------------------------------ deleted, then imported again under its name
        //
        // ⚠️ What a user reported: the source previewed once, was deleted and imported again, and from
        // then on every preview of it was empty. LDLib2 kept the deleted record cached under its path
        // (FileResourceProvider.removeResource never cleared the lookup cache), so the new source,
        // written to the same path, was read as the old one — whose cache folder was gone.
        s.check("the preview builds the source out of its cache", ModelImportScenario::previewBuilds)
                .step("delete the source the way the panel does", ctx -> {
                    ctx.put(OLD_UUID, ((SourceModel) ctx.get(SOURCE)).uuid());
                    sourcePanel(ctx).removeResource(ctx.get(SOURCE_PATH), false);
                })
                .check("its record and its cache are gone", ctx -> !((FilePath) ctx.get(SOURCE_PATH)).file.exists()
                        && !SourceCache.cacheDir(ctx.get(OLD_UUID)).exists());
        s.settleMs(300).step("drop the same file on the source panel again",
                ctx -> drop(ctx, SourceModelResource.INSTANCE, EsUiTest.fileProvider(SourceModelResource.INSTANCE)));
        s.waitUntil("the dialog opened", ctx -> ctx.exists("#es_import_dialog"));
        confirm(s);
        s.waitUntil("the report came up", ctx -> ctx.exists("#es_import_report"))
                .check("the new source is under the same path, as a new source", ctx -> {
                    for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
                        if (entry.getValue().fileName().startsWith(BASE)) {
                            ctx.put(SOURCE, entry.getValue());
                            ctx.log("path " + entry.getKey().getPathWithType() + ", uuid " + entry.getValue().uuid()
                                    + " (the deleted one was " + ctx.get(OLD_UUID) + ")");
                            return entry.getKey().equals(ctx.get(SOURCE_PATH))
                                    && !entry.getValue().uuid().equals(ctx.get(OLD_UUID));
                        }
                    }
                    return false;
                })
                .check("looked up by that path it is the new one, and the preview builds it", ctx -> {
                    IResourcePath path = ctx.get(SOURCE_PATH);
                    SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, path.getPathWithType());
                    ctx.log("found by path: " + (found == null ? null : found.uuid()));
                    return found != null && found.uuid().equals(((SourceModel) ctx.get(SOURCE)).uuid())
                            && previewBuilds(ctx);
                })
                .step("close the report", ctx -> close(ctx, "#es_import_report"));

        // ------------------------------------------------ separate assets into a folder of their own
        //
        // The files are referenced by their path, so they work in a folder no provider is on. Whether the panels
        // and pickers list them is the author's to say ("List in resource panels", off unless ticked); when they
        // do, the folder is made a provider for each type written, as a panel's "New → file" would.
        s.timeoutMs(60_000).step("write the parts into a folder of their own, not listed", ctx -> {
            List<com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue> issues = new ArrayList<>();
            var written = ModelImport.intoFolder(ModelImport.scan(ctx.get(FILE), ImportSettings.DEFAULT),
                    ImportSelection.ALL, ELSEWHERE, ModelImport.OnConflict.REPLACE, false, issues);
            ctx.log("wrote " + written.size() + " files, issues " + issues);
            ctx.require("something was written", !written.isEmpty());
        }).check("no panel has a tab on that folder", ctx -> providerOn(ClipResource.INSTANCE, ELSEWHERE) == null
                        && providerOn(MaterialResource.INSTANCE, ELSEWHERE) == null
                        && providerOn(MeshResource.INSTANCE, ELSEWHERE) == null)
                .check("and the clip written there resolves by its path all the same", ctx -> AssetLookup.findByRef(
                        ClipResource.INSTANCE, new FilePath(new File(ELSEWHERE, WAVE + ImportedKind.ANIMATION.extension()))
                                .getPathWithType()) != null);
        s.timeoutMs(60_000).step("write them again, listed", ctx -> {
            List<com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue> issues = new ArrayList<>();
            var written = ModelImport.intoFolder(ModelImport.scan(ctx.get(FILE), ImportSettings.DEFAULT),
                    ImportSelection.ALL, ELSEWHERE, ModelImport.OnConflict.REPLACE, true, issues);
            ctx.require("something was written", !written.isEmpty());
        }).check("the clip panel has a tab on that folder", ctx ->
                        providerOn(ClipResource.INSTANCE, ELSEWHERE) != null)
                .check("and the clip written there is one a picker offers", ctx -> {
                    String wave = new FilePath(new File(ELSEWHERE, WAVE + ImportedKind.ANIMATION.extension()))
                            .getPathWithType();
                    return AssetLookup.listRefs(ClipResource.INSTANCE).stream().anyMatch(ref -> ref.getKey().equals(wave));
                })
                .check("as are the material and the mesh", ctx -> providerOn(MaterialResource.INSTANCE, ELSEWHERE) != null
                        && providerOn(MeshResource.INSTANCE, ELSEWHERE) != null);

        // ------------------------------------------------ where a new source's record goes
        //
        // ⚠️ It used to go into the first file provider, custom ones first: once anybody had a folder of their
        // own for source models, every import made from anywhere else landed in it.
        s.step("give the source models a folder of their own, then add the source twice", ctx -> {
            var own = com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders.at(SourceModelResource.INSTANCE, ELSEWHERE);
            SourceModelResource.addToLibrary(ctx.get(SOURCE), BASE + "_library");
            SourceModelResource.addTo(own, ctx.get(SOURCE), BASE + "_panel");
        }).check("the one added from outside a panel is in the library's folder, not that one", ctx -> {
            String name = BASE + "_library" + SourceModelResource.INSTANCE.getFileExtension();
            File library = com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders.library(SourceModelResource.INSTANCE)
                    .resourceLocation;
            return new File(library, name).isFile() && !new File(ELSEWHERE, name).exists();
        }).check("and the one added to that panel is in its folder", ctx ->
                new File(ELSEWHERE, BASE + "_panel" + SourceModelResource.INSTANCE.getFileExtension()).isFile());

        s.teardown("remove everything the scenario wrote", ctx -> cleanUp());
        s.teardown("and the model file", ctx -> {
            File file = ctx.get(FILE);
            if (file != null) {
                FileOps.deleteRecursively(file.getParentFile());
            }
        });
    }

    /** A folder of its own for the separate-assets check, beside {@code global}. */
    private static final File ELSEWHERE = new File(
            com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders.root(), "uitest_import_elsewhere");

    private static <T> void dropProvider(Resource<T> resource, File dir) {
        IResourceProvider<T> provider = providerOn(resource, dir);
        if (provider != null) {
            resource.getResourceInstance().removeCustomProvider(provider);
        }
    }

    /** The type's provider on {@code dir}, or null — asked without making one. */
    @Nullable
    private static <T> IResourceProvider<T> providerOn(Resource<T> resource, File dir) {
        for (var providers : resource.getResourceInstance().getCustomProviders().values()) {
            for (var provider : providers) {
                if (provider instanceof com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider<T> files
                        && sameFile(files.resourceLocation, dir)) {
                    return provider;
                }
            }
        }
        return null;
    }

    /**
     * What the clip and montage previews do with a source: look it up by its path and build it out of
     * its cache. True when that gives a rig from this source's own cache folder.
     */
    private static boolean previewBuilds(TestContext ctx) {
        IResourcePath path = ctx.get(SOURCE_PATH);
        var built = PreviewRig.build(PreviewSubject.source(path.getPathWithType()), "", () -> false);
        if (built == null) {
            ctx.log("the preview built nothing");
            return false;
        }
        try {
            ctx.log("the preview's rig: " + built.skeletonRef());
            return built.skeletonRef().contains(((SourceModel) ctx.get(SOURCE)).uuid());
        } finally {
            built.tree().destroy();
        }
    }

    // ------------------------------------------------------------------ the gestures

    /** Files dropped on a panel from outside the game, as {@code ModularUI.onFilesDrop} delivers them. */
    private static void drop(TestContext ctx, Resource<?> resource, IResourceProvider<?> provider) {
        ResourceProviderContainer<?> panel = EsUiTest.providerContainer(ctx, resource, provider);
        ctx.require("the " + resource.getName() + " panel is on screen", panel != null);
        UIEvent event = UIEvent.create(UIEvents.FILE_DROP);
        event.droppedFiles = List.of((File) ctx.get(FILE));
        event.target = panel;
        event.x = panel.getPositionX() + panel.getSizeWidth() / 2f;
        event.y = panel.getPositionY() + panel.getSizeHeight() / 2f;
        UIEventDispatcher.dispatchEvent(event);
    }

    /**
     * Presses Import. One step for the press and the release: the button acts on the press and the
     * dialog is gone before a separate release step could find it.
     */
    private static void confirm(ScenarioBuilder s) {
        EsUiTest.clickPoint(s, "import", EsUiTest.at("#es_import_confirm"));
    }

    /** Clicks the box of a toggle — a radio option, or a row's check — after scrolling it into view. */
    private static void clickToggle(ScenarioBuilder s, String label, String selector) {
        s.step(label + " :scroll to it", ctx -> EsUiTest.scrollToShow(toggle(ctx, selector)));
        s.frames(2);
        EsUiTest.clickPoint(s, label, ctx -> {
            var bounds = ElementBounds.of(toggle(ctx, selector).toggleButton);
            return new float[]{bounds.centerX(), bounds.centerY()};
        });
    }

    private static Toggle toggle(TestContext ctx, String selector) {
        UIElement element = ctx.el(selector).element();
        return element instanceof BooleanConfigurator row ? row.toggle : (Toggle) element;
    }

    /** Whether a toggle — a radio option, or a row's check — is there and on. */
    private static boolean ticked(TestContext ctx, String selector) {
        return ctx.exists(selector) && toggle(ctx, selector).isOn();
    }

    private static String label(TestContext ctx, String selector) {
        return ctx.el(selector).as(BooleanConfigurator.class).label.getText().getString();
    }

    private static String item(ImportedKind kind, String name) {
        return "#" + ImportSettingsEditor.itemId(kind, name);
    }

    private static void close(TestContext ctx, String selector) {
        ctx.el(selector).as(Dialog.class).close();
    }

    private static ResourceProviderContainer<?> sourcePanel(TestContext ctx) {
        var panel = EsUiTest.providerContainer(ctx, SourceModelResource.INSTANCE,
                EsUiTest.fileProvider(SourceModelResource.INSTANCE));
        ctx.require("the source panel is on screen", panel != null);
        return panel;
    }

    /**
     * Whether a dialog holds what it shows: nothing it contains reaches past its box, wrapped text
     * included, and the box itself is on the screen. {@link EsUiTest#fitsItsWords} only looks at
     * one-line text, and a report is mostly wrapped sentences.
     */
    private static boolean fits(TestContext ctx, String selector) {
        UIElement box = ctx.el(selector).as(Dialog.class).overlay;
        var outer = ElementBounds.of(box);
        List<String> out = new ArrayList<>();
        var left = new ArrayDeque<>(box.getChildren());
        while (!left.isEmpty()) {
            UIElement element = left.pop();
            if (!element.isDisplayed()) {
                continue;
            }
            left.addAll(element.getChildren());
            var at = ElementBounds.of(element);
            if (at.width() > 0 && (at.x() < outer.x() - 0.5f || at.right() > outer.right() + 0.5f)) {
                out.add(EsUiTest.textOf(element) + " " + at);
            }
        }
        float screen = ctx.mc().getWindow().getGuiScaledWidth();
        ctx.log("box " + outer + " on a screen " + screen + " wide; outside it: " + out);
        return out.isEmpty() && outer.x() >= 0 && outer.right() <= screen && EsUiTest.fitsItsWords(ctx, box);
    }

    // ------------------------------------------------------------------ the library

    private static File asset(ImportedKind kind, String name) {
        return new File(ModelImportDialog.defaultFolder(), name + kind.extension());
    }

    private static File texture() {
        return new File(ModelImportDialog.defaultFolder(), TEXTURE + ".png");
    }

    private static Object read(ImportedKind kind, String name) {
        return decode(kind, asset(kind, name));
    }

    private static Object decode(ImportedKind kind, File file) {
        try {
            CompoundTag wrapper = NbtIo.read(file.toPath());
            return kind.decode(wrapper.getCompound("data"));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file, e);
        }
    }

    private static boolean sameFile(File a, File b) {
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Everything a run of this scenario can have written — its files carry the fixture's prefixes.
     *
     * <p>⚠️ Sources first: their records are among the prefixed files, and a source whose record is
     * gone can no longer be found to take its managed copy and its cache with it. A run aborted
     * half way leaves exactly that, so the copies and caches are also swept by name.
     */
    private static void cleanUp() {
        AssetLookup.invalidate();
        // the separate-assets folder, and the tabs its import put on the panels
        for (ImportedKind kind : ImportedKind.values()) {
            dropProvider(kind.resource(), ELSEWHERE);
        }
        dropProvider(SourceModelResource.INSTANCE, ELSEWHERE);
        if (ELSEWHERE.isDirectory()) {
            deleteTree(ELSEWHERE);
        }
        for (var entry : AssetLookup.listEntries(SourceModelResource.INSTANCE)) {
            if (entry.getValue().fileName().startsWith(BASE)) {
                SourceCache.remove(entry.getValue());
                if (entry.getKey() instanceof FilePath path) {
                    path.file.delete();
                }
            }
        }
        File[] copies = SourceCache.sourcesDir().listFiles((dir, name) -> name.startsWith(BASE));
        if (copies != null) {
            for (File file : copies) {
                file.delete();
            }
        }
        File[] caches = SourceCache.cacheDir(BASE).getParentFile().listFiles(File::isDirectory);
        if (caches != null) {
            for (File cache : caches) {
                if (cachedFileName(cache).startsWith(BASE)) {
                    deleteTree(cache);
                }
            }
        }
        File[] leftovers = ModelImportDialog.defaultFolder().listFiles((dir, name) ->
                name.startsWith("EsImport") || name.startsWith("es_import_"));
        if (leftovers != null) {
            for (File file : leftovers) {
                file.delete();
            }
        }
        for (ImportedKind kind : ImportedKind.values()) {
            kind.resource().getResourceInstance().clearCache();
        }
        SourceModelResource.INSTANCE.getResourceInstance().clearCache();
        AssetLookup.invalidate();
    }

    /** The source file a cache folder was built from, as its manifest records it; empty when unreadable. */
    private static String cachedFileName(File cache) {
        try {
            CompoundTag manifest = NbtIo.read(new File(cache, "manifest.nbt").toPath());
            return manifest == null ? "" : manifest.getString("fileName");
        } catch (IOException e) {
            return "";
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }

    // ------------------------------------------------------------------ the fixture

    /**
     * A glTF with no skin: {@code Root > Arm > Hand}, a textured triangle on {@code Hand}, and two
     * clips that turn {@code Arm}.
     */
    static File writeFixture() {
        try {
            ByteBuffer buffer = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN);
            buffer.putFloat(0).putFloat(0).putFloat(0);            // positions @0
            buffer.putFloat(1).putFloat(0).putFloat(0);
            buffer.putFloat(0).putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(0);                        // uvs @36
            buffer.putFloat(1).putFloat(0);
            buffer.putFloat(0).putFloat(1);
            buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);   // indices @60
            buffer.putFloat(0).putFloat(1);                        // times @68
            float sin = (float) Math.sin(Math.PI / 4);
            float cos = (float) Math.cos(Math.PI / 4);
            buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1); // Wave: about Z @76
            buffer.putFloat(0).putFloat(0).putFloat(sin).putFloat(cos);
            buffer.putFloat(0).putFloat(0).putFloat(0).putFloat(1); // Spin: about Y @108
            buffer.putFloat(0).putFloat(sin).putFloat(0).putFloat(cos);

            byte[] png;
            try (NativeImage image = new NativeImage(4, 4, false)) {
                for (int x = 0; x < 4; x++) {
                    for (int y = 0; y < 4; y++) {
                        image.setPixelRGBA(x, y, 0xFFCC6633);
                    }
                }
                png = image.asByteArray();
            }
            String json = """
                    {
                      "asset": {"version": "2.0"},
                      "scene": 0,
                      "scenes": [{"nodes": [0]}],
                      "nodes": [
                        {"name": "Root", "children": [1]},
                        {"name": "Arm", "translation": [0, 1, 0], "children": [2]},
                        {"name": "Hand", "translation": [0.5, 0, 0], "mesh": 0}
                      ],
                      "meshes": [{"name": "$HAND$", "primitives": [{
                        "attributes": {"POSITION": 0, "TEXCOORD_0": 1}, "indices": 2, "material": 0
                      }]}],
                      "materials": [{"name": "$PAINT$",
                        "pbrMetallicRoughness": {"baseColorTexture": {"index": 0}, "metallicFactor": 0}}],
                      "textures": [{"source": 0}],
                      "images": [{"name": "$TEXTURE$", "uri": "data:image/png;base64,$PNG$"}],
                      "animations": [
                        {"name": "$WAVE$", "channels": [{"sampler": 0, "target": {"node": 1, "path": "rotation"}}],
                         "samplers": [{"input": 3, "interpolation": "LINEAR", "output": 4}]},
                        {"name": "$SPIN$", "channels": [{"sampler": 0, "target": {"node": 1, "path": "rotation"}}],
                         "samplers": [{"input": 3, "interpolation": "LINEAR", "output": 5}]}
                      ],
                      "accessors": [
                        {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3", "min": [0, 0, 0], "max": [1, 1, 0]},
                        {"bufferView": 1, "componentType": 5126, "count": 3, "type": "VEC2"},
                        {"bufferView": 2, "componentType": 5123, "count": 3, "type": "SCALAR"},
                        {"bufferView": 3, "componentType": 5126, "count": 2, "type": "SCALAR", "min": [0], "max": [1]},
                        {"bufferView": 4, "componentType": 5126, "count": 2, "type": "VEC4"},
                        {"bufferView": 5, "componentType": 5126, "count": 2, "type": "VEC4"}
                      ],
                      "bufferViews": [
                        {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                        {"buffer": 0, "byteOffset": 36, "byteLength": 24},
                        {"buffer": 0, "byteOffset": 60, "byteLength": 6},
                        {"buffer": 0, "byteOffset": 68, "byteLength": 8},
                        {"buffer": 0, "byteOffset": 76, "byteLength": 32},
                        {"buffer": 0, "byteOffset": 108, "byteLength": 32}
                      ],
                      "buffers": [{"byteLength": 140, "uri": "data:application/octet-stream;base64,$BIN$"}]
                    }
                    """
                    .replace("$HAND$", HAND).replace("$PAINT$", PAINT).replace("$TEXTURE$", TEXTURE)
                    .replace("$WAVE$", WAVE).replace("$SPIN$", SPIN)
                    .replace("$PNG$", Base64.getEncoder().encodeToString(png))
                    .replace("$BIN$", Base64.getEncoder().encodeToString(buffer.array()));
            File dir = Files.createTempDirectory("es_import").toFile();
            dir.deleteOnExit();
            File file = new File(dir, BASE + ".gltf");
            Files.writeString(file.toPath(), json);
            file.deleteOnExit();
            return file;
        } catch (IOException e) {
            throw new IllegalStateException("cannot write the import fixture", e);
        }
    }
}
