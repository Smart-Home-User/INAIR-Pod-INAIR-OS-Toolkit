# Releasing

Signing keys and passwords never go into the repository, an issue or a chat.

1. Create a dedicated release keystore (Android Studio: Build → Generate Signed Bundle / APK).
   Keep it outside the source folder, with an offline backup.
2. Copy `keystore.properties.example` to `keystore.properties` and fill in the store file path,
   alias and passwords yourself. The file is ignored by Git. The build reads it and never logs
   its values.
3. Run `./gradlew :app:verifyReleaseSigning`, then `./gradlew :app:assembleRelease`. Without a
   complete signing configuration the release build stops instead of packaging an unsigned
   APK. Release builds turn Toolkit's diagnostic logging off.
4. Check the signature with the Android SDK's `apksigner verify --print-certs`, and look at the
   APK's contents before you publish it.
5. Regenerate the [full user guide](USER_GUIDE.md) from the source and manual for this
   release. Review the instructions, then rebuild the documentation ZIP if sharing one.
6. Immediately before publishing, run this check from the source repository root with
   Python 3 and Android SDK Build Tools. Use the exact signed APK you will upload.

   ```sh
   python tools/check_release_guide.py app/build/outputs/apk/release/app-release.apk
   ```

   If sharing a documentation ZIP, append `--docs-zip path/to/docs.zip`. Use
   `--aapt2 PATH` if the SDK's `aapt2` executable is outside your PATH.
   **Stop on any failure.** The guide's version and build must match the APK manifest,
   and the ZIP must contain the same guide. Regenerate stale files and rerun the check.
   Record the passing APK SHA-256. Repeat if any of the files change.
7. Copy the checker's `<!-- toolkit-build: N -->` line into the GitHub release notes.
   Toolkit uses this number to detect updates when the version name stays the same.
   Use a normal release so it appears in GitHub's latest release.

## Changing the signing key

An APK signed with a different key can't update an installed Toolkit; Android asks to
uninstall the old one first, which deletes its data. Before switching keys, save a settings
backup (Settings → Backup & restore). Paired Bluetooth devices, Android widgets and the
Shizuku auth key aren't in backups and have to be set up again.

Reference: [Sign your app](https://developer.android.com/studio/publish/app-signing).
