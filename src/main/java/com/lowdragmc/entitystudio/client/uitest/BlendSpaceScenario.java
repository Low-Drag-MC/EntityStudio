package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.network.chat.Component;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.blendspace.BlendSpaceEditorView;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The blend space editor end to end, on the fox's Survey / Walk / Run.
 *
 * <p>The headline assertion is not that the weights move — it is that the <b>posed skeleton</b>
 * moves. Node weights, sample phases and parameter plumbing can all be correct while the preview
 * shows one frozen pose, which is exactly the regression this scenario exists to catch, so the pose
 * is fingerprinted through what the renderer resolves to rather than through the driver's own
 * output.
 *
 * <p>Second: every contributing sample sits at the same fraction of its <i>own</i> cycle. That is
 * the "no foot sliding" criterion (doc 06 §5.7) stated in a way that is observable, and it only
 * means anything because the three clips have genuinely different durations.
 */
@LDLRegisterClient(name = "es_blend_space", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlendSpaceScenario implements UIScenario {

    private static final String NODES_BEFORE = "nodes_before";
    private static final String SIDECAR_PREFAB = "sidecar_prefab";
    private static final String SIDECAR_OLD_PATH = "sidecar_old_path";
    private static final String SIDECAR_NEW_PATH = "sidecar_new_path";
    private static final String LOW = "fingerprint_low";
    private static final String HERE = "fingerprint_here";
    /** The smallest |Direction| the grid's smoothed marker showed while crossing the seam. */
    private static final String SEAM_NEAREST_AHEAD = "seam_nearest_ahead";
    private static final String SEAM_POLLS = "seam_polls";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "blendspace", "preview").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.check("the fox source imported its three locomotion clips", ctx -> {
            var clips = EsFixtures.locomotionClips();
            ctx.log("locomotion clips = " + clips);
            return clips.size() == 3;
        }).check("and they have genuinely different durations", ctx -> {
            var durations = EsFixtures.locomotionClips().stream().map(EsFixtures::clipDuration).toList();
            ctx.log("clip durations = " + durations);
            // same-length clips would stay in step by accident and prove nothing about the phase
            return durations.stream().distinct().count() == 3;
        });

        // ---- 1D: Survey / Walk / Run along a Speed axis ----
        s.settleMs(1500).step("create and open a 1D blend space", ctx -> EsFixtures.createAndOpenBlendSpace(ctx, false))
                .waitUntil("the blend space preview compiled", ctx -> {
                    var driver = driver(ctx);
                    return driver != null && driver.instance() != null;
                });
        EsUiTest.collapseScene(s, EsUiTest::blendSpaceView);
        s.step("id the blend space canvas", ctx -> view(ctx).canvas().setId(EsUiTest.BLEND_CANVAS.substring(1)))
                .screenshot("40_bs_1d_editor");

        // Freeze playback before measuring: the pose changes with TIME as well as with the blend
        // position, and a fingerprint taken while the clips run cannot tell the two apart. Paused,
        // the component still re-evaluates at dt=0, so the pose reflects the parameter only.
        s.settleMs(400).step("pause the preview", ctx -> {
            AnimationBlueprintComponent driver = driver(ctx);
            ctx.require("there is a preview driver", driver != null);
            driver.pause();
        });

        s.group("the preview is driven by the blend space, and only by it", g -> g
                .check("the preview tree has exactly one animation source", ctx -> {
                    var root = root(ctx);
                    int sources = root == null ? -1 : EsUiTest.countPoseSources(root);
                    ctx.log("pose sources in the preview tree = " + sources);
                    // An import hands every model a single-clip Animation component so it moves out
                    // of the box, and that component sits nearer the meshes than this panel's
                    // driver. A second source does not blend with the blueprint — it replaces it.
                    return sources == 1;
                })
                .check("and the renderer resolves to the blueprint under edit",
                        ctx -> EsUiTest.renderedPoseSource(root(ctx)) == driver(ctx))
                .check("the editor preview is GPU-skinned, not CPU-skinned", ctx -> {
                    int fallbacks = com.lowdragmc.entitystudio.client.render.RenderPaths
                            .total(com.lowdragmc.entitystudio.client.render.RenderPath.CPU);
                    ctx.log("immediate-mode submissions so far = " + fallbacks + " ("
                            + com.lowdragmc.entitystudio.client.render.RenderPaths.summary() + ")");
                    // the editor draws through the same GPU path the world does (doc 08 §2.2);
                    // falling back to CPU skinning is correct but an order of magnitude slower, and
                    // otherwise completely invisible
                    return fallbacks == 0;
                })
                .check("the blend space bound without diagnostics", ctx -> {
                    var instance = instance(ctx);
                    var diagnostics = instance == null ? List.of() : instance.binding().diagnostics();
                    ctx.log("binding diagnostics = " + diagnostics);
                    // an unresolved clip, or a joint the skeleton does not have, degrades that
                    // sample to bind pose — the weights still look perfect and every blend position
                    // then looks identical
                    return diagnostics.isEmpty();
                }));

        // Asserted by WRITING the blend position, not by dragging: the drag is a cursor gesture that
        // can miss, and a pose check hanging off it would report "the blend is broken" for a miss.
        // The drag itself is asserted below, on the crosshair it is supposed to move.
        // Both samples in ONE step, deliberately. The canvas re-asserts the crosshair's value into
        // the instance every frame, so a written blend position only survives until the next one —
        // split this across two steps and the second reading is of the first position again, which
        // reads as "the blend does nothing" no matter how well it works.
        s.group("the posed skeleton follows the blend position", g -> g
                .step("fingerprint the pose at each end of the axis", ctx -> {
                    writeCursor(ctx, 0f, 0f);
                    float low = EsUiTest.poseFingerprint(root(ctx));
                    writeCursor(ctx, 480f, 0f);
                    float high = EsUiTest.poseFingerprint(root(ctx));
                    ctx.log("pose fingerprint low=" + low + " high=" + high);
                    ctx.put(LOW, Math.abs(high - low));
                })
                .check("moving the blend position changed the posed skeleton",
                        ctx -> ctx.<Float>get(LOW) > 1e-3f));

        EsUiTest.drag(s, "scrub the crosshair to the walk-run stretch",
                ctx -> scrubPoint(ctx, 90f, 0f), ctx -> scrubPoint(ctx, 480f, 0f));
        s.settleMs(300).step("resume the preview", ctx -> {
            AnimationBlueprintComponent driver = driver(ctx);
            if (driver != null) {
                driver.play();
            }
        });

        s.group("the crosshair drives the preview", g -> g
                .check("the drag moved it to the walk-run stretch", ctx -> {
                    float x = view(ctx).canvas().cursorX();
                    ctx.log("1D crosshair X = " + x + ", live X param = " + param(ctx, "X"));
                    return x > 400f && x < 600f;
                })
                .check("and the crosshair value reaches the running instance",
                        ctx -> Math.abs(param(ctx, "X") - view(ctx).canvas().cursorX()) < 1f)
                .check("a point between two samples blends both of them", ctx -> {
                    ctx.log("contributing samples = " + contributingSamples(ctx));
                    return contributingSamples(ctx) >= 2;
                }));
        phaseLocked(s, "1D");
        s.screenshot("41_bs_1d_blended");
        phaseLocked(s, "1D after the capture");

        // ---- 2D: the same clips over Speed x Direction ----
        s.settleMs(1500).step("create and open a 2D blend space", ctx -> EsFixtures.createAndOpenBlendSpace(ctx, true))
                .waitUntil("the 2D preview compiled", ctx -> {
                    var driver = driver(ctx);
                    return driver != null && driver.instance() != null;
                })
                // the grid re-lays out when the pane swaps, and a drag that starts before it has
                // settled lands its first move outside the plot
                .settleMs(800).step("id the 2D canvas",
                        ctx -> view(ctx).canvas().setId(EsUiTest.BLEND_CANVAS.substring(1)))
                .screenshot("42_bs_2d_editor");

        EsUiTest.drag(s, "scrub across the 2D grid",
                ctx -> scrubPoint(ctx, 120f, 120f), ctx -> scrubPoint(ctx, 480f, -120f));
        s.group("both axes reach the preview", g -> g
                .check("the 2D crosshair moved on X", ctx -> {
                    ctx.log("2D crosshair = (" + view(ctx).canvas().cursorX() + ", "
                            + view(ctx).canvas().cursorY() + "), live params = ("
                            + param(ctx, "X") + ", " + param(ctx, "Y") + ")");
                    return view(ctx).canvas().cursorX() > 400f && view(ctx).canvas().cursorX() < 600f;
                })
                .check("the 2D crosshair moved on Y", ctx -> view(ctx).canvas().cursorY() < -60f)
                .check("and both values reach the running instance",
                        ctx -> Math.abs(param(ctx, "X") - view(ctx).canvas().cursorX()) < 1f
                                && Math.abs(param(ctx, "Y") - view(ctx).canvas().cursorY()) < 1f)
                .check("a 2D point blends its surrounding triangle",
                        ctx -> contributingSamples(ctx) >= 2));
        phaseLocked(s, "2D");

        s.group("the 2D grid poses the skeleton too", g -> g
                .step("fingerprint the pose at two corners", ctx -> {
                    AnimationBlueprintComponent driver = driver(ctx);
                    ctx.require("there is a 2D preview driver", driver != null);
                    driver.pause();
                    writeCursor(ctx, 480f, -120f);
                    float here = EsUiTest.poseFingerprint(root(ctx));
                    writeCursor(ctx, -120f, 120f);
                    float there = EsUiTest.poseFingerprint(root(ctx));
                    ctx.log("2D pose fingerprints " + here + " vs " + there);
                    ctx.put(HERE, Math.abs(here - there));
                    driver.play();
                })
                .check("moving across the grid changed the posed skeleton",
                        ctx -> ctx.<Float>get(HERE) > 1e-3f))
                .screenshot("43_bs_2d_blended");

        // ---- the vertical axis's smoothing rows and Wrap Input (Unreal's axis settings) ----
        //
        // Driven through the widgets' own setters, so each row's writer runs — which is what a click
        // does. The fixture's Direction axis is an Exponential, so the rows start on that condition.
        s.group("the smoothing rows show only what the smoothing type uses, as Unreal's edit conditions say",
                g -> g
                        .check("an Exponential shows its type and speed limit, not a damping ratio", ctx -> {
                            ctx.log("vertical axis rows shown: " + shownRows(ctx));
                            return row(ctx, SelectorConfigurator.class, "es.blendspace.axis_smoothing_type").isDisplayed()
                                    && !row(ctx, NumberConfigurator.class, "es.blendspace.axis_damping").isDisplayed()
                                    && row(ctx, NumberConfigurator.class, "es.blendspace.axis_max_speed").isDisplayed();
                        })
                        // the settle BEFORE the step it follows: `.settleMs(n).step()` runs the step
                        // and then waits, so the rows' tick has flipped them by the checks
                        .settleMs(300).step("pick Spring Damper",
                                ctx -> selectSmoothing(ctx, BlendSpace.SmoothingType.SPRING_DAMPER))
                        .check("the document took it", ctx -> view(ctx).document().axisY().smoothingType()
                                == BlendSpace.SmoothingType.SPRING_DAMPER)
                        .check("and now the damping ratio is a row", ctx -> {
                            ctx.log("vertical axis rows shown: " + shownRows(ctx));
                            return row(ctx, NumberConfigurator.class, "es.blendspace.axis_damping").isDisplayed();
                        })
                        .settleMs(300).step("pick Averaged",
                                ctx -> selectSmoothing(ctx, BlendSpace.SmoothingType.AVERAGED))
                        .check("a windowed type has neither a damping ratio nor a speed limit", ctx -> {
                            ctx.log("vertical axis rows shown: " + shownRows(ctx));
                            return !row(ctx, NumberConfigurator.class, "es.blendspace.axis_damping").isDisplayed()
                                    && !row(ctx, NumberConfigurator.class, "es.blendspace.axis_max_speed").isDisplayed();
                        })
                        .step("back to Spring Damper for what follows",
                                ctx -> selectSmoothing(ctx, BlendSpace.SmoothingType.SPRING_DAMPER)));

        // ⚠️ The control first: without Wrap Input a turn across the seam goes back across the grid.
        // Without it the second half could pass on a drive that never reached the seam.
        seamCrossing(s, "without Wrap Input");
        s.group("without Wrap Input the preview point goes back across the grid", g -> g
                .check("it passed through straight ahead on the way", ctx -> {
                    float nearest = ctx.get(SEAM_NEAREST_AHEAD);
                    ctx.log("closest the smoothed Direction came to 0: " + nearest);
                    return nearest < 90f;
                }));

        s.step("switch Wrap Input on for the vertical axis", ctx -> {
            BooleanConfigurator wrap = row(ctx, BooleanConfigurator.class, "es.blendspace.axis_wrap");
            ctx.require("the Wrap Input row is off to start with", !wrap.toggle.isOn());
            // the second argument is "tell the listeners", which is the row's writer
            wrap.toggle.setOn(true, true);
        }).settleMs(300).check("the document and the asset it saves both wrap", ctx ->
                view(ctx).document().axisY().wrapInput() && view(ctx).document().toAsset().axisY().wrapInput());

        seamCrossing(s, "with Wrap Input");
        s.group("with Wrap Input the preview point goes round through the edge", g -> g
                .check("it never left the back of the grid", ctx -> {
                    float nearest = ctx.get(SEAM_NEAREST_AHEAD);
                    ctx.log("closest the smoothed Direction came to 0: " + nearest);
                    return nearest > 165f;
                })
                .check("and it settled where it was sent", ctx -> {
                    float[] filtered = view(ctx).canvas().filteredPosition();
                    ctx.log("the grid's second marker is at " + Arrays.toString(filtered));
                    return filtered != null && Math.abs(filtered[1] - (-170f)) < 2f;
                }))
                .screenshot("43b_bs_wrapped");

        // ---- and the point of the whole asset: drag it into an Animation Blueprint ----
        s.group("saving, then using it in a blueprint", g -> g
                // the real Save button rather than save(): the asset had no save UI at all until
                // recently, so the button existing and working is the thing worth asserting
                .step("id the Save button", ctx -> view(ctx).saveButton().setId("es_bs_save"))
                .click("#es_bs_save")
                .check("the Save button wrote the asset back", ctx -> !view(ctx).isDirty())
                .check("and the library holds it",
                        ctx -> EsUiTest.firstRef(BlendSpaceResource.INSTANCE, null) != null));

        // ---- the preview choice is a view setting in the library sidecar, and it follows the asset ----
        //
        // ⚠️ Not in the asset, so choosing it is not an edit; and not append-only: a rename moves the
        // record, a removal takes it along (the removal is at the very end, after the drag below).
        s.group("the preview choice lives in the library sidecar and follows the asset", g -> g
                .check("nothing is recorded for a space that was only inferred", ctx -> {
                    IResourcePath path = view(ctx).assetPath();
                    ctx.require("the open space has a path", path != null);
                    ctx.log("inferred subject = " + view(ctx).document().previewSubject());
                    return !EditorMeta.has(path) && view(ctx).document().previewSubject().isSourceModel();
                })
                .step("pick a prefab as the subject, the way the Preview Prefab row does", ctx -> {
                    // the first prefab with a rig — what the row lists; a camera-only prefab exists
                    // and can stand nothing up
                    PreviewSubject chosen = null;
                    for (var id : PrefabLoader.list()) {
                        PreviewSubject candidate = PreviewSubject.prefab(id.toString());
                        if (!PreviewRig.skeletonRefOf(candidate).isEmpty()) {
                            chosen = candidate;
                            break;
                        }
                    }
                    ctx.require("the library has a prefab with a rig to point at", chosen != null);
                    ctx.log("prefab subject = " + chosen);
                    ctx.put(SIDECAR_PREFAB, chosen);
                    view(ctx).choosePreview(chosen);
                })
                .check("the sidecar has it and the document is not dirty for it", ctx -> {
                    PreviewSubject recorded = EditorMeta.previewSubject(view(ctx).assetPath());
                    ctx.log("sidecar = " + recorded + ", dirty = " + view(ctx).isDirty());
                    return recorded.equals(ctx.get(SIDECAR_PREFAB)) && !view(ctx).isDirty();
                })
                .step("show the library's own blend spaces in the resource panel", ctx ->
                        ctx.require("the blend space panel opened on the file provider",
                                EsUiTest.openResourceType(ctx, BlendSpaceResource.INSTANCE,
                                        EsUiTest.fileProvider(BlendSpaceResource.INSTANCE))))
                .settleMs(500)
                .step("rename the space through the resource panel", ctx -> {
                    var panel = libraryPanel(ctx);
                    ctx.require("the blend space library panel is on screen", panel != null);
                    IResourcePath before = view(ctx).assetPath();
                    ctx.put(SIDECAR_OLD_PATH, before);
                    // ⚠️ The new path is what the panel answers, not what the open view says
                    // afterwards: the fixture opened this view through a throwaway container, so the
                    // live panel does not know the view and cannot re-point it — a test artefact.
                    IResourcePath after = panel.renameResourceTo(before, "AutoTestBSRenamed");
                    ctx.require("the rename went through", after != null && !after.equals(before));
                    ctx.put(SIDECAR_NEW_PATH, after);
                })
                .check("the record moved with it", ctx -> {
                    IResourcePath before = ctx.get(SIDECAR_OLD_PATH);
                    IResourcePath after = ctx.get(SIDECAR_NEW_PATH);
                    ctx.log("old " + before.getPathWithType() + " recorded = " + EditorMeta.has(before)
                            + "; new " + after.getPathWithType() + " recorded = " + EditorMeta.has(after));
                    return !EditorMeta.has(before)
                            && EditorMeta.previewSubject(after).equals(ctx.get(SIDECAR_PREFAB));
                }));

        s.settleMs(1200).step("create and open a blueprint to drop it into",
                EsFixtures::createAndOpenBlueprint)
                .waitUntil("the blueprint editor is open", ctx -> EsUiTest.blueprintView(ctx) != null);
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        EsUiTest.idGraphCanvas(s);
        s.step("arm a blend space drag", ctx -> {
            String ref = EsUiTest.firstRef(BlendSpaceResource.INSTANCE, null);
            ctx.require("the saved blend space is in the library", ref != null);
            ctx.put(NODES_BEFORE, nodeCount(ctx));
            EsUiTest.armAssetDrag(ctx, BlendSpaceResource.INSTANCE, ref, "blendspace");
        });
        EsUiTest.drag(s, "drop the blend space on the canvas",
                EsUiTest.at(EsUiTest.DRAG_SOURCE), EsUiTest.at(EsUiTest.GRAPH_CANVAS));
        s.check("the drop created a node", ctx -> {
            int after = nodeCount(ctx);
            ctx.log("graph nodes " + ctx.<Integer>get(NODES_BEFORE) + " -> " + after);
            return after > ctx.<Integer>get(NODES_BEFORE);
        }).check("and it is a Blend Space Player carrying the asset reference",
                ctx -> droppedBlendSpaceRef(ctx) != null)
                .screenshot("44_bs_in_abp")
                // last, because the drag above wanted the asset: removing it takes the record too
                .step("remove the renamed space through the resource panel", ctx -> {
                    var panel = libraryPanel(ctx);
                    ctx.require("the blend space library panel is on screen", panel != null);
                    IResourcePath renamed = ctx.get(SIDECAR_NEW_PATH);
                    ctx.require("the renamed space is in the library", panel.resourceProvider.hasResource(renamed));
                    panel.removeResource(renamed, false);
                })
                .check("and its record went with it", ctx -> {
                    IResourcePath removed = ctx.get(SIDECAR_NEW_PATH);
                    var panel = libraryPanel(ctx);
                    boolean stillThere = panel != null && panel.resourceProvider.hasResource(removed);
                    ctx.log("asset still in library = " + stillThere + ", recorded = " + EditorMeta.has(removed));
                    return !stillThere && !EditorMeta.has(removed);
                })
                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /**
     * Sends the preview from Direction +170 to −170 — twenty degrees through straight back — and
     * records, frame by frame through the grid's own second marker, how close the smoothed point
     * came to straight ahead on the way.
     *
     * <p>Through {@code canvas.setCursor}, not the parameters: the view writes the crosshair into the
     * preview every tick, so a parameter written behind its back is overwritten a frame later.
     */
    private static void seamCrossing(ScenarioBuilder s, String label) {
        s.step(label + ": park the preview at +170", ctx -> view(ctx).canvas().setCursor(480f, 170f));
        // ⚠️ a WAIT, not a settle and a check: `.settleMs(n).check()` runs the check first and waits
        // afterwards, which read a point still half way there
        s.timeoutMs(10_000).waitUntil(label + ": the smoothed point gets there first", ctx -> {
            float[] filtered = view(ctx).canvas().filteredPosition();
            return filtered != null && Math.abs(filtered[1] - 170f) < 1f;
        }).step(label + ": send it to −170", ctx -> {
                    ctx.put(SEAM_NEAREST_AHEAD, 180f);
                    ctx.put(SEAM_POLLS, 0);
                    view(ctx).canvas().setCursor(480f, -170f);
                });
        s.timeoutMs(20_000).waitUntil(label + ": watch the smoothed point cross", ctx -> {
            float[] filtered = view(ctx).canvas().filteredPosition();
            if (filtered != null) {
                ctx.put(SEAM_NEAREST_AHEAD, Math.min(ctx.<Float>get(SEAM_NEAREST_AHEAD), Math.abs(filtered[1])));
            }
            int polls = ctx.<Integer>get(SEAM_POLLS) + 1;
            ctx.put(SEAM_POLLS, polls);
            // long enough for the smoothing to have finished whichever way it went: a poll is a
            // frame, and at the fixture's 0.27 s the move is over well inside a second
            return polls >= 180;
        });
    }

    /** One of the vertical axis's rows, found by its label within the Vertical Axis group. */
    private static <T extends Configurator> T row(TestContext ctx, Class<T> type, String labelKey) {
        String wanted = Component.translatable(labelKey).getString();
        List<T> rows = new ArrayList<>();
        collect(verticalAxisGroup(ctx), type, rows);
        for (T row : rows) {
            if (row.label.getText().getString().equals(wanted)) {
                return row;
            }
        }
        throw new IllegalStateException("the vertical axis has no " + labelKey + " row: " + shownRows(ctx));
    }

    private static ConfiguratorGroup verticalAxisGroup(TestContext ctx) {
        String wanted = Component.translatable("es.blendspace.axis_y").getString();
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collect(view(ctx), ConfiguratorGroup.class, groups);
        for (ConfiguratorGroup group : groups) {
            if (group.getLabel().getString().equals(wanted)) {
                return group;
            }
        }
        throw new IllegalStateException("no Vertical Axis group in the details pane");
    }

    /** The labels of the vertical axis's rows that are showing — for the log. */
    private static List<String> shownRows(TestContext ctx) {
        List<Configurator> rows = new ArrayList<>();
        collect(verticalAxisGroup(ctx), Configurator.class, rows);
        List<String> shown = new ArrayList<>();
        for (Configurator row : rows) {
            if (row.isDisplayed() && !(row instanceof ConfiguratorGroup)) {
                shown.add(row.label.getText().getString());
            }
        }
        return shown;
    }

    /**
     * Picks a smoothing type through the selector's own setter — {@code setSelected}, not
     * {@code setValue}, which moves the widget and never tells the row's writer.
     */
    @SuppressWarnings("unchecked")
    private static void selectSmoothing(TestContext ctx, BlendSpace.SmoothingType type) {
        SelectorConfigurator<BlendSpace.SmoothingType> selector =
                row(ctx, SelectorConfigurator.class, "es.blendspace.axis_smoothing_type");
        ctx.require("the Smoothing Type row offers " + type, selector.selector.getCandidates().contains(type));
        selector.selector.setSelected(type);
    }

    private static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (var child : element.getChildren()) {
            collect(child, type, out);
        }
    }

    /** The resource panel for the library's own blend spaces — the provider rename and remove go through. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer<?> libraryPanel(TestContext ctx) {
        return EsUiTest.providerContainer(ctx, BlendSpaceResource.INSTANCE, EsUiTest.fileProvider(BlendSpaceResource.INSTANCE));
    }

    /**
     * Every sample carrying real weight sits at the same normalized phase.
     *
     * <p>The "no foot sliding" exit criterion, stated so it is observable: foot positions are not,
     * phase is.
     */
    private static void phaseLocked(ScenarioBuilder s, String label) {
        s.check("(" + label + ") at least two samples are actually playing", ctx -> {
            float[] phases = phases(ctx);
            ctx.log("sample phases = " + Arrays.toString(phases));
            return phases.length >= 2;
        }).check("(" + label + ") all contributing samples share one normalized phase", ctx -> {
            float[] phases = phases(ctx);
            if (phases.length < 2) {
                return false;
            }
            for (float phase : phases) {
                if (Math.abs(phase - phases[0]) > 1e-4f) {
                    return false;
                }
            }
            return true;
        });
    }

    // ---- lookups ----

    private static BlendSpaceEditorView view(TestContext ctx) {
        BlendSpaceEditorView view = EsUiTest.blendSpaceView(ctx);
        if (view == null) {
            throw new IllegalStateException("no blend space editor is open");
        }
        return view;
    }

    @Nullable
    private static AnimationBlueprintComponent driver(TestContext ctx) {
        BlendSpaceEditorView view = EsUiTest.blendSpaceView(ctx);
        return view == null ? null : view.previewDriver();
    }

    @Nullable
    private static com.lowdragmc.entitystudio.runtime.prefab.ESObject root(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        return driver == null || driver.owner() == null ? null : driver.owner().root();
    }

    @Nullable
    private static AnimGraphInstance instance(TestContext ctx) {
        AnimationBlueprintComponent driver = driver(ctx);
        return driver == null ? null : driver.instance();
    }

    @Nullable
    private static BlendSpaceNode node(TestContext ctx) {
        AnimGraphInstance instance = instance(ctx);
        return instance == null ? null : instance.debugFindBlendSpaceNode();
    }

    private static float[] phases(TestContext ctx) {
        BlendSpaceNode node = node(ctx);
        AnimGraphInstance instance = instance(ctx);
        return node == null || instance == null ? new float[0] : node.debugSamplePhases(instance);
    }

    private static int contributingSamples(TestContext ctx) {
        return phases(ctx).length;
    }

    private static float param(TestContext ctx, String name) {
        AnimGraphInstance instance = instance(ctx);
        if (instance == null) {
            return Float.NaN;
        }
        int slot = instance.paramIndex(name);
        return slot < 0 ? Float.NaN : instance.getParam(slot);
    }

    /** Writes the blend position directly, for comparisons that must not depend on a drag. */
    private static void writeCursor(TestContext ctx, float x, float y) {
        AnimGraphInstance instance = instance(ctx);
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
        AnimationBlueprintComponent driver = driver(ctx);
        if (driver != null) {
            // ⚠️ advance(), not updateFrame(). updateFrame is the render-thread HALF — it decides
            // what the frame will be and runs the Event Graph; the pose comes out of
            // evaluateFrame(). Calling the half here left both fingerprints below reading the same
            // stale pose, which says "the blend does nothing" about a blend that works.
            driver.advance(0f);   // both halves, now
        }
    }

    /**
     * The screen point that scrubs the crosshair to a position given in AXIS units.
     *
     * <p>Aiming by axis value rather than by fraction-of-pane keeps the gesture meaningful when the
     * layout changes, and lets the assertions say what they mean ("between Walk and Run") instead of
     * encoding it as a magic fraction.
     */
    private static float[] scrubPoint(TestContext ctx, float x, float y) {
        var at = view(ctx).canvas().scrubPoint(x, y);
        return new float[]{at.x, at.y};
    }

    private static int nodeCount(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        return graph == null ? -1 : graph.graphModel.getNodeModels().size();
    }

    /** The asset reference on a Blend Space Player in the open blueprint's graph, or null. */
    @Nullable
    private static String droppedBlendSpaceRef(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        var graph = view == null ? null : view.graphEditor().getCurrentView().getGraph();
        if (graph == null) {
            return null;
        }
        for (var node : graph.graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof BlendSpacePlayerEditorNode player) {
                String ref = player.readStringOption("blendSpace", "");
                if (!ref.isEmpty()) {
                    return ref;
                }
            }
        }
        return null;
    }
}
