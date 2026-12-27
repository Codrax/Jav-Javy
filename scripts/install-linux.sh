#!/usr/bin/env bash
# Installs the PC Javy built by `./gradlew :app-desktop:createDistributable` where a user's apps go (owner: "the right
# place, no longer Documents"): ~/.local/share/javy/app (the installer's place too), `javy` in ~/.local/bin, and the app menu. The models go into <target>/data as hard links to the repos' copies (no extra disk space; the installed app
# keeps working without the repos), or copies when the target is on another filesystem. Re-run it to update: data/ stays.
#
#   scripts/install-linux.sh [target] [built app folder]
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"        # Jav-Javy
jav="$(cd "$here/.." && pwd)"                    # the folder with the module repos
target="${1:-${XDG_DATA_HOME:-$HOME/.local/share}/javy/app}"
built="${2:-$here/app-desktop/build/compose/binaries/main/app/javy}"
[ -x "$built/bin/javy" ] || { echo "No built app at $built (run ./gradlew :app-desktop:createDistributable)"; exit 1; }

mkdir -p "$target/data"
# The app itself: bin/, lib/ (Java runtime, jars, native libraries). data/ is left alone.
rsync -a --delete --exclude /data "$built/" "$target/"
# Only the installed native libraries ($APPDIR/resources), not the build machine's folders.
sed -i 's|^java-options=-Djava.library.path=.*|java-options=-Djava.library.path=$APPDIR/resources|' "$target/lib/app/javy.cfg"
# A build made with -x :app-desktop:buildNative carries no native libraries: take the repos' (or speech and the brain
# fail to load: "no javwhisper in java.library.path").
mkdir -p "$target/lib/app/resources"
for lib in "$jav/Jav-VPU/app-desktop/build/native/libjavwhisper.so" "$jav/Jav-Brain/app-desktop/build/native/libjavllama.so"; do
    [ -e "$target/lib/app/resources/$(basename "$lib")" ] || { [ -e "$lib" ] && cp -f "$lib" "$target/lib/app/resources/"; } || true
done

link() {   # link <source> <dest>: a hard link, else a copy; skips what's missing
    local src="$1" dst="$2"
    [ -e "$src" ] || { echo "  (missing, skipped: $src)"; return 0; }
    mkdir -p "$(dirname "$dst")"
    if [ -d "$src" ]; then cp -al "$src/." "$dst/" 2>/dev/null || cp -a "$src/." "$dst/"
    else ln -f "$src" "$dst" 2>/dev/null || cp -f "$src" "$dst"; fi
}
d="$target/data"
link "$jav/Jav-VPU-VoiceActivation/models"                     "$d/Jav-VPU-VoiceActivation/models"
# Every Whisper model in the repo (Settings → Speech models picks one; hard links cost no space).
for w in "$jav"/Jav-VPU/models/whisper/ggml-*.bin; do
    case "$w" in *for-tests*) continue ;; esac
    [ -e "$w" ] && link "$w" "$d/Jav-VPU/models/whisper/$(basename "$w")"
done
link "$jav/Jav-Output/models/kokoro-int8-multi-lang-v1_0"      "$d/Jav-Output/models/kokoro-int8-multi-lang-v1_0"
# The headless Chromium the brain reads hard pages with (Jav-Brain/scripts/fetch-chromium.sh), when fetched.
[ -d "$jav/Jav-Brain/chromium" ] && link "$jav/Jav-Brain/chromium" "$d/Jav-Brain/chromium"
# The brain: the model in use (and its image model); others download from Settings → Brain → Models into data/.
# JAVY_MODEL (the installer's pick), else the one in Settings, else the 4B or the 2B, whichever is there.
model="${JAVY_MODEL:-$(python3 -c 'import json,os; print(json.load(open(os.path.expanduser("~/.config/javy/brain.json")))["model"]["path"])' 2>/dev/null || true)}"
if [ -z "$model" ]; then
    model=llm/Qwen3.5-4B-Q4_K_M.gguf
    [ -e "$jav/Jav-Brain/models/$model" ] || model=llm/Qwen3.5-2B-Q4_K_M.gguf
fi
if [ "$model" != none ]; then   # none = Proxy Offload only, no model on this PC (the installer's choice)
    link "$jav/Jav-Brain/models/$model"                             "$d/Jav-Brain/models/$model"
    fam="$(basename "$model" | sed -E 's/-Q[0-9].*//')"
    for mm in "$jav/Jav-Brain/models/$(dirname "$model")/$fam"-mmproj*.gguf; do
        [ -e "$mm" ] && link "$mm" "$d/Jav-Brain/models/$(dirname "$model")/$(basename "$mm")"
    done
fi

# The app menu: an icon (MicIcon, drawn by Javy itself) and a desktop entry.
icons="${XDG_DATA_HOME:-$HOME/.local/share}/icons/hicolor/512x512/apps"
apps="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
mkdir -p "$icons" "$apps"
"$target/bin/javy" --icon "$icons/javy.png"
cat > "$apps/javy.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Javy
GenericName=Voice assistant
Comment=Jav, your local-first voice assistant
Exec="$target/bin/javy" --settings
Icon=javy
Terminal=false
Categories=Utility;Accessibility;
Keywords=Jav;voice;assistant;
StartupWMClass=jav-javy-desktop-MainKt
Actions=Talk;Type;Quit;

[Desktop Action Talk]
Name=Talk
Exec="$target/bin/javy" --wake

[Desktop Action Type]
Name=Type
Exec="$target/bin/javy" --type

[Desktop Action Quit]
Name=Quit
Exec="$target/bin/javy" --quit
EOF
# The `javy` command (javy --wake, --type, --quit …).
mkdir -p "$HOME/.local/bin"; ln -sfn "$target/bin/javy" "$HOME/.local/bin/javy"
command -v update-desktop-database >/dev/null && update-desktop-database "$apps" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q "${icons%/512x512/apps}" 2>/dev/null || true
echo "Installed to $target ($(du -sh --apparent-size "$target" | cut -f1), models hard-linked where possible)"
