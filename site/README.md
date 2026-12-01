# U-Mote website

`index.html` is the whole site: one static page with inline CSS, no JavaScript, no build dependencies.

## Vercel project

- Project: `u-mote` (`prj_HSsgyxLpANSTIVMdNBJwTmmE4Io0`), team `Linacre's projects`
- Production URL: **https://u-mote.vercel.app**
- Root Directory: `site`
- Framework preset: `vite` only so Vercel accepts a static deployment with custom settings
- Build Command: `mkdir -p dist && cp index.html dist/index.html`
- Output Directory: `dist`
- Install Command: empty

The page deliberately has no local binary assets. The mark, screenshots and social preview are loaded from `raw.githubusercontent.com/DLinacre/u-mote/main/...`, so a single text file is enough to deploy and every image is versioned with the source.

## Updating

1. Edit `index.html` and preview it in a browser.
2. Commit and merge to `main`.
3. Deploy from Vercel (or reconnect the project to the GitHub repo in Project Settings → Git so pushes deploy automatically — the API token used to create the project could not grant that link).
4. The four screenshots live in `../docs/screenshots/`; the social preview is `../assets/brand/github-social-preview.png`.
