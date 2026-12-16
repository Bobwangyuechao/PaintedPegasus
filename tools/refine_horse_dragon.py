"""Refresh the app's horse and dragon from the original GLBs. Requires NumPy.

Run with Python 3 on a directory containing warhorse/warhorse.glb and pets/dragon.glb.
The input must be the pre-groom assets (revision e18f7f8). The app's existing mesh
and clip order are retained, including the horse's original locomotion tracks.
"""
from argparse import ArgumentParser
import json
from math import pi, sin, cos
from pathlib import Path
from random import Random
import struct
from tempfile import TemporaryDirectory
import zlib

import numpy as np

from build_horse_projection import build

TYPES = {5121: "u1", 5123: "<u2", 5125: "<u4", 5126: "<f4"}
WIDTHS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


class Model:
    def __init__(self, src):
        raw = src.read_bytes()
        header = 20 + struct.unpack_from("<I", raw, 12)[0]
        self.doc = json.loads(raw[20:header])
        self.data = bytearray(raw[header + 8:])
        self.primitives = self.doc["meshes"][0]["primitives"]
        self.nodes = self.doc["nodes"]
        self.skin = self.doc["skins"][0]
        if any(a["name"] == "Showcase" for a in self.doc["animations"]):
            raise ValueError(f"{src} has already been upgraded")

    def read(self, index):
        a = self.doc["accessors"][index]
        view = self.doc["bufferViews"][a["bufferView"]]
        offset = view.get("byteOffset", 0) + a.get("byteOffset", 0)
        width = WIDTHS[a["type"]]
        return np.frombuffer(self.data, TYPES[a["componentType"]], count=a["count"] * width,
                             offset=offset).reshape(-1, width).copy()

    def append_bytes(self, content, target=None):
        self.data += bytes(-len(self.data) % 4)
        view = {"buffer": 0, "byteOffset": len(self.data), "byteLength": len(content)}
        if target:
            view["target"] = target
        self.data.extend(content)
        self.doc["bufferViews"].append(view)
        return len(self.doc["bufferViews"]) - 1

    def accessor(self, values, kind, code=5126, target=None, bounds=False):
        array = np.asarray(values, dtype=TYPES[code]).reshape(-1, WIDTHS[kind])
        assert np.all(np.isfinite(array))
        key = self.append_bytes(array.tobytes(), target)
        a = {"bufferView": key, "componentType": code, "count": len(array), "type": kind}
        if bounds:
            a.update(min=array.min(axis=0).tolist(), max=array.max(axis=0).tolist())
        self.doc["accessors"].append(a)
        return len(self.doc["accessors"]) - 1

    def material(self, name, color, metal=0, rough=.4, emission=None):
        mat = {"name": name, "doubleSided": True, "pbrMetallicRoughness": {
            "baseColorFactor": [*color, 1], "metallicFactor": metal, "roughnessFactor": rough}}
        if emission:
            mat["emissiveFactor"] = emission
        self.doc["materials"].append(mat)
        return len(self.doc["materials"]) - 1

    def clip(self, name, seconds, rotations, reference=None):
        count = round(seconds * 24) + 1
        clip = {"name": name, "channels": [], "samplers": []}
        times = self.accessor(np.linspace(0, seconds, count), "SCALAR", bounds=True)
        for node, keyframes in rotations.items():
            sampler = len(clip["samplers"])
            clip["channels"].append({"sampler": sampler, "target": {"node": node, "path": "rotation"}})
            clip["samplers"].append({"input": times, "output": self.accessor(keyframes, "VEC4"),
                                     "interpolation": "LINEAR"})
        if reference:
            for channel in reference["channels"]:
                target = channel["target"]
                if target["path"] == "rotation" and target["node"] in rotations:
                    continue
                # The horse's other tracks remain synchronized with the idle clock.
                sampler = reference["samplers"][channel["sampler"]].copy()
                if seconds != 4:
                    values = self.read(sampler["output"])
                    sampler["input"] = self.accessor([0, seconds], "SCALAR", bounds=True)
                    sampler["output"] = self.accessor([values[0], values[0]],
                                                      "VEC4" if target["path"] == "rotation" else "VEC3")
                clip["channels"].append({"sampler": len(clip["samplers"]), "target": target})
                clip["samplers"].append(sampler)
        self.doc["animations"].append(clip)

    def save(self, path):
        self.data.extend(bytes(-len(self.data) % 4))
        self.doc["buffers"][0]["byteLength"] = len(self.data)
        meta = json.dumps(self.doc, separators=(",", ":")).encode()
        meta += b" " * (-len(meta) % 4)
        output = struct.pack("<4sIII4s", b"glTF", 2, len(meta) + len(self.data) + 28, len(meta), b"JSON")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(output + meta + struct.pack("<I4s", len(self.data), b"BIN\0") + self.data)


