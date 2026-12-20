# Freebuff for Android (APK)

A normal Android app. Tap the icon, get the real Freebuff CLI: the exact linux-arm64 build the PC
version uses, with git, bash, ripgrep and project folders. No Termux. (Linux runs privately inside the app.)

## Get the APK (no computer tools needed, builds in the cloud, free)
1. Create a free GitHub account, make a new **public** repo.
2. Upload everything in this folder to it (keep the `.github` folder).
3. Repo > Actions > "Build Freebuff APK" > Run workflow. Takes ~15-25 min.
4. When it finishes, open the repo's **Releases** page on your phone and download `freebuff-android.apk`. Install it (allow "install unknown apps").
   Android may warn it was built for an older Android version - that is expected (needed so the app is allowed to run Linux programs).
5. First launch unpacks Linux (a few minutes, once). Then Freebuff starts. Projects live in `~/projects` inside the app, and `/sdcard` is reachable.

If the Actions run fails, send me the red step's log.

Notes: builds Freebuff from CodebuffAI/freebuff main (Apache-2.0). Keep the app open while it works; Android may stop it in the background.
