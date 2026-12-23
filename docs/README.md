# FGRadio — web

A web version of the FGRadio Android app: same look and feel, same radio-browser
catalogue. Pure static files (no build step).

## Run locally
    cd docs && python3 -m http.server 8099
    # open http://localhost:8099

## Publish (GitHub Pages)
Repo → Settings → Pages → Build and deployment:
- Source: **Deploy from a branch**
- Branch: **web**  /  folder: **/docs** → Save

Live URL: https://fg050481.github.io/FGRadio/

## Notes / web limits
- Stations and search come from radio-browser.info (CORS-enabled).
- Browsers block **http** streams on the https page (mixed content); the app
  prefers each station's https URL and flags http-only ones.
- The equalizer bars are decorative on streams (a real spectrum needs CORS the
  streams don't grant); real FFT is only feasible for local MP3s.
- Favourites, saved URLs, volume and theme are kept in the browser (localStorage).
  Picked MP3s last for the session only.
