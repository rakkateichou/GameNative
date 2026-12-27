# GameNative r

A personal fork of [GameNative](https://github.com/utkarshdalal/GameNative) for an AYN Thor. It installs as
`app.gamenative`, the same app id as GameNative, signed with its own key, so it replaces the official app instead of
sitting next to it, and official releases can't update it. In the launcher it's called "GameNative r" and its icon
has an orange "r" badge.

## What it changes

The fork's commits on branch `gamenative-r`, on top of an upstream release (`git log upstream-tag..gamenative-r`):

- Hardware keyboards type the characters of their Android keyboard layout (e.g. a Russian layout types Cyrillic).
- Its own name and icon badge, and no prompts to install official updates.
- Signs out instead of crashing when saved sign-ins can no longer be decrypted (after moving data from the official
  app).
- Its own launch screen: the game's art in slanted strips that take on colour as the launch gets on, with the game's
  logo and the current step under them. No app name, tips or back button; the device's Back aborts the launch. It uses
  the art of the Cocoon launcher where there is some. Sponsor cards are off and detailed launch progress is on by
  default.
- Its own build and release workflow.

## Releases

`.github/workflows/gamenative-r.yml` runs every 6 hours, on every push to `gamenative-r` and on demand (Actions >
GameNative r > Run workflow). When upstream has a new release, or `gamenative-r` has changed since the last release,
it rebases the fork's commits onto upstream's newest release inside the run (the branch itself is not rewritten),
builds the legacy release APK, checks it is signed with the fork's key, and publishes it as a release named after its
version, e.g. `1.4.2-prerelease-r.3`. Obtainium on the device follows these releases.

- Upstream prereleases are followed too. Set the repository variable `UPSTREAM_CHANNEL` to `stable` to follow only
  stable releases.
- If the fork's commits no longer rebase cleanly, the run fails (GitHub emails about failed runs) and they need
  rebasing by hand: rebase `gamenative-r` onto the new upstream tag, fix the conflicts and push.
- Pull requests to `gamenative-r` get a build check without a release.
- Native code: `libvulkan_renderer.so` (Vulkan renderer, LSFG) ships prebuilt from `jniLibs`; Gradle doesn't build
  it. The fork never commits that binary. When the fork's commits change its sources (`cpp/CMakeLists.txt`,
  `winlator/`, `lsfg/`, the adrenotools and lsfg-vk-android submodules), the workflow rebuilds it from source on top
  of the upstream release, with the settings of `tools/build-adrenotools-libs.sh`. A local build needs the same:
  that script (or just its `vulkan_renderer` target) before Gradle. Native unit tests: `app/src/main/cpp/lsfg/tests/run.sh`.

Secrets: `KEYSTORE` (the keystore, base64), `KEYSTORE_KEY_ALIAS`, `KEYSTORE_KEY_PASSWORD`, `KEYSTORE_STORE_PASSWORD`,
and optionally `STEAMGRIDDB_API_KEY` (free from steamgriddb.com) for SteamGridDB artwork. The keystore itself is
kept off GitHub as well; without it no update can be installed over the app, only a reinstall that loses its data.

## Known differences from official builds

- GameNative's shared shader cache refuses uploads from builds that aren't signed with GameNative's key (HTTP 403),
  so the fork doesn't share shader caches (and very likely doesn't receive them).
- No Play Integrity project number, PostHog analytics or RevenueCat key of the official builds.
