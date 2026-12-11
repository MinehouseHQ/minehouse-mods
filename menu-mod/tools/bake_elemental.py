"""Bake the approved Blockbench elemental effects as client-only Java 26.3 items."""
import argparse
import copy
import json
from pathlib import Path

from bbanim import Project

KINDS = ('ember', 'rime', 'end', 'water')
# Kinds whose loop is baked at one frame per tick (the others at three).
SINGLE_SAMPLE = ('end', 'water')
PIVOTS = dict(right_arm=(-5, 22, 0), left_arm=(5, 22, 0), right_leg=(-1.9, 12, 0), left_leg=(1.9, 12, 0))
FPS = 20
SAMPLES_PER_TICK = 3
NS = 'minehouse-menu'


def emit(path, payload):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(payload)


def write_json(path, data):
    emit(path, (json.dumps(data, separators=(',', ':')) + '\n').encode())


def walk_ids(node):
    if isinstance(node, str):
        yield node
    else:
        for child in node['children']:
            yield from walk_ids(child)


def limb_project(source, name, wide=False):
    model = copy.deepcopy(source)
    groups = {g['uuid']: g for g in model['groups']}
    root = model['outliner'][0]
    root['children'] = [n for n in root['children'] if groups[n['uuid']]['name'] == name]
    assert len(root['children']) == 1
    elements = set(walk_ids(root))
    model['elements'] = [el for el in model['elements'] if el['uuid'] in elements]
    if wide:
        # Move exterior controls with the extra pixel; widen broad faces without changing the inner edge.
        s = -1 if name == 'right_arm' else 1
        offset = {'accent_1': .5, 'accent_2': 1, 'accent_3': .5, 'running_highlight_1': .5,
                  'liquid': .7, 'drop_neck': .7, 'drop_fall': .7, 'mote_1': .5, 'mote_2': 1, 'mote_3': .5, 'rim': .5}
        suffix = dict(blade_1='accent_1', blade_2='accent_2', blade_3='accent_3', chip_1='mote_1', chip_2='mote_2',
                      chip_3='mote_3', streak_1='running_highlight_1', liquid_neck='drop_neck', liquid_drop='drop_fall')
        # Front relief hugs the unchanged inner edge; back and flank hug the widened outer edge.
        relief_shift = {'relief_back': 1, 'relief_outer': 1}
        for g in groups.values():
            if g['name'].startswith(name+'_'):
                tag = g['name'].removeprefix(name+'_')
                shift = relief_shift.get(tag.removesuffix('_hinge'), 0) if tag.endswith('_hinge') else offset.get(tag, 0)
                g['origin'][0] += s * shift
        for el in model['elements']:
            tag = el['name'].removeprefix(name+'_')
            if tag == 'surface':
                el['origin'][0] += s*.5
                el['from' if s == -1 else 'to'][0] += s
            else:
                shift = relief_shift[tag] if tag in relief_shift else offset.get(suffix.get(tag, ''), 0)
                for key in ('origin', 'from', 'to'):
                    el[key][0] += s * shift
    return model


def frame_models(model, pivot, where, root, texture, once, first_person_texture=None):
    p = Project(model)
    # Java FIXED centers the item. Item-space +Y up, native ModelPart local +Y down.
    p.shift = [8-a for a in pivot]
    clip = p.animation('footfall' if once else 'idle')
    tracks = p.tracks(clip)
    kind = where.split('/', 1)[0]
    samples = 1 if kind in SINGLE_SAMPLE else SAMPLES_PER_TICK
    fps = FPS * samples
    frames = int(round(fps * clip['length']))
    assert frames == (36 if once else 96) * samples
    for i in range(frames+int(once)):
        t = i / fps
        boxes = p.elements(tracks, t)
        assert len(boxes) == len(p.cubes)
        ready = []
        for src, box in zip(p.cubes, boxes):
            delta = [b-a for a,b in zip(box['from'], box['to'])]
            if sum(v > .001 for v in delta) < 2:
                continue  # hidden at this phase; avoid zero-area quads in the item buffer
            if not all(-16 <= val <= 32 for vec in (box['from'],box['to']) for val in vec):
                raise ValueError((where,i,src['name'],box))
            name = src['name']
            if kind == 'ember' and any(k in name for k in ('blade', 'streak', 'chip', 'plume', 'particle', 'relief')):
                box['light_emission'] = 9 if 'relief' in name else 12
            ready.append({'name':name, **box})
        key = f'elemental/{where}/f{i}'
        if ready:
            write_json(root / f'items/{key}.json', {'model':{'type':'minecraft:model','model':NS+':'+key}})
        else:
            write_json(root / f'items/{key}.json', {'model':{'type':'minecraft:empty'}})
        write_json(root / f'models/{key}.json', {'ambientocclusion':False,'gui_light':'front','textures':{'0':texture, 'particle':'#0'},'elements':ready})
        if first_person_texture:
            variant = f'elemental/ember/first_person/{where.split("/", 1)[1]}/f{i}'
            item = {'type':'minecraft:model','model':f'{NS}:{variant}'} if ready else {'type':'minecraft:empty'}
            write_json(root / f'items/{variant}.json', {'model':item})
            write_json(root / f'models/{variant}.json', {'parent':f'{NS}:{key}', 'textures':{'0':first_person_texture}})


