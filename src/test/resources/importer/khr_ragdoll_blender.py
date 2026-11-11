# Makes khr_ragdoll.gltf: a Blender ragdoll as the KHR_physics_rigid_bodies add-on
# (github.com/eoineoineoin/glTF_Physics_Blender_Exporter, 0.6.1) exports it — a rigid body per bone,
# each bone following its body by a Child Of constraint, rigid body constraints between the bodies.
#   blender --background --python khr_ragdoll_blender.py -- <output folder>
import bpy, bmesh, math, sys, os
from mathutils import Vector, Matrix

out_dir = sys.argv[sys.argv.index("--") + 1]
for o in list(bpy.data.objects):
    bpy.data.objects.remove(o, do_unlink=True)
scene = bpy.context.scene
if scene.rigidbody_world is None:
    bpy.ops.rigidbody.world_add()

def activate(obj):
    for o in bpy.context.view_layer.objects:
        o.select_set(False)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)

# --- armature
arm_data = bpy.data.armatures.new("Rig")
rig = bpy.data.objects.new("Rig", arm_data)
scene.collection.objects.link(rig)
activate(rig)
bpy.ops.object.mode_set(mode='EDIT')
bones = {}
def bone(name, head, tail, parent=None, connect=False):
    b = arm_data.edit_bones.new(name)
    b.head, b.tail = Vector(head), Vector(tail)
    if parent:
        b.parent = bones[parent]
        b.use_connect = connect
    bones[name] = b
bone("Hips", (0, 0, 1.0), (0, 0, 1.25))
bone("Spine", (0, 0, 1.25), (0, 0, 1.6), "Hips", True)
bone("Head", (0, 0, 1.6), (0, 0, 1.85), "Spine", True)
bone("Arm_L", (0.15, 0, 1.55), (0.55, 0, 1.55), "Spine")
bone("Tail", (0, 0.12, 1.05), (0, 0.5, 0.9), "Hips")
segments = {n: (b.head.copy(), b.tail.copy()) for n, b in bones.items()}
bpy.ops.object.mode_set(mode='OBJECT')

# --- skinned body: one box per bone, fully weighted to it
mesh = bpy.data.meshes.new("Body")
body = bpy.data.objects.new("Body", mesh)
scene.collection.objects.link(body)
bm = bmesh.new()
groups = {}
for name in segments:
    groups[name] = body.vertex_groups.new(name=name)
vert_bone = []
for name, (h, t) in segments.items():
    center = (h + t) / 2
    axis = (t - h)
    half = Vector((abs(axis.x) / 2 + 0.08, abs(axis.y) / 2 + 0.08, abs(axis.z) / 2 + 0.08))
    res = bmesh.ops.create_cube(bm, size=1.0)
    for v in res["verts"]:
        v.co = Vector((v.co.x * 2 * half.x, v.co.y * 2 * half.y, v.co.z * 2 * half.z)) + center
        vert_bone.append((v, name))
bm.verts.index_update()
bm.to_mesh(mesh)
bm.free()
for index, (v, name) in enumerate(vert_bone):
    groups[name].add([index], 1.0, 'REPLACE')
body.parent = rig
mod = body.modifiers.new("Armature", 'ARMATURE')
mod.object = rig

# --- one rigid body per bone
def rigid(name, obj, shape, mass):
    obj.name = "RB_" + name
    activate(obj)
    bpy.ops.rigidbody.object_add()
    obj.rigid_body.type = 'ACTIVE'
    obj.rigid_body.collision_shape = shape
    obj.rigid_body.mass = mass
    obj.khr_physics_extra_props.non_renderable = True
    return obj

def center(name):
    h, t = segments[name]
    return (h + t) / 2

bpy.ops.mesh.primitive_cube_add(size=1, location=center("Hips"))
hips = bpy.context.active_object
for v in hips.data.vertices:
    v.co = Vector((v.co.x * 0.3, v.co.y * 0.2, v.co.z * 0.25))
