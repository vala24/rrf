#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=1.0.0
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
pkg="$root/pkg"
mkdir -p "$pkg/DEBIAN" "$pkg/usr/bin" "$pkg/usr/share/applications" "$pkg/usr/share/doc/realism-lite" dist
install -m 755 target/release/realism-lite "$pkg/usr/bin/realism-lite"
install -m 644 packaging/linux/realism-lite.desktop "$pkg/usr/share/applications/realism-lite.desktop"
install -m 644 README.md "$pkg/usr/share/doc/realism-lite/README.md"
if test -f LICENSE; then install -m 644 LICENSE "$pkg/usr/share/doc/realism-lite/copyright"; fi
# Compute actual shared library dependencies from the build environment, retaining a WebKit runtime dependency.
mkdir "$root/debian"
printf 'Source: realism-lite\nSection: web\nPriority: optional\nMaintainer: Realism Lite <maintainers@localhost>\n\nPackage: realism-lite\nArchitecture: amd64\nDescription: Realism Lite browser\n' > "$root/debian/control"
deps="$(cd "$root"; dpkg-shlibdeps -O -e"$pkg/usr/bin/realism-lite" | sed -n 's/^shlibs:Depends=//p')"
test -n "$deps"
cat > "$pkg/DEBIAN/control" <<EOF
Package: realism-lite
Version: $version
Section: web
Priority: optional
Architecture: amd64
Maintainer: Realism Lite <maintainers@localhost>
Depends: $deps
Description: Minimal browser with encrypted local password vault
 Cross-platform browser with explicit encrypted snapshot import/export.
EOF
dpkg-deb --build --root-owner-group "$pkg" "dist/realism-lite_${version}_amd64.deb"
dpkg-deb --info "dist/realism-lite_${version}_amd64.deb"
