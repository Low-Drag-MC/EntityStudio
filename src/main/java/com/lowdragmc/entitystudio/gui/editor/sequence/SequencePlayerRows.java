package com.lowdragmc.entitystudio.gui.editor.sequence;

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
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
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
        Label away = new Label();
        away.setText(Component.translatable("es.sequence_player.not_in_a_scene"));
        away.textStyle(style -> style.textWrap(TextWrap.WRAP).textColor(ColorPattern.LIGHT_GRAY.color));
        away.layout(l -> l.widthPercent(100));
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
                        "es.sequence.slot.scene_object.none",
                        player,
                        entity -> !(entity instanceof SceneAnchor),
                        () -> player.roleObject(name),
                        object -> player.setRoleObject(name, object));
                row.setId("es_sequence_player_role_" + name);
                roles.addConfigurator(row);
            }
        };
        fill.run();
        father.addConfigurator(roles);

        Configurator origin = objects(
                "es.sequence_player.origin",
                "es.sequence_player.origin.self",
                player,
                entity -> true,
                player::originObject,
                player::setOriginObject);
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

    /** A pick by the object's id as text; the empty string for none, listed first. */
    private static SearchComponentConfigurator<String> objects(
            String name,
            String noneKey,
            SequencePlayerComponent player,
            Predicate<Entity> listed,
            Supplier<@Nullable UUID> getter,
            Consumer<@Nullable UUID> setter) {
        return new SearchComponentConfigurator<>(
                name,
                () -> {
                    UUID now = getter.get();
                    return now == null ? "" : now.toString();
                },
                picked -> {
                    UUID object = parse(picked);
                    if (!Objects.equals(object, getter.get())) {
                        setter.accept(object);
                    }
                },
                "",
                true,
                (word, found) -> {
                    String search = word.toLowerCase(Locale.ROOT);
                    if (I18n.get(noneKey).toLowerCase(Locale.ROOT).contains(search)) {
                        found.accept("");
                    }
                    for (Entity entity : objectsOf(player, listed)) {
                        if (labelOf(entity).toLowerCase(Locale.ROOT).contains(search)) {
                            found.accept(entity.getUUID().toString());
                        }
                    }
                },
                id -> text(player, id, noneKey),
                UIElementProvider.text(id -> Component.literal(text(player, id, noneKey))));
    }

    private static String text(SequencePlayerComponent player, @Nullable String id, String noneKey) {
        UUID object = parse(id);
        if (object == null) {
            return I18n.get(noneKey);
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
