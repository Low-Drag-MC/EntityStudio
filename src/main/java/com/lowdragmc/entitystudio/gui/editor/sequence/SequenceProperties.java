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
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.entitystudio.runtime.sequence.track.PropertyTrack;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What of an object can be keyed: the numbers and colours of its components a script can set
 * ({@code @ScriptProperty}), which property and colour tracks write. Listed by display name, so an author picks
 * "Camera, Field Of View" and never types {@code camera} and {@code fieldOfView}.
 *
 * <p>A track keeps where the component is ({@link ComponentPath}) and the property's script name; the display names
 * are only shown.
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
     * A component as a menu and a track name it: its kind, which of the kind past the first, and the object it is on
     * past the root ({@code Light #2 (Body/Head)}).
     */
    static Component nameOf(ComponentPath path) {
        MutableComponent name = componentName(path.kind()).copy();
        if (path.index() > 0) {
            name.append(" #" + (path.index() + 1));
        }
        if (!path.object().isEmpty()) {
            name.append(" (" + path.object() + ")");
        }
        return name;
    }

    /** The same on {@code slot}'s body; a camera's or a light's shows the kind only, its inner layout being internal. */
    static Component nameOf(@Nullable Slot slot, ComponentPath path) {
        return slot != null && slot.kind.isBuiltIn() ? componentName(path.kind()) : nameOf(path);
    }

    /**
     * Each component of {@code slot}'s body that has something to key, in the body's order, each where it is: a
     * camera's or a light's own, or its prefab's (for a role, its preview stand-in's). None for a role with no stand-in:
     * who fills it, and so what it carries, is not known until it is played.
     */
    static List<ComponentPath> componentsOf(@Nullable Slot slot) {
        ESObject body = slot == null ? null : bodyOf(slot);
        List<ComponentPath> found = new ArrayList<>();
        if (body != null) {
            walk(body, "", (component, path) -> {
                if (!of(path.kind()).isEmpty()) {
                    found.add(path);
                }
            });
        }
        return found;
    }

    /**
     * {@code path} as {@link #componentsOf} names the component it finds on {@code slot}'s body: two paths to one
     * component (the first of a kind, and where that is) are then one. Itself when it finds none there.
     */
    static ComponentPath canonical(@Nullable Slot slot, ComponentPath path) {
        ESObject body = slot == null ? null : bodyOf(slot);
        ESComponent found = body == null ? null : path.in(body);
        if (found == null) {
            return path;
        }
        ComponentPath[] named = {path};
        walk(body, "", (component, at) -> {
            if (component == found) {
                named[0] = at;
            }
        });
        return named[0];
    }

    /**
     * Each component under {@code object}, with where it is.
     *
     * @param path the object's names below the root, empty for the root ({@link ComponentPath#object()})
     */
    private static void walk(ESObject object, String path, BiConsumer<ESComponent, ComponentPath> each) {
        Map<String, Integer> seen = new HashMap<>();
        for (ESComponent component : object.components()) {
            String kind = component.type();
            each.accept(component, new ComponentPath(path, kind, seen.merge(kind, 1, Integer::sum) - 1));
        }
        for (ESObject child : object.childObjects()) {
            walk(child, path.isEmpty() ? child.name() : path + "/" + child.name(), each);
        }
    }

    /** As far as the editor can know it; null for a role with no stand-in. */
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
