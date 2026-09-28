package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;

/**
 * The hand-written nodes this mod retired when their components' own methods became script members (doc 47),
 * and which member each is now — so a script saved before loads with its nodes, values and wires
 * ({@link MemberRedirects}). A pin the old node had and the member has not is its {@code Found} / {@code Ok}
 * answer, a count, or the second half of a pair that is two members now.
 */
public final class BuiltInMemberRedirects {

    private static final String COLLISION = "com.lowdragmc.entitystudio.runtime.script.EsCollisionNodes$";
    private static final String MATERIAL = "com.lowdragmc.entitystudio.runtime.script.EsMaterialNodes$";
    private static final String MORPH = "com.lowdragmc.entitystudio.runtime.script.EsMorphNodes$";
    private static final String WORLD_UI = "com.lowdragmc.entitystudio.runtime.script.EsWorldUINodes$";
    private static final String FX = "com.lowdragmc.entitystudio.runtime.script.EsFxNodes$";
    private static final String TIMERS = "com.lowdragmc.entitystudio.runtime.script.EsLatentNodes$";

    private static final String RESULT = MemberNodes.RESULT;
    private static final String VALUE = MemberNodes.VALUE;
    private static final String TARGET = ScriptTargets.PORT;

    private BuiltInMemberRedirects() {
    }

    public static void register() {
        collision();
        renderers();
        worldUI();
        fx();
        timers();
    }

    private static MemberRedirects.Redirect retired(String nodeClass, Class<?> owner, String member) {
        return MemberRedirects.register(nodeClass, owner, member);
    }

    private static void collision() {
        Class<?> volume = ColliderComponent.class;
        retired(COLLISION + "GetOverlapping", volume, "getOverlappingActors").pin("entities", RESULT);
        retired(COLLISION + "IsOverlapping", volume, "isOverlappingActor").pin("inside", RESULT);
        retired(COLLISION + "GetOverlappingComponents", volume, "getOverlappingComponents").pin("components", RESULT);
        retired(COLLISION + "IsOverlappingComponent", volume, "isOverlappingComponent")
                .pin("component", "other").pin("inside", RESULT);
        retired(COLLISION + "SetCollisionEnabled", volume, "setCollisionEnabled");
        retired(COLLISION + "IsCollisionEnabled", volume, "isCollisionEnabled").pin("enabled", RESULT);
        retired(COLLISION + "BorrowCollision", volume, "borrowCollision").pin("lease", RESULT);
        retired(COLLISION + "ReturnCollision", CollisionLease.class, "returnCollision").pin("lease", TARGET);
        retired(COLLISION + "SetCollisionProfileName", volume, "setCollisionProfileName");
        retired(COLLISION + "GetCollisionProfileName", volume, "getCollisionProfileName").pin("profile", RESULT);
        retired(COLLISION + "SetCollisionObjectType", volume, "setCollisionObjectType");
        retired(COLLISION + "GetCollisionObjectType", volume, "getCollisionObjectType").pin("objectType", RESULT);
        retired(COLLISION + "SetCollisionResponseToChannel", volume, "setCollisionResponseToChannel");
        retired(COLLISION + "SetCollisionResponseToAllChannels", volume, "setCollisionResponseToAllChannels");
        retired(COLLISION + "GetCollisionResponseToChannel", volume, "getCollisionResponseToChannel")
                .pin("response", RESULT);
        retired(COLLISION + "SetGenerateOverlapEvents", volume, "setGenerateOverlapEvents");
        retired(COLLISION + "GetGenerateOverlapEvents", volume, "getGenerateOverlapEvents").pin("generate", RESULT);
        retired(COLLISION + "IgnoreActorWhenMoving", volume, "ignoreActorWhenMoving");
        retired(COLLISION + "GetMoveIgnoreActors", volume, "getMoveIgnoreActors").pin("entities", RESULT);
        retired(COLLISION + "ClearMoveIgnoreActors", volume, "clearMoveIgnoreActors");
        retired(COLLISION + "IgnoreComponentWhenMoving", volume, "ignoreComponentWhenMoving");
        retired(COLLISION + "GetMoveIgnoreComponents", volume, "getMoveIgnoreComponents").pin("components", RESULT);
        retired(COLLISION + "ClearMoveIgnoreComponents", volume, "clearMoveIgnoreComponents");
        // the body's were aimed at an entity through an `actor` pin, which is the body's target pin now
        retired(COLLISION + "GetOverlappingActorsOfActor", Body.class, "getOverlappingActors")
                .pin("actor", TARGET).pin("entities", RESULT);
        retired(COLLISION + "IsOverlappingActorOfActor", Body.class, "isOverlappingActor")
                .pin("actor", TARGET).pin("inside", RESULT);
        retired(COLLISION + "SetActorEnableCollision", Body.class, "setActorEnableCollision").pin("actor", TARGET);
        retired(COLLISION + "GetActorEnableCollision", Body.class, "getActorEnableCollision")
                .pin("actor", TARGET).pin("enabled", RESULT);
        retired(COLLISION + "SetBodyGenerateOverlapEvents", Body.class, "setBodyGenerateOverlapEvents")
                .pin("actor", TARGET);
    }

