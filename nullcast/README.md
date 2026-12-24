# NullCast

Shows what you see in a Meta Quest on a Fire TV, over your own Wi-Fi, with game sound.

There are two apps, and you need both:

| App | Goes on | What it does |
| --- | --- | --- |
| `NullCast TV` (`tv/`) | Fire TV | Announces itself on the network, shows a 4-digit code, plays the stream |
| `NullCast` (`quest/`) | Quest 2, Pro, 3, 3S | Lists the TVs it finds, captures the view and sound, sends them |

**The TV does not show up in the Quest's own built-in Cast menu.** That menu is for Google Cast
devices, and Google Cast receivers prove who they are with a certificate that Google issues. NullCast
does not pretend to be one. You pick the TV inside the NullCast app on the headset instead.

## Installing

**Fire TV.** Sideload `nullcast-tv.apk`:

1. Settings > My Fire TV > About: press OK on the device name seven times. Go back and open Developer options.
2. Turn on ADB debugging, then from a computer: `adb connect <fire-tv-address>` and
   `adb install nullcast-tv.apk`. (Or use the Downloader app with a link to the APK, after allowing it
   to install unknown apps.)

Newer sticks run Vega OS instead of Fire OS and cannot run Android apps, so NullCast does not work on
them: the Fire TV Stick 4K Select, the 2026 Fire TV Stick HD, and the newest plain "Fire TV Stick 4K".
The 4K Plus, 4K Max, Cube, older sticks and TVs with Fire TV built in run Fire OS.

**Quest.** Turn on developer mode for the headset in the Meta Horizon phone app, plug it into a
computer, allow USB debugging in the headset, and run `adb install nullcast-quest.apk` (SideQuest works
too). It appears in the app library, under Unknown Sources on some versions.

## Casting

1. Open NullCast TV on the Fire TV and leave it open. It shows a code.
2. Open NullCast on the Quest, pick the TV, enter the code (it is remembered), press Start casting.
3. Allow sharing when the headset asks. If it offers a choice, pick the entire view, not one app.
4. Start your game. To stop, open NullCast again and press Stop casting.

Press OK on the Fire TV remote during a cast to see frame rate, bitrate and dropped frames.

If the TV is not listed, type the address from the TV screen into the app. Guest networks and routers
with "client isolation" block devices from reaching each other at all.

## Quality

| Setting | Picture | Peak bitrate |
| --- | --- | --- |
| Smooth | 1280×720 | 10 Mbps |
| High (default) | 1920×1080 | 25 Mbps |
| Max | 2560×1440 | 40 Mbps |

All aim for up to 60 fps. HEVC is used when both devices support it, otherwise H.264. A size the TV cannot decode
falls back to the next one down. When Wi-Fi cannot keep up, late frames are dropped and the bitrate
falls, then climbs back, so the picture stays current. Put both devices on 5 GHz Wi-Fi for High and Max.

## Limits

- Apps that block screen capture show up black. That includes most paid video apps.
- The code keeps strangers on your Wi-Fi from casting to your TV, but the stream itself is not
  encrypted. Use it on a network you trust.
- Capture ends if another app starts recording or casting.

## Building

Needs JDK 17+, Gradle 8.11+ and the Android SDK (platform 35), with `ANDROID_HOME` set:

```
gradle :core:test assembleDebug
```

APKs land in `tv/build/outputs/apk/debug/` and `quest/build/outputs/apk/debug/`. Debug APKs built on
different computers are signed with different keys, so uninstall the old one before installing a new one.

`core/` is plain Java with no Android in it: discovery (UDP 47830), the stream protocol (TCP 47831) and
the congestion handling, with tests.
