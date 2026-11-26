package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.example.KnockUpExample;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveReadingEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.asset.MoveGraphAssetCompiler;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>Authoring a movement graph in the editor</b> — opened from the library, edited, saved, and run.
 *
 * <p>Everything below this in the movement line was built and tested without an editor: the
 * compiler has unit tests, the runtime has a GameTest, and {@code MoveGraphAuthoringGameTest}
 * assembles a graph out of real editor node classes in Java. None of that opens a window, so none
 * of it can answer the only question an author has — <b>can I draw one?</b>
 *
 * <h2>⚠️⚠️ Why the save is the assertion and not an afterthought</h2>
 *
 * <p>A movement graph is stored <i>wrapped</i>: {@code {graph, ir, variables}}, because a dedicated
 * server has no node classes and can only read the {@code ir} segment. LDLib2's stock editor view
 * serialises {@code graph.graphModel} — the bare model — so pressing Save wrote an asset with no
 * compiled segment, and the only sign of it was one warning in the log the next time the move was
 * queued. The asset opened fine, looked fine, and had quietly stopped working. So the check here is
 * not "the tab saved" but <b>the thing in the library afterwards still compiles</b>.
 *
 * <p>The stability check is the same bug's other half: the wrapped form is also what the editor
 * compares against to decide whether the tab is dirty, so a translation that is not reproducible
 * would light the Save button a second after opening a document nobody touched.
 */
