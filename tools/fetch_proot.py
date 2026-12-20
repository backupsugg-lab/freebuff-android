#!/usr/bin/env python3
"""Download proot (+libtalloc, loader) for aarch64 Android from the Termux apt repo into app assets."""
import io, os, subprocess, sys, tarfile, urllib.request, shutil, tempfile

BASE = "https://packages.termux.dev/apt/termux-main/"
INDEX = BASE + "dists/stable/main/binary-aarch64/Packages"
OUT = sys.argv[1]  # e.g. app/src/main/assets/proot

def get(url):
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read()

pk = {}
for block in get(INDEX).decode().split("\n\n"):
    d = dict(l.split(": ", 1) for l in block.splitlines() if ": " in l and not l.startswith(" "))
    if "Package" in d:
        pk[d["Package"]] = d

def extract(pkg, wanted):
    fn = pk[pkg]["Filename"]
    data = get(BASE + fn)
    tmp = tempfile.mkdtemp()
    p = os.path.join(tmp, "x.deb")
    open(p, "wb").write(data)
    subprocess.check_call(["ar", "x", p], cwd=tmp)
    dt = [f for f in os.listdir(tmp) if f.startswith("data.tar")][0]
    with tarfile.open(os.path.join(tmp, dt)) as t:
        t.extractall(os.path.join(tmp, "d"))
    root = os.path.join(tmp, "d/data/data/com.termux/files/usr")
    for src, dst in wanted:
        s = os.path.join(root, src)
        d = os.path.join(OUT, dst)
        os.makedirs(os.path.dirname(d), exist_ok=True)
        shutil.copyfile(os.path.realpath(s), d)   # follow symlinks
        print("  ", pkg, src, "->", d)

shutil.rmtree(OUT, ignore_errors=True)
extract("proot", [("bin/proot", "bin/proot"), ("libexec/proot/loader", "libexec/proot/loader")])
tal = pk["libtalloc"]["Filename"]
# libtalloc: grab whatever .so it ships
data = get(BASE + tal)
tmp = tempfile.mkdtemp(); p = os.path.join(tmp, "t.deb"); open(p, "wb").write(data)
subprocess.check_call(["ar", "x", p], cwd=tmp)
dt = [f for f in os.listdir(tmp) if f.startswith("data.tar")][0]
with tarfile.open(os.path.join(tmp, dt)) as t:
    t.extractall(os.path.join(tmp, "d"))
libdir = os.path.join(tmp, "d/data/data/com.termux/files/usr/lib")
os.makedirs(os.path.join(OUT, "lib"), exist_ok=True)
for f in os.listdir(libdir):
    if f.startswith("libtalloc.so"):
        shutil.copyfile(os.path.realpath(os.path.join(libdir, f)), os.path.join(OUT, "lib", f))
        print("   libtalloc", f)

# verify dependencies: only bionic basics + talloc allowed
out = subprocess.check_output(["readelf", "-d", os.path.join(OUT, "bin/proot")]).decode()
needed = [l.split("[")[1].rstrip("]") for l in out.splitlines() if "NEEDED" in l]
print("proot NEEDED:", needed)
ok = {"libc.so", "libdl.so", "libm.so", "liblog.so", "libtalloc.so.2", "libtalloc.so"}
bad = [n for n in needed if n not in ok]
if bad:
    print("UNEXPECTED proot dependencies:", bad); sys.exit(1)
if not os.path.exists(os.path.join(OUT, "lib", "libtalloc.so.2")):
    # ensure the soname file exists
    for f in os.listdir(os.path.join(OUT, "lib")):
        shutil.copyfile(os.path.join(OUT, "lib", f), os.path.join(OUT, "lib", "libtalloc.so.2")); break
