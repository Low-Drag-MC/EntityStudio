// Where a shader graph's vertex comes from in a shader pack's program (design doc 85): what es_vertex.glsl is to ours.
//
// The pack's program places the vertex by its own attributes, which hold one of two things. An object drawn alone
// (IrisDrawCall) gives them in its own space, its transform folded into the pack's model-view matrix; a batch
// (IrisBatch) gives them where they stand, camera-relative, the matrix being the view's alone. The graph sees the same
// ESVertexData either way.

#moj_import <es:es_vertex_data.glsl>
#moj_import <es:es_pack_subject.glsl>

// the object's row in es_SubjectData, or -1 for one drawn alone
in int es_Subject;
// object to camera-relative, for one drawn alone
uniform mat4 es_ModelMat;

bool es_batched() {
    return es_Subject >= 0;
}

ESVertexData es_packVertex(vec3 position, vec3 normal, vec4 color, vec2 uv, ivec2 overlay, ivec2 light) {
    ESVertexData d;
    if (es_batched()) {
        int row = es_Subject * es_SubjectStride;
        d.ObjectToWorld = transpose(mat4(
                texelFetch(es_SubjectData, row),
                texelFetch(es_SubjectData, row + 1),
                texelFetch(es_SubjectData, row + 2),
                vec4(0.0, 0.0, 0.0, 1.0)));
        d.Position = position;
        d.Normal = normalize(normal);
        // a graph that reads no object space keeps none of this
        mat3 turn = mat3(d.ObjectToWorld);
        vec3 along = transpose(turn) * (position - d.ObjectToWorld[3].xyz);
        // an axis the transform flattens is not to be had back: 0 along it
        vec3 scale2 = vec3(dot(turn[0], turn[0]), dot(turn[1], turn[1]), dot(turn[2], turn[2]));
        d.ObjectPosition = determinant(turn) != 0.0
                ? inverse(turn) * (position - d.ObjectToWorld[3].xyz)
                : along / max(scale2, vec3(1e-30));
        vec3 objectNormal = transpose(turn) * normal;
        d.ObjectNormal = dot(objectNormal, objectNormal) > 1e-30 ? normalize(objectNormal) : d.Normal;
    } else {
        d.ObjectToWorld = es_ModelMat;
        d.Position = (es_ModelMat * vec4(position, 1.0)).xyz;
        d.Normal = esNormalToWorld(mat3(es_ModelMat), normal);
        d.ObjectPosition = position;
        d.ObjectNormal = normalize(normal);
    }
    d.UV0 = uv;
    d.Color = color;
    d.Tint = vec4(1.0);
    d.LightCoord = light;
    d.OverlayCoord = overlay;
    return d;
}

// The pack's own tangent in the camera-relative world, its handedness in w: turned as the pack turns it, by the normal
// matrix, so a normal written in its frame is the one the pack reads back.
vec4 es_packTangent(vec4 tangent) {
    return vec4(es_batched() ? tangent.xyz : esNormalToWorld(mat3(es_ModelMat), tangent.xyz), tangent.w);
}

// A position or a normal the graph gives in object space, in the space of the pack's attribute.
vec3 es_packPosition(ESVertexData d, vec3 objectPosition) {
    return es_batched() ? (d.ObjectToWorld * vec4(objectPosition, 1.0)).xyz : objectPosition;
}

vec3 es_packNormal(ESVertexData d, vec3 objectNormal) {
    return es_batched() ? esNormalToWorld(mat3(d.ObjectToWorld), objectNormal) : objectNormal;
}

int es_customRow() {
    return es_batched() ? es_Subject * es_SubjectStride + 6 : -1;
}
