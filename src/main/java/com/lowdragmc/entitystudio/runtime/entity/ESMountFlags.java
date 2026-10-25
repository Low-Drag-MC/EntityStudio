package com.lowdragmc.entitystudio.runtime.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>What a mounted prefab is allowed to do to the entity carrying it.</b>
 *
 * <p>Two independent questions, three bits, and every one of them is an opt-in <i>departure</i> from
 * the quiet case — so {@code 0} means "draw the prefab on top of the entity and touch nothing",
 * which is what an attachment should be if nobody said otherwise.
 *
 * <table>
 *   <caption>The axes</caption>
 *   <tr><th></th><th>bit</th><th>subject</th></tr>
 *   <tr><td>behaviour</td><td>{@link #CONTROL}</td><td>may this prefab <b>write to</b> the host</td></tr>
 *   <tr><td>rendering</td><td>{@link #HIDE_HOST_RENDER}</td><td>the <b>host's own</b> model</td></tr>
 *   <tr><td>rendering</td><td>{@link #HIDE_SELF_RENDER}</td><td>this <b>mount's own</b> tree</td></tr>
 * </table>
 *
 * <h2>Why this replaced an enum</h2>
 *
 * <p>It was {@code ADDITIVE < MODIFY < REPLACE_RENDER}, an ordered ladder — and the two questions
 * are not ordered, they are orthogonal. The ladder could not express <b>{@code skin}</b>: draw a
 * vanilla mob with our rig and let its own AI keep walking it, which is the single most ordinary
 * thing anyone wants a custom model for. Worse, it could not express it <i>silently</i>: asking for
 * {@code REPLACE_RENDER} also took the movement over, so a character prefab mounted on a zombie
 * cancelled vanilla's {@code travel} and then drove the body with a mover nothing was feeding —
 * a zombie standing perfectly still, with nothing logged.
 *
 * <p>A ladder also gave the two axes one name each and hid the other half: {@code MODIFY} never says
 * what it modifies, and {@code REPLACE_RENDER} names only its rendering half.
 *
 * <h2>⚠️ {@link #CONTROL} is about writing, not about running</h2>
 *
 * <p><b>Clearing it does not switch anything off.</b> A movement component on a mount without
 * {@code CONTROL} still ticks, still fills in its velocity, its angles and its mode from the host,
 * and still answers every query — it simply does not <i>push the body</i>. That is the whole reason
 * a pair of wings on a pig can run an Animation Blueprint that blends on the pig's real speed
 * (see {@code SimulatedBackend.observe}, which fills the state from the host and moves nothing).
 *
 * <p>So do not "optimise" a mount without {@code CONTROL} by skipping its tick. Every observing
 * graph in the world would read zero, blend an idle over a running body, and report nothing.
 *
 * <p>One bit is enough today because movement is the only thing that writes to a host. When a prefab
 * can also change a hitbox or an attribute, that is a <i>new bit</i> next to this one rather than a
 * different shape — which is the advantage this has over an enum and the reason not to pre-split it.
 */
public final class ESMountFlags {

    /** Draw the prefab, show the host, touch nothing. What a mount is unless somebody says more. */
    public static final int NONE = 0;

    /**
     * This prefab's components may <b>write to</b> the host entity: today, move it.
     *
     * <p>Also what makes this mount's mover the one {@code ESEntityRuntime.drivingMover} answers
     * with, and therefore what {@code DrivenEntities} uses to decide whether vanilla movement is
     * suppressed. Two prefabs on one entity can both carry a mover; this says which of them is
     * describing the entity rather than describing itself.
     */
    public static final int CONTROL = 1;

    /**
     * Suppress the <b>host entity's own</b> rendering — its vanilla model.
     *
     * <p>Takes the entity's whole layer stack with it: name tag, armour, held items, the red damage
     * flash. That is why it is asked for rather than implied by carrying a mesh.
     *
     * <p>Any mount asking for it hides the host — the effect belongs to the entity, and one prefab
     * wanting to be the body is not overruled by another that only wants to hang off it.
     */
    public static final int HIDE_HOST_RENDER = 1 << 1;

    /**
     * Do not draw <b>this mount's own</b> tree.
     *
     * <p>The prefab still exists, still ticks and still controls if it may — it is simply not drawn.
     * Authoring a prefab with no renderer achieves the same thing permanently; this is the switch,
     * and the difference matters because flipping it costs nothing while unmounting throws the
     * animation state away.
     *
     * <p>⚠️ Pose evaluation is skipped for something nothing has drawn recently (declared:
     * {@code ESMountRenderer.drawMounts}, doc 16 §3.2), so a hidden tree's playheads do not advance —
     * exactly as they do not for an entity that is off screen. Its components still tick.
     */
    public static final int HIDE_SELF_RENDER = 1 << 2;

    /**
     * <b>Scale this prefab so it is as tall as the host.</b>
     *
     * <p>⚠️ Off by default, and it did not use to be a switch at all: every mounted tree was scaled
     * by {@code hostHeight / unitHeight}, invisibly, at draw time. That threw away the size the
     * author gave the prefab — a fox and a dragon on the same entity came out exactly as tall as
     * each other — and it made the editor and the game disagree about a model's size, because a
     * document has no host to be scaled against. A prefab now renders at the size its root
     * transform says, in both, and this is the opt-in for the case the old rule existed for: one rig
     * standing in for whatever body it is put on (see {@link #SKIN}), where "as tall as the host" is
     * the whole point and the host is not known when the prefab is authored.
     *
     * <p>It needs {@link com.lowdragmc.entitystudio.runtime.prefab.ESObject#unitHeight()} — the size
     * recorded when the model was imported — to have something to divide by. A prefab that never
     * recorded one is left alone.
     */
    public static final int FIT_HOST = 1 << 3;

    /** First bit a third party may claim. Everything below is reserved. */
    public static final int CUSTOM_0 = 1 << 8;

    private ESMountFlags() {
    }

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
    /** <b>The prefab is the entity</b>: it draws it and it moves it. */
    public static final int REPLACE = CONTROL | HIDE_HOST_RENDER;
    /** <b>Skin.</b> Draw the entity with our rig; leave its behaviour entirely alone. */
    public static final int SKIN = HIDE_HOST_RENDER;
    /** <b>Logic.</b> Drive the body from a prefab that is never drawn — the host keeps its own look. */
    public static final int LOGIC = CONTROL | HIDE_SELF_RENDER;

    private record Named(String name, int flags) {
    }

    /**
     * The names {@code /es mount} accepts and {@code /es status} prints.
     *
     * <p>Presets first and longest-match wins, so {@code replace} reads back as {@code replace}
     * rather than as {@code control+hide_host_render}. The individual bits are accepted too, joined
     * with {@code +}, so a combination nobody named is still expressible without editing this file.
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
            new Named("fit_host", FIT_HOST));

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
     * @return {@code -1} when any part is unrecognised — <b>never a fallback</b>. This is the human
     *         path, where a silent default means a typo answers "mounted (additive)" and the author
     *         concludes the flag is broken. The wire and disk paths tolerate more; see
     *         {@code ESMount}.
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
            // a bit from a mod this build does not know about. Said rather than dropped: a mount
            // behaving unlike its printed description is a much worse read than an odd name
            out.append(out.isEmpty() ? "" : "+").append("0x").append(Integer.toHexString(remaining));
        }
        return out.toString();
    }

    /**
     * The names of the bits actually set, for the persisted form.
     *
     * <p>Individual bits and never presets: on disk this has to survive somebody adding a preset,
     * and a file saying {@code ["replace"]} would silently change meaning if {@code REPLACE} ever
     * gained a bit. A file saying {@code ["control", "hide_host_render"]} cannot.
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
     * The persisted form read back. Unknown names are <b>skipped with the rest kept</b>.
     *
     * <p>Opposite of {@link #parse}, on purpose: this is the disk and wire path, where a name from a
     * newer version is a fact about the file rather than a mistake by a person, and refusing the
     * whole mount over one unknown bit would lose the prefab too.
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
