import re
p=r'D:\Code\zhiboApk\tools\sources\imdazui.m3u'
data=open(p,encoding='utf-8-sig',errors='replace').read().splitlines()
cur=None; direct=[]; alln=0
for line in data:
    line=line.strip()
    if line.startswith('#EXTINF'):
        cur=line.rsplit(',',1)[-1].strip()
    elif line and not line.startswith('#'):
        if cur:
            alln+=1
            if 'api2.52tb.xyz' not in line:
                direct.append((cur,line))
            cur=None
print('total',alln,'direct',len(direct))
names=list(dict.fromkeys(n for n,u in direct))
print('direct names',len(names))
for n in names[:250]:
    print(n)
