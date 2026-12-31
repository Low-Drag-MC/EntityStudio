// A fetched vertex, whatever program it is for: ours (es_vertex.glsl) or a shader pack's with a graph's surface in it
// (es_pack_vertex.glsl). A shader graph reads everything of the mesh from this.

// A normal goes through the inverse transpose of the transform, as the light-pack path and vanilla's pose do: the
// transform itself tilts a slanted normal the wrong way under a non-uniform scale. The cofactor matrix is the inverse
// transpose times the determinant, so its direction once the determinant's sign keeps a mirrored transform's normals
// facing out. A transform flattening the normal's whole plane leaves nothing to normalise; that one keeps the old way.
vec3 esNormalToWorld(mat3 m, vec3 n) {
    vec3 c0 = cross(m[1], m[2]);
    vec3 v = mat3(c0, cross(m[2], m[0]), cross(m[0], m[1])) * n;
    float length2 = dot(v, v);
    if (length2 > 1e-30) {
        return v * (dot(m[0], c0) < 0.0 ? -inversesqrt(length2) : inversesqrt(length2));
    }
    return normalize(m * n);
}

struct ESVertexData {
    // camera-relative, which is the space vanilla's fog and lighting helpers expect
    vec3 Position;
    // unit length: the model matrix and the palette may both carry scale
    vec3 Normal;
    // in the mesh's own space, after skinning or deformation
    vec3 ObjectPosition;
    vec3 ObjectNormal;
#ifdef ES_HULL_NORMAL
    // not of unit length (es_hull.glsl)
    vec3 ObjectHullNormal;
#endif
    mat4 ObjectToWorld;
    vec2 UV0;
    // the material's tint times the vertex colour
    vec4 Color;
    // the material's tint alone
    vec4 Tint;
    ivec2 LightCoord;
    ivec2 OverlayCoord;
};
