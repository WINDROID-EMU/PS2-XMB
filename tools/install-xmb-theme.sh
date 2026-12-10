#!/usr/bin/env bash
#
# Installs the runtime assets of es-theme-xmb-fcamod into bin/resources/xmb-theme
# for the ARMSX2 XMB interface.
#
# The assets belong to https://github.com/jovemlcxx/es-theme-xmb-fcamod
# (CC BY-NC-SA 4.0, and the FOT-NewRodin Pro fonts are proprietary), so they are
# deliberately not stored in this repository. Pass the path to a local checkout
# of that repository.
#
# Usage: tools/install-xmb-theme.sh /path/to/es-theme-xmb-fcamod
set -euo pipefail

SRC="${1:-}"
if [[ -z "$SRC" ]]; then
	echo "usage: $0 /path/to/es-theme-xmb-fcamod" >&2
	exit 1
fi

if [[ ! -d "$SRC/_inc" || ! -f "$SRC/theme.xml" ]]; then
	echo "error: '$SRC' does not look like an es-theme-xmb-fcamod checkout" >&2
	exit 1
fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

install_into() {
	local DST="$1"
	rm -rf "$DST"
	mkdir -p "$DST/_inc/fonts" "$DST/_inc/sounds" "$DST/_inc/background" "$DST/_inc/icons/psp-style"

	cp -v "$SRC/theme.xml" "$DST/"
	cp -v "$SRC/_inc/fonts/"*.otf "$DST/_inc/fonts/"
	cp -v "$SRC/_inc/sounds/"*.wav "$DST/_inc/sounds/"
	cp -v "$SRC/_inc/background/bg_1.png" "$DST/_inc/background/"
	cp -v "$SRC/_inc/icons/psp-style/line.png" "$DST/_inc/icons/psp-style/"
	cp -rv "$SRC/_inc/icons/psp-style/menu" "$DST/_inc/icons/psp-style/"
}

install_into "$ROOT/bin/resources/xmb-theme"

# A build tree copies bin/resources next to the executable at build time; keep
# it in sync too so the interface can be tried without a full reconfigure.
if [[ -d "$ROOT/build/bin" ]]; then
	install_into "$ROOT/build/bin/resources/xmb-theme"
fi

echo
echo "Installed the XMB theme assets into:"
echo "  $ROOT/bin/resources/xmb-theme"
echo
echo "Point UI/XmbThemePath at that directory, or copy it to the PCSX2 data"
echo "directory as xmb-theme, and select the XMB theme in Interface Settings."
