#!/usr/bin/env python3
"""
Připraví kompaktní jízdní řád PID pro vyhledávání spojení v telefonu.

Vstup: rozbalené PID GTFS (https://data.pid.cz/PID_GTFS.zip).
Výstup: timetable.bin.gz – binární soubor čtený třídou Timetable (Kotlin, DataInputStream, big-endian).

Formát (verze 1):
  magic "PIDT", u16 verze, i32 baseDate (yyyymmdd), u8 počet dní, i64 čas vytvoření (ms)
  skupiny zastávek:  i32 G; {UTF název, f32 lat, f32 lon}
  zastávky:          i32 S; {UTF gtfsId, i32 skupina, f32 lat, f32 lon, UTF nástupiště, u16 min. přestup (s)}
  linky:             i32 R; {UTF číslo, u8 typ, i32 barva}
  pěší přesuny:      pro každou zastávku u16 n; {i32 cílová zastávka, u16 sekundy}
  vzory (sekvence zastávek, bez předjíždění):
                     i32 P; {i32 linka, UTF cíl, u16 n, n×i32 zastávky, n×u8 příznaky (1=nelze nastoupit, 2=nelze vystoupit),
                             i32 T; T×{UTF tripId, UTF číslo vlaku, i32 maska dnů, n×u16 odjezd (min), n×u8 odjezd-příjezd (min)}}
"""
import csv, datetime, gzip, io, math, os, struct, sys, time
from collections import defaultdict

src = sys.argv[1]
out = sys.argv[2]
DAYS = 14

def rd(name):
    with open(os.path.join(src, name), encoding="utf-8-sig", newline="") as f:
        yield from csv.DictReader(f)

def tsec(s):
    h, m, x = s.split(":")
    return int(h) * 3600 + int(m) * 60 + int(x)

# --- kalendář -> maska dní od baseDate
feed = next(rd("feed_info.txt"))
base = datetime.datetime.strptime(feed["feed_start_date"], "%Y%m%d").date()
days = [base + datetime.timedelta(d) for d in range(DAYS)]
svc = defaultdict(int)
for r in rd("calendar.txt"):
    a = datetime.datetime.strptime(r["start_date"], "%Y%m%d").date()
    b = datetime.datetime.strptime(r["end_date"], "%Y%m%d").date()
    wd = [r["monday"], r["tuesday"], r["wednesday"], r["thursday"], r["friday"], r["saturday"], r["sunday"]]
    m = 0
    for i, d in enumerate(days):
        if a <= d <= b and wd[d.weekday()] == "1":
            m |= 1 << i
    svc[r["service_id"]] = m
for r in rd("calendar_dates.txt"):
    d = datetime.datetime.strptime(r["date"], "%Y%m%d").date()
    i = (d - base).days
    if 0 <= i < DAYS:
        if r["exception_type"] == "1":
            svc[r["service_id"]] |= 1 << i
        else:
            svc[r["service_id"]] &= ~(1 << i)

# --- linky
routes = {}
route_list = []
for r in rd("routes.txt"):
    routes[r["route_id"]] = len(route_list)
    try:
        color = int(r["route_color"] or "888888", 16)
    except ValueError:
        color = 0x888888
    route_list.append((r["route_short_name"], int(r["route_type"]), color))

# --- spoje
trips = {}
for r in rd("trips.txt"):
    m = svc.get(r["service_id"], 0)
    if m == 0 or r["route_id"] not in routes:
        continue
    trips[r["trip_id"]] = (routes[r["route_id"]], r["trip_headsign"], r["trip_short_name"] or "", m)

# --- zastávky (jen ty, kde něco jezdí)
stop_rows = {r["stop_id"]: r for r in rd("stops.txt")}
st = defaultdict(list)
used = set()
for r in rd("stop_times.txt"):
    if r["trip_id"] not in trips:
        continue
    flags = (1 if r["pickup_type"] == "1" else 0) | (2 if r["drop_off_type"] == "1" else 0)
    st[r["trip_id"]].append((int(r["stop_sequence"]), r["stop_id"], tsec(r["arrival_time"]), tsec(r["departure_time"]), flags))
    used.add(r["stop_id"])

stop_ids = sorted(used)
stop_idx = {s: i for i, s in enumerate(stop_ids)}

# skupiny podle názvu
group_of = {}
groups = []
gmembers = defaultdict(list)
for s in stop_ids:
    name = stop_rows[s]["stop_name"]
    gmembers[name].append(s)
for name in sorted(gmembers):
    gi = len(groups)
    ms = gmembers[name]
    lat = sum(float(stop_rows[s]["stop_lat"]) for s in ms) / len(ms)
    lon = sum(float(stop_rows[s]["stop_lon"]) for s in ms) / len(ms)
    groups.append((name, lat, lon))
    for s in ms:
        group_of[s] = gi

