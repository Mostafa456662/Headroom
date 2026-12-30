# Headroom

A task manager for Android. See which apps use your processor and memory, live, and free up what you don't need.

**[Download the app (APK)](https://github.com/Mostafa456662/Headroom/releases/latest/download/Headroom.apk)** · Android 11 or newer · no ads, no internet permission

<p>
<img src="docs/memory.png" width="30%" alt="Memory map with each app sized by the memory it uses">
<img src="docs/processor.png" width="30%" alt="Processor view showing each app's share">
<img src="docs/optimize.png" width="30%" alt="Optimize screen in the dark theme">
</p>

## What it does

- **Apps:** a live map where each app takes up as much space as the memory or processor time it uses, with a sortable list below it. Tap an app for its last two minutes, storage, data and screen time today, and its processes.
- **Optimize:** closes idle apps, clears temporary files, blocks background use for apps you choose, and speeds up animations. Results are measured before and after, not estimated.
- **Phone:** processor cores, memory, battery, storage and heat.

## Set it up on your phone

1. Open the download link on your phone and install the APK. Android asks you to allow installs from your browser, and may warn that the developer is unknown.
2. Open Headroom and follow the three steps on screen. They install and start [Shizuku](https://shizuku.rikka.app), a free, open-source app.

Android hides other apps' usage from normal apps. Shizuku gives Headroom the same access a computer has over USB debugging, without rooting the phone. You usually need to start Shizuku again after a restart.

**Android 17:** Shizuku 13.6.0 can crash when you start it a second time through Wireless debugging ([RikkaApps/Shizuku#2869](https://github.com/RikkaApps/Shizuku/issues/2869)). Uninstalling and reinstalling Shizuku should get past it.

## How the numbers work

- **CPU** is a share of the whole phone: 100% means every core is fully busy.
- **RAM** follows Android's own accounting (PSS), which splits shared memory fairly between apps. Readings are updated live in between.
- **Free memory isn't the goal by itself.** Android keeps idle apps in memory so they open faster. Closing them helps most when the phone is short on memory or an app misbehaves.

Headroom only takes readings while it is on screen.

## Build it

Needs JDK 21 and the Android SDK (platform 37.2).

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Kotlin and Jetpack Compose. The privileged part is one small class, [`MonitorService.kt`](app/src/main/java/io/github/mostafa456662/headroom/monitor/MonitorService.kt).

The Archivo typeface is used under the [SIL Open Font License](licenses/Archivo-OFL.txt).
