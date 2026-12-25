# Third-party notices

LionFlow is licensed under the GNU General Public License v3.0 (see `LICENSE`).

## psa_car_controller — GPL-3.0
The one-time-password generator for remote commands (`Android/app/src/main/java/no/lionflow/app/api/Otp.kt`)
is a Kotlin port of the OTP code in [psa_car_controller](https://github.com/flobz/psa_car_controller)
by Florian Bezannier, licensed under the GNU General Public License v3.0.

## homeassistant-stellantis-vehicles — MIT
The Stellantis sign-in, API and MQTT command flow (`StellantisApi.kt`, `RemoteControl.kt`, `VehicleStatus.kt`)
and `Android/app/src/main/assets/stellantis_configs.json` are based on
[homeassistant-stellantis-vehicles](https://github.com/andreadegiovine/homeassistant-stellantis-vehicles).
Its OTP step is itself a fork of psa_car_controller.

```
MIT License

Copyright (c) 2023

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## lionCar — GPL-3.0
The fuel statistics (`Android/app/src/main/java/no/lionflow/app/model/FuelStats.kt`: fill-ups read from the fuel gauge, the tank
size worked out from the gauge, the average since new from the car's fuel counter) follow the method in
[lionCar](https://github.com/t-shock/lionCar-iOS) by t-shock, the iPhone port of LionFlow, licensed under the GNU General
Public License v3.0. The "All car data" screen, the notes on Home and the extra values read from the car's status
(heading, privacy mode, fog lights, alarm) came from the same project.

## The iPhone, iPad and Apple Watch app
The app in `iOS/` is the Android app's own code written again in Swift, file by file, so the notices above apply to it as
well: `iOS/Core/Otp.swift` is a port of the one-time-password code from psa_car_controller (GPL-3.0), and
`iOS/Core/StellantisApi.swift`, `RemoteControl.swift`, `Mqtt.swift` and `VehicleStatus.swift` follow
homeassistant-stellantis-vehicles (MIT). The fuel statistics in `iOS/Core/Stats.swift` are a port of the Android file named
above, and so follow lionCar's method too; no code was taken from lionCar itself. The iPhone app uses no third-party
libraries, only Apple's own frameworks.

## Libraries
- AndroidX, Jetpack Compose, OkHttp, WorkManager — Apache License 2.0
- MapLibre Native for Android — BSD 2-Clause
- Eclipse Paho MQTT client — Eclipse Distribution License 1.0 (BSD-style; used under EDL)
- Kotlin coroutines — Apache License 2.0
- The triangles of areas in the 3D world (`Android/app/src/main/java/no/lionflow/app/world/Mvt.kt`, `Earcut`) follow [earcut](https://github.com/mapbox/earcut) — ISC License, Copyright (c) 2016, Mapbox (the notice is in the file)

## Data and services
- Map data © OpenStreetMap contributors (ODbL), tiles by OpenFreeMap
- The 3D world in Android Auto: OpenStreetMap data in [OpenMapTiles](https://openmaptiles.org)' form (© OpenMapTiles © OpenStreetMap contributors), served by OpenFreeMap; navigation routes by Valhalla (FOSSGIS server)
- Heights of the land: [Terrain Tiles](https://registry.opendata.aws/terrain-tiles) by Mapzen, on AWS. They hold, among others, Norway terrain data © Kartverket; SRTM, GMTED2010 and 3DEP courtesy of the U.S. Geological Survey; ETOPO1 (NOAA); EU-DEM data © Copernicus; United Kingdom terrain data © Environment Agency; Austria © offene Daten Österreichs. The full list: [attribution](https://github.com/tilezen/joerd/blob/master/docs/attribution.md)
- Weather data from MET Norway (NLOD / CC BY 4.0)
- Charging stations from OpenStreetMap via the Overpass API (ODbL, default), or from NOBIL (CC BY 3.0) with your own free API key
- On iPhone and iPad the map is Apple Maps (MapKit), with charging stations from OpenStreetMap as above
- Trip planner: address search by Photon (komoot, data © OpenStreetMap contributors), routes by OSRM (Project OSRM / FOSSGIS servers, data © OpenStreetMap contributors)
