#!/usr/bin/env python3
"""Build U-Mote's universal TV database from a Flipper-IRDB checkout.

Source data: https://github.com/Lucaslhm/Flipper-IRDB (CC0-1.0).
Only the curated TVs/ tree is read. Every remote and key is kept when its
protocol is supported; unsupported/invalid entries are counted and skipped.

Usage:
  python3 tools/build_universal_db.py --irdb /path/to/Flipper-IRDB \
      --out app/src/main/assets/universal_ir.tsv

The generated file is a tab-separated, line-oriented database. It deliberately
avoids JSON so the app and JVM tests need no parser dependency.
"""

import argparse
import collections
import glob
import os
import re
import sys

DEFAULT_COMMIT = "d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d"

PROTOCOL_LIMITS = {
    "NEC": (0xFF, 0xFF),
    "NECext": (0xFFFF, 0xFFFF),
    "NEC42": (0x1FFF, 0xFF),
    "NEC42ext": (0x3FFFFFF, 0xFFFF),
    "Samsung32": (0xFF, 0xFF),
    "RC5": (0x1F, 0x7F),
    "RC5X": (0x1F, 0x7F),
    "RC6": (0xFF, 0xFF),
    "SIRC": (0x1F, 0x7F),
    "SIRC15": (0xFF, 0x7F),
    "SIRC20": (0x1FFF, 0x7F),
    "Kaseikyo": (0xFFFFFFFF, 0xFFFF),
    "RCA": (0x0F, 0xFF),
    "Pioneer": (0xFF, 0xFF),
    "JVC": (0xFF, 0xFF),
}

# Canonical actions already understood by the app, plus aliases seen in IRDB.
ACTION_ALIASES = {}


def alias(action, *names):
    for name in names:
        ACTION_ALIASES[norm(name)] = action


def norm(text):
    text = text.lower().strip()
    text = re.sub(r"[^a-z0-9+]+", "_", text)
    return text.strip("_")


alias("power", "power", "on_off", "on/off", "pwr", "power_on", "power_off", "toggle_power")
alias("vol_up", "vol_up", "vol+", "volume_up", "volume+", "vol_up+")
alias("vol_down", "vol_dn", "vol_down", "vol-", "volume_down", "volume-")
alias("mute", "mute", "sound_mute", "muting")
alias("ch_up", "ch_next", "ch_up", "channel_up", "ch+", "prog_up", "program_up", "channel+")
alias("ch_down", "ch_prev", "ch_down", "channel_down", "ch-", "prog_down", "program_down", "channel-")
alias("up", "up", "cursor_up", "arrow_up")
alias("down", "down", "cursor_down", "arrow_down")
alias("left", "left", "cursor_left", "arrow_left")
alias("right", "right", "cursor_right", "arrow_right")
# Universal maps usually expose one confirm key; the main pad's OK must work.
alias("ok", "ok", "okay", "dpad_center", "center", "enter", "confirm", "select")
alias("back", "back", "return", "go_back", "previous_menu")
alias("exit", "exit", "quit", "cancel", "close")
alias("menu", "menu", "main_menu")
alias("home", "home", "smart_hub", "smarthub", "smart_home", "home_menu")
alias("source", "source", "input", "input_source", "source_input", "tv_input", "av_input")
alias("info", "info", "display", "status", "information", "osd")
alias("epg", "guide", "epg", "program_guide", "tv_guide", "epg_guide")
alias("settings", "settings", "setup", "tools", "options", "option", "preferences", "configuration")
alias("subtitle", "cc", "captions", "subtitle", "subtitles", "closed_caption", "text_subtitle")
alias("teletext", "teletext", "text", "txt", "tele_text")
alias("aspect", "aspect", "wide", "format", "picture_size", "screen_size", "zoom")
alias("sleep", "sleep", "sleep_timer", "off_timer")
alias("last_channel", "last", "last_channel", "pre_ch", "prev_ch", "previous_channel", "recall", "jump")
alias("play", "play", "resume")
alias("pause", "pause")
alias("play_pause", "play_pause", "play/pause", "pause_play")
alias("stop", "stop")
alias("rewind", "rewind", "rew", "fast_back", "fast_ba", "backward")
alias("fast_forward", "fast_forward", "forward", "fast_fwd", "fast_fo", "ff", "fwd", "fastforward")
alias("record", "record", "rec", "recording")
alias("red", "red", "r")
alias("green", "green", "g")
alias("yellow", "yellow", "y")
alias("blue", "blue", "b")
alias("netflix", "netflix")
alias("youtube", "youtube", "you_tube")
alias("hdmi", "hdmi", "hdmi1", "hdmi_1", "hdmi2", "hdmi_2", "hdmi3", "hdmi_3", "hdmi4", "hdmi_4")
alias("tv", "tv", "antenna", "aerial")
alias("video", "video", "av", "video_input", "composite")
alias("browser", "browser", "internet", "web")
alias("search", "search", "find")
alias("list", "list", "ch_list", "channel_list", "index")
alias("fav", "fav", "favorite", "favourites", "favorites", "fav_list")
alias("audio", "audio", "sound", "mts", "audio_mode", "sound_mode")
alias("picture_mode", "picture", "picture_mode", "pic_mode", "image_mode")
alias("qmenu", "qmenu", "quick_menu")
alias("eject", "eject")
alias("tv_vcr", "tv/vcr", "tv_vcr", "tv/video")
alias("prime_video", "prime_video", "prime", "amazon")
alias("disney_plus", "disney+", "disney_plus")
alias("hulu", "hulu")
alias("vudu", "vudu")
alias("apps", "apps", "applications", "smart")
alias("freeze", "freeze", "hold")
alias("help", "help")
alias("picture", "picture", "image")
alias("sound", "sound", "equalizer", "eq")
for i in range(10):
    alias("num_%d" % i, str(i), "key_%d" % i, "no_%d" % i, "number_%d" % i)

