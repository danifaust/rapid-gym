# Rapid Gym

Rapid Gym is a free, ad-free Android app that makes it easy to track your gym
workouts. Log sets as you train and see your progress over time. It works
offline, stores workouts on your device, and requires no account.
The source code is publicly available under a [noncommercial license](LICENSE).

- Build routines, log sets, and use a rest timer with optional alerts.
- Browse exercise demonstrations and review progress and personal records.
- Import or share training programs and export or restore a full backup.
- Use the app in Brazilian Portuguese, English, or Spanish.

Rapid Gym is written in Kotlin with Jetpack Compose, Room, and DataStore.
See the [architecture notes](docs/architecture.md), the [program JSON schema](docs/program.schema.v1.json),
and the [exercise artwork notes](app/src/main/assets/exercise_guides/ARTWORK.md).

## Build and test

Install JDK 17, Android SDK Platform 36, and Build Tools 35.0.0. Set
`ANDROID_HOME` or point `sdk.dir` in an untracked `local.properties` file
to your Android SDK.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. On Windows,
use `gradlew.bat` in place of `./gradlew`.

## Releases

The [Android workflow](.github/workflows/android.yml) runs tests and builds
the release bundle. The Google Play app uses `com.danifoust.rapidgym`.
See the [internal testing setup](docs/google-play-ci.md) for signing and
publishing from GitHub Actions.

## License

Rapid Gym is source-available under the [Rapid Gym Noncommercial and Free Distribution License](LICENSE).
You may use, modify, and share it for noncommercial purposes. The app and
modified versions must be free to access and distribute. Commercial use,
paid distribution, and monetization are prohibited by the license.
Third-party components are subject to their own license notices.

[Portuguese translation (Brazil)](LICENSE.pt-BR).
