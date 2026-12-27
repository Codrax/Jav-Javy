#!/usr/bin/env bash
# Javy for Linux: installs the build tools with your distro's package manager, downloads the Jav module repos and
# the models, compiles Javy on this PC (tuned to its CPU, Vulkan on the GPU when there is one) and installs it for
# you alone: ~/.local/share/javy, the app menu entry in ~/.local/share/applications, `javy` in ~/.local/bin.
# Run it again to update. uninstall.sh removes it.
#
#   ./install.sh [--yes] [--model 2b|4b|none] [--cpu] [--no-browser] [--no-deps]
set -euo pipefail

YES=0 MODEL="" CPU_ONLY=0 BROWSER=1 DEPS=1
while [ $# -gt 0 ]; do
    case "$1" in
        -y|--yes) YES=1 ;;
        --model) MODEL="${2:-}"; shift ;;
        --cpu) CPU_ONLY=1 ;;
        --no-browser) BROWSER=0 ;;
        --no-deps) DEPS=0 ;;
        -h|--help) sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; cat <<'EOF'

  --yes          don't ask before going on (sudo still asks for your password when packages are missing)
  --model 2b|4b|none  the brain's model (asked; default: 4b with 12 GB of RAM or more, else 2b). none = no model
                 here: hearing and the voice stay on this PC, the thinking runs on another Jav (Proxy Offload)
  --cpu          build without Vulkan (no GPU)
  --no-browser   skip the headless Chromium Jav reads hard web pages with (~100 MB)
  --no-deps      don't install packages (you have the build tools already)
EOF
            exit 0 ;;
        *) echo "Unknown option: $1 (see --help)"; exit 2 ;;
    esac
    shift
done

DATA="${XDG_DATA_HOME:-$HOME/.local/share}"
JAVY_HOME="${JAVY_HOME:-$DATA/javy}"
SRC="$JAVY_HOME/src"         # the module repos, side by side
APP="$JAVY_HOME/app"         # the installed app (bin/, lib/, data/ with the models)
BIN="${JAVY_BIN:-$HOME/.local/bin}"
REPOS="${JAVY_REPOS:-https://github.com/Codrax}"
MODULES=(Jav-VPU-VoiceActivation Jav-VPU Jav-Brain Jav-DCM Jav-Output Jav-Javy)

bold() { printf '\033[1m%s\033[0m\n' "$*"; }
step() { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
die()  { printf '\033[1;31mError:\033[0m %s\n' "$*" >&2; exit 1; }
ask()  { [ "$YES" = 1 ] && return 0; read -r -p "$1 [Y/n] " a </dev/tty || return 1; [[ -z "$a" || "$a" =~ ^[Yy] ]]; }
[ "$(id -u)" = 0 ] && die "run it as yourself, not as root: it installs for your user (it uses sudo only for packages)."

# ------------------------------------------------------------------------------------------------ this PC
step "Looking at this PC"
ARCH="$(uname -m)"
[ "$ARCH" = x86_64 ] || die "Javy for Linux needs an x86_64 (64-bit Intel / AMD) PC; this is $ARCH."
. /etc/os-release 2>/dev/null || true
DISTRO="${PRETTY_NAME:-${NAME:-unknown Linux}}"
FAMILY=""
for id in ${ID:-} ${ID_LIKE:-}; do
    case "$id" in
        debian|ubuntu|linuxmint|pop|elementary|zorin|kali|raspbian) FAMILY=debian ;;
        arch|cachyos|manjaro|endeavouros|garuda|artix) FAMILY=arch ;;
        fedora|rhel|centos|rocky|almalinux|nobara) FAMILY=fedora ;;
        opensuse*|suse|sles) FAMILY=suse ;;
    esac
    [ -n "$FAMILY" ] && break
done
CPU="$(sed -n 's/^model name\s*:\s*//p' /proc/cpuinfo | head -1)"
CORES="$(nproc)"
RAM_GB="$(awk '/MemTotal/ {printf "%d", $2/1048576 + 0.5}' /proc/meminfo)"
AVX2=no; grep -qw avx2 /proc/cpuinfo && AVX2=yes
GPUS=()
for v in /sys/class/drm/card*/device/vendor; do
    [ -e "$v" ] || continue
    case "$(cat "$v")" in 0x1002) GPUS+=(amd) ;; 0x10de) GPUS+=(nvidia) ;; 0x8086) GPUS+=(intel) ;; esac
