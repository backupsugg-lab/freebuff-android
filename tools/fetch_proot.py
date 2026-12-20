#!/usr/bin/env python3
"""Download proot (+ its libraries, loader) for aarch64 Android from the Termux apt repo into app assets."""
import os, subprocess, sys, tarfile, urllib.request, shutil, tempfile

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

def unpack(pkg):
    tmp = tempfile.mkdtemp()
    p = os.path.join(tmp, "x.deb")
    open(p, "wb").write(get(BASE + pk[pkg]["Filename"]))
    subprocess.check_call(["ar", "x", p], cwd=tmp)
    dt = [f for f in os.listdir(tmp) if f.startswith("data.tar")][0]
    with tarfile.open(os.path.join(tmp, dt)) as t:
        t.extractall(os.path.join(tmp, "d"))
    return os.path.join(tmp, "d/data/data/com.termux/files/usr")

shutil.rmtree(OUT, ignore_errors=True)
os.makedirs(os.path.join(OUT, "lib"), exist_ok=True)

root = unpack("proot")
for src, dst in [("bin/proot", "bin/proot"), ("libexec/proot/loader", "libexec/proot/loader")]:
    d = os.path.join(OUT, dst)
    os.makedirs(os.path.dirname(d), exist_ok=True)
    shutil.copyfile(os.path.realpath(os.path.join(root, src)), d)
    print("proot", src, "->", d)

# Libraries proot needs (everything except the Android system libs)
for pkg in ["libtalloc", "libandroid-shmem"]:
    if pkg not in pk:
        print("package not found in Termux repo:", pkg); sys.exit(1)
    libdir = os.path.join(unpack(pkg), "lib")
    for f in os.listdir(libdir):
        if ".so" in f:
            shutil.copyfile(os.path.realpath(os.path.join(libdir, f)), os.path.join(OUT, "lib", f))
            print(pkg, f)

# Make sure the soname files exist
libs = os.listdir(os.path.join(OUT, "lib"))
if "libtalloc.so.2" not in libs:
    src = [f for f in libs if f.startswith("libtalloc.so")][0]
    shutil.copyfile(os.path.join(OUT, "lib", src), os.path.join(OUT, "lib", "libtalloc.so.2"))

def needed(path):
    out = subprocess.check_output(["readelf", "-d", path]).decode()
    return [l.split("[")[1].rstrip("]") for l in out.splitlines() if "NEEDED" in l]

system = {"libc.so", "libdl.so", "libm.so", "liblog.so"}
have = set(os.listdir(os.path.join(OUT, "lib")))
bad = False
for path in [os.path.join(OUT, "bin/proot")] + [os.path.join(OUT, "lib", f) for f in have]:
    n = needed(path)
    print(os.path.basename(path), "NEEDED:", n)
    for x in n:
        if x not in system and x not in have:
            print("MISSING dependency:", x, "for", path)
            bad = True
if bad:
    sys.exit(1)
print("proot bundle OK")
