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
- **Its own personality and memory.** Name, gender, colour, wake sound, a personality, and the facts it remembers
  about you ("remember that my sister's birthday is in May"). See [Memory and personality](#memory-and-personality).
- **Workflows.** Your own step-by-step routines, run by name: "run my morning routine". See [Workflows](#workflows).
- **Your mail, chats, calendars and contacts**, with the optional modules: see [Optional modules](#optional-modules).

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

Javy **bundles** the modules that run on your device: voice activation, the VPU (speech recognition), the brain and
device control, plus Jav's voice. Each lives in its own repository; their standalone apps share the same code and are
mostly there for testing. The proxy (CAP) and the optional modules (knowledge, workflows, email, Matrix, CalDAV) run on
their own, usually on an always-on machine, and link to the proxy like any other device.

```mermaid
flowchart TB
    subgraph Javy["Javy app (one install)"]
        direction TB
        VA["Voice activation<br/>mic, wake word"] --> VPU["VPU<br/>speech to text"]
        VPU --> Brain["Brain<br/>language model"]
        Brain --> Voice["Jav's voice"]
        Brain --> DCM["Device control"]
    end
    Brain <--> CAP["Proxy (CAP)<br/>optional"]
    CAP <--> Others["Your other devices and Javs"]
    CAP <--> Opt["Optional modules<br/>knowledge, workflows,<br/>email, Matrix, CalDAV"]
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
| [Jav-Workflows](https://github.com/Codrax/Jav-Workflows) | your named step-by-step routines (optional) |
| [Jav-Email](https://github.com/Codrax/Jav-Email) | your email accounts over IMAP / SMTP (optional) |
| [Jav-Matrix](https://github.com/Codrax/Jav-Matrix) | your Matrix chats, encrypted ones too (optional) |
| [Jav-Caldav](https://github.com/Codrax/Jav-Caldav) | calendars, tasks and contacts from CalDAV / CardDAV servers (optional) |

## Quick start

1. **Install the Javy app.**
   - **Linux PC:** the installer (`javy-installer-linux.tar.gz`, or `installer/` in this repo): unpack it and run
     `./install.sh`. It looks at your PC and distro (Debian / Ubuntu, Arch, Fedora, openSUSE), installs the build tools
     (asks first, sudo only for that), downloads the modules and the models, compiles Javy for your CPU and GPU (Vulkan)
     and installs it for you: `~/.local/share/javy`, the app menu, `javy` in `~/.local/bin`. Run it again to update;
     `./uninstall.sh` removes it (`--purge` also your settings).
   - **Phone, or by hand:** build it from source, see [Build](#build) (`./gradlew :app-android:installDebug` for the
     phone, `./gradlew :app-desktop:run` for the PC; `-Pjav.desktopOnly=true` builds the PC app with no Android SDK).
2. **Download a model.** Settings → Brain → Models: the recommended one for your device is on top. Tap download, then tap
   it to use it.
3. **Configure your settings.** Settings: spoken languages, location (for the weather), interrupt, voice; Customize:
   Jav's name, colour, wake words. On Android, also make Javy your default assistant when it asks.
4. *(Optional)* **Install the proxy server** on a machine that's always on: download `jav-cap-…-linux-x64.tar.gz` from
   [Jav-CAP's releases](https://github.com/Codrax/Jav-CAP/releases), unpack it and run `jav-cap/bin/jav-cap`. The
   first start prints the password for clients. It's what links your devices and Javs together.
5. *(Optional)* **Connect to the proxy.** Settings → Proxy: its address, then **Save & connect** and the password, once
   (see [Connecting to a proxy](#connecting-to-a-proxy)).
6. *(Optional)* **Install the knowledge server** ([Jav-Knowledge](https://github.com/Codrax/Jav-Knowledge)): Jav's
   personality and the facts it remembers about you, shared by every Jav through the proxy.

## Memory and personality

Jav keeps a **personality** (how it talks and behaves) and **facts** about you (what you told it to remember, or what
it thought worth keeping). Both are plain text you can read and edit: Customize → Personality and Facts.

- **No proxy:** they live on this device only (`personality.txt` and `facts.txt` in the app's data, folder
  `knowledge/`). "Remember …" and "forget …" work the same.
- **With the proxy and the [knowledge server](https://github.com/Codrax/Jav-Knowledge):** one copy for every Jav, kept
  on the server beside its config (`data_knowledge/`), editable by hand. Each Jav checks it on every request by hash and
  keeps the last copy, so it still knows you when the server is briefly away.

When the facts outgrow the model's context, Jav compresses them once (per change) and uses the short version.

## Workflows

A workflow is a named list of steps: plain sentences ("turn the volume to 30"), exact actions, or IF / THEN steps
("if music is playing, pause it"). Say "run my morning routine" and Jav runs them one by one, then tells you how it went.
You can make and change them by voice ("add a step to Wake PC that opens Firefox", "rename it", "duplicate it",
"export it to my Downloads") or in Javy's Workflows tab.

They live on the [workflows server](https://github.com/Codrax/Jav-Workflows) (one file per workflow, hand-editable),
linked to the proxy. The Workflows tab shows a cached list while the server is away, and hides itself when there is no
server and nothing cached.

## Optional modules

Each one is a small server program you run on an always-on machine (next to the proxy is fine). It links to the proxy
like a device and adds its actions to every Jav. Set it up once: run it with `--proxy https://your-proxy:7720`, paste
the block it prints into the proxy's `cap.conf`, then put your accounts in its accounts file (readable only by you;
`--check` tests them). Passwords stay on that machine.

| Module | Ask things like | Notes |
|---|---|---|
| [Jav-Knowledge](https://github.com/Codrax/Jav-Knowledge) | "remember that…", "what do you know about me?" | personality and facts for every Jav |
| [Jav-Workflows](https://github.com/Codrax/Jav-Workflows) | "run Wake PC", "add a step to my night routine" | see [Workflows](#workflows) |
| [Jav-Email](https://github.com/Codrax/Jav-Email) | "any new emails?", "check my Gmail", "read the one from Ana", "archive it", "mark everything as read", "reply that I'll be there", "email Ana that…" | IMAP + SMTP with passwords or app passwords (no OAuth). Several accounts, treated as one unless you name one; a default account sends. Sending and replying are **off** until you switch them on, and Jav always shows the draft with **Send / Don't send** first. Emails to a contact's name use the address from your contacts. Mail Jav sends ends with "Email send with Jav Assistant". |
| [Jav-Matrix](https://github.com/Codrax/Jav-Matrix) | "any new messages?", "what did Ana say?", "find the family chat", "mark all as read", "message Ana that I'm on my way" | Signs in as its own device "Jav" and needs your **recovery key** (Element: Security → Secure Backup) to read encrypted chats; without a working key the account isn't used, and Jav never resets anything. Sending is **off** until you switch it on (Ask: confirmed on screen; Enable: sent at once), and Jav asks which chat. |
| [Jav-Caldav](https://github.com/Codrax/Jav-Caldav) | "what's on this week?", "move the dentist to 5", "add milk to my shopping list", "what's Ana's number?", "add Dan's new email" | Calendars, tasks (when the server keeps them) and contacts from Nextcloud, Radicale, iCloud, Fastmail… with the same actions as the phone. Several accounts; new things go to a default list you pick. Deleting events and tasks and creating or editing contacts ask on your screen first; deleting contacts is off. |

The phone's own calendars and contacts work without any of these (Javy's device control: Calendar, Contacts),
where you also pick which calendar and which contact list new ones go to.

What each action may do (off / ask / on) is set per device: in Javy for the device it runs on, in each module's
`.conf` file (`[levels]`) for the modules.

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
- The optional modules keep your passwords and keys on the machine they run on, in files only you can read; mail and
  messages are read on demand and not stored. Anything that sends, deletes or changes contacts asks you on screen first
  (or is off).
