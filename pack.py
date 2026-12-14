import os
import sys
import zipfile

BASE_APK = sys.argv[1]
HOOK_DEX = sys.argv[2]
UI_DEX = sys.argv[3]
ASSETS_DIR = sys.argv[4]
OUT_APK = sys.argv[5]
XPOSED_INIT = b"io.github.etaflat.purge.HookEntry\n"

if os.path.exists(OUT_APK):
    os.remove(OUT_APK)

os.makedirs(os.path.dirname(os.path.abspath(OUT_APK)), exist_ok=True)

with zipfile.ZipFile(BASE_APK, "r") as base, zipfile.ZipFile(OUT_APK, "w") as out:
    for info in base.infolist():
        if info.filename.endswith("/"):
            continue
        zi = zipfile.ZipInfo(info.filename, date_time=(2026, 12, 5, 0, 0, 0))
        zi.compress_type = (
            zipfile.ZIP_STORED
            if info.filename in ("resources.arsc", "assets/xposed_init")
            else zipfile.ZIP_DEFLATED
        )
        out.writestr(zi, base.read(info.filename))

    for arcname, dex_path in (("classes.dex", HOOK_DEX), ("classes2.dex", UI_DEX)):
        if not os.path.isfile(dex_path):
            raise FileNotFoundError(dex_path)
        zi = zipfile.ZipInfo(arcname, date_time=(2026, 12, 5, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_DEFLATED
        with open(dex_path, "rb") as fh:
            out.writestr(zi, fh.read())

    zi = zipfile.ZipInfo("assets/xposed_init", date_time=(2026, 12, 5, 0, 0, 0))
    zi.compress_type = zipfile.ZIP_STORED
    out.writestr(zi, XPOSED_INIT)

    if os.path.isdir(ASSETS_DIR):
        for root, _, files in os.walk(ASSETS_DIR):
            for name in sorted(files):
                full = os.path.join(root, name)
                rel = os.path.relpath(full, ASSETS_DIR).replace(os.sep, "/")
                arc = f"assets/files/{rel}"
                zi = zipfile.ZipInfo(arc, date_time=(2026, 12, 5, 0, 0, 0))
                zi.compress_type = zipfile.ZIP_DEFLATED
                with open(full, "rb") as fh:
                    out.writestr(zi, fh.read())

print(f"Packed unsigned APK: {OUT_APK} ({os.path.getsize(OUT_APK)} bytes)")