def rotation(angles, axes=np.eye(3)):
    angles = np.asarray(angles) * pi / 360
    quat = np.array([0., 0., 0., 1.])
    for axis, angle in zip(axes, angles):
        if angle:
            quat = product(quat, np.array([*(axis * sin(angle)), cos(angle)]))
    return quat


def product(q, r):
    return np.r_[q[:3]*r[3] + r[:3]*q[3] + np.cross(q[:3], r[:3]), q[3]*r[3] - q[:3] @ r[:3]]


def smooth(t):
    t = min(1, max(0, t))
    return t*t*(3-2*t)


def gesture(t, delay=0):
    return smooth((t-delay)/.28) * smooth((1-t)/.32)


class Detail:
    """Geometry for a batch of skinned details sharing one material."""
    def __init__(self):
        self.points, self.normals, self.uv = [], [], []
        self.joints, self.weights, self.indices = [], [], []

    def vertex(self, point, normal, uv, weights):
        weights = {joint: weight for joint, weight in weights.items() if weight > 0}
        self.points.append(point)
        self.normals.append(normal)
        self.uv.append(uv)
        self.joints.append(list(weights) + [0]*(4-len(weights)))
        self.weights.append(list(weights.values()) + [0]*(4-len(weights)))

    def rings(self, start, rows, sides):
        for row in range(rows-1):
            for j in range(sides):
                a = start + row*(sides+1) + j
                b = a+sides+1
                self.indices.extend([a, a+1, b, a+1, b+1, b])

    def lock(self, curve, width, influence, seed, sides=5, steps=11):
        controls = np.asarray(curve)
        u = np.linspace(0, 1, steps+1)[:,None]
        centers = np.hstack([(1-u)**3, 3*u*(1-u)**2, 3*(1-u)*u**2, u**3]) @ controls
        tangents = np.gradient(centers, axis=0)
        start = len(self.points)
        cross = np.array([0., 1., 0.]) if abs(tangents[0,0]) > abs(tangents[0,1]) else np.array([1., 0., 0.])
        for i, (center, tangent) in enumerate(zip(centers, tangents)):
            tangent /= np.linalg.norm(tangent)
            cross -= (cross @ tangent)*tangent
            cross /= np.linalg.norm(cross)
            other = np.cross(tangent, cross)
            t = i/steps
            radius = width * (.8+.2*sin(pi*t)) * (1-.98*t**1.55)
            for j in range(sides+1):
                a = 2*pi*j/sides
                normal = cos(a)*cross + sin(a)*other
                self.vertex(center+normal*radius, normal, (seed+.28*j/sides, t), influence(t))
        self.rings(start, steps+1, sides)

    def bead(self, center, radii, joint, sides=12, rows=8):
        start = len(self.points)
        for v in range(rows+1):
            phi = (v/rows-.5)*pi
            for j in range(sides+1):
                a = 2*pi*j/sides
                direction = np.array([cos(a)*cos(phi), sin(phi), -sin(a)*cos(phi)])
                normal = direction/radii
                normal /= np.linalg.norm(normal)
                self.vertex(center+radii*direction, normal, (j/sides,v/rows), {joint:1})
        self.rings(start,rows+1,sides)

    def attach(self, m, material):
        assert len(self.points) < 65535
        assert np.allclose(np.sum(self.weights,axis=1),1)
        attrs = {
            "POSITION": m.accessor(self.points, "VEC3", target=34962, bounds=True),
            "NORMAL": m.accessor(self.normals, "VEC3", target=34962),
            "TEXCOORD_0": m.accessor(self.uv, "VEC2", target=34962),
            "JOINTS_0": m.accessor(self.joints, "VEC4", 5123, 34962),
            "WEIGHTS_0": m.accessor(self.weights, "VEC4", target=34962),
        }
        m.primitives.append({"material":material, "attributes":attrs,
                             "indices":m.accessor(self.indices,"SCALAR",5123,34963)})