CANONICAL_LABELS = {
    "power": "Power", "vol_up": "Volume Up", "vol_down": "Volume Down", "mute": "Mute",
    "ch_up": "Channel Up", "ch_down": "Channel Down", "up": "Up", "down": "Down",
    "left": "Left", "right": "Right", "ok": "OK", "enter": "Enter", "back": "Back",
    "exit": "Exit", "menu": "Menu", "home": "Home", "source": "Source", "info": "Info",
    "epg": "Guide", "settings": "Settings", "subtitle": "Subtitles", "teletext": "Teletext",
    "aspect": "Aspect Ratio", "sleep": "Sleep", "last_channel": "Last Channel",
    "play": "Play", "pause": "Pause", "play_pause": "Play/Pause", "stop": "Stop",
    "rewind": "Rewind", "fast_forward": "Fast Forward", "record": "Record",
    "red": "Red", "green": "Green", "yellow": "Yellow", "blue": "Blue",
    "netflix": "Netflix", "youtube": "YouTube", "hdmi": "HDMI", "tv": "TV Input",
    "video": "AV Input", "browser": "Browser", "search": "Search", "list": "Channel List",
    "fav": "Favourites", "audio": "Audio", "picture_mode": "Picture Mode",
    "qmenu": "Quick Menu", "eject": "Eject", "tv_vcr": "TV / VCR",
    "prime_video": "Prime Video", "disney_plus": "Disney+", "hulu": "Hulu",
    "vudu": "Vudu", "apps": "Apps", "freeze": "Freeze", "help": "Help",
    "picture": "Picture", "sound": "Sound",
}
for _i in range(10):
    CANONICAL_LABELS["num_%d" % _i] = "Number %d" % _i


def humanize(name):
    text = name.replace("_", " ").strip()
    if not text:
        return "Button"
    words = text.split()
    return " ".join(w if w.isupper() or any(c.isdigit() for c in w) else w[:1].upper() + w[1:]
                    for w in words)


def parse_remote(path):
    entries = []
    cur = None
    for raw_line in open(path, errors="replace"):
        line = raw_line.strip()
        if line.startswith("name:"):
            if cur is not None:
                entries.append(cur)
            cur = {"name": line[5:].strip(), "type": "parsed", "protocol": None,
                   "address": 0, "command": 0, "frequency": 0, "data": []}
        elif cur is None:
            continue
        elif line.startswith("type:"):
            cur["type"] = line[5:].strip().lower()
        elif line.startswith("protocol:"):
            cur["protocol"] = line[9:].strip()
        elif line.startswith("address:"):
            cur["address"] = int_le(line[8:])
        elif line.startswith("command:"):
            cur["command"] = int_le(line[8:])
        elif line.startswith("frequency:"):
            cur["frequency"] = int(line[10:].strip())
        elif line.startswith("data:"):
            cur["data"].extend(int(x) for x in line[5:].split())
    if cur is not None:
        entries.append(cur)
    return entries


def int_le(text):
    value = 0
    for index, part in enumerate(text.split()):
        value |= (int(part, 16) & 0xFF) << (8 * index)
    return value


def clean_timings(values):
    """Drop zeros, merge equal-polarity neighbours, start on a mark."""
    out = []
    for value in values:
        if value <= 0:
            continue
        mark = len(out) % 2 == 0
        if not out:
            if not mark:
                continue
            out.append(value)
        elif (len(out) % 2 == 1) == mark:
            # Same polarity as the previous segment (odd index = space).
            out[-1] += value
        else:
            out.append(value)
    while out and len(out) % 2 == 0:
        out.pop()  # trim a trailing space; patterns must end on a mark
    return out


def humanize_brand(text):
    text = text.replace("_", " ").strip()
    return re.sub(r"(?<=[a-z])(?=[A-Z])", " ", text)


