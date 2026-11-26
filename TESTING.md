# Testing RSS Widget NG

## Automated checks

Configure the JDK and Android SDK as described in [README.md](README.md), then run the following from the project folder.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
```

On macOS or Linux, use `./gradlew` in place of `.\gradlew.bat`.

The unit tests cover RSS and Atom parsing, a feed containing 125 posts, nested OPML import and export, publisher names in OPML, unsafe URL rejection, XML document type rejection, Unicode truncation, sort orders, refresh interval conversion and post filtering.

## Device checks

Use a device or emulator with a launcher that supports widgets. Include Android 17 when checking compatibility with that release.

1. Add the widget, import an OPML list or add a feed, and press Refresh. Check that stories appear and the last-refresh timestamp advances.
2. Resize the widget and scroll to the last displayed story.
3. Tap titles, summaries and thumbnails to open stories. Try both browser options.
4. Return to the widget and check the eye icon and Read label. Enable Hide read posts and confirm that opened stories disappear.
5. Test post count and age limits with each sort order. Confirm that the newest eligible stories are selected before applying the display sort.
6. Add a second widget and give it a different feed selection through its gear icon. Check that the first widget keeps its selection.
7. Switch between system light and dark themes and check the widget and settings.
8. Adjust fonts, sizes and summary length. Check that a summary length of 0 hides summaries.
9. Try all thumbnail positions. Turn thumbnails off and confirm that the position control becomes disabled.
10. Set opacity to 0% and 100%. Check that text and controls remain visible.
11. Test refresh with connections that satisfy and fail the selected network restrictions. Check the displayed status.
12. Wait for automatic refresh, allowing for Android scheduling delays. Repeat after a device restart.
13. Enable diagnostic logging and share a report through the bug icon. Check that the receiving app gets a readable text attachment.
14. Export and re-import OPML. Check feed names, URLs and the replacement confirmation.
15. Test backup and restore. Check preferences and widget feed selections, then fetch stories again.

## Reporting failures

Record the app version, Android version, launcher, relevant settings, steps to reproduce and expected result. For refresh failures, include the diagnostic log and feed-health message.
