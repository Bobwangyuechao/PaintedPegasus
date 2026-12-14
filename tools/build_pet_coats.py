"""Add a skinned geometric coat to the existing Blender pets and export their GLBs."""
from bisect import bisect_left
from math import sin
from pathlib import Path
from random import Random
import sys

import bpy
from mathutils import Vector


def smooth(start, end, value):
    t = min(1, max(0, (value - start) / (end - start)))
    return t * t * (3 - 2 * t)


def build_coat(body, rig, dog):
    rng = Random(634 if dog else 172)
    mesh = body.data
    mesh.calc_loop_triangles()
    uv = mesh.uv_layers.active
    triangles, cumulative = [], []
    total_area = 0
    head = rig.data.bones['Head']
    cheek = head.head_local.lerp(head.tail_local, .88)
    whisker_roots = {1: [], -1: []}

    for triangle in mesh.loop_triangles:
        points = [mesh.vertices[i].co for i in triangle.vertices]
        p = sum(points, Vector()) / 3
        if not dog and cheek.z - .047 < p.z < cheek.z - .017 and p.y < cheek.y + .015:
            side = 1 if p.x > cheek.x else -1
            if triangle.normal.x * side > .28:
                whisker_roots[side].append((p, triangle.normal.copy()))

        if dog:
            if p.z < .063 or (p.y < -.285 and p.z > .455 and abs(p.x) < .064):
                continue
            density = 1 + 1.7 * smooth(.20, .38, p.y) + .9 * smooth(.035, .23, -p.y)
        else:
            if p.z < .031 or (p.y < cheek.y + .020 and p.z > cheek.z - .012):
                continue
            density = 1 + .6 * smooth(.12, .26, p.y)
        total_area += triangle.area * density
        triangles.append(triangle)
        cumulative.append(total_area)

    points, faces, coords, bindings = [], [], [], []


    for _ in range(22500 if dog else 16000):
        tri = triangles[bisect_left(cumulative, rng.random() * total_area)]
        a, b = rng.random(), rng.random()
        if a + b > 1:
            a, b = 1 - a, 1 - b
        bary = (1 - a - b, a, b)
        corners = [mesh.vertices[i] for i in tri.vertices]
        p = sum((v.co * w for v, w in zip(corners, bary)), Vector())
        normal = sum((v.normal * w for v, w in zip(corners, bary)), Vector()).normalized()
        if dog:
            neck = smooth(.055, .20, -p.y) * smooth(.28, .43, p.z)
            ears = smooth(.061,.105,abs(p.x)) * smooth(.18,.25,-p.y) * smooth(.44,.54,p.z)
            tail = smooth(.225,.375,p.y)
            skirt = smooth(.15,.28,p.z) * (1-smooth(.30,.41,p.z))
            length = (.010 + .024 * neck + .029 * tail + .015 * ears + .011 * skirt)
            trail = Vector((rng.uniform(-.25,.25), .75 - .5 * ears, -.63 - .35 * tail))
            lift = .33
        else:
            cheeks = smooth(.12,.18,-p.y) * smooth(.19,.28,p.z)
            length = .0037 + .0033 * cheeks + .004 * smooth(.15,.24,p.y)
            trail = Vector((rng.uniform(-.23,.23), .65, -.63))
            lift = .38
        length *= rng.uniform(.68,1.34) * (.30 + .70 * smooth(.032,.116,p.z))
        tangent = trail - normal * trail.dot(normal)
        if tangent.length < .0001:
            tangent = normal.cross(Vector((1, 0, 0)))
        tangent.normalize()
        side = normal.cross(tangent) * min(.0018, length * rng.uniform(.049,.092))
        base = p - normal * .00025
        mid = p + (tangent * .43 + normal * (lift * .75)) * length
        tip = p + (tangent * .96 + normal * lift) * length
        index = len(points)
        points.extend((base-side, base+side, mid+side*.56, mid-side*.56, tip))
        faces.extend(((index,index+1,index+2,index+3), (index+3,index+2,index+4)))
        root_uv = sum((uv.data[i].uv * w for i,w in zip(tri.loops,bary)), Vector((0,0)))
        coords.extend([root_uv] * 5)
        weights = {}
        for v, w in zip(corners, bary):
            for group in v.groups:
                weights[group.group] = weights.get(group.group, 0) + group.weight * w
        bindings.append((index, 5, sorted(weights.items(), key=lambda item: -item[1])[:4]))

    whisker_face_start = len(faces)
    if not dog:
        head_group = body.vertex_groups['Head'].index
        for side, candidates in whisker_roots.items():
            for i in range(7):
                root_target = cheek + Vector((side * .026, -.020 + .0022*i, -.043 + .0034*i))
                if not candidates:
                    raise ValueError(f'No whisker roots on side {side}')
                p, normal = min(candidates, key=lambda hit: (hit[0]-root_target).length_squared)
                p = p - normal * .0004
                index = len(points)
                length = rng.uniform(.043,.064)
                reach = Vector((side, -.41 + i * .12, -.31 + i * .084)).normalized()
                width = Vector((0,.26,1)).normalized()
                for step in range(7):
                    t = step/6
                    mid = p + reach * (t * length) + Vector((0,0,.007*sin(t*2.8)))
                    radius = .00049*(1-t) + .000035
                    points.extend((mid + width*radius, mid-width*radius))
                    if step:
                        j = index + step*2
                        faces.append((j-2,j-1,j+1,j))
                coords.extend([(0,0)]*14)
                bindings.append((index,14,[(head_group,1)]))

    coat_mesh = bpy.data.meshes.new('Tapered fur and whiskers')
    coat_mesh.from_pydata(points, [], faces)
    coat_mesh.update()
    fur_material = mesh.materials[0].copy()
    fur_material.name = 'Soft coat'
    fur_material.use_backface_culling = False
    shader = next(node for node in fur_material.node_tree.nodes if node.type == 'BSDF_PRINCIPLED')
    shader.inputs['Roughness'].default_value = .86
    coat_mesh.materials.append(fur_material)
    if not dog:
        whisker_material = bpy.data.materials.new('Ivory whiskers')
        whisker_material.use_nodes = True
        shader = whisker_material.node_tree.nodes['Principled BSDF']
        shader.inputs['Base Color'].default_value = (.65,.60,.51,1)
        shader.inputs['Roughness'].default_value = .82
        coat_mesh.materials.append(whisker_material)
        for face in coat_mesh.polygons[whisker_face_start:]:
            face.material_index = 1

    layer = coat_mesh.uv_layers.new(name=uv.name)
    layer.data.foreach_set('uv', [c for loop in coat_mesh.loops for c in coords[loop.vertex_index]])
    coat = bpy.data.objects.new('Skinned coat and whiskers', coat_mesh)
    bpy.context.scene.collection.objects.link(coat)
    coat.parent = rig
    coat.matrix_world = body.matrix_world.copy()
    groups = [coat.vertex_groups.new(name=g.name) for g in body.vertex_groups]
    for start, count, weights in bindings:
        total = sum(weight for _,weight in weights)
        indices = list(range(start,start+count))
        for group, weight in weights:
            groups[group].add(indices, weight/total, 'REPLACE')
    modifier = coat.modifiers.new('Shared surface rig', 'ARMATURE')
    modifier.object = rig
    modifier.use_deform_preserve_volume = True
    return coat


