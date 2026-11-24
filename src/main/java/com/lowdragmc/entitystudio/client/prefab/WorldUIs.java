package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets;
import com.lowdragmc.lowdraglib2.client.RenderTargetScope;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.OffscreenSurface;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.minecraft.Util;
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
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/**
 * The live half of {@link WorldUIComponent}: one {@link ModularUI} and one off-screen target per component instance,
 * ticked once a client tick, redrawn when due, and sampled as a texture by {@link WorldUIDrawer}.
 *
 * <p>The state is here, not on the component, because {@code ArchitectureGuardTest} forbids {@code runtime} from
 * naming {@code net.minecraft.client} or {@code blaze3d} (a dedicated server loads every component class). Keyed by
 * instance, so two entities from one prefab get two interfaces showing different numbers. The component reaches back
 * in through {@link #ACCESS}, which the client installs as {@link WorldUIWidgets}' answer.
 *
 * <p>The interface and its picture live differently. The interface (the {@code ModularUI}) is the component's for as
 * long as the component runs, as Unreal's widget is from {@code BeginPlay} to {@code EndPlay}: it holds whatever a
 * script put in it, so it is never let go of just because nobody is looking (Unreal's {@code Automatic} tick mode only
 * stops drawing an off-screen widget). It is built the first time it is drawn or asked for
 * ({@link WorldUIComponent#userWidget()}), and again only when what it is built from changes. The picture (the
 * off-screen target and the texture name the quad samples) is only a cache: redrawn only while something draws the
 * quad, and given back when nothing has for a while, unless it is a frozen one.
 *
 * <p>The component cannot say when to let go: {@code PhotonFxPlayerComponent} frees its effect in its own
 * {@code onDisable} because it is client-only, but this one is common, so its {@code onDisable} cannot reach in here.
 * Instead {@link #renderFrame} looks every frame, the way {@code DeformPool} ages out its slots:
 *
 * <ul>
 *   <li>the component has stopped ({@code isActive()} false): everything goes. Every way a component ends pushes that
 *       synchronously — the entity removed, a chunk or the level unloading, the mount removed or repointed, the
 *       component or its object taken off, a document destroyed;
 *   <li>an editor's tree nobody has drawn for {@link #UNSEEN_NANOS_BEFORE_RELEASE}: everything goes too
 *       ({@link Live#isEditorTree()}). This catches a tree whose owner went away without destroying it, which the
 *       first rule cannot see;
 *   <li>one in a world nobody has seen for as long gives back its picture and keeps its interface — unless the
 *       picture is frozen ({@code DISABLED} or manually redrawn), the one thing that could not be drawn again as it
 *       was.
 * </ul>
 *
 * <p>The redraw is a frame hook, not part of the draw: rendering a UI binds another framebuffer, and inside the level
 * pass it would draw through {@code renderBuffers().bufferSource()} while the world has geometry batched in it —
 * {@code GuiGraphics.flush()} would empty that batch into our off-screen target. Running before the level pass, where
 * {@code ModularUIWindow} runs, avoids the question. The cost is that a picture is a frame late the first time it is
 * needed: the drawer discovers the component, and the redraw happens at the top of the next frame. One blank frame is
 * not worth a framebuffer switch in the middle of the world.
 *
 * <p>Where an interface comes from, and how one that throws is put aside, is {@link ComponentUI}'s, shared with
 * {@link HUDs}: this class is the picture half. Each interface is driven inside its own try/catch, which reports to
 * it.
 */
@OnlyIn(Dist.CLIENT)
public final class WorldUIs {

    /**
     * Identity, not equality: {@code ESComponent} does not override {@code equals}, but if it ever did, two
     * components that compared equal would share one interface and one would show the other's numbers.
     */
    private static final Map<WorldUIComponent, Live> LIVE = new IdentityHashMap<>();

    /**
     * How long an interface may go undrawn before an unseen one in a world gives back its picture, and before an
     * editor's gives back everything.
     *
     * <p>Time, not frames: twenty frames (a third of a second at 60 fps, a seventh at 144) meant glancing away and back
     * redrew every interface behind you.
     *
     * <p>Not a frozen picture, in a world: {@code DISABLED} (or a manually redrawn one) keeps showing the picture it
     * has — redrawn on the next sighting, a frozen readout would come back with fresh numbers — so it keeps it until
     * its component stops. Any other is redrawn at its next sighting regardless, so its picture is a cache.
     */
    private static final long UNSEEN_NANOS_BEFORE_RELEASE = 3_000_000_000L;

