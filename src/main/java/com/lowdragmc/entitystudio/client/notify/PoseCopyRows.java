package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The rows, and the file key, of {@link PlaysPhotonFx#poseCopies}: which of an effect's model emitters take the body's
 * pose as it starts. Shared by Play Effect and the Timed Photon FX window.
 *
 * <p>Each row picks among the FX's emitters that draw models, so no name is typed and none can name an emitter the
 * copy would not reach.
 */
final class PoseCopyRows {

    /** The file key; absent for none, so a notify that copies nothing is saved as it was before the setting. */
    static final String KEY = "poseCopies";

    private PoseCopyRows() {}

    /**
     * @param fx    the FX whose emitters the pickers offer
     * @param names the current list, read again every tick: an undo replaces it from outside
     * @param set   takes the list whenever a row is added, removed, moved or repointed
     */
    static ArrayConfiguratorGroup<String> build(
            Supplier<String> fx, Supplier<List<String>> names, Consumer<List<String>> set) {
        ArrayConfiguratorGroup<String> rows = new ArrayConfiguratorGroup<>(
                "es.notify.pose_copies", false, names, (get, change) -> row(fx, get, change), true);
        rows.setTips(Component.translatable("es.notify.pose_copies.tips"));
        rows.setAddDefault(() -> "");
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> set.accept(List.copyOf(list)));
        rows.addButton.setId("es_notify_pose_copy_add");
        return rows;
    }

    private static Configurator row(Supplier<String> fx, Supplier<String> get, Consumer<String> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        FxPickers.addModelEmitterPicker(row, "es.notify.pose_copy_emitter", fx, get, set);
        return row;
    }

    static void save(CompoundTag tag, List<String> names) {
        if (names.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (String name : names) {
            list.add(StringTag.valueOf(name));
        }
        tag.put(KEY, list);
    }

    static List<String> load(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(KEY, Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag list = tag.getList(KEY, Tag.TAG_STRING);
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = list.getString(i);
        }
        return List.of(names);
    }

    /**
     * Copies the body's pose into each named emitter of a just-started FX; see {@link PlaysPhotonFx#poseCopies}.
     *
     * @param posedAt the bones of another moment, or null for as they stand; asked only for a notify that copies the
     *                pose, since a source that samples one costs a pose evaluation
     */
    static void copyInto(
            PhotonFxInstance instance, PlaysPhotonFx notify, @Nullable ESObject body, Supplier<BoneLocator> posedAt) {
        if (body == null || notify.poseCopies().isEmpty()) {
            return;
        }
        instance.copyPose(notify.poseCopies(), body, posedAt.get());
    }
}
