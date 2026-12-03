#version 150

// Geometry skinned here, a whole crowd per draw: each instance carries its own palette.
#define ES_SKINNED_INSTANCED

#moj_import <es:es_vertex_main.glsl>
