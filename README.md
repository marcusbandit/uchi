<img src="assets/logo.svg" width="72" height="72" alt="">

# Uchi

An Android app that keeps my other Android apps up to date. It finds every app I release on
GitHub, compares it with what is on the phone, and installs what is newer.

*Uchi* (うち) is Japanese for home, and for one's own people. The icon is ウ, which is also a roof.

## How it works

There is no list of apps to maintain. A repository whose releases carry an `.apk` shows up by itself.

- **Finding.** `Catalog.kt` goes through the repositories and groups the release files into apps.
  A repository without apps is only asked again after a push.
- **Reading.** `Peek.kt` reads the package name, version code, hardware needs and signing key out of an
  APK on GitHub through range requests. That takes about 130 KB, whatever the APK weighs.
- **Comparing.** `Entry.kt` compares version codes, never names. It also knows when Android would
  refuse an update, because the phone's copy is newer or signed with another key.
- **Installing.** `Installs.kt` streams the APK into Android's package installer and checks it against
  GitHub's SHA-256. Android asks before the first update of an app by Uchi and not after that.

Apps signed with the same key as a released one are listed too, even without a release.

Public repositories need no account. Private ones need a fine-grained token with read access to
contents, which the introduction walks through. It is kept encrypted with a key from the Android keystore.

## Releasing an app so Uchi finds it

Attach an `.apk` to a GitHub release, raise `versionCode`, and sign it with the key the last one had.
Mark it as a pre-release to offer it as an early build. Separate files per processor are fine when
the name says which one it is for, such as `arm64-v8a`.

## Working on it

```sh
scripts/create-avd.sh      # once: a Pixel 10 Pro Fold emulator
scripts/emulator.sh        # boot it, headless
scripts/run.sh             # build, install, launch; quick.sh does it with a warm daemon
scripts/fold.sh fold       # fold, unfold, or state
scripts/shot.sh name       # screenshot into captures/name.png
scripts/build.sh :app:testDebugUnitTest
scripts/release.sh         # publish the version in app/build.gradle.kts
```

`PeekTest` compares the APK reader with `aapt2` and `apksigner` on every APK in the folder
`UCHI_APKS` names, and is skipped without one.

The typeface is Google Sans Flex, under the [Open Font License](licenses/GoogleSansFlex-OFL.txt).
