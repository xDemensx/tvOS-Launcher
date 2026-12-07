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
VERSION_CODE=27 VERSION_NAME=2.3.0.9 ./build-fork.sh
```

Output: `build/tvos-home.apk`. Keep the signing key and password backed up privately: all future in-place updates require the same key, package name and increasing version code.

## Updates

The updater now targets `xDemensx/tvOS-Launcher/releases/latest`. Publish a non-prerelease GitHub release containing the signed fork APK and a numeric version tag (first fork version: `v2.3.0.1`). A source-only tag without an APK is insufficient. New upstream changes must be merged and rebuilt into a fork release; the installed APK does not merge source changes itself.

## Author release notifications

Settings > Updates has separate sections for installable fork updates and read-only author releases. `UpstreamUpdates` queries the author's stable latest release without extracting, downloading or installing its APK. Metadata and notification preferences use `upstream_updates`, separate from the fork updater's `updates` cache.

The author version is compared with `UpstreamVersion.BASE_VERSION` (currently `2.3.0`), never with the fork's version. Automatic notifications are enabled by default, check daily, retry failures after an hour, and appear once per new author release on Home. They can be disabled independently from fork updates. A manual check always refreshes and shows a read-only dialog linking to the author's release. Network failures preserve cached metadata but display an error rather than declaring it current.

When integrating a future author release, merge its code into a feature branch, keep the fork changes, update `BASE_VERSION` only after integration and testing, and publish a new signed fork APK with an increased version code. Merely changing the fork's version does not mark upstream changes integrated.

Run the dependency-free version/notification policy tests with JDK 17:

```sh
mkdir -p /tmp/tvos-upstream-tests
javac --release 11 -d /tmp/tvos-upstream-tests src/com/techgenius/tvoslauncher/UpstreamVersion.java tests/UpstreamVersionTest.java
java -cp /tmp/tvos-upstream-tests com.techgenius.tvoslauncher.UpstreamVersionTest
```

## Spotify mini player

The Spotify widget is added to both home dashboard layouts and the existing enable/move/disable menu. New installations and saved widget lists place it first once; existing widget order is preserved otherwise. Hold OK on the card to move or disable it.

The album cover stays on the left; title/artist, a single progress-and-time row and transport buttons are stacked on the right. The card reads only Spotify media controllers (`com.spotify.tv.android` and `com.spotify.music`), displays the metadata artwork/title/artist, and sends previous, play/pause and next commands to that exact controller. The fourth button opens Spotify. Unsupported transport actions appear dimmed and are not dispatched. If Spotify has no active session, the card offers to open Spotify instead of controlling another app. Cover images come from Android media metadata. An artwork URI takes precedence over generic app-icon bitmaps; otherwise the card falls back to a notification large icon or metadata bitmap. When Spotify supplies a URI, the widget loads bounded HTTPS/content artwork on a background executor, samples it to at most 256 pixels and keeps a small memory cache. It never uses the Spotify Web API or asks for account credentials.

With the card selected, press OK to enter its controls, Left/Right to choose a button, and OK to activate it. The card retains Android focus and draws the selected button white, avoiding nested-focus loss in the launcher. Back exits to the card; Up/Down return to normal dashboard navigation. The timer advances once a second only while the widget is visible and Spotify is playing; on pause/hidden/detach it stops. Session listeners and controller callbacks are released when hidden or detached.

Android requires notification-listener access for media-session control. Without access, the card explains the system permission and opens the existing on-screen access flow. No additional permission is silently granted by the widget. Listening on Spotify Connect from another playback device may not appear in the TV's local media session.

## Validation

Built with Android SDK 34 and JDK 17. APK signature and separate package identity verified. Device checks target Xiaomi MiTV-AFMU0 on Android 14. See the pull request for actual observed results and remaining checks. Android 9/12 and alternate display resolutions require additional devices; those checks have not been performed.

## Compact dock and resolution-independent widgets

Wide banners use a compact 112x63 design-unit frame, smaller spacing and a translucent gradient
panel. Dashboard geometry and text use Ui's 960x540 grid instead of Android density/SP; this also
covers notes/calendar typography and the RAM ring. Cards use shared 282x96 dimensions, 12-unit
gaps/radii, matching vertical padding and a thinner focus border. Scene images decode to ARGB_8888
so sky gradients keep their source colour precision.

On the tested Xiaomi MiTV-AFMU0 / Android 14 device, the HDMI output is 3840x2160 but the system
reports `ro.surface_flinger.max_graphics_width=1920` and `max_graphics_height=1080`. Both resetting
and explicitly requesting a 3840x2160 Android workspace left the launcher buffer and framebuffer
at 1920x1080, confirmed with SurfaceFlinger and screenshots. This is not a successful native-4K
test. The device was returned to 1920x1080 / 320 dpi. Widgets retained the same measured bounds
while density temporarily changed from 320 to 640 dpi. No system image, root or firmware changes
were attempted. Bundled scene images themselves remain 1920x1080.

## Interface typography

Settings > Look and scenes > Interface font selects Nunito (default), Rubik, Manrope or Inter.
Menus, controls, labels and widgets share regular/medium/semibold/bold weights. The choice page
previews Cyrillic and numbers in each real family; a change rebuilds Settings and Home on return.
Large-clock styles and their original font assets stay independent and unchanged. Technical
pairing codes retain monospace; emoji retain system fallback. The 12 new static TTF instances
(400/500/600/700) are generated from the pinned Google Fonts sources recorded in
assets/fonts/Interface-fonts-sources.json. Complete Cyrillic and digit coverage was checked for
each instance. Static fonts avoid dependence on variable-font APIs. SIL OFL licences and
attributions ship in assets/fonts and NOTICE. No runtime font downloads are used.

The Spotify card reserves fixed timeline and transport rows below a weighted metadata column.
This keeps font metrics from pushing the button circles beyond the card content bounds. The
transport buttons are 22 design units and the timeline is 14; card dimensions and typography
remain shared with the other dashboard widgets.

Google Sans is a fifth interface option. Its four static weights use opsz=18 / GRAD=0 and contain
Latin/Greek/Cyrillic plus common symbols; other scripts use Android fallback. See
assets/fonts/GoogleSans-sources.json and GoogleSans-LICENSE.txt for source hashes and licensing.
