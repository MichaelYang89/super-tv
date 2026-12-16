import re
lines=open(r'D:\Code\zhiboApk\app\src\main\assets\channels.m3u',encoding='utf-8').read().splitlines()
cur=None
want={'CCTV-1 综合','CCTV-5 体育','CCTV-13 新闻','浙江卫视','湖南卫视'}
for l in lines:
    m=re.match(r'#EXTINF:-1 group-title="([^"]+)",(.+)',l)
    if m:
        cur=m.group(2)
        if cur in want: print('---',cur)
    elif not l.startswith('#') and cur in want:
        print('  ',l)
