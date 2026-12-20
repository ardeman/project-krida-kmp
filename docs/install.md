# Installing debug builds on phones

`scripts/install-android.sh` and `scripts/install-ios.sh` build Krida and put it on phones
plugged into this Mac. Prefer these over raw `adb` / `xcodebuild` when a device is connected.
Both use JDK 21 from `/opt/homebrew/opt/openjdk@21` when it is there (Gradle needs JDK 17–21,
see `README.md`).

These scripts install the **debug** app: `com.ardeman.krida.debug`, named **Krida Debug**,
with a DEBUG banner on the icon and a faint DEBUG label on the menu die. It sits beside the store app
(`com.ardeman.krida`) and does not replace it. A phone that already got a debug build under
the store id still has that install until the store app is put back from Play or the App
Store. Google sign-in on the debug app returns through `krida-debug://auth`. Apple sign-in
and invite notifications on the debug app need the relay and the site files that accept the
debug id; those go live on a push to `main`.

## Android

```bash
./scripts/install-android.sh            # build, install and open on every connected device
./scripts/install-android.sh --no-build # reinstall the last build
```

Needs `adb` (`brew install android-platform-tools`) and USB debugging turned on, with the phone's "Allow USB debugging" prompt accepted. Devices that show as `unauthorized` or `offline` in `adb devices` are skipped.

The APK it installs is `androidApp/build/outputs/apk/debug/androidApp-debug.apk`.

## iOS

```bash
./scripts/install-ios.sh            # build, install and open on the paired iPhone
./scripts/install-ios.sh --no-build # reinstall the last build
./scripts/install-ios.sh --no-launch # install without opening the app
```

Needs Xcode, `xcodegen` and `jq`, and an iPhone that has trusted this Mac (plugged in, or on the same Wi-Fi after pairing once over USB). The script picks the first paired physical iPhone that `xcrun devicectl list devices` reports (cable preferred, then Wi-Fi) and ignores simulators.

It regenerates the project with `xcodegen`, builds for that phone with automatic signing (team `B36A8H9S8E`, `-allowProvisioningUpdates`) into `ios/build/device`, installs with `xcrun devicectl device install app`, and opens the app. When `ASC_KEY_ID`, `ASC_ISSUER_ID` and `~/.appstoreconnect/private_keys/AuthKey_<id>.p8` are present, the build uses that App Store Connect key so signing still works if the Xcode account session is rejected. Over Wi-Fi it wakes the developer tunnel (`device info apps`), waits until `tunnelState` is `connected` before and after the build, and retries the install a few times with a longer timeout when CoreDevice drops the link. If the phone is locked the install still succeeds; open Krida by hand.

The first install from a new signing certificate may need trusting on the phone: Settings › General › VPN & Device Management.

## Testing online play between two phones

1. Install on both phones with the scripts above.
2. Both phones need an internet connection; they meet through the relay, not the local network.
3. Open the same game on both, choose Online, then Quick Match (or host a room on one phone and join with its code or QR on the other).

## Troubleshooting

- **`No Android device ready`**: check the cable, USB debugging, and the authorization prompt on the phone; `adb devices` should list it as `device`.
- **`No paired iPhone found`**: open Xcode's Device Hub with the phone plugged in and trust the Mac on the phone.
- **iPhone install fails or times out (CoreDevice error 3002 or 4000)**: the Wi-Fi developer tunnel dropped (phone locked/slept or left the network). The script wakes the tunnel and retries a few times; if it still fails, unlock the phone and keep it awake on the same Wi-Fi, or plug in a cable and run `./scripts/install-ios.sh --no-build`.
- **iOS signing errors**: open `ios/Krida.xcodeproj` once in Xcode and check Signing & Capabilities is signed in to the team.
- **Gradle fails with a Java version error**: install JDK 21 (`brew install openjdk@21`).
