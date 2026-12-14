"""Generate the entrance mesh from the app's current horse GLB (Python 3)."""

import json
from argparse import ArgumentParser
from math import hypot
from pathlib import Path
from random import Random
import struct


ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/warhorse"
BANDS = 26
RAIN_COLUMNS = 12


def load_triangles(source_path, scale):
    glb = source_path.read_bytes()
    size = struct.unpack_from("<I", glb, 12)[0]
    source = json.loads(glb[20:20 + size])
    data = memoryview(glb)[28 + size:]

    def accessor(index):
        entry = source["accessors"][index]
        view = source["bufferViews"][entry["bufferView"]]
        component = {5123: "H", 5125: "I", 5126: "f"}[entry["componentType"]]
        layout = struct.Struct("<" + component * {"SCALAR": 1, "VEC3": 3}[entry["type"]])
        start = view.get("byteOffset", 0) + entry.get("byteOffset", 0)
        stride = view.get("byteStride", layout.size)
        return [layout.unpack_from(data, start + i * stride) for i in range(entry["count"])]

    triangles = []
    for mesh in source["meshes"]:
        for primitive in mesh["primitives"]:
            assert primitive.get("mode", 4) == 4
            positions = [tuple(axis * scale for axis in point)
                         for point in accessor(primitive["attributes"]["POSITION"])]
            indices = [item[0] for item in accessor(primitive["indices"])]
            triangles.extend(tuple(positions[i] for i in indices[n:n + 3])
                             for n in range(0, len(indices), 3))
    return triangles


def clip(polygon, height, keep_above):
    result, crossings = [], []
    for a, b in zip(polygon[-1:] + polygon[:-1], polygon):
        a_inside = (a[1] >= height) == keep_above
        b_inside = (b[1] >= height) == keep_above
        if a_inside != b_inside:
            t = (height - a[1]) / (b[1] - a[1])
            cut = (a[0] + (b[0] - a[0]) * t, height, a[2] + (b[2] - a[2]) * t)
            result.append(cut)
            crossings.append(cut)
        if b_inside:
            result.append(b)
    return result, crossings


def ribbon(vertices, a, b, width, vertical=False):
    # Flat, double-sided strips face the viewer when the horse is in profile.
    if vertical:
        offset = (0, 0, width)
    else:
        dy, dz = b[1] - a[1], b[2] - a[2]
        length = hypot(dy, dz)
        offset = (0, -dz * width / length, dy * width / length) if length else (0, width, 0)
    a0, a1 = (tuple(v + sign * d for v, d in zip(a, offset)) for sign in (-1, 1))
    b0, b1 = (tuple(v + sign * d for v, d in zip(b, offset)) for sign in (-1, 1))
    vertices.extend((a0, b0, b1, a0, b1, a1))


def material(color, emission):
    return {
        "doubleSided": True,
        "alphaMode": "BLEND",
        "pbrMetallicRoughness": {
            "baseColorFactor": color, "metallicFactor": 0, "roughnessFactor": 1,
        },
        "emissiveFactor": emission,
    }


