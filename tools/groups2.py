import re, collections
for name,ext in [('guovin_gd','.txt'),('imdazui','.m3u')]:
    p=rf'D:\Code\zhiboApk\tools\sources\{name}{ext}'
    data=open(p,encoding='utf-8-sig',errors='replace').read().splitlines()
    groups=collections.defaultdict(list); cur=None
    for line in data:
        line=line.strip()
        if line.startswith('#EXTINF'):
            m=re.search(r'group-title="([^"]*)"', line)
            g=m.group(1) if m else ''
            t=line.rsplit(',',1)[-1].strip()
            cur=(g,t)
        elif line and not line.startswith('#'):
            if cur: groups[cur[0]].append((cur[1],line)); cur=None
    print('='*10, name, 'total', sum(len(v) for v in groups.values()))
    for g in sorted(groups, key=lambda x:-len(groups[x])):
        names=list(dict.fromkeys(t for t,u in groups[g]))
        print(f'{g!r}: {len(groups[g])} sources, {len(names)} channels; sample {names[:8]}')
