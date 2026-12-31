"""Static checks of the Android build inputs. Does not launch Android."""
from pathlib import Path
import re, xml.etree.ElementTree as ET
source = Path(__file__).resolve().parents[1] / 'app/src/main'
A = '{http://schemas.android.com/apk/res/android}'
manifest = ET.parse(source/'AndroidManifest.xml')
perms = {n.get(A+'name') for n in manifest.getroot() if n.tag.startswith('uses-permission')}
assert perms == {'android.permission.' + p for p in ('RECORD_AUDIO', 'INTERNET', 'ACCESS_NETWORK_STATE', 'REQUEST_INSTALL_PACKAGES', 'UPDATE_PACKAGES_WITHOUT_USER_ACTION')}, perms
updater = (source.parent/'site/java/com/zevqora/zevvoice/Updater.java').read_text(encoding='utf-8')
others = ''.join(p.read_text(encoding='utf-8') for p in (source/'java/com/zevqora/zevvoice').glob('*.java') if p.name != 'Updater.java')
assert 'PackageInstaller' not in others and 'setAppPackageName(c.getPackageName())' in updater and 'equals(sha256)' in updater and 'https://zev-voice.vercel.app' in updater
print('PASS only the microphone, the internet and updating this app itself')
store = source.parent/'store'
gone = {n.get(A+'name') for n in ET.parse(store/'AndroidManifest.xml').getroot() if n.get('{http://schemas.android.com/tools}node') == 'remove'}
assert perms - gone == {'android.permission.RECORD_AUDIO', 'android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE'}, gone
assert not re.search('PackageInstaller|http|startActivity', ''.join(p.read_text(encoding='utf-8') for p in (store/'java').rglob('*.java')))
print('PASS the Google Play build cannot install or update anything')
net = ET.parse(source/'res/xml/network_security_config.xml').getroot()
assert net.find('base-config').get('cleartextTrafficPermitted') == 'false'
assert {d.text for d in net.iter('domain')} == {'10.0.2.2', '127.0.0.1', 'localhost'}
print('PASS cleartext only to emulator host / loopback')
folder = source/'java/com/zevqora/zevvoice'
keyboard = (folder/'ZevKeyboard.java').read_text(encoding='utf-8')
keys = (folder/'Keys.java').read_text(encoding='utf-8')
held = re.findall(r'"(\S) ([^"]+)"', re.search(r'LONG = \{(.*?)\};', keys, re.S).group(1))
for key,alphabet in [('MN','абвгдеёжзийклмноөпрстуүфхцчшщъыьэюя'),('EN','abcdefghijklmnopqrstuvwxyz')]:
    layout = ''.join(re.findall(r'"([^"]+)"', re.search(r'\b'+key+r' = \{(.*?)\}', keys).group(1)))
    assert len(set(layout)) == len(layout)
    missing = set(alphabet)-set(layout)
    # A rare letter may live under a long press instead of its own key.
    assert missing <= {c for k,v in held if k in layout for c in v.split()}, missing
    print('PASS',key,len(layout),'keys; by long press:',''.join(missing) or '-')
code = ''.join(p.read_text(encoding='utf-8') for p in folder.glob('*.java'))
skin = (folder/'Skin.java').read_text(encoding='utf-8')
face = (folder/'Face.java').read_text(encoding='utf-8')
assert code.count('newOutputStream') == 2 and skin.count('newOutputStream') == face.count('newOutputStream') == 1 and 'keyboard.jpg' in skin and 'face.webp' in face
assert not re.search(r'Wav|Recorder|pcm|DraftFlow|InputConnection', skin)
assert not re.search(r'Wav|Recorder|pcm|DraftFlow|InputConnection|http', face)
voices = (folder/'Voices.java').read_text(encoding='utf-8')
assert code.count('new FileOutputStream') == voices.count('new FileOutputStream') == 1 and not re.search(r'Wav|Recorder|pcm|DraftFlow|InputConnection', voices)
print('PASS the only files written are the two pictures the user chose and the languages they downloaded')
heard = ''.join((folder/n).read_text(encoding='utf-8') for n in ('OfflineService.java', 'Here.java'))
assert not re.search(r'HttpURLConnection|AsrClient\(|new URL|WebSocket|Log\.|SharedPreferences|new Store', heard)
service = next(n for n in manifest.getroot().iter('service') if n.get(A+'name').endswith('.OfflineService'))
assert service.get(A+'exported') == 'false' and service.get(A+'process') == ':voice'
print('PASS what is heard on the phone has no way out of it')
# Return does the field's own action (search, next, done) after the user's tap on it: one place, one caller, never "send".
assert code.count('performEditorAction') == 1 and re.search(r'private void enter\(\) \{[^}]*\{[^}]*\}[^}]*performEditorAction\(a\);\s*\}', keyboard)
assert len(re.findall(r'(?<![\w.])enter\(\);', keyboard)) == 1 and 'case RETURN: if (asking) ask(); else if (!ready("\\n")) enter(); break;' in keyboard
assert 'a == EditorInfo.IME_ACTION_SEND ? 0' in keyboard
for banned in ('sendKeyEvent', 'sendDownUpKeyEvents', 'sendKeyChar', 'sendDefaultEditorAction', 'android.util.Log', 'openFileOutput', 'getExternal'):
    assert banned not in code, banned
print('PASS no auto-send, no logging, no audio files')
assert re.search(r'private void startDemo\(\) \{\s*if \(!debuggable', keyboard) and keyboard.count('provider.process(') == 1
assert 'requestPermissions' not in keyboard
print('PASS mock only in debuggable QA build; keyboard never requests permission')
ui = (folder/'ZevUi.java').read_text(encoding='utf-8')
def luminance(rgb):
    channels = [int(rgb[n:n+2],16)/255 for n in (0,2,4)]
    return sum(w*(v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4)
               for v,w in zip(channels,(.2126,.7152,.0722)))
pairs = dict((name,[luminance(dark),luminance(light)]) for name,dark,light in
             re.findall(r'(\w+)=dark\?0xff([0-9a-f]{6}):0xff([0-9a-f]{6})',ui.replace('Color.WHITE','0xffffffff')))
for index,scheme in enumerate(('dark','light')):
    ratios = []
    for a,b in [('fg','bg'),('fg','panel'),('fg','key'),('fg','control'),('muted','bg'),
                ('muted','panel'),('accent','bg'),('accent','panel'),('onAccent','accent'),
                ('link','bg'),('link','panel'),('fg','soft'),('muted','soft')]:
        low,high = sorted((pairs[a][index],pairs[b][index]))
        ratios.append((high+.05)/(low+.05))
    assert min(ratios)>=4.5
    print('PASS',scheme,'normal text pairs',len(ratios),'minimum',round(min(ratios),2))
