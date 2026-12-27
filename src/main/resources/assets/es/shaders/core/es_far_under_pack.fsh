#version 150

// How far away a shader pack is told the bodies seen from afar are (FarUnderPack), where With them in it the depth is
// another than Without. A pack fogs by how much of the render distance something is away: as it is up to half of it,
// a little more the further away it is, and all of it where the body is seen no longer (Fog: from where on, and where).
uniform sampler2D Without;
uniform sampler2D With;
uniform mat4 LevelProj;
uniform mat4 LevelProjInverse;
uniform vec2 LevelSize;
uniform float RenderDistance;
uniform vec2 Fog;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    float depth = texelFetch(With, texel, 0).r;
    if (depth == texelFetch(Without, texel, 0).r) discard;
    vec4 seen = LevelProjInverse * vec4(vec3(gl_FragCoord.xy / LevelSize, depth) * 2.0 - 1.0, 1.0);
    vec3 at = seen.xyz / seen.w;
    float away = length(at);
    float share = away / RenderDistance;
    fragColor = vec4(0.0);
    if (share <= 0.5) {
        gl_FragDepth = depth;
        return;
    }
    float leaving = clamp((away - Fog.x) / (Fog.y - Fog.x), 0.0, 1.0);
    float told = min(share, mix(0.6 - 0.05 / share, 1.1, leaving));
    vec4 clip = LevelProj * vec4(at * (told / share), 1.0);
    gl_FragDepth = clip.z / clip.w * 0.5 + 0.5;
}
