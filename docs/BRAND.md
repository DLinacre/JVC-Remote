# U-Mote brand kit

Everything here is original artwork for this repository. The palette matches `app/src/main/res/values/colors.xml`; the icon geometry follows the shipped launcher (white remote, blue power key, dark surround).

## Files

| Use | File | Notes |
| --- | --- | --- |
| App / store icon | `assets/brand/u-mote-icon-1024.png` | 1024 × 1024, dark rounded square |
| Icon (small) | `assets/brand/u-mote-icon-512.png`, `u-mote-icon-192.png` | Same artwork, exact pixel sizes |
| Icon source | `assets/brand/u-mote-mark.svg` | 512 × 512 vector, editable |
| Horizontal logo | `assets/brand/u-mote-logo.svg` / `.png` | 1200 × 320 wordmark, tagline and sub-line |
| GitHub README banner | `assets/brand/github-banner.svg` / `.png` | 1280 × 480 |
| GitHub social preview | `assets/brand/github-social-preview.png` | 1280 × 640; upload in **Settings → General → Social preview** |
| UI previews | `docs/screenshots/*.svg` / `.png` | 390 × 844 layouts rendered at 780 px wide |

The shipped 2.2.1 launcher (`app/src/main/res/drawable/ic_launcher.xml`) keeps its existing blue-square geometry so the published APK, its SHA-256 and the source stay in lockstep. The dark mark above is the master artwork for the next version bump; replacing the launcher resource without rebuilding the signed APK would make source and release diverge.

The SVGs use `font-family="DejaVu Sans, Arial, sans-serif"` so they render consistently in CI and on machines without the app's UI font. The PNGs are rasterised from the SVGs; edit the SVG and re-render rather than editing a PNG.

## Palette

| Token | Hex | Use |
| --- | --- | --- |
| Background | `#10141B` | App background, banner base |
| Card | `#1A2029` | Panels, screenshot cards |
| Card light | `#242C38` | Raised controls, D-pad |
| Button | `#2B3442` | Secondary buttons |
| Accent | `#2F81F7` | Links, primary actions, IR |
| Accent dark | `#1F6FEB` | Pressed accent |
| Text | `#F2F4F8` | Primary text |
| Muted | `#9AA6B5` | Secondary text |
| Success | `#35D07F` | Ready / paired |
| Warning | `#FF5A4E` | Errors and destructive actions |
| Gold | `#F5C518` | Caution / evidence notes |

## Voice

Short, factual, and evidence-first: **One remote. Every TV.** Do not add a compatibility claim, a TV model, or a "tested" label that is not recorded in `docs/COMPATIBILITY.md`. Previews are layouts, not device captures.

## Using the artwork

- **README:** the banner links to `https://u-mote.vercel.app`; the four screenshots sit under *Screenshots*.
- **GitHub repository:** set the social preview manually to `assets/brand/github-social-preview.png` (GitHub has no API for that field).
- **Website:** `site/index.html` uses the mark, screenshots and social-preview image from the `main` branch, so a standalone Vercel deployment needs no binary files.
- **Do not** stretch, recolour or add a glow to the mark, and do not place the white remote on a light background without the dark rounded square behind it.
