# Demens fork

Based on techgenius1/tvOS-Launcher. The upstream Apache-2.0 license and NOTICE remain in place.

This fork adds a passive VPN status pill to both Classic and Night Scenes home screens. The existing SF Symbols-style shield glyph is reused from `Glyphs.java`, inside the same glass circle as neighboring controls. A green shield means Android reports an available VPN transport; a gray shield means none is reported, and amber means the status could not be read. The indicator does not establish a VPN, test external connectivity, or detect VPNs running on a router. Per-app VPN exclusions can limit what Android exposes to the launcher. English and Russian labels are included; other locales fall back to English.

The indicator subscribes to network callbacks while its window is visible and unregisters when hidden or detached. It uses the existing ACCESS_NETWORK_STATE permission, without polling or additional runtime permissions.

## Build and identity

The original source namespace is retained for easier upstream merges. `build-fork.sh` stages the sources in the ignored `.fork-build/` directory, rewrites self package references to `com.demens.tvoslauncher`, and labels the app `tvOS Launcher Demens`. The resulting APK installs alongside the original with its own preferences. The regular upstream `build.sh` remains available, but fork releases must use `build-fork.sh`.

Requires JDK 17, Python 3 and Android SDK build-tools/platform 34. Use an absolute keystore path:

```sh
export RELEASE_KEYSTORE=/absolute/path/to/demens-release.jks
# Set RELEASE_KEYSTORE_PASS privately in the shell; never commit it.
export RELEASE_KEY_ALIAS=demens-release
VERSION_CODE=19 VERSION_NAME=2.3.0.1 ./build-fork.sh
```

Output: `build/tvos-home.apk`. Keep the signing key and password backed up privately: all future in-place updates require the same key, package name and increasing version code.

## Updates

The updater now targets `xDemensx/tvOS-Launcher/releases/latest`. Publish a non-prerelease GitHub release containing the signed fork APK and a numeric version tag (first fork version: `v2.3.0.1`). A source-only tag without an APK is insufficient. New upstream changes must be merged and rebuilt into a fork release; the installed APK does not merge source changes itself.

## Validation

Built with Android SDK 34 and JDK 17. APK signature and separate package identity verified. Device checks target Xiaomi MiTV-AFMU0 on Android 14. See the pull request for actual observed results and remaining checks. Android 9/12 and alternate display resolutions require additional devices; those checks have not been performed.
