"""Rebuild Folio's type and mark from the OFL masters with fontTools."""
from pathlib import Path
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

brand = Path('brand')
res = Path('app/src/main/res')
(res/'font').mkdir(exist_ok=True)
for name, family, axes in [
    ('dm_regular','dmsans',dict(wght=400,opsz=14)),
    ('dm_bold','dmsans',dict(wght=660,opsz=14)),
    ('display','fraunces',dict(wght=650,opsz=72,SOFT=45,WONK=1)),
]:
    font = instantiateVariableFont(TTFont(brand/f'fonts/{family}.ttf'), axes)
    font.save(res/f'font/{name}.ttf')

glyphs = font.getGlyphSet()
scale = 66/font['head'].unitsPerEm
pen = SVGPathPen(glyphs, ntos=lambda n: str(round(n,2)))
x=116
for ch in 'Folio':
    glyph=glyphs[font.getBestCmap()[ord(ch)]]
    glyph.draw(TransformPen(pen,(scale,0,0,-scale,x,72)))
    x+=glyph.width*scale-2
word=pen.getCommands()
layers=[
('#FF945A','M29 45A21 21 0 0 1 71 45Q61 48 50 56Q39 48 29 45Z'),
('#FFF7DF','M17 43Q35 45 48 57V69Q35 59 17 57Z M83 43Q65 45 52 57V69Q65 59 83 57Z'),
('#83DEB5','M17 62Q37 65 48 74V80Q33 71 17 70Z M83 62Q63 65 52 74V80Q67 71 83 70Z')]
mono=[('#FFFFFF','M29 41A21 21 0 0 1 71 41Q60 44 50 53Q40 44 29 41Z')]+[('#FFFFFF',d) for c,d in layers[1:]]
def svg(name,w,body):
    (brand/f'{name}.svg').write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} 100">{body}</svg>')
tile='<rect width="100" height="100" rx="25" fill="#103C33"/>'
paths=''.join(f'<path fill="{c}" d="{d}"/>' for c,d in layers)
svg('mark',100,tile+paths)
svg('symbol',100,paths)
svg('mono',100,''.join(f'<path d="{d}"/>' for _,d in mono))
for name,c,b in [('signature','#102E29',tile),('reverse','#FBF8EF','')]:
    svg(name,int(x+5),b+paths+f'<path fill="{c}" d="{word}"/>')
for name,items,size in [('folio',layers,1),('launcher',layers,.8),('themed',mono,.8)]:
    xml='<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="100" android:viewportHeight="100">'
    xml+=f'\n<group android:scaleX="{size}" android:scaleY="{size}" android:pivotX="50" android:pivotY="50">'
    for c,d in items:
        xml+=f'\n    <path android:fillColor="{c}" android:pathData="{d}"/>'
    (res/f'drawable/{name}.xml').write_text(xml+'\n</group>\n</vector>\n')