def slug(text):
    return re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-") or "remote"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--irdb", required=True, help="path to a Flipper-IRDB checkout")
    ap.add_argument("--out", required=True)
    ap.add_argument("--commit", default=DEFAULT_COMMIT)
    ap.add_argument("--verify-commit", action="store_true",
                    help="fail unless the checkout's git HEAD matches --commit")
    ap.add_argument("--check", action="store_true",
                    help="do not write; fail if --out differs from freshly generated output")
    args = ap.parse_args()

    if args.verify_commit:
        import subprocess
        try:
            head = subprocess.check_output(
                ["git", "-C", args.irdb, "rev-parse", "HEAD"], text=True).strip()
        except (OSError, subprocess.CalledProcessError) as exc:
            sys.exit("Cannot verify upstream commit: %s" % exc)
        if head != args.commit:
            sys.exit("Upstream commit mismatch: checkout is %s, expected %s"
                     % (head, args.commit))

    tv_root = os.path.join(args.irdb, "TVs")
    files = sorted(glob.glob(os.path.join(tv_root, "**", "*.ir"), recursive=True))
    if not files:
        sys.exit("No TVs/**/*.ir files under %s" % tv_root)

    rows = []
    stats = collections.Counter()
    skipped = collections.Counter()
    brands = set()

    for index, path in enumerate(files):
        rel = os.path.relpath(path, args.irdb).replace(os.sep, "/")
        parts = rel.split("/")
        if len(parts) < 3:
            continue
        brand = humanize_brand(parts[1])
        model = os.path.splitext(parts[2])[0].replace("_", " ").strip()
        brands.add(brand)
        remote_id = "%s-%s-%03d" % (slug(brand), slug(model), index)
        source = "Flipper-IRDB CC0-1.0, %s @ %s" % (rel, args.commit[:12])

        keys = []
        used_actions = set()
        for entry in parse_remote(path):
            name = entry["name"]
            action = ACTION_ALIASES.get(norm(name))
            if action is None:
                action = norm(name)
            if not action or action in used_actions:
                skipped["duplicate/blank"] += 1
                continue
            if entry["type"] == "parsed":
                protocol = entry["protocol"]
                if protocol not in PROTOCOL_LIMITS:
                    skipped["protocol:" + str(protocol)] += 1
                    continue
                max_addr, max_cmd = PROTOCOL_LIMITS[protocol]
                if not (0 <= entry["address"] <= max_addr and 0 <= entry["command"] <= max_cmd):
                    skipped["range:" + protocol] += 1
                    continue
                keys.append((action, CANONICAL_LABELS.get(action, humanize(name)),
                             protocol, entry["address"], entry["command"], 0, []))
            elif entry["type"] == "raw":
                timings = clean_timings(entry["data"])
                if len(timings) < 2 or sum(timings) >= 2_000_000:
                    skipped["raw invalid"] += 1
                    continue
                freq = entry["frequency"] or 38000
                keys.append((action, CANONICAL_LABELS.get(action, humanize(name)),
                             "RAW", 0, 0, freq, timings))
            else:
                skipped["type:" + entry["type"]] += 1
                continue
            used_actions.add(action)

        if not keys:
            skipped["empty remotes"] += 1
            continue

        rows.append(("R", remote_id, brand, model, model, source, str(len(keys))))
        for key in keys:
            action, label, protocol, address, command, frequency, timings = key
            raw = ",".join(str(x) for x in timings) if timings else "0"
            rows.append(("K", remote_id, action, label, protocol,
                         "%08X" % address, "%08X" % command, str(frequency), raw))
            stats[protocol] += 1

    lines = []
    lines.append("# U-Mote universal IR database\n")
    lines.append("# Source: Flipper-IRDB (CC0-1.0), commit %s\n" % args.commit)
    lines.append("# TV files: %d, brands: %d, remotes: %d\n" % (len(files), len(brands), sum(1 for r in rows if r[0] == "R")))
    lines.append("# Columns R: R id brand model label source keycount\n")
    lines.append("# Columns K: K id action label protocol address command frequency raw\n")
    for row in rows:
        lines.append("\t".join(row) + "\n")
    text = "".join(lines)

    if args.check:
        try:
            with open(args.out, encoding="utf-8", newline="") as current:
                existing = current.read()
        except OSError as exc:
            sys.exit("Cannot read %s: %s" % (args.out, exc))
        if existing != text:
            import difflib
            diff = list(difflib.unified_diff(
                existing.splitlines(), text.splitlines(),
                fromfile=args.out, tofile="freshly generated", n=1))
            print("\n".join(diff[:40]))
            print("Catalogue is not reproducible from this source.", file=sys.stderr)
            return 1
        print("catalogue matches source (%d remotes, %d keys)"
              % (sum(1 for r in rows if r[0] == "R"), sum(stats.values())))
        return 0

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    temp = args.out + ".tmp"
    with open(temp, "w", encoding="utf-8", newline="\n") as out:
        out.write(text)
    os.replace(temp, args.out)

    print("wrote %s" % args.out)
    print("files=%d brands=%d remotes=%d keys=%d" %
          (len(files), len(brands), sum(1 for r in rows if r[0] == "R"), sum(stats.values())))
    print("protocols:", dict(stats.most_common()))
    print("skipped:", dict(skipped.most_common()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
