package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.MovementMode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A mover's settings, as the author sees them</b> — one Inspector group per settings bundle.
 *
 * <p>⚠️ <b>This is the layer the data tests cannot reach, and it is where the refactor is visible.</b>
 * Settings used to be a single {@code MoveSettings} struct drawn as one sub-configurable called
 * "Shared Settings", with every mode's own numbers exiled onto the modes below it. They are a
 * collection of typed bundles now — Unreal's {@code UMoverComponent::SharedSettings} — each declared
 * by the modes and transitions that read it, and each drawn as its own group.
 *
 * <p>The three things pinned here are exactly the three an author would notice and no unit test can
 * see:
 * <ul>
 *   <li><b>There is a group per bundle</b>, titled, and the list is what the modes asked for rather
 *       than a hard-coded set.</li>
 *   <li><b>The swim speed is in "Swimming Settings", not under the swimming mode</b> — the single
 *       most visible consequence of the move, and the reason a slow now applies in water at all.</li>
 *   <li><b>The rows are wired to the live mover</b>: pressing one changes what the simulation reads,
 *       rather than a copy the Inspector made.</li>
 *   <li><b>Each mode's tags are a list on the mode</b> (R10) — walking's says it is on the ground, and
 *       a tag added there is one the live mode holds.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_movement_settings", group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY, environment = RegistrationEnvironment.DEV_ONLY)
public class MovementSettingsScenario implements UIScenario {

    /** The mover under test. It builds the full shipped table, so every bundle is declared. */
    private static final String MOVER = "character_movement";

    /** The group titles, as {@code MovementSettings.displayName()} resolves them. */
    private static final String CHARACTER = "Character Movement Settings";
    private static final String STANCE = "Stance Settings";
    private static final String PLANE = "Planar Constraint";
    private static final String SWIMMING = "Swimming Settings";
    private static final String FLIGHT = "Flight Settings";

    /** What the walk speed row reads before anything is typed into it. */
    private static final String SPEED_TEXT = "es.movesettings.speed_text";

    /**
     * Walking's own copy of the fluid rule — a group titled by both, because the same rule is on
     * four modes and each placement has its own numbers.
     */
    private static final String WALKING_FLUID = "es:walking > es:enter_fluid";
    private static final String WALKING_FLIGHT = "es:walking > es:enter_flight";
    /** The one group the rules all sit in, below the modes — see {@code en_us.json}. */
    private static final String RULES = "Transitions";

    /** The mover component's own group, as the Inspector titles it. */
    private static final String MOVER_GROUP = "Character Movement";

