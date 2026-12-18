"""Compile ArrowCheck into a temporary dex jar and run it on an attached device.

Usage: python v2/tests/check-device.py path/to/pulled/maps-base.apk --serial SERIAL
"""
import argparse
import os
import re
import secrets
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TESTS = Path(__file__).resolve().parent
NAMES = (
    "ic_straight", "ic_depart", "ic_turn_right", "ic_turn_slight_right",
    "ic_turn_sharp_right", "ic_u_turn", "ic_merge_slight_right", "ic_merge_right",
    "ic_merge", "ic_roundabout_sharp_right", "ic_roundabout_right",
    "ic_roundabout_slight_right", "ic_roundabout_straight",
    "ic_roundabout_slight_left", "ic_roundabout_left", "ic_roundabout_sharp_left",
    "ic_roundabout_u_turn", "ic_roundabout", "ic_roundabout_exit",
)


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("maps_apk", type=Path, help="locally pulled Maps base.apk")
    parser.add_argument("--serial", required=True, help="adb device serial")
    parser.add_argument("--independent", action="store_true",
                        help="render SVG test inputs to PNG with locally installed PyMuPDF")
    args = parser.parse_args()
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "AppData/Local/Android/Sdk"))
    jdk = Path(os.environ.get("JAVA_HOME", r"C:\Program Files\Android\Android Studio\jbr")) / "bin"
    bt = sdk / "build-tools/36.0.0"
    android = sdk / "platforms/android-34/android.jar"
    names = set(NAMES)
    dump = subprocess.run([str(bt / "aapt2.exe"), "dump", "resources", str(args.maps_apk)],
                          check=True, capture_output=True).stdout.decode("utf-8")
    found = {}
    for resource_id, name, entry in re.findall(
            r"resource (0x\w+) raw/(ic_\w+)\s+\(\) \(file\) (\S+)", dump):
        if name in names:
            found[name] = entry
    missing = names - found.keys()
    if missing:
        raise SystemExit("Missing Maps raw resources in aapt2 dump: " + ", ".join(sorted(missing)))

    remote = "/data/local/tmp/unbajaj-arrowcheck-" + secrets.token_hex(8) + ".jar"
    with tempfile.TemporaryDirectory() as temp:
        temp = Path(temp)
        classes = temp / "classes"
        classes.mkdir()
        run(jdk / "javac.exe", "--release", "8", "-Xlint:-options", "-encoding", "UTF-8",
            "-classpath", android, "-d", classes, ROOT / "Arrows.java", ROOT / "Svg.java",
            TESTS / "ArrowCheck.java")
        run(jdk / "java.exe", "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8",
            "--min-api", "33", "--lib", android, "--output", temp, *classes.rglob("*.class"))
        jar = temp / "arrowcheck.jar"
        with zipfile.ZipFile(args.maps_apk) as apk, zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as out:
            out.write(temp / "classes.dex", "classes.dex")
            for name, entry in found.items():
                svg = apk.read(entry)
                out.writestr(name + ".svg", svg)
                if args.independent:
                    import pymupdf
                    doc = pymupdf.open(stream=svg, filetype="svg")
                    try:
                        page = doc[0]
                        rect = page.rect
                        for size in (101, 135):
                            pix = page.get_pixmap(
                                matrix=pymupdf.Matrix(size / rect.width, size / rect.height),
                                alpha=True)
                            out.writestr(name + "_" + str(size) + ".png", pix.tobytes("png"))
                    finally:
                        doc.close()
        try:
            run("adb", "-s", args.serial, "push", jar, remote)
            run("adb", "-s", args.serial, "shell", "chmod", "444", remote)
            run("adb", "-s", args.serial, "shell", "CLASSPATH=" + remote,
                "app_process", "/system/bin", "unbajaj.ArrowCheck")
        finally:
            subprocess.run(["adb", "-s", args.serial, "shell", "rm", "-f", remote], check=False)


if __name__ == "__main__":
    main()
