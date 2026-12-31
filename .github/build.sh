#!/usr/bin/env bash
# Builds and tests the binding against one openHAB version: .github/build.sh 5.0.0 [maven arguments]
# An openHAB add-on is built inside openHAB's own add-on repository, so this fetches that and puts the binding in.
set -euo pipefail
version=$1; shift
root=$(cd "$(dirname "$0")/.." && pwd)
work=${WORK:-$root/target/openhab-addons-$version}
name=org.openhab.binding.energypriceforecast
if [ ! -d "$work" ]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$version" --filter=blob:none --sparse \
    https://github.com/openhab/openhab-addons.git "$work"
  git -C "$work" sparse-checkout set --no-cone '/*' '!/bundles/*/' '!/itests/*/' '/bundles/pom.xml'
fi
bundle=$work/bundles/$name
rm -rf "$bundle"; mkdir -p "$bundle"
cp -r "$root/pom.xml" "$root/NOTICE" "$root/README.md" "$root/src" "$bundle/"
# Only this binding: the other modules are not checked out.
python3 - "$work" "$version" "$name" <<'PY'
import re, sys
work, version, name = sys.argv[1:]
def change(path, rule):
    with open(path, encoding="utf-8") as f: text = f.read()
    text = rule(text)
    with open(path, "w", encoding="utf-8") as f: f.write(text)
change(f"{work}/pom.xml", lambda t: re.sub(r"<modules>.*?</modules>", "<modules><module>bundles</module></modules>", t, count=1, flags=re.S))
change(f"{work}/bundles/pom.xml", lambda t: re.sub(r"<modules>.*?</modules>", f"<modules><module>{name}</module></modules>", t, count=1, flags=re.S))
change(f"{work}/bundles/{name}/pom.xml", lambda t: t.replace("<version>5.0.0</version>", f"<version>{version}</version>"))
PY
cd "$work"
mvn -B -ntp -pl ":$name" -am "$@"
