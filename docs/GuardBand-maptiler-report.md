# GuardBand: MapTiler map tiles report

2026-10-19 · James

## Summary

The Track map now loads its tiles from MapTiler instead of OpenStreetMap's public server, on branch `feature/maptiler-tiles`. The debug build succeeds, all 588 unit tests pass, and the release build asks for no new permissions. The work is not committed or merged yet.

Three things block the merge:

- **A MapTiler API key.** Without one the map shows "Map unavailable" and loads nothing.
- **The MapTiler logo.** The Free plan requires it on the map, and it needs an image asset.
- **A phone check with a real key.** Nobody has seen MapTiler tiles render on a device yet.

Two further questions can wait until before a public release: whether MapTiler accepts the collapsing credit, and whether the Privacy Notice needs a version bump.

## What changed

Only where the map's tiles come from and how it credits them. The markers, following the band, the Navigate button and the alerts sheet behave as before, and no new library was added.

- **Tile provider.** The map uses MapTiler's Streets style as 256 px tiles, zoom 0 to 22. Nothing requests `tile.openstreetmap.org` any more, even as a fallback.
- **API key.** Each developer keeps the key in their own `local.properties` as `MAPTILER_API_KEY`. That file is never committed. A machine without the key still builds; the map then reads "Map unavailable" and requests no tiles.
- **Traffic rules.** The tile cache stays on, and the app never bulk-downloads or pre-fetches tiles. It loads only what is on screen, which protects the free plan's monthly quota.
- **Map credit.** "© MapTiler © OpenStreetMap contributors" sits bottom right, each part linked to its copyright page. Before this change the map showed no credit at all.
- **Collapsing credit.** The credit appears when the Track tab opens. It shrinks to a small ⓘ button after 5 seconds or the first pan. Tapping the ⓘ shows it again for 10 seconds.
- **Styling.** The credit is 10 sp grey text on a 70% white background, so the map shows through. Its row has a fixed height, so the check-in pill never jumps.
- **Privacy Notice.** The hosted notice now names MapTiler instead of OpenStreetMap, as a row marked DRAFT. It has not been deployed.

## Verification

Every check that can run without a key and a phone has passed. The on-device checks are still open.

