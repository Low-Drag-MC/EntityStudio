package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * What a mounted prefab is allowed to do to the entity carrying it. Independent bits, each an opt-in departure from
 * the quiet case, so {@code 0} means "draw the prefab on top of the entity and touch nothing".
 *
 * <table>
 *   <caption>The bits</caption>
 *   <tr><th></th><th>bit</th><th>subject</th></tr>
 *   <tr><td>behaviour</td><td>{@link #CONTROL}</td><td>may this prefab write to the host</td></tr>
 *   <tr><td>behaviour</td><td>{@link #SUPPRESS_HOST_AI}</td><td>the host mob's own vanilla AI</td></tr>
 *   <tr><td>rendering</td><td>{@link #HIDE_HOST_RENDER}</td><td>the host's own model</td></tr>
 *   <tr><td>rendering</td><td>{@link #HIDE_SELF_RENDER}</td><td>this mount's own tree</td></tr>
 *   <tr><td>size</td><td>{@link #FIT_HOST}</td><td>scale this tree to the host's height</td></tr>
 *   <tr><td>the other mounts</td><td>{@link #FALLBACK}</td><td>this one makes way for them</td></tr>
 * </table>
 *
 * <p>Bits, not an ordered enum: this was {@code ADDITIVE < MODIFY < REPLACE_RENDER}, but behaviour and rendering are
 * orthogonal. The ladder could not express {@link #SKIN} (our rig on a vanilla mob whose own AI keeps walking it, the
 * most ordinary reason for a custom model): {@code REPLACE_RENDER} also took the movement over, so a character prefab
 * on a zombie cancelled vanilla's {@code travel} and drove the body with a mover nothing fed — a zombie standing still,
 * nothing logged.
 *
 * <p>{@link #CONTROL} is about writing, not running. A mover on a mount without it still ticks, fills its velocity,
 * angles and mode from the host ({@code SimulatedBackend.observe}) and answers every query; it just does not push the
 * body. That is how wings on a pig blend on the pig's real speed, so never skip such a mount's tick as an optimisation:
 * every observing graph would read zero and blend an idle over a running body, silently.
 *
 * <p>One write bit is enough while movement is the only thing that writes to a host; a prefab that can also change a
 * hitbox or an attribute gets a new bit beside it.
 */
public final class ESMountFlags {

    /** Draw the prefab, show the host, touch nothing. What a mount is unless somebody says more. */
    public static final int NONE = 0;

    /**
     * This prefab's components may write to the host entity: today, move it. Also what makes this mount's mover the one
     * {@code ESEntityRuntime.drivingMover} answers with, and so what {@code DrivenEntities} uses to decide whether
     * vanilla movement is suppressed: of two prefabs that both carry a mover, it says which describes the entity.
     */
    public static final int CONTROL = 1;

    /**
     * Suppress the host entity's own rendering, its vanilla model. Takes the whole layer stack with it (armour, held
     * items, the red damage flash), which is why it is asked for rather than implied by carrying a mesh; only the name
     * tag is drawn again, by {@code ESMountRenderer} in third person. Any mount
     * asking for it hides the host: one prefab wanting to be the body is not overruled by another that only hangs off
     * it.
     */
    public static final int HIDE_HOST_RENDER = 1 << 1;

    /**
     * Do not draw this mount's own tree. It still exists, ticks and controls if it may. A prefab with no renderer does
     * the same permanently; this is the switch, free to flip where unmounting throws the animation state away.
     *
     * <p>Pose evaluation is skipped for something nothing has drawn recently ({@code ESMountRenderer.drawMounts}, doc 16
     * §3.2), so a hidden tree's playheads do not advance, as for an entity off screen. Its components still tick.
     */
    public static final int HIDE_SELF_RENDER = 1 << 2;

    /**
     * Scale this prefab so it is as tall as the host. Off by default: a prefab renders at the size its root transform
     * says, the same in the editor (which has no host) and the game, and a fox and a dragon on one entity keep their
     * sizes. This is the opt-in for one rig standing in for whatever body it is put on ({@link #SKIN}), where the host
     * is not known when the prefab is authored. (Every mounted tree used to be scaled this way, invisibly.)
     *
     * <p>Divides by {@link com.lowdragmc.entitystudio.runtime.prefab.ESObject#unitHeight()}, the size recorded when the
     * model was imported; a prefab that never recorded one is left alone. Fitted or not, a mount on a living entity
     * grows and shrinks with the entity's scale ({@code generic.scale}), as vanilla's model does.
     */
    public static final int FIT_HOST = 1 << 3;

    /**
     * Suppress the host mob's own vanilla AI ({@code Mob.serverAiStep}: goals, targets, navigation, brain and
     * move/look/jump controls). Any mount asking for it suppresses the host's AI, just as any mount asking for
     * {@link #HIDE_HOST_RENDER} hides the host's model. Does not touch vanilla's {@code NoAI} NBT flag, so unmounting
     * restores the mob's AI cleanly; has no effect on non-{@code Mob} entities.
     */
    public static final int SUPPRESS_HOST_AI = 1 << 4;

    /**
     * Give way to the other mounts. What a whole kind of entity is given ({@link DefaultMounts}) always has it.
     *
     * <ul>
     *   <li>One hung on the entity: where the entity uses one component of a kind (an ability system, an animation
     *       blueprint) and another mount has one too, that one is used.
     *   <li>One worn as the entity itself ({@link #CONTROL}, {@link #HIDE_HOST_RENDER}): it goes as a whole, neither
     *       driving nor drawn, once another is worn so ({@link ESMounts#isReplaced}) — a zombie given a character of
     *       its own is that character. Not for what is only hung on it: a sword's blueprint is no body's.
     * </ul>
     */
    public static final int FALLBACK = 1 << 5;

    /** First bit a third party may claim. Everything below is reserved. */
    public static final int CUSTOM_0 = 1 << 8;

    private ESMountFlags() {}

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    public static int with(int flags, int flag, boolean on) {
        return on ? flags | flag : flags & ~flag;
    }

    // ---- the named combinations, for humans ----

    /** A pair of wings on a pig: drawn on top, nothing about the host changes. */
    public static final int ADDITIVE = NONE;
    /** Drives the body, and both models are drawn. */
    public static final int CONTROL_ONLY = CONTROL;
    /** The prefab is the entity: it draws it, moves it, and replaces its AI. */
    public static final int REPLACE = CONTROL | HIDE_HOST_RENDER | SUPPRESS_HOST_AI;
    /** Skin: draw the entity with our rig; leave its behaviour alone. */
    public static final int SKIN = HIDE_HOST_RENDER;
    /** Logic: drive the body from a prefab that is never drawn; the host keeps its own look. */
    public static final int LOGIC = CONTROL | HIDE_SELF_RENDER;

    /**
     * How a prefab is worn when it is put on without saying how — {@code /es mount} with no flags, Play as Player left
     * on Auto: as its root says (Worn As), else Replace for one the player steers (it has a Player Input; worn as
     * Additive, nothing would feed the body it draws over), else Additive, over a body vanilla moves.
     */
    public static int unasked(@Nullable ESObject root) {
        if (root != null && root.wornAs() != ESObject.WORN_AS_AUTO) {
            return root.wornAs();
        }
        return root != null && root.getComponentInChildren(PlayerInputComponent.class) != null ? REPLACE : ADDITIVE;
    }

    private record Named(String name, int flags) {}

    /**
     * The names {@code /es mount} accepts and {@code /es status} prints. Presets are tried first, so {@code replace}
     * reads back as {@code replace} rather than {@code control+hide_host_render}; single bits joined with {@code +}
     * express any combination nobody named.
     */
    private static final List<Named> PRESETS = List.of(
            new Named("replace", REPLACE),
            new Named("logic", LOGIC),
            new Named("skin", SKIN),
            new Named("control", CONTROL_ONLY),
            new Named("additive", ADDITIVE));

    private static final List<Named> BITS = List.of(
            new Named("control", CONTROL),
            new Named("hide_host_render", HIDE_HOST_RENDER),
            new Named("hide_self_render", HIDE_SELF_RENDER),
            new Named("fit_host", FIT_HOST),
            new Named("suppress_host_ai", SUPPRESS_HOST_AI),
            new Named("fallback", FALLBACK));

    /** Every name {@code /es mount} suggests, presets first. */
    public static List<String> names() {
        List<String> out = new ArrayList<>();
        PRESETS.forEach(preset -> out.add(preset.name()));
        BITS.forEach(bit -> {
            if (!out.contains(bit.name())) {
                out.add(bit.name());
            }
        });
        return out;
    }

    /**
     * Parses {@code "replace"}, {@code "control+hide_self_render"}, or {@code ""}.
     *
     * @return {@code -1} when any part is unrecognised, never a fallback: on this human path a typo answering "mounted
     *         (additive)" makes the author conclude the flag is broken. The disk path tolerates more
     *         ({@link #fromNames})
     */
    public static int parse(String text) {
        if (text == null || text.isBlank()) {
            return NONE;
        }
        int flags = NONE;
        for (String part : text.toLowerCase(Locale.ROOT).split("\\+")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            Integer one = lookup(token);
            if (one == null) {
                return -1;
            }
            flags |= one;
        }
        return flags;
    }

    private static Integer lookup(String token) {
        for (Named preset : PRESETS) {
            if (preset.name().equals(token)) {
                return preset.flags();
            }
        }
        for (Named bit : BITS) {
            if (bit.name().equals(token)) {
                return bit.flags();
            }
        }
        return null;
    }

    /** The shortest name for a flag set: a preset when one matches exactly, else {@code a+b}. */
    public static String describe(int flags) {
        for (Named preset : PRESETS) {
            if (preset.flags() == flags) {
                return preset.name();
            }
        }
        StringBuilder out = new StringBuilder();
        int remaining = flags;
        for (Named bit : BITS) {
            if (has(flags, bit.flags())) {
                out.append(out.isEmpty() ? "" : "+").append(bit.name());
                remaining &= ~bit.flags();
            }
        }
        if (remaining != 0) {
            // a bit this build does not know: printed rather than dropped, or the mount behaves unlike its description
            out.append(out.isEmpty() ? "" : "+").append("0x").append(Integer.toHexString(remaining));
        }
        return out.toString();
    }

    /**
     * The names of the bits set, for the persisted form. Bits, never presets: a file saying {@code ["replace"]} would
     * silently change meaning if {@code REPLACE} ever gained a bit.
     */
    public static List<String> toNames(int flags) {
        List<String> out = new ArrayList<>();
        for (Named bit : BITS) {
            if (has(flags, bit.flags())) {
                out.add(bit.name());
            }
        }
        return out;
    }

    /**
     * The persisted form read back; unknown names are skipped and the rest kept. Opposite of {@link #parse} on purpose:
     * on disk a name from a newer version is a fact about the file, not a person's mistake, and refusing the whole mount
     * over one bit would lose the prefab too.
     */
    public static int fromNames(List<String> names) {
        int flags = NONE;
        for (String name : names) {
            for (Named bit : BITS) {
                if (bit.name().equals(name)) {
                    flags |= bit.flags();
                }
            }
        }
        return flags;
    }
}
