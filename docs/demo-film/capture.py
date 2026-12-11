import sys, asyncio, os
from playwright.async_api import async_playwright

async def main():
    mode = sys.argv[1]
    out = sys.argv[2]
    os.makedirs(out, exist_ok=True)
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--force-color-profile=srgb", "--disable-gpu"])
        pg = await b.new_page(viewport={"width": 1920, "height": 1080}, device_scale_factor=1)
        await pg.goto("file://" + os.path.abspath(os.environ.get("FILM", "film.html")))
        await pg.wait_for_timeout(500)
        if mode == "stills":
            for t in [float(x) for x in sys.argv[3].split(",")]:
                await pg.evaluate(f"render({t})")
                await pg.screenshot(path=f"{out}/t{t:05.2f}.jpg", type="jpeg", quality=92)
        else:
            start, end, fps = float(sys.argv[3]), float(sys.argv[4]), 30
            n0, n1 = round(start * fps), round(end * fps)
            for i in range(n0, n1):
                await pg.evaluate(f"render({i / fps})")
                await pg.screenshot(path=f"{out}/f{i:05d}.jpg", type="jpeg", quality=92)
        await b.close()

asyncio.run(main())
