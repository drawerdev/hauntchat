<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# App icon

`hauntchat-icon.svg` is the master (108 x 108 grid). The icon is a ghost drawn as one line, from blue to green, holding a white speech bubble on a near-black background (`#17181C`).

| File | What |
|---|---|
| `hauntchat-icon.svg` | Master |
| `hauntchat-icon-tile.svg` | The same picture on a rounded tile |
| `hauntchat-icon-512.png` | The tile, 512 px, for download pages and app stores |
| `fastlane/metadata/android/*/images/icon.png` | The same as `hauntchat-icon-512.png` |
| `app/src/main/res/mipmap-*/ic_launcher.png`, `ic_launcher_round.png` | Android 7.1 and older: the tile, and the same picture in a circle. mdpi 48, hdpi 72, xhdpi 96, xxhdpi 144, xxxhdpi 192 px |
| `app/src/main/res/mipmap-anydpi-v26/` | Android 8.0 and newer: adaptive icon |
| `app/src/main/res/mipmap-*/ic_launcher_foreground.png` | Adaptive icon foreground: the master (the glow of the eyes needs a PNG) |
| `app/src/main/res/drawable-v26/ic_launcher_monochrome.xml` | Themed icon layer (Android 13 and newer): the same picture in one colour |
| `old/` | The icon up to 0.2.0, kept for the record |

## Changing the icon

Change the master first, make the same change in the tile, then render both large with a web browser and scale them down to every size in the table. Keep the ghost inside the launcher's safe zone (a circle of radius 33 on the grid), or round icons cut its hem.
