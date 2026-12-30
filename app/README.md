# App

The first screen of the app. It checks this repository for new game data, downloads only what changed, and starts the game.

- `src/soaoffline/DataUpdater.java`: download (resumable), SHA-256 check, unpack. Plain Java.
- `src/soaoffline/StartActivity.java`: the screen.
- `test/UpdaterTest.java`: tests the updater on a PC against a server that cuts connections. Needs `org.json`.

What it does on your phone: it only reads `data/latest.json` and the files listed there, over HTTPS, and it only writes to the app's own folder (`Android/data/<package>/files`). It sends nothing.

`../engine/folder_pack.py` is the small change to the game's engine that makes it read its data from that folder.
