package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.lowdraglib2.client.RenderTargetScope;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.OffscreenSurface;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.ClientHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11C;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The live half of {@link WorldUIComponent}: one {@link ModularUI} and one off-screen target per
 * component instance, redrawn once a frame and sampled as a texture by {@link WorldUIDrawer}.
 *
 * <h2>Why the state is here and not on the component</h2>
 *
 * <p>Because {@code ArchitectureGuardTest} forbids {@code runtime} from naming
 * {@code net.minecraft.client} or {@code blaze3d} — a dedicated server loads every component class
 * — and because this is the arrangement {@code PhotonFxPlayerComponent} already uses for live
 * effects. Keyed by <b>instance</b>, so two entities from one prefab get two interfaces, which is
 * the whole point: they show different numbers.
 *
 * <h2>Why the redraw is a frame hook rather than part of the draw</h2>
 *
 * <p>⚠️ Rendering a UI means binding another framebuffer. Doing that <b>inside</b> the level pass
 * would also mean drawing through {@code renderBuffers().bufferSource()} while the world has
 * geometry batched in it — {@code GuiGraphics.flush()} would empty that batch into our little
 * off-screen target. Running before the level pass, exactly where {@code ModularUIWindow} runs,
 * avoids the question instead of answering it carefully.
 *
 * <p>The cost is that a UI is a frame late the first time it is seen: the drawer discovers the
 * component, and the redraw happens at the top of the next frame. One blank frame on spawn is not
 * worth a framebuffer switch in the middle of the world.
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIs {

    /**
     * ⚠️ Identity, not equality. {@code ESComponent} does not override {@code equals}, so this is
     * what it would do anyway — stating it makes sure it stays that way if one ever does, because
     * two components that compared equal would share one interface and one of them would show the
     * other's numbers.
     */
    private static final Map<WorldUIComponent, Live> LIVE = new IdentityHashMap<>();

    /** Frames a UI may go unseen before it is torn down. A few, so turning round is not a rebuild. */
    private static final int UNSEEN_FRAMES_BEFORE_RELEASE = 20;

    private static int frame;
    private static int nextTextureId;

    private WorldUIs() {
    }

    /**
     * The live UI for a component, creating it if this is the first sight of one.
     *
     * <p>Returns null until it has been drawn at least once — see the class note on the first frame.
     */
    @Nullable
    static Live seen(WorldUIComponent component) {
        Live live = LIVE.get(component);
        if (live == null) {
            live = new Live(component);
            LIVE.put(component, live);
        }
        live.lastSeenFrame = frame;
        return live.ready ? live : null;
    }

    /**
     * Rebuilds every live UI that is due, and releases the ones nobody is looking at.
     *
     * <p>Called once per frame, before the level is drawn.
     */
    public static void renderFrame(float partialTick) {
        frame++;
        if (LIVE.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<WorldUIComponent, Live>> it = LIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<WorldUIComponent, Live> entry = it.next();
            WorldUIComponent component = entry.getKey();
            Live live = entry.getValue();
            // Gone, switched off, or nobody has drawn it in a while. ⚠️ The active check is what
            // frees the framebuffer when an entity dies: the component is told it stopped
            // (onDisable is pushed down the subtree) but it cannot tell us, because it may not
            // name a client type.
            if (component.owner() == null || !component.isActive()
                    || frame - live.lastSeenFrame > UNSEEN_FRAMES_BEFORE_RELEASE) {
                live.release();
                it.remove();
                continue;
            }
            live.redrawIfDue(partialTick);
        }
    }

    /** Drops everything — a level change, a resource reload, leaving the world. */
    public static void releaseAll() {
        for (Live live : LIVE.values()) {
            live.release();
        }
        LIVE.clear();
    }

    /** How many interfaces are alive. For tests and for the profiler overlay. */
    public static int liveCount() {
        return LIVE.size();
    }

    /**
     * One component's interface: the template it was built from, the UI, and the target it lands in.
     */
    static final class Live {

        private final WorldUIComponent component;

        /**
         * What the interface was built from — a {@link UITemplate} or a
         * {@link WorldUIProviders.Factory}. Compared by identity to decide on a rebuild, so this is
         * {@code Object} rather than two fields that could both be set.
         */
        @Nullable
        private Object builtFrom;
        @Nullable
        private ModularUI modularUI;
        @Nullable
        private OffscreenSurface surface;
        @Nullable
        private ResourceLocation textureName;
        @Nullable
        private BorrowedTexture texture;

        /** The canvas the component asked for, in gui units — what a rebuild is decided against. */
        private int requestedWidth;
        private int requestedHeight;
        /**
         * The canvas the interface actually got, in gui units.
         *
         * <p>Differs from {@link #requestedWidth} only under {@code drawAtDesiredSize}, and the
         * quad is sized from <b>this</b> — see {@link #canvasWidth()}.
         */
        private int canvasWidth;
        private int canvasHeight;
        private double builtAtGuiScale = -1;
        private long lastRedrawNanos;
        private int lastSeenFrame;
        /** The value of {@code component.redrawRequests()} at the last draw — see {@link #shouldRedraw}. */
        private int drawnRequests;
        private boolean ready;

        Live(WorldUIComponent component) {
            this.component = component;
        }

        /** The name the quad samples. Only valid once {@link #ready}. */
        @Nullable
        ResourceLocation textureName() {
            return textureName;
        }

        /**
         * The canvas the quad covers, in gui units.
         *
         * <p>⚠️ <b>Not {@code component.drawWidth()}</b>: under {@code drawAtDesiredSize} the
         * interface measured itself and got a different one, and a quad cut to the authored size
         * would show a slice of it.
         */
        int canvasWidth() {
            return canvasWidth;
        }

        int canvasHeight() {
            return canvasHeight;
        }

        private void redrawIfDue(float partialTick) {
            // Code first, library second — WorldUIProviders' own rule, and BuiltInPrefabs' before
            // it: an id the code relies on is not something a file should be able to take over.
            String ref = component.template().ref();
            WorldUIProviders.Factory factory = WorldUIProviders.find(ref);
            Object source = factory != null ? factory : PrefabAssets.client().uiTemplate(ref);
            if (source == null) {
                // The asset is gone or this machine has no library. Drop what we had rather than
                // keep drawing a stale picture of it.
                release();
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            double guiScale = minecraft.getWindow().getGuiScale();
            int wantWidth = Math.max(1, Math.round((float) (component.drawWidth() * guiScale)));
            int wantHeight = Math.max(1, Math.round((float) (component.drawHeight() * guiScale)));

            // ⚠️ Identity, not equality — see PrefabAssets.Resolver#uiTemplate. A resolver that
            // handed back a fresh copy each call would land here every frame and rebuild the whole
            // interface, losing every bit of state an element holds.
            boolean rebuild = modularUI == null || builtFrom != source
                    || requestedWidth != component.drawWidth()
                    || requestedHeight != component.drawHeight()
                    || builtAtGuiScale != guiScale;
            if (rebuild) {
                rebuild(source, wantWidth, wantHeight, guiScale);
            }
            if (modularUI == null || surface == null) {
                return;
            }

            if (!shouldRedraw()) {
                return;
            }
            lastRedrawNanos = System.nanoTime();
            drawnRequests = component.redrawRequests();
            // ⚠️ No tick() here. setTickWhileRending(true) already advances the UI once per
            // client tick from inside its own render, guarded on the tick counter changing
            // (ModularUI.renderFrame). Ticking it here as well ran every data source and every
            // UI animation an extra time per FRAME — so at 120fps a UI counted six ticks a tick.
            // ModularHudLayer sets the same flag and does exactly nothing else, for this reason.
            draw(minecraft, partialTick, guiScale);
            ready = true;
        }

        private void rebuild(Object source, int width, int height, double guiScale) {
            releaseUI();
            this.builtFrom = source;
            this.requestedWidth = component.drawWidth();
            this.requestedHeight = component.drawHeight();
            this.builtAtGuiScale = guiScale;
            this.ready = false;

            // Where the tree comes from is the one thing that differs between a library asset and
            // an interface built in code; everything after this line is identical.
            UI ui = source instanceof WorldUIProviders.Factory factory
                    ? factory.create(component)
                    : ((UITemplate) source).createUI();
            if (ui == null) {
                this.builtFrom = null;
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            // ⚠️ The window handle and screen size are the game's own: they are what LDLib2 uses to
            // answer cursor and key queries, and a world UI takes no input, so lying about them
            // would only make a future interaction pass wrong in a hard-to-see way.
            this.surface = new OffscreenSurface(minecraft.getWindow().getWindow(), width, height,
                    minecraft.getWindow().getScreenWidth(), minecraft.getWindow().getScreenHeight());
            this.modularUI = ModularUI.of(ui, minecraft.player);
            this.modularUI.setTickWhileRending(true);
            this.modularUI.init(surface.guiScaledWidth(), surface.guiScaledHeight());
            this.canvasWidth = surface.guiScaledWidth();
            this.canvasHeight = surface.guiScaledHeight();
            resizeToDesired(ui, guiScale);

            this.textureName = ResourceLocation.fromNamespaceAndPath(
                    EntityStudio.MODID, "world_ui/" + (nextTextureId++));
            this.texture = new BorrowedTexture();
            minecraft.getTextureManager().register(textureName, texture);
        }

        /**
         * Renders the interface into its own target.
         *
         * <p><b>{@code ModularUIWindow.renderFrame}, transcribed.</b> Every line of the state setup
         * is load-bearing there and none of it is different here — the only thing a world UI changes
         * is where the picture ends up afterwards.
         */
        private void draw(Minecraft minecraft, float partialTick, double guiScale) {
            OffscreenSurface currentSurface = surface;
            ModularUI ui = modularUI;
            if (currentSurface == null || ui == null) {
                return;
            }
            var target = currentSurface.target();
            var modelView = RenderSystem.getModelViewStack();
            RenderSystem.backupProjectionMatrix();
            // ⚠️ Restore whatever was bound, never the main target — RenderTargetScope's own
            // javadoc: those are only the same thing while the game window is the only place a
            // frame can land, and an editor in its own OS window already breaks that.
            try (var ignoredTarget = RenderTargetScope.capture();
                 var ignoredActive = ModularUI.scopedActive(ui)) {
                target.bindWrite(true);
                // ⚠️ Transparent by default, unlike ModularUIWindow's opaque black: this one is
                // composited onto the world, so the parts the interface did not draw have to
                // disappear rather than become a black rectangle floating over a mob's head.
                int background = component.backgroundColor();
                RenderSystem.clearColor(((background >> 16) & 0xFF) / 255f,
                        ((background >> 8) & 0xFF) / 255f,
                        (background & 0xFF) / 255f,
                        ((background >>> 24) & 0xFF) / 255f);
                RenderSystem.clear(GL11C.GL_COLOR_BUFFER_BIT | GL11C.GL_DEPTH_BUFFER_BIT,
                        Minecraft.ON_OSX);
                RenderSystem.viewport(0, 0, target.width, target.height);

                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();

                float farPlane = ClientHooks.getGuiFarPlane();
                Matrix4f projection = new Matrix4f().setOrtho(0f,
                        (float) (target.width / guiScale),
                        (float) (target.height / guiScale),
                        0f, 1000f, farPlane);
                RenderSystem.setProjectionMatrix(projection, VertexSorting.ORTHOGRAPHIC_Z);
                modelView.pushMatrix();
                modelView.translation(0f, 0f, 10000f - farPlane);
                RenderSystem.applyModelViewMatrix();
                Lighting.setupFor3DItems();

                GuiGraphics graphics = new GuiGraphics(minecraft,
                        minecraft.renderBuffers().bufferSource());
                // No mouse: a world UI is not hit-tested yet, and Integer.MAX_VALUE is how
                // ModularHudLayer says "the pointer is nowhere near this".
                ui.getWidget().render(graphics, Integer.MAX_VALUE, Integer.MAX_VALUE, partialTick,
                        currentSurface);
                graphics.flush();

                modelView.popMatrix();
                RenderSystem.applyModelViewMatrix();
            } finally {
                RenderSystem.restoreProjectionMatrix();
            }
            if (texture != null) {
                texture.point(currentSurface.colorTextureId());
            }
        }

        /**
         * Whether this frame is one the interface should be laid out and drawn again on.
         *
         * <p>The first pass is never gated — an interface nobody has drawn yet has no picture to
         * keep showing, and every switch below is about <i>not redrawing</i> rather than about not
         * existing.
         */
        private boolean shouldRedraw() {
            if (!ready) {
                return true;
            }
            // An explicit ask wins over every rate limit: that is what asking is for.
            if (component.redrawRequests() != drawnRequests) {
                return true;
            }
            if (component.manuallyRedraw() || component.tickMode() == WorldUITickMode.DISABLED) {
                return false;
            }
            // ⚠️ AUTOMATIC asks "did the level pass reach me", which already accounts for the
            // frustum, for maxDrawDistance and for the entity being tracked at all — the drawer
            // only registers a sighting once it has decided to draw.
            if (component.tickMode() == WorldUITickMode.AUTOMATIC && frame - lastSeenFrame > 1) {
                return false;
            }
            float interval = component.redrawInterval();
            return interval <= 0f
                    || System.nanoTime() - lastRedrawNanos >= (long) (interval * 1_000_000_000L);
        }

        /**
         * Shrinks the canvas to what the interface actually measured — Unreal's
         * {@code bDrawAtDesiredSize}.
         *
         * <p>The authored {@code drawSize} is still used first, because a flex layout needs a box to
         * lay out <i>inside</i>; this reads what came out of that pass and, if the root sized itself
         * to something smaller, builds the real target at that instead. A name plate whose width is
         * the name's width is the case it exists for.
         *
         * <p>⚠️ <b>Exactly one extra pass, never a loop.</b> Re-measuring after the resize and going
         * round again would oscillate forever on any content whose height depends on its width —
         * wrapped text, most obviously. Unreal draws the same line: {@code CurrentDrawSize} is
         * computed once when the widget is built, not converged on.
         */
        private void resizeToDesired(UI ui, double guiScale) {
            if (!component.drawAtDesiredSize() || modularUI == null || surface == null) {
                return;
            }
            int measuredWidth = Math.max(1, Mth.ceil(ui.rootElement.getSizeWidth()));
            int measuredHeight = Math.max(1, Mth.ceil(ui.rootElement.getSizeHeight()));
            if (measuredWidth == canvasWidth && measuredHeight == canvasHeight) {
                return;
            }
            surface.resize(Math.max(1, Math.round((float) (measuredWidth * guiScale))),
                    Math.max(1, Math.round((float) (measuredHeight * guiScale))),
                    Minecraft.getInstance().getWindow().getScreenWidth(),
                    Minecraft.getInstance().getWindow().getScreenHeight());
            modularUI.init(surface.guiScaledWidth(), surface.guiScaledHeight());
            this.canvasWidth = surface.guiScaledWidth();
            this.canvasHeight = surface.guiScaledHeight();
        }

        private void releaseUI() {
            if (modularUI != null) {
                modularUI.onRemoved();
                modularUI = null;
            }
            if (textureName != null) {
                Minecraft.getInstance().getTextureManager().release(textureName);
                textureName = null;
            }
            texture = null;
            if (surface != null) {
                surface.destroy();
                surface = null;
            }
            builtFrom = null;
            ready = false;
        }

        void release() {
            releaseUI();
        }
    }

    /**
     * A texture that <b>points at a framebuffer's colour attachment it does not own</b>.
     *
     * <p>This exists so a world UI can be drawn through an ordinary {@code RenderType} — batched
     * with everything else, sorted with everything else, and patched by a shader pack like
     * everything else — rather than through a hand-rolled GL draw. Minecraft's render types name
     * their texture by {@link ResourceLocation}, so something has to answer that name with our id.
     *
     * <p>⚠️ {@link #releaseId()} is deliberately a no-op. {@code TextureManager.release} calls it,
     * and the id belongs to the {@link OffscreenSurface}: letting the default run would delete a
     * live framebuffer attachment out from under its owner.
     */
    private static final class BorrowedTexture extends AbstractTexture {

        void point(int glId) {
            this.id = glId;
        }

        /**
         * ⚠️ Never allocates, unlike the base class.
         *
         * <p>{@code AbstractTexture.getId()} generates a real GL texture when it holds {@code -1},
         * which for a borrowed one would be a texture nobody owns and nobody frees — and it would
         * happen on exactly the paths that are already going wrong, since {@code -1} means the
         * surface behind it has gone. Returning it as-is keeps "this object owns nothing" true by
         * construction rather than by everyone remembering.
         */
        @Override
        public int getId() {
            return this.id;
        }

        @Override
        public void load(ResourceManager resourceManager) {
        }

        @Override
        public void releaseId() {
            this.id = -1;
        }

        @Override
        public void close() {
        }
    }
}
