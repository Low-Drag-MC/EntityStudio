package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerComponent;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A sequence player's Inspector rows besides its own fields (doc 69 §31): which object of the scene plays each of
 * its sequence's roles, and the object it is laid out from. Objects are picked from the scene being edited, its edit
 * level being where the body is; anywhere else (a prefab's own editor) there are no objects to pick from, and the rows
 * say so.
 */
public final class SequencePlayerRows {

    private SequencePlayerRows() {}

    public static void build(SequencePlayerComponent player, ConfiguratorGroup father) {
        // its height its lines', not one: wrapped, a sentence otherwise runs over the rows under it
        Label away = StateTreeWidgets.wrap(new Label());
        away.setText(Component.translatable("es.sequence_player.not_in_a_scene"));
        away.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        Configurator awayRow = new Configurator().addInlineChild(away);
        awayRow.setId("es_sequence_player_not_in_a_scene");
        father.addConfigurator(awayRow);

        ConfiguratorGroup roles = new ConfiguratorGroup("es.sequence_player.roles", false);
        roles.setId("es_sequence_player_roles");
        roles.setTips(Component.translatable("es.sequence_player.roles.tips"));
        // made again whenever the sequence, or its roles, are another: one row for each role
        String[] madeFor = {null};
        Runnable fill = () -> {
            List<String> names = roleNames(player.sequenceRef());
            String now = player.sequenceRef() + '|' + names;
            if (now.equals(madeFor[0])) {
                return;
            }
            madeFor[0] = now;
            roles.removeAllConfigurators();
            for (String name : names) {
                Configurator row = objects(
                        name,
                        List.of(new Fixed("", "es.sequence.slot.scene_object.none")),
                        player,
                        entity -> !(entity instanceof SceneAnchor),
                        () -> idText(player.roleObject(name)),
                        picked -> player.setRoleObject(name, parse(picked)));
                row.setId("es_sequence_player_role_" + name);
                roles.addConfigurator(row);
            }
        };
        fill.run();
        father.addConfigurator(roles);

        // the scene's origin first: what the sequence's editor lays it out at in the scene, by default
        Configurator origin = objects(
                "es.sequence_player.origin",
                List.of(
                        new Fixed("", "es.sequence_player.origin.scene"),
                        new Fixed(SequencePlayerComponent.SELF, "es.sequence_player.origin.self")),
                player,
                entity -> true,
                () -> player.originSelf() ? SequencePlayerComponent.SELF : idText(player.originObject()),
                picked -> {
                    if (SequencePlayerComponent.SELF.equals(picked)) {
                        player.setOriginSelf();
                    } else {
                        player.setOriginObject(parse(picked));
                    }
                });
        origin.setId("es_sequence_player_origin");
        origin.setTips(Component.translatable("es.sequence_player.origin.tips"));
        father.addConfigurator(origin);

        // on the group, which ticks while its rows do not all: a collapsed group's rows are not drawn
        father.addEventListener(UIEvents.TICK, e -> {
            fill.run();
            awayRow.setDisplay(!inScene(player));
        });
        awayRow.setDisplay(!inScene(player));
    }

    /** The roles of the sequence {@code ref} names, as its file has them; none for no sequence. */
    private static List<String> roleNames(String ref) {
        Sequence sequence = Sequences.find(ref, true);
        List<String> names = new ArrayList<>();
        if (sequence != null) {
            for (SequenceBinding binding : sequence.bindings()) {
                if (binding.kind() == SequenceBinding.Kind.ROLE && !binding.disabled()) {
                    names.add(binding.name());
                }
            }
        }
        return names;
    }

    /** The body is in a scene being edited: its objects are this client's level's. */
    private static boolean inScene(SequencePlayerComponent player) {
        Entity host = player.hostEntity();
        return host != null && host.level().isClientSide() && SceneEditState.editing();
    }

    private static List<Entity> objectsOf(SequencePlayerComponent player, Predicate<Entity> listed) {
        List<Entity> found = new ArrayList<>();
        if (inScene(player) && player.hostEntity().level() instanceof ClientLevel level) {
            for (Entity entity : level.entitiesForRendering()) {
                if (!(entity instanceof Player) && listed.test(entity)) {
                    found.add(entity);
                }
            }
        }
        return found;
    }

    @Nullable
    private static Entity objectOf(SequencePlayerComponent player, @Nullable UUID id) {
        if (id != null && inScene(player) && player.hostEntity().level() instanceof ClientLevel level) {
            for (Entity entity : level.entitiesForRendering()) {
                if (entity.getUUID().equals(id)) {
                    return entity;
                }
            }
        }
        return null;
    }

    /** A choice that is no object of the scene: its value, and its name's key. Listed first, in order. */
    private record Fixed(String value, String key) {}

    private static String idText(@Nullable UUID id) {
        return id == null ? "" : id.toString();
    }

    /** A pick of an object of the scene by its id as text, after the fixed choices. */
    private static SearchComponentConfigurator<String> objects(
            String name,
            List<Fixed> fixed,
            SequencePlayerComponent player,
            Predicate<Entity> listed,
            Supplier<String> getter,
            Consumer<String> setter) {
        return new SearchComponentConfigurator<>(
                name,
                getter,
                picked -> {
                    String now = picked == null ? "" : picked;
                    if (!Objects.equals(now, getter.get())) {
                        setter.accept(now);
                    }
                },
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    for (Fixed choice : fixed) {
                        if (I18n.get(choice.key()).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(choice.value());
                        }
                    }
                    for (Entity entity : objectsOf(player, listed)) {
                        if (labelOf(entity).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(entity.getUUID().toString());
                        }
                    }
                },
                id -> text(player, id, fixed),
                UIElementProvider.text(id -> Component.literal(text(player, id, fixed))));
    }

    private static String text(SequencePlayerComponent player, @Nullable String id, List<Fixed> fixed) {
        String value = id == null ? "" : id;
        for (Fixed choice : fixed) {
            if (choice.value().equals(value)) {
                return I18n.get(choice.key());
            }
        }
        UUID object = parse(value);
        if (object == null) {
            return I18n.get(
                    fixed.isEmpty()
                            ? "es.sequence.scene_object.missing"
                            : fixed.getFirst().key());
        }
        Entity entity = objectOf(player, object);
        if (entity != null) {
            return labelOf(entity);
        }
        return inScene(player) ? I18n.get("es.sequence.scene_object.missing") : I18n.get("es.sequence_player.set");
    }

    /** What the scene's outline calls it, with where it stands: two of a kind are told apart by it. */
    static String labelOf(Entity entity) {
        Component custom = entity.getCustomName();
        String name;
        if (custom != null) {
            name = custom.getString();
        } else {
            ResourceLocation prefab = entity instanceof StudioBodied body ? body.prefabRef() : null;
            name = prefab != null
                    ? PrefabLoader.displayName(prefab)
                    : entity.getType().getDescription().getString();
        }
        BlockPos at = entity.blockPosition();
        return name + "  (" + at.getX() + ", " + at.getY() + ", " + at.getZ() + ")";
    }

    @Nullable
    private static UUID parse(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
