#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

// The alpha a pixel has to reach to survive — the material's, not a constant. A mode that does not
// mask sends zero, which is why this stage never learns what a blend mode is.
uniform float AlphaCutoff;

in float vertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

// Identical to rendertype_entity_cutout_no_cull: the point is that our meshes sit in the same light
// as every vanilla entity, so this must not be a bespoke lighting model.
//
// One fragment shader for all four of our programs — rigid and skinned, single and instanced. They
// differ only in where a vertex position comes from, which is a vertex-stage question; there was
// never a second version of this file that said anything different, only a second copy of it.
void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < AlphaCutoff) {
        discard;
    }
    color *= vertexColor * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