@LDLRegisterClient(
        name = "es_move_graph",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MoveGraphEditorScenario implements UIScenario {

    private static final String ASSET = "UiTestMoveGraph";
    /** Where the library put it, so the save can be read back from the same place. */
    private static final String PATH = "es.movegraph.path";
    /** The document as it stood before the edit, in the form the editor saves and compares. */
    private static final String BEFORE = "es.movegraph.before";
    /** The worked example's library reference, so teardown can take it away again. */
    private static final String EXAMPLE = "es.movegraph.example";
    /** The node placed to make the graph fail to compile. */
    private static final String FAULTY = "es.movegraph.faulty";

    private static final String EXAMPLE_ASSET = "UiTestKnockUp";
    /** The duration the edit sets, in seconds — arbitrary, and nothing else uses it. */
    private static final float DURATION = 0.75f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "movement")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create a movement graph the way the library's + does, and open it", ctx -> {
                    // exactly what GraphResourceProviderContainer's addDefault writes — a new asset
                    // has to be the resource's own tag form or it is unopenable from the start
                    CompoundTag fresh =
                            MoveGraphResource.INSTANCE.serializeGraphResource(MoveGraphResource.INSTANCE.createGraph());
                    ctx.put(PATH, EsUiTest.addAndOpen(ctx, MoveGraphResource.INSTANCE, ASSET, fresh));
                })
                .waitUntil("the stock graph editor is open on it", ctx -> view(ctx) != null && proposed(ctx) != null)
                // ⚠️ It opens as a TAB beside the Scene, and the Scene is the one in front. A tab
                // that is not selected is not laid out, so everything on it has a position and no
                // size — which the runner reports as "probably not laid out yet" on whatever the
                // scenario touches first, three steps from the cause.
                .step("bring its tab to the front", ctx -> EsUiTest.bringToFront(view(ctx)))
                .settleMs(600)
                .screenshot("80_move_graph_opened");

        s.group("the document opens as the one thing a movement graph must always have", g -> g.check(
                        "its Proposed Move node is there, and there is exactly one", ctx -> {
                            long proposals = model(ctx).getNodeModels().stream()
                                    .filter(node -> node instanceof ICustomNodeModel custom
                                            && custom.getNode() instanceof MoveResultEditorNodes.Proposed)
                                    .count();
                            ctx.log("proposals on the canvas = " + proposals);
                            return proposals == 1;
                        })
                // The node library is built from this list, and the Proposed node's absence from it
                // is deliberate: it is fixed, so offering a second one offers a graph that cannot
                // compile. The readings are the check that graphTypes was opened to this graph at
                // all — without that the palette is empty and the canvas is unusable.
                .check("the palette offers the movement vocabulary and no second proposal", ctx -> {
                    List<Class<?>> library = List.copyOf(graph(ctx).getLibrarySupportNodes());
                    boolean readings = library.contains(MoveReadingEditorNodes.Value.class)
                            && library.contains(MoveReadingEditorNodes.Vector.class);
                    // both widths of each: a variable may be a vector, and a palette offering only
                    // the scalar leaves a vector state variable readable and unwritable
                    boolean state = library.contains(MoveResultEditorNodes.SetState.class)
                            && library.contains(MoveResultEditorNodes.SetStateVector.class)
                            && library.contains(MoveResultEditorNodes.InitialState.class)
                            && library.contains(MoveResultEditorNodes.InitialStateVector.class);
                    boolean noSecondProposal = !library.contains(MoveResultEditorNodes.Proposed.class);
                    ctx.log(library.size() + " nodes in the palette; readings=" + readings + " state=" + state
                            + " second proposal offered=" + !noSecondProposal);
                    return readings && state && noSecondProposal;
                }));

        // ⚠️ Idle, on purpose. The dirty check runs about once a second off the tick counter, so a
        // wrapped form that is not reproducible needs a moment to show it — asserting immediately
        // after the open would assert nothing.
        s.group("a document nobody touched does not dirty itself", g -> g.settleMs(2500)
                .check(
                        "the Save button is not live after sitting open",
                        ctx -> !view(ctx).saveButton.isActive()));

        s.group("an edit made on the canvas, saved with the real button", g -> g.step(
                        "note the document in the form the editor compares against",
                        ctx -> ctx.put(BEFORE, view(ctx).serializeGraph()))
                // Placed and wired on the LIVE graph rather than on a document built beside it: the
                // point is that what the editor is holding is what gets saved.
                .step("read the body's own velocity into the proposal, and give the move a length", ctx -> {
                    CustomGraphModelImpl model = model(ctx);
                    NodeModel reading =
                            GraphAuthoring.addNode(model, MoveReadingEditorNodes.Vector.class, new Vector2f(-140, 0));
                    GraphAuthoring.setOption(reading, "reading", "velocity");
                    GraphAuthoring.wire(model, reading, "out", proposed(ctx), "velocity");
                    GraphAuthoring.setOption(proposed(ctx), "mixMode", MoveMixMode.OVERRIDE_VELOCITY.name());
                    GraphAuthoring.setOption(proposed(ctx), "duration", DURATION);
                })
                .settleMs(1500)
                // ⚠️ Asked separately from the Save button below, and worth the extra step: the two
                // fail for opposite reasons. This one going red means the wrapped form does not
                // follow the canvas — an edit that would be saved as the document before it. The
                // button going red means only that nobody noticed yet.
                .check("the edit is in the form the editor saves and compares", ctx -> {
                    CompoundTag before = ctx.get(BEFORE);
                    CompoundTag now = view(ctx).serializeGraph();
                    ctx.log("wrapped form changed = " + !now.equals(before)
                            + "; tab displayed=" + view(ctx).isDisplayed()
                            + " active=" + view(ctx).isActive()
                            + "; Save live=" + view(ctx).saveButton.isActive());
                    return !now.equals(before);
                })
                // ⚠️ Polled, not checked once. A node placed through the graph model is not a
                // command, so nothing marks the tab dirty directly and it falls to the editor's
                // periodic comparison — measured at over 1.5s behind the edit, which a plain check
                // reads as "the editor ignored it".
                .timeoutMs(8000)
                .waitUntil(
                        "the editor noticed and lit Save",
                        ctx -> view(ctx).saveButton.isActive())
                .screenshot("81_move_graph_edited")
                .step("id the Save button", ctx -> view(ctx).saveButton.setId("es_mg_save"))
                .click("#es_mg_save")
                .settleMs(400)
                .check(
                        "it wrote back and went clean",
                        ctx -> !view(ctx).saveButton.isActive()));

        // ---- and the only question that matters: is the thing in the library still a move? ----
        s.group("what the library holds afterwards is a graph the runtime can run", g -> g.check(
                        "the saved asset still carries its compiled segment", ctx -> {
                            CompoundTag saved = saved(ctx);
                            ctx.require("the library still has the asset", saved != null);
                            ctx.log("segments = " + saved.getAllKeys());
                            return saved.contains(MoveGraphResource.IR_TAG)
                                    && saved.contains(MoveGraphResource.GRAPH_TAG);
                        })
                .check("and it compiles, with the edit in it", ctx -> {
                    CompiledMoveGraph compiled = compiled(ctx);
                    ctx.require("the saved asset compiles", compiled != null);
                    ctx.log("mixMode=" + compiled.mixMode() + " duration=" + compiled.defaultDuration());
                    return compiled.mixMode() == MoveMixMode.OVERRIDE_VELOCITY
                            && Math.abs(compiled.defaultDuration() - DURATION) < 1e-4f;
                })
                // The wire, run. An asset can compile and still have lost what was drawn on it, and
                // a proposal of nothing is indistinguishable on screen from a move that never ran.
                .check("and running it gives back the velocity the wire reads", ctx -> {
                    CompiledMoveGraph compiled = compiled(ctx);
                    ctx.require("the saved asset compiles", compiled != null);
                    float[] frame = MoveGraphContext.newBlock();
                    int velocity = MoveGraphContext.slotOf("velocity");
                    frame[velocity] = 3f;
                    frame[velocity + 1] = -4f;
                    frame[velocity + 2] = 5f;
                    float[] out = new float[MoveGraphResult.SIZE];
                    compiled.runGenerate(compiled.newParameters(), frame, new float[compiled.registerCount()], out);
                    ctx.log("proposed velocity = " + out[MoveGraphResult.VELOCITY_X] + ", "
                            + out[MoveGraphResult.VELOCITY_Y] + ", " + out[MoveGraphResult.VELOCITY_Z]);
                    return Math.abs(out[MoveGraphResult.VELOCITY_X] - 3f) < 1e-4f
                            && Math.abs(out[MoveGraphResult.VELOCITY_Y] + 4f) < 1e-4f
                            && Math.abs(out[MoveGraphResult.VELOCITY_Z] - 5f) < 1e-4f;
                }));

        // ---- a graph that does not compile says so where it is drawn, not only in the log ----
        s.group("a graph that does not compile says so in the editor, on the node at fault", g -> g.step(
                        "write a state variable the graph does not declare",
                        ctx -> ctx.put(
                                FAULTY,
                                GraphAuthoring.addNode(
                                        model(ctx), MoveResultEditorNodes.SetState.class, new Vector2f(-140, 80))))
                .step("frame the whole graph", ctx -> view(ctx).getCurrentView().fitGraphChildren())
                .timeoutMs(5_000)
                .waitUntil("the diagnostics bar says what is wrong", ctx -> {
                    String said = logSummary(ctx);
                    ctx.log("the bar says: " + said);
                    return said.contains("does not declare");
                })
                .settleMs(300)
                .check("and the node is marked", ctx -> {
                    NodeModel faulty = ctx.get(FAULTY);
                    CompileMessage problem = graph(ctx).problemAt(faulty.getUid());
                    var elements = view(ctx).getCurrentView().getModelElementsByID();
                    ModelElement element = elements.get(faulty.getUid());
                    ModelElement fine = elements.get(proposed(ctx).getUid());
                    int marked = element == null ? 0 : EsUiTest.countPixels(element, 0xE5484D, 24);
                    // the same colour on a node nothing is wrong with, so the count is the mark and not the node
                    int unmarked = fine == null ? -1 : EsUiTest.countPixels(fine, 0xE5484D, 24);
                    ctx.log("problem: " + problem + "; " + marked + " pixels of the mark, " + unmarked
                            + " on the Proposed Move");
                    return problem != null
                            && problem.severity() == CompileMessage.Severity.ERROR
                            && unmarked >= 0
                            && marked > unmarked + 20;
                })
                .screenshot("83_move_graph_error")
                .step("take the node away again", ctx -> view(ctx)
                        .getCurrentView()
                        .dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(ctx.<NodeModel>get(FAULTY)))))
                .timeoutMs(5_000)
                .waitUntil(
                        "and the bar and the mark are gone",
                        ctx -> logSummary(ctx).isEmpty()
                                && graph(ctx)
                                                .problemAt(ctx.<NodeModel>get(FAULTY)
                                                        .getUid())
                                        == null));

        // ---- and the worked example, opened the way a person opens it ----
        //
        // ⚠️ A separate document rather than more checks on the one above: this is the thing a
        // person reads to learn what a movement graph is, so what matters is that it opens, that it
        // is whole, and that it looks like something. The arc it draws is asserted by
        // MoveGraphAuthoringGameTest, which can integrate it; a screenshot cannot.
        s.group("the worked knock-up example opens and is whole", g -> g.step(
                        "install it, the way /es example knockup does",
                        ctx -> ctx.put(EXAMPLE, KnockUpExample.install(EXAMPLE_ASSET)))
                .step("open it", ctx -> {
                    ctx.put(EXAMPLE, EsUiTest.openByRef(ctx, MoveGraphResource.INSTANCE, EXAMPLE_ASSET));
                    ctx.log("opened " + ctx.get(EXAMPLE));
                })
                .settleMs(600)
                .step("what is open", ctx -> {
                    for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
                        if (open instanceof GraphEditorView graph) {
                            ctx.log("graph view on " + graph.getRootPath() + ", graph=" + graph.getGraph());
                        }
                    }
                })
                .waitUntil("its tab is open", ctx -> exampleView(ctx) != null)
                .step("bring it to the front", ctx -> EsUiTest.bringToFront(exampleView(ctx)))
                .settleMs(800)
                .check("every node came back and nothing is dangling", ctx -> {
                    var model = exampleView(ctx).getCurrentView().getGraph().graphModel;
                    int nodes = model.getNodeModels().size();
                    int wires = model.getWireModels().size();
                    ctx.log(nodes + " nodes, " + wires + " wires");
                    return nodes >= 15 && wires >= 16;
                })
                .step(
                        "frame the whole graph",
                        ctx -> exampleView(ctx).getCurrentView().fitGraphChildren())
                .settleMs(600)
                .screenshot("82_knock_up_example"));

        // ⚠️ Both of them. A fixture left in the library seeds the next run's shard — the failure
        // that taught this took three wrong diagnoses before the library was the suspect.
        s.step("remove the graphs this scenario wrote", ctx -> {
            var provider = EsUiTest.fileProvider(MoveGraphResource.INSTANCE);
            if (provider == null) {
                return;
            }
            IResourcePath path = ctx.get(PATH);
            if (path != null) {
                provider.removeResource(path);
            }
            for (var entry : MoveGraphResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                if (EXAMPLE_ASSET.equals(entry.getResourceName())) {
                    provider.removeResource(entry.path());
                }
            }
        });
    }

    // ---- the open document ----

    @Nullable
    private static GraphEditorView view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof GraphEditorView graph && graph.getGraph() instanceof MoveGraph) {
                return graph;
            }
        }
        return null;
    }

    /**
     * ⚠️ Two movement graphs are open by the time the example is, so it is found by the <b>path the
     * open returned</b> — not by its name, which is not what a provider's path stringifies to.
     */
    @Nullable
    private static GraphEditorView exampleView(TestContext ctx) {
        IResourcePath wanted = ctx.get(EXAMPLE);
        if (wanted == null) {
            return null;
        }
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof GraphEditorView graph
                    && graph.getGraph() instanceof MoveGraph
                    && wanted.equals(graph.getRootPath())) {
                return graph;
            }
        }
        return null;
    }

    /** The first line of the diagnostics bar under the canvas; empty when it has nothing to say. */
    private static String logSummary(TestContext ctx) {
        return view(ctx)
                .getCurrentView()
                .select(".__node-graph-view_log-summary__")
                .findFirst()
                .map(summary -> summary instanceof Label label ? label.getText().getString() : "")
                .orElse("");
    }

    private static MoveGraph graph(TestContext ctx) {
        GraphEditorView open = view(ctx);
        ctx.require("the movement graph's editor is open", open != null);
        return (MoveGraph) open.getCurrentView().getGraph();
    }

    private static CustomGraphModelImpl model(TestContext ctx) {
        return (CustomGraphModelImpl) graph(ctx).graphModel;
    }

    @Nullable
    private static NodeModel proposed(TestContext ctx) {
        GraphEditorView open = view(ctx);
        if (open == null) {
            return null;
        }
        for (var node : open.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MoveResultEditorNodes.Proposed
                    && node instanceof NodeModel proposal) {
                return proposal;
            }
        }
        return null;
    }

    // ---- what the library holds ----

    @Nullable
    private static CompoundTag saved(TestContext ctx) {
        IResourcePath path = ctx.get(PATH);
        return path == null
                ? null
                : MoveGraphResource.INSTANCE.getResourceInstance().getResource(path);
    }

    /**
     * The saved asset compiled the way a mover's library compiles it, so a segment the editor left
     * out shows up here as it would in a world.
     */
    @Nullable
    private static CompiledMoveGraph compiled(TestContext ctx) {
        CompoundTag saved = saved(ctx);
        return saved == null ? null : MoveGraphAssetCompiler.compile(ASSET, saved);
    }
}
