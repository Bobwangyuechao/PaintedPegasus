"""Rebake the cat and dog walk clips while keeping the existing coats and idle clips."""
import math
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


def orient(rig, name, pitch=0, yaw=0, roll=0):
    basis = rig.data.bones[name].matrix_local.to_3x3()
    motion = (Matrix.Rotation(yaw, 3, 'Z') @ Matrix.Rotation(pitch, 3, 'X')
              @ Matrix.Rotation(roll, 3, 'Y'))
    rig.pose.bones[name].rotation_quaternion = (basis.inverted() @ motion @ basis).to_quaternion()


def smoothstep(t):
    t = min(1, max(0, t))
    return t * t * (3 - 2 * t)


# The tabby's source mesh has a sideways glance in its bind pose.
TABBY_NECK_YAW = -.27
TABBY_HEAD_YAW = -.49


def stabilize_face(mesh, rig, dog):
    # Keep eyes, cheeks and muzzle together while leaving a soft transition
    # into the throat and preserving the ear weights.
    if mesh.get('face_weights_refined'):
        return
    head = rig.data.bones['Head']
    direction = (head.tail_local - head.head_local).normalized()
    head_group = mesh.vertex_groups['Head']
    groups = {group.index: group for group in mesh.vertex_groups}
    start, width = ((-.011, .087) if dog else (-.006, .040))
    for vertex in mesh.data.vertices:
        along = (vertex.co - head.head_local).dot(direction)
        head_height = vertex.co.z - head.head_local.z
        blend = smoothstep((along - start) / width)
        blend *= smoothstep((head_height + width * .75) / (width * .58))
        weights = [(item.group, item.weight) for item in vertex.groups]
        for index, weight in weights:
            group = groups[index]
            if group.name == 'Head' or group.name.startswith('Ear.'):
                continue
            transfer = weight * blend
            if transfer < .0001:
                continue
            head_group.add([vertex.index], transfer, 'ADD')
            if weight - transfer > .0001:
                group.add([vertex.index], weight - transfer, 'REPLACE')
            else:
                group.remove([vertex.index])
    mesh['face_weights_refined'] = True


def refine_idle(rig, dog):
    scene = bpy.context.scene
    data = rig.animation_data
    track = data.nla_tracks['Idle']
    strip = track.strips[0]
    track.mute = True
    data.action = strip.action
    data.action_slot = strip.action_slot

    def glance(t, start, reach, hold, end):
        return smoothstep((t - start) / (reach - start)) * (1 - smoothstep((t - hold) / (end - hold)))

    for frame in range(1, 272):
        t = (frame - 1) / scene.render.fps
        left = glance(t, 2.55, 3.15, 3.47, 4.45)
        right = glance(t, 5.04, 5.75, 6.27, 7.54)
        neck_turn = left - .85 * right
        head_turn = glance(t, 2.69, 3.32, 3.52, 4.68) - .85 * glance(t, 5.21, 5.90, 6.38, 7.68)
        sniff = glance(t, .45, 1.04, 1.32, 2.05)
        sniff_tip = glance(t, .56, 1.18, 1.36, 2.20)
        orient(rig, 'Neck', pitch=-(.110 if dog else .063)*sniff,
               yaw=(.21 if dog else .24)*neck_turn + (0 if dog else TABBY_NECK_YAW))
        orient(rig, 'Head', pitch=-.058*sniff_tip + .020*right,
               yaw=(.096 if dog else .130)*head_turn + (0 if dog else TABBY_HEAD_YAW),
               roll=.039*left - .025*right)
        for name in ('Neck', 'Head'):
            rig.pose.bones[name].keyframe_insert(
                data_path='rotation_quaternion', frame=frame, group=name)
    data.action = None
    track.mute = False
    scene.frame_set(1)


