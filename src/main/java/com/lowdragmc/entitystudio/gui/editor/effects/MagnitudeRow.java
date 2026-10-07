package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.AttributeConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConditionalRowsConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadoutConfigurator;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>One {@link EffectMagnitude} while an author is editing it</b> — Unreal's {@code FGameplayEffectModifierMagnitude},
 * whatever it is the magnitude of: a modifier's number, an effect's duration, a scoped modifier's number. And, drawn as
 * the scalable float alone that Unreal makes them ({@link #scalableConfigurator}), an effect's period and a granted
 * ability's level.
 *
 * <h2>⚠️⚠️⚠️ Why this is one class and holds all of it</h2>
 *
 * <p>Every place that edited a magnitude kept its own handful of fields and rebuilt the magnitude from them on the way
 * out — and each rebuilt <b>less</b> than it read: a scalable float came back without its level curve, a duration or a
 * period as a constant whatever it had been (a Set By Caller cooldown saved as zero seconds), a scoped modifier as a
 * constant with its capture's calculation and snapshot reset. Opening an effect and pressing Save changed it.
 *
 * <p>So the whole record is held, every field of every form, and handed back whole: what the author did not touch
 * comes back as it went in, which is what {@code EffectDocumentTest} asserts through the codec. Only the fields the
 * chosen form <b>reads</b> are shown — Unreal's magnitude details show the same — so a value left over from a form the
 * author moved away from is kept, not offered as if it did something.
 */
public final class MagnitudeRow {

    public MagnitudeType type = MagnitudeType.SCALABLE_FLOAT;
    /** The number — for a scalable float, and whatever a form that reads none was given. */
    public float value;
    /**
     * An attribute-based magnitude's coefficient. The magnitude keeps it in {@link EffectMagnitude#value()}, which a
     * scalable float's number shares; held apart here so that each starts where Unreal's does — a number at 0, a
     * coefficient at 1 ({@code FAttributeBasedFloat::Coefficient}, {@code GameplayEffect.h:132}) — and a switch from
     * one form to the other does not turn a −5 damage into a coefficient of −5.
     */
    public float coefficient = 1f;
    /**
     * A scalable float's level curve, as keys — {@code value × curve(level)}. Empty is no curve: the number does not
     * scale with level. Unreal's {@code FScalableFloat} curve, drawn as the rows of a curve table are.
     */
    public final List<CurveKey> curve = new ArrayList<>();
    public Interpolation curveInterp = Interpolation.LINEAR;
    /** What the curve was called, which the asset keeps; an author never sees it. */
    public String curveName = "level";
    public String captureAttribute = "";
    /**
     * Whose — the source's to begin with, as Unreal's capture is ({@code FGameplayEffectAttributeCaptureDefinition},
     * {@code GameplayEffectAttributeCaptureDefinition.h:27-31}).
     */
    public AttributeCapture.Side captureSide = AttributeCapture.Side.SOURCE;
    public AttributeCapture.Calculation captureCalculation = AttributeCapture.Calculation.MAGNITUDE;
    /** Read once, as the spec is made — off to begin with, as Unreal's {@code bSnapshot} is (the same constructor). */
    public boolean snapshot;
    public float preAdd;
    public float postAdd;
    /** Set By Caller: the tag the caller passes the number under — the one an author picks. */
    public GameplayTag dataTag = GameplayTag.NONE;
    /** Set By Caller under a plain name — Unreal's {@code DataName}: kept, and not editable, as Unreal's is not. */
    public String dataName = "";
    /** Custom: which registered calculation. */
    public String calculation = "";
    /**
     * An attribute-based magnitude's lookup curve, as keys — the captured value in ({@link CurveKey#level}), what is used
     * instead out ({@link CurveKey#multiplier}): Unreal's {@code FAttributeBasedFloat::AttributeCurve}. Empty is none:
     * the captured value is used as it is.
     */
    public final List<CurveKey> attributeCurve = new ArrayList<>();
    public Interpolation attributeCurveInterp = Interpolation.LINEAR;
    /** What the lookup curve was called, which the asset keeps; an author never sees it. */
    public String attributeCurveName = "attribute";

    /**
     * One key of a level curve — or of an attribute curve, where the level is the captured value and the multiplier what
     * it reads as. The tangents are read only by a cubic curve, and kept whatever it is.
     */
    public static final class CurveKey {
        public float level = 1f;
        public float multiplier = 1f;
        public float inTangent;
        public float outTangent;

        public CurveKey() {
        }

        CurveKey(float level, float multiplier, float inTangent, float outTangent) {
            this.level = level;
            this.multiplier = multiplier;
            this.inTangent = inTangent;
            this.outTangent = outTangent;
        }
    }

    public MagnitudeRow() {
    }

    public static MagnitudeRow of(EffectMagnitude magnitude) {
        MagnitudeRow row = new MagnitudeRow();
        row.type = magnitude.type();
        if (magnitude.type() == MagnitudeType.ATTRIBUTE_BASED) {
            row.coefficient = magnitude.value();
        } else {
            row.value = magnitude.value();
        }
        ClipCurve curve = magnitude.curve();
        if (curve != null) {
            row.curveName = curve.name();
            row.curveInterp = curve.interp();
            readKeys(curve, row.curve);
        }
        ClipCurve lookup = magnitude.attributeCurve();
        if (lookup != null) {
            row.attributeCurveName = lookup.name();
            row.attributeCurveInterp = lookup.interp();
            readKeys(lookup, row.attributeCurve);
        }
        row.captureAttribute = magnitude.capture().attribute().id();
        row.captureSide = magnitude.capture().side();
        row.captureCalculation = magnitude.capture().calculation();
        row.snapshot = magnitude.capture().snapshot();
        row.preAdd = magnitude.preAdd();
        row.postAdd = magnitude.postAdd();
        row.dataTag = magnitude.dataTag();
        row.dataName = magnitude.dataName();
        row.calculation = magnitude.calculation();
        return row;
    }

    /** The magnitude, whole — every field, whichever the form reads. */
    public EffectMagnitude toMagnitude() {
        return new EffectMagnitude(type, type == MagnitudeType.ATTRIBUTE_BASED ? coefficient : value,
                toCurve(curve, curveInterp, curveName),
                new AttributeCapture(AttributeRef.of(captureAttribute), captureSide, captureCalculation, snapshot),
                preAdd, postAdd, dataTag, dataName, calculation,
                toCurve(attributeCurve, attributeCurveInterp, attributeCurveName));
    }

    /** {@code curve}'s keys, into {@code into} — the tangents too, for a cubic one. */
    private static void readKeys(ClipCurve curve, List<CurveKey> into) {
        float[] times = curve.copyTimes();
        float[] values = curve.copyValues();
        boolean cubic = curve.interp() == Interpolation.CUBIC;
        for (int i = 0; i < times.length; i++) {
            into.add(cubic
                    ? new CurveKey(times[i], values[i * 3 + 1], values[i * 3], values[i * 3 + 2])
                    : new CurveKey(times[i], values[i], 0f, 0f));
        }
    }

    /**
     * The keys as a curve, or null for none.
     *
     * <p>⚠️ Sorted by level and with a repeated level kept once (the first): a curve's keys have to rise, and an
     * author adds rows in whatever order they think of them. A row added and not yet moved off the default level would
     * otherwise make the whole effect unbuildable. None below zero, which a curve cannot have.
     */
    @Nullable
    private static ClipCurve toCurve(List<CurveKey> curve, Interpolation curveInterp, String curveName) {
        if (curve.isEmpty()) {
            return null;
        }
        List<CurveKey> keys = new ArrayList<>(curve);
        keys.sort(Comparator.comparingDouble(key -> key.level));
        List<CurveKey> kept = new ArrayList<>(keys.size());
        for (CurveKey key : keys) {
            if (key.level >= 0f && (kept.isEmpty() || key.level > kept.getLast().level)) {
                kept.add(key);
            }
        }
        if (kept.isEmpty()) {
            return null;
        }
        boolean cubic = curveInterp == Interpolation.CUBIC;
        float[] times = new float[kept.size()];
        float[] values = new float[kept.size() * (cubic ? 3 : 1)];
        for (int i = 0; i < kept.size(); i++) {
            CurveKey key = kept.get(i);
            times[i] = key.level;
            if (cubic) {
                values[i * 3] = key.inTangent;
                values[i * 3 + 1] = key.multiplier;
                values[i * 3 + 2] = key.outTangent;
            } else {
                values[i] = key.multiplier;
            }
        }
        return new ClipCurve(curveName, curveInterp, times, values);
    }

    /**
     * Switches how the level curve reads between keys. ⚠️ Going to Cubic when no key has a tangent yet gives them all
     * automatic ones, as the clip editor does ({@code KeyedDocument.setInterpolation}) — Unreal's {@code RCTM_Auto}:
     * left at zero, every key is a flat spot and the curve a row of plateaus. A curve with any tangent of an author's is
     * left as it is; going away from Cubic keeps them, so coming back is not a fresh guess.
     */
    public void setCurveInterp(@Nullable Interpolation mode) {
        curveInterp = switched(curve, curveInterp, mode);
    }

    /** The same for the attribute curve. */
    public void setAttributeCurveInterp(@Nullable Interpolation mode) {
        attributeCurveInterp = switched(attributeCurve, attributeCurveInterp, mode);
    }

    private static Interpolation switched(List<CurveKey> keys, Interpolation from, @Nullable Interpolation mode) {
        Interpolation to = mode == null ? Interpolation.LINEAR : mode;
        if (to == Interpolation.CUBIC && from != Interpolation.CUBIC && !hasAuthoredTangents(keys)) {
            autoTangents(keys);
        }
        return to;
    }

    private static boolean hasAuthoredTangents(List<CurveKey> keys) {
        for (CurveKey key : keys) {
            if (key.inTangent != 0f || key.outTangent != 0f) {
                return true;
            }
        }
        return false;
    }

    /**
     * The central difference through each key's neighbours by level, the same arriving and leaving, and flat at both
     * ends — {@code FRichCurve::AutoSetTangents} at its default tension, as {@code KeyedDocument.autoTangent} spells out.
     */
    private static void autoTangents(List<CurveKey> curve) {
        List<CurveKey> byLevel = new ArrayList<>(curve);
        byLevel.sort(Comparator.comparingDouble(key -> key.level));
        for (int i = 0; i < byLevel.size(); i++) {
            CurveKey key = byLevel.get(i);
            float tangent = 0f;
            if (i > 0 && i < byLevel.size() - 1) {
                CurveKey previous = byLevel.get(i - 1);
                CurveKey next = byLevel.get(i + 1);
                float span = next.level - previous.level;
                tangent = span <= 0f ? 0f : (next.multiplier - previous.multiplier) / span;
            }
            key.inTangent = tangent;
            key.outTangent = tangent;
        }
    }

    // ---- the inspector ----------------------------------------------------------------------

    /**
     * The magnitude's rows: its form, and under it the fields that form reads.
     *
     * @param nameKey the row's label — a literal at the call site, so {@code LangCoverageTest} sees it
     * @param tipKey  its tip, the same
     * @param get     the row being edited — read each time, as an array row hands over the live one
     * @param changed told after every edit, so the owner writes the row back
     * @param idPrefix what this magnitude's controls are called, for whoever has to find them
     */
    public static Configurator configurator(String nameKey, String tipKey, Supplier<MagnitudeRow> get,
                                            Runnable changed, String idPrefix) {
        var selector = new ConfiguratorSelectorConfigurator<MagnitudeType>(nameKey,
                () -> get.get().type,
                chosen -> {
                    get.get().type = chosen == null ? MagnitudeType.SCALABLE_FLOAT : chosen;
                    changed.run();
                },
                MagnitudeType.SCALABLE_FLOAT, true, List.of(MagnitudeType.values()), EnumAccessor::getEnumDisplayKey,
                (chosen, rows) -> formRows(chosen, rows, get, changed, idPrefix));
        selector.setTips(tipKey);
        selector.selector.setId(idPrefix + "_type");
        return selector;
    }

    /**
     * A scalable float alone — the number and its level curve, with no form to choose: Unreal's {@code FScalableFloat},
     * which is all an effect's period ({@code GameplayEffect.h:2267-2268}) and a grant's level
     * ({@code AbilitiesGameplayEffectComponent.h:23}) are.
     *
     * <p>⚠️ A form a Java author gave it is kept, and said so: the number and curve drawn are a scalable float's, which
     * that form does not read, so a row above names the form it has — and typing into either makes it a scalable float,
     * the only form Unreal gives these.
     */
    public static Configurator scalableConfigurator(String nameKey, String tipKey, Supplier<MagnitudeRow> get,
                                                    Runnable changed, String idPrefix) {
        // two rows that are one field: no title of their own, as a form's rows have none under its selector
        ConfiguratorGroup rows = new ConfiguratorGroup("", false).hideTitle();
        rows.setId(idPrefix + "_scalable");
        rows.addConfigurator(new ConditionalRowsConfigurator(() -> get.get().type != MagnitudeType.SCALABLE_FLOAT,
                under -> under.addConfigurator(new ReadoutConfigurator("es.effect.magnitude_kept_form",
                        () -> Component.translatable(EnumAccessor.getEnumDisplayKey(get.get().type)).getString())
                        .setTips("es.effect.magnitude_kept_form.tips"))));
        Runnable asScalable = () -> {
            get.get().type = MagnitudeType.SCALABLE_FLOAT;
            changed.run();
        };
        rows.addConfigurator(number(nameKey, get, asScalable, r -> r.value, (r, v) -> r.value = v).setTips(tipKey));
        rows.addConfigurator(levelCurve(get, asScalable, idPrefix));
        return rows;
    }

    private static void formRows(MagnitudeType chosen, ConfiguratorGroup rows, Supplier<MagnitudeRow> get,
                                 Runnable changed, String idPrefix) {
        switch (chosen) {
            case SCALABLE_FLOAT -> {
                rows.addConfigurator(number("es.effect.magnitude", get, changed, r -> r.value, (r, v) -> r.value = v)
                        .setTips("es.effect.magnitude.tips"));
                rows.addConfigurator(levelCurve(get, changed, idPrefix));
            }
            case ATTRIBUTE_BASED -> {
                rows.addConfigurator(number("es.effect.coefficient", get, changed, r -> r.coefficient,
                        (r, v) -> r.coefficient = v).setTips("es.effect.coefficient.tips"));
                // ⚠️ allowNone: an empty capture is a real answer while an author is choosing
                rows.addConfigurator(new AttributeConfigurator("es.effect.capture_attribute",
                        () -> get.get().captureAttribute,
                        id -> {
                            get.get().captureAttribute = id == null ? "" : id;
                            changed.run();
                        }, true, true).setTips("es.effect.capture_attribute.tips"));
                rows.addConfigurator(new SelectorConfigurator<>("es.effect.capture_side",
                        () -> get.get().captureSide,
                        side -> {
                            get.get().captureSide = side == null ? AttributeCapture.Side.SOURCE : side;
                            changed.run();
                        }, AttributeCapture.Side.SOURCE, true,
                        List.of(AttributeCapture.Side.values()), EnumAccessor::getEnumDisplayKey)
                        .setTips("es.effect.capture_side.tips"));
                rows.addConfigurator(captureCalculationRow(get, changed));
                rows.addConfigurator(snapshotRow(get, changed));
                rows.addConfigurator(number("es.effect.pre_add", get, changed, r -> r.preAdd, (r, v) -> r.preAdd = v)
                        .setTips("es.effect.pre_add.tips"));
                rows.addConfigurator(number("es.effect.post_add", get, changed, r -> r.postAdd, (r, v) -> r.postAdd = v)
                        .setTips("es.effect.post_add.tips"));
                rows.addConfigurator(attributeCurve(get, changed, idPrefix));
            }
            // Unreal's Set By Caller is a tag picker (FSetByCallerFloat.DataTag); the name beside it there is read-only
            case SET_BY_CALLER -> {
                rows.addConfigurator(new GameplayTagConfigurator("es.effect.set_by_caller_tag",
                        () -> get.get().dataTag.name(),
                        name -> {
                            GameplayTag tag = GameplayTag.tryOf(name);
                            if (tag != null) {
                                get.get().dataTag = tag;
                                changed.run();
                            }
                        }, true).setTips("es.effect.set_by_caller_tag.tips"));
                // ⚠️ Shown, not editable, as Unreal's DataName is (VisibleDefaultsOnly, GameplayEffect.h:263-264) — and
                // only when a Java author gave one: without it, a name-keyed number opened with an empty tag row and read
                // as unset. Not drawn when empty, which Unreal draws: nobody here can fill it in
                if (!get.get().dataName.isEmpty()) {
                    rows.addConfigurator(new ReadoutConfigurator("es.effect.set_by_caller_name", () -> get.get().dataName)
                            .setTips("es.effect.set_by_caller_name.tips"));
                }
            }
            case CUSTOM -> {
                // the registered calculations, and the one this row already names even when nothing registers it now
                List<String> customs = new ArrayList<>(CustomMagnitudes.all());
                String named = get.get().calculation;
                if (!customs.contains(named)) {
                    customs.addFirst(named);
                }
                if (!named.isEmpty() && !customs.contains("")) {
                    customs.addFirst("");
                }
                rows.addConfigurator(new SelectorConfigurator<>("es.effect.custom_calculation",
                        () -> get.get().calculation,
                        id -> {
                            get.get().calculation = id == null ? "" : id;
                            changed.run();
                        }, "", true, customs, id -> id.isEmpty() ? "es.asset_ref.none" : id)
                        .setTips("es.effect.custom_calculation.tips"));
            }
        }
    }

    /** How an attribute-based magnitude's capture is read. */
    private static Configurator captureCalculationRow(Supplier<MagnitudeRow> get, Runnable changed) {
        return new SelectorConfigurator<>("es.effect.capture_calculation",
                () -> get.get().captureCalculation,
                value -> {
                    get.get().captureCalculation = value == null ? AttributeCapture.Calculation.MAGNITUDE : value;
                    changed.run();
                }, AttributeCapture.Calculation.MAGNITUDE, true,
                List.of(AttributeCapture.Calculation.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.effect.capture_calculation.tips");
    }

    /** And when — once as the spec is made, or every time it is asked. */
    private static Configurator snapshotRow(Supplier<MagnitudeRow> get, Runnable changed) {
        return new BooleanConfigurator("es.effect.snapshot",
                () -> get.get().snapshot,
                value -> {
                    get.get().snapshot = value;
                    changed.run();
                }, false, true).setTips("es.effect.snapshot.tips");
    }

    /**
     * What a curve's rows are called, and where its keys may sit — a level curve and an attribute curve share the rows.
     * ⚠️ Every key spelt out where one is made, tips included, so {@code LangCoverageTest} sees it.
     *
     * @param firstKey where the first key added lands
     */
    private record CurveRows(String interp, String interpTips, String keys, String keysTips, String in, String inTips,
                             String out, String outTips, float firstKey,
                             Function<MagnitudeRow, List<CurveKey>> list, Function<MagnitudeRow, Interpolation> mode,
                             BiConsumer<MagnitudeRow, Interpolation> setMode) {
    }

    /**
     * A scalable float's level curve: how it reads between keys, and the keys — a level and the multiplier at it, the
     * tangents too for a cubic curve. Folded: most numbers do not scale with level.
     */
    private static Configurator levelCurve(Supplier<MagnitudeRow> get, Runnable changed, String idPrefix) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.effect.level_curve", true);
        group.setTips("es.effect.level_curve.tips");
        group.setId(idPrefix + "_level_curve");
        group.addConfigurator(curveRows(new CurveRows("es.effect.level_curve_interp", "es.effect.level_curve_interp.tips",
                "es.effect.level_curve_keys", "es.effect.level_curve_keys.tips",
                "es.effect.curve_level", "es.effect.curve_level.tips",
                "es.effect.curve_multiplier", "es.effect.curve_multiplier.tips", 1f,
                r -> r.curve, r -> r.curveInterp, MagnitudeRow::setCurveInterp), get, changed, idPrefix + "_curve_add"));
        return group;
    }

    /**
     * An attribute-based magnitude's lookup curve — Unreal's {@code AttributeCurve}: the captured value in, what is used
     * instead out. Folded, and empty for none, as most read the attribute as it is.
     */
    private static Configurator attributeCurve(Supplier<MagnitudeRow> get, Runnable changed, String idPrefix) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.effect.attribute_curve", true);
        group.setTips("es.effect.attribute_curve.tips");
        group.setId(idPrefix + "_attribute_curve");
        group.addConfigurator(curveRows(new CurveRows(
                "es.effect.attribute_curve_interp", "es.effect.attribute_curve_interp.tips",
                "es.effect.attribute_curve_keys", "es.effect.attribute_curve_keys.tips",
                "es.effect.attribute_curve_in", "es.effect.attribute_curve_in.tips",
                "es.effect.attribute_curve_out", "es.effect.attribute_curve_out.tips", 0f,
                r -> r.attributeCurve, r -> r.attributeCurveInterp, MagnitudeRow::setAttributeCurveInterp),
                get, changed, idPrefix + "_attribute_curve_add"));
        return group;
    }

    /** How a curve reads between keys, and under it the keys. */
    private static Configurator curveRows(CurveRows names, Supplier<MagnitudeRow> get, Runnable changed, String addId) {
        // ⚠️ The keys hang under the interpolation, not beside it: a cubic key has two tangents the others do not, so
        // picking Cubic has to rebuild the key rows — which a selector's own rows are, each time it is set
        var interp = new ConfiguratorSelectorConfigurator<Interpolation>(names.interp(),
                () -> names.mode().apply(get.get()),
                mode -> {
                    names.setMode().accept(get.get(), mode);
                    changed.run();
                }, Interpolation.LINEAR, true, List.of(Interpolation.values()), EnumAccessor::getEnumDisplayKey,
                (mode, rows) -> rows.addConfigurator(curveKeys(names, get, changed, addId, mode)));
        interp.setTips(names.interpTips());
        return interp;
    }

    /** A curve's keys, as rows for {@code mode} — the tangents only for a cubic curve. */
    private static Configurator curveKeys(CurveRows names, Supplier<MagnitudeRow> get, Runnable changed, String addId,
                                          Interpolation mode) {
        ArrayConfiguratorGroup<CurveKey> keys = new ArrayConfiguratorGroup<>(names.keys(), false,
                () -> names.list().apply(get.get()),
                (key, update) -> keyRow(names, key, update, mode == Interpolation.CUBIC), true);
        keys.setAddDefault(() -> {
            // the next after the last, so a fresh row does not land on one already there
            List<CurveKey> list = names.list().apply(get.get());
            float next = names.firstKey();
            for (CurveKey key : list) {
                next = Math.max(next, key.level + 1f);
            }
            return new CurveKey(next, 1f, 0f, 0f);
        });
        keys.setCanAdd(true);
        keys.setCanRemove(true);
        keys.setCanReorder(true);
        // ⚠️ The list hands back a list of its own: written back, or the rows an author added vanish (memory:
        // ArrayConfiguratorGroup must setOnUpdate)
        keys.setOnUpdate(list -> {
            List<CurveKey> held = names.list().apply(get.get());
            held.clear();
            held.addAll(list);
            changed.run();
        });
        keys.setTips(names.keysTips());
        keys.addButton.setId(addId);
        return keys;
    }

    private static Configurator keyRow(CurveRows names, Supplier<CurveKey> get, Consumer<CurveKey> set,
                                       boolean cubic) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        // ⚠️ never below 0: a curve's keys cannot be, and a negative one typed here would be dropped on save, silently
        row.addConfigurator(keyNumber(names.in(), get, set, k -> k.level, (k, v) -> k.level = v, names.firstKey())
                .setRange(0f, Float.MAX_VALUE).setTips(names.inTips()));
        row.addConfigurator(keyNumber(names.out(), get, set,
                k -> k.multiplier, (k, v) -> k.multiplier = v, 1f).setTips(names.outTips()));
        if (cubic) {
            row.addConfigurator(keyNumber("es.effect.curve_in_tangent", get, set,
                    k -> k.inTangent, (k, v) -> k.inTangent = v, 0f).setTips("es.effect.curve_in_tangent.tips"));
            row.addConfigurator(keyNumber("es.effect.curve_out_tangent", get, set,
                    k -> k.outTangent, (k, v) -> k.outTangent = v, 0f).setTips("es.effect.curve_out_tangent.tips"));
        }
        return row;
    }

    private static NumberConfigurator keyNumber(String key, Supplier<CurveKey> get, Consumer<CurveKey> set,
                                                Function<CurveKey, Float> read, BiConsumer<CurveKey, Float> write,
                                                float defaultValue) {
        return new NumberConfigurator(key, () -> read.apply(get.get()),
                value -> {
                    write.accept(get.get(), value.floatValue());
                    set.accept(get.get());
                }, defaultValue, true);
    }

    private static NumberConfigurator number(String key, Supplier<MagnitudeRow> get, Runnable changed,
                                             Function<MagnitudeRow, Float> read, BiConsumer<MagnitudeRow, Float> write) {
        return new NumberConfigurator(key, () -> read.apply(get.get()),
                value -> {
                    write.accept(get.get(), value.floatValue());
                    changed.run();
                }, 0f, true);
    }
}
