import json, re, glob
from PIL import Image, ImageDraw
def sub(p, a, b):
    t = open(p, encoding='utf-8').read()
    if a not in t: raise SystemExit('not found: ' + p + ' :: ' + a)
    open(p, 'w', encoding='utf-8').write(t.replace(a, b))
for f in sorted(glob.glob('src/crates/concat/locales/*.json')):
    ko = f.endswith('/ko.json')
    d = json.load(open(f, encoding='utf-8'))
    for k, v in list(d.items()):
        if isinstance(v, str):
            v = v.replace('concatapp.com', 'jmv.kr').replace('Concat Hub', '\uc81c\uc77c\uc601\uc0c1\ube44\uc804' if ko else 'JEIL Video Vision')
            d[k] = re.sub(r'Concat(?![a-z_.])', '\uc81c\uc77c \ucef7' if ko else 'JEIL Cut', v)
    open(f, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2) + '\n')
sub('src/crates/concat-host/src/dirs.rs', '"app.concat.editor";', '"kr.jmv.jeilcut";')
sub('src/crates/concat-host/src/updates.rs', '"jub0t/Concat"', '"jhdcam1/jeil-cut"')
sub('src/crates/concat-host/src/updates.rs', 'repos/jub0t/Concat/releases', 'repos/jhdcam1/jeil-cut/releases')
sub('src/crates/concat/ui/app.slint', 'title: "Concat";', 'title: "\uc81c\uc77c \ucef7";')
sub('src/crates/concat/src/platform.rs', '.set_title("Concat")', '.set_title("\uc81c\uc77c \ucef7")')
sub('src/crates/concat/src/studio.rs', 'unwrap_or(i18n::ENGLISH), &host.dirs', 'unwrap_or("ko"), &host.dirs')
b = 'src/crates/concat/build.rs'
sub(b, '.set("ProductName", "Concat")', '.set("ProductName", "JEIL Cut")')
sub(b, '.set("FileDescription", "Concat")', '.set("FileDescription", "JEIL Cut (based on Concat)")')
sub(b, '"Copyright 2026 Jareer Abdullah, AGPL-3.0-or-later"', '"Copyright 2026 Jareer Abdullah; changes 2026 JEIL Video Vision. AGPL-3.0-or-later"')
s = 'src/crates/concat/src/panes/start.rs'
sub(s, '"https://concat.standalones.org";', '"https://jmv.kr/software/jeil-cut";')
sub(s, '"https://concatapp.com/";', '"https://jmv.kr/software/jeil-cut/";')
sub(s, 'pub const REPOSITORY: &str = "https://github.com/jub0t/Concat";', 'pub const REPOSITORY: &str = "https://github.com/jhdcam1/jeil-cut";')
sub(s, '"guides" => format!("{SITE}/guides/"),', '"guides" => format!("{SITE}/"),')
sub(s, '"report" => format!("{SITE}/guides/report-a-problem/"),', '"report" => "https://jmv.kr/software/jeil-cut/#feedback".to_owned(),')
sub(s, '"https://discord.gg/DVuPfpXfqP".to_owned()', '"mailto:support@jmv.kr".to_owned()')
u = 'src/crates/concat/ui/start.slint'
sub(u, 'title: "GitHub",', 'title: "\uc18c\uc2a4 \ucf54\ub4dc (AGPL)",')
sub(u, 'name: "discord", glyph: Glyph.discord, external: true,\n        title: "Discord",', 'name: "discord", glyph: Glyph.help, external: true,\n        title: "\ubb38\uc758\ud558\uae30",')
sub('android-native/app/build.gradle.kts', 'applicationId = "app.concat.editor"', 'applicationId = "kr.jmv.jeilcut"')
sub('android-native/app/src/main/AndroidManifest.xml', 'android:label="Concat"', 'android:label="\uc81c\uc77c \ucef7"')
r = open('README.md', encoding='utf-8').read()
open('README.md', 'w', encoding='utf-8').write('''# JEIL Cut

JEIL Cut is a modified version (fork) of Concat by Jareer Abdullah (https://github.com/jub0t/Concat), made by JEIL Video Vision with Korean as the default language and its own name and icon. It is not an official Concat build; "Concat" is the original author's trademark.

- License: GNU AGPL-3.0-or-later (see LICENSE). The complete modified source is in this repository.
- Copyright 2026 Jareer Abdullah; changes 2026 JEIL Video Vision.
- Contact: support@jmv.kr / https://jmv.kr/software/jeil-cut/

---

''' + r)
im = Image.open('/tmp/logo.png').convert('RGBA').crop((74, 74, 958, 958)).resize((1024, 1024), Image.LANCZOS)
m = Image.new('L', (4096, 4096), 0); ImageDraw.Draw(m).rounded_rectangle((0, 0, 4095, 4095), radius=900, fill=255)
im.putalpha(m.resize((1024, 1024), Image.LANCZOS))
for f in glob.glob('assets/icons/concat_logo_*.png') + ['assets/concat_logo_512.png', 'assets/concat-mark-dark.png'] + glob.glob('android-native/app/src/main/res/mipmap-*/ic_launcher*.png'):
    im.resize(Image.open(f).size, Image.LANCZOS).save(f)
im.save('assets/icons/concat.ico', sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
im.save('assets/jeil-cut-logo-1024.png')
print('rebrand ok')
