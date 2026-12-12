package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.gui.editor.DetailsRows;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.ChangeHint;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * A variable on a shader graph's blackboard, which an exposed number may say is read from the drawn object's custom
 * primitive data rather than set by the material (design doc 77 §9): Unreal's {@code bUseCustomPrimitiveData} and
 * {@code PrimitiveDataIndex} on a scalar or vector parameter. The graph's own type of variable, so what it adds is saved
 * with it and read back ({@code GraphModel.getVariableDeclarationModelType}).
 */
public class ESShaderVariable extends VariableDeclarationModel {

    @Persisted
    private boolean customPrimitiveData;

    @Persisted
    private int primitiveDataIndex;

    /** Whether it says so; it is read from there only while it is also exposed and a number ({@link #readsFrom()}). */
    public boolean isCustomPrimitiveData() {
        return customPrimitiveData;
    }

    public void setCustomPrimitiveData(boolean customPrimitiveData) {
        if (this.customPrimitiveData == customPrimitiveData) {
            return;
        }
        this.customPrimitiveData = customPrimitiveData;
        changed();
    }

    /** The first float its value is read from, in {@code 0 .. 35}. */
    public int getPrimitiveDataIndex() {
        return primitiveDataIndex;
    }

    public void setPrimitiveDataIndex(int index) {
        int clamped = Math.clamp(index, 0, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS - 1);
        if (primitiveDataIndex == clamped) {
            return;
        }
        primitiveDataIndex = clamped;
        changed();
    }

    /**
     * Where its value is read from in the drawn object's custom primitive data, or -1 when it is the material's: only an
     * exposed float or vector can be read from there, as in Unreal only a scalar or vector parameter can.
     */
    public int readsFrom() {
        return customPrimitiveData && getScope() == VariableScope.EXPOSED && readable(GlslType.of(getDataTypeHandle()))
                ? primitiveDataIndex
                : -1;
    }

    static boolean readable(GlslType type) {
        return type == GlslType.FLOAT || type == GlslType.VEC2 || type == GlslType.VEC3 || type == GlslType.VEC4;
    }

    /**
     * Ticks or unticks Use Custom Primitive Data as the editor's tick box does: ticked, it first moves to {@link
     * #clearIndex()}, so a variable ticked beside others does not share their floats.
     */
    public void useCustomPrimitiveData(boolean use) {
        if (use && !customPrimitiveData) {
            setPrimitiveDataIndex(clearIndex());
        }
        setCustomPrimitiveData(use);
    }

    /**
     * Where this variable can read from without sharing a float with another variable read from there: where it is,
     * when that is clear; otherwise the first clear floats that lie in one texel, so its value is one fetch ({@code
     * ESShaderCompiler#exposedVariable}); failing that the first clear at all; failing that, where it is.
     */
    public int clearIndex() {
        ESShaderGraph graph = graph();
        int count = components();
        if (graph == null || count == 0) {
            return primitiveDataIndex;
        }
        long taken = graph.customPrimitiveDataTaken(getName());
        if ((taken & floats(primitiveDataIndex, count)) == 0) {
            return primitiveDataIndex;
        }
        int clear = firstClear(taken, count);
        return clear < 0 ? primitiveDataIndex : clear;
    }

    /** The other variables read from custom primitive data that read a float this one does; empty while it reads none. */
    public List<String> overlapping() {
        ESShaderGraph graph = graph();
        return graph == null || graph.primitiveDataIndexOf(this) < 0
                ? List.of()
                : graph.customPrimitiveDataReaders(getName(), floats(primitiveDataIndex, components()));
    }

