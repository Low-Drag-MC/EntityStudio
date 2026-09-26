package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * <b>A custom script event takes the signature of what its delegate pin is bound to</b> — Unreal's
 * {@code UK2Node_CustomEvent::ReconstructNode}: while the event's delegate output is linked to a
 * {@code Bind Event}, its parameters are rewritten to the delegate's ({@code SetDelegateSignature},
 * {@code K2Node_CustomEvent.cpp:427–455}) and cannot be edited ({@code IsEditable}, {@code :541–549}).
 *
 * <p>So wiring a {@code Custom Script Event} into a {@code Bind Event} on {@code On Component Begin Overlap}
 * gives the event exactly the overlap's pins, by name — the names the firing hands its values over by.
 *
 * <p>Run by the script graph's model whenever a wire is made in it (not while a saved graph is being read
 * back — what was saved already agrees) and by a {@link SignatureSource} whenever it is re-defined, which is
 * when its event was changed.
 */
public final class ScriptDelegates {

    /** A node whose delegate pin says what the bound event is handed — {@code Bind Event}, {@code Unbind Event}. */
    public interface SignatureSource {

        /** The input the delegate is wired into. */
        String delegatePort();

        /** The parameters a bound event receives, by name and type; null while nothing is picked. */
        @Nullable
        List<EventParams.Param> delegateSignature();

        /** What the bound event's parameters are said to follow, for an author who wants to edit them. */
        Component signatureName();
    }

    /** Set while a sync runs, so the wires it moves do not start another. */
    private static final ThreadLocal<Boolean> SYNCING = ThreadLocal.withInitial(() -> false);

    private ScriptDelegates() {
    }

    /** Brings every custom script event of {@code model} whose delegate pin is bound to a source's signature. */
    public static void syncSignatures(@Nullable GraphModel model) {
        if (model == null || SYNCING.get()) {
            return;
        }
        SYNCING.set(true);
        try {
            // a plain copy: re-declaring an event re-defines nodes, and the list keeps a hole where a node went
            for (var node : new ArrayList<>(model.getNodeModels())) {
                if (node instanceof NodeModel eventNode && node instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof EsLatentNodes.CustomScriptEvent event) {
                    SignatureSource source = sourceOf(model, eventNode);
                    List<EventParams.Param> signature = source == null ? null : source.delegateSignature();
                    List<EventParams.Param> declared = event.params();
                    if (signature != null && !signature.equals(declared)) {
                        EventParams.redeclare(model, eventNode, event.eventName(), declared, signature);
                    }
                }
            }
        } finally {
            SYNCING.set(false);
        }
    }

    /** What {@code event}'s parameters follow, named for the author — null while they are its own to edit. */
    @Nullable
    public static Component signatureSourceOf(@Nullable GraphModel model, @Nullable NodeModel event) {
        SignatureSource source = model == null || event == null ? null : sourceOf(model, event);
        return source == null || source.delegateSignature() == null ? null : source.signatureName();
    }

    /**
     * The first node the event's delegate pin is wired into that has a signature — Unreal reads the first link
     * too ({@code LinkedTo[0]}).
     */
    @Nullable
    private static SignatureSource sourceOf(GraphModel model, NodeModel event) {
        PortModel delegate = event.getOutputsById().get(EsLatentNodes.CustomScriptEvent.DELEGATE_PORT);
        if (delegate == null) {
            return null;
        }
        for (WireModel wire : model.getWiresForPort(delegate)) {
            PortModel to = wire.getFromPort() == delegate ? wire.getToPort() : null;
            if (to != null && to.getNodeModel() instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof SignatureSource source
                    && source.delegatePort().equals(to.getPortId())
                    && source.delegateSignature() != null) {
                return source;
            }
        }
        return null;
    }

    /** The parameter list while it is not the author's: the names and types, and what they follow. */
    public static Configurator boundParameters(Component boundTo, Supplier<List<EventParams.Param>> params) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.node.option.params", false);
        group.addConfigurator(new Configurator().setLabel(
                Component.translatable("es.node.option.params.bound", boundTo)));
        for (EventParams.Param param : params.get()) {
            Configurator row = new Configurator().setLabel(Component.literal(param.name()));
            row.addInlineChild(new Label().setText(Component.literal(param.type().getFriendlyName())));
            group.addConfigurator(row);
        }
        return group;
    }
}
