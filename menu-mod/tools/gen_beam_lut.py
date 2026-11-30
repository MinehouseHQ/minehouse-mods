"""Colour table of the End-opening beam under a shader pack (riftclient/LimboBeams, BEAM_LUT).

Some packs' emissive program (MakeUp's gbuffers_spidereyes) take the texture's colour and drop the
vertex colour, so under a pack the beam's colour and alpha are looked up here by UV instead:
u = alpha (256 steps), v = tube (3 bands of 16 rows) and how far it is whitened (0..1 in the band).
Colours as LimboBeams.COLOUR. Run: python3 tools/gen_beam_lut.py
"""
from PIL import Image

COLOUR = [(0.62, 0.38, 1.0), (0.55, 0.93, 1.0), (0.9, 0.98, 1.0)]
W, BAND = 256, 16
img = Image.new("RGBA", (W, BAND * len(COLOUR)))
for layer, col in enumerate(COLOUR):
    for row in range(BAND):
        white = row / (BAND - 1)
        rgb = tuple(round(255 * (c + (1 - c) * white)) for c in col)
        for x in range(W):
            img.putpixel((x, layer * BAND + row), rgb + (round(255 * x / (W - 1)),))
img.save("src/main/resources/assets/minehouse-rift/textures/fx/beam_lut.png")
