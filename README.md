# Home Base

An Android home screen (launcher) for a Galaxy S26+, written in Kotlin with Jetpack Compose.
It looks and behaves like Samsung One UI Home, except on home pages 1 and 2: there, apps sit on a
tilted ring around a planet, and you spin the ring to bring an app to the front.

## What's built

1. **The rings.** Page 1 (10 apps, with a widget slot above the ring) and page 2 (up to 12 apps),
   spin gestures, snapping, and rotation that survives a reboot.
2. **One UI parts:** the dock (the same 4 apps on every page), page dots, the swipe-up Apps screen
   with search, folders, the long-press app menu with shortcuts, and notification badges.
3. **Widgets and settings:** page 1's widget slot, the page 3 widget page and the home settings
   screen (Ajustes).
4. **Drag and drop:** long-press an app and drag it between the rings, the dock, folders, the
   widget page and the Apps screen.

On first run the rings are filled with stock Galaxy apps (Cámara, Galería, Play Store and so on),
then the rest of your apps in alphabetical order. Rearrange them however you like.

## Run it on your phone

1. In Android Studio: **File > Open** this folder (or pull the branch into your existing clone).
2. Let Gradle sync. If Studio offers to download Android SDK Platform 37, accept.
3. Plug in the phone (USB debugging on), pick it in the device menu, press **Run**.

That installs the debug build. For daily use, install the release build, which is smaller and
faster: open **Build Variants** (View > Tool Windows > Build Variants), set **app** to **release**,
then press **Run**. It's signed with the same debug key, so it installs over the debug build and
keeps your layout. Switch the variant back to **debug** to debug again.

## Set it up

- **Make it your home screen.** Open Ajustes (long-press an empty spot on the home screen, then
  **Ajustes**; or on the Apps screen, the 3-dot menu, then **Ajustes**) and tap **Establecer** on
  the card at the top. Or use Android's settings: **Ajustes > Aplicaciones > Elegir aplicaciones
  predeterminadas > Aplicación de inicio > Home Base**. Switch back to One UI Home the same way.
  Home Base only gets app shortcuts in the long-press menu while it's the default home app.
- **Allow notification access for badges.** Badges count your notifications, so Home Base needs
  notification access. In Ajustes, open **Insignias de iconos de aplicación**; switching badges on
  shows a dialog that goes straight to the right system screen. Until then the row says
  "Se necesita acceso a notificaciones".
- **Add widgets.** Long-press an empty spot on the home screen and tap **Widgets**, pick an app,
  pick a widget, then tap **Añadir**. It goes on the widget page (page 3). For page 1's slot, tap
  the dashed outline above the ring: it lists the one-row widgets that fit there. Long-press a
  widget for its menu (Eliminar, Ajustes del widget) and handles to resize it. An app's long-press
  menu also has **Widgets** when that app has some.

## The planets

The planet images are in `app/src/main/res/drawable-nodpi/`:

```
planet_1.webp   (page 1, the purple planet with yellow continents, bumps and clouds)
planet_2.webp   (page 2, the blue planet with its own rings, two moons and a UFO)
```

Both are 2000 x 2000 px lossless WebPs with a transparent background and the sphere centred.

