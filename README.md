# Control Center for Android

[Русский](README.ru.md)

Control Center for Android is a native mobile client for [open-uniwill-cc](https://github.com/aspidovss/open-uniwill-cc). It connects to the laptop’s external API over the local network so you can monitor sensors, switch profiles, and control supported hardware from your phone.

**Why? Because we can. Now you can control your laptop's RGB lights while sitting on the toilet.**

[Download the APK from GitHub Releases](https://github.com/aspidovss/open-uniwill-cc-mobile-app/releases/latest). Android 7.0 or later is required.

## Screenshots

| Overview | History | Controls |
| :---: | :---: | :---: |
| <img src="docs/screenshots/overview.png" width="240" alt="Liquid cooling, Flydigi cooler status, and laptop power controls"> | <img src="docs/screenshots/history.png" width="240" alt="Five-minute CPU and GPU temperature chart"> | <img src="docs/screenshots/controls.png" width="240" alt="Battery charge limits, keyboard lighting, and light bar controls"> |

## Connect to your laptop

1. Open **Settings → API** in open-uniwill-cc on the laptop with administrator access. Enable **External API**, **LAN access**, and **HTTPS**.
2. Add your phone’s IPv4 address or local subnet to the allowed addresses. Select **Full access** to switch modes and profiles. **Read-only** access is enough for monitoring.
3. Connect your phone to the same local network. In the Android app, tap **Connection**, enter the laptop’s IPv4 address, and tap **Continue**. The app defaults to HTTPS on port `47322`. Use QR pairing if the laptop uses a different port.
4. Compare the SHA-256 fingerprint shown on the phone with the one in Control Center, then tap **Trust certificate**. Enter the external API key (`uwx_…`) when prompted. Control Center shows the key when it is created. Generating a new key revokes the previous one.

### Pair with a QR code

If your desktop version offers **Settings → API → Mobile APP**, use its pairing QR code. You can also use the [offline QR generator](tools/pairing-qr.html) on the laptop. In the Android app, tap **Connection → Scan pairing QR**, scan the code, and confirm the laptop’s address. Keep pairing codes private because they contain the API key.

Pairing codes carry the connection settings as JSON.

```json
{"type":"open-uniwill-cc","version":1,"address":"https://192.168.1.5:47322","token":"uwx_…","fingerprint":"…","mac":"02:11:22:33:44:55"}
```

The optional `mac` field is the Ethernet adapter’s MAC address. When provided, the app shows it before connecting and saves it for Wake-on-LAN after pairing succeeds. Existing QR codes without `mac` still work. If the QR code omits the fingerprint, the app displays the laptop’s certificate fingerprint for verification before the first connection.

With HTTPS, the app verifies the certificate fingerprint before sending the API key. The app encrypts the saved key with Android Keystore, polls sensors while open, and dims the last readings if the connection drops. Selecting HTTP requires separate confirmation because it sends the key without encryption.

## Screens and settings

- **Overview** shows connection status, the active mode and profile, Fan Boost, live sensor readings, and quick controls for Flydigi BS and liquid cooling.
- **History** shows CPU and GPU temperature charts for the past 1, 5, or 15 minutes, 1 hour, or 24 hours. Enable sensor history in Control Center to record data.
- **Controls** includes charging, keyboard and light bar lighting, system switches, automation, cooler settings, MSI Afterburner, and service modules. The options shown depend on the laptop and its peripherals. Some advanced settings accept JSON.

The language button in the header lets you switch between English, Russian, and Simplified Chinese. English is the default, and the app remembers your choice.

The app checks GitHub for a stable Android release at launch, at most once every 24 hours. When a newer version is available, a link appears at the top of **Overview**. To disable checks, scroll to the bottom of **Overview** and open **App settings → Check for app updates**.

## Laptop power

Scroll to **Laptop power** at the bottom of **Overview** for **Power on**, **Restart**, and **Shutdown**. Each action requires confirmation after a five-second countdown.

- **Power on** sends a Wake-on-LAN packet on the local network. Use a pairing QR code with the Ethernet MAC address or enter it in **Wake-on-LAN settings**. In Windows, `Get-NetAdapter -Physical` lists the physical adapter addresses. Enable Wake-on-LAN on the laptop and network adapter. Wake capability depends on the hardware and its power state.
- **Restart** and **Shutdown** require a mobile pairing key from **Settings → API → Mobile APP** in the desktop Control Center. Enable **Full access** and phone power control in the desktop settings.

Use the desktop Control Center to edit performance profiles and laptop fan curves, manage the embedded controller, unlock features, update the desktop software, or generate reports. The [external API contract](https://github.com/aspidovss/open-uniwill-cc/blob/main/docs/API.md) lists the available commands.

## Build from source

Set `JAVA_HOME` to JDK 17 and `ANDROID_HOME` to your Android SDK installation with SDK 35. Run the following PowerShell command from the project directory to build the debug APK and run lint.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Build a signed release

Increase `versionCode` and update `versionName` in `app/build.gradle` for each release. The script reads the version from the Gradle build, signs the APK, verifies its signature, and prints the output path.

```powershell
.\Build-Release.ps1 -JdkPath 'C:\path\to\jdk-17' -SdkPath 'C:\path\to\Android\Sdk' -CreateKey
```

Use `-CreateKey` for the first build if you need a new signing key, then omit it for future releases. The script prompts for the password. By default, the keystore is `%USERPROFILE%\open-uniwill-cc-mobile-release.p12`. Pass `-KeyStore` and `-KeyAlias` to use a different existing key. Keep the same signing key for updates.

Upload `app/build/outputs/apk/release/ControlCenter-<version>.apk` to GitHub Releases.