    /**
     * Texture names no live UI holds, handed out again before a new one is minted. The render types that sample one
     * are memoised per name and never let go ({@code ESRenderTypes.worldUiTransparent} and {@code worldUiSolid}): a
     * fresh name per picture would add a render type for every entity that ever came into view, for the rest of the
     * session. Reusing names bounds them at the most pictures ever alive at once.
     */
    private static final ArrayDeque<ResourceLocation> FREE_TEXTURE_NAMES = new ArrayDeque<>();

    private static int frame;
    private static int nextTextureId;

    /**
     * What {@link WorldUIComponent#userWidget()} and the script nodes reach on this side — installed as
     * {@link WorldUIWidgets}' answer at client setup. Every method asks {@link #drawsHere} first: the install is
     * process-wide, so a script on the integrated server's copy of the tree reaches this too, and building an
     * interface for it would be the server thread writing the client's state.
     */
    public static final WorldUIWidgets.Access ACCESS = new WorldUIWidgets.Access() {
        @Nullable
        @Override
        public ModularUI userWidget(WorldUIComponent component) {
            if (!drawsHere(component) || !component.isActive()) {
                return null;
            }
            return LIVE.computeIfAbsent(component, Live::new).userWidget();
        }

        @Override
        public boolean isWidgetVisible(WorldUIComponent component) {
            Live live = drawsHere(component) ? LIVE.get(component) : null;
            return live != null && live.ready && live.seenRecently();
        }

        @Override
        public int @Nullable [] currentDrawSize(WorldUIComponent component) {
            Live live = drawsHere(component) ? LIVE.get(component) : null;
            return live == null || live.ui.modularUI() == null ? null : new int[] {live.canvasWidth, live.canvasHeight};
        }

        @Override
        public boolean setWidget(WorldUIComponent component, @Nullable UI widget) {
            if (!drawsHere(component) || !component.isActive()) {
                return false;
            }
            LIVE.computeIfAbsent(component, Live::new).ui.assign(widget);
            return true;
        }

        @Nullable
        @Override
        public ResourceLocation renderTarget(WorldUIComponent component) {
            if (!drawsHere(component) || !component.isActive() || !hasSomethingToShow(component)) {
                return null;
            }
            Live live = seen(component);
            return live == null ? null : live.askUpright();
        }
    };

    private WorldUIs() {}

    /**
     * Whether this component's interface is this side's to build: a tree in a client level, or an editor's, asked on
     * the render thread that owns every interface here.
     */
    private static boolean drawsHere(WorldUIComponent component) {
        if (!RenderSystem.isOnRenderThread() || component.owner() == null) {
            return false;
        }
        PrefabInstance tree = component.owner().tree();
        if (tree == null) {
            return false;
        }
        // a tree in a level — on an entity or put there by itself — draws on the client; one in none, in an editor
        var level = tree.level();
        return level != null ? level.isClientSide() : tree.isEditor();
    }

    /**
     * Whether a component has anything to show: a reference, or an interface handed to it by
     * {@link WorldUIComponent#setWidget} — Unreal draws a widget set on a component with no class, so asking only
     * about the reference would never draw one handed to a component that names nothing.
     */
    static boolean hasSomethingToShow(WorldUIComponent component) {
        if (!component.template().isEmpty()) {
            return true;
        }
        Live live = LIVE.get(component);
        return live != null && live.ui.assigned() != null;
    }

    /**
     * The live UI for a component the drawer is about to draw, registering the sighting. Null until it has a picture
     * (see the class note on the first frame).
     */
    @Nullable
    static Live seen(WorldUIComponent component) {
        Live live = LIVE.computeIfAbsent(component, Live::new);
        live.lastSeenFrame = frame;
        live.lastSeenNanos = Util.getNanos();
        return live.ready ? live : null;
    }