| Check | Result |
| --- | --- |
| Debug build (`assembleDebug`) | Passed |
| Unit tests (`testDebugUnitTest`) | 588 passed, 0 failed |
| Release permissions (`processReleaseManifest`) | Unchanged: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_GSERVICES` and the app's own receiver permission. No location permission. |
| No real key in the repo | Confirmed: only the `MAPTILER_API_KEY` name and the `YOUR_MAPTILER_API_KEY` placeholder appear |
| Build without a key | Confirmed on a phone: the map shows "Map unavailable" |
| Tiles render with a real key | Not yet checked |
| Tile requests go only to `api.maptiler.com` | Not yet checked |
| Credit collapses to the ⓘ and its links open | Not yet checked |
| Pan, zoom, follow and markers unchanged | Not yet checked |

The map code itself has no automated tests, because it needs a real phone and a running map. The phone checklist is in `docs/osmdroid.md` §8.

## Licensing and attribution

The app meets every rule except MapTiler's logo, and one rule is our reading rather than MapTiler's confirmation.

| Rule | Source | Status |
| --- | --- | --- |
| Text credit "© MapTiler © OpenStreetMap contributors" on every map, each linked to its copyright page | MapTiler (all plans) | Met |
| MapTiler logo bottom left, linked to maptiler.com | MapTiler (Free plan only) | **Not met.** Waiting on Jul for an asset |
| Credit may collapse after 5 s or a pan, if an (i) button brings it back | OpenStreetMap Foundation | Met |
| Collapsing the credit is acceptable to MapTiler | MapTiler's guide does not say | **Unconfirmed.** Their own web toolkit collapses its credit on narrow maps |
| Credit stays easily readable | OpenStreetMap Foundation | Met at 10 sp; do not go smaller |
| Free plan is for non-commercial use | MapTiler | Met while this stays an academic project |

The credit must never be hidden by default, for example behind the alerts sheet or in Settings. Both MapTiler and the OpenStreetMap Foundation require it on the map without the user going looking. Dragging the sheet up covers it for a moment, which is the user's own action.

Sources: [MapTiler: Map attribution](https://docs.maptiler.com/guides/map-design/attribution/add-attribution), [OSMF Attribution Guidelines](https://osmfoundation.org/wiki/Licence/Attribution_Guidelines), [MapTiler Data License](https://www.maptiler.com/data/license).

## Decisions needed

The first two block the merge; the last two block only a public release.

| Decision | Owner | Options | Recommendation |
| --- | --- | --- | --- |
| Create the GuardBand MapTiler key, and decide who holds it | Jul | One shared team key, or one key per developer | One shared key, restricted to the app's user agent, handed out privately |
| How to add the MapTiler logo | Jul | Use MapTiler's published `logo.svg`, or an asset from Figma | Use MapTiler's own file, so it matches what they require |
| Ask MapTiler whether the collapsing credit is acceptable | Jul | Email MapTiler support, or keep the credit always expanded | Email them before any public demo; keep the collapse until they answer |
| Bump the Privacy Notice version for the MapTiler change | Jul + adviser | Bump the notice version and `CONSENT_VERSION`, or treat it as a wording fix | Decide during the parked adviser review, in the same deploy |

The user-agent value for the key's restriction is exactly `GuardBand/1.0 (+https://github.com/jspdavis/GuardBand)`. Changing it later breaks every installed copy until the dashboard is updated.

## Recommended next moves

Get the key first: everything after it depends on seeing real tiles on a phone.

1. **Jul creates the key** in the MapTiler dashboard and shares it privately. Each developer pastes it into `local.properties`, then syncs and rebuilds.
2. **Phone check with the key.** Tiles render, the credit appears and collapses, its links open, and pan, zoom and follow behave as before. Confirm in logcat that tile requests go only to `api.maptiler.com`.
3. **Add the MapTiler logo** once Jul picks the asset. It sits bottom left, in the same row as the credit.
4. **Commit and merge** `feature/maptiler-tiles` into `mvvm-main` with `--no-ff`, and add the day's entry to the in-app Changelog.
5. **Email MapTiler** about the collapsing credit, before any public demo.
6. **Fold the notice change into the adviser review.** Deploy the MapTiler row, and any version bump, together with the other parked wording changes.

## Known limits and risks

None of these block an academic demo, but each matters before a public release.

- **The key ships inside the app.** Anyone with the installed app can extract it. Only the user-agent restriction and the monthly cap protect it, and the user agent can be copied too.
- **The free plan pauses at its monthly limit.** Past the cap, every phone shows a grey map until the next month. The tile cache keeps normal use well under it.
- **Changing the key or the user agent breaks older installs.** Installed copies keep sending the old values until they are updated. Keep an old key alive until those builds are gone.
- **The key could appear in logs in two rare cases.** The map library prints a tile's full address on a redirect, or on a reply that is not an image. Neither should happen with MapTiler.
- **The zoom limit of 22 is not confirmed for this style.** MapTiler documents 22 for its standard maps; with the key, the style's own settings page can confirm it.
- **The ⓘ button is 40 dp,** under Android's recommended 48 dp touch target. Jul can enlarge it when styling.

## Appendix: files changed

All changes are uncommitted on `feature/maptiler-tiles`, cut from `mvvm-main` at `8f77ad2`.

| Area | Files |
| --- | --- |
| New code | `ui/track/MapTilerTileSource.kt` (the tile source, key and credits), `ui/track/MapAttribution.kt` (the collapsing credit) |
| Removed | `ui/track/GuardBandTileSource.kt` (the old OpenStreetMap source) |
| Edited code | `ui/track/TrackFragment.kt`, `ui/track/OsmdroidConfig.kt` (comments only) |
| Layout and resources | `fragment_track.xml`, `strings.xml`, `colors.xml`, `dimens.xml`, `themes.xml`, new `ic_info.xml` and `bg_map_attribution_info.xml` |
| Build | `app/build.gradle.kts` (reads the key), `gradle/libs.versions.toml` (a comment) |
| Docs | `docs/osmdroid.md` (§4 is the full design), `docs/handoff.md`, `docs/mock-sender-and-receiver.md`, `CLAUDE.md` |
| Hosted page | `hosting/public/privacy/index.html` (draft MapTiler row, not deployed) |

The full technical design, including the empty-key behaviour and the troubleshooting table, is in `docs/osmdroid.md`.
