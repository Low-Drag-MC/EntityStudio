package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.mesh.MeshViewerView;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewStatsOverlay;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Generate LODs ticked in a source's Inspector gives its mesh coarser levels, and the mesh viewer shows each</b>
 * (doc 99 §2.2): a ball of four thousand triangles in the library has none until its row is ticked, then three. Its
 * viewer draws the level chosen, fewer edges each time, and on Automatic the mesh itself close by and a coarser level
 * from further off.
 */
@LDLRegisterClient(
        name = "es_import_lods",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ImportLodsScenario implements UIScenario {

    private static final String FILE = "es_import_lods.obj";
    private static final String NAME = "es_import_lods";
    private static final String SOURCE = "es.import_lods.source";
    private static final String DISPLAY = "es.import_lods.display";
    private static final String WIRE = "es.import_lods.wire_";
    private static final String PICTURE = "es.import_lods.picture_";
    private static final String SAME = "es.import_lods.same";
    private static final int ACROSS = 64, DOWN = 32;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "import")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the ball and its cache out of the library", ctx -> {
            SourceModel source = ctx.get(SOURCE);
            if (source == null) {
                new File(SourceCache.sourcesDir(), FILE).delete();
                return;
            }
            for (var listed : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                SourceModel held = listed.provider().getResource(listed.path());
                if (held != null && held.uuid().equals(source.uuid())) {
                    listed.provider().removeResource(listed.path());
                }
            }
            SourceCache.remove(source);
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("the viewer's display as it was", ctx -> {
            MeshViewerView.Display was = ctx.get(DISPLAY);
            if (was != null) {
                MeshViewerView.Display.set(was);
            }
        });
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("a ball imported into the library, as a source", ctx -> {
            File dir = SourceCache.sourcesDir();
            try {
                Files.createDirectories(dir.toPath());
                Files.writeString(new File(dir, FILE).toPath(), ball());
            } catch (IOException e) {
                throw new IllegalStateException("could not write the ball into " + dir, e);
            }
            SourceModel source = SourceModel.create(FILE);
            ctx.put(SOURCE, source);
            ctx.log("import issues: " + SourceCache.ensureParsed(source));
            SourceModelResource.addToLibrary(source, NAME);
            AssetLookup.invalidate();
        });
        s.check("its mesh has no coarser levels", ctx -> {
            Mesh mesh = mesh(ctx);
            return mesh != null && mesh.lodCount() == 0 && mesh.triangleCount(0) > 3000;
        });
        s.step("the source chosen in its panel", ctx -> {
            for (var listed : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                SourceModel held = listed.provider().getResource(listed.path());
                if (held != null
                        && held.uuid().equals(ctx.<SourceModel>get(SOURCE).uuid())) {
                    ctx.require(
                            "the panel shows its tab",
                            EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE, listed.provider()));
                    var panel = EsUiTest.providerContainer(ctx, SourceModelResource.INSTANCE, listed.provider());
                    ctx.require("its tab's panel", panel != null);
                    panel.selectResource(listed.path());
                    return;
                }
            }
            ctx.require("the source is listed", false);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "its import settings in the Inspector, Generate LODs off",
                        ctx -> tick(ctx) != null && !tick(ctx).toggle.isOn())
                .settleMs(300)
                .screenshot("01_import_settings");
        s.step("Generate LODs ticked", ctx -> tick(ctx).toggle.setOn(true, true));
        s.timeoutMs(20_000).waitUntil("imported again, its mesh has three coarser levels", ctx -> {
            AssetLookup.invalidate();
            Mesh mesh = mesh(ctx);
            return mesh != null && mesh.lodCount() == 3;
        });
        s.check("each with about half the triangles of the one before", ctx -> {
            Mesh mesh = mesh(ctx);
            boolean halved = true;
            for (int level = 0; level <= 3; level++) {
                ctx.log("level " + level + ": " + mesh.triangleCount(level) + " triangles"
                        + (level == 0 ? "" : ", off by " + mesh.lod(level).error()));
                halved &= level == 0
                        || mesh.triangleCount(level) <= mesh.triangleCount(level - 1) / 2
                                && mesh.triangleCount(level) > mesh.triangleCount(level - 1) / 3;
            }
            return halved;
        });

        s.step("its mesh opened, as a wireframe", ctx -> {
            ctx.put(DISPLAY, MeshViewerView.Display.current());
            MeshViewerView.Display.set(MeshViewerView.Display.WIREFRAME);
            var container = MeshResource.INSTANCE.createResourceProviderContainer(
                    EsUiTest.cacheProvider(MeshResource.INSTANCE));
            container.setEditor(EsUiTest.editor(ctx));
            container.resourceProvider.checkAndUpdateResourceProvider();
            container.editResource(path(ctx));
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "its viewer laid out, with a choice of levels",
                        ctx -> viewer(ctx) != null
                                && viewer(ctx).viewport().sceneEditor.scene.getSizeWidth() > 0
                                && choice(ctx) != null)
                .check(
                        "Automatic at first, and every level to choose",
                        ctx -> choice(ctx).selector.getValue() == MeshViewerView.AUTO
                                && choice(ctx).selector.getCandidates().size() == 5);
        s.settleMs(800).screenshot("02_viewer");
        for (int level : new int[] {MeshViewerView.AUTO, 0, 1, 2, 3}) {
            choose(s, level);
            s.step("its edges counted", ctx -> ctx.put(WIRE + level, wirePixels(ctx)));
        }
        s.screenshot("03_coarsest");
        s.check("fewer edges at each; on Automatic, this close, the mesh itself", ctx -> {
            int auto = ctx.get(WIRE + MeshViewerView.AUTO);
            int[] wire = {ctx.get(WIRE + 0), ctx.get(WIRE + 1), ctx.get(WIRE + 2), ctx.get(WIRE + 3)};
            ctx.log("pixels of edges: automatic " + auto + ", by level " + wire[0] + ", " + wire[1] + ", " + wire[2]
                    + ", " + wire[3]);
            return auto == wire[0] && wire[0] > wire[1] && wire[1] > wire[2] && wire[2] > wire[3] && wire[3] > 0;
        });

        s.step("from further off", ctx -> {
            var scene = viewer(ctx).viewport().sceneEditor.scene;
            scene.setZoom(scene.getZoom() * 10f);
        });
        isCoarserOnAutomatic(s, MeshViewerView.Display.WIREFRAME);
        isCoarserOnAutomatic(s, MeshViewerView.Display.SHADED);
        choose(s, MeshViewerView.AUTO);
        s.check("the statistics count the triangles of the level drawn", ctx -> {
            String line = EsUiTest.descendantsOfType(viewer(ctx), PreviewStatsOverlay.class)
                    .getFirst()
                    .lines()
                    .get(1);
            ctx.log("statistics: " + line);
            return line.startsWith(mesh(ctx).triangleCount(ctx.<Integer>get(SAME)) + " tris");
        });
        s.screenshot("04_automatic_further_off");
    }

    private static void isCoarserOnAutomatic(ScenarioBuilder s, MeshViewerView.Display display) {
        s.step(display + " shown", ctx -> MeshViewerView.Display.set(display)).settleMs(400);
        for (int level : new int[] {MeshViewerView.AUTO, 0, 1, 2, 3}) {
            choose(s, level);
            s.step("photographed", ctx -> ctx.put(PICTURE + level, picture(ctx)));
        }
        s.check("on Automatic it is one of the coarser levels, " + display, ctx -> {
            StringBuilder said = new StringBuilder("pixels another than on Automatic, by level:");
            int[] auto = ctx.get(PICTURE + MeshViewerView.AUTO);
            int same = -1;
            int alike = 0;
            for (int level = 0; level <= 3; level++) {
                int moved = EsUiTest.pixelsDiffering(auto, ctx.get(PICTURE + level), 4);
                said.append(' ').append(moved);
                if (moved == 0) {
                    same = level;
                    alike++;
                }
            }
            ctx.log(said.toString());
            ctx.put(SAME, same);
            return same > 0 && alike == 1;
        });
    }

    /** The middle of the viewport, where the ball is: the figures in its corner change on their own. */
    private static int[] picture(TestContext ctx) {
        ElementBounds all = ElementBounds.of(viewer(ctx).viewport().sceneEditor.scene);
        return EsUiTest.pixelSnapshot(new ElementBounds(
                all.x() + all.width() / 3,
                all.y() + all.height() / 3,
                all.width() / 3,
                all.height() / 3,
                all.center(),
                all.corners()));
    }

    private static void choose(ScenarioBuilder s, int level) {
        s.step(
                level == MeshViewerView.AUTO ? "Automatic chosen" : "LOD " + level + " chosen",
                ctx -> choice(ctx).selector.setSelected(level, true));
        s.settleMs(250);
    }

    @Nullable
    private static BooleanConfigurator tick(TestContext ctx) {
        for (UIElement row :
                EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).inspectorView, "es_import_generate_lods")) {
            if (row instanceof BooleanConfigurator tick) {
                return tick;
            }
        }
        return null;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<Integer> choice(TestContext ctx) {
        for (UIElement row : EsUiTest.descendantsWithIdPrefix(viewer(ctx), MeshViewerView.LEVEL_ID)) {
            if (row instanceof SelectorConfigurator<?> choice) {
                return (SelectorConfigurator<Integer>) choice;
            }
        }
        return null;
    }

    private static IResourcePath path(TestContext ctx) {
        File[] files = SourceCache.cached(
                SourceCache.cacheDir(ctx.<SourceModel>get(SOURCE)),
                ImportedKind.MESH.folder,
                ImportedKind.MESH.extension());
        ctx.require("its cache has the one mesh", files.length == 1);
        return new FilePath(files[0]);
    }

    @Nullable
    private static Mesh mesh(TestContext ctx) {
        return AssetLookup.findByRef(MeshResource.INSTANCE, path(ctx).getPathWithType());
    }

    @Nullable
    private static MeshViewerView viewer(TestContext ctx) {
        return MeshViewerView.opened(path(ctx));
    }

    private static int wirePixels(TestContext ctx) {
        return EsUiTest.countPixels(viewer(ctx).viewport().sceneEditor.scene, MeshViewerView.WIRE_COLOR, 24);
    }

    /** A ball of radius one with bumps on it. */
    private static String ball() {
        StringBuilder obj = new StringBuilder("o Ball\n");
        for (int y = 0; y <= DOWN; y++) {
            for (int x = 0; x <= ACROSS; x++) {
                double around = x % ACROSS * Math.PI * 2 / ACROSS, down = y * Math.PI / DOWN;
                double ring = y == 0 || y == DOWN ? 0 : Math.sin(down);
                double nx = ring * Math.cos(around), ny = Math.cos(down), nz = ring * Math.sin(around);
                double out = 1 + 0.06 * ring * Math.sin(around * 5) * Math.sin(down * 4);
                obj.append(String.format(Locale.ROOT, "v %.5f %.5f %.5f\n", nx * out, 1 + ny * out, nz * out));
                obj.append(String.format(Locale.ROOT, "vt %.5f %.5f\n", (double) x / ACROSS, (double) y / DOWN));
                obj.append(String.format(Locale.ROOT, "vn %.5f %.5f %.5f\n", nx, ny, nz));
            }
        }
        for (int y = 0; y < DOWN; y++) {
            for (int x = 0; x < ACROSS; x++) {
                int a = y * (ACROSS + 1) + x + 1, b = a + 1, c = a + ACROSS + 1, d = c + 1;
                obj.append(String.format("f %1$d/%1$d/%1$d %2$d/%2$d/%2$d %3$d/%3$d/%3$d\n", a, b, c));
                obj.append(String.format("f %1$d/%1$d/%1$d %2$d/%2$d/%2$d %3$d/%3$d/%3$d\n", b, d, c));
            }
        }
        return obj.toString();
    }
}
