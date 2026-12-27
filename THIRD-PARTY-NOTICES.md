# Third-party notices

## Included in this repository

### xterm.js

The terminal screen is drawn by [xterm.js](https://github.com/xtermjs/xterm.js)
5.3.0 and its fit addon. Their built files are kept in
`app/src/main/assets/` (`xterm.min.js`, `xterm.min.css`,
`xterm-addon-fit.min.js`) and are packaged into the app unchanged. They are
under the MIT licence; its full text, with the copyright notices, is in
[`app/src/main/assets/xterm-LICENSE.txt`](app/src/main/assets/xterm-LICENSE.txt),
which ships inside the app alongside them.

### Gradle wrapper

`gradlew`, `gradlew.bat` and `gradle/wrapper/` are the standard
[Gradle](https://gradle.org) wrapper, under the Apache License 2.0.

## Downloaded when the app is built

These are not in the repository; Gradle fetches them. Each comes under its own
licence, which applies when the built app is passed on.

| Library | Used for |
|---|---|
| [sshj](https://github.com/hierynomus/sshj) | SSH connections, SFTP, tunnels |
| [Bouncy Castle](https://www.bouncycastle.org) | Cryptography for SSH and key generation |
| [Anthropic Java SDK](https://github.com/anthropics/anthropic-sdk-java) | Optional AI command suggestions |
| AndroidX, Jetpack Compose, Room, DataStore, Hilt | The app's interface and storage |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Language and runtime |

The exact versions are in `gradle/libs.versions.toml` and `app/build.gradle.kts`.
