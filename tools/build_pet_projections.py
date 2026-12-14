"""Build pets' entrance scans from the first frame of their actual walking pose."""
import sys
from pathlib import Path
from tempfile import TemporaryDirectory

import bpy

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_horse_projection import build


assets = Path('app/src/main/assets/pets')
arguments = sys.argv[sys.argv.index('--') + 1:]
output = Path(arguments[0])
requested = set(arguments[1:])
for kind, scale in (('cat', .43), ('dog', .32)):
    if requested and kind not in requested:
        continue
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(output / 'donor.glb' if kind == 'dog' else assets / 'cat-entrance.glb'))
    scene = bpy.context.scene
    rig = next(obj for obj in scene.objects if obj.type == 'ARMATURE')
    body = next(obj for obj in scene.objects if obj.type == 'MESH')
    for track in rig.animation_data.nla_tracks:
        track.mute = track.name != 'Walk'
    scene.frame_set(1)
    if kind == 'dog':
        for track in rig.animation_data.nla_tracks:
            track.mute = track.name != 'Idle'
        scene.frame_set(1)
        bpy.ops.wm.save_as_mainfile(filepath=str(output / 'dog.blend'))
        for track in rig.animation_data.nla_tracks:
            track.mute = track.name != 'Walk'
        scene.frame_set(1)

    bpy.context.view_layer.update()
    depsgraph = bpy.context.evaluated_depsgraph_get()
    evaluated = body.evaluated_get(depsgraph)
    mesh = bpy.data.meshes.new_from_object(evaluated)
    mesh.transform(evaluated.matrix_world)
    mesh.materials.clear()
    static = bpy.data.objects.new(f'{kind} projection pose', mesh)
    scene.collection.objects.link(static)
    bpy.ops.object.select_all(action='DESELECT')
    static.select_set(True)
    bpy.context.view_layer.objects.active = static
    decimate = static.modifiers.new('Simplify scan surface', 'DECIMATE')
    decimate.ratio = min(1, 18000 / len(mesh.polygons))
    bpy.ops.object.modifier_apply(modifier=decimate.name)

    with TemporaryDirectory() as temp:
        path = Path(temp) / 'pose.glb'
        bpy.ops.export_scene.gltf(filepath=str(path), export_format='GLB', use_selection=True,
                                  export_animations=False, export_materials='NONE')
        build(path, output / f'{kind}-projection.glb', scale / .048)
