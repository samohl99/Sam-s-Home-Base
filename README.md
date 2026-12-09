# Home Base

An Android home screen (launcher) for a Galaxy S26+, written in Kotlin with Jetpack Compose.
It looks and behaves like Samsung One UI Home, except on home pages 1 and 2: there, apps sit on a
tilted ring around a planet, and you spin the ring to bring an app to the front.

## What's built

1. **The rings.** Page 1 (10 apps, with a widget slot above the ring) and page 2 (up to 12 apps),
   spin gestures, snapping, and rotation that survives a reboot.
2. **One UI parts:** the dock (the same 4 apps on every page), page dots, the swipe-up Apps screen
   with search, folders, the long-press app menu with shortcuts, and notification badges.
3. **Widgets and settings:** page 1's widget slot, One UI's grid pages for apps, folders and
   widgets (page 3 onwards, as many as you fill) and the home settings screen (Ajustes).
4. **Drag and drop:** long-press an app and drag it between the rings, the dock, folders, the
   grid pages and the Apps screen.

New in this version:

- **Eliminar página.** In edit mode each grid page has a trash button above it. An empty page goes
  at once; a page with something on it asks first (**¿Eliminar página?**).
- **Personal and Trabajo tabs.** With a work profile on the phone, the Apps screen has a
  **Personal** and a **Trabajo** tab, and the Trabajo tab has **Pausar aplicaciones de trabajo**
  (and **Reanudar**).
- **Rearrange a folder.** In an open folder, long-press an app and drag it: the other apps make
  room, and it lands where you let go.

On first run the rings are filled with stock Galaxy apps (Cámara, Galería, Play Store and so on),
then the rest of your apps in alphabetical order. Rearrange them however you like.

## Run it on your phone

1. In Android Studio: **File > Open** this folder (or pull the branch into your existing clone).
2. Let Gradle sync. If Studio offers to download Android SDK Platform 37, accept.
3. Plug in the phone (USB debugging on), pick it in the device menu, press **Run**.

That installs the debug build. For daily use, install the release build, which is smaller and
faster: open **Build Variants** (View > Tool Windows > Build Variants), set **app** to **release**,
then press **Run**. Both builds are signed with the same key, so either installs over the other
and keeps your layout. Switch the variant back to **debug** to debug again.

### Keep your signing key

Android only installs an update that is signed with the same key as the Home Base already on the
phone. Home Base keeps no backup (Android's backup is off on purpose: restored widgets would point
at nothing), so if a build is ever signed with a different key, Android Studio can only install it
after uninstalling Home Base, and that wipes the whole home screen: rings, dock, folders, pages,
widgets, hidden apps and settings.

Until you set a key, every build is signed with the debug key of the computer that builds it,
which is different on every computer. So do this once, on the computer that built the Home Base
on your phone, and never make a new key:

1. Copy that computer's debug key, the one your phone's Home Base is signed with, to a folder of
   your own outside this project (not inside the repository: it is public):
   - macOS or Linux: `~/.android/debug.keystore`
   - Windows: `C:\Users\<you>\.android\debug.keystore`
