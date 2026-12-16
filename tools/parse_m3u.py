import re, collections, os, sys
for name in ['ccsh_lite','ccsh_full','iptvorg_cn','gather','yuechan']:
    p=rf'D:\Code\zhiboApk\tools\sources\{name}.m3u'
    data=open(p,encoding='utf-8-sig',errors='replace').read().splitlines()
    groups=collections.Counter(); channels=[]; cur=None; urls=[]
    for line in data:
        line=line.strip()
        if line.startswith('#EXTINF'):
            m=re.search(r'group-title="([^"]*)"', line)
            cur_group=m.group(1) if m else ''
            title=line.rsplit(',',1)[-1].strip()
            cur=(cur_group,title)
            groups[cur_group]+=1
        elif line and not line.startswith('#'):
            if cur is not None:
                channels.append((cur[0],cur[1],line))
                cur=None
    print('='*20, name, 'lines',len(data),'channels',len(channels))
    print('groups:', groups.most_common(20))
    for g in ['央视频道','央视','卫视频道','卫视','地方频道','地方台','•咪咕「移动」']:
        sub=[c for c in channels if c[0]==g]
        if sub:
            print(' ',g,len(sub),'sample:', sub[:8])
    print('first 5 channels:', channels[:5])
