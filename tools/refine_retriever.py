"""Refine the golden retriever silhouette without altering its rig or clip timing."""
from pathlib import Path
import sys

import bpy


def smooth(low, high, value):
    t = min(1., max(0., (value - low) / (high - low)))
    return t * t * (3 - 2 * t)


source, output = map(Path, sys.argv[-2:])
output.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.open_mainfile(filepath=str(source))
mesh = next(o for o in bpy.context.scene.objects if o.type == 'MESH')
rig = next(o for o in bpy.context.scene.objects if o.type == 'ARMATURE')
for vert in mesh.data.vertices:
    x, y, z = vert.co
    muzzle = smooth(.37, .53, -y) * smooth(.49, .60, z)
    skull = smooth(.255, .355, -y) * smooth(.60, .70, z)
    ruff = (smooth(.065, .19, -y) * (1 - smooth(.34, .44, -y))
            * smooth(.265, .345, z) * (1 - smooth(.46, .62, z)))
    # Reduce the wedge-shaped snout, broaden the brow and pull the hanging
    # front coat back against the chest. The masks leave the feet untouched.
    vert.co.x = x * (1 + .14 * skull + .10 * muzzle - .09 * ruff)
    vert.co.y = y + .038 * muzzle + .045 * ruff
    vert.co.z = z + .014 * muzzle + .077 * ruff

tongue = {index for face in mesh.data.polygons
          if mesh.data.materials[face.material_index].name == 'Tongue'
          for index in face.vertices}
for index in tongue:
    vert = mesh.data.vertices[index]
    exposed = smooth(.395, .49, -vert.co.y)
    vert.co.y += .014 * exposed
    vert.co.z += .006 * exposed

eye = mesh.data.materials.get('Eye_Dark')
if eye is not None:
    for node in eye.node_tree.nodes:
        if node.type == 'BSDF_PRINCIPLED':
            node.inputs['Roughness'].default_value = .26

bpy.context.preferences.filepaths.save_version = 0
bpy.ops.wm.save_as_mainfile(filepath=str(output / 'retriever-refined.blend'))
bpy.ops.object.select_all(action='DESELECT')
mesh.select_set(True)
rig.select_set(True)
for track in rig.animation_data.nla_tracks:
    track.mute = False
bpy.ops.export_scene.gltf(filepath=str(output / 'dog.glb'), export_format='GLB',
                         use_selection=True, export_animation_mode='NLA_TRACKS')
