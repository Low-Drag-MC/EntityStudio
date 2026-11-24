package com.lowdragmc.entitystudio.runtime.player;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jetbrains.annotations.Nullable;

/**
 * Shows the parts of a player model the wearer's skin settings ask for, as vanilla's player renderer does: the arms
 * that fit the skin (wide or slim), the second-layer parts the player has switched on in Skin Customisation, and the
 * skin itself only while the wearer is not invisible to whoever is looking (armour and held items stay, as vanilla's
 * do).
 *
 * <p>Each list names objects that need that one condition; an object in several lists is shown only when all of them
 * hold (a slim left sleeve needs slim arms and the left sleeve). Objects in none are left alone. On a host that is not a
 * player every part condition holds and the arms are the wide ones.
 *
 * <p>Drawing only ({@link ESObject#setVisible}): nothing about the tree's behaviour changes, and the same tree on the
 * server never looks.
 */
public class PlayerSkinComponent extends ESComponent {

    public static final String TYPE = "player_skin";

    /** What only the client knows about a player: the skin's arm width, and who is looking. */
    public interface Viewer {
        /** Whether the wearer's skin has slim arms. */
        boolean slimArms(Entity wearer);

        /** Whether the wearer's own body is hidden from the person looking (invisible, and not a teammate's). */
        boolean bodyHidden(Entity wearer);
    }

    private static final Viewer HEADLESS = new Viewer() {
        @Override
        public boolean slimArms(Entity wearer) {
            return false;
        }

        @Override
        public boolean bodyHidden(Entity wearer) {
            return wearer.isInvisible();
        }
    };

    private static volatile Viewer viewer = HEADLESS;

    /** Installed by the client. */
    public static void setViewer(Viewer installed) {
        viewer = installed;
    }

