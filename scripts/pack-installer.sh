#!/usr/bin/env bash
# Packs installer/ into build/javy-installer-linux.tar.gz (a javy-installer/ folder: install.sh, uninstall.sh, README.txt).
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
out="$here/build/javy-installer-linux.tar.gz"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/javy-installer" "$here/build"
install -m 755 "$here/installer/install.sh" "$here/installer/uninstall.sh" "$tmp/javy-installer/"
install -m 644 "$here/installer/README.txt" "$tmp/javy-installer/"
tar -czf "$out" -C "$tmp" --owner=0 --group=0 javy-installer
echo "$out ($(du -h "$out" | cut -f1))"
