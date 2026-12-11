package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.lowdraglib2.client.RenderTargetScope;
import com.lowdragmc.lowdraglib2.client.scene.FBOWorldSceneRenderer;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import com.lowdragmc.lowdraglib2.utils.virtuallevel.TrackedDummyWorld;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/**
 * A mesh tile's picture, loaded in the background and drawn a few at a time, so opening a panel of seventy meshes
 * shows its tiles at once and fills them in, instead of reading every file before it shows anything.
 *
 * <ul>
 *   <li>Nothing until it is drawn. A tile scrolled out of sight is never drawn, so never loaded; the ones on screen
 *       go first, and a read still queued for a tile that has scrolled away is skipped.</li>
 *   <li>Read on other threads. A mesh in a file is read and decoded off the render thread, a few at once, and only
 *       for the picture: it is not put in the library and is dropped once drawn, so a panel opened to find one mesh
 *       does not leave seventy decoded in memory. One the library has already decoded is used as it is; one not in a
 *       file is asked of the library.</li>
 *   <li>Drawn under a budget, once. Each picture is drawn within {@link #FRAME_BUDGET_NANOS} a frame, into the one
 *       target every picture is drawn in, and copied out into a small texture of its own, kept by the mesh's file and
 *       its last change: the panel rebuilds every tile when its size or its folder changes, and the new tiles take the
 *       pictures already drawn. The {@link #MAX_PICTURES} last shown are kept — a folder's worth, so scrolling back
 *       or resizing the tiles does not read and draw them all again.</li>
 * </ul>
 *
 * <p>A picture is a texture, not a target of its own, for what letting one go does. A target is let go of by
 * {@code RenderTarget.destroyBuffers}, which binds the window's framebuffer and leaves it bound: done while the panel
 * was being drawn, as the cache let go of its oldest picture to make room, everything drawn after it that frame — the
 * Inspector beside the panel — went to the window's framebuffer instead of the editor's, and was gone while the panel
 * scrolled. Deleting a texture binds nothing.
 */
public final class MeshThumbnails {

    /** How long a frame may spend drawing new pictures. */
    private static final long FRAME_BUDGET_NANOS = 3_000_000L;
    /** A read for a tile not drawn for this long is skipped: it has scrolled away, or its panel has closed. */
    private static final long STALE_NANOS = 500_000_000L;
    /**
     * The picture's side, in pixels: a tile is a few dozen pixels across. Colour only, 64 KB a picture, so the
     * {@link #MAX_PICTURES} kept are 128 MB at most.
     */
    private static final int RESOLUTION = 128;
    /** How many drawn pictures are kept: an imported scene's folder of meshes, 1700 of them, all at once. */
    private static final int MAX_PICTURES = 2048;