done
mapfile -t GPUS < <(printf '%s\n' "${GPUS[@]}" | sort -u | sed '/^$/d')
GPU_NAME="$(command -v lspci >/dev/null && lspci 2>/dev/null | grep -Ei 'vga|3d|display' | sed -E 's/^[^ ]+ [^:]+: //; s/ \(rev [^)]*\)$//' | head -2 | paste -sd ';' - || true)"
VULKAN=1
[ "$CPU_ONLY" = 1 ] && VULKAN=0
[ ${#GPUS[@]} -eq 0 ] && VULKAN=0
# The brain's model (owner: "maybe I'll use the laptop with the offload feature, and only voice is local"): asked unless
# --model or --yes says it.
SUGGESTED=2b; [ "$RAM_GB" -ge 12 ] && SUGGESTED=4b
if [ -z "$MODEL" ] && [ "$YES" = 0 ]; then
    echo "  Memory: $RAM_GB GB. Which brain model should this PC run?"
    echo "    1) 4B  (~2.7 GB, better at follow-ups; 12 GB of RAM or more)$([ $SUGGESTED = 4b ] && echo '  [suggested]')"
    echo "    2) 2B  (~1.3 GB, faster, simpler)$([ $SUGGESTED = 2b ] && echo '  [suggested]')"
    echo "    3) None: another Jav thinks for this one through your proxy (Proxy Offload); hearing and the voice stay here"
    read -r -p "  Choose 1, 2 or 3 [$([ $SUGGESTED = 4b ] && echo 1 || echo 2)] " pick </dev/tty || pick=""
    case "$pick" in 1) MODEL=4b ;; 2) MODEL=2b ;; 3) MODEL=none ;; *) MODEL=$SUGGESTED ;; esac
fi
[ -z "$MODEL" ] && MODEL=$SUGGESTED
case "$MODEL" in
    2b|2B) MODEL_FILE=Qwen3.5-2B-Q4_K_M.gguf MODEL_REPO=Qwen3.5-2B-GGUF ;;
    4b|4B) MODEL_FILE=Qwen3.5-4B-Q4_K_M.gguf MODEL_REPO=Qwen3.5-4B-GGUF ;;
    none|NONE|offload) MODEL=none MODEL_FILE="" MODEL_REPO="" ;;
    *) die "--model is 2b, 4b or none" ;;
esac
# No model here: speech recognition (base) is quick on the CPU, so no GPU build unless asked for (fewer packages, faster build).
[ "$MODEL" = none ] && [ "$CPU_ONLY" = 0 ] && VULKAN=0

echo "  System:  $DISTRO (${FAMILY:-unknown family})"
echo "  CPU:     ${CPU:-?} ($CORES threads, AVX2: $AVX2)"
echo "  Memory:  $RAM_GB GB"
echo "  GPU:     ${GPU_NAME:-${GPUS[*]:-none found}}"
echo "  Build:   $([ "$VULKAN" = 1 ] && echo "Vulkan (GPU) + CPU" || echo "CPU only")"
echo "  Brain:   $([ "$MODEL" = none ] && echo "none here: Proxy Offload to another Jav" || echo "$MODEL_FILE")"
echo "  Into:    $JAVY_HOME  (menu entry in $DATA/applications, command in $BIN)"
[ "$AVX2" = no ] && echo "  Note: no AVX2 on this CPU: the brain will be slow without a GPU."
echo
echo "Downloads: the Jav repos + llama.cpp and whisper.cpp sources, the build tools Gradle fetches, and the models"
if [ -x "$APP/bin/javy" ] && [ -d "$SRC/Jav-Javy/.install-cache" ]; then
    echo "(an update: only what changed is downloaded and rebuilt; nothing new = done in seconds)."
