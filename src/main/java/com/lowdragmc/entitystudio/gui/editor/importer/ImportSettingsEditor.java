package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The import settings of one source model, as inspector rows.</b>
 *
 * <p>They were reachable in every way but the one that matters: persisted per source, hashed into
 * the cache's freshness check ({@code SourceCache.ensureParsed} re-imports when the hash changes),
 * used by the importer — and never shown. So {@code rotateY180} was a knob that existed to answer a
 * per-model question and could only be answered one way, and a model authored facing the other way
 * came in backwards with nothing to do about it but rotate the prefab afterwards. That workaround
 * is worse than it looks: anything that builds a tree from the source again (a drop into the
 * Hierarchy, {@code CharacterExample}) throws the rotation away.
 *
 * <p><b>Changing one re-imports.</b> That is not a courtesy either — the derived cache is what the
 * setting produced, so a setting the cache does not match is a lie that survives until the file
 * changes. The re-import is the expensive part and it is why these are rows rather than live
 * sliders: each edit costs a parse of the whole model.
 */
public final class ImportSettingsEditor {

    private ImportSettingsEditor() {
    }

    /**
     * Rows for {@code settings}, handing a whole new record to {@code onChange} after each edit.
     *
     * <p>A record, so every row rebuilds the value rather than mutating it — which is what lets the
     * caller treat "the settings changed" as one event with one re-import, instead of five.
     */
    public static IConfigurable of(Supplier<ImportSettings> settings,
                                   Consumer<ImportSettings> onChange) {
        return IConfigurable.create(group -> {
            // ⚠️ Above the Scale Factor, because it is the one that is normally used: glTF carries
            // no unit convention, so "how tall should this be" is a question an author can answer
            // and "multiply every vertex by 0.024" is not. Zero hands control back to Scale Factor.
            group.addConfigurator(number("es.import.fit_height", "es.import.fit_height.tips", 0f, 64f,
                    () -> settings.get().fitHeight(),
                    value -> onChange.accept(settings.get().withFitHeight(value))));
            group.addConfigurator(number("es.import.scale", "es.import.scale.tips", 0.0001f, 100f,
                    () -> settings.get().scale(),
                    value -> onChange.accept(settings.get().withScale(value))));
            group.addConfigurator(bool("es.import.rotate_y180", "es.import.rotate_y180.tips",
                    () -> settings.get().rotateY180(),
                    value -> onChange.accept(with(settings.get(), value, null, null, null))));
            group.addConfigurator(bool("es.import.import_animations", "es.import.import_animations.tips",
                    () -> settings.get().importAnimations(),
                    value -> onChange.accept(with(settings.get(), null, value, null, null))));
            group.addConfigurator(bool("es.import.default_loop", "es.import.default_loop.tips",
                    () -> settings.get().defaultLoop(),
                    value -> onChange.accept(with(settings.get(), null, null, value, null))));
            group.addConfigurator(bool("es.import.extract_root_motion", "es.import.extract_root_motion.tips",
                    () -> settings.get().extractRootMotion(),
                    value -> onChange.accept(with(settings.get(), null, null, null, value))));
            group.addConfigurator(bool("es.import.extract_vertical_root_motion",
                    "es.import.extract_vertical_root_motion.tips",
                    () -> settings.get().extractVerticalRootMotion(),
                    value -> onChange.accept(settings.get().withVerticalRootMotion(value))));
        });
    }

    /** {@code settings} with each non-null flag replaced. */
    private static ImportSettings with(ImportSettings settings, Boolean rotate, Boolean animations,
                                       Boolean loop, Boolean rootMotion) {
        return new ImportSettings(
                settings.scale(),
                rotate == null ? settings.rotateY180() : rotate,
                animations == null ? settings.importAnimations() : animations,
                loop == null ? settings.defaultLoop() : loop,
                rootMotion == null ? settings.extractRootMotion() : rootMotion,
                settings.fitHeight(),
                settings.extractVerticalRootMotion());
    }

    /** ⚠️ The tips key as a literal at every call — {@code LangCoverageTest} only sees literals. */
    private static BooleanConfigurator bool(String key, String tips, Supplier<Boolean> get,
                                            Consumer<Boolean> set) {
        var row = new BooleanConfigurator(key, get, set, get.get(), true);
        row.setTips(tips);
        return row;
    }

    private static NumberConfigurator number(String key, String tips, float min, float max,
                                             Supplier<Float> get, Consumer<Float> set) {
        var row = new NumberConfigurator(key, get::get, value -> set.accept(value.floatValue()),
                get.get(), true);
        row.setRange(min, max);
        row.setTips(tips);
        return row;
    }

    /**
     * Re-imports {@code updated}, on the assumption the caller has already stored it.
     *
     * <p>It does <b>not</b> write the source back — the caller owns the provider it came from, and
     * a helper here would have to guess which. Order matters and the caller has to get it right:
     * the cache's freshness test compares the stored settings hash, so the library must already
     * hold the new record before this asks whether anything changed.
     */
    public static void apply(SourceModel updated) {
        EntityStudio.LOGGER.info("[es] re-importing {} with {}", updated.fileName(),
                updated.settings());
        SourceCache.ensureParsed(updated);
    }
}
