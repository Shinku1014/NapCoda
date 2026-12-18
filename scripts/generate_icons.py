#!/usr/bin/env python3
"""Generate Android launcher icons from the repository's source artwork."""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "icon.jpeg"
RES = ROOT / "app" / "src" / "main" / "res"
DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}


def main() -> None:
    with Image.open(SOURCE) as source:
        artwork = source.convert("RGBA")
    for density, size in DENSITIES.items():
        resized = artwork.resize((size, size), Image.Resampling.LANCZOS)
        directory = RES / f"mipmap-{density}"
        directory.mkdir(parents=True, exist_ok=True)
        resized.save(directory / "ic_launcher.png", format="PNG")

        # Render a high-resolution antialiased circular alpha mask, then downsample.
        scale = 4
        large = artwork.resize((size * scale, size * scale), Image.Resampling.LANCZOS)
        mask = Image.new("L", (size * scale, size * scale), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size * scale - 1, size * scale - 1), fill=255)
        large.putalpha(mask)
        round_icon = large.resize((size, size), Image.Resampling.LANCZOS)
        round_icon.save(directory / "ic_launcher_round.png", format="PNG")


if __name__ == "__main__":
    main()
