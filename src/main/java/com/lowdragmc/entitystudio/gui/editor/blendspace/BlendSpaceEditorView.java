package com.lowdragmc.entitystudio.gui.editor.blendspace;

import com.google.common.util.concurrent.Runnables;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.DocumentPanes;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AimOffsetEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ButtonConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRows;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.appliedenergistics.yoga.YogaEdge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/**
 * The blend space editor, Persona's blend space asset window: the details down the left, the preview above the sample
 * grid on the right, and a crosshair on the grid that drives the preview.
 *
 * <pre>
 * ┌──────────────┬────────────────────────────┐
 * │              │   Preview                  │
 * │   Details    ├────────────────────────────┤
 * │ axes+samples │   Sample layout (2D grid)  │
 * │              │   drag points / crosshair  │
 * └──────────────┴────────────────────────────┘
 * </pre>
 *
 * <p>The preview runs the real pipeline, not a special case. The panel is handed a synthetic in-memory Animation
 * Blueprint (one Blend Space node wired to Output Pose, with X and Y variables feeding its pins), so
 * {@code AnimPreviewPanel}, {@code AnimationBlueprintComponent}, camera framing, the In Place toggle and parameter
 * writes all work unchanged. The crosshair simply writes the X/Y parameters, as the blueprint editor's Preview Values
 * rows do.
 *
 * <p>The blend space under edit is unsaved, so the component resolves it through a live override
 * ({@code setLiveBlendSpaces}) rather than the asset library.
 */
public class BlendSpaceEditorView extends View implements DocumentSave {

    private static final String VIEW_NAME = "es.blendspace.title";
    /** The reference the synthetic graph's node carries; the live override answers for it. */
    private static final String LIVE_REF = "__live_blend_space__";

    private final BlendSpaceDocument document;
    private final Consumer<BlendSpace> onSaved;
    private final AnimationBlueprint previewBlueprint;
    private final AnimPreviewPanel preview;
    private final BlendSpaceCanvas canvas;
    /** Persona's "Asset Details": axis settings and the blend sample list, all in one pane. */
    private final Inspector details = new Inspector();

    private final Button saveButton = new Button();
    private final Set<View> panes = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    private IResourcePath assetPath;

    private boolean dirty;
    private final boolean writable;
    /** The driver the live resolver is attached to; re-attaching invalidates, so do it once. */
    @Nullable
    private AnimationBlueprintComponent attachedTo;

    public BlendSpaceEditorView(BlendSpaceDocument document, Consumer<BlendSpace> onSaved) {
        this(document, onSaved, true);
    }

    /**
     * @param writable false for a blend space that cannot be saved where it is (a built-in): it previews and scrubs,
     *                 but nothing changes and Save does nothing; it is changed by copying it
     */
    public BlendSpaceEditorView(BlendSpaceDocument document, Consumer<BlendSpace> onSaved, boolean writable) {
        super(VIEW_NAME, Icons.NODE);
        this.document = document;
        this.onSaved = onSaved;
        this.writable = writable;
        this.committed = document.copy();
        this.previewBlueprint = buildPreviewBlueprint();
        this.preview = new AnimPreviewPanel(previewBlueprint);
        // the resolver has to be on the component BEFORE its first compile, otherwise the blend
        // space fails to bind and the node degrades to bind pose for the life of that instance
        this.preview.setOnDriverBuilt(this::attachLiveResolver);
        // the samples share one normalized phase by construction; a drop in it is the cycle coming
        // round, which is when Loop and Reset puts the body back at the origin
        this.preview.setLoopPhase(() -> {
            var driver = preview.driver();
            var instance = driver == null ? null : driver.instance();
            var node = instance == null ? null : instance.debugFindBlendSpaceNode();
            if (node == null) {
                return null;
            }
            float[] phases = node.debugSamplePhases(instance);
            return phases.length == 0 ? null : phases[0];
        });
        this.canvas = new BlendSpaceCanvas(document, this::onLayoutEdited, this::onCursorMoved, this::onSampleSelected);
        this.canvas.setReadOnly(!writable);
        this.canvas.setOnSampleMoved(sample -> markDirty());
        this.canvas.setFilteredPosition(this::previewFilteredPosition);
        // adding or deleting a sample on the grid changes the list the details pane shows
        this.canvas.setOnSamplesChanged(this::rebuildDetails);
        details.layout(l -> l.widthPercent(100).heightPercent(100));

        SplittableWindow root = new SplittableWindow().setImmortal(true);
        root.setViewFilter(panes::contains);
        // The grid belongs under the preview, as in Persona: you scrub the grid and read the result directly above
        // it, where side by side makes that a saccade across the screen.
        var columns = root.splitStyle(
                        style -> style.percentage(26).minPercentage(12).maxPercentage(45))
                .splitNew(YogaEdge.LEFT);
        SplittableWindow detailsWindow = columns.getFirst().setImmortal(true);
        var rows = columns.getSecond()
                .setImmortal(true)
                .splitStyle(style -> style.percentage(58).minPercentage(20).maxPercentage(85))
                .splitNew(YogaEdge.TOP);
        SplittableWindow previewWindow = rows.getFirst().setImmortal(true);
        SplittableWindow canvasWindow = rows.getSecond().setImmortal(true);

        dock(detailsWindow, pane("es.blendspace.details", Icons.SETTINGS, details));
        dock(previewWindow, pane("es.abp.preview.title", Icons.MESH, preview));
        dock(canvasWindow, pane("es.blendspace.layout", Icons.NODE, canvasPane()));
        addChild(root);
        setDynamicName(this::tabName);

        addEventListener(UIEvents.TICK, e -> tick());
        rebuildDetails();
    }

