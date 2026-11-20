package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCamera;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What of an object can be keyed: the numbers and colours of its components a script can set
 * ({@code @ScriptProperty}), which property and colour tracks write. Listed by display name, so an author picks
 * "Camera, Field Of View" and never types {@code camera} and {@code fieldOfView}.
 *
 * <p>A track keeps the component kind and the property's script name; the display names are only shown.
 */
final class SequenceProperties {

    private SequenceProperties() {}

    /**
     * @param component the component kind it is on, as the Add Component menu lists kinds
     * @param colour    keyed on a colour track; else a number or a switch, on a property track
     */
    record Keyable(String component, MemberProperty member, boolean colour) {

        /** The script name: what its track keeps. */
        String property() {
            return member.name();
        }

        Component name() {
            return MemberDocs.name(member);
        }

        /** Empty when the component documents nothing. */
        String says() {
            return MemberDocs.summary(MemberDocs.desc(member));
        }
    }

    private static final Map<String, List<Keyable>> BY_KIND = new ConcurrentHashMap<>();

    /** Empty for a kind nothing registered. */
    static List<Keyable> of(String kind) {
        return BY_KIND.computeIfAbsent(kind, SequenceProperties::find);
    }

    private static List<Keyable> find(String kind) {
        // a kind is registered by its factory: only an instance tells its class
        ESComponent sample = kind.isEmpty() ? null : ESComponents.create(kind);
        if (sample == null) {
            return List.of();
        }
        // Base classes first, so what is inherited lists before a class's own; each name once, from its base-most
        // writable declaration. (PropertyTrack.find resolves a name nearest class first: for a name a subclass
        // declares again the two could differ — no component does.)
        List<Class<?>> chain = new ArrayList<>();
        for (Class<?> each = sample.getClass(); each != null && each != Object.class; each = each.getSuperclass()) {
            chain.add(0, each);
        }
        List<Keyable> found = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        for (Class<?> each : chain) {
            for (MemberProperty member : ScriptMembers.of(each).properties()) {
                if (member.readOnly() || !names.add(member.name())) {
                    continue;
                }
                boolean colour = isColour(member);
                if (colour || PropertyTrack.canKey(member.type())) {
                    found.add(new Keyable(kind, member, colour));
                }
            }
        }
        return List.copyOf(found);
    }

    /** An int whose pin says it is a packed colour. */
    private static boolean isColour(MemberProperty member) {
        return (member.type() == int.class || member.type() == Integer.class)
                && TypeHandles.HDR_COLOR.equals(member.pin().handle());
    }

    /** Matches former names too; empty for one that cannot be keyed, or is not there. */
    static Optional<Keyable> find(String kind, String name) {
        for (Keyable each : of(kind)) {
            if (each.property().equals(name) || each.member().formerNames().contains(name)) {
                return Optional.of(each);
            }
        }
        return Optional.empty();
    }

    /** The raw id for an unregistered kind. */
    static Component componentName(String kind) {
        ESComponentType type = ESComponents.of(kind);
        return type.isRegistered() ? Component.translatable(type.displayName()) : Component.literal(kind);
    }

    /**
     * The component kinds of {@code slot}'s body that have something to key, in the body's order: a camera's or a
     * light's own, or its prefab's. For a role that names no prefab, every kind there is, since who fills it is not
     * known until it is played.
     */
    static List<String> componentsOf(@Nullable Slot slot) {
        ESObject body = slot == null ? null : bodyOf(slot);
        Set<String> kinds = new LinkedHashSet<>();
        if (body != null) {
            collect(body, kinds);
        } else {
            for (ESComponentType type : ESComponents.all()) {
                kinds.add(type.id());
            }
        }
        kinds.removeIf(kind -> of(kind).isEmpty());
        return List.copyOf(kinds);
    }

    private static void collect(ESObject object, Set<String> kinds) {
        for (ESComponent component : object.components()) {
            kinds.add(component.type());
        }
        for (ESObject child : object.childObjects()) {
            collect(child, kinds);
        }
    }

    /** As far as the editor can know it; null for a role that names no prefab. */
    @Nullable
    private static ESObject bodyOf(Slot slot) {
        return switch (slot.kind) {
            case CAMERA -> SequenceCamera.tree();
            case LIGHT -> SequenceCamera.light(slot.settings);
            default -> {
                ResourceLocation prefab = slot.prefab.isEmpty() ? null : ResourceLocation.tryParse(slot.prefab);
                yield prefab == null ? null : SpawnParameters.classTemplate(prefab, ESAssets.installed(true));
            }
        };
    }
}
