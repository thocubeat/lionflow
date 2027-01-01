#!/usr/bin/env python3
"""Finds the newest simulator whose name is exactly the given pattern, and makes one when only the device type is there.
Prints SIM=<udid> for the workflow; what was chosen goes to the log. Used for the App Store's pictures (ios.yml)."""
import json, re, subprocess, sys

wanted = re.compile(sys.argv[1] + "$")


def simctl(*args):
    return subprocess.run(["xcrun", "simctl", *args], capture_output=True, text=True, timeout=300, check=True).stdout


def number(text):
    return tuple(int(n) for n in re.findall(r"\d+", text))


def log(text):
    print(text, file=sys.stderr)


runtimes = [r for r in json.loads(simctl("list", "runtimes", "-j"))["runtimes"] if r.get("isAvailable")]
log("systems: " + ", ".join(r["name"] for r in runtimes))
found = []
for runtime, devices in json.loads(simctl("list", "devices", "available", "-j"))["devices"].items():
    for d in devices:
        if wanted.match(d["name"]):
            found.append((number(runtime.rsplit(".", 1)[-1]), number(d["name"]), d["name"], d["udid"]))
if found:
    system, _, name, udid = max(found)
    log(f"chosen: {name}, system {'.'.join(map(str, system))}")
else:
    types = [t for t in json.loads(simctl("list", "devicetypes", "-j"))["devicetypes"] if wanted.match(t["name"])]
    if not types:
        log("no such device. There are: " + ", ".join(t["name"] for t in json.loads(simctl("list", "devicetypes", "-j"))["devicetypes"]))
        sys.exit(1)
    kind = max(types, key=lambda t: number(t["name"]))
    fits = [r for r in runtimes if any(t["identifier"] == kind["identifier"] for t in r.get("supportedDeviceTypes", []))]
    if not fits:
        log(f"no system here runs on {kind['name']}")
        sys.exit(1)
    runtime = max(fits, key=lambda r: number(r["version"]))
    udid = simctl("create", "store", kind["identifier"], runtime["identifier"]).strip()
    log(f"made: {kind['name']}, {runtime['name']}")
print(f"SIM={udid}")
