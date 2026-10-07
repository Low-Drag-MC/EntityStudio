package com.lowdragmc.entitystudio.gui.editor.sense;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSenseSettings;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.entitystudio.runtime.script.EsSenseGraph;
import com.lowdragmc.entitystudio.runtime.script.EsSenseNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

import java.util.List;
import java.util.function.Consumer;

/**
 * <b>An {@code es_sense} while an author edits it</b> — Unreal's Details panel on an AI Sense Blueprint: the three
 * class defaults ({@link ScriptSenseSettings}) beside the graph.
 */
public class SenseDocument implements IConfigurable {

    /** The live graph the canvas is editing. */
    private EsSenseGraph graph = freshGraph();
    private AISense.NotifyType notifyType = AISense.NotifyType.ON_EVERY_PERCEPTION;
    private boolean wantsNewPawnNotification;
    private boolean autoRegistersAllPawnsAsSources;

    private Runnable onChanged = () -> { };

    public SenseDocument setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> { } : onChanged;
        return this;
    }

    private <T> Consumer<T> changed(Consumer<T> setter) {
        return value -> {
            setter.accept(value);
            onChanged.run();
        };
    }

    /**
     * ⚠️ A new sense starts holding {@code On Update} answered by a {@code Return Node} of 0 — a turn every tick, the
     * shape of Unreal's override — so the way in is there to be found.
     */
    private static EsSenseGraph freshGraph() {
        EsSenseGraph graph = new EsSenseGraph();
        NodeModel update = GraphAuthoring.addNode(graph.graphModel, EsSenseNodes.OnUpdate.class, new Vector2f(0, 0));
        NodeModel answer = GraphAuthoring.addNode(graph.graphModel, EsSenseNodes.ReturnNode.class,
                new Vector2f(320, 0));
        GraphAuthoring.wire(graph.graphModel, update, "next", answer, "trigger");
        return graph;
    }

    public static SenseDocument fromPayload(CompoundTag payload) {
        SenseDocument document = new SenseDocument();
        CompoundTag saved = SenseCodec.graphOf(payload);
        if (!saved.isEmpty()) {
            document.graph = new EsSenseGraph();
            document.graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        }
        ScriptSenseSettings settings = SenseCodec.settingsOf(payload);
        document.notifyType = settings.notifyType();
        document.wantsNewPawnNotification = settings.wantsNewPawnNotification();
        document.autoRegistersAllPawnsAsSources = settings.autoRegistersAllPawnsAsSources();
        return document;
    }

    public EsSenseGraph graph() {
        return graph;
    }

    public ScriptSenseSettings toSettings() {
        return new ScriptSenseSettings(notifyType, wantsNewPawnNotification, autoRegistersAllPawnsAsSources);
    }

    /** The whole asset payload — what Save writes and the runtime reads. */
    public CompoundTag toPayload() {
        return SenseCodec.write(graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), toSettings());
    }

    /** The Details pane — Unreal's "AI Perception" category on a sense class. */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorGroup perception = new ConfiguratorGroup("es.sense.group.perception", false);
        perception.addConfigurators(new SelectorConfigurator<>("es.sense.notify_type", () -> notifyType,
                changed(value -> notifyType = value == null ? AISense.NotifyType.ON_EVERY_PERCEPTION : value),
                AISense.NotifyType.ON_EVERY_PERCEPTION, true, List.of(AISense.NotifyType.values()),
                EnumAccessor::getEnumDisplayKey).setTips("es.sense.notify_type.tips"));
        BooleanConfigurator newPawns = new BooleanConfigurator("es.sense.wants_new_pawn_notification",
                () -> wantsNewPawnNotification, changed(value -> wantsNewPawnNotification = value), false, true);
        newPawns.setTips("es.sense.wants_new_pawn_notification.tips");
        // on the box, which is what a click toggles — the toggle's middle is its empty label
        newPawns.toggle.toggleButton.setId("es_sense_wants_new_pawn_notification");
        perception.addConfigurators(newPawns);
        BooleanConfigurator allPawns = new BooleanConfigurator("es.sense.auto_register_all_pawns",
                () -> autoRegistersAllPawnsAsSources, changed(value -> autoRegistersAllPawnsAsSources = value),
                false, true);
        allPawns.setTips("es.sense.auto_register_all_pawns.tips");
        allPawns.toggle.toggleButton.setId("es_sense_auto_register_all_pawns");
        perception.addConfigurators(allPawns);
        father.addConfigurators(perception);
    }
}