    /**
     * The grid plus its toolbar.
     *
     * <p>A Save button of its own: the blueprint editor inherits one from LDLib's graph editor, and this view is not
     * one. Ctrl+S is bound too, because that is the first thing anyone tries.
     */
    private UIElement canvasPane() {
        UIElement container = new UIElement().layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        UIElement toolbar = new UIElement().layout(l -> {
            l.widthPercent(100);
            l.height(14);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingAll(1);
        });
        saveButton.setText("ldlib.gui.editor.menu.save").setOnClick(e -> save()).layout(l -> {
            l.width(40);
            l.height(12);
        });
        toolbar.addChild(saveButton);
        container.addChild(toolbar);
        container.addChild(canvas);
        container.addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        return container;
    }

    /** Ctrl+S saves, matching every other document editor in the app. */
    private void onKeyDown(UIEvent event) {
        if (event.keyCode == GLFW.GLFW_KEY_S && Screen.hasControlDown()) {
            save();
            event.stopPropagation();
        }
    }

    private static View pane(String name, IGuiTexture icon, UIElement content) {
        View view = new View(name, icon);
        view.addChild(content);
        return view;
    }

    private void dock(SplittableWindow window, View view) {
        ViewContainer container = window.getViewContainer();
        if (container != null) {
            container.addView(view);
            panes.add(view);
            // and tell the shell to refuse it, so confinement holds in both directions
            DocumentPanes.confine(view);
        }
    }

    /** Hands this document's panes back to the shell's care once the document is gone. */
    private void releasePanes() {
        // the viewport's own object tree, told rather than dropped — see AnimPreviewPanel.dispose
        preview.dispose();
        for (View pane : panes) {
            DocumentPanes.release(pane);
        }
    }

    // ---- the synthetic blueprint the preview runs

