package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.HUDComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.VariableReplication;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.NumberFormatNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.text.TextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.ctx.UIContextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIQueryNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIValueNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * {@code /es example replication}: a HUD showing a number only the server counts. The script's {@code Seconds} goes up
 * once a second on the server and is replicated to the wearer's client alone; its On Rep Notify writes it into the
 * HUD's label there. Nothing on the client counts.
 */
public final class ReplicationExample {

    public static final String MOUNT = "replication";
    public static final String LABEL = "seconds";
    private static final String PATTERN = "'Server seconds: '0";

    public record Built(ResourceLocation prefab, String panel, String script) {}

    private ReplicationExample() {}

    public static Built install(String name) {
        String panel = CharacterExample.writeAsset(UIResource.INSTANCE, name + "Panel", panel());
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Script", script());
        ESObject root = new ESObject(name);
        HUDComponent hud = new HUDComponent();
        hud.setTemplate(AssetRef.of(panel));
        root.addComponent(hud);
        ScriptComponent component = new ScriptComponent();
        component.setScriptRef(script);
        root.addComponent(component);
        return new Built(CharacterExample.writePrefab(name, root), panel, script);
    }

    /** A dark box near the top left, with the label in it. */
    private static UITemplate panel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        UIElement box = new UIElement();
        box.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(8);
            layout.top(8);
            layout.paddingAll(4);
        });
        box.style(style -> style.backgroundTexture(new ColorRectTexture(0xA0000000)));
        Label label = new Label();
        label.setId(LABEL);
        label.setValue(Component.literal("Server seconds: -"));
        box.addChild(label);
        root.addChild(box);
        UITemplate template = UITemplate.of(root);
        template.setHud(true);
        return template;
    }

    /**
     * Tick → Switch Has Authority (authority) → Timer = Timer + delta → Branch(Timer >= 1) → Timer = 0 → Seconds =
     * Seconds + 1; On Rep Notify(Seconds) → Set Text(the label, Literal(Format(Seconds))).
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var seconds =
                (VariableDeclarationModelBase) model.createVariable("Seconds", float.class, 0f, VariableKind.LOCAL);
        EsScriptVariableDeclarationModel.setReplication(seconds, VariableReplication.OWNER);
        var timer = (VariableDeclarationModelBase) model.createVariable("Timer", float.class, 0f, VariableKind.LOCAL);

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel authority = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(200, 0));
        wire(model, tick, "next", authority, "trigger");
        NodeModel addTime = addNode(model, AddNode.class, new Vector2f(300, 150));
        model.createWire(
                GraphAuthoring.port(addTime, PortIds.in(1), true),
                model.createVariableNode(timer, new Vector2f(150, 150), null, null)
                        .getOutputPort());
        wire(model, tick, "deltaSeconds", addTime, PortIds.in(2));
        NodeModel setTimer = set(model, "Timer", 450, 0);
        wire(model, addTime, "out", setTimer, "value");
        wire(model, authority, "authority", setTimer, "trigger");

        NodeModel full = addNode(model, GreaterEqualNode.class, new Vector2f(600, 150));
        model.createWire(
                GraphAuthoring.port(full, "a", true),
                model.createVariableNode(timer, new Vector2f(450, 150), null, null)
                        .getOutputPort());
        setInputConstant(full, "b", 1f);
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(700, 0));
        wire(model, full, "out", branch, "cond");
        wire(model, setTimer, "next", branch, "in");
        NodeModel resetTimer = set(model, "Timer", 900, 0);
        setInputConstant(resetTimer, "value", 0f);
        wire(model, branch, "trueExec", resetTimer, "trigger");
        NodeModel addSecond = addNode(model, AddNode.class, new Vector2f(1000, 150));
        model.createWire(
                GraphAuthoring.port(addSecond, PortIds.in(1), true),
                model.createVariableNode(seconds, new Vector2f(850, 150), null, null)
                        .getOutputPort());
        setInputConstant(addSecond, PortIds.in(2), 1f);
        NodeModel setSeconds = set(model, "Seconds", 1150, 0);
        wire(model, addSecond, "out", setSeconds, "value");
        wire(model, resetTimer, "next", setSeconds, "trigger");

        NodeModel changed = addNode(model, EsScriptNodes.OnRepNotify.class, new Vector2f(0, 400));
        setOption(
                changed,
                EsScriptNodes.OnRepNotify.VARIABLE_OPTION,
                seconds.getUid().toString());
        NodeModel format = addNode(model, NumberFormatNode.class, new Vector2f(300, 550));
        setOption(format, "pattern", PATTERN);
        model.createWire(
                GraphAuthoring.port(format, "in", true),
                model.createVariableNode(seconds, new Vector2f(150, 550), null, null)
                        .getOutputPort());
        NodeModel text = addNode(model, TextNodes.Literal.class, new Vector2f(500, 550));
        wire(model, format, "out", text, "text");
        NodeModel widget = addFunction(model, HUDComponent.class, "getUserWidgetObject", new Vector2f(-300, 700));
        NodeModel info = addNode(model, UIContextNodes.MuiInfo.class, new Vector2f(0, 700));
        wire(model, widget, MemberNodes.RESULT, info, "mui");
        NodeModel select = addNode(model, UIQueryNodes.SelectId.class, new Vector2f(300, 700));
        wire(model, info, "root", select, "root");
        setInputConstant(select, "id", LABEL);
        NodeModel setText = addNode(model, UIValueNodes.SetText.class, new Vector2f(700, 400));
        wire(model, changed, "next", setText, "trigger");
        wire(model, select, "first", setText, "element");
        wire(model, text, "out", setText, "text");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel set(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel node = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(node, "varName", variable);
        return node;
    }
}
