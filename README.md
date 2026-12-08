# Bible Verse Poster Studio

An offline-first Android app for creating Scripture verse posters with built-in backgrounds, custom typography, local drafts, saved posters, and export/share support.

## Build with GitHub Actions

Every push to `main` or `master` starts the Android workflow. You can also run it manually from **GitHub → Actions → Build Bible Verse Poster Studio APK → Run workflow**.

After a successful run:
1. Open the completed workflow run.
2. Scroll to **Artifacts**.
3. Download `bible-verse-poster-studio-debug-apk`.
4. Extract the ZIP and install the APK on your Android phone.

The workflow uses JDK 21, stable Android SDK 36, the Gradle wrapper, and the default Android debug signing key. No private keystore or API key is required for the debug APK.

## Upload from an Android phone with Zip2Git

1. Extract `bible-verse-poster-studio.zip` on your phone.
2. Open Zip2Git and connect/sign in to your GitHub account.
3. Create a **new public or private repository** named `bible-verse-poster-studio` (or select an empty repository).
4. Select the extracted project folder. Select the folder contents, not a ZIP nested inside another folder.
5. Make sure the upload includes the root files: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`, `gradle/`, `app/`, and `.github/`.
6. Set the branch to `main`.
7. Use this commit message: `Initial upload: Bible Verse Poster Studio`.
8. Start the upload/push and wait for Zip2Git to report success.
9. Open the repository on GitHub → **Actions**. Wait for **Build and test Android app** to finish.
10. If it succeeds, open the run and download the APK artifact.

For later updates, upload the updated project folder to the same repository and branch. Use a commit message such as `Update Bible Verse Poster Studio`. Do not create a second repository for every update.

## Notes

- The debug APK is signed with Android's automatically generated debug key. It is suitable for testing and sideloading, not for publishing an update to Google Play.
- The release build signing configuration expects a private upload keystore and credentials supplied securely through CI environment variables. Never commit a keystore, passwords, API keys, or `.env` file.
- The free stock-photo providers are intentionally disabled until valid provider credentials or a backend proxy are configured. Built-in/offline backgrounds remain available.
