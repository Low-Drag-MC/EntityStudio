package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.network.chat.Component;

/**
 * A script variable, <b>plus whether whatever spawns the script's prefab may set it</b> — Unreal's
 * {@code Expose on Spawn}, ticked in the variable's details (doc 41 §17.10.9).
 *
 * <p>As in Unreal it takes both ticks: the variable exposed (Unreal's {@code Instance Editable}) and this one.
 * Exposed alone, it is a row on the component in the Details panel; with this as well, it is also a pin on
 * every node that spawns the prefab ({@code SpawnParameters}).
 */
public class EsScriptVariableDeclarationModel extends VariableDeclarationModel {

    @Persisted
    private boolean exposeOnSpawn;

    /** Answers for a plain declaration too — false — as one arrives from a document saved before this class. */
    public static boolean isExposedOnSpawn(VariableDeclarationModelBase declaration) {
        return declaration instanceof EsScriptVariableDeclarationModel script && script.exposeOnSpawn
                && declaration.getScope() == VariableScope.EXPOSED;
    }

    /** @return false when the declaration cannot carry the tick at all */
    public static boolean setExposeOnSpawn(VariableDeclarationModelBase declaration, boolean exposeOnSpawn) {
        if (!(declaration instanceof EsScriptVariableDeclarationModel script)) {
            return false;
        }
        script.exposeOnSpawn = exposeOnSpawn;
        script.onValueChanged();
        return true;
    }

    @Override
    public void buildDeclarationConfigurator(ConfiguratorGroup group) {
        group.addConfigurator(new BooleanConfigurator("es.script.variable.expose_on_spawn",
                () -> exposeOnSpawn, value -> setExposeOnSpawn(this, value), false, false)
                .setTips(Component.translatable("es.script.variable.expose_on_spawn.tips")));
    }
}
