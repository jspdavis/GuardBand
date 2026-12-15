# The band viewer

The band at the top of the Device tab. **Since 2026-12-14
(`feat/stitch-ui`) it is a real-time 3D model** (`ModelBandView`, §9):
drag sideways to turn it, pinch to zoom, double-tap to reset. Where the
model cannot load (no `guardband.glb`, or Filament's native libraries
missing, as on a JVM test host), `BandViewer.create` falls back to the
**turntable**: a folder of pre-rendered frames of the band, which with no
frames (today) is the band's still picture, `art_band`. §1 to §8 describe
the turntable; §9 the 3D model.

**Onboarding's role step ("Have a GuardBand?") shows the 3D model, still**
(2026-12-15; it kept `art_band` from 2026-12-14, but that picture's strap is
white and the model's band is black). `BandViewer.createModel` (not
interactive, no touch) is made the first time the step shows, active only
while it shows and the screen is resumed, and released with the Activity.
`iv_onboarding_band` (`art_band`) stays laid out, invisible, to give the
model its box, and shows instead where the model cannot load.

| | |
|---|---|
| **Branch** | `feature/band-viewer`, merged into `mvvm-main` (the turntable); `feat/stitch-ui` (the 3D model, 2026-12-14, Jehan; not merged) |
| **Code** | `ui/bandviewer/`: `BandViewer` (the interface and its factory), `ModelBandView` (the 3D view), `TurntableBandView` (the turntable), `TurntableMotion` (its maths), `TurntableFrames` + `AssetFrameSource` (the frame folder) |
| **3D model** | `app/src/main/assets/guardband.glb` (5 MB) |
| **Dependencies** | Filament 1.54.5: `filament-android`, `gltfio-android`, `filament-utils-android` (3D model only) |
| **Placeholder** | `app/src/main/res/drawable-nodpi/art_band.png` (the user's transparent band picture, 2026-12-12; also onboarding's role step). `band_placeholder.xml`, the vector before it, is deleted. |
| **Frames go in** | `app/src/main/assets/band_turntable/` (does not exist yet) |
| **Tests** | `TurntableMotionTest` (25), `TurntableFramesTest` (4), `TurntableBandViewTest` (9, Robolectric). None for `ModelBandView` (it needs a GPU). |
| **Related** | [device-tab.md](device-tab.md), [handoff.md](handoff.md) §3 and §4 ("Band model and turntable frames") |

**Purely visual.** It shows no data and collects nothing. It has no
repository, no Firebase, no network and no storage (not even the hint),
and adds no permission. Filament is its one dependency (§9). The Privacy
Notice and `CONSENT_VERSION` are unaffected.

---

## 1. How it works

```
DeviceFragment ── knows only ──► BandViewer (interface)
                                     │ create(context, interactive, zoomEnabled)
                                     ▼
                     ModelBandView.isAvailable? ── yes ──► ModelBandView (Filament)
                                     │                     assets/guardband.glb
                                     no
                                     ▼
                              TurntableBandView ── TurntableMotion (pure maths)
                                     │
                                     └── FrameSource ── AssetFrameSource
                                                        assets/band_turntable/*.webp
```

- **`BandViewer`** is all the Device tab sees: `view`, `setActive(Boolean)`,
  `release()`, `resetView()` (a no-op by default; the 3D model's front-facing
  pose), and `BandViewer.create(context)`. The 3D model came in behind this
  interface (§9) after the dependency check against compileSdk 34 and the
  release manifest re-check.
- **`TurntableBandView`** is a custom `View` built in code (never from XML),
  added to `fl_device_band_viewer` (full width × 220 dp since 2026-12-14,
  176 dp square before; the screen's own `surface_bg`, between the account
  header and the band card).
- **`TurntableMotion`** holds every rule: position in frames, drag, fling,
  auto-rotation, wrap-around. Time is passed in, so it is a plain JVM test.
- **How many frames there are is never written down.** `AssetFrameSource`
  lists the folder once, at creation. `TurntableFrames.select` keeps the files
  named `band_turn_NNN.webp` and orders them by number. The count is however
  many there are.

