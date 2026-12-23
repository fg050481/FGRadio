# FGRadio — web

A web version of the FGRadio Android app: same look & feel, same radio-browser
catalogue. Plain static files (HTML + CSS + vanilla JS) — no build step.

## Run locally
    cd docs && python3 -m http.server 8099
    # open http://localhost:8099

## Publish on Cloudflare Pages (free, auto-deploys on every push)
1. dash.cloudflare.com → **Workers & Pages** → **Create** → **Pages** → **Connect to Git**.
2. Authorize Cloudflare's GitHub app and pick **fg050481/FGRadio**.
3. Build settings:
   - Production branch: **web**
   - Framework preset: **None**
   - Build command: **(leave empty)**
   - Build output directory: **docs**
4. **Save and Deploy** → live at **https://<name>.pages.dev**
Every `git push` to the `web` branch redeploys automatically.

(GitHub Pages also works: Settings → Pages → branch `web`, folder `/docs`.)

## Notes / web limits (browser rules, not hosting)
- Stations/search from radio-browser.info (CORS-enabled); playback via HTML5 <audio>.
- http-only streams are blocked on the https page; the app prefers each station's
  https URL and flags http-only ones.
- The equalizer bars are decorative on live streams (a real spectrum needs CORS
  the streams don't grant); real FFT is only feasible for local MP3s.
- Favourites, saved URLs, volume and theme are stored per device (localStorage).
