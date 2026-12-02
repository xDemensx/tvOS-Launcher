#!/bin/bash
# Build an independently signed, side-by-side fork while retaining upstream source paths.
set -euo pipefail
cd "$(dirname "$0")"
: "${RELEASE_KEYSTORE:?Set the fork signing keystore path}"
: "${RELEASE_KEYSTORE_PASS:?Set the fork signing password}"
export RELEASE_KEYSTORE RELEASE_KEYSTORE_PASS
export RELEASE_KEY_ALIAS="${RELEASE_KEY_ALIAS:-demens-release}"
export VERSION_CODE="${VERSION_CODE:-19}"
export VERSION_NAME="${VERSION_NAME:-2.3.0.1}"
python3 - <<'PY'
from pathlib import Path
import shutil
root = Path.cwd()
stage = root / '.fork-build'
if stage.exists():
    shutil.rmtree(stage)
stage.mkdir()
for name in ('src', 'res', 'assets'):
    shutil.copytree(root / name, stage / name)
for name in ('AndroidManifest.xml', 'build.sh'):
    shutil.copy2(root / name, stage / name)
for path in stage.rglob('*'):
    if path.suffix in ('.java', '.xml', '.html', '.js'):
        text = path.read_text()
        text = text.replace('com.techgenius.tvoslauncher', 'com.demens.tvoslauncher')
        if path.name == 'AndroidManifest.xml':
            text = text.replace('android:label="tvOS Launcher"', 'android:label="tvOS Launcher Demens"')
        path.write_text(text)
PY
bash .fork-build/build.sh
mkdir -p build
cp .fork-build/build/tvos-home.apk build/tvos-home.apk
echo "Built fork: build/tvos-home.apk (com.demens.tvoslauncher)"
