import re
want={'CCTV-2 财经','CCTV-5 体育','CCTV-9 纪录','CCTV-16 奥林匹克','东方卫视','北京卫视'}
cur=None
for l in open(r'D:\Code\zhiboApk\app\src\main\assets\channels.m3u',encoding='utf-8'):
    m=re.match(r'#EXTINF:-1 group-title="([^"]+)",(.+)',l.strip())
    if m:
        cur=m.group(2)
        if cur in want: print('---',cur)
    elif l.strip() and not l.startswith('#') and cur in want:
        print('  ',l.strip())
