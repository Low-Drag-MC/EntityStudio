package com.lowdragmc.entitystudio.client.debug.statetree;

import com.lowdragmc.entitystudio.client.debug.DebugClient;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.ElementKind;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Frame;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTrace;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDebugSource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeEditorView;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeTexts;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeWidgets;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugCommands;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeReading;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * A state tree, debugged (doc 55): Unreal's StateTree debugger as one tab of the debugger window. The tree in the state
 * tree editor, read only, lit by the body's run (its yellow rings), and under the States view the Debugger tab: the
 * timeline of the run and what the tick looked at did. A toolbar steps through it (Unreal's Previous / Next Frame and
 * State Change, ←/→ and Ctrl+←/→), follows it live, forgets it, and at a breakpoint resumes or steps the frozen world
 * on.
 *
 * <pre>
 * ┌ |◀ ◀ ▶ ▶|  ● Live  Clear │ tree ▾ │ Running · Root.Combat.Attack · 1.2s ────────────────────────────────────┐
 * ├ ⏸ Stopped at a breakpoint: Entered 'Root.Combat.Attack' …                     (while it waits)  [Resume] [Step] ┤
 * ├ Outliner ┬ States (rings, task marks, breakpoint dots) ─────────────────────────┬ Details ─────────────────┤
 * │          ├ Debugger: timeline ─────────────────────────────────────────────────┤                          │
 * │          │ [Root.Intro   ][Root.Combat.Chase      ][Root.Combat.Attack] ◆        │                          │
 * │          │ ▾ Tick State Tree  ▾ Tick Tasks  ✔ Attack Montage …                  │                          │
 * └──────────┴──────────────────────────────────────────────────────────────────────┴──────────────────────────┘
 * </pre>
 *
 * <p>The run is the server's: everything here comes from its readings ({@link StateTreeReading}), recorded from the
 * tab's first sight until it closes ({@link StateTreeDebugCommands#RECORD} held every second,
 * {@link StateTreeDebugCommands#STOP} on closing) and kept on this side for scrubbing back. Its breakpoints are the
 * server's, shared with any other debugger on the run. The document is this section's own copy of the asset, read from
 * the body's library; nothing here reaches the asset.
 */
public final class StateTreeDebugSection extends UIElement
        implements DebugSection, StateTreeDebugSource, StateTreeTimelineView.Host {

    /** How often the recording is held on to while the tab is open, in client ticks; the server lets ten seconds go. */
    private static final int RECORD_EVERY_TICKS = 20;
    /** How long a breakpoint toggled here is shown as asked before the server's word on it is taken (a refusal's). */
    private static final long PENDING_MS = 2000;

    private static final String MAIN = "";

    private final DebugContext<StateTreeComponent> context;
    private final StateTreeDebugHistory history = new StateTreeDebugHistory();
    private final StateTreeTimelineView timeline = new StateTreeTimelineView(this);
    private final StateTreeFrameEventsView events = new StateTreeFrameEventsView();
    /** The tick the events are of — hidden while there is none: the events say "nothing recorded" once, not twice. */
    private final Label eventsHeader = new Label();

    private final UIElement body = new UIElement();
    /** Unreal's Debugger tab: the timeline over the tick's events — docked under the States view, or alone without one. */
    private final UIElement debugger = new UIElement();

    private final View debuggerPane;
    private final Label message = new Label();
    private final Selector<String> treePicker = new Selector<>();
    private final UIElement banner = new UIElement();
    private final Label bannerText = new Label();

    private long scrubTick;
    private boolean live = true;
    /** The recording held for this tab — by its id, the same across the tab's sections built again ({@link DebugContext#id()}). */
    private final DebugClient.Held recording;
    /** The timeline's rows its height was last laid out for. */
    private int timelineRows = -1;
    /**
     * Breakpoints toggled here the server has not said yet → what was asked, and when. The server's set is the truth
     * (shared by every debugger looking at the run); this only bridges the reading or two before it says so.
     */
    private final Map<StateTreeTrace.Breakpoint, Pending> pending = new HashMap<>();

    private long lastHitSeq;
    private boolean wasStepped;
    /** The number of the last reading taken into the history. */
    private long lastReading;

    private record Pending(boolean on, long askedMs) {}

    /** The tree shown: {@link #MAIN} for the body's own, else a linked asset its run went into. */
    private String picked = MAIN;

    private List<String> pickable = List.of(MAIN);
    private int pickableVersion = -1;

    @Nullable
    private StateTreeEditorView editor;

    @Nullable
    private StateTreeDocument document;

    @Nullable
    private String openedRef;

    @Nullable
    private CompoundTag openedPayload;

    private boolean opened;
    private final Map<UUID, StateTreeEditorNode<?>> nodes = new HashMap<>();
    /** Each task's last word at the tick looked at, worked out once per history change and tick. */
    private Map<UUID, StateTreeRunStatus> taskStatuses = Map.of();

    private int statusesVersion = -1;
    private long statusesTick = Long.MIN_VALUE;
    private int eventsVersion = -1;
    private long eventsTick = Long.MIN_VALUE;

    public StateTreeDebugSection(DebugContext<StateTreeComponent> context) {
        this.context = context;
        setId("es_st_debugger");
        layout(l -> l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN));
        body.layout(l -> l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN));

        debugger.layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));
        timeline.layout(l -> l.height(timeline.preferredHeight()));
        // the pane's width — a line in the column — clipped there and rolling on hover
        eventsHeader.textStyle(style -> style.textColor(0xFFB0B0B0)
                .adaptiveWidth(false)
                .textWrap(TextWrap.HOVER_ROLL)
                .textAlignVertical(Vertical.CENTER));
        eventsHeader.setOverflowVisible(false);
        eventsHeader.layout(l -> l.height(11).paddingHorizontal(3).widthPercent(100));
        eventsHeader.bindDataSource(SupplierDataSource.of(this::eventsHeaderText));
        eventsHeader.setId("es_st_debugger_events_tick");
        eventsHeader.setDisplay(false);
        events.layout(l -> l.widthPercent(100).flex(1));
        debugger.addChildren(timeline, eventsHeader, events);
        debugger.setFocusable(true);
        debugger.addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        debuggerPane = new View("es.state_tree.debugger.pane", Icons.INFORMATION);
        debuggerPane.addChild(debugger);

        // a sentence or two: wrapped in the pane
        message.textStyle(style -> style.textColor(0xFF9A9A9A)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textWrap(TextWrap.WRAP));
        message.layout(l -> l.paddingAll(3).widthPercent(100));
        addChildren(toolbar(), banner(), body);
        // held from the tab's opening, in front or not, until it closes: a run stopped at a breakpoint stays stopped
        // while another tab of the body is looked at. And from the section's building, so a tab building its sections
        // again hands its hold from the old to the new without letting go
        recording =
                DebugClient.hold(context.address(), StateTreeDebugCommands.RECORD, context.id(), RECORD_EVERY_TICKS);
    }

    // ------------------------------------------------------------------------------------------------- toolbar

    private UIElement toolbar() {
        UIElement bar = new UIElement().layout(l -> {
            l.widthPercent(100);
            l.height(16);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
        });
        bar.setFocusable(true);
        bar.addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        // the editor's transport icons, as the clip and montage editors' (TransportBar) — not glyphs in the font
        bar.addChildren(
                transport(
                        "es_st_debugger_previous_change",
                        ESIcons.TRANSPORT_TO_START,
                        "es.state_tree.debugger.previous_change.tips",
                        () -> scrubTo(history.previousChange(scrubTick))),
                transport(
                        "es_st_debugger_previous_frame",
                        ESIcons.TRANSPORT_STEP_BACK,
                        "es.state_tree.debugger.previous_frame.tips",
                        () -> scrubTo(history.previousFrame(scrubTick))),
                transport(
                        "es_st_debugger_next_frame",
                        ESIcons.TRANSPORT_STEP_FORWARD,
                        "es.state_tree.debugger.next_frame.tips",
                        () -> scrubTo(history.nextFrame(scrubTick))),
                transport(
                        "es_st_debugger_next_change",
                        ESIcons.TRANSPORT_TO_END,
                        "es.state_tree.debugger.next_change.tips",
                        () -> scrubTo(history.nextChange(scrubTick))));
        Button follow = button("es_st_debugger_live", "", "es.state_tree.debugger.live.tips", () -> {
            live = !live;
            if (live) {
                scrubTick = history.nowTick();
            }
        });
        boolean[] saidLive = {false};
        follow.setText(liveText(false));
        follow.addEventListener(UIEvents.TICK, e -> {
            if (live != saidLive[0]) {
                saidLive[0] = live;
                follow.setText(liveText(live));
            }
        });
        Button clear = button("es_st_debugger_clear", "", "es.state_tree.debugger.clear.tips", () -> {
            history.clear();
            live = true;
        });
        clear.setText(Component.translatable("es.state_tree.debugger.clear"));
        bar.addChildren(follow, clear);

        treePicker.setCandidateUIProvider(UIElementProvider.text(StateTreeDebugSection::treeLabel));
        treePicker.setCandidates(pickable);
        treePicker.setSelected(MAIN, false);
        treePicker.setOnValueChanged(value -> picked = value == null ? MAIN : value);
        treePicker.layout(l -> l.width(90).height(14));
        treePicker.setDisplay(false);
        treePicker.setId("es_st_debugger_tree");
        bar.addChild(treePicker);

        // the active states' path: what the bar has left, clipped there and rolling on hover
        Label status = StateTreeWidgets.fit(new Label());
        status.setId("es_st_debugger_status");
        status.bindDataSource(SupplierDataSource.of(this::statusText));
        status.textStyle(style -> style.textColor(0xFFE0E0E0).textAlignVertical(Vertical.CENTER));
        status.layout(l -> l.heightPercent(100));
        bar.addChild(status);
        return bar;
    }

    /**
     * The breakpoint's bar, under the toolbar while the run waits at one: what it stopped at, and Resume and Step at its
     * end. A line of its own: on the toolbar it took the room of the active states' path, which it says again.
     */
    private UIElement banner() {
        banner.setId("es_st_debugger_breakpoint");
        banner.layout(l -> {
            l.widthPercent(100);
            l.height(16);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(3);
        });
        banner.style(style -> style.backgroundTexture(new ColorRectTexture(0xC0602020)));
        // a breakpoint's element can have a long name: what the bar has left, clipped there and rolling on hover
        StateTreeWidgets.fit(bannerText);
        bannerText.textStyle(style -> style.textColor(0xFFFFFFFF).textAlignVertical(Vertical.CENTER));
        bannerText.layout(l -> l.heightPercent(100));
        Button resume = button(
                "es_st_debugger_resume",
                "",
                "es.state_tree.debugger.resume.tips",
                () -> DebugClient.command(context.address(), StateTreeDebugCommands.RESUME, Unit.INSTANCE));
        resume.setText(Component.translatable("es.state_tree.debugger.resume"));
        Button frame = button(
                "es_st_debugger_step",
                "",
                "es.state_tree.debugger.step.tips",
                () -> DebugClient.command(context.address(), StateTreeDebugCommands.STEP, Unit.INSTANCE));
        frame.setText(Component.translatable("es.state_tree.debugger.step"));
        banner.addChildren(bannerText, resume, frame);
        banner.setDisplay(false);
        return banner;
    }

    /** The Live button's words: a red dot while it follows the run, a hollow one while somebody looks back. */
    private static Component liveText(boolean live) {
        return Component.literal(live ? "● " : "○ ")
                .withColor(live ? 0xFF4040 : 0x909090)
                .append(Component.translatable("es.state_tree.debugger.live"));
    }

    private static Button button(String id, String glyph, String tips, Runnable action) {
        Button button = new Button();
        button.setText(glyph, false);
        button.setOnClick(e -> action.run());
        button.setId(id);
        button.style(style -> style.tooltips(Component.translatable(tips)));
        button.textStyle(style -> style.adaptiveWidth(true));
        return StateTreeWidgets.rigid(button);
    }

    /** A transport button: its icon, recoloured by the theme to suit the button face. */
    private static Button transport(String id, IGuiTexture icon, String tips, Runnable action) {
        Button button = StateTreeWidgets.iconButton(icon, tips, 14, e -> action.run());
        button.setId(id);
        return button;
    }

    /** {@code null} too: the selector draws its value before one is chosen, while it is being set up. */
    private static Component treeLabel(@Nullable String ref) {
        return ref == null || ref.isEmpty()
                ? Component.translatable("es.state_tree.debugger.main_tree")
                : Component.literal(DebugText.shortId(ref));
    }

    /** Unreal's stepping keys, matched by its view before anything else and always taken (§2.5). */
    private void onKeyDown(UIEvent event) {
        if (event.keyCode == GLFW.GLFW_KEY_LEFT) {
            scrubTo(event.isCtrlDown() ? history.previousChange(scrubTick) : history.previousFrame(scrubTick));
            event.stopPropagation();
        } else if (event.keyCode == GLFW.GLFW_KEY_RIGHT) {
            scrubTo(event.isCtrlDown() ? history.nextChange(scrubTick) : history.nextFrame(scrubTick));
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------------------------------------- what is said

    private Component statusText() {
        StateTreeDebugSnapshot snapshot = history.latest();
        Component run = StateTreeDebugTexts.runStatus(snapshot);
        if (snapshot == null) {
            return run;
        }
        List<Frame> frames = frames();
        String path = StateTreeDebugHistory.path(frames);
        StringBuilder text = new StringBuilder(run.getString());
        if (!path.isEmpty()) {
            text.append(" · ").append(path);
            Element leaf = leaf(frames);
            long in = leaf == null || leaf.id() == null ? -1 : ticksInState(leaf.id());
            if (in >= 0) {
                text.append(" · ").append(StateTreeDebugSource.inState(in));
            }
        }
        if (!live) {
            long behind = history.nowTick() - scrubTick;
            text.append("   ⏪ ").append(StateTreeDebugTexts.seconds(scrubTick)).append("s");
            if (behind > 0) {
                text.append(" (−").append(StateTreeDebugTexts.seconds(behind)).append("s)");
            }
        }
        if (snapshot.since() < 0) {
            text.append("   ")
                    .append(Component.translatable("es.state_tree.debugger.starting")
                            .getString());
        }
        return Component.literal(text.toString());
    }

    /** The tick the events are of; read only while there is one, the header hidden else ({@link #refreshEvents}). */
    private Component eventsHeaderText() {
        long tick = shownEventsTick();
        return tick == Long.MIN_VALUE
                ? Component.empty()
                : Component.translatable("es.state_tree.debugger.events_at", tick, StateTreeDebugTexts.seconds(tick));
    }

    @Nullable
    private static Element leaf(List<Frame> frames) {
        for (int f = frames.size() - 1; f >= 0; f--) {
            List<Element> states = frames.get(f).states();
            if (!states.isEmpty()) {
                return states.getLast();
            }
        }
        return null;
    }

    /** The active states at the moment looked at: the server's now while live, the history's at the tick scrubbed to. */
    private List<Frame> frames() {
        StateTreeDebugSnapshot snapshot = history.latest();
        if (live) {
            return snapshot == null ? List.of() : snapshot.active();
        }
        return history.activeAt(scrubTick);
    }

    // ------------------------------------------------------------------------------------------------- DebugSection

    @Override
    public UIElement element() {
        return this;
    }

    @Override
    public boolean fills() {
        return true;
    }

    @Override
    public void update() {
        StateTreeComponent component = context.local();
        StateTreeDebugSnapshot snapshot = context.reading(StateTreeReading.INSTANCE);
        // every reading that arrived, in order: after a frame this client did not draw there are several, and the
        // history given the newest alone would have a hole where the ones before it were
        boolean fresh = false;
        for (DebugReceiver.NumberedReport arrived : context.readingsAfter(lastReading)) {
            lastReading = arrived.number();
            StateTreeDebugSnapshot reading = arrived.report().get(StateTreeReading.INSTANCE);
            if (reading != null) {
                history.accept(reading);
                fresh = true;
            }
        }
        fresh &= snapshot != null;
        refreshPickable(snapshot);
        String ref = picked.isEmpty()
                ? (snapshot != null ? snapshot.tree() : component == null ? null : component.getStateTree())
                : picked;
        openTree(component, ref);
        if (fresh) {
            // after the tree is open, so a breakpoint's state can be selected in it
            followHit(snapshot);
        }
        if (snapshot != null) {
            settlePending(snapshot, System.currentTimeMillis());
        }
        if (live) {
            scrubTick = history.nowTick();
        }
        refreshEvents();
        int rows = history.executions().size();
        if (rows != timelineRows) {
            timelineRows = rows;
            timeline.layout(l -> l.height(timeline.preferredHeight()));
        }
        // the world held by this run's breakpoint, or by a step from one: Resume and Step stay while it waits
        boolean stopped = snapshot != null && (snapshot.hitSeq() != 0 || snapshot.frozen());
        boolean stepped = stopped && snapshot.hitSeq() == 0;
        if (stepped && !wasStepped) {
            bannerText.setText(Component.translatable("es.state_tree.debugger.stepped"));
        }
        wasStepped = stepped;
        if (stopped != banner.isDisplayed()) {
            banner.setDisplay(stopped);
        }
    }

    /**
     * A breakpoint the server stopped at, looked at once: the moment of it, its row in the events, and its state selected
     * in the States view, as Unreal's {@code SStateTreeDebuggerView::OnBreakpointHit}.
     */
    private void followHit(StateTreeDebugSnapshot snapshot) {
        if (snapshot.hitSeq() == 0) {
            lastHitSeq = 0;
            return;
        }
        if (snapshot.hitSeq() == lastHitSeq) {
            return;
        }
        Event hit = history.eventNumbered(snapshot.hitSeq());
        if (hit == null) {
            return;
        }
        lastHitSeq = snapshot.hitSeq();
        live = false;
        scrubTick = hit.tick();
        refreshEvents();
        events.select(hit.seq());
        bannerText.setText(Component.translatable("es.state_tree.debugger.stopped", StateTreeDebugTexts.full(hit)));
        UUID state = stateOf(hit.element());
        if (editor != null && state != null) {
            editor.revealState(state);
        }
    }

    /** The state an element is of: itself, or the state whose task or transition it is. */
    @Nullable
    private UUID stateOf(@Nullable Element element) {
        if (element == null || element.id() == null) {
            return null;
        }
        if (element.kind() == ElementKind.STATE) {
            return element.id();
        }
        if (document == null) {
            return null;
        }
        UUID id = element.id();
        UUID[] found = new UUID[1];
        document.data().forEachState(state -> {
            if (found[0] == null && owns(state, id)) {
                found[0] = state.id;
            }
        });
        return found[0];
    }

    private static boolean owns(StateTreeEditorState state, UUID id) {
        for (StateTreeEditorNode<?> node : state.tasks) {
            if (node != null && id.equals(node.id)) {
                return true;
            }
        }
        if (state.singleTask != null && id.equals(state.singleTask.id)) {
            return true;
        }
        for (StateTreeEditorTransition transition : state.transitions) {
            if (id.equals(transition.id)) {
                return true;
            }
        }
        return false;
    }

    /** A breakpoint toggled here goes by the server's word once it has said it, or had long enough to (a refusal). */
    private void settlePending(StateTreeDebugSnapshot snapshot, long now) {
        if (!pending.isEmpty()) {
            pending.entrySet()
                    .removeIf(entry -> snapshot.breakpoints().contains(entry.getKey())
                                    == entry.getValue().on()
                            || now - entry.getValue().askedMs() > PENDING_MS);
        }
    }

    /** The trees to pick from: the body's own, and each linked asset its active states went into. */
    private void refreshPickable(@Nullable StateTreeDebugSnapshot snapshot) {
        if (pickableVersion == history.version()) {
            return;
        }
        pickableVersion = history.version();
        List<String> now = new ArrayList<>();
        now.add(MAIN);
        if (snapshot != null) {
            for (StateTreeDebugHistory.Change change : history.changes()) {
                addAssets(now, change.frames(), snapshot.tree());
            }
            addAssets(now, snapshot.active(), snapshot.tree());
        }
        if (!now.equals(pickable)) {
            pickable = List.copyOf(now);
            treePicker.setCandidates(pickable);
            if (!pickable.contains(picked)) {
                picked = MAIN;
            }
            treePicker.setSelected(picked, false);
        }
        treePicker.setDisplay(pickable.size() > 1);
    }

    private static void addAssets(List<String> into, List<Frame> frames, String main) {
        for (Frame frame : frames) {
            if (!frame.asset().equals(main) && !into.contains(frame.asset())) {
                into.add(frame.asset());
            }
        }
    }

    /**
     * Opens {@code ref}'s document in the state tree editor, read only, and again when the asset was saved since, so
     * the rings never sit on states that are gone.
     *
     * <p>Remembered as opened even when it failed, against what was asked: a tree that cannot be read is not read again
     * every frame, and is tried again when its asset changes.
     */
    private void openTree(@Nullable StateTreeComponent component, @Nullable String ref) {
        CompoundTag payload = null;
        var owner = component == null ? null : component.owner();
        var tree = owner == null ? null : owner.tree();
        if (tree != null && ref != null && !ref.isEmpty()) {
            payload = tree.assets().get(ESAssetKinds.STATE_TREE, ref);
        }
        if (opened && Objects.equals(ref, openedRef) && payload == openedPayload) {
            return;
        }
        opened = true;
        openedRef = ref;
        openedPayload = payload;
        closeEditor();
        if (payload == null) {
            // the run is still there to follow on the timeline, only no tree to light
            message.setText(Component.translatable(
                    ref == null || ref.isEmpty() ? "es.state_tree.debugger.no_tree" : "es.state_tree.debugger.no_asset",
                    ref == null ? "" : DebugText.shortId(ref)));
            body.addChildren(message, debugger);
            return;
        }
        try {
            document = StateTreeDocument.fromPayload(payload, false, ref);
            editor = StateTreeEditorView.debugView(document, this);
            editor.layout(l -> l.widthPercent(100).flex(1));
            indexNodes(document.data());
            body.addChild(editor);
            editor.dockBelowStates(debuggerPane);
            debuggerPane.addChild(debugger);
        } catch (RuntimeException e) {
            WarnOnce.warn("debug-state-tree-open-" + ref, "the debugger could not open the state tree {}: {}", ref, e);
            closeEditor();
            message.setText(Component.translatable("es.state_tree.debugger.no_asset", DebugText.shortId(ref)));
            body.addChildren(message, debugger);
        }
    }

    private void closeEditor() {
        debugger.removeSelf();
        debuggerPane.removeSelf();
        body.clearAllChildren();
        editor = null;
        document = null;
        nodes.clear();
    }

    /** Every node of the tree by id — what the events name a node by, for its description. */
    private void indexNodes(StateTreeEditorData data) {
        nodes.clear();
        data.evaluators.forEach(this::index);
        data.globalTasks.forEach(this::index);
        data.forEachState(state -> {
            state.enterConditions.forEach(this::index);
            state.tasks.forEach(this::index);
            index(state.singleTask);
            state.considerations.forEach(this::index);
            for (StateTreeEditorTransition transition : state.transitions) {
                transition.conditions.forEach(this::index);
            }
        });
    }

    private void index(@Nullable StateTreeEditorNode<?> node) {
        if (node != null) {
            nodes.put(node.id, node);
        }
    }

    /** What the editor calls a node: the title its chip shows, over its defaults (Unreal's debug info provider). */
    @Nullable
    private Component description(UUID node) {
        StateTreeEditorNode<?> found = nodes.get(node);
        return found == null || document == null ? null : StateTreeTexts.nodeTitle(document.data(), found);
    }

    /** The tick whose events are shown: the last at or before the one looked at that had any. */
    private long shownEventsTick() {
        int at = history.spanIndexAt(scrubTick);
        return at < 0 ? Long.MIN_VALUE : history.spans().get(at).tick();
    }

    private void refreshEvents() {
        long tick = shownEventsTick();
        if (tick == eventsTick && history.version() == eventsVersion) {
            return;
        }
        eventsTick = tick;
        eventsVersion = history.version();
        eventsHeader.setDisplay(tick != Long.MIN_VALUE);
        if (tick == Long.MIN_VALUE) {
            events.showNothingRecorded();
        } else {
            events.show(history.eventsAt(tick), this::description);
        }
    }

    @Override
    public void dispose() {
        // let go on the next tick, not ten seconds on: breakpoints armed with no tab to show them would freeze the
        // world for nobody. Unless the tab is only building its sections again, and holds on at once
        ComponentAddress address = context.address();
        UUID tab = context.id();
        recording.release(() -> DebugClient.command(address, StateTreeDebugCommands.STOP, tab));
        closeEditor();
    }

    // ------------------------------------------------------------------------------------------ the editor's source

    @Override
    public boolean isStateActive(UUID state) {
        return StateTreeDebugHistory.isActive(frames(), state);
    }

    @Override
    public long ticksInState(UUID state) {
        if (!isStateActive(state)) {
            return -1;
        }
        return history.ticksInState(state, live ? history.nowTick() : scrubTick);
    }

    @Nullable
    @Override
    public StateTreeRunStatus taskStatus(UUID task) {
        long tick = live ? history.nowTick() : scrubTick;
        if (statusesVersion != history.version() || statusesTick != tick) {
            statusesVersion = history.version();
            statusesTick = tick;
            taskStatuses = history.taskStatusesAt(tick);
        }
        return taskStatuses.get(task);
    }

    @Override
    public boolean hasBreakpoint(UUID element, StateTreeTrace.Breakpoint.Type type) {
        StateTreeTrace.Breakpoint breakpoint = new StateTreeTrace.Breakpoint(type, element);
        Pending asked = pending.get(breakpoint);
        if (asked != null) {
            return asked.on();
        }
        StateTreeDebugSnapshot latest = history.latest();
        return latest != null && latest.breakpoints().contains(breakpoint);
    }

    /** One breakpoint asked of the server — the run's set is shared with any other debugger looking at it. */
    @Override
    public void toggleBreakpoint(UUID element, StateTreeTrace.Breakpoint.Type type) {
        StateTreeTrace.Breakpoint breakpoint = new StateTreeTrace.Breakpoint(type, element);
        boolean on = !hasBreakpoint(element, type);
        pending.put(breakpoint, new Pending(on, System.currentTimeMillis()));
        DebugClient.command(
                context.address(),
                StateTreeDebugCommands.BREAKPOINT,
                new StateTreeDebugCommands.Toggle(breakpoint, on));
    }

    // ---------------------------------------------------------------------------------------- the timeline's host

    @Override
    public StateTreeDebugHistory history() {
        return history;
    }

    @Override
    public long scrubTick() {
        return scrubTick;
    }

    /** Looks at {@code tick}, the live view no longer following (Unreal's steps and scrubs turn auto-scroll off). */
    @Override
    public void scrubTo(long tick) {
        live = false;
        scrubTick = tick;
    }

    @Override
    public boolean live() {
        return live;
    }

    @Override
    public long hitTick() {
        StateTreeDebugSnapshot snapshot = history.latest();
        Event hit = snapshot == null || snapshot.hitSeq() == 0 ? null : history.eventNumbered(snapshot.hitSeq());
        return hit == null ? Long.MIN_VALUE : hit.tick();
    }

    /** For a test: the editor the tree is shown in, or null. */
    @Nullable
    public StateTreeEditorView editorForTests() {
        return editor;
    }

    /** For a test: the timeline. */
    public StateTreeTimelineView timelineForTests() {
        return timeline;
    }

    /** For a test: the events view. */
    public StateTreeFrameEventsView eventsForTests() {
        return events;
    }
}
