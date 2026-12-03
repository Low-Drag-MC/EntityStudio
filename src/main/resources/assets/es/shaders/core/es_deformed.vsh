#version 430

// Geometry already deformed this frame, read from the deformation pool, one subject per draw. GLSL 4.30: the pool is a
// storage buffer.
#define ES_DEFORMED

#moj_import <es:es_vertex_main.glsl>
