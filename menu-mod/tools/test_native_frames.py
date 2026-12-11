import json
import tempfile
import unittest
from pathlib import Path

import native_frames as nf
import import_elemental_native as imp

SOURCE = Path(__file__).resolve().parents[1] / "models/elemental-native"


class NativeFramesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.out = Path(tempfile.mkdtemp())
        imp.bake(SOURCE, cls.out)
        cls.root = cls.out / "assets/minehouse-menu"

    def model(self, kind, part, frame):
        return json.loads((self.root / f"models/elemental/{kind}/{part}/f{frame}.json").read_text())

    def test_every_limb_has_the_full_loop(self):
        for kind, parts in (("magma", ("right_arm", "left_arm_wide", "right_leg", "left_leg")),
                            ("wind", ("right_arm_wide", "left_leg", "body", "body_wide"))):
            count = nf.MAGMA_FRAMES if kind == "magma" else nf.WIND_FRAMES
            for part in parts:
                for f in range(count):
                    self.assertTrue(self.model(kind, part, f)["elements"], (kind, part, f))
                self.assertFalse((self.root / f"models/elemental/{kind}/{part}/f{count}.json").exists())

    def test_loops_close_seamlessly(self):
        a = nf.atlas_frames([[[(255, 0, 0, 255)]], [[(0, 0, 255, 255)]]])
        self.assertEqual(a[0], [[(255, 0, 0, 255)]])
        self.assertEqual(len(nf.atlas_frames([[[(1, 1, 1, 255)]]] * 8)), nf.MAGMA_FRAMES)
        # the last frame sits one step before the first, not on a stale copy of key 1
        self.assertNotEqual(a[-1], a[0])

    def test_alpha_stays_cutout(self):
        for f in range(0, nf.MAGMA_FRAMES, 7):
            _, _, px = nf.read_png((self.root / f"textures/item/elemental/native/magma_{f}.png").read_bytes())
            self.assertEqual({p[3] for row in px for p in row} - {0, 255}, set())

    def test_magma_legs_wrap_all_four_sides(self):
        for part in ("right_leg", "left_leg"):
            faces = {n for el in self.model("magma", part, 0)["elements"] for n in el["faces"]}
            self.assertTrue({"north", "south", "east", "west"} <= faces, part)

    def test_magma_never_lies_in_a_plane_of_the_limb_or_its_second_layer(self):
        for part in ("right_arm", "left_arm", "right_arm_wide", "left_arm_wide", "right_leg", "left_leg"):
            cx, hw, hd = nf.LIMBS[part]
            bottom = -4.0 if part.endswith("leg") else -2.0
            planes = {0: [cx + s * (hw + o) for s in (-1, 1) for o in (0, .25)],
                      2: [8 + s * (hd + o) for s in (-1, 1) for o in (0, .25)],
                      1: [bottom, bottom - .25]}
            for el in self.model("magma", part, 0)["elements"]:
                if el.get("light_emission"):
                    continue  # glow copies sit .01 above their rock face by design
                for name in el["faces"]:
                    axis = {"east": 0, "west": 0, "up": 1, "down": 1, "north": 2, "south": 2}[name]
                    coord = el["to" if name in ("east", "up", "south") else "from"][axis]
                    for plane in planes[axis]:
                        self.assertGreater(abs(coord - plane), .035, (part, name, coord, plane))

    def test_footprints_have_every_frame_and_stay_cutout(self):
        for kind in ("magma", "wind"):
            for f in range(nf.TREAD_FRAMES):
                self.assertTrue(self.model(kind, "step", f)["elements"], (kind, f))
            self.assertFalse((self.root / f"models/elemental/{kind}/step/f{nf.TREAD_FRAMES}.json").exists())
        for f in range(0, nf.TREAD_FRAMES, 5):
            _, _, px = nf.read_png((self.root / f"textures/item/elemental/native/magma_print_{f}.png").read_bytes())
            self.assertEqual({p[3] for row in px for p in row} - {0, 255}, set())

    def test_wind_loop_closes_on_itself(self):
        # one step past the last baked frame equals the first: same boxes, the copies just swapped places
        def boxes(f):
            return sorted((tuple(el["from"]), tuple(el["to"])) for el in nf.orbit(json.loads((SOURCE / "poses.json").read_text())["windedge_4_rl_0"], "right_leg", f))
        a, b = boxes(0), boxes(nf.WIND_FRAMES)
        for p, q in zip(a, b):
            for u, v in zip(p[0] + p[1], q[0] + q[1]):
                self.assertAlmostEqual(u, v, delta=.02)

    def test_wind_wisps_circle_every_side_and_clear_the_jacket(self):
        for part in ("right_leg", "right_arm", "body"):
            cx, hw, hd = nf.LIMBS[part]
            seen = set()
            for f in range(0, nf.WIND_FRAMES, 4):
                for el in self.model("wind", part, f)["elements"]:
                    x = (el["from"][0] + el["to"][0]) / 2 - cx
                    z = (el["from"][2] + el["to"][2]) / 2 - 8
                    seen.add(("e" if x > hw else "w" if x < -hw else "") + ("s" if z > hd else "n" if z < -hd else ""))
                    self.assertTrue(abs(x) > hw + .25 - .01 or abs(z) > hd + .25 - .01, (part, f, x, z))
            self.assertTrue({"e", "w", "s", "n"} <= {s[-1] for s in seen if s} | {s[0] for s in seen if s}, (part, seen))


if __name__ == "__main__":
    unittest.main()