    /** The input component's type, and its group's title — see {@code en_us.json}. */
    private static final String PLAYER_INPUT_TYPE = "player_input";
    private static final String PLAYER_INPUT = "Player Input";
    /** The orient flag before the press. */
    private static final String ORIENT_WAS = "es.movesettings.orient_was";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "movement").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // ⚠️ The Inspector shares its column with the Hierarchy, and a mover's rows run a long way
        // down it — the groups below the fold report as "occluded", which reads like a missing
        // group rather than a short pane.
        EsUiTest.collapseView(s, "the Hierarchy, so the whole settings list is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView, ctx -> EsUiTest.editor(ctx).inspectorView);

        s.settleMs(600).step("an object carrying a character mover, selected", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject subject = new ESObject("Mover");
            root.addChild(subject);
            ESComponent created = ESComponents.create(MOVER);
            ctx.require("the fixture component '" + MOVER + "' exists", created != null);
            subject.addComponent(created);
            EsUiTest.editor(ctx).onObjectSelected(subject);
        }).settleMs(700);

        s.group("a group per settings bundle", g -> g
                .check("the five the shipped modes between them declared are all drawn", ctx -> {
                    List<String> titles = groupTitles(ctx);
                    ctx.log("inspector groups: " + titles);
                    return titles.contains(CHARACTER) && titles.contains(STANCE)
                            && titles.contains(PLANE) && titles.contains(SWIMMING)
                            && titles.contains(FLIGHT);
                })
                // ⚠️ The old single group is gone, not merely joined. A build that still drew
                // "Shared Settings" would pass every check above and be showing the author two
                // places to set one number.
                .check("and the single struct they replaced is not", ctx -> {
                    List<String> titles = groupTitles(ctx);
                    return !titles.contains("Shared Settings");
                })
                // ⚠️ The bundle was titled "Character Movement" for one commit — the same words as
                // the component it sits inside, so the Inspector showed a group of that name within
                // a group of that name, and every lookup by title here found the component first
                // and passed without ever touching the bundle.
                .check("and no two groups share a title, the component's and its bundle's included",
                        ctx -> {
                            List<String> titles = groupTitles(ctx).stream()
                                    .filter(title -> !title.isEmpty()).toList();
                            return titles.size() == new java.util.HashSet<>(titles).size();
                        }));

        // ⚠️⚠️⚠️ The modes that had their numbers taken away have nothing left but the tags every
        // mode carries (R10) — so the swimming mode is OPENED and asked: a folded group builds no
        // rows, and "the swim speed is not under the swimming mode" would be vacuously true of a
        // folded one however the numbers were arranged. It is below the fold, so it is scrolled to
        // first and the pane put back after.
        scrollTo(s, "es:swimming");
        unfold(s, "es:swimming");
        s.check("the swimming mode has its tag and none of the numbers that moved", ctx -> {
                    ctx.log("swimming mode rows: " + rowLabels(ctx, "es:swimming") + ", tags "
                            + tagsIn(ctx, "es:swimming"));
                    return tagsIn(ctx, "es:swimming").equals(List.of(MoverTags.IS_SWIMMING.name()))
                            && rowIn(ctx, "es:swimming", "Swim Speed") == null
                            && rowIn(ctx, "es:swimming", "Swim Depth") == null;
                })
                .check("and it is genuinely open, so that is a statement about its rows", ctx -> {
                    ConfiguratorGroup swimming = groupTitled(ctx, "es:swimming");
                    return swimming != null && !swimming.isCollapse();
                });
        fold(s, "es:swimming");
        scrollTo(s, MOVER_GROUP);   // the Inspector back at its top

        // ⚠️ One group open at a time, folded again afterwards: the Inspector shares its column
        // with the Hierarchy and five open groups of movement numbers run well past the bottom of
        // it, where the runner reports a row as occluded rather than as missing.
        unfoldedCheck(s, CHARACTER, "the walk speed and the three mode names", CHARACTER,
                "Walk Speed", "Ground Mode", "Air Mode", "Swimming Mode");
        // ⭐⭐⭐ The headline of the refactor, seen from the Inspector: the swim numbers are a
        // bundle of their own, which is the only reason a slow can reach them.
        unfoldedCheck(s, SWIMMING, "the swim speed, and the depth that came off the fluid rule",
                SWIMMING, "Swim Speed", "Swim Depth");
        unfoldedCheck(s, FLIGHT, "the flight speed, off the flying mode", FLIGHT, "Flight Speed");
        unfoldedCheck(s, STANCE, "the stance multipliers, off the walking mode", STANCE,
                "Sprint Multiplier", "Sneak Multiplier");
        // ⚠️ The plane is the COMPONENT's bundle rather than any mode's — Unreal keeps it on the
        // component too — so it is there whatever modes a body happens to have.
        unfoldedCheck(s, PLANE, "all three rows of the constraint the component declares", PLANE,
                "Lock To A Plane", "Plane Normal", "Plane Offset");

        // ⚠️ And the walking mode, OPEN, does not have the multipliers any more — the half of the
        // move that a closed group cannot state.
        unfold(s, "es:walking");
        s.check("the walking mode no longer carries the stance multipliers", ctx ->
                        rowIn(ctx, "es:walking", "Sprint Multiplier") == null
                                && rowIn(ctx, "es:walking", "Sneak Multiplier") == null)
                .check("and it is genuinely open, so that is a statement about its rows", ctx -> {
                    ConfiguratorGroup walking = groupTitled(ctx, "es:walking");
                    return walking != null && !walking.isCollapse();
                })
                // ---- R10: a mode's tags, as a list of tags ----
                .check("it carries Unreal's walking tag", ctx -> {
                    ctx.log("walking mode tags: " + tagsIn(ctx, "es:walking"));
                    return tagsIn(ctx, "es:walking").equals(List.of(MoverTags.IS_ON_GROUND.name()));
                })
                .step("add one to walking's list, as its + does", ctx -> {
                    GameplayTagContainerConfigurator row = tagRowIn(ctx, "es:walking");
                    ctx.require("walking has its tags row", row != null);
                    row.addRow();
                }).settleMs(300)
                // ⭐ The claim: the list is the live mode's own, so what is added there is a tag the
                // body holds while it walks — not a copy the Inspector made while building the row
                .check("the live walking mode holds it", ctx -> {
                    MovementMode walking = walkingMode(ctx);
                    ctx.log("walking's tags now: " + (walking == null ? "<no mode>" : walking.gameplayTags().write()));
                    return walking != null && walking.hasGameplayTag(MoverTags.IS_ON_GROUND, true)
                            && walking.hasGameplayTag(
                            GameplayTag.of(GameplayTagContainerConfigurator.PLACEHOLDER), true);
                })
                .step("and take it off again", ctx -> {
                    GameplayTagContainerConfigurator row = tagRowIn(ctx, "es:walking");
                    ctx.require("walking has its tags row", row != null);
                    row.setRows(List.of(MoverTags.IS_ON_GROUND.name()));
                }).settleMs(300)
                .check("which the live mode lets go of", ctx -> {
                    MovementMode walking = walkingMode(ctx);
                    return walking != null
                            && walking.gameplayTags().equals(GameplayTagContainer.of(MoverTags.IS_ON_GROUND));
                });
        fold(s, "es:walking");

        // ---- R5: a rule is on the modes it may pull a body out of, which is the priority ----
        s.group("the rules sit on the modes they may interrupt", g -> g
                .check("walking's fluid rule is a group of its own", ctx ->
                        groupTitled(ctx, WALKING_FLUID) != null)
                .check("and flying has none, because water may not pull a flier out", ctx ->
                        groupTitled(ctx, "es:flying > es:enter_fluid") == null)
                // ⚠️ Not a global rule: Unreal asks those after the mode's own, where flight would
                // outrank nothing — so it is on every mode, and first on each
                .check("flight is on the modes, not global, and first on walking", ctx -> {
                    List<String> titles = groupTitles(ctx);
                    int flight = titles.indexOf(WALKING_FLIGHT);
                    int fluid = titles.indexOf(WALKING_FLUID);
                    return !titles.contains("es:enter_flight")
                            && !titles.contains("es:flying > es:enter_flight")
                            && titles.contains("es:swimming > es:enter_flight")
                            && flight >= 0 && flight < fluid;
                })
                // sixteen rules of two rarely-touched flags each: open, they ran a screen long
                .check("the rules come up folded", ctx -> {
                    ConfiguratorGroup rule = groupTitled(ctx, WALKING_FLUID);
                    ConfiguratorGroup flight = groupTitled(ctx, WALKING_FLIGHT);
                    return rule != null && rule.isCollapse() && flight != null
                            && flight.isCollapse();
                })
                // ⭐ and folded away TOGETHER: a bar apiece among the modes still ran a screen long.
                // All of them and nothing else — a rule left loose among the modes, or a mode swept
                // in with them, passes a check that only looks for walking's. The character has no
                // global rules, so what is inside is exactly the ones titled by a mode.
                .check("in one group of their own, which comes up folded too", ctx -> {
                    ConfiguratorGroup rules = groupTitled(ctx, RULES);
                    List<String> inside = groupTitlesIn(ctx, RULES);
                    List<String> placed = groupTitles(ctx).stream()
                            .filter(title -> title.contains(" > ")).toList();
                    ctx.log("in '" + RULES + "': " + inside);
                    return rules != null && rules.isCollapse() && !inside.isEmpty()
                            && inside.equals(placed);
                }));
        // below the modes, so scrolled to — and opened first, since a rule inside a closed group is
        // laid out at no size, where a click lands on the pane behind it
        scrollTo(s, RULES);
        unfold(s, RULES);
        s.screenshot("es_movement_settings_rules");
        scrollTo(s, WALKING_FLUID);
        unfold(s, WALKING_FLUID);
        s.check("it has Unreal's two flags, and not the depth — that went with the swim speed",
                        ctx -> {
                            ctx.log("walking's fluid rule rows: " + rowLabels(ctx, WALKING_FLUID));
                            return rowIn(ctx, WALKING_FLUID, "Allow Mode Reentry")
                                    instanceof BooleanConfigurator
                                    && rowIn(ctx, WALKING_FLUID, "First Sub Step Only")
                                    instanceof BooleanConfigurator
                                    && rowIn(ctx, WALKING_FLUID, "Swim Depth") == null;
                        })
                .step("press First Sub Step Only", ctx -> {
                    BooleanConfigurator row = (BooleanConfigurator) rowIn(ctx, WALKING_FLUID,
                            "First Sub Step Only");
                    ctx.require("the row is there", row != null);
                    ctx.require("and starts off", !row.toggle.isOn());
                    float[] at = EsUiTest.clickPointInside(ctx, "the First Sub Step Only toggle",
                            row.toggle.toggleButton, EsUiTest.editor(ctx).inspectorView);
                    ctx.input().mouseDown(at[0], at[1], 0);
                    ctx.input().mouseUp(at[0], at[1], 0);
                }).settleMs(300)
                // ⭐ Read off what the mover WRITES, a few frames later: the claim is that the row
                // is wired to walking's placement and that placement alone. Falling carries the
                // same rule class, and a group wired to the wrong object — or four placements
                // sharing one slot on disk — would set it on falling too.
                .check("walking's placement took it, and falling's did not", ctx -> {
                    MovementComponent mover = mover(ctx);
                    ctx.require("the mover is still selected", mover != null);
                    var rules = mover.serialize().getCompound("_additional")
                            .getCompound(MovementComponent.MODE_TRANSITIONS_KEY);
                    ctx.log("per-mode rules as written: " + rules);
                    return rules.getCompound("es:walking").getCompound("es:enter_fluid")
                            .getBoolean("firstSubStepOnly")
                            && !rules.getCompound("es:falling").getCompound("es:enter_fluid")
                            .getBoolean("firstSubStepOnly");
                })
                // a folded-by-default group that a rebuild folds again would shut under the
                // author's cursor the moment they changed anything in it — the rules' own group
                // as much as the rule's
                .check("and the group stayed open under the cursor", ctx -> {
                    ConfiguratorGroup rule = groupTitled(ctx, WALKING_FLUID);
                    ConfiguratorGroup rules = groupTitled(ctx, RULES);
                    return rule != null && !rule.isCollapse() && rules != null
                            && !rules.isCollapse();
                });
        // again, because the press may have rebuilt the Inspector, which need not keep its scroll
        scrollTo(s, WALKING_FLUID);
        fold(s, WALKING_FLUID);
        fold(s, RULES);
        scrollTo(s, MOVER_GROUP);

        // ⚠️ Through the idempotent helper rather than a bare toggle: a bare one closes the group
        // whenever the previous step left it open, and a closed group's rows are still in the tree
        // — laid out at a few pixels wide, where a click lands on the pane behind them.
        unfold(s, CHARACTER);

        s.group("the rows drive the live mover", g -> {
            g.step("click into the walk speed row", ctx -> {
                NumberConfigurator row = (NumberConfigurator) rowIn(ctx, CHARACTER, "Walk Speed");
                ctx.require("the walk speed row is there", row != null);
                ctx.put(SPEED_TEXT, row.textField.getRawText());
                // ⚠️ Through clickPointInside, which requires the point to be inside the drawn
                // Inspector: a row laid out past the bottom of a scrolling pane still has
                // coordinates, and a click at them lands on whatever IS drawn there — silently,
                // with the failure surfacing three steps later as "the keystrokes went nowhere".
                float[] at = EsUiTest.clickPointInside(ctx, "the walk speed field", row.textField,
                        EsUiTest.editor(ctx).inspectorView);
                ctx.input().mouseDown(at[0], at[1], 0);
                ctx.input().mouseUp(at[0], at[1], 0);
            }).check("it took the keyboard", ctx -> {
                NumberConfigurator row = (NumberConfigurator) rowIn(ctx, CHARACTER, "Walk Speed");
                return row != null && row.textField.isFocused()
                        && row.textField.getRawText().equals(ctx.get(SPEED_TEXT));
            });
            // ⚠️ One keystroke per step. The Inspector rebuilds its groups whenever the document
            // changes, and a row rebuilt under the cursor takes the keyboard with it — so every
            // keystroke after the first goes nowhere while the end state can still look right.
            for (int i = 0; i < 8; i++) {
                g.step("backspace " + (i + 1), ctx -> {
                    ctx.input().keyDown(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
                    ctx.input().keyUp(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0);
                });
            }
            g.check("the field emptied and the row survived it", ctx -> {
                NumberConfigurator row = (NumberConfigurator) rowIn(ctx, CHARACTER, "Walk Speed");
                ctx.log("walk speed field reads '"
                        + (row == null ? "<gone>" : row.textField.getRawText()) + "'");
                return row != null && row.textField.getRawText().isEmpty()
                        && row.textField.isFocused();
            }).step("type '9'", ctx -> ctx.input().charTyped('9', 0))
                    // ⭐ The claim: the group the Inspector drew is wired to the settings bundle the
                    // solver reads, not to a copy the panel made while building the group.
                    .check("and the mover's own character bundle took it", ctx -> {
                        MovementComponent mover = mover(ctx);
                        ctx.log("mover walk speed = "
                                + (mover == null ? "<no mover>" : mover.settings().characterMovement().maxSpeed));
                        return mover != null
                                && Math.abs(mover.settings().characterMovement().maxSpeed - 9f) < 1e-4f;
                    });
        });

        // ---- R3: which way to face is the input component's, not the mover's ----
        //
        // ⚠️ Checked while Character Movement is still OPEN from the typing above, or "the three
        // rows are gone" would be true of a folded group whatever it held.
        s.group("facing left the mover's settings", g -> g
                .check("the character bundle is open, so what follows is about its rows", ctx -> {
                    ConfiguratorGroup character = groupTitled(ctx, CHARACTER);
                    return character != null && !character.isCollapse();
                })
                .check("it has the one facing setting Unreal keeps there", ctx ->
                        rowIn(ctx, CHARACTER, "Remain Vertical") != null)
                // R4: bUseAccelerationForVelocityMove, which is Unreal's in the same bundle
                .check("and the velocity-input rule beside it", ctx ->
                        rowIn(ctx, CHARACTER, "Accelerate To Velocity Input")
                                instanceof BooleanConfigurator)
                .check("and none of the three that were a producer's decision", ctx -> {
                    List<String> rows = rowLabels(ctx, CHARACTER);
                    ctx.log("character rows: " + rows);
                    return rows.stream().noneMatch(label -> label.equalsIgnoreCase("Orient To Movement")
                            || label.equalsIgnoreCase("Finish Turns")
                            || label.equalsIgnoreCase("Movement Turns The Body"));
                }));
        fold(s, CHARACTER);

        s.step("give the object the player's input component", ctx -> {
            MovementComponent mover = mover(ctx);
            ctx.require("the mover is still selected", mover != null && mover.owner() != null);
            ESComponent input = ESComponents.create(PLAYER_INPUT_TYPE);
            ctx.require("the component '" + PLAYER_INPUT_TYPE + "' exists", input != null);
            ESObject subject = mover.owner();
            subject.addComponent(input);
            EsUiTest.editor(ctx).onObjectSelected(subject);
        }).settleMs(700);
        // ⚠️ The mover's whole component folded first: its bundles, modes and rules sit above the
        // input component and run past the bottom of the pane, taking the input's bar with them
        fold(s, MOVER_GROUP);
        unfold(s, PLAYER_INPUT);
        s.group("where Unreal keeps them: on the thing producing input", g -> {
            g.check("both flags are rows on it", ctx -> {
                ctx.log("player input rows: " + rowLabels(ctx, PLAYER_INPUT));
                return rowIn(ctx, PLAYER_INPUT, "Orient To Movement") instanceof BooleanConfigurator
                        && rowIn(ctx, PLAYER_INPUT, "Finish Turns") instanceof BooleanConfigurator;
            }).check("and the third of Unreal's producer flags, base-relative movement", ctx ->
                    rowIn(ctx, PLAYER_INPUT, "Base Relative Movement")
                            instanceof BooleanConfigurator
            ).check("showing what the component holds", ctx -> {
                PlayerInputComponent input = playerInput(ctx);
                BooleanConfigurator row = (BooleanConfigurator) rowIn(ctx, PLAYER_INPUT,
                        "Orient To Movement");
                return input != null && row != null
                        && row.toggle.isOn() == input.orientRotationToMovement();
            }).step("press Orient To Movement", ctx -> {
                BooleanConfigurator row = (BooleanConfigurator) rowIn(ctx, PLAYER_INPUT,
                        "Orient To Movement");
                PlayerInputComponent input = playerInput(ctx);
                ctx.require("the row and the component are there", row != null && input != null);
                ctx.put(ORIENT_WAS, input.orientRotationToMovement());
                // ⚠️ The toggle's BUTTON, the square at its left: the Toggle element spans the row,
                // and its middle is an empty label that takes the click and does nothing
                float[] at = EsUiTest.clickPointInside(ctx, "the Orient To Movement toggle",
                        row.toggle.toggleButton, EsUiTest.editor(ctx).inspectorView);
                ctx.input().mouseDown(at[0], at[1], 0);
                ctx.input().mouseUp(at[0], at[1], 0);
            }).settleMs(300)
                    // ⭐ The claim, and asked a few frames after the press: a row that is pushed
                    // back to the field's old value on the next refresh would pass a same-frame
                    // check and change nothing.
                    .check("the live component took it, and kept it", ctx -> {
                        PlayerInputComponent input = playerInput(ctx);
                        boolean was = ctx.get(ORIENT_WAS);
                        ctx.log("orient to movement: was " + was + ", now "
                                + (input == null ? "<gone>" : input.orientRotationToMovement()));
                        return input != null && input.orientRotationToMovement() != was;
                    });
        });

        s.check("the constraint the component declared is off, as an unconfigured one must be",
                ctx -> {
                    MovementComponent mover = mover(ctx);
                    return mover != null && !mover.settings()
                            .get(PlanarConstraintSettings.TYPE).constrainToPlane;
                });

        s.screenshot("es_movement_settings");
    }

    // ---- folding ----
    //
    // The groups come up folded and build their rows when unfolded, so every statement about which
    // rows a group has must open it first — and a statement that a row is ABSENT is worth nothing
    // unless it is open.

    /** Opens {@code title}, checks the rows it should have, and folds it again. */
    private static void unfoldedCheck(ScenarioBuilder s, String title, String what, String group,
                                      String... labels) {
        unfold(s, title);
        s.check(title + " has " + what, ctx -> {
            for (String label : labels) {
                if (rowIn(ctx, group, label) == null) {
                    ctx.log("'" + title + "' has no row called '" + label + "'; it has "
                            + rowLabels(ctx, group));
                    return false;
                }
            }
            return true;
        });
        fold(s, title);
    }

    /**
     * Opens {@code title} by <b>pressing its bar</b>, unless it is open already.
     *
     * <p>⚠️ Idempotent rather than asserting it started folded. The Inspector remembers which
     * groups an author had open ({@code ESObjectInspector.UNFOLDED}), so whether a given group
     * comes up folded depends on what the session did before — which is a fact about the editor's
     * memory and not about movement settings.
     */
    private static void unfold(ScenarioBuilder s, String title) {
        s.step("unfold '" + title + "'", ctx -> {
            ConfiguratorGroup group = groupTitled(ctx, title);
            ctx.require("the group '" + title + "' is in the Inspector: " + groupTitles(ctx),
                    group != null);
            if (group.isCollapse()) {
                clickTitle(ctx, title);
            }
        }).settleMs(400).check("'" + title + "' is open", ctx -> {
            ConfiguratorGroup group = groupTitled(ctx, title);
            return group != null && !group.isCollapse();
        });
    }

    private static void fold(ScenarioBuilder s, String title) {
        // ⚠️ Back on screen first: an open group is as tall as its rows, and how far the Inspector has scrolled by now
        // depends on what else the session left open — in a shard after other scenarios, the bar was past the edge
        s.step("bring '" + title + "' back on screen", ctx -> {
            ConfiguratorGroup group = groupTitled(ctx, title);
            if (group != null && !group.isCollapse()) {
                EsUiTest.scrollToShow(group.label);
            }
        }).settleMs(300);
        s.step("fold '" + title + "' again", ctx -> {
            ConfiguratorGroup group = groupTitled(ctx, title);
            if (group != null && !group.isCollapse()) {
                clickTitle(ctx, title);
            }
        }).settleMs(250);
    }

    /** Scrolls the Inspector so the bar of {@code title} sits in the middle of it. */
    private static void scrollTo(ScenarioBuilder s, String title) {
        s.step("scroll to '" + title + "'", ctx -> {
            ConfiguratorGroup group = groupTitled(ctx, title);
            ctx.require("the group '" + title + "' is in the Inspector: " + groupTitles(ctx),
                    group != null);
            ctx.require("in a scroller", EsUiTest.scrollToShow(group.label));
        }).settleMs(300);
    }

    private static void clickTitle(TestContext ctx, String title) {
        ConfiguratorGroup group = groupTitled(ctx, title);
        ctx.require("the group '" + title + "' is in the Inspector", group != null);
        // ⚠️ Inside the drawn pane, or it fails here: a bar past the bottom still has bounds, and
        // a click at them lands on whatever is drawn there instead — the next group's rows
        float[] at = EsUiTest.clickPointInside(ctx, "the bar of '" + title + "'", group.label,
                EsUiTest.editor(ctx).inspectorView);
        ctx.input().mouseDown(at[0], at[1], 0);
        ctx.input().mouseUp(at[0], at[1], 0);
    }

    private static List<String> rowLabels(TestContext ctx, String title) {
        ConfiguratorGroup group = groupTitled(ctx, title);
        if (group == null) {
            return List.of();
        }
        List<Configurator> rows = new ArrayList<>();
        collect(group, Configurator.class, rows);
        return rows.stream().filter(row -> row != group)
                .map(row -> row.getLabel().getString()).toList();
    }

    // ---- reaching into the Inspector ----

    @Nullable
    private static MovementComponent mover(TestContext ctx) {
        var shown = EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
        if (!(shown instanceof com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector view)) {
            return null;
        }
        for (ESComponent component : view.object().components()) {
            if (component instanceof MovementComponent found) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static PlayerInputComponent playerInput(TestContext ctx) {
        MovementComponent mover = mover(ctx);
        return mover == null || mover.owner() == null ? null
                : mover.owner().getComponent(PlayerInputComponent.class);
    }

    private static List<String> groupTitles(TestContext ctx) {
        return sections(ctx).stream().map(group -> group.getLabel().getString()).toList();
    }

    /** The titles of the sections inside the group titled {@code title}, in order. */
    private static List<String> groupTitlesIn(TestContext ctx, String title) {
        ConfiguratorGroup group = groupTitled(ctx, title);
        if (group == null) {
            return List.of();
        }
        List<ConfiguratorGroup> inner = new ArrayList<>();
        collect(group, ConfiguratorGroup.class, inner);
        return inner.stream()
                .filter(found -> found != group && !(found instanceof ArrayConfiguratorGroup<?>))
                .map(found -> found.getLabel().getString()).toList();
    }

    @Nullable
    private static ConfiguratorGroup groupTitled(TestContext ctx, String title) {
        for (ConfiguratorGroup group : sections(ctx)) {
            if (title.equalsIgnoreCase(group.getLabel().getString())) {
                return group;
            }
        }
        return null;
    }

    /**
     * The Inspector's sections. ⚠️ Not a list row, which LDLib2 builds as a group too: every mode has
     * a "Gameplay Tags" list, and six rows of one name are not six sections sharing a title.
     */
    private static List<ConfiguratorGroup> sections(TestContext ctx) {
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collect(EsUiTest.editor(ctx).inspectorView, ConfiguratorGroup.class, groups);
        return groups.stream().filter(group -> !(group instanceof ArrayConfiguratorGroup<?>)).toList();
    }

    /** The tag list in the group titled {@code title}, or null. */
    @Nullable
    private static GameplayTagContainerConfigurator tagRowIn(TestContext ctx, String title) {
        ConfiguratorGroup group = groupTitled(ctx, title);
        if (group == null) {
            return null;
        }
        List<GameplayTagContainerConfigurator> rows = new ArrayList<>();
        collect(group, GameplayTagContainerConfigurator.class, rows);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** What that list shows, row by row — what the author reads. */
    private static List<String> tagsIn(TestContext ctx, String title) {
        GameplayTagContainerConfigurator row = tagRowIn(ctx, title);
        if (row == null) {
            return List.of();
        }
        List<GameplayTagConfigurator> pickers = new ArrayList<>();
        collect(row, GameplayTagConfigurator.class, pickers);
        return pickers.stream().map(picker -> String.valueOf(picker.getValue())).toList();
    }

    @Nullable
    private static MovementMode walkingMode(TestContext ctx) {
        MovementComponent mover = mover(ctx);
        return mover == null ? null : mover.findMode(MovementModes.WALKING);
    }

    /**
     * The row labelled {@code label} <b>inside the group titled {@code title}</b>, or null.
     *
     * <p>⚠️ Inside the group, never anywhere in the Inspector: a folded group keeps its rows in the
     * element tree, so a search over the whole pane would find "Swim Speed" wherever it lives and
     * every assertion about <i>which</i> group owns it would be vacuous — which is the entire point
     * of this scenario.
     */
    @Nullable
    private static Configurator rowIn(TestContext ctx, String title, String label) {
        ConfiguratorGroup group = groupTitled(ctx, title);
        if (group == null) {
            return null;
        }
        List<Configurator> rows = new ArrayList<>();
        collect(group, Configurator.class, rows);
        for (Configurator row : rows) {
            if (row != group && label.equalsIgnoreCase(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    private static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }
}
