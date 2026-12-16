"""Bake puppy/tabby geometry, skin and self-contained animation clips in Blender.

Run with blender -b -P tools/sculpt_companions.py -- golden.glb cat-entrance.glb OUT.
Inputs are the original geometrically coated retriever and forward-facing tabby.
"""
import json
import math
import struct
import sys
from math import sin, cos, pi
from pathlib import Path

import numpy as np
from mathutils import Matrix, Quaternion, Vector


def ramp(x):
    t = np.clip(x, 0, 1)
    return t*t*(3-2*t)


def sculpt(points, dog):
    x, y, z = np.asarray(points).T
    if dog:
        head = ramp((y-.39)/.165)*ramp((z-.08)/.135)
        muzzle = ramp((z-.335)/.11)
        # Broaden the skull, shorten the muzzle, round the chest and paws.
        paws = ramp((.10-y)/.065)
        x = x*(1+.30*head) + (x-np.sign(x)*.08)*.18*paws
        y = y-.046*ramp(y/.40)+.17*head*(y-.565)+.009*muzzle-.037*head
        z = .96*z+.026*head-.034*muzzle
        return np.stack((x,y,z),axis=-1)*.70
    head = ramp((y-.234)/.083)*ramp((z-.096)/.078)
    x = x+(x+.045)*.09*head
    y = y+(y-.337)*.065*head
    return np.stack((x,y,z),axis=-1)


def turn(pitch=0, yaw=0, roll=0):
    return (Quaternion((0,1,0),yaw) @ Quaternion((1,0,0),pitch)
            @ Quaternion((0,0,1),roll))


