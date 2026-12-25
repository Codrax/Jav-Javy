# Jav-Javy

Part of **Jav** ("YOU-DEVICE"). **Javy is the app**: voice activation, the VPU, the brain and device control in
one app (owner's call, option A: bundle, not install-and-configure). Android and desktop. Architecture: `../CLAUDE.md`.

## How it's built
- The modules stay their own repos; Javy includes them as Gradle included builds (`settings.gradle.kts`) and uses
  their libraries: `jav.va:core`, `jav.vpu:core`, `jav.brain:core` (+ `jav.dcm:core`), on Android their
  `android-host` libraries (engine holders, native libraries, models, capabilities, manifest entries), on the PC
  their `app-desktop` jars (the mic source, desktop capabilities). The standalone apps use the same libraries:
  a fix in a module shows up in both (owner: "keep both updated").
- Inside Javy the modules still talk over their localhost sockets (VA → ws 7710 → VPU → ws 7740 → brain), exactly
  as the separate apps. So Javy and the standalone apps can't run at the same time on one device (ports, mic).
- Device identities are the modules' own: phone = app storage (copied from the standalone apps on first install),
  PC = `~/.config/jav-dcm` and `~/.config/jav-brain`. cap.conf needs no new entries.

## Layout
```
ui/            KMP Compose (jvm + android), code in src/shared (compiled into both, like the modules' jvmShared):
  Javy.kt        the modules seen as one assistant: level, phase, live text, turns, listening on/off, wake(), send()
                 JavyPlatform: what differs per OS (saving configs, chime playback, processors, extra settings)
  Blob.kt        the gradient blob (mic level, phase, theme colour)
  Panel.kt       blob + live words + white answer card (progress lines, action chips with icons, typed-out answer) + type box
  Screens.kt     JavyApp: Home, Settings (one page for all modules), Customize (colour, name, gender, wake words,
                 personality + facts via knowledge.get/set on the knowledge server)
  Chime.kt       the wake chime, synthesized (no audio files)
app-android/   com.codrutsoft.jav.javy. JavyService (one FGS: mic + specialUse) starts the four holders.
               MainActivity (dashboard, asks once to become the default assistant), AssistActivity (see-through
               overlay for the assist gesture / power-button hold), JavyInteractionService + session + a stub
               RecognitionService (Android's assistant role needs them), ListenTileService (Quick Settings tile).
app-desktop/   One process with all four modules. Tray icon (open, Listening ✓, quit), dashboard window (closing it
               keeps Jav running in the tray), transparent always-on-top overlay at the top right that appears while
               Jav listens / thinks / answers.
```

## Commands
```bash
./gradlew :app-desktop:runJavy                    # PC (builds Whisper + llama.cpp in their repos first)
java -Djava.library.path=../Jav-VPU/app-desktop/build/native:../Jav-Brain/app-desktop/build/native \
     -cp "$(./gradlew -q :app-desktop:printClasspath | tail -1)" jav.javy.desktop.MainKt --render-png /tmp/j.png --say "Jav, hi"
./gradlew :app-android:assembleDebug              # ~250 MB (Whisper model 148 MB, ONNX runtime 36 MB)
./gradlew :app-android:pushModel                  # the phone's LLM into Javy's model folder
```
PC settings: `~/.config/javy/{javy,va,vpu,brain}.json`, seeded on first start from the standalone modules' configs.
Models are read from the module repos (`--jav <dir>`, default `..`).

## Decisions
- Listening on/off (owner): one setting, three switches (app pill, Android Quick Settings tile + notification
  action, PC tray). Off stops voice activation's audio loop (mic released); tapping the blob / the assist gesture
  still opens one session.
- Wake chime (owner): a soft crystal arpeggio on every wake, on by default, switch in Settings.
- Theme colour tints the blob (palette around it). Wake words: only trained models can be picked
  (`VaConfig.disabledWakeWords`); the last one can't be switched off. Gender only changes how Jav talks about itself.
- Faster finals (owner): VPU `fastFinals`, off by default, in Javy's Settings and the standalone VPU's.
- Default assistant: Android's role prompt where allowed, else its "Digital assistant app" settings. The session
  opens AssistActivity and hides itself.
