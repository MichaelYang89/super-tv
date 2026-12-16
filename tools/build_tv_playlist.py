import re, collections, os

SCAN = r'D:\Code\zhiboApk\tools\tv_scan.log'
OUT_ROOT = r'D:\Code\zhiboApk\confirmed-sources.m3u'
OUT_ASSET = r'D:\Code\zhiboApk\app\src\main\assets\channels.m3u'

def token_score(url):
    bad = ['txSecret=', 'txTime=', 'auth_key=', 'wsSecret=', 'wsTime=', 'livekey=', 'streamid=', '?secret=', '&secret=', 'time=']
    return 1 if any(x.lower() in url.lower() for x in bad) else 0

def audio_score(url):
    low = url.lower()
    if '/audio/' in low or low.endswith('.aac') or low.endswith('.m4a') or low.endswith('.mp3'):
        return 1
    return 0

OFFICIAL_HOSTS = [
    'cztv.com', 'cztvcloud.com', 'gztv.com', 'gzstv.com', 'zohi.tv', 'jmtv.com.cn',
    'hrbtv.net', 'jlntv.cn', 'hebtv.com', 'piccpndali', 'myalicdn.com', 'kankanlive.com',
    'wscdns.com', 'chinamobile.com', 'cntv.cn', 'cctv.com', 'nmtv.cn', 'sxrtv.com',
    'sdetv.com.cn', 'yunshicloud.com', 'gstv.com.cn', 'hntv.tv', 'jxtvcn.com.cn',
    'btzx.com.cn', 'nntv.cn', 'lzr.com.cn', 'ycrmt.cn', 'qztv.com.cn', 'qtv.com.cn',
    'iqilu.com', 'anhuinews.com', 'jstv.com', 'ntv.cn', 'ybtv.cn',
    'srtv.com', 'vtibet.cn', 'gdtv.cn', 'tvs.cn', 'szrtv', 'cnr.cn', 'cri.cn'
]

def host_score(url):
    try:
        host = url.split('/')[2].lower()
    except Exception:
        return 1
    return 0 if any(h in host for h in OFFICIAL_HOSTS) else 1

PROVINCES = ['北京','天津','河北','山西','内蒙古','辽宁','吉林','黑龙江','上海','江苏','浙江','安徽','福建','江西','山东','河南','湖北','湖南','广东','广西','海南','重庆','四川','贵州','云南','西藏','陕西','甘肃','青海','宁夏','新疆']
PAY_CHANNELS = {'世界地理','兵器科技','卫生健康','发现之旅','女性时尚','怀旧剧场','文化精品','梨园','武术世界','电视指南','第一剧场','老故事','风云剧场','风云足球','风云音乐','高尔夫网球'}
EXTRA_CITY_2_PROV = {
    '万州':'重庆','万荣':'山西','丘北':'云南','乐至':'四川','云和':'浙江','六师五家渠':'新疆',
    '兰溪':'浙江','双辽':'吉林','双阳':'吉林','夹江':'四川','奎屯':'新疆','嵊州':'浙江',
    '庆元':'浙江','文成':'浙江','新昌':'浙江','旺苍':'四川','普陀':'浙江','松潘':'四川',
    '松阳':'浙江','枣强':'河北','柳河':'吉林','武义':'浙江','武进':'江苏','永嘉':'浙江',
    '江津':'重庆','泸县':'四川','津南':'天津','璧山':'重庆','磐石':'吉林','缙云':'浙江',
    '舒兰':'吉林','荣昌':'重庆','荥阳':'河南','营山':'四川','衢江':'浙江','遂昌':'浙江',
    '闻喜':'山西','阳曲':'山西','青田':'浙江','麻栗坡':'云南','龙泉':'浙江','龙游':'浙江',
    '中国蓝':'浙江','之江':'浙江'
}

def reclassify(group, name):
    if group != '其他':
        return group
    if name in PAY_CHANNELS:
        return '央视付费'
    for city, prov in EXTRA_CITY_2_PROV.items():
        if name.startswith(city):
            return prov
    return '其他'

lines = open(SCAN, encoding='utf-8', errors='replace').read().splitlines()
# preserve first-seen order
channels = collections.OrderedDict()  # key -> {'group','name','sources':[]}
for line in lines:
    if not line or line.startswith('#'): continue
    parts = line.split('\t')
    if len(parts) < 7: continue
    status, ms, group, name, idx, msg, url = parts[0], parts[1], parts[2], parts[3], parts[4], parts[5], parts[6]
    if status != 'OK': continue
    key = (group, name)
    if key not in channels:
        channels[key] = {'group': group, 'name': name, 'sources': []}
    channels[key]['sources'].append((int(ms) if ms.isdigit() else 99999, url, msg))

# reclassify channels that were left in 其他
reclassified = collections.OrderedDict()
for (group, name), data in channels.items():
    ng = reclassify(group, name)
    key = (ng, name)
    if key not in reclassified:
        reclassified[key] = {'group': ng, 'name': name, 'sources': []}
    reclassified[key]['sources'].extend(data['sources'])

group_order = {g: i for i, g in enumerate(['央视', '卫视', '教育', '央视付费'] + PROVINCES + ['其他'])}
ordered = sorted(reclassified.items(), key=lambda kv: group_order.get(kv[0][0], 50))

# rank sources, up to 4 per channel
out = ['#EXTM3U']
kept_channels = 0
kept_sources = 0
group_count = collections.Counter()
for (group, name), data in ordered:
    srcs = data['sources']
    srcs.sort(key=lambda x: (token_score(x[1]), audio_score(x[1]), host_score(x[1]), x[0]))
    srcs = srcs[:4]
    if not srcs: continue
    kept_channels += 1
    group_count[group] += 1
    for ms, url, msg in srcs:
        out.append(f'#EXTINF:-1 group-title="{group}",{name}')
        out.append(url)
        kept_sources += 1
text = '\n'.join(out) + '\n'
for p in (OUT_ROOT, OUT_ASSET):
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, 'w', encoding='utf-8').write(text)
print('scanned channels', len(channels), 'kept channels', kept_channels, 'kept sources', kept_sources)
print('groups', group_count)
print('bytes', len(text.encode('utf-8')))
