"""Build an editable Blender motion study, or sample an edited take to JSON.

Run with Blender in background mode. Only build in a factory-startup process.
To render the sound-synced close-up from an existing project:
blender -b art/Duel.blend -P tools/animation/studio.py -- finisher
"""
import json
import math
import sys
from pathlib import Path
from tempfile import TemporaryDirectory

import bpy
from mathutils import Vector, Euler, Matrix

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / 'src/main/resources/assets/sekiromc/motions.json'
ART = ROOT / 'art'
ARGS = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
SCENE = bpy.context.scene
FPS = 60
SCALE = FPS // 20
MODEL = Matrix.Translation((0, 0, 12)) @ Matrix.Rotation(-math.pi / 2, 4, 'X')
# Rest axes coincide with model axes, so local quaternions round-trip directly.
BONES = {
    'root': (None, (0, 0, 0), 2), 'body': ('root', (0, 0, 0), 5),
    'head': ('body', (0, -12, 0), 4),
    'rightArm': ('body', (-5, -10, 0), 4), 'rightElbow': ('rightArm', (-5, -6, 0), 4.5),
    'leftArm': ('body', (5, -10, 0), 4), 'leftElbow': ('leftArm', (5, -6, 0), 4.5),
    'rightLeg': ('root', (-2, 0, 0), 6), 'rightKnee': ('rightLeg', (-2, 6, 0), 6),
    'leftLeg': ('root', (2, 0, 0), 6), 'leftKnee': ('leftLeg', (2, 6, 0), 6),
    'blade': ('rightElbow', (-5, -1.5, 0), 2),
}


def material(rgb):
    key = f'{rgb:06X}'
    if key in bpy.data.materials:
        return bpy.data.materials[key]
    mat = bpy.data.materials.new(key)
    mat.diffuse_color = [((rgb >> i & 255) / 255) ** 2.2 for i in (16, 8, 0)] + [1]
    return mat


def mesh(name, verts, faces, rgb, weights, bevel=.04):
    data = bpy.data.meshes.new(name)
    data.from_pydata(verts, [], faces)
    ob = bpy.data.objects.new(name, data)
    SCENE.collection.objects.link(ob)
    data.materials.append(material(rgb))
    if weights:
        ob.parent = RIG
        for name, groups in weights.items():
            group = ob.vertex_groups.new(name=name)
            for indices, weight in groups:
                group.add(indices, weight, 'REPLACE')
        modifier = ob.modifiers.new('Deform', 'ARMATURE')
        modifier.object = RIG
        modifier.use_deform_preserve_volume = True
    if bevel:
        mod = ob.modifiers.new('Chamfer', 'BEVEL')
        mod.width = bevel
        mod.segments = 1
    return ob


def box(bone, rgb, centre, dims, angle=0):
    verts = []
    pos = Vector(BONES[bone][1]) + Vector(centre)
    rotate = Matrix.Rotation(math.radians(angle), 3, 'Z')
    for j in range(8):
        verts.append(pos + rotate @ Vector([d * (.5 if j & (1 << i) else -.5) for i, d in enumerate(dims)]))
    faces = [(0, 2, 3, 1), (4, 5, 7, 6), (0, 1, 5, 4), (2, 6, 7, 3), (0, 4, 6, 2), (1, 3, 7, 5)]
    mesh(bone, verts, faces, rgb, {bone: [(list(range(8)), 1)]})


def limb(side, arm):
    top = side + ('Arm' if arm else 'Leg')
    end = side + ('Elbow' if arm else 'Knee')
    side_x = (-1 if side == 'right' else 1) if arm else 0
    base = Vector(BONES[end][1])
    verts = []
    for i in range(3):
        for x, z in [(-2, -2), (2, -2), (2, 2), (-2, 2)]:
            verts.append(base + Vector((side_x * (1 - i / 2) + x, (i - 1) * 6, z)))
    faces = [(0, 1, 2, 3), (8, 11, 10, 9)]
    for i in (0, 4):
        for j in range(4):
            a, b = i + j, i + (j + 1) % 4
            faces.append((a, a+4, b+4, b))
    weights = {top: [([0, 1, 2, 3], 1), ([4, 5, 6, 7], .5)],
               end: [([4, 5, 6, 7], .5), ([8, 9, 10, 11], 1)]}
    mesh(top, verts, faces, 0x344960 if arm else 0x27374C, weights)
    if arm:
        box(top, 0x3B526C, (side_x, -.95, 0), (4.62, 2.72, 4.64))
        box(top, 0xCC8C46, (side_x, .26, 0), (4.68, .38, 4.7))
        box(end, 0x172539, (0, 4.32, 0), (4.08, 3.5, 4.08))
        box(end, 0x9D3635, (0, 3.23, 0), (4.18, .6, 4.18))
    else:
        box(end, 0x132130, (0, 4.7, 0), (4.13, 2.6, 4.13))
        box(end, 0x92443B, (0, 3.5, 0), (4.24, .55, 4.24))


