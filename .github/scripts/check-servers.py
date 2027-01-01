#!/usr/bin/env python3
"""Every server LionFlow can contact is on the list below, with what it is for. A web address in the app's code that
is not on the list stops the build, so nobody (and no copied piece of code) can add a server unseen.

A new server: add it here, and say in PRIVACY.md what it receives."""
import pathlib
import re
import sys

ALLOWED = {
    # The car
    "api.groupe-psa.com": "Peugeot/Stellantis: the car's status and trips",
    "idpcvs.peugeot.com": "sign-in", "idpcvs.citroen.com": "sign-in", "idpcvs.driveds.com": "sign-in",
    "idpcvs.opel.com": "sign-in", "idpcvs.vauxhall.co.uk": "sign-in",
    "mwa.mpsa.com": "remote control", "otp.mpsa.com": "remote control's security code",
    # Maps, addresses and routes
    "tiles.openfreemap.org": "the map", "tile.openstreetmap.org": "the map behind a trip",
    "api.maptiler.com": "satellite pictures", "server.arcgisonline.com": "satellite pictures",
    "s3.amazonaws.com": "heights of the land (Terrain Tiles)", "s3.eu-central-1.amazonaws.com": "heights of the land (Terrain Tiles)",
    "photon.komoot.io": "address search", "nominatim.openstreetmap.org": "address of a position",
    "routing.openstreetmap.de": "routes (OSRM)", "router.project-osrm.org": "routes (OSRM)", "valhalla1.openstreetmap.de": "routes (Valhalla)",
    "api.entur.io": "ferry times", "api.transitous.org": "ferry times",
    # Chargers
    "overpass-api.de": "chargers (OpenStreetMap; FOSSGIS, Germany)",
    "overpass.private.coffee": "chargers (OpenStreetMap; private.coffee, Austria)",
    "overpass.kumi.systems": "chargers (OpenStreetMap; Kumi Systems)",
    "nobil.no": "chargers in the Nordics", "odre.opendatasoft.com": "chargers in France (IRVE)",
    # Weather
    "api.met.no": "weather", "api.open-meteo.com": "forecast and heights", "archive-api.open-meteo.com": "weather history for the reports",
    # LionFlow's own pages and updates
    "github.com": "updates and LionFlow's page", "api.github.com": "updates", "raw.githubusercontent.com": "the charger list",
    # Only opened when tapped, in the browser or another app
    "www.google.com": "Google Maps", "maps.apple.com": "Apple Maps", "waze.com": "Waze", "ko-fi.com": "donations", "play.google.com": "LionFlow's page on Google Play",
    "www.openstreetmap.org": "the map's licence", "www.met.no": "credit", "transitous.org": "credit", "info.nobil.no": "credit",
    "m.youtube.com": "YouTube while parked", "tv.nrk.no": "NRK while parked",
    # Not servers: names of file formats, and examples shown in Settings
    "schemas.android.com": "name of a format", "homeassistant.local": "example",
}
# The only files that may put an address together while the app runs: the garage door opener the user typed, the
# brands' recall pages (opened in the browser), and OpenFreeMap's weekly map address.
BUILT = {"DoorServices.kt", "GarageDoor.swift", "GarageDoorUi.kt", "Recalls.kt", "Recalls.swift", "NavWorld.kt"}

ROOTS = ["Android/app/src/main", "Android/app/src/play", "Android/wear/src/main", "iOS/Core", "iOS/LionFlow", "iOS/Watch", "iOS/Widget"]
KINDS = {".kt", ".java", ".swift", ".xml", ".plist", ".json", ".html", ".js"}
ADDRESS = re.compile(r"\b(?:https?|wss?|mqtts?|ssl|tcp|ftp)://([^\s/\"'`<>?#,;]*)", re.I)

root = pathlib.Path(__file__).resolve().parents[2]
bad, seen = [], set()
for r in ROOTS:
    for f in sorted((root / r).rglob("*")):
        if f.suffix not in KINDS or not f.is_file():
            continue
        for n, line in enumerate(f.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            for m in ADDRESS.finditer(line):
                host = m.group(1).split("@")[-1].split(":")[0].rstrip(".)]").lower()
                if re.search(r"[$\\{(]", m.group(1)) or not host or "." not in host:
                    if f.name not in BUILT:
                        bad.append(f"{f.relative_to(root)}:{n}: an address put together while the app runs: {m.group(0)}")
                elif host in ALLOWED:
                    seen.add(host)
                else:
                    bad.append(f"{f.relative_to(root)}:{n}: {host} is not on the list")
if bad:
    print("Servers that are not on the list in .github/scripts/check-servers.py:\n" + "\n".join(bad))
    sys.exit(1)
print(f"{len(seen)} servers and addresses in the app, all on the list.")
unused = sorted(set(ALLOWED) - seen)
if unused:
    print("On the list but no longer in the app (take them off): " + ", ".join(unused))
