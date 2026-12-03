#version 430

// Geometry already deformed this frame, a whole crowd per draw. What the deformation pipeline exists for: a thousand
// separately animated characters in one call, six texels each — a transform, a tint, a light and where in the pool to
// read — against five plus three per bone when the vertex stage skins them.
#define ES_DEFORMED_INSTANCED

#moj_import <es:es_vertex_main.glsl>
