# Spec: replace Chocolate4U geo source with FDeghy

- Repo: `hesamhanari/ZedSecure` (fork of `CluvexStudio/ZedSecure`)
- Branch: `feat/fdeghy-geo-source`
- Base commit: `772b316ff876c460e0141322c93242155976b4f5` (main)
- Target PR: `CluvexStudio/ZedSecure`, base `main` — closes #126 and #129
- Builder: Neon (Antigravity). Reviewer: Neon, in a separate fresh session.
- Antislop mode: during

## Goal

Replace the Chocolate4U Iran geo-files source with FDeghy entirely. No
Chocolate4U reference may remain in code, strings, or resources (except git
history and this spec file, which is deleted in the final commit).

## Evidence (verified live 2026-12-10, recompute before building)

- FDeghy is a fork of Chocolate4U. Same base files, same category names, so
existing rules work unchanged.
- FDeghy latest release `202612102003`, published 2026-12-10T20:05:06Z:
`geoip.dat` 17,226,576 bytes, `geosite.dat` 13,104,992 bytes. Both URLs
below returned HTTP 200 with exactly those sizes (curl -L, 2026-12-10):
  - `https://github.com/FDeghy/Iran-v2ray-rules/releases/latest/download/geoip.dat`
  - `https://github.com/FDeghy/Iran-v2ray-rules/releases/latest/download/geosite.dat`
- FDeghy `geosite.dat` carries every category ZedSecure uses: `ir`,
`category-ir`, `ads`, `category-ads-all`, `malware`, `phishing`,
`cryptominers` (plus `social`, `nsfw`, `sanctioned`). FDeghy `geoip.dat`
carries `ir`, `private`, and `cdn` (Akamai / Edgio / BunnyCDN on top of the
shared CDN list).
- CORRECTION — do NOT repeat the premise in #126 / #129 that Chocolate4U
is stale: Chocolate4U latest release `202612102006` was published
2026-12-10T20:07:23Z (`geoip.dat` 16,652,205 bytes, `geosite.dat`
8,391,762 bytes). Both sources are updated daily. The case for FDeghy is
its extras (own Iran-domain list, `geoip:cdn`, CI validation of the IP /
CIDR lists), not staleness. The PR body must say this plainly.
- ZedSecure rules that depend on these files (do NOT change them):
`RulesetItem.kt` lines 68, 95, 101, 205, 215-216, 241, 244-245
(`geosite:category-ads-all`, `geosite:category-ir`, `geoip:ir`) and
`XrayJsonBuilder.kt` lines 643-680 (same categories).

## §1 — Exact edits (named files only, no other files)

1. `shared/src/commonMain/kotlin/dev/cluvex/zedsecure/domain/model/AppSettings.kt`
   - Line 216: `Chocolate4U("Chocolate4U/Iran-v2ray-rules"),` becomes
     `FDeghy("FDeghy/Iran-v2ray-rules"),` — same position in the enum
     (after `Runetfreedom`), same shape.
   - Line 439: `val geoFilesSource: GeoFilesSource = GeoFilesSource.Chocolate4U,`
     becomes `val geoFilesSource: GeoFilesSource = GeoFilesSource.FDeghy,`
2. `shared/src/commonMain/kotlin/dev/cluvex/zedsecure/data/assets/GeoAssets.kt`
   - Line 17: default parameter `GeoFilesSource.Chocolate4U` becomes
     `GeoFilesSource.FDeghy`.
3. `assets_source_hint` strings — replace only the word `Chocolate4U`
   with `FDeghy`, nothing else, in all five locales:
   - `shared/src/commonMain/composeResources/values/strings.xml:439` (en)
   - `shared/src/commonMain/composeResources/values-fa/strings.xml:392` (fa)
   - `shared/src/commonMain/composeResources/values-zh/strings.xml:440` (zh)
   - `shared/src/commonMain/composeResources/values-ru/strings.xml:440` (ru)
   - `shared/src/commonMain/composeResources/values-es/strings.xml:414` (es)
4. `app/src/main/res/values/arrays.xml:254` — item
   `Chocolate4U/Iran-v2ray-rules` becomes `FDeghy/Iran-v2ray-rules`.
   (The `geo_files_sources` array has no other reference in the repo;
   update it anyway so no stale name remains.)
