package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FxPickers;
import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxSource;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.client.notify.PlaySoundNotify;
import com.lowdragmc.entitystudio.client.notify.PreviewPhotonFx;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigPropertyType;
import com.lowdragmc.photon.client.fx.timeline.property.ConfigValueType;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyOffsetHandle;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.combat.AttackAction;
import com.lowdragmc.entitystudio.runtime.combat.AttackActionTypes;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState;
import com.lowdragmc.entitystudio.runtime.notify.ScriptNotify;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The notify <b>tracks</b> and the typed notify menus — Persona's notify panel, driven the way an
 * author drives it: the {@code +} beside Notifies, a double-clicked header, the right-click menus.
 *
 * <p>Split from {@code es_clip_authoring}, which places, drags, resizes and fires one notify. This
 * one is about the rows the notifies stand on and the types they can be, and every step goes
 * through the screen, because the previous shape of this panel had a {@code +} that added a
 * notify instead of a track and a header nobody could rename — neither of which any test that
 * called the document directly could have noticed.
 *
 * <ul>
 *   <li>the group's {@code +} adds a <b>track</b>, named {@code 2}, and opens its header for renaming;</li>
 *   <li>the header is double-clicked into a text box; Enter commits, Escape reverts, undo is one entry;</li>
 *   <li>empty lane space offers <b>Add Notify...</b> / <b>Add Notify State...</b>, each listing the
 *       types that may sit on a <i>clip</i> — and never a Montage Notify, because its type says so;</li>
 *   <li>a placed notify shows its type, its own fields and Trigger Settings in Details, and can be
 *       <b>replaced</b> with another type in place, its name carried over;</li>
 *   <li>removing an occupied track takes its notifies, inserting a track moves them down, and the
 *       file carries the tracks by name.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_notify_tracks", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class NotifyTrackScenario implements UIScenario {

    private static final String COPY_FILE = "copy_file";
    private static final String COPY_PATH = "copy_path";
    private static final String NOTIFIES_BEFORE = "notifies_before";
    private static final String PLACED_ID = "placed_id";
    /** Where the window is placed: inside any clip {@link #longest} picks, clear of its start. */
    private static final float PLACE_AT = 0.5f;
    private static final String RENAMED = "Swing";
    /** A sound no UI click makes, so what the engine is asked for can be told from the buttons pressed to ask. */
    private static final String PROBE_SOUND = "minecraft:entity.experience_orb.pickup";
    /** The user's test effect: {@code ldlib2/assets/photon/fx/test.fx}, fifty ticks of particles. */
    private static final String TEST_FX = "photon:test";
    private static final String CLEAN_AT = "clean_at";
    private static final String FRAME_CLEAN = "frame_clean_pass";
    private static final String FRAME_WITH = "frame_with_particles";
    private static final String FRAME_HELD = "frame_held_before_particles";
    private static final String SECOND_ID = "second_id";
    private static final String HISTORY_BEFORE = "history_before";
    private static final String DRAGGED_TO = "dragged_to";
    /** The attack volume's own numbers before the gizmo's scale handle is dragged. */
    private static final String SHAPE_RADIUS = "shape_radius";
    private static final String SHAPE_HALF_HEIGHT = "shape_half_height";
    private static final String DRIVE_HISTORY = "drive_history";
    private static final String DRIVE_OBJECT = "drive_object";
    private static final String DRIVE_SLOT = "drive_slot";
    private static final String DRIVE_LAST = "drive_last";
    private static final String TIME_BEFORE = "time_before";
    private static final String PAIR_BEFORE = "pair_before";
    private static final String BOX_FROM = "box_from";
    private static final String BOX_TO = "box_to";
    private static final String WINDOW_ID = "window_id";
    private static final String WINDOW_BEFORE = "window_before";
    private static final String REBUILDS_AT = "rebuilds_at";
    private static final String SCRUB_WINDOW_ID = "scrub_window_id";
    private static final String SCRUB_AT = "scrub_at";
    private static final String SCRUB_PARTICLES = "scrub_particles";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "clip", "notify").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        // ---- a writable clip to author into
        s.settleMs(800)
                .step("show the cached animation clips", ctx -> ctx.require("the clip panel opened",
                        EsUiTest.openResourceType(ctx, ClipResource.INSTANCE,
                                EsUiTest.cacheProvider(ClipResource.INSTANCE))))
                .settleMs(500)
                .step("copy one into the library and open the copy", ctx -> {
                    var panel = EsUiTest.providerContainer(ctx, ClipResource.INSTANCE);
                    ctx.require("the clip panel is on screen", panel != null);
                    Clip source = longest(panel);
                    ctx.require("there is a cached clip at least a second and a half long", source != null);
                    File target = new File(ClipFiles.defaultSaveDir(), "UiTestNotifyTracks");
                    ctx.put(COPY_FILE, ClipFiles.withExtension(target));
                    IResourcePath copy = ClipProviderContainer.copyTo(source, target);
                    ctx.require("the copy was written", copy != null);
                    ctx.put(COPY_PATH, copy);
                    ((ClipProviderContainer) panel).openForEdit(copy);
                })
                .waitUntil("the copy opened", ctx -> view(ctx) != null);

        // ⚠️ The View options are the EDITOR's settings now (EditorPrefs) and survive the run, so
        // §4c is told what it starts from rather than trusting a default. §8 turns them on itself.
        s.step("start from a known viewport", ctx -> {
            view(ctx).state().setScrubFx(false);
            view(ctx).state().setClearFxOnLoop(false);
        });

        EsUiTest.collapseScene(s, NotifyTrackScenario::view);

        s.waitUntil("the preview resolved a rig", ctx -> view(ctx) != null && view(ctx).preview().skeleton() != null)
                .check("it opened writable", ctx -> view(ctx).state().writable)
                .step("fit the timeline to the clip", ctx -> {
                    view(ctx).timeline().fitToClip();
                    ctx.put(NOTIFIES_BEFORE, doc(ctx).notifies().size());
                });

        // ---- 1. the group's + adds a TRACK — not a notify — and opens it for renaming
        s.check("a fresh clip has one track, named the way Persona names it", ctx -> {
                    List<String> names = doc(ctx).notifyTrackNames();
                    ctx.log("tracks = " + names + ", headers on screen = " + headers(ctx).size());
                    return names.equals(List.of("1")) && headers(ctx).size() == 1;
                })
                .step("press the + beside Notifies", ctx -> EsUiTest.pressIn(ctx, view(ctx).timeline(), "es_clip_add_notifies"))
                .settleMs(400)
                .check("a second track appeared, and no notify did", ctx -> {
                    List<String> names = doc(ctx).notifyTrackNames();
                    ctx.log("tracks = " + names + ", notifies = " + doc(ctx).notifies().size());
                    return names.equals(List.of("1", "2"))
                            && doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE);
                })
                .check("the asset knows the track even while it is empty",
                        ctx -> doc(ctx).toAsset().notifyTrackCount() == 2)
                .check("and the new track's header opened as a text box, focused, holding its name", ctx -> {
                    TextField field = renameField(ctx);
                    ctx.log("rename box: " + (field == null ? "none"
                            : "'" + field.getText() + "', focused " + field.isFocused()));
                    return field != null && field.isFocused() && "2".equals(field.getText());
                });
        typeName(s, "Hands");
        s.settleMs(400)
                .check("Enter named the track and closed the box", ctx -> {
                    List<String> names = doc(ctx).notifyTrackNames();
                    ctx.log("tracks = " + names + ", header 1 reads '" + headerText(ctx, 1) + "'");
                    return names.equals(List.of("1", "Hands")) && renameField(ctx) == null
                            && headerText(ctx, 1).contains("Hands");
                })
                .step("undo twice: the rename, then the add", ctx -> {
                    EsUiTest.editor(ctx).historyView.undo();
                    EsUiTest.editor(ctx).historyView.undo();
                })
                .settleMs(300)
                .check("both are undone", ctx -> {
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames());
                    return doc(ctx).notifyTrackNames().equals(List.of("1"));
                })
                .step("redo both", ctx -> {
                    EsUiTest.editor(ctx).historyView.redo();
                    EsUiTest.editor(ctx).historyView.redo();
                })
                .settleMs(300)
                .check("and both are back", ctx -> doc(ctx).notifyTrackNames().equals(List.of("1", "Hands")));

        // ---- 2. double-click the header to rename; Escape puts the old name back
        EsUiTest.doubleClick(s, "double-click the first track's header", ctx -> headerPoint(ctx, 0));
        s.settleMs(300)
                .check("the header became a text box holding its name", ctx -> {
                    TextField field = renameField(ctx);
                    ctx.log("rename box: " + (field == null ? "none" : "'" + field.getText() + "'"));
                    return field != null && field.isFocused() && "1".equals(field.getText());
                });
        typeName(s, "Feet");
        s.settleMs(400)
                .check("the first track is Feet now", ctx -> {
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames());
                    return doc(ctx).notifyTrackNames().equals(List.of("Feet", "Hands"));
                });
        EsUiTest.doubleClick(s, "double-click the second track's header", ctx -> headerPoint(ctx, 1));
        s.settleMs(300)
                .step("type into it, then press Escape", ctx -> {
                    TextField field = renameField(ctx);
                    ctx.require("the rename box is open", field != null);
                    clickInto(ctx, field);
                    ctx.input().charTyped('X', 0);
                    ctx.require("the box shows the keystroke", "HandsX".equals(field.getText()));
                    ctx.input().keyDown(GLFW.GLFW_KEY_ESCAPE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ESCAPE, 0);
                })
                .settleMs(300)
                .check("Escape kept the old name and closed the box", ctx -> {
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames());
                    return doc(ctx).notifyTrackNames().equals(List.of("Feet", "Hands")) && renameField(ctx) == null;
                });

        // ---- 3. right-click empty lane space: Persona's two submenus, filtered by what may sit on a clip
        EsUiTest.rightClickPoint(s, "right-click empty space on the second track", ctx -> lanePoint(ctx, 1, PLACE_AT));
        s.settleMs(300)
                .check("the menu offers Add Notify..., Add Notify State... and the track operations", ctx -> {
                    List<String> branches = EsUiTest.menuBranches(ctx);
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("branches " + branches + ", leaves " + leaves);
                    return branches.contains("Add Notify...") && branches.contains("Add Notify State...")
                            && leaves.contains("Rename Notify Track") && leaves.contains("Insert Notify Track")
                            && leaves.contains("Remove Notify Track");
                });
        EsUiTest.hoverMenuBranch(s, "open Add Notify...", "Add Notify...");
        s.settleMs(300)
                .check("Add Notify... lists New Notify and Script, and no Montage Notify", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains("New Notify...") && leaves.contains("Script")
                            && leaves.stream().noneMatch(t -> t.contains("Montage"));
                });
        EsUiTest.hoverMenuBranch(s, "open Add Notify State...", "Add Notify State...");
        s.settleMs(300)
                .check("Add Notify State... lists New Notify State, Script State and Attack Window, and no Montage Notify Window", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains("New Notify State...") && leaves.contains("Script State")
                            && leaves.contains(Component.translatable(AttackNotify.TYPE.langKey()).getString())
                            && leaves.stream().noneMatch(t -> t.contains("Montage"));
                });
        EsUiTest.clickMenuLeaf(s, "pick New Notify State...", "New Notify State...");
        s.settleMs(400)
                .check("a window landed on the second track where the menu was opened", ctx -> {
                    ClipDocument.NotifyItem placed = null;
                    for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
                        if (item.track() == 1) {
                            placed = item;
                        }
                    }
                    ctx.log(placed == null ? "nothing on track 1" : "placed '" + placed.label() + "' at "
                            + placed.time() + " for " + placed.duration() + ", type " + placed.type());
                    if (placed == null) {
                        return false;
                    }
                    ctx.put(PLACED_ID, placed.id());
                    return doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1
                            && placed.isState() && Math.abs(placed.time() - PLACE_AT) < 0.1f
                            && Math.abs(placed.duration() - NotifyEvent.MIN_STATE_DURATION) < 1e-4f
                            && NotifyTrackEditor.NEW_NAME.equals(placed.label())
                            && placed.type() == NamedNotifyState.TYPE;
                })
                .check("Details show its Name, its colour, its width, and Trigger Settings without Branching Point", ctx -> {
                    List<String> strings = new ArrayList<>();
                    for (StringConfigurator row : rows(ctx, StringConfigurator.class)) {
                        strings.add(row.textField.getText());
                    }
                    int numbers = rows(ctx, NumberConfigurator.class).size();
                    int booleans = rows(ctx, BooleanConfigurator.class).size();
                    int colours = rows(ctx, com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator.class).size();
                    ctx.log("string rows " + strings + ", number rows " + numbers + ", boolean rows " + booleans
                            + ", colour rows " + colours);
                    String typeName = Component.translatable(NamedNotifyState.TYPE.langKey()).getString();
                    // the type is the group's title, not a text field anyone could type into
                    // Time, Duration, Track, Trigger Weight Threshold — no Trigger Chance for a window
                    // Trigger On Dedicated Server, Trigger On Follower, Fire In Editor (Advanced) — no Branching Point on a clip
                    return !strings.contains(typeName) && strings.contains(NotifyTrackEditor.NEW_NAME)
                            && numbers == 4 && booleans == 3 && colours == 1;
                })
                .step("paint it", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    doc(ctx).setNotifyColor(placed, 0xFF33CC66);
                })
                .check("the colour is the event's, kept by a copy and a round trip", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    var event = placed.toEvent(100f);
                    var back = com.lowdragmc.entitystudio.runtime.asset.NotifyCodec.read(
                            com.lowdragmc.entitystudio.runtime.asset.NotifyCodec.write(event),
                            com.lowdragmc.entitystudio.core.notify.NotifySource.CLIP);
                    ctx.log("colour " + Integer.toHexString(placed.effectiveColor()) + ", copy "
                            + Integer.toHexString(placed.copy().effectiveColor()) + ", file "
                            + Integer.toHexString(back.effectiveColor()));
                    return placed.effectiveColor() == 0xFF33CC66 && placed.copy().effectiveColor() == 0xFF33CC66
                            && back.effectiveColor() == 0xFF33CC66;
                })
                .step("retype its Name in Details, one character at a time", ctx -> {
                    StringConfigurator name = nameRow(ctx);
                    clickInto(ctx, name.textField);
                    clearField(ctx, name.textField);
                    typeInto(ctx, name.textField, RENAMED);
                    ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
                })
                .settleMs(400)
                .check("the notify carries the new name, on the bar and in the document", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    ctx.log("label '" + placed.label() + "'");
                    return RENAMED.equals(placed.label());
                });

        // ---- 3b. a name in use is offered again under Add Notify... — Persona's list of the
        // skeleton's existing notifies, which here is the document's
        EsUiTest.rightClickPoint(s, "right-click empty space on the first track", ctx -> lanePoint(ctx, 0, PLACE_AT + 1f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify... again", "Add Notify...");
        s.settleMs(300)
                .check("the name just typed is offered under Add Notify...", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains(RENAMED);
                });
        EsUiTest.clickMenuLeaf(s, "pick it", RENAMED);
        s.settleMs(400)
                .check("a named notify with that name landed on the first track", ctx -> {
                    ClipDocument.NotifyItem twin = null;
                    for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
                        if (item.track() == 0 && RENAMED.equals(item.label())) {
                            twin = item;
                        }
                    }
                    ctx.log(twin == null ? "nothing named " + RENAMED + " on track 0"
                            : "twin " + twin.type() + " at " + twin.time() + ", state " + twin.isState());
                    return twin != null && twin.type() == NamedNotify.TYPE && !twin.isState()
                            && Math.abs(twin.time() - (PLACE_AT + 1f)) < 0.1f;
                })
                .step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("and it is gone again", ctx -> doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1);

        // ---- 4. Replace with Notify...: the same place, another type, the name carried over
        EsUiTest.rightClickPoint(s, "right-click the window",
                ctx -> lanePoint(ctx, 1, placed(ctx).time() + placed(ctx).duration() / 2f));
        s.settleMs(300)
                .check("a notify's own menu: Delete and the two Replace submenus", ctx -> {
                    List<String> branches = EsUiTest.menuBranches(ctx);
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("branches " + branches + ", leaves " + leaves);
                    return branches.contains("Replace with Notify...") && branches.contains("Replace with Notify State...")
                            && leaves.contains(Component.translatable("es.clip.menu.delete").getString());
                });
        EsUiTest.hoverMenuBranch(s, "open Replace with Notify...", "Replace with Notify...");
        s.settleMs(300)
                .check("it lists the instant types a clip may carry", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains("Script") && leaves.contains("Notify")
                            && leaves.stream().noneMatch(t -> t.contains("Montage"));
                });
        EsUiTest.clickMenuLeaf(s, "pick Script", "Script");
        s.settleMs(400)
                .check("it is a Script notify now: a point, still called Swing, still on its track and time", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    ctx.log("now " + placed.type() + " '" + placed.label() + "' state=" + placed.isState()
                            + " at " + placed.time() + " on track " + placed.track());
                    return placed.instance() instanceof ScriptNotify && !placed.isState()
                            && placed.duration() == 0f && RENAMED.equals(placed.label()) && placed.track() == 1
                            && Math.abs(placed.time() - PLACE_AT) < 0.1f;
                })
                .step("undo the replace", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("undo made it a window again, with the same id", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    return placed != null && placed.type() == NamedNotifyState.TYPE && placed.isState();
                })
                .step("redo it", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .settleMs(300)
                .check("redo made it a Script notify again", ctx -> placed(ctx).instance() instanceof ScriptNotify);

        // ---- 4b. a client-only type, from the menu to the sound engine: Play Sound
        java.util.List<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> heard =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> ear = heard::add;
        String playSound = Component.translatable(PlaySoundNotify.TYPE.langKey()).getString();
        EsUiTest.rightClickPoint(s, "right-click empty space on the first track, further along",
                ctx -> lanePoint(ctx, 0, PLACE_AT + 2f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify... for a sound", "Add Notify...");
        s.settleMs(300)
                .check("the client offers Play Sound on a clip", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains(playSound);
                });
        EsUiTest.clickMenuLeaf(s, "pick Play Sound", playSound);
        s.settleMs(400)
                .check("a Play Sound notify landed on the first track, labelled by its sound", ctx -> {
                    ClipDocument.NotifyItem sound = soundNotify(ctx);
                    ctx.log(sound == null ? "no sound notify" : "sound '" + sound.label() + "' at " + sound.time());
                    return sound != null && !sound.isState() && "ui.button.click".equals(sound.label())
                            && sound.track() == 0 && Math.abs(sound.time() - (PLACE_AT + 2f)) < 0.1f;
                })
                .check("its Details draw the sound as a registry search with a Play button beside it", ctx -> {
                    int pickers = rows(ctx, com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent.class).size();
                    UIElement play = playButton(ctx);
                    ctx.log("registry pickers " + pickers + ", Play button " + (play != null));
                    return pickers == 1 && play != null;
                })
                .step("give it a sound no button press makes, and listen to the sound engine", ctx -> {
                    ClipDocument.NotifyItem sound = soundNotify(ctx);
                    ((PlaySoundNotify) sound.instance()).setSound(PROBE_SOUND);
                    doc(ctx).notifyEdited();
                    heard.clear();
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                            net.neoforged.neoforge.client.event.sound.PlaySoundEvent.class, ear);
                });
        EsUiTest.clickPoint(s, "press Play beside the sound", ctx -> centreOf(playButton(ctx)));
        s.timeoutMs(5_000).waitUntil("the sound engine was asked to play it once, flat", ctx -> {
            var probes = probes(heard);
            ctx.log("heard " + heard.stream().map(e -> e.getOriginalSound().getLocation().toString()).toList());
            return probes.size() == 1 && probes.get(0).getOriginalSound().isRelative();
        });
        s.step("rewind to just before it and play the preview", ctx -> {
            heard.clear();
            float from = Math.max(0f, soundNotify(ctx).time() - 0.3f);
            view(ctx).state().setPlayhead(from);
            view(ctx).preview().driver().setTime(from);
            view(ctx).preview().play();
        });
        s.timeoutMs(10_000).waitUntil("crossing it in the preview played it, flat, wherever the camera is", ctx -> {
            var probes = probes(heard);
            ctx.log("heard " + heard.stream().map(e -> e.getOriginalSound().getLocation().toString()).toList());
            return probes.size() == 1 && probes.get(0).getOriginalSound().isRelative();
        });
        s.step("stop the preview, stop listening, and undo the sound notify", ctx -> {
            view(ctx).preview().stop();
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(ear);
            EsUiTest.editor(ctx).historyView.undo();
        }).settleMs(300)
                .check("and it is gone again", ctx -> soundNotify(ctx) == null
                        && doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1);

        // ---- 4c. Timed Effect: a Photon FX in the preview, from the menu to the pixels
        String timedEffect = Component.translatable(TimedPhotonFxNotify.TYPE.langKey()).getString();
        s.check("the client sees the test fx", ctx -> {
            var all = com.lowdragmc.photon.client.fx.FXHelper.listAllFX();
            ctx.log("fx on this client: " + all);
            return all.contains(net.minecraft.resources.ResourceLocation.parse(TEST_FX));
        });
        EsUiTest.rightClickPoint(s, "right-click empty space on the first track, further still",
                ctx -> lanePoint(ctx, 0, PLACE_AT + 3f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify State... for an effect", "Add Notify State...");
        s.settleMs(300)
                .check("the client offers Timed Effect on a clip", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.contains(timedEffect);
                });
        EsUiTest.clickMenuLeaf(s, "pick Timed Effect", timedEffect);
        s.settleMs(400)
                .check("a Timed Effect window landed on the first track", ctx -> {
                    ClipDocument.NotifyItem effect = effectNotify(ctx);
                    ctx.log(effect == null ? "no effect notify" : "effect at " + effect.time() + " for " + effect.duration());
                    return effect != null && effect.isState() && effect.track() == 0
                            && Math.abs(effect.time() - (PLACE_AT + 3f)) < 0.1f;
                })
                .check("its Details draw the effect as a search over the fx files, Attached as a number function, and nothing it does not animate", ctx -> {
                    int pickers = rows(ctx, com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator.class).size();
                    int booleans = rows(ctx, BooleanConfigurator.class).size();
                    int selectors = rows(ctx, com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator.class).size();
                    int numbers = rows(ctx, com.lowdragmc.photon.client.gameobject.emitter.data
                            .number.configurator.NumberFunctionConfigurator.class).size();
                    ctx.log("search pickers " + pickers + ", boolean rows " + booleans
                            + ", selectors " + selectors + ", number functions " + numbers);
                    // the fx and nothing else, because a fresh window animates nothing; destroy at
                    // end, follow animation rate, dedicated server, follower, fire in editor —
                    // ⚠️ Attached is NOT among the booleans: it stopped being a checkbox when it
                    // became a number over the window, and is drawn by Photon's own control instead
                    return pickers == 1 && booleans == 5 && selectors == 0 && numbers == 1;
                })
                // ⚠️ And the list that says WHAT it animates is real: a row is two pickers — which
                // object of the FX, and which of its properties (doc 27 §10). The rows only exist
                // once the author adds one, which is the whole difference from the fixed Progress /
                // Anim Curve rows this replaced.
                .step("add a property animation to it", ctx -> {
                    ctx.put(DRIVE_HISTORY, EsUiTest.editor(ctx).historyView.getUndoStack().size());
                    EsUiTest.pressIn(ctx, view(ctx).details(), "es_notify_drive_add");
                })
                .settleMs(400)
                .check("the notify has one, and it drew a picker for the object and one for the property", ctx -> {
                    var drives = ((TimedPhotonFxNotify) effectNotify(ctx).instance()).drives();
                    int pickers = rows(ctx, com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator.class).size();
                    ctx.log("drives = " + drives.size() + ", search pickers now " + pickers);
                    return drives.size() == 1 && pickers == 3;
                });
        // ⚠️ And taken back off, because a Details edit is one history step and the sections below
        // undo by counting: leaving it on the stack made "one undo removes the notify" undo this
        // instead. §4c sets the animation it needs directly on the notify.
        undoOnce(s, "undo the row that was just added");
        s.check("the row went with the undo, and the history is where it was", ctx -> {
            var drives = ((TimedPhotonFxNotify) effectNotify(ctx).instance()).drives();
            int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
            ctx.log("drives = " + drives.size() + ", history " + now
                    + ", wanted " + ctx.<Integer>get(DRIVE_HISTORY));
            return drives.isEmpty() && now == ctx.<Integer>get(DRIVE_HISTORY);
        });
        // ⚠️ And selected again: an undo rebuilds the timeline and drops what was selected, while the
        // next checks are about the gizmo, which is only there for a notify that is inspected alone.
        EsUiTest.clickPoint(s, "select the window again, which the undo dropped",
                ctx -> lanePoint(ctx, 0, effectNotify(ctx).time() + effectNotify(ctx).duration() / 2f));
        s.settleMs(300)
                // a notify with a transform of its own gets the viewport's gizmo while it alone is
                // inspected: the gizmo shows bone × offset and writes the offset back, so the author
                // places the effect on the body instead of typing three vectors
                .settleMs(200)
                .check("the viewport's gizmo is on the notify's own offset, at the body since no bone is named", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    ESObject body = view(ctx).preview().previewRoot();
                    ctx.log("gizmo target = " + (target == null ? null : target.getClass().getSimpleName()));
                    if (!(target instanceof NotifyOffsetHandle handle) || body == null) {
                        return false;
                    }
                    Vector3f at = handle.position();
                    Vector3f bodyAt = body.transform().localToWorld().getTranslation(new Vector3f());
                    ctx.log("gizmo at " + at + ", body at " + bodyAt);
                    return handle.placed() == effectNotify(ctx).instance() && at.distance(bodyAt) < 1e-3f;
                })
                .step("drag it half a block along +x, exactly as the gizmo does: mouse down on the viewport, one setter, mouse up", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    ctx.require("the gizmo has a target", target != null);
                    ctx.put(HISTORY_BEFORE, EsUiTest.editor(ctx).historyView.getUndoStack().size());
                    Vector3f to = target.position().add(0.5f, 0f, 0f);
                    ctx.put(DRAGGED_TO, to);
                    // down in the corner, where the view axes sit and no gizmo handle can be under it
                    var scene = view(ctx).preview().sceneEditor().scene;
                    float x = scene.getPositionX() + 6f;
                    float y = scene.getPositionY() + scene.getSizeHeight() - 6f;
                    ctx.input().mouseDown(x, y, 0);
                    target.position(to);
                    ctx.input().mouseUp(x, y, 0);
                })
                .settleMs(300)
                .check("the offset moved by that half block in the body's frame, the document is dirty, and the drag is one history step", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effectNotify(ctx).instance();
                    Vector3f to = ctx.get(DRAGGED_TO);
                    int before = ctx.get(HISTORY_BEFORE);
                    int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                    ctx.log("offset " + notify.locationOffset() + ", gizmo at " + (target == null ? null : target.position())
                            + ", history " + before + " -> " + now + ", dirty " + view(ctx).isDirty());
                    return target != null && target.position().distance(to) < 1e-3f
                            && Math.abs(notify.locationOffset().length() - 0.5f) < 1e-3f
                            && view(ctx).isDirty() && now == before + 1;
                });
        s.step("ctrl-click the Script notify on the second track as well", ctx -> {
                    float[] at = lanePoint(ctx, 1, placed(ctx).time());
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                }).settleMs(300)
                .check("two selected: the gizmo let go", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    ctx.log("gizmo target with two selected = " + (target == null ? null : target.getClass().getSimpleName()));
                    return !(target instanceof NotifyOffsetHandle);
                });
        // by its middle: the window is an element whose two ends are its resize grabs (§4e)
        EsUiTest.clickPoint(s, "click the effect window alone again",
                ctx -> lanePoint(ctx, 0, effectNotify(ctx).time() + effectNotify(ctx).duration() / 2f));
        s.settleMs(300)
                .check("and the gizmo is back on it", ctx -> {
                    var target = view(ctx).preview().gizmoTarget();
                    ctx.log("gizmo target = " + (target == null ? null : target.getClass().getSimpleName()));
                    return target instanceof NotifyOffsetHandle handle && handle.placed() == effectNotify(ctx).instance();
                })
                .step("undo the drag", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("undo put the offset back", ctx -> {
                    Vector3f offset = ((TimedPhotonFxNotify) effectNotify(ctx).instance()).locationOffset();
                    ctx.log("offset after undo " + offset);
                    return offset.length() < 1e-4f;
                })
                .step("point it at the test fx, a second long, removed when the window closes", ctx -> {
                    ClipDocument.NotifyItem effect = effectNotify(ctx);
                    TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effect.instance();
                    notify.setDestroyAtEnd(true);
                    doc(ctx).setNotifyDuration(effect, 1f);
                    doc(ctx).notifyEdited();
                    ctx.require("no particles before it plays", effects(ctx).liveParticles() == 0);
                })
                // ⚠️ The clean reference is taken on a pass with NO effect on the window, at a driver
                // time this scenario remembers and scrubs back to at the end. It used to be the frame
                // frozen when the effect began — but the effect spawns on the body now, in the middle
                // of the viewport, and the first particles are on screen in the very frame that is
                // frozen; a reference that already holds some of the effect cannot say it is gone.
                .step("play through the window once with no effect chosen, to photograph the pose halfway through it", ctx -> {
                    float from = Math.max(0f, effectNotify(ctx).time() - 0.3f);
                    view(ctx).state().setPlayhead(from);
                    view(ctx).preview().driver().setTime(from);
                    view(ctx).preview().play();
                });
        s.timeoutMs(10_000).waitUntil("the playhead is halfway through the window", ctx -> {
            float at = view(ctx).preview().driver().getTime();
            ClipDocument.NotifyItem effect = effectNotify(ctx);
            if (at < effect.time() + effect.duration() / 2f) {
                return false;
            }
            view(ctx).preview().pause();
            ctx.put(CLEAN_AT, view(ctx).preview().driver().getTime());
            return true;
        });
        s.settleMs(300)
                .step("photograph the clean pose", ctx -> {
                    ctx.require("nothing is playing with no effect chosen", effects(ctx).liveParticles() == 0);
                    ctx.put(FRAME_CLEAN, EsUiTest.pixelSnapshot(view(ctx).preview()));
                })
                .step("now point it at the test fx, animate one of its float properties across the window, rewind to just before it and play", ctx -> {
                    ClipDocument.NotifyItem effect = effectNotify(ctx);
                    TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effect.instance();
                    notify.setFx(TEST_FX);
                    // the first float-slot property of the fx — whatever the author called them. Float
                    // because this asserts through the slot's own value, and a function slot answers
                    // with a NumberFunction rather than a number.
                    String object = "";
                    String property = "";
                    for (String candidate : FxPickers.objectNames(TEST_FX)) {
                        var target = FxPropertyTypes.authored(TEST_FX, candidate);
                        if (target == null) {
                            continue;
                        }
                        for (var type : FxPropertyTypes.drivable(target.getFXObjectType())) {
                            if (type instanceof ConfigPropertyType config
                                    && config.valueType() == ConfigValueType.FLOAT) {
                                object = candidate;
                                property = type.path();
                                break;
                            }
                        }
                        if (!property.isEmpty()) {
                            break;
                        }
                    }
                    ctx.log("animating " + object + " / " + property);
                    ctx.require("the test fx has an object with a float property", !property.isEmpty());
                    ctx.put(DRIVE_OBJECT, object);
                    ctx.put(DRIVE_SLOT, FxProperties.slotPath(property));
                    ctx.put(DRIVE_LAST, -1f);
                    // a ramp over the window's own 0..1 — the shape the author draws on the timeline
                    notify.setDrives(java.util.List.of(new FxPropertyDrive(object, property,
                            new ClipCurve[]{new ClipCurve("", Interpolation.LINEAR,
                                    new float[]{0f, 1f}, new float[]{0f, 1f})})));
                    doc(ctx).notifyEdited();
                    float from = Math.max(0f, effect.time() - 0.3f);
                    view(ctx).state().setPlayhead(from);
                    view(ctx).preview().driver().setTime(from);
                    view(ctx).preview().play();
                });
        s.timeoutMs(10_000).waitUntil("particles are in the air while the window is open", ctx -> {
            int live = effects(ctx).liveParticles();
            float at = view(ctx).preview().driver().getTime();
            ClipDocument.NotifyItem effect = effectNotify(ctx);
            ctx.log("playhead " + at + ", window [" + effect.time() + ", " + effect.endTime() + "), particles " + live);
            return live > 0 && at >= effect.time() && at < effect.endTime();
        });
        // the property animation reaches the FX: the ramp is sampled at the window's own progress and
        // written through Photon's RuntimeValue layer on every tick of the window, so two samples
        // apart read as rising within the curve's [0, 1]
        //
        // ⚠️ Read back off the slot itself rather than out of the notify: what this has to prove is
        // that the value crossed into Photon, which is the half a JUnit test of the sampling cannot
        // see. A slot that never moves reads as the FX's authored value and fails here.
        s.timeoutMs(5_000).waitUntil("the animated property is reaching the fx's slot, and rising", ctx -> {
            var effects = liveEffects(ctx);
            if (effects == null || effects.all().isEmpty()) {
                return false;
            }
            var instance = effects.all().get(0);
            String object = ctx.get(DRIVE_OBJECT);
            String slot = ctx.get(DRIVE_SLOT);
            Object value = instance.slotValue(object, slot);
            float last = ctx.get(DRIVE_LAST);
            float now = value instanceof Number number ? number.floatValue() : Float.NaN;
            ctx.log("slot " + object + "/" + slot + " (" + instance.slotType(object, slot) + ") reads " + value + ", last " + last);
            boolean rising = !Float.isNaN(now) && now > last && now >= 0f && now <= 1f;
            ctx.put(DRIVE_LAST, now);
            return rising && last >= 0f;
        });
        // ⚠️ Pause FIRST, then photograph the frozen pose, then WAIT for the effect to show. The
        // count above says the fx's objects were emitted, not that a single particle has been drawn
        // yet — and under a four-way parallel run a settle after the count delivered a frame with
        // the objects in and nothing on screen. Paused, the only thing that can change a pixel of
        // the viewport is the effect, so "it showed" is a comparison against the frozen frame.
        s.step("hold the frame, and photograph it as it is", ctx -> {
            view(ctx).preview().pause();
            ctx.put(FRAME_HELD, EsUiTest.pixelSnapshot(view(ctx).preview()));
        });
        // the body's registry knows the effect while the window is open: by the notify's name, with
        // the bone it hangs from — what a script's Get Montage FX answers with, and what a tree going
        // away stops
        s.check("the body's LivePhotonFx holds one instance, the window's, under the notify's name", ctx -> {
            var effects = liveEffects(ctx);
            var all = effects == null ? java.util.List.<PhotonFxInstance>of() : effects.all();
            String label = effectNotify(ctx).label();
            var byName = effects == null ? java.util.List.of() : effects.ofNotify(label);
            ctx.log("live effects " + all + ", by name '" + label + "' " + byName.size());
            if (all.size() != 1 || byName.size() != 1) {
                return false;
            }
            var instance = all.get(0);
            return instance.isAlive() && byName.get(0) == instance
                    && instance.source() instanceof PhotonFxSource.Notify notify
                    && notify.label().equals(label) && notify.eventId() == effectNotify(ctx).id()
                    && instance.anchor() instanceof com.lowdragmc.entitystudio.client.fx.BoneAnchor;
        });
        s.timeoutMs(10_000).waitUntil("the effect has been DRAWN: the frozen viewport changed where the particles are", ctx -> {
            int[] held = ctx.get(FRAME_HELD);
            int[] now = EsUiTest.pixelSnapshot(view(ctx).preview());
            int differing = EsUiTest.pixelsDiffering(held, now, 24);
            ctx.log("pixels differing from the frozen frame: " + differing + " of " + held.length
                    + ", particles " + effects(ctx).liveParticles());
            if (held.length > 0 && held.length == now.length && differing > 150) {
                ctx.put(FRAME_WITH, now);
                return true;
            }
            return false;
        });
        s.screenshot("96b_notify_timed_effect")
                .step("stop, which closes the window", ctx -> view(ctx).preview().stop())
                .settleMs(300)
                .check("Destroy At End took every particle with it, at once - a natural drain takes seconds", ctx -> {
                    int live = effects(ctx).liveParticles();
                    ctx.log("particles after stop: " + live);
                    return live == 0;
                })
                .check("and the registry let go of the dead instance", ctx -> {
                    var effects = liveEffects(ctx);
                    ctx.log("live effects after stop: " + (effects == null ? "no registry" : effects.all()));
                    return effects != null && effects.size() == 0;
                })
                .step("scrub back to the clean pose - the same driver time as the no-effect pass, and nothing playing", ctx -> {
                    float at = ctx.get(CLEAN_AT);
                    view(ctx).state().setPlayhead(at);
                    view(ctx).preview().driver().setTime(at);
                })
                .settleMs(300)
                .check("and gone from the screen as well: at the clean pose the viewport reads as it did with no effect on the window", ctx -> {
                    int[] clean = ctx.get(FRAME_CLEAN);
                    int[] with = ctx.get(FRAME_WITH);
                    int[] without = EsUiTest.pixelSnapshot(view(ctx).preview());
                    int stillThere = EsUiTest.pixelsDiffering(clean, without, 24);
                    int wereThere = EsUiTest.pixelsDiffering(with, without, 24);
                    ctx.log("pixels differing: clean pass vs now " + stillThere + ", with-particles frame vs now "
                            + wereThere + ", of " + clean.length + "; particles now " + effects(ctx).liveParticles());
                    // ⚠️ The two numbers are an order of magnitude apart and that is the claim, so it is
                    // what is checked. Two frames of the same pose differ by a few hundred pixels
                    // whatever the effects do, and by how many varies from run to run: 154 against a
                    // 150 bound once, then 185, 230 and 626 against 400 on the same code, with no
                    // particles alive each time. A fixed bound on that noise failed on a run, not on
                    // a regression.
                    return clean.length == without.length && wereThere > 1500 && stillThere * 10 < wereThere;
                });

        // ---- 4c-bis. Attached is a NUMBER over the window, not a flag: Constant 1 follows the bone
        // the whole way (the default), Constant 0 fires and forgets, a Curve says which part of the
        // window is which. Photon's own NumberFunction and its own editor — the same control every
        // emitter value in the FX uses.
        //
        // ⚠️ Here rather than in JUnit, and that is the point: NumberFunction builds a codec from a
        // Minecraft registry in its static initialiser, so a headless test cannot construct one at
        // all. This runs in a real client, where the author would be.
        s.group("a Timed Effect's Attached is a curve over its window", g -> {
            g.check("a fresh one follows the bone all the way, holding no curve", ctx -> {
                TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effectNotify(ctx).instance();
                ctx.log("attach = " + notify.attach() + ", at 0.5 = " + notify.attachAt(0.5f));
                return notify.attach() == null && notify.attachAt(0.5f) == 1f && notify.attached();
            });
            g.step("hold the bone for the first quarter of the window, then let go", ctx -> {
                TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effectNotify(ctx).instance();
                notify.setAttach(new com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve(
                        0f, 1f, 0f, 1f, "window", "attached",
                        new com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.ECBCurves(
                                0f, 1f, 0.2f, 1f, 0.3f, 0f, 1f, 0f)));
                doc(ctx).notifyEdited();
            }).settleMs(300)
                    .check("the window says so along its length", ctx -> {
                        TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effectNotify(ctx).instance();
                        ctx.log("attached at 0.05 = " + notify.attachAt(0.05f)
                                + ", at 0.8 = " + notify.attachAt(0.8f));
                        // ⚠️ 0.15, not 0, and measured: the curve is one cubic Bezier across the
                        // window, so it reaches zero at the far end rather than at the control point
                        // — 0.99 early and 0.10 late is what this shape actually says.
                        return notify.attachAt(0.05f) > 0.9f && notify.attachAt(0.8f) < 0.15f
                                && notify.attachAt(0.8f) < notify.attachAt(0.05f)
                                && notify.attached();
                    });
            g.step("save the clip", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_save"))
                    .settleMs(600)
                    .check("and the curve comes back out of the file", ctx -> {
                        Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                        ctx.require("the copy re-read from disk", fromDisk != null);
                        TimedPhotonFxNotify back = null;
                        for (int i = 0; i < fromDisk.notifyCount(); i++) {
                            if (fromDisk.notify(i).instance() instanceof TimedPhotonFxNotify timed) {
                                back = timed;
                            }
                        }
                        ctx.require("the file has the timed effect", back != null);
                        ctx.log("from disk: at 0.05 = " + back.attachAt(0.05f) + ", at 0.8 = " + back.attachAt(0.8f));
                        return back.attachAt(0.05f) > 0.9f && back.attachAt(0.8f) < 0.15f;
                    });
            // ⚠️ The old files: a clip saved while Attached was a boolean has to keep its answer. The
            // field was renamed on the way, so without the migration every one of them would come back
            // attached — silently re-attaching effects an author had let go of.
            g.check("a notify saved when Attached was a flag still says what it said", ctx -> {
                TimedPhotonFxNotify legacy = new TimedPhotonFxNotify(TEST_FX);
                var tag = legacy.save();
                tag.remove("attach");
                tag.putBoolean("attached", false);
                TimedPhotonFxNotify back = new TimedPhotonFxNotify();
                back.load(tag);
                ctx.log("legacy attached=false read back as " + back.attachAt(0.5f));
                return !back.attached() && back.attachAt(0.5f) == 0f;
            });
            g.step("put it back to following the bone", ctx -> {
                TimedPhotonFxNotify notify = (TimedPhotonFxNotify) effectNotify(ctx).instance();
                notify.setAttach(null);
                doc(ctx).notifyEdited();
            }).settleMs(300);
        });

        // ---- 4c-ter. What the window ANIMATES is a keyed row of its own, under the notify's track
        // (doc 27 §10). The binding is chosen in the Inspector; the curve is drawn here, beside the
        // window it is authored across — which is the whole reason it is here and not in a view of
        // its own.
        //
        // ⚠️ The conversion is what this proves, and only a real row can: the notify stores the
        // curve over the window's own 0..1, the timeline draws and drags in seconds. A version that
        // stored seconds would pass every JUnit test of the sampling and put the keys in the wrong
        // place on screen.
        s.group("a Timed Effect's property animation is a keyed row under its own track", g -> {
            g.step("remember how deep the history is", ctx ->
                    ctx.put(DRIVE_HISTORY, EsUiTest.editor(ctx).historyView.getUndoStack().size()));
            g.check("the property animation added earlier has a row", ctx -> {
                var headers = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_drive_header_drive_");
                ctx.log("drive rows = " + headers.size() + ", drives on the notify = "
                        + ((TimedPhotonFxNotify) effectNotify(ctx).instance()).drives().size());
                return headers.size() == 1;
            });
            g.step("expand it into its graph", ctx ->
                    EsUiTest.pressIn(ctx, view(ctx), "es_clip_expand_drive_")).settleMs(400);
            g.timeoutMs(5_000).waitUntil("the graph is laid out", ctx -> {
                var box = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_curve_box_drive_");
                return !box.isEmpty() && box.get(0).getSizeHeight() > 8f;
            });
            g.check("its two keys are drawn at the two ends of the WINDOW", ctx -> {
                ClipDocument.NotifyItem item = effectNotify(ctx);
                float[] first = driveKeyPoint(ctx, 0);
                float[] last = driveKeyPoint(ctx, 1);
                float open = view(ctx).timeline().timeToScreenX(item.time());
                float close = view(ctx).timeline().timeToScreenX(item.endTime());
                ctx.log("keys at x " + first[0] + " and " + last[0]
                        + "; the window is [" + open + ", " + close + "] on screen");
                // ⚠️ Not "somewhere inside": a curve authored over 0..1 that was read as seconds
                // would put both keys in the first second of the CLIP, which is inside a window
                // that happens to start at 1.35s — the numbers have to be the window's own ends.
                return Math.abs(first[0] - open) < 3f && Math.abs(last[0] - close) < 3f;
            });
            EsUiTest.drag(g, "drag the first key to the middle of the window",
                    ctx -> driveKeyPoint(ctx, 0),
                    ctx -> new float[]{view(ctx).timeline().timeToScreenX(
                            effectNotify(ctx).time() + effectNotify(ctx).duration() / 2f),
                            driveKeyPoint(ctx, 0)[1]});
            g.settleMs(400).check("the notify now holds it half way through the window", ctx -> {
                var drive = curveDrive(ctx);
                float at = drive.channel(0).startTime();
                ctx.log("the first key is at progress " + at + " of the window");
                return Math.abs(at - 0.5f) < 0.05f;
            });
            g.screenshot("96c_notify_fx_drive_row");
            // ⚠️ And it undoes — <b>one drag, one undo</b>. A drive's keys are not in the document,
            // they live on the notify, so the undo path is a snapshot restore into the row's channel
            // followed by a write back out to the notify. Without that second half an undo would put
            // the row's dots back and leave the notify, and so the preview, holding the drag.
            //
            // ⚠️ Undone here rather than after the next drag as well: two key drags in a row leave
            // ONE entry on the stack (measured), so an "undo everything the drags did" loop stops
            // with the first drag still applied — and the section after this one undoes the notify
            // itself, which needs the stack exactly as deep as this group found it.
            undoOnce(g, "undo the drag");
            g.check("the notify's curve is back where it started, and so is the history", ctx -> {
                var drive = curveDrive(ctx);
                int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                ctx.log("history " + now + ", wanted " + ctx.<Integer>get(DRIVE_HISTORY)
                        + "; progresses " + drive.channel(0).startTime() + " .. " + drive.channel(0).endTime());
                return now == ctx.<Integer>get(DRIVE_HISTORY)
                        && Math.abs(drive.channel(0).startTime()) < 1e-3f
                        && Math.abs(drive.channel(0).endTime() - 1f) < 1e-3f;
            });
            // ⚠️⚠️ And the keys cannot be dragged OUT of the window, which needs a key that is not
            // already sitting on the edge — hence the move to the middle first. Dragged LEFT, and
            // deliberately: there is no key before it, so the window's own start is the only thing
            // that can stop it. To the right the editor's own "no closer than MIN_KEY_GAP to the next
            // key" clamp bites first, which would make the check pass with no window bound at all.
            EsUiTest.drag(g, "put it half way through the window again",
                    ctx -> driveKeyPoint(ctx, 0),
                    ctx -> new float[]{view(ctx).timeline().timeToScreenX(
                            effectNotify(ctx).time() + effectNotify(ctx).duration() / 2f),
                            driveKeyPoint(ctx, 0)[1]});
            g.settleMs(400);
            EsUiTest.drag(g, "and drag it on, far past the window's start",
                    ctx -> driveKeyPoint(ctx, 0),
                    ctx -> new float[]{view(ctx).timeline().timeToScreenX(
                            Math.max(0f, effectNotify(ctx).time() - 1f)), driveKeyPoint(ctx, 0)[1]});
            g.settleMs(400).check("it stopped at the window's near end rather than leaving it", ctx -> {
                var drive = curveDrive(ctx);
                ClipDocument.NotifyItem item = effectNotify(ctx);
                float[] dot = driveKeyPoint(ctx, 0);
                float open = view(ctx).timeline().timeToScreenX(item.time());
                float aimed = view(ctx).timeline().timeToScreenX(Math.max(0f, item.time() - 1f));
                ctx.log("the key's dot is at x " + dot[0] + ", the window opens at " + open
                        + ", the drag aimed at " + aimed + "; progresses "
                        + drive.channel(0).startTime() + " .. " + drive.channel(0).endTime());
                // ⚠️ <b>The dot, not only the stored progress.</b> The curve is clamped into 0..1
                // when it is written back either way, so a key that was allowed out of the window
                // stores the same 0 and shows up in one place only: on screen, a second to the left
                // of the window it belongs to.
                return drive.channel(0).keyCount() == 2 && open - aimed > 20f
                        && Math.abs(dot[0] - open) < 3f
                        && Math.abs(drive.channel(0).startTime()) < 1e-3f
                        && Math.abs(drive.channel(0).endTime() - 1f) < 1e-3f;
            });
            // ⚠️ Undone by depth, not by count: two key drags in a row leave ONE entry on the stack
            // (measured), and the section after this group undoes the notify itself, which needs the
            // stack exactly as deep as this group found it.
            g.step("undo until the history is as deep as this group found it", ctx -> {
                var history = EsUiTest.editor(ctx).historyView;
                for (int i = 0; i < 8 && history.getUndoStack().size() > ctx.<Integer>get(DRIVE_HISTORY); i++) {
                    history.undo();
                }
            }).settleMs(400)
                    .check("the curve and the history are as this group found them", ctx -> {
                        var drive = curveDrive(ctx);
                        int now = EsUiTest.editor(ctx).historyView.getUndoStack().size();
                        ctx.log("history " + now + ", wanted " + ctx.<Integer>get(DRIVE_HISTORY)
                                + "; progresses " + drive.channel(0).startTime() + " .. "
                                + drive.channel(0).endTime());
                        return now == ctx.<Integer>get(DRIVE_HISTORY)
                                && Math.abs(drive.channel(0).startTime()) < 1e-3f
                                && Math.abs(drive.channel(0).endTime() - 1f) < 1e-3f;
                    });
        });

        s.step("undo the effect notify", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("and it is gone again", ctx -> effectNotify(ctx) == null
                        && doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1);

        // ---- 4d. ONE selection for the whole timeline, and a box that crosses tracks — Persona's
        // rules: a plain click replaces the selection wherever it stood, Ctrl-click adds to it
        // across tracks, the marquee selects on every track it crosses, a drag moves all of it and
        // Delete takes all of it. Before this every track kept a selection of its own — a click on
        // one left the others' standing — and a box only ever selected in the lane it started in.
        EsUiTest.clickPoint(s, "click the notify on the second track", ctx -> lanePoint(ctx, 1, placed(ctx).time()));
        s.settleMs(200)
                .check("it is selected there", ctx -> selectedOn(ctx, 1).contains(placed(ctx)));
        EsUiTest.rightClickPoint(s, "right-click empty space on the first track, further along",
                ctx -> lanePoint(ctx, 0, PLACE_AT + 2f));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify... once more", "Add Notify...");
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "pick New Notify...", "New Notify...");
        s.settleMs(400)
                .check("a second notify landed on the first track, selected alone: the other track's let go", ctx -> {
                    ClipDocument.NotifyItem second = null;
                    for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
                        if (item.track() == 0 && Math.abs(item.time() - (PLACE_AT + 2f)) < 0.1f) {
                            second = item;
                        }
                    }
                    ctx.log(second == null ? "nothing landed" : "second " + second.type() + " at " + second.time()
                            + "; selected on track 0 = " + selectedOn(ctx, 0).size()
                            + ", on track 1 = " + selectedOn(ctx, 1).size());
                    if (second == null) {
                        return false;
                    }
                    ctx.put(SECOND_ID, second.id());
                    return selectedOn(ctx, 0).equals(java.util.Set.of(second)) && selectedOn(ctx, 1).isEmpty()
                            && view(ctx).details().pushedConfigurable() != null;
                });
        EsUiTest.clickPoint(s, "click the notify on the second track again", ctx -> lanePoint(ctx, 1, placed(ctx).time()));
        s.settleMs(200)
                .check("a plain click selects it alone, and the first track's selection went", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size());
                    return selectedOn(ctx, 1).equals(java.util.Set.of(placed(ctx))) && selectedOn(ctx, 0).isEmpty()
                            && view(ctx).details().pushedConfigurable() != null;
                })
                .step("remember where it is", ctx -> ctx.put(TIME_BEFORE, placed(ctx).time()));
        // ⚠️ The Details rows poll the document (forceUpdate). Before this they read their value
        // once, when pushed: drag the point and Time kept showing where it had been until it was
        // clicked again.
        EsUiTest.drag(s, "drag it half a second later", ctx -> lanePoint(ctx, 1, placed(ctx).time()),
                ctx -> lanePoint(ctx, 1, placed(ctx).time() + 0.5f));
        s.settleMs(300)
                .check("it moved, alone, and the Time row in Details followed without a re-click", ctx -> {
                    float before = ctx.get(TIME_BEFORE);
                    ClipDocument.NotifyItem placed = placed(ctx);
                    NumberConfigurator time = timeRow(ctx);
                    String reads = time == null ? "-" : time.textField.getText();
                    ctx.log("moved " + before + " -> " + placed.time() + ", second at " + second(ctx).time()
                            + ", Time row reads '" + reads + "'");
                    return placed.time() - before > 0.3f && Math.abs(second(ctx).time() - (PLACE_AT + 2f)) < 0.1f
                            && time != null && Math.abs(Float.parseFloat(reads) - placed.time()) < 0.02f;
                });
        s.step("ctrl-click the second notify, on the first track", ctx -> {
                    float[] at = lanePoint(ctx, 0, second(ctx).time());
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                }).settleMs(200)
                .check("both are selected, one on each track, and Details show neither", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size()
                            + ", pushed = " + (view(ctx).details().pushedConfigurable() != null));
                    return selectedOn(ctx, 0).equals(java.util.Set.of(second(ctx)))
                            && selectedOn(ctx, 1).equals(java.util.Set.of(placed(ctx)))
                            && view(ctx).details().pushedConfigurable() == null;
                });
        // the box: starts on empty space on the second track, right of everything, and is dragged up
        // and back across the first track so that it covers both notifies
        s.step("start a box on empty space on the second track", ctx -> {
                    float[] from = lanePoint(ctx, 1, PLACE_AT + 3f);
                    float x = from[0];
                    ctx.require("nothing is drawn there", doc(ctx).notifies().stream().filter(n -> n.track() == 1)
                            .noneMatch(n -> Math.abs(view(ctx).timeline().timeToScreenX(n.time()) - x) < 8f));
                    ctx.put(BOX_FROM, from);
                    ctx.input().moveTo(from[0], from[1]);
                    ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
                    ctx.input().dragTo(from[0] - 3, from[1] - 2, Keys.MOUSE_LEFT);
                })
                .step("drag it up across the first track and back past both notifies", ctx -> {
                    float[] to = lanePoint(ctx, 0, PLACE_AT + 0.3f);
                    ctx.put(BOX_TO, to);
                    ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT);
                })
                .check("the timeline draws one box spanning both tracks", ctx -> {
                    float[] box = view(ctx).timeline().marqueeForTest();
                    float[] from = ctx.get(BOX_FROM);
                    float[] to = ctx.get(BOX_TO);
                    ctx.log("marquee = " + java.util.Arrays.toString(box) + " from " + java.util.Arrays.toString(from)
                            + " to " + java.util.Arrays.toString(to));
                    return box != null && Math.abs(box[3] - box[1]) > Math.abs(from[1] - to[1]) - 4f;
                })
                .screenshot("96b_notify_box_across_tracks")
                .step("release it", ctx -> {
                    float[] to = ctx.get(BOX_TO);
                    ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
                }).settleMs(300)
                .check("the box selected on both tracks it crossed", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size()
                            + ", marquee after release = " + java.util.Arrays.toString(view(ctx).timeline().marqueeForTest()));
                    return selectedOn(ctx, 0).contains(second(ctx)) && selectedOn(ctx, 1).contains(placed(ctx))
                            && view(ctx).details().pushedConfigurable() == null
                            && view(ctx).timeline().marqueeForTest() == null;
                })
                .step("remember where both are", ctx ->
                        ctx.put(PAIR_BEFORE, new float[]{placed(ctx).time(), second(ctx).time()}));
        EsUiTest.drag(s, "drag the one on the first track later", ctx -> lanePoint(ctx, 0, second(ctx).time()),
                ctx -> lanePoint(ctx, 0, second(ctx).time() + 0.4f));
        s.settleMs(300)
                .check("both moved, by the same amount: the selection spanning tracks is one thing", ctx -> {
                    float[] before = ctx.get(PAIR_BEFORE);
                    float d0 = placed(ctx).time() - before[0];
                    float d1 = second(ctx).time() - before[1];
                    ctx.log("moved by " + d0 + " (track 1) and " + d1 + " (track 0)");
                    return d1 > 0.2f && Math.abs(d0 - d1) < 1e-3f;
                });
        EsUiTest.clickPoint(s, "click the one on the second track", ctx -> lanePoint(ctx, 1, placed(ctx).time()));
        // Persona's mouse-up rule: the press kept the group whole so that a drag could move it;
        // released without one, a plain click on a selected point means that point alone
        s.settleMs(200)
                .check("a plain click inside the selection, released without a drag, narrows it to that one", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size());
                    return selectedOn(ctx, 1).equals(java.util.Set.of(placed(ctx))) && selectedOn(ctx, 0).isEmpty()
                            && view(ctx).details().pushedConfigurable() != null;
                });
        s.step("ctrl-click the one on the first track", ctx -> {
                    float[] at = lanePoint(ctx, 0, second(ctx).time());
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().keyDown(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().keyUp(GLFW.GLFW_KEY_LEFT_CONTROL, 0);
                }).settleMs(200)
                .check("exactly those two are selected", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size());
                    return selectedOn(ctx, 0).equals(java.util.Set.of(second(ctx)))
                            && selectedOn(ctx, 1).equals(java.util.Set.of(placed(ctx)));
                })
                .step("remember where both are", ctx ->
                        ctx.put(PAIR_BEFORE, new float[]{placed(ctx).time(), second(ctx).time()}))
                .step("press Delete", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_DELETE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_DELETE, 0);
                }).settleMs(300)
                .check("Delete took both", ctx -> {
                    ctx.log("notifies = " + doc(ctx).notifies().size() + ", placed present = "
                            + (doc(ctx).notifyById(ctx.get(PLACED_ID)) != null) + ", second present = "
                            + (doc(ctx).notifyById(ctx.get(SECOND_ID)) != null));
                    return doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE)
                            && doc(ctx).notifyById(ctx.get(PLACED_ID)) == null
                            && doc(ctx).notifyById(ctx.get(SECOND_ID)) == null;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("one undo brought both back where they were: the delete was one edit", ctx -> {
                    float[] before = ctx.get(PAIR_BEFORE);
                    ClipDocument.NotifyItem placed = doc(ctx).notifyById(ctx.get(PLACED_ID));
                    ClipDocument.NotifyItem second = doc(ctx).notifyById(ctx.get(SECOND_ID));
                    ctx.log("notifies = " + doc(ctx).notifies().size() + ", placed "
                            + (placed == null ? "missing" : "at " + placed.time() + " on " + placed.track())
                            + ", second " + (second == null ? "missing" : "at " + second.time() + " on " + second.track()));
                    return doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 2
                            && placed != null && second != null && placed.track() == 1 && second.track() == 0
                            && Math.abs(placed.time() - before[0]) < 1e-4f && Math.abs(second.time() - before[1]) < 1e-4f;
                });
        // leave the clip as the sections below expect it: the one placed notify, on the second track
        EsUiTest.clickPoint(s, "click the second notify alone", ctx -> lanePoint(ctx, 0, second(ctx).time()));
        s.settleMs(200)
                .step("press Delete", ctx -> {
                    ctx.input().keyDown(GLFW.GLFW_KEY_DELETE, 0);
                    ctx.input().keyUp(GLFW.GLFW_KEY_DELETE, 0);
                }).settleMs(300)
                .check("only it went", ctx -> doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1
                        && doc(ctx).notifyById(ctx.get(SECOND_ID)) == null && placed(ctx).track() == 1);

        // ---- 4e. A window is an ELEMENT — Persona's SAnimNotifyNode, Photon's clip: its body
        // selects and moves it, its two ends change its length (the left with the end fixed), and
        // the right button, a double click and a box over it are the item's, not the lane's. The
        // earlier lane hit-tested by distance from the head, so a press on the middle of a window
        // fell through to the lane, became an empty box select and CLEARED the selection — the
        // user's "点击中间不行".
        EsUiTest.rightClickPoint(s, "right-click free space on the first track for a window",
                ctx -> lanePoint(ctx, 0, freeTimeOn(ctx, 0, PLACE_AT + 1f, 1f)));
        s.settleMs(300);
        EsUiTest.hoverMenuBranch(s, "open Add Notify State...", "Add Notify State...");
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "pick New Notify State...", "New Notify State...");
        s.settleMs(400)
                .step("give it a second of width, and remember it", ctx -> {
                    ClipDocument.NotifyItem window = null;
                    for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
                        if (item.track() == 0 && item.isState() && item.id() != ctx.<Integer>get(PLACED_ID)) {
                            window = item;
                        }
                    }
                    ctx.require("a state landed on the first track", window != null);
                    doc(ctx).setNotifyDuration(window, 1f);
                    ctx.put(WINDOW_ID, window.id());
                })
                .settleMs(300)
                .check("the timeline holds one element per notify, and the window's is as wide as its second", ctx -> {
                    var items = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_item_notify");
                    UIElement bar = windowElement(ctx);
                    float expected = view(ctx).timeline().scale();
                    ctx.log("items " + items.size() + " for " + doc(ctx).notifies().size() + " notifies; bar "
                            + (bar == null ? "missing" : bar.getSizeWidth() + " wide, expected " + expected));
                    return items.size() == doc(ctx).notifies().size() && bar != null
                            && Math.abs(bar.getSizeWidth() - expected) < 2f;
                })
                .step("note the rebuild count", ctx -> ctx.put(REBUILDS_AT, view(ctx).timeline().rebuildCount()));
        EsUiTest.clickPoint(s, "click the MIDDLE of the window", ctx -> windowPoint(ctx, 0.5f));
        s.settleMs(200)
                .check("the middle selects it, alone, and Details show it", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size()
                            + ", pushed = " + (view(ctx).details().pushedConfigurable() != null));
                    return selectedOn(ctx, 0).equals(java.util.Set.of(window(ctx))) && selectedOn(ctx, 1).isEmpty()
                            && view(ctx).details().pushedConfigurable() != null;
                })
                .step("remember where it stands", ctx -> rememberWindow(ctx));
        EsUiTest.drag(s, "drag it by its middle a quarter second later", ctx -> windowPoint(ctx, 0.5f),
                ctx -> shifted(ctx, windowPoint(ctx, 0.5f), 0.25f));
        s.settleMs(300)
                .check("it moved and kept its length — and the drag cost no rebuild", ctx -> {
                    float[] before = ctx.get(WINDOW_BEFORE);
                    ClipDocument.NotifyItem window = window(ctx);
                    ctx.log("time " + before[0] + " -> " + window.time() + ", duration " + before[1] + " -> " + window.duration()
                            + ", rebuilds " + ctx.<Integer>get(REBUILDS_AT) + " -> " + view(ctx).timeline().rebuildCount());
                    return window.time() - before[0] > 0.15f && Math.abs(window.duration() - before[1]) < 1e-3f
                            && view(ctx).timeline().rebuildCount() == ctx.<Integer>get(REBUILDS_AT);
                })
                .step("remember where it stands", ctx -> rememberWindow(ctx));
        EsUiTest.drag(s, "drag its RIGHT end half a second further", ctx -> windowEdgePoint(ctx, true),
                ctx -> shifted(ctx, windowEdgePoint(ctx, true), 0.5f));
        s.settleMs(300)
                .check("it grew from the end; the start stayed", ctx -> {
                    float[] before = ctx.get(WINDOW_BEFORE);
                    ClipDocument.NotifyItem window = window(ctx);
                    ctx.log("time " + before[0] + " -> " + window.time() + ", duration " + before[1] + " -> " + window.duration());
                    return window.duration() - before[1] > 0.3f && Math.abs(window.time() - before[0]) < 1e-3f;
                })
                .step("remember where it stands", ctx -> rememberWindow(ctx));
        EsUiTest.drag(s, "drag its LEFT end a quarter second later", ctx -> windowEdgePoint(ctx, false),
                ctx -> shifted(ctx, windowEdgePoint(ctx, false), 0.25f));
        s.settleMs(300)
                .check("its start moved and its end stayed: the window shortened from the front", ctx -> {
                    float[] before = ctx.get(WINDOW_BEFORE);
                    ClipDocument.NotifyItem window = window(ctx);
                    float endBefore = before[0] + before[1];
                    ctx.log("time " + before[0] + " -> " + window.time() + ", end " + endBefore + " -> " + window.endTime());
                    return window.time() - before[0] > 0.15f && Math.abs(window.endTime() - endBefore) < 1e-3f;
                })
                .step("double-click the middle of the window", ctx -> {
                    float[] at = windowPoint(ctx, 0.5f);
                    ctx.input().moveTo(at[0], at[1]);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
                    ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
                })
                .settleMs(300)
                .check("a double click on the window adds nothing on top of it", ctx -> {
                    ctx.log("notifies = " + doc(ctx).notifies().size());
                    return doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 2;
                });
        // a box that crosses the window's BODY and not its head still takes it: what a box select
        // means for a thing with a size
        s.step("start a box on empty space on the second track, under the window's far end", ctx -> {
                    ClipDocument.NotifyItem window = window(ctx);
                    float[] from = lanePoint(ctx, 1, window.time() + window.duration() * 0.9f);
                    float x = from[0];
                    ctx.require("nothing is drawn there", doc(ctx).notifies().stream().filter(n -> n.track() == 1)
                            .noneMatch(n -> Math.abs(view(ctx).timeline().timeToScreenX(n.time()) - x) < 8f));
                    ctx.put(BOX_FROM, from);
                    ctx.input().moveTo(from[0], from[1]);
                    ctx.input().mouseDown(from[0], from[1], Keys.MOUSE_LEFT);
                    ctx.input().dragTo(from[0] - 3, from[1] - 2, Keys.MOUSE_LEFT);
                })
                .step("drag it up over the window's body, short of its head", ctx -> {
                    float[] to = windowPoint(ctx, 0.6f);
                    ctx.put(BOX_TO, to);
                    ctx.input().dragTo(to[0], to[1], Keys.MOUSE_LEFT);
                })
                .step("release it", ctx -> {
                    float[] to = ctx.get(BOX_TO);
                    ctx.input().mouseUp(to[0], to[1], Keys.MOUSE_LEFT);
                }).settleMs(300)
                .check("the box took the window by its body", ctx -> {
                    ctx.log("selected on track 0 = " + selectedOn(ctx, 0).size() + ", on track 1 = " + selectedOn(ctx, 1).size());
                    return selectedOn(ctx, 0).equals(java.util.Set.of(window(ctx))) && selectedOn(ctx, 1).isEmpty();
                });
        EsUiTest.rightClickPoint(s, "right-click the middle of the window", ctx -> windowPoint(ctx, 0.5f));
        s.settleMs(300)
                .check("the menu is the notify's own — Delete and Replace with — not the lane's Add", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    List<String> branches = EsUiTest.menuBranches(ctx);
                    ctx.log("leaves " + leaves + ", branches " + branches);
                    return leaves.stream().anyMatch(l -> l.startsWith("Delete"))
                            && branches.stream().anyMatch(b -> b.startsWith("Replace with"))
                            && branches.stream().noneMatch(b -> b.startsWith("Add Notify"));
                });
        EsUiTest.clickMenuLeaf(s, "delete it from there", "Delete Selection");
        s.settleMs(300)
                .check("the window went, and the lane is back to the one placed notify", ctx ->
                        doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE) + 1
                                && doc(ctx).notifyById(ctx.get(WINDOW_ID)) == null && placed(ctx).track() == 1);

        // ---- 5. removing an occupied track takes its notifies; undo brings both back
        EsUiTest.rightClickPoint(s, "right-click the second track's header", ctx -> headerPoint(ctx, 1));
        s.settleMs(300)
                .check("the header's menu says how many notifies the track would take with it", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("leaves " + leaves);
                    return leaves.stream().anyMatch(t -> t.startsWith("Remove Notify Track") && t.contains("1"));
                });
        EsUiTest.clickMenuLeaf(s, "remove the track", "Remove Notify Track");
        s.settleMs(400)
                .check("the track and its notify are gone", ctx -> {
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames() + ", notifies = " + doc(ctx).notifies().size());
                    return doc(ctx).notifyTrackNames().equals(List.of("Feet"))
                            && doc(ctx).notifies().size() == ctx.<Integer>get(NOTIFIES_BEFORE)
                            && headers(ctx).size() == 1;
                })
                .step("undo", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .settleMs(300)
                .check("undo brought the track back with its notify, as it was", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames() + ", placed "
                            + (placed == null ? "none" : placed.type() + " on track " + placed.track()));
                    return doc(ctx).notifyTrackNames().equals(List.of("Feet", "Hands")) && placed != null
                            && placed.track() == 1 && placed.instance() instanceof ScriptNotify
                            && RENAMED.equals(placed.label());
                });

        // ---- 6. Insert Notify Track above the first: everything below moves down one
        EsUiTest.rightClickPoint(s, "right-click the first track's header", ctx -> headerPoint(ctx, 0));
        s.settleMs(300);
        EsUiTest.clickMenuLeaf(s, "pick Insert Notify Track", "Insert Notify Track");
        s.settleMs(400)
                .check("a track was inserted above, and the notify moved down with its track", ctx -> {
                    ClipDocument.NotifyItem placed = placed(ctx);
                    ctx.log("tracks = " + doc(ctx).notifyTrackNames() + ", placed on track "
                            + (placed == null ? "-" : placed.track()) + ", headers " + headers(ctx).size());
                    return doc(ctx).notifyTrackNames().equals(List.of("1", "Feet", "Hands")) && placed != null
                            && placed.track() == 2 && headers(ctx).size() == 3;
                });

        // ---- 7. the file carries the tracks by name, and the notify on the track it stands on
        s.step("save", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_clip_save"))
                .settleMs(600)
                .check("saving cleared the dirty flag", ctx -> !view(ctx).isDirty())
                .check("the file carries three named tracks and the notify on the third", ctx -> {
                    Clip fromDisk = EsUiTest.readClip(ctx.get(COPY_FILE));
                    ctx.require("the copy re-read from disk", fromDisk != null);
                    List<String> names = new ArrayList<>();
                    for (int i = 0; i < fromDisk.notifyTrackCount(); i++) {
                        names.add(fromDisk.notifyTrack(i).name());
                    }
                    int placedIndex = -1;
                    for (int i = 0; i < fromDisk.notifyCount(); i++) {
                        if (fromDisk.notify(i).id() == ctx.<Integer>get(PLACED_ID)) {
                            placedIndex = i;
                        }
                    }
                    ctx.log("on disk: tracks " + names + ", notifies " + fromDisk.notifyCount()
                            + ", the placed one at index " + placedIndex);
                    if (placedIndex < 0) {
                        return false;
                    }
                    NotifyEvent placed = fromDisk.notify(placedIndex);
                    return names.equals(List.of("1", "Feet", "Hands")) && placed.track() == 2
                            && placed.instance() instanceof ScriptNotify && RENAMED.equals(placed.label());
                })
                .screenshot("96_notify_tracks");

        // ---- 8. the clip viewport's View menu, and FX Scrub in it: a clip editor scrubs effects
        // the same way a montage editor does. The replay itself is pinned in PreviewFxTimelineTest
        // and end to end in the montage scenario; what this proves is that this editor is wired to
        // it at all — the switch was only ever on the montage's top bar, and the author asked for
        // both.
        s.group("the clip viewport's FX Scrub holds the effects to the playhead", g -> {
            g.step("stop, and put a timed effect window on the clip", ctx -> {
                view(ctx).preview().stop();
                view(ctx).state().setScrubFx(false);   // this group is about turning it ON
                ClipDocument document = doc(ctx);
                float length = document.duration();
                ctx.require("the clip is long enough to scrub inside a window", length > 1f);
                float at = length * 0.2f;
                TimedPhotonFxNotify effect = new TimedPhotonFxNotify(TEST_FX);
                ClipDocument.NotifyItem window = document.addNotify(at, 0, effect);
                document.setNotifyDuration(window, length * 0.6f);
                ctx.put(SCRUB_WINDOW_ID, window.id());
                // ⚠️ A fixed 0.3 s into the window, not a fraction of the clip: this FX is fifty
                // ticks long and this clip is sixteen seconds, so "15% of the way in" landed 2.5 s
                // after the notify — a replay that correctly showed an effect which had already died.
                float scrubTo = at + 0.3f;
                ctx.put(SCRUB_AT, scrubTo);
                view(ctx).state().setPlayhead(scrubTo);
                view(ctx).preview().driver().setTime(scrubTo);
            }).settleMs(400)
                    .check("nothing is on screen: a stopped preview shows no effect for a window it stands in", ctx -> {
                        ctx.log("particles before the switch: " + effects(ctx).liveParticles());
                        return effects(ctx).liveParticles() == 0;
                    });
            EsUiTest.pickViewOption(g, "turn FX Scrub on", "#es_clip_view_options", "FX Scrub");
            g.settleMs(400)
                    .check("the menu entry wrote the setting, and the moment shows its effect", ctx -> {
                        int live = effects(ctx).liveParticles();
                        ctx.put(SCRUB_PARTICLES, live);
                        var window = doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID));
                        ctx.log("scrubFx = " + view(ctx).state().scrubFx() + ", particles " + live
                                + ", playhead " + view(ctx).state().playhead()
                                + ", window " + (window == null ? "gone"
                                : "[" + window.time() + ", " + window.endTime() + ")"));
                        return view(ctx).state().scrubFx() && live > 0;
                    });
            // ⚠️ > 0 as well as "the same": an empty scene is trivially the same as an empty scene,
            // and that is exactly what a preview whose effects are not held to the playhead shows.
            // ⚠️ An idle step, then the check. A settle idles AFTER its own step and the builder gives
            // it to the next one added, so `settleMs(900).check(..)` spent the second after asserting.
            g.settleMs(900).step("stand still with the playhead where it is", ctx -> { });
            g.check("a second of standing still changes nothing: the scene is paused with the playhead", ctx -> {
                int now = effects(ctx).liveParticles();
                ctx.log("particles after a second of standing still: " + ctx.<Integer>get(SCRUB_PARTICLES) + " -> " + now);
                return now > 0 && now == ctx.<Integer>get(SCRUB_PARTICLES);
            });
            g.step("move the window past the playhead, leaving the playhead alone", ctx ->
                            doc(ctx).moveNotify(doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID)),
                                    ctx.<Float>get(SCRUB_AT) + 0.1f))
                    .settleMs(500)
                    .check("the effect goes: at this playhead its window has not opened yet", ctx -> {
                        int now = effects(ctx).liveParticles();
                        ctx.log("particles after the edit: " + now + ", playhead " + view(ctx).state().playhead());
                        return now == 0;
                    });
            g.step("take the window away and put the viewport back", ctx -> {
                var window = doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID));
                if (window != null) {
                    doc(ctx).removeNotify(window);
                }
            }).settleMs(300);
            EsUiTest.pickViewOption(g, "turn FX Scrub off again", "#es_clip_view_options", "FX Scrub");
            g.settleMs(300)
                    .check("it is off and the window is gone", ctx -> !view(ctx).state().scrubFx()
                            && doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID)) == null);
        });

        // ---- 8b. and Clear FX On Loop beside it: coming round takes the last round's effects with
        // it. The window sits at the very end of the clip, so the effect it leaves in the air —
        // fifty ticks, far longer than the second the playhead needs to pass the wrap — would still
        // be there on the way round without this.
        s.group("the clip viewport's Clear FX On Loop empties the scene each round", g -> {
            g.step("put a window just before the end of a looping clip and play into it", ctx -> {
                view(ctx).state().setClearFxOnLoop(false);   // this group is about turning it ON
                ClipDocument document = doc(ctx);
                document.setLoop(true);
                float length = document.duration();
                // ⚠️ Required, not assumed: the check below is "the scene is empty while the playhead
                // is still in the clip's first second", and it only means anything while the effect
                // (fifty ticks) would still be alive at that point. On a clip under ~3 s the wrap and
                // the effect's natural death would coincide and the group would pass regardless.
                ctx.require("the clip is long enough for the wrap to beat the effect's own death",
                        length > 3f);
                var window = document.addNotify(length - 0.5f, 0, new TimedPhotonFxNotify(TEST_FX));
                document.setNotifyDuration(window, 0.4f);
                ctx.put(SCRUB_WINDOW_ID, window.id());
                view(ctx).state().setPlayhead(length - 0.7f);
                view(ctx).preview().driver().setTime(length - 0.7f);
            }).settleMs(300);
            EsUiTest.pickViewOption(g, "turn Clear FX On Loop on", "#es_clip_view_options", "Clear FX On Loop");
            g.settleMs(200)
                    .check("the menu entry wrote the setting", ctx -> view(ctx).state().clearFxOnLoop())
                    .step("play", ctx -> view(ctx).preview().play());
            g.timeoutMs(20_000).waitUntil("the window puts an effect in the air", ctx -> {
                int now = effects(ctx).liveParticles();
                ctx.log("particles while playing: " + now + ", playhead " + view(ctx).state().playhead());
                return now > 0;
            });
            // ⚠️ Judged BEFORE the effect could have died of old age: the playhead runs at one second
            // per second, so while it is still in the clip's first second at most a second has passed
            // since the wrap and a fifty-tick effect is only half spent. Without the switch this
            // scene is not empty here.
            g.timeoutMs(30_000).waitUntil("and the round comes round to an empty scene", ctx -> {
                float at = view(ctx).state().playhead();
                int now = effects(ctx).liveParticles();
                ctx.log("playhead " + at + ", particles " + now);
                return at < 1f && now == 0;
            });
            g.step("stop and put the clip back as it was", ctx -> {
                view(ctx).preview().stop();
                var window = doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID));
                if (window != null) {
                    doc(ctx).removeNotify(window);
                }
                doc(ctx).setLoop(false);
            }).settleMs(200);
            EsUiTest.pickViewOption(g, "turn it off again", "#es_clip_view_options", "Clear FX On Loop");
            g.settleMs(300)
                    .check("both are back as they were", ctx -> !view(ctx).state().clearFxOnLoop()
                            && doc(ctx).notifyById(ctx.get(SCRUB_WINDOW_ID)) == null);
        });

        // ---- the Attack Window's own rows (doc 32 §3.2). What is asserted here is the thing an
        // author cannot work around: that the panel says what each setting is for, and that
        // choosing where the volume comes from changes which settings are on it at all.
        attackWindowRows(s);
    }

    /**
     * <b>An Attack Window as the author meets it</b>: placed from the same menu as every other
     * window, three folds that say what they are, and a volume fold that is <i>rebuilt</i> when the
     * source mode changes — Volumes needs an object type, Shape needs a shape and a bone, and a row
     * for the mode you are not in is a row that does nothing.
     */
    private static void attackWindowRows(ScenarioBuilder s) {
        String attackWindow = Component.translatable(AttackNotify.TYPE.langKey()).getString();
        s.group("an Attack Window says what swings, what it hits and what a hit does", g -> {
            // before the window is inspected: the More Actions list is drawn only when there is a kind to add
            g.step("a mod registers a kind of attack action", ctx -> ctx.log("registered " + MarkAction.TYPE.id()));
            EsUiTest.rightClickPoint(g, "right-click empty space for an attack window",
                    ctx -> lanePoint(ctx, 0, freeTimeOn(ctx, 0, PLACE_AT + 5f, 0.6f)));
            g.settleMs(300);
            EsUiTest.hoverMenuBranch(g, "open Add Notify State... for an attack", "Add Notify State...");
            g.settleMs(300);
            EsUiTest.clickMenuLeaf(g, "pick Attack Window", attackWindow);
            g.settleMs(400)
                    .check("an Attack Window landed, and it is a window", ctx -> {
                        ClipDocument.NotifyItem item = attackNotifyItem(ctx);
                        ctx.log(item == null ? "no attack window" : "attack window at " + item.time()
                                + " for " + item.duration());
                        return item != null && item.isState() && item.type() == AttackNotify.TYPE;
                    })
                    // ⚠️⚠️ The complaint that started the Anim Dynamics round, asked of this panel
                    // before anybody has to make it: a fold with no title is a wall of anonymous
                    // rows, and a row with no tooltip is a number nobody can set on purpose.
                    .check("its three folds are titled, and everything under them says what it does", ctx -> {
                        List<String> expected = List.of(
                                Component.translatable("es.notify.attack.volume").getString(),
                                Component.translatable("es.notify.attack.targets").getString(),
                                Component.translatable("es.notify.attack.actions").getString());
                        List<String> found = new ArrayList<>();
                        List<String> silent = new ArrayList<>();
                        int fields = 0;
                        for (ConfiguratorGroup group : detailGroups(ctx)) {
                            String title = group.getLabel().getString();
                            if (!expected.contains(title)) {
                                continue;
                            }
                            found.add(title);
                            if (!group.tip.isDisplayed()) {
                                silent.add(title);
                            }
                            fields += silentRows(group, silent);
                        }
                        ctx.log("folds " + found + ", " + fields + " rows under them, "
                                + silent.size() + " without a tooltip: " + silent);
                        return found.equals(expected) && fields >= 7 && silent.isEmpty();
                    })
                    .check("in Volumes mode it asks which object type and which part of the body, not for a shape", ctx -> {
                        List<String> labels = detailLabels(ctx);
                        ctx.log("rows: " + labels);
                        return labels.contains(Component.translatable("es.notify.attack.source_channel").getString())
                                // ⚠️ "Under": the volumes it swings are the ones below one object, so a
                                // blade in one hand is not the shield volume on the other arm
                                && labels.contains(Component.translatable("es.notify.attack.source_under").getString())
                                && !labels.contains(Component.translatable("es.notify.bone").getString())
                                && attackNotify(ctx).sourceMode() == AttackNotify.SourceMode.VOLUMES;
                    })
                    // ⚠️ In Volumes mode there is nothing to drag: the offsets exist on the notify but
                    // the volumes are the prefab's colliders, which have gizmos of their own. A gizmo
                    // that wrote fields nothing reads would be worse than none — the author drags it,
                    // the volume does not move, and the asset has changed.
                    .check("no gizmo while the window swings the prefab's own volumes", ctx -> {
                        var target = view(ctx).preview().gizmoTarget();
                        ctx.log("gizmo in Volumes mode = "
                                + (target == null ? null : target.getClass().getSimpleName()));
                        return !(target instanceof NotifyOffsetHandle handle
                                && handle.placed() == attackNotify(ctx));
                    })
                    // ⚠️ Through the widget's own setter, which is what a click on the dropdown
                    // does; setting the field would leave the row's writer alone and test nothing.
                    .step("choose a shape on a bone instead", ctx -> {
                        String label = Component.translatable("es.notify.attack.source_mode").getString();
                        for (SelectorConfigurator<?> row : rows(ctx, SelectorConfigurator.class)) {
                            if (label.equals(row.getLabel().getString())) {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<Object> selector = (SelectorConfigurator<Object>) row;
                                selector.selector.setSelected(AttackNotify.SourceMode.SHAPE);
                                return;
                            }
                        }
                        ctx.require("the source mode row is on screen", false);
                    })
                    .settleMs(400)
                    .check("the fold rebuilt itself onto the shape, its bone and its offsets", ctx -> {
                        List<String> labels = detailLabels(ctx);
                        ctx.log("rows now: " + labels);
                        return attackNotify(ctx).sourceMode() == AttackNotify.SourceMode.SHAPE
                                && labels.contains(Component.translatable("es.notify.bone").getString())
                                && labels.contains(Component.translatable("es.collider.offset").getString())
                                && labels.contains(Component.translatable("es.collider.rotation").getString())
                                && !labels.contains(Component.translatable("es.notify.attack.source_under").getString());
                    })
                    // ⚠️⚠️ The other report of this round, as an assertion: <i>"用 sphere,有 half extents
                    // 和 half height,调了感觉不知道会发生什么?只有调 radius 才会真的感受到 collider 的形状
                    // 有变化"</i>. A shape offers the numbers its kind has and no others — and because
                    // EsShape draws its own rows, this holds for a collider component too.
                    .step("make the window's volume a sphere", ctx -> {
                        String label = Component.translatable("es.collider.kind").getString();
                        for (SelectorConfigurator<?> row : rows(ctx, SelectorConfigurator.class)) {
                            if (label.equals(row.getLabel().getString())) {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<Object> selector = (SelectorConfigurator<Object>) row;
                                selector.selector.setSelected(EsShape.Kind.SPHERE);
                                return;
                            }
                        }
                        ctx.require("the shape's kind row is on screen", false);
                    })
                    .settleMs(400)
                    .check("a sphere asks for a radius, and for nothing a sphere does not have", ctx -> {
                        List<String> labels = detailLabels(ctx);
                        ctx.log("shape rows: " + labels);
                        return attackNotify(ctx).shape().shape.kind == EsShape.Kind.SPHERE
                                && labels.contains(Component.translatable("es.collider.radius").getString())
                                && !labels.contains(Component.translatable("es.collider.half_extents").getString())
                                && !labels.contains(Component.translatable("es.collider.half_height").getString());
                    })
                    .step("and a capsule adds the one it does", ctx -> {
                        String label = Component.translatable("es.collider.kind").getString();
                        for (SelectorConfigurator<?> row : rows(ctx, SelectorConfigurator.class)) {
                            if (label.equals(row.getLabel().getString())) {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<Object> selector = (SelectorConfigurator<Object>) row;
                                selector.selector.setSelected(EsShape.Kind.CAPSULE);
                                return;
                            }
                        }
                    })
                    .settleMs(400)
                    .check("a capsule asks for a radius and a half height, and still no box extents", ctx -> {
                        List<String> labels = detailLabels(ctx);
                        ctx.log("shape rows: " + labels);
                        return labels.contains(Component.translatable("es.collider.radius").getString())
                                && labels.contains(Component.translatable("es.collider.half_height").getString())
                                && !labels.contains(Component.translatable("es.collider.half_extents").getString());
                    })
                    // ⚠️⚠️⚠️ <b>Without re-selecting the notify.</b> The reported bug: "切换过去也不会
                    // 显示" — the gizmo appeared only if the notify happened to be in Shape mode at the
                    // moment it was clicked, because the mode row rebuilds its own sub-rows without the
                    // inspection running again. The gizmo is now reconciled per frame by the preview
                    // (PreviewAttackVolume.placementIsLive), so it follows the mode. Nothing between the
                    // mode switch above and this check touches the timeline.
                    //
                    // ⚠️ The report's other half: <i>"选中 attack window,是不是应该高亮渲染一下设置的
                    // shape 呢...并且最好提供 gizmo 能够直接调整 shape"</i>. The volume is drawn in the
                    // preview from this same handle, so the outline cannot disagree with the thing being
                    // dragged.
                    .check("a shape on a bone gets the viewport's gizmo, at the body since no bone is named", ctx -> {
                        var target = view(ctx).preview().gizmoTarget();
                        ESObject body = view(ctx).preview().previewRoot();
                        ctx.log("gizmo target = " + (target == null ? null : target.getClass().getSimpleName()));
                        if (!(target instanceof NotifyOffsetHandle handle) || body == null) {
                            return false;
                        }
                        Vector3f bodyAt = body.transform().localToWorld().getTranslation(new Vector3f());
                        ctx.log("gizmo at " + handle.position() + ", body at " + bodyAt);
                        return handle.placed() == attackNotify(ctx)
                                && handle.position().distance(bodyAt) < 1e-3f;
                    })
                    // ⚠️ The scale handle IS the shape's size — there is no scale field, deliberately,
                    // so dragging it has to move the numbers the runtime sweeps rather than a second
                    // multiplier beside them. A capsule takes its radius across and its half height up.
                    .step("drag the gizmo's scale to twice across and three times up", ctx -> {
                        var target = view(ctx).preview().gizmoTarget();
                        ctx.require("the gizmo has a target", target != null);
                        EsShape shape = attackNotify(ctx).shape().shape;
                        ctx.put(SHAPE_RADIUS, shape.radius);
                        ctx.put(SHAPE_HALF_HEIGHT, shape.halfHeight);
                        target.localScale(new Vector3f(shape.radius * 2f, shape.halfHeight * 3f,
                                shape.radius * 2f));
                    })
                    .settleMs(200)
                    .check("the capsule really grew, in its own two numbers", ctx -> {
                        EsShape shape = attackNotify(ctx).shape().shape;
                        float radius = ctx.get(SHAPE_RADIUS);
                        float halfHeight = ctx.get(SHAPE_HALF_HEIGHT);
                        ctx.log("radius " + radius + " -> " + shape.radius
                                + ", half height " + halfHeight + " -> " + shape.halfHeight);
                        return Math.abs(shape.radius - radius * 2f) < 1e-3f
                                && Math.abs(shape.halfHeight - halfHeight * 3f) < 1e-3f;
                    })
                    // and back, which is what says the gizmo follows the mode rather than merely
                    // appearing once: the same notify, still inspected, stops having a placement
                    .step("switch the volume back to the prefab's colliders", ctx -> {
                        String label = Component.translatable("es.notify.attack.source_mode").getString();
                        for (SelectorConfigurator<?> row : rows(ctx, SelectorConfigurator.class)) {
                            if (label.equals(row.getLabel().getString())) {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<Object> selector = (SelectorConfigurator<Object>) row;
                                selector.selector.setSelected(AttackNotify.SourceMode.VOLUMES);
                                return;
                            }
                        }
                        ctx.require("the source mode row is on screen", false);
                    })
                    .settleMs(400)
                    .check("and the gizmo goes with it, without re-selecting anything either", ctx -> {
                        var target = view(ctx).preview().gizmoTarget();
                        ctx.log("gizmo after switching back = "
                                + (target == null ? null : target.getClass().getSimpleName()));
                        return !(target instanceof NotifyOffsetHandle handle
                                && handle.placed() == attackNotify(ctx));
                    })
                    .step("and to a shape again, for the rows below", ctx -> {
                        String label = Component.translatable("es.notify.attack.source_mode").getString();
                        for (SelectorConfigurator<?> row : rows(ctx, SelectorConfigurator.class)) {
                            if (label.equals(row.getLabel().getString())) {
                                @SuppressWarnings("unchecked")
                                SelectorConfigurator<Object> selector = (SelectorConfigurator<Object>) row;
                                selector.selector.setSelected(AttackNotify.SourceMode.SHAPE);
                                return;
                            }
                        }
                        ctx.require("the source mode row is on screen", false);
                    })
                    .settleMs(400)
                    .step("give the hit a number to carry", ctx ->
                            EsUiTest.pressIn(ctx, view(ctx).details(), "es_attack_set_by_caller_add"))
                    .settleMs(400)
                    .check("the window carries a Set By Caller row, and it is a tag and a number", ctx -> {
                        int rows = attackNotify(ctx).actions().setByCaller.size();
                        List<String> labels = detailLabels(ctx);
                        ctx.log("set by caller rows " + rows + ", labels " + labels);
                        return rows == 1
                                && labels.contains(Component.translatable("es.notify.attack.set_by_caller_tag").getString())
                                && labels.contains(Component.translatable("es.notify.attack.set_by_caller_value").getString());
                    })
                    .step("ask for one more action", ctx ->
                            EsUiTest.pressIn(ctx, view(ctx).details(), "es_attack_more_add"))
                    .settleMs(300);
            EsUiTest.clickMenuLeaf(g, "pick the kind the mod registered", MarkAction.ID);
            g.settleMs(400)
                    .check("the window carries one of that kind, drawn under its name with its own row", ctx -> {
                        var more = attackNotify(ctx).actions().more;
                        List<String> labels = detailLabels(ctx);
                        ctx.log("more actions " + more + ", labels " + labels);
                        return more.size() == 1 && more.getFirst() instanceof MarkAction
                                && labels.contains(MarkAction.ID)
                                && labels.contains(MarkAction.STRENGTH);
                    })
                    .step("take it off the clip again", ctx -> {
                        ClipDocument.NotifyItem item = attackNotifyItem(ctx);
                        if (item != null) {
                            doc(ctx).removeNotify(item);
                        }
                    })
                    .settleMs(200)
                    .check("and it is gone", ctx -> attackNotifyItem(ctx) == null);
        });
    }

    /**
     * A kind of attack action as a mod registers one — with no translation, so it is listed and titled
     * by its id. Registered when the scenario first names it, not when the class list is read.
     */
    public static final class MarkAction extends AttackAction {
        /** Constants, so naming them while the steps are built does not load the class. */
        static final String ID = "estest:mark";
        static final String STRENGTH = "estest.mark.strength";
        static final AttackActionTypes.Type<MarkAction> TYPE = AttackActionTypes.register(ID, MarkAction::new);

        @Configurable(name = STRENGTH)
        public float strength = 1f;

        @Override
        public AttackActionTypes.Type<?> type() {
            return TYPE;
        }

        @Override
        public void run(Hit hit) {
        }
    }

    /** The one Attack Window in the document, or null. */
    @Nullable
    private static ClipDocument.NotifyItem attackNotifyItem(TestContext ctx) {
        for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
            if (item.instance() instanceof AttackNotify) {
                return item;
            }
        }
        return null;
    }

    private static AttackNotify attackNotify(TestContext ctx) {
        ClipDocument.NotifyItem item = attackNotifyItem(ctx);
        ctx.require("the attack window is in the document", item != null);
        return (AttackNotify) item.instance();
    }

    /** Every configurator group the Details panel has on screen, at any depth. */
    private static List<ConfiguratorGroup> detailGroups(TestContext ctx) {
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collectRows(view(ctx).details(), ConfiguratorGroup.class, groups);
        return groups;
    }

    /** The label of every row the Details panel is drawing. */
    private static List<String> detailLabels(TestContext ctx) {
        List<String> labels = new ArrayList<>();
        for (Configurator row : rows(ctx, Configurator.class)) {
            labels.add(row.getLabel().getString());
        }
        return labels;
    }

    /**
     * Walks a fold's rows, adding the ones with no tooltip to {@code silent}, and answers how many
     * it looked at. A row's own inline widgets are not rows — the three boxes of a vector share the
     * vector's tooltip — so this follows configurators and array items and stops there.
     */
    private static int silentRows(ConfiguratorGroup group, List<String> silent) {
        int rows = 0;
        for (Configurator configurator : group.getConfigurators()) {
            rows++;
            if (configurator instanceof com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup.ItemConfigurator item) {
                if (item.inner instanceof ConfiguratorGroup inner) {
                    rows += silentRows(inner, silent);
                }
                continue;
            }
            if (!configurator.tip.isDisplayed()) {
                silent.add(configurator.getLabel().getString());
            }
            if (configurator instanceof ConfiguratorGroup nested) {
                rows += silentRows(nested, silent);
            }
        }
        return rows;
    }

    // ---- gestures ------------------------------------------------------------------------------

    /**
     * Retypes the open rename box: click into it, clear it with backspaces, type the name one
     * character at a time — asserting after <b>each</b>, because a box rebuilt under the cursor
     * drops what came before and still shows the last keystroke — then Enter.
     */
    private static void typeName(ScenarioBuilder s, String name) {
        s.step("type '" + name + "' into the rename box and press Enter", ctx -> {
            TextField field = renameField(ctx);
            ctx.require("the rename box is open", field != null);
            clickInto(ctx, field);
            clearField(ctx, field);
            typeInto(ctx, field, name);
            ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
            ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
        });
    }

    private static void clickInto(TestContext ctx, UIElement field) {
        float x = field.getPositionX() + field.getSizeWidth() - 4f;
        float y = field.getPositionY() + field.getSizeHeight() / 2f;
        ctx.input().moveTo(x, y);
        ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
        ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
    }

    /** ⚠️ Backspaces, not Ctrl+A: select-all does not reach an LDLib2 text field. */
    private static void clearField(TestContext ctx, TextField field) {
        int length = field.getText().length();
        for (int i = 0; i < length + 2; i++) {
            ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
            ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
        }
        ctx.require("the field is empty", field.getText().isEmpty());
    }

    private static void typeInto(TestContext ctx, TextField field, String text) {
        StringBuilder typed = new StringBuilder();
        for (char c : text.toCharArray()) {
            ctx.input().charTyped(c, 0);
            typed.append(c);
            String shown = field.getText();
            ctx.require("after '" + c + "' the field reads '" + typed + "', not '" + shown + "'",
                    typed.toString().equals(shown));
        }
    }

    // ---- what is on screen ---------------------------------------------------------------------

    /** The notify track headers, top to bottom. */
    private static List<UIElement> headers(TestContext ctx) {
        List<UIElement> headers = new ArrayList<>();
        for (UIElement candidate : EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_notify_header_")) {
            if (candidate.isDisplayed()) {
                headers.add(candidate);
            }
        }
        return headers;
    }

    private static UIElement header(TestContext ctx, int index) {
        var found = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_notify_header_" + index);
        ctx.require("track " + index + "'s header is on screen", !found.isEmpty());
        return found.get(0);
    }

    private static String headerText(TestContext ctx, int index) {
        return EsUiTest.textOf(header(ctx, index));
    }

    private static float[] headerPoint(TestContext ctx, int index) {
        UIElement header = header(ctx, index);
        return new float[]{header.getPositionX() + header.getSizeWidth() / 2f,
                header.getPositionY() + header.getSizeHeight() / 2f};
    }

    /** The open rename box, or null when no header is being renamed. */
    @Nullable
    private static TextField renameField(TestContext ctx) {
        for (UIElement candidate : EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), NotifyTrackEditor.RENAME_FIELD_ID)) {
            if (candidate instanceof TextField field) {
                return field;
            }
        }
        return null;
    }

    /** A point on notify track {@code lane} at {@code time}. */
    private static float[] lanePoint(TestContext ctx, int lane, float time) {
        var lanes = EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_lane_notify");
        ctx.require("notify track " + lane + " is on screen (" + lanes.size() + " lanes)", lanes.size() > lane);
        UIElement row = lanes.get(lane);
        float x = view(ctx).timeline().timeToScreenX(time);
        float y = row.getPositionY() + row.getSizeHeight() / 2f;
        ctx.log("track " + lane + " at " + time + "s draws at " + x + "," + y);
        return new float[]{x, y};
    }

    /** The effect notify's first property animation, as the keyframed kind this section drives. */
    private static FxPropertyDrive curveDrive(TestContext ctx) {
        var drives = ((TimedPhotonFxNotify) effectNotify(ctx).instance()).drives();
        ctx.require("the notify has a property animation", !drives.isEmpty());
        ctx.require("and it is the keyframed kind", drives.get(0) instanceof FxPropertyDrive);
        return (FxPropertyDrive) drives.get(0);
    }

    /** One step off the history stack, logged — the drive row's drags are undone one at a time. */
    private static void undoOnce(ScenarioBuilder s, String label) {
        s.step(label, ctx -> {
            int depth = EsUiTest.editor(ctx).historyView.getUndoStack().size();
            ctx.log("history is " + depth + " deep, undoing the top of it");
            EsUiTest.editor(ctx).historyView.undo();
        }).settleMs(400);
    }

    /**
     * The centre of the drive row's {@code index}-th keyframe element, left to right.
     *
     * <p>By screen order rather than by element id: an id carries the key's <i>index in the
     * channel</i>, which is renumbered the moment a drag takes one key past another — so "the one on
     * the left" is the only way for a scenario to mean the same key twice.
     */
    private static float[] driveKeyPoint(TestContext ctx, int index) {
        var keys = new ArrayList<>(EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_key_drive_"));
        keys.removeIf(key -> !key.isDisplayed());
        ctx.require("the drive row has at least " + (index + 1) + " keyframe elements", keys.size() > index);
        keys.sort(java.util.Comparator.comparingDouble(UIElement::getPositionX));
        UIElement key = keys.get(index);
        return new float[]{key.getPositionX() + key.getSizeWidth() / 2f,
                key.getPositionY() + key.getSizeHeight() / 2f};
    }

    /** The window §4e adds on the first track. */
    private static ClipDocument.NotifyItem window(TestContext ctx) {
        ClipDocument.NotifyItem item = doc(ctx).notifyById(ctx.get(WINDOW_ID));
        ctx.require("the window is in the document", item != null);
        return item;
    }

    private static void rememberWindow(TestContext ctx) {
        ctx.put(WINDOW_BEFORE, new float[]{window(ctx).time(), window(ctx).duration()});
    }

    /** A point inside the window, {@code fraction} of the way from its start to its end. */
    private static float[] windowPoint(TestContext ctx, float fraction) {
        ClipDocument.NotifyItem window = window(ctx);
        return lanePoint(ctx, window.track(), window.time() + window.duration() * fraction);
    }

    /** A point inside one of the window's {@link PointLaneEditor#EDGE_PX} grab zones — a pixel and a half in from the end. */
    private static float[] windowEdgePoint(TestContext ctx, boolean end) {
        ClipDocument.NotifyItem window = window(ctx);
        float[] at = lanePoint(ctx, window.track(), end ? window.endTime() : window.time());
        at[0] += end ? -1.5f : 1.5f;
        return at;
    }

    /** {@code at}, moved {@code seconds} along the timeline at its current scale. */
    private static float[] shifted(TestContext ctx, float[] at, float seconds) {
        return new float[]{at[0] + seconds * view(ctx).timeline().scale(), at[1]};
    }

    /** The window's own element: the lane item under its middle. */
    @Nullable
    private static UIElement windowElement(TestContext ctx) {
        float[] middle = windowPoint(ctx, 0.5f);
        for (UIElement item : EsUiTest.descendantsWithIdPrefix(view(ctx).timeline(), "es_clip_item_notify")) {
            if (middle[0] >= item.getPositionX() && middle[0] <= item.getPositionX() + item.getSizeWidth()
                    && middle[1] >= item.getPositionY() && middle[1] <= item.getPositionY() + item.getSizeHeight()) {
                return item;
            }
        }
        return null;
    }

    /** A time at or after {@code from} on track {@code lane} with nothing within {@code clear} seconds either side of the second after it. */
    private static float freeTimeOn(TestContext ctx, int lane, float from, float clear) {
        float t = from;
        for (int attempt = 0; attempt < 20; attempt++) {
            float candidate = t;
            boolean free = doc(ctx).notifies().stream().filter(n -> n.track() == lane)
                    .noneMatch(n -> n.endTime() > candidate - clear && n.time() < candidate + 1f + clear);
            if (free) {
                return candidate;
            }
            t += 0.5f;
        }
        return t;
    }

    /** The notify this scenario placed, found by the id it was given — the one thing undo keeps. */
    private static ClipDocument.NotifyItem placed(TestContext ctx) {
        ClipDocument.NotifyItem item = doc(ctx).notifyById(ctx.get(PLACED_ID));
        ctx.require("the placed notify is in the document", item != null);
        return item;
    }

    /** The second notify, the one §4d puts on the first track. */
    private static ClipDocument.NotifyItem second(TestContext ctx) {
        ClipDocument.NotifyItem item = doc(ctx).notifyById(ctx.get(SECOND_ID));
        ctx.require("the second notify is in the document", item != null);
        return item;
    }

    /** What notify track {@code lane} has selected — its own row's state, which is what a drag or Delete reads. */
    private static java.util.Set<ClipDocument.NotifyItem> selectedOn(TestContext ctx, int lane) {
        for (com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack row : view(ctx).timeline().visibleRows()) {
            if (row.key().equals("notify:" + lane)) {
                return com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor
                        .selectionOf(view(ctx).timeline().stateForTest(row));
            }
        }
        ctx.require("notify row " + lane + " exists", false);
        throw new IllegalStateException();
    }

    /** The Time row of the inspected notify, by its label — its position shifts with the notify's kind. */
    @Nullable
    private static NumberConfigurator timeRow(TestContext ctx) {
        String label = Component.translatable("es.clip.notify.time").getString();
        for (NumberConfigurator row : rows(ctx, NumberConfigurator.class)) {
            if (label.equals(row.getLabel().getString())) {
                return row;
            }
        }
        return null;
    }

    private static <T> List<T> rows(TestContext ctx, Class<T> type) {
        List<T> out = new ArrayList<>();
        collectRows(view(ctx).details(), type, out);
        return out;
    }

    private static <T> void collectRows(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collectRows(child, type, out);
        }
    }

    /** The preview body's effect registry, or null when nothing has registered there yet. */
    @Nullable
    private static LivePhotonFx liveEffects(TestContext ctx) {
        var root = view(ctx).preview().previewRoot();
        var tree = root == null ? null : root.tree();
        return tree == null ? null : LivePhotonFx.existing(tree);
    }

    /** The one Timed Effect notify in the document, or null. */
    @Nullable
    private static ClipDocument.NotifyItem effectNotify(TestContext ctx) {
        for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
            if (item.instance() instanceof TimedPhotonFxNotify) {
                return item;
            }
        }
        return null;
    }

    private static PreviewPhotonFx effects(TestContext ctx) {
        var effects = view(ctx).preview().previewPhotonFx();
        ctx.require("the preview has a particle scene", effects != null);
        return effects;
    }

    /** The one Play Sound notify in the document, or null. */
    @Nullable
    private static ClipDocument.NotifyItem soundNotify(TestContext ctx) {
        for (ClipDocument.NotifyItem item : doc(ctx).notifies()) {
            if (item.instance() instanceof PlaySoundNotify) {
                return item;
            }
        }
        return null;
    }

    /** The Play button the sound row draws beside the picker, by what it says; null when Details has none. */
    @Nullable
    private static UIElement playButton(TestContext ctx) {
        String play = Component.translatable("es.notify.sound.play").getString();
        for (com.lowdragmc.lowdraglib2.gui.ui.elements.Button button
                : rows(ctx, com.lowdragmc.lowdraglib2.gui.ui.elements.Button.class)) {
            if (EsUiTest.textOf(button).equals(play)) {
                return button;
            }
        }
        return null;
    }

    private static float[] centreOf(@Nullable UIElement element) {
        if (element == null) {
            throw new IllegalStateException("the Play button is not on screen");
        }
        return new float[]{element.getPositionX() + element.getSizeWidth() / 2f,
                element.getPositionY() + element.getSizeHeight() / 2f};
    }

    private static List<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> probes(
            List<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> heard) {
        List<net.neoforged.neoforge.client.event.sound.PlaySoundEvent> probes = new ArrayList<>();
        for (var event : heard) {
            if (PROBE_SOUND.equals(event.getOriginalSound().getLocation().toString())) {
                probes.add(event);
            }
        }
        return probes;
    }

    /** The Details row holding the notify's Name — the one string row that reads what the bar says. */
    private static StringConfigurator nameRow(TestContext ctx) {
        String label = placed(ctx).label();
        for (StringConfigurator row : rows(ctx, StringConfigurator.class)) {
            if (label.equals(row.textField.getText())) {
                return row;
            }
        }
        ctx.require("Details has a Name row reading '" + label + "'", false);
        throw new IllegalStateException();
    }

    // ---- the document ----------------------------------------------------------------------------

    @Nullable
    private static ClipEditorView view(TestContext ctx) {
        IResourcePath path = ctx.get(COPY_PATH);
        return path == null ? null : EsUiTest.clipViewFor(ctx, path);
    }

    private static ClipDocument doc(TestContext ctx) {
        return view(ctx).state().document;
    }

    /** The longest cached clip — the menus are opened half a second in, so it has to reach that far. */
    @Nullable
    private static Clip longest(com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer<?> panel) {
        Clip best = null;
        for (var entry : panel.resourceProvider) {
            if (entry.getValue() instanceof Clip clip && clip.duration() >= 1.5f
                    && (best == null || clip.duration() > best.duration())) {
                best = clip;
            }
        }
        return best;
    }

}