def bake_walk(rig, dog):
    arm = rig.data
    defs = {b.name: (b.head_local.copy(), b.tail_local.copy(), b.parent) for b in arm.bones}
    def reset():
        for b in rig.pose.bones:
            b.rotation_mode='QUATERNION'
            b.matrix_basis=Matrix.Identity(4)

    def aim(name,head,tail):
        rest=arm.bones[name].matrix_local
        direction=rest.to_3x3() @ Vector((0,1,0))
        rotation=direction.rotation_difference((tail-head).normalized()).to_matrix()
        matrix=(rotation @ rest.to_3x3()).to_4x4()
        matrix.translation=head
        rig.pose.bones[name].matrix=matrix
        bpy.context.view_layer.update()

    def solve_leg(label, fore_offset, lift, toe_roll=0):
        upper=f'{label}.Upper'
        lower=f'{label}.Lower'
        paw=f'{label}.Paw'
        hip,knee,_=defs[upper]
        _,ankle,_=defs[lower]
        _,toe,_=defs[paw]
        start=rig.pose.bones[upper].head.copy()
        requested=ankle+Vector((0,-fore_offset,lift))
        axis=requested-start
        length1=(knee-hip).length
        length2=(ankle-knee).length
        length=min(length1+length2-.0004,max(abs(length1-length2)+.0004,axis.length))
        direction=axis.normalized()
        knee_direction=knee-hip
        knee_direction=(knee_direction-direction*knee_direction.dot(direction)).normalized()
        projection=(length1**2-length2**2+length**2)/(2*length)
        height=math.sqrt(max(0,length1**2-projection**2))
        middle=start+direction*projection+knee_direction*height
        end=start+direction*length
        aim(upper,start,middle)
        aim(lower,middle,end)
        toe_axis=Matrix.Rotation(toe_roll,3,'X') @ (toe-ankle)
        aim(paw,end,end+toe_axis)


    tracks = rig.animation_data.nla_tracks
    tracks.remove(tracks['Walk'])
    old_walk = bpy.data.actions.get('Walk')
    if old_walk:
        bpy.data.actions.remove(old_walk)
    action = bpy.data.actions.new('Walk')
    rig.animation_data.action = action
    scene = bpy.context.scene
    steps = 30 if dog else 28
    stance = .67 if dog else .69
    span = .132 if dog else .072
    phases = {'Hind.L': 0, 'Front.L': .77 if dog else .81,
              'Hind.R': .5, 'Front.R': .27 if dog else .31}
    tail = [name for name in defs if name.startswith('Tail')]
    for step in range(steps + 1):
        phase = step / steps
        beat = phase * math.tau
        reset()
        sway = math.sin(beat)
        bounce = math.cos(2 * beat - .4)
        body_offset = Vector(((.006 if dog else .008) * sway, 0,
                              (-.015 if dog else -.010) + (.005 if dog else .0035) * bounce))
        rig.pose.bones['Body'].location = arm.bones['Body'].matrix_local.to_3x3().inverted() @ body_offset
        orient(rig, 'Body', pitch=.027*bounce, yaw=.033*sway, roll=.037*sway)
        orient(rig, 'Chest', pitch=-.035*math.cos(2*beat), yaw=-.047*sway, roll=-.058*sway)
        nod = math.sin(2*beat-.85)
        orient(rig, 'Neck', pitch=(.075 if dog else .048)*nod,
               yaw=.033*sway + (0 if dog else TABBY_NECK_YAW))
        orient(rig, 'Head', pitch=-(.042 if dog else .031)*math.sin(2*beat-.48),
               yaw=-.025*math.sin(beat+.18) + (0 if dog else TABBY_HEAD_YAW),
               roll=.016*math.sin(beat+.5))
        for index, side in enumerate(('L', 'R')):
            orient(rig, f'Ear.{side}', pitch=(.077 if dog else .023)*math.sin(2*beat-index*.7-1.1))
        for index, name in enumerate(tail):
            orient(rig, name, pitch=.046*math.sin(2*beat-index*.48),
                   yaw=(.145 if dog else .087)*math.sin(beat-index*.58))
        bpy.context.view_layer.update()

        for label, delay in phases.items():
            p = (phase + delay) % 1
            if p < stance:
                advance, lift, toe = span * (.5 - p / stance), 0, 0
            else:
                t = (p - stance) / (1 - stance)
                # Match fore/aft velocity where the paw leaves and rejoins the floor.
                slope = (1 - stance) / stance
                travel = (1 + slope) * t*t*(3 - 2*t) - slope*t
                arc = math.sin(math.pi*t) ** 2
                advance = span * (travel - .5)
                lift = (.033 if dog else .023) * arc
                toe = (.26 if dog else .37) * math.sin(math.tau*t) * arc
            solve_leg(label, advance, lift, toe)
        for bone in rig.pose.bones:
            bone.keyframe_insert(data_path='location', frame=step+1, group=bone.name)
            bone.keyframe_insert(data_path='rotation_quaternion', frame=step+1, group=bone.name)

    slot = rig.animation_data.action_slot
    track = tracks.new()
    track.name = 'Walk'
    strip = track.strips.new('Walk', 1, action)
    strip.action_slot = slot
    track.mute = True
    rig.animation_data.action = None
    scene.frame_set(1)
    scene['Walk speed m/s'] = round(span / (steps / scene.render.fps) / stance, 3)


source, output = map(Path, sys.argv[-2:])
output.mkdir(parents=True, exist_ok=True)
for name in ('golden', 'tabby'):
    bpy.ops.wm.open_mainfile(filepath=str(source / f'{name}.blend'))
    rig = next(obj for obj in bpy.context.scene.objects if obj.type == 'ARMATURE')
    body = next(obj for obj in bpy.context.scene.objects if 'textured surface' in obj.name)
    coat = bpy.data.objects['Skinned coat and whiskers']
    stabilize_face(body, rig, name == 'golden')
    stabilize_face(coat, rig, name == 'golden')
    bake_walk(rig, name == 'golden')
    refine_idle(rig, name == 'golden')
    bpy.context.preferences.filepaths.save_version = 0
    bpy.ops.wm.save_as_mainfile(filepath=str(output / f'{name}.blend'))

    bpy.ops.object.select_all(action='DESELECT')
    body.select_set(True)
    coat.select_set(True)
    bpy.context.view_layer.objects.active = body
    bpy.ops.object.join()
    rig.select_set(True)
    for track in rig.animation_data.nla_tracks:
        track.mute = False
    bpy.ops.export_scene.gltf(filepath=str(output / f'{name}.glb'), export_format='GLB',
                             use_selection=True, export_animation_mode='NLA_TRACKS')
