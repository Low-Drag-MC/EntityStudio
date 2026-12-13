// The vertex stage of the built-in shaders (es_lit, es_unlit, es_glint and what add-ons register): a vertex fetched
// as es_vertex.glsl fetches it, lit as vanilla lights an entity, and handed to the fragment stage. Each of the six
// es_*.vsh is a define and this (design doc 77 §3.3).

#moj_import <light.glsl>
#moj_import <fog.glsl>

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

#moj_import <es:es_vertex.glsl>

out float vertexDistance;
out vec4 vertexColor;
// the same lit as the back of the surface, what a two-sided pass's back faces are drawn with (doc 37 §10)
out vec4 vertexColorBack;
// the same colour unlit — what an unlit shader draws with (doc 48 §5.3)
out vec4 vertexTint;
out vec4 materialTint;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;
#if ES_CUSTOM_DATA_TEXELS > 0
// where the fragment stage reads the drawn object's custom primitive data, for a shader whose parameters read it
flat out int es_customDataRow;
#endif

// The light map at light coordinates (level * 16): a whole level is one texel, as before; a mesh lit where each vertex
// is lands between levels, and is blended between the four texels around it as a vanilla smooth-lit face is (doc 82).
vec4 esLightMapColor(ivec2 coord) {
    ivec2 low = coord >> 4;
    if (all(equal(coord & 15, ivec2(0)))) {
        return texelFetch(Sampler2, low, 0);
    }
    vec2 f = vec2(coord & 15) / 16.0;
    ivec2 high = min(low + 1, ivec2(15));
    return mix(mix(texelFetch(Sampler2, low, 0), texelFetch(Sampler2, ivec2(high.x, low.y), 0), f.x),
               mix(texelFetch(Sampler2, ivec2(low.x, high.y), 0), texelFetch(Sampler2, high, 0), f.x), f.y);
}

void main() {
    ESVertexData vertex = getESVertexData();

    gl_Position = es_clipPosition(vertex.Position);

    vertexDistance = fog_distance(vertex.Position, FogShape);
    vertexTint = vertex.Color;
    materialTint = vertex.Tint;
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, vertex.Normal, vertexTint);
    vertexColorBack = minecraft_mix_light(Light0_Direction, Light1_Direction, -vertex.Normal, vertexTint);
    lightMapColor = esLightMapColor(vertex.LightCoord);
    overlayColor = texelFetch(Sampler1, vertex.OverlayCoord, 0);
    texCoord0 = vertex.UV0;
#if ES_CUSTOM_DATA_TEXELS > 0
    es_customDataRow = es_customRow();
#endif
}
