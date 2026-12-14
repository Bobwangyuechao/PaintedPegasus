"""Use the cat's forward-facing idle pose as the entrance bind pose."""
from pathlib import Path
import sys

import bpy
from mathutils import Matrix

source, output = map(Path, sys.argv[-2:])
output.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.open_mainfile(filepath=str(source))
scene = bpy.context.scene
rig = next(obj for obj in scene.objects if obj.type == 'ARMATURE')
if rig.get('entrance_bind_pose_baked'):
    raise ValueError('Use the cat source before the entrance pose was baked')
body = next(obj for obj in scene.objects if 'textured surface' in obj.name)
coat = bpy.data.objects['Skinned coat and whiskers']
data = rig.animation_data
bones = list(rig.pose.bones)

poses = {}
for name in ('Idle', 'Walk'):
    for track in data.nla_tracks:
        track.mute = track.name != name
    end = round(data.nla_tracks[name].strips[0].frame_end)
    poses[name] = []
    for frame in range(1, end + 1):
        scene.frame_set(frame)
        poses[name].append([bone.matrix.copy() for bone in bones])

for track in data.nla_tracks:
    track.mute = track.name != 'Idle'
scene.frame_set(1)
depsgraph = bpy.context.evaluated_depsgraph_get()
for obj in (body, coat):
    mesh = bpy.data.meshes.new_from_object(obj.evaluated_get(depsgraph),
                                          preserve_all_data_layers=True, depsgraph=depsgraph)
    if len(mesh.vertices) != len(obj.data.vertices):
        raise ValueError('The skin mesh changed topology while evaluating the first frame')
    obj.data = mesh

for track in list(data.nla_tracks):
    data.nla_tracks.remove(track)
data.action = None
for bone, pose in zip(bones, poses['Idle'][0]):
    bone.matrix = pose
    bpy.context.view_layer.update()

bpy.ops.object.select_all(action='DESELECT')
rig.select_set(True)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode='POSE')
bpy.ops.pose.armature_apply(selected=False)
bpy.ops.object.mode_set(mode='OBJECT')

for name, frames in poses.items():
    old = bpy.data.actions.get(name)
    if old:
        bpy.data.actions.remove(old)
    action = bpy.data.actions.new(name)
    data.action = action
    previous = [None] * len(bones)
    for frame, matrices in enumerate(frames, 1):
        world_by_name = {bone.name: pose for bone, pose in zip(bones, matrices)}
        for index, (bone, target) in enumerate(zip(bones, matrices)):
            if bone.name in {'Head', 'Neck'}:
                bone.matrix_basis = Matrix.Identity(4)
                continue
            parent_args = {}
            if bone.parent:
                parent_args = {'parent_matrix': world_by_name[bone.parent.name],
                               'parent_matrix_local': bone.parent.bone.matrix_local}
            basis = bone.bone.convert_local_to_pose(target, bone.bone.matrix_local,
                                                    invert=True, **parent_args)
            loc, quat, scale = basis.decompose()
            if previous[index] is not None:
                quat.make_compatible(previous[index])
            previous[index] = quat.copy()
            bone.rotation_mode = 'QUATERNION'
            bone.location, bone.rotation_quaternion, bone.scale = loc, quat, scale
            for path in ('location', 'rotation_quaternion', 'scale'):
                bone.keyframe_insert(data_path=path, frame=frame, group=bone.name)
    slot = data.action_slot
    track = data.nla_tracks.new()
    track.name = name
    track.strips.new(name, 1, action).action_slot = slot
    track.mute = True
    data.action = None

for bone in bones:
    bone.matrix_basis = Matrix.Identity(4)
scene.frame_set(1)
data.nla_tracks['Idle'].mute = False
rig['entrance_bind_pose_baked'] = True
bpy.context.preferences.filepaths.save_version = 0
bpy.ops.wm.save_as_mainfile(filepath=str(output / 'tabby.blend'))
bpy.ops.object.select_all(action='DESELECT')
body.select_set(True)
coat.select_set(True)
bpy.context.view_layer.objects.active = body
bpy.ops.object.join()
rig.select_set(True)
for track in data.nla_tracks:
    track.mute = False
bpy.ops.export_scene.gltf(filepath=str(output / 'tabby.glb'), export_format='GLB',
                         use_selection=True, export_animation_mode='NLA_TRACKS')