def costume():
    box('body', 0x1E3045, (0, -6, 0), (8, 12, 4))
    for i in range(4):
        box('body', 0x43546A - 0x060606 * i, (0, -9.62 + i * 1.72, 0), (8.25, 1.54, 4.27))
    box('body', 0xB43830, (0, -1.64, 0), (8.55, 1.4, 4.57))
    box('body', 0xD4A150, (0, -1.65, -2.38), (1.93, 1.03, .31))
    for side in ('right', 'left'):
        limb(side, True)
        limb(side, False)
    box('head', 0xD89868, (0, -4, 0), (8, 8, 8))
    box('head', 0x172536, (0, -1.63, 0), (8.12, 3.41, 8.18))
    box('head', 0x28394D, (0, -7.21, 0), (8.78, 2.32, 8.78))
    box('head', 0x334B5C, (0, -8.54, .08), (6.9, .46, 6.96))
    box('head', 0x182331, (0, -6.01, -.23), (10, .62, 10.68))
    box('head', 0xCB9352, (0, -5.83, -5.57), (9.9, .23, .2))
    box('head', 0xAB3431, (0, -6.74, 0), (8.92, .64, 8.92))
    box('head', 0xEDC06D, (0, -7.2, -4.64), (2.36, 2.36, .42), 45)
    box('head', 0xA33327, (0, -7.2, -4.9), (1.07, 1.07, .14), 45)
    for s in (-1, 1):
        box('head', 0xFFF1CD, (s * 1.98, -4.13, -4.05), (1.83, .7, .22))
        box('head', 0x221728, (s * 1.47, -4.13, -4.18), (.88, .81, .15))
        box('head', 0x331F20, (s * 1.94, -4.8, -4.18), (2.48, .48, .23), -12 * s)
    for i in range(3):
        box('head', 0x28394D + 0x070707 * i, (0, -5.1 + 1.25*i, 4.24 + .18*i), (9.14, 1.4, .65))

    def blade_piece(rgb, y, z, width, height, length):
        # Match FighterMesh.sword's extension from the guard, keeping the grip fixed.
        scale = 24 / 17
        box('blade', rgb, (0, y, -2 + (z + 2) * scale), (width, height, length * scale))

    blade_piece(0x7FA3B6, 0, -9.7, .34, 1.16, 15.5)
    blade_piece(0xEDFAFF, .52, -10, .38, .34, 15.9)
    blade_piece(0x42566B, -.53, -10.2, .38, .22, 16.3)
    blade_piece(0xC7E5EF, -.19, -17.93, .3, .75, 1.2)
    blade_piece(0xEDFAFF, -.37, -18.72, .25, .36, .56)
    box('blade', 0xE0A64B, (0, 0, -2.5), (.77, 1.56, .82))
    box('blade', 0x162433, (0, 0, .95), (.94, .94, 6.55))
    for i in range(7):
        box('blade', 0xB94337, (0, 0, -1.46 + .83*i), (1.02, 1.02, .35))
    box('blade', 0xE0A64B, (0, 0, 4.33), (1.2, 1.22, .58))
    box('blade', 0x46323B, (0, 0, -2), (3.54, 3.54, .52))
    box('blade', 0xE0A64B, (0, 0, -2.2), (3.72, 3.72, .28))


def rig():
    data = bpy.data.armatures.new('Fighter')
    ob = bpy.data.objects.new('Fighter', data)
    SCENE.collection.objects.link(ob)
    ob.matrix_world = MODEL
    bpy.context.view_layer.objects.active = ob
    ob.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT')
    for name, (parent, xyz, size) in BONES.items():
        bone = data.edit_bones.new(name)
        bone.head = xyz
        bone.tail = (xyz[0], xyz[1]+size, xyz[2])
        if parent:
            bone.parent = data.edit_bones[parent]
    bpy.ops.object.mode_set(mode='OBJECT')
    for bone in ob.pose.bones:
        bone.rotation_mode = 'QUATERNION'
        bone.lock_location = [bone.name != 'root'] * 3
        bone.lock_scale = [True] * 3
    return ob


