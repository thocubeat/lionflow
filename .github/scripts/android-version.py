#!/usr/bin/env python3
"""Prints the version number the iPhone app gets: the same as the Android app's ("1.4.20").

The Android number comes from the run number of the "Build APK" workflow (see "Version number" in build.yml; the
sum below must stay the same as there). On main it is the run made for this very commit: both apps go out together.
When a commit changed nothing for Android there is no such run, and the number is that of the newest Android build.
env: GH_TOKEN, GITHUB_REPOSITORY, GITHUB_SHA, GITHUB_REF_NAME
"""
import json, os, subprocess, sys, time

branch, sha = os.environ["GITHUB_REF_NAME"], os.environ["GITHUB_SHA"]


def runs(query):
    path = f"repos/{os.environ['GITHUB_REPOSITORY']}/actions/workflows/build.yml/runs?per_page=30{query}"
    out = subprocess.run(["gh", "api", path], capture_output=True, text=True)
    if out.returncode:
        print(out.stderr.strip(), file=sys.stderr)
        return []
    return json.loads(out.stdout)["workflow_runs"]


def newest(found):
    return max((r["run_number"] for r in found), default=None)


number = None
if branch == "main":
    # Both workflows start at the same push: the other one may need a moment to show up.
    for _ in range(12):
        number = newest([r for r in runs("&branch=main") if r["head_sha"] == sha and r["conclusion"] != "cancelled"])
        if number:
            break
        time.sleep(10)
    number = number or newest([r for r in runs("&branch=main") if r["conclusion"] in ("success", None)])
else:
    number = newest([r for r in runs("") if r["conclusion"] in ("success", None)])
if not number:
    sys.exit("could not find the Android app's version")
n = number - 38
version = f"1.{1 + n // 100}.{n % 100:02d}"
print(f"Android build {number}: {version}", file=sys.stderr)
print(version)
