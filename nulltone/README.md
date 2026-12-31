# Nulltone

An Android music player that streams from YouTube Music, with lyrics at the centre of it.

- **Streaming**: search, home, charts, albums, artists, playlists and mixes. No account needed.
- **Your own music**: add audio files from the phone, or the address of a song list on the web, and they sit alongside YouTube Music on Home, in Search and in the Library. See [Music providers](#music-providers).
- **Downloads**: songs, albums or whole playlists, for playing offline, listed by song or by album. Lyrics are saved with them, and missing ones are looked for again when the app opens. Files are converted to 320 kbps AAC by default. YouTube Music itself sends at most about 160 kbps, so this makes bigger files, not more detail; pick High to keep the original.
- **Lyrics from any server**: add any LRCLIB-compatible domain, or any address using `{title}`, `{artist}`, `{album}`, `{duration}` or `{videoId}`. It reads LRC, word-timed LRC, TTML, JSON and plain text. Sources are tried in the order you choose.
- **A seek bar made of the lyrics**: thick where there's singing, thin where there isn't. Drag it to see the words you'd land on.
- **Sync your own lyrics**: tap along with the song, fix any line, then keep it or publish it to LRCLIB.
- **Audio or video**: signed in with Google, a switch at the top of the player swaps a song for its music video and back, keeping your place. Videos are only ever streamed, up to 720p, or 480p on mobile data; downloads stay audio only. The picture isn't fetched while the player is closed or showing lyrics.
- **Gapless**: songs run straight into each other. The silence recorded at the start and end of a song is left out too; quiet parts inside a song aren't touched.
- **Albums play the album**: YouTube Music lists the music video for many album songs. Nulltone swaps in the recording that's on the album.
- **Comments**: what people said on YouTube, from the music video when there is one, with replies, Top and Newest. Read-only, and fetched without your account.
- **Google sign-in, if you want it**: your YouTube Music playlists, albums, artists, likes and recommendations. You sign in on Google's own page, and the session stays in the phone's WebView, out of backups. Songs themselves are still fetched without the account.
- **Themes**: light, dark, pure black, any color, and liquid glass (blur needs Android 12, bent edges Android 13).
- Likes, playlists, history, queue reordering, sleep timer, speed, notification and headset controls.

## Music providers

Settings, Music providers. YouTube Music is built in. You can add:

- **Files on the phone**: pick them there, or share audio to Nulltone from another app. Nulltone keeps its own copy. Title, artist, album and cover come from the file, and lyrics from an MP3's lyrics tag. Picking `song.mp3` and `song.lrc` together uses the .lrc instead.
- **A web address** serving a JSON song list. A bare domain means `https://that-domain/nulltone.json`. Lists are read again each time the app opens.

```json
{
  "name": "My music",
  "songs": [{
    "title": "Song", "artist": "Someone", "album": "Album", "duration": 164,
    "artwork": "song.jpg", "audio": "song.mp3", "lyrics": "song.lrc"
  }]
}
```

Only `title` and `audio` are needed. Links can be relative to the list, `artists` can be a list, and `lyrics` can be the LRC text itself. Lists can only point at web addresses.

To build songs into your own copy, put tagged files in `app/src/main/assets/starter/`. That folder is git-ignored.

## Build

Needs JDK 21 and an Android SDK with platform 37.1.

```
./gradlew :app:assembleRelease
```

To sign with your own key, create `keystore.properties` here (it's git-ignored) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, the debug key is used. Android only installs an update over an existing copy when both are signed with the same key.

## Tests

```
./gradlew :app:testDebugUnitTest                   # offline
NULLTONE_LIVE=1 ./gradlew :app:testDebugUnitTest   # also uses YouTube Music and LRCLIB, and saves screenshots to app/build/shots
```

## How it's put together

| Part | Where |
|---|---|
| Catalogue (YouTube Music's web API) | `data/Catalog.kt` |
| Audio links (NewPipe Extractor) | `data/Streams.kt` |
| Your own music | `data/Own.kt`, `ui/Providers.kt` |
| Google account | `data/Session.kt`, `data/Likes.kt`, `ui/SignIn.kt` |
| Themes and glass | `ui/Palette.kt`, `ui/Glass.kt` |
| Playback, cache, queue | `player/` |
| Gapless playback | `player/Gapless.kt`, `player/Edges.kt`, `data/Trim.kt` |
| Comments | `data/Comments.kt`, `ui/CommentsView.kt` |
| Downloads | `data/Downloads.kt` |
| Lyrics parsing, sources, publishing | `lyrics/` |
| Screens | `ui/` |

If playback stops working after a change at YouTube, updating the NewPipe Extractor version in `app/build.gradle.kts` is usually the fix.

## Licence

NewPipe Extractor is GPL-3.0, so a distributed copy of this app has to be under GPL-3.0 too. The fonts, Gabarito and Hanken Grotesk, are under the SIL Open Font Licence (see `licenses/`).

Not affiliated with YouTube or Google. YouTube's terms don't allow downloading or third-party playback without permission, so using it is your call.
