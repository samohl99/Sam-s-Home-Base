# Home Base

An Android home screen (launcher) for a Galaxy S26+, written in Kotlin with Jetpack Compose.
It looks and behaves like Samsung One UI Home, except on home pages 1 and 2: there, apps sit on a
tilted ring around a planet, and you spin the ring to bring an app to the front.

## Run it on your phone

1. In Android Studio: **File > Open** this folder (or pull the branch into your existing clone).
2. Let Gradle sync. If Studio offers to download Android SDK Platform 37, accept.
3. Plug in the phone (USB debugging on), pick it in the device menu, press **Run**.

Home Base opens like a normal app, so you can try it without replacing One UI Home.
To try it as your real home screen: **Settings > Apps > Choose default apps > Home app > Home Base**.
Switch back the same way. Until the app drawer exists (stage 2), keep One UI Home as the default.

## Add the planets

Put your Blender renders here, keeping these names:

```
app/src/main/res/drawable-nodpi/planet_1.png   (page 1, the blue planet with moons)
app/src/main/res/drawable-nodpi/planet_2.png   (page 2, the purple planet with rings)
```

Rebuild; no code changes needed. Until a file is there, a shaded placeholder sphere is drawn.
The PNGs need a transparent background.

## Adjust the look

Everything about a ring is in `RingConfig`, set per page in
[`HomePages.kt`](app/src/main/java/com/homebase/launcher/HomePages.kt):

| Setting | What it does |
| --- | --- |
| `planetScale` | Planet size (width of the whole PNG as a fraction of screen width) |
| `planetSphereRadius` | The sphere's radius inside the PNG, so taps behind the planet are blocked in the right place |
| `ringRadius` | Ring width |
| `viewElevationDeg` | Tilt: 90 = flat circle seen from above, lower = more edge-on |
| `rollDeg` | Rotates the ring in the screen plane; `-14f` on page 2 follows that planet's own rings |
| `frontScale`, `nearScale`, `backScale` | App sizes at the front, near the front, and at the back |
| `iconSize` | Base icon size (One UI uses 60dp) |
| `showOrbit` | Faint line along the ring |

## How the home screen behaves

- **Ring pages (1 and 2):** apps stay put until you drag. A horizontal drag that starts on the ring
  (or the planet) spins it, coasts with inertia, and snaps so one app is exactly at the front.
  Front apps are larger; back apps are smaller and pass behind the planet. Tap opens an app,
  long-press opens the app menu. Each page remembers its rotation, also after a reboot.
- **Page swipes:** a horizontal swipe that starts anywhere off the ring changes pages.
- **Home button:** on the home screen it returns to page 1; coming home from an app keeps your page.
- **Back:** does nothing on the home screen.

## Build stages

1. **Done: the ring.** Rings on pages 1 (10 apps, widget slot above) and 2 (up to 12 apps),
   gestures, persistence, wallpaper behind everything, registered as a HOME app.
   The long-press menu and app picker are plain stand-ins so the rings can be arranged now.
2. **One UI parts**, each matched to a screenshot of the real thing: dock (same 4 apps on every page),
   page indicator, swipe-up app drawer with search, folders, long-press app menu, notification badges.
3. **Widgets:** the page 1 widget slot and the page 3 widget page (AppWidgetHost), plus home settings.

## Tests

`./gradlew :app:testDebugUnitTest` runs the ring maths tests and Robolectric tests that drive the
real pager with fake apps on an S26+-sized screen. They check that drags on the ring spin it,
swipes elsewhere change pages, vertical swipes are left alone, and tap/long-press reach the right
app. They also save screenshots to `app/build/screenshots/`.
