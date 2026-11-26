# RSS Widget NG

Read your favourite RSS and Atom feeds straight from your Android home screen. RSS Widget NG is a resizable, scrolling widget that brings headlines, summaries and optional thumbnails together in one place. Tap a story to open it in the built-in browser or your default browser.

## Features

- Customise the widget title, title and summary fonts, text sizes and background opacity.
- Follow Android’s light and dark themes.
- Show headlines, summaries, feed names and publication dates, with optional thumbnails on the left, right or above the text.
- Add, edit and remove feeds, and import or export OPML feed lists.
- Choose a different selection of feeds for each widget.
- Track opened stories with an eye icon and Read label, with an option to hide read posts.
- Limit post count or age, and sort by newest, oldest or feed provider.
- Refresh manually or automatically, with optional Wi-Fi and roaming controls.
- View feed health and share an optional diagnostic log as a text file.
- Back up feed lists and preferences through Android Auto Backup.

## Requirements

RSS Widget NG supports Android 12 and later, including Android 17. You need a launcher that supports home-screen widgets and an internet connection to retrieve feeds and open articles. The project currently compiles against and targets API 36. Launcher behaviour and background scheduling can vary by device.

## Getting started

1. Install an APK, or build one using the instructions below.
2. Open your launcher’s widget picker and add **RSS Widget NG**.
3. Tap the gear icon and add RSS or Atom feed URLs, or import an OPML file.
4. Tap Refresh to fetch your feeds, then resize the widget to suit your home screen.

Use a feed’s RSS or Atom URL when adding it. A website’s homepage will usually return a web page instead of feed data.

Settings save as you change them. Appearance, refresh options, post filters and read history are shared across widgets. Open an individual widget’s gear icon and choose **Choose feeds for this widget** to give it its own feed selection. **Use all feeds** includes feeds added to the library later.

## Building from source

Use JDK 17 or 21 and install Android SDK Platform 36. The project uses Android Gradle Plugin 8.13.2 and the included Gradle 8.13 wrapper. The first build needs internet access to download build dependencies.

In Android Studio, open the project folder, select your JDK as the Gradle JDK, let Gradle sync and install any requested SDK components. You can then build or run the **app** module.

For a command-line build, set `JAVA_HOME` to your JDK and either set `ANDROID_HOME` to the SDK directory or configure `sdk.dir` in your local `local.properties` file. Run this from the project folder on Windows.

```powershell
.\gradlew.bat :app:assembleDebug
```

On macOS or Linux, use `./gradlew :app:assembleDebug`.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk` and is signed with a development key for testing.

### Release builds

Run `.\gradlew.bat :app:assembleRelease` to create `app/build/outputs/apk/release/app-release-unsigned.apk`. Use Android Studio’s **Generate Signed App Bundle / APK** wizard with your release keystore to produce an installable release, or sign the unsigned APK with the Android SDK’s `apksigner` tool.

Keep your release keystore and password securely backed up. Updates to an installed release must use the same signing identity. Switching between debug and release builds normally requires uninstalling the existing app because their signing keys differ. Export your feed list before doing so.

Private signing material belongs outside version control. The project ignores `.release-signing/`.

## Settings and refresh behaviour

- The list scrolls through the unique, linked posts returned by each feed. If a feed fails to refresh, its most recent successful results remain available.
- The background opacity slider keeps text and controls visible at 0%. The widget and settings follow the system light and dark theme.
- Post titles are bold. Title and summary font families and sizes are independently configurable. A summary length of 0 hides summaries.
- Automatic refresh defaults to hourly. Android controls the exact execution time, with a minimum periodic interval of 15 minutes. The Wi-Fi and roaming switches also apply to manual refresh.
- OPML import replaces the feed list after confirmation. Export writes a standard OPML 2.0 feed list.
- Each widget can use its own selection of feeds from the shared feed library.
- A post count or age limit of **0** means no limit. An age limit also hides posts without publication dates.
- Font sizes use Android’s **sp** unit, which follows the system font-size setting.

## Troubleshooting

If a feed fails, check its entry in Settings for the last successful refresh and error details. If the widget has no stories, check its feed selection, read filter and post limits as well as the feed URL.

To report a problem, enable **Diagnostic log** in Settings, reproduce the problem and tap the widget’s bug icon. Share the `rss-widget-ng-diagnostic.txt` attachment along with the app version, Android version, launcher and a short description of what happened.

## Backup

Android Auto Backup and device transfer include the feed library, widget feed selections and preferences. Cloud backup runs on Android’s schedule when device backup is enabled. Cached stories, thumbnails, read history, feed health and diagnostic logs are local to each installation and excluded from the app’s backup rules. OPML export provides a portable copy of the feed list.

## Tests

Run the unit tests and Android lint checks from the project folder.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
```

Use `./gradlew` on macOS or Linux. Detailed test coverage and device checks are in [TESTING.md](TESTING.md).

## Licence and disclaimer

Copyright © 2026 MorpheusUK.

RSS Widget NG is licensed under the GNU General Public License, version 3 only (SPDX identifier GPL-3.0-only). See [LICENSE](LICENSE) for the full terms.

The software is provided “as is”, without warranty, to the extent permitted by applicable law. The warranty disclaimer and limitation of liability in sections 15–17 of the GPL apply, subject to applicable law and any written agreement. See [LICENSE](LICENSE) for the complete terms.
