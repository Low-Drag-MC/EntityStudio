package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.DefaultValue;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.Nullable;

/**
 * Draws a <b>user interface in the world</b>, at its object's transform — Unreal's
 * {@code UWidgetComponent} in {@code EWidgetSpace::World}, Unity's {@code Canvas} in
 * {@code RenderMode.WorldSpace}.
 *
 * <p>It is a thing in the scene: it has a real size in blocks, it gets smaller as you walk away,
 * and it can be hidden behind a wall. That is what separates it from a HUD overlay, which keeps a
 * constant pixel size and is never occluded. Both engines put the two behind one component and a
 * mode enum ({@code EWidgetSpace}, {@code Canvas.renderMode}); this one does <b>world space only</b>
 * and carries no such enum, because the screen-space path shares nothing with it but a handful of
 * data fields — in Unreal it produces no scene proxy, no material, no body setup and no bounds —
 * and a second component can be judged against real code when there is some.
 *
 * <h2>This class holds no UI</h2>
 *
 * <p>Only a reference and the numbers that place it. The live {@code ModularUI} and the off-screen
 * target it is drawn into are client-side state held against this instance in
 * {@code client/prefab/WorldUIs}, and for a harder reason than style: {@code ArchitectureGuardTest}
 * forbids anything under {@code runtime} from referencing {@code net.minecraft.client} or
 * {@code blaze3d}, and a dedicated server loads this class. What is here reaches that state through
 * {@link WorldUIWidgets} — {@link #userWidget()} is Unreal's {@code GetUserWidgetObject}.
 *
 * <p>That split is also why this is an ordinary two-sided component rather than a
 * {@code clientOnly()} one, matching {@link MeshRendererComponent}: a server has to know an object
 * carries a UI, how big it is and where it hangs — which is exactly what a hit query against an
 * interactive world UI will need — it merely has no drawing code to load. Unreal draws the same
 * line, keeping {@code UWidgetComponent} on the server and guarding its renderer with
 * {@code !IsRunningDedicatedServer()}.
 *
 * <h2>Data is not this component's business</h2>
 *
 * <p>Nothing here replicates, and that is Unreal's model rather than a shortcut: neither
 * {@code UUserWidget} nor {@code UWidgetComponent} mentions replication anywhere. Gameplay state
 * reaches the client through the entity and through per-field component replication (doc 20), and
 * the UI reads it there. A health bar over a mob reads the health vanilla already sent.
 *
 * <h2>From a script</h2>
 *
 * <p>Its settings are script properties and its calls script functions (doc 47) — what Unreal's
 * {@code UWidgetComponent} exposes to Blueprint. ⚠️ None of them replicates, as none of Unreal's does: they
 * are drawing instructions and only a client draws, so a server-side script that sets one changes a copy
 * nothing looks at.
 */
@ScriptClass(category = "es_world_ui")
public class WorldUIComponent extends ESComponent {

    public static final String TYPE = "world_ui";