2. Open `local.properties` in the project folder (Android Studio made it; git ignores it) and add
   these lines, with the full path of your copy. Its alias and passwords are Android's standard
   ones for a debug key. On Windows, write the path with `/` instead of `\`.

   ```
   homebase.signing.storeFile=/full/path/to/debug.keystore
   homebase.signing.storePassword=android
   homebase.signing.keyAlias=androiddebugkey
   homebase.signing.keyPassword=android
   ```

3. Press **Run** once and check that it installs over the app on the phone without asking to
   uninstall first (no `INSTALL_FAILED_UPDATE_INCOMPATIBLE`). If Android Studio offers to
   uninstall, cancel: that copy isn't the key your phone's Home Base was signed with.
4. Back the copy up (a USB stick or your cloud storage, with its passwords) and take it to any new
   computer you build Home Base on, with the same `local.properties` lines.

From then on both builds use that key. If `local.properties` names only some of the four, or a
file that isn't there, the build stops and says what's wrong instead of signing with another key.

## Set it up

- **Make it your home screen.** Open Ajustes (long-press an empty spot on the home screen, then
  **Ajustes**; or on the Apps screen, the 3-dot menu, then **Ajustes**) and tap **Establecer** on
  the card at the top. Or use Android's settings: **Ajustes > Aplicaciones > Elegir aplicaciones
  predeterminadas > Aplicación de inicio > Home Base**. Switch back to One UI Home the same way.
  Home Base only gets app shortcuts in the long-press menu, and other apps' **Añadir a pantalla
  Inicio**, while it's the default home app.
- **Allow notification access for badges.** Badges count your notifications, so Home Base needs
  notification access. The first time the home screen shows, it asks once (**Permitir acceso a
  notificaciones**); **Ir a Ajustes** goes straight to the right system screen. Until you allow it,
  Ajustes shows a card at the top and the **Insignias de iconos de aplicación** row says
  "Se necesita acceso a notificaciones". If Android says the setting is restricted (an APK not from
  a store), open Home Base's **Información de aplicación**, tap **Más opciones** (the 3 dots) and
  then **Permitir ajustes restringidos**.
- **Double tap to turn off the screen.** In Ajustes, **Doble toque para apagar la pantalla** is off
  by default. It works through Home Base's own accessibility service, which only locks the phone:
  turning the switch on asks you to allow it (**Permitir que Home Base apague la pantalla**) and
  opens Accesibilidad, where you find Home Base and turn it on. The same restricted-setting step as
  above applies.
- **New apps on Home.** **Añadir aplicaciones nuevas a Inicio** is on by default, as in One UI: an
  app you install also goes in the first free cell of the grid pages (a new page when they're
  full). Turn it off in Ajustes to keep new apps in the Apps screen only.
- **Apps button.** **Mostrar botón de pantalla Aplicaciones en pantalla Inicio** (off by default)
  adds an Apps button after the dock's apps that opens the Apps screen, besides swiping up.
- **Add widgets.** Long-press an empty spot on the home screen and tap **Widgets**, pick an app,
  pick a widget, then tap **Añadir**. It goes on the grid pages (page 3 onwards; a new page when
  they're full). For page 1's slot, tap the dashed outline above the ring: it lists the one-row
  widgets that fit there. Long-press a widget for its menu (Eliminar, Ajustes del widget) and
  handles to resize it. An app's long-press menu also has **Widgets** when that app has some.
- **Shortcuts from other apps.** When an app offers **Añadir a pantalla Inicio** (a contact, a web
  page, a widget from inside an app), Home Base shows a card with the item: **Añadir** puts it in
  the first free cell of the grid pages. A pinned shortcut opens with a tap, has its own long-press
  menu, and can be dragged around the grid pages or onto **Eliminar**.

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

On the phone, Ajustes has the grid sizes for the grid pages and the Apps screen, the layout lock,
hidden apps and the badge style. The Apps screen's order is in its 3-dot menu (Ordenar).

## How the home screen behaves

- **Ring pages (1 and 2):** apps stay put until you drag. A horizontal drag that starts on the ring
  (or the planet) spins it, coasts with inertia, and snaps so one app is exactly at the front.
  Front apps are larger; back apps are smaller and pass behind the planet's sphere, where a tap
  on the planet doesn't reach them. Tap opens an app, long-press opens the app menu. Each page
  remembers its rotation, also after a reboot.
- **Grid pages (3 onwards):** One UI's own home pages, for apps, folders, widgets and other apps'
  shortcuts. A new page is added when they're full, and an emptied page goes.
- **Page swipes:** a horizontal swipe that starts anywhere off the ring changes pages.
- **Swipe up:** opens the Apps screen.
- **Long-press an empty spot:** edit mode, with Fondos de pantalla y estilo, Temas, Widgets and
  Ajustes.
- **Home button:** on the home screen it returns to page 1; coming home from an app keeps your page.
- **Back:** does nothing on the home screen.

## Tests

`./gradlew :app:testDebugUnitTest` runs plain unit tests and Robolectric tests on an S26+-sized
screen (384 x 832 dp) with fake apps and widgets. The screen tests save screenshots to
`app/build/screenshots/`. Most screen tests compose the real home screen (`HomeScreenContent`)
with fake apps and fake actions; `HomeViewModelTest` runs the real view model and stores, and
the fakes that keep a live layout (`Fixtures.editContext`, `Fixtures.planMove`) follow the same
rules as the view model.

One row per test class.

### Ring pages

| Test class | What it checks |
| --- | --- |
| `RingGeometryTest` | Ring maths: where each app sits and how big, which apps are in front of or behind the planet, hit testing, and the ring's touch area |
| `RingStateTest` | Spinning: snapping so an app is at the front, flings carrying further when faster, the rotation wrapping round |
| `HomePagesTest` | Each page's ring is about as tall as its planet, so the back apps pass behind it |
| `PlanetImagesTest` | Planets decode once, off the main thread, before the first frame, no larger than they are drawn; missing ones show the placeholder |
| `PlanetArtScreenshotTest` | Both ring pages at the smallest, designed and largest planet size, spun, and on a QHD+ screen: apps in front of the planet show, apps behind it show over its rings and clouds and are hidden by its sphere |
| `RingRestoreTest` | After a restart each ring comes back turned the way it was left, its saved front app at the front |
| `RingMenuAnchorTest` | A ring app's long-press menu opens at the icon as it's drawn, also in edit mode (pages drawn at 80%) |
| `RingTraversalOrderTest` | TalkBack reads a ring's apps as one group, from the front app round the ring, and reaches every app |

### Home screen

| Test class | What it checks |
| --- | --- |
| `HomeScreenTest` | The home screen (`HomeScreenContent` with fake apps and recorded actions): pager, rings, dots, dock, edit mode, drawer, gesture rules |
| `HomeGesturesTest` | Long press then move, sideways swipes on the dock and dots, long presses on placeholders and grid folders, the dock without an app, edit mode's crossfade, double tap to turn off the screen |
| `HomeActionsAccessibilityTest` | TalkBack's way into what a long press or a swipe on empty space opens: the page dots' actions (edit mode, Fondos de pantalla y estilo, Widgets, Ajustes, the Apps screen) |
| `HomeDarkTextTest` | On a light wallpaper the pages' labels, dots and hints turn dark grey like One UI 8; ring labels stay white |
| `SystemBarsTest` | Status and navigation bar icons follow the wallpaper on the home pages and turn light over the Apps screen, open folders, dialogs and sheets |
| `OverlayAccessibilityTest` | Each panel announces itself, the dim around a menu or sheet is a Close button, and modal panels keep what's behind them out of TalkBack's reach |
| `EditBarExitTest` | Leaving edit mode: its buttons fade out over the returning dock, a tap there opens the dock app, and TalkBack no longer finds them |
| `RemovePageTest` | Edit mode's trash above each grid page (Eliminar página): only on grid pages, an empty page goes at once, a page with items asks first |
| `GridPagesTest` | Grid pages as plain functions: adding goes to the first page with room or a new page, empty pages at the end go, moves and resizes stay on their page, every saved item keeps its cells |
| `GridPagesScreenTest` | Several grid pages on screen: the pager grows when Home is full, edit mode's "+" page, drops on the second grid page, a new widget shown where it landed |
| `GridPageCompactionTest` | A grid page emptied before the one showing goes and the pages keep showing the same items; an Apps screen app dropped on a dock app is refused with a message |
| `AppsButtonTest` | The dock's Apps button (off by default) opens the Apps screen |
| `DockRespaceTest` | The dock re-spaces its apps smoothly, frame by frame, when a drag opens a slot and when an app leaves |
| `BadgeSemanticsTest` | TalkBack reads badges and paused apps after the app's name ("A1, 3 notificaciones"), on the ring and in the dock; paused apps are grey |
| `SystemActionsTest` | Edit mode's Temas and Fondos de pantalla y estilo open the right Samsung screens |
| `MainActivityDarkModeTest` | Turning dark mode on or off starts the home screen again so widgets take the new colours; other changes don't |
| `BadgeAccessPromptTest` | The home screen asks once for notification access, and **Ir a Ajustes** opens Home Base's own access page |
| `ScreenLockServiceTest` | Double tap to turn off the screen locks the phone through the accessibility service; Home Base's data stays out of backups and phone transfers |

### Drag and drop

| Test class | What it checks |
| --- | --- |
| `DragAndDropTest` | Drag and drop through the home screen: between the rings, the dock, an open folder and the grid pages, from the Apps screen, onto Eliminar, a full ring, a cancelled touch putting the item back, a page turn stopped halfway ending on a page, and the layout lock |
| `DragMovesTest` | Every drag-and-drop move is saved correctly and never loses or duplicates an app, even if the process dies between the two files' writes |
| `DockDropRulesTest` | A hidden or uninstalled app's dock slot counts as empty, and an app from the Apps screen never pushes a dock app off Home |
| `DragBarsTest` | The bars at the top while dragging are near-opaque, light or dark with the system, and nothing under them shows through or is covered |
| `DragRoomTest` | How much the home pages shrink while the drag bars show |
| `DragCancelOnPauseTest` | Something opening over Home (the real home screen's activity pausing) cancels a drag, so lifting the finger then drops nothing; a drop that's still landing stays made, once |

### Apps screen, folders and menus

| Test class | What it checks |
| --- | --- |
| `AppDrawerTest` | The Apps screen: paging, search, the 3-dot menu, drag to rearrange, the Personal and Trabajo tabs |
| `AppSearchTest` | Search ignores accents and case and ranks names starting with the query first |
| `AppSearchScreensTest` | The app picker and Ajustes > Ocultar aplicaciones search the same way |
| `AccentColorsTest` | One accent colour per mode across Ajustes, menus, pickers and the Apps screen |
| `WorkAppsPauseTest` | The Trabajo tab's **Pausar aplicaciones de trabajo** and **Reanudar** pause or resume the work profile, and a refusal doesn't crash Home |
| `FolderPopupTest` | Open folders: launching, renaming, colours, adding and removing apps, paging |
| `FolderReorderTest` | Rearranging an open folder by dragging: the other apps make room, the app lands where it's let go, a page turn stopped or let go halfway ends on a page with nothing moved by mistake, and with the layout locked an Apps screen folder's apps still change places there and stay in it (off its panel the folder stays open, nothing on Home offers a place, and letting go says the layout is locked) |
| `AppPickerSheetTest` | The app picker: grid, search, single pick and multi-select |
| `AppPopupTest` | The long-press app menu: its options, buttons, shortcuts and Select |
| `SelectionModeTest` | Select mode: check circles on the icons where they are, a tap ticks instead of opening, the bar with the count and actions, Back or Home to leave |
| `SelectToFolderTest` | Select > Crear carpeta: where the folder goes, and what happens when there's no room |
| `LabelOverflowTest` | Edit mode's and the widget menu's Spanish labels fit, at the default and a large font size |

### Widgets and pinned shortcuts

| Test class | What it checks |
| --- | --- |
| `WidgetPageTest` | The grid pages' widgets, page 1's slot and the widget menu |
| `WidgetPickerTest` | The widget picker sheet |
| `WidgetCatalogTest` | Which widgets the picker shows, and how it groups, sorts and searches them |
| `WidgetSizesTest` | Widget cell maths on the 4 x 6 grid page |
| `WidgetHostManagerTest` | Adding a widget: binding (or the system's "allow widgets" dialog), its setup screen, the result coming back (also after the process died), and freeing ids nothing uses |
| `LauncherAppWidgetHostViewTest` | A widget's own long press and list detection; its screen-reader name and "Widget options" action |
| `HostedWidgetAccessibilityTest` | A placed widget's view is one item for TalkBack, Switch Access and Voice Access, named after the widget and found by touch too, whose "Widget options" action opens its menu |
| `WidgetLongPressAfterMoveTest` | A widget still opens its menu (long press and TalkBack action) after it moves to another page: a page before it removed, or dragged to an earlier page |
| `UnreadableLayoutCleanupTest` | Unused widget ids are freed, but never while part of the saved layout couldn't be read |
| `PinRequestActivityTest` | Other apps' **Añadir a pantalla Inicio** end to end: the card shows the item and **Añadir** saves it before accepting; Cancelar, a withdrawn request or a refused bind leave nothing behind |
| `PinRequestCardTest` | The **Añadir a pantalla Inicio** card: shortcut and widget previews, both buttons, a tap outside cancelling; in Spanish, light and dark |
| `PinPlacementTest` | Where a pinned item goes, the save-then-accept order that keeps it from being lost, and how a pinned shortcut moves |
| `PinnedShortcutPageTest` | Pinned shortcuts on the grid pages: drawn like apps with their app's badge, opened with a tap, their own long-press menu, moved on the grid or removed |
| `PinnedShortcutsTest` | The system's pins follow the layout, shortcuts load and reload, and nothing the layout or a locked profile may still hold is unpinned |
| `ShortcutPinsTest` | The pin sync's bookkeeping as plain functions |
| `ShortcutRefsTest` | Pinned shortcuts' refs, saved and read back |

### Settings

| Test class | What it checks |
| --- | --- |
| `HomeSettingsScreenTest` | Ajustes in Spanish: every control saves |
| `HomeSettingsAdditionsTest` | **Añadir aplicaciones nuevas a Inicio** (on by default), **Mostrar botón de pantalla Aplicaciones en pantalla Inicio** (off by default), the notification access card, and About's list of what isn't included |
| `DoubleTapToSleepSettingsTest` | **Doble toque para apagar la pantalla** saves, survives a restart, and asks for the accessibility service when it's off |
| `GridPickerScreenTest` | The grid pickers: full title in Spanish, previews like the real screens |
| `SettingsStoreTest` | Settings survive a restart |

### Apps, layout and saved data

| Test class | What it checks |
| --- | --- |
| `HomeViewModelTest` | The real view model over real stores and Robolectric's LauncherApps: first-run set-up once, an app that switched its launcher activity keeping its places, a new install listed and put on Home once, an uninstall giving every place up (its page goes, its folder dissolves), a hidden app keeping its cell, the layout lock, and the screen tests' fakes moving the same way |
| `LockedLayoutFolderMovesTest` | The real view model with the layout locked: an Apps screen folder's apps still change places, nothing else moves (a home screen folder's apps included), and the screen tests' fakes answer the same |
| `HomeModelTest` | Apps screen order, hidden apps, grid contents and the saved layout |
| `LayoutOpsTest` | Layout edits as plain functions: folders, rings, grid pages, the Apps screen's order, apps whose launcher activity changed |
| `LayoutSeedingTest` | First-run rings, dock, Apps screen folders and order, and which app a ring shows in front |
| `DefaultRingAppsTest` | First-run ring apps: stock apps first, no repeats, no dock or work-profile apps |
| `PruneAppsTest` | Uninstalled apps give their places up, and no empty grid page stays between others |
| `AppRemovalsTest` | Uninstalled apps and removed profiles leave Home; an empty, partial or out-of-date app list, a locked or paused profile, a hidden app or an unreadable layout take nothing off |
| `AppRemovalSignalTest` | Only an app the system confirms uninstalled (not one being updated) and a removed profile are announced |
| `AppRepositoryTest` | The app list: installs, removals, Digital Wellbeing pauses, a paused work profile, work profiles told from clones, language and density changes, only changed packages read again |
| `NewAppsToHomeTest` | **Añadir aplicaciones nuevas a Inicio**: what counts as a new app, where it goes, and when it doesn't go on Home |
| `NewAppsToHomeForgetTest` | An app uninstalled and installed again goes on Home like a new app |
| `LayoutStoreDecodeTest` | Reading the saved layout back: a bad entry is skipped on its own, and a layout that can't be read is backed up, never replaced by first-run defaults |
| `LayoutStorePagesTest` | Grid items' pages are saved; older layouts load on the first grid page |
| `RingStoreTest` | Each ring's apps and front app survive a restart |
| `StoreWriterTest` | Saving runs off the caller's thread, in order; the process dying at any point never loses or doubles an app |

### Badges

| Test class | What it checks |
| --- | --- |
| `BadgeCounterTest` | Badge counting rules on plain notification data |
| `BadgeListenerServiceTest` | The notification listener with real notifications |
