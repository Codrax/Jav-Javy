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
- Device identities: phone = app storage (copied from the standalone apps on first install); PC = the brain's link in
  `~/.config/jav-brain`, device control in Javy's own `~/.config/javy/dcm/` (owner: the standalone Jav-DCM keeps
  its dcm.conf in the folder it runs from, for devices without Javy: the desktop DCM is a CLI, UI only on Android). Javy
  never touches the CLI's files; its device control has its own identity, registered by Save & connect (the password popup). It
  always dials the brain's proxy (a stale
  `proxy_host` typo once kept it off the proxy while it looked like it worked: actions ran in-process).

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
app-desktop/   One process with all four modules, no main window (owner's call). The overlay (blob, your words, the
               answer, a type box) at the top right is Jav on the PC: an override-redirect surface (AWT POPUP type on
               X11/XWayland), so no frame, no taskbar / Alt+Tab entry, never focused by itself, exactly as tall as its
               content. Settings window (Settings with Customize one tap away) only on --settings, tray → Settings, or
               "Jav, open your settings" (the brain's app.settings). Tray: click = talk, double click = listening on/off (TrayClicks); menu = Talk, Settings,
               About, Quit. Icon: a mic filled with colour waves on white, grey with a red slash when not listening (MicIcon.kt).
               The tray is a native StatusNotifierItem + dbusmenu over D-Bus (SniTray.kt, dbus-java): AWT's XEmbed tray
               only reaches KDE through xembedsniproxy (white background, menu never opens). AWT tray on Windows.
               One Javy per user (SingleInstance.kt, a Unix socket in XDG_RUNTIME_DIR): a second start hands over its
               options (--settings, --wake, --say, --quit; none = start listening, owner) and exits. The menu entry runs plain `javy`.
```

## Commands
```bash
./gradlew :app-desktop:run                         # PC (builds Whisper + llama.cpp in their repos first)
java -Djava.library.path=../Jav-VPU/app-desktop/build/native:../Jav-Brain/app-desktop/build/native \
     -cp "$(./gradlew -q :app-desktop:printClasspath | tail -1)" jav.javy.desktop.MainKt --render-png /tmp/j.png --say "Jav, hi"
./gradlew :app-android:assembleDebug              # ~250 MB (Whisper model 148 MB, ONNX runtime 36 MB)
./gradlew :app-android:pushModel                  # the phone's LLM into Javy's model folder
```
Installed PC app (owner: ~/.local/share/javy/app, "the right place, no longer Documents"; `javy` in ~/.local/bin; Linux only for now, Windows skipped): build `:app-desktop:createDistributable`
(in a scratch copy while a Javy runs: it rebuilds the modules' jars), then `scripts/install-linux.sh [target] [built app]`:
the app (own Java runtime; libjavwhisper/libjavllama in `$APPDIR/resources`, built for this CPU) + `data/` (models hard-linked
from the repos: wake words, Whisper base / base.en q8, Kokoro, the brain model in use + its mmproj; Models-page downloads land
there) + `~/.local/share/applications/javy.desktop` and the hicolor icon (`javy --icon <png>`). Re-running updates the app and
keeps data/. Same `~/.config/javy` as the dev run; only one Javy runs at a time (the menu entry hands over to a running one).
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
- "Open your settings" by voice: Javy adds `app.settings` to the brain's own device (`Supervisor.appActions`):
  the PC opens the settings window, the phone MainActivity on the Settings page.
- "Close yourself" by voice: `app.quit` (the brain only lets it through for words about Jav itself: "close kcalc"
  made the 4B quit Javy). PC exits after 2.5 s, the phone stops its service and process.
- Proxy certificate (owner): Javy never trusts an unknown or changed proxy certificate silently. The brain runs in
  ask-first mode (CapClient.askTrust → ProxyTrust): the connection is refused (nothing sent), a large warning shows
  the fingerprint(s) (PC: its own always-on-top window; phone: a dialog + a high-priority notification), "Trust"
  pins it (capFingerprint) and reconnects. The device link (pairing key, HMAC) was already safe against this.
- Closing the phone's overlay yourself (tap outside, Back) cancels: `Javy.cancel()` → `Supervisor.cancel()` (stops the
  turn's job, native generation stops at the next token, queued input dropped, the session ignored) + VA `end()`.
  The idle auto-close doesn't cancel. What already ran stays done.
- A new wake clears the screen: only turns started after the last wake are shown (`Javy.wokeAt`).
- "Type to Jav" box: a switch, default off on the phone and on on the PC. The wake chime peaks around −20 dBFS.
- Phone: "Open on wake word" (default on) brings up AssistActivity when Jav wakes, through
  VoiceInteractionService.showSession (only the default assistant may open a screen from the background). The overlay
  animates itself (scrim fade, theme-colour glow, panel springs up; reversed on close; system animation off).
- App icon (owner's pick after several rounds): a microphone whose head holds layered colour waves (blue, teal,
  coral, violet, pink) on white; MicIcon.kt draws it for the tray, the PC windows and, generated with
  `app-desktop --icons app-android/src/main/res`, the launcher (adaptive: white background + mic + monochrome).
- Default assistant: Android's role prompt where allowed, else its "Digital assistant app" settings. The session
  opens AssistActivity and hides itself.
- Wake sounds (owner: too loud, more muffled; a picker): Crystal (the first one), Bells (default), Kalimba, Bloom,
  Drop. Synthesized in Chime.kt, low-passed, peaks −22 to −26 dBFS.
- Quiet timer (owner): the listening pill shows the countdown itself (m:ss, h:mm:ss) in place of Listening; holding it
  opens 5 min … 1 day (`QUIET_CHOICES`), the PC tray has the same as "Stop listening for" (SniTray submenus); one tray
  click while quiet ends the timer. The brain turns a mute with a time said into app.quiet (up to 1440 min).
- "Be quiet for N minutes" (brain action app.quiet {minutes}): listening paused (`Javy.quietUntil`, the setting stays
  on), a countdown on the listening pill, the overlay hint, the phone notification (chronometer) and the tray tooltip;
  the pill / tile / tray / notification end it early. "Mute" (app.mute): listening off, no timer (owner).
- Tray clicks (TrayClicks): one click = talk (wake), double click = listening on/off; menu starts with Talk.
- Phone bars are see-through (owner): the home gradient runs under the status bar; other pages pad themselves
  (safeDrawingPadding inside JavyApp). Choice rows scroll sideways. Facts editor 440 dp tall (owner: 2x).
- Settings texts: short, no hand-holding (owner).
- Speech recognition has its own processor dropdown on the phone (auto / npu / cpu), apart from the brain's.
- One Javy on the PC, for real: SingleInstance takes a lock file first thing (before the models load). Two Javys
  started in the same second both ran (owner's `:app-desktop:run` + a restart), two voice activations fed one VPU,
  every request was handled twice and the owner's brother got called four times.
- Models page (owner): Settings → Brain → Models. Recommended for the device on top, then alternatives, then Custom
  (developer "Download from URL"). Download / delete icons, progress, tap an installed one to use it (brain reloads).
  The checkmark follows the file actually loaded. `JavyPlatform.models` (jav.brain.ModelStore): PC = Jav-Brain/models,
  phone = the brain's model folder, NPU catalog when libggml-htp-v73.so is in the APK.
- Proxy status (owner): Jav, Device control, Knowledge and Workflows, each a lime circle with a check cut out or a red one with an ✗.
  Knowledge = a connected proxy device with the `knowledge` capability.
- Cancel by tapping (owner): while Jav works, the first tap on the blob turns it red ("Tap again to stop"), a second
  within 3 s calls `Javy.cancel()`. Idle: a tap is talk.
- Search pictures (owner): a row of circles under the answer; a tap downloads the full picture to a temp folder
  (PC: tmpdir/jav-pictures, phone: cache/pictures via FileProvider `<app id>.pictures`; cleared on start) and opens it
  in the image viewer (xdg-open / ACTION_VIEW). `Pictures` hooks are set per platform (decode, open).
- Screenshots leave Jav out: DCM's `OwnWindows.hide` hides the PC overlay / makes AssistActivity transparent around a capture.
- Free memory when idle: Never / 10 / 30 / 60 min, applies to both the brain's and the VPU's model at once.
- Interrupt (owner): Anytime / On keyword (default) / Never, the brain's `interrupt`, applied without a restart.
- Overlay on wake (owner): shows over the lock screen and a voice wake turns the screen on (the phone stays locked;
  settings and other apps still ask for the unlock). If showSession doesn't bring it up within 1.5 s (it reports
  success even when nothing shows, e.g. while Android rebinds the assistant after an update), Javy opens it directly
  (allowed with "display over other apps"). Each path is logged under the tag "Javy".
- PC popup (owner): no background; one soft black drifting shadow under the blob, the hint and the words (no text
  shadow), fading out at the window's edge; the answer and the type box are white cards (14 dp, shadow); the type box
  shows once the answer is done.
- Interrupt also has "Add information". Spoken languages: a menu of ticks (VPU `language` list; the model changes
  between base.en and multilingual, the VPU restarts). Wake referee input: `LastInput.kt` (PC, Wayland idle notifier
  of its own: KDE has no GetSessionIdleTime) and `LastTouch.kt` (phone). PC popup: 24 dp around the shadow (440 dp wide).
- UI language (owner: only Javy, not the module apps): `Strings.kt` (`tr("English text")`, `{0}` placeholders), tables in
  `Translations.kt` (Romanian) and `TranslationsMore.kt` (German, Spanish, French, Italian, Portuguese); a missing key shows
  the English. A new language: its table, a line in `Strings.languages` + `tables`, and `locales_config.xml`. Android: only Android's app info → Language (owner: no row in Javy's
  Settings) (`locales_config.xml`, LocaleManager; `AppLanguage.kt`
  keeps both in step, synced when an activity starts); PC: the system's language. Section / SwitchRow / Choice / Screen titles translate themselves.
- Unload now (Settings → Free memory when idle, and the PC tray): `Javy.unloadNow()` frees the brain's model and Whisper.
- PC popup animations are tweens, never springs (`SafeTween`): the popup resizes its window mid-frame and Compose Desktop
  then handed a spring an earlier frame time → "AnimationVector cannot contain a NaN", the popup died. All of them, the answer
  card's slide and the blob's drag-back too (the card's default slideOutVertically spring killed it again, 2026-12-28).
- Suggestion pills (owner): under a finished answer, the last thing in the card's scroll (outside it they got squashed on the phone): links
  with a link icon (site address, or a found file / folder opened on its device), then short replies that send themselves
  as typed input (`Javy.useSuggestion`). Copy (copy icon, "Copied" after a tap) and Save as file (`JavyPlatform.saveTextFile`: PC
  FileDialog SAVE in ~/Downloads, phone CreateDocument from the screen in front, overlay too) for generated values. Customize → Javy → Suggestion pills (the brain's `suggestions`, no restart; owner).
- Permissions (owner): Settings → Allowed on this device has a Disable / Ask / Enable select per capability, and per
  action when you open one (DCM levels). Ask: `ActionConfirm` (one popup at a time) → PC: its own always-on-top window;
  phone: a dialog in MainActivity / AssistActivity + a high-priority notification that opens Javy. Labels (owner):
  "Voice: N %", "Enable typing box". Cancel-armed blob: a dark red (0xFF8E1018), apart from the theme's red.
- PC popup typing (owner: "can't type"): KWin never gives the keyboard to the override-redirect popup, so a click on its type
  box opens `TypingWindow`, a small UTILITY dialog exactly over the box (bounds from `JavyPanel.typeElsewhere`), owned
  by the popup: KWin focuses it and marks it transient, and Polonium doesn't tile transient windows (the free-standing
  window got tiled). Enter sends, Esc / focus lost closes it. The popup stays stacked above it (override-redirect), so its own box isn't drawn while
  the typing window is open (`typingElsewhere`), or the typing was hidden under it (owner).
- Release signing (owner): local.properties `javy.signing=<path>/keystore.properties` (storeFile, storePassword, keyAlias,
  keyPassword; the key lives outside the repo, in the owner's synced Signing Keys folder). Missing = the debug key. A release
  APK can't update an installed debug one (other signature): uninstall first.
- Manage clients (owner): Settings → Proxy → Manage clients (`ProxyClients.kt`): the proxy's password (held only while the
  dialog is open, `jav.brain.ProxyAdmin`), then every device in cap.conf (online dot, platform, "this device"), remove (a
  confirm), add from a pasted pairing block. Needs a proxy with `DELETE /clients/<uuid>` (Jav-CAP after 0.1.4).
- Workflows (owner): `Workflows.kt`, Page.WORKFLOWS: a big row under Customize in Settings (PC, owner); the phone
  has bottom tabs instead of the home screen's icons (owner): Home, Workflows, Customize, Settings (`JavyApp(tabs = true)`,
  `JavyTabs`; no back arrows there, Back goes home). Landscape / tablets (window wider than tall, or ≥ 840 dp): the tabs become a rail at the
  left (`JavyRail`, owner); the home blob shrinks on short screens (110 / 160 / 240 dp). A list (run = sends "Run workflow X" to the brain, rename, duplicate, export to ~/Downloads with this device's
  own device control, delete with a confirm, Import: a file picked with `JavyPlatform.pickTextFile`, PC file dialog / Android's picker) and an editor (name; steps in order with up / down; "+" adds In words / Device
  action (action typed or picked from every device with capabilities and this Jav's own: calculate, weather, wait…, a device menu whose first entry is "The device I ask on", one box
  per parameter from the brain's ActionHints) / IF … THEN). Saved with workflows.set on the Jav-Workflows server. A run shows each step numbered in the answer card (`Step.label`).
- Global shortcuts (owner: PC, Settings → Shortcuts, Talk and Type, none by default; `GlobalShortcuts.kt`, `ShortcutsSettings.kt`):
  KDE = KGlobalAccel over D-Bus (component "javy", setShortcut flags SetPresent|NoAutoloading, presses come back as
  globalShortcutPressed); GNOME = custom keybindings via gsettings running `javy --wake` / `javy --type` (untested). Type
  opens the typing box under the popup (`typeRequests`). Both actions always registered on KDE (owner: its settings
  listed only Talk); one empty in Javy keeps the key KDE's settings give it (SetPresent without NoAutoloading), Clear
  forces none. Talk toggles: while Jav listens, works or speaks (`Javy.busy`) it cancels. Start the installed PC Javy from the user's session (app menu,
  or `systemd-run --user`), not from a tool's shell: started from Claude's shell it got that environment and the type box
  closed at once.
- Allow buttons: `SpecialAccess.requestFor` asks for that capability's own permissions; denied twice → app info.

- Logs (owner): Settings → View logs (`Logs.kt`, Page.LOGS): the in-memory logs of voice activation, speech, the brain
  and device control merged, newest first, filter by module, debug lines optional, Copy. Maximum steps per request (owner: 15 by
  default, a ceiling only): Settings → Maximum steps per request (the brain's `maxSteps`). Wake chime, typing box, open on wake
  and blob position live in Customize (owner); no Listening switch in the pages (pill, tile and tray have it).
- Background jobs (owner): a download's progress bar in the answer card (`JobBar`, from `Javy.jobs` for `Turn.jobs`); when
  a job ends the brain makes a turn of its own and Javy comes back on screen (`Javy.reactivated`: PC popup shown, phone
  overlay through `onWake`, no chime).
- Workflows page (owner): a spinner while it loads; the last list read is kept (`JavySettings.workflowCache`) and shown at once.
  The Workflows tab / row / home icon hide when no workflows server is linked AND that cache is empty (`Javy.workflowsShown`).
- No proxy (owner): Customize edits the brain's local personality and facts (`Supervisor.localKnowledge`).
- **Linux installer** (owner: "detect PC specs & distro, install all dependencies, compile it, install it for the current user"):
  `installer/install.sh` + `uninstall.sh` + README.txt, packed by `scripts/pack-installer.sh` into
  build/javy-installer-linux.tar.gz. apt / pacman / dnf / zypper (sudo only there; GPU and device-control packages best-effort),
  JDK 21 (installed even next to a newer one: Gradle's daemon needs it; without a distro package Gradle downloads it from the
  URLs in gradle/gradle-daemon-jvm.properties, made by `updateDaemonJvm`), repos side by side in ~/.local/share/javy/src (JAVY_REPOS overrides the clone base), models
  (2B or 4B by RAM), `-Pjav.desktopOnly=true` (every module's settings leave out the Android modules: no SDK / NDK needed),
  then install-linux.sh into ~/.local/share/javy/app (JAVY_MODEL = the installer's pick). Tested on CachyOS from local clones
  (Vulkan build, ~3 min); not on the other distros. `--quit` / uninstall close *any* running Javy of the user (one per user).
- Workflows auto-run (owner): the list has a search box and pills (Enabled / Disabled = runs by itself or not, one per
  Jav = set to run there); rows say the schedule in words and the Javs. The editor has Runs on (Jav pills, none = any by
  hand, none by itself) and Runs by itself (Off / At times / When Jav starts / When I come back; at times: words read like
  the brain does, or the picker: every N minutes / every N hours / days + times / custom cron) (`WorkflowAuto.kt`). A
  scheduled run brings Javy on screen like a background job.
- Model pages (owner: "separate pages, the brain models, image models and the whisper models. It's all too crammed"):
  Settings → Brain → Brain models (Page.MODELS) and Image models (Page.IMAGE_MODELS, only when the catalog has vision
  files), Speech recognition → Speech models (Page.SPEECH_MODELS, `JavyPlatform.speechModels`: the Whisper files on the
  device; a tap sets VpuConfig.model, the next sentence loads it). `PageRow` is the row that opens a page.
- install-linux.sh links every Whisper model in Jav-VPU/models/whisper and copies libjavwhisper / libjavllama from the
  repos' build/native when the built app has none (a `-x :app-desktop:buildNative` build: speech didn't load).
- Installer brain choice (owner: "maybe I'll use the laptop with the offload feature, and only voice is local"): install.sh
  asks 4B / 2B / None (suggested by RAM; `--model 2b|4b|none`, `--yes` takes the suggestion). None = no model download, a
  CPU build unless a GPU one is asked for, `JAVY_MODEL=none` for install-linux.sh, and on a first install brain.json starts
  with Proxy Offload on.
- **Voice notes** (owner, 2026-12-27: "tell it to start recording … Documents/Voice Notes on pc and on android in Recordings/Voice
  Notes, you can specify another folder … stop recording at any point … not multiple recordings at once … another jav … a .voicediscard
  … transcribing an audio file … with timestamps … background process with a progressbar … play = open it as a normal file"):
  `VoiceNotes.kt` (`VoiceNotes`, `VoiceCapability` = device-control capability `voice`: record {folder?} / stop / discard / status /
  transcribe {path?, to?} / transcribestatus / transcribecancel; PC adds it to `desktopCapabilities()`, the phone through
  `DcmHolder.extraCapabilities`). Recorded from voice activation's own mic stream (`VoiceActivationEngine.audioTap`), so the wake
  word still works ("Jav, stop recording"); 16 kHz mono WAV "Voice note <date> <time>.wav". No mic (listening off / quiet) = refused;
  the mic gone for 3 s mid-note = saved and stopped. Discard deletes the note being recorded, else the last saved one. Transcribing:
  30 s pieces through `VpuEngine.transcribePiece` (live speech goes in between), "[mm:ss] text" lines in a .txt with the audio's name
  beside it (owner), or in `to`; WAV read by `Wav`, other formats by `JavyPlatform.decodeAudio` (PC ffmpeg when installed, phone
  MediaCodec). Widgets (`RecordingBar`: blinking red dot, title, the time running; transcriptions use `JobBar`). Notifications
  (`JavyPlatform.voiceNotices`): PC `VoiceNoteNotes` (notify-send, Stop button via --wait, a progress one per transcription), phone
  `VoiceNoteNotifications` (chronometer + Stop → JavyService ACTION_STOP_RECORDING, progress). Other Javs reach it through the proxy
  like any device action.
- **What Jav can do** (owner: "a page showing all local capabilities of javy, like the big buttons … on the phone too … an icon, a
  title … a description … a minimized panel … example prompts … when you click one it goes to the home screen and runs it"):
  `Abilities.kt` (`ABILITIES`, `AbilitiesScreen`, Page.ABILITIES), a big row under Workflows in Settings (PC and phone). Cards
  open to English example prompts (that's what Jav hears); a tap sends it as typed input and goes home (the PC popup shows it).
  A feature whose actions (`needs`) no linked device or this Jav has is listed under "Not set up here".
- Voice notes as **m4a** (owner: "why are the voice notes wav, try to use m4a or at least mp3"): recorded as WAV (written straight
  from the mic stream), converted at stop by `JavyPlatform.encodeAudio` (PC: ffmpeg AAC 64k, else libmp3lame; phone: MediaCodec AAC
  48k + MediaMuxer, `AudioEncode`), the WAV deleted; no encoder = the WAV stays. Transcribing reads either.
- Settings → **Clear the conversation after** (owner): Never / 10 min / 30 min / 1 h / 2 h / 5 h / 1 day (the brain's `forgetAfterMin`).
- "The latest voice note" (owner: "transcribe my latest voice note" after a restart said there were none): `VoiceNotes.lastNote` is the
  note saved this run, else the newest audio file in the voice notes folder. Discard only takes this run's note or one from the last 30 min.
- **Installer updates redo only what changed** (owner: "does the install.sh re-compile it every time? … pretty slow … on my laptop";
  "keep a cache in a folder ignored by .gitignore"): stamps in `$SRC/Jav-Javy/.install-cache/` (gitignored): `native` (llama.cpp /
  whisper.cpp commits, the Brain / VPU native folders and app-desktop build files, Vulkan, CPU + flags, compiler, cmake), `build` (every
  repo's HEAD + native), `installed` (build + model + app folder + browser). Same native stamp and libraries there = built with
  `-x :app-desktop:buildNative` (install-linux.sh takes the kept libraries); same build stamp = no compile; same install stamp =
  "Javy is up to date", the running Javy isn't touched. Gradle runs with `--build-cache` and the repos' build/ folders stay, so only
  changed modules recompile. Tested with a stand-in gradlew (first / again / module / llama.cpp / GPU off / again).
- **Advanced settings** (owner, 2026-12-27: "a sub menu … above the logs panel"): Page.ADVANCED (`Extras.kt` AdvancedScreen):
  signature switches (SMS, chat, email), Proxy Offload (moved from Settings), OpenStreetMap sign-in (Sign in only: Jav's own OSM app, the browser comes back to the brain's /osm; a pasted code works too
  ). Volume and Location moved to Customize. The version (`JavyPlatform.version`) at the bottom of Settings.
- **The + button** (owner): Files, Photos & videos, Camera (phone camera app / PC webcam with ffmpeg), Screenshot (DCM), Text (only
  when the type box is off: shows it for once, `typeBoxTemp`), Audio, Location (DCM location.get). Type box off = only the circle +.
  Picked files: PC stays where it is, phone copied to cache/attachments (`PickActivity`). Chips above the box, in the turn's card.
- Answer card: a weather icon (`WeatherBadge`), places on an OSM tile map with numbered pins and pills (`PlacesView`; tap = "Tell me
  more about X"), a Navigate pill (phone geo: intent, PC openstreetmap.org directions). The card gives way when the screen is full
  (the type box got squished on the phone) and the box has a min height.
- Waiting for the owner: `AuthorizationBanner` (shield, coloured) in the panel while an Ask popup, the OSM popup or a proxy trust
  question is open; the PC popups re-assert always-on-top and raise themselves for ~3 s (`onTop`).
- The PC typing window has the + too (`Javy.attachOpen` is shared; its choices show in the popup).
- **Fast simple tasks** (owner): Settings → Fast simple tasks (English), above Advanced: All on / All off, the list of the brain's
  `FastTasks.CATEGORIES` with what you may say. Default on on the phone and on low-end PCs (`JavyPlatform.lowEnd`: ≤ 4 cores or
  < 8 GB), off elsewhere.
- Workflows on / off (owner: "invisible to Jav and they won't auto run"): a switch on each row (`workflows.enable`), greyed and not
  runnable when off, a "Switched off" filter pill; Javy lists and opens them with `all: true`.
- The overlay and the conversation (owner): leaving the screen (Home, another app, an app Jav opened, screen off) closes the
  overlay and stops the talk: `Javy.detach(speak = false)`: no more listening, nothing more said, the request's actions finish.
  Javy's own pickers don't count (`Visible.picking`). Only the home screen keeps talking when it's left. The orbs swiped back to
  their edge (up at the top, down at the bottom; the PC popup: up) put it away and let Jav finish out loud, not listening
  (`detach(speak = true)`). A tap on the orbs while busy waits 0.5 s (a double tap
  = cancel). One tap while the owner is talking (words heard) = "done talking": `Javy.doneTalking()` → VA `doneTalking`, the
  utterance ends now. Otherwise one tap = the same as the swipe, the overlay stays ("Not listening until I'm done · tap again to
  stop"); a tap once red cancels. A power-button hold / wake on Javy's home screen (`Visible.home`) wakes there, no overlay.
- **Branding and support** (owner): Settings starts with "Javy, by" + the Codrut Software logo (`Support.kt` `BrandBanner`; the
  white-letter variant, cropped, 64-colour PNG embedded as base64, decoded by `Pictures.decode`). Under it "Developed by Codrut
  Petculescu" and link pills on the left (Website blue, Contact green, Email me orange, Support me pink, each with an icon). After 3 days of use
  (`JavySettings.firstUsedAt`, set on first run) a support banner in Settings (red heart, the ask, "Support me" pill →
  https://go.codrutsoft.com/donate, an X); the phone's home also shows it as the answer card (pills: Support / Not now) while
  nothing is answered. Schedule (`supportNextAt`): X / Not now = the phone asks again on an open 20 h later, the PC in a random
  7–14 days; the support pill = 30 days. The phone's overlay shows the same card while it's due, from the wake (while you talk)
  until the answer's card appears. The card's "Not now" is its own (`supportCardNextAt`): Settings' banner stays.
- **Developer page** (owner): 5 taps on the version at the bottom of Settings ("3 more taps…", "2…", "1…", "You're a developer" as
  Android toasts, `JavyPlatform.toast`; nothing shown on the PC; `JavySettings.developer`) → a row under View logs → Page.DEVELOPER (`Developer.kt`): show the support banner on the next open /
  reset the 3 days, run any action by hand (device + action from the brain's devices and this Jav, JSON args prefilled from
  `ActionHints.stringArgs`; `Supervisor.runByHand`, levels and confirmations apply), one-tap ai.tell to each online Jav, the proxy's
  devices and clients (online dot, platform, actions), the modules' state (Wake / Cancel / Copy), and a switch-off button.
- Waking by hand (orbs, power button, tray Talk) while Jav still speaks stops its voice first (`Javy.wake` → `Supervisor.stopSpeaking`
  + output stop; owner). The phone's support card leaves for good on the first wake after the home screen opened (`wokeAt`).
- Alarms (owner, 2026-12-28): the phone's device control has `alarm` (view / create / edit / delete, delete Ask; Jav-DCM Alarms.kt).
  Settings → Allowed on this device greys out an action the phone can't do, with why (`CapabilityInfo.unavailableActions`,
  "Not possible here: …"); the brain never sees it.
- Timers, stopwatch, world clock (owner, 2026-12-28): device control's `timer` / `stopwatch`, the brain's `time.in`; cards on What Jav
  can do ("Alarms, timers and stopwatch", "World clock") and fast-task switches.
- Customize → Volume (owner, 2026-12-28): the voice and the activation sound (`JavySettings.chimeVolume`, `Chime.scaled`) both go to
  150 %; past 100 % the slider's bar, thumb and that part of the track are red-orange (`BoostSlider`). "Music while Jav talks":
  Leave it / Lower the volume / Mute / Pause (Jav-Output `OutputConfig.music`, `MusicControl`: PC = pactl on other apps'
  streams + playerctl pause; phone = audio focus, no Mute there). Settings → Voice → Microphone (phone): Auto / Earbuds too /
  Phone (Jav-VPU-VoiceActivation `VaConfig.mic`). Reply text (answer, step labels and updates) is selectable (SelectionContainer).
- **Wake word training** (owner, 2026-12-28: "a wizard in which you train it to hear the wake word on your voice, like in bixby … say
  like 10 phrases"): Customize → Wake words → Train them on your voice (Page.WAKE_TRAINING, `WakeTraining.kt`). Pick a word, 10
  prompts (normal, quieter, "Hey …", with a request, arm's length, quick, slow, turned away, louder, normal); waking is paused (every
  word disabled in the running config only), each try's peak score is kept (until speech then 0.9 s of quiet, at most 7 s), and
  `WakeCalibration` sets that word's threshold (`VaConfig.trainedThresholds`, saved only on Save; "Forget the training"). Words
  trained this way ignore the sensitivity slider, which now sets every other word (it used to move "jav" only).
- **Settings search** (owner, 2026-12-28: "a search feature on phone and pc for all these features, when you click a search result, it takes
  you to the page, scrolls and highlights the item"): the box at the top of Settings (phone tab and PC window; while typing the results
  stand in for the page). `Find.kt`: `ENTRIES` (English titles, page, section, search words, phone / PC only) + every fast-task category
  + every What Jav can do card; matched accent-free on the title, its translation, the section, the page and the words. A tap sets
  `Find.target` and opens the page; the `Findable` with that key (Section, SwitchRow and PageRow are Findable by their title; sliders,
  choices and buttons are wrapped by hand) scrolls itself into view and glows in the theme colour for ~3 s. The fast-task list and an
  ability card open themselves for their result. A new setting needs its line in `ENTRIES` (and a Findable when it isn't a Section /
  SwitchRow / PageRow).
- Training, stricter (owner, 2026-12-28: "training still leaves a few failures, make it better"): the line is the lowest heard try
  less 0.07 (it was the second-lowest less 0.05), and a weak try (barely heard, or under half the others' middle) is asked again
  up to twice, the best of them counting (`WakeCalibration.weak`).