def animate():
    source = json.loads(DATA.read_text())
    # The action durations are stored with the editable sequence, independent
    # of timeline markers (artists may rename or move markers while editing).
    import re
    actions = (ROOT / 'src/main/java/dev/sekiromc/combat/Action.java').read_text()
    clips = {name: (int(t) or 44, int(impact or 0)) for name, t, impact
             in re.findall(r'([A-Z_0-9]+)\((\d+)(?:,\s*(\d+))?\)', actions)}
    seq = {}
    start = 1
    prev = {}
    bpy.context.preferences.edit.keyframe_new_interpolation_type = 'LINEAR'
    order = ['DIAGONAL', 'SWEEP', 'GUARD', 'DEFLECT_LEFT', 'DEFLECT', 'BLOCK', 'COUNTER',
             'SLASH_1', 'SLASH_2', 'SLASH_3', 'CHARGE', 'THRUST', 'DODGE', 'DASH_CUT',
             'GUARD_CUT', 'HIT', 'STAGGER', 'FINISHER', 'IDLE']
    # This reel owns only motions.json. Action also declares procedural reactions
    # and the independent boss tracks, including a multi-impact sequence.
    assert set(order) == source.keys() <= clips.keys(), 'Duel takes do not match motions.json and Action'
    for name in order:
        duration, impact = clips[name]
        length = duration * SCALE
        seq[name] = [start, length]
        SCENE.timeline_markers.new(name, frame=start)
        if impact:
            SCENE.timeline_markers.new('•', frame=start + impact * SCALE)
        for key in source[name]:
            frame = start + length * key['t']
            for bone in RIG.pose.bones:
                q = Euler([math.radians(x) for x in key[bone.name]], 'XYZ').to_quaternion()
                if bone.name in prev:
                    q.make_compatible(prev[bone.name])
                prev[bone.name] = q
                bone.rotation_quaternion = q
                bone.keyframe_insert('rotation_quaternion', frame=frame, group=bone.name)
                if bone.name == 'root':
                    bone.location = key['offset']
                    bone.keyframe_insert('location', frame=frame, group='root')
        start += length + 8
    SCENE['takes'] = json.dumps(seq)
    SCENE.frame_start, SCENE.frame_end = 1, start - 9
    SCENE.render.fps = FPS
    RIG.animation_data.action.name = 'Duel | 19 clips'
    SCENE.frame_set(27)


