# Regenerate app/src/main/res/raw/emoji_ko.txt from Unicode CLDR Korean annotations.
# Usage: download cldr-json annotations/ko/annotations.json as <dir>/ann.json and
#        annotationsDerived/ko/annotations.json as <dir>/der.json, then
#   python3 tools/gen_emoji_ko.py <dir> app/src/main/res/raw/all_emojis.txt app/src/main/res/raw/emoji_ko.txt
import json, sys
cldr, emojis_txt, out = sys.argv[1], sys.argv[2], sys.argv[3]
def load(f, key):
    d = json.load(open(f, encoding='utf-8'))[key]['annotations']
    return d
ko = {}
for f, k in [(cldr + '/ann.json', 'annotations'), (cldr + '/der.json', 'annotationsDerived')]:
    for ch, v in load(f, k).items():
        ko[ch] = v
def strip(s): return s.replace('\ufe0f', '')
kos = {strip(k): v for k, v in ko.items()}
rows, miss = [], []
for line in open(emojis_txt, encoding='utf-8'):
    ch = line.split('\t')[0]
    if not ch.strip(): continue
    v = ko.get(ch) or kos.get(strip(ch))
    if not v: miss.append(ch); continue
    name = v.get('tts', [''])[0]
    kws = [w for w in v.get('default', []) if w != name]
    rows.append(f"{ch}\t{name}\t{' | '.join(kws)}")
open(out, 'w', encoding='utf-8').write('\n'.join(rows) + '\n')
print('total', len(rows) + len(miss), 'matched', len(rows), 'missing', len(miss), ' '.join(miss[:40]))
