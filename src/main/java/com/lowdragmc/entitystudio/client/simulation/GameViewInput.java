package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.mixin.client.MouseHandlerAccessor;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.mojang.blaze3d.platform.InputConstants;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Playing the simulation inside the editor's Game view (doc 63 §11): clicked into, the view hands the mouse and the
 * keyboard to the game, the editor's screen counting as no screen to it (the {@code *GameViewMixin}s,
 * {@code ClientKeyEdges.gameHasInput}). The view keeps the simulation's own shortcuts; Esc always gives the input back,
 * as Unreal's Shift+F1 does. The world paused gives it back too, and going on takes it again for a play the pause
 * stopped — Unreal's Pause and Resume ({@code FPlayWorldCommandCallbacks::PausePlaySession_Clicked} /
 * {@code ResumePlaySession_Clicked}).
 *
 * <p>Input arrives two ways: the game's own screen events, before the editor sees them — every key and click, wherever
 * the hidden cursor has wandered; and the view's events, for input handed to the screen directly.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class GameViewInput {

    /** The view the input is handed to. */
    public interface Owner {
        /** The simulation's own keys, kept from the game: true when the chord was one, and it is done. */
        boolean shortcut(KeyChord chord);

        /** Whether the play a pause stopped would be taken up again now, the world going on. */
        boolean takesInputBack();
    }

    private static WeakReference<UIElement> capturedBy = new WeakReference<>(null);

    @Nullable
    private static Owner owner;
    /** The play a pause stopped, taken up again when the world goes on at this client's word. */
    private static WeakReference<UIElement> stoppedIn = new WeakReference<>(null);

    @Nullable
    private static Owner stoppedFor;
    /** This client asked for Resume: the world going on for anyone else's reason takes nobody's mouse. */
    private static boolean resumeAsked;

    private static boolean wasFrozen;
    /** Keys down in the game while captured, to tell a repeat from a press. */
    private static final Set<Integer> HELD = new HashSet<>();
    /** Keys that were a shortcut, until they come up: their repeats and release are no one else's. */
    private static final Set<Integer> SWALLOWED = new HashSet<>();

    private GameViewInput() {}

    public static boolean captured() {
        return capturedBy.get() != null;
    }

    public static void capture(UIElement view, Owner owner) {
        Minecraft minecraft = Minecraft.getInstance();
        if (captured() || !minecraft.isWindowActive()) {
            return;
        }
        capturedBy = new WeakReference<>(view);
        GameViewInput.owner = owner;
        forgetStoppedPlay();
        view.focus();
        var window = minecraft.getWindow();
        var mouse = (MouseHandlerAccessor) minecraft.mouseHandler;
        mouse.entitystudio$setMouseGrabbed(true);
        mouse.entitystudio$setIgnoreFirstMove(true);
        InputConstants.grabOrReleaseMouse(
                window.getWindow(),
                GLFW.GLFW_CURSOR_DISABLED,
                window.getScreenWidth() / 2.0,
                window.getScreenHeight() / 2.0);
    }

    public static void release() {
        if (!captured()) {
            return;
        }
        capturedBy = new WeakReference<>(null);
        owner = null;
        Minecraft minecraft = Minecraft.getInstance();
        var window = minecraft.getWindow();
        ((MouseHandlerAccessor) minecraft.mouseHandler).entitystudio$setMouseGrabbed(false);
        InputConstants.grabOrReleaseMouse(
                window.getWindow(),
                GLFW.GLFW_CURSOR_NORMAL,
                window.getScreenWidth() / 2.0,
                window.getScreenHeight() / 2.0);
        // held keys are the game's no longer: up, or the player walks on by itself
        KeyMapping.releaseAll();
        HELD.clear();
    }

    /** The world being paused: the input given back, to be taken again when it goes on. */
    public static void pausePlay() {
        UIElement view = capturedBy.get();
        if (view != null) {
            stoppedIn = new WeakReference<>(view);
            stoppedFor = owner;
        }
        release();
    }

    /** Resume asked for, here: the play the pause stopped is taken up again when the world goes on. */
    public static void resuming() {
        resumeAsked = true;
    }

    private static void resumePlay() {
        UIElement view = stoppedIn.get();
        Owner was = stoppedFor;
        boolean asked = resumeAsked;
        resumeAsked = false;
        forgetStoppedPlay();
        Minecraft minecraft = Minecraft.getInstance();
        if (asked
                && view != null
                && was != null
                && was.takesInputBack()
                && view.getModularUI() != null
                && view.getModularUI().getScreen() == minecraft.screen) {
            capture(view, was);
        }
    }

    private static void forgetStoppedPlay() {
        stoppedIn = new WeakReference<>(null);
        stoppedFor = null;
    }

    /** A shortcut's key, held: the editor's until it comes up, so its repeats do not do the shortcut again. */
    public static void swallow(int keyCode) {
        SWALLOWED.add(keyCode);
    }

    /**
     * @param down a press or a repeat, rather than the release
     * @return whether the key is a shortcut's still held, and so taken; its release lets it go
     */
    public static boolean swallowed(int keyCode, boolean down) {
        if (!SWALLOWED.contains(keyCode)) {
            return false;
        }
        if (!down) {
            SWALLOWED.remove(keyCode);
        }
        return true;
    }

    /** @return whether the key was taken from the editor — every key is while captured */
    public static boolean key(int keyCode, int scanCode, int modifiers, boolean down) {
        if (swallowed(keyCode, down)) {
            return true;
        }
        if (!captured()) {
            return false;
        }
        if (down && !HELD.contains(keyCode)) {
            KeyChord chord = KeyChord.of(keyCode, KeyState.isCtrlDown(), KeyState.isShiftDown(), KeyState.isAltDown());
            // the shortcut gives the input back itself, or keeps it — Frame Skip while looking round a paused world
            if (owner != null && owner.shortcut(chord)) {
                swallow(keyCode);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                swallow(keyCode);
                release();
                return true;
            }
        }
        press(InputConstants.getKey(keyCode, scanCode), down);
        int action = !down ? GLFW.GLFW_RELEASE : HELD.add(keyCode) ? GLFW.GLFW_PRESS : GLFW.GLFW_REPEAT;
        if (!down) {
            HELD.remove(keyCode);
        }
        // with the screen's event cancelled the game never posts it: ES's edge counting and other mods listen to it
        ClientHooks.onKeyInput(keyCode, scanCode, action, modifiers);
        return true;
    }

    public static boolean button(int button, boolean down) {
        if (!captured()) {
            return false;
        }
        press(InputConstants.Type.MOUSE.getOrCreate(button), down);
        return true;
    }

    /**
     * What the wheel does with no screen up ({@code MouseHandler.onScroll}): the hotbar, or a spectator's speed. Posts
     * the game's scroll event first, as it would, so whoever cancels it there (a context keeping the hotbar still)
     * does here too.
     */
    public static boolean scroll(double delta) {
        Minecraft minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (!captured() || player == null || delta == 0) {
            return captured();
        }
        if (ClientHooks.onMouseScroll(minecraft.mouseHandler, 0, delta)) {
            return true;
        }
        if (player.isSpectator()) {
            var spectatorGui = Minecraft.getInstance().gui.getSpectatorGui();
            if (spectatorGui.isMenuActive()) {
                spectatorGui.onMouseScrolled((int) -Math.signum(delta));
            } else {
                player.getAbilities()
                        .setFlyingSpeed(
                                Mth.clamp(player.getAbilities().getFlyingSpeed() + (float) delta * 0.005f, 0f, 0.2f));
            }
        } else {
            player.getInventory().swapPaint(delta);
        }
        return true;
    }

    private static void press(InputConstants.Key key, boolean down) {
        KeyMapping.set(key, down);
        if (down) {
            KeyMapping.click(key);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        // a release that went elsewhere: the window was left while the key was down, or no screen was up to hear it
        SWALLOWED.removeIf(key -> !KeyState.isKeyDown(key));
        UIElement view = capturedBy.get();
        if (view != null
                && (!minecraft.isWindowActive()
                        || !ClientSimulation.inSandbox()
                        || view.getModularUI() == null
                        || view.getModularUI().getScreen() != minecraft.screen)) {
            release();
        }
        if (!SimulationState.active()) {
            forgetStoppedPlay();
            resumeAsked = false;
        }
        // paused by anyone — the key, the button, a breakpoint — or let go; a Frame Skip leaves the world frozen
        boolean frozen =
                minecraft.level != null && minecraft.level.tickRateManager().isFrozen();
        if (frozen != wasFrozen) {
            wasFrozen = frozen;
            if (frozen) {
                resumeAsked = false;
                pausePlay();
            } else {
                resumePlay();
            }
        }
    }

    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (key(event.getKeyCode(), event.getScanCode(), event.getModifiers(), true)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onKeyReleased(ScreenEvent.KeyReleased.Pre event) {
        if (key(event.getKeyCode(), event.getScanCode(), event.getModifiers(), false)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onCharacterTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (captured()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (button(event.getButton(), true)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (button(event.getButton(), false)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (scroll(event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    /** A screen of the game's own — the inventory, a death — takes the input back. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        release();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        release();
        forgetStoppedPlay();
        resumeAsked = false;
        SWALLOWED.clear();
        wasFrozen = false;
    }
}
