<div align="center">

# OldGramX

An Android Telegram client forked from [moeGramX](https://github.com/moeCrafters/moeGramX), based on [Telegram X](https://github.com/TGX-Android/Telegram-X) and [TDLib](https://core.telegram.org/tdlib).

[![Issues](https://img.shields.io/github/issues/lambda1224/OldGramX?style=flat-square&color=red)](https://github.com/lambda1224/OldGramX/issues)
[![Forks](https://img.shields.io/github/forks/lambda1224/OldGramX?style=flat-square&color=blue)](https://github.com/lambda1224/OldGramX/network/members)
[![Stars](https://img.shields.io/github/stars/lambda1224/OldGramX?style=flat-square&color=yellow)](https://github.com/lambda1224/OldGramX/stargazers)
[![License: GPLv3](https://img.shields.io/badge/License-GPL%20v3-red?style=flat-square)](LICENSE)

</div>

## Features

- Built-in **TG WS Proxy** (MTProto-to-WebSocket bridge modeled after [Flowseal/tg-ws-proxy](https://github.com/Flowseal/tg-ws-proxy)) with direct Telegram WSS, domain fronting, Cloudflare Worker/Proxy fallback, and live traffic stats
- Native rendering for Telegram **Rich / Markdown messages** (`MessageRichMessage`: headings, checklists, tables, code blocks, quotes, math, links, spoilers, and full message loading)
- Profile channels, linked music, and private contact notes
- Message details with full media metadata
- Passkey sign-in and management (Android 14+ with a compatible password manager)
- Customizable drag-to-reorder side menu (drawer)
- Download manager with header indicator
- Optional background connection for devices where push notifications are unavailable or unreliable
- Sticker size, shape, and timestamp customization
- Proxy previews with latency and automatic bypass while a system VPN is active
- Bot token sign-in
- Media thumbnails in the chat list
- Configurable channel bottom bar and message composer buttons
- Photo resolution settings and editing pasted photos before sending
- Extended swipe shortcuts for editing and quick forwarding
- Remembered send options and silent sending by default
- Additional quality-of-life improvements and fixes on top of Telegram X

---

## Build Instructions

### Prerequisites

- Git with Git LFS. Clone with Git so Gradle can read repository metadata.
- JDK 25, either standalone or configured as the Gradle JDK in [Android Studio](https://developer.android.com/studio/).
- At least 8 GB of RAM. Allow roughly 8 GB for a shallow checkout and additional space for build outputs.
- [rustup](https://rustup.rs) to install the pinned Rust toolchain for `tlottie`.

#### Arch Linux

- Run `sudo pacman -S git git-lfs jdk25-openjdk rustup gcc` (or install JDK 25 via your preferred toolchain manager), then run `git lfs install`.

#### Ubuntu / Debian

- Run `sudo apt install git git-lfs openjdk-25-jdk rustup gcc`, then `git lfs install`. If your distribution does not package JDK 25 or `rustup`, install them separately.
- Select JDK 25 for Gradle if you have multiple JDKs installed. GCC is used by Rust build scripts and the Opus weights generator.

#### macOS

- Install [Homebrew](https://brew.sh), then run `brew install git git-lfs openjdk@25` and `git lfs install`.

#### Windows

- Use the [MSYS2](https://www.msys2.org/#installation) UCRT64 shell. Update it with `pacman -Syu`, then run `pacman -S --needed git mingw-w64-ucrt-x86_64-git-lfs mingw-w64-ucrt-x86_64-gcc perl make diffutils`.
- Run `git lfs install` and `git config --global core.longpaths true` before cloning.
- Install JDK 25 and `rustup`. Set `msys2.dir` to the MSYS2 installation path in `local.properties` (using forward slashes).

### Building

1. Clone the repository and enter its working directory:

   ```sh
   git clone --recursive --depth=1 --shallow-submodules https://github.com/lambda1224/OldGramX.git OldGramX
   cd OldGramX
   ```

   If you already cloned without submodules, run:

   ```sh
   git submodule init && git submodule update --init --recursive --depth=1
   ```

2. Run `scripts/setup-rust.sh` from the repository root. It installs the Rust version pinned in [`version.properties`](version.properties) and its Android targets, then prints the `rust.dir` entry for `local.properties`. Run it again whenever `version.rust` changes.
3. Install the Android SDK and NDK via Android Studio or run `scripts/setup-sdk.sh` (in MSYS2 on
   Windows). For a debug build, copy [`local.properties.sample`](local.properties.sample) to
   `local.properties` if it is missing. Set `sdk.dir` to an SDK path without whitespace and
   `rust.dir` to the path printed in step 2. Leave `keystore.file` empty to use the debug key.
   <!-- @MadeByLLM("gpt-5", id = "debug-setup-instructions") -->
4. Open the project in Android Studio or build a debug APK directly:

   ```sh
   ./gradlew :app:assembleLatestDebug
   ```

### Release Configuration

<!-- region @MadeByLLM("gpt-5", id = "debug-setup-instructions") -->
For interactive setup, `scripts/setup.sh` installs the SDK and NDK and asks for Telegram API
credentials and a signing properties file when `local.properties` is missing. A configured
keystore signs both debug and release builds. To use the debug key while keeping the path, set
`app.disable_signing=true` in `local.properties` and remove it before building a release.
<!-- endregion -->

1. [Obtain Telegram API credentials](https://core.telegram.org/api/obtaining_api_id) and set `telegram.api_id` and `telegram.api_hash` in `local.properties`. Set `app.id` to your package name (for example, `org.oldgramx.ogx`) and `app.name=OldGramX`.
2. Create a signing properties file outside the repository and point `keystore.file` in `local.properties` to its absolute path:

   ```properties
   keystore.file=/absolute/path/to/your.keystore
   keystore.password=YOUR_KEYSTORE_PASSWORD
   key.alias=YOUR_KEY_ALIAS
   key.password=YOUR_KEY_PASSWORD
   ```

3. For Firebase push notifications, [register your Android app with Firebase](https://firebase.google.com/docs/android/setup) and set `google_services.file` in `local.properties` to your downloaded `google-services.json` matching your `app.id`.
4. Build a release APK with `./gradlew :app:assembleLatestRelease` (or choose the SDK flavor matching your target Android version).

### SDK Flavors and ABIs

Tagged releases use `lollipop` for Android 5.0 and newer. Pick one APK by device architecture:
`arm64-v8a` for most phones, `armeabi-v7a` for 32-bit ARM, `x64` for x86_64, or `x86` for 32-bit Intel.
The combined Actions artifact includes `Telegram.txt` with one caption per APK for manual posting.
To check the release layout without publishing, run **Build OldGramX APK** on `main` with Dev off,
`flavors=lollipop`, `abi=all`, and `build_type=release`. Dev builds always use `latest`.

The Gradle flavor selects the supported Android API range (`latest` is the development default):

| Flavor | Android API levels |
| --- | --- |
| `legacy` | 16–20 |
| `lollipop` | 21 and newer |
| `marshmallow` | 23 |
| `nop` | 24–28 |
| `qrs` | 29–32 |
| `latest` | 33 and newer |

Use `-Pabi` to limit the build to specific architectures (`arm64`, `arm32`, `x64`, `x86`, comma-separated). By default, Gradle builds all ABIs supported by the configured NDK.

### Build and Maintenance Commands

<details>
<summary>Gradle command reference</summary>

Check submodule and Git LFS setup:

```sh
./gradlew :app:validateGitSetup
```

Build and install an ARM64 debug APK on a connected Android 13+ device:

```sh
./gradlew :app:installLatestDebug -Pabi=arm64
```

Build for Android 4.x with the legacy NDK:

```sh
./gradlew :app:assembleLegacyDebug -PuseLegacyNdk=true -Pabi=arm32
```

Build `libvpx`, `FFmpeg`, and `tlottie` for the selected NDK and ABIs (pass `-PuseLegacyNdk=true` for `legacy`):

```sh
./gradlew :app:buildLibvpx
./gradlew :app:buildFfmpeg
./gradlew :app:buildTlottie
```

ARM64 `tlottie` builds use [drawing profiles](app/jni/tlottie), with a separate profile for flavors with branch protection. Updating `tlottie` or Rust can make the current profile incompatible and emit a build warning.

</details>

---

## Contributing

Contributions, bug reports, and feature suggestions are welcome:

- [Report a bug or request a feature](https://github.com/lambda1224/OldGramX/issues/new/choose)
- Before opening a pull request, read the [contributor guide](docs/GUIDE.md), [code style](docs/CODE_STYLE.md), and [pull request template](docs/PULL_REQUEST_TEMPLATE.md).
- Most base strings follow [Telegram X translations](https://translations.telegram.org/en/android_x/); OldGramX-specific strings live in `app/src/main/res/values*/ogx_strings.xml`.

---

## Credits & Third-Party Dependencies

- [Telegram X](https://github.com/TGX-Android/Telegram-X) — upstream Android client
- [moeGramX](https://github.com/moeCrafters/moeGramX) — upstream fork on which OldGramX is based
- [TDLib](https://core.telegram.org/tdlib) — Telegram Database Library
- [Flowseal/tg-ws-proxy](https://github.com/Flowseal/tg-ws-proxy) — protocol reference for the built-in TG WS Proxy transport
- See the [third-party dependency list](docs/THIRDPARTY.md) and component revisions in [`thirdparty/`](thirdparty).

---

## License

`OldGramX` is licensed under the [GNU General Public License v3.0](LICENSE).

Licenses of individual components and third-party dependencies may differ; check the `LICENSE` file in the corresponding directory.

[![License: GPLv3](https://img.shields.io/badge/License-GPL%20v3-red.svg?style=for-the-badge&color=E87777)](LICENSE)
