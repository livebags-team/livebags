# LiveBags demo film (42 s, 1920×1080, 30 fps)

Built from the motion-library principles: Bagsy is the constant, one idea per beat, a quiet bed,
and sound synced only to the hero actions (coin, haptics, the zip, the final latch).

Render:

```sh
python3 capture.py frames frames 0 42          # Playwright + Chrome, steps the page clock, JPEG frames
python3 audio.py && python3 master.py 12.5     # layered SFX + 100 BPM bed -> mix.wav (≈ -19 LUFS, TP ≤ -1.7)
ffmpeg -framerate 30 -i frames/f%05d.jpg -c:v libx264 -crf 18 -pix_fmt yuv420p video.mp4
ffmpeg -i video.mp4 -i mix.wav -map 0:v -map 1:a -c:v copy -c:a aac -b:a 256k "LiveBags demo.mp4"
```

Beats (s): hook 0–2.4 · lock screen 2.4–6 · live card 6–12 · haptics 12–16.8 · milestone 16.8–21.6 ·
"Zip the bag" 21.6–30.6 (taps at 24.05 and 26.4, latch 27.25) · desk 30.6–34.2 · Seeker 34.2–37.8 · end card 37.8–42.