# minimální přestup na stejné zastávce
self_tr = defaultdict(lambda: 60)
for r in rd("transfers.txt"):
    if r["from_stop_id"] == r["to_stop_id"] and r["from_stop_id"] in stop_idx and not r["from_trip_id"] and r["min_transfer_time"]:
        self_tr[r["from_stop_id"]] = max(int(r["min_transfer_time"]), 0)

# --- pěší přesuny (do 450 m, mřížka)
def dist(a, b):
    la1, lo1 = math.radians(a[0]), math.radians(a[1])
    la2, lo2 = math.radians(b[0]), math.radians(b[1])
    x = (lo2 - lo1) * math.cos((la1 + la2) / 2)
    y = la2 - la1
    return math.hypot(x, y) * 6371000

coords = [(float(stop_rows[s]["stop_lat"]), float(stop_rows[s]["stop_lon"])) for s in stop_ids]
cell = defaultdict(list)
CS = 0.005
for i, c in enumerate(coords):
    cell[(int(c[0] / CS), int(c[1] / CS))].append(i)
MAXD = 450
foot = [[] for _ in stop_ids]
for i, c in enumerate(coords):
    cx, cy = int(c[0] / CS), int(c[1] / CS)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for j in cell.get((cx + dx, cy + dy), ()):
                if j == i:
                    continue
                d = dist(c, coords[j])
                same = group_of[stop_ids[i]] == group_of[stop_ids[j]]
                if d <= MAXD or (same and d <= 1500):
                    secs = int(d * 1.3 / 1.2) + (60 if not same else 30)
                    foot[i].append((j, min(secs, 65000)))

# --- vzory
pat = defaultdict(list)
for tid, rows in st.items():
    rows.sort()
    ri, head, short, mask = trips[tid]
    key = (ri, tuple(stop_idx[r[1]] for r in rows), tuple(r[4] for r in rows))
    pat[key].append((rows[0][3], tid, head, short, mask, [r[3] // 60 for r in rows], [min(255, max(0, r[3] // 60 - r[2] // 60)) for r in rows]))

patterns = []
for (ri, stops, flags), tl in pat.items():
    tl.sort(key=lambda t: t[0])
    subs = []  # rozdělení tak, aby se spoje uvnitř vzoru nepředjížděly
    for t in tl:
        for sb in subs:
            last = sb[-1][5]
            if all(a <= b for a, b in zip(last, t[5])):
                sb.append(t)
                break
        else:
            subs.append([t])
    for sb in subs:
        head = max(set(x[2] for x in sb), key=lambda h: sum(1 for x in sb if x[2] == h))
        patterns.append((ri, head, stops, flags, sb))

# --- zápis
buf = io.BytesIO()
w = buf.write
def utf(s):
    b = s.encode("utf-8")
    w(struct.pack(">H", len(b)))
    w(b)
w(b"PIDT"); w(struct.pack(">H", 1))
w(struct.pack(">iBq", int(base.strftime("%Y%m%d")), DAYS, int(time.time() * 1000)))
w(struct.pack(">i", len(groups)))
for name, lat, lon in groups:
    utf(name); w(struct.pack(">ff", lat, lon))
w(struct.pack(">i", len(stop_ids)))
for i, s in enumerate(stop_ids):
    r = stop_rows[s]
    utf(s); w(struct.pack(">iff", group_of[s], coords[i][0], coords[i][1])); utf(r.get("platform_code") or "")
    w(struct.pack(">H", min(self_tr[s], 65000)))
w(struct.pack(">i", len(route_list)))
for name, typ, color in route_list:
    utf(name); w(struct.pack(">Bi", typ, color))
for lst in foot:
    w(struct.pack(">H", len(lst)))
    for j, secs in lst:
        w(struct.pack(">iH", j, secs))
w(struct.pack(">i", len(patterns)))
nst = 0
for ri, head, stops, flags, sb in patterns:
    w(struct.pack(">i", ri)); utf(head); w(struct.pack(">H", len(stops)))
    w(struct.pack(">%di" % len(stops), *stops))
    w(bytes(flags))
    w(struct.pack(">i", len(sb)))
    for t in sb:
        utf(t[1]); utf(t[3]); w(struct.pack(">i", t[4]))
        w(struct.pack(">%dH" % len(t[5]), *t[5]))
        w(bytes(t[6]))
        nst += len(t[5])
with gzip.open(out, "wb", compresslevel=9) as f:
    f.write(buf.getvalue())
print(f"base {base}, groups {len(groups)}, stops {len(stop_ids)}, routes {len(route_list)}, patterns {len(patterns)}, "
      f"trips {sum(len(p[4]) for p in patterns)}, stop events {nst}, foot {sum(len(f) for f in foot)}, "
      f"raw {len(buf.getvalue())/1e6:.1f} MB, gz {os.path.getsize(out)/1e6:.1f} MB")
