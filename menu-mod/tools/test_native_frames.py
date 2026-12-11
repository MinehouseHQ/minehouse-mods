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
            for part in parts:
                for f in range(nf.FRAMES):
                    self.assertTrue(self.model(kind, part, f)["elements"], (kind, part, f))
                self.assertFalse((self.root / f"models/elemental/{kind}/{part}/f{nf.FRAMES}.json").exists())

    def test_loops_close_seamlessly(self):
        a, b = nf.atlas_frames([[[(255, 0, 0, 255)]], [[(0, 0, 255, 255)]]]), None
        self.assertEqual(a[0], [[(255, 0, 0, 255)]])
        self.assertEqual(len(a), nf.FRAMES)
        # the last frame sits one step before the first, not on a stale copy of key 1
        self.assertNotEqual(a[-1], a[0])

    def test_alpha_stays_cutout(self):
        for f in range(0, nf.FRAMES, 5):
            _, _, px = nf.read_png((self.root / f"textures/item/elemental/native/magma_{f}.png").read_bytes())
            self.assertEqual({p[3] for row in px for p in row} - {0, 255}, set())

    def test_magma_legs_wrap_all_four_sides(self):
        for part in ("right_leg", "left_leg"):
            faces = {n for el in self.model("magma", part, 0)["elements"] for n in el["faces"]}
            self.assertTrue({"north", "south", "east", "west"} <= faces, part)

    def test_wind_wisps_circle_every_side_and_clear_the_jacket(self):
        for part in ("right_leg", "right_arm", "body"):
            cx, hw, hd = nf.LIMBS[part]
            seen = set()
            for f in range(0, nf.FRAMES, 4):
                for el in self.model("wind", part, f)["elements"]:
                    x = (el["from"][0] + el["to"][0]) / 2 - cx
                    z = (el["from"][2] + el["to"][2]) / 2 - 8
                    seen.add(("e" if x > hw else "w" if x < -hw else "") + ("s" if z > hd else "n" if z < -hd else ""))
                    self.assertTrue(abs(x) > hw + .25 - .01 or abs(z) > hd + .25 - .01, (part, f, x, z))
            self.assertTrue({"e", "w", "s", "n"} <= {s[-1] for s in seen if s} | {s[0] for s in seen if s}, (part, seen))


if __name__ == "__main__":
    unittest.main()
