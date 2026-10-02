package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.lowdraglib2.client.scene.FBOWorldSceneRenderer;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * <b>A mesh tile's picture, loaded in the background and drawn a few at a time</b> — so opening a panel of seventy
 * meshes shows its tiles at once and fills them in, instead of reading every file before it shows anything.
 *
 * <ul>
 *   <li><b>Nothing until it is drawn.</b> A tile scrolled out of sight is never drawn, so it is never loaded either;
 *       the ones on screen go first.</li>
 *   <li><b>Read on other threads.</b> The file is read and decoded off the render thread, a few at once. Only for
 *       the picture: the mesh is not put in the library, and is dropped once drawn — a panel opened to find one mesh
 *       does not leave seventy decoded in memory. One the library has already decoded is used as it is.</li>
 *   <li><b>Drawn under a budget.</b> Each picture is drawn once into its own small target, and no more than
 *       {@link #FRAME_BUDGET_NANOS} of them a frame; the rest wait for the next.</li>
 * </ul>
 */
public final class MeshThumbnails {

    /** How long a frame may spend drawing new pictures. */
    private static final long FRAME_BUDGET_NANOS = 3_000_000L;
    /** The picture's resolution: a tile is a few dozen pixels, and every one of these is a target of its own. */
    private static final int RESOLUTION = 256;

    private static final ExecutorService READERS = Executors.newFixedThreadPool(
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)), new java.util.concurrent.ThreadFactory() {
                private final AtomicInteger count = new AtomicInteger();

                @Override
                public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "EntityStudio mesh thumbnail " + count.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }
            });

    /** One empty level every picture is drawn in — it holds no blocks, so they cannot get in each other's way. */
    @Nullable
    private static TrackedDummyWorld level;
    private static long spentThisFrame;

    private MeshThumbnails() {
    }

    /** A new frame: the budget starts again. Called before the frame is drawn. */
    public static void onFrame() {
        spentThisFrame = 0L;
    }

    /**
     * The picture for the mesh at {@code path}: {@code decode} turns the file's data into the mesh, {@code frame} points
     * the camera at it, {@code draw} draws it. {@link Thumbnail#release} it with the tile.
     */
    public static Thumbnail of(IResourceProvider<Mesh> provider, IResourcePath path,
                               Function<CompoundTag, Mesh> decode,
                               BiConsumer<FBOWorldSceneRenderer, Mesh> frame, Consumer<Mesh> draw) {
        return new Thumbnail(provider, path, decode, frame, draw);
    }

    public static final class Thumbnail implements IGuiTexture {
        private final IResourceProvider<Mesh> provider;
        private final IResourcePath path;
        private final Function<CompoundTag, Mesh> decode;
        private final BiConsumer<FBOWorldSceneRenderer, Mesh> frame;
        private final Consumer<Mesh> draw;
        @Nullable
        private CompletableFuture<Mesh> loading;
        @Nullable
        private FBOWorldSceneRenderer renderer;
        @Nullable
        private IGuiTexture picture;
        private volatile boolean released;
        private boolean failed;

        private Thumbnail(IResourceProvider<Mesh> provider, IResourcePath path, Function<CompoundTag, Mesh> decode,
                          BiConsumer<FBOWorldSceneRenderer, Mesh> frame, Consumer<Mesh> draw) {
            this.provider = provider;
            this.path = path;
            this.decode = decode;
            this.frame = frame;
            this.draw = draw;
        }

        @Override
        public void draw(GuiGraphics graphics, float mouseX, float mouseY, float x, float y, float width, float height,
                         float partialTicks) {
            if (picture == null && !failed && !released) {
                prepare();
            }
            (picture == null ? Icons.MESH : picture).draw(graphics, mouseX, mouseY, x, y, width, height, partialTicks);
        }

        /** Starts the read the first time it is drawn, and draws the picture once it is in and the frame has room. */
        private void prepare() {
            if (loading == null) {
                loading = start();
            }
            if (!loading.isDone() || spentThisFrame > FRAME_BUDGET_NANOS) {
                return;
            }
            Mesh mesh = loading.getNow(null);
            if (mesh == null) {
                failed = true;
                return;
            }
            long began = System.nanoTime();
            if (level == null) {
                level = new TrackedDummyWorld();
            }
            renderer = new FBOWorldSceneRenderer(level, RESOLUTION, RESOLUTION);
            renderer.setFov(40);
            frame.accept(renderer, mesh);
            renderer.setAfterWorldRender(scene -> draw.accept(mesh));
            // into its target once, now, so it is counted against this frame; from then on the tile only shows it
            renderer.drawScene(0, 0, RESOLUTION, RESOLUTION, 0, 0);
            renderer.setAfterWorldRender(scene -> { });
            picture = renderer.drawAsTexture();
            loading = null;   // the picture is all it is kept for
            spentThisFrame += System.nanoTime() - began;
        }

        /** What the library already decoded, as it is; otherwise the file, read and decoded on another thread. */
        private CompletableFuture<Mesh> start() {
            Mesh loaded = provider.getLoadedResource(path);
            if (loaded != null) {
                return CompletableFuture.completedFuture(loaded);
            }
            if (!(path instanceof FilePath file)) {
                return CompletableFuture.completedFuture(provider.getResource(path));
            }
            String type = provider.getResourceInstance().resource.getName();
            return CompletableFuture.supplyAsync(() -> {
                if (released) {
                    return null;
                }
                try {
                    // the library's own wrapper: {type, data}, the type checked as the provider checks it
                    CompoundTag nbt = NbtIo.read(file.file.toPath());
                    return nbt != null && type.equals(nbt.getString("type")) && nbt.get("data") instanceof CompoundTag data
                            ? decode.apply(data) : null;
                } catch (Exception e) {
                    EntityStudio.LOGGER.warn("could not read the mesh at {} for its tile", path.getPathWithType(), e);
                    return null;
                }
            }, READERS);
        }

        /** Which mesh it pictures. */
        public IResourcePath path() {
            return path;
        }

        /** Whether its picture is drawn — for a test. */
        public boolean isDrawn() {
            return picture != null;
        }

        /** Whether its read has started — for a test: a tile nobody has drawn has not. */
        public boolean isRequested() {
            return loading != null || picture != null || failed;
        }

        /** Gives back the target, with the tile. */
        public void release() {
            released = true;
            if (renderer != null) {
                renderer.releaseResource();
                renderer = null;
            }
            picture = null;
            loading = null;
        }

        @Override
        public IGuiTexture copy() {
            return this;
        }
    }
}
