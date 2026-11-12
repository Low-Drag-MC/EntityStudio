package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.gui.editor.configurator.NavCapabilitySetAccessor;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>A body's capabilities are a checkbox each</b> (doc 50 §5.10): the nav mover's Capabilities group has one per
 * registered capability, and pressing one gives the body the capability or takes it away — read off the component,
 * not the widget — and undo puts it back.
 */
@LDLRegisterClient(
        name = "es_nav_capabilities",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NavCapabilitiesScenario implements UIScenario {

    private static final String SUBJECT = "NavSubject";
    /** Registered by this scenario, as an add-on would: there for the rest of the client's run, ticked by nobody. */
    private static final String ADD_ON = "entitystudio:uitest_glide";

    private static final String OPEN_DOORS = "#" + NavCapabilitySetAccessor.toggleId(NavCapabilities.OPEN_DOORS.id());
    private static final String SWIM = "#" + NavCapabilitySetAccessor.toggleId(NavCapabilities.SWIM.id());

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "navigation")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.collapseView(
                s,
                "the Hierarchy, so the whole component is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView,
                ctx -> EsUiTest.editor(ctx).inspectorView);
        s.settleMs(600)
                .step("an object with a nav mover, selected", ctx -> {
                    // a capability an add-on registers, with no name in the lang files — what the panel shows for one
                    NavCapabilities.register(ADD_ON);
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject subject = new ESObject(SUBJECT);
                    root.addChild(subject);
                    ESComponent created = ESComponents.create(NavMoverComponent.TYPE);
                    ctx.require("the nav mover exists", created != null);
                    subject.addComponent(created);
                    EsUiTest.editor(ctx).onObjectSelected(subject);
                })
                .settleMs(500)
                // a component's group comes up folded; its bar's title is the fold control
                .click("#es_component_label_" + NavMoverComponent.TYPE)
                .settleMs(400)
                .waitUntil("the capability checkboxes came up", ctx -> {
                    var boxes =
                            EsUiTest.descendantsWithIdPrefix(EsUiTest.editor(ctx).inspectorView, "es_nav_capability_");
                    return !boxes.isEmpty() && boxes.get(0).getSizeWidth() > 0;
                });

        s.check("a checkbox for every registered capability", ctx -> {
                    int boxes = EsUiTest.descendantsWithIdPrefix(
                                    EsUiTest.editor(ctx).inspectorView, "es_nav_capability_")
                            .size();
                    ctx.log(boxes + " checkboxes, " + NavCapabilities.all().size() + " capabilities");
                    return boxes == NavCapabilities.all().size();
                })
                // a capability with no name in the lang files is shown by its id, never by a raw lang key
                .check("named in the lang files, or by its id", ctx -> {
                    List<String> labels = new ArrayList<>();
                    for (UIElement box : EsUiTest.descendantsWithIdPrefix(
                            EsUiTest.editor(ctx).inspectorView, "es_nav_capability_")) {
                        UIElement row = box;
                        while (row != null && !(row instanceof BooleanConfigurator)) {
                            row = row.getParent();
                        }
                        labels.add(
                                row == null
                                        ? "?"
                                        : ((BooleanConfigurator) row).getLabel().getString());
                    }
                    ctx.log("labels " + labels);
                    return labels.contains("Can Open Doors")
                            && labels.contains(ADD_ON)
                            && labels.stream().noneMatch(l -> l.startsWith("es."));
                })
                .check("ticked as vanilla's ground navigation: passes doors, swims, climbs, opens nothing", ctx -> {
                    NavMoverComponent mover = mover(ctx);
                    return mover.hasCapability(NavCapabilities.PASS_DOORS)
                            && mover.hasCapability(NavCapabilities.SWIM)
                            && mover.hasCapability(NavCapabilities.CLIMB)
                            && !mover.hasCapability(NavCapabilities.OPEN_DOORS);
                })
                .screenshot("nav_capabilities")
                .click(OPEN_DOORS)
                .settleMs(200)
                .check("pressing Can Open Doors gave the body the capability", ctx -> mover(ctx)
                        .hasCapability(NavCapabilities.OPEN_DOORS))
                .click(SWIM)
                .settleMs(200)
                .check("pressing Can Swim took swimming away, and only that", ctx -> {
                    NavMoverComponent mover = mover(ctx);
                    ctx.log("capabilities " + Integer.toBinaryString(mover.capabilities()));
                    return !mover.hasCapability(NavCapabilities.SWIM)
                            && mover.hasCapability(NavCapabilities.CLIMB)
                            && mover.hasCapability(NavCapabilities.OPEN_DOORS);
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check(
                        "undo gives swimming back",
                        ctx -> mover(ctx).hasCapability(NavCapabilities.SWIM)
                                && mover(ctx).hasCapability(NavCapabilities.OPEN_DOORS));
    }

    private static NavMoverComponent mover(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject subject = root == null ? null : root.findByName(SUBJECT);
        NavMoverComponent mover = subject == null ? null : subject.getComponent(NavMoverComponent.class);
        if (mover == null) {
            throw new IllegalStateException("no nav mover on the subject");
        }
        return mover;
    }
}