else
    echo "(~$(case $MODEL in 4b) echo 3.3 ;; 2b) echo 1.8 ;; *) echo 0.5 ;; esac) GB in all). The build takes 5–20 minutes."
fi
ask "Go on?" || { echo "Nothing done."; exit 0; }

# ------------------------------------------------------------------------------------------------ packages
# Java: Gradle itself and the build both run on Java 21 (gradle/gradle-daemon-jvm.properties, jvmToolchain(21)), so a
# newer JDK alone isn't enough: the distro's JDK 21 is installed next to it. Where there is no such package, any JDK
# starts Gradle, which then downloads Java 21 itself.
find_jdk() {   # find_jdk [major version]: a JDK with the JNI headers (Gradle's own downloads count too)
    local j
    for j in "${JAVA_HOME:-}" /usr/lib/jvm/* /usr/lib64/jvm/* "${GRADLE_USER_HOME:-$HOME/.gradle}"/jdks/*; do
        [ -x "$j/bin/javac" ] && [ -f "$j/include/jni.h" ] || continue
        [ -z "${1:-}" ] || grep -qE "^JAVA_VERSION=\"$1[.\"]" "$j/release" 2>/dev/null || continue
        echo "$j"; return
    done
    return 1
}
JDK="$(find_jdk 21 || find_jdk || true)"
JAVA_PKG="" PKGS=() OPT=() VK=()
case "$FAMILY" in
    debian)
        PKGS=(git curl unzip rsync cmake build-essential pkg-config python3)
        OPT=(playerctl wl-clipboard libnotify-bin)
        VK=(libvulkan-dev glslc mesa-vulkan-drivers)
        JAVA_PKG=openjdk-21-jdk
        apt-cache show openjdk-21-jdk >/dev/null 2>&1 || JAVA_PKG=openjdk-17-jdk ;;   # Gradle then fetches Java 21 itself
    arch)
        PKGS=(git curl unzip rsync cmake base-devel python)
        OPT=(playerctl wl-clipboard libnotify)
        VK=(vulkan-headers vulkan-icd-loader shaderc)
        for g in "${GPUS[@]}"; do case "$g" in amd) VK+=(vulkan-radeon) ;; intel) VK+=(vulkan-intel) ;; esac; done
        JAVA_PKG=jdk21-openjdk ;;
    fedora)
        PKGS=(git curl unzip rsync cmake gcc-c++ make python3)
        OPT=(playerctl wl-clipboard libnotify)
        VK=(vulkan-headers vulkan-loader-devel glslc mesa-vulkan-drivers)
        JAVA_PKG=java-21-openjdk-devel ;;
    suse)
        PKGS=(git curl unzip rsync cmake gcc-c++ make python3)
        OPT=(playerctl wl-clipboard libnotify-tools)
        VK=(vulkan-devel shaderc)
        for g in "${GPUS[@]}"; do case "$g" in amd) VK+=(libvulkan_radeon) ;; intel) VK+=(libvulkan_intel) ;; esac; done
        JAVA_PKG=java-21-openjdk-devel ;;
esac
if [ -z "$JDK" ] || { [[ "$JAVA_PKG" == *21* ]] && ! find_jdk 21 >/dev/null; }; then PKGS+=("$JAVA_PKG"); fi
[ "$VULKAN" = 1 ] || VK=()   # the GPU's: tried one at a time, a missing one means a CPU build

installed() {   # the packages of $@ that are missing
    for p in "$@"; do
        case "$FAMILY" in
            debian) dpkg-query -W -f='${Status}' "$p" 2>/dev/null | grep -q "ok installed" || echo "$p" ;;
            arch)   pacman -Qq "$p" >/dev/null 2>&1 || pacman -Qqg "$p" >/dev/null 2>&1 || echo "$p" ;;
            fedora|suse) rpm -q --whatprovides "$p" >/dev/null 2>&1 || echo "$p" ;;
        esac
    done
}
if [ "$DEPS" = 1 ]; then
    step "Build tools"
    if [ -z "$FAMILY" ]; then
        echo "Unknown distro: install these yourself (or their names on your distro), then run with --no-deps:"
        echo "  git curl unzip rsync cmake a C++ compiler (g++) make python3, JDK 21"
        echo "  for the GPU: the Vulkan headers and loader + glslc (shaderc) + your GPU's Vulkan driver"
        exit 1
    fi
    mapfile -t MISSING < <(installed "${PKGS[@]}")
    mapfile -t MISSING_OPT < <(installed "${VK[@]}" "${OPT[@]}")
    if [ ${#MISSING[@]} -eq 0 ] && [ ${#MISSING_OPT[@]} -eq 0 ]; then echo "All there."
    else
        echo "To install: ${MISSING[*]} ${MISSING_OPT[*]}"
        [ ${#MISSING_OPT[@]} -gt 0 ] && echo "  (for the GPU and device control, skipped if your distro lacks one: ${MISSING_OPT[*]})"
        ask "Install them now with sudo?" || die "Javy can't be built without them."
        [ ${#MISSING[@]} -gt 0 ] && case "$FAMILY" in
            debian) sudo apt-get update && sudo apt-get install -y "${MISSING[@]}" ;;
            arch)   sudo pacman -S --needed --noconfirm "${MISSING[@]}" ;;
            fedora) sudo dnf install -y "${MISSING[@]}" ;;
            suse)   sudo zypper --non-interactive install "${MISSING[@]}" ;;
        esac
        # Optional ones one at a time: a name a distro doesn't have doesn't stop the install.
        for p in "${MISSING_OPT[@]}"; do
            case "$FAMILY" in
                debian) sudo apt-get install -y "$p" ;; arch) sudo pacman -S --needed --noconfirm "$p" ;;
                fedora) sudo dnf install -y "$p" ;; suse) sudo zypper --non-interactive install "$p" ;;
            esac || echo "  (couldn't install $p: skipped)"
        done
    fi
fi
for t in git curl unzip rsync cmake make; do command -v "$t" >/dev/null || die "$t is missing."; done
JDK="$(find_jdk 21 || find_jdk || true)"   # again: it may have just been installed
[ -n "$JDK" ] || die "no JDK found (install JDK 21: $JAVA_PKG)."
export JAVA_HOME="$JDK"
command -v c++ >/dev/null || command -v g++ >/dev/null || die "no C++ compiler (g++)."
if [ "$VULKAN" = 1 ] && { [ ! -f /usr/include/vulkan/vulkan.h ] || ! command -v glslc >/dev/null; }; then
    echo "  Vulkan headers or glslc missing: building for the CPU only."; VULKAN=0
fi
# ------------------------------------------------------------------------------------------------ sources
step "Sources ($SRC)"
mkdir -p "$SRC"
for m in "${MODULES[@]}"; do
    if [ -d "$SRC/$m/.git" ]; then
        echo "↻ $m"; git -C "$SRC/$m" pull -q --ff-only || die "$m has local changes: can't update it."
    else
        echo "↓ $m"; git clone -q "$REPOS/$m.git" "$SRC/$m"
    fi
done
echo "↓ whisper.cpp, llama.cpp"
git -C "$SRC/Jav-VPU" submodule update -q --init --depth 1 native/whisper.cpp 2>/dev/null || git -C "$SRC/Jav-VPU" submodule update -q --init native/whisper.cpp
git -C "$SRC/Jav-Brain" submodule update -q --init --depth 1 native/llama.cpp 2>/dev/null || git -C "$SRC/Jav-Brain" submodule update -q --init native/llama.cpp

# ------------------------------------------------------------------------------------------------ models
step "Models"
fetch() {   # fetch <url> <dest>: skipped when it's there, resumable
    if [ -s "$2" ]; then echo "✓ ${2#"$SRC"/}"; return; fi
    mkdir -p "$(dirname "$2")"; echo "↓ ${2#"$SRC"/}"
    curl -fL --retry 3 -C - --progress-bar -o "$2.part" "$1" && mv "$2.part" "$2"
}
(cd "$SRC/Jav-VPU-VoiceActivation" && scripts/fetch-models.sh)
HF=https://huggingface.co
fetch "$HF/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q8_0.bin" "$SRC/Jav-VPU/models/whisper/ggml-base.en-q8_0.bin"
fetch "$HF/ggerganov/whisper.cpp/resolve/main/ggml-base-q8_0.bin"    "$SRC/Jav-VPU/models/whisper/ggml-base-q8_0.bin"
[ "$MODEL" = none ] || fetch "$HF/unsloth/$MODEL_REPO/resolve/main/$MODEL_FILE" "$SRC/Jav-Brain/models/llm/$MODEL_FILE"
SH=https://github.com/k2-fsa/sherpa-onnx/releases/download SV=1.13.8
fetch "$SH/v$SV/sherpa-onnx-jvm-$SV.jar"                  "$SRC/Jav-Output/libs/sherpa-onnx-jvm-$SV.jar"
fetch "$SH/v$SV/sherpa-onnx-native-lib-linux-x64-$SV.jar" "$SRC/Jav-Output/libs/sherpa-onnx-native-lib-linux-x64-$SV.jar"
VOICE="$SRC/Jav-Output/models/kokoro-int8-multi-lang-v1_0"
if [ -d "$VOICE" ]; then echo "✓ Jav-Output/models/kokoro-int8-multi-lang-v1_0"
else echo "↓ Jav's voice (kokoro)"; mkdir -p "$SRC/Jav-Output/models"; curl -fL --retry 3 --progress-bar "$SH/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2" | tar xj -C "$SRC/Jav-Output/models"; fi
if [ "$BROWSER" = 1 ]; then
    if [ -f "$SRC/Jav-Brain/chromium/VERSION" ]; then echo "✓ Jav-Brain/chromium"; else (cd "$SRC/Jav-Brain" && scripts/fetch-chromium.sh); fi
fi

# ------------------------------------------------------------------------------------------------ build
# Updates only redo what changed (owner: "pretty slow to run every time on my laptop"). The cache is the stamps in
# Jav-Javy/.install-cache (gitignored): what the last build was made from. The builds themselves stay in each repo's
# build/ folder, so Gradle recompiles only the modules that changed.
CACHE="$SRC/Jav-Javy/.install-cache"
mkdir -p "$CACHE"
BUILT="$SRC/Jav-Javy/app-desktop/build/compose/binaries/main/app/javy"
LIBS=("$SRC/Jav-Brain/app-desktop/build/native/libjavllama.so" "$SRC/Jav-VPU/app-desktop/build/native/libjavwhisper.so")
rev() { git -C "$1" rev-parse HEAD 2>/dev/null || echo none; }
tree() { git -C "$1" rev-parse "HEAD:$2" 2>/dev/null || echo none; }   # one folder's contents, as git sees them
# llama.cpp / whisper.cpp: rebuilt only when their sources, the native glue, the CPU, the compiler or Vulkan changed.
NATIVE_STAMP="$(printf '%s\n' "llama $(rev "$SRC/Jav-Brain/native/llama.cpp")" "whisper $(rev "$SRC/Jav-VPU/native/whisper.cpp")" \
    "brain-native $(tree "$SRC/Jav-Brain" native)" "vpu-native $(tree "$SRC/Jav-VPU" native)" \
    "brain-gradle $(tree "$SRC/Jav-Brain" app-desktop/build.gradle.kts)" "vpu-gradle $(tree "$SRC/Jav-VPU" app-desktop/build.gradle.kts)" \
    "vulkan $VULKAN" "cpu $CPU" "flags $(grep -m1 '^flags' /proc/cpuinfo | md5sum | cut -c1-12)" \
    "cc $( (c++ --version || g++ --version) 2>/dev/null | head -1)" "cmake $(cmake --version | head -1)")"
# The whole app: every repo as it is now, plus the native stamp.
BUILD_STAMP="$(for m in "${MODULES[@]}"; do echo "$m $(rev "$SRC/$m")"; done; echo "$NATIVE_STAMP")"
NATIVE_OK=0
if [ "$(cat "$CACHE/native" 2>/dev/null)" = "$NATIVE_STAMP" ] && [ -f "${LIBS[0]}" ] && [ -f "${LIBS[1]}" ]; then NATIVE_OK=1; fi
if [ "$(cat "$CACHE/build" 2>/dev/null)" = "$BUILD_STAMP" ] && [ "$NATIVE_OK" = 1 ] && [ -x "$BUILT/bin/javy" ]; then
    step "Compiling Javy: nothing changed since the last build"
else
    GFLAGS=(--no-daemon -q --build-cache -Pjav.desktopOnly=true)
    [ "$VULKAN" = 0 ] && GFLAGS+=(-Pjav.cpu=true)
    if [ "$NATIVE_OK" = 1 ]; then
        step "Compiling Javy (llama.cpp and whisper.cpp unchanged: kept; a few minutes)"
        GFLAGS+=(-x :app-desktop:buildNative)   # install-linux.sh takes the kept libraries from the repos
    else
        step "Compiling Javy with llama.cpp and whisper.cpp (5–20 minutes)"
        # A fresh native build: what it was made for changed (or it's the first one).
        rm -f "$CACHE/native" "$CACHE/build"
        rm -rf "$SRC/Jav-Brain/app-desktop/build/native" "$SRC/Jav-Brain/app-desktop/build/cmake" "$SRC/Jav-VPU/app-desktop/build/native" "$SRC/Jav-VPU/app-desktop/build/cmake"
    fi
    rm -f "$CACHE/build"   # written only once the build worked
    (cd "$SRC/Jav-Javy" && ./gradlew "${GFLAGS[@]}" :app-desktop:createDistributable) || die "the build failed (see above)."
    [ -x "$BUILT/bin/javy" ] || die "the build left no app at $BUILT."
    [ -f "${LIBS[0]}" ] && [ -f "${LIBS[1]}" ] || die "the build left no llama.cpp / whisper.cpp libraries."
    echo "$NATIVE_STAMP" > "$CACHE/native"
    echo "$BUILD_STAMP" > "$CACHE/build"
fi

# ------------------------------------------------------------------------------------------------ install
# Nothing new and already installed this way: done, the running Javy keeps running.
INSTALL_STAMP="$(echo "$BUILD_STAMP"; echo "model $MODEL $MODEL_FILE"; echo "app $APP"; echo "browser $BROWSER")"
if [ "$(cat "$CACHE/installed" 2>/dev/null)" = "$INSTALL_STAMP" ] && [ -x "$APP/bin/javy" ]; then
    bold ""; bold "Javy is up to date."; echo "  Nothing changed since the last install."; exit 0
fi
step "Installing"
if [ -x "$APP/bin/javy" ]; then   # an update: close the running Javy first
    "$APP/bin/javy" --quit >/dev/null 2>&1 || true
    for _ in $(seq 30); do pgrep -f "$APP/" >/dev/null || break; sleep 1; done
fi
JAVY_MODEL="$([ "$MODEL" = none ] && echo none || echo "llm/$MODEL_FILE")" "$SRC/Jav-Javy/scripts/install-linux.sh" "$APP" "$BUILT"
# No model: the brain starts in Proxy Offload (only on a first install; an existing setup keeps its settings).
CONF="${XDG_CONFIG_HOME:-$HOME/.config}/javy"
if [ "$MODEL" = none ] && [ ! -f "$CONF/brain.json" ]; then
    mkdir -p "$CONF"; echo '{"model": {"offload": "on"}}' > "$CONF/brain.json"
fi
mkdir -p "$BIN"; ln -sfn "$APP/bin/javy" "$BIN/javy"   # install-linux.sh links ~/.local/bin; JAVY_BIN may point elsewhere
echo "$INSTALL_STAMP" > "$CACHE/installed"

bold ""
bold "Javy is installed."
echo "  Start it from your app menu (Javy), or run: javy (javy --settings opens the settings)"
case ":$PATH:" in *":$BIN:"*) ;; *) echo "  ($BIN isn't on your PATH: the menu entry works anyway.)" ;; esac
echo "  Say \"Jav\" to talk to it. Settings → Proxy links it to your other devices."
[ "$MODEL" = none ] && echo "  No model here: link it to your proxy (Settings → Proxy); another Jav does the thinking (Proxy Offload)."
echo "  Update: run this installer again. Remove: uninstall.sh"