**Which image shows:**

| Frames in the folder | Viewer |
|---|---|
| 0 (today) | `art_band`, still, centred in the whole view with **no ground shadow** (its own transparent margin would leave it floating above one). Touches pass straight through. |
| 1 | That image, still. Touches pass straight through. |
| 2 or more | The turntable. |
| A frame that fails to decode | The placeholder for that frame only, on the frames' shadow. Never a crash. |

**Why assets and not `res/drawable-nodpi`:** an asset folder can be listed
at run time, so 36 or 72 frames need no constant and no code change. The
files are used byte for byte: no density scaling, no `R` ids, nothing for
the resource shrinker to drop as unused, and no `getIdentifier` lookups (which
lint flags). The placeholder is a resource because it is one fixed
picture, shared with onboarding.

---

## 2. Frames: the spec

| | |
|---|---|
| **Folder** | `app/src/main/assets/band_turntable/` |
| **Names** | `band_turn_000.webp`, `band_turn_001.webp`, ... Three digits, from 000, in turning order. Anything else in the folder is ignored. |
| **Count** | 36 to 72 (every 10° to every 5°). Any count works; 72 turns most smoothly. |
| **Rotation** | One full 360° turn around the band's **vertical** axis, ending one step before the first frame (do not repeat frame 000 at the end). |
| **Direction** | Each next frame has the band turned so that **its front moves to the viewer's right**. In Blender, with the camera on −Y looking along +Y and Z up, that is a **positive** Z rotation. Get it backwards and the band turns against the finger. |
| **Framing** | The same camera, scale and centre in every frame; the band standing upright, its base near the bottom edge (the viewer stands it on a drawn shadow, so render no floor and no shadow). |
| **Background** | Transparent (alpha). The viewer's surroundings are the theme's own colour, so one set works in light and dark mode. |
| **Size** | About 400 to 600 px square (the view is 220 dp tall since 2026-12-14, and the frame is drawn to fit its height; 600 px is sharp on xxhdpi). Every frame the same size. |
| **Format** | WebP with alpha, lossy at about quality 80 or lossless if it is small enough. |
| **Total** | About 1 to 2 MB for the set. |

Frames are decoded only as they are needed (the one on screen and two
either side, at most six held at once). At 600 × 600 that is up to about
8.6 MB of memory while the tab is on screen, and none once it is not.

---

## 3. Replacing the placeholder

1. Render the frames to the spec above.
2. Create `app/src/main/assets/band_turntable/` and copy them in.
3. Build and run. The viewer finds them, turns, shows "Drag to rotate", and
   TalkBack gets "Next angle" and "Previous angle".

