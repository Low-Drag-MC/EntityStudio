package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The editor in Simplified Chinese</b> (doc 47 §11): with the client's language set to zh_cn, a script's nodes —
 * a script member's and a hand-written one — are titled from the translation, a member's pin label and its enum
 * dropdown are Chinese, and the Add Node menu finds a member by its Chinese name, by its English one too, and
 * describes it in Chinese.
 *
 * <p>The unit tests hold the lookups; this is the half only a client can show — the shipped zh_cn.json selected and
 * loaded through the language manager as the options screen does it (into both {@code I18n} and {@code Language}), and
 * every one of those texts reaching the widgets that draw them.
 */
@LDLRegisterClient(name = "es_zh_cn", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ZhCnScenario implements UIScenario {

    private static final String ASSET = "UiTestZhCn";
    private static final String RESPONSE_TO_ALL = "setCollisionResponseToAllChannels";
    private static final String SET_COLLISION = "setCollisionEnabled";
    /** LDLib2's zh_cn for the canvas menu's "Add Node" ({@code graph.commands.add_node}). */
    private static final String ADD_NODE = "添加节点";

    /** The language the client had selected, put back in teardown. */
    @Nullable
    private static String before;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script", "lang").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // what choosing a language in the options does, short of reloading every other resource: select it, and let the
        // language manager load it — into I18n (what LDLib2's LocalizationUtils asks) and Language (what a Component asks)
        s.step("switch the client to Simplified Chinese", ctx -> {
            var languages = ctx.mc().getLanguageManager();
            before = languages.getSelected();
            languages.setSelected("zh_cn");
            languages.onResourceManagerReload(ctx.mc().getResourceManager());
        }).check("our zh_cn.json is what it reads, through both", ctx ->
                chinese(Language.getInstance().getOrDefault("es_prefab")) && chinese(I18n.get("es_prefab")));

        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding a member node and a hand-written one", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> ScriptMembersScenario.scriptView(ctx) != null
                        && member(ctx, RESPONSE_TO_ALL) != null);
        EsUiTest.collapseScene(s, ScriptMembersScenario::scriptView);
        s.step("put both nodes low on the left of the visible canvas", ctx -> {
            GraphView view = ScriptMembersScenario.scriptView(ctx).getCurrentView();
            member(ctx, RESPONSE_TO_ALL).setPosition(view.getContentViewContainer()
                    .worldToLocalLayoutOffset(ScriptMembersScenario.canvasPoint(ctx, 0.1f, 0.6f)));
            handWritten(ctx).setPosition(view.getContentViewContainer()
                    .worldToLocalLayoutOffset(ScriptMembersScenario.canvasPoint(ctx, 0.1f, 0.85f)));
        }).settleMs(400).step("let them move", ctx -> {});

        s.check("a member node is titled from the translation", ctx -> {
            String title = member(ctx, RESPONSE_TO_ALL).getTitle().getString();
            ctx.log("member title: " + title);
            return chinese(title) && title.equals(translated(memberKey(RESPONSE_TO_ALL)));
        }).check("and so is a hand-written node", ctx -> {
            String title = handWritten(ctx).getTitle().getString();
            ctx.log("hand-written title: " + title);
            return chinese(title) && title.equals(translated("es_switch_view_perspective"));
        }).check("whose annotated pins are labelled from KilaGraph's kg.pin.<id> keys", ctx -> {
            String label = handWritten(ctx).getInputsById().get("perspective").getDisplayName().getString();
            ctx.log("perspective pin: " + label);
            return chinese(label) && label.equals(translated("kg.pin.perspective"));
        }).check("the member's pin is labelled from the shared es.pin key", ctx -> {
            String label = responsePin(ctx).getDisplayName().getString();
            ctx.log("pin label: " + label);
            return chinese(label) && label.equals(translated(MemberDocs.pinKey("response")));
        }).check("and its enum dropdown says the value in Chinese, by LDLib2's <enum class>.<CONSTANT> key", ctx -> {
            String drawn = EsUiTest.textOf(responsePinElement(ctx));
            String ignore = translated(EnumAccessor.getEnumDisplayKey(ChannelResponse.IGNORE));
            ctx.log("pin draws '" + drawn + "', IGNORE is '" + ignore + "'");
            return chinese(ignore) && drawn.contains(ignore) && !drawn.contains("IGNORE");
        }).check("the member's hover (what its node's tooltip shows) is its translated description's first sentence", ctx -> {
            var tooltip = MemberDocs.tooltip(ScriptMembers.function(ScriptMembers.ref(ColliderComponent.class, RESPONSE_TO_ALL)));
            String hover = tooltip == null ? "" : tooltip.getString();
            ctx.log("hover: " + hover);
            return chinese(hover) && (hover.endsWith("。") || hover.equals(
                    translated(memberKey(RESPONSE_TO_ALL) + ".desc").split("\n\n")[0]));
        });

        // ---- the menu: found by the Chinese name and by the English one, described in Chinese
        EsUiTest.rightClickPoint(s, "right-click the empty canvas",
                ctx -> ScriptMembersScenario.toArray(ScriptMembersScenario.canvasPoint(ctx, 0.5f, 0.3f)));
        EsUiTest.clickMenuLeaf(s, "Add Node, in Chinese", ADD_NODE);
        s.waitUntil("the node menu is open", ctx -> ScriptMembersScenario.library(ctx).getParent() != null)
                .step("type Set Collision Enabled's Chinese name", ctx -> {
                    String name = translated(memberKey(SET_COLLISION));
                    ctx.log("typing '" + name + "'");
                    for (char c : name.toCharArray()) {
                        ctx.input().charTyped(c, 0);
                    }
                })
                .waitUntil("the menu finds it, titled in Chinese", ctx -> setCollisionRow(ctx) != null)
                .typeInto(".__item-library_search-field__", "collision enabled")
                .waitUntil("typing its English name finds the same entry", ctx -> setCollisionRow(ctx) != null);
        EsUiTest.clickPoint(s, "select it", ctx -> ScriptMembersScenario.centre(setCollisionRow(ctx)));
        s.waitUntil("the panel beside the list describes it", ctx -> !ScriptMembersScenario.description(ctx).isEmpty())
                .check("in Chinese — its translated javadoc", ctx -> {
                    String said = ScriptMembersScenario.description(ctx);
                    String desc = Language.getInstance().getOrDefault(memberKey(SET_COLLISION) + ".desc", "");
                    String opening = desc.substring(0, Math.min(8, desc.length()));
                    ctx.log("description: " + said);
                    return chinese(opening) && said.contains(opening);
                });

        s.teardown("put the client's language back", ctx -> {
            if (before != null) {
                ctx.mc().getLanguageManager().setSelected(before);
                ctx.mc().getLanguageManager().onResourceManagerReload(ctx.mc().getResourceManager());
                before = null;
            }
        });
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script this scenario wrote back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                return;
            }
            List<com.lowdragmc.lowdraglib2.editor.resource.IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            doomed.forEach(provider::removeResource);
        });
    }

    /**
     * Set Collision Response To All Channels — a member with an enum parameter — and Switch On View Perspective, a
     * hand-written node with an annotated input.
     */
    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addFunction(model, ColliderComponent.class, RESPONSE_TO_ALL, new Vector2f(0, 0));
        GraphAuthoring.addNode(model, EsInputNodes.SwitchOnViewPerspective.class, new Vector2f(0, 300));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static String memberKey(String member) {
        return "es.member." + ColliderComponent.class.getName() + "." + member;
    }

    /** What the client's language has for a key — null-free: a key it lacks comes back as itself. */
    private static String translated(String key) {
        return Language.getInstance().getOrDefault(key);
    }

    private static boolean chinese(String text) {
        return text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }

    @Nullable
    private static NodeModel member(TestContext ctx, String member) {
        var view = ScriptMembersScenario.scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.MemberNode<?> memberNode
                    && memberNode.memberRef().endsWith("#" + member) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static NodeModel handWritten(TestContext ctx) {
        for (var node : ScriptMembersScenario.scriptView(ctx).getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof EsInputNodes.SwitchOnViewPerspective
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        ctx.require("the Switch On View Perspective is in the graph", false);
        throw new IllegalStateException();
    }

    private static PortModel responsePin(TestContext ctx) {
        return member(ctx, RESPONSE_TO_ALL).getInputsById().get("response");
    }

    private static PortElement responsePinElement(TestContext ctx) {
        PortModel pin = responsePin(ctx);
        List<PortElement> ports = new ArrayList<>();
        ScriptMembersScenario.collect(ScriptMembersScenario.scriptView(ctx).getCurrentView(), PortElement.class, ports);
        for (PortElement port : ports) {
            if (port.getModel() == pin) {
                return port;
            }
        }
        ctx.require("the response pin is drawn", false);
        throw new IllegalStateException();
    }

    @Nullable
    private static com.lowdragmc.lowdraglib2.gui.ui.UIElement setCollisionRow(TestContext ctx) {
        return ScriptMembersScenario.row(ScriptMembersScenario.library(ctx).searchTree,
                translated(memberKey(SET_COLLISION)));
    }
}
