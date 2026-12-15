# Proton Drive for Android

Copyright (c) 2023 Proton AG

## About this fork

This is an unofficial fork of [Proton Drive for Android](https://github.com/ProtonDriveApps/android-drive). It is not affiliated with or endorsed by Proton AG. It adds **search by file name** in "My files", optionally helped by an on-device model that also finds names by their meaning.

### What it does

- A search icon at the top of "My files" opens a search screen. Matching ignores case and accents, and every word you type must appear in the name.
- Results are grouped by containing folder. Each group shows the folder name and its path; tap a file to open it, or a group header to open the folder.
- Searching works offline once the index is built.
- **Smart search** (off by default, in Settings under Search) also finds names that are close in meaning to what you type, so "invoice" can find `bill_march.pdf`. Both kinds of hit are ranked together; exact matches and matches at the start of a name stay on top. It reads names only, not what is inside files.

### How it works

- After sign-in the app lists your folders in the background and keeps an index of file names on the device. It starts on any network when the battery is not low, or only on unmetered networks if you turn on "Prepare search on Wi-Fi only" in Settings. Progress is shown in an ongoing notification, and a banner on the search screen says when results may still be incomplete.
- File names in the index are encrypted with AES-256-GCM using a per-account key that is protected by the Android Keystore. Names and queries are never logged. Listing folders is done through the normal Drive API, so the index only holds what the app already has access to.
- Turning "Search in My files" off in Settings, or signing out, deletes the index and the folder data it downloaded.
- The index takes storage: roughly 4 KB per file or folder, so a very large account can grow the database by hundreds of MB. See [drive/search/README.md](drive/search/README.md).
- Only "My files" is searched. Shared items, Computers and Photos are not, and neither are file contents.

### Smart search

Turning it on downloads [EmbeddingGemma-2](https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm) (text only, Apache 2.0) from Hugging Face, roughly 165 to 210 MB depending on the phone. The download is pinned to one revision, checked against its SHA-256, and made without any account information. The model runs on the phone: names and queries are never sent anywhere. Turning it off deletes the model and what it stored.

It runs on the NPU of recent Qualcomm chips (Snapdragon 8 Gen 2, 8 Gen 3, 8 Elite and 8 Elite Gen 5), otherwise on the GPU or the CPU. Settings and the search screen say which. Only a Snapdragon 8 Elite phone has been tried.

For the NPU the app includes Qualcomm's AI Engine Direct runtime, which is **proprietary** and not covered by this repository's GPL license. It also makes the app larger, even if smart search stays off. Keep this in mind before redistributing a build.

### Builds

**No pre-built builds are offered.** For maximum security, build it yourself from source (see [Setup](#setup)) after reviewing the code. The feature is behind the `DriveAndroidFileNameSearch` feature flag, which does not exist on Proton's servers. To switch it on in a local build, add this line to the git-ignored `private.properties` file at the repository root:

```
FORCE_ENABLED_FEATURE_FLAGS=DriveAndroidFileNameSearch
```

## License

The code and data files in this distribution are licensed under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See <https://www.gnu.org/licenses/> for a copy of this license.

See [LICENSE](LICENSE) file

## Setup

The most straightforward way to build and run this application is to:

- Install Android Studio: https://developer.android.com/studio/install
- Clone the repository. You have two options:
	- Use the `Project from version control` in Android Studio, or
	- Use the `git clone` command and import it into Android Studio
- Build and run the app directly in Android Studio

Alternatively, if you want to build the app directly from the command line (or using a different IDE, etc.), you will first need to install the command line tools from: https://developer.android.com/studio#cmdline-tools. Then you will need to install the SDK using the `sdkmanager` tool. After cloning the repository with `git clone` you will need to edit the `local.properties` file so that it points to the location of the SDK. Depending on which operating systems you use, the location of the SDK is usually:

- Windows: `C:\Users\<username>\AppData\Local\Android\sdk`
- MacOS: `/Users/<username>/Library/Android/Sdk/`
- Linux: `/home/<username>/Android/Sdk/`

Then, go to the app’s root directory in the command line tool and run:

- `./gradlew assembleProdDebug`
- `adb install ./app/build/outputs/apk/prod/debug/ProtonDrive-1.X.X-prod-debug.apk`

## Contributions

No contributions are accepted for now.

Copyright (c) 2023 Proton AG

