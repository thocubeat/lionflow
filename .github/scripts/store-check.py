#!/usr/bin/env python3
"""Checks that every picture has a size the App Store takes for its folder, and saves it without transparency.
The sizes are Apple's (App Store Connect Help, "Screenshot specifications")."""
import pathlib, sys
from PIL import Image

SIZES = {
    "1-iPhone-medium": {(1206, 2622), (1179, 2556)},
    "2-iPhone-large": {(1320, 2868), (1290, 2796), (1260, 2736)},
    "3-iPhone-Duo": {(1398, 2034), (2007, 2853)},
    "4-iPad-13": {(2064, 2752), (2048, 2732)},
    "5-Apple-Watch": {(416, 496)},
}
for folder, sizes in SIZES.items():
    pictures = sorted((pathlib.Path(sys.argv[1]) / folder).glob("*.png"))
    if not pictures:
        print(f"{folder}: NO PICTURES")
    for p in pictures:
        with Image.open(p) as opened:
            image = opened.convert("RGB")
        image.save(p, optimize=True)
        print(f"{folder}/{p.name}: {image.width} x {image.height}" + ("" if image.size in sizes else "  WRONG SIZE"))