def hair_texture(m):
    # Tileable, directional chestnut fibers; detail stays visible across coarse locks.
    random = np.random.default_rng(279)
    size = 512
    source = random.uniform(.34,1.18,size)
    source += np.repeat(random.uniform(-.17,.12,size//8),8)
    tex = bytearray()
    for y in range(size):
        t = y / size
        offset = 1.75*sin(2*pi*t)
        f = offset % 1
        a = int(np.floor(offset))
        strands = (np.roll(source,a)*(1-f) + np.roll(source,a+1)*f)[:,None]
        weights = strands*(.60+.33*sin(pi*t)+.20*t)
        tex.append(0)
        tex.extend(np.clip(weights * [71,48,37],0,255).astype('u1').tobytes())

    def chunk(kind, payload):
        return struct.pack(">I",len(payload)) + kind + payload + struct.pack(">I",zlib.crc32(kind+payload))

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR",struct.pack(">IIBBBBB",size,size,8,2,0,0,0))
    png += chunk(b"IDAT",zlib.compress(tex,6)) + chunk(b"IEND",b"")
    m.doc["images"].append({"name":"Groom fibers","bufferView":m.append_bytes(png),"mimeType":"image/png"})
    m.doc["textures"].append({"source":len(m.doc["images"])-1})
    return len(m.doc["textures"])-1


def horse_appearance(m):
    random = Random(224)
    root = m.read(m.primitives[1]["attributes"]["POSITION"])[1463::133]
    del m.primitives[1]
    groom = Detail()
    for i, (_, y, z) in enumerate(root):
        # The crest follows the neck, the ends trail behind. Blend weights along
        # the ridge rather than binding each group to a single rigid segment.
        joint = max(8, min(10.9, 8 + (z-.531)/.158))
        blend = joint % 1
        weights = {int(joint): 1-blend, int(joint)+1: blend}
        for j in range(10):
            side = -1 if j in (0, 7) else 1
            length = random.uniform(.18,.38) * (1-.24*i/13)
            depth = random.uniform(.12,.24)*side
            height = random.uniform(.05,.19)
            if side < 0:
                depth *= .56
                length *= .72
                height *= .26
            drift = random.uniform(-.022,.022)
            falling = random.uniform(.155,.365)
            curve = [(0,y-.055,z+drift),(.048*side,y+height,z+.022+drift),
                     (depth,y+height*.3,z-.45*length),(depth-.025*side,y-falling,z-length)]
            groom.lock(curve, random.uniform(.009,.024) if j<6 else random.uniform(.003,.008),
                       lambda t:weights, random.random(),sides=5,steps=12)

    def tail_weight(t):
        x = min(3.999, t*5.2)
        return {26+int(x): 1-x%1, 27+int(x): x%1}

    for j in range(92):
        spread = random.uniform(-.115,.115)
        depth = random.uniform(.14,.46)
        drop = random.uniform(.78,1.18)
        curve = [(spread*.31,1.51+random.uniform(-.033,.038),-.97),
                 (.75*spread,1.6, -1.32), (spread-.07,1.16,-1.16-depth*.17),
                 (spread+random.uniform(.01,.12), 1.51-drop,-1.11-depth)]
        groom.lock(curve,random.uniform(.014,.036) if j<65 else random.uniform(.003,.012),
                   tail_weight,random.random(),sides=5,steps=12)
    hair=m.doc["materials"][1]["pbrMetallicRoughness"]
    hair.update(baseColorFactor=[1,1,1,1],baseColorTexture={"index":hair_texture(m)},roughnessFactor=.49)
    groom.attach(m,1)

    eyes, iris, gleam, trim = Detail(), Detail(), Detail(), Detail()
    for side in (1,-1):
        eyes.bead((side*.109,1.839,1.067),(.021,.019,.033),11)
        iris.bead((side*.124,1.838,1.071),(.008,.013,.016),11)
        gleam.bead((side*.131,1.844,1.073),(.003,.003,.004),11,8,5)
        trim.lock([(0,1.626,1.259),(.017*side,1.685,1.234),
                   (.013*side,1.765,1.204),(0,1.815,1.176)],.004,lambda t:{11:1},0)
        for y,z in [(1.918,1.118),(1.958,1.092),(1.998,1.064)]:
            trim.bead((.043*side,y,z),(.006,.006,.006),11,8,5)
    trim.bead((0,1.895,1.139),(.019,.027,.013),11)
    eyes.attach(m,m.material("Limbal ring",(.012,.006,.003),rough=.22))
    iris.attach(m,m.material("Chestnut iris",(.043,.014,.006),rough=.18))
    gleam.attach(m,m.material("Catchlight",(.86,.78,.64),rough=.1,emission=[.18,.14,.10]))
    trim.attach(m,m.material("Bridle inlay",(.73,.39,.11),metal=.78,rough=.3))


def horse_clips(m):
    idle=m.doc["animations"][1]
    rest=m.read(m.skin["inverseBindMatrices"]).reshape(-1,4,4)
    names=["neck_01","neck_02","neck_03","head","ear_L","ear_R","jaw"]
    tracks={}
    for channel in idle["channels"]:
        node=channel["target"]["node"]
        name=m.nodes[node]["name"]
        if name in names and channel["target"]["path"]=="rotation":
            bone=m.skin["joints"].index(node)
            # Rows of the world basis project desired animal-space turns into
            # each exported bone's local axes.
            axes=np.linalg.inv(rest[bone].T)[:3,:3]
            sampler=idle["samplers"][channel["sampler"]]
            tracks[node]=(name,axes,m.read(sampler["output"]))

    for label,seconds in [("LookLeft",1.6),("LookRight",1.6),("Touch",1.8),("Life",3.2),("Showcase",4)]:
        channels={}
        for node,(name,axes,values) in tracks.items():
            part=names.index(name)
            keys=[]
            for t in np.linspace(0,1,round(seconds*24)+1):
                tilt, yaw, roll=0,0,0
                base=values[0]
                if label=="Showcase":
                    base=values[round(t*(len(values)-1))]
                    yaw=[3,4,5,8,0,0,0][part]
                elif label in ("LookLeft","LookRight"):
                    direction=1 if label=="LookLeft" else -1
                    yaw=direction*[3,4,5,10,16,12,0][part]*gesture(t,[.12,.09,.06,.03,0,0,0][part])
                    tilt=([0,-1,-1,-3,0,0,0][part])*gesture(t)
                    roll=direction*(2 if name=="head" else 0)*gesture(t)
                elif label=="Touch":
                    tilt=[5,6,6,4,-10,-11,2][part]*gesture(t,.05 if name=="head" else 0)
                    yaw=[1,1,1,3,8,-8,0][part]*sin(2*pi*t)*gesture(t)
                else:
                    tilt=[5,5,4,4,-9,-8,5][part]*gesture(t)
                    yaw=[1,1,2,3,-11,11,0][part]*sin(4*pi*t)*gesture(t)
                q=product(base,rotation([tilt,yaw,roll],axes))
                keys.append(q/np.linalg.norm(q))
            channels[node]=keys
        m.clip(label,seconds,channels,idle)


def dragon_rig(m):
    # Joint centers in the mesh's rest coordinates, along the S-shaped spine.
    chain = [
        ("Crest", (0,1.125,.48)), ("Neck", (0,.91,.55)), ("Throat", (0,.70,.67)),
        ("Body", (0,.46,.51)), ("Spine", (0,.43,.24)), ("Arch", (0,.68,-.015)),
        ("Coil", (0,.72,-.235)), ("Hips", (0,.39,-.413)), ("Tail", (0,.32,-.684)),
        ("TailCurl", (0,.53,-.935)), ("TailTip", (0,.82,-.789)), ("Plume", (0,1.022,-.75))
    ]
    parents = {"Crest":"Neck","Neck":"Throat","Throat":"Body"}
    parents.update({chain[i][0]:chain[i-1][0] for i in range(4,len(chain))})
    details = {"LeftWhisker":(.233,1.045,.79),"RightWhisker":(-.145,1.026,.9),
               "Mantle":(0,1.204,.565),"Beard":(.123,1.002,.83)}
    parents.update({name:"Crest" for name in details})
    points = dict(chain)
    points.update(details)
    joints = list(points)
    m.nodes[1:] = []
    indices = {name:i+1 for i,name in enumerate(joints)}
    for name,position in points.items():
        origin = points.get(parents.get(name),(0,0,0))
        node = {"name": name, "translation":(np.array(position)-origin).tolist()}
        children = [indices[child] for child,parent in parents.items() if parent==name]
        if children:
            node["children"] = children
        m.nodes.append(node)
    m.doc["scenes"][0]["nodes"] = [0,indices["Body"]]
    matrices = np.tile(np.eye(4),(len(joints),1,1))
    matrices[:,3,:3] = -np.array(list(points.values()))
    m.skin.update(skeleton=indices["Body"],joints=list(indices.values()),
                  inverseBindMatrices=m.accessor(matrices,"MAT4"))

    attrs = m.primitives[0]["attributes"]
    pos = m.read(attrs["POSITION"])
    x,y,z = pos.T
    # Use a smooth field around each section. The pearl and the supporting foot
    # share one rigid influence, the muzzle and brow must turn together.
    distance = pos[:,None,1:] - np.array([p[1:] for _,p in chain])[None,:,:]
    weights = np.zeros((len(pos),len(joints)))
    weights[:,:len(chain)] = np.exp(-np.sum(distance**2,axis=2)/.040)
    weights[:,0] *= 1.65
    weights /= weights.sum(axis=1,keepdims=True)

    def ramp(v):
        a = np.clip(v,0,1)
        return a*a*(3-2*a)

    def assign(name, factor):
        weights[:] *= (1-factor[:,None])
        weights[:,joints.index(name)] += factor

    assign("Body", ramp((.895-y)/.2)*ramp((z-.67)/.14))
    assign("Hips", ramp((.40-y)/.19)*ramp((-z-.13)/.21)*ramp((z+.89)/.18))
    assign("Crest", ramp((y-.95)/.17) * ramp((z-.196)/.14))
    assign("Crest", ramp((z-.61)/.14) * ramp((y-.756)/.15))
    assign("Mantle", ramp((y-1.09)/.1)*ramp((.62-z)/.265)*ramp((z-.1)/.14))
    assign("Beard", ramp((1.023-y)/.11)*ramp((y-.77)/.08)*ramp((z-.677)/.1))
    assign("LeftWhisker",ramp((x-.231)/.118)*ramp((y-.79)/.13))
    assign("RightWhisker",ramp((-x-.119)/.165)*ramp((z-.64)/.12)*ramp((y-.87)/.114))
    order=np.argsort(-weights,axis=1)[:,:4]
    strongest=np.take_along_axis(weights,order,axis=1)
    strongest /= strongest.sum(axis=1,keepdims=True)
    order[strongest==0]=0
    attrs["JOINTS_0"]=m.accessor(order,"VEC4",5123,34962)
    attrs["WEIGHTS_0"]=m.accessor(strongest,"VEC4",target=34962)
    return indices


def dragon_surface(m, indices):
    m.doc["materials"][0]["name"]="Jade scales and ochre"
    m.doc["materials"][0]["pbrMetallicRoughness"].update(
        roughnessFactor=.70, metallicFactor=.33, baseColorFactor=[.84,.97,.89,1])
    pearl=Detail()
    pearl.bead((-.045,.658,.961),(.091,.09,.091),indices["Body"]-1,20,12)
    pearl.attach(m,m.material("Luminous pearl",(.20,.81,.75),.16,.15,[.045,.34,.28]))
    silk=Detail()
    for name,curve in [
        ("LeftWhisker",[(.233,1.052,.79),(.481,.75,.57),(.397,1.311,.28),(.504,1.15,.165)]),
        ("RightWhisker",[(-.122,1.008,.916),(-.35,.90,.866),(-.279,1.327,.714),(-.501,1.196,.61)]),
        ("Beard",[(.13,1.034,.855),(.16,.875,.85),(.08,.953,.721),(.13,.81,.812)])
    ]:
        for variation in [-1,1]:
            lock=np.array(curve)
            lock[1:,1] += variation * np.array([.012,.024,.04])
            silk.lock(lock,.0065,lambda t:{indices[name]-1:smooth(3*t),indices["Crest"]-1:1-smooth(3*t)},0)
    for side in [-1,1]:
        for j in range(7):
            root=(side*.116,1.1+j*.039,.542)
            length=.3+.055*sin(j*1.3)
            lock=[root, (side*.226,1.27+j*.028,.49), (side*.15,1.02+j*.046,.33),
                  (side*(.165+.028*cos(j)),1.187+j*.043,.52-length)]
            silk.lock(lock,.013,lambda t:{indices["Mantle"]-1:t,indices["Crest"]-1:1-t},0)
    silk.attach(m,m.material("Brushed gold",(.95,.585,.175),.45,.31))
    eyes, pupils, glints=Detail(),Detail(),Detail()
    head=indices["Crest"]-1
    for x,y,z in [(.047,1.16,.806),(.153,1.167,.774)]:
        eyes.bead((x,y,z),(.025,.014,.016),head)
        pupils.bead((x+.003,y,z+.013),(.008,.013,.005),head)
        glints.bead((x+.008,y+.005,z+.016),(.003,.003,.002),head)
    eyes.attach(m,m.material("Amber eyes",(.85,.41,.052),.12,.23,[.15,.06,.005]))
    pupils.attach(m,m.material("Pupils",(.012,.004,.002),rough=.15))
    glints.attach(m,m.material("Reflection",(.95,.90,.66),rough=.1,emission=[.15,.13,.11]))


def dragon_clips(m,indices):
    m.doc["animations"]=[]
    durations = [("Idle",3.85),("Walk",2.12),("Run",1.42),("z_arrival",.5),
                 ("LookLeft",1.6),("LookRight",1.6),("Touch",1.8),("Life",3.2),("Showcase",3.85)]
    for label,seconds in durations:
        keys={i:[] for i in indices.values()}
        loop = label in ("Idle","Walk","Run","Showcase")
        for t in np.linspace(0,1,round(seconds*24)+1):
            phase=2*pi*t
            amount={"Walk":1.85,"Run":2.24}.get(label,1.)
            if not loop:
                amount*=gesture(t)
            for i,(name,node) in enumerate(indices.items()):
                # A lateral wave travels from the neck through each arc to the tip.
                pulse=sin(phase-.66*i)
                lift=cos(phase-.66*i)
                tilt,yaw,roll=(.86*lift,1.65*pulse,.48*lift)
                if i>=7:
                    tilt,yaw,roll=1.25*lift,3.35*pulse,1.9*lift
                if name=="Crest":
                    tilt,yaw,roll=2.2*lift,2.65*pulse,1.6*lift
                if name in ("LeftWhisker","RightWhisker"):
                    tilt,yaw,roll=7*lift,5*pulse,4.8*lift
                if name=="Body":
                    tilt,yaw,roll=.4*lift,.6*pulse,.38*pulse
                tilt,yaw,roll=tilt*amount,yaw*amount,roll*amount
                if i<3:
                    if label=="Showcase":
                        yaw += [8,6,6][i]
                    elif label in ("LookLeft","LookRight"):
                        yaw += [11,7,5][i]*gesture(t,i*.04)*(1 if label=="LookLeft" else -1)
                    elif label=="Touch":
                        tilt += [8,5,3][i]*gesture(t,i*.04)
                        roll += [7,3,1][i]*sin(phase)*gesture(t)
                    elif label=="Life":
                        tilt += [-11,-3,-2][i]*gesture(t)
                        yaw += [12,7,4][i]*sin(phase)*gesture(t)
                    elif label=="z_arrival":
                        tilt += [6,3,2][i]*sin(pi*t)**2
                keys[node].append(rotation([tilt,yaw,roll]))
        m.clip(label,seconds,keys)


def horse_projection(horse, target):
    # A sparse sampling of whole locks keeps the scan silhouette without the
    # cost of projecting each strand into all 26 translucent scan bands.
    horse.primitives[:] = horse.primitives[:2]
    hair = horse.primitives[1]
    locks = horse.read(hair["indices"]).reshape((-1,12*5*6))
    hair["indices"] = horse.accessor(locks[::4], "SCALAR", 5123, 34963)
    with TemporaryDirectory() as temp:
        path = Path(temp)/"horse-geometry.glb"
        horse.save(path)
        build(path,target,1)


def make(source, output, projections):
    horse_path = Path("warhorse/warhorse.glb")
    horse = Model(source/horse_path)
    horse_appearance(horse)
    horse_clips(horse)
    horse.save(output/horse_path)
    dragon_path = Path("pets/dragon.glb")
    dragon = Model(source/dragon_path)
    indices = dragon_rig(dragon)
    dragon_surface(dragon,indices)
    dragon_clips(dragon,indices)
    dragon.save(output/dragon_path)
    if projections:
        horse_projection(horse,output/"warhorse/horse-projection.glb")
        build(output/dragon_path, output/"pets/dragon-projection.glb",.123/.048)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("source",type=Path)
    parser.add_argument("output",type=Path)
    parser.add_argument("--skip-projections",action="store_true")
    args=parser.parse_args()
    make(args.source,args.output,not args.skip_projections)
