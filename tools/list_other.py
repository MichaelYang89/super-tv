import re
names=[]
for l in open(r'D:\Code\zhiboApk\app\src\main\assets\channels.m3u',encoding='utf-8'):
    m=re.match(r'#EXTINF:-1 group-title="其他",(.+)',l.strip())
    if m: names.append(m.group(1))
print(len(names)); print('、'.join(names))