def partner(start):
    """Preview-only second actor. The exporter samples Fighter's local pose exclusively."""
    frames = json.loads(DATA.read_text())
    actor = RIG.copy()
    actor.animation_data_clear()
    actor.name = 'Counterpart'
    SCENE.collection.objects.link(actor)
    colours = {0x344960: 0x953C2A, 0x3B526C: 0xA44227, 0x1E3045: 0x651D1E,
               0x28394D: 0x702F27, 0x334B5C: 0x88432C, 0x182331: 0x54261E,
               0x172536: 0x421C1D, 0x27374C: 0x523033, 0x172539: 0x462226}
    for i in range(4):
        colours[0x43546A - i * 0x060606] = 0xAF5839 - i * 0x120C06

    for obj in RIG.children:
        if obj.vertex_groups.get('blade'):
            continue
        piece = obj.copy()
        piece.parent = actor
        piece.modifiers['Deform'].object = actor
        slot = piece.material_slots[0]
        original = int(slot.material.name, 16)
        if original in colours:
            slot.link = 'OBJECT'
            slot.material = material(colours[original])
        SCENE.collection.objects.link(piece)

    for tick, depth, height, lean in [(0, 30, 0, 0), (3, 26, 0, 0), (6, 23, 0, 0), (8, 17, 0, 0),
                                      (19, 17, 0, 0), (21, 26, 1.9, 11), (24, 32, 1, 44),
                                      (28, 35, 0, 86), (32, 35, 0, 90)]:
        radians = math.radians(lean)
        actor.location = (0, -depth - 12 * math.sin(radians),
                          12 * math.cos(radians) + height + 4 * math.sin(radians))
        actor.rotation_euler = (-math.pi / 2 - radians, 0, math.pi)
        actor.keyframe_insert('location', frame=start + tick * SCALE)
        actor.keyframe_insert('rotation_euler', frame=start + tick * SCALE)
    for tick, size in ((-1, 0), (0, 1), (28, 1), (31, 0)):
        actor.scale = (size,) * 3
        actor.keyframe_insert('scale', frame=start + tick * SCALE)

    base = frames['IDLE'][0]
    flinch = frames['HIT'][1]
    previous = {}
    relaxed = dict(rightArm=(8, 5, 21), leftArm=(9, -5, -25), rightElbow=(-19, 0, 0), leftElbow=(-15, 0, 0))
    for tick, recoil, nod in [(0, 0, 27), (5, .04, 14), (7, 0, 12), (8, .59, -6),
                              (11, .33, 3), (13, .55, -1), (16, .34, 5), (19, .44, 4),
                              (21, .97, -9), (24, .83, 0), (28, .38, 4)]:
        for bone in actor.pose.bones:
            n = bone.name
            angles = relaxed.get(n, base[n])
            angles = [a + (b-a)*recoil for a, b in zip(angles, flinch[n])] if n not in relaxed else angles
            if n == 'head':
                angles[0] += nod
            if n == 'body':
                angles[0] += 17 * max(0, 1 - tick/6)
            q = Euler([math.radians(x) for x in angles], 'XYZ').to_quaternion()
            if n in previous:
                q.make_compatible(previous[n])
            previous[n] = q
            bone.rotation_quaternion = q
            bone.keyframe_insert('rotation_quaternion', frame=start + tick*SCALE, group=n)
            if n == 'root':
                bone.location = Vector(base['offset']).lerp(Vector(flinch['offset']), recoil)
                bone.keyframe_insert('location', frame=start + tick*SCALE, group=n)

    # Two brief, angular bursts of red pixels mark the accented frames.
    for beat, count in ((8, 16), (13, 12)):
        for i in range(count):
            bpy.ops.mesh.primitive_cube_add(size=1)
            particle = bpy.context.object
            particle.name = 'Impact'
            particle.data.materials.append(material([0xA11425, 0xE22B39, 0xF64A3A, 0x9E1123][i%4]))
            angle = (i + beat) * 2.39996
            length = 4 + (i * 7 % 8)
            for t, scale in [(-.1, 0), (0, .24), (.8, .95), (2, .78), (4, .52), (6, 0)]:
                u = max(t, 0)/6
                particle.location = (-1.65 - 6*u, -15 + math.cos(angle)*length*u,
                                     19 + (math.sin(angle)*length + 5)*u - 9*u*u)
                particle.scale = (scale * (.56 + i%3 * .16),) * 3
                particle.rotation_euler = (angle, angle + u*4, u*5)
                for channel in ('location', 'scale', 'rotation_euler'):
                    particle.keyframe_insert(channel, frame=start + (beat+t)*SCALE)


