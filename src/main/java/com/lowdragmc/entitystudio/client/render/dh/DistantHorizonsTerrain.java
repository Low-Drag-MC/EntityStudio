package com.lowdragmc.entitystudio.client.render.dh;

import com.lowdragmc.entitystudio.client.render.DistantTerrain;
import com.lowdragmc.entitystudio.client.render.DrawFog;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiFogFalloff;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiRenderPass;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;
import org.joml.Matrix4f;

/**
 * Distant Horizons' terrain as {@link DistantTerrain}, by its public API alone. Loaded by name, where that mod is.
 *
 * <p>It is asked once its terrain is drawn, whether it fogs it or not. With a shader pack that has programs for it that
 * is as good as without one; a pack that has none shows nothing of it, and there is nothing to stand in then.
 */
public final class DistantHorizonsTerrain extends DhApiBeforeFogRenderEvent {

    /** How far between nothing and all of it a smoothstep is a quarter, and by symmetry short of all three quarters. */
    private static final float QUARTER_OF_SMOOTHSTEP = 0.3264f;

    public static void install() {
        DhApiEventRegister.on(DhApiBeforeFogRenderEvent.class, new DistantHorizonsTerrain());
    }

    private boolean unknown;

    @Override
    public void beforeRender(DhApiCancelableEventParam<EventParam> event) {
        if (unknown) {
            return;
        }
        try {
            drawn(event.value);
        } catch (RuntimeException | LinkageError e) {
            // it lets an error end the game, and writes an exception down every frame
            unknown = true;
            DistantTerrain.unknown(e);
        }
    }

    private static void drawn(EventParam event) {
        DhApiRenderParam frame = event.getRenderParam();
        IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
        boolean pack = IrisCompat.isUsingShaderPack();
        if (frame.renderPass == EDhApiRenderPass.TRANSPARENT
                || IrisCompat.isShadowPass()
                || pack && !proxy.getDeferTransparentRendering()) {
            return;
        }
        DhApiResult<Integer> depth = proxy.getDhDepthTextureGlId();
        EDhApiDepthDirection direction = proxy.getDepthDirection();
        if (!depth.success
                || pack && direction != EDhApiDepthDirection.FORWARD_Z
                || proxy.getDepthRange() != EDhApiDepthRange.NEG_ONE_TO_POS_ONE) {
            return;
        }
        DistantTerrain.drawn(new DistantTerrain.Drawn(
                depth.payload,
                direction.farDepth,
                pack ? projectionOfPack(frame) : matrix(frame.dhProjectionMatrix),
                proxy.getNearClipPlaneDistanceInBlocks(frame.partialTicks),
                fog(event.getFogRenderParam())));
    }

    /** Iris has a pack draw it through the level's, but for the planes. */
    private static Matrix4f projectionOfPack(DhApiRenderParam frame) {
        float near = frame.nearClipPlane, far = frame.farClipPlane;
        return matrix(frame.mcProjectionMatrix).m22((far + near) / (near - far)).m32(2 * far * near / (near - far));
    }

    private static Matrix4f matrix(DhApiMat4f from) {
        return new Matrix4f().set(from.getValuesAsArray()).transpose();
    }

    /** One of Minecraft's that is a quarter and three quarters thick as far away as this is, whatever its curve. */
    private static DrawFog fog(DhApiFogRenderParam fog) {
        var options = DhApi.Delayed.configs.graphics();
        // it fogs its terrain for either
        if (!options.fog().enableDhFog().getValue()
                && !options.fog().enableVanillaFog().getValue()) {
            return DrawFog.NONE;
        }
        float radius = options.chunkRenderDistance().getValue() * 16f;
        float quarter = radius * whereItIs(0.25f, fog), threeQuarters = radius * whereItIs(0.75f, fog);
        float length = Math.max((threeQuarters - quarter) / (1 - 2 * QUARTER_OF_SMOOTHSTEP), 1f);
        float start = quarter - QUARTER_OF_SMOOTHSTEP * length;
        return new DrawFog(start, start + length);
    }

    /** At how much of the radius it is this thick. */
    private static float whereItIs(float thick, DhApiFogRenderParam fog) {
        EDhApiFogFalloff falloff = fog.getFarFogFalloff();
        double into = thick;
        if (falloff != EDhApiFogFalloff.LINEAR) {
            into = -Math.log(1 - thick);
            into = (falloff == EDhApiFogFalloff.EXPONENTIAL ? into : Math.sqrt(into)) / fog.getFarFogDensity();
        }
        return (float) (fog.getFarFogStartPercent() + into * (fog.getFarFogEndPercent() - fog.getFarFogStartPercent()));
    }
}
