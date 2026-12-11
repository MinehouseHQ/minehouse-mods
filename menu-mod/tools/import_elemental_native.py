#!/usr/bin/env python3
"""Import the corrected elementshot export into menu-mod, or bake that local input."""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import native_frames as nf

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
    tex_dir = root / "textures/item/elemental/native"
    tex_dir.mkdir(parents=True, exist_ok=True)
    # Treads (footprints) keep their own 12 imported frames.
    referenced = set()
    for stem, variant in inventory():
        key = f"elemental/{variant}"
        model = models[stem]
        validate(model, key)
        if variant.split("/")[0] in ("magma", "wind") and (
                "/step/" in variant or variant.endswith(tuple(f"/f{i}" for i in range(FRAMES)))):
            continue
        for alias, texture in model["textures"].items():
            if texture.startswith("#"):
                continue
            atlas = texture.removeprefix("elementshot:item/")
            referenced.add(atlas)
            model["textures"][alias] = f"{NS}:item/elemental/native/{atlas}"
        emit_model(root, key, model)
    for atlas in sorted(referenced):
        (tex_dir / f"{atlas}.png").write_bytes((source / f"{atlas}.png").read_bytes())
    bake_loops(source, models, root, tex_dir)


def emit_model(root, key, model):
    write_json(root / f"models/{key}.json", model)
    write_json(root / f"items/{key}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:{key}"}})


def bake_treads(root, tex_dir):
    """Footprints: a cooling scorch for Magma, a rising gust vortex for Wind (generated, not imported)."""
    (tex_dir / "gust.png").write_bytes(nf.write_png(8, 8, nf.gust_texture()))
    for f in range(nf.TREAD_FRAMES):
        px = nf.magma_print(f)
        (tex_dir / f"magma_print_{f}.png").write_bytes(nf.write_png(16, 16, px))
        (tex_dir / f"magma_print_hot_{f}.png").write_bytes(nf.write_png(16, 16, nf.glow_of(px)))
        model = nf.magma_step(f)
        model["textures"] = {"print": f"{NS}:item/elemental/native/magma_print_{f}",
                             "hot": f"{NS}:item/elemental/native/magma_print_hot_{f}",
                             "spark": f"{NS}:item/elemental/native/spark", "particle": "#print"}
        emit_model(root, f"elemental/magma/step/f{f}", model)
        model = nf.wind_step(f)
        model["textures"] = {"gust": f"{NS}:item/elemental/native/gust", "particle": "#gust"}
        emit_model(root, f"elemental/wind/step/f{f}", model)


def bake_loops(source, models, root, tex_dir):
    """Smooth loops: Magma cross-fades its atlases and glows, Wind's wisps circle the limb."""
    keys = []
    for k in range(FRAMES):
        _, _, px = nf.read_png((source / f"edge_{k}.png").read_bytes())
        keys.append(px)
    atlases = nf.atlas_frames(keys)
    for f, px in enumerate(atlases):
        (tex_dir / f"magma_{f}.png").write_bytes(nf.write_png(128, 128, px))
        (tex_dir / f"magma_glow_{f}.png").write_bytes(nf.write_png(128, 128, nf.glow_of(px)))
    (tex_dir / "spark.png").write_bytes(nf.write_png(8, 8, nf.spark_texture()))
    parts = (("right_arm", "ra", 3), ("left_arm", "la", 3), ("right_arm_wide", "ra", 4), ("left_arm_wide", "la", 4),
             ("right_leg", "rl", 4), ("left_leg", "ll", 4))
    for part, short, width in parts:
        base = models[f"edge_{width}_{short}_0"]
        cleared = nf.clear_model(base, part)
        for f in range(nf.MAGMA_FRAMES):
            model = nf.with_glow(cleared, "glow")
            model["textures"] = {"edge": f"{NS}:item/elemental/native/magma_{f}",
                                 "glow": f"{NS}:item/elemental/native/magma_glow_{f}",
                                 "spark": f"{NS}:item/elemental/native/spark", "particle": "#edge"}
            model["elements"] += nf.sparks(part, f)
            emit_model(root, f"elemental/magma/{part}/f{f}", model)
    (tex_dir / "wind_edges.png").write_bytes((source / "wind_edges.png").read_bytes())
    (tex_dir / "relief.png").write_bytes((source / "relief.png").read_bytes())
    bake_treads(root, tex_dir)
    wind_parts = parts + (("body", "body", 3), ("body_wide", "body", 4))
    for part, short, width in wind_parts:
        stem = f"relief_1_{width}_body_0" if short == "body" else f"windedge_{width}_{short}_0"
        base = models[stem]
        for f in range(nf.WIND_FRAMES):
            model = {k: v for k, v in base.items() if k != "elements"}
            model["textures"] = {a: (f"{NS}:item/elemental/native/{v.removeprefix('elementshot:item/')}"
                                     if not v.startswith("#") else v) for a, v in base["textures"].items()}
            model["elements"] = nf.orbit(base, part, f)
            emit_model(root, f"elemental/wind/{part}/f{f}", model)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("action", choices=("import", "bake"))
    cli.add_argument("path", type=Path, help="elementshot directory for import, generated resources directory for bake")
    args = cli.parse_args()
    if args.action == "import":
        import_export(args.path, SOURCE)
    else:
        bake(SOURCE, args.path)