def stage():
    SCENE.render.engine = 'BLENDER_WORKBENCH'
    SCENE.render.resolution_percentage = 100
    SCENE.render.resolution_x, SCENE.render.resolution_y = 1152, 900
    SCENE.view_settings.view_transform = 'Standard'
    SCENE.world = bpy.data.worlds.new('Slate')
    SCENE.world.color = (.035, .052, .076)
    camera = bpy.data.objects.new('Study', bpy.data.cameras.new('Study'))
    SCENE.collection.objects.link(camera)
    SCENE.camera = camera
    camera.location = (-41, -77, 31)
    target = Vector((0, -3, 18))
    camera.rotation_euler = (target - camera.location).to_track_quat('-Z', 'Y').to_euler()
    camera.data.type = 'ORTHO'
    # The side view settles just before contact and widens in time for release.
    start = json.loads(SCENE['takes'])['FINISHER'][0]
    SCENE.timeline_markers.new('Drive', frame=start + 13 * SCALE)
    SCENE.timeline_markers.new('Push', frame=start + 19 * SCALE)
    partner(start)
    base = camera.location.copy()
    for tick, orbit, y, z, size in ((0, 0, -3, 18, 69), (2, .41, -9, 18.7, 64),
                                    (5, .93, -11.3, 19.7, 50), (6.6, 1, -10.8, 20, 49),
                                    (8, 1, -8.8, 20, 44),
                                    (14, 1, -9.6, 20, 41), (17, 1, -10, 18, 50),
                                    (19, 1, -11, 16, 59), (23, .97, -21, 16, 74),
                                    (26, .85, -27, 15, 88), (28, .68, -28, 15, 92),
                                    (30, .27, -10, 17.2, 79),
                                    (32, 0, -3, 18, 69)):
        camera.location = base.lerp(Vector((-86, -19, 27)), orbit)
        camera.rotation_euler = (Vector((0, y, z)) - camera.location).to_track_quat('-Z', 'Y').to_euler()
        camera.data.ortho_scale = size
        camera.keyframe_insert('location', frame=start + tick * SCALE)
        camera.keyframe_insert('rotation_euler', frame=start + tick * SCALE)
        camera.data.keyframe_insert('ortho_scale', frame=start + tick * SCALE)
    for n, (radius, height, colour) in enumerate([(18, .42, 0x1C2738), (17.6, .24, 0xC38547), (17.35, .12, 0x394758)]):
        bpy.ops.mesh.primitive_cylinder_add(vertices=64, radius=radius, depth=height, location=(0, 0, -height/2 - .1 * (2-n)))
        ob = bpy.context.object
        ob.name = 'Ground'
        ob.data.materials.append(material(colour))
        for tick, y, length in ((-1, 0, 1), (0, -10, 2.25), (19, -10, 2.25),
                                (25, -21, 2.86), (30, -21, 2.86), (32, 0, 1)):
            ob.location.y = y
            ob.scale.y = length
            ob.keyframe_insert('location', frame=start + tick*SCALE)
            ob.keyframe_insert('scale', frame=start + tick*SCALE)
    bpy.ops.object.select_all(action='DESELECT')
    bpy.context.view_layer.objects.active = RIG
    RIG.select_set(True)

    def shade(shading):
        shading.light = 'STUDIO'
        shading.color_type = 'MATERIAL'
        shading.show_cavity = True
        shading.cavity_type = 'BOTH'
        shading.show_shadows = True

    shade(SCENE.display.shading)
    for space in bpy.context.screen.areas:
        if space.type == 'VIEW_3D':
            view = space.spaces.active
            shade(view.shading)
            view.overlay.show_overlays = False
            view.region_3d.view_location = target
            view.region_3d.view_distance = 52
            view.region_3d.view_rotation = camera.rotation_euler.to_quaternion()
            view.region_3d.view_perspective = 'ORTHO'
    SCENE.sync_mode = 'FRAME_DROP'
    SCENE['guide'] = '60 FPS. Action starts and contact frames are marked. Shift-Alt-Z toggles overlays.'


def sample():
    sequence = json.loads(SCENE['takes'])
    obj = bpy.data.objects['Fighter']
    clips = {}
    anim = obj.animation_data
    bag = anim.action.layers[0].strips[0].channelbag(anim.action_slot)
    keys = {round(k.co.x, 4) for curve in bag.fcurves for k in curve.keyframe_points}
    for name, (start, length) in sequence.items():
        clips[name] = []
        # Bake every render frame, including both boundaries. Animation edits to
        # translations are supported on the root only.
        times = set(range(length + 1)) | {t - start for t in keys if start <= t <= start + length}
        for i in sorted(times):
            SCENE.frame_set(start + int(i), subframe=i % 1)
            joints = obj.pose.bones
            key = dict(t=round(i / length, 6), offset=[round(n, 4) for n in joints['root'].location])
            if clips[name] and key['t'] == clips[name][-1]['t']:
                continue
            for bone in BONES:
                angles = joints[bone].matrix_basis.to_euler('XYZ')
                key[bone] = [round(math.degrees(x), 4) for x in angles]
            clips[name].append(key)
    (ART / 'edited.json').write_text(json.dumps(clips, separators=(',', ':')) + '\n')


