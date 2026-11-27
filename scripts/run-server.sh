#!/usr/bin/env bash
# Starts a local Paper 26.3 test server in ./run with KebabPassport, WorldGuard, WorldEdit
# and LuckPerms installed. Requires Java 25, Maven, curl and python3.
#
#   ./scripts/run-server.sh            build the plugin and start the server
#   SKIP_BUILD=1 ./scripts/run-server.sh
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT=$(pwd)
RUN="$ROOT/run"
MC_VERSION=26.3
UA="KebabPassport-dev-server"
mkdir -p "$RUN/plugins"

if [[ -z "${SKIP_BUILD:-}" ]]; then
  mvn -B -q -DskipTests package
fi
rm -f "$RUN"/plugins/KebabPassport-*.jar
cp target/KebabPassport-*.jar "$RUN/plugins/"

if [[ ! -f "$RUN/paper.jar" ]]; then
  echo "Downloading Paper $MC_VERSION..."
  url=$(curl -fsSL -H "User-Agent: $UA" "https://fill.papermc.io/v3/projects/paper/versions/$MC_VERSION/builds/latest" \
    | python3 -c 'import json,sys; print(json.load(sys.stdin)["downloads"]["server:default"]["url"])')
  curl -fsSL -H "User-Agent: $UA" -o "$RUN/paper.jar" "$url"
fi

# Latest Modrinth release of a plugin for this Minecraft version.
modrinth() {
  local project=$1 file=$2
  [[ -f "$RUN/plugins/$file" ]] && return
  echo "Downloading $project..."
  local url
  url=$(curl -fsSL -H "User-Agent: $UA" \
    "https://api.modrinth.com/v2/project/$project/version?game_versions=%5B%22$MC_VERSION%22%5D&loaders=%5B%22paper%22%5D" \
    | python3 -c 'import json,sys; v=json.load(sys.stdin)[0]; print(next(f["url"] for f in v["files"] if f["primary"]) if any(f["primary"] for f in v["files"]) else v["files"][0]["url"])')
  curl -fsSL -H "User-Agent: $UA" -o "$RUN/plugins/$file" "$url"
}
modrinth worldedit WorldEdit.jar
modrinth worldguard WorldGuard.jar
modrinth luckperms LuckPerms.jar

echo "eula=true" > "$RUN/eula.txt"
cd "$RUN"
exec java -Xms1G -Xmx2G -jar paper.jar --nogui