    /**
     * The smallest graph that plays this asset: a Blend Space node fed by two variables, or, while the samples are
     * additive, an Aim Offset over a base. An additive sample plays as its difference from its base, and that
     * difference shown on its own is no pose at all. The base is the one the samples were measured from (the clip their
     * Base Animation names, played), so the space looks as it will on a character in that pose; with no base clip, the
     * rig's rest pose. Unreal's aim offset editor shows one over a base too, a Preview Base Pose chosen by hand. Which of
     * the two runs, and the base, are variables the view sets, so changing the samples does not need a new graph.
     *
     * <p>The Aim Offset's blend space is a variable too, naming the space only while it is additive. Named outright, it
     * was bound for every space, and binding checks what feeds an additive input: each plain space edited logged its
     * every sample as "not marked additive".
     */
    private AnimationBlueprint buildPreviewBlueprint() {
        AnimGraph graph = new AnimGraph(true);
        CustomGraphModelImpl model = (CustomGraphModelImpl) graph.graphModel;
        NodeModel node = create(model, BlendSpacePlayerEditorNode.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(node, "blendSpace", LIVE_REF);
        NodeModel offset = create(model, AimOffsetEditorNode.class, new Vector2f(0, 120));
        GraphAuthoring.setOption(offset, "blendSpace", new PinnableValue<>(true, ""));
        // its clip a pin, fed by the variable the view writes the samples' base clip into
        NodeModel base = create(model, SequencePlayerEditorNode.class, new Vector2f(-160, 160));
        GraphAuthoring.setOption(base, "clip", new PinnableValue<>(true, ""));
        NodeModel pick = create(model, BlendByEditorNodes.ByBool.class, new Vector2f(200, 60));
        GraphAuthoring.setOption(pick, "trueBlendTime", 0f);
        GraphAuthoring.setOption(pick, "falseBlendTime", 0f);

        AnimationBlueprint blueprint = new AnimationBlueprint(graph);
        blueprint.setPreviewSubject(document.previewSubject());
        var x = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(x, "X");
        var y = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(y, "Y");
        var additive = blueprint.addVariable(VarType.BOOL);
        blueprint.renameVariable(additive, ADDITIVE_VAR);
        var baseClip = blueprint.addVariable(EsVarTypes.of(EsAssetTypeHandles.of(ESAssetKinds.CLIP)));
        blueprint.renameVariable(baseClip, BASE_VAR);
        NodeModel getBase = AbpVariableNodes.create(model, baseClip, new Vector2f(-320, 160), false);
        if (getBase != null) {
            wire(model, getBase, "out", base, "clip");
        }
        wire(model, base, "pose", offset, "base");
        var space = blueprint.addVariable(EsVarTypes.of(EsAssetTypeHandles.of(ESAssetKinds.BLEND_SPACE)));
        blueprint.renameVariable(space, SPACE_VAR);
        NodeModel getSpace = AbpVariableNodes.create(model, space, new Vector2f(-160, 220), false);
        if (getSpace != null) {
            wire(model, getSpace, "out", offset, "blendSpace");
        }

        wire(model, node, "pose", pick, "false");
        wire(model, offset, "pose", pick, "true");
        NodeModel output = findNode(model, OutputPoseEditorNode.class);
        if (output != null) {
            wire(model, pick, "pose", output, "result");
        }
        NodeModel getX = AbpVariableNodes.create(model, x, new Vector2f(-160, -30), false);
        NodeModel getY = AbpVariableNodes.create(model, y, new Vector2f(-160, 30), false);
        NodeModel getAdditive = AbpVariableNodes.create(model, additive, new Vector2f(-160, 90), false);
        for (NodeModel player : List.of(node, offset)) {
            if (getX != null) {
                wire(model, getX, "out", player, "x");
            }
            if (getY != null) {
                wire(model, getY, "out", player, "y");
            }
        }
        if (getAdditive != null) {
            wire(model, getAdditive, "out", pick, "active");
        }
        return blueprint;
    }

    /** The preview's switch between the plain blend space and the aim offset over a base. */
    private static final String ADDITIVE_VAR = "Additive";

    /** The clip the aim offset's base plays: the additive samples' Base Animation, or none for the rest pose. */
    private static final String BASE_VAR = "PreviewBase";

    /** The aim offset's blend space: this one while the samples are additive, none otherwise. */
    private static final String SPACE_VAR = "PreviewSpace";

    private static NodeModel create(CustomGraphModelImpl model, Class<? extends Node> type, Vector2f at) {
        var data = new GraphNodeCreationData(model, at, SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, type);
    }

    /**
     * The first additive sample's clip, or null when none is: whether the preview plays the space as an aim offset,
     * and which base it measured its samples from.
     */
    @Nullable
    private Clip firstAdditiveSample() {
        var assets = ESAssets.installed(true);
        for (String ref : document.clipRefs()) {
            Clip clip = ref == null || ref.isEmpty() ? null : assets.get(ESAssetKinds.CLIP, ref);
            if (clip != null && clip.additive().isAdditive()) {
                return clip;
            }
        }
        return null;
    }

    private static void wire(CustomGraphModelImpl model, NodeModel from, String fromPort, NodeModel to, String toPort) {
        PortModel out = port(from, fromPort, false);
        PortModel in = port(to, toPort, true);
        if (out != null && in != null) {
            model.createWire(in, out);
        }
    }

    @Nullable
    private static PortModel port(NodeModel node, String portId, boolean input) {
        for (PortModel port : input ? node.getInputsByDisplayOrder() : node.getOutputsByDisplayOrder()) {
            if (portId.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    @Nullable
    private static NodeModel findNode(CustomGraphModelImpl model, Class<?> nodeClass) {
        for (AbstractNodeModel node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    // ---- live wiring

    private void tick() {
        commitPendingEdit();
        var driver = preview.driver();
        if (driver == null) {
            return;
        }
        // attaching is what invalidates the binding, so it must not happen every tick: that rebuilt the instance
        // every frame and the phase never advanced. setOnDriverBuilt covers the normal path; this only catches a
        // driver that appeared some other way.
        if (attachedTo != driver) {
            attachedTo = driver;
            attachLiveResolver(driver);
        }
        if (driver.instance() != null) {
            writeCursor(canvas.cursorX(), canvas.cursorY());
        }
    }

    /** The resolver reads the mutable document, so one attach keeps answering with current samples. */
    private void attachLiveResolver(AnimationBlueprintComponent driver) {
        attachedTo = driver;
        Clip additive = firstAdditiveSample();
        additivePreview = additive != null;
        previewBase = additive == null || !additive.additive().basePose().needsBaseClip()
                ? ""
                : additive.additive().baseClipRef();
        driver.setLiveBlendSpaces(name -> LIVE_REF.equals(name) ? document.toAsset() : null);
    }

    /** A sample moved or was added: the binding has to be rebuilt to re-triangulate. */
    private void onLayoutEdited() {
        markDirty();
        var driver = preview.driver();
        if (driver != null) {
            attachLiveResolver(driver); // re-attaching is what invalidates the binding
        }
    }

    private void onCursorMoved(Vector2f cursor) {
        writeCursor(cursor.x, cursor.y);
    }

    private void writeCursor(float x, float y) {
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
        if (instance == null) {
            return;
        }
        int slotX = instance.paramIndex("X");
        int slotY = instance.paramIndex("Y");
        if (slotX >= 0) {
            instance.setFloat(slotX, x);
        }
        if (slotY >= 0) {
            instance.setFloat(slotY, y);
        }
        int slotAdditive = instance.paramIndex(ADDITIVE_VAR);
        if (slotAdditive >= 0) {
            instance.setBool(slotAdditive, additivePreview);
        }
        int slotBase = instance.refIndex(BASE_VAR);
        if (slotBase >= 0 && !previewBase.equals(instance.getRef(slotBase))) {
            instance.setRef(slotBase, previewBase);
        }
        int slotSpace = instance.refIndex(SPACE_VAR);
        String space = additivePreview ? LIVE_REF : "";
        if (slotSpace >= 0 && !space.equals(instance.getRef(slotSpace))) {
            instance.setRef(slotSpace, space);
        }
    }

    /**
     * {@link #firstAdditiveSample()}'s answers as of the last rebind: asked per tick, it was an asset lookup per
     * sample.
     */
    private boolean additivePreview;

    private String previewBase = "";

    // ---- Asset Details

    /** The selected sample, so its group opens expanded when the pane is rebuilt. */
    @Nullable
    private BlendSpaceDocument.Sample selectedSample;

    private void onSampleSelected(BlendSpaceDocument.Sample sample) {
        selectedSample = sample;
        rebuildDetails();
    }

    /**
     * What the preview subject row calls. A view setting, not an edit: the subject goes to the library sidecar at
     * once and never into the asset, so choosing one does not dirty the document (see
     * {@code BlendSpaceDocument.previewSubject}).
     */
    public void choosePreview(PreviewSubject subject) {
        document.setPreviewSubject(subject);
        previewBlueprint.setPreviewSubject(subject); // the panel polls this
        EditorMeta.setPreview(assetPath, subject, "");
    }

    /**
     * Rebuilds the whole details pane.
     *
     * <p>One pane holding everything (axes AND samples) rather than a separate inspector that swaps contents on
     * selection: with a swapping inspector you cannot see a sample's coordinates and the axis range they are relative
     * to at the same time, which is exactly the comparison placing a sample requires.
     */
    public void rebuildDetails() {
        details.clear();
        var rows = details.inspect(IConfigurable.create(father -> {
            // one subject, one row (see PreviewRows)
            father.addConfigurator(
                    PreviewRows.subjectRow("es.preview.subject", document::previewSubject, this::choosePreview));
            father.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                    "es.blendspace.two_dimensional",
                    document::isTwoDimensional,
                    value -> {
                        document.setTwoDimensional(value);
                        onLayoutEdited();
                        rebuildDetails(); // a second axis group appears or disappears
                    },
                    document.isTwoDimensional(),
                    false)));
            father.addConfigurator(axisGroup("es.blendspace.axis_x", document.axisX()));
            if (document.isTwoDimensional()) {
                father.addConfigurator(axisGroup("es.blendspace.axis_y", document.axisY()));
            }
            father.addConfigurator(samplesGroup());
        }));
        if (!writable && rows != null) {
            ReadOnlyRows.apply(rows);
        }
    }

    /**
     * One axis's settings in Unreal's order ({@code FBlendSpaceDetails::CustomizeDetails}): the
     * {@code FBlendParameter} rows, then Smoothing Time, Smoothing Type, Damping Ratio and Max Speed.
     *
     * <p>The last three have edit conditions (Type needs a Smoothing Time, Damping Ratio a Spring Damper, Max Speed an
     * Exponential or a Spring Damper). Unreal greys them out; here they are hidden, because an LDLib2 configurator has
     * no disabled look and a row that looks editable but changes nothing is worse than no row (the Anim Dynamics panel
     * hides its conditional rows for the same reason). Shown and hidden every tick rather than rebuilt, so typing into
     * Smoothing Time (whose first keystroke may well be a 0) never tears down the field being typed into.
     */
    private ConfiguratorGroup axisGroup(String title, BlendSpaceDocument.Axis axis) {
        ConfiguratorGroup group = new ConfiguratorGroup(title, false);
        group.addConfigurator(new StringConfigurator(
                "es.blendspace.axis_name",
                axis::name,
                value -> {
                    axis.setName(value);
                    markDirty();
                },
                axis.name(),
                false));
        group.addConfigurator(new NumberConfigurator(
                        "es.blendspace.axis_min",
                        axis::min,
                        value -> {
                            axis.setMin(value.floatValue());
                            onLayoutEdited();
                        },
                        axis.min(),
                        false)
                .setWheel(0.1f)
                .setTips("es.blendspace.axis_min.tips"));
        group.addConfigurator(new NumberConfigurator(
                        "es.blendspace.axis_max",
                        axis::max,
                        value -> {
                            axis.setMax(value.floatValue());
                            onLayoutEdited();
                        },
                        axis.max(),
                        false)
                .setWheel(0.1f)
                .setTips("es.blendspace.axis_max.tips"));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new NumberConfigurator(
                        "es.blendspace.axis_divisions",
                        axis::divisions,
                        value -> {
                            axis.setDivisions(value.intValue());
                            markDirty();
                        },
                        axis.divisions(),
                        false)
                .setRange(1, 64)
                .setWheel(1f)
                .setTips("es.blendspace.axis_divisions.tips")));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                        "es.blendspace.axis_snap",
                        axis::snap,
                        value -> {
                            axis.setSnap(value);
                            markDirty();
                        },
                        axis.snap(),
                        false)
                .setTips("es.blendspace.axis_snap.tips")));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new BooleanConfigurator(
                        "es.blendspace.axis_wrap",
                        axis::wrapInput,
                        value -> {
                            axis.setWrapInput(value);
                            onLayoutEdited();
                        },
                        axis.wrapInput(),
                        false)
                .setTips("es.blendspace.axis_wrap.tips")));
        group.addConfigurator(ConfiguratorLayouts.shrinkLabel(new NumberConfigurator(
                        "es.blendspace.axis_smoothing",
                        axis::smoothingTime,
                        value -> {
                            axis.setSmoothingTime(value.floatValue());
                            onLayoutEdited();
                        },
                        axis.smoothingTime(),
                        false)
                .setRange(0f, null)
                .setWheel(0.05f)
                .setTips("es.blendspace.axis_smoothing.tips")));

        SelectorConfigurator<BlendSpace.SmoothingType> type = new SelectorConfigurator<>(
                "es.blendspace.axis_smoothing_type",
                axis::smoothingType,
                value -> {
                    axis.setSmoothingType(value);
                    onLayoutEdited();
                },
                axis.smoothingType(),
                false,
                List.of(BlendSpace.SmoothingType.values()),
                value -> Component.translatable(value.langKey()).getString());
        type.selector.layout(l -> l.widthPercent(100));
        type.setTips("es.blendspace.axis_smoothing_type.tips");
        Configurator typeRow = ConfiguratorLayouts.shrinkLabel(type);
        Configurator dampingRow = ConfiguratorLayouts.shrinkLabel(new NumberConfigurator(
                        "es.blendspace.axis_damping",
                        axis::dampingRatio,
                        value -> {
                            axis.setDampingRatio(value.floatValue());
                            onLayoutEdited();
                        },
                        axis.dampingRatio(),
                        false)
                .setRange(0f, null)
                .setWheel(0.05f)
                .setTips("es.blendspace.axis_damping.tips"));
        Configurator maxSpeedRow = ConfiguratorLayouts.shrinkLabel(new NumberConfigurator(
                        "es.blendspace.axis_max_speed",
                        axis::maxSpeed,
                        value -> {
                            axis.setMaxSpeed(value.floatValue());
                            onLayoutEdited();
                        },
                        axis.maxSpeed(),
                        false)
                .setRange(0f, null)
                .setWheel(1f)
                .setTips("es.blendspace.axis_max_speed.tips"));
        group.addConfigurator(typeRow);
        group.addConfigurator(dampingRow);
        group.addConfigurator(maxSpeedRow);
        Runnable conditions = () -> {
            BlendSpace.Smoothing smoothing = axis.smoothing();
            typeRow.setDisplay(smoothing.isEnabled());
            dampingRow.setDisplay(smoothing.usesDampingRatio());
            maxSpeedRow.setDisplay(smoothing.usesMaxSpeed());
        };
        conditions.run();
        group.addEventListener(UIEvents.TICK, e -> conditions.run());
        return group;
    }

    /** What the canvas's second marker shows: where the running preview is actually sampling. */
    @Nullable
    private float[] previewFilteredPosition() {
        var driver = preview.driver();
        var instance = driver == null ? null : driver.instance();
        var node = instance == null ? null : instance.debugFindBlendSpaceNode();
        return node == null ? null : node.debugFilteredPosition(instance);
    }

    /** Every sample, addressable without hunting for its dot — Persona's Blend Samples list. */
    private ConfiguratorGroup samplesGroup() {
        var samples = document.samples();
        ConfiguratorGroup group = new ConfiguratorGroup("es.blendspace.samples", false);
        group.setLabel(Component.translatable("es.blendspace.samples", samples.size()));
        for (int i = 0; i < samples.size(); i++) {
            BlendSpaceDocument.Sample sample = samples.get(i);
            group.addConfigurator(sampleGroup(sample, i));
        }
        return group;
    }

    private ConfiguratorGroup sampleGroup(BlendSpaceDocument.Sample sample, int index) {
        String label = AssetLookup.displayName(sample.clipRef);
        ConfiguratorGroup group = new ConfiguratorGroup("es.blendspace.sample", false);
        Component clip =
                label.isEmpty() ? Component.translatable("es.blendspace.sample.no_clip") : Component.literal(label);
        group.setLabel(Component.empty().append(clip).append(" (" + index + ")"));
        group.setCollapse(sample != selectedSample);
        group.addConfigurator(new AssetRefConfigurator<>(
                "es.node.option.clip",
                () -> sample.clipRef,
                ref -> {
                    sample.clipRef = ref;
                    onLayoutEdited();
                    rebuildDetails();
                },
                ClipResource.INSTANCE,
                Clip.class,
                name -> Icons.FILE));
        group.addConfigurator(
                coordinateRow("es.blendspace.sample_x", () -> sample.x, value -> sample.x = value, document::snapX));
        if (document.isTwoDimensional()) {
            group.addConfigurator(coordinateRow(
                    "es.blendspace.sample_y", () -> sample.y, value -> sample.y = value, document::snapY));
        }
        group.addConfigurator(
                ConfiguratorLayouts.shrinkLabel(new ButtonConfigurator("es.blendspace.delete_sample", click -> {
                    document.removeSample(sample);
                    if (selectedSample == sample) {
                        selectedSample = null;
                        canvas.selectSample(null);
                    }
                    onLayoutEdited();
                    rebuildDetails();
                })));
        return group;
    }

    // ---- document

    public BlendSpaceDocument document() {
        return document;
    }

    /** Where the space lives — the key its preview choice is recorded under. */
    @Nullable
    public IResourcePath assetPath() {
        return assetPath;
    }

    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
        if (assetPath != null) {
            document.setName(assetPath.getResourceName());
        }
    }

    @Override
    public boolean saveDocument() {
        if (!writable) {
            return false;
        }
        save();
        return true;
    }

    /**
     * Closing an unmodified document just closes it; a modified one offers to save.
     *
     * <p>{@code View}'s default asks "really close?" every time and never mentions saving: noise when there is nothing
     * to lose, and no way to keep the work when there is. This mirrors the blueprint editor.
     */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            releasePanes();
            closeImmediately();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        shouldSave -> {
                            if (shouldSave) {
                                save();
                            }
                            releasePanes();
                            closeImmediately();
                        },
                        Runnables.doNothing())
                .show(getModularUI());
    }

    /**
     * A sample's coordinate typed in: taken as typed while the field has the keys, then put on the axis's range and
     * grid when it lets go, where a drag on the grid would have put it. Placing it on every keystroke would rewrite
     * "0." to "0.0" mid-word.
     */
    private NumberConfigurator coordinateRow(
            String key, Supplier<Float> get, Consumer<Float> set, Function<Float, Float> place) {
        NumberConfigurator row = new NumberConfigurator(
                key,
                get::get,
                value -> {
                    set.accept(value.floatValue());
                    onLayoutEdited();
                },
                get.get(),
                false);
        row.setWheel(0.1f);
        row.textField.addEventListener(UIEvents.BLUR, e -> {
            float placed = place.apply(get.get());
            if (placed != get.get()) {
                row.textField.setText(String.valueOf(placed), true);
            }
        });
        return row;
    }

    // ---- history: the whole document before and after each edit, as the clip editor keeps it

    /** The document as of the last history entry. */
    private BlendSpaceDocument committed;

    /** Something changed since {@link #committed}; recorded once the mouse is up, so a drag is one entry. */
    private boolean editPending;

    private void commitPendingEdit() {
        if (!editPending || isMouseDown(0)) {
            return;
        }
        editPending = false;
        BlendSpaceDocument now = document.copy();
        if (now.sameAs(committed)) {
            return;
        }
        BlendSpaceDocument before = committed;
        committed = now;
        Editor editor = getEditor();
        if (editor != null) {
            // execute = false: the edit already happened, this only records how to get back
            editor.historyView.pushHistory(
                    Component.translatable("es.blendspace.history.edit"),
                    EditAction.of(() -> applyState(now), () -> applyState(before)),
                    null,
                    false);
        }
    }

    private void applyState(BlendSpaceDocument state) {
        document.restore(state);
        committed = document.copy();
        // the samples are new objects, so nothing may keep pointing at an old one
        selectedSample = null;
        canvas.selectSample(null);
        onLayoutEdited();
        editPending = false;
        rebuildDetails();
    }

    public void save() {
        if (!writable) {
            return;
        }
        onSaved.accept(document.toAsset());
        dirty = false;
        saveButton.setActive(false);
    }

    public boolean isDirty() {
        return dirty;
    }

    private void markDirty() {
        if (!writable) {
            return;
        }
        editPending = true;
        dirty = true;
        saveButton.setActive(true);
    }

    private Component tabName() {
        String name = assetPath == null ? document.name() : AssetLookup.displayName(assetPath);
        if (!writable) {
            return Component.translatable("es.abp.read_only_tab", name);
        }
        return Component.literal(dirty ? name + " *" : name);
    }
}