    /** What to draw. A {@code UITemplate} from the library — see {@code UIResource}. */
    @Configurable(name = "es.ui.template", tips = "es.ui.template.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef template = AssetRef.EMPTY;

    /**
     * The UI's canvas, in interface pixels — Unreal's {@code DrawSize}.
     *
     * <p>⚠️ Not a size in blocks. This is how large the UI thinks it is while it lays itself out;
     * {@link #pixelsPerBlock} turns that into a size in the world. Raising it at the same
     * {@code pixelsPerBlock} gives layout more room and makes the panel <b>bigger</b> — not sharper:
     * the picture is this times the player's GUI scale, so its texels per block are
     * {@code pixelsPerBlock × guiScale} whatever this is. (This said "sharper" until the question of
     * what decides the resolution was actually asked.)
     */
    @Configurable(name = "es.ui.draw_width", tips = "es.ui.draw_size.tips")
    @ConfigNumber(range = {1, 1024})
    @ScriptProperty(readOnly = true, getter = "drawWidth")
    private int drawWidth = 64;

    /** The canvas's height, in interface pixels — the other half of {@link #drawWidth}. */
    @Configurable(name = "es.ui.draw_height", tips = "es.ui.draw_size.tips")
    @ConfigNumber(range = {1, 1024})
    @ScriptProperty(readOnly = true, getter = "drawHeight")
    private int drawHeight = 16;

    /**
     * Size the canvas to what the interface measures, rather than to the two fields above —
     * Unreal's {@code bDrawAtDesiredSize}, re-measured on every draw as Unreal does, so a plate
     * whose width is the name's width grows with a longer name.
     *
     * <p>⚠️ Needs a root that has a size of its own — content-sized or fixed. One sized in percent
     * of the canvas measures as the canvas, and nothing changes.
     */
    @Configurable(name = "es.ui.draw_at_desired_size", tips = "es.ui.draw_at_desired_size.tips")
    @ScriptProperty(getter = "drawAtDesiredSize", setter = "setDrawAtDesiredSize")
    private boolean drawAtDesiredSize = false;

    /**
     * Where the object's origin sits on the canvas, {@code 0..1} — Unreal's {@code Pivot}.
     *
     * <p>⚠️ An <b>alignment</b>, not an offset: {@code (0.5, 1)} puts the bottom edge centre on the
     * origin, which is what something floating above a head wants. Unreal's default is
     * {@code (0.5, 0.5)} and so is this one, so that a UI first dropped on an object straddles it
     * rather than vanishing to one side.
     */
    @Configurable(name = "es.ui.pivot_x", tips = "es.ui.pivot.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    @ScriptProperty(readOnly = true, getter = "pivotX")
    private float pivotX = 0.5f;

    /** Where the object's origin sits on the canvas, top to bottom, {@code 0..1} — the other half of {@link #pivotX}. */
    @Configurable(name = "es.ui.pivot_y", tips = "es.ui.pivot.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    @ScriptProperty(readOnly = true, getter = "pivotY")
    private float pivotY = 0.5f;

    /**
     * How many interface pixels span one block — the scale between the canvas and the world.
     *
     * <p>⚠️ <b>Unreal needs no such number</b>: there one unit is one centimetre, so {@code DrawSize}
     * already is a size in the world. Here the two spaces are unrelated and something has to bridge
     * them.
     *
     * <p>The default is vanilla's: a name tag is drawn at {@code poseStack.scale(0.025F, -0.025F, 0.025F)}, which
     * is one pixel to a fortieth of a block. A UI authored at this value therefore matches the size
     * of the text floating over a player, which is the one reference point every Minecraft player
     * already has.
     */
    @Configurable(name = "es.ui.pixels_per_block", tips = "es.ui.pixels_per_block.tips")
    @ConfigNumber(range = {1, 512}, wheel = 1)
    @ScriptProperty(getter = "pixelsPerBlock", setter = "setPixelsPerBlock")
    private float pixelsPerBlock = 40f;

    /** Which way it faces — see {@link WorldUIFacing}. */
    @Configurable(name = "es.ui.facing", tips = "es.ui.facing.tips")
    @ScriptProperty(getter = "facing", setter = "setFacing")
    private WorldUIFacing facing = WorldUIFacing.BILLBOARD;

    /**
     * Whether a wall in front of it hides it.
     *
     * <p>⚠️ <b>Beyond Unreal</b>, where a world-space widget is a mesh and is always occluded.
     * Vanilla offers both for name tags — the see-through variant is what makes a marker useful
     * through terrain — and a health bar that disappears behind a fence post is a worse default
     * than one that does not.
     */
    @Configurable(name = "es.ui.depth_test", tips = "es.ui.depth_test.tips")
    @ScriptProperty(getter = "depthTest", setter = "setDepthTest")
    private boolean depthTest = true;

    /** Whether it is legible from behind, rather than invisible. Unreal's {@code bIsTwoSided}. */
    @Configurable(name = "es.ui.two_sided", tips = "es.ui.two_sided.tips")
    @ScriptProperty(getter = "twoSided", setter = "setTwoSided")
    private boolean twoSided = true;

    /**
     * Blocks past which it is not drawn at all; 0 or less draws it at any distance, as Unreal's cull distance
     * of 0 does ({@code SetCullDistance}, {@code PrimitiveComponent.h:341}).
     *
     * <p>Unreal gets this from the primitive it is ({@code LDMaxDrawDistance}); here it is stated,
     * because a chunk of Minecraft holds far more entities than a level of a shooter holds actors
     * and one element tree each is not affordable.
     */
    @Configurable(name = "es.ui.max_distance", tips = "es.ui.max_distance.tips")
    @ConfigNumber(range = {1, 256}, wheel = 1)
    @ScriptProperty(getter = "maxDrawDistance", setter = "setMaxDrawDistance")
    private float maxDrawDistance = 32f;

    /**
     * Seconds between redraws of the off-screen target; {@code 0} redraws every frame.
     *
     * <p>Unreal's {@code RedrawTime}, and the main way either engine makes a crowd of world UIs
     * affordable: drawing the quad is cheap, laying the interface out again is not.
     */
    @Configurable(name = "es.ui.redraw_interval", tips = "es.ui.redraw_interval.tips")
    @ConfigNumber(range = {0, 5}, wheel = 0.05)
    @ScriptProperty(name = "redrawTime", getter = "redrawInterval", setter = "setRedrawInterval")
    private float redrawInterval = 0f;

    /** When it may redraw at all — see {@link WorldUITickMode}. Unreal's {@code TickMode}. */
    @Configurable(name = "es.ui.tick_mode", tips = "es.ui.tick_mode.tips")
    @ScriptProperty(getter = "tickMode", setter = "setTickMode")
    private WorldUITickMode tickMode = WorldUITickMode.AUTOMATIC;

    /**
     * Redraws only when something asks — Unreal's {@code bManuallyRedraw}.
     *
     * <p>The ask is {@link #requestRenderUpdate()}. Stronger than a long {@link #redrawInterval}: a
     * readout that changes twice a minute costs nothing in between rather than a little. The
     * interface keeps ticking meanwhile, so what it shows when asked is current.
     */
    @Configurable(name = "es.ui.manually_redraw", tips = "es.ui.manually_redraw.tips")
    @ScriptProperty(getter = "manuallyRedraw", setter = "setManuallyRedraw")
    private boolean manuallyRedraw = false;

    /** How its pixels meet the world — see {@link WorldUIBlendMode}. Unreal's {@code BlendMode}. */
    @Configurable(name = "es.ui.blend_mode", tips = "es.ui.blend_mode.tips")
    @ScriptProperty(getter = "blendMode", setter = "setBlendMode")
    private WorldUIBlendMode blendMode = WorldUIBlendMode.TRANSPARENT;

    /**
     * The shape the canvas is mapped onto — see {@link WorldUIGeometry}. Unreal's {@code GeometryMode}
     * and {@code CylinderArcAngle}, opened to shapes registered in Java.
     *
     * <p>⚠️ Deviations: the kind is a registry id rather than Unreal's two-value enum, and a kind's
     * settings live on it — so the arc angle is only on screen under {@code cylinder}, where Unreal
     * shows it under {@code Plane} too ({@code WidgetComponent.h:639}, no {@code EditCondition}).
     */
    @Configurable(name = "es.ui.geometry_mode", tips = "es.ui.geometry_mode.tips",
            subConfigurable = true, subFlattenConfigurable = true)
    private final GeometrySlot geometry = new GeometrySlot();

    /**
     * Multiplied over every pixel — Unreal's {@code TintColorAndOpacity}.
     *
     * <p>White is "leave it alone". The alpha is the whole interface's opacity, which is how a
     * world UI fades in or out without every element having to know about it.
     *
     * <p>Kept in floats, as Unreal's {@code FLinearColor} is, so a script fading it a little each tick reads back what
     * it wrote. ⚠️ Past 1 draws as 1: it is the quad's vertex colour, where Unreal's goes through a material.
     */
    @Configurable(name = "es.ui.tint", tips = "es.ui.tint.tips")
    @ScriptProperty(getter = "tintColorAndOpacity", setter = "setTintColorAndOpacity")
    private HDRColor tintColorAndOpacity = HDRColor.white();

    /**
     * What the canvas is cleared to before the interface draws — Unreal's {@code BackgroundColor}.
     *
     * <p>⚠️ Fully transparent by default, unlike a UI on a screen. Anything else puts a rectangle
     * of that colour behind the whole interface, including the parts it deliberately left empty.
     */
    @Configurable(name = "es.ui.background", tips = "es.ui.background.tips")
    @DefaultValue(numberValue = {0, 0, 0, 0, 1})
    @ScriptProperty(getter = "backgroundColor", setter = "setBackgroundColor")
    private HDRColor backgroundColor = new HDRColor(0f, 0f, 0f, 0f, 1f);

    /**
     * Bumped by {@link #requestRenderUpdate()}; the client redraws when it differs from what it last drew.
     *
     * <p>⚠️ Not saved, and deliberately carries no annotation for that reason: the serializer
     * ({@code PersistedParser}) writes only {@code @Configurable} and {@code @Persisted} fields.
     * A counter that changes whenever a readout updates has no business in a prefab file —
     * {@code ComponentSerializationGameTest.worldUiRedrawRequestsAreNotSaved} holds it to that.
     */
    private int redrawRequests;

    @Override
    public String type() {
        return TYPE;
    }

    public AssetRef template() {
        return template;
    }

    public void setTemplate(AssetRef template) {
        this.template = template == null ? AssetRef.EMPTY : template;
    }

    public int drawWidth() {
        return drawWidth;
    }

    public int drawHeight() {
        return drawHeight;
    }

    /**
     * Unreal's {@code SetDrawSize}: a new canvas, in interface pixels. A new size is a new layout of the same
     * interface — what a script put in it stays — and a new picture at the next draw.
     *
     * @param width  interface pixels across, at least 1
     * @param height interface pixels down, at least 1
     */
    @ScriptCallable
    public void setDrawSize(int width, int height) {
        this.drawWidth = Math.max(1, width);
        this.drawHeight = Math.max(1, height);
    }

    public float pivotX() {
        return pivotX;
    }

    public float pivotY() {
        return pivotY;
    }

    /**
     * Unreal's {@code SetPivot}: where the object's origin sits on the canvas, {@code 0..1} each way —
     * {@code (0.5, 1)} puts the bottom edge centre on it, which is what hangs above a head.
     *
     * @param x left to right
     * @param y top to bottom
     */
    @ScriptCallable
    public void setPivot(float x, float y) {
        this.pivotX = x;
        this.pivotY = y;
    }

    public float pixelsPerBlock() {
        return pixelsPerBlock <= 0 ? 40f : pixelsPerBlock;
    }

    public void setPixelsPerBlock(float pixelsPerBlock) {
        this.pixelsPerBlock = pixelsPerBlock;
    }

    public WorldUIFacing facing() {
        return facing == null ? WorldUIFacing.BILLBOARD : facing;
    }

    public void setFacing(WorldUIFacing facing) {
        this.facing = facing == null ? WorldUIFacing.BILLBOARD : facing;
    }

    public boolean depthTest() {
        return depthTest;
    }

    public void setDepthTest(boolean depthTest) {
        this.depthTest = depthTest;
    }

    public boolean twoSided() {
        return twoSided;
    }

    public void setTwoSided(boolean twoSided) {
        this.twoSided = twoSided;
    }

    public float maxDrawDistance() {
        return maxDrawDistance;
    }

    public void setMaxDrawDistance(float maxDrawDistance) {
        this.maxDrawDistance = maxDrawDistance;
    }

    public float redrawInterval() {
        return redrawInterval;
    }

    public void setRedrawInterval(float redrawInterval) {
        this.redrawInterval = Math.max(0f, redrawInterval);
    }
    public boolean drawAtDesiredSize() {
        return drawAtDesiredSize;
    }

    public void setDrawAtDesiredSize(boolean drawAtDesiredSize) {
        this.drawAtDesiredSize = drawAtDesiredSize;
    }

    public WorldUITickMode tickMode() {
        return tickMode == null ? WorldUITickMode.AUTOMATIC : tickMode;
    }

    public void setTickMode(WorldUITickMode tickMode) {
        this.tickMode = tickMode == null ? WorldUITickMode.AUTOMATIC : tickMode;
    }

    public boolean manuallyRedraw() {
        return manuallyRedraw;
    }

    public void setManuallyRedraw(boolean manuallyRedraw) {
        this.manuallyRedraw = manuallyRedraw;
    }

    public WorldUIBlendMode blendMode() {
        return blendMode == null ? WorldUIBlendMode.TRANSPARENT : blendMode;
    }

    public void setBlendMode(WorldUIBlendMode blendMode) {
        this.blendMode = blendMode == null ? WorldUIBlendMode.TRANSPARENT : blendMode;
    }

    /** The shape the canvas is mapped onto. This component's own instance: change its settings in place. */
    public WorldUIGeometry geometry() {
        return geometry.current;
    }

    /** Maps the canvas onto another shape — Unreal's {@code SetGeometryMode}. Null is a plane. */
    public void setGeometry(@Nullable WorldUIGeometry geometry) {
        this.geometry.current = geometry == null ? new WorldUIGeometry.Plane() : geometry;
    }

    /**
     * The shape the canvas is mapped onto, as the id it is registered under — {@code plane}, {@code cylinder},
     * {@code none}, or a mod's: Unreal's {@code GetGeometryMode}, whose set is open here where Unreal's enum is
     * not.
     */
    @ScriptCallable(name = "getGeometryMode", pure = true)
    public String geometryMode() {
        return geometry().id();
    }

    /**
     * Maps the canvas onto another registered shape, by id — Unreal's {@code SetGeometryMode}. The same kind
     * keeps its settings, as choosing it again in the Inspector does.
     *
     * @param mode {@code plane}, {@code cylinder}, {@code none}, or a mod's — {@code plane} until set, as Unreal's
     *             enum pin starts on its first entry
     * @return false for an id nothing registered, which changes nothing
     */
    @ScriptCallable
    public boolean setGeometryMode(@ScriptPin(defaultValue = WorldUIGeometry.Plane.ID) String mode) {
        WorldUIGeometry made = WorldUIGeometries.create(mode == null ? "" : mode);
        if (made == null) {
            return false;
        }
        if (!made.id().equals(geometry().id())) {
            setGeometry(made);
        }
        return true;
    }

    /** Unreal's {@code GetCylinderArcAngle}: the cylinder's arc in degrees — 0 when the shape is not a cylinder. */
    @ScriptCallable(name = "getCylinderArcAngle", pure = true)
    public float cylinderArcAngle() {
        return geometry() instanceof WorldUIGeometry.Cylinder cylinder ? cylinder.arcAngle() : 0f;
    }

    /**
     * Unreal's {@code SetCylinderArcAngle}, in degrees, clamped to 1–180.
     *
     * <p>⚠️ Stricter than Unreal, whose setter takes the number as it is ({@code WidgetComponent.h:371-374}) and
     * whose 1–180 is the editor's field only ({@code :639}): a cylinder outside it cannot be drawn here.
     *
     * <p>⚠️ Only on a cylinder: the angle is the cylinder's own setting, so nothing is kept for later on any
     * other shape — where Unreal's component remembers it.
     *
     * @param degrees the arc, 1–180
     * @return false when the shape is not a cylinder
     */
    @ScriptCallable
    public boolean setCylinderArcAngle(float degrees) {
        if (!(geometry() instanceof WorldUIGeometry.Cylinder cylinder)) {
            return false;
        }
        cylinder.setArcAngle(degrees);
        return true;
    }

    /** The tint itself — a read, not a copy; change it with {@link #setTintColorAndOpacity}. */
    public HDRColor tintColorAndOpacity() {
        return tintColorAndOpacity;
    }

    public void setTintColorAndOpacity(HDRColor tintColorAndOpacity) {
        this.tintColorAndOpacity = new HDRColor(tintColorAndOpacity);
    }

    /** The background itself — a read, not a copy; change it with {@link #setBackgroundColor}. */
    public HDRColor backgroundColor() {
        return backgroundColor;
    }

    public void setBackgroundColor(HDRColor backgroundColor) {
        this.backgroundColor = new HDRColor(backgroundColor);
    }

    /**
     * Asks for one redraw — Unreal's {@code RequestRenderUpdate}, the {@code bManuallyRedraw} companion; its
     * {@code RequestRedraw} is the deprecated name of the same ({@code WidgetComponent.h:258-263}).
     *
     * <p>Answered by the client; on a server it is a no-op, because there is nothing to redraw.
     * Costs a counter, so calling it when nothing changed is merely wasteful rather than wrong. One request brings a
     * {@code DISABLED} interface up to date before it is drawn.
     */
    @ScriptCallable
    public void requestRenderUpdate() {
        redrawRequests++;
    }

    /** How many redraws have been asked for. The client compares it against what it last drew. */
    public int redrawRequests() {
        return redrawRequests;
    }

    // ---- the live interface — Unreal's Blueprint-callable half of UWidgetComponent

    /**
     * <b>The live interface this component shows</b> — Unreal's {@code GetUserWidgetObject}.
     *
     * <p>What a script or a mod reaches into to change what the interface says: find an element,
     * set its text, bind it to something — from a script, its Root (MUI Info) into the UI nodes, Select By Id,
     * Set Text and the rest. It is the same object that is drawn, so a change shows at
     * the next redraw — straight away for a running interface, after Request Render Update for a
     * {@code DISABLED} or manually redrawn one.
     *
     * <p>It lives as long as this component runs, as Unreal's widget lives from {@code BeginPlay} to
     * {@code EndPlay}: not being looked at costs it its picture, never its state. It is built the
     * first time it is asked for or drawn, whichever comes first, and built again only when the
     * reference is repointed or the asset re-saved — which is Unreal's {@code SetWidgetClass}.
     *
     * @return nothing on a server, where nothing draws; on a component that is not running; and when
     *         the reference names nothing this side can build
     */
    @Nullable
    @ScriptCallable(name = "getUserWidgetObject", pure = true)
    public ModularUI userWidget() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access == null ? null : access.userWidget(this);
    }

    /**
     * <b>Shows an interface built elsewhere</b> in place of the one the component's reference names —
     * Unreal's {@code SetWidget}. The reference itself is left alone, as Unreal leaves
     * {@code WidgetClass}.
     *
     * <p>It is this side's alone and lasts as long as the component runs: nothing saves or sends it,
     * as nothing saves or sends an Unreal widget. Setting another replaces it.
     *
     * <p>⚠️ <b>{@code null} goes back to the reference</b>, where Unreal's {@code SetWidget(nullptr)}
     * shows nothing at all. Unreal's author gets the class's widget back with {@code CreateWidget};
     * there is no such way here to build what a reference names, so without this the only road back
     * would be re-pointing the reference. A World UI that should show nothing is switched off.
     *
     * <p>⚠️ A {@code UI} belongs to one interface: hand the same one to two components and they fight
     * over one element tree, as one Unreal widget cannot be on two components either.
     *
     * @param widget the interface to show — Load UI Xml, Parse UI Xml, Make UI; unwired, the component's own again
     * @return false on a server, and on a component that is not running
     */
    @ScriptCallable
    public boolean setWidget(@Nullable UI widget) {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access != null && access.setWidget(this, widget);
    }

    /**
     * Whether the interface was drawn on the last frame. The frustum, Max Draw Distance and the entity being
     * tracked at all are in the answer, so a script can skip work nobody would see. Always false on a server.
     *
     * <p>⚠️ Named for Unreal's {@code IsWidgetVisible}, which asks less: whether the component and its widget are
     * set visible ({@code WidgetComponent.cpp:1074-1090}), not whether anything drew them.
     */
    @ScriptCallable(pure = true)
    public boolean isWidgetVisible() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access != null && access.isWidgetVisible(this);
    }

    /**
     * The width of the canvas the interface is laid out at — Unreal's {@code GetCurrentDrawSize}.
     *
     * <p>The Draw Width unless Draw At Desired Size has measured the interface at something else; and the
     * Draw Width too while nothing has laid it out yet, which is also what Unreal answers before its first draw.
     */
    @ScriptCallable(name = "getCurrentDrawWidth", pure = true)
    public int currentDrawWidth() {
        int[] size = currentDrawSize();
        return size == null ? drawWidth : size[0];
    }

    /** The height of the canvas the interface is laid out at — the other half of Get Current Draw Width. */
    @ScriptCallable(name = "getCurrentDrawHeight", pure = true)
    public int currentDrawHeight() {
        int[] size = currentDrawSize();
        return size == null ? drawHeight : size[1];
    }

    private int @Nullable [] currentDrawSize() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access == null ? null : access.currentDrawSize(this);
    }