rb = {"Hips": rigid("Hips", hips, 'BOX', 10)}
bpy.ops.mesh.primitive_cylinder_add(radius=0.12, depth=0.35, location=center("Spine"))
rb["Spine"] = rigid("Spine", bpy.context.active_object, 'CAPSULE', 8)
bpy.ops.mesh.primitive_uv_sphere_add(radius=0.12, location=center("Head"))
rb["Head"] = rigid("Head", bpy.context.active_object, 'SPHERE', 4)
bpy.ops.mesh.primitive_cylinder_add(radius=0.06, depth=0.4, location=center("Arm_L"), rotation=(0, math.pi / 2, 0))
rb["Arm_L"] = rigid("Arm_L", bpy.context.active_object, 'CAPSULE', 2)
h, t = segments["Tail"]
bpy.ops.mesh.primitive_cone_add(radius1=0.08, radius2=0.02, depth=0.4, vertices=8, location=center("Tail"),
                                rotation=(t - h).to_track_quat('Z', 'Y').to_euler())
rb["Tail"] = rigid("Tail", bpy.context.active_object, 'CONVEX_HULL', 1)
rb["Tail"].khr_physics_extra_props.gravity_factor = 0.5
bpy.context.view_layer.update()

# --- bones follow their bodies (Child Of), as a Blender ragdoll does
activate(rig)
bpy.ops.object.mode_set(mode='POSE')
for name, body_obj in rb.items():
    con = rig.pose.bones[name].constraints.new('CHILD_OF')
    con.target = body_obj
    con.inverse_matrix = body_obj.matrix_world.inverted()
bpy.ops.object.mode_set(mode='OBJECT')

# --- joints
def joint(name, location, kind, a, b, rotation=(0, 0, 0)):
    empty = bpy.data.objects.new(name, None)
    empty.location = location
    empty.rotation_euler = rotation
    scene.collection.objects.link(empty)
    activate(empty)
    bpy.ops.rigidbody.constraint_add(type=kind)
    c = empty.rigid_body_constraint
    c.object1, c.object2 = rb[a], rb[b]
    return c

c = joint("J_Spine", (0, 0, 1.25), 'GENERIC', "Hips", "Spine")
for axis in "xyz":
    setattr(c, "use_limit_lin_" + axis, True)
    setattr(c, "limit_lin_%s_lower" % axis, 0)
    setattr(c, "limit_lin_%s_upper" % axis, 0)
    setattr(c, "use_limit_ang_" + axis, True)
c.limit_ang_x_lower, c.limit_ang_x_upper = math.radians(-30), math.radians(30)
c.limit_ang_y_lower, c.limit_ang_y_upper = math.radians(-20), math.radians(20)
c.limit_ang_z_lower, c.limit_ang_z_upper = math.radians(-10), math.radians(40)
joint("J_Head", (0, 0, 1.6), 'POINT', "Spine", "Head")
c = joint("J_Arm", (0.15, 0, 1.55), 'HINGE', "Spine", "Arm_L", rotation=(math.pi / 2, 0, 0))
c.use_limit_ang_z = True
c.limit_ang_z_lower, c.limit_ang_z_upper = math.radians(-90), math.radians(10)
c = joint("J_Tail", tuple(segments["Tail"][0]), 'GENERIC_SPRING', "Hips", "Tail")
for axis in "xyz":
    setattr(c, "use_limit_lin_" + axis, True)
    setattr(c, "limit_lin_%s_lower" % axis, 0)
    setattr(c, "limit_lin_%s_upper" % axis, 0)
c.use_limit_ang_x = True
c.limit_ang_x_lower, c.limit_ang_x_upper = math.radians(-25), math.radians(25)
c.use_spring_ang_x = True
c.spring_stiffness_ang_x, c.spring_damping_ang_x = 40, 0.5
extra = bpy.data.objects["J_Tail"].khr_physics_extra_constraint_props
extra.use_ang_drive_z = True
extra.ang_z_drive_mode = 'acceleration'
extra.ang_z_drive_pos_target = 0.3
extra.ang_z_drive_stiffness, extra.ang_z_drive_damping = 20, 2

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(out_dir, "khr_ragdoll.blend"))
scene.khr_physics_exporter_props.enabled = True
bpy.ops.export_scene.gltf(filepath=os.path.join(out_dir, "khr_ragdoll.gltf"), export_format='GLTF_SEPARATE',
                          export_yup=True, export_animations=False)
print("KHR_EXPORTED", os.listdir(out_dir))