To use other renders, replace these files with images of the same names, `.webp` or `.png`
(only one file per name: a `planet_1.png` next to a `planet_1.webp` doesn't build), with a
transparent background and the planet's sphere in the centre of a square image. Rebuild; no code
changes needed. If a file is missing, a shaded placeholder sphere is drawn instead.

A new image usually needs its page's `RingConfig` in `HomePages.kt` retuned:

- `planetSphereRadius`: the sphere's radius as a fraction of the image width, without the
  clouds, rings or moons that stick out past it. It was measured by fitting a circle to the
  sphere's edge: 658 px of 2000 on page 1 (0.329), 473 px on page 2 (0.2365). Apps behind the
  planet pass behind this circle of the image, and taps on them are blocked inside it.
- `planetScale`: the image's width as a fraction of the screen width. Choose it so the sphere is
  about as tall as the ring, `planetScale * planetSphereRadius` close to
  `ringRadius * sin(viewElevationDeg)` (`HomePagesTest` allows 10% either way), so the apps at the
  back pass behind the sphere.
- `viewElevationDeg` to bring the back apps further behind the sphere or out from it (page 1 uses
  45 instead of 42), and `centerYOffset` to move the ring and planet.

The planet is drawn in two layers with the apps behind it in between: the whole image under
them, then only its sphere (the image inside that circle) over them, and the apps in front over
everything. So the app ring runs inside whatever the image has outside its sphere: an app behind
the planet shows over page 2's own rings (wider than the app ring) and page 1's clouds and bumps,
and disappears only behind the sphere. Something in the image that straddles the sphere's edge,
such as a cloud on it, is cut along that circle when a back app passes behind it. Apps from the
sides forwards are opaque; behind the planet they fade towards the back (`backAlpha`).

Then run `PlanetArtScreenshotTest` and look at `app/build/screenshots/planetart_*.png`.

The images are decoded once per process, in the background while the home screen starts, so its
first frame doesn't wait for them. Each is decoded only as large as its page can draw it on the
phone's screen with *Planeta de la página N* at its maximum: on a FHD+ screen (1080 px wide)
about 1210 px for page 1 and 1440 px for page 2, on QHD+ (1440 px) about 1610 and 1920 px. So the
planets are only ever scaled down, and take about 14 MB of memory on FHD+ instead of 32 MB at
full size.

## Adjust the look

Everything about a ring is in `RingConfig`, set per page in
[`HomePages.kt`](app/src/main/java/com/homebase/launcher/HomePages.kt):

| Setting | What it does |
| --- | --- |
| `planetScale` | Planet size (width of the whole image as a fraction of screen width) |
| `planetSphereRadius` | The sphere's radius inside the image: back apps pass behind this circle (and can't be tapped through it), over the rest of the image |
| `ringRadius` | Ring width |
| `viewElevationDeg` | Tilt: 90 = flat circle seen from above, lower = more edge-on |
| `rollDeg` | Rotates the ring in the screen plane (0 on both pages; page 2's comment says what `-14f` would do) |
| `frontScale`, `nearScale`, `backScale` | App sizes at the front, near the front, and at the back |
| `iconSize` | Base icon size (One UI uses 60dp) |
| `showOrbit` | Faint line along the ring (off on page 2, whose planet has its own rings) |

On the phone, Ajustes has the grid sizes for the widget page and the Apps screen, the layout lock,
hidden apps and the badge style. The Apps screen's order is in its 3-dot menu (Ordenar).

## How the home screen behaves

- **Ring pages (1 and 2):** apps stay put until you drag. A horizontal drag that starts on the ring
  (or the planet) spins it, coasts with inertia, and snaps so one app is exactly at the front.
  Front apps are larger; back apps are smaller and pass behind the planet's sphere, where a tap
  on the planet doesn't reach them. Tap opens an app, long-press opens the app menu. Each page
  remembers its rotation, also after a reboot.
- **Page swipes:** a horizontal swipe that starts anywhere off the ring changes pages.
- **Swipe up:** opens the Apps screen.
- **Long-press an empty spot:** edit mode, with Fondos de pantalla y estilo, Temas, Widgets and
  Ajustes.
- **Home button:** on the home screen it returns to page 1; coming home from an app keeps your page.
- **Back:** does nothing on the home screen.

## Tests

`./gradlew :app:testDebugUnitTest` runs plain unit tests and Robolectric tests on an S26+-sized
screen (384 x 832 dp) with fake apps and widgets. The screen tests save screenshots to
`app/build/screenshots/`.

| Test class | What it checks |
| --- | --- |
| `RingGeometryTest`, `RingStateTest` | Ring maths: positions, sizes, hit testing, snapping, flings |
| `HomePagesTest` | Each page's ring is about as tall as its planet, so the back apps pass behind it |
| `PlanetImagesTest` | Planets decode once, off the main thread, before the first frame, no larger than they are drawn; missing ones show the placeholder |
| `PlanetArtScreenshotTest` | Both ring pages at the smallest, designed and largest planet size, spun, and on a QHD+ screen: apps in front of the planet show, apps behind it show over its rings and clouds and are hidden by its sphere |
| `HomeScreenTest` | The real home screen: pager, rings, dots, dock, edit mode, drawer, gesture rules |
| `HomeModelTest` | Apps screen order, hidden apps, grid contents and the saved layout |
| `DefaultRingAppsTest` | First-run ring apps: stock apps first, no repeats, no dock or work-profile apps |
| `SystemActionsTest` | Edit mode's Temas and Fondos de pantalla y estilo open the right Samsung screens |
| `AppDrawerTest` | The Apps screen: paging, search, the 3-dot menu, drag to rearrange |
| `AppSearchTest` | Search ignores accents and case and ranks names starting with the query first |
| `AppSearchScreensTest` | The app picker and Ajustes > Ocultar aplicaciones search the same way |
| `AccentColorsTest` | One accent colour per mode across Ajustes, menus, pickers and the Apps screen |
| `FolderPopupTest` | Open folders: launching, renaming, colours, adding and removing apps, paging |
| `AppPickerSheetTest` | The app picker: grid, search, single pick and multi-select |
| `AppPopupTest` | The long-press app menu: its options, buttons, shortcuts and Select |
| `DragAndDropTest` | Drag and drop through the real home screen |
| `DragMovesTest` | Every drag-and-drop move is saved correctly and never loses or duplicates an app |
| `BadgeCounterTest` | Badge counting rules on plain notification data |
| `BadgeListenerServiceTest` | The notification listener with real notifications |
| `HomeSettingsScreenTest` | Ajustes in Spanish: every control saves |
| `GridPickerScreenTest` | The grid pickers: full title in Spanish, previews like the real screens |
| `SettingsStoreTest` | Settings survive a restart |
| `WidgetPageTest` | The widget page, page 1's slot and the widget menu |
| `WidgetPickerTest` | The widget picker sheet |
| `WidgetCatalogTest` | Which widgets the picker shows, and how it groups, sorts and searches them |
| `WidgetSizesTest` | Widget cell maths on the 4 x 6 widget page |
| `LauncherAppWidgetHostViewTest` | A widget's own long press and list detection |
