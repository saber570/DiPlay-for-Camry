#!/usr/bin/env python3
"""Build the production crypto JNI on the host and check it against the JDK AEAD provider."""
from pathlib import Path
import os
import platform
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
CPP = ROOT / "pioneer-adapter/src/main/cpp"
HARNESS = ROOT / "pioneer-adapter/src/test/jni/com/shilapi/xcertplay/pioneer/PioneerNativeCrypto.java"


def main():
    java = os.environ.get("JAVA_HOME")
    if not java and platform.system() == "Darwin":
        java = subprocess.check_output(["/usr/libexec/java_home"], text=True).strip()
    if not java:
        java = str(Path(shutil.which("javac")).resolve().parent.parent)
    jdk = Path(java)
    darwin = platform.system() == "Darwin"
    with tempfile.TemporaryDirectory(prefix="diplay-crypto-") as temporary:
        out = Path(temporary)
        library = out / ("libpioneer_crypto.dylib" if darwin else "libpioneer_crypto.so")
        subprocess.run([
            "clang", "-std=c11", "-O2", "-Wall", "-Wextra", "-Werror", "-fPIC", "-pthread",
            "-dynamiclib" if darwin else "-shared",
            "-I" + str(jdk / "include"), "-I" + str(jdk / "include" / ("darwin" if darwin else "linux")),
            "-I" + str(CPP / "vendor/monocypher"), str(CPP / "pioneer_crypto.c"),
            str(CPP / "vendor/monocypher/monocypher.c"), "-o", str(library),
        ], check=True)
        subprocess.run([str(jdk / "bin/javac"), "-d", str(out), str(HARNESS)], check=True)
        subprocess.run([str(jdk / "bin/java"), "--enable-native-access=ALL-UNNAMED", "-Xcheck:jni", "-cp", str(out),
                        "com.shilapi.xcertplay.pioneer.PioneerNativeCrypto", str(library)], check=True)


if __name__ == "__main__":
    main()
