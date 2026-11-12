package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIWidgets;
import com.lowdragmc.lowdraglib2.client.RenderTargetScope;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.OffscreenSurface;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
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
 * The live half of {@link WorldUIComponent}: one {@link ModularUI} and one off-screen target per
 * component instance, ticked once a client tick, redrawn when due, and sampled as a texture by
 * {@link WorldUIDrawer}.
 *
 * <h2>Why the state is here and not on the component</h2>
 *
 * <p>Because {@code ArchitectureGuardTest} forbids {@code runtime} from naming
 * {@code net.minecraft.client} or {@code blaze3d} — a dedicated server loads every component class.
 * Keyed by <b>instance</b>, so two entities from one prefab get two interfaces, which is the whole
 * point: they show different numbers. The component reaches back in through {@link #ACCESS}, which
 * the client installs as {@link WorldUIWidgets}' answer.
 *
 * <h2>The interface and its picture are two things, and live differently</h2>
 *
 * <p>The <b>interface</b> — the {@code ModularUI} — is the component's for as long as the component
 * runs, as Unreal's widget is from {@code BeginPlay} to {@code EndPlay}. It holds whatever a script put
 * in it, so it is never let go of just because nobody is looking; Unreal's {@code Automatic} tick mode
 * only stops <i>drawing</i> an off-screen widget. It is built the first time it is drawn or asked for
 * ({@link WorldUIComponent#userWidget()}), and built again only when what it is built from changes.
 *
 * <p>The <b>picture</b> — the off-screen target and the texture name the quad samples — is only a
 * cache of what the interface looks like: redrawn only while something draws the quad, and given
 * back when nothing has for a while, unless it is a frozen one.
 *
 * <h2>⚠️ How things are let go of — the component cannot say so</h2>
 *
 * <p>{@code PhotonFxPlayerComponent} frees its live effect in its own {@code onDisable}, and can,
 * because it is a client-only component. This one is common, so its {@code onDisable} cannot reach
 * anything in here; instead {@link #renderFrame} looks every frame, the way {@code DeformPool} ages
 * out its slots:
 *
 * <ul>
 *   <li><b>The component has stopped</b> — {@code isActive()} is false — and everything goes. Every
 *       way a component ends pushes that synchronously: the entity removed, a chunk unloading, the
 *       level unloading, the mount removed or repointed, the component or its object taken off, a
 *       document destroyed.</li>
 *   <li><b>An editor's tree nobody has drawn for {@link #UNSEEN_NANOS_BEFORE_RELEASE}</b>, and
 *       everything goes too — see {@link Live#isEditorTree()}. That is what catches a tree whose owner
 *       went away <i>without</i> destroying it, which the first rule cannot see.</li>
 *   <li><b>One in a world nobody has seen for as long</b> gives back its picture and keeps its
 *       interface — unless the picture is frozen ({@code DISABLED} or manually redrawn), which is
 *       the one thing that could not be drawn again as it was.</li>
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
 * <p>The cost is that a picture is a frame late the first time it is needed: the drawer discovers
 * the component, and the redraw happens at the top of the next frame. One blank frame is not worth a
 * framebuffer switch in the middle of the world.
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
     * How long an interface may go undrawn before an unseen {@code AUTOMATIC} one gives back its
     * picture, and before an editor's gives back everything.
     *
     * <p>⚠️ <b>Time, not frames.</b> It was twenty frames — a third of a second at 60 fps and a
     * seventh at 144 — so glancing away and back redrew every interface behind you.
     *
     * <p>⚠️ <b>Not a frozen picture, in a world.</b> {@code DISABLED} (or a manually redrawn one)
     * keeps showing the picture it has — redrawn on the next sighting, a frozen readout would come
     * back with fresh numbers — so it keeps it until its component stops. Any other is redrawn at
     * its next sighting regardless, which makes its picture a cache. {@code ENABLED} used to be kept
     * as well, while it was also redrawn out of sight; see {@link Live#redrawIfDueUnguarded}.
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
     * ({@code ESRenderTypes.worldUiTransparent} and {@code worldUiSolid}). A fresh name per picture
     * would add a render type to those caches for every entity that ever came into view, for the rest
     * of the session. Reusing names bounds them at the most pictures ever alive at once.
     */
    private static final ArrayDeque<ResourceLocation> FREE_TEXTURE_NAMES = new ArrayDeque<>();

    private static int frame;
    private static int nextTextureId;

    /**
     * What {@link WorldUIComponent#userWidget()} and the script nodes reach on this side — installed
     * as {@link WorldUIWidgets}' answer at client setup.
     *
     * <p>⚠️ Every method asks {@link #drawsHere} first. The install is process-wide, so in a
     * single-player world a script on the integrated server's copy of the tree reaches this too, and
     * building an interface for it would be the server thread writing the client's state.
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
            return live == null || live.modularUI == null ? null : new int[] {live.canvasWidth, live.canvasHeight};
        }

        @Override
        public boolean setWidget(WorldUIComponent component, @Nullable UI widget) {
            if (!drawsHere(component) || !component.isActive()) {
                return false;
            }
            LIVE.computeIfAbsent(component, Live::new).assigned = widget;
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
     * Whether this component's interface is this side's to build: a tree on a client entity, or an
     * editor's, and asked on the render thread that owns every interface here.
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
     * {@link WorldUIComponent#setWidget}.
     *
     * <p>⚠️ The drawer asked only about the reference, so an interface handed to a component that
     * names nothing was never drawn — while Unreal draws a widget set on a component with no class.
     */
    static boolean hasSomethingToShow(WorldUIComponent component) {
        if (!component.template().isEmpty()) {
            return true;
        }
        Live live = LIVE.get(component);
        return live != null && live.assigned != null;
    }

    /**
     * The live UI for a component the drawer is about to draw, registering the sighting.
     *
     * <p>Returns null until it has a picture — see the class note on the first frame.
     */
    @Nullable
    static Live seen(WorldUIComponent component) {
        Live live = LIVE.computeIfAbsent(component, Live::new);
        live.lastSeenFrame = frame;
        live.lastSeenNanos = System.nanoTime();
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
     * Redraws every picture that is due, and lets go of what nobody needs any more — see the class
     * note for the three rules.
     *
     * <p>Called once per frame, before the level is drawn.
     *
     * <p>⚠️ <b>All of it in one scope.</b> The main target is already bound here
     * ({@code Minecraft.runTick} binds it, then fires this), and making, resizing or destroying a
     * target binds framebuffer 0 on its way out — a new one clears itself, a destroyed one unbinds. The
     * level was then drawn into the window's own framebuffer on the frame a picture came or went, and
     * came out with half its passes missing: the frame a reticle was put up or taken down.
     */
    public static void renderFrame(float partialTick) {
        frame++;
        if (LIVE.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        try (var ignored = RenderTargetScope.capture()) {
            Iterator<Live> it = LIVE.values().iterator();
            while (it.hasNext()) {
                Live live = it.next();
                boolean unseen = now - live.lastSeenNanos > UNSEEN_NANOS_BEFORE_RELEASE;
                if (live.gone() || (unseen && live.isEditorTree())) {
                    live.release();
                    it.remove();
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
     * Drops everything — called for every frame there is no level, which is leaving the world.
     *
     * <p>A dimension change needs nothing of its own: the old level unloading destroys its trees, and
     * their components stopping is the first release rule.
     */
    public static void releaseAll() {
        // the same scope as renderFrame's: the screen drawn after this goes to the main target too
        try (var ignored = RenderTargetScope.capture()) {
            for (Live live : LIVE.values()) {
                live.release();
            }
        }
        LIVE.clear();
    }

    /** How many interfaces are alive. For tests and for the profiler overlay. */
    public static int liveCount() {
        return LIVE.size();
    }

    /**
     * How many of them hold a picture — an off-screen target. For tests: an interface kept while its
     * picture is given back is the difference between this and {@link #liveCount()}.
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

    /**
     * One component's interface, and the picture of it the quad samples.
     */
    static final class Live {

        private final WorldUIComponent component;

        /**
         * What the interface was built from — a {@link UITemplate}, a
         * {@link WorldUIProviders.Factory} or an {@link #assigned} {@link UI}. Compared by identity to
         * decide on a rebuild, so this is {@code Object} rather than fields that could all be set.
         */
        @Nullable
        private Object builtFrom;
        /**
         * An interface handed in by {@link WorldUIComponent#setWidget} — Unreal's {@code SetWidget} —
         * shown in place of whatever the reference names until another is set or this is cleared.
         * Lives and dies with this entry, as Unreal's widget does with its component.
         */
        @Nullable
        private UI assigned;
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

        // ---- the interface
        @Nullable
        private ModularUI modularUI;
        /** The draw size and the desired-size switch the interface was laid out for — a re-layout when either moves. */
        private int laidOutWidth;

        private int laidOutHeight;
        private boolean laidOutAtDesiredSize;
        /**
         * The canvas the interface actually got, in gui units.
         *
         * <p>Differs from the draw size under {@code drawAtDesiredSize}, and the quad is sized from
         * <b>this</b> — see {@link #canvasWidth()}.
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
         * The last frame and time something drew this. ⚠️ Not zero for "never": frame zero is a real
         * frame, and an interface a script built before anyone looked at it would count as seen on it.
         * The time starts at creation, so an editor's never-drawn one is let go of on the same timer.
         */
        private int lastSeenFrame = Integer.MIN_VALUE / 2;

        private long lastSeenNanos = System.nanoTime();
        /** The value of {@code component.redrawRequests()} at the last draw — see {@link #shouldRedraw}. */
        private int drawnRequests;
        /**
         * The two settings <b>baked into the picture</b> rather than applied when the quad is drawn:
         * the background colour, and the blend mode, which decides how that colour is cleared.
         */
        @Nullable
        private HDRColor drawnBackground;

        @Nullable
        private WorldUIBlendMode drawnBlendMode;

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
         * Whether this belongs to an editor's document or preview.
         *
         * <p>⚠️ Let go of whole a few seconds after it was last drawn, whatever its mode. Keeping an
         * interface while nobody looks is a promise to a running world — a readout frozen over a mob, a
         * value a script set — and a document or a preview is not one: rebuilt when it is next on
         * screen, it has lost nothing anybody could see. And an editor's trees are the ones that can
         * be abandoned whole. Closing the editor does not destroy its document, and a preview panel
         * goes with the editor without destroying its rig, so their components never stop; before
         * this, a {@code DISABLED} panel in a closed editor kept its framebuffer, its interface and the
         * whole document alive for the rest of the session.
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
         * Whether the interface is running — Unreal's {@code TickMode}: always, never, or while the
         * level pass reaches it.
         *
         * <p>⚠️ {@code AUTOMATIC}'s "seen" already accounts for the frustum, for
         * its draw distances and for the entity being tracked at all, because the drawer only
         * registers a sighting once it has decided to draw.
         */
        private boolean awake() {
            return switch (component.tickMode()) {
                case ENABLED -> true;
                case DISABLED -> false;
                case AUTOMATIC -> seenRecently();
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

        /** {@link WorldUIComponent#userWidget()}: the interface, built now if it has not been. */
        @Nullable
        private ModularUI userWidget() {
            try {
                return interfaceNow();
            } catch (Throwable throwable) {
                drawFailures = fail("build", drawFailures, throwable);
                return null;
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
            EntityStudio.LOGGER.error(
                    "[world-ui] '{}' failed to {} ({}/{})",
                    component.template().ref(),
                    what,
                    failures,
                    FAILURE_LIMIT,
                    throwable);
            if (failures < FAILURE_LIMIT) {
                return failures;
            }
            EntityStudio.LOGGER.error(
                    "[world-ui] putting '{}' aside until it changes",
                    component.template().ref());
            // what actually failed: a handed-in interface, when there is one — put aside the
            // reference's instead and the handed-in one would be rebuilt, and fail, every frame
            failedSource = assigned != null ? assigned : resolvedSource;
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
                resolvedSource = factory != null ? factory : ESAssets.client().get(ESAssetKinds.UI, ref);
            }
            return resolvedSource;
        }

        /**
         * The interface as the component describes it right now: built if there is none, built again
         * if what it comes from changed, laid out again if only its size did.
         *
         * <p>⚠️ <b>A new size is a new layout, not a new interface.</b> Unreal's {@code SetDrawSize}
         * keeps the widget; rebuilding here would throw away everything a script put in it the moment
         * anything resized it — a player's gui scale included, which only ever touches the picture.
         */
        @Nullable
        private ModularUI interfaceNow() {
            Object source = assigned != null ? assigned : source();
            if (source == null || source == failedSource) {
                // Gone, not on this machine, or put aside after failing. Drop what we had rather
                // than keep drawing a stale picture of it.
                release();
                return null;
            }
            failedSource = null;
            // ⚠️ Identity, not equality — see AssetSource. A source that handed back a fresh copy
            // each call would land here every check and rebuild the whole interface, losing every bit
            // of state an element holds.
            if (modularUI == null || builtFrom != source) {
                build(source);
            } else if (laidOutWidth != component.drawWidth()
                    || laidOutHeight != component.drawHeight()
                    || laidOutAtDesiredSize != component.drawAtDesiredSize()) {
                layOut(modularUI);
            }
            return modularUI;
        }

        private void build(Object source) {
            release();
            // Where the tree comes from is the one thing that differs between a library asset, an
            // interface built in code and one handed in; everything after this line is identical.
            UI ui = source instanceof UI given
                    ? given
                    : source instanceof WorldUIProviders.Factory factory
                            ? factory.create(component)
                            : ((UITemplate) source).createUI();
            if (ui == null) {
                return;
            }
            this.builtFrom = source;
            ModularUI built = ModularUI.of(ui, Minecraft.getInstance().player);
            // Ticked by WorldUIs.tick() on the client tick instead — see there.
            built.setTickWhileRending(false);
            this.modularUI = built;
            layOut(built);
        }

        /** Lays the interface out at the component's draw size — the picture follows at its next draw. */
        private void layOut(ModularUI ui) {
            this.laidOutWidth = component.drawWidth();
            this.laidOutHeight = component.drawHeight();
            this.laidOutAtDesiredSize = component.drawAtDesiredSize();
            ui.init(laidOutWidth, laidOutHeight);
            this.canvasWidth = laidOutWidth;
            this.canvasHeight = laidOutHeight;
            this.ready = false;
        }

        private void redrawIfDueUnguarded(float partialTick) {
            ModularUI ui = interfaceNow();
            if (ui == null) {
                return;
            }
            // ⚠️ A picture is only drawn for something drawn on the last frame, whatever the tick
            // mode. ENABLED used to be let through, on the reading that "always runs" covers the
            // picture too — but the picture has no reader except the quad, so an ENABLED health bar
            // on every mob out of sight was a render into a texture per mob per frame, for nobody.
            // Unreal's default draws the same line (TickWhenOffscreen false: ShouldDrawWidget skips a
            // widget not rendered in the last half second). What ENABLED keeps is the interface
            // running, on the tick clock; a request made meanwhile is drawn at the next sighting.
            if (!seenRecently()) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            double guiScale = minecraft.getWindow().getGuiScale();
            ensurePicture(minecraft, guiScale);
            if (!shouldRedraw()) {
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
                ui.tick();
            }
            draw(minecraft, partialTick, guiScale);
            // Measured after every draw, and drawn again at once if it changed, so the quad never
            // samples a target the resize has just replaced.
            if (fitToDesiredSize(guiScale)) {
                draw(minecraft, partialTick, guiScale);
            }
            ready = true;
        }

        /**
         * A target the size of the canvas at this gui scale — made if there is none, resized if the
         * canvas or the scale moved. Either way what is in it is no longer a picture of anything.
         */
        private void ensurePicture(Minecraft minecraft, double guiScale) {
            int width = toTexels(canvasWidth, guiScale);
            int height = toTexels(canvasHeight, guiScale);
            if (surface == null) {
                // ⚠️ The window handle and screen size are the game's own: they are what LDLib2 uses
                // to answer cursor and key queries, and a world UI takes no input, so lying about them
                // would only make a future interaction pass wrong in a hard-to-see way.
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
            currentSurface.resize(
                    texelWidth,
                    texelHeight,
                    minecraft.getWindow().getScreenWidth(),
                    minecraft.getWindow().getScreenHeight());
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
                    // No mouse: a world UI is not hit-tested yet, and Integer.MAX_VALUE is how
                    // ModularHudLayer says "the pointer is nowhere near this".
                    ui.getWidget().render(graphics, Integer.MAX_VALUE, Integer.MAX_VALUE, partialTick, currentSurface);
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
            uprightCurrent = false;
        }

        /** {@link WorldUIComponent#renderTarget()}: the upright copy, once there is one that is current. */
        @Nullable
        private ResourceLocation askUpright() {
            uprightAskedFrame = frame;
            uprightAskedNanos = System.nanoTime();
            return uprightCurrent ? uprightName : null;
        }

        /**
         * Keeps a copy of the picture <b>the right way up</b> while something draws with it.
         *
         * <p>⚠️ The picture is a framebuffer, whose first row is the bottom of the image, so it is
         * upside down next to every texture a mesh samples — the quad here compensates with
         * {@code 1 - v}, a mesh's UVs cannot. Unreal's {@code GetRenderTarget} hands out a texture
         * the right way up, so this does too: one {@code glBlitFramebuffer} with the rows reversed,
         * after each redraw, only while asked for, let go of like the picture when nobody has asked
         * for a few seconds.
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
            // ⚠️ Allocating in the scope too: a new or resized target clears itself, which binds it and
            // then unbinds to framebuffer 0 — not to whatever was bound before.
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
         * Clears the canvas to the background colour, as the blend mode wants it stored.
         *
         * <p>⚠️ Transparent by default, unlike {@code ModularUIWindow}'s opaque black: this one is
         * composited onto the world, so the parts the interface did not draw have to disappear rather
         * than become a black rectangle floating over a mob's head.
         */
        private static void clearCanvas(HDRColor background, WorldUIBlendMode blendMode) {
            Vector4f color = background.toVector4f();
            float r = color.x;
            float g = color.y;
            float b = color.z;
            float a = Math.max(0f, Math.min(1f, color.w));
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
         * Whether this frame is one the picture should be drawn again on.
         *
         * <p>A target with no picture in it is never gated — every switch below is about <i>not
         * redrawing</i> a picture, not about not having one.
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
            if (!component.backgroundColor().equals(drawnBackground) || component.blendMode() != drawnBlendMode) {
                return true;
            }
            if (component.manuallyRedraw() || !awake()) {
                return false;
            }
            float interval = component.redrawInterval();
            return interval <= 0f || System.nanoTime() - lastRedrawNanos >= (long) (interval * 1_000_000_000L);
        }

        /**
         * Lets go of the picture: the target and the texture name.
         *
         * <p>⚠️ The name is released from the texture manager <b>before</b> the surface is
         * destroyed, so nothing can sample a deleted attachment through it in between — and handed
         * back to {@link #FREE_TEXTURE_NAMES} for the next picture.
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
            releasePicture();
            if (modularUI != null) {
                modularUI.onRemoved();
                modularUI = null;
            }
            builtFrom = null;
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
        public void load(ResourceManager resourceManager) {}

        @Override
        public void releaseId() {
            this.id = -1;
        }

        @Override
        public void close() {}
    }
}
