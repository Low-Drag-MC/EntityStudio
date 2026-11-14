#version 150

#moj_import <fog.glsl>

// es:unlit — the texture and the tint as they are: no directional light, no lightmap, still in the
// fog (doc 48 §5.3). What a World UI on a mesh is drawn with, so an interface reads at its own
// brightness.
uniform sampler2D BaseColor;
uniform vec4 BaseColorRect;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float AlphaCutoff;

in float vertexDistance;
in vec4 vertexTint;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    vec4 color = texture(BaseColor, mix(BaseColorRect.xy, BaseColorRect.zw, texCoord0));
    if (color.a < AlphaCutoff) {
        discard;
    }
    color *= vertexTint * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