def captions(output, clips):
    labels = ['小兵 · 右上斜斩', '小兵 · 左起横扫', '持刀防御', '左侧弹开', '右侧弹开', '格挡受力',
              '反斩', '连斩 · 一', '连斩 · 二', '连斩 · 三', '蓄力', '突刺', '垫步', '冲刺斩',
              '防砍', '受击', '失衡', '终结', '待机']
    lines = """[Script Info]
ScriptType: v4.00+
PlayResX: 1024
PlayResY: 768
[V4+ Styles]
Format: Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,OutlineColour,BackColour,Bold,Italic,Underline,StrikeOut,ScaleX,ScaleY,Spacing,Angle,BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV,Encoding
Style: Caption,Microsoft YaHei,30,&H00E8F2FA,&H00FFFFFF,&H0012151B,&H80000000,-1,0,0,0,100,100,2,0,1,0,0,7,44,0,57,1
Style: Heading,Arial,17,&H007FADE4,&H00FFFFFF,&H0012151B,&H80000000,-1,0,0,0,100,100,3,0,1,0,0,7,44,0,30,1
Style: Footer,Arial,18,&H00D7CCB9,&H00FFFFFF,&H0012151B,&H80000000,-1,0,0,0,100,100,2,0,1,0,0,3,0,44,36,1
[Events]
Format: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text
"""

    def time(frame):
        return f'0:00:{(frame-1)/30:05.2f}'

    end = SCENE.frame_end + 1
    lines += f'Dialogue: 0,{time(1)},{time(end)},Footer,,0,0,0,,0.5 ×\n'
    for i, (start, _) in enumerate(clips.values()):
        stop = list(clips.values())[i+1][0] if i < len(clips)-1 else end
        lines += f'Dialogue: 0,{time(start)},{time(stop)},Heading,,0,0,0,,SEKIROMC     /     {i+1:02} — 19\n'
        lines += f'Dialogue: 0,{time(start)},{time(stop)},Caption,,0,0,0,,{labels[i]}\n'
    (output / 'guide.ass').write_text(lines, encoding='utf-8')


def movie(output):
    """A silent half-speed preview of all nineteen original motions."""
    from subprocess import run
    clips = json.loads(SCENE['takes'])
    SCENE.render.resolution_x, SCENE.render.resolution_y = 1024, 768
    SCENE.render.image_settings.file_format = 'JPEG'
    SCENE.render.image_settings.quality = 98
    SCENE.display.render_aa = '8'
    SCENE.render.filepath = str(output / 'frame_')
    SCENE.render.fps = 30
    SCENE.frame_end = clips['IDLE'][0] + 54
    bpy.ops.render.render(animation=True)
    captions(output, clips)
    run(['ffmpeg', '-v', 'error', '-y', '-framerate', '30', '-i', 'frame_%04d.jpg',
         '-frames:v', str(SCENE.frame_end), '-vf', 'ass=guide.ass', '-c:v', 'libx264', '-pix_fmt', 'yuv420p',
         '-preset', 'medium', '-crf', '17', '-movflags', '+faststart', str(ART / 'Duel.mp4')], cwd=output, check=True)


def finisher_movie(output):
    """One real-time take, without the reel's captions or transition to idle."""
    from subprocess import run
    start, length = json.loads(SCENE['takes'])['FINISHER']
    SCENE.frame_start, SCENE.frame_end = start, start + length - 1
    SCENE.render.resolution_x, SCENE.render.resolution_y = 1440, 1080
    SCENE.render.resolution_percentage = 100
    SCENE.render.fps = FPS
    SCENE.render.image_settings.file_format = 'PNG'
    SCENE.render.image_settings.compression = 15
    SCENE.display.render_aa = '16'
    SCENE.render.filepath = str(output / 'take_')
    bpy.ops.render.render(animation=True)
    run(['ffmpeg', '-v', 'error', '-y', '-framerate', str(FPS), '-start_number', str(start),
         '-i', 'take_%04d.png', '-i', str(ROOT / 'src/client/resources/assets/sekiromc/sounds/finish.ogg'),
         '-t', str(length / FPS), '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-crf', '15',
         '-c:a', 'aac', '-b:a', '160k', '-movflags', '+faststart', str(ART / 'Finisher.mp4')],
        cwd=output, check=True)


if 'export' in ARGS:
    sample()
elif 'finisher' in ARGS and bpy.data.filepath:
    assert bpy.app.background, 'Render a saved study in background mode.'
else:
    assert bpy.app.background and not bpy.data.filepath, 'Use a factory-startup background process.'
    bpy.ops.object.select_all(action='SELECT')
    bpy.ops.object.delete()
    RIG = rig()
    costume()
    animate()
    stage()
    SCENE.frame_set(27)
    ART.mkdir(exist_ok=True)
    bpy.context.preferences.filepaths.save_version = 0
    bpy.ops.wm.save_as_mainfile(filepath=str(ART / 'Duel.blend'), compress=True)

if 'preview' in ARGS:
    for frame in (27, 43, 98, 108):
        SCENE.frame_set(frame)
        SCENE.render.filepath = str(ART / f'preview-{frame}.png')
        bpy.ops.render.render(write_still=True)

if 'movie' in ARGS:
    with TemporaryDirectory(dir=ART, prefix='render-') as scratch:
        movie(Path(scratch))

if 'finisher' in ARGS:
    with TemporaryDirectory(dir=ART, prefix='render-') as scratch:
        finisher_movie(Path(scratch))
