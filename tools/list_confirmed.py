import re
lines=open(r'D:\Code\zhiboApk\confirmed-sources.m3u',encoding='utf-8').read().splitlines()
groups={}
for l in lines:
    m=re.match(r'#EXTINF:-1 group-title="([^"]+)",(.+)',l)
    if m: groups.setdefault(m.group(1),set()).add(m.group(2))
for g,v in groups.items(): print(g,len(v), '、'.join(sorted(v)))
