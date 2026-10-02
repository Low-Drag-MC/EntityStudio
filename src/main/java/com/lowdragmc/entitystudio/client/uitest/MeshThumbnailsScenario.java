package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshThumbnails;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.joml.Matrix4f;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>A panel of meshes shows its tiles at once and fills them in</b> — {@link MeshThumbnails}.
 *
 * <p>The meshes are written straight to disk and the library rescanned, so it knows them and has read none: what
 * opening the panel reads is then the panel's doing. It used to read every one before it showed anything.
 */
@LDLRegisterClient(name = "es_mesh_thumbnails", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MeshThumbnailsScenario implements UIScenario {

    private static final String PREFIX = "ScenarioThumb";
    /** More than one screen of tiles — at the tile size the scenario pins ({@link #TILE_WIDTH}). */
    private static final int COUNT = 80;
    /**
     * ⚠️ The panel's tile size is the library's own, saved with it, and the scenario's library is a copy of whatever the
     * dev client's was: at 30 wide all eighty fitted in the panel on a 3840×2160 window at gui scale 2 (2026-10-02, two
     * runs out of two), so every one of them was on screen and "only the ones on screen were read" read all eighty.
     * Pinned to the largest for the run, and not saved.
     */
    private static final int TILE_WIDTH = com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer.MAX_UI_WIDTH;
    private static final String PATHS = "es.thumbs.paths";
    private static final String WIDTH_WAS = "es.thumbs.width_was";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "resources")
                .guiScale(2).scenarioTimeoutMs(120_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write meshes the library has not read", ctx -> {
            IResourceProvider<Mesh> provider = provider();
            ctx.require("the project has a writable mesh library", provider != null);
            List<IResourcePath> paths = new ArrayList<>();
            for (int i = 0; i < COUNT; i++) {
                IResourcePath path = provider.createSubPath(PREFIX + i);
                File file = ((FilePath) path).file;
                file.getParentFile().mkdirs();
                CompoundTag root = new CompoundTag();
                root.putString("type", MeshResource.INSTANCE.getName());
                root.put("data", MeshCodec.write(strip(i)));
                try {
                    NbtIo.write(root, file.toPath());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                paths.add(path);
            }
            provider.checkAndUpdateResourceProvider();
            ctx.put(PATHS, paths);
            ctx.require("the library knows them", paths.stream().allMatch(provider::hasResource));
            ctx.require("and has read none", loaded(ctx) == 0);
            ctx.put(WIDTH_WAS, provider.getResourceInstance().getUiWidth());
            provider.getResourceInstance().setUiWidth(TILE_WIDTH, false);
        });
        s.step("show them", ctx -> ctx.require("the mesh panel opened on the project's library",
                EsUiTest.openResourceType(ctx, MeshResource.INSTANCE, provider())));
        s.check("⭐ opening the panel read none of them", ctx -> {
            ctx.log("decoded into the library: " + loaded(ctx));
            return loaded(ctx) == 0;
        });
        s.timeoutMs(20_000).waitUntil("the tiles on screen fill in", ctx -> {
            List<MeshThumbnails.Thumbnail> asked = thumbnails(ctx).stream()
                    .filter(MeshThumbnails.Thumbnail::isRequested).toList();
            return !asked.isEmpty() && asked.stream().allMatch(MeshThumbnails.Thumbnail::isDrawn);
        });
        s.check("only the ones on screen were read", ctx -> {
            List<MeshThumbnails.Thumbnail> all = thumbnails(ctx);
            long asked = all.stream().filter(MeshThumbnails.Thumbnail::isRequested).count();
            ctx.log(all.size() + " tiles, " + asked + " read");
            return all.size() >= COUNT && asked > 0 && asked < all.size();
        });
        s.check("⭐ and none of them went into the library", ctx -> loaded(ctx) == 0);
        s.screenshot("10_thumbnails");

        s.teardown("take the meshes back out", ctx -> {
            IResourceProvider<Mesh> provider = provider();
            if (provider != null && ctx.get(PATHS) instanceof List<?> paths) {
                for (Object path : paths) {
                    provider.removeResource((IResourcePath) path);
                }
            }
            if (provider != null && ctx.get(WIDTH_WAS) instanceof Integer was) {
                provider.getResourceInstance().setUiWidth(was, false);
            }
        });
    }

    private static IResourceProvider<Mesh> provider() {
        return EsUiTest.fileProvider(MeshResource.INSTANCE);
    }

    /** How many of the scenario's meshes the library has decoded. */
    private static int loaded(TestContext ctx) {
        IResourceProvider<Mesh> provider = provider();
        int count = 0;
        if (provider != null && ctx.get(PATHS) instanceof List<?> paths) {
            for (Object path : paths) {
                if (provider.getLoadedResource((IResourcePath) path) != null) {
                    count++;
                }
            }
        }
        return count;
    }

    /** The scenario's tiles' pictures, in the panel. */
    private static List<MeshThumbnails.Thumbnail> thumbnails(TestContext ctx) {
        List<MeshThumbnails.Thumbnail> found = new ArrayList<>();
        var panel = EsUiTest.providerContainer(ctx, MeshResource.INSTANCE, provider());
        if (panel != null) {
            collect(panel, found);
        }
        return found.stream().filter(thumbnail -> thumbnail.path() instanceof FilePath file
                && file.file.getName().startsWith(PREFIX)).toList();
    }

    private static void collect(UIElement element, List<MeshThumbnails.Thumbnail> into) {
        if (element.getStyle().backgroundTexture() instanceof MeshThumbnails.Thumbnail thumbnail) {
            into.add(thumbnail);
        }
        for (UIElement child : element.getChildren()) {
            collect(child, into);
        }
    }

    /** A strip of quads, a few thousand triangles — a different length each, so no two are alike. */
    private static Mesh strip(int seed) {
        int quads = 500 + seed * 10;
        float[] positions = new float[(quads + 1) * 2 * 3];
        float[] normals = new float[positions.length];
        float[] uvs = new float[(quads + 1) * 2 * 2];
        int[] indices = new int[quads * 6];
        for (int q = 0; q <= quads; q++) {
            float x = q / (float) quads;
            float y = (float) Math.sin(x * Math.PI * 4) * 0.2f;
            for (int side = 0; side < 2; side++) {
                int v = q * 2 + side;
                positions[v * 3] = x;
                positions[v * 3 + 1] = y;
                positions[v * 3 + 2] = side;
                normals[v * 3 + 1] = 1f;
                uvs[v * 2] = x;
                uvs[v * 2 + 1] = side;
            }
            if (q < quads) {
                int base = q * 2;
                int at = q * 6;
                indices[at] = base;
                indices[at + 1] = base + 1;
                indices[at + 2] = base + 2;
                indices[at + 3] = base + 1;
                indices[at + 4] = base + 3;
                indices[at + 5] = base + 2;
            }
        }
        return new Mesh(PREFIX + seed, new String[0], new Matrix4f[0],
                new SubMesh[]{new SubMesh(0, positions, normals, uvs, null, null, null, indices)});
    }
}