5. `desktop/src/main/kotlin/dev/cluvex/zedsecure/desktop/platform/DesktopSettings.kt`
   — migration for existing desktop users whose stored JSON says
   `"geoFilesSource":"Chocolate4U"`:
   - Bump `DEFAULTS_VERSION` `"3"` to `"4"` (line 97), following the
     existing `Loyalsoldier` migration pattern at lines 40-52.
   - The stored value must land on `FDeghy` and every other stored setting
     must survive unchanged.
   - Do NOT reference `GeoFilesSource.Chocolate4U` anywhere — it no longer
     exists. First verify what the current decoder does with the unknown
     value: the `Json` config at line 20 has `coerceInputValues = true`.
     If an unknown enum value decodes cleanly (coerced) with all other
     settings intact, a `DEFAULTS_VERSION` bump plus the mapping is enough.
     If it drops or resets the whole settings object, fix it by rewriting
     the raw JSON string `"Chocolate4U"` to `"FDeghy"` before decode (or an
     equivalent that preserves all other settings). State which behaviour
     was observed and which fix was used.
6. `app/src/main/java/dev/cluvex/zedsecure/data/settings/SettingsRepository.kt`
   — no code change is expected: `prefs.enum("geo_source", ...)` at line
   205 falls back to the new default when the stored name is unknown
   (lines 512-514: `enumValueOf` failure returns `fallback`). Prove it
   with the Android test below instead of assuming it.

## §2 — Regression anchor (tests must FAIL on base 772b316, PASS with the fix)

- Android: a stored pref `geo_source = "Chocolate4U"` loads as
  `GeoFilesSource.FDeghy`, no crash, no other setting disturbed.
  On base this fails (it loads as Chocolate4U).
- Desktop: a stored settings JSON containing
  `"geoFilesSource":"Chocolate4U"` plus a sentinel unrelated setting
  (e.g. a non-default theme or accent) loads as `FDeghy` with the sentinel
  setting preserved exactly. On base this fails (source stays Chocolate4U).
- Repo-wide search for `Chocolate4U` (excluding `.git` and this spec file)
  returns zero hits after the change.
- The Assets screen source list shows exactly Loyalsoldier, runetfreedom,
  FDeghy — in that order.
- Download check: both FDeghy `releases/latest/download` URLs above return
  HTTP 200 with non-empty bodies. CI does not run on fork PRs (see below),
  so if the suite cannot reach the network, say so and rely on the manual
  curl check recorded in Evidence — do not claim a network check ran.

## Out of scope — do not touch

- `RulesetItem.kt`, `XrayJsonBuilder.kt`, `GeoAutoFetch.kt`,
  `GeoAssetsRepository.kt`, `DesktopGeoAssets.kt`: the download URL pattern
  `https://github.com/${source.repo}/releases/latest/download/$name` is
  unchanged and already works for FDeghy.
- No new routing rules or categories. Do NOT add a `cdn-ip.dat` download:
  FDeghy `geoip:cdn` is available inside `geoip.dat` but no rule uses it.
- No file outside the §1 list. Flag anything else as out of scope.

## PR body (for the final, non-draft PR)

- Title: `Replace Chocolate4U geo source with FDeghy`
- Body: closes #126 and #129; FDeghy is a fork of Chocolate4U with the
  same categories, so existing rules work unchanged; verified live that
  both files are served at the existing download URL pattern; corrects the
  record that Chocolate4U is not stale (both released 2026-12-10) and gives
  the real reason (FDeghy extras + active maintenance); notes the Android /
  desktop migration for existing Chocolate4U users.

## Delivery rules

- Delete this spec file in the final commit. The final diff must contain
  only the §1 files (plus tests). Verify the spec file is absent before
  marking the PR ready.
- CI does not run on fork PRs (`fork-pr-guard.yml`, commit 11b9bb7). Run
  checks locally and report exactly what ran and what did not. A previous
  PR (#114) could not resolve the Android Gradle plugin 9.3.2 (Google Maven
  HTTP 404) — if the Gradle build cannot run in this environment, say so
  plainly instead of claiming it passed.
