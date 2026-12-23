# Monoboard

An Android keyboard focused on a clean, customizable experience with first-class **Bengali (Khipro)** input alongside English.

Monoboard is built on the AOSP LatinIME keyboard lineage (with OpenBoard heritage), modified version of Heliboard, rewritten and extended with a modern Jetpack Compose settings UI, an asset-driven layout system, gesture typing, and a runtime m17n interpreter for Khipro.

![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84)
![Language](https://img.shields.io/badge/language-Kotlin%20%7C%20Java%20%7C%20C%2B%2B-7F52FF)

## Download

Prebuilt APKs are available from the [Releases](https://github.com/Blend973/monoboard/releases) page.
See [Installing](#installing) for setup instructions.

## Features

- **Two keyboard families out of the box**
  - English (US) QWERTY
  - Bengali (Bangladesh) with the **Khipro** phonetic layout
- **Khipro input engine** – `bn-khipro.mim` (m17n spec) is parsed at runtime by a small interpreter; the composing buffer is re-evaluated after every keystroke for deterministic, longest-match conversion.
- **Gesture (swipe) typing**, including Khipro glide spellings generated into a dedicated dictionary.
- **Emoji keyboard** with category data, emoji search, and emoji suggestions.
- **Clipboard history** with pinning, retention settings, file support and toolbar integration.
- **Spell checker** service (`Monoboard Spell Checker`).
- **Dictionaries** – bundled English and Bengali dictionaries, personal dictionaries, and support for importing `.dict` files.
- **Customization** – themes and colors, custom fonts, keyboard scaling, floating and one-handed modes, split layout, toolbar key customization.
- **Settings app** built with Jetpack Compose + Navigation, including backup/restore.
- **Accessibility** support (TalkBack descriptions, accessibility delegates) and hardware keyboard support.
- **Asset-driven layouts** – main, functional, symbols, number row, numpad, phone, D-pad, emoji bottom row and clipboard bottom row are defined in `app/src/main/assets/layouts`.

### Feature sets

The settings app groups the functionality into these areas:

| Feature set | Contents |
| --- | --- |
| Preferences | Input behavior, additional keys, clipboard history |
| Text correction | Corrections, space handling, suggestions |
| Toolbar | Toolbar keys and their customization |
| Gesture typing | Swipe input, previews, trail, Khipro gestures, tuning |
| Appearance | Theme, colors, custom fonts, keyboard scale, miscellaneous |
| Languages & layouts | Subtypes, locale layouts, secondary layouts |
| Dictionaries | Bundled and downloadable dictionaries, personal dictionaries |
| Advanced | Experimental options and debugging |

## Supported languages

`app/src/main/res/xml/method.xml` declares the shipped subtypes:

| Subtype | Locale | Layout |
| --- | --- | --- |
| English (US) | `en_US` | QWERTY |
| Bengali (Khipro) | `bn_BD` | `qwerty_khipro` + `functional_keys_khipro` |

The IME also declares a large set of locales in `app/src/main/res/xml/locales_config.xml`, and per-locale key texts live in `app/src/main/assets/locale_key_texts/`. UI strings are currently English-only (`res/values/strings.xml`).

## Requirements

- **JDK 17**
- **Android SDK** – `compileSdk 37` (minor 1), Build Tools `37.0.0`
- **Android NDK** – `28.2.13676358` (native dictionary/suggestion engine is built with `ndkBuild`)
- A device or emulator running **Android 8.0 (API 26)** or newer
- Prebuilt APKs target **`arm64-v8a`** only

The Gradle wrapper (`Gradle 9.9.3`) downloads the correct Gradle version automatically.

## Building

```bash
# Debug APK
./gradlew assembleDebug

# Release APK (minified)
./gradlew assembleRelease
```

APK output names follow `Monoboard_<versionName>-<buildType>.apk` (for example `Monoboard_1.0-debug.apk`), under `app/build/outputs/apk/`.

### Release signing

The `release` signing config reads:

| Variable | Purpose | Fallback |
| --- | --- | --- |
| `KEYSTORE_PATH` | Path to the keystore | `monoboard-release-key.jks` in the repo root |
| `STORE_PASSWORD` | Keystore password | value in `app/build.gradle.kts` |
| `KEY_PASSWORD` | Key password | value in `app/build.gradle.kts` |

Key alias: `upload`.

### Installing

**Via adb:**

```bash
adb install app/build/outputs/apk/debug/Monoboard_1.0-debug.apk
```

**Normal (manual) install:**

1. Download the APK on the device, for example from the [Releases](../../releases) page.
2. Open the downloaded APK from the notification or with a file manager.
3. If prompted, allow the app that opens the APK to install unknown apps (*Settings → Apps → Special app access → Install unknown apps*).
4. Confirm the installation.
5. If Play Protect warns about an unknown app, choose to continue anyway.

Finally, enable Monoboard in *Settings → System → Languages & input → On-screen keyboard* and select it as the input method.

## Testing

JVM unit tests (JUnit 4 + Robolectric) live in `app/src/test/java`:

```bash
./gradlew test
```

A `runTests` build variant exists for CI runs that skip tests known to fail (for example tests that make network requests). Native host tests for the dictionary/suggestion engine live under `app/src/main/jni/tests` and are wired up through `HostUnitTests.mk` / `TargetUnitTests.mk`.

## Project structure

```
app/                          Android application module
  src/main/
    AndroidManifest.xml       IME, spell checker, settings activities, providers
    java/com/monoboard/app/
      latin/                  IME core (input logic, dictionaries, spell checker, settings model)
      keyboard/               keyboard views, gestures, layout parsing
      event/                  event decoding and combiners (incl. Khipro engine)
      settings/               Jetpack Compose settings UI
      accessibility/          accessibility helpers
      compat/                 platform compatibility helpers
    jni/                      native C++ dictionary / suggestion engine (ndkBuild)
    assets/
      layouts/                keyboard layout definitions (JSON/TXT)
      dicts/                  bundled binary dictionaries
      emoji/                  emoji data
      bn-khipro.mim           Khipro m17n input spec
      locale_key_texts/       per-locale key texts
    res/                      resources, themes, XML config
  src/test/                   JVM unit tests
  src/debug/                debug-only resources
tools/
  make-emoji-keys/            emoji resource generator (Gradle module)
  khipro-glide/               Khipro glide spelling/dictionary generator (Gradle module)
  release.py                  dictionary list / Khipro spec / hash maintenance
  diacritics.py               diacritics usage report generator
art/launcher_icon/            launcher icon SVG sources
.github/workflows/            CI (manual "Build Release APK" workflow)
```

## Architecture overview

- **IME entry point** – `com.monoboard.app.latin.LatinIME` (bound via `android.view.InputMethod`).
- **Event pipeline** – `EventDecoder` → `CombinerChain` (`DeadKeyCombiner`, `BnKhiproCombiner`, …) → `InputTransaction`.
- **Khipro** – `event/KhiproEngine.kt` parses the m17n S-expression spec into maps and states; `BnKhiproCombiner` feeds keystrokes through it and commits the converted text.
- **Native engine** – dictionary traversal and suggestion scoring in `app/src/main/jni/src`, exposed to Java via JNI (`BinaryDictionary`, `ProximityInfo`, …).
- **Layouts** – parsed from assets by `keyboard/internal/keyboard_parser` (including the Floris-style key data model).
- **Dictionaries** – binary `.dict` format handled by `latin/makedict` (versions 2 and 4).

## Tools

Extra Gradle modules and scripts support development:

```bash
# Generate emoji resources from Unicode data
./gradlew :tools:make-emoji-keys:makeEmoji

# Generate Khipro glide spellings from main_bn.dict + bn-khipro.mim
./gradlew :tools:khipro-glide:generateKhiproGlide

# Encode generated spellings into khipro_bn.dict
./gradlew :tools:khipro-glide:encodeKhiproGlide
```

- `tools/release.py` – updates the dictionary list, downloads the latest Khipro spec, refreshes dictionary hashes and localized number-row locales.
- `tools/diacritics.py` – produces diacritics usage reports from word lists.
- `tools/make-emoji-keys/README.md` – details on updating emoji data.

## CI

`.github/workflows/build-release-apk.yml` builds a signed release APK on manual dispatch (`workflow_dispatch`), verifies it with `apksigner`, and uploads it as the `monoboard-release-apk` artifact. It requires the `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD` and `KEY_PASSWORD` repository secrets.

## Privacy

The app manifest declares no network permission. It requests:

- `READ_USER_DICTIONARY` / `WRITE_USER_DICTIONARY`
- `RECEIVE_BOOT_COMPLETED`
- `READ_CONTACTS` (optional, for contact-name suggestions)

Clipboard history and personalization data are stored locally on the device.

## Contributing

1. Fork and create a feature branch.
2. Follow the existing code style (`kotlin.code.style=official`).
3. Build with `./gradlew assembleDebug` and run `./gradlew test` before submitting.
4. Keep layout/dictionary changes in `app/src/main/assets` consistent with the parsers.

## Acknowledgements

- [Android Open Source Project](https://source.android.com/) – LatinIME keyboard and native dictionary engine foundations
- OpenBoard and its contributors – keyboard heritage
- [Khipro Team](https://github.com/KhiproTeam/khipro-MIM-touchscreen) – `bn-khipro.mim` specification
- The AOSP dictionaries project – dictionary distribution referenced by the tooling
