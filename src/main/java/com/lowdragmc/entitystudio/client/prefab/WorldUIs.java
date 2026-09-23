package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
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

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The live half of {@link WorldUIComponent}: one {@link ModularUI} and one off-screen target per
 * component instance, ticked once a client tick, redrawn when due, and sampled as a texture by
 * {@link WorldUIDrawer}.
 *
 * <h2>Why the state is here and not on the component</h2>
 *
 * <p>Because {@code ArchitectureGuardTest} forbids {@code runtime} from naming
 * {@code net.minecraft.client} or {@code blaze3d} — a dedicated server loads every component class.
 * Keyed by <b>instance</b>, so two entities from one prefab get two interfaces, which is the whole
 * point: they show different numbers.
 *
 * <h2>⚠️ How an interface is let go of — the component cannot say so</h2>
 *
 * <p>{@code PhotonFxPlayerComponent} frees its live effect in its own {@code onDisable}, and can,
 * because it is a client-only component. This one is common, so its {@code onDisable} cannot reach
 * anything in here; instead {@link #renderFrame} looks every frame, the way {@code DeformPool} ages
 * out its slots. Two rules, and between them nothing is kept that nothing can draw:
 *
 * <ul>
 *   <li><b>The component has stopped</b> — {@code isActive()} is false. Every way a component ends
 *       pushes that synchronously: the entity removed, a chunk unloading, the level unloading, the
 *       mount removed or repointed, the component or its object taken off, a document destroyed.</li>
 *   <li><b>Nobody has drawn it for {@link #UNSEEN_NANOS_BEFORE_RELEASE}</b>, when it has not promised
 *       to keep its picture — see {@link Live#sleepsWhenUnseen()}. That is also what catches a tree
 *       whose owner went away <i>without</i> destroying it, which the first rule cannot see.</li>
 * </ul>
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
 *
 * <h2>⚠️ An interface is author code, and it runs on the render thread</h2>
 *
 * <p>A template's elements and a {@link WorldUIProviders.Factory} are content, from a resource pack
 * or another mod. Uncaught, one that throws would crash the client from inside a frame event, every
 * frame. So each interface is driven inside its own try/catch, and one that fails twice in a row is
 * put aside until what it is built from changes — {@code OsWindowManager}'s rule for the same thing,
 * a {@code ModularUI} rendered outside the screen flow.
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

    /**
     * How long an {@link WorldUITickMode#AUTOMATIC AUTOMATIC} interface may go unseen before it is
     * torn down.
     *
     * <p>⚠️ <b>Time, not frames.</b> It was twenty frames — a third of a second at 60 fps and a
     * seventh at 144 — so glancing away and back rebuilt every interface behind you and lost whatever
     * state its elements held.
     *
     * <p>⚠️ <b>And only {@code AUTOMATIC} — in a world.</b> The other two modes are promises about the
     * picture that tearing it down would break: {@code ENABLED} keeps redrawing whether or not anyone
     * looks, and {@code DISABLED} (or a manually redrawn one) keeps showing the picture it has. Rebuilt
     * on the next sighting, a frozen readout would come back with fresh numbers. In a world those are
     * released only when their component stops. An editor's tree is let go of on this timer whatever
     * its mode — see {@link Live#sleepsWhenUnseen()}.
     */
    private static final long UNSEEN_NANOS_BEFORE_RELEASE = 3_000_000_000L;

    /**
     * Frames between checks that the template behind an interface is still the same object.
     *
     * <p>{@code AnimationBlueprintComponent}'s cooldown for the same question — has the author
     * re-saved the asset — and for the same reason: the answer is a library lookup, and asking it for
     * every interface on screen every frame buys nothing. A changed reference is looked up at once.
     */
    private static final int SOURCE_CHECK_FRAMES = 60;

    /** Failures in a row before an interface is put aside — {@code OsWindowManager.FAILURE_LIMIT}. */
    private static final int FAILURE_LIMIT = 2;

    /**
     * Texture names no live UI holds, handed out again before a new one is minted.
     *
     * <p>⚠️ The render types that sample one are memoised <b>per name</b> and never let go
     * ({@code ESRenderTypes.worldUiTransparent} and {@code worldUiSolid}). A fresh name per rebuild
     * would add a render type to those caches for every entity that ever came into view, for the rest
     * of the session. Reusing names bounds them at the most UIs ever alive at once.
     */
    private static final ArrayDeque<ResourceLocation> FREE_TEXTURE_NAMES = new ArrayDeque<>();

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
        live.lastSeenNanos = System.nanoTime();
        return live.ready ? live : null;
    }

    /** A texture name for a new interface — a free one if there is one. See {@link #FREE_TEXTURE_NAMES}. */
    private static ResourceLocation takeTextureName() {
        ResourceLocation name = FREE_TEXTURE_NAMES.poll();
        return name != null ? name
                : ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_ui/" + (nextTextureId++));
    }

    /**
     * Advances every interface whose tick mode says it is running, once — called once per client
     * tick.
     *
     * <p>⚠️ <b>Its own clock, not the redraw's.</b> These UIs used to tick from inside their own
     * render ({@code setTickWhileRending}), so anything that slowed the redraw slowed everything the
     * interface does on a tick with it: at a one-second {@code redrawInterval}, bindings polled and
     * animations advanced at a twentieth of their speed. Unreal does not lose time that way — it hands
     * the accumulated delta to each draw — and a tick-counted UI gets the same result by simply being
     * ticked every tick. How often the picture is redrawn is then only a question about the picture.
     */
    public static void tick() {
        for (Live live : LIVE.values()) {
            // A component that stopped during this tick is let go of at the top of the next frame;
            // until then its interface is not run. Its tree may already be destroyed, and a binding
            // asked for its host now gets whatever a tree with no entity answers.
            if (!live.gone()) {
                live.tick();
            }
        }
    }

    /**
     * Rebuilds every live UI that is due, and releases the ones nobody needs any more.
     *
     * <p>Called once per frame, before the level is drawn.
     */
    public static void renderFrame(float partialTick) {
        frame++;
        if (LIVE.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        Iterator<Live> it = LIVE.values().iterator();
        while (it.hasNext()) {
            Live live = it.next();
            // The two release rules — see the class note.
            boolean forgotten = live.sleepsWhenUnseen() && now - live.lastSeenNanos > UNSEEN_NANOS_BEFORE_RELEASE;
            if (live.gone() || forgotten) {
                live.release();
                it.remove();
                continue;
            }
            live.redrawIfDue(partialTick);
        }
    }

    /**
     * Drops everything — called for every frame there is no level, which is leaving the world.
     *
     * <p>A dimension change needs nothing of its own: the old level unloading destroys its trees, and
     * their components stopping is the first release rule.
     */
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
        /** The reference last looked up, and what it resolved to — see {@link #SOURCE_CHECK_FRAMES}. */
        @Nullable
        private String resolvedRef;
        @Nullable
        private Object resolvedSource;
        private int sourceCheckCountdown;
        /** A source that failed {@link #FAILURE_LIMIT} times; not tried again until it is replaced. */
        @Nullable
        private Object failedSource;
        /**
         * Failures in a row, counted apart. ⚠️ Not one counter: {@link #redrawIfDue} succeeds on
         * nearly every frame by drawing nothing, so a shared count would be reset between every two
         * failing ticks and a UI that throws on each tick would never reach the limit — it would log
         * an error twenty times a second, for ever.
         */
        private int drawFailures;
        private int tickFailures;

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
         * <p>Differs from {@link #requestedWidth} under {@code drawAtDesiredSize}, and the quad is
         * sized from <b>this</b> — see {@link #canvasWidth()}.
         */
        private int canvasWidth;
        private int canvasHeight;
        private double builtAtGuiScale = -1;
        /** Whether the canvas follows what the interface measures — a rebuild when it flips. */
        private boolean builtAtDesiredSize;
        private long lastRedrawNanos;
        private int lastSeenFrame;
        private long lastSeenNanos;
        /** The value of {@code component.redrawRequests()} at the last draw — see {@link #shouldRedraw}. */
        private int drawnRequests;
        /**
         * The two settings <b>baked into the picture</b> rather than applied when the quad is drawn:
         * the background colour, and the blend mode, which decides how that colour is cleared.
         */
        private int drawnBackground;
        @Nullable
        private WorldUIBlendMode drawnBlendMode;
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

        /**
         * Whether this interface is let go of when nobody has looked at it for a while.
         *
         * <p>In a world, only an {@code AUTOMATIC} one: the other modes promise to keep their picture
         * (see {@link #UNSEEN_NANOS_BEFORE_RELEASE}).
         *
         * <p>⚠️ <b>In an editor, every one</b>, whatever its mode. Keeping a picture while nobody looks
         * is a promise to a running world — a readout frozen over a mob — and a document or a preview
         * is not one: rebuilt when it is next on screen, it has lost nothing anybody could see. And an
         * editor's trees are the ones that can be abandoned whole. Closing the editor does not destroy
         * its document, and a preview panel goes with the editor without destroying its rig, so their
         * components never stop; before this, a {@code DISABLED} panel in a closed editor kept its
         * framebuffer, its interface and the whole document alive for the rest of the session
         * ({@code es_world_ui_editor} closes the editor with one in it).
         */
        private boolean sleepsWhenUnseen() {
            PrefabInstance tree = component.owner() == null ? null : component.owner().tree();
            if (tree != null && tree.isEditor()) {
                return true;
            }
            return component.tickMode() == WorldUITickMode.AUTOMATIC && !component.manuallyRedraw();
        }

        /**
         * Whether the component has stopped — the first release rule. Every way a component ends
         * pushes this synchronously ({@code ESComponent.isActive}), so it is one field read.
         */
        private boolean gone() {
            return component.owner() == null || !component.isActive();
        }

        /**
         * Whether the interface is running — Unreal's {@code TickMode}: always, never, or while the
         * level pass reaches it.
         *
         * <p>⚠️ {@code AUTOMATIC}'s "seen" already accounts for the frustum, for
         * {@code maxDrawDistance} and for the entity being tracked at all, because the drawer only
         * registers a sighting once it has decided to draw.
         */
        private boolean awake() {
            return switch (component.tickMode()) {
                case ENABLED -> true;
                case DISABLED -> false;
                case AUTOMATIC -> frame - lastSeenFrame <= 1;
            };
        }

        private void tick() {
            ModularUI ui = modularUI;
            if (ui == null || !awake()) {
                return;
            }
            try {
                ui.tick();
                tickFailures = 0;
            } catch (Throwable throwable) {
                tickFailures = fail("tick", tickFailures, throwable);
            }
        }

        private void redrawIfDue(float partialTick) {
            try {
                redrawIfDueUnguarded(partialTick);
                drawFailures = 0;
            } catch (Throwable throwable) {
                drawFailures = fail("draw", drawFailures, throwable);
            }
        }

        /**
         * Counts a failure; at the limit, releases the interface and remembers what it was built
         * from, so it is not rebuilt — and failed again — every frame. Re-saving the asset or
         * pointing the component elsewhere gives it another go.
         *
         * @return the new count for this kind of failure
         */
        private int fail(String what, int soFar, Throwable throwable) {
            int failures = soFar + 1;
            EntityStudio.LOGGER.error("[world-ui] '{}' failed to {} ({}/{})",
                    component.template().ref(), what, failures, FAILURE_LIMIT, throwable);
            if (failures < FAILURE_LIMIT) {
                return failures;
            }
            EntityStudio.LOGGER.error("[world-ui] putting '{}' aside until it changes",
                    component.template().ref());
            failedSource = resolvedSource;
            release();
            drawFailures = 0;
            tickFailures = 0;
            return 0;
        }

        /**
         * What the component's reference names now — looked up when it changes, and otherwise every
         * {@link #SOURCE_CHECK_FRAMES}, to notice a re-save.
         *
         * <p>Code first, library second — {@link WorldUIProviders}' own rule, and
         * {@code BuiltInPrefabs}' before it: an id the code relies on is not something a file should
         * be able to take over.
         */
        @Nullable
        private Object source() {
            String ref = component.template().ref();
            if (!ref.equals(resolvedRef) || --sourceCheckCountdown <= 0) {
                sourceCheckCountdown = SOURCE_CHECK_FRAMES;
                resolvedRef = ref;
                WorldUIProviders.Factory factory = WorldUIProviders.find(ref);
                resolvedSource = factory != null ? factory : PrefabAssets.client().uiTemplate(ref);
            }
            return resolvedSource;
        }

        private void redrawIfDueUnguarded(float partialTick) {
            Object source = source();
            if (source == null || source == failedSource) {
                // Gone, not on this machine, or put aside after failing. Drop what we had rather
                // than keep drawing a stale picture of it.
                release();
                return;
            }
            failedSource = null;
            Minecraft minecraft = Minecraft.getInstance();
            double guiScale = minecraft.getWindow().getGuiScale();

            // ⚠️ Identity, not equality — see PrefabAssets.Resolver#uiTemplate. A resolver that
            // handed back a fresh copy each call would land here every check and rebuild the whole
            // interface, losing every bit of state an element holds.
            boolean rebuild = modularUI == null || builtFrom != source
                    || requestedWidth != component.drawWidth()
                    || requestedHeight != component.drawHeight()
                    || builtAtDesiredSize != component.drawAtDesiredSize()
                    || builtAtGuiScale != guiScale;
            if (rebuild) {
                rebuild(source, guiScale);
            }
            if (modularUI == null || surface == null || !shouldRedraw()) {
                return;
            }
            lastRedrawNanos = System.nanoTime();
            drawnRequests = component.redrawRequests();
            // A redraw shows the interface as it is now. One that is not running — DISABLED, drawn
            // only because it was asked — has not been ticked since its last picture, so its
            // bindings still hold the old values; it is brought up to date first. Unreal ticks the
            // widget inside every draw for the same reason (DrawWidgetToRenderTarget). A running one
            // was ticked by the clock and is not ticked twice.
            if (!awake()) {
                modularUI.tick();
            }
            draw(minecraft, partialTick, guiScale);
            // Measured after every draw, and drawn again at once if it changed, so the quad never
            // samples a target the resize has just replaced.
            if (fitToDesiredSize(guiScale)) {
                draw(minecraft, partialTick, guiScale);
            }
            ready = true;
        }

        private void rebuild(Object source, double guiScale) {
            release();
            this.builtFrom = source;
            this.requestedWidth = component.drawWidth();
            this.requestedHeight = component.drawHeight();
            this.builtAtDesiredSize = component.drawAtDesiredSize();
            this.builtAtGuiScale = guiScale;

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
            this.surface = new OffscreenSurface(minecraft.getWindow().getWindow(),
                    toTexels(component.drawWidth(), guiScale), toTexels(component.drawHeight(), guiScale),
                    minecraft.getWindow().getScreenWidth(), minecraft.getWindow().getScreenHeight());
            this.modularUI = ModularUI.of(ui, minecraft.player);
            // Ticked by WorldUIs.tick() on the client tick instead — see there.
            this.modularUI.setTickWhileRending(false);
            this.modularUI.init(surface.guiScaledWidth(), surface.guiScaledHeight());
            this.canvasWidth = surface.guiScaledWidth();
            this.canvasHeight = surface.guiScaledHeight();

            this.textureName = takeTextureName();
            this.texture = new BorrowedTexture();
            minecraft.getTextureManager().register(textureName, texture);
        }

        /**
         * Canvas pixels to framebuffer pixels, held to what the GPU can allocate.
         *
         * <p>Unreal refuses to draw a widget past {@code GetMax2DTextureDimension()}
         * ({@code UWidgetComponent::DrawWidgetToRenderTarget}); clamping gives a smaller picture
         * instead of a framebuffer that fails to allocate — which a measured size can easily ask
         * for, since nothing stops a label from being very long.
         */
        private static int toTexels(int guiPixels, double guiScale) {
            return Mth.clamp(Math.round((float) (guiPixels * guiScale)), 1, RenderSystem.maxSupportedTextureSize());
        }

        /**
         * Resizes the canvas to what the interface measured this draw — Unreal's
         * {@code bDrawAtDesiredSize}.
         *
         * <p>⚠️ <b>Every draw, not once.</b> Unreal asks the widget for its desired size each time it
         * draws ({@code UWidgetComponent::DrawWidgetToRenderTarget}), so a plate whose label gets
         * longer grows with it. This said otherwise and measured once, when the interface was built.
         *
         * <p>⚠️ The measurement is the root's own size, so it only means something for a root that
         * sizes itself. One sized in percent of the canvas measures as the canvas and nothing moves —
         * a root has to be content-sized (or a fixed size) to have a size of its own to report.
         *
         * @return whether the canvas changed, in which case the picture has to be drawn again
         */
        private boolean fitToDesiredSize(double guiScale) {
            ModularUI ui = modularUI;
            OffscreenSurface currentSurface = surface;
            if (!component.drawAtDesiredSize() || ui == null || currentSurface == null) {
                return false;
            }
            int measuredWidth = Math.max(1, Mth.ceil(ui.ui.rootElement.getSizeWidth()));
            int measuredHeight = Math.max(1, Mth.ceil(ui.ui.rootElement.getSizeHeight()));
            int texelWidth = toTexels(measuredWidth, guiScale);
            int texelHeight = toTexels(measuredHeight, guiScale);
            var target = currentSurface.target();
            if (texelWidth == target.width && texelHeight == target.height) {
                return false;
            }
            Minecraft minecraft = Minecraft.getInstance();
            currentSurface.resize(texelWidth, texelHeight,
                    minecraft.getWindow().getScreenWidth(), minecraft.getWindow().getScreenHeight());
            ui.init(currentSurface.guiScaledWidth(), currentSurface.guiScaledHeight());
            this.canvasWidth = currentSurface.guiScaledWidth();
            this.canvasHeight = currentSurface.guiScaledHeight();
            return true;
        }

        /**
         * Renders the interface into its own target.
         *
         * <p><b>{@code ModularUIWindow.renderFrame}, transcribed.</b> Every line of the state setup
         * is load-bearing there and none of it is different here — the only things a world UI changes
         * are how the canvas is cleared and finished, and where the picture ends up afterwards.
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
                WorldUIBlendMode blendMode = component.blendMode();
                int background = component.backgroundColor();
                clearCanvas(background, blendMode);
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
                try {
                    modelView.translation(0f, 0f, 10000f - farPlane);
                    RenderSystem.applyModelViewMatrix();
                    Lighting.setupFor3DItems();

                    GuiGraphics graphics = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
                    // No mouse: a world UI is not hit-tested yet, and Integer.MAX_VALUE is how
                    // ModularHudLayer says "the pointer is nowhere near this".
                    ui.getWidget().render(graphics, Integer.MAX_VALUE, Integer.MAX_VALUE, partialTick,
                            currentSurface);
                    graphics.flush();
                } finally {
                    modelView.popMatrix();
                    RenderSystem.applyModelViewMatrix();
                }

                // OPAQUE is "every pixel", and the shader it is drawn through discards anything
                // under a tenth alpha. So once the interface is down, the alpha channel alone is set
                // to one across the whole canvas; colour is untouched, because blending never reads
                // the destination's alpha for colour. Unreal gets the same picture by clearing at full
                // alpha (UWidgetComponent::UpdateRenderTarget).
                // ⚠️ Afterwards, not by clearing opaque beforehand as Unreal does. That holds only if
                // every element composites alpha properly, and LDLib2's DrawerHelper draws with
                // (ONE, ZERO) on alpha — last writer wins — so a faint overlay would still punch a
                // hole through to the world.
                if (blendMode == WorldUIBlendMode.OPAQUE) {
                    RenderSystem.colorMask(false, false, false, true);
                    RenderSystem.clearColor(0f, 0f, 0f, 1f);
                    RenderSystem.clear(GL11C.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
                    RenderSystem.colorMask(true, true, true, true);
                }
                drawnBackground = background;
                drawnBlendMode = blendMode;
            } finally {
                RenderSystem.restoreProjectionMatrix();
            }
            if (texture != null) {
                texture.point(currentSurface.colorTextureId());
            }
        }

        /**
         * Clears the canvas to the background colour, as the blend mode wants it stored.
         *
         * <p>⚠️ Transparent by default, unlike {@code ModularUIWindow}'s opaque black: this one is
         * composited onto the world, so the parts the interface did not draw have to disappear rather
         * than become a black rectangle floating over a mob's head.
         */
        private static void clearCanvas(int background, WorldUIBlendMode blendMode) {
            float r = ((background >> 16) & 0xFF) / 255f;
            float g = ((background >> 8) & 0xFF) / 255f;
            float b = (background & 0xFF) / 255f;
            float a = ((background >>> 24) & 0xFF) / 255f;
            switch (blendMode) {
                // Never shows its background, whatever the colour's own alpha says: Unreal forces it
                // to zero for this mode (UWidgetComponent::UpdateRenderTarget).
                case MASKED -> RenderSystem.clearColor(r, g, b, 0f);
                // Shown at full strength regardless — the alpha is finished off after the draw.
                case OPAQUE -> RenderSystem.clearColor(r, g, b, a);
                // ⚠️ Pre-multiplied, like everything GUI drawing adds on top of it, because the
                // canvas is composited as pre-multiplied (ESRenderTypes#worldUiTransparent). Stored
                // straight, a half-transparent red background would come out at full red.
                case TRANSPARENT -> RenderSystem.clearColor(r * a, g * a, b * a, a);
            }
            RenderSystem.clear(GL11C.GL_COLOR_BUFFER_BIT | GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }

        /**
         * Whether this frame is one the interface should be drawn again on.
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
            // So does a change to what is baked into the picture. The gate is about the
            // interface's own content going stale; the component's settings are not content, and
            // switching to OPAQUE under DISABLED should not wait for a redraw that will never come.
            if (component.backgroundColor() != drawnBackground || component.blendMode() != drawnBlendMode) {
                return true;
            }
            if (component.manuallyRedraw() || !awake()) {
                return false;
            }
            float interval = component.redrawInterval();
            return interval <= 0f
                    || System.nanoTime() - lastRedrawNanos >= (long) (interval * 1_000_000_000L);
        }

        /**
         * Lets go of the interface, the target and the texture name.
         *
         * <p>⚠️ The name is released from the texture manager <b>before</b> the surface is
         * destroyed, so nothing can sample a deleted attachment through it in between — and handed
         * back to {@link #FREE_TEXTURE_NAMES} for the next interface.
         */
        void release() {
            if (modularUI != null) {
                modularUI.onRemoved();
                modularUI = null;
            }
            if (textureName != null) {
                Minecraft.getInstance().getTextureManager().release(textureName);
                FREE_TEXTURE_NAMES.push(textureName);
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
    }

    /**
     * A texture that <b>points at a framebuffer's colour attachment it does not own</b>.
     *
     * <p>This exists so a world UI can be drawn through an ordinary {@code RenderType} — batched and
     * sorted with everything else — rather than through a hand-rolled GL draw. Minecraft's render
     * types name their texture by {@link ResourceLocation}, so something has to answer that name
     * with our id.
     *
     * <p>⚠️ {@link #releaseId()} and {@link #close()} delete nothing. {@code TextureManager.release}
     * calls both ({@code safeClose}), and the id belongs to the {@link OffscreenSurface}: letting the
     * defaults run would delete a live framebuffer attachment out from under its owner.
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
