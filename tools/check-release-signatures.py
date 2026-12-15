#!/usr/bin/env python3
"""Fails when R8 erased a type from a Retrofit method's generic signature in a release APK.

Retrofit reads the response type of `suspend fun x(): List<Foo>` from the method's generic signature. When R8
removes a class (only reflection creates it), it rewrites that type to Object and the call fails before it is
sent: "Unable to create converter for class java.lang.Object". See app/proguard-rules.pro and docs/mistakes.md.

    tools/check-release-signatures.py app/build/outputs/apk/release/app-release.apk \
        app/build/outputs/mapping/release/mapping.txt

Needs dexdump from the Android SDK build-tools (ANDROID_HOME or ANDROID_SDK_ROOT).
"""
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

HTTP_ANNOTATIONS = ["GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "HTTP"]
ERASED = re.compile(r"<[-+]?Ljava/lang/Object;")


def dexdump_path() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        sys.exit("ANDROID_HOME is not set")
    tools = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "dexdump")))
    if not tools:
        sys.exit(f"no dexdump under {sdk}/build-tools")
    return tools[-1]


def descriptor(name: str) -> str:
    return "L" + name.replace(".", "/") + ";"


def read_mapping(path: str) -> tuple[dict[str, str], dict[str, str], dict[tuple[str, str], str]]:
    """Original -> obfuscated class names, obfuscated descriptor -> original name, (descriptor, method) -> name."""
    forward, backward, methods = {}, {}, {}
    current = None
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or " -> " not in line:
                continue
            if not line.startswith(" "):
                original, obfuscated = line.rstrip().rstrip(":").split(" -> ")
                forward[original] = obfuscated
                current = descriptor(obfuscated)
                backward[current] = original
                continue
            member = re.match(r"\s+(?:\d+:\d+:)?\S+ (\w+)\(.*\)(?::\d+:\d+)? -> (\w+)$", line.rstrip())
            if member and current:
                methods.setdefault((current, member.group(2)), member.group(1))
    return forward, backward, methods


def method_blocks(dump: str):
    """Yields (class descriptor, method name, annotation lines) for every method that has annotations."""
    # dexdump prints a class's annotation blocks ("Class #N annotations:") before its descriptor.
    pending = []
    method, lines = None, []
    for line in dump.splitlines():
        starts_block = line.startswith(("Annotations on", "Class #", "#"))
        if starts_block and method:
            pending.append((method, lines))
            method, lines = None, []
        if line.startswith("Annotations on method #") and not line.rstrip().endswith("parameters"):
            method = line.split("'")[1]
        elif method and not starts_block:
            lines.append(line)
        match = re.match(r"\s+Class descriptor\s+:\s+'([^']+)'", line)
        if match:
            for name, block in pending:
                yield match.group(1), name, block
            pending = []


def main() -> None:
    apk, mapping = sys.argv[1], sys.argv[2]
    forward, backward, methods = read_mapping(mapping)
    http = {descriptor(forward.get(f"retrofit2.http.{a}", f"retrofit2.http.{a}")) for a in HTTP_ANNOTATIONS}
    dexdump = dexdump_path()

    checked, problems = 0, []
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as zf:
        for entry in zf.namelist():
            if not re.fullmatch(r"classes\d*\.dex", entry):
                continue
            path = zf.extract(entry, tmp)
            dump = subprocess.run([dexdump, "-a", path], capture_output=True, check=True).stdout.decode("utf-8", "replace")
            for cls, name, block in method_blocks(dump):
                if not any(f" {d} " in line or line.rstrip().endswith(f" {d}") for d in http for line in block):
                    continue
                checked += 1
                where = f"{backward.get(cls, cls)}.{methods.get((cls, name), name)}"
                signature = next((line for line in block if "Ldalvik/annotation/Signature;" in line), None)
                if signature is None:
                    problems.append(f"{where}: no generic signature")
                    continue
                text = "".join(re.findall(r'"([^"]*)"', signature))
                if ERASED.search(text):
                    problems.append(f"{where}  {text}")

    if checked == 0:
        sys.exit("found no Retrofit methods; is the mapping file from this APK?")
    if problems:
        print(f"{len(problems)} of {checked} Retrofit methods lost a type to R8:")
        print("\n".join(f"  {p}" for p in problems))
        sys.exit(1)
    print(f"{checked} Retrofit methods keep their generic types")


if __name__ == "__main__":
    main()
