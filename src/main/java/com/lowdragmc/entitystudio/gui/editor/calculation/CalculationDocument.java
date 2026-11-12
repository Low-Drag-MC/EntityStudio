package com.lowdragmc.entitystudio.gui.editor.calculation;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>An {@code es_calculation}'s class defaults, while an author is editing them</b> — Unreal's
 * Details panel on a Gameplay Effect Execution Calculation Blueprint (doc 33 §24).
 *
 * <p>⚠️⚠️⚠️ <b>This is the same correction M4's ability needed, made in the same milestone.</b> The
 * calculation shipped as a bare {@code GraphResource}: double-click, get a graph, and the four
 * {@code EditDefaultsOnly} properties Unreal shows beside it had nowhere to be. The user asked
 * whether it was complete; it was not, and this is the half that was missing.
 *
 * <p>The mutable twin of {@link CalculationSettings}, the way {@code AbilityDocument} is the mutable
 * twin of {@code AbilitySettings}: rows edit these fields in place and {@link #toSettings()} is what
 * the runtime gets.
 */
public class CalculationDocument implements IConfigurable {

    /** The live graph the canvas is editing — see {@code AbilityDocument} for why it is not a tag. */
    private EsCalculationGraph graph = freshGraph();

    private final List<AttributeCapture> capture = new ArrayList<>();
    private boolean requiresPassedInTags;
    private final List<AttributeCapture> invalidScoped = new ArrayList<>();
    private final GameplayTagContainer transientNames = new GameplayTagContainer();

    private Runnable onChanged = () -> {};

    public CalculationDocument setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged == null ? () -> {} : onChanged;
        return this;
    }

    private <T> Consumer<T> changed(Consumer<T> setter) {
        return value -> {
            setter.accept(value);
            onChanged.run();
        };
    }

    /**
     * ⚠️ A new calculation starts holding its entry, unlike a script.
     *
     * <p>A script answers whichever events its author chooses and so has no obvious first node; a
     * calculation has exactly one way in and is useless without it — and "the formula answered
     * nothing" is a silence that costs a debugging session.
     */
    private static EsCalculationGraph freshGraph() {
        EsCalculationGraph graph = new EsCalculationGraph();
        GraphAuthoring.addNode(graph.graphModel, EsCalculationNodes.OnCalculate.class);
        return graph;
    }

    public static CalculationDocument of(CalculationDef def) {
        CalculationDocument document = new CalculationDocument();
        if (def.hasGraph()) {
            document.graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), def.graph());
        }
        document.setSettings(def.settings());
        return document;
    }

    public void setSettings(CalculationSettings settings) {
        capture.clear();
        capture.addAll(settings.capture());
        requiresPassedInTags = settings.requiresPassedInTags();
        invalidScoped.clear();
        invalidScoped.addAll(settings.invalidScopedModifiers());
        // ⚠️ set(), not assignment — the row holds a reference to this container, as in AbilityDocument
        transientNames.set(settings.transientNames());
    }

    public CalculationSettings toSettings() {
        return new CalculationSettings(
                List.copyOf(capture),
                requiresPassedInTags,
                List.copyOf(invalidScoped),
                GameplayTagContainer.of(transientNames.explicit()));
    }

    public EsCalculationGraph graph() {
        return graph;
    }

    /** The whole asset payload — what Save writes and the runtime reads. */
    public CompoundTag toPayload() {
        return CalculationCodec.write(
                new CalculationDef("", graph.graphModel.serializeNBT(Platform.getFrozenRegistry()), toSettings()));
    }

    public static CalculationDocument fromPayload(CompoundTag payload) {
        return of(CalculationCodec.read("", payload));
    }

    /**
     * The Details pane, grouped the way Unreal groups them: what the formula may read, and what an
     * effect that names it may adjust.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorGroup attributes = new ConfiguratorGroup("es.calculation.group.attributes", false);
        attributes.setTips("es.calculation.group.attributes.tips");
        attributes.addConfigurators(captureRows("es.calculation.capture", "es.calculation.capture.tips", capture));
        // ⚠️ Passed-in tags are OFF by default, which is Unreal's default too: a formula that never
        // asks about them should not make every effect that names it gather a container.
        attributes.addConfigurators(new BooleanConfigurator(
                        "es.calculation.passed_in_tags",
                        () -> requiresPassedInTags,
                        changed(value -> requiresPassedInTags = value),
                        false,
                        true)
                .setTips("es.calculation.passed_in_tags.tips"));
        father.addConfigurators(attributes);

        ConfiguratorGroup scoped = new ConfiguratorGroup("es.calculation.group.scoped", false);
        scoped.setTips("es.calculation.group.scoped.tips");
        // ⚠️ Unreal calls this editor-only, and it is: it decides what the EFFECT editor offers as a
        // scoped modifier on a row naming this formula. "Captured so the formula can read it, but
        // not something an effect may move" is a real distinction — an armour value a formula reads
        // is not necessarily one a debuff may reach into.
        scoped.addConfigurators(
                captureRows("es.calculation.invalid_scoped", "es.calculation.invalid_scoped.tips", invalidScoped));
        scoped.addConfigurators(GameplayTagContainerConfigurator.of(
                        "es.calculation.transient_names", () -> transientNames, changed(edited -> {}), true)
                .setTips("es.calculation.transient_names.tips"));
        father.addConfigurators(scoped);
    }

    private ArrayConfiguratorGroup<AttributeCapture> captureRows(
            String name, String tipKey, List<AttributeCapture> into) {
        ArrayConfiguratorGroup<AttributeCapture> rows =
                new ArrayConfiguratorGroup<>(name, false, () -> into, this::captureRow, true);
        rows.setTips(tipKey);
        // ⚠️ A legal placeholder, not an empty one. An ArrayConfiguratorGroup re-derives its rows
        // from the source, and a row the source cannot represent does not survive the frame — the
        // bug that made every tag field's Add button look broken (doc 33 §14).
        rows.setAddDefault(() -> AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, true));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        // ⚠️ Written back, as every list here must be: the rows are re-derived from {@code into} every frame
        rows.setOnUpdate(changed(list -> {
            into.clear();
            into.addAll(list);
        }));
        rows.addButton.setId(name.replace('.', '_') + "_add");
        return rows;
    }

    /**
     * One declared capture: which attribute, whose, which of its values, and frozen or live.
     *
     * <p>⚠️ Four rows rather than one, because a capture <b>is</b> four things — the same four the
     * effect editor already shows for a magnitude's capture, and calling it "an attribute" in one
     * place and four fields in the other is how the two drift apart.
     *
     * <p>⚠️⚠️ {@link AttributeCapture} is an immutable record, so every row reads the current value
     * and writes a <b>new</b> one back through the setter the array handed it.
     */
    private ConfiguratorGroup captureRow(Supplier<AttributeCapture> get, Consumer<AttributeCapture> set) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.calculation.capture_row", false);
        // the list's own update marks the document changed
        Consumer<AttributeCapture> write = set;
        group.addConfigurators(new AttributeConfigurator(
                        "es.effect.capture_attribute",
                        () -> get.get().attribute().id(),
                        id -> write.accept(new AttributeCapture(
                                AttributeRef.of(id),
                                get.get().side(),
                                get.get().calculation(),
                                get.get().snapshot())),
                        false,
                        true)
                .setTips("es.effect.capture_attribute.tips"));
        group.addConfigurators(new SelectorConfigurator<>(
                        "es.effect.capture_side",
                        () -> get.get().side(),
                        side -> write.accept(new AttributeCapture(
                                get.get().attribute(),
                                side == null ? AttributeCapture.Side.TARGET : side,
                                get.get().calculation(),
                                get.get().snapshot())),
                        AttributeCapture.Side.TARGET,
                        true,
                        List.of(AttributeCapture.Side.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.capture_side.tips"));
        group.addConfigurators(new SelectorConfigurator<>(
                        "es.effect.capture_calculation",
                        () -> get.get().calculation(),
                        value -> write.accept(new AttributeCapture(
                                get.get().attribute(),
                                get.get().side(),
                                value == null ? AttributeCapture.Calculation.MAGNITUDE : value,
                                get.get().snapshot())),
                        AttributeCapture.Calculation.MAGNITUDE,
                        true,
                        List.of(AttributeCapture.Calculation.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.capture_calculation.tips"));
        group.addConfigurators(new BooleanConfigurator(
                        "es.effect.snapshot",
                        () -> get.get().snapshot(),
                        value -> write.accept(new AttributeCapture(
                                get.get().attribute(),
                                get.get().side(),
                                get.get().calculation(),
                                value)),
                        true,
                        true)
                .setTips("es.effect.snapshot.tips"));
        return group;
    }
}
