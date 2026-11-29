import sys, re, xml.etree.ElementTree as ET
def nodes(path):
    try: root = ET.parse(path).getroot()
    except Exception: return []
    out = []
    for n in root.iter('node'):
        b = re.findall(r'\d+', n.get('bounds', ''))
        if len(b) != 4: continue
        x1, y1, x2, y2 = map(int, b)
        label = (n.get('text') or n.get('content-desc') or '').strip()
        out.append((label, (x1 + x2) // 2, (y1 + y2) // 2, x1, y1, x2, y2, n.get('clickable') == 'true'))
    return out
path, arg = sys.argv[1], sys.argv[2]
ns = nodes(path)
H = max([n[6] for n in ns] or [2400])
if arg == '--list':
    seen = set()
    for l, x, y, *_ in ns:
        if l and y > H * 0.70 and l not in seen and len(l) < 20:
            seen.add(l); print(f'{l}|{x}|{y}')
elif arg == '--sub':
    seen = 0
    for l, x, y, *_ in ns:
        if l and H * 0.40 < y < H * 0.93 and len(l) < 20 and l not in ('편집','오디오','텍스트','스티커','오버레이','효과','필터'):
            print(f'{l}|{x}|{y}'); seen += 1
            if seen >= 2: break
elif arg == '--panel':
    skip = {'편집','오디오','텍스트','스티커','오버레이','효과','필터','닫기','완료','재생','뒤로','전체','모두'}
    for l, x, y, *_ in ns:
        if l and H * 0.62 < y < H * 0.92 and len(l) < 24 and l not in skip and ':' not in l:
            print(f'{l}|{x}|{y}'); sys.exit(0)
    sys.exit(1)
elif arg == '--is-editor':
    labels = ' '.join(n[0] for n in ns)
    sys.exit(0 if ('smoke' not in labels or len([n for n in ns if n[2] > H*0.7 and n[0]]) > 3) and '새 프로젝트' not in labels else 1)
elif arg.startswith('='):
    for l, x, y, *_ in ns:
        if l == arg[1:]:
            open('/tmp/xy', 'w').write(f'{x} {y}'); sys.exit(0)
    sys.exit(1)
else:
    for l, x, y, *_ in ns:
        if l == arg or arg in l:
            open('/tmp/xy', 'w').write(f'{x} {y}'); sys.exit(0)
    sys.exit(1)
