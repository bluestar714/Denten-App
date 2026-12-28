#!/usr/bin/env python3
"""歩行空間ネットワークデータ(国土交通省)の link.geojson を、アプリ用の小さな形式に変換する。

使い方: python3 tools/walkdata.py 入力フォルダ    (地域名.json を並べたフォルダ)
出力: walkdata/walk/index.txt と 地域名.txt

形式: 1行目 = 節点数 リンク数 基準緯度 基準経度(1e-6度)
      節点 = 基準からの差(緯度 経度)
      リンク = 始点 終点 印 [途中の点 緯度 経度 ...]
      印 = s階段 e エスカレーター l エレベーター c 横断 t 信号 o 始点→終点の一方通行 - なし
"""
import glob, json, os, sys

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "walkdata", "walk")
areas = []
for path in sorted(glob.glob(os.path.join(sys.argv[1], "*.json"))):
    name = os.path.basename(path)[:-5].replace("nwd_", "").replace("staion", "station")
    nodes, links, parent = {}, [], {}

    def find(x):
        while parent.setdefault(x, x) != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    for f in json.load(open(path, encoding="utf-8-sig"))["features"]:
        p, g = f["properties"], f["geometry"]
        if not g or g["type"] != "LineString":
            continue
        pts = [(round(c[1] * 1e6), round(c[0] * 1e6)) for c in g["coordinates"]]
        a, b = p["start_id"], p["end_id"]
        if a == b or len(pts) < 2:
            continue
        nodes.setdefault(a, pts[0])
        nodes.setdefault(b, pts[-1])
        if p.get("direction") == 3:
            a, b, pts = b, a, pts[::-1]
        mark = {4: "l", 5: "e", 6: "s"}.get(p.get("route_type"), "")
        mark += "c" if p.get("rt_struct") in (3, 4) else ""
        mark += "t" if p.get("tfc_signal") in (2, 3, 4) else ""
        mark += "o" if p.get("direction") in (2, 3) else ""
        links.append((a, b, mark or "-", pts[1:-1]))
        parent[find(a)] = find(b)
    size = {}
    for n in nodes:
        size[find(n)] = size.get(find(n), 0) + 1
    main = max(size, key=size.get)  # つながっていない切れ端は使わない
    ids = {n: i for i, n in enumerate(k for k in nodes if find(k) == main)}
    links = [l for l in links if l[0] in ids]
    at = [nodes[n] for n in ids]
    box = (min(p[0] for p in at), min(p[1] for p in at), max(p[0] for p in at), max(p[1] for p in at))
    rel = lambda p: f"{p[0] - box[0]} {p[1] - box[1]}"
    text = [f"{len(ids)} {len(links)} {box[0]} {box[1]}"] + [rel(p) for p in at]
    text += [" ".join([str(ids[a]), str(ids[b]), m] + [rel(p) for p in mid]) for a, b, m, mid in links]
    areas.append((name, box, len(ids), "\n".join(text) + "\n"))

areas.sort(key=lambda a: -a[2])
inside = lambda a, b: all(a[i] >= b[i] for i in (0, 1)) and all(a[i] <= b[i] for i in (2, 3))
keep = [a for i, a in enumerate(areas) if not any(inside(a[1], b[1]) for b in areas[:i])]
os.makedirs(out, exist_ok=True)
for f in glob.glob(os.path.join(out, "*.txt")):
    os.remove(f)
for name, box, n, text in keep:
    open(os.path.join(out, name + ".txt"), "w").write(text)
open(os.path.join(out, "index.txt"), "w").write("".join(f"{n} {' '.join(map(str, b))}\n" for n, b, _, _ in keep))
print(len(keep), "地域 /", "除外(他の地域に含まれる):", [a[0] for a in areas if a not in keep])
