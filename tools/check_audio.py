import re, collections
channels=collections.OrderedDict(); cur=None
for l in open(r'D:\Code\zhiboApk\app\src\main\assets\channels.m3u',encoding='utf-8'):
    l=l.strip()
    m=re.match(r'#EXTINF:-1 group-title="([^"]+)",(.+)',l)
    if m: cur=(m.group(1),m.group(2)); channels.setdefault(cur,[])
    elif l and not l.startswith('#') and cur: channels[cur].append(l)
audio_only=[]
for (g,n),urls in channels.items():
    if urls and all('/audio/' in u.lower() for u in urls):
        audio_only.append((g,n,len(urls),urls[0]))
print('channels',len(channels),'audio-only-path channels',len(audio_only))
for x in audio_only[:30]: print(x)
