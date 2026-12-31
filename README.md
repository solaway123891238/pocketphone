# Pocket Phone

A working smartphone inside Minecraft. FaceTime your friends, send messages, take photos and play games on a phone you hold in your hand. Fabric mod for Minecraft 26.2.

## Features

- **FaceTime and voice calls**, one to one or in groups, with a soundboard
- **Messages** with group chats, photos and notifications
- **Google search**, with Wikipedia summaries on the phone
- **Camera and Photos**, with filters and wallpapers
- **Spotify controls and YouTube**
- **Snake, Flappy and Tetris**
- **Chess** against your contacts, with premoves and arrows
- **Blocky style**: pixel font, square phone and square skin heads (Settings > Blocky style)
- A phone size slider, case colours, backgrounds, ringtones, profile photo, Do not disturb and blocking

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 26.2 (Java 25 or newer).
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) in your `mods` folder.
3. Download the jar from the latest release and put it in `mods` too.

[Mod Menu](https://modrinth.com/mod/modmenu) is optional and adds a settings button.

## Controls

| Key | Action |
| --- | --- |
| `P` | Take out the phone |
| `Left Alt` | Unlock the cursor and use the phone in your offhand |
| `Y` | Answer a call |
| `N` | Decline a call |
| Right click | Go back |
| `Escape` in the browser | Close the cursor, keep the page playing |

You can change the keys in Minecraft's controls screen.

## Calling across servers

Calls work on any server that also has the mod. To reach friends elsewhere, run the relay and enter its address in the phone's settings:

```
java relay/RelayServer.java 24680
```

To limit who can connect, list player names in `allowed.txt`, one per line, in the folder you run it from.

## YouTube

The YouTube app needs `yt-dlp`. On Windows: `winget install yt-dlp`, then restart Minecraft.

## Browser and media

The phone has a real browser for YouTube and Google. It runs the Edge or Chrome already on your computer, hidden, with its own separate profile. MP4 backgrounds and MP3 ringtones need ffmpeg, which `winget install yt-dlp` also installs.

## Build

```
./gradlew build
```

The jar appears in `build/libs/`.

## License

[CC0 1.0](LICENSE)
