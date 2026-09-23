package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A collider's collision, the way an author sets it</b> (doc 41 §3.3, §4.1–4.2): added as one of
 * the four presets from the Add Component library, one cell of the response grid pressed, the preset
 * picked again from its dropdown.
 *
 * <p>Every step presses the actual control and then reads the <b>component</b> — the profile it is
 * on, the table it answers with — because a grid that looks pressed and wrote nothing, or a dropdown
 * that shows a preset the volume is not on, is exactly the failure worth catching. The Java rules
 * underneath (Custom on any edit, the preset's values on a pick) are {@code ColliderGameTest}'s; this
 * is whether the Inspector reaches them.
 *
 * <p>⚠️ The rows poll ({@code forceUpdate}), so every reading of a row is taken <b>a few frames
 * after</b> the press as well as right after it: a row that the next frame snaps back to the old
 * value passes a same-frame check.
 */
@LDLRegisterClient(name = "es_collider_inspector", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ColliderInspectorScenario implements UIScenario {

    private static final String SUBJECT = "Subject";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "inspector", "collision").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // the collider's rows run well below the object's own; with the Hierarchy sharing the column
        // the response grid is past the bottom of the pane
        EsUiTest.collapseView(s, "the Hierarchy, so the whole collision fold is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView, ctx -> EsUiTest.editor(ctx).inspectorView);

        s.settleMs(600).step("an empty object, selected", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject subject = new ESObject(SUBJECT);
            root.addChild(subject);
            EsUiTest.editor(ctx).onObjectSelected(subject);
        }).settleMs(500).awaitElement("#es_add_component");

        // ---- Add Component ▸ Collider ▸ Trigger ----
        s.group("the collider is offered as its four presets", g -> {
            EsUiTest.clickPoint(g, "open the Add Component library", EsUiTest.at("#es_add_component"));
            g.settleMs(400)
                    .awaitElement("#es_add_component_search")
                    .check("a folder of the four ways, not one bare row", ctx -> {
                        ctx.log("hurt box " + ctx.count("#es_pick_collider_hurt_box") + ", shield "
                                + ctx.count("#es_pick_collider_shield") + ", attack volume "
                                + ctx.count("#es_pick_collider_attack_volume") + ", trigger "
                                + ctx.count("#es_pick_collider_trigger"));
                        return ctx.count("#es_pick_collider_hurt_box") == 1
                                && ctx.count("#es_pick_collider_shield") == 1
                                && ctx.count("#es_pick_collider_attack_volume") == 1
                                && ctx.count("#es_pick_collider_trigger") == 1;
                    })
                    .screenshot("90_collider_presets")
                    .typeInto("#es_add_component_search", "trigger")
                    .settleMs(400)
                    .check("the search finds the trigger", ctx -> ctx.count("#es_found_collider_trigger") == 1)
                    .check("and not the other three", ctx -> ctx.count("#es_found_collider_hurt_box") == 0
                            && ctx.count("#es_found_collider_shield") == 0);
            doubleClickPoint(g, "pick it", "#es_found_collider_trigger");
            g.settleMs(600)
                    .check("a collider was attached", ctx -> collider(ctx) != null)
                    .check("on the trigger profile", ctx -> {
                        ctx.log("profile = " + collider(ctx).profile());
                        return CollisionProfiles.TRIGGER.equals(collider(ctx).profile());
                    })
                    .check("reporting overlaps, as a trigger added this way does",
                            ctx -> collider(ctx).isGeneratingOverlapEvents())
                    .awaitElement("#es_collider_preset")
                    .check("and the preset row says so", ctx -> CollisionProfiles.TRIGGER.equals(presetRowValue(ctx)));
        });

        // ---- one cell of the grid ----
        s.group("pressing one cell of the grid makes it Custom", g -> {
            // ⚠️ A component arrives folded — the Inspector opens only what the author opened — and a
            // folded group keeps its rows in the tree at zero size, so "the element exists" says
            // nothing about being able to press it. Unfold it by its name, then wait for the grid to
            // be on screen.
            g.click("#es_component_label_" + ColliderComponent.TYPE)
                    .settleMs(300);
            g.timeoutMs(5_000).waitUntil("the grid is on screen", ctx -> {
                var found = ctx.query("#es_collider_response_hurt_block").visible().list();
                return found.size() == 1 && found.get(0).element().getSizeWidth() > 0f;
            })
                    .check("a trigger ignores hurt boxes to begin with", ctx ->
                            collider(ctx).responseTo(CollisionChannels.HURT_ID) == ChannelResponse.IGNORE)
                    // the runner's own press, down and up on separate frames: a toggle answers the
                    // release, where a Button answers the press
                    .click("#es_collider_response_hurt_block")
                    .settleMs(300)
                    .check("the volume now blocks hurt boxes", ctx ->
                            collider(ctx).responseTo(CollisionChannels.HURT_ID) == ChannelResponse.BLOCK)
                    .check("and is Custom", ctx -> CollisionProfiles.CUSTOM.equals(collider(ctx).profile()))
                    .settleMs(300)
                    .check("the preset row reads Custom a few frames on, not snapped back", ctx -> {
                        ctx.log("row = " + presetRowValue(ctx) + ", volume = " + collider(ctx).profile());
                        return CollisionProfiles.CUSTOM.equals(presetRowValue(ctx))
                                && collider(ctx).responseTo(CollisionChannels.HURT_ID) == ChannelResponse.BLOCK;
                    })
                    .check("and the rest of the row is untouched", ctx ->
                            collider(ctx).responseTo(CollisionChannels.BODY_ID) == ChannelResponse.OVERLAP)
                    .screenshot("91_collider_custom");
        });

        // ---- the dropdown puts a preset back ----
        s.group("picking a preset from the dropdown puts all of its values back", g -> {
            g.step("open the preset dropdown", ctx -> {
                UIElement selector = presetRow(ctx).selector;
                float x = selector.getPositionX() + selector.getSizeWidth() / 2f;
                float y = selector.getPositionY() + selector.getSizeHeight() / 2f;
                ctx.input().moveTo(x, y);
                ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
            })
                    .settleMs(300)
                    .check("the dropdown is up", ctx -> presetRow(ctx).selector.isOpen())
                    .check("offering the presets and Custom, and not the blocks' own", ctx -> {
                        List<String> offered = candidates(ctx);
                        ctx.log("offered " + offered);
                        return offered.contains(CollisionProfiles.HURT_BOX) && offered.contains(CollisionProfiles.CUSTOM)
                                && !offered.contains(CollisionProfiles.WORLD);
                    })
                    // ⚠️ Scrolled to first: the list is longer than the dropdown is tall, and a press
                    // aimed at an item below its bottom edge goes through to whatever is under the
                    // dropdown — which folded the response grid, and picked nothing
                    .step("scroll Hurt Box into the dropdown", ctx -> {
                        UIElement item = candidateLabelled(ctx, hurtBoxLabel());
                        ctx.require("the dropdown offers " + hurtBoxLabel(), item != null);
                        ctx.require("and it can be scrolled to", scrollIntoView(item));
                    })
                    .settleMs(200)
                    .step("pick Hurt Box", ctx -> {
                        UIElement item = candidateLabelled(ctx, hurtBoxLabel());
                        ctx.require("the dropdown still offers " + hurtBoxLabel(), item != null);
                        float x = item.getPositionX() + item.getSizeWidth() / 2f;
                        float y = item.getPositionY() + item.getSizeHeight() / 2f;
                        ctx.input().moveTo(x, y);
                        ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                        ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                    })
                    .settleMs(300)
                    .check("the volume is on Hurt Box", ctx ->
                            CollisionProfiles.HURT_BOX.equals(collider(ctx).profile()))
                    .check("with its type and its whole table", ctx -> {
                        ColliderComponent volume = collider(ctx);
                        return CollisionChannels.HURT_ID.equals(volume.objectType())
                                && CollisionProfiles.get(CollisionProfiles.HURT_BOX).responses().equals(volume.responses());
                    })
                    .settleMs(300)
                    .check("and the grid shows it a few frames on: hurt is Ignore again", ctx -> {
                        ctx.log("row = " + presetRowValue(ctx) + ", hurt = "
                                + collider(ctx).responseTo(CollisionChannels.HURT_ID));
                        return CollisionProfiles.HURT_BOX.equals(presetRowValue(ctx))
                                && collider(ctx).responseTo(CollisionChannels.HURT_ID) == ChannelResponse.IGNORE
                                && hurtRowShows(ctx, ChannelResponse.IGNORE);
                    })
                    .screenshot("92_collider_hurt_box");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ---- helpers ----

    @Nullable
    private static ColliderComponent collider(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject subject = root == null ? null : root.findByName(SUBJECT);
        if (subject == null) {
            return null;
        }
        for (ESComponent component : subject.components()) {
            if (component instanceof ColliderComponent volume) {
                return volume;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> presetRow(TestContext ctx) {
        return (SelectorConfigurator<String>) ctx.el("#es_collider_preset").element();
    }

    /** What the preset row holds right now — the value it would draw. */
    private static String presetRowValue(TestContext ctx) {
        Object value = presetRow(ctx).selector.getValue();
        return value == null ? "" : value.toString();
    }

    private static List<String> candidates(TestContext ctx) {
        List<String> out = new ArrayList<>();
        for (Object candidate : presetRow(ctx).selector.getCandidates()) {
            out.add(String.valueOf(candidate));
        }
        return out;
    }

    /** Whether the hurt row's toggle for {@code response} is the one pressed. */
    private static boolean hurtRowShows(TestContext ctx, ChannelResponse response) {
        String id = "#es_collider_response_hurt_" + response.name().toLowerCase(java.util.Locale.ROOT);
        var toggle = ctx.el(id).element();
        return toggle instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle on && on.isOn();
    }

    private static String hurtBoxLabel() {
        return Component.translatable("es.collision.preset.hurt_box").getString();
    }

    /** Scrolls the dropdown's list so {@code item} is inside it; false when it is in no scroller. */
    private static boolean scrollIntoView(UIElement item) {
        for (UIElement row = item; row != null; row = row.getParent()) {
            UIElement parent = row.getParent();
            for (UIElement up = parent; up != null; up = up.getParent()) {
                if (up instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView scroller
                        && scroller.hasScrollViewChild(row)) {
                    return scroller.scrollToChild(row);
                }
            }
        }
        return false;
    }

    /**
     * The open dropdown's item whose label reads {@code text} — the dialog lives on the UI root rather
     * than under the selector, which is why this searches from the dialog (see
     * {@code MontageEditorScenario.candidateLabelled}).
     */
    @Nullable
    private static UIElement candidateLabelled(TestContext ctx, String text) {
        List<TextElement> labels = new ArrayList<>();
        collect(presetRow(ctx).selector.dialog, TextElement.class, labels);
        for (TextElement label : labels) {
            if (label.getText().getString().equals(text)) {
                return label;
            }
        }
        ctx.log("the dropdown says " + labels.stream().map(l -> l.getText().getString()).toList());
        return null;
    }

    private static <T> void collect(@Nullable UIElement element, Class<T> type, List<T> out) {
        if (element == null) {
            return;
        }
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }

    /** Two clicks at one aimed point — see {@code InspectorComponentScenario.doubleClickPoint}. */
    private static void doubleClickPoint(ScenarioBuilder s, String label, String selector) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            var bounds = ctx.el(selector).bounds();
            at[0] = bounds.centerX();
            at[1] = bounds.centerY();
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :click 1", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
        s.settleMs(30).step(label + " :click 2", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }
}
