package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.ChangeHint;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;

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
        group.addConfigurators(
                new BooleanConfigurator(
                                "es.shader_graph.custom_primitive_data.use",
                                this::isCustomPrimitiveData,
                                this::setCustomPrimitiveData,
                                false,
                                true)
                        .setTips("es.shader_graph.custom_primitive_data.use.tips"),
                index);
        father.addConfigurators(group);
    }
}