def select(active, *objects):
    bpy.ops.object.select_all(action='DESELECT')
    for obj in (active, *objects):
        obj.select_set(True)
    bpy.context.view_layer.objects.active = active


source, output = map(Path, sys.argv[-2:])
output.mkdir(parents=True, exist_ok=True)
for name in ('golden', 'tabby'):
    bpy.ops.wm.open_mainfile(filepath=str(source / f'{name}.blend'))
    rig = next(obj for obj in bpy.context.scene.objects if obj.type == 'ARMATURE')
    body = next(obj for obj in bpy.context.scene.objects if 'textured surface' in obj.name)
    for obj in list(bpy.context.scene.objects):
        if obj.name == 'Skinned coat and whiskers' or 'feathered coat' in obj.name:
            bpy.data.objects.remove(obj, do_unlink=True)
    coat = build_coat(body, rig, name == 'golden')
    select(body, coat)
    bpy.ops.wm.save_as_mainfile(filepath=str(output / f'{name}.blend'))
    # The runtime animates the first skinned entity. Keep all material primitives
    # on its body mesh so the fur deforms with the original animation.
    bpy.ops.object.join()
    select(body, rig)
    for track in rig.animation_data.nla_tracks:
        track.mute = False
    bpy.ops.export_scene.gltf(
        filepath=str(output / f'{name}.glb'), export_format='GLB',
        export_animations=True, export_animation_mode='NLA_TRACKS', use_selection=True,
    )
