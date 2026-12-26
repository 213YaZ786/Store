<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="">

# Store

Installs our apps and keeps them up to date. No account, no tracking, no ads.

## What it does

- **Lists our apps**: the ones on your phone and the ones you can install.
- **Updates them**, all at once or one by one. An app that Store installed updates without a question from Android.
- **Says what is new** in each version, on the app's page.
- **Checks every file** before installing it: signed by us, with the size and the fingerprint its release announces.
- **Updates in the background** if you turn it on, and only while the app is not in use.
- **Brings back an app** that Android archived.

## What it does not do

- It installs no other apps than ours.
- It has no account, no tracking and no ads. Its only connection is to GitHub, to read the list of our apps and download their files.

## Install

Download `Store-<version>.apk` from [Releases](https://github.com/213YaZ786/Store/releases) and open it. Android 12 or newer is required. Android asks once to allow installs from your browser or your file manager.

## Check the file

Each release gives the file's SHA-256 and the SHA-256 of the certificate that signed it.

- The file: `sha256sum Store-<version>.apk` must give the release's line.
- The certificate: `apksigner verify --print-certs Store-<version>.apk` must give `f006b86dadc9be1c68deab3f53500dc04f7cb03a69d5bbd79daa0cad8160431b`.
- Where it was built: `gh attestation verify Store-<version>.apk -R 213YaZ786/Store`.

## Permissions

- Internet: GitHub only.
- Network state: whether the connection is metered or roaming, before a download.
- Install, update and delete apps: what Store is for.
- Notifications: a confirmation Android needs, a failure, a finished update.
- Advanced Protection: whether it is on, to say why Android blocks installs.

## Thanks

GPL-3.0. Store stands on [App Manager](https://github.com/MuntashirAkon/AppManager) (GPL-3.0) for its installer, on the [GrapheneOS App Store](https://github.com/GrapheneOS/AppStore) (MIT) for the install flow, the checks and the queue, on [Accrescent](https://github.com/accrescent/accrescent) (Apache-2.0) and [F-Droid](https://gitlab.com/fdroid/fdroidclient) (GPL-3.0) for background updates and archived apps, on [komi-store](https://github.com/komi-store/komi-store) (Apache-2.0) for reading releases, on [ReFra](https://github.com/IacobIonut01/ReFra) (Apache-2.0) for reading Advanced Protection, on [MaterialKolor](https://github.com/jordond/MaterialKolor) (MIT) for the red of Update, and on [kotlin-retry](https://github.com/michaelbull/kotlin-retry) (ISC). Icons: Material Symbols (Apache-2.0).
