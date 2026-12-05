package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.Material;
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
 * Draws a user interface in the world, at its object's transform — Unreal's {@code UWidgetComponent} in
 * {@code EWidgetSpace::World}, Unity's {@code Canvas} in {@code RenderMode.WorldSpace}.
 *
 * <p>A thing in the scene: a real size in blocks, smaller as you walk away, hideable behind a wall — unlike a HUD
 * overlay, which keeps a constant pixel size and is never occluded. Both engines put the two behind one component and
 * a mode enum ({@code EWidgetSpace}, {@code Canvas.renderMode}); this does world space only, with no such enum,
 * because the screen-space path shares nothing with it but a few data fields (in Unreal it produces no scene proxy,
 * material, body setup or bounds). A second component can be judged against real code when there is some.
 *
 * <p>This class holds no UI, only a reference and the numbers that place it. The live {@code ModularUI} and its
 * off-screen target are client-side state held against this instance in {@code client/prefab/WorldUIs}, because
 * {@code ArchitectureGuardTest} forbids anything under {@code runtime} from referencing {@code net.minecraft.client}
 * or {@code blaze3d}, and a dedicated server loads this class. It reaches that state through {@link WorldUIWidgets};
 * {@link #userWidget()} is Unreal's {@code GetUserWidgetObject}.
 *
 * <p>Two-sided rather than {@code clientOnly()}, like {@link MeshRendererComponent}: a server has to know an object
 * carries a UI, how big it is and where it hangs (what a hit query against an interactive world UI will need); it
 * merely has no drawing code to load. Unreal keeps {@code UWidgetComponent} on the server too and guards its renderer
 * with {@code !IsRunningDedicatedServer()}.
 *
 * <p>Nothing here replicates, as in Unreal, where neither {@code UUserWidget} nor {@code UWidgetComponent} mentions
 * replication: gameplay state reaches the client through the entity and per-field component replication (doc 20), and
 * the UI reads it there — a health bar over a mob reads the health vanilla already sent.
 *
 * <p>From a script its settings are script properties and its calls script functions (doc 47) — what Unreal's
 * {@code UWidgetComponent} exposes to Blueprint. None replicates, as none of Unreal's does: they are drawing
 * instructions and only a client draws, so a server-side script that sets one changes a copy nothing looks at.
 */
@ScriptClass(category = "es_world_ui")
public class WorldUIComponent extends ESComponent implements BoundedRenderer, PerspectiveRenderer {

    public static final String TYPE = "world_ui";

    /** What to draw. A {@code UITemplate} from the library — see {@code UIResource}. */
    @Configurable(name = "es.ui.template", tips = "es.ui.template.tips")
    @ESAssetRef(ESAssetKinds.UI_ID)
    private AssetRef template = AssetRef.EMPTY;

    /**
     * The width of the UI's canvas, in interface pixels.
     *
     * <p>Not a size in blocks: this is how large the UI thinks it is while it lays itself out, and Pixels Per Block
     * turns that into a size in the world. Raising it at the same Pixels Per Block gives layout more room and makes
     * the panel bigger, not sharper: the picture is this times the player's GUI scale, so its texels per block are
     * Pixels Per Block × GUI scale whatever this is.
     *
     * @implNote Unreal's {@code DrawSize}.
     */
    @Configurable(name = "es.ui.draw_width", tips = "es.ui.draw_size.tips")
    @ConfigNumber(range = {1, 1024})
    @ScriptProperty(readOnly = true, getter = "drawWidth")
    private int drawWidth = 64;

    /** The canvas's height, in interface pixels — the other half of Draw Width. */
    @Configurable(name = "es.ui.draw_height", tips = "es.ui.draw_size.tips")
    @ConfigNumber(range = {1, 1024})
    @ScriptProperty(readOnly = true, getter = "drawHeight")
    private int drawHeight = 16;

    /**
     * Size the canvas to what the interface measures, rather than to Draw Width and Draw Height, re-measured on every
     * draw, so a plate whose width is the name's width grows with a longer name.
     *
     * <p>Needs a root that has a size of its own — content-sized or fixed. One sized in percent
     * of the canvas measures as the canvas, and nothing changes.
     *
     * @implNote Unreal's {@code bDrawAtDesiredSize}, which re-measures on every draw too.
     */
    @Configurable(name = "es.ui.draw_at_desired_size", tips = "es.ui.draw_at_desired_size.tips")
    @ScriptProperty(getter = "drawAtDesiredSize", setter = "setDrawAtDesiredSize")
    private boolean drawAtDesiredSize = false;

    /**
     * Where the object's origin sits on the canvas, {@code 0..1}.
     *
     * <p>An alignment, not an offset: {@code (0.5, 1)} puts the bottom edge centre on the origin, which is what
     * something floating above a head wants. The default is {@code (0.5, 0.5)}: centred on the origin.
     *
     * @implNote Unreal's {@code Pivot}. Unreal's default kept so that a UI first dropped on an object straddles it
     *     rather than vanishing to one side.
     */
    @Configurable(name = "es.ui.pivot_x", tips = "es.ui.pivot.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @ScriptProperty(readOnly = true, getter = "pivotX")
    private float pivotX = 0.5f;

    /** Where the object's origin sits on the canvas, top to bottom, {@code 0..1} — the other half of Pivot X. */
    @Configurable(name = "es.ui.pivot_y", tips = "es.ui.pivot.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @ScriptProperty(readOnly = true, getter = "pivotY")
    private float pivotY = 0.5f;

    /**
     * How many interface pixels span one block — the scale between the canvas and the world: the panel is Draw Width
     * / Pixels Per Block blocks wide, before the object's own scale.
     *
     * <p>The default, 40, is vanilla's: a name tag is drawn at one pixel to a fortieth of a block, so a UI authored at
     * this value matches the size of the text floating over a player. It also sets how sharp the panel is: the
     * picture has Pixels Per Block × GUI scale texels to a block.
     *
     * @implNote Vanilla's name tag scale is {@code poseStack.scale(0.025F, -0.025F, 0.025F)}. Unreal has no such
     *     number: there Draw Size already is a size in the world.
     */
    @Configurable(name = "es.ui.pixels_per_block", tips = "es.ui.pixels_per_block.tips")
    @ConfigNumber(
            range = {1, 512},
            wheel = 1)
    @ScriptProperty(getter = "pixelsPerBlock", setter = "setPixelsPerBlock")
    private float pixelsPerBlock = 40f;

    /**
     * Which way it faces. Billboard, the default, squares up to the camera, pitch included, as vanilla's name tags;
     * Billboard (Y Axis Only) turns about the vertical only, so the UI stays upright; Component uses the object's own
     * transform.
     *
     * @implNote Component is what Unreal's widget component always does.
     */
    @Configurable(name = "es.ui.facing", tips = "es.ui.facing.tips")
    @ScriptProperty(getter = "facing", setter = "setFacing")
    private WorldUIFacing facing = WorldUIFacing.BILLBOARD;

    /**
     * Whether a wall in front of it hides it. Off draws it through terrain, the way a name tag shows through a hill —
     * what makes a marker useful behind walls.
     *
     * @implNote Unreal's world-space widget is always hidden by what is in front of it.
     */
    @Configurable(name = "es.ui.depth_test", tips = "es.ui.depth_test.tips")
    @ScriptProperty(getter = "depthTest", setter = "setDepthTest")
    private boolean depthTest = true;

    /**
     * Whether it is legible from behind, rather than invisible.
     *
     * @implNote Unreal's {@code bIsTwoSided}.
     */
    @Configurable(name = "es.ui.two_sided", tips = "es.ui.two_sided.tips")
    @ScriptProperty(getter = "twoSided", setter = "setTwoSided")
    private boolean twoSided = true;

    /**
     * Seconds between redraws of the picture; {@code 0} redraws every frame.
     *
     * <p>Only the picture: the interface keeps ticking whatever this is, so each redraw shows it as it is now. Drawing
     * the quad is cheap, rendering the interface into its picture is not — raise this for anything that does not
     * change every frame.
     *
     * @implNote Unreal's {@code RedrawTime}.
     */
    @Configurable(name = "es.ui.redraw_interval", tips = "es.ui.redraw_interval.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    @ScriptProperty(name = "redrawTime", getter = "redrawInterval", setter = "setRedrawInterval")
    private float redrawInterval = 0f;

    /**
     * Whether the interface runs — ticks its elements, bindings and animations — and may redraw on its own.
     * Automatic, the default, runs only while something draws it; Enabled always runs, though its picture still waits
     * until something looks; Disabled never runs and keeps its last picture, redrawn only by Request Render Update.
     *
     * @implNote Unreal's {@code TickMode}.
     */
    @Configurable(name = "es.ui.tick_mode", tips = "es.ui.tick_mode.tips")
    @ScriptProperty(getter = "tickMode", setter = "setTickMode")
    private WorldUITickMode tickMode = WorldUITickMode.AUTOMATIC;

    /**
     * Redraws only when something asks.
     *
     * <p>The ask is Request Render Update. Stronger than a long Redraw Time: a readout that changes twice a minute
     * costs nothing in between rather than a little. The interface keeps ticking meanwhile, so what it shows when
     * asked is current.
     *
     * @implNote Unreal's {@code bManuallyRedraw}.
     */
    @Configurable(name = "es.ui.manually_redraw", tips = "es.ui.manually_redraw.tips")
    @ScriptProperty(getter = "manuallyRedraw", setter = "setManuallyRedraw")
    private boolean manuallyRedraw = false;

    /**
     * How its pixels meet the world. Transparent, the default, blends by alpha for soft edges; where two world UIs
     * overlap, which shows over the other depends on draw order. Masked is a hard cut-out: half-transparent parts come
     * out solid, and it never needs sorting. Opaque draws every pixel of the canvas, the Background Color at full
     * strength wherever the interface drew nothing.
     *
     * @implNote Unreal's {@code BlendMode}.
     */
    @Configurable(name = "es.ui.blend_mode", tips = "es.ui.blend_mode.tips")
    @ScriptProperty(getter = "blendMode", setter = "setBlendMode")
    private WorldUIBlendMode blendMode = WorldUIBlendMode.TRANSPARENT;

    /**
     * The shape the canvas is mapped onto — see {@link WorldUIGeometry}. Unreal's {@code GeometryMode} and
     * {@code CylinderArcAngle}, opened to shapes registered in Java.
     *
     * <p>Deviations: the kind is a registry id rather than Unreal's two-value enum, and a kind's settings live on it —
     * so the arc angle is only on screen under {@code cylinder}, where Unreal shows it under {@code Plane} too (no
     * {@code EditCondition}).
     */
    @Configurable(
            name = "es.ui.geometry_mode",
            tips = "es.ui.geometry_mode.tips",
            subConfigurable = true,
            subFlattenConfigurable = true)
    private final GeometrySlot geometry = new GeometrySlot();

    /**
     * Multiplied over every pixel.
     *
     * <p>White is "leave it alone". The alpha is the whole interface's opacity, which is how a
     * world UI fades in or out without every element having to know about it.
     *
     * <p>Kept in floats, so a script fading it a little each tick reads back what it wrote. A value past 1 draws as 1.
     *
     * @implNote Unreal's {@code TintColorAndOpacity}, an {@code FLinearColor}. Clamped because it is the quad's vertex
     *     colour, where Unreal's goes through a material.
     */
    @Configurable(name = "es.ui.tint", tips = "es.ui.tint.tips")
    @ScriptProperty(getter = "tintColorAndOpacity", setter = "setTintColorAndOpacity")
    private HDRColor tintColorAndOpacity = HDRColor.white();

    /**
     * What the canvas is cleared to before the interface draws.
     *
     * <p>Fully transparent by default, unlike a UI on a screen. Anything else puts a rectangle
     * of that colour behind the whole interface, including the parts it deliberately left empty. Blend Mode overrides
     * its alpha: Masked never shows it, Opaque always does, at full strength.
     *
     * @implNote Unreal's {@code BackgroundColor}.
     */
    @Configurable(name = "es.ui.background", tips = "es.ui.background.tips")
    @DefaultValue(numberValue = {0, 0, 0, 0, 1})
    @ScriptProperty(getter = "backgroundColor", setter = "setBackgroundColor")
    private HDRColor backgroundColor = new HDRColor(0f, 0f, 0f, 0f, 1f);

    /**
     * What the panel is drawn with instead of the built-in drawing. Empty draws it as an interface: unlit, as Blend
     * Mode, Depth Test and Two Sided say. With a material the panel's shape is a mesh drawn with it as a Mesh Renderer
     * draws one — lit or not, under a shader pack or not, blended and sided as the material says — and the picture
     * reaches it where the material binds the World UI texture source, which on this panel is this component's. Tint
     * is multiplied into the material's Tint, where it has one.
     *
     * @implNote Unreal's {@code OverrideMaterials[0]}: set, it replaces the pass-through material Blend Mode and Two
     *     Sided pick ({@code UWidgetComponent::GetMaterial}), which gets the picture as its {@code SlateUI} parameter and
     *     the tint as {@code TintColorAndOpacity}.
     */
    @Configurable(name = "es.ui.material", tips = "es.ui.material.tips")
    @ESAssetRef(ESAssetKinds.MATERIAL_ID)
    private AssetRef material = AssetRef.EMPTY;

    /**
     * Whether the panel casts a shadow, which only a shader pack draws. Off by default: a bar's or a name plate's shadow
     * on the ground is seldom wanted. A billboard's shadow is of the panel as the player sees it, turned to the camera.
     *
     * @implNote Unreal's {@code CastShadow}, on by default there.
     */
    @Configurable(name = "es.ui.cast_shadow", tips = "es.ui.cast_shadow.tips")
    @ScriptProperty(getter = "castsShadow", setter = "setCastShadow")
    private boolean castShadow = false;

    @Nullable
    private Material resolvedMaterial;

    @Nullable
    private String resolvedMaterialFor;

    private long resolvedMaterialRevision = -1L;
    private final AssetRetry materialRetry = new AssetRetry();

    /** Max draw distance 32 rather than none: a chunk holds far more entities than a level holds actors. */
    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings(32f);

    @Configurable(name = "es.perspective", tips = "es.perspective.tips", subConfigurable = true)
    private final PerspectiveSettings perspective = new PerspectiveSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

    public PerspectiveSettings perspectiveSettings() {
        return perspective;
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return perspective.thirdPerson;
    }

    @Override
    public FirstPersonRender firstPersonRender() {
        return perspective.firstPerson;
    }

    /**
     * Bumped by {@link #requestRenderUpdate()}; the client redraws when it differs from what it last drew. Not saved,
     * so no annotation ({@code PersistedParser} writes only {@code @Configurable} and {@code @Persisted} fields): a
     * counter that changes whenever a readout updates has no business in a prefab file —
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
     * Gives the UI a new canvas size, in interface pixels. A new size is a new layout of the same interface — what a
     * script put in it stays — and a new picture at the next draw.
     *
     * @param width  interface pixels across, at least 1
     * @param height interface pixels down, at least 1
     * @implNote Unreal's {@code SetDrawSize}.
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
     * Sets where the object's origin sits on the canvas, {@code 0..1} each way — {@code (0.5, 1)} puts the bottom
     * edge centre on it, which is what hangs above a head.
     *
     * @param x left to right
     * @param y top to bottom
     * @implNote Unreal's {@code SetPivot}.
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
     * {@code none}, or one a mod registered.
     *
     * @implNote Unreal's {@code GetGeometryMode}, whose set is a closed enum.
     */
    @ScriptCallable(name = "getGeometryMode", pure = true)
    public String geometryMode() {
        return geometry().id();
    }

    /**
     * Maps the canvas onto another registered shape, by id. The same kind keeps its settings, as choosing it again in
     * the Inspector does.
     *
     * @param mode {@code plane}, {@code cylinder}, {@code none}, or a mod's — {@code plane} until set
     * @return false for an id nothing registered, which changes nothing
     * @implNote Unreal's {@code SetGeometryMode}; the pin starts on {@code plane} as Unreal's enum pin starts on its
     *     first entry.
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

    /**
     * The cylinder's arc in degrees — 0 when the shape is not a cylinder.
     *
     * @implNote Unreal's {@code GetCylinderArcAngle}.
     */
    @ScriptCallable(name = "getCylinderArcAngle", pure = true)
    public float cylinderArcAngle() {
        return geometry() instanceof WorldUIGeometry.Cylinder cylinder ? cylinder.arcAngle() : 0f;
    }

    /**
     * Sets the cylinder's arc, in degrees, clamped to 1–180.
     *
     * <p>Only on a cylinder: the angle is the cylinder's own setting, so on any other shape nothing is kept for later.
     *
     * @param degrees the arc, 1–180
     * @return false when the shape is not a cylinder
     * @implNote Unreal's {@code SetCylinderArcAngle}, whose setter takes the number as it is and whose component
     *     remembers it on any shape. Clamped because a cylinder outside 1–180 cannot be drawn here; Unreal's 1–180 is
     *     the editor field's clamp only.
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
     * The material the panel is drawn with, as a reference; empty for the built-in drawing.
     *
     * @implNote Unreal's {@code GetMaterial(0)}, which answers the pass-through material when none is set.
     */
    @ScriptCallable(name = "getMaterial", pure = true)
    public String materialRef() {
        return material.ref();
    }

    /**
     * Draws the panel with a material, or with the built-in drawing again for an empty one. A change on this side only:
     * not sent to the other.
     *
     * @param material the material, or empty for the built-in drawing
     * @implNote Unreal's {@code SetMaterial(0, Material)}, not replicated either.
     */
    @ScriptCallable
    public void setMaterial(@ScriptPin(kind = "asset:" + ESAssetKinds.MATERIAL_ID) String material) {
        this.material = material == null || material.isEmpty() ? AssetRef.EMPTY : AssetRef.of(material);
    }

    /**
     * The material named, resolved: null for none, and while the reference does not resolve, which is tried again
     * less and less often.
     */
    @Nullable
    public Material resolvedMaterial() {
        if (material.isEmpty()) {
            return null;
        }
        long revision = MeshRendererBase.materialRevision();
        if (!material.ref().equals(resolvedMaterialFor)) {
            materialRetry.reset();
        } else if (revision == resolvedMaterialRevision && (resolvedMaterial != null || materialRetry.waiting())) {
            return resolvedMaterial;
        }
        resolvedMaterialFor = material.ref();
        resolvedMaterialRevision = revision;
        resolvedMaterial = assets().get(ESAssetKinds.MATERIAL, material.ref());
        if (resolvedMaterial == null) {
            materialRetry.failed();
        } else {
            materialRetry.resolved();
        }
        return resolvedMaterial;
    }

    public boolean castsShadow() {
        return castShadow;
    }

    /**
     * Sets whether the panel casts a shadow. A change on this side only: not sent to the other.
     *
     * @implNote Unreal's {@code SetCastShadow}, not replicated either.
     */
    public void setCastShadow(boolean castShadow) {
        this.castShadow = castShadow;
    }

    /**
     * Asks for one redraw — what a Manually Redraw interface waits for.
     *
     * <p>Answered by the client; on a server it is a no-op, because there is nothing to redraw.
     * Costs a counter, so calling it when nothing changed is merely wasteful rather than wrong. One request brings an
     * interface whose Tick Mode is Disabled up to date before it is drawn.
     *
     * @implNote Unreal's {@code RequestRenderUpdate}, the {@code bManuallyRedraw} companion; its
     *     {@code RequestRedraw} is the deprecated name of the same.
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
     * The live interface this component shows.
     *
     * <p>What a script or a mod reaches into to change what the interface says: find an element,
     * set its text, bind it to something — from a script, its Root (MUI Info) into the UI nodes, Select By Id,
     * Set Text and the rest. It is the same object that is drawn, so a change shows at
     * the next redraw — straight away for a running interface, after Request Render Update for a
     * {@code DISABLED} or manually redrawn one.
     *
     * <p>It lives as long as this component runs: not being looked at costs it its picture, never its state. It is
     * built the first time it is asked for or drawn, whichever comes first, and built again only when the reference is
     * repointed or the asset re-saved.
     *
     * @return nothing on a server, where nothing draws; on a component that is not running; and when
     *         the reference names nothing this side can build
     * @implNote Unreal's {@code GetUserWidgetObject}; it lives as Unreal's widget lives from {@code BeginPlay} to
     *     {@code EndPlay}, and repointing the reference is Unreal's {@code SetWidgetClass}.
     */
    @Nullable
    @ScriptCallable(name = "getUserWidgetObject", pure = true)
    public ModularUI userWidget() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access == null ? null : access.userWidget(this);
    }

    /**
     * Shows an interface built elsewhere in place of the one the component's reference names. The reference itself is
     * left alone.
     *
     * <p>It is this side's alone and lasts as long as the component runs: nothing saves or sends it. Setting another
     * replaces it.
     *
     * <p>Unwired goes back to the interface the reference names. A World UI that should show nothing is switched off.
     *
     * <p>A {@code UI} belongs to one interface: hand the same one to two components and they fight
     * over one element tree.
     *
     * @param widget the interface to show — Load UI Xml, Parse UI Xml, Make UI; unwired, the component's own again
     * @return false on a server, and on a component that is not running
     * @implNote Unreal's {@code SetWidget}, which leaves {@code WidgetClass} alone too; nothing saves or sends an
     *     Unreal widget either, and one Unreal widget cannot be on two components. Unreal's {@code SetWidget(nullptr)}
     *     shows nothing at all. Null goes back to the reference here because Unreal's author gets the class's widget
     *     back with {@code CreateWidget}; there is no such way here to build what a reference names, so without this
     *     the only road back would be re-pointing the reference.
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
     * @implNote Named for Unreal's {@code IsWidgetVisible}, which asks less: whether the component and its widget are
     *     set visible, not whether anything drew them.
     */
    @ScriptCallable(pure = true)
    public boolean isWidgetVisible() {
        WorldUIWidgets.Access access = WorldUIWidgets.current();
        return access != null && access.isWidgetVisible(this);
    }

    /**
     * The width of the canvas the interface is laid out at.
     *
     * <p>The Draw Width unless Draw At Desired Size has measured the interface at something else; and the
     * Draw Width too while nothing has laid it out yet.
     *
     * @implNote Unreal's {@code GetCurrentDrawSize}, which answers the same before its first draw.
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
                EntityStudio.LOGGER.warn(
                        "[world-ui] a World UI names a geometry nothing registered: '{}' — drawn flat",
                        tag.getString(ID));
                made = new WorldUIGeometry.Plane();
            } else {
                PersistedParser.deserializeNBT(tag, made, provider);
            }
            current = made;
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            var selector = new ConfiguratorSelectorConfigurator<>(
                    "es.ui.geometry_mode",
                    () -> current.id(),
                    chosen -> {
                        // another kind is another object; the same kind keeps its settings
                        WorldUIGeometry made = chosen.equals(current.id()) ? null : WorldUIGeometries.create(chosen);
                        if (made != null) {
                            current = made;
                        }
                    },
                    WorldUIGeometry.Plane.ID,
                    true,
                    WorldUIGeometries.ids(),
                    id -> id,
                    (chosen, rows) -> ConfiguratorParser.createConfigurators(rows, current));
            selector.setTips("es.ui.geometry_mode.tips");
            father.addConfigurator(selector);
        }
    }
}
