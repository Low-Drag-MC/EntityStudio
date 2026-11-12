package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.SenseName;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link SenseName} field render as a dropdown of the senses there are (doc 50 §6) — the declared ones and the
 * library's sense assets ({@code AISenses.senseIds}) — blank, none, first; built when the row is drawn, since senses are
 * a registry an add-on adds to. A name nothing declares stays a candidate of its own, for
 * {@link NavFilterNameAccessor}'s reason.
 */
@LDLRegisterClient(name = "es_sense_name", registry = "ldlib2:configurator_accessor")
public class SenseNameAccessor extends TypesAccessor<SenseName> {

    /** What the blank choice is called. */
    public static final String NONE_KEY = "es.ai_sense.none";

    public SenseNameAccessor() {
        super(SenseName.class);
    }

    @Override
    public SenseName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return SenseName.NONE;
    }

    @Override
    public Configurator create(
            String name,
            Supplier<SenseName> supplier,
            Consumer<SenseName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        SenseName current = supplier.get();
        String id = current == null ? "" : current.id();
        List<String> candidates = new ArrayList<>();
        candidates.add("");
        candidates.addAll(AISenses.senseIds());
        if (!candidates.contains(id)) {
            candidates.add(id);
        }
        return new SelectorConfigurator<>(
                name,
                () -> {
                    SenseName value = supplier.get();
                    return value == null ? id : value.id();
                },
                chosen -> consumer.accept(SenseName.of(chosen)),
                id,
                forceUpdate,
                candidates,
                chosen -> chosen.isEmpty() ? NONE_KEY : AISenses.displayKey(chosen));
    }
}
