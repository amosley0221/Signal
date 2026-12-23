# Signal for iPhone, iPad and iPhone Duo

SwiftUI, iOS 18 or later, no outside packages. It talks to Signal Agent on the PC (`docs/API.md`), like the Android app.

## Put it on your iPhone or iPad (free Apple account)
1. Open `ios/Signal.xcodeproj` in Xcode.
2. Click **Signal** at the top of the left sidebar, then **Signal** under Targets, then **Signing & Capabilities**. Choose your
   name (Personal Team) under **Team**. If Xcode says the bundle identifier isn't available, add something to the end of it.
3. Plug in the device, tap **Trust** on it, and pick it in the bar at the top of Xcode.
4. Press **Run** (the play button). The first time:
   - turn on **Settings → Privacy & Security → Developer Mode** on the device; it restarts;
   - then allow your account in **Settings → General → VPN & Device Management**.

With a free account the app stops opening after about 7 days. Press **Run** again to renew it; don't delete the app first.

## Layout
- `AppModel.swift` connection, pairing, library, progress · `Models.swift` the catalogue · `MusicPlayer.swift` music and lock screen
- `Downloads.swift` offline downloads (a background session, so they go on with the app closed) · `Ask.swift`, `Discover.swift`
- `SignalApp.swift` look, navigation and the two layouts · `Pages.swift` the pages · `Players.swift` Now Playing and video
- Narrow (iPhone, the Duo's outer screen) is one column; wide (the Duo's inner screen, iPad) adds an icon bar and a second pane.
  Both use the same `Nav`, so opening or closing the phone keeps your place. Splits use `ArrangementView`, which follows the fold.

## Checking changes
`SignalUITests` pairs, browses, plays a song and folds the phone. It needs a test agent that approves pairing by itself and has a
movie "Low Orbit", a show "The Ballast" and an album "Slow Harbor":
`TEST_RUNNER_AGENT=127.0.0.1:8799 xcodebuild test -project ios/Signal.xcodeproj -scheme Signal -destination "platform=iOS Simulator,name=iPhone Duo"`
`testDownloads` also needs `TEST_RUNNER_SWITCH` (see the test) and "Low Orbit" as an MKV, so the PC has to prepare it.
Debug builds also open straight to a screen: see `openForTesting` in `SignalApp.swift`.
