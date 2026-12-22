// What a shader graph's fragment code reads of the draw in a shader pack's program (design doc 85).

#moj_import <es:es_pack_subject.glsl>

// the material's: its alpha cutoff, and whether it blends (an opaque one hands the pack an alpha of 1)
uniform float es_AlphaCutoff;
uniform int es_Blends;
// 1 while a two-sided pass's back faces are drawn as if they were front ones (PackBackFaces)
uniform int es_BackFaces;
