import re, collections
for name in ['ccsh_lite','ccsh_full','iptvorg_cn','gather','yuechan']:
    p=rf'D:\Code\zhiboApk\tools\sources\{name}.m3u'
    data=open(p,encoding='utf-8-sig',errors='replace').read().splitlines()
    groups=collections.Counter(); channels=[]; cur=None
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
                channels.append((cur[0],cur[1],line)); cur=None
    print('='*20, name, 'channels',len(channels))
    print('groups:', [(g,n) for g,n in groups.most_common(25)])
    # unique channel names per group
    byg=collections.defaultdict(list)
    for g,t,u in channels: byg[g].append(t)
    for g in list(byg)[:5]:
        names=list(dict.fromkeys(byg[g]))
        print(' ',repr(g),len(byg[g]),'sources',len(names),'channels; sample:', names[:20])