No code change, no constant to bump. To go back to the placeholder, empty
the folder. `art_band` stays either way, as the fallback for a broken
frame. To change how the placeholder looks, replace that PNG (transparent,
so one file serves both themes; onboarding's role step shows it too).

**Never commit stand-in frames** dressed up as the real ones. The concept
image is not in the repo; if a single still is wanted before the turntable
exists, put it in the folder as `band_turn_000.webp` alone and the viewer
shows it still.

---

## 4. Interaction

| Input | What happens |
|---|---|
| Horizontal drag | Turns it: one full turn per 1.5 view widths of drag, wrapping at both ends. Drag right, the front moves right. |
| Fling | Keeps spinning and slows smoothly (`v·e^(−t/τ)`, τ = 350 ms), capped at 3 turns a second. |
| Tap | Stops a spin. |
| Left alone 4 s | Turns slowly by itself, one turn every 20 s. |
| Vertical swipe starting on the band | Scrolls the Device tab, as anywhere else. |
| TalkBack | Reads "GuardBand band, interactive view. Drag to rotate."; actions **Next angle** and **Previous angle** turn it an eighth of a turn. |

- **Only sideways drags are claimed.** The view asks the parent not to
  intercept (`requestDisallowInterceptTouchEvent`) only once the finger has
  moved past the touch slop **and** more sideways than up or down. A vertical
  swipe is intercepted by the `ScrollView` as usual, and the viewer is sent a
  cancel. A still image claims no touch at all.
- **The hint**, "Drag to rotate", shows under the band until the first drag
  (or accessibility turn), then fades over 400 ms. It is remembered in
  memory only (a static flag) for the life of the process: never stored, so it
  shows again after the app restarts. It is not shown for a still image.
- **"Remove animations" on** (and battery saver, from Android 8): no fling,
  no auto-rotation, the hint vanishes instead of fading. Dragging and the
  TalkBack actions still work. Checked each time the tab becomes active.

---

## 5. Battery, memory and lifecycle

- **No loop and no timer.** A spin redraws on the view's own frame callback
  (`postInvalidateOnAnimation`). Waiting to idle and the slow auto-turn use
  one delayed redraw at a time (`postDelayed`), timed to the next frame change
  (about every 280 ms with 72 frames). A still image schedules nothing.
- **Active only while visible.** `DeviceFragment` calls `setActive(true)` in
  `onResume` when the tab is showing, and `setActive(false)` in `onPause` and
  when the host hides the tab (another tab, a pushed screen, the app in the
  background). Inactive, every callback is removed, the decode thread is shut
  down and every decoded frame is let go.
- **No leaks.** `onDestroyView` calls `release()`, and so does the view's own
  `onDetachedFromWindow`. A decode that finishes after a release is dropped:
  each one carries a generation number. A theme change recreates the Fragment,
  and with it a new viewer.
- **One background thread**, a daemon, created on the first decode and shut
  down on release.

---

## 6. Size

| | Added to the APK |
|---|---|
| Placeholder (`art_band.png`, shared with onboarding) | about 490 KB (a 1024 px transparent PNG) |
| Viewer code | about 44 KB of class files before dexing; roughly 10 to 15 KB in the APK |
| **72 real frames** (expected) | **about 1 to 2 MB** (500 px transparent WebP, about 15 to 28 KB each). WebP is already compressed, so the APK does not shrink it further. |

---

## 7. Not covered by tests

The drawing itself (the shadow, the scaling, the fade), real WebP decoding
from assets, and how a fling feels on glass. `TurntableBandViewTest` runs
the view under Robolectric with fake frames: the placeholder build, one
frame, no frames, broken frames, drags both ways with wrap-around, the
vertical swipe left to the scroll, the TalkBack actions, and every order of
activate, pause, release and detach.

---

## 8. Phone checks

The 3D model's checks are §9.6. These are the turntable's, which shows only
when the model cannot load.

**With the placeholder:**

- [ ] The Device tab loads; the band picture is centred under the header,
      with no shadow under it, and no hint shows.
- [ ] Swiping up or down starting on the band scrolls the tab.
- [ ] Dark mode: the picture reads well on the dark surface; switching
      the theme with the tab open brings it back without a crash.
- [ ] TalkBack reads "GuardBand band" and offers no turning actions.

**Once real frames are in the folder:**

- [ ] "Drag to rotate" shows under the band, and fades on the first drag.
      Switch tabs and back: it does not come back. Restart the app: it does.
- [ ] Drag right: the front moves right. Drag left: it turns back. Keep going
      both ways past a full turn: no jump at the seam.
- [ ] Fling both ways: it spins on and slows smoothly. Tap during a spin: it
      stops where it is.
- [ ] Leave it 4 s: it turns slowly by itself. Touch it: it stops.
- [ ] Start a vertical swipe on the band: the tab scrolls, the band does not
      turn. A diagonal swipe goes to whichever direction is stronger.
- [ ] Switch to another tab, open Settings, background the app: the
      auto-turn stops (no redraws in the GPU profiler or "Show surface
      updates"). Come back: it waits 4 s, then turns again.
- [ ] Dark mode: the frames' transparent background shows the theme.
- [ ] TalkBack: "GuardBand band, interactive view. Drag to rotate."; the
      actions menu offers Next angle and Previous angle, and each turns an
      eighth. Swiping with TalkBack moves focus on, never gets stuck on the
      band.
- [ ] Developer options → "Remove animations" (or Animator duration scale
      off): no auto-turn and no fling, the hint disappears at once, dragging
      still turns it.
- [ ] Rename one frame to break it (e.g. a 0-byte `band_turn_010.webp`): that
      angle shows the placeholder; nothing crashes.

---

## 9. The 3D model (`ModelBandView`, 2026-12-14)

Jehan's model and viewer on `feat/stitch-ui` (`095db49`, `d196afa`), with
three fixes the same day (the teardown crash, scrolling from the band, and
drawing on demand). Not merged.

| | |
|---|---|
| **View** | `ModelBandView`, a translucent `TextureView` drawn by Filament's `ModelViewer` |
| **Model** | `assets/guardband.glb`, 5 MB, loaded once when the view is made |
| **Chosen by** | `BandViewer.create`: `ModelBandView.isAvailable` (Filament's native libraries load **and** the asset opens), else the turntable |
| **Where** | The Device tab, and onboarding's role step, still (2026-12-15). |

### 9.1 Dependency and manifest checks (2026-12-14)

- **Filament 1.54.5** (`filament-android`, `gltfio-android`,
  `filament-utils-android`, in `gradle/libs.versions.toml`) builds against
  compileSdk 34, and declares minSdk 21 (the app's is 24).
- **No permission and no `uses-feature`** in any of the three AARs'
  manifests, so the release manifest's seven permissions are unchanged.
- Filament draws with OpenGL ES 3.0. `isAvailable` does not check for it;
  every phone the app is likely to meet has it.

### 9.2 Interaction

| Input | What happens |
|---|---|
| Horizontal drag | Turns it around its vertical axis; vertical movement during the drag tilts it (clamped to ±1.25 rad). One full turn per 1.15 view widths. |
| Letting go mid-drag | It coasts on the way it was going and slows to a stop (`v·e^(−t/τ)`, τ = 250 ms, so about `v·τ` further), the tilt too, stopping at its limit. Under 0.3 rad/s (a finger that stopped) nothing; capped at 5 rad/s (about 70° at most). A finger down catches it. |
| Pinch | Zooms, 0.75× to 2.2×, around the centre. |
| Double-tap | Eases the zoom in to 1.8×, or back out to 1× when above 1.05× (320 ms, ease-out cubic). The pose is kept. |
| Tap | Focuses it: its space grows from 220 dp to 78% of the visible page while the page scrolls to centre it, pushing the header and the band card aside (380 ms, the standard curve). Another tap, or Back, puts it back. Confirmed after the double-tap window, so a double-tap is never also a tap. |
| Vertical swipe starting on the band | Scrolls the Device tab. |
| Coming back to the tab | Back to the front-facing pose at 1× (`resetView`, from `onResume` and `onHiddenChanged`), and at rest, not focused. |
| TalkBack | Reads `cd_band_viewer` ("GuardBand band, interactive view. Drag to rotate."); its click is labelled "Enlarge band" or "Restore band size". No turning actions yet (the turntable's Next and Previous angle are not there). |

- **Only sideways drags and pinches are claimed**, as on the turntable:
  `requestDisallowInterceptTouchEvent` only once the finger has moved past
  the touch slop and more sideways than up or down, or a second finger goes
  down. Until then the `ScrollView` may take the gesture.
- No auto-turn, no hint.
- **The motion is `ModelMotion`** (2026-12-15), pure and unit-tested
  (`ModelMotionTest`): the pose, the coast and the zoom's easing, stepped
  by the frame clock. With "Remove animations" on there is no coast and the
  zoom changes at once; the focus animation follows the animator scale.
- **The focus never resizes the GL surface.** `ModelBandView.view` is a
  clipping frame around the TextureView; the surface is laid out once at the
  focused height (`BandViewer.setLargestHeight`, from the page's height),
  centred and clipped, and the camera's focal length is scaled by frame
  height / surface height, which scales the picture about its centre. So
  growing the frame each animation frame only redraws the model. (Resizing a
  TextureView each frame reallocates its buffers and waits on Filament's
  resize every time.) The cost: the surface is about 2.3 times the pixels of
  a 220 dp one even at rest, drawn only on demand. The turntable just
  resizes.

### 9.3 Drawing, battery and lifecycle

- **On demand, never a loop.** A change (a touch, a reset, a resize,
  `setActive(true)`) asks for `SETTLE_FRAMES` (4) frames on the
  `Choreographer`, one callback at a time. It keeps asking each frame while
  the surface is not ready (`UiHelper.isReadyToRender`) or the model's
  resources are still loading (`ModelViewer.progress` under 1), at no GPU
  cost. A band standing still draws nothing.
- **Active only while visible**, driven by `DeviceFragment` exactly as the
  turntable is (§5).
- **Filament tears itself down on detach.** `ModelViewer` destroys its
  engine, renderer, scene and model when the view leaves the window, and a
  Fragment removes its view **before** `onDestroyView`. So `release()` after
  a detach touches nothing of Filament's (a destroyed `Scene` throws
  `IllegalStateException`); the view's own detach listener frees the two
  light entities' ids. Called while still attached, `release()` does the
  full cleanup. Either way the viewer is not reused: a theme change makes a
  new one.
- **The engine and the model stay in memory while the tab is hidden**, until
  the view is destroyed (Log Out, a theme change). Only drawing stops.

### 9.4 Size

The debug APK was **50.8 MB** on 2026-12-14, about 34 MB of it the 3D
model's: Filament's native libraries for all four ABIs (about 29 MB:
`libgltfio-jni.so` 4 to 5 MB, `libfilament-jni.so` about 2 MB and
`libfilament-utils-jni.so` about 0.4 MB, per ABI) and `guardband.glb`
(5 MB). The build cannot strip their debug symbols. There are no
`abiFilters`; keeping only `arm64-v8a` and `armeabi-v7a` would save about
12 MB.

### 9.5 Open items

- **The model loads on the main thread** (read, parse, engine set-up) when
  the Device tab's view is made: a short stall the first time the tab opens.
- **APK size** (§9.4).
- **TalkBack actions** to turn it, like the turntable's.
- **What the model shows.** The question in [handoff.md](handoff.md) §3,
  item 14 (three round elements labelled an HR/SpO2 sensor array on the
  concept) still applies to the model: nothing on screen may suggest health
  data the app does not collect.

### 9.6 Phone checks

- [ ] The Device tab shows the 3D band, front-facing, under the header.
- [ ] Drag sideways: it turns. Drag up or down during a drag: it tilts.
- [ ] Swipe up or down starting on the band: the tab scrolls, the band does
      not turn.
- [ ] Pinch: it zooms, within limits. Double-tap: it eases in; again: back
      out to 1×, the pose kept.
- [ ] Flick it sideways and let go: it carries on that way and slows to a
      stop; a harder flick goes further, never wildly. Drag, stop, then
      lift: no coast. Touch it while it coasts: it stops.
- [ ] Tap it: it grows to most of the page, centred, the card pushed down,
      smoothly; the band stays sharp-edged and the same shape. Tap again, or
      Back: it shrinks back. A double-tap never also enlarges it.
- [ ] Focused, switch tabs and back: it is at rest again.
- [ ] Switch tabs and back: it is front-facing again, never blank.
- [ ] Leave it still: no redraws ("Show surface updates" or the GPU
      profiler stay quiet).
- [ ] Open the Device tab, then Log Out: no crash. Again with Settings →
      Display → a theme change: no crash, and the band is back.
- [ ] Dark mode: the band reads on the dark surface (the view is
      transparent).
- [ ] Onboarding's "Have a GuardBand?" step shows the black 3D band, still
      and front-facing, the same as the Device tab's; it does not turn.
      Go on to the next step and back: still there, no stall the second time.
