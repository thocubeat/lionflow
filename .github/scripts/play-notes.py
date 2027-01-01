"""What's new on Google Play: a few short lines for every track (Google allows 500 characters).

play-notes.py <out> <last released commit, or "">
Writes <out>/whatsnew (internal test and production) and <out>/closed (the same, and that the app is public now).
The weekly release has its text in the head commit: its headline and first points. A test build lists the headlines of
what has changed in the Android app since the build before it.
"""
import os
import subprocess
import sys

LIMIT = 500
PUBLIC = "LionFlow is now public on Google Play: you can leave the test and get the public version there."


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True).stdout


def wanted(line):
    low = line.lower()
    return bool(line.strip()) and not low.startswith(("co-authored-by:", "claude-session:", "signed-off-by:", "[skip play]"))


def release(message):
    """The headline and up to three points."""
    lines = [l.strip() for l in message.split("\n") if wanted(l)]
    return lines[:1] + [l for l in lines[1:] if l.startswith("- ")][:3]


def since(last):
    """The headlines since the build before, the newest first, at most three."""
    try:
        found = git("log", "--no-merges", "--format=%s", f"{last}..HEAD", "--", ":/Android") if last else ""
    except subprocess.CalledProcessError:
        found = ""
    subjects = [s for s in found.split("\n") if wanted(s)] or [git("log", "-1", "--format=%s").strip()]
    return subjects if len(subjects) == 1 else ["- " + s for s in subjects[:3]]


def fit(lines, room):
    """Whole lines only; a first line that is too long by itself is cut."""
    out = []
    for l in lines:
        if len("\n".join(out + [l])) > room:
            break
        out.append(l)
    return "\n".join(out) or (lines[0][:room - 1] + "…" if lines else "Small fixes and improvements")


def write(folder, text):
    os.makedirs(folder, exist_ok=True)
    for lang in ("en-US", "en-GB"):
        with open(os.path.join(folder, "whatsnew-" + lang), "w", encoding="utf-8") as f:
            f.write(text)


if __name__ == "__main__":
    out, last = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else ""
    message = os.environ.get("MSG", "")
    lines = release(message) if message.strip() else since(last)
    write(os.path.join(out, "whatsnew"), fit(lines, LIMIT))
    closed = fit(lines, LIMIT - len(PUBLIC) - 2) + "\n\n" + PUBLIC
    write(os.path.join(out, "closed"), closed)
    print(closed)
