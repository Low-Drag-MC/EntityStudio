package com.lowdragmc.entitystudio.client.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumberMotion;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumberPresets;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbers;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.Transform2D;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;

/**
 * The local player's damage numbers (doc 87 §22), drawn on the screen: one interface over the whole of it, each number
 * shown an instance of its {@link DamageNumbersComponent#ui} in it, placed each frame where its point in the world
 * lands with the matrices the level was drawn with — so it stays where the blow landed, not on the body — and moved,
 * scaled and faded by the component's motion. Moved and scaled each frame, not laid out; every number drawn together.
 * Like a name tag, they show through walls; under F1, none.
 *
 * <p>An instance whose number is over is kept for the next, by the interface it came from: a flurry of blows builds
 * nothing after the first few.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class DamageNumbersView {

    public static final ResourceLocation LAYER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "damage_numbers");

    /**
     * The built-in look's stylesheet: the bars' digits at twice their size, white; by kind in colour; on the player's
     * own body red; a critical hit gold and a size larger; a heal green. Words in Minecraft's own font, at twice its
     * size as the digits are: the digits' font has no letters. Blocked, parried and immune grey.
     */
    static final String DIGITS_STYLE =
            """
            .number { font: es:bar_digits; font-size: 18; text-color: #FFFFFF; text-shadow: false; }
            .words { font: minecraft:default; }
            .fire { text-color: #FF8A3D; }
            .frost { text-color: #8FD6FF; }
            .lightning { text-color: #E6DCFF; }
            .poison { text-color: #5DBE3A; }
            .magic { text-color: #D07CFF; }
            .taken { text-color: #FF5050; }
            .crit { font-size: 27; text-color: #FFD23C; }
            .heal { text-color: #8CFF6C; }
            .blocked, .parried, .immune { text-color: #D8D8D8; }
            """;

    /** Full size up to this many blocks away, smaller further out, as the bars over heads. */
    static final float FULL_SIZE_WITHIN = 8f;

    static final float MIN_SCALE = 0.5f;

    /** Seconds a number another hit has just added to jumps for, and how much larger it starts. */
    static final float BUMP = 0.1f;

    static final float BUMP_SCALE = 1.6f;

    private static final int SOURCE_CHECK_FRAMES = 60;

    /** At most this many instances of one interface are kept for reuse. */
    private static final int POOLED = 64;

    /** Where the interface is told the pointer is: nowhere it could reach ({@code ComponentUI.NO_POINTER}). */
    private static final int NO_POINTER = Integer.MAX_VALUE - 1;

    private static final List<Live> LIVE = new ArrayList<>();
    private static final Map<Object, ArrayDeque<Built>> POOL = new IdentityHashMap<>();
    private static final Map<String, Source> SOURCES = new HashMap<>();
    private static final List<Drawn> DRAWN = new ArrayList<>();

    /**
     * Interfaces that failed to build, tick or draw: not tried again, the built-in drawn instead, until another is
     * loaded or the player changes.
     */
    private static final Set<Object> BROKEN = Collections.newSetFromMap(new IdentityHashMap<>());

    private static final Vector4f CLIP = new Vector4f();
    private static final float[] MOTION = new float[4];
    private static final RandomSource RANDOM = RandomSource.create();

    @Nullable
    private static ModularUI modularUI;

    @Nullable
    private static UIElement root;

    private static int laidOutWidth = -1;
    private static int laidOutHeight = -1;
    private static int frame;
    private static int tickFailures;
    private static int drawFailures;

    /** Whether what is drawn is noted for a test to read: from the first time one asks, not before. */
    private static boolean noting;

    private DamageNumbersView() {}

    /** A UI reference found: a {@link UIProviders.Factory}, a {@link UITemplate}. */
    private record Source(Object found, int frame) {}

    /** For tests: one number drawn on the last frame — its text, classes, middle on the screen, scale and fade. */
    public record Drawn(String text, String classes, float x, float y, float scale, float alpha) {}

    /** An instance of an interface, and the number elements in it. */
    private static final class Built {
        final Object source;
        final UIElement content;
        final List<DamageNumberElement> numbers = new ArrayList<>(1);

        /** The instance and its number elements, and the classes each was given that it did not have of its own. */
        final List<UIElement> dressed = new ArrayList<>(2);

        final List<List<String>> added = new ArrayList<>(2);

        /** Where its middle goes this frame, GUI pixels, how big it is drawn, its place in the stack, the GUI scale. */
        float atX;

        float atY;
        float scale = 1f;
        int order;
        double guiScale = 1;

        Built(Object source, UIElement content) {
            this.source = source;
            this.content = content;
        }
    }

    /** One number up. */
    private static final class Live {
        final DamageNumbersComponent viewer;
        final int body;
        final double x;
        final double y;
        final double z;
        final String text;
        final String classes;
        final float jitter;
        final float side;
        final double born;
        float amount;
        double lastAdded;
        Component shown;

        /** Where it lands this frame, GUI pixels, and its size for the distance; not placed when behind the camera. */
        boolean placed;

        float screenX;
        float screenY;
        float distanceScale = 1f;

        @Nullable
        Built built;

        Live(DamageNumbersComponent viewer, DamageNumbers.Pop pop, double now) {
            this.viewer = viewer;
            this.body = pop.body();
            this.x = pop.x();
            this.y = pop.y();
            this.z = pop.z();
            this.text = pop.text();
            this.classes = pop.classes();
            this.amount = pop.amount();
            float spread = viewer.spread();
            this.jitter = spread <= 0f ? 0f : (RANDOM.nextFloat() * 2f - 1f) * spread;
            this.side = RANDOM.nextBoolean() ? 1f : -1f;
            this.born = now;
            this.lastAdded = now;
            this.shown = words();
        }

        Component words() {
            return text.isEmpty()
                    ? Component.literal(DamageNumbers.format(amount, viewer.decimals(), has(DamageNumbers.HEAL)))
                    : Component.translatable(text);
        }

        boolean has(String name) {
            for (String each : classes.split(" ")) {
                if (each.equals(name)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The built-in look; and where the component's numbers arrive, from the client's component setup. */
    public static void register() {
        UIProviders.register(DamageNumberPresets.DIGITS, component -> digits());
        DamageNumbersComponent.installView(DamageNumbersView::show);
    }

    /** On the mod bus: under every other layer, as the bars over heads are. */
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerBelowAll(LAYER, DamageNumbersView::render);
    }

    static UI digits() {
        UIElement root = new UIElement();
        DamageNumberElement number = new DamageNumberElement();
        number.addClass("number");
        root.addChild(number);
        // parsed once and shared by every instance, as a template's sheets are (StylesheetManager)
        if (digitsStyle == null) {
            digitsStyle = Stylesheet.parse(DIGITS_STYLE);
        }
        return UI.of(root, digitsStyle);
    }

    @Nullable
    private static Stylesheet digitsStyle;

    /** Nanoseconds the game has stood paused, and since when it stands paused now, or 0. */
    private static long pausedFor;

    private static long pausedSince;

    /**
     * Seconds on a clock that stops while a single player game is paused, as the world does: a number does not rise and
     * go while nobody can see the game move.
     */
    static double now() {
        long nanos = Util.getNanos();
        boolean paused = Minecraft.getInstance().isPaused();
        if (paused && pausedSince == 0L) {
            pausedSince = nanos;
        } else if (!paused && pausedSince != 0L) {
            pausedFor += nanos - pausedSince;
            pausedSince = 0L;
        }
        long stood = pausedFor + (pausedSince == 0L ? 0L : nanos - pausedSince);
        return (nanos - stood) / 1.0E9;
    }

    /** A number for the local player, from their component: added to the one it merges with, or shown on its own. */
    static void show(DamageNumbersComponent viewer, DamageNumbers.Pop pop) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || viewer.hostEntity() != minecraft.player) {
            return;
        }
        double now = now();
        float merge = viewer.mergeSeconds();
        if (merge > 0f && pop.isNumber()) {
            for (Live live : LIVE) {
                if (live.body == pop.body()
                        && live.text.isEmpty()
                        && live.classes.equals(pop.classes())
                        && live.viewer == viewer
                        && now - live.lastAdded <= merge) {
                    live.amount += pop.amount();
                    live.lastAdded = now;
                    live.shown = live.words();
                    return;
                }
            }
        }
        while (LIVE.size() >= viewer.maxShown()) {
            recycle(LIVE.remove(0));
        }
        LIVE.add(new Live(viewer, pop, now));
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || IrisCompat.isShadowPass()
                || event.getCamera() != Minecraft.getInstance().gameRenderer.getMainCamera()
                || LIVE.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Vec3 eye = event.getCamera().getPosition();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        Matrix4f modelView = event.getModelViewMatrix();
        Matrix4f projection = event.getProjectionMatrix();
        for (Live live : LIVE) {
            Vector4f clip = CLIP.set((float) (live.x - eye.x), (float) (live.y - eye.y), (float) (live.z - eye.z), 1f);
            modelView.transform(clip);
            projection.transform(clip);
            // as WorldBars.project: nearer the eye's plane than this is not in front of it
            live.placed = clip.w > 1.0E-4f;
            if (live.placed) {
                live.screenX = (clip.x / clip.w * 0.5f + 0.5f) * width;
                live.screenY = (0.5f - clip.y / clip.w * 0.5f) * height;
                double distance = Math.sqrt((live.x - eye.x) * (live.x - eye.x)
                        + (live.y - eye.y) * (live.y - eye.y)
                        + (live.z - eye.z) * (live.z - eye.z));
                live.distanceScale = live.viewer.shrinksWithDistance() ? scale(distance) : 1f;
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        // the interface holds the player it was made for: a respawn or a portal makes a new one
        if (modularUI != null && modularUI.player != minecraft.player) {
            release();
        }
        ModularUI ui = modularUI;
        if (ui != null) {
            try {
                ui.tick();
                tickFailures = 0;
            } catch (Throwable throwable) {
                tickFailures = fail("tick", tickFailures, throwable);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        release();
    }

    /** For tests: the numbers up now, drawn or not. */
    public static int liveCount() {
        return LIVE.size();
    }

    /** For tests: what was drawn on the last frame, oldest first; noted from the first time this or clear is asked. */
    public static List<Drawn> drawn() {
        noting = true;
        return List.copyOf(DRAWN);
    }

    /** For tests: takes every number down, and notes what is drawn from now on. */
    public static void clear() {
        noting = true;
        for (Live live : LIVE) {
            recycle(live);
        }
        LIVE.clear();
        DRAWN.clear();
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        DRAWN.clear();
        frame++;
        Minecraft minecraft = Minecraft.getInstance();
        if (LIVE.isEmpty()) {
            return;
        }
        double now = now();
        ModularUI ui = modularUI(graphics.guiWidth(), graphics.guiHeight());
        double guiScale = minecraft.getWindow().getGuiScale();
        boolean hidden = minecraft.options.hideGui;
        int order = 0;
        for (int i = 0; i < LIVE.size(); i++) {
            Live live = LIVE.get(i);
            float life = life(live, now);
            if (life >= 1f || live.viewer.hostEntity() != minecraft.player) {
                recycle(live);
                LIVE.remove(i--);
                continue;
            }
            if (!live.placed || hidden) {
                hide(live);
                continue;
            }
            Built built = ensureBuilt(live);
            if (built == null) {
                continue;
            }
            DamageNumberMotion motion = live.viewer.getMotion();
            boolean holding = holding(live, now);
            if (holding) {
                MOTION[0] = 0f;
                MOTION[1] = 0f;
                MOTION[2] = bump((float) (now - live.lastAdded));
                MOTION[3] = 1f;
            } else {
                motion.sample(life, live.viewer.travel(), live.side, MOTION);
                // a jump still going when the hold ends, a short Merge Seconds, finishes rather than stopping short
                if (live.viewer.mergeSeconds() > 0f && live.text.isEmpty() && now - live.lastAdded < BUMP) {
                    MOTION[2] *= bump((float) (now - live.lastAdded));
                }
            }
            float distanceScale = live.distanceScale;
            float scale = MOTION[2] * distanceScale * live.viewer.scale();
            float atX = live.screenX + (live.jitter + MOTION[0]) * distanceScale;
            float atY = live.screenY + MOTION[1] * distanceScale;
            UIElement content = built.content;
            for (DamageNumberElement number : built.numbers) {
                if (!number.getText().equals(live.shown)) {
                    number.setText(live.shown);
                }
                number.setFade(MOTION[3]);
            }
            content.setDisplay(true);
            built.atX = atX;
            built.atY = atY;
            built.scale = scale;
            built.order = order++;
            built.guiScale = guiScale;
            place(built);
            if (noting) {
                DRAWN.add(new Drawn(live.shown.getString(), live.classes, atX, atY, scale, MOTION[3]));
            }
        }
        if (LIVE.isEmpty()) {
            return;
        }
        graphics.flush();
        GuiGraphics own = new GuiGraphics(minecraft, graphics.bufferSource());
        own.pose().last().pose().set(graphics.pose().last().pose());
        try (var ignored = ModularUI.scopedActive(ui)) {
            ui.getWidget().render(own, NO_POINTER, NO_POINTER, delta.getGameTimeDeltaPartialTick(false));
            own.flush();
            drawFailures = 0;
        } catch (Throwable throwable) {
            RenderSystem.disableScissor();
            try {
                own.flush();
            } catch (Throwable ignored) {
                // the draw already failed and is logged; what it left batched is lost
            }
            drawFailures = fail("draw", drawFailures, throwable);
        }
        RenderSystem.clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * How far through its life a number is, {@code 0..1}: from when it popped; or, while hits add up to it, held at the
     * start of its motion and going on past its arrival once they stop.
     */
    static float life(Live live, double now) {
        float duration = Math.max(0.05f, live.viewer.duration());
        float merge = live.viewer.mergeSeconds();
        if (merge <= 0f || !live.text.isEmpty()) {
            return (float) ((now - live.born) / duration);
        }
        double moving = now - (live.lastAdded + merge);
        if (moving < 0) {
            return 0f;
        }
        return live.viewer.getMotion().resumeAt() + (float) (moving / duration);
    }

    private static boolean holding(Live live, double now) {
        float merge = live.viewer.mergeSeconds();
        return merge > 0f && live.text.isEmpty() && now < live.lastAdded + merge;
    }

    /** A number just added to: large, back to its size over {@link #BUMP}. */
    static float bump(float since) {
        if (!(since < BUMP) || since < 0f) {
            return 1f;
        }
        return BUMP_SCALE - (BUMP_SCALE - 1f) * since / BUMP;
    }

    /** Full size up close, smaller further out, down to {@link #MIN_SCALE}. */
    static float scale(double distance) {
        return (float) Math.max(MIN_SCALE, Math.min(1.0, FULL_SIZE_WITHIN / Math.max(distance, 1e-3)));
    }

    @Nullable
    private static Built ensureBuilt(Live live) {
        Object source = source(live.viewer.ui().ref());
        if (BROKEN.contains(source)) {
            source = UIProviders.get(DamageNumberPresets.DIGITS);
            if (source == null || BROKEN.contains(source)) {
                return null;
            }
        }
        if (live.built != null && live.built.source == source) {
            return live.built;
        }
        recycleBuilt(live);
        ArrayDeque<Built> pooled = POOL.get(source);
        Built built = pooled == null ? null : pooled.pollLast();
        if (built == null) {
            built = build(live, source);
            if (built == null) {
                return null;
            }
        }
        dress(built, live);
        live.built = built;
        return built;
    }

    /**
     * The number's text, and its classes on the instance and its number elements: those its last number was given taken
     * off, but not one the interface gave the element itself.
     */
    private static void dress(Built built, Live live) {
        String[] classes =
                live.classes.isBlank() ? new String[0] : live.classes.trim().split("\\s+");
        for (int i = 0; i < built.dressed.size(); i++) {
            UIElement element = built.dressed.get(i);
            List<String> added = built.added.get(i);
            for (String each : added) {
                element.removeClass(each);
            }
            added.clear();
            for (String each : classes) {
                if (!element.hasClass(each)) {
                    element.addClass(each);
                    added.add(each);
                }
            }
        }
        for (DamageNumberElement number : built.numbers) {
            number.setText(live.shown);
            number.setFade(1f);
        }
    }

    @Nullable
    private static Built build(Live live, Object source) {
        UI made;
        try {
            made = source instanceof UIProviders.Factory factory
                    ? factory.create(live.viewer)
                    : ((UITemplate) source).createUI();
        } catch (Throwable throwable) {
            BROKEN.add(source);
            EntityStudio.LOGGER.error(
                    "[damage numbers] failed to build {}; the built-in is drawn instead",
                    live.viewer.ui().ref(),
                    throwable);
            return null;
        }
        if (made == null) {
            BROKEN.add(source);
            return null;
        }
        if (root == null) {
            return null;
        }
        UIElement own = made.rootElement;
        // the UI's own stylesheets reach its own elements alone, and go with them
        for (Stylesheet sheet : made.stylesheets) {
            own.addLocalStylesheet(sheet);
        }
        // shown, hidden and placed by a holder of ours, so the interface's own root keeps the display it was given
        UIElement content = new UIElement();
        content.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(0);
            layout.top(0);
        });
        content.addChild(own);
        Built built = new Built(source, content);
        collect(own, built.numbers);
        built.dressed.add(own);
        built.added.add(new ArrayList<>(4));
        for (DamageNumberElement number : built.numbers) {
            if (number != own) {
                built.dressed.add(number);
                built.added.add(new ArrayList<>(4));
            }
        }
        // its middle is known once laid out, and again whenever its size changes: placed then, before it is drawn
        content.addEventListener(UIEvents.LAYOUT_CHANGED, event -> place(built));
        root.addChild(content);
        return built;
    }

    /**
     * Its middle on its point, on whole pixels of the screen, so a pixel font stays sharp at its own size: from its size
     * as last laid out.
     */
    private static void place(Built built) {
        UIElement content = built.content;
        double guiScale = built.guiScale;
        float x = (float) (Math.round((built.atX - content.getSizeWidth() / 2f) * guiScale) / guiScale);
        float y = (float) (Math.round((built.atY - content.getSizeHeight() / 2f) * guiScale) / guiScale);
        float scale = built.scale;
        int order = built.order;
        content.style(style -> style.transform2D(
                        new Transform2D().translate(x, y).scale(scale).pivot(0.5f, 0.5f))
                .zIndex(order));
    }

    private static void collect(UIElement element, List<DamageNumberElement> into) {
        if (element instanceof DamageNumberElement number) {
            into.add(number);
        }
        for (UIElement child : element.getChildren()) {
            collect(child, into);
        }
    }

    private static void hide(Live live) {
        if (live.built != null) {
            live.built.content.setDisplay(false);
        }
    }

    /** Its instance kept for the next number from the same interface. */
    private static void recycle(Live live) {
        recycleBuilt(live);
    }

    private static void recycleBuilt(Live live) {
        Built built = live.built;
        live.built = null;
        if (built == null) {
            return;
        }
        built.content.setDisplay(false);
        if (root == null) {
            return;
        }
        ArrayDeque<Built> pooled =
                named(built.source) ? POOL.computeIfAbsent(built.source, key -> new ArrayDeque<>()) : null;
        if (pooled != null && pooled.size() < POOLED && built.content.getParent() == root) {
            pooled.addLast(built);
        } else {
            root.removeChild(built.content);
        }
    }

    /** Whether a reference still names {@code source}, or it is the built-in. */
    private static boolean named(Object source) {
        if (source == UIProviders.get(DamageNumberPresets.DIGITS)) {
            return true;
        }
        for (Source each : SOURCES.values()) {
            if (each.found() == source) {
                return true;
            }
        }
        return false;
    }

    /**
     * What a UI reference names, a library one looked at again only now and then; one nothing answers to, or none, is
     * the built-in.
     */
    private static Object source(String ref) {
        Source known = SOURCES.get(ref);
        if (known != null && frame - known.frame() < SOURCE_CHECK_FRAMES) {
            return known.found();
        }
        Object found = UIProviders.get(ref);
        if (found == null && !ref.isEmpty()) {
            found = known == null
                    ? ESAssets.client().get(ESAssetKinds.UI, ref)
                    : ESAssets.client().getKnown(ESAssetKinds.UI, ref);
        }
        if (found == null) {
            found = UIProviders.get(DamageNumberPresets.DIGITS);
        }
        SOURCES.put(ref, new Source(found, frame));
        if (known != null && known.found() != found) {
            forget(known.found());
        }
        return found;
    }

    /**
     * An interface no reference names any more — loaded again, or the reference now names another: the instances kept
     * of it go, and a failure to build it is forgotten. Those still up go when their numbers do.
     */
    private static void forget(Object source) {
        if (named(source)) {
            return;
        }
        BROKEN.remove(source);
        ArrayDeque<Built> pooled = POOL.remove(source);
        if (pooled != null && root != null) {
            for (Built built : pooled) {
                root.removeChild(built.content);
            }
        }
    }

    private static ModularUI modularUI(int width, int height) {
        ModularUI ui = modularUI;
        if (ui == null) {
            UIElement screen = new UIElement();
            screen.layout(layout -> {
                layout.widthPercent(100);
                layout.heightPercent(100);
            });
            ui = ModularUI.of(UI.of(screen), Minecraft.getInstance().player);
            // ticked on the client tick, as a HUD is
            ui.setTickWhileRending(false);
            modularUI = ui;
            root = screen;
            laidOutWidth = -1;
        }
        if (laidOutWidth != width || laidOutHeight != height) {
            ui.init(width, height);
            laidOutWidth = width;
            laidOutHeight = height;
        }
        return ui;
    }

    /**
     * A tick or a draw threw. The project's own interfaces up now are taken for the cause: each is marked broken — the
     * built-in drawn in its place from the next frame, as for one that failed to build — logged once, and its instances
     * taken down. With the built-in alone up, it is logged, and on the second in a row the interface is let go of, every
     * number with it, so one that fails every frame is not drawn again. Ticking and drawing are counted apart: a tick
     * that fails is not forgiven by a draw that works.
     */
    private static int fail(String what, int before, Throwable throwable) {
        Object builtIn = UIProviders.get(DamageNumberPresets.DIGITS);
        boolean blamed = false;
        for (Live live : LIVE) {
            Built built = live.built;
            if (built != null && built.source != builtIn) {
                blamed = true;
                if (BROKEN.add(built.source)) {
                    EntityStudio.LOGGER.error(
                            "[damage numbers] {} failed to {}; the built-in is drawn instead",
                            live.viewer.ui().ref(),
                            what,
                            throwable);
                }
            }
        }
        if (blamed) {
            takeDownBroken();
            return 0;
        }
        int failures = before + 1;
        EntityStudio.LOGGER.error("[damage numbers] failed to {} ({}/2)", what, failures, throwable);
        if (failures < 2) {
            return failures;
        }
        // the broken stay broken: forgetting them would have them fail again, and this again
        release(false);
        return 0;
    }

    /** Every instance of an interface marked broken, up or kept for reuse, out of the screen. */
    private static void takeDownBroken() {
        for (Live live : LIVE) {
            Built built = live.built;
            if (built != null && BROKEN.contains(built.source)) {
                live.built = null;
                if (root != null) {
                    root.removeChild(built.content);
                }
            }
        }
        for (Object broken : BROKEN) {
            ArrayDeque<Built> pooled = POOL.remove(broken);
            if (pooled != null && root != null) {
                for (Built built : pooled) {
                    root.removeChild(built.content);
                }
            }
        }
    }

    /** Everything let go of: the player changed, or they left the world. */
    private static void release() {
        release(true);
    }

    /** @param forgetBroken whether interfaces that failed are tried again — not when this is a failure's own doing */
    private static void release(boolean forgetBroken) {
        ModularUI removed = modularUI;
        modularUI = null;
        root = null;
        for (Live live : LIVE) {
            live.built = null;
        }
        LIVE.clear();
        POOL.clear();
        SOURCES.clear();
        if (forgetBroken) {
            BROKEN.clear();
        }
        DRAWN.clear();
        laidOutWidth = -1;
        laidOutHeight = -1;
        tickFailures = 0;
        drawFailures = 0;
        if (removed != null) {
            try {
                removed.onRemoved();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error("[damage numbers] failed while being let go of", throwable);
            }
        }
    }
}
