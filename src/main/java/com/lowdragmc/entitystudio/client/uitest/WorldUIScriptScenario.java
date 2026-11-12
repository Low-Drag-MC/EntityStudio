package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.WorldUIs;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.ctx.UIContextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIQueryNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIValueNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>A script writes into a World UI</b>, through the UI nodes LDLib2 already ships.
 *
 * <p>The seam doc 40 promised: {@code Get User Widget Object} hands back the live interface, and
 * {@code Select By Id} / {@code Set Text} — nodes that were in the library all along — change what it
 * shows. The graph runs on the mob's own tree, on the client, once, at Begin Play.
 *
 * <h2>⚠️ Once, and then the camera looks away for longer than the unseen timeout</h2>
 *
 * <p>That is the part worth a scenario. An interface used to be let go of whole three seconds after
 * nobody had seen it, and built again from the asset at the next sighting — so whatever a script had
 * put in it was gone, and the label went back to what the template says. Unreal keeps the widget
 * from {@code BeginPlay} to {@code EndPlay}; not being looked at only stops it being drawn. So the
 * text is set once, the camera turns away past the timeout and back, and the assertion is that the
 * interface is <b>the same object</b> and still says what the script told it.
 */
@LDLRegisterClient(
        name = "es_world_ui_script",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIScriptScenario implements UIScenario {

    private static final String UI_NAME = "uitest_world_status";
    private static final String SCRIPT_NAME = "uitest_world_status_script";
    private static final ResourceLocation PREFAB = PrefabLoader.defaultId("uitest_world_ui_script");
    private static final String LABEL_ID = "status";
    private static final String WAITING = "WAITING";
    private static final String SCRIPTED = "SCRIPTED";

    private static final String UI_PATH = "es.world_ui_script.ui_path";
    private static final String SCRIPT_PATH = "es.world_ui_script.script_path";
    private static final String WIDGET = "es.world_ui_script.widget";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "ui", "script")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("put a UI and a script in the library, and a prefab that uses both", ctx -> {
            IResourcePath ui = addToLibrary(ctx, UIResource.INSTANCE, UI_NAME, UITemplate.of(statusPanel()));
            IResourcePath script = addToLibrary(ctx, ScriptResource.INSTANCE, SCRIPT_NAME, script());
            ctx.put(UI_PATH, ui);
            ctx.put(SCRIPT_PATH, script);

            ESObject root = new ESObject("Root");
            ESObject panel = new ESObject("Panel");
            panel.transform().localPosition().set(0f, 1f, 0f);
            WorldUIComponent component = new WorldUIComponent();
            component.setTemplate(AssetRef.of(ui.getPathWithType()));
            component.setDrawSize(96, 24);
            component.setPivot(0.5f, 0.5f);
            component.setFacing(WorldUIFacing.BILLBOARD);
            // it sits inside the villager's body; seen through it, it is measurable
            component.setDepthTest(false);
            panel.addComponent(component);
            // on the same object, so the unwired target — the script's owner — is the World UI's
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(script.getPathWithType());
            panel.addComponent(scripted);
            root.addChild(panel);
            ctx.check("the prefab was written", PrefabLoader.write(PREFAB, root));
        });
        WorldUIFixture.spawnSubject(s, PREFAB.toString())
                .timeoutMs(5_000)
                .waitUntil("the script's text reached the interface", ctx -> SCRIPTED.equals(labelText(ctx)))
                .step("remember which interface it wrote into", ctx -> ctx.put(WIDGET, widget(ctx)))
                .settleMs(400)
                .screenshot("world_ui_script_set")
                .check("and it is drawn", ctx -> {
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("panel pixels: " + red + ", label '" + labelText(ctx) + "'");
                    return red > 200;
                })
                .check("the component says it was seen", ctx -> WorldUIFixture.component(ctx)
                        .isWidgetVisible());

        // ---- nobody looks at it for longer than the unseen timeout
        // ⚠️ Each wait hangs off an empty step of its own. settleMs binds to the NEXT step and waits
        // after it, and this scenario does not settle after assertions — so `.settleMs(4000).check(..)`
        // checked at once and never waited at all. The first run of this scenario passed in 3.7 s,
        // having looked away for a fraction of the three seconds it exists to exceed.
        s.server("turn the camera away", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
                })
                .settleMs(4000)
                .step("let more than the unseen timeout pass with nobody looking", ctx -> {})
                .check("unseen, it says so", ctx -> !WorldUIFixture.component(ctx)
                        .isWidgetVisible())
                .check("and its interface is still alive", ctx -> WorldUIs.liveCount() == 1)
                .check("while its picture was given back", ctx -> WorldUIs.pictureCount() == 0)
                .server("look back at it", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                })
                .settleMs(1000)
                .step("give the picture a moment to come back", ctx -> {})
                .screenshot("world_ui_script_looked_back")
                .check("it is the same interface, not one built again from the asset", ctx -> {
                    ModularUI before = ctx.get(WIDGET);
                    ModularUI after = widget(ctx);
                    ctx.log("interface before=" + before + " after=" + after);
                    return before != null && before == after;
                })
                .check("so it still says what the script told it", ctx -> {
                    ctx.log("label '" + labelText(ctx) + "'");
                    return SCRIPTED.equals(labelText(ctx));
                })
                .check("and its picture came back", ctx -> WorldUIPixels.countBarRed(ctx) > 200);

        // ---- and ENABLED, which runs while nobody looks: the interface does, the picture does not
        // ⚠️ It used to redraw its picture every frame out of sight, and keep it for good — a render
        // into a texture per mob per frame, for nobody. Unreal's default (TickWhenOffscreen false)
        // does not draw an unseen widget either.
        s.step("keep it running while nobody looks", ctx -> WorldUIFixture.component(ctx)
                        .setTickMode(WorldUITickMode.ENABLED))
                .server("turn the camera away again", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
                })
                .settleMs(4000)
                .step("let the unseen timeout pass again", ctx -> {})
                .check("running, it still gave back its picture: nobody was reading it", ctx -> {
                    ctx.log("interfaces " + WorldUIs.liveCount() + ", pictures " + WorldUIs.pictureCount());
                    return WorldUIs.liveCount() == 1 && WorldUIs.pictureCount() == 0;
                })
                .server("look back at it again", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                })
                .settleMs(1000)
                .step("give the picture a moment to come back", ctx -> {})
                .check("and it is drawn again on sight", ctx -> WorldUIPixels.countBarRed(ctx) > 200)
                .step("back to the default", ctx -> WorldUIFixture.component(ctx)
                        .setTickMode(WorldUITickMode.AUTOMATIC));

        // ---- Unreal's SetWidget: an interface built elsewhere, then the component's own again
        s.step(
                        "hand the World UI an interface built in code",
                        ctx -> ctx.check(
                                "the client took it",
                                WorldUIFixture.component(ctx).setWidget(UI.of(magentaPanel()))))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_script_set_widget")
                .check("it shows the one it was handed, not the one it names", ctx -> {
                    int magenta = EsUiTest.countPixelsOnScreen(MAGENTA, 24);
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("after Set Widget: magenta=" + magenta + " red=" + red);
                    return magenta > 200 && red == 0;
                })
                .step("clear it", ctx -> WorldUIFixture.component(ctx).setWidget(null))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("cleared, the World UI shows its own again, built afresh", ctx -> {
                    int magenta = EsUiTest.countPixelsOnScreen(MAGENTA, 24);
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("after clearing: magenta=" + magenta + " red=" + red + ", label '" + labelText(ctx) + "'");
                    return magenta == 0 && red > 200 && WAITING.equals(labelText(ctx));
                });

        // ⚠️ And on a World UI that names nothing at all, which Unreal draws too (SetWidget on a
        // component with no WidgetClass). The drawer gave up on an empty reference before it asked
        // whether anything had been handed in, so this showed nothing.
        s.step("point the World UI at nothing, and hand it the panel", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    ui.setTemplate(AssetRef.EMPTY);
                    ctx.check("the client took it", ui.setWidget(UI.of(magentaPanel())));
                })
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("it shows the one it was handed", ctx -> {
                    int magenta = EsUiTest.countPixelsOnScreen(MAGENTA, 24);
                    ctx.log("no reference, after Set Widget: magenta=" + magenta);
                    return magenta > 200;
                });

        WorldUIFixture.cleanUp(s);
        // ⚠️ As teardowns, and all three: a fixture that writes assets and leaves them is a later
        // run's input — the parallel shards keep their library between runs.
        s.teardown("take the prefab, the UI and the script back out", ctx -> {
            if (!PrefabLoader.fileFor(PREFAB).delete()) {
                ctx.log("no prefab to delete at " + PrefabLoader.fileFor(PREFAB));
            }
            removeFromLibrary(ctx, UIResource.INSTANCE, UI_PATH);
            removeFromLibrary(ctx, ScriptResource.INSTANCE, SCRIPT_PATH);
        });
    }

    /**
     * Begin Play: Set Text(Select By Id(MUI Info(Get User Widget Object).root, "status").first, "SCRIPTED")
     * → Request Render Update. Nothing after that touches the label again.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel widget = GraphAuthoring.addFunction(
                model, WorldUIComponent.class, "getUserWidgetObject", new Vector2f(-300, 200));
        NodeModel info = GraphAuthoring.addNode(model, UIContextNodes.MuiInfo.class, new Vector2f(0, 200));
        GraphAuthoring.wire(model, widget, MemberNodes.RESULT, info, "mui");
        NodeModel select = GraphAuthoring.addNode(model, UIQueryNodes.SelectId.class, new Vector2f(300, 200));
        GraphAuthoring.wire(model, info, "root", select, "root");
        GraphAuthoring.setInputConstant(select, "id", LABEL_ID);
        NodeModel setText = GraphAuthoring.addNode(model, UIValueNodes.SetText.class, new Vector2f(600, 0));
        GraphAuthoring.wire(model, begin, "next", setText, "trigger");
        GraphAuthoring.wire(model, select, "first", setText, "element");
        GraphAuthoring.setInputConstant(setText, "text", Component.literal(SCRIPTED));
        NodeModel redraw =
                GraphAuthoring.addFunction(model, WorldUIComponent.class, "requestRenderUpdate", new Vector2f(900, 0));
        GraphAuthoring.wire(model, setText, "next", redraw, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A colour nothing in the scene has — not the sky, the grass, the villager or the bar. */
    private static final int MAGENTA = 0xC000C0;

    /** A magenta panel the size of its canvas — the interface handed in by Set Widget. */
    private static UIElement magentaPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(0xFF000000 | MAGENTA)));
        return root;
    }

    /** A red panel the size of its canvas, with a label saying what the template says. */
    private static UIElement statusPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(ColorPattern.RED.color)));
        Label label = new Label();
        label.setId(LABEL_ID);
        label.setValue(Component.literal(WAITING));
        root.addChild(label);
        return root;
    }

    private static <T> IResourcePath addToLibrary(
            TestContext ctx, com.lowdragmc.lowdraglib2.editor.resource.Resource<T> resource, String name, T value) {
        var provider = EsUiTest.fileProvider(resource);
        ctx.require("the library can take a " + resource.getName(), provider != null);
        IResourcePath path = provider.createSubPath(name);
        provider.addResource(path, value);
        return path;
    }

    private static void removeFromLibrary(
            TestContext ctx, com.lowdragmc.lowdraglib2.editor.resource.Resource<?> resource, String key) {
        IResourcePath path = ctx.get(key);
        var provider = EsUiTest.fileProvider(resource);
        if (path != null && provider != null) {
            provider.removeResource(path);
        }
    }

    @Nullable
    private static ModularUI widget(TestContext ctx) {
        WorldUIComponent component = WorldUIFixture.component(ctx);
        return component == null ? null : component.userWidget();
    }

    /** What the interface's status label says right now, or null when there is no interface or label. */
    @Nullable
    private static String labelText(TestContext ctx) {
        ModularUI ui = widget(ctx);
        UIElement found = ui == null ? null : byId(ui.ui.rootElement, LABEL_ID);
        return found instanceof Label label && label.getValue() != null
                ? label.getValue().getString()
                : null;
    }

    @Nullable
    private static UIElement byId(UIElement element, String id) {
        if (id.equals(element.getId())) {
            return element;
        }
        for (UIElement child : element.getChildren()) {
            UIElement found = byId(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
