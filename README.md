# Star Ocean: Anamnesis Offline

**Play Star Ocean: Anamnesis offline on Android, in English.**

**[Download the APK (90 MB)](https://github.com/shurritoro/soa-offline/releases/latest)**

This is a non-commercial fan project built from the last Japanese version of the game (3.8.0), which already ran offline. It adds a full English translation, unlocks the characters and downloads its own updates.

It is unofficial and is not affiliated with Square Enix or tri-Ace. It is still being tested.

## Screenshots

| Home | Story | Characters | Profiles |
| :---: | :---: | :---: | :---: |
| ![Home screen with a character talking in English](release/screenshots/home.jpg) | ![Story scene in English](release/screenshots/story.jpg) | ![Character selection screen](release/screenshots/characters.jpg) | ![Character profile in English](release/screenshots/profile.jpg) |

## What you get

- The whole story in English: Episodes 1, 2 and 3
- Menus, characters, skills and talents in English
- All 280 characters unlocked
- Music, sound effects and voices

**There are no battles.** The final offline version of the game didn't include them. If you still have the game data from version 3.7.0, please [contact me](https://github.com/shurritoro/soa-offline/issues).

## Install

1. Download the APK from the [releases page](https://github.com/shurritoro/soa-offline/releases/latest) and open it. Android will ask you to allow installing from your browser.
2. Open the app with an internet connection. The first time it downloads about **1.7 GB**. Keep about **5 GB** free.
3. After that you can play offline.

It installs as its own app, so you can keep the official Star Ocean: Anamnesis next to it. It has its own save.

If you used v0.1.0, this is a new app: it downloads the data again and starts a new save. After that you can uninstall v0.1.0.

You need a 64-bit ARM phone or an emulator that supports it. So far it has only been tested on MuMu Player (Android 12), so reports from real phones are very welcome.

## Updates

When you open the app online, it checks this repository and downloads only what changed. Text and menu fixes don't need a new APK. Without internet it just starts the game.

Sometimes there is a new APK too. In that case install it over the old one. **Uninstalling deletes your save.**

## Is it safe?

Check it yourself:

- [app/](app/) has the source of the downloader and [engine/](engine/) has the changes that make the game read its data from a folder and load faster. The rest of the app is the original game with translated text and images and small changes to unlock characters and let five silent ones speak on the home screen.
- The downloader only connects to GitHub over HTTPS, checks the SHA-256 of every download, and only writes to the app's own folder. The game itself is the original, with the permissions it always had.
- Each release lists the SHA-256 of its APK, so you can confirm that your copy is the original.

## Reporting problems

[Open an issue](https://github.com/shurritoro/soa-offline/issues) and say where you were, what happened, and which phone or emulator you use. A screenshot helps a lot, especially for text that is cut off or still in Japanese.

## Credits

Star Ocean: Anamnesis and its characters, art, music and story belong to Square Enix and tri-Ace. The Episode 1 text is from the official English version. Episodes 2 and 3 are a fan translation.