    private static final ExecutorService READERS = Executors.newFixedThreadPool(
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)), new ThreadFactory() {
                private final AtomicInteger count = new AtomicInteger();

                @Override
                public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "EntityStudio mesh thumbnail " + count.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }
            });

    /** The pictures drawn, by the mesh's file and its last change; the least recently shown goes first. */
    private static final Map<Key, Picture> PICTURES = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Picture> eldest) {
            if (size() <= MAX_PICTURES) {
                return false;
            }
            eldest.getValue().release();
            return true;
        }
    };

    /** One empty level every picture is drawn in: it holds no blocks, so they cannot get in each other's way. */
    @Nullable
    private static TrackedDummyWorld level;
    /** The target every picture is drawn in before it is copied out. */
    @Nullable
    private static FBOWorldSceneRenderer drawer;
    /** The client level the pictures were drawn while, so a new one (another world, another server) starts over. */
    @Nullable
    private static Object drawnIn;

    private static long spentThisFrame;

    private MeshThumbnails() {}

    /** A new frame: the budget starts again. Called before the frame is drawn. */
    public static void onFrame() {
        spentThisFrame = 0L;
        Object now = Minecraft.getInstance().level;
        if (now != drawnIn) {
            drawnIn = now;
            // the shared level holds the registries of the connection it was made on
            level = null;
            if (drawer != null) {
                FBOWorldSceneRenderer dropped = drawer;
                drawer = null;
                // a target let go of binds the window's framebuffer: put back whatever was bound
                try (var ignored = RenderTargetScope.capture()) {
                    dropped.releaseResource();
                }
            }
            PICTURES.values().forEach(Picture::release);
            PICTURES.clear();
        }
    }

    /**
     * The picture for the mesh at {@code path}: {@code decode} turns the file's data into the mesh, {@code frame} points
     * the camera at it, {@code draw} draws it. {@link Thumbnail#release} it with the tile.
     */
    public static Thumbnail of(
            IResourceProvider<Mesh> provider,
            IResourcePath path,
            Function<CompoundTag, Mesh> decode,
            BiConsumer<FBOWorldSceneRenderer, Mesh> frame,
            Consumer<Mesh> draw) {
        return new Thumbnail(provider, path, decode, frame, draw);
    }

    /** A picture's identity: the mesh's path, and for a file its last change, so an edited mesh is drawn again. */
    private record Key(IResourcePath path, long modified, long length) {
        static Key of(IResourcePath path) {
            return path instanceof FilePath file
                    ? new Key(path, AssetFiles.lastModified(file.file), AssetFiles.length(file.file))
                    : new Key(path, 0L, 0L);
        }
    }

    /** One drawn picture: a texture of its own, copied out of the shared target. */
    private static final class Picture implements IGuiTexture {
        private int texture;

        private Picture(int texture) {
            this.texture = texture;
        }

        private boolean released() {
            return texture == -1;
        }

        private void release() {
            if (texture != -1) {
                TextureUtil.releaseTextureId(texture);
                texture = -1;
            }
        }

        @Override
        public void draw(
                GuiGraphics graphics,
                float mouseX,
                float mouseY,
                float x,
                float y,
                float width,
                float height,
                float partialTicks) {
            if (texture == -1) {
                return;
            }
            var pose = graphics.pose().last().pose();
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, texture);
            // the target's rows run bottom up, as FBOWorldSceneRenderer.drawAsTexture draws its own
            buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0);
            buffer.addVertex(pose, x + width, y, 0).setUv(1, 1);
            buffer.addVertex(pose, x, y, 0).setUv(0, 1);
            buffer.addVertex(pose, x, y + height, 0).setUv(0, 0);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }

        @Override
        public IGuiTexture copy() {
            return this;
        }
    }

    /** A new texture holding what {@code from} has drawn. */
    private static int copyOut(FBOWorldSceneRenderer from) {
        int texture = TextureUtil.generateTextureId();
        TextureUtil.prepareImage(NativeImage.InternalGlFormat.RGBA, texture, 0, RESOLUTION, RESOLUTION);
        // smoothed: a tile shows it smaller or larger than it is
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        try (var ignored = RenderTargetScope.capture()) {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, from.getFbo().frameBufferId);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, RESOLUTION, RESOLUTION);
        }
        return texture;
    }

    /** What a read came to: the mesh, nothing for one that would not read, or skipped for a tile that went away. */
    private record Read(@Nullable Mesh mesh, boolean skipped) {
        static final Read SKIPPED = new Read(null, true);
    }

    public static final class Thumbnail implements IGuiTexture {
        private final IResourceProvider<Mesh> provider;
        private final IResourcePath path;
        private final Function<CompoundTag, Mesh> decode;
        private final BiConsumer<FBOWorldSceneRenderer, Mesh> frame;
        private final Consumer<Mesh> draw;

        /**
         * Looked up the first time the tile is drawn, not when it is made: the panel makes every tile of the folder
         * again whenever the tiles are resized, and two file stats a tile for 1700 tiles was most of what a resize
         * cost.
         */
        @Nullable
        private Key key;

        @Nullable
        private CompletableFuture<Read> loading;

        @Nullable
        private Picture picture;

        private volatile boolean released;
        /** When it was last drawn: what a queued read asks before it reads. */
        private volatile long lastDrawn;

        private boolean failed;

        private Thumbnail(
                IResourceProvider<Mesh> provider,
                IResourcePath path,
                Function<CompoundTag, Mesh> decode,
                BiConsumer<FBOWorldSceneRenderer, Mesh> frame,
                Consumer<Mesh> draw) {
            this.provider = provider;
            this.path = path;
            this.decode = decode;
            this.frame = frame;
            this.draw = draw;
        }

        @Override
        public void draw(
                GuiGraphics graphics,
                float mouseX,
                float mouseY,
                float x,
                float y,
                float width,
                float height,
                float partialTicks) {
            lastDrawn = System.nanoTime();
            if (key == null) {
                key = Key.of(path);
            }
            if (picture != null && picture.released()) {
                picture = null; // let go of by the cache: drawn again when there is room
            }
            if (picture == null && !failed && !released) {
                picture = PICTURES.get(key);
                if (picture == null) {
                    prepare();
                }
            } else if (picture != null) {
                PICTURES.get(key); // shown: the last the cache lets go of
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
            Read read = loading.getNow(Read.SKIPPED);
            loading = null;
            if (read.skipped()) {
                return; // asked again by the next draw
            }
            if (read.mesh() == null) {
                failed = true;
                return;
            }
            long began = System.nanoTime();
            if (level == null) {
                level = new TrackedDummyWorld();
            }
            if (drawer == null) {
                drawer = new FBOWorldSceneRenderer(level, RESOLUTION, RESOLUTION);
            }
            frame.accept(drawer, read.mesh());
            drawer.setAfterWorldRender(scene -> draw.accept(read.mesh()));
            // counted against this frame; from then on the tile only shows the copy
            drawer.drawScene(0, 0, RESOLUTION, RESOLUTION, 0, 0);
            drawer.setAfterWorldRender(scene -> {});
            picture = new Picture(copyOut(drawer));
            PICTURES.put(key, picture);
            spentThisFrame += System.nanoTime() - began;
        }

        /** What the library already decoded, as it is; otherwise the file, read and decoded on another thread. */
        private CompletableFuture<Read> start() {
            Mesh loaded = provider.getLoadedResource(path);
            if (loaded != null) {
                return CompletableFuture.completedFuture(new Read(loaded, false));
            }
            if (!(path instanceof FilePath file)) {
                return CompletableFuture.completedFuture(new Read(provider.getResource(path), false));
            }
            String type = provider.getResourceInstance().resource.getName();
            return CompletableFuture.supplyAsync(
                    () -> {
                        if (gone()) {
                            return Read.SKIPPED;
                        }
                        try {
                            // the library's own wrapper: {type, data}, the type checked as the provider checks it
                            CompoundTag nbt = AssetFile.readNbt(file.file);
                            Mesh mesh = nbt != null
                                            && type.equals(nbt.getString("type"))
                                            && nbt.get("data") instanceof CompoundTag data
                                    ? decode.apply(data)
                                    : null;
                            // scrolled away while it was read: not kept for a draw that may never come
                            return gone() ? Read.SKIPPED : new Read(mesh, false);
                        } catch (Exception e) {
                            EntityStudio.LOGGER.warn(
                                    "could not read the mesh at {} for its tile", path.getPathWithType(), e);
                            return new Read(null, false);
                        }
                    },
                    READERS);
        }

        /** Released with its tile, or not drawn for a while. */
        private boolean gone() {
            return released || System.nanoTime() - lastDrawn > STALE_NANOS;
        }

        /** Which mesh it pictures. */
        public IResourcePath path() {
            return path;
        }

        /** Lets go of the tile's read; the picture stays with the others, for the tile that takes its place. */
        public void release() {
            released = true;
            loading = null;
            picture = null;
        }

        @Override
        public IGuiTexture copy() {
            return this;
        }
    }
}
