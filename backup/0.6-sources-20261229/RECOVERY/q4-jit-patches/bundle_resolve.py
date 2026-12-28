from pathlib import Path
R = Path('/root/lb-b2')
for rel in ['UI/Android/src/main/res/values/strings.xml', 'UI/Android/src/main/res/values-ru/strings.xml']:
    p = R / rel
    out = []
    state = None
    for l in p.read_text(encoding='utf-8').splitlines(keepends=True):
        if l.startswith('<<<<<<<'):
            state = 'ours'; continue
        if l.startswith('======='):
            state = 'theirs'; continue
        if l.startswith('>>>>>>>'):
            state = None; continue
        if state in (None, 'ours', 'theirs'):
            out.append(l)
    t = ''.join(out)
    assert '<<<<<<<' not in t and '>>>>>>>' not in t and '=======' not in t
    p.write_text(t, encoding='utf-8')
    print(rel, 'resolved: radio lines', t.count('radio_app_name'), 'start lines', t.count('name="start_'))

g = R / 'UI/Android/build.gradle.kts'
t = g.read_text(encoding='utf-8')
if 'versionName = "0.6-puskach-mvp1"' in t:
    t = t.replace('versionName = "0.6-puskach-mvp1"', 'versionName = "0.6.0-test"', 1)
    g.write_text(t, encoding='utf-8')
    print('versionName -> 0.6.0-test')
else:
    print('WARN versionName pattern not found:', [l.strip() for l in t.splitlines() if 'versionName' in l][:3])
