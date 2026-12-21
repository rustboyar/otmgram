# Otmgram setup and handoff

This guide takes a new developer from an x86-64 Linux machine to a working Otmgram
Android client. Otmgram connects directly to Telegram through TDLib and shows one
Telegram chat folder. There is no Otmgram backend, database server, Firebase project
or Google push configuration to deploy.

| Goal | Steps |
| --- | --- |
| Use the published app on a phone | [Install the release](#install-the-release), then [sign in](#sign-in-and-verify-the-app) |
| Build and test without using an account | [Prepare Linux](#prepare-linux) through [build the APK](#build-the-apk), then [run checks](#run-checks) |
| Develop and use the app | Follow the build steps, [choose a device](#choose-a-device), install and sign in |
| Produce a signed APK | Complete the build and tests, then [sign a release](#sign-a-release) |

Use Bash for the commands. Run each block in order for your chosen path. Stop at
the first error. Commands after cloning assume the directory containing `gradlew`,
`settings.gradle.kts`, `app/`, `tdlib/`, `film/` and `scripts/`.

## Install the release

You need a 64-bit ARM phone running Android 10 (API 29) or newer, an existing
Telegram account and access to its login code.

1. Open [Otmgram releases](https://github.com/rustboyar/otmgram/releases) on the
   phone and download the versioned `otmgram-X.Y.Z.apk`. For automatic updates,
   add `https://github.com/rustboyar/otmgram` in [Obtainium](https://obtainium.imranr.net/).
2. For a manual install, compare the APK SHA-256 with that release's checksum.
   Check the signing certificate with [AppVerifier](https://github.com/soupslurpr/AppVerifier)
   or the Android build tools described below. The official certificate SHA-256 is
   `25:A0:1A:D6:BB:F2:C8:80:19:55:A9:07:48:76:5D:D8:EF:C6:FF:8D:52:0E:98:AF:7F:FB:92:B2:16:E0:C5:3D`.
   The APK checksum changes per build. The certificate identifies the signing key.
3. Open the APK, allow installation from the chosen source if prompted and install.
   You can revoke that source's install permission afterwards. Continue at
   [Sign in and verify the app](#sign-in-and-verify-the-app).

**Existing installation:** Debug, official and privately signed builds use the same
package ID, `dev.otmgram`. Switching signing keys prevents an in-place update.
Use a separate emulator or spare device for development. Uninstalling or clearing
app data removes the local session and can make encrypted backups unusable.

## Prepare Linux

The reference machine used CachyOS (Arch Linux), x86-64, a JDK 21 and about 32 GB
of RAM. Both native scripts select the NDK's `linux-x86_64` toolchain. Use a Linux
host with a case-sensitive filesystem and paths without spaces. Android Studio is optional.

Allow roughly **35 GB of free space** for a first build with an emulator. This is a
planning estimate. The reference SDK used 9.2 GB, the AVD 6.8 GB, Gradle caches
3 GB, TDLib work directory 3.8 GB and app build outputs 2.2 GB. Compilation
also needs temporary space. Start with two build jobs on a smaller machine.

The first setup downloads from GitHub, Google's Android and Maven servers, Gradle
distribution and plugin servers, Maven Central, Rust distribution servers and
Cargo registries. Gradle also needs local sockets even in offline mode.

### Host packages

Choose one package manager. Use administrator privileges only for system packages.

**CachyOS or Arch** on an up-to-date system

```bash
sudo pacman -S --needed base-devel git curl ca-certificates unzip zip tar gzip \
  cmake ninja gperf perl jdk21-openjdk
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
```

**Ubuntu 24.04 x86-64** with equivalent packages

```bash
sudo apt-get update
sudo apt-get install build-essential git curl ca-certificates unzip zip tar gzip \
  cmake ninja-build gperf perl openjdk-21-jdk
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
```

Set the paths in the current terminal. Persist the matching `JAVA_HOME` and the
following exports in `~/.bashrc` if you want to open a second terminal later.
If Android Studio already installed an SDK, substitute that directory everywhere.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$JAVA_HOME/bin:$HOME/.cargo/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
uname -m
java -version
javac -version
cmake --version
ninja --version
gperf --version
df -h "$HOME"
```

Expect `x86_64` and matching Java and javac versions. Java source and bytecode
target 17. The reference host used OpenJDK 21.0.13.1, CMake 4.5.2, Ninja 1.13.2
and gperf 3.3. The host tools can use other compatible patch versions.

## Get the source

Clone the repository into a fresh directory. The default branch, `main`,
includes changes that may still be awaiting release.

```bash
git clone https://github.com/rustboyar/otmgram.git
cd otmgram
git status --short --branch
git rev-parse HEAD
```

To reproduce a published build, choose its tag on the
[releases page](https://github.com/rustboyar/otmgram/releases) and switch to
that tag in a clean checkout. This example selects the highest numbered stable
tag in the clone. Record the commit and the version when reporting a problem.

```bash
tag=$(git tag --list --sort=-v:refname | grep -E '^v[0-9]+[.][0-9]+[.][0-9]+$' | head -n 1)
git switch --detach "$tag"
git rev-parse HEAD
grep '^otmgram.version=' gradle.properties
```

If a teammate gave you unpublished changes in a Git bundle, verify the bundle
against the clone before using it. For a bundle containing `HEAD`, put the file
one directory above the clone and run the following from the repository root.

```bash
git bundle verify ../otmgram.bundle &&
  git fetch ../otmgram.bundle HEAD &&
  git switch --detach FETCH_HEAD
git rev-parse HEAD
```

To start work from the chosen revision, run `git switch -c my-work`.

## Install the Android toolchain

### Command-line tools

If `$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager` and the SDK package manager
already exist, skip the extraction. Otherwise download the Linux **Command line
tools only** ZIP from [Android Developers](https://developer.android.com/studio#command-tools).
Check the archive against the published checksum. For the block below, save it as
`~/Downloads/android-command-tools.zip`.

```bash
(
  set -eu
  archive="$HOME/Downloads/android-command-tools.zip"
  dest="$ANDROID_HOME/cmdline-tools/latest"
  test -f "$archive"
  test ! -e "$dest" || { echo "SDK tools already exist at $dest"; exit 1; }
  staging=$(mktemp -d)
  unzip -q "$archive" -d "$staging"
  test -x "$staging/cmdline-tools/bin/avdmanager"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  mv "$staging/cmdline-tools" "$dest"
)
```

The expected layout is `cmdline-tools/latest/bin` alongside `cmdline-tools/latest/lib`.
An extra nested `cmdline-tools` directory breaks the emulator script. See the
[installation layout](https://developer.android.com/tools/sdkmanager).

### SDK packages

Use the [Android CLI](https://developer.android.com/tools/agents/android-cli/commands/sdk)
from the command-line tools. Review the license prompts. Its first invocation
may download the CLI runtime. The two build-tools versions below match the
reference installation. Gradle selects its own default.

```bash
android --sdk="$ANDROID_HOME" sdk install \
  platform-tools platforms/android-37.0 \
  build-tools/36.0.0 build-tools/37.0.0 ndk/29.0.14206865
android --sdk="$ANDROID_HOME" sdk list
```

If using older tools with only `sdkmanager`, the equivalent is below. Recent
versions of `sdkmanager` delegate to `android sdk`.

```bash
sdkmanager --sdk_root="$ANDROID_HOME" --licenses
sdkmanager --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-37.0" \
  "build-tools;36.0.0" "build-tools;37.0.0" "ndk;29.0.14206865"
```

Check the actual files. The SDK package uses `37.0` even though the Gradle setting
is the integer `37`. The app targets API 37 and the native code targets API 29.

```bash
(
  set -eu
  test -f "$ANDROID_HOME/platforms/android-37.0/android.jar"
  ndkbin="$ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin"
  test -x "$ndkbin/aarch64-linux-android29-clang"
  test -x "$ndkbin/x86_64-linux-android29-clang"
  test -x "$ANDROID_HOME/build-tools/37.0.0/apksigner"
  test -x "$ANDROID_HOME/build-tools/37.0.0/aapt2"
  adb version
  echo "Android tools found"
)
```

## Install Rust

If `rustup` is missing, use the [Rust installer](https://rust-lang.org/tools/install/).
Choose a user installation. Skip this block if rustup is already available.

```bash
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
source "$HOME/.cargo/env"
```

The reference compiler was Rust 1.99.1. Use a shell-local selection to avoid
changing other projects' toolchains. Repeat the export in new build terminals.
The repository locks dependencies with `film/Cargo.lock` and does not pin rustc.

```bash
rustup toolchain install 1.99.1 --profile minimal
export RUSTUP_TOOLCHAIN=1.99.1
rustup target add aarch64-linux-android x86_64-linux-android
rustup target list --installed
rustc --version
cargo --version
```

## Configure Telegram

For a working login, use your own application credentials. In the official
Telegram app, register or sign in to an existing account. Open
[my.telegram.org](https://my.telegram.org/), sign in, select **API development
tools** and register the application if needed. Record the numeric `api_id` and
the `api_hash`. See [Telegram's instructions](https://core.telegram.org/api/obtaining_api_id).
A BotFather token cannot be used here.

Create `local.properties` beside `gradlew`. This block preserves any existing file.
It writes the expanded SDK path and prompts privately for the credentials. If you
only need compilation and JVM tests, leave **both** prompts blank.

```bash
(
  set -euC
  umask 077
  test ! -e local.properties || { echo "Edit the existing local.properties instead"; exit 1; }
  read -r -p "Telegram api_id (blank for compile only): " api_id
  read -rs -p "Telegram api_hash (hidden): " api_hash
  printf '\n'
  if [[ -n "$api_id$api_hash" ]]; then
    [[ "$api_id" =~ ^[1-9][0-9]*$ && "$api_hash" =~ ^[0-9a-fA-F]{32}$ ]] ||
      { echo "Check the API ID and hash"; exit 1; }
  fi
  {
    printf 'sdk.dir=%s\n' "$ANDROID_HOME"
    if [[ -n "$api_id" ]]; then
      printf 'telegram.apiId=%s\ntelegram.apiHash=%s\n' "$api_id" "$api_hash"
    fi
  } > local.properties
)
git check-ignore -v local.properties
```

If editing by hand, use this format. Replace the sample values. Java properties
do not expand `~` or `$HOME`. Omit quotes and keep each property on one line.

```properties
sdk.dir=/home/you/Android/Sdk
telegram.apiId=12345
telegram.apiHash=0123456789abcdef0123456789abcdef
```

Keep `sdk.dir` and `ANDROID_HOME` identical. The shell scripts read the latter.
Protect the file with `chmod 600 local.properties`. Git should report the ignore
rule. Do not send this file to another developer. Gradle embeds the credentials
in the APK's `BuildConfig`, so treat debug binaries and build outputs accordingly.

Debug builds default to **production Telegram**. Use a dedicated test account.
Omitting the credentials gives a debug ID of `0` and an empty hash. Rebuild and
reinstall after adding them. The optional `telegram.testDc=true` only affects
debug builds. The project reports login failures with older test numbers.
Release always uses production.

## Build the native libraries

Start with both architectures. The Gradle pre-build check requires ARM64 TDLib
even if the only device is an x86-64 emulator. A successful Gradle build alone
does not guarantee that the emulator or film libraries are present.

```bash
unset ABIS
JOBS=2 ./scripts/build-tdlib.sh
./scripts/build-film.sh
```

The first command is the slow step. It clones TDLib, generates Java bindings,
verifies the OpenSSL archive SHA-256, builds static OpenSSL, then cross-compiles
the TDLib JNI library for each ABI. The default is eight jobs. If memory runs
out, retry with `JOBS=1`. Reuse the work tree for incremental builds.

| Component | Source selected by this checkout | How it gets into the app |
| --- | --- | --- |
| TDLib 1.8.69 | `ea3f69ce11aef458bfbb09869b809ede4447486f` | `scripts/build-tdlib.sh` generates Java and `libtdjni.so` |
| OpenSSL 3.5.9 | Release tarball and digest in `scripts/build-tdlib.sh` | Linked into TDLib |
| tungsten / cinestill | `29314820936253014b394aec91991a570e72f7b8` in `film/Cargo.toml` | Cargo builds `libotmgram_film.so` with the NDK linker |
| NTgCalls | `io.github.pytgcalls:ntgcalls:4.0.0-rc02` | Gradle resolves the Android library from Maven |

Confirm all six generated files before opening the project in an IDE.

```bash
(
  set -eu
  for file in tdlib/src/main/java/org/drinkless/tdlib/{Client,TdApi}.java \
    tdlib/src/main/jniLibs/{arm64-v8a,x86_64}/libtdjni.so \
    app/src/main/jniLibs/{arm64-v8a,x86_64}/libotmgram_film.so
  do
    test -s "$file" || { echo "Missing $file"; exit 1; }
    echo "OK $file"
  done
)
```

These files are ignored by Git. Run both scripts on any fresh checkout. For an
ARM64-only phone build you may prefix **both** scripts with `ABIS=arm64-v8a`.
Skip x86-64 checks in that case and rebuild both ABIs before using an emulator.
`ABIS` selects native compilation targets. It does not change Gradle packaging
filters or remove stale binaries.

## Build the APK

Use the committed wrapper. The version catalog pins Android Gradle Plugin
9.4.1, Kotlin 2.4.21 and Compose BOM 2026.09.00. The wrapper downloads Gradle
9.8.2 and checks its SHA-256. No global Gradle or Kotlin installation is needed.

```bash
./gradlew --version
./gradlew :app:assembleDebug
```

Expected output is `BUILD SUCCESSFUL` and the following APK. Verify the package,
launcher, signature and native libraries before installing.

```bash
(
  set -eu
  apk=app/build/outputs/apk/debug/app-debug.apk
  tools="$ANDROID_HOME/build-tools/37.0.0"
  "$tools/apksigner" verify "$apk"
  "$tools/aapt2" dump badging "$apk" | grep -E '^(package:|launchable-activity:|native-code:)'
  for abi in arm64-v8a x86_64; do
    for lib in libtdjni.so libotmgram_film.so libntgcalls.so; do
      unzip -Z1 "$apk" | grep -Fx "lib/$abi/$lib"
    done
  done
)
```

Expect `dev.otmgram`, `dev.otmgram.MainActivity` and six matching library paths.
Debug signing uses the local Android debug key. For Android Studio, open the
repository root, use the same SDK and JDK for Gradle, select the wrapper and
the `debug` variant of `:app`, then sync and run.

## Choose a device

### Option A — x86-64 emulator

Enable hardware virtualization in firmware and give your Linux user access to
KVM. On Ubuntu, if needed, install `qemu-kvm` and add your account to the
`kvm` group with `sudo usermod -aG kvm "$USER"`, then sign out and back in.
See [Android's Linux acceleration checks](https://developer.android.com/studio/run/emulator-acceleration).

```bash
android --sdk="$ANDROID_HOME" sdk install emulator system-images/android-37.0/google_apis/x86_64
"$ANDROID_HOME/emulator/emulator" -accel-check
./scripts/emulator.sh
```

With older tools use `sdkmanager "emulator" "system-images;android-37.0;google_apis;x86_64"`
for the install command. The reference environment had command-line tools 23.0,
platform-tools 37.0.1, emulator 37.2.12 and image revision 7. These may update
independently of the app.

On first launch the script creates an AVD named `otmgram` using the Pixel 8 profile.
It reuses the AVD on subsequent runs and sets both cameras to emulated input.
The windowed mode uses X11 or XWayland. For a machine without a display use
`./scripts/emulator.sh --headless` instead. Headless mode disables audio, so use
windowed mode with virtual audio input for call tests.

Keep this terminal open. In a second terminal, set the same environment variables
and enter the repository root. Wait until the Android home screen is ready.
If you plan to run virtual call tests, do that **before signing in**.

### Option B — ARM64 Android phone

1. In Android settings, tap **Build number** seven times to enable developer options.
   Enable **USB debugging** and connect with a data-capable USB cable.
2. Unlock the phone and authorize this computer after checking the prompt.
3. Check that the selected phone lists `arm64-v8a` and API 29 or higher below.
   Disable USB debugging after testing if you no longer need it.

### Select the target and install

```bash
adb devices -l
```

Use the serial in the first column of the desired row in state `device`. Replace
the example below. `ANDROID_SERIAL` applies to the ADB calls made by the project
scripts as well. Set it in each terminal that controls the device.

```bash
export ANDROID_SERIAL=emulator-5554
adb get-state
adb shell getprop sys.boot_completed
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abilist
```

Proceed when the first two results are `device` and `1`. Recheck the serial if
more than one device is attached. For an emulator make sure `x86_64` is listed.

```bash
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n dev.otmgram/.MainActivity
```

Expect `Success` and Otmgram on screen. The `-r` option preserves data on a
compatible update. With just one target connected, `./gradlew :app:installDebug`
also builds and installs the app.

## Sign in and verify the app

1. In the official Telegram client open **Settings → Chat Folders**. Create a
   small folder with a private chat or normal group. Leave one other private
   chat outside the folder for comparison. Channels are excluded.
2. Enter the phone number with country code in Otmgram. Check the destination
   shown for the login code, often the Telegram service chat on an already
   signed-in device. Enter it yourself, followed by the two-step verification
   password if requested. If the screen says **Can't continue here**, complete
   registration or verification in the official client and retry.
3. On **Choose one folder**, select the folder and confirm. Check that the
   expected chat appears and the outside chat is absent. Open a chat, return
   to the list and reopen the app. It should remember the folder. To change it,
   open **Settings → Folder → Change**.
4. Open **Settings → Notifications**. Grant notification permission when prompted.
   **Periodic** defaults to a 15-minute interval and Android may delay work.
   **Instant** keeps a foreground connection and is required for background
   ringing. Allow background operation when prompted. **Off** disables alerts.
   Leave **Show message text** off for the first check.
5. Put the app in the background without force-stopping it. With a consenting
   tester, check an incoming message in an unmuted folder chat and one outside
   the folder. Only the in-folder chat should alert. Check the locked screen too.
6. To check the Rust library manually, open a photo in the send preview, try
   a film look and cancel. No message needs to be sent.

For a debug build in Periodic mode, queue a check and inspect the worker's
output. A broadcast result only confirms delivery to the receiver. The worker
skips an open app, missing account or missing folder.

```bash
adb shell am broadcast -n dev.otmgram/.debug.RunCheckReceiver
adb logcat -d -s CheckWorker
```

## Run checks

### Without a phone

```bash
./scripts/check.sh
```

This rebuilds the Rust library, checks Spotless/ktlint formatting, runs debug
Android lint and JVM tests, and compiles the instrumentation tests. TDLib must
already exist. The success message is `All checks passed.` Kotlin warnings and
lint warnings can fail the build.

| To isolate a failure | Command or report |
| --- | --- |
| Formatting | `./gradlew spotlessCheck` or `./gradlew spotlessApply` to rewrite files, then review `git diff` |
| Lint | `./gradlew :app:lintDebug` and `app/build/reports/lint-results-debug.html` |
| Unit tests | `./gradlew :app:testDebugUnitTest` and `app/build/reports/tests/testDebugUnitTest/index.html` |
| UI test compilation | `./gradlew :app:compileDebugAndroidTestKotlin` |
| Instrumentation APK | `./gradlew :app:assembleDebugAndroidTest` produces `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` |

### With a selected device

Unlock it and confirm `adb get-serialno` before running the suite or one class.

```bash
./scripts/ui-tests.sh
./scripts/ui-tests.sh ui.chat.DeleteDialogTest
```

The script builds and installs both debug APKs with `-r -t`, runs AndroidJUnitRunner
and checks for `OK (... tests)`. Inspect failures and skipped tests in the output.
Avoid `connectedAndroidTest` on a device with a session you need to keep. It can
uninstall the app afterwards.

### Optional local call tests

Use a **disposable, signed-out emulator** with emulated front and rear cameras,
a virtual microphone source and audio enabled. Check the target first. The opt-in
grants camera and microphone permissions on that emulator. It uses local WebRTC
peers without calling a Telegram contact.

```bash
adb get-serialno
adb shell getprop ro.hardware
OTMGRAM_VIRTUAL_DEVICES=yes ./scripts/ui-tests.sh core.call.CallEngineTest
```

The hardware name must start with `ranchu`. Without the opt-in the virtual tests
can be skipped. The relay-only test also needs `localTurnPort`.

For the relay-only test, use a local TURN fixture
listening on host loopback UDP port `13478` with the disposable username `local`
and password `emulated`. The test connects to the host via `10.0.2.2`. Keep this
fixture private. The default Android 17 image requires local network access
which the app does not declare. Use an earlier x86-64 emulator such as API 36
for this check, select its serial, and run the opt-in command there first.
Then run the following and verify the method actually ran.

```bash
adb shell am instrument -w \
  -e class 'dev.otmgram.core.call.CallEngineTest#twoPeersWithDirectConnectionsDisabled' \
  -e virtualDevices yes -e localTurnPort 13478 \
  dev.otmgram.test/androidx.test.runner.AndroidJUnitRunner
```

Before shipping call changes, use two consenting accounts on physical devices.
Check incoming and outgoing calls with the official client, rejection and missed
calls, audio routing, camera switches, lock screen, background ringing and a
Wi-Fi to cellular transition. Direct calls can reveal the participant's IP address.

## Preserve a debug session and collect logs

On your own selected debug installation, the following optional command force-stops
the app and saves a local TDLib snapshot. Reopen the app afterwards.

```bash
./scripts/session.sh backup before-test
tar -tf "${XDG_DATA_HOME:-$HOME/.local/share}/otmgram/sessions/before-test.tar"
```

Check for the TDLib database and binlog entries. The archive contains sensitive
authorization material. It excludes media and general app preferences. Keep it
private and out of the handoff. Encryption depends on the Android Keystore of
that same installation. A backup cannot transfer access to another developer,
survive removal of the key, or revive a logged-out session.

**Restore replaces local TDLib data.** Only on the original installation, after
checking the serial and archive, run `./scripts/session.sh restore before-test`.
The script attempts to save an existing session as `before-restore.tar` when a
binlog exists. Reopen Otmgram and verify the account and selected folder.

For a bug report use **Settings → Logs → Share logs**. Leave **Include TDLib's log**
unchecked unless necessary. TDLib logs can contain messages, names and phone
numbers. Inspect the archive before sharing and remove private information.

## Sign a release

Skip this section for normal development. A private key lets you sign your own
builds. Only the maintainer's original signing key can update official installs.
Never request or copy that key as part of a development handoff.

### Private build

For a new signing identity, generate a keystore once outside the repository.
The command prompts for passwords and certificate details. Keep an encrypted
backup of the keystore and retain its passwords separately for future updates.

```bash
(
  set -eu
  umask 077
  dir="$HOME/.local/share/otmgram"
  mkdir -p "$dir"
  test ! -e "$dir/personal-release.jks" || { echo "Existing keystore, reuse it"; exit 1; }
  keytool -genkeypair -storetype JKS -keystore "$dir/personal-release.jks" \
    -alias otmgram -keyalg RSA -keysize 3072 -validity 10000
  printf 'Keystore path: %s\n' "$dir/personal-release.jks"
)
```

Add the following to the existing root `local.properties`, keeping the Telegram
credentials. Use the actual absolute path printed above and replace both password
placeholders. Escape literal backslashes according to Java properties syntax.

```properties
release.storeFile=/home/you/.local/share/otmgram/personal-release.jks
release.storePassword=REPLACE_WITH_STORE_PASSWORD
release.keyAlias=otmgram
release.keyPassword=REPLACE_WITH_KEY_PASSWORD
```

```bash
chmod 600 local.properties
./gradlew :app:checkReleaseSetup
./scripts/check.sh --release
```

The setup task checks for missing properties and the keystore file. The signed
build also tests the alias and passwords. Inspect the actual output with
[apksigner](https://developer.android.com/tools/apksigner) and `aapt2`.

```bash
apk=app/build/outputs/apk/release/app-release.apk
tools="$ANDROID_HOME/build-tools/37.0.0"
"$tools/apksigner" verify --print-certs "$apk"
"$tools/aapt2" dump badging "$apk" | grep -E '^(package:|native-code:)'
sha256sum "$apk"
```

Expect only `arm64-v8a` and the version from `otmgram.version` in `gradle.properties`.
The version code is `MAJOR * 10000 + MINOR * 100 + PATCH`.
Compare the signer digest to your own certificate with
`keytool -list -v -keystore "$HOME/.local/share/otmgram/personal-release.jks" -alias otmgram`.
Release builds enable code and resource shrinking. Test on a separate ARM64
device using `adb install -r app/build/outputs/apk/release/app-release.apk`.

### Official publication — maintainers only

`scripts/release.sh` checks the hard-coded official certificate. It changes files,
commits and tags **before** asking to publish. Never use it just to test setup.

1. Use a clean `main` containing `origin/main`, verify the origin URL, configure
   the official signing identity, and confirm GitHub CLI access with `gh auth status`.
   Confirm the repository selected by `gh repo view`.
2. Run device checks, add user-facing notes under `## Unreleased` in
   `CHANGELOG.md` and commit the notes. Choose an unused higher `MAJOR.MINOR.PATCH`
   with minor and patch below 100. Version code is
   `MAJOR * 10000 + MINOR * 100 + PATCH`.
3. Run `./scripts/release.sh X.Y.Z` with the chosen version. It runs checks,
   updates `gradle.properties`, dates the changelog, builds, verifies the
   certificate and version, and creates the release commit and annotated tag.
4. Inspect `app/build/dist/` for the APK, its `.sha256` file and release notes.
   Answering **N** leaves the commit and tag local. **y** pushes the branch and
   tag and creates the GitHub release. Verify the published assets and checksum.

## Troubleshooting

| Symptom | Check or fix |
| --- | --- |
| Gradle wrapper missing | Enter the clone root. Use `git rev-parse --show-toplevel` and check for `gradlew` and `scripts/`. |
| SDK not found or wrong NDK | Compare `echo "$ANDROID_HOME"` with `grep '^sdk.dir=' local.properties`. Check the exact `29.0.14206865` directory. |
| SDK package or CLI missing | Check `command -v android`, the `latest/bin` layout and access to `dl.google.com`. Use the legacy command only if needed. |
| Gradle fails before configuring the app | Check `./gradlew --version` and `./gradlew --stacktrace help`. A socket permission error requires a host where Gradle can open local sockets. |
| OpenSSL checksum error | Confirm the version and checksum in `scripts/build-tdlib.sh`. Move the suspect archive out of the work directory and retry from the original source. Keep verification enabled. |
| CMake refers to an old absolute path | Use a fresh, dedicated directory with `TDLIB_WORK_DIR="$PWD/.tdlib-build/fresh" JOBS=2 ./scripts/build-tdlib.sh`. Keep that same path for later rebuilds. |
| Compiler killed or memory exhausted | Close the emulator during compilation. Retry with `JOBS=1` for TDLib or `./gradlew --max-workers=2 :app:assembleDebug` for Gradle. |
| Rust cannot find `core` or linker | Check `rustup show`, the two installed targets, current toolchain and NDK paths. Rebuild film after editing Rust. |
| Missing `TdApi` or `UnsatisfiedLinkError` | Regenerate both native components. Compare the selected device ABI with the paths inside the APK. Reassemble and reinstall. |
| Emulator fails or has the wrong image | Check `emulator -accel-check`, `avdmanager list avd` and available disk space. The helper reuses an existing AVD named `otmgram`. Preserve its data if changing it. |
| ADB says unauthorized or offline | Unlock the device, approve USB debugging, check cable and Linux USB permissions, and select the serial again. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Check the signing key. Use a spare device if a different signer already owns `dev.otmgram`. |
| Login fails or folder is empty | Check the API properties and chosen data center, rebuild, and try a folder containing a normal private chat. The app loads at most 500 folder chats. |
| No alerts | Confirm folder membership, chat mute state, Android notification permission, enabled channels and battery restrictions. Test with Otmgram in the background. |
| Release configuration fails | Verify the six Telegram and signing properties, absolute keystore path, alias and passwords. A debug build needs no release key. |

## Handoff checklist

- Record the full Git SHA, `./gradlew --version`, `rustc --version` and selected
  device API and ABI. Include a Git bundle only for unpublished commits.
- Confirm the native file checks, APK contents, `./scripts/check.sh` result and
  device test result. Record any skipped call or hardware tests separately.
- For a usable client, confirm login, folder filtering, a restart and an
  in-folder notification. Have each developer perform their own login.
- Share the source revision and this guide. Exclude `local.properties`, keystores,
  account data, raw logs, AVD images and machine-specific caches.

For future revisions, check the repository's `docs/DEVELOPMENT.md`,
`docs/ARCHITECTURE.md`, `SECURITY.md`, `gradle/libs.versions.toml`, module build
files and `scripts/` for changes to this procedure.
