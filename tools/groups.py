import re, collections, json
p=r'D:\Code\zhiboApk\tools\sources\bigbiggrandg.m3u'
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
for g in sorted(groups, key=lambda x:-len(groups[x])):
    print(f'{g!r}: {len(groups[g])} sources, {len(set(t for t,u in groups[g]))} channels')
    if any(k in g for k in ['频道','卫视','央','地方','广东','山东','江苏','浙江','湖南','湖北','四川','北京','上海','天津','重庆','河北','河南','安徽','福建','江西','山西','陕西','辽宁','吉林','黑龙江','云南','贵州','广西','海南','甘肃','青海','宁夏','新疆','西藏','内蒙古']):
        print('   ', [t for t,u in groups[g][:15]])
