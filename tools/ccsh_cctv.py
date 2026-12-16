import re
lines=open(r'D:\Code\zhiboApk\tools\sources\ccsh_full.m3u',encoding='utf-8').read().splitlines()
cur=None
for l in lines:
    if l.startswith('#EXTINF'):
        cur=l.rsplit(',',1)[-1].strip()
    elif l and not l.startswith('#') and cur in ('CCTV1','CCTV-1 综合','CCTV5','CCTV-5 综合','CCTV13'):
        print(cur,'|',l)