def bake(models, root):
    # Only the camera's Ember arms use the wider cutout pattern. Their child
    # models inherit the world poses, relief, timing and UVs without rebaking.
    emit(root / 'textures/item/elemental/ember_first_person.png', (models / 'ember_first_person.png').read_bytes())
    for kind in KINDS:
        base = json.loads((models / f'{kind}.bbmodel').read_bytes())
        project = Project(base)
        if kind == 'water':
            # an animated strip: the picture and its .mcmeta
            assert len(project.pngs) == 2 and any(k.endswith('.mcmeta') for k in project.pngs)
            for key, data in project.pngs.items():
                emit(root / ('textures/item/elemental/water.png' + ('.mcmeta' if key.endswith('.mcmeta') else '')), data)
            wide_base = json.loads((models / 'water_wide.bbmodel').read_bytes())
        else:
            assert len(project.pngs) == 1
            emit(root / f'textures/item/elemental/{kind}.png', next(iter(project.pngs.values())))
        texture = f'{NS}:item/elemental/{kind}'
        for name,pivot in PIVOTS.items():
            is_arm = name.endswith('_arm')
            first_person = f'{NS}:item/elemental/ember_first_person' if is_arm and kind == 'ember' else None
            for wide in ((False,True) if is_arm else (False,)):
                # Water brings its own wide arms (the author's fit); the others are widened here.
                src, widen = (wide_base, False) if kind == 'water' and wide else (base, wide)
                frame_models(limb_project(src,name,widen),pivot,f'{kind}/{name}'+('_wide' if wide else ''),root,texture,False,first_person)
        step = json.loads((models / f'step_{kind}.bbmodel').read_bytes())
        p = Project(step)
        assert len(p.pngs)==1
        emit(root / f'textures/item/elemental/step_{kind}.png',next(iter(p.pngs.values())))
        frame_models(step,(0,0,0),f'{kind}/step',root,f'{NS}:item/elemental/step_{kind}',True)
    bake_mantis(json.loads((models / 'mantis.bbmodel').read_bytes()), root)


def bake_mantis(source, root):
    project = Project(source)
    png, = project.pngs.values()
    texture = f'{NS}:item/elemental/mantis'
    emit(root / 'textures/item/elemental/mantis.png', png)
    # The approved mannequin uses (x-8, y+6, z-8) over Alex's exported
    # (-nativeX, 24-nativeY, nativeZ) mesh. Thus the editorial group names
    # are opposite the native limbs. Keep Z (front = -Z), and make +Y up
    # relative to the native shoulder at mannequin Y=22, not the wrist.
    outward = {'right_arm': -1, 'left_arm': 1}
    for authored, native in [('right_arm', 'left_arm'), ('left_arm', 'right_arm')]:
        cubes = [cube for cube in project.cubes if [g['name'] for g in project.chain[cube['uuid']]] == [authored]]
        assert len(cubes) == 10 and not any('cigarette' in cube['name'] for cube in cubes)
        sign = outward[native]
        for wide in (False, True):
            side = native + ('_wide' if wide else '')
            # Wide adds one pixel on the OUTER sleeve edge, not on the torso side.
            x_offset = 16 - 5 * sign + (sign if wide else 0)

            def point(v):
                return [round(x_offset - v[0], 6), round(v[1] - 8, 6), v[2]]

            boxes = []
            for cube in cubes:
                a, b = point(cube['from']), point(cube['to'])
                box = {'name': cube['name'], 'from': [b[0], a[1], a[2]], 'to': [a[0], b[1], b[2]]}
                rx, ry, rz = cube.get('rotation', (0, 0, 0))
                if rx or ry or rz:
                    box['rotation'] = {'origin': point(cube['origin']), 'x': rx, 'y': -ry, 'z': -rz}
                faces = box['faces'] = {}
                for face, data in cube['faces'].items():
                    assert data['texture'] == 0 and not data.get('rotation')
                    u, v, U, V = data['uv']
                    su, sv = project.uv['0']
                    # X reflection swaps east/west and flips U on every face; retain V.
                    faces[{'east': 'west', 'west': 'east'}.get(face, face)] = {
                        'uv': [U * su, v * sv, u * su, V * sv], 'texture': '#0'}
                boxes.append(box)
            key = f'elemental/mantis/{side}/f0'
            write_json(root / f'items/{key}.json', {'model': {'type': 'minecraft:model', 'model': f'{NS}:{key}'}})
            write_json(root / f'models/{key}.json', {'ambientocclusion': False, 'gui_light': 'front',
                       'textures': {'0': texture, 'particle': '#0'}, 'elements': boxes})


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('source', type=Path)
    cli.add_argument('resources', type=Path)
    args = cli.parse_args()
    bake(args.source, args.resources / 'assets' / NS)