class Companion:
    def __init__(self,path,dog):
        src=path.read_bytes()
        end=20+struct.unpack_from('<I',src,12)[0]
        self.g=json.loads(src[20:end])
        self.dog=dog
        self.data=bytearray(src[end+8:])
        skin=self.g['skins'][0]
        self.nodes=self.g['nodes']
        joints=skin['joints']
        self.ids={self.nodes[j]['name']:j for j in joints}
        self.parents={child:node['name'] for node in self.nodes for child in node.get('children',[])}
        inv=self.read(skin['inverseBindMatrices'])
        self.bind={}
        for name,values in zip(self.ids,inv):
            m=Matrix(values.reshape(4,4).T).inverted()
            m.translation=Vector(sculpt(m.translation,dog))
            self.bind[name]=m
        self.prims=self.g['meshes'][0]['primitives']
        self.g['animations']=[]
        # Exporters place animation buffers after the bind matrices. Keep images and mesh data intact.
        matrix_view=self.g['accessors'][skin['inverseBindMatrices']]['bufferView']
        assert all(img['bufferView']<matrix_view for img in self.g['images'])
        self.data=self.data[:self.g['bufferViews'][matrix_view]['byteOffset']]
        self.g['bufferViews']=self.g['bufferViews'][:matrix_view]
        self.g['accessors']=self.g['accessors'][:skin['inverseBindMatrices']]
        self.sculpt_mesh()
        self.eyelids(joints)
        self.catchlights()
        matrices=[np.asarray(mat.inverted()).T.ravel() for mat in self.bind.values()]
        skin['inverseBindMatrices']=self.add(matrices,'MAT4')
        self.rest={}
        for name,node in self.ids.items():
            parent=self.bind.get(self.parents[node],Matrix.Identity(4))
            local=parent.inverted()@self.bind[name]
            self.rest[name]=local
            self.nodes[node].update(translation=list(local.translation),rotation=self.xyzw(local.to_quaternion()),scale=[1,1,1])

    @staticmethod
    def xyzw(q):
        return [q.x,q.y,q.z,q.w]

    def read(self,i):
        a=self.g['accessors'][i]
        v=self.g['bufferViews'][a['bufferView']]
        dtype={5126:'<f4',5121:'u1',5123:'<u2',5125:'<u4'}[a['componentType']]
        return np.frombuffer(self.data,dtype,offset=v.get('byteOffset',0),count=v['byteLength']//np.dtype(dtype).itemsize).reshape(a['count'],-1)

    def add(self,array,kind,component=5126):
        a=np.asarray(array,dtype={5126:'<f4',5123:'<u2',5121:'u1'}[component])
        v=len(self.g['bufferViews'])
        self.g['bufferViews'].append(dict(buffer=0,byteOffset=len(self.data),byteLength=a.nbytes))
        self.data.extend(a.tobytes())
        self.data.extend(b'\0'*(-len(self.data)%4))
        item=dict(bufferView=v,count=len(a),type=kind,componentType=component)
        if kind=='SCALAR':
            item.update(min=[float(a.min())],max=[float(a.max())])
        self.g['accessors'].append(item)
        return len(self.g['accessors'])-1

    def sculpt_mesh(self):
        for index,prim in enumerate(self.prims):
            a=prim['attributes']
            pos=self.read(a['POSITION'])
            if index==1:
                # Each tuft consists of a quad and a tapered tip. Keep the root attached.
                tufts=pos.reshape(-1,7,3)
                roots=tufts[:,:2].mean(axis=1,keepdims=True)
                length=.81 if self.dog else 1.22
                tufts[:]=roots+(tufts-roots)*length
                normal=self.read(a['NORMAL'])
                body=self.prims[0]['attributes']
                # Shade fine strands using smooth normals from their attachment points.
                from mathutils.kdtree import KDTree
                base=self.read(body['POSITION'])
                tree=KDTree(len(base))
                for i,p in enumerate(base):
                    tree.insert(p,i)
                tree.balance()
                indices=[tree.find(p)[1] for p in sculpt(roots[:,0],self.dog)]
                normal.reshape(-1,7,3)[:]=self.read(body['NORMAL'])[indices,None]
                # Align triangle winding with the skin, avoiding backface darkening.
                tri=self.read(prim['indices']).reshape(-1,3)
                p,q,r=tufts.reshape(-1,3)[tri].transpose(1,0,2)
                reverse=(np.cross(q-p,r-p)*normal[tri[:,0]]).sum(axis=1)<0
                tri[reverse]=tri[reverse,::-1]
                mat=self.g['materials'][prim['material']]
                mat.pop('normalTexture',None)
                mat['doubleSided']=True
                pbr=mat['pbrMetallicRoughness']
                pbr.pop('metallicRoughnessTexture',None)
                pbr.update(roughnessFactor=.83, metallicFactor=0.)
            if index==2 and not self.dog:
                # Whiskers in the old mesh still used the sideways bind pose.
                for i,strip in enumerate(pos.reshape(14,6,4,3)):
                    side=1 if i<7 else -1
                    j=i%7
                    for k in range(6):
                        def edge(t,r):
                            return (-.043+side*(.014+t*(.061+.003*j)),
                                    .314+.0019*j+.003*sin(t*pi)+t*(j-3)*.0022+r*(1-t)*.00033,
                                    .251-.0012*j+t*(.010-.003*j))
                        t,u=k/6,(k+1)/6
                        strip[:]=[edge(t,1),edge(t,-1),edge(u,-1),edge(u,1)]
            pos[:]=sculpt(pos,self.dog)
            if index<2:
                self.refine_legs(a,pos)
            self.g['accessors'][a['POSITION']].update(min=pos.min(axis=0).tolist(),max=pos.max(axis=0).tolist())

    def refine_legs(self,a,pos):
        # Keep the belly attached to the trunk when a paw lifts. Transfer weights
        # gradually on the inner shoulders and flanks, also on their coat layer.
        x,y,z=pos.T
        center=0 if self.dog else -.035
        trunk=ramp((y-.087)/.046)
        seam=ramp((.053-np.abs(x-center))/.041)
        belly=ramp((.094-np.abs(z+.013))/.065)
        blend=np.maximum(belly,seam)*trunk
        joints=self.read(a['JOINTS_0'])
        weights=self.read(a['WEIGHTS_0'])
        names=list(self.ids)
        limbs=np.array([n.startswith(('Front','Hind')) for n in names])
        mask=(blend>0)&(weights*limbs[joints]).sum(axis=1).astype(bool)
        j=joints[mask]
        w=weights[mask]
        moved=w*limbs[j]*blend[mask,None]
        trunk_bone=np.where(z[mask]<-.03,names.index('Body'),names.index('Chest'))
        mix=np.column_stack((w-moved,moved.sum(axis=1)))
        bones=np.column_stack((j,trunk_bone))
        repeated=j==trunk_bone[:,None]
        mix[:,4]+=(mix[:,:4]*repeated).sum(axis=1)
        mix[:,:4][repeated]=0
        keep=np.argsort(-mix,axis=1)[:,:4]
        mix=np.take_along_axis(mix,keep,axis=1)
        joints[mask]=np.where(mix>0,np.take_along_axis(bones,keep,axis=1),0)
        weights[mask]=mix/mix.sum(axis=1,keepdims=True)

    def eyelids(self,joints):
        # A small local fold closes each painted eye. The rest of the muzzle follows Head.
        a=self.prims[0]['attributes']
        pos=self.read(a['POSITION'])
        groups=self.read(a['JOINTS_0'])
        weights=self.read(a['WEIGHTS_0'])
        for side,sign in [('L',1),('R',-1)]:
            raw=(sign*.043,.670,.341) if self.dog else (-.044+sign*.025,.354,.236)
            center=sculpt(raw,self.dog)
            radius=(.018,.012,.019) if self.dog else (.014,.011,.016)
            distance=np.linalg.norm((pos-center)/radius,axis=1)
            swell=ramp((2-distance)/1.8)
            pos[:,:2]+=(pos[:,:2]-center[:2])*(.19 if self.dog else .09)*swell[:,None]
            pos[:,2]+=(.0028 if self.dog else .0015)*swell
            amount=ramp((1.85-distance)/.9)
            name='Eyelid.'+side
            self.ids[name]=len(self.nodes)
            self.nodes[self.ids['Head']]['children'].append(len(self.nodes))
            self.parents[len(self.nodes)]='Head'
            self.bind[name]=Matrix.Translation(Vector(center))
            self.nodes.append(dict(name=name))
            affected=amount>0
            groups[affected]=[len(joints),joints.index(self.ids['Head']),0,0]
            weights[affected]=np.stack([amount,1-amount,amount*0,amount*0],axis=1)[affected]
            joints.append(self.ids[name])

    def catchlights(self):
        from mathutils.bvhtree import BVHTree
        p=self.prims[0]
        vertices=self.read(p['attributes']['POSITION'])
        bvh=BVHTree.FromPolygons(vertices.tolist(),self.read(p['indices']).reshape(-1,3).tolist(),all_triangles=True)
        del vertices
        dots=[]
        triangles=[]
        normals=[]
        joints=[]
        for side in ('L','R'):
            name='Eyelid.'+side
            c=self.bind[name].translation
            for dx,dy,radius in [(-.003,.003,.00135),(.003,.001,.00054)]:
                point=bvh.ray_cast((c.x+dx,c.y+dy,.6),(0,0,-1))[0]
                if point is None:
                    continue
                start=len(dots)
                for i in range(7):
                    a=i*pi/6
                    for j in range(10):
                        b=j*math.tau/10
                        n=Vector((sin(a)*cos(b),sin(a)*sin(b),cos(a)))
                        dots.append(list(point+n*radius))
                        normals.append(list(n))
                        joints.append([list(self.ids).index(name),0,0,0])
                        if i:
                            k=start+10*i+j
                            u=start+10*i+(j+1)%10
                            if i>1:
                                triangles.extend([k-10,k,u-10])
                            if i<6:
                                triangles.extend([k,u,u-10])
        if not dots:
            return
        attrs=dict(POSITION=self.add(dots,'VEC3'),NORMAL=self.add(normals,'VEC3'),
                   JOINTS_0=self.add(joints,'VEC4',5121),
                   WEIGHTS_0=self.add([[1.,0.,0.,0.]]*len(dots),'VEC4'))
        self.g['accessors'][attrs['POSITION']].update(min=np.min(dots,axis=0).tolist(),max=np.max(dots,axis=0).tolist())
        self.prims.append(dict(attributes=attrs,indices=self.add(triangles,'SCALAR',5123),material=len(self.g['materials'])))
        self.g['materials'].append(dict(name='Eye highlights',emissiveFactor=[.45,.46,.48],
                                      pbrMetallicRoughness=dict(roughnessFactor=.19,metallicFactor=0)))

    def clip(self,name,seconds):
        count=round(seconds*30)+1
        times=self.add(np.linspace(0,seconds,count),'SCALAR')
        clip=dict(name=name,channels=[],samplers=[])
        frames=[self.pose(name,t) for t in np.linspace(0,1,count)]
        for bone,node in self.ids.items():
            q=[frame[bone][0] for frame in frames]
            for prev,cur in zip(q,q[1:]):
                if prev.dot(cur)<0:
                    cur.negate()
            channels={'rotation':[self.xyzw(rot) for rot in q]}
            if bone=='Body':
                channels['translation']=[list(frame[bone][1]) for frame in frames]
            if bone.startswith('Eyelid.'):
                channels['scale']=[[1,frame[bone][2],1] for frame in frames]
            for prop,array in channels.items():
                out=self.add(array,'VEC4' if prop=='rotation' else 'VEC3')
                clip['channels'].append(dict(sampler=len(clip['samplers']),target=dict(node=node,path=prop)))
                clip['samplers'].append(dict(input=times,output=out,interpolation='LINEAR'))
        self.g['animations'].append(clip)

    def save(self,path):
        self.g['buffers'][0]['byteLength']=len(self.data)
        desc=json.dumps(self.g,separators=(',',':')).encode()
        desc+=b' '*(-len(desc)%4)
        path.write_bytes(struct.pack('<4sIII4s',b'glTF',2,28+len(desc)+len(self.data),len(desc),b'JSON')+
                         desc+struct.pack('<I4s',len(self.data),b'BIN\0')+self.data)

    def solve_paw(self,label,world,offset,curl):
        upper,lower,paw=[label+'.'+suffix for suffix in ('Upper','Lower','Paw')]
        hip,knee,ankle=[self.bind[b].translation for b in (upper,lower,paw)]
        parent=world[self.parents[self.ids[upper]]]
        pivot=(parent@self.rest[upper]).translation
        first=knee-hip
        second=ankle-knee
        reach=ankle+offset-pivot
        length=min(reach.length,first.length+second.length-.00015)
        axis=reach.normalized()
        pole=Vector((0,0,-1 if label.startswith('Front') else 1))
        lateral=first-first.project(ankle-hip)
        if lateral.length>.005 and lateral.dot(pole)>0:
            pole=lateral.normalized()
        bend=(pole-axis*pole.dot(axis)).normalized()
        axial=(first.length_squared-second.length_squared+length**2)/(2*length)
        height=math.sqrt(max(0,first.length_squared-axial**2))
        mid=pivot+axis*axial+bend*height
        tip=pivot+axis*length
        for name,root,q in ((upper,pivot,first.rotation_difference(mid-pivot)),
                            (lower,mid,second.rotation_difference(tip-mid)),
                            (paw,tip,turn(curl))):
            world[name]=Matrix.LocRotScale(root,q@self.bind[name].to_quaternion(),None)

    def pose(self,clip,t):
        dog=self.dog
        phase=math.tau*t
        envelope=sin(pi*t)**2
        gait=clip in ('Walk','Trot')
        trot=clip=='Trot'
        idle=clip in ('Idle','Showcase')
        touch=envelope if clip=='Touch' else 0
        bow=envelope if clip=='Life' else 0
        look={'LookLeft':1,'LookRight':-1}.get(clip,0)*float(ramp(sin(pi*t)*1.7))
        greeting=clip=='z_arrival'
        nod,scan,tilt=0,0,0
        shift=Vector()
        back=turn()
        chest=turn()
        blink=0
        if idle:
            breath=sin(phase*2)
            scan=.042*sin(phase)+.06*sin(2*phase)*envelope
            if clip=='Showcase':
                scan+=math.radians(18)
            nod=.025*breath+.034*sin(phase)*envelope
            shift.y=.0013*breath
            chest=turn(-.012*breath)
            for center in (.26,.79):
                blink=max(blink,float(ramp(1-abs(t-center)/(.028 if dog else .042))))
        if gait:
            wave=sin(phase)
            bounce=cos(2*phase-.5)
            shift=Vector((.003*wave,(-.009 if dog else -.007)+(.004 if trot else .0025)*bounce,0))
            back=turn(.014*bounce,.022*wave,.023*wave)
            chest=turn(-.020*bounce,-.034*wave,-.035*wave)
            nod=.022*sin(2*phase-.4)
            scan=.017*wave
        if bow:
            back=turn((.143 if dog else .157)*bow)
            chest=turn(.08*bow)
            nod=-.26*bow if dog else .14*bow
            tilt=.085*bow
            blink=.90*bow if not dog else 0.
        if touch:
            shift.x=(-.016 if dog else .005)*touch
            shift.y=-.005*touch
            tilt=(.18 if dog else .26)*touch
            nod=(-.11 if dog else -.06)*touch
            scan=(.08 if dog else .22*sin(phase))*touch
            blink=.97*touch if not dog else 0.
        scan+=.53*look
        tilt+=.045*look
        rotations={'Body':back,'Chest':chest,'Neck':turn(nod*.38,scan*.37),
                   'Head':turn(nod*.62,scan*.63,tilt)}
        for i,side in enumerate(('L','R')):
            flick=.035*sin(phase*2-.65*i) if idle else 0
            if gait:
                flick=(.125 if dog else .027)*sin(2*phase-.7*i-1.1)
            if greeting and not dog:
                flick=.21*sin(pi*max(0,t-.14*i)/(1-.14*i))**2
            rotations['Ear.'+side]=turn(flick,-.1*look,(-1 if i else 1)*flick*.68)
        tail_count=3 if dog else 4
        for i in range(tail_count):
            wag=(.12 if dog else .085)*sin(phase*(2 if dog else 1)-i*.47)
            if not gait and not idle:
                wag=(.25 if dog else .125)*sin(phase*(2 if greeting else 4)-i*.52)*envelope
            rotations[f'Tail.{i+1:02}']=turn(.024*sin(phase*2-i*.43)*(1 if gait or idle else envelope),wag)
        world={}
        for bone,delta in rotations.items():
            parent=world.get(self.parents[self.ids[bone]],Matrix.Identity(4))
            matrix=parent@self.rest[bone]
            bind=self.bind[bone].to_quaternion()
            q=matrix.to_quaternion()@bind.inverted()@delta@bind
            loc=matrix.translation+(shift if bone=='Body' else Vector())
            world[bone]=Matrix.LocRotScale(loc,q,None)
        for i in ('L','R'):
            name='Eyelid.'+i
            world[name]=world['Head']@self.rest[name]

        for label,delay in [('Hind.L',0),('Hind.R',.5),('Front.L',.5 if trot else .8),
                            ('Front.R',0 if trot else .3)]:
            advance=lift=curl=0.
            if gait:
                stance=.5 if trot else .66
                stride=(.48 if dog else .23)*.6 if trot else (.26 if dog else .112)
                step=(t+delay)%1
                if step<stance:
                    advance=stride*(stance*.5-step)
                else:
                    u=(step-stance)/(1-stance)
                    advance=stride*(u*u*(3-2*u)-u*(1-stance)-stance*.5)
                    arc=sin(pi*u)**2
                    lift=(.035 if dog else .023)*arc*(1.32 if trot else 1)
                    curl=.36*sin(math.tau*u)*arc
            if label.startswith('Front'):
                advance+=.036*bow
            if label=='Front.L' and dog:
                lift+=.102*touch
                advance+=.10*touch
                curl+=.18*touch
            self.solve_paw(label,world,Vector((0,lift,advance)),curl)

        result={}
        for bone,m in world.items():
            par=world.get(self.parents[self.ids[bone]],Matrix.Identity(4))
            local=par.inverted()@m
            result[bone]=(local.to_quaternion(),local.translation,1-.94*blink)
        return result


def build_scan(source, output, scale):
    """Slice the walking entry pose, keeping only the main surface for the hologram."""
    import bpy
    from tempfile import TemporaryDirectory
    sys.path.insert(0,str(Path(__file__).resolve().parent))
    from build_horse_projection import build

    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(source.resolve()))
    scene=bpy.context.scene
    rig=next(obj for obj in scene.objects if obj.type=='ARMATURE')
    body=next(obj for obj in scene.objects if obj.type=='MESH' and obj.find_armature())
    rig.animation_data.action=None
    for track in rig.animation_data.nla_tracks:
        track.mute=track.name!='Walk'
    scene.frame_set(1)
    deps=bpy.context.evaluated_depsgraph_get()
    obj=body.evaluated_get(deps)
    mesh=bpy.data.meshes.new_from_object(obj)
    mesh.transform(obj.matrix_world)
    surface=bpy.data.meshes.new('Scan')
    faces=[tuple(p.vertices) for p in mesh.polygons if p.material_index==0]
    surface.from_pydata([v.co for v in mesh.vertices],[],faces)
    surface.update()
    projection=bpy.data.objects.new('Entry silhouette',surface)
    scene.collection.objects.link(projection)
    bpy.ops.object.select_all(action='DESELECT')
    projection.select_set(True)
    bpy.context.view_layer.objects.active=projection
    modifier=projection.modifiers.new('Simplify scan','DECIMATE')
    modifier.ratio=min(1,18000/len(faces))
    bpy.ops.object.modifier_apply(modifier=modifier.name)
    with TemporaryDirectory() as tmp:
        glb=Path(tmp)/'pose.glb'
        bpy.ops.export_scene.gltf(filepath=str(glb),export_format='GLB',use_selection=True,
                                  export_materials='NONE',export_animations=False)
        build(glb,output,scale/.048)


if __name__=='__main__':
    golden,tabby,destination=map(Path,sys.argv[sys.argv.index('--')+1:])
    destination.mkdir(parents=True,exist_ok=True)
    for dog,src,name in ((True,golden,'dog'),(False,tabby,'cat-entrance')):
        model=Companion(src,dog)
        for clip,duration in [('Idle',6),('Walk',1),('z_arrival',.5),('Trot',.6),
                              ('LookLeft',1.6),('LookRight',1.6),('Touch',1.8),
                              ('Life',3.6),('Showcase',6)]:
            model.clip(clip,duration)
        model.save(destination/(name+'.glb'))
        build_scan(destination/(name+'.glb'),destination/('dog-projection.glb' if dog else 'cat-projection.glb'),
                   .32 if dog else .43)
