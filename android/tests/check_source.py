"""Static checks of the offline QA build inputs. Does not launch Android."""
from pathlib import Path
import re, xml.etree.ElementTree as ET
source = Path(__file__).resolve().parents[1] / 'app/src/main'
manifest = ET.parse(source/'AndroidManifest.xml')
assert not any(node.tag.startswith('uses-permission') for node in manifest.getroot())
print('PASS no uses-permission in source')
folder = source/'java/com/zevqora/zevvoice'
keyboard = (folder/'ZevKeyboard.java').read_text()
for key,alphabet in [('MN','абвгдеёжзийклмноөпрстуүфхцчшщъыьэюя'),('EN','abcdefghijklmnopqrstuvwxyz')]:
    layout = ''.join(re.findall(r'"([^"]+)"', re.search(key+r' = \{(.*?)\}', keyboard).group(1)))
    assert sorted(layout) == sorted(alphabet)
    print('PASS',key,len(layout),'letters, exactly once')
ui = (folder/'ZevUi.java').read_text()
def luminance(rgb):
    channels = [int(rgb[n:n+2],16)/255 for n in (0,2,4)]
    return sum(w*(v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4)
               for v,w in zip(channels,(.2126,.7152,.0722)))
pairs = dict((name,[luminance(dark),luminance(light)]) for name,dark,light in
             re.findall(r'(\w+)=dark\?0xff([0-9a-f]{6}):0xff([0-9a-f]{6})',ui.replace('Color.WHITE','0xffffffff')))
for index,scheme in enumerate(('dark','light')):
    ratios = []
    for a,b in [('fg','bg'),('fg','panel'),('fg','key'),('fg','control'),('muted','bg'),
                ('muted','panel'),('accent','bg'),('accent','panel'),('onAccent','accent')]:
        low,high = sorted((pairs[a][index],pairs[b][index]))
        ratios.append((high+.05)/(low+.05))
    assert min(ratios)>=4.5
    print('PASS',scheme,'normal text pairs',len(ratios),'minimum',round(min(ratios),2))
