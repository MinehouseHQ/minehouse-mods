import hashlib
import json
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent


class ElementalResources(unittest.TestCase):
    def test_fire_and_ice_have_raised_front_back_and_outer_details(self):
        from bake_elemental import PIVOTS, limb_project

        for kind in ('ember', 'rime'):
            with self.subTest(kind=kind):
                source = json.loads((HERE.parent / f'models/elemental/{kind}.bbmodel').read_bytes())
                self.check_relief(source, PIVOTS, limb_project)

    def check_relief(self, source, pivots, limb_project):
        for part in pivots:
            for wide in ((False, True) if part.endswith('_arm') else (False,)):
                with self.subTest(part=part, wide=wide):
                    boxes = {e['name'].removeprefix(part + '_'): e for e in limb_project(source, part, wide)['elements']}
                    shell = boxes['surface']
                    self.assertTrue({'relief_front', 'relief_back', 'relief_outer'} <= boxes.keys())
                    front = boxes['relief_front']
                    back = boxes['relief_back']
                    flank = boxes['relief_outer']
                    self.assertLess(front['from'][2], shell['from'][2] - .45)
                    self.assertGreater(front['to'][2], shell['from'][2])
                    self.assertGreater(back['to'][2], shell['to'][2] + .3)
                    self.assertLess(back['from'][2], shell['to'][2])
                    right = part.startswith('right_')
                    lo, hi = shell['from'][0], shell['to'][0]
                    self.assertGreaterEqual(front['from'][0], lo)
                    self.assertLessEqual(front['to'][0], hi)
                    self.assertGreaterEqual(back['from'][0], lo)
                    self.assertLessEqual(back['to'][0], hi)
                    if right:
                        self.assertLess(flank['from'][0], lo - .35)
                        self.assertGreater(flank['to'][0], lo)
                        self.assertLess(flank['to'][0], hi)
                    else:
                        self.assertGreater(flank['to'][0], hi + .35)
                        self.assertLess(flank['from'][0], hi)
                        self.assertGreater(flank['from'][0], lo)
                    for relief in (front, back, flank):
                        self.assertGreater(relief['from'][1], shell['from'][1])
                        self.assertLess(relief['to'][1], shell['to'][1])

    def test_bake_contains_frames_anchored_to_native_limbs(self):
        from bake_elemental import bake
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'assets/minehouse-menu'
            bake(HERE.parent / 'models/elemental', root)
            for k in ('ember', 'rime', 'end', 'water'):
                for part in ('right_arm', 'left_arm', 'right_leg', 'left_leg', 'right_arm_wide', 'left_arm_wide'):
                    for i in (0, 1, 47, 95):
                        key = f'elemental/{k}/{part}/f{i}'
                        item = json.loads((root / 'items' / (key + '.json')).read_bytes())
                        model = json.loads((root / 'models' / (key + '.json')).read_bytes())
                        self.assertEqual(item['model']['model'], 'minehouse-menu:' + key)
                        self.assertEqual(item['model']['type'], 'minecraft:model')
                        shell = next(el for el in model['elements'] if el.get('name') == part.removesuffix('_wide') + '_surface')
                        self.assertLess(shell['from'][1], 0)
                        self.assertAlmostEqual(shell['from'][2], 5.72, places=3)
                        self.assertAlmostEqual(shell['to'][0]-shell['from'][0], (4.56 if part.endswith('_wide') else 3.56) if 'arm' in part else 4.248, places=3)
                # Fire and Ice keep their extended boot cuffs. End uses the original night model.
                if k in ('end', 'water'):
                    continue
                for part in ('right_leg', 'left_leg'):
                    for i in range(288):
                        with self.subTest(theme=k, leg=part, frame=i):
                            model = json.loads((root / f'models/elemental/{k}/{part}/f{i}.json').read_bytes())
                            boxes = {el['name']: el for el in model['elements']}
                            sole = boxes[part + '_sole']
                            self.assertLessEqual(sole['from'][1], -4.26)  # clear the vanilla 0.25 px pant cuff
                            self.assertEqual(set(sole['faces']), {'down'})
                            self.assertFalse('rotation' in sole)
                            self.assertLess(sole['from'][0], sole['to'][0])
                            self.assertLess(sole['from'][2], sole['to'][2])
                            self.assertIn(part + '_toe_edge', boxes)
                            edge = boxes[part + '_toe_edge']
                            shell = boxes[part + '_surface']
                            self.assertLessEqual(edge['from'][1], -4.26)
                            # The hem breathes by a few thousandths of a pixel; the sole stays rigid.
                            self.assertAlmostEqual(sole['from'][1], edge['from'][1], delta=.03,
                                                   msg='sole must reach the boot edge past the skin layer')
                            self.assertGreaterEqual(edge['to'][1], shell['from'][1])
                            self.assertEqual(set(edge['faces']), set(shell['faces']))
                            for axis in (0, 2):
                                self.assertEqual(edge['from'][axis], shell['from'][axis])
                                self.assertEqual(edge['to'][axis], shell['to'][axis])
                self.assertTrue((root / f'textures/item/elemental/{k}.png').read_bytes().startswith(b'\x89PNG\r\n\x1a\n'))
                for i in (0, 12, 108):
                    key = f'elemental/{k}/step/f{i}'
                    self.assertTrue((root / 'items' / (key + '.json')).is_file())
            p=root/'models/elemental/end/right_arm/f0.json'
            q=root/'models/elemental/end/right_arm/f26.json'
            self.assertNotEqual(p.read_bytes(),q.read_bytes())

    def test_end_rift_uses_the_night_release_art_on_all_limbs_and_footfalls(self):
        from bake_elemental import bake

        # The original atlases from the published client 1.65.1.
        classic = '2b45819a0627db3cc3893dd639732b9fedca3c34aed01a0d898a958a5b512aa3'
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / 'assets/minehouse-menu'
            bake(HERE.parent / 'models/elemental', root)
            for part in ('right_arm', 'left_arm', 'right_arm_wide', 'left_arm_wide', 'right_leg', 'left_leg'):
                for frame in range(96):
                    with self.subTest(part=part, frame=frame):
                        model = json.loads((root / f'models/elemental/end/{part}/f{frame}.json').read_bytes())
                        faces = [face for box in model['elements'] for face in box['faces'].values()]
                        self.assertTrue(faces)
                        hashes = set()
                        for ref in {face['texture'] for face in faces}:
                            namespace, path = model['textures'][ref.removeprefix('#')].split(':', 1)
                            png = root.parent / namespace / f'textures/{path}.png'
                            hashes.add(hashlib.sha256(png.read_bytes()).hexdigest())
                        self.assertEqual(hashes, {classic})
                        if part.endswith('_leg'):
                            boxes = {box['name']: box for box in model['elements']}
                            self.assertNotIn(part + '_toe_edge', boxes)
                            sole = boxes[part + '_sole']
                            self.assertAlmostEqual(sole['from'][1], -4.035, places=3)
                            self.assertEqual(set(sole['faces']), {'down'})
                            self.assertNotIn('rotation', sole)
            # The original footfall uses its own atlas, separate from the boot texture.
            step_sha = '6fc1aa291912deb5f2afef9309dd84682781ac9ea564880e57e535e0b295665c'
            for frame in range(37):
                with self.subTest(footfall=frame):
                    model = json.loads((root / f'models/elemental/end/step/f{frame}.json').read_bytes())
                    self.assertEqual(model['textures']['0'], 'minehouse-menu:item/elemental/step_end')
                    item = json.loads((root / f'items/elemental/end/step/f{frame}.json').read_bytes())['model']
                    if model['elements']:
                        self.assertEqual(item, {'type': 'minecraft:model', 'model': f'minehouse-menu:elemental/end/step/f{frame}'})
                    else:
                        self.assertEqual(item, {'type': 'minecraft:empty'})
            step_png = root / 'textures/item/elemental/step_end.png'
            self.assertEqual(hashlib.sha256(step_png.read_bytes()).hexdigest(), step_sha)


if __name__ == '__main__':
    unittest.main()