    /** The floats {@code from} to {@code from + count - 1} that there are, one bit each. */
    static long floats(int from, int count) {
        int to = Math.min(from + count, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        return from >= to ? 0L : ((1L << (to - from)) - 1L) << from;
    }

    /**
     * The first index from which {@code count} floats are clear of {@code taken} and lie in one texel; failing that the
     * first from which they are clear at all; -1 when none is.
     */
    static int firstClear(long taken, int count) {
        int straddling = -1;
        for (int from = 0; from + count <= MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS; from++) {
            if ((taken & floats(from, count)) != 0) {
                continue;
            }
            if (from / 4 == (from + count - 1) / 4) {
                return from;
            }
            if (straddling < 0) {
                straddling = from;
            }
        }
        return straddling;
    }

    /** How many floats its type is; 0 for one not read from there. */
    private int components() {
        GlslType type = GlslType.of(getDataTypeHandle());
        return type != null && readable(type) ? type.components() : 0;
    }

    @Nullable
    private ESShaderGraph graph() {
        return graphModel instanceof CustomGraphModelImpl model && model.getGraph() instanceof ESShaderGraph graph
                ? graph
                : null;
    }

    private void changed() {
        if (graphModel != null) {
            graphModel.getCurrentGraphChangeDescription().addChangedModel(this, ChangeHint.DATA);
        }
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        if (getScope() != VariableScope.EXPOSED || !readable(GlslType.of(getDataTypeHandle()))) {
            return;
        }
        ConfiguratorGroup group = new ConfiguratorGroup("es.shader_graph.custom_primitive_data", false);
        group.setTips("es.shader_graph.custom_primitive_data.tips");
        NumberConfigurator index = new NumberConfigurator(
                "es.shader_graph.custom_primitive_data.index",
                this::getPrimitiveDataIndex,
                value -> setPrimitiveDataIndex(value.intValue()),
                0,
                true);
        index.setRange(0, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS - 1).setWheel(1);
        index.setTips("es.shader_graph.custom_primitive_data.index.tips");
        BooleanConfigurator use = new BooleanConfigurator(
                "es.shader_graph.custom_primitive_data.use",
                this::isCustomPrimitiveData,
                this::useCustomPrimitiveData,
                false,
                true);
        use.setTips("es.shader_graph.custom_primitive_data.use.tips");
        // its words are the warning: they wrap rather than clip
        Configurator reads =
                DetailsRows.readOnlyWrappingRow("es.shader_graph.custom_primitive_data.reads", this::readsText);
        reads.setTips("es.shader_graph.custom_primitive_data.reads.tips");
        // the graph's inspector is narrow: long names give way rather than squeezing the box and the field out
        group.addConfigurators(ConfiguratorLayouts.shrinkLabel(use), ConfiguratorLayouts.shrinkLabel(index), reads);
        father.addConfigurators(group);
    }

    /** Which floats it reads, and what is wrong with them: another variable's too, or past the last. */
    private Component readsText() {
        if (readsFrom() < 0) {
            return Component.literal("-");
        }
        ESShaderGraph graph = graph();
        if (graph != null && graph.primitiveDataIndexOf(this) < 0) {
            return Component.translatable("es.shader_graph.custom_primitive_data.reads.renamed")
                    .withStyle(ChatFormatting.GOLD);
        }
        int count = components();
        int last = primitiveDataIndex + count - 1;
        MutableComponent text = count == 1
                ? Component.translatable("es.shader_graph.custom_primitive_data.reads.one", primitiveDataIndex)
                : Component.translatable("es.shader_graph.custom_primitive_data.reads.range", primitiveDataIndex, last);
        List<String> overlapping = overlapping();
        if (!overlapping.isEmpty()) {
            text.append(" ")
                    .append(Component.translatable(
                                    "es.shader_graph.custom_primitive_data.reads.overlap",
                                    String.join(", ", overlapping))
                            .withStyle(ChatFormatting.GOLD));
        }
        if (last >= MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS) {
            text.append(" ")
                    .append(Component.translatable("es.shader_graph.custom_primitive_data.reads.past")
                            .withStyle(ChatFormatting.GOLD));
        }
        return text;
    }
}
