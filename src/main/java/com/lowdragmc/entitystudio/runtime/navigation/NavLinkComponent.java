package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import com.lowdragmc.entitystudio.core.navigation.NavLinkCustom;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Navigation links where its object is — Unreal's {@code ANavLinkProxy} (doc 60 §3.2): a list of simple links, a body
 * walked straight across each; and one smart link, taken across by whoever listens — Smart Link Reached tells the graph
 * a body has come to it and where it is bound, the graph moves it (a teleport, a montage, a lift) and calls Resume Path
 * Following. Ends in the object's space, following it as it moves. On the server, while it runs.
 *
 * <p>While the smart link has a body, the body's path following asks nothing of its mover and judges nothing, however
 * long the graph takes (doc 60 §6 ②): what Unreal's {@code OnLinkMoveStarted} comment says, though its path following
 * still steers. A smart link no graph listens to has a body walked across, as Unreal's with nothing bound.
 */
@ScriptClass(category = "es_ai/es_navigation")
public class NavLinkComponent extends ESComponent implements NavLinkCustom {

    public static final String TYPE = "nav_link";

    /** A body came to the smart link, bound for its other end. */
    public record SmartLinkReached(Entity agent, Vector3f destination) {}

    /**
     * Smart Link Reached — Unreal's {@code ReceiveSmartLinkReached} / {@code OnSmartLinkReached}: a body following a path
     * came to the smart link, bound for Destination. Move it there, then Resume Path Following.
     */
    public static final ESEvent<NavLinkComponent, SmartLinkReached> ON_SMART_LINK_REACHED = ESEvent.builder(
                    "entitystudio:nav_link/smart_link_reached",
                    "es.event.nav_link.smart_link_reached",
                    NavLinkComponent.class,
                    SmartLinkReached.class)
            .docs("es.event.nav_link.smart_link_reached")
            .category("es.event.category.ai")
            .providedBy("es.event.provider.nav_link")
            .side(ESEvent.Side.SERVER)
            .delegate(link -> link.smartLinkReached)
            .locator(ESEventLocators.inTree(NavLinkComponent.class))
            .param("agent", Entity.class, "es.event.param.agent", SmartLinkReached::agent)
            .param(
                    "destination",
                    Vector3f.class,
                    "es.event.param.destination",
                    reached -> new Vector3f(reached.destination()))
            .build();

    /** Its simple links — Unreal's {@code PointLinks}; one to begin with, as Unreal's proxy has. */
    @Configurable(name = "es.nav_link.point_links", tips = "es.nav_link.point_links.tips")
    @ConfigList(configuratorMethod = "pointLinkRow", addDefaultMethod = "newPointLink")
    private final List<NavPointLink> pointLinks = new ArrayList<>(List.of(new NavPointLink()));

    /** Whether it has its smart link — Unreal's {@code bSmartLinkIsRelevant}. */
    @Configurable(name = "es.nav_link.smart_link_is_relevant", tips = "es.nav_link.smart_link_is_relevant.tips")
    private boolean smartLinkIsRelevant;

    @Configurable(name = "es.nav_link.link_relative_start", tips = "es.nav_link.link_relative_start.tips")
    @ConfigNumber(
            range = {-256f, 256f},
            wheel = 0.5f)
    private final Vector3f linkRelativeStart = new Vector3f(0.7f, 0f, 0f);

    @Configurable(name = "es.nav_link.link_relative_end", tips = "es.nav_link.link_relative_end.tips")
    @ConfigNumber(
            range = {-256f, 256f},
            wheel = 0.5f)
    private final Vector3f linkRelativeEnd = new Vector3f(-0.7f, 0f, 0f);

    @Configurable(name = "es.nav_link.link_direction", tips = "es.nav_link.link_direction.tips")
    private NavLink.Direction linkDirection = NavLink.Direction.BOTH_WAYS;

    /** The smart link's area while it is on — Unreal's {@code EnabledAreaClass}. */
    @Configurable(name = "es.nav_link.enabled_area_class", tips = "es.nav_link.enabled_area_class.tips")
    private NavAreaName enabledAreaClass = NavAreaName.of(NavAreas.DEFAULT);

    /** And while it is off — Unreal's {@code DisabledAreaClass}: nobody's. */
    @Configurable(name = "es.nav_link.disabled_area_class", tips = "es.nav_link.disabled_area_class.tips")
    private NavAreaName disabledAreaClass = NavAreaName.of(NavAreas.NULL);

