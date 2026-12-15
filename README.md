# Jeevan Media
Native Android app: music player, gallery and video player with a dynamic-island switcher. Fully offline.

## What's inside
- **Themes**: System / Light / Dark / AMOLED (pure black with hairline borders), six accent colours, animations on/off (Settings).
- **Gallery** (v1.8): private vault (PIN, optional fingerprint, AES-256 encrypted), duplicate and similar photo finder, batch edit and rename, EXIF details and "show location on map", editor with undo/redo, compare, warmth, vignette, grain, saved looks and full-quality export.
- **Video** (v1.7): subtitle style (size, colour, background, position), A-B repeat, bookmarks, and a Video tools screen: compress/convert (H.264 or H.265), merge, extract audio, remove sound, create GIF. Results are always saved as new files.
- **Music** (v1.6): ReplayGain volume normalising, fade between songs, spectrum visualizer (bars or circle), automatic .lrc lyrics from a chosen folder.
- **Music** (v1.5): folder browsing, smart playlists (Most played, Recently added, Never played, Recently played), queue editor (reorder, remove, save as playlist), equalizer presets with bass boost and virtualizer.
- **Home dashboard** (v1.4): storage breakdown, continue watching, recently added music, recent photos. Open it from the top pill.
- **Multi-select** everywhere: long-press an item or tap the checklist icon, then share, delete, add to playlist, favourite, copy/move.
- **Delete and edit** for songs (edit info, rename), videos (trim, rename) and photos (full editor).
- **Video player**: double-tap right/left to skip forward/back (5, 10, 15 or 30 seconds), swipe for brightness, volume and scrubbing, lock, speed, subtitles, audio tracks, picture-in-picture.
- **Home-screen widget**: long-press the home screen > Widgets > Jeevan Media (or Settings > Add widget).

## Build
Push to GitHub, open Actions > Build APK > Run workflow, then download the JeevanMedia-apk artifact.

## v1.9
- Home is now the opening screen. Back from Music, Video or Gallery returns to Home.
- Tapping a recent song on Home plays it and opens Now Playing.
- Swipe left to right to open Settings (the Settings button is gone).
- The select button is gone: long-press any item to start multi-select.
- The island switcher now sits at the bottom of the screen.

## v1.10
- Fixed: tapping a song or video now always plays it, and long-press always starts multi-select (tap and long-press are handled on the row itself).
- Settings now slides in from the left when you swipe left to right, and slides back out to the left.
- Jeevan Media appears in "Open with" from Files and other apps for videos, songs and photos.
