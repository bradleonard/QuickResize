# Quick Resize

Shrink photos on your Android phone so they're small enough to email, much like PowerToys Image Resizer on Windows.

Select photos in Gallery, tap **Share → Quick Resize**, pick a size, and tap **Email**.

## Download

Get the latest APK from the [Releases page](https://github.com/bradleonard/QuickResize/releases/latest).

To install it, open the APK on your phone. Allow **Install unknown apps** when asked. If Play Protect warns you about an unrecognized app, tap **More details → Install anyway**.

Requires Android 10 or newer.

## Features

- **Share-sheet integration.** Resize one photo or many straight from Gallery, Google Photos or My Files.
- **PowerToys-style presets:**
  - Small: 854 × 480
  - Medium: 1366 × 768 (good for email)
  - Large: 1920 × 1080
  - Phone: 320 × 568
  - Custom width × height, or a percentage of the original
- **Shape is kept.** Photos keep their aspect ratio, and portrait photos are handled correctly.
- **Only shrink.** Small photos are never made bigger (on by default).
- **HEIC converted to JPEG.** Samsung's "high efficiency" photos become JPEGs, with adjustable quality.
- **Metadata removed.** The resized copies carry no GPS location or camera info.
- **Email-only button.** Offers Gmail, Samsung Email, Outlook and other mail apps. There's also a general Share button and **Save to Gallery**, which saves to `Pictures/Resized`.
- **Size check.** Shows the size before and after, and warns if the total is over 20 MB.
- **Safe for originals.** Your original photos are never changed.

## Building from source

1. Install [Android Studio](https://developer.android.com/studio).
2. Clone this repo and open the folder with **File → Open**.
3. Let Gradle sync, connect your phone with USB debugging on, and press **Run**.

To make a release APK, use **Build → Generate Signed App Bundle or APK → APK** with your own keystore.

## Project layout

```
app/src/main/java/io/github/bradleonard/quickresize/
  ImageResizer.kt     resize math, decode/encode, save to Gallery, email/share intent
  ResizeViewModel.kt  app state and saved settings
  MainActivity.kt     share-sheet handling and the Compose UI
```

To change the presets, edit `Presets.all` in `ImageResizer.kt`.

## License

[MIT](LICENSE) © 2026 Brad Leonard