    @Configurable(name = "es.player_skin.skin", tips = "es.player_skin.skin.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> skin = new ArrayList<>();

    @Configurable(name = "es.player_skin.wide_arms", tips = "es.player_skin.wide_arms.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> wideArms = new ArrayList<>();

    @Configurable(name = "es.player_skin.slim_arms", tips = "es.player_skin.slim_arms.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> slimArms = new ArrayList<>();

    @Configurable(name = "es.player_skin.hat", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> hat = new ArrayList<>();

    @Configurable(name = "es.player_skin.jacket", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> jacket = new ArrayList<>();

    @Configurable(name = "es.player_skin.left_sleeve", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> leftSleeve = new ArrayList<>();

    @Configurable(name = "es.player_skin.right_sleeve", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> rightSleeve = new ArrayList<>();

    @Configurable(name = "es.player_skin.left_pants", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> leftPants = new ArrayList<>();

    @Configurable(name = "es.player_skin.right_pants", tips = "es.player_skin.part.tips")
    @ConfigList(canReorder = false)
    private List<ESObjectRef> rightPants = new ArrayList<>();

    /** Bit i of an object's mask = it is in list i, in {@link #lists()} order. */
    @Nullable
    private Map<ESObject, Integer> needs;

    /** Moves when the lists were filled by {@link #autoDetect}, so the Inspector shows what they hold now. */
    private int detailsEpoch;

    private int lastShown = -1;

    @Override
    public String type() {
        return TYPE;
    }

    public List<ESObjectRef> skin() {
        return skin;
    }

    public List<ESObjectRef> wideArms() {
        return wideArms;
    }

    public List<ESObjectRef> slimArms() {
        return slimArms;
    }

    /** The list for one Skin Customisation part. */
    public List<ESObjectRef> part(PlayerModelPart part) {
        return switch (part) {
            case HAT -> hat;
            case JACKET -> jacket;
            case LEFT_SLEEVE -> leftSleeve;
            case RIGHT_SLEEVE -> rightSleeve;
            case LEFT_PANTS_LEG -> leftPants;
            case RIGHT_PANTS_LEG -> rightPants;
            case CAPE -> List.of();
        };
    }

    private List<List<ESObjectRef>> lists() {
        return List.of(skin, wideArms, slimArms, hat, jacket, leftSleeve, rightSleeve, leftPants, rightPants);
    }

    @Override
    public void onEnable() {
        needs = null;
        lastShown = -1;
    }

    /**
     * Fills every list from the meshes of this component's prefab, by the built-in player's bone names
     * ({@link PlayerSkinDetection}), replacing what they held. Returns how many objects it found; finding none, it
     * leaves the lists as they were.
     */
    public int autoDetect() {
        ESObject owner = owner();
        if (owner == null) {
            return 0;
        }
        ESObject root = owner.root();
        PlayerSkinDetection.Lists found = PlayerSkinDetection.lists(PlayerSkinDetection.scan(root));
        if (found.skin().isEmpty()) {
            return 0;
        }
        fill(skin, found.skin());
        fill(wideArms, found.wideArms());
        fill(slimArms, found.slimArms());
        for (PlayerModelPart part : PlayerModelPart.values()) {
            if (part != PlayerModelPart.CAPE) {
                fill(part(part), found.parts().get(part));
            }
        }
        needs = null;
        lastShown = -1;
        detailsEpoch++;
        return found.skin().size();
    }

    private static void fill(List<ESObjectRef> list, List<ESObject> objects) {
        list.clear();
        for (ESObject object : objects) {
            list.add(new ESObjectRef(object));
        }
    }

    @Override
    public int detailsEpoch() {
        return detailsEpoch;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorParser.createConfigurators(father, this);
        Configurator detect = new Configurator("es.player_skin.detect");
        detect.setTips(Component.translatable("es.player_skin.detect.tips"));
        Button button = new Button();
        button.setText("es.player_skin.detect.button").setOnClick(event -> {
            int[] found = {-1};
            // through the row's writer: in a simulation's Inspector this is the server's copy, changed on its thread
            detect.write(() -> found[0] = autoDetect());
            if (found[0] == 0) {
                Dialog.showNotification("es.player_skin.detect", "es.player_skin.detect.none", null)
                        .show(button.getModularUI());
            } else if (found[0] > 0) {
                // an edit like any row's: the Inspector records the lists before and after for undo
                detect.notifyChanges();
            }
        });
        // addressable, so a UI test presses the actual button
        button.setId("es_player_skin_detect");
        detect.addInlineChild(button);
        father.addConfigurator(detect);
    }

    @Override
    public void updateFrame(float deltaSeconds) {
        Entity wearer = hostEntity();
        if (wearer == null || owner() == null) {
            return;
        }
        int shown = conditions(wearer);
        if (shown == lastShown && needs != null) {
            return;
        }
        if (needs == null) {
            needs = resolve();
        }
        lastShown = shown;
        needs.forEach((object, mask) -> object.setVisible((mask & ~shown) == 0));
    }

    /** Which lists' conditions hold now, as bits in {@link #lists()} order. */
    private static int conditions(Entity wearer) {
        boolean slim = viewer.slimArms(wearer);
        int bits = 0;
        bits |= viewer.bodyHidden(wearer) ? 0 : 1;
        bits |= slim ? 0 : 1 << 1;
        bits |= slim ? 1 << 2 : 0;
        PlayerModelPart[] parts = {
            PlayerModelPart.HAT,
            PlayerModelPart.JACKET,
            PlayerModelPart.LEFT_SLEEVE,
            PlayerModelPart.RIGHT_SLEEVE,
            PlayerModelPart.LEFT_PANTS_LEG,
            PlayerModelPart.RIGHT_PANTS_LEG
        };
        for (int i = 0; i < parts.length; i++) {
            boolean on = !(wearer instanceof Player player) || player.isModelPartShown(parts[i]);
            bits |= on ? 1 << (3 + i) : 0;
        }
        return bits;
    }

    private Map<ESObject, Integer> resolve() {
        Map<ESObject, Integer> out = new IdentityHashMap<>();
        ESObject root = owner().root();
        List<List<ESObjectRef>> lists = lists();
        for (int i = 0; i < lists.size(); i++) {
            for (ESObjectRef ref : lists.get(i)) {
                ESObject object = ref.resolve(root);
                if (object != null) {
                    out.merge(object, 1 << i, (a, b) -> a | b);
                }
            }
        }
        return out;
    }
}
