package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.runtime.debug.AbilityDebugReceiver;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>{@code F3 + E}: the gameplay state of you and of whatever you are looking at.</b>
 *
 * <p>Two columns of text over the game, the shape Unreal's {@code showdebug abilitysystem} has —
 * attributes with what is acting on them, the effects on the body, the tags it holds, and the
 * abilities it has been granted.
 *
 * <h2>⚠️⚠️ Everything here came off the server</h2>
 *
 * <p>Not out of the client's own components, and it cannot be: a client is told an
 * {@code AbilitySystemComponent}'s tags and its attributes' <b>base</b> values, and nothing else —
 * no effects, no granted abilities, and above all none of the aggregator, so "why is this number
 * 17" has no client-side answer at all. See {@link AbilityDebugSnapshot}. The readings arrive over
 * a subscription this overlay renews every frame it draws; stop drawing and it stops asking.
 *
 * <p>⚠️ Which means it can be <b>a few frames behind</b>, and says so rather than pretending: the
 * heading carries the age of the reading. A number that is 200 ms old is fine for reading and wrong
 * for frame-stepping, and only one of those is what this is for.
 *
 * <p>⚠️ <b>Read-only, like both of Unreal's.</b> Changing a value from here would need a permission
 * model and an argument with prediction, for a tool whose question is "why".
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class AttributeOverlay {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int DIM = 0xFF9A9A9A;
    /** A number that is not its base — the one glance that says "something is acting on this". */
    private static final int MODIFIED = 0xFF6FD3FF;
    private static final int HEADING = 0xFFFFD75F;
    /** Something the client would never have been told — the honesty marker. */
    private static final int SERVER_ONLY = 0xFFC792EA;
    private static final int INHIBITED = 0xFF9A9A9A;
    private static final int BAD = 0xFFFF7A7A;

    private static final int MARGIN = 4;
    private static final int LINE = 10;
    private static final int COLUMN = 210;

    private static boolean enabled;

    private AttributeOverlay() {
    }

    /** Called by {@code KeyboardHandlerMixin} — {@code F3 + E}. */
    public static void toggle() {
        enabled = !enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** For a scenario, which cannot press F3. */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!enabled) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        // ⚠️ Not while the F3 screen is up: they would draw over each other, and F3+E is reached
        // through F3 so the two are always one keystroke apart.
        if (minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }

        Entity self = minecraft.player;
        Entity looked = lookedAt(minecraft);
        AbilityDebugReceiver.want(self.getId());
        if (looked != null) {
            AbilityDebugReceiver.want(looked.getId());
        }

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = minecraft.font;
        draw(graphics, font, MARGIN, MARGIN, "You", AbilityDebugReceiver.latest(self.getId()), self);
        if (looked != null) {
            draw(graphics, font, MARGIN + COLUMN, MARGIN, "Looking at",
                    AbilityDebugReceiver.latest(looked.getId()), looked);
        }
    }

    /**
     * ⚠️ The crosshair's pick, not a ray of our own. It is already computed every frame, it honours
     * the player's reach and what the server thinks is reachable, and a second trace here would
     * disagree with the one the game uses at the edges — which is exactly where somebody debugging
     * an attack is standing.
     */
    @Nullable
    private static Entity lookedAt(Minecraft minecraft) {
        HitResult hit = minecraft.hitResult;
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() != minecraft.player) {
            return entityHit.getEntity();
        }
        return minecraft.crosshairPickEntity;
    }

    private static void draw(GuiGraphics graphics, Font font, int x, int y, String role,
                             @Nullable AbilityDebugSnapshot snapshot, Entity entity) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(role + ": " + entity.getName().getString(), HEADING));
        if (snapshot == null) {
            // ⚠️ "Waiting" and "nothing to show" are different answers and this used to give the
            // same blank for both. The first frame after switching on is always this one.
            lines.add(new Line("  waiting for the server's reading…", DIM));
        } else if (!snapshot.hasAnything()) {
            lines.add(new Line("  no ability system on this body", DIM));
        } else {
            attributes(lines, snapshot);
            effects(lines, snapshot);
            abilities(lines, snapshot);
            tags(lines, snapshot);
        }

        int width = 0;
        for (Line line : lines) {
            width = Math.max(width, font.width(line.text));
        }
        graphics.fill(x - 2, y - 2, x + width + 2, y + lines.size() * LINE, 0xA0101010);
        int at = y;
        for (Line line : lines) {
            graphics.drawString(font, line.text, x, at, line.colour, false);
            at += LINE;
        }
    }

    private static void attributes(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.attributes().isEmpty()) {
            return;
        }
        lines.add(new Line("Attributes", HEADING));
        for (AbilityDebugSnapshot.Attribute attribute : snapshot.attributes()) {
            // ⚠️ A meta attribute is shown only when it is NOT zero. It is a scratchpad inside one
            // execution, so zero is the whole of its normal life and a permanent row of zeroes would
            // push the numbers somebody came for off the panel. Non-zero between executions is a bug
            // and is exactly what should catch the eye.
            if (attribute.meta() && attribute.base() == 0f && attribute.current() == 0f) {
                continue;
            }
            String text = "  " + attribute.id() + "  " + number(attribute.current());
            int colour = WHITE;
            if (attribute.isModified()) {
                text += "  (base " + number(attribute.base()) + ")";
                colour = MODIFIED;
            }
            if (attribute.meta()) {
                text += "  [meta]";
                colour = BAD;
            } else if (!attribute.replicated()) {
                text += "  [server only]";
                colour = SERVER_ONLY;
            }
            lines.add(new Line(text, colour));
            for (AbilityDebugSnapshot.Modifier modifier : attribute.modifiers()) {
                AbilityDebugSnapshot.Effect from = snapshot.effectOf(modifier);
                lines.add(new Line("      " + modifier.op().name().toLowerCase(Locale.ROOT) + " "
                        + number(modifier.magnitude())
                        + "  ← " + (from == null ? "(no active effect)" : shortId(from.id())),
                        from == null ? BAD : DIM));
            }
        }
    }

    private static void effects(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.effects().isEmpty()) {
            return;
        }
        lines.add(new Line("Effects  [server only]", HEADING));
        for (AbilityDebugSnapshot.Effect effect : snapshot.effects()) {
            StringBuilder text = new StringBuilder("  " + shortId(effect.id()));
            if (effect.stacks() > 1) {
                text.append(" ×").append(effect.stacks());
            }
            if (effect.remaining() >= 0f) {
                text.append("  ").append(number(effect.remaining())).append("s left");
            } else {
                text.append("  forever");
            }
            if (effect.period() > 0f) {
                text.append("  tick in ").append(number(effect.untilNextTick())).append('s');
            }
            if (effect.inhibited()) {
                text.append("  [dormant]");
            }
            lines.add(new Line(text.toString(), effect.inhibited() ? INHIBITED : WHITE));
        }
    }

    private static void abilities(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.abilities().isEmpty()) {
            return;
        }
        lines.add(new Line("Abilities  [server only]", HEADING));
        for (AbilityDebugSnapshot.Ability ability : snapshot.abilities()) {
            String text = "  " + shortId(ability.id());
            int colour = WHITE;
            if (ability.active()) {
                text += "  ▶ running";
                colour = MODIFIED;
            } else if (!ability.blockedBy().isEmpty()) {
                text += "  — " + ability.blockedBy();
                colour = DIM;
            }
            lines.add(new Line(text, colour));
        }
    }

    private static void tags(List<Line> lines, AbilityDebugSnapshot snapshot) {
        if (snapshot.tags().isEmpty()) {
            return;
        }
        lines.add(new Line("Tags", HEADING));
        for (AbilityDebugSnapshot.Tag tag : snapshot.tags()) {
            String text = "  " + tag.name();
            if (tag.count() > 1) {
                text += " ×" + tag.count();
            }
            // ⚠️ The local layer is where effects grant, and it does not replicate — so this marker
            // is on the tags a player's own client has never heard of. Without it the panel reads as
            // "the client knows all this", which is the opposite of true.
            if (!tag.replicated()) {
                text += "  [server only]";
            }
            lines.add(new Line(text, tag.replicated() ? WHITE : SERVER_ONLY));
        }
    }

    /**
     * An asset reference, short enough to read.
     *
     * <p>⚠️ Shortened <b>here</b> and not in the reading. A library reference can be a whole file
     * path — {@code file(./ldlib2/assets/…/debugdemoswing.es_ability.nbt)} — which is 70 characters
     * of panel for a name of eleven, and the first screenshot of this overlay was mostly that. But
     * the full reference is what an author would paste into a field, so the snapshot keeps it and
     * only the drawing is abbreviated.
     */
    private static String shortId(String id) {
        String text = id;
        int open = text.indexOf('(');
        int close = text.lastIndexOf(')');
        if (open >= 0 && close > open) {
            text = text.substring(open + 1, close);
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        if (slash >= 0) {
            text = text.substring(slash + 1);
        }
        int dot = text.indexOf('.');
        return dot > 0 ? text.substring(0, dot) : text;
    }

    /** Short, and without a trailing {@code .0} on a number that has not got one. */
    private static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private record Line(String text, int colour) {
    }
}
