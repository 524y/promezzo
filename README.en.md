# promezzo

[日本語](README.md)

A music player for Android, made for listening to classical music on the go.

Classical music has a wide range between its quietest and loudest passages. On a train or in the street, the quiet
passages disappear under the noise around you. If you turn up the volume to hear them, the loud passages become too loud.

promezzo raises only the quiet passages. It studies how the loudness of each piece changes beforehand and adjusts the
volume slowly, so you don't have to keep reaching for the volume buttons. The loudest passages play at close to their original level.

## Requirements

- A phone with Android 13 or later
- Music files stored on the phone (FLAC, WAV, MP3, AAC and other formats your phone supports)

promezzo can't adjust music played by other apps, such as Spotify or YouTube Music.

## Install

> **Note:** The latest release, 1.1.0, is in Japanese only. To use promezzo in English now, install the
> [beta version of 1.2.0](https://github.com/524y/promezzo/releases/tag/v1.2.0-beta.1) instead of the version in step 1.

1. Open the [download page](https://github.com/524y/promezzo/releases/latest) in your phone's browser.
2. Under "Assets", download `promezzo-(version).apk`, open it and install it.
   If asked, allow installation from your browser or file manager.
3. Open the app, tap "Allow access" and allow access to your music.

To update, install the new version the same way, without uninstalling the old one.
Uninstalling deletes your settings and the analysis results.

The app is shown in English from version 1.2.0. If your phone is set to Japanese, you can choose English for promezzo
under "App languages" in Android's settings. The release notes are mainly in Japanese.

## Screenshots

| Browse by composer | See how the volume changes |
|---|---|
| <img src="docs/images/composers-en.png" alt="The list of composers with the number of works, and the current track with the OFF, Low and High buttons below" width="300"> | <img src="docs/images/player-en.png" alt="Playing Mars from Holst's The Planets, with graphs of the original loudness and the loudness after quiet passages are raised" width="300"> |

## How to use

### Choose music

- **Composers**: choose a composer, a work and then a recording. Different recordings of the same work are listed together.
  To open the album that contains a recording, tap the album art or album name above its tracks, or tap "⋮" and choose "Open album".
- **Albums**: shows the tracks of each album.
- **Filter**: in the list of albums and the list of a composer's works, tap a button at the top to show only symphonies, concertos and so on.
  Works are sorted by their titles. Works that can't be identified, and music that isn't classical, are under "Other".
- **Search** (magnifying glass): enter a title, work, composer, performer or album. Separate words with spaces to find items that contain all of them.

Tap a track to play from there. To add music to the end of the queue, tap "⋮" and choose "Add to queue".
Titles and performers are shown as they are written in your files.

### Choose how much to adjust

Use the "OFF", "Low" and "High" buttons at the bottom of the screen. You can change this during playback, and also from the
playback panel in the notifications and on the lock screen.

| Setting | What you hear | Where to use it |
|---|---|---|
| OFF | The original sound, without any adjustment | Quiet places |
| Low | Quiet passages are raised a little. Some of the contrast remains | Places with some noise |
| High | Quiet passages are raised a lot. Much less contrast remains | Noisy places, such as trains |

### See the graphs

Tap the title at the bottom of the screen to show or hide the graphs. The upper graph shows the loudness of the whole track before and
after the adjustment. The lower graphs show a 60-second section, and how much the volume is raised.

### Use it in the car (Android Auto)

You can choose music by composer, album or genre on the car's screen. First, set up your phone:

1. Open the Android Auto settings, tap "Version", then tap the version information 10 times. Allow the developer settings when asked.
2. Open the developer settings from the menu at the top right and turn on "Unknown sources".

You can also ask Gemini on the car's screen, for example "Play Symphony No. 5 by Beethoven on promezzo".
Gemini may choose another app, especially if you leave out "on promezzo". Asking the Gemini app on the phone doesn't work.

## Good to know

- **Playback may take a moment to start.** promezzo analyzes a new track before playing it. If you skip ahead in a track, you may wait up to
  about 30 seconds. After that, it starts playing at the original volume.
- **All tracks are analyzed automatically while the phone is charging.** Tracks marked "Analyzed" play without waiting.
- **Tracks that can't be analyzed play at the original volume.** A message appears at the bottom of the screen.
- **Tracks that can't be played are skipped**, for example deleted or damaged files. The title and the reason are shown.
- **Composers and works may be sorted incorrectly**, because they are guessed from titles and album names.
  If you can't find a track, look in "Albums".

## License

[MIT License](LICENSE)

The [developer documentation](docs/design.md) is in Japanese.