    /**
     * The picture, as a texture this client's texture manager owns — Unreal's {@code GetRenderTarget},
     * for putting the interface on something other than its own geometry.
     *
     * <p>Asking counts as drawing it this frame, so call it when you draw with it: a picture nothing
     * draws is not kept up to date (see {@link WorldUITickMode}). A mesh does the same by binding the
     * {@code es:world_ui} texture source in its material.
     *
     * @return null on a server, on a component that is not running, and until the first picture exists
     */
    @Nullable
    public ResourceLocation renderTarget() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access == null ? null : access.renderTarget(this);
    }

    /**
     * Holds {@link #geometry} for the annotation walk: saved as its id and fields, shown as a selector
     * over {@link WorldUIGeometries} with the chosen kind's own rows beneath.
     */
    private static final class GeometrySlot implements INBTSerializable<CompoundTag>, IConfigurable {

        private static final String ID = "id";

        private WorldUIGeometry current = new WorldUIGeometry.Plane();

        @Override
        public CompoundTag serializeNBT(HolderLookup.Provider provider) {
            CompoundTag tag = PersistedParser.serializeNBT(current, provider);
            tag.putString(ID, current.id());
            return tag;
        }

        @Override
        public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
            WorldUIGeometry made = WorldUIGeometries.create(tag.getString(ID));
            if (made == null) {
                EntityStudio.LOGGER.warn("[world-ui] a World UI names a geometry nothing registered: '{}' — drawn flat",
                        tag.getString(ID));
                made = new WorldUIGeometry.Plane();
            } else {
                PersistedParser.deserializeNBT(tag, made, provider);
            }
            current = made;
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            var selector = new ConfiguratorSelectorConfigurator<>("es.ui.geometry_mode",
                    () -> current.id(),
                    chosen -> {
                        // another kind is another object; the same kind keeps its settings
                        WorldUIGeometry made = chosen.equals(current.id()) ? null : WorldUIGeometries.create(chosen);
                        if (made != null) {
                            current = made;
                        }
                    },
                    WorldUIGeometry.Plane.ID, true, WorldUIGeometries.ids(), id -> id,
                    (chosen, rows) -> ConfiguratorParser.createConfigurators(rows, current));
            selector.setTips("es.ui.geometry_mode.tips");
            father.addConfigurator(selector);
        }
    }
}
