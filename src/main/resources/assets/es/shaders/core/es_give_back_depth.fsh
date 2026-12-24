#version 150

// Takes surfaces out of a depth again (LateUnderPack): what it was Before them, where they are still in front, which is
// where the depth Now is the one Laid with them.
uniform sampler2D Now;
uniform sampler2D Laid;
uniform sampler2D Before;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    float laid = texelFetch(Laid, texel, 0).r;
    float before = texelFetch(Before, texel, 0).r;
    if (laid == before || texelFetch(Now, texel, 0).r != laid) discard;
    gl_FragDepth = before;
    fragColor = vec4(0.0);
}