def build(source_path, output, scale):
    geometry = load_triangles(source_path, scale)
    minimum = min(v[1] for face in geometry for v in face) - 0.001
    maximum = max(v[1] for face in geometry for v in face) + 0.001
    boundaries = [minimum + (maximum - minimum) * i / BANDS for i in range(BANDS + 1)]
    data = bytearray()
    document = {
        "asset": {"version": "2.0"}, "scene": 0, "scenes": [{"nodes": [0]}],
        "nodes": [{"name": "horse_projection", "children": []}],
        "meshes": [], "bufferViews": [], "accessors": [],
        "materials": [
            material([0.015, 0.29, 0.19, 0.54], [0.035, 0.42, 0.28]),
            material([0.67, 1.0, 0.86, 1.0], [0.85, 1.0, 0.94]),
            material([0.31, 0.96, 0.69, 0.64], [0.40, 1.0, 0.74]),
            material([0.52, 1.0, 0.81, 1.0], [0.74, 1.0, 0.91]),
            material([0.09, 0.58, 0.40, 0.46], [0.12, 0.76, 0.49]),
        ],
    }

    def add_mesh(name, parts):
        primitives = []
        for vertices, material_index in parts:
            if not vertices:
                continue
            view = len(document["bufferViews"])
            offset = len(data)
            for vertex in vertices:
                data.extend(struct.pack("<3f", *vertex))
            document["bufferViews"].append({
                "buffer": 0, "byteOffset": offset, "byteLength": len(data) - offset,
                "target": 34962,
            })
            accessor = len(document["accessors"])
            document["accessors"].append({
                "bufferView": view, "componentType": 5126, "count": len(vertices), "type": "VEC3",
                "min": list(map(min, zip(*vertices))), "max": list(map(max, zip(*vertices))),
            })
            primitives.append({"attributes": {"POSITION": accessor}, "material": material_index})
        if primitives:
            document["nodes"][0]["children"].append(len(document["nodes"]))
            document["nodes"].append({"name": name, "mesh": len(document["meshes"])})
            document["meshes"].append({"primitives": primitives})

    random = Random(25)
    for index, (low, high) in enumerate(zip(boundaries, boundaries[1:])):
        surface, grid_lines, contours, fibers, cuts = [], [], [], [], []
        for triangle in geometry:
            if max(vertex[1] for vertex in triangle) < low or min(vertex[1] for vertex in triangle) > high:
                continue
            polygon, _ = clip(triangle, low, True)
            polygon, crossing = clip(polygon, high, False)
            for i in range(1, len(polygon) - 1):
                surface.extend((polygon[0], polygon[i], polygon[i + 1]))
            if len(crossing) == 2:
                cuts.append(crossing)
                ribbon(contours, *crossing, 0.013)
                ribbon(grid_lines, *crossing, 0.0028)
        add_mesh(f"surface_{index}", [(surface, 0), (grid_lines, 4)])
        # The last range includes the entire ear tip and therefore has no upper cut.
        for _ in range(76):
            if not cuts:
                break
            a, b = random.choice(cuts)
            t = random.random()
            start = tuple(v + t * (w - v) for v, w in zip(a, b))
            side = random.choice((-1, 1))
            end = (start[0] + random.uniform(-0.32, 0.32),
                   high + random.uniform(-0.10, 0.62) * (1 - index / BANDS),
                   side * random.uniform(1.9, 3.5))
            ribbon(fibers, start, end, random.uniform(0.002, 0.005))
        add_mesh(f"scan_{index}", [(contours, 1), (fibers, 2)])

    # Small angular glyphs. Each curtain column is one mesh with a loose trail.
    glyphs = (
        ("111", "101", "101", "101", "111"),
        ("010", "110", "010", "010", "111"),
        ("111", "100", "111", "001", "111"),
        ("101", "101", "111", "001", "001"),
        ("110", "101", "110", "101", "110"),
        ("111", "100", "110", "100", "111"),
    )
    for column in range(RAIN_COLUMNS):
        dim, bright = [], []
        for row in range(19):
            if random.random() < 0.27:
                continue
            grid = random.choice(glyphs)
            for y, bits in enumerate(grid):
                for z, bit in enumerate(bits):
                    if bit == "1":
                        h, lateral = 0.55 + row * 0.15 + y * 0.020, z * 0.021
                        ribbon(bright if row % 7 == 0 else dim,
                               (0, h, lateral), (0, h + 0.018, lateral), 0.008, vertical=True)
        add_mesh(f"rain_{column}", [(dim, 2), (bright, 3)])

    document["buffers"] = [{"byteLength": len(data)}]
    encoded = json.dumps(document, separators=(",", ":")).encode()
    encoded += b" " * (-len(encoded) % 4)
    header = struct.pack("<4sIII4s", b"glTF", 2, 28 + len(encoded) + len(data), len(encoded), b"JSON")
    output.write_bytes(
        header + encoded + struct.pack("<I4s", len(data), b"BIN\0") + data
    )


if __name__ == "__main__":
    parser = ArgumentParser(description="Build a sliced hologram from a glTF bind pose.")
    parser.add_argument("--source", type=Path, default=ASSETS / "warhorse.glb")
    parser.add_argument("--output", type=Path, default=ASSETS / "horse-projection.glb")
    parser.add_argument("--scale", type=float, default=1.0)
    args = parser.parse_args()
    build(args.source, args.output, args.scale)
