package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityTypeNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A health bar over whatever a character strikes</b> — the queen's (doc 41 §17.12 第九轮, user's ruling: "打中就挂、所有人
 * 可见，最后一击后 5 s 卸"), shared with the snow sword: a script on the striker hangs a bar prefab on what it struck, and the
 * bar's own script sets it over its wearer's head and takes it off again.
 *
 * <p>One mount id for every striker's bar ({@link #MOUNT}): a body struck by two of them wears one bar, not two —
 * the first hung stays, the second finds it worn.
 */
public final class TargetHealthBars {

    private TargetHealthBars() {
    }

    /** The mount the bar is worn under by whoever was struck. */
    public static final String MOUNT = "es_target_health";
    /** The bar's prefab beside its striker's, by name suffix, and its script's asset suffix. */
    static final String SUFFIX = "_target_health";
    static final String SCRIPT = "TargetHealth";
    /** The striker's script that hangs it, by asset suffix. */
    static final String MARKS = "Marks";
    /** How long it stays, after the last blow its wearer took from anyone. */
    public static final float SECONDS = 5f;
    /** How far over its wearer's head the bar hangs — vanilla's name tag clearance ({@code getNameTagOffsetY}). */
    public static final float CLEARANCE = 0.5f;

    /**
     * <b>The striker's script</b>, on the server, where damage is: each blow of its that lands puts the bar on the one
     * it landed on, under {@link #MOUNT} — a mount, so everyone who sees the wearer sees the bar. A second blow finds it
     * worn already and leaves it be; the bar keeps its own time.
     *
     * <pre>
     * On Instigated Any Damage ─► Mount Prefab(victim, the bar, under its id)
     * </pre>
     */
    static CompoundTag marksScript(ResourceLocation barRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel dealt = GraphAuthoring.addEvent(model, Body.ON_INSTIGATED_ANY_DAMAGE, new Vector2f(0, 0));
        NodeModel mark = addFunction(model, com.lowdragmc.entitystudio.runtime.entity.ESMount.class, "mountPrefab",
                new Vector2f(300, 0));
        wire(model, dealt, "next", mark, "trigger");
        wire(model, dealt, "victim", mark, "wearer");
        setInputConstant(mark, "mountId", MOUNT);
        setInputConstant(mark, "prefab", barRef.toString());
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The bar</b> — the built-in {@code entitystudio:health_bar}, which reads the health of whoever wears it, laid
     * out as the built-in {@code HealthBarPrefab} lays it; set over its wearer's head by its script ({@link #barScript}),
     * which also takes it off again.
     */
    static ESObject bar(String scriptRef) {
        ESObject root = new ESObject("TargetHealth");
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(EntityStudio.MODID + ":health_bar"));
        ui.setDrawSize(64, 20);
        ui.setPivot(0.5f, 1f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        ui.setDepthTest(false);
        root.addComponent(ui);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /**
     * <b>The bar's own life</b>: over its wearer's head, where vanilla puts a name — its kind's standing height and
     * {@link #CLEARANCE} — on every copy; and gone {@link #SECONDS} after the last blow the wearer took from anyone, on
     * the server, which alone may take a mount off.
     *
     * <pre>
     * Begin Play ─► Set Local Position(0, Entity Type Props(Entity Info(Get Host Entity).type).height + clearance, 0)
     *   ─► Switch Has Authority ─► Retriggerable Delay(5 s) ─► Destroy Prefab
     * On Any Damage ─────────────────────► (the same delay, from the start)
     * </pre>
     */
    static CompoundTag barScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel wearer = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 300));
        NodeModel about = addNode(model, EntityInfoNode.class, new Vector2f(240, 300));
        wire(model, wearer, MemberNodes.RESULT, about, "target");
        NodeModel kind = GraphAuthoring.addBlock(model, about, EntityInfoBlocks.Type.class);
        NodeModel props = addNode(model, EntityTypeNodes.Props.class, new Vector2f(480, 300));
        wire(model, kind, "value", props, "in");
        NodeModel over = addNode(model, AddNode.class, new Vector2f(720, 300));
        wire(model, props, "height", over, "in1");
        setInputConstant(over, "in2", CLEARANCE);
        NodeModel where = addNode(model, VectorNodes.Make.class, new Vector2f(960, 300));
        wire(model, over, "out", where, "y");
        NodeModel place = addFunction(model, ESTransform.class, "setLocalPosition", new Vector2f(260, 0));
        wire(model, begin, "next", place, "trigger");
        wire(model, where, "out", place, "position");

        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(520, 0));
        wire(model, place, "next", server, "trigger");
        NodeModel linger = addFunction(model, FlowControlLibrary.class, "retriggerableDelay", new Vector2f(780, 0));
        setInputConstant(linger, "duration", SECONDS);
        wire(model, server, "authority", linger, "trigger");
        NodeModel struck = GraphAuthoring.addEvent(model, Body.ON_ANY_DAMAGE, new Vector2f(520, -300));
        wire(model, struck, "next", linger, "trigger");
        NodeModel gone = addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(1040, 0));
        wire(model, linger, "completed", gone, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
