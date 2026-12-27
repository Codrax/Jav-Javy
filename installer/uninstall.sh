#!/usr/bin/env bash
# Removes the Javy that install.sh put in: the app, its sources and models (~/.local/share/javy), the menu entry, the
# icon and the `javy` command. Your settings (~/.config/javy, ~/.config/jav-brain) stay unless you say otherwise.
#
#   ./uninstall.sh [--yes] [--purge]     --purge also deletes your settings, memory and Javy's caches
set -euo pipefail

YES=0 PURGE=0
for a in "$@"; do
    case "$a" in
        -y|--yes) YES=1 ;;
        --purge) PURGE=1 ;;
        -h|--help) sed -n '2,6p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "Unknown option: $a (see --help)"; exit 2 ;;
    esac
done
ask() { [ "$YES" = 1 ] && return 0; read -r -p "$1 [y/N] " a </dev/tty || return 1; [[ "$a" =~ ^[Yy] ]]; }

DATA="${XDG_DATA_HOME:-$HOME/.local/share}"
CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}"
JAVY_HOME="${JAVY_HOME:-$DATA/javy}"
APP="$JAVY_HOME/app"
ENTRY="$DATA/applications/javy.desktop"
ICON="$DATA/icons/hicolor/512x512/apps/javy.png"
LINK="${JAVY_BIN:-$HOME/.local/bin}/javy"

[ -d "$JAVY_HOME" ] || [ -e "$ENTRY" ] || { echo "Javy isn't installed here ($JAVY_HOME)."; exit 0; }
echo "This removes:"
[ -d "$JAVY_HOME" ] && echo "  $JAVY_HOME ($(du -sh "$JAVY_HOME" 2>/dev/null | cut -f1): the app, its sources and models)"
# The menu entry and icon only when they're this install's (another Javy may have put its own there).
OURS=0; [ -e "$ENTRY" ] && grep -q "$APP/bin/javy" "$ENTRY" && OURS=1
[ "$OURS" = 1 ] && echo "  $ENTRY and the icon"
[ -L "$LINK" ] && [ "$(readlink "$LINK")" = "$APP/bin/javy" ] && echo "  $LINK"
if [ "$PURGE" = 1 ]; then
    echo "  your settings and memory: $CONFIG/javy, $CONFIG/jav-brain"
    echo "  Javy's caches: ${XDG_CACHE_HOME:-$HOME/.cache}/jav"
else
    echo "Kept: your settings and memory in $CONFIG/javy and $CONFIG/jav-brain (--purge removes them too)."
fi
ask "Uninstall Javy?" || { echo "Nothing removed."; exit 0; }

# Close it first.
if [ -x "$APP/bin/javy" ]; then
    "$APP/bin/javy" --quit >/dev/null 2>&1 || true
    for _ in $(seq 30); do pgrep -f "$APP/" >/dev/null || break; sleep 1; done
    pkill -f "$APP/" 2>/dev/null || true
fi

[ "$OURS" = 1 ] && rm -f "$ENTRY" "$ICON"
[ -L "$LINK" ] && [ "$(readlink "$LINK")" = "$APP/bin/javy" ] && rm -f "$LINK"
case "$JAVY_HOME" in */javy) rm -rf "$JAVY_HOME" ;; *) echo "Not deleting $JAVY_HOME (not a javy folder): remove it yourself." ;; esac
if [ "$PURGE" = 1 ]; then
    rm -rf "$CONFIG/javy" "$CONFIG/jav-brain" "${XDG_CACHE_HOME:-$HOME/.cache}/jav"
fi
command -v update-desktop-database >/dev/null && update-desktop-database "$DATA/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q "$DATA/icons/hicolor" 2>/dev/null || true
echo "Javy is uninstalled."
