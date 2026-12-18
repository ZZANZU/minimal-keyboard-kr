# Regenerate the status-bar mode icons (drawable/korean, koreanshift, english) from the bundled font.
# Usage: pip install fonttools; python3 tools/glyph_icon.py app/src/main/res/font/kr_bold.ttf app/src/main/res/drawable
import sys
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.transformPen import TransformPen

font_path, out_dir = sys.argv[1], sys.argv[2]
font = TTFont(font_path)
gs = font.getGlyphSet()
cmap = font.getBestCmap()
BOX, SIZE = 24.0, 20.0   # icon viewport, glyph fits in SIZE x SIZE

def bounds(ch):
    bp = BoundsPen(gs); gs[cmap[ord(ch)]].draw(bp); return bp.bounds

# One scale for every icon (set by 가), so 가 / 까 / A look like the same font at one size.
_b = bounds("가")
SCALE = SIZE / max(_b[2] - _b[0], _b[3] - _b[1])

def icon(ch, name, comment):
    g = gs[cmap[ord(ch)]]
    xmin, ymin, xmax, ymax = bounds(ch)
    w, h = xmax - xmin, ymax - ymin
    s = min(SCALE, SIZE / max(w, h))
    dx = (BOX - w * s) / 2 - xmin * s
    dy = (BOX - h * s) / 2 + ymax * s        # flip Y: y' = -y*s + dy
    pen = SVGPathPen(gs, ntos=lambda v: ("%.2f" % v).rstrip("0").rstrip("."))
    g.draw(TransformPen(pen, (s, 0, 0, -s, dx, dy)))
    open(f"{out_dir}/{name}.xml", "w").write(f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
  <!-- {comment}: glyph outline from Noto Sans KR Bold (res/font/kr_bold.ttf, OFL), made by tools/glyph_icon.py -->
  <path
      android:fillColor="#ffffff"
      android:pathData="{pen.getCommands()}"/>
</vector>
''')
    print(name, ch, "scale", round(s, 4))

icon("가", "korean", "Korean mode: 가")
icon("까", "koreanshift", "Korean mode with Shift: 까")
icon("A", "english", "English mode: A")