    @Configurable(name = "es.nav_link.link_enabled", tips = "es.nav_link.link_enabled.tips")
    private boolean linkEnabled = true;

    /** Ground round the smart link given an area — Unreal's {@code bCreateBoxObstacle}. */
    @Configurable(name = "es.nav_link.create_box_obstacle", tips = "es.nav_link.create_box_obstacle.tips")
    private boolean createBoxObstacle;

    @Configurable(name = "es.nav_link.obstacle_offset", tips = "es.nav_link.obstacle_offset.tips")
    @ConfigNumber(
            range = {-256f, 256f},
            wheel = 0.5f)
    private final Vector3f obstacleOffset = new Vector3f();

    @Configurable(name = "es.nav_link.obstacle_extent", tips = "es.nav_link.obstacle_extent.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 0.5f)
    private final Vector3f obstacleExtent = new Vector3f(0.5f, 0.5f, 0.5f);

    @Configurable(name = "es.nav_link.obstacle_area_class", tips = "es.nav_link.obstacle_area_class.tips")
    private NavAreaName obstacleAreaClass = NavAreaName.of(NavAreas.NULL);

    @Configurable(name = "es.nav_link.notify_when_enabled", tips = "es.nav_link.notify_when_enabled.tips")
    private boolean notifyWhenEnabled;

    @Configurable(name = "es.nav_link.notify_when_disabled", tips = "es.nav_link.notify_when_disabled.tips")
    private boolean notifyWhenDisabled;

    @Configurable(name = "es.nav_link.broadcast_radius", tips = "es.nav_link.broadcast_radius.tips")
    @ConfigNumber(
            range = {0f, 256f},
            wheel = 1f)
    private float broadcastRadius;

    @Configurable(name = "es.nav_link.broadcast_interval", tips = "es.nav_link.broadcast_interval.tips")
    @ConfigNumber(
            range = {0f, 600f},
            wheel = 0.5f)
    private float broadcastInterval;

    private final transient MulticastDelegate<SmartLinkReached> smartLinkReached = new MulticastDelegate<>();
    /** The path followings the smart link has — Unreal's {@code MovingAgents}. */
    private final transient List<Object> movingAgents = new ArrayList<>();

    @Nullable
    private transient BiConsumer<NavLinkComponent, List<Entity>> broadcastFilter;

    private transient float sinceBroadcast = -1f;

    @Nullable
    private transient NavigationSystem registeredIn;
    /** What its obstacle is registered under. */
    private final transient Object obstacle = new Object();

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void onEnable() {
        register();
    }

    @Override
    public void onDisable() {
        unregister();
    }

    /** Its links where its object is now — the object moves, they follow, the ground under them built again. */
    @Override
    public void updateTick(float deltaSeconds) {
        register();
        if (sinceBroadcast >= 0f && broadcastInterval > 0f) {
            sinceBroadcast += deltaSeconds;
            if (sinceBroadcast >= broadcastInterval) {
                broadcastStateChange();
            }
        }
    }

    // ---- what a script does (Unreal's BlueprintCallable) ----

    /**
     * The body {@code agent}, taken across the smart link, goes on along its path: walked on toward the link's end from
     * wherever it is, at once past it if it is there.
     *
     * @param agent the body Smart Link Reached named
     * @implNote Unreal's {@code ResumePathFollowing}.
     */
    @ScriptCallable(name = "resumePathFollowing", side = ScriptSide.AUTHORITY_ONLY)
    public void resumePathFollowing(@Nullable Entity agent) {
        PathFollowingComponent following =
                agent == null ? null : ESEntityRuntime.find(agent, PathFollowingComponent.class);
        if (following != null) {
            following.finishUsingCustomLink(this);
        }
    }

    /**
     * Whether the smart link is on.
     *
     * @implNote Unreal's {@code IsSmartLinkEnabled}.
     */
    @ScriptCallable(name = "isSmartLinkEnabled", pure = true)
    public boolean isSmartLinkEnabled() {
        return linkEnabled;
    }

    /**
     * Switches the smart link on or off: off, it is of its disabled area, nobody's by default, and every path across it
     * is found again; a body it has already is not let go of.
     *
     * @param enabled on, or off
     * @implNote Unreal's {@code SetSmartLinkEnabled}.
     */
    @ScriptCallable(name = "setSmartLinkEnabled", side = ScriptSide.AUTHORITY_ONLY)
    public void setSmartLinkEnabled(boolean enabled) {
        if (linkEnabled == enabled) {
            return;
        }
        linkEnabled = enabled;
        register();
        if (enabled ? notifyWhenEnabled : notifyWhenDisabled) {
            broadcastStateChange();
        }
    }

    /**
     * Whether the smart link has any body now.
     *
     * @implNote Unreal's {@code HasMovingAgents}.
     */
    @ScriptCallable(name = "hasMovingAgents", pure = true)
    public boolean hasMovingAgents() {
        return !movingAgents.isEmpty();
    }

    // ---- Java ----

    public List<NavPointLink> pointLinks() {
        return pointLinks;
    }

    public void setSmartLinkIsRelevant(boolean relevant) {
        this.smartLinkIsRelevant = relevant;
        register();
    }

    /** Where the smart link's ends are, in its object's space — Unreal's {@code SetLinkData}. */
    public void setLinkData(Vector3f relativeStart, Vector3f relativeEnd, NavLink.Direction direction) {
        linkRelativeStart.set(relativeStart);
        linkRelativeEnd.set(relativeEnd);
        linkDirection = direction == null ? NavLink.Direction.BOTH_WAYS : direction;
        register();
    }

    /** Unreal's {@code SetEnabledArea}. */
    public void setEnabledArea(NavAreaName area) {
        enabledAreaClass = area == null ? NavAreaName.NONE : area;
        register();
    }

    /** Unreal's {@code SetDisabledArea}. */
    public void setDisabledArea(NavAreaName area) {
        disabledAreaClass = area == null ? NavAreaName.NONE : area;
        register();
    }

    /** Ground round the smart link given {@code area} — Unreal's {@code AddNavigationObstacle}. */
    public void addNavigationObstacle(NavAreaName area, Vector3f extent, Vector3f offset) {
        obstacleAreaClass = area == null ? NavAreaName.NONE : area;
        obstacleExtent.set(extent);
        obstacleOffset.set(offset);
        createBoxObstacle = true;
        register();
    }

    /** Unreal's {@code ClearNavigationObstacle}. */
    public void clearNavigationObstacle() {
        obstacleAreaClass = NavAreaName.NONE;
        createBoxObstacle = false;
        register();
    }

    /**
     * Who is told of the smart link switched on or off — Unreal's {@code SetBroadcastData} and filter: the bodies that
     * follow paths within {@code radius} of its ends, every {@code interval} seconds after the change (0 for once).
     */
    public void setBroadcast(
            float radius, float interval, @Nullable BiConsumer<NavLinkComponent, List<Entity>> filter) {
        broadcastRadius = Math.max(0f, radius);
        broadcastInterval = Math.max(0f, interval);
        broadcastFilter = filter;
    }

    public void sendBroadcastWhenEnabled(boolean send) {
        notifyWhenEnabled = send;
    }

    public void sendBroadcastWhenDisabled(boolean send) {
        notifyWhenDisabled = send;
    }

    // ---- the smart link, to path following (NavLinkCustom) ----

    @Override
    public boolean onLinkMoveStarted(Object pathFollowing, double destX, double destY, double destZ) {
        Entity agent = pathFollowing instanceof PathFollowingComponent following ? following.hostEntity() : null;
        if (smartLinkReached.isEmpty() || agent == null) {
            // nobody listening: walked across, as Unreal's with nothing bound — and not counted moving: Unreal's is,
            // and never told it is done with the body
            return false;
        }
        movingAgents.add(pathFollowing);
        smartLinkReached.broadcast(
                new SmartLinkReached(agent, new Vector3f((float) destX, (float) destY, (float) destZ)));
        return true;
    }

    @Override
    public void onLinkMoveFinished(Object pathFollowing) {
        movingAgents.remove(pathFollowing);
    }

    /** The listeners of Smart Link Reached, for Java. */
    public MulticastDelegate<SmartLinkReached> smartLinkReached() {
        return smartLinkReached;
    }

    // ---- registering ----

    private void register() {
        Entity host = hostEntity();
        PrefabInstance tree = tree();
        ESObject object = owner();
        if (!isActive() || tree == null || object == null || !(level() instanceof ServerLevel server)) {
            unregister();
            return;
        }
        Vec3 origin = tree.levelOrigin(1f);
        Matrix4f toLevel = object.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        List<NavLink> links = new ArrayList<>();
        for (NavPointLink point : pointLinks) {
            NavLink link = point.toLink(toLevel, origin.x, origin.y, origin.z);
            if (link != null) {
                links.add(link);
            }
        }
        NavModifier box = null;
        if (smartLinkIsRelevant) {
            NavArea area = NavPointLink.areaOf(linkEnabled ? enabledAreaClass : disabledAreaClass);
            if (area != null) {
                Vector3f start = toLevel.transformPosition(linkRelativeStart, new Vector3f());
                Vector3f end = toLevel.transformPosition(linkRelativeEnd, new Vector3f());
                // neither end projected down: Unreal's smart link zeroes both (NavLinkCustomComponent
                // GetNavigationData)
                links.add(NavLink.between(
                                origin.x + start.x,
                                origin.y + start.y,
                                origin.z + start.z,
                                origin.x + end.x,
                                origin.y + end.y,
                                origin.z + end.z)
                        .direction(linkDirection)
                        .leftProjectHeight(0f)
                        .maxFallDownLength(0f)
                        .area(area)
                        .custom(this)
                        .build());
            }
            NavArea obstacleArea = createBoxObstacle ? NavPointLink.areaOf(obstacleAreaClass) : null;
            if (obstacleArea != null && !obstacleArea.isMove()) {
                Vector3f at = toLevel.transformPosition(obstacleOffset, new Vector3f());
                AABB around = new AABB(
                        origin.x + at.x - obstacleExtent.x,
                        origin.y + at.y - obstacleExtent.y,
                        origin.z + at.z - obstacleExtent.z,
                        origin.x + at.x + obstacleExtent.x,
                        origin.y + at.y + obstacleExtent.y,
                        origin.z + at.z + obstacleExtent.z);
                box = new NavModifier(
                        around.minX,
                        around.minY,
                        around.minZ,
                        around.maxX,
                        around.maxY,
                        around.maxZ,
                        obstacleArea,
                        null,
                        false);
            }
        }
        NavigationSystem system = NavigationSystem.of(server);
        if (registeredIn != null && registeredIn != system) {
            unregister();
        }
        registeredIn = system;
        system.setLinks(this, links);
        system.setModifier(obstacle, box);
        if (host != null && host.isRemoved()) {
            unregister();
        }
    }

    private void unregister() {
        if (registeredIn != null) {
            registeredIn.removeLinks(this);
            registeredIn.removeModifier(obstacle);
            registeredIn = null;
        }
        // the bodies it has are let go of: nothing is left to hand them back
        for (Object agent : List.copyOf(movingAgents)) {
            if (agent instanceof PathFollowingComponent following) {
                following.finishUsingCustomLink(this);
            }
        }
        movingAgents.clear();
    }

    /** Unreal's {@code BroadcastStateChange}: the bodies near its ends told, through the filter. */
    private void broadcastStateChange() {
        sinceBroadcast = broadcastInterval > 0f ? 0f : -1f;
        BiConsumer<NavLinkComponent, List<Entity>> filter = broadcastFilter;
        if (filter == null
                || broadcastRadius <= 0f
                || !(level() instanceof ServerLevel server)
                || owner() == null
                || tree() == null) {
            return;
        }
        Vec3 origin = tree().levelOrigin(1f);
        Matrix4f toLevel = owner().levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Vector3f start = toLevel.transformPosition(linkRelativeStart, new Vector3f());
        Vector3f end = toLevel.transformPosition(linkRelativeEnd, new Vector3f());
        List<Entity> near = new ArrayList<>();
        for (Vector3f at : List.of(start, end)) {
            Vec3 centre = origin.add(at.x, at.y, at.z);
            for (Entity entity : server.getEntities(
                    (Entity) null,
                    new AABB(centre, centre).inflate(broadcastRadius),
                    entity -> entity.position().distanceTo(centre) <= broadcastRadius
                            && ESEntityRuntime.find(entity, PathFollowingComponent.class) != null)) {
                if (!near.contains(entity)) {
                    near.add(entity);
                }
            }
        }
        filter.accept(this, near);
    }

    // ---- the Inspector's list rows ----

    private Configurator pointLinkRow(Supplier<NavPointLink> getter, Consumer<NavPointLink> setter) {
        ConfiguratorGroup row = new ConfiguratorGroup("es.nav_link.point_link", false);
        NavPointLink link = getter.get();
        if (link != null) {
            ConfiguratorParser.createConfigurators(row, link);
        }
        return row;
    }

    private NavPointLink newPointLink() {
        return new NavPointLink();
    }
}