    private static void renderers() {
        Class<?> renderer = MeshRendererBase.class;
        retired(MATERIAL + "SetScalarParameterValueOnMaterials", renderer, "setScalarParameterValueOnMaterials");
        retired(MATERIAL + "SetVectorParameterValueOnMaterials", renderer, "setVectorParameterValueOnMaterials");
        retired(MATERIAL + "SetColorParameterValueOnMaterials", renderer, "setColorParameterValueOnMaterials");
        retired(MORPH + "SetMorphWeight", renderer, "setMorphWeight");
        retired(MORPH + "ClearMorphWeights", renderer, "clearMorphWeights");
    }

    private static void worldUI() {
        Class<?> ui = WorldUIComponent.class;
        retired(WORLD_UI + "SetWidget", ui, "setWidget").pin("ok", RESULT);
        retired(WORLD_UI + "RequestRedraw", ui, "requestRedraw");
        retired(WORLD_UI + "IsWidgetVisible", ui, "isWidgetVisible").pin("visible", RESULT);
        // a pair of answers is a pair of members now: the old node becomes the first, and a wire on the second
        // waits on a placeholder
        retired(WORLD_UI + "GetDrawSize", ui, "drawWidth").pin("width", VALUE);
        retired(WORLD_UI + "GetCurrentDrawSize", ui, "getCurrentDrawWidth").pin("width", RESULT);
        retired(WORLD_UI + "GetPivot", ui, "pivotX").pin("x", VALUE);
        retired(WORLD_UI + "SetDrawSize", ui, "setDrawSize");
        retired(WORLD_UI + "SetPivot", ui, "setPivot");
        retired(WORLD_UI + "GetTwoSided", ui, "twoSided").pin("twoSided", VALUE);
        retired(WORLD_UI + "SetTwoSided", ui, "twoSided").set().pin("twoSided", VALUE);
        retired(WORLD_UI + "GetManuallyRedraw", ui, "manuallyRedraw").pin("manuallyRedraw", VALUE);
        retired(WORLD_UI + "SetManuallyRedraw", ui, "manuallyRedraw").set().pin("manuallyRedraw", VALUE);
        retired(WORLD_UI + "GetRedrawTime", ui, "redrawTime").pin("seconds", VALUE);
        retired(WORLD_UI + "SetRedrawTime", ui, "redrawTime").set().pin("seconds", VALUE);
        retired(WORLD_UI + "GetDrawAtDesiredSize", ui, "drawAtDesiredSize").pin("drawAtDesiredSize", VALUE);
        retired(WORLD_UI + "SetDrawAtDesiredSize", ui, "drawAtDesiredSize").set().pin("drawAtDesiredSize", VALUE);
        retired(WORLD_UI + "GetGeometryMode", ui, "getGeometryMode").pin("mode", RESULT);
        retired(WORLD_UI + "SetGeometryMode", ui, "setGeometryMode").pin("ok", RESULT);
        retired(WORLD_UI + "GetCylinderArcAngle", ui, "getCylinderArcAngle").pin("degrees", RESULT);
        retired(WORLD_UI + "SetCylinderArcAngle", ui, "setCylinderArcAngle").pin("ok", RESULT);
        retired(WORLD_UI + "SetBackgroundColor", ui, "backgroundColor").set().pin("color", VALUE);
        retired(WORLD_UI + "SetTintColorAndOpacity", ui, "tintColorAndOpacity").set().pin("color", VALUE);
        retired(WORLD_UI + "SetTickMode", ui, "tickMode").set().pin("mode", VALUE);
    }

    private static void fx() {
        // `component` is what the player's pin was called before it was `target`
        retired(FX + "PlayFx", FxPlayer.class, "playFX").pin("component", TARGET);
        retired(FX + "StopFx", FxPlayer.class, "stopFX").pin("component", TARGET);
        retired(FX + "GetComponentFx", FxPlayer.class, "getComponentFX")
                .pin("component", TARGET).pin("instance", RESULT);
        retired(FX + "StopFxInstance", FxHandle.class, "stopFXInstance").pin("instance", TARGET);
        retired(FX + "RestartFxInstance", FxHandle.class, "restartFXInstance").pin("instance", TARGET);
        retired(FX + "SetFxPlayRate", FxHandle.class, "setFXPlayRate").pin("instance", TARGET);
        retired(FX + "SetFxFloat", FxHandle.class, "setFXFloat").pin("instance", TARGET).pin("ok", RESULT);
        retired(FX + "IsFxAlive", FxHandle.class, "isFXAlive").pin("instance", TARGET).pin("alive", RESULT);
    }

    private static void timers() {
        Class<?> timers = ESTimers.class;
        retired(TIMERS + "ClearTimer", timers, "clearTimer");
        retired(TIMERS + "PauseTimer", timers, "pauseTimer");
        retired(TIMERS + "UnpauseTimer", timers, "unpauseTimer");
        retired(TIMERS + "IsTimerActive", timers, "isTimerActive").pin("active", RESULT);
        retired(TIMERS + "GetTimerRemaining", timers, "getTimerRemaining").pin("remaining", RESULT);
        retired(TIMERS + "GetTimeSinceCreation", timers, "getTimeSinceCreation").pin("seconds", RESULT);
    }
}
