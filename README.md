# Jeevan Ai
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
- **Home-screen widget**: long-press the home screen > Widgets > Jeevan Ai (or Settings > Add widget).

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
- Jeevan Ai appears in "Open with" from Files and other apps for videos, songs and photos.

## v1.11
- New app name **Jeevan Ai** and new launcher icon.
- Playlists, albums, artists and folders now open when tapped (row taps fixed).
- Edit song: cover picture, title, singer and album (saved inside the app, original files untouched).
- Lyrics: found online (LRCLIB) from the song details, saved for offline use; tap the lyrics to read all.
- Now Playing: favorite and trim (saves the cut as a new song). Queue wraps round when Repeat all is on.
- Home: Continue listening restores your last song list at the same spot.
- Premium delete confirmation across all media.
- Gallery grouped by This week / This month / Last month / month by month.
- Swipe left or right to move between tabs (All, Folders, Favorites, Trash). Tap the big title (Gallery, Music, Videos) for Settings.

## v1.12
- Video: rotate, flip, slow and fast motion, colour adjustment (Effects). Frame-by-frame stepping, save a frame, extract frames, frames to PDF, collage, custom thumbnail (Frames and stills).
- Home: On this day and Memories (from the dates your photos and videos were added).
- Music: reverb added to the equalizer (bass boost, surround and custom EQ were already there). Vocal and music remover (offline, centre-channel method, no AI model).
- Wi-Fi share: send and receive files with any nearby device through a browser, no internet needed (QR code included).

## v1.13
- **Themes**: Glass, Wooden, Retro, Neon, Sunset and Ocean added next to System / Light / Dark / AMOLED. Settings now shows a preview tile for each theme.
- **Shuffle**: the playing song is always first in the shuffled order, so Up next shows exactly what will play. Shuffle and repeat are remembered between launches.
- **Edit song** now writes title, artist, album and cover into the audio file itself (MP3, M4A, FLAC, OGG, WAV…), so other apps show the change. Android asks for permission once per edit.
- **Photo grid**: pinch to change the grid. Spread to zoom in (down to 1 column), pinch to zoom out (up to 5 columns). Your place in the list is kept.
- **Tabs**: swiping between All / Folders / Favorites / Trash now follows your finger, with a rubber-band at the ends and fling support. Tapping a chip uses the same slide.
- **Formats**: any file ExoPlayer can't play is handed to the VLC engine automatically (AVI, WMV/ASF, Real, MXF, DVD/VCD/Blu-ray ISO, MPEG-PS/TS/PVA, DTS, AC3, WMA, MIDI, 4K/8K, 10-bit, HDR, 360°…). "Open with" now lists Jeevan Ai for all these extensions.

## v1.14
- **Photo multi-select**: Delete is always visible in the selection bar. Other actions are behind a "More" button.
- **Now playing**: tap the cover to go to the song's album, singer(s) or folder.
- **Lyrics**: Lyrics > "Search by song name…" searches online by any name you type and lets you pick the match.
- **Subtitles**: Subtitles > "Search subtitles online…" searches by movie name and language, then loads the one you pick.
- **Accent colour**: the last swatch in Settings takes any hex code (e.g. #FF5722).
- **Singers**: "Singer 1, Singer 2" is split, so the song shows under both. Switch off in Settings > Music playback.

## v1.15
- **New themes**: Forest, Sea, Manuscript (aged parchment with ruled lines), Royal (purple velvet with gold lattice), Midnight (starry sky) and Sakura. 16 themes in total.
- **Sort** button on Music, Videos and Photos (name, artist, date, length, size). Your choice is remembered per screen.
- **Shuffle play** button on the Music screen: plays what is on screen (or all songs) in random order.
- **Playback speed** for music (0.5x to 2x, pitch unchanged) in the Now playing "More" menu.

## v1.16
- **Scroll handle** (photos, songs, videos): a new handle that only appears while you scroll and only reacts when you touch the handle itself, so photos near the right edge never get missed. Drag it and a bubble shows the date (photos) or letter (songs).
- **Trash**: tap an item to view it, play it or open it. Hold to select, then restore or delete forever. Rows have a menu button too.
- **Sleep timer**: "End of this song".
- **Photo viewer**: "Set as wallpaper or contact photo" and "Open with another app".
- **Backup and restore** (Settings): saves settings, playlists, favorites, play counts and lyrics to one file.

## v1.17
- **Play next** and **Add to queue** in the song menu (Play next also works while shuffling).
- **Song details**: format, bitrate, size, folder, date added.
- **Set as ringtone, notification or alarm** (Android asks once to allow changing system settings).
- **Skip silence** (Settings > Music playback).
- **Hide screenshots** from the main Photos list (Settings > Photos).

## v1.18
- **App lock** (Settings > Privacy): asks for your vault PIN (or fingerprint) when you open the app, and again after the time you choose. Also hides the app in Recent apps.
- **Search everything**: a search bar on Home looks through songs, videos and photos by name, singer, album or folder. Tap a result to play or open it.

## v1.19
- **Delete without asking each time**: the first time you delete, Jeevan Ai asks once for "All files access". After that, moving to trash, restoring, deleting forever, renaming and editing song info happen with no Android pop-up. Switch it on or off in Settings > Deleting and editing.
- **Free up space** (Home): lists the 150 biggest videos, photos and songs. Tap to choose, then delete.
- **Duplicate songs** (Home): finds songs with the same title, singer and length so you can remove extra copies. Nothing is chosen for you.
