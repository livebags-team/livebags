# LiveBags for Doppler: motion design film

A 38 second film of LiveBags for Doppler, made the same way as the original LiveBags film in `docs/demo-film` (which is left untouched).

- `doppler-film.html`: the film. `render(t)` draws any moment; every scene is the live app's Doppler-style UI.
- `logos.js`: the real token logos (UNDEEDOG, XMAS, ZOUUUUUMM, N3310, ANTDOGROBOT), cropped from their IPFS images.
- `audio_doppler.py` + `master.py`: the score and sound design (124 BPM, same palette as the LiveBags film), mastered to about -14 LUFS.
- `capture.mjs`: steps the clock and saves frames with headless Chromium.

Build:
```
node capture.mjs doppler-film.html frames frames 0 38.2 0 1
python3 audio_doppler.py && python3 master.py 14.4
ffmpeg -framerate 30 -i frames/f%05d.jpg -i mix.wav -c:v libx264 -crf 18 -pix_fmt yuv420p -c:a aac -b:a 256k -shortest doppler-film.mp4
```

Numbers are real Base readings from Dec 23, 2026 00:19 UTC: UNDEEDOG $0.0₄1012 in its Doppler pool (WETH $1,538.09); XMAS $100.2K market cap, 2.0% along a curve that ends near $5.02M. The price climb after the buy and the two launch-watch trades are illustrations.

Fonts: JetBrains Mono (SIL Open Font License), from github.com/JetBrains/JetBrainsMono.
