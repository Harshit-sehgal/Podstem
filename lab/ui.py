"""find <text>: prints the centre of the node with that text. frames <name> <seconds>: sums up gfxinfo framestats.
trace <name>: sums up the main thread's sections in an atrace of a cold start."""
import collections, re, sys, xml.etree.ElementTree as ET

def find(text):
    raw = sys.stdin.read()
    for node in ET.fromstring(raw[raw.index("<?xml"):raw.rindex(">") + 1]).iter("node"):
        if text in (node.get("text"), node.get("content-desc")):
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
            # the last strip of the screen belongs to the navigation bar
            if y2 - y1 > 10 and y2 < 2250 and y1 > 150:
                print((x1 + x2) // 2, (y1 + y2) // 2)
                return
    sys.exit(1)

def frames(name, seconds):
    raw = sys.stdin.read()
    total = re.search(r"Total frames rendered: (\d+)", raw)
    if total:
        print(f"{name}.frames_per_s {int(total[1]) / float(seconds):.1f}")
    times, header = [], None
    for line in raw.splitlines():
        cells = line.strip().rstrip(",").split(",")
        if cells[0] == "Flags":
            header = cells
        elif header and len(cells) >= len(header) and cells[0].isdigit():
            row = dict(zip(header, map(int, cells)))
            if row["FrameCompleted"] > row["IntendedVsync"] > 0:
                times.append((row["FrameCompleted"] - row["IntendedVsync"]) / 1e6)
    if times:
        times.sort()
        print(f"{name}.frame_median_ms {times[len(times) // 2]:.1f}")
        print(f"{name}.frame_worst_ms {times[-1]:.1f}")

def trace(name):
    """ftrace text: 'comm-tid (tgid) [cpu] flags time: tracing_mark_write: B|pid|section'"""
    line_re = re.compile(r"-(\d+)\s+(?:\(\s*[\d-]+\)\s+)?\[\d+\].*?\s(\d+\.\d+): tracing_mark_write: ([BE])(?:\|(\d+))?(?:\|(.*))?")
    events = [m.groups() for m in map(line_re.search, sys.stdin) if m]
    pid = next((p for _, _, kind, p, s in events if kind == "B" and s and s.startswith("bindApplication")), None)
    if not pid:
        print(f"{name}.no_bindApplication 1")
        return
    stack, total, count, first = [], collections.Counter(), collections.Counter(), None
    for tid, time, kind, _, section in events:
        if tid != pid:
            continue
        time = float(time) * 1000
        first = first or time
        if kind == "B":
            stack.append((re.sub(r"[^A-Za-z0-9_.:#$/-]+", "_", re.sub(r"\d{3,}", "N", section or "?"))[:70], time))
        elif stack:
            section, start = stack.pop()
            if section not in [s for s, _ in stack]:  # don't count recursion twice
                total[section] += time - start
            count[section] += 1
    for section, ms in total.most_common(30):
        if ms >= 2:
            print(f"{name}.main.{section}.x{count[section]} {ms:.1f}")

globals()[sys.argv[1]](*sys.argv[2:])
