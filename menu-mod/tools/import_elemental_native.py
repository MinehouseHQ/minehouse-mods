#!/usr/bin/env python3
"""Import the corrected elementshot export into menu-mod, or bake that local input."""
import argparse
import json
from pathlib import Path

NS = "minehouse-menu"
SOURCE = Path(__file__).resolve().parents[1] / "models/elemental-native"
FRAMES = 8
TREADS = 12


def inventory():
    for kind, prefix, tread in (("magma", "edge", "tread"), ("wind", "windedge", "windtread")):
        for part, short, widths in (("right_arm", "ra", (3, 4)), ("left_arm", "la", (3, 4)),
                                    ("right_leg", "rl", (4,)), ("left_leg", "ll", (4,))):
            for width in widths:
                variant = part + ("_wide" if width == 4 and short.endswith("a") else "")
                for frame in range(FRAMES):
                    yield f"{prefix}_{width}_{short}_{frame}", f"{kind}/{variant}/f{frame}"
        if kind == "wind":
            for width, variant in ((3, "body"), (4, "body_wide")):
                for frame in range(FRAMES):
                    yield f"relief_1_{width}_body_{frame}", f"wind/{variant}/f{frame}"
        for frame in range(TREADS):
            yield f"{tread}_{frame}", f"{kind}/step/f{frame}"


def validate(model, key):
    if not model.get("elements") or model.get("parent") or model.get("display"):
        raise ValueError(f"{key}: expected a nonempty, self-contained identity-FIXED model")
    # Check toward the OTHER leg, not just any east/west face inside the boot.
    # The fitting shell extends >2.25 px from the pivot, beyond the default pants.
    if "/right_leg/" in key:
        valid_inner = any("east" in e["faces"] and e["to"][0] > 10.25 for e in model["elements"])
    elif "/left_leg/" in key:
        valid_inner = any("west" in e["faces"] and e["from"][0] < 5.75 for e in model["elements"])
    else:
        return
    if not valid_inner:
        raise ValueError(f"{key}: no outward-facing panel on the inner side of the leg; use the corrected export")


def import_export(export, source):
    models = {}
    textures = {}
    for stem, key in inventory():
        model = json.loads((export / f"models/item/{stem}.json").read_bytes())
        validate(model, key)
        if "/right_leg/" in key or "/left_leg/" in key:
            slim = stem.replace("_4_", "_3_", 1)
            if model != json.loads((export / f"models/item/{slim}.json").read_bytes()):
                raise ValueError(f"{stem}: slim and wide exports must share leg art")
        for value in model["textures"].values():
            if value.startswith("#"):
                continue
            atlas = value.removeprefix("elementshot:item/")
            if atlas == value or not atlas.replace("_", "").isalnum():
                raise ValueError(f"{stem}: unexpected atlas {value}")
            if atlas not in textures:
                png = (export / f"textures/item/{atlas}.png").read_bytes()
                if not png.startswith(b"\x89PNG\r\n\x1a\n"):
                    raise ValueError(f"{atlas}: expected a PNG")
                textures[atlas] = png
        models[stem] = model
    # Validate all input before replacing the vendored snapshot. No demo skins are copied.
    source.mkdir(parents=True, exist_ok=True)
    # One model per line makes the imported poses diffable without 100+ loose input files.
    rows = [f"  {json.dumps(stem)}: {json.dumps(model, separators=(',', ':'))}" for stem, model in models.items()]
    (source / "poses.json").write_text("{\n" + ",\n".join(rows) + "\n}\n", encoding="utf-8")
    for atlas, data in textures.items():
        (source / f"{atlas}.png").write_bytes(data)


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, separators=(",", ":")) + "\n", encoding="utf-8")


def bake(source, resources):
    root = resources / "assets" / NS
    models = json.loads((source / "poses.json").read_bytes())
    referenced = set()
    for stem, variant in inventory():
        key = f"elemental/{variant}"
        model = models[stem]
        validate(model, key)
        for alias, texture in model["textures"].items():
            if texture.startswith("#"):
                continue
            atlas = texture.removeprefix("elementshot:item/")
            referenced.add(atlas)
            model["textures"][alias] = f"{NS}:item/elemental/native/{atlas}"
        write_json(root / f"models/{key}.json", model)
        write_json(root / f"items/{key}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:{key}"}})
    for atlas in sorted(referenced):
        png = root / f"textures/item/elemental/native/{atlas}.png"
        png.parent.mkdir(parents=True, exist_ok=True)
        png.write_bytes((source / f"{atlas}.png").read_bytes())


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("action", choices=("import", "bake"))
    cli.add_argument("path", type=Path, help="elementshot directory for import, generated resources directory for bake")
    args = cli.parse_args()
    if args.action == "import":
        import_export(args.path, SOURCE)
    else:
        bake(SOURCE, args.path)
