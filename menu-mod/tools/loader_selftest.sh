#!/bin/bash
# Starts the game the way players do through the MineHouse loader (CI, selftest label; or by hand
# under Xvfb): the loader jar in mods/, the mod served by a local "site", nothing of the mod on the
# classpath. Checks, in one run each:
#   1. first start: the loader downloads the mod in its window and loads it in the same run;
#   2. a new version on the site: downloaded and loaded in the same run, the old jar removed;
#   3. no site: the jar already there is used.
# Every run must reach the title screen with our layout (MINEHOUSE_MENU_OK).
# Usage: ./gradlew assemble writeGameClasspath && tools/loader_selftest.sh
set -euo pipefail
cd "$(dirname "$0")/.."
MM=$PWD
VERSION=$(sed -n 's/^version *= *//p' gradle.properties)
LOADER_VERSION=$(sed -n 's/^loader_jar_version *= *//p' gradle.properties)
WORK=$MM/build/loader-selftest
GAME=$WORK/game
SITE=$WORK/site
rm -rf "$GAME" "$SITE"
mkdir -p "$GAME/mods" "$GAME/config" "$SITE"
cp "build/libs/minehouse-loader-$LOADER_VERSION.jar" "$GAME/mods/minehouse-client.jar"
cp "build/libs/minehouse-client-$VERSION.jar" "$SITE/a.jar"
printf 'onboardAccessibility:false\nlang:ru_ru\nguiScale:2\n' > "$GAME/options.txt"
printf 'update.url=http://127.0.0.1:8765/manifest.json\n' > "$GAME/config/minehouse-menu.properties"

# The same jar under a newer version, as the next release would be.
python3 - "$SITE" "$VERSION" <<'PY'
import hashlib, json, os, sys, zipfile
site, version = sys.argv[1], sys.argv[2]
parts = version.split(".")
newer = ".".join(parts[:-1] + [str(int(parts[-1]) + 1)])
src = zipfile.ZipFile(os.path.join(site, "a.jar"))
with zipfile.ZipFile(os.path.join(site, "b.jar"), "w", zipfile.ZIP_DEFLATED) as out:
    for info in src.infolist():
        data = src.read(info.filename)
        if info.filename == "fabric.mod.json":
            meta = json.loads(data)
            meta["version"] = newer
            data = json.dumps(meta, ensure_ascii=False).encode()
        out.writestr(info, data)
def entry(name, v):
    p = os.path.join(site, name)
    return {"version": v, "url": f"http://127.0.0.1:8765/{name}", "sha512": hashlib.sha512(open(p, "rb").read()).hexdigest(), "size": os.path.getsize(p)}
for tag, name, v in (("a", "a.jar", version), ("b", "b.jar", newer)):
    json.dump({"version": "1.0.0", "minecraft": "26.3", "client_version": v, "client": entry(name, v), "files": []},
              open(os.path.join(site, f"manifest-{tag}.json"), "w"))
open(os.path.join(site, "newer.txt"), "w").write(newer)
PY
NEWER=$(cat "$SITE/newer.txt")

(cd "$SITE" && exec python3 -m http.server 8765 --bind 127.0.0.1) > "$WORK/site.log" 2>&1 &
SITE_PID=$!
trap 'kill $SITE_PID 2>/dev/null || true' EXIT
sleep 1

NATIVES=$(ls -d "$MM"/.gradle/loom-cache/natives/*/ | head -1)
# macOS (the self-hosted Mac runner): the game's window must live on the first thread, as Loom does.
MAC_ARGS=()
[ "$(uname)" = Darwin ] && MAC_ARGS=(-XstartOnFirstThread)
run() {
	local log=$1
	timeout 600 java "${MAC_ARGS[@]}" -Xmx2G -Dfabric.development=true -Dlog4j.configurationFile="$MM/.gradle/loom-cache/log4j.xml" \
		-Dfabric.defaultModDistributionNamespace=official -Dfabric.defaultMixinRemapType=static \
		-Djava.library.path="$NATIVES" -Dminehouse.selftest=true \
		-cp "$(cat build/loader-selftest/classpath.txt)" net.fabricmc.loader.impl.launch.knot.KnotClient \
		--assetIndex "$(sed -n '/--assetIndex/{n;s/^\s*//;p}' .gradle/loom-cache/launch.cfg)" \
		--assetsDir "$(sed -n '/--assetsDir/{n;s/^\s*//;p}' .gradle/loom-cache/launch.cfg)" \
		--gameDir "$GAME" --username Steve --accessToken 0 --version 26.3 > "$WORK/$log" 2>&1 || true
	grep -E "MineHouse Loader" "$WORK/$log" || true
	grep -q MINEHOUSE_MENU_OK "$WORK/$log" || { echo "FAIL: $log has no MINEHOUSE_MENU_OK"; tail -50 "$WORK/$log"; exit 1; }
}

cp "$SITE/manifest-a.json" "$SITE/manifest.json"
run first.log
grep -q "Loaded MineHouse $VERSION " "$WORK/first.log" || { echo "FAIL: first start didn't load $VERSION"; exit 1; }
grep -q "Mods list: MineHouse $VERSION$" "$WORK/first.log" || { echo "FAIL: the mods list doesn't show MineHouse $VERSION"; exit 1; }

cp "$SITE/manifest-b.json" "$SITE/manifest.json"
run update.log
grep -q "Loaded MineHouse $NEWER " "$WORK/update.log" || { echo "FAIL: the update didn't load $NEWER in the same run"; exit 1; }
grep -q "Mods list: MineHouse $NEWER$" "$WORK/update.log" || { echo "FAIL: the mods list doesn't show MineHouse $NEWER"; exit 1; }
[ ! -e "$GAME/minehouse/client/minehouse-client-$VERSION.jar" ] || { echo "FAIL: the old jar stayed"; exit 1; }

kill $SITE_PID
run offline.log
grep -q "Loaded MineHouse $NEWER " "$WORK/offline.log" || { echo "FAIL: offline didn't use the installed jar"; exit 1; }

echo MINEHOUSE_LOADER_OK
