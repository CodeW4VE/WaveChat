"""Render a recorded chat frame with fonts from a locally installed Minecraft jar.

prepare <minecraft-client.jar> <fixture-directory>
render <fixture-directory> <recorded-frame.json> <output.png>
No window, Minecraft process or downloaded artwork is used.
"""
import base64
import io
import json
import math
import re
import sys
import zipfile
from pathlib import Path
from PIL import Image

def prepare(jar,root,assets_index=None):
 root.mkdir(parents=True,exist_ok=True);glyphs={};metrics={'32':4};hex_files=[]
 assets={};assets_root=None
 if assets_index:
  assets=json.loads(assets_index.read_text())['objects'];assets_root=assets_index.parent.parent
 def read_asset(archive,name):
  key=name.removeprefix('assets/')
  if key in assets:
   digest=assets[key]['hash'];return (assets_root/'objects'/digest[:2]/digest).read_bytes()
  return archive.read(name)
 def store(cp,image,advance):
  if cp==0 or str(cp) in glyphs:return
  buf=io.BytesIO();image.save(buf,format='PNG')
  glyphs[str(cp)]=base64.b64encode(buf.getvalue()).decode();metrics[str(cp)]=advance
 with zipfile.ZipFile(jar) as archive:
  def providers(identifier):
   namespace,path=identifier.split(':')
   raw=read_asset(archive,f'assets/{namespace}/font/{path}.json').decode()
   data=json.loads(re.sub(r',\s*([}\]])',r'\1',raw))
   for p in data['providers']:
    if p['type']=='reference':providers(p['id'])
    elif p['type']=='unihex':hex_files.append(p['hex_file'])
    elif p['type']=='bitmap':
     namespace,file=p['file'].split(':')
     texture=Image.open(io.BytesIO(archive.read(f'assets/{namespace}/textures/{file}'))).convert('RGBA')
     rows=p['chars'];columns=len(rows[0]);w=texture.width//columns;h=texture.height//len(rows);height=p.get('height',8)
     for y,row in enumerate(rows):
      for x,char in enumerate(row):
       crop=texture.crop((x*w,y*h,(x+1)*w,(y+1)*h));bounds=crop.getchannel('A').getbbox()
       if not bounds:continue
       scale=height/h
       image=crop.resize((max(1,math.ceil(w*scale)),height),Image.Resampling.NEAREST)
       store(ord(char),image,math.floor(bounds[2]*scale+.5)+1)
  providers('minecraft:default')
  missing={ord(c) for c in '↪♥' if str(ord(c)) not in glyphs}
  for identifier in hex_files:
   if not missing:break
   namespace,file=identifier.split(':')
   with zipfile.ZipFile(io.BytesIO(read_asset(archive,f'assets/{namespace}/{file}'))) as unifont:
    for name in unifont.namelist():
     if not name.endswith('.hex'):continue
     with unifont.open(name) as stream:
      for line in stream:
       left,_,right=line.strip().partition(b':')
       if not right:continue
       cp=int(left,16)
       if cp not in missing:continue
       raw=bytes.fromhex(right.decode());width=len(raw)//2
       image=Image.new('RGBA',(width,16))
       bits_per_row=width//8
       for y in range(16):
        bits=int.from_bytes(raw[y*bits_per_row:(y+1)*bits_per_row],'big')
        for x in range(width):
         if bits&(1<<(width-1-x)):image.putpixel((x,y),(255,255,255,255))
       bounds=image.getchannel('A').getbbox()
       if bounds:
        image=image.crop((bounds[0],0,bounds[2],16))
        glyph_width=math.ceil(image.width/2)
        store(cp,image.resize((glyph_width,8),Image.Resampling.NEAREST),image.width/2+1)
       missing.remove(cp)
       if not missing:break
 root.joinpath('metrics.json').write_text(json.dumps(metrics),encoding='utf-8')
 root.joinpath('glyphs.json').write_text(json.dumps(glyphs),encoding='utf-8')
 print('Prepared local font fixture:',len(glyphs),'glyphs')

def render(root,record,output):
 glyphs=json.loads(root.joinpath('glyphs.json').read_text());frame=json.loads(record.read_text())
 rectangles=frame['backgrounds'];x0=min(r[0] for r in rectangles)-6;y0=min(r[1] for r in rectangles)-6
 x1=max(r[2] for r in rectangles)+6;y1=max(r[3] for r in rectangles)+6
 canvas=Image.new('RGBA',(x1-x0,y1-y0),(55,55,55,255))
 for a,b,c,d,color in rectangles:
  color&=0xFFFFFFFF;rgba=((color>>16)&255,(color>>8)&255,color&255,(color>>24)&255)
  fill=Image.new('RGBA',(c-a,d-b),rgba);canvas.alpha_composite(fill,(a-x0,b-y0))
 for shadow in (True,False):
  for item in frame['glyphs']:
   data=glyphs.get(str(item['cp']))
   if not data:continue
   glyph=Image.open(io.BytesIO(base64.b64decode(data))).convert('RGBA')
   color=item['color']&0xFFFFFFFF;factor=.25 if shadow else 1
   rgb=tuple(int(((color>>shift)&255)*factor) for shift in (16,8,0))
   tinted=Image.new('RGBA',glyph.size,(*rgb,0));alpha=glyph.getchannel('A').point(lambda v:v*((color>>24)&255)//255);tinted.putalpha(alpha)
   x=round(item['x'])-x0+int(shadow);y=round(item['y'])-y0+int(shadow)
   canvas.alpha_composite(tinted,(x,y))
 canvas.convert('RGB').resize((canvas.width*3,canvas.height*3),Image.Resampling.NEAREST).save(output)
 print('Saved recorded-renderer preview:',output)

if __name__=='__main__':
 if sys.argv[1]=='prepare':prepare(Path(sys.argv[2]),Path(sys.argv[3]),Path(sys.argv[4]) if len(sys.argv)>4 else None)
 else:render(Path(sys.argv[2]),Path(sys.argv[3]),Path(sys.argv[4]))
