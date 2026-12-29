"""Drives the real app on an emulator: taps every tab, swipes, re-opens pages, and saves screenshots. Fails on a crash or a wrong screen."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
PKG = "com.attendance.tracker"
os.makedirs("shots", exist_ok=True)
bad = []

def adb(*a, inp=None, check=False):
    return subprocess.run(["adb", *a], input=inp, capture_output=True, text=True, errors="replace", check=check).stdout

def nodes():
    for _ in range(6):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        x = adb("exec-out", "cat", "/sdcard/u.xml")
        try: return list(ET.fromstring(x).iter("node"))
        except ET.ParseError: time.sleep(1)
    return []

def texts():
    return [n.get("text") or n.get("content-desc") for n in nodes() if n.get("text") or n.get("content-desc")]

def tap(label, last=False, required=True):
    hits = [n for n in nodes() if label in (n.get("text"), n.get("content-desc"))]
    if not hits:
        if required: bad.append(f"could not find '{label}' to tap; on screen: {texts()[:25]}")
        return False
    b = list(map(int, re.findall(r"\d+", (hits[-1] if last else hits[0]).get("bounds"))))
    adb("shell", "input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2))
    return True

def alive(step):
    pid = adb("shell", "pidof", PKG).strip()
    print(f"     [{step}] process {pid or 'GONE'}")
    return pid

def shot(name):
    with open(f"shots/{name}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)

def expect(label, step):
    for _ in range(5):
        t = texts()
        if any(label == x or label in x for x in t): print("ok  ", step); return True
        time.sleep(1)
    bad.append(f"{step}: '{label}' is not on screen; saw {t[:25]}"); print("FAIL", step); return False

def absent(label, step):
    t = texts()
    if any(label == x for x in t): bad.append(f"{step}: '{label}' should be gone"); print("FAIL", step)
    else: print("ok  ", step)

def swipe(x1, y1, x2, y2, ms=250):
    adb("shell", "input", "swipe", *(str(int(v)) for v in (x1, y1, x2, y2, ms))); time.sleep(1.5)

for p in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "POST_NOTIFICATIONS"):
    adb("shell", "pm", "grant", PKG, "android.permission." + p)
adb("shell", "dumpsys", "deviceidle", "whitelist", "+" + PKG)
adb("shell", "settings", "put", "secure", "location_mode", "3")
office = '{&quot;name&quot;:&quot;Test office&quot;,&quot;lat&quot;:17.44,&quot;lng&quot;:78.38,&quot;r&quot;:80,&quot;poly&quot;:[],&quot;gates&quot;:[]}'
def prefs(name, body):
    adb("shell", "run-as", PKG, "sh", "-c", f"'mkdir -p shared_prefs && cat > shared_prefs/{name}.xml'",
        inp=f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>{body}</map>')
prefs("welcome", '<boolean name="done" value="true" />')
prefs("attendance_settings", f'<string name="office">{office}</string><boolean name="onboarded" value="true" />')

adb("logcat", "-c")
system = adb("shell", "pidof", "system_server").strip()
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.ui.MainActivity"); time.sleep(8)
for _ in range(3):   # permission page, if anything is still pending
    if not (tap("All set — continue", required=False) or tap("Continue", required=False)): break
    time.sleep(2)
w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
shot("01-today"); expect("NET", "Today opens")
# The greeting changes with the time of day; it marks the very top of Today.
TOP = next((t for t in texts() if t == "Hello" or t.startswith("Good ")), None)
if not TOP: bad.append(f"no greeting at the top of Today: {texts()[:12]}"); TOP = "Hello"
jobs = adb("shell", "dumpsys", "jobscheduler", PKG)
heads = [l.strip() for l in jobs.splitlines() if l.strip().startswith("JOB ") and PKG in l]
print("background jobs:"); print("\n".join("  " + l[:200] for l in heads[:8]))
work = [l for l in heads if "androidx.work" in l]
if not work: bad.append("no background (WorkManager) job is scheduled")
for l in work:   # run each one now instead of waiting 15 minutes
    m = re.search(r"u\d+a\d+/(\d+)", l)
    if not m: continue
    for ns in (["-n", "androidx.work.systemjobscheduler"], []):
        print("  run:", adb("shell", "cmd", "jobscheduler", "run", "-f", *ns, PKG, m.group(1)).strip()[:160])
time.sleep(4)
done = [l for l in adb("logcat", "-d").splitlines() if "WM-WorkerWrapper" in l and PKG in l]
if not heads: print(jobs[:1500])
print("\n".join("  " + l[:220] for l in done[-6:]))
if not any("SUCCESS" in l and PKG in l for l in done): bad.append("no background job finished successfully")
adb("shell", "dumpsys", "gfxinfo", PKG, "reset")

tap("History", last=True); time.sleep(2); shot("02-history"); expect("Calendar", "tap History")
tap("Days"); time.sleep(2); shot("03-history-days")
if tap(time.strftime("%-d %b %Y"), required=False):
    time.sleep(2); shot("03b-day-open"); expect("Missed punch", "a day row opens into its card")
tap("Insights", last=True); time.sleep(3); shot("04-insights"); expect("Date range", "tap Insights")
tap("Salary", last=True); time.sleep(3); shot("05-salary"); expect("salary", "tap Salary")
tap("Today", last=True); time.sleep(2); expect("NET", "tap Today (from the far side)")

swipe(w*.85, h*.45, w*.15, h*.45); expect("Calendar", "swipe Today to History"); shot("06-swiped-history")
swipe(w*.60, h*.45, w*.45, h*.45, 700); expect("Calendar", "a small drag springs back to History")
swipe(w*.15, h*.45, w*.85, h*.45); expect("NET", "swipe back to Today")

expect(TOP, "Today starts at the top")
swipe(w*.5, h*.7, w*.5, h*.25); swipe(w*.5, h*.7, w*.5, h*.25); absent(TOP, "Today scrolled down"); shot("06b-scrolled")
tap("History", last=True); time.sleep(2); tap("Today", last=True); time.sleep(2); absent(TOP, "Today keeps its place after a visit to History")
tap("Today", last=True); time.sleep(2); expect(TOP, "tapping Today again returns to the top")

tap("Settings", last=True); time.sleep(3); shot("07-settings")
home = texts(); rows = [t for t in home if t not in ("Settings", "Today", "History", "Insights", "Salary")]
print("settings home:", home[:40])
for label in ("Work", "Punch", "Notif", "App", "Data"):
    hit = next((t for t in home if t.lower().startswith(label.lower())), None)
    if hit: print("opening", hit); tap(hit); break
alive("before opening"); time.sleep(2); alive("after opening"); shot("08-settings-inner"); print("inner:", texts()[:12]); alive("after reading")
swipe(w*.15, h*.45, w*.85, h*.45); shot("09-inner-swipe-locked")
adb("shell", "input", "keyevent", "4"); time.sleep(2); shot("10-settings-back")
if set(texts()) & set(rows[:6]) == set(): bad.append("Back from an inner Settings page did not return to the Settings home")
adb("shell", "input", "keyevent", "4"); time.sleep(2); expect("NET", "Back from Settings goes to Today")

for t in ("History", "Insights", "Salary", "Settings", "Today", "Salary", "History", "Today"):   # quick changes of mind
    tap(t, last=True, required=False)
time.sleep(2); shot("11-after-fast-taps"); expect("NET", "fast tab changes end on Today, not blank")

adb("shell", "cmd", "uimode", "night", "yes"); time.sleep(4); shot("12-dark-today")
tap("History", last=True); time.sleep(2); shot("13-dark-history")
gfx = adb("shell", "dumpsys", "gfxinfo", PKG)
print("\n".join(l for l in gfx.splitlines() if re.search(r"Total frames|Janky frames:|percentile", l))[:700])
full = adb("logcat", "-d", "-b", "all")
hits = [l for l in full.splitlines() if re.search(r"FATAL|ANR in|am_kill|am_crash|am_proc_died|am_anr|has died|Force removing|lowmemorykiller|tombstone|Fatal signal|StackOverflow|OutOfMemory", l)]
print("process log:"); print("\n".join(l[:260] for l in hits[-25:]))
log = adb("logcat", "-d", "-b", "crash")
if "FATAL EXCEPTION" in log and PKG in log: bad.append("CRASH:\n" + log[-3500:])
try:
    import base64, glob, io
    from PIL import Image
    fs = sorted(glob.glob("shots/*.png")); im = [Image.open(f).convert("RGB").resize((324, 720)) for f in fs]
    cols = 7; sheet = Image.new("RGB", (330 * cols, 726 * -(-len(im) // cols)), "red")
    for i, x in enumerate(im): sheet.paste(x, (330 * (i % cols), 726 * (i // cols)))
    b = io.BytesIO(); sheet.save(b, "WEBP", quality=60); e = base64.b64encode(b.getvalue()).decode()
    for i in range(0, len(e), 4000): print("SHEET:" + e[i:i+4000])
except Exception as x: print("no sheet:", x)
if adb("shell", "pidof", "system_server").strip() != system: bad.append("EMULATOR RESTARTED: Android itself restarted during the run, so this result does not count; run it again")
print(f"\n{len(bad)} problems"); print("\n".join("- " + b for b in bad))
sys.exit(1 if bad else 0)
