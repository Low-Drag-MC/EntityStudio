package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.nodes.SyncRole;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ChoiceOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.FittedRows;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * The two options every player that can join a sync group carries (design doc 06 §7): which group,
 * and whether it may set the group's rate. Shared so a Sequence Player and a Blend Space cannot
 * drift apart on option ids — the compiler reads both by the same names.
 *
 * <p>Both are Details rows, like every other anim node setting (doc 39 §8).
 */
public final class SyncOptions {

    private static final List<String> ROLES = List.of(SyncRole.CAN_BE_LEADER.name(), SyncRole.ALWAYS_FOLLOWER.name());

    private SyncOptions() {}

    public static void define(IOptionDefinitionContext context) {
        // blank = not in a group; players naming the same group share one normalized phase
        context.addOption("syncGroup", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.sync_group"))
                .withDefaultValue("")
                .withConfigurable(FittedRows.STANDARD)
                .showInInspectorOnly()
                .build();
        context.addOption("syncRole", TypeHandles.STRING)
                .withDisplayName(Component.translatable("es.node.option.sync_role"))
                .withDefaultValue(SyncRole.CAN_BE_LEADER.name())
                .withConfigurable((value, type) -> ChoiceOptions.build(value, () -> ROLES, SyncOptions::roleLabel))
                .showInInspectorOnly()
                .build();
    }

    /**
     * A role's dropdown label — asked of whatever the option holds too, which the selector draws as its current value,
     * so it reads it the way the compiler does ({@link SyncRole#parse}: any case, blank or unknown as the default).
     */
    private static String roleLabel(String role) {
        return EnumAccessor.getEnumDisplayKey(SyncRole.parse(role));
    }
}
