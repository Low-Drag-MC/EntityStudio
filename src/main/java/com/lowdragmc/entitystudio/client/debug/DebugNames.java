package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.AttachStatus;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What the debugger calls things: a body by its prefab or its name, a component by its type's name, an object by
 * where it sits, a mount by its id and prefab. One place, so the Hierarchy, the tab titles and {@code F3 + E} name a
 * thing the same way.
 */
public final class DebugNames {

    /** Between the steps of a path. */
    public static final String STEP = " › ";

    private DebugNames() {}

    /** A debugger line's words, in the player's language. */
    public static String say(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    /** What the language calls something by {@code key}, or {@code otherwise} when it has no name for it. */
    public static String nameOr(String key, String otherwise) {
        Language language = Language.getInstance();
        return language.has(key) ? language.getOrDefault(key) : otherwise;
    }

    /** A movement mode by its name, or its id for one the language does not name. */
    public static String mode(String id) {
        return id.isEmpty() ? id : nameOr(MovementModes.labelKey(id), id);
    }

    /**
     * A body: one the studio spawned by the prefab it is, named as the editor names that prefab (the entity type would
     * call every one of them the same thing; Unreal's debug object picker names the Actor too). Anything else by its
     * own name, and a custom name wins over both, as it does everywhere else in the game.
     */
    public static String entity(Entity entity) {
        if (!entity.hasCustomName() && entity instanceof StudioBodied body) {
            ResourceLocation prefab = body.prefabRef();
            if (prefab != null) {
                return PrefabLoader.displayName(prefab);
            }
        }
        return entity.getName().getString();
    }

    /** A component as the Add Component menu calls its type. */
    public static String component(ESComponent component) {
        return ESComponents.of(component.type()).label().getString();
    }

    /** {@code body › Root › Arm} — which mount and which object, from the mount down. */
    public static String path(ESComponent component) {
        ESObject owner = component.owner();
        return owner == null ? "" : path(owner);
    }

    public static String path(ESObject owner) {
        List<String> steps = new ArrayList<>();
        for (ESObject at = owner; at != null; at = at.parent()) {
            steps.add(object(at));
        }
        String mount = owner.mountId();
        if (!mount.isEmpty()) {
            steps.add(mount);
        }
        Collections.reverse(steps);
        return String.join(STEP, steps);
    }

    /** A component and where it is: {@code Character Movement — body › Root}. */
    public static String componentWithPath(ESComponent component) {
        String path = path(component);
        return path.isEmpty() ? component(component) : component(component) + " — " + path;
    }

    /** An object by its name, and the prefab it was nested from when it is the root of one. */
    public static String object(ESObject object) {
        String name = object.name().isEmpty() ? "(unnamed)" : object.name();
        ResourceLocation nested = nestedPrefab(object);
        return nested == null ? name : name + " ⟨" + PrefabLoader.displayName(nested) + "⟩";
    }

    /**
     * Where an object attached to another mount hangs ({@link ESObject#attachTarget}): {@code  → body / grip_r}, and
     * in yellow what went wrong when it is not on it. Empty for one that follows its own parent.
     */
    public static Component attachment(ESObject object) {
        if (object.attachedMount().isEmpty()) {
            return Component.empty();
        }
        AttachStatus status = object.attachStatus();
        String target = object.attachedObjectName().isEmpty() ? "" : " / " + object.attachedObjectName();
        MutableComponent line =
                Component.literal("  → " + object.attachedMount() + target).withStyle(ChatFormatting.GRAY);
        if (status != AttachStatus.ATTACHED) {
            line.append(Component.literal("  "))
                    .append(Component.translatable(
                                    "es.debugger.attach." + status.name().toLowerCase(Locale.ROOT))
                            .withStyle(ChatFormatting.YELLOW));
        }
        return line;
    }

    /**
     * A mount: its id, and the prefab on it — named as {@link #entity} and {@link #object} name one, the
     * editor's way ({@link PrefabLoader#displayName}), so one prefab is not spelled three ways in one tree.
     */
    public static String mount(String mountId, @Nullable PrefabInstance tree) {
        ResourceLocation prefab = tree == null ? null : tree.prefabRef();
        return prefab == null ? mountId : mountId + " · " + PrefabLoader.displayName(prefab);
    }

    /**
     * The prefab {@code object} is the root of a nested copy of, or null. Never throws: it is a label.
     *
     * <p>Kept per object: the answer is a library lookup and a search of the template, and a path is written every
     * frame {@code F3 + E} draws and every tick a tab shows. An object's answer cannot change while it lives (a rebuilt
     * mount is new objects); held weakly, so a dropped tree goes.
     *
     * <p>Only the outermost nested copy is named: a prefab nested inside a nested prefab is marked on the template by
     * a step of its outer occurrence's link ({@code PrefabLink.inner}), which this does not unpick.
     */
    @Nullable
    public static ResourceLocation nestedPrefab(ESObject object) {
        return NESTED.computeIfAbsent(object, DebugNames::lookUpNested).orElse(null);
    }

    private static final Map<ESObject, Optional<ResourceLocation>> NESTED = new WeakHashMap<>();

    private static Optional<ResourceLocation> lookUpNested(ESObject object) {
        try {
            return Optional.ofNullable(PrefabUtility.nestedPrefabOf(object));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
