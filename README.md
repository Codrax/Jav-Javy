# Javy

Jav, the local-first voice assistant, as one app: voice activation, speech recognition, the brain and device control
together, on Android and on the PC. The modules live in their own repos next to this one (`../Jav-*`).

- **Phone:** a home screen with the blob, your words live and Jav's answer; Settings and Customize; becomes your
  default assistant (power-button hold opens Jav over any app); Quick Settings tile to switch listening on or off.
- **PC:** a tray icon, a dashboard window, and a see-through blob at the top right whenever Jav listens or answers.

```bash
./gradlew :app-desktop:runJavy
./gradlew :app-android:installDebug :app-android:pushModel
```
See CLAUDE.md for how it's put together.
