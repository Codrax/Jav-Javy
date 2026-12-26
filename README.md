<p align="center">
  <img src="docs/icon.png" width="96" alt="Javy icon">
</p>

<h1 align="center">Javy</h1>

<p align="center">
  <b>Jav, the local-first voice assistant, as one app for Android and the PC.</b><br>
  Wake word, speech recognition, an on-device language model, device control and Jav's own voice, together.<br>
  Your audio never leaves the device and is never written to disk.
</p>

<p align="center">
  <img src="docs/screenshots/pc-popup.png" width="520" alt="Javy on the PC: the blob, your words and Jav's answer, floating over the desktop">
</p>

<p align="center">
  <img src="docs/screenshots/phone-home.png" width="250" alt="Home screen on the phone">
  <img src="docs/screenshots/settings.png" width="250" alt="Settings">
  <img src="docs/screenshots/customize.png" width="250" alt="Customize">
</p>

## What it does

- **Talk to it.** Say "Jav" (or "Javy", "Jav jav", "Jarvis") and ask. It hears you while you speak, thinks on the
  device, and answers out loud. Follow-ups work without the wake word while the conversation is open.
- **It acts.** Open and close apps, play and pause music, set the volume, call and text, take screenshots, make files,
  save pictures from a search, share the clipboard to all your devices, look things up on the web.
- **Across your devices.** With a [proxy](https://github.com/Codrax/Jav-CAP), every Jav and every device you own is
  reachable: "play that on my PC" from the phone. When several Javs hear the wake word, only one answers.
  No proxy? Javy still controls the device it runs on.
- **Offload thinking.** A phone can send its thinking to a PC's bigger model through the proxy (Proxy Offload), and
  fall back to its own when the PC is off.
- **Its own personality.** Name, gender, colour, wake sound, personality and long-term facts, kept by the
  [knowledge server](https://github.com/Codrax/Jav-Knowledge) and shared by every Jav.

### On the phone
- A home screen with the blob, your words as you say them, and the answer.
- Becomes your **default assistant**: hold the power button (or use the assist gesture) to open Jav over any app;
  a voice wake opens it too.
- A Quick Settings tile and a notification action switch listening on and off.
- Runs the language model on the Snapdragon NPU where available (Qwen3.5-2B, ~2.4 s a turn on an S23).

### On the PC
- No main window: a see-through popup at the top right when Jav listens or answers, and a tray icon
  (click to talk, double click to switch listening on or off).
- The language model runs on the GPU with Vulkan (Qwen3.5-4B, ~1–2 s a turn on an RX 6650 XT), or on the CPU.
- Linux (X11 and Wayland via XWayland, KDE tray) and Windows.

## How it fits together

Javy bundles Jav's modules, each in its own repository. The standalone module apps and Javy share the same code.

```mermaid
flowchart LR
    VA["Voice activation<br/>mic, wake word"] -->|audio| VPU["VPU<br/>Whisper"]
    VPU -->|live text| Brain["Brain<br/>Qwen3.5 (llama.cpp)"]
    Brain -->|say| Out["Output<br/>Kokoro voice"]
    Brain -->|actions| DCM["Device control"]
    Brain <-->|devices, other Javs| CAP[("Proxy (CAP)")]
    CAP <--> Others["Your other devices<br/>and Javs"]
    CAP <--> K["Knowledge server"]
```

| Module | What it does |
|---|---|
| [Jav-VPU-VoiceActivation](https://github.com/Codrax/Jav-VPU-VoiceActivation) | owns the mic, wake word, session timing |
| [Jav-VPU](https://github.com/Codrax/Jav-VPU) | speech to text (Whisper, multilingual) |
| [Jav-Brain](https://github.com/Codrax/Jav-Brain) | decides what was meant for Jav, what to do and what to say |
| [Jav-Output](https://github.com/Codrax/Jav-Output) | Jav's voice (Kokoro, on device) |
| [Jav-DCM](https://github.com/Codrax/Jav-DCM) | device control: the actions, switched on per capability |
| [Jav-CAP](https://github.com/Codrax/Jav-CAP) | the proxy linking all devices and Javs (optional) |
| [Jav-Knowledge](https://github.com/Codrax/Jav-Knowledge) | personality and long-term facts (optional) |

## Build

Javy builds from source, with the module repositories next to it:

```bash
mkdir Jav && cd Jav
for r in Javy VPU-VoiceActivation VPU Brain DCM Output; do git clone --recursive https://github.com/Codrax/Jav-$r.git; done
for r in Jav-VPU-VoiceActivation Jav-VPU Jav-Brain; do (cd $r && ./scripts/fetch-models.sh); done
(cd Jav-Output && ./scripts/fetch.sh)
cd Jav-Javy
```

Needs JDK 21. For Android also the Android SDK and NDK; for the phone's NPU the Hexagon SDK (see Jav-Brain).

**PC**

```bash
./gradlew :app-desktop:run
```

**Android** (Android 10 or newer)

```bash
./gradlew :app-android:installDebug
./gradlew :app-android:pushModel      # the language model goes to the app's folder, not into the APK
```

Language models can also be downloaded from inside the app: Settings → Brain → Models.

## Connecting to a proxy

Settings → Proxy: enter the proxy's address and press **Save & connect**. Javy asks for the proxy's password once to
pair this Jav and this device; the password isn't stored. Behind nginx with a real certificate works too
(see [Jav-CAP](https://github.com/Codrax/Jav-CAP)).

## Privacy

- Audio stays in memory on the device that heard it. Nothing is recorded.
- Speech recognition, the language model and the voice run on the device. Web search is the only thing that goes out
  by itself, and only when you ask for something to be looked up (DuckDuckGo, Wikipedia, your own SearXNG, or off).
- Device control only does what you switched on, and logs every action.
