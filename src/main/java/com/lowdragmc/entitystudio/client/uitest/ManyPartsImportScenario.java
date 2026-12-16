package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A scene of many parts goes through the whole import, its files written and read several at a time</b> (doc 45
 * §10): forty parts sharing one material, converted into the cache a file a part and every file read back; built into
 * a part each, every mesh found and every part on the one material of this scene's cache; combined into one mesh and
 * apart again, what the other wrote deleted each time; a part's file whole with no mesh in it, left out with the
 * source's stamp kept; one part's file broken on disk and another's end zero-filled, built all the same, those parts
 * alone missing their mesh, and the source imported again by the library's next check.
 * That the meshes are read several at a time and the material looked up once is not what this looks at: the same parts
 * come out either way.
 */
@LDLRegisterClient(
        name = "es_many_parts_import",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ManyPartsImportScenario implements UIScenario {

    private static final String FILE = "es_many_parts.gltf";
    private static final String SOURCE = "es.many_parts.source";

    /** Past what {@code CacheFileWork} runs in turn, so the files are written, read and deleted several at once. */
    private static final int PARTS = 40;

    private static final int BROKEN = 7;
    private static final int ZEROED = 23;
    private static final int UNDECODABLE = 31;
    private static final String NAME = "es_many_parts";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "import").scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the scene and its cache out of the library", ctx -> {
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
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600).step("a scene of forty parts dropped into the source library", ctx -> {
            File dir = SourceCache.sourcesDir();
            try {
                Files.createDirectories(dir.toPath());
                Files.writeString(new File(dir, FILE).toPath(), gltf(PARTS));
            } catch (IOException e) {
                throw new IllegalStateException("could not write the scene into " + dir, e);
            }
            SourceModel source = SourceModel.create(FILE);
            ctx.put(SOURCE, source);
            parse(ctx, source);
        });
        s.check(
                "a mesh file a part, every one read back, and the manifest",
                ctx -> meshesReadBack(ctx) == PARTS
                        && new File(SourceCache.cacheDir(source(ctx)), "manifest.nbt").isFile());
        s.check("built into a part each, every mesh found, all on the one material", ctx -> built(ctx, PARTS, PARTS));

        s.step("Combine Static Meshes on", ctx -> parse(ctx, combined(ctx, true)));
        s.check("one mesh file, the forty before it deleted", ctx -> meshesReadBack(ctx) == 1);
        s.check("built into one part", ctx -> built(ctx, 1, 1));
        s.step("and off again", ctx -> parse(ctx, combined(ctx, false)));
        s.check("a mesh file a part again, the combined one deleted", ctx -> meshesReadBack(ctx) == PARTS);

        s.step("one part's mesh file whole, but with no mesh in it", ctx -> {
            File whole = meshFiles(ctx)[UNDECODABLE];
            CompoundTag wrapper = new CompoundTag();
            wrapper.putString("type", ImportedKind.MESH.resource().getName());
            wrapper.put("data", new CompoundTag());
            try {
                NbtFiles.writeUnsynced(wrapper, whole.toPath());
            } catch (IOException e) {
                throw new IllegalStateException("could not write " + whole, e);
            }
            whole.setLastModified(System.currentTimeMillis() + 5_000);
            AssetLookup.invalidate();
        });
        s.check("that part alone without its mesh", ctx -> built(ctx, PARTS, PARTS - 1));
        s.check("the stamp kept: imported again, it would not decode either", ManyPartsImportScenario::stamped);
        s.step("one part's mesh file broken on disk, another's end zero-filled as a crash can leave it", ctx -> {
            File[] meshes = meshFiles(ctx);
            File broken = meshes[BROKEN];
            File zeroed = meshes[ZEROED];
            try {
                Files.write(broken.toPath(), new byte[] {1, 2, 3, 4});
                byte[] bytes = Files.readAllBytes(zeroed.toPath());
                Arrays.fill(bytes, bytes.length / 2, bytes.length, (byte) 0);
                Files.write(zeroed.toPath(), bytes);
            } catch (IOException e) {
                throw new IllegalStateException("could not break " + broken + " and " + zeroed, e);
            }
            // a scan in the same millisecond as the import would take them for the files it already read
            broken.setLastModified(System.currentTimeMillis() + 5_000);
            zeroed.setLastModified(System.currentTimeMillis() + 5_000);
            AssetLookup.invalidate();
            ctx.log("broken: " + broken.getName() + ", zero-filled: " + zeroed.getName());
        });
        s.check(
                "built all the same: those three parts alone without their mesh, read ahead with the rest",
                ctx -> built(ctx, PARTS, PARTS - 3));
        // without its stamp the library's check on opening the editor takes the source for changed too
        s.check("the manifest's stamp taken off: the source's hash and its file's length", ctx -> {
            CompoundTag manifest = manifest(ctx);
            return manifest != null && !manifest.contains("sourceHash") && !manifest.contains("fileLength");
        });
        s.step("in the library, and the library checked as opening the editor does", ctx -> {
            SourceModelResource.addToLibrary(source(ctx), NAME);
            AssetLookup.invalidate();
            ctx.log(SourceCache.checkAll() + " source(s) checked");
        });
        s.check(
                "imported again: every file reads back, the stamp is on again",
                ctx -> meshesReadBack(ctx) == PARTS && stamped(ctx));
        s.check("built with every mesh again", ctx -> built(ctx, PARTS, PARTS));
    }

    private static boolean stamped(TestContext ctx) {
        CompoundTag manifest = manifest(ctx);
        return manifest != null && manifest.contains("sourceHash") && manifest.contains("fileLength");
    }

    @Nullable
    private static CompoundTag manifest(TestContext ctx) {
        try {
            return NbtFiles.read(new File(SourceCache.cacheDir(source(ctx)), "manifest.nbt").toPath());
        } catch (IOException e) {
            ctx.log("no manifest: " + e);
            return null;
        }
    }

    private static SourceModel source(TestContext ctx) {
        SourceModel source = ctx.get(SOURCE);
        ctx.require("the scene is in the library", source != null);
        return source;
    }

    private static SourceModel combined(TestContext ctx, boolean on) {
        SourceModel source = source(ctx);
        SourceModel changed = source.withSettings(source.settings().withStaticMeshesCombined(on));
        ctx.put(SOURCE, changed);
        return changed;
    }

    private static void parse(TestContext ctx, SourceModel source) {
        List<ImportIssue> issues = SourceCache.ensureParsed(source);
        ctx.log("import issues: " + issues);
        ctx.require(
                "imported without an error",
                issues.stream().noneMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR));
    }

    private static File[] meshFiles(TestContext ctx) {
        return SourceCache.cached(
                SourceCache.cacheDir(source(ctx)), ImportedKind.MESH.folder, ImportedKind.MESH.extension());
    }

    /** The mesh files in the cache, when every one reads back as a mesh; -1 otherwise. */
    private static int meshesReadBack(TestContext ctx) {
        File[] files = meshFiles(ctx);
        int read = 0;
        for (File file : files) {
            try {
                CompoundTag wrapper = NbtFiles.readWhole(file.toPath());
                if (wrapper != null && ImportedKind.MESH.decode(wrapper.getCompound("data")) instanceof Mesh) {
                    read++;
                }
            } catch (IOException e) {
                ctx.log("unreadable " + file.getName() + ": " + e);
            }
        }
        ctx.log(files.length + " mesh file(s), " + read + " read back");
        return read == files.length ? read : -1;
    }

    /**
     * Builds the scene as dropping it does: {@code parts} renderers, {@code found} of them with their mesh, every one
     * found on the same material of this scene's cache.
     */
    private static boolean built(TestContext ctx, int parts, int found) {
        SourceModel source = source(ctx);
        ESObject model = PrefabBuilder.instantiate(new ESObject("probe"), source);
        ctx.require("the builder made a tree", model != null);
        List<MeshRendererBase> renderers = model.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
        int resolved = 0;
        Set<String> materials = new HashSet<>();
        for (MeshRendererBase renderer : renderers) {
            if (AssetLookup.findKnown(MeshResource.INSTANCE, renderer.meshName()) != null) {
                resolved++;
                materials.addAll(List.of(renderer.materials()));
            }
        }
        ctx.log(renderers.size() + " renderer(s), " + resolved + " with their mesh; materials " + materials);
        return renderers.size() == parts
                && resolved == found
                && materials.size() == 1
                && materials.iterator().next().contains(source.uuid());
    }

    /** {@code parts} nodes in a row, each with a mesh of its own, every mesh the same triangle on one material. */
    static String gltf(int parts) {
        ByteBuffer buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        StringBuilder roots = new StringBuilder();
        StringBuilder nodes = new StringBuilder();
        StringBuilder meshes = new StringBuilder();
        for (int i = 0; i < parts; i++) {
            String name = String.format(Locale.ROOT, "Part_%02d", i);
            String comma = i == 0 ? "" : ",";
            roots.append(comma).append(i);
            nodes.append(comma)
                    .append("{\"name\": \"")
                    .append(name)
                    .append("\", \"mesh\": ")
                    .append(i)
                    .append(", \"translation\": [")
                    .append(i * 2)
                    .append(", 0, 0]}");
            meshes.append(comma)
                    .append("{\"name\": \"")
                    .append(name)
                    .append(
                            "\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 1, \"material\": 0}]}");
        }
        return """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [%s]}],
                  "nodes": [%s],
                  "meshes": [%s],
                  "materials": [{"name": "Stone"}],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5123, "count": 3, "type": "SCALAR"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 6}
                  ],
                  "buffers": [{"byteLength": 44, "uri": "data:application/octet-stream;base64,%s"}]
                }
                """
                .formatted(roots, nodes, meshes, Base64.getEncoder().encodeToString(buffer.array()));
    }
}