    /** A texture name for a new picture — a free one if there is one. See {@link #FREE_TEXTURE_NAMES}. */
    private static ResourceLocation takeTextureName() {
        ResourceLocation name = FREE_TEXTURE_NAMES.poll();
        return name != null
                ? name
                : ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "world_ui/" + (nextTextureId++));
    }

    /**
     * Advances every interface whose tick mode says it is running, once — called once per client tick.
     *
     * <p>Its own clock, not the redraw's. Ticked from inside their own render ({@code setTickWhileRending}), anything
     * that slowed the redraw slowed the interface with it: at a one-second {@code redrawInterval}, bindings polled and
     * animations advanced at a twentieth of their speed. Unreal hands the accumulated delta to each draw; a
     * tick-counted UI gets the same by being ticked every tick, and how often the picture is redrawn is only a
     * question about the picture.
     *
     * <p>Over a copy of the table: a tick is author code, and author code may ask another component for its interface,
     * which adds that one to the table mid-walk.
     */
    public static void tick() {
        for (Live live : copyOfLive()) {
            // A component that stopped during this tick is let go of at the top of the next frame; until then its
            // interface is not run: its tree may already be destroyed, and a binding asking for its host would get
            // whatever a tree with no entity answers.
            if (!live.gone()) {
                live.tick();
            }
        }
    }

    /**
     * Redraws every picture that is due, and lets go of what nobody needs any more (the class note's three rules).
     * Called once per frame, before the level is drawn.
     *
     * <p>All of it in one {@code RenderTargetScope}. The main target is already bound here ({@code Minecraft.runTick}
     * binds it, then fires this), and making, resizing or destroying a target binds framebuffer 0 on its way out (a
     * new one clears itself, a destroyed one unbinds). Without the scope, on the frame a picture came or went (a
     * reticle put up or taken down) the level was drawn into the window's own framebuffer with half its passes
     * missing.
     *
     * <p>Over a copy, and out of the table before letting go, as {@link #tick()}: drawing and letting go are author
     * code too.
     */
    public static void renderFrame(float partialTick) {
        frame++;
        if (LIVE.isEmpty()) {
            return;
        }
        long now = Util.getNanos();
        try (var ignored = RenderTargetScope.capture()) {
            for (Live live : copyOfLive()) {
                boolean unseen = now - live.lastSeenNanos > UNSEEN_NANOS_BEFORE_RELEASE;
                if (live.gone() || (unseen && live.isEditorTree())) {
                    LIVE.remove(live.component);
                    live.release();
                    continue;
                }
                if (unseen && live.dropsPictureWhenUnseen()) {
                    live.releasePicture();
                }
                live.redrawIfDue(partialTick);
                live.keepUpright(now);
            }
        }
    }

    /**
     * Drops everything — called for every frame there is no level, which is leaving the world. A dimension change
     * needs nothing of its own: the old level unloading destroys its trees, and their components stopping is the
     * first release rule.
     */
    public static void releaseAll() {
        List<Live> all = copyOfLive();
        LIVE.clear();
        // the same scope as renderFrame's: the screen drawn after this goes to the main target too
        try (var ignored = RenderTargetScope.capture()) {
            for (Live live : all) {
                live.release();
            }
        }
    }

    private static List<Live> copyOfLive() {
        return LIVE.isEmpty() ? List.of() : new ArrayList<>(LIVE.values());
    }

    /** How many interfaces are alive. For tests and for the profiler overlay. */
    public static int liveCount() {
        return LIVE.size();
    }

    /** The interface built here for {@code component}, or null; builds none: a debugger looks at what there is. */
    @Nullable
    public static ModularUI liveInterface(WorldUIComponent component) {
        Live live = LIVE.get(component);
        return live == null ? null : live.ui.modularUI();
    }

    /**
     * How many of them hold a picture (an off-screen target). For tests: an interface kept while its picture is given
     * back is the difference between this and {@link #liveCount()}.
     */
    public static int pictureCount() {
        int count = 0;
        for (Live live : LIVE.values()) {
            if (live.surface != null) {
                count++;
            }
        }
        return count;
    }

    /** One component's interface, and the picture of it the quad samples. */
    static final class Live {

        private final WorldUIComponent component;

        /** The interface: where it comes from, building it, putting it aside. Letting go of it lets go of the picture. */
        final ComponentUI ui;

        // ---- how the interface is laid out
        /**
         * The draw size and the desired-size switch the interface was laid out for — a re-layout when either moves.
         */
        private int laidOutWidth;

        private int laidOutHeight;
        private boolean laidOutAtDesiredSize;
        /**
         * The canvas the interface actually got, in gui units. Differs from the draw size under
         * {@code drawAtDesiredSize}, and the quad is sized from this — see {@link #canvasWidth()}.
         */
        private int canvasWidth;

        private int canvasHeight;

        // ---- the picture
        @Nullable
        private OffscreenSurface surface;

        @Nullable
        private ResourceLocation textureName;

        @Nullable
        private BorrowedTexture texture;

        private double builtAtGuiScale = -1;
        /** Whether the target holds a picture of the interface — what the quad needs before it is drawn. */
        private boolean ready;

        // ---- the picture the right way up, for whatever else draws it — see keepUpright()
        @Nullable
        private TextureTarget upright;

        @Nullable
        private ResourceLocation uprightName;

        @Nullable
        private BorrowedTexture uprightTexture;

        private boolean uprightCurrent;
        private int uprightAskedFrame = Integer.MIN_VALUE / 2;
        private long uprightAskedNanos;

        private long lastRedrawNanos;
        /**
         * The last frame and time something drew this. Not zero for "never": frame zero is a real frame, and an
         * interface a script built before anyone looked at it would count as seen on it. The time starts at creation,
         * so an editor's never-drawn one is let go of on the same timer.
         */
        private int lastSeenFrame = Integer.MIN_VALUE / 2;

        private long lastSeenNanos = Util.getNanos();
        /** The value of {@code component.redrawRequests()} at the last draw — see {@link #shouldRedraw}. */
        private int drawnRequests;
        /**
         * The two settings baked into the picture rather than applied when the quad is drawn: the background colour,
         * and the blend mode, which decides how that colour is cleared.
         */
        @Nullable
        private HDRColor drawnBackground;

        @Nullable
        private WorldUIBlendMode drawnBlendMode;

        Live(WorldUIComponent component) {
            this.component = component;
            // laid out at the draw size as built: nothing to make of the UI first
            this.ui = new ComponentUI(
                    component, component::template, "world-ui", UnaryOperator.identity(), this::releasePicture);
        }

        /** The name the quad samples. Only valid once {@link #ready}. */
        @Nullable
        ResourceLocation textureName() {
            return textureName;
        }

        /**
         * The canvas the quad covers, in gui units. Not {@code component.drawWidth()}: under
         * {@code drawAtDesiredSize} the interface measured itself and got a different one, and a quad cut to the
         * authored size would show a slice of it.
         */
        int canvasWidth() {
            return canvasWidth;
        }

        int canvasHeight() {
            return canvasHeight;
        }

        /**
         * Whether this belongs to an editor's document or preview, which is let go of whole a few seconds after it was
         * last drawn, whatever its mode. Keeping an interface while nobody looks is a promise to a running world (a
         * readout frozen over a mob, a value a script set); a document or preview rebuilt when next on screen has lost
         * nothing anybody could see. And an editor's trees can be abandoned whole: closing the editor does not destroy
         * its document, and a preview panel goes with the editor without destroying its rig, so their components never
         * stop — without this rule a {@code DISABLED} panel in a closed editor kept its framebuffer, its interface and
         * the whole document alive for the rest of the session.
         */
        private boolean isEditorTree() {
            PrefabInstance tree =
                    component.owner() == null ? null : component.owner().tree();
            return tree != null && tree.isEditor();
        }

        /** Whether an unseen one gives back its picture — see {@link #UNSEEN_NANOS_BEFORE_RELEASE}. */
        private boolean dropsPictureWhenUnseen() {
            return component.tickMode() != WorldUITickMode.DISABLED && !component.manuallyRedraw();
        }

        /**
         * Whether the component has stopped — the first release rule. Every way a component ends
         * pushes this synchronously ({@code ESComponent.isActive}), so it is one field read.
         */
        private boolean gone() {
            return component.owner() == null || !component.isActive();
        }

        /** Whether something drew this on the last frame. */
        private boolean seenRecently() {
            return frame - lastSeenFrame <= 1;
        }

        /**
         * Whether the interface is running — Unreal's {@code TickMode}: always, never, or while the level pass reaches
         * it. {@code AUTOMATIC}'s "seen" already accounts for the frustum, the draw distances and the entity being
         * tracked at all, because the drawer only registers a sighting once it has decided to draw.
         */
        private boolean awake() {
            return switch (component.tickMode()) {
                case ENABLED -> true;
                case DISABLED -> false;
                case AUTOMATIC -> seenRecently();
            };
        }

        private void tick() {
            if (ui.modularUI() != null && awake()) {
                ui.tick();
            }
        }

        /** {@link WorldUIComponent#userWidget()}: the interface, built now if it has not been. */
        @Nullable
        private ModularUI userWidget() {
            try {
                return interfaceNow();
            } catch (Throwable throwable) {
                ui.failDraw("build", throwable);
                return null;
            }
        }

        private void redrawIfDue(float partialTick) {
            try {
                redrawIfDueUnguarded(partialTick);
                ui.drawSucceeded();
            } catch (Throwable throwable) {
                ui.failDraw("draw", throwable);
            }
        }

        /**
         * The interface as the component describes it right now ({@link ComponentUI#current()}), laid out at the
         * component's draw size when it is new or that size changed. Null when there is nothing to show, and then the
         * picture went with it.
         *
         * <p>A new size is a new layout, not a new interface: Unreal's {@code SetDrawSize} keeps the widget, and
         * rebuilding would throw away everything a script put in it whenever anything resized it — a player's gui
         * scale included, which only ever touches the picture.
         */
        @Nullable
        private ModularUI interfaceNow() {
            ModularUI current = ui.current();
            if (current == null) {
                return null;
            }
            if (ui.takeFresh()) {
                laidOutWidth = -1;
            }
            if (laidOutWidth != component.drawWidth()
                    || laidOutHeight != component.drawHeight()
                    || laidOutAtDesiredSize != component.drawAtDesiredSize()) {
                layOut(current);
            }
            return current;
        }

        /**
         * Lays the interface out at the component's draw size — the picture follows at its next draw. The size is noted
         * only once the layout went through, so one that threw is tried again.
         */
        private void layOut(ModularUI modularUI) {
            int width = component.drawWidth();
            int height = component.drawHeight();
            modularUI.init(width, height);
            this.laidOutWidth = width;
            this.laidOutHeight = height;
            this.laidOutAtDesiredSize = component.drawAtDesiredSize();
            this.canvasWidth = width;
            this.canvasHeight = height;
            this.ready = false;
        }

        private void redrawIfDueUnguarded(float partialTick) {
            ModularUI modularUI = interfaceNow();
            if (modularUI == null) {
                return;
            }
            // A picture is only drawn for something drawn on the last frame, whatever the tick mode. Letting ENABLED
            // through ("always runs" read as covering the picture) meant an ENABLED health bar on every mob out of
            // sight rendered into a texture per mob per frame, for nobody: the picture has no reader but the quad.
            // Unreal's default draws the same line (TickWhenOffscreen false: ShouldDrawWidget skips a widget not
            // rendered in the last half second). ENABLED keeps the interface running on the tick clock; a request
            // made meanwhile is drawn at the next sighting.
            if (!seenRecently()) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            double guiScale = minecraft.getWindow().getGuiScale();
            ensurePicture(minecraft, guiScale);
            boolean due = shouldRedraw();
            // a debugger's outlines are drawn into the picture, so it is drawn every frame one is on; but only drawn:
            // ticking it for that would run a DISABLED interface because someone is looking at it
            if (!due && !modularUI.isDebugMode()) {
                return;
            }
            if (due) {
                lastRedrawNanos = Util.getNanos();
                drawnRequests = component.redrawRequests();
                // A redraw shows the interface as it is now. One not running (DISABLED, drawn because it was asked)
                // has not been ticked since its last picture and its bindings hold old values, so it is ticked first,
                // as Unreal ticks the widget inside every draw (DrawWidgetToRenderTarget). A running one is not ticked
                // twice.
                if (!awake()) {
                    modularUI.tick();
                }
            }
            draw(minecraft, partialTick, guiScale);
            // measured after every draw, and drawn again at once if it changed, so the quad never samples a target the
            // resize has just replaced
            if (fitToDesiredSize(guiScale)) {
                draw(minecraft, partialTick, guiScale);
            }
            ready = true;
        }

        /**
         * A target the size of the canvas at this gui scale — made if there is none, resized if the canvas or the scale
         * moved. Either way what is in it is no longer a picture of anything.
         */
        private void ensurePicture(Minecraft minecraft, double guiScale) {
            int width = toTexels(canvasWidth, guiScale);
            int height = toTexels(canvasHeight, guiScale);
            if (surface == null) {
                // The window handle and screen size are the game's own: LDLib2 answers cursor and key queries from
                // them, and a world UI takes no input, so faking them would only make a future interaction pass wrong
                // in a hard-to-see way.
                surface = new OffscreenSurface(
                        minecraft.getWindow().getWindow(),
                        width,
                        height,
                        minecraft.getWindow().getScreenWidth(),
                        minecraft.getWindow().getScreenHeight());
                textureName = takeTextureName();
                texture = new BorrowedTexture();
                minecraft.getTextureManager().register(textureName, texture);
                builtAtGuiScale = guiScale;
                ready = false;
                return;
            }
            var target = surface.target();
            if (builtAtGuiScale != guiScale || target.width != width || target.height != height) {
                surface.resize(
                        width,
                        height,
                        minecraft.getWindow().getScreenWidth(),
                        minecraft.getWindow().getScreenHeight());
                builtAtGuiScale = guiScale;
                ready = false;
            }
        }

        /**
         * Canvas pixels to framebuffer pixels, held to what the GPU can allocate. Unreal refuses to draw a widget past
         * {@code GetMax2DTextureDimension()} ({@code UWidgetComponent::DrawWidgetToRenderTarget}); clamping gives a
         * smaller picture instead of a framebuffer that fails to allocate, which a measured size can easily ask for,
         * since nothing stops a label from being very long.
         */
        private static int toTexels(int guiPixels, double guiScale) {
            return Mth.clamp(Math.round((float) (guiPixels * guiScale)), 1, RenderSystem.maxSupportedTextureSize());
        }

        /**
         * Resizes the canvas to what the interface measured this draw — Unreal's {@code bDrawAtDesiredSize}. Every
         * draw, not once: Unreal asks the widget for its desired size each time it draws
         * ({@code UWidgetComponent::DrawWidgetToRenderTarget}), so a plate whose label gets longer grows with it.
         *
         * <p>The measurement is the root's own size, so it only means something for a root that sizes itself: one
         * sized in percent of the canvas measures as the canvas and nothing moves. A root has to be content-sized (or
         * a fixed size).
         *
         * @return whether the canvas changed, in which case the picture has to be drawn again
         */
        private boolean fitToDesiredSize(double guiScale) {
            ModularUI modularUI = ui.modularUI();
            OffscreenSurface currentSurface = surface;
            if (!component.drawAtDesiredSize() || modularUI == null || currentSurface == null) {
                return false;
            }
            int measuredWidth = Math.max(1, Mth.ceil(modularUI.ui.rootElement.getSizeWidth()));
            int measuredHeight = Math.max(1, Mth.ceil(modularUI.ui.rootElement.getSizeHeight()));
            int texelWidth = toTexels(measuredWidth, guiScale);
            int texelHeight = toTexels(measuredHeight, guiScale);
            var target = currentSurface.target();
            if (texelWidth == target.width && texelHeight == target.height) {
                return false;
            }
            Minecraft minecraft = Minecraft.getInstance();
            currentSurface.resize(
                    texelWidth,
                    texelHeight,
                    minecraft.getWindow().getScreenWidth(),
                    minecraft.getWindow().getScreenHeight());
            modularUI.init(currentSurface.guiScaledWidth(), currentSurface.guiScaledHeight());
            this.canvasWidth = currentSurface.guiScaledWidth();
            this.canvasHeight = currentSurface.guiScaledHeight();
            return true;
        }

        /**
         * Renders the interface into its own target: {@code ModularUIWindow.renderFrame}, transcribed. Every line of
         * the state setup is load-bearing there and none differs here; a world UI changes only how the canvas is
         * cleared and finished, and where the picture ends up.
         */
        private void draw(Minecraft minecraft, float partialTick, double guiScale) {
            OffscreenSurface currentSurface = surface;
            ModularUI modularUI = ui.modularUI();
            if (currentSurface == null || modularUI == null) {
                return;
            }
            var target = currentSurface.target();
            var modelView = RenderSystem.getModelViewStack();
            RenderSystem.backupProjectionMatrix();
            // restore whatever was bound, never the main target: the two are the same only while the game window is
            // the only place a frame can land, and an editor in its own OS window breaks that (RenderTargetScope)
            try (var ignoredTarget = RenderTargetScope.capture();
                    var ignoredActive = ModularUI.scopedActive(modularUI)) {
                target.bindWrite(true);
                WorldUIBlendMode blendMode = component.blendMode();
                HDRColor background = new HDRColor(component.backgroundColor());
                clearCanvas(background, blendMode);
                RenderSystem.viewport(0, 0, target.width, target.height);

                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();

                float farPlane = ClientHooks.getGuiFarPlane();
                Matrix4f projection = new Matrix4f()
                        .setOrtho(
                                0f,
                                (float) (target.width / guiScale),
                                (float) (target.height / guiScale),
                                0f,
                                1000f,
                                farPlane);
                RenderSystem.setProjectionMatrix(projection, VertexSorting.ORTHOGRAPHIC_Z);
                modelView.pushMatrix();
                try {
                    modelView.translation(0f, 0f, 10000f - farPlane);
                    RenderSystem.applyModelViewMatrix();
                    Lighting.setupFor3DItems();

                    GuiGraphics graphics =
                            new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
                    // no mouse: a world UI is not hit-tested yet
                    modularUI
                            .getWidget()
                            .render(
                                    graphics,
                                    ComponentUI.NO_POINTER,
                                    ComponentUI.NO_POINTER,
                                    partialTick,
                                    currentSurface);
                    graphics.flush();
                } finally {
                    modelView.popMatrix();
                    RenderSystem.applyModelViewMatrix();
                }

                // OPAQUE is "every pixel", and the shader it is drawn through discards anything under a tenth alpha,
                // so once the interface is down the alpha channel alone is set to one across the canvas (colour is
                // untouched: blending never reads the destination's alpha for colour). Unreal gets the same picture by
                // clearing at full alpha beforehand (UWidgetComponent::UpdateRenderTarget); that holds only if every
                // element composites alpha properly, and LDLib2's DrawerHelper draws alpha with (ONE, ZERO) — last
                // writer wins — so a faint overlay would still punch a hole through to the world.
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
            uprightCurrent = false;
        }

        /** {@link WorldUIComponent#renderTarget()}: the upright copy, once there is a current one. */
        @Nullable
        private ResourceLocation askUpright() {
            uprightAskedFrame = frame;
            uprightAskedNanos = Util.getNanos();
            return uprightCurrent ? uprightName : null;
        }

        /**
         * Keeps a copy of the picture the right way up while something draws with it. The picture is a framebuffer,
         * whose first row is the bottom of the image, so it is upside down next to every texture a mesh samples; the
         * quad compensates with {@code 1 - v}, a mesh's UVs cannot. Unreal's {@code GetRenderTarget} hands out a
         * texture the right way up, so this does too: one {@code glBlitFramebuffer} with the rows reversed, after each
         * redraw, only while asked for, let go of like the picture when nobody has asked for a few seconds.
         */
        private void keepUpright(long now) {
            if (frame - uprightAskedFrame > 1) {
                if (upright != null && now - uprightAskedNanos > UNSEEN_NANOS_BEFORE_RELEASE) {
                    releaseUpright();
                }
                return;
            }
            OffscreenSurface currentSurface = surface;
            if (currentSurface == null || !ready) {
                return;
            }
            var source = currentSurface.target();
            // allocating in the scope too: a new or resized target clears itself, which binds it and then unbinds to
            // framebuffer 0, not to whatever was bound before
            try (var ignored = RenderTargetScope.capture()) {
                if (upright == null) {
                    upright = new TextureTarget(source.width, source.height, false, Minecraft.ON_OSX);
                    uprightName = takeTextureName();
                    uprightTexture = new BorrowedTexture();
                    Minecraft.getInstance().getTextureManager().register(uprightName, uprightTexture);
                    uprightCurrent = false;
                } else if (upright.width != source.width || upright.height != source.height) {
                    upright.resize(source.width, source.height, Minecraft.ON_OSX);
                    uprightCurrent = false;
                }
                if (uprightCurrent) {
                    return;
                }
                GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, source.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, upright.frameBufferId);
                GlStateManager._glBlitFrameBuffer(
                        0,
                        0,
                        source.width,
                        source.height,
                        0,
                        source.height,
                        source.width,
                        0,
                        GL11C.GL_COLOR_BUFFER_BIT,
                        GL11C.GL_NEAREST);
            }
            if (uprightTexture != null) {
                uprightTexture.point(upright.getColorTextureId());
            }
            uprightCurrent = true;
        }

        private void releaseUpright() {
            if (uprightName != null) {
                Minecraft.getInstance().getTextureManager().release(uprightName);
                FREE_TEXTURE_NAMES.push(uprightName);
                uprightName = null;
            }
            uprightTexture = null;
            if (upright != null) {
                upright.destroyBuffers();
                upright = null;
            }
            uprightCurrent = false;
        }

        /**
         * Clears the canvas to the background colour, as the blend mode wants it stored. Transparent by default, unlike
         * {@code ModularUIWindow}'s opaque black: this is composited onto the world, so what the interface did not draw
         * has to disappear rather than become a black rectangle over a mob's head.
         */
        private static void clearCanvas(HDRColor background, WorldUIBlendMode blendMode) {
            Vector4f color = background.toVector4f();
            float r = color.x;
            float g = color.y;
            float b = color.z;
            float a = Math.max(0f, Math.min(1f, color.w));
            switch (blendMode) {
                // never shows its background, whatever the colour's alpha says: Unreal forces it to zero for this
                // mode (UWidgetComponent::UpdateRenderTarget)
                case MASKED -> RenderSystem.clearColor(r, g, b, 0f);
                // shown at full strength regardless: the alpha is finished off after the draw
                case OPAQUE -> RenderSystem.clearColor(r, g, b, a);
                // pre-multiplied, like everything GUI drawing adds on top, because the canvas is composited as
                // pre-multiplied (ESRenderTypes#worldUiTransparent); stored straight, a half-transparent red background
                // would come out at full red
                case TRANSPARENT -> RenderSystem.clearColor(r * a, g * a, b * a, a);
            }
            RenderSystem.clear(GL11C.GL_COLOR_BUFFER_BIT | GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }

        /**
         * Whether this frame is one the picture should be drawn again on. A target with no picture is never gated:
         * every switch below is about not redrawing a picture, not about not having one.
         */
        private boolean shouldRedraw() {
            if (!ready) {
                return true;
            }
            // an explicit ask wins over every rate limit: that is what asking is for
            if (component.redrawRequests() != drawnRequests) {
                return true;
            }
            // So does a change to what is baked into the picture: the gate is about the interface's content going
            // stale, and switching to OPAQUE under DISABLED should not wait for a redraw that will never come.
            if (!component.backgroundColor().equals(drawnBackground) || component.blendMode() != drawnBlendMode) {
                return true;
            }
            if (component.manuallyRedraw() || !awake()) {
                return false;
            }
            float interval = component.redrawInterval();
            return interval <= 0f || Util.getNanos() - lastRedrawNanos >= (long) (interval * 1_000_000_000L);
        }

        /**
         * Lets go of the picture: the target and the texture name. The name is released from the texture manager
         * before the surface is destroyed, so nothing can sample a deleted attachment through it in between, and
         * handed back to {@link #FREE_TEXTURE_NAMES}.
         */
        void releasePicture() {
            releaseUpright();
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
            ready = false;
        }

        /** Lets go of everything: the picture, and the interface with whatever was put in it. */
        void release() {
            ui.release();
        }
    }

    /**
     * A texture that points at a framebuffer's colour attachment it does not own, so a world UI can be drawn through an
     * ordinary {@code RenderType} (batched and sorted with everything else) rather than a hand-rolled GL draw:
     * Minecraft's render types name their texture by {@link ResourceLocation}, so something has to answer that name
     * with our id.
     *
     * <p>{@link #releaseId()} and {@link #close()} delete nothing. {@code TextureManager.release} calls both
     * ({@code safeClose}), and the id belongs to the {@link OffscreenSurface}: the defaults would delete a live
     * framebuffer attachment out from under its owner.
     */
    private static final class BorrowedTexture extends AbstractTexture {

        void point(int glId) {
            this.id = glId;
        }

        /**
         * Never allocates, unlike the base class: {@code AbstractTexture.getId()} generates a real GL texture when it
         * holds {@code -1}, which here would be a texture nobody owns or frees, made on exactly the paths already going
         * wrong ({@code -1} means the surface behind it has gone).
         */
        @Override
        public int getId() {
            return this.id;
        }

        @Override
        public void load(ResourceManager resourceManager) {}

        @Override
        public void releaseId() {
            this.id = -1;
        }

        @Override
        public void close() {}
    }
}
