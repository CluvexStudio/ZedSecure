import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import urllib.parse

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FLAGS = os.path.join(ROOT, "shared/src/commonMain/composeResources/files/flags")
OUT = os.path.join(ROOT, "shared/src/commonMain/composeResources/files/map/flaggrid.bin")
COLS = 24
ROWS = 15
SCALE = 8

PAGE = r"""<!doctype html><meta charset="utf-8"><pre id="out"></pre><script>
const FLAGS = %s, COLS = %d, ROWS = %d, S = %d;
const cv = document.createElement("canvas"); cv.width = COLS * S; cv.height = ROWS * S;
const ctx = cv.getContext("2d", { willReadFrequently: true });
const out = {};
const load = ([code, svg]) => new Promise(done => {
  const im = new Image();
  im.onload = () => {
    ctx.clearRect(0, 0, cv.width, cv.height);
    ctx.drawImage(im, 0, 0, cv.width, cv.height);
    const d = ctx.getImageData(0, 0, cv.width, cv.height).data, rgb = [];
    for (let j = 0; j < ROWS; j++) for (let i = 0; i < COLS; i++) {
      let r = 0, g = 0, b = 0, n = 0;
      for (let y = j * S + S / 4; y < j * S + S * 3 / 4; y++) for (let x = i * S + S / 4; x < i * S + S * 3 / 4; x++) {
        const k = (y * cv.width + x) * 4, a = d[k + 3] / 255;
        r += d[k] * a; g += d[k + 1] * a; b += d[k + 2] * a; n++;
      }
      rgb.push(Math.round(r / n), Math.round(g / n), Math.round(b / n));
    }
    out[code] = rgb; done();
  };
  im.onerror = () => done();
  const sized = /<svg[^>]*\swidth=/.test(svg) ? svg : svg.replace("<svg ", '<svg width="640" height="480" ');
  im.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(sized);
});
Promise.all(Object.entries(FLAGS).map(load)).then(() => { document.getElementById("out").textContent = JSON.stringify(out); });
</script>"""


def main():
    chrome = os.environ.get("CHROME") or shutil.which("google-chrome") or shutil.which("chromium")
    if not chrome:
        sys.exit("google-chrome or chromium is needed")
    flags = {}
    for name in sorted(os.listdir(FLAGS)):
        if name.endswith(".svg") and len(name) == 6:
            with open(os.path.join(FLAGS, name), encoding="utf-8") as f:
                flags[name[:2].upper()] = f.read()
    work = tempfile.mkdtemp()
    page = os.path.join(work, "grid.html")
    with open(page, "w", encoding="utf-8") as f:
        f.write(PAGE % (json.dumps(flags), COLS, ROWS, SCALE))
    dom = subprocess.run(
        [chrome, "--headless=new", "--disable-gpu", "--no-first-run", "--user-data-dir=" + os.path.join(work, "p"),
         "--virtual-time-budget=20000", "--dump-dom", "file://" + urllib.parse.quote(page)],
        capture_output=True, text=True, timeout=180,
    ).stdout
    shutil.rmtree(work, ignore_errors=True)
    start = dom.index('<pre id="out">') + len('<pre id="out">')
    grids = json.loads(dom[start:dom.index("</pre>", start)])
    missing = sorted(set(flags) - set(grids))
    if missing:
        sys.exit("not rendered: " + ", ".join(missing))
    blob = bytearray(b"ZFG1") + struct.pack("<BBH", COLS, ROWS, len(grids))
    for code in sorted(grids):
        blob += code.encode("ascii") + bytes(grids[code])
    with open(OUT, "wb") as f:
        f.write(blob)
    print(f"{len(grids)} flags, {len(blob)} bytes -> {os.path.relpath(OUT, ROOT)}")


main()
