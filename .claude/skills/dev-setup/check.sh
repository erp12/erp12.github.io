#!/usr/bin/env bash
# Reports what this repo's local dev environment has and what it's missing.
# Read-only: installs nothing. Run from anywhere; it cd's to the repo root.
# Exit status: 0 if everything needed to build is present, 1 otherwise.

cd "$(dirname "$0")/../../.." || exit 2

MIN_BB="1.12.209"   # first bb known to bundle nextjournal.markdown 0.7.x
MIN_JAVA=17         # Arrow (Spark Connect results) needs 17+ with --add-opens

missing_required=0
row() { printf '  %-10s %-9s %s\n' "$1" "$2" "$3"; }
# version_ge A B: true if A >= B (dotted numeric versions)
version_ge() {
  awk -v a="$1" -v b="$2" 'BEGIN {
    n = split(a, x, "."); m = split(b, y, ".");
    for (i = 1; i <= (n > m ? n : m); i++) {
      if ((x[i] + 0) > (y[i] + 0)) exit 0;
      if ((x[i] + 0) < (y[i] + 0)) exit 1;
    }
    exit 0 }'
}
site_value() {  # crude read of a top-level string value from site.edn
  sed -n "s/^ *:$1 *\"\\([^\"]*\\)\".*/\\1/p" site.edn | head -1
}

echo "Required to build and serve the site:"

if command -v bb >/dev/null 2>&1; then
  v=$(bb --version 2>/dev/null | grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | head -1)
  if [ -n "$v" ] && version_ge "$v" "$MIN_BB"; then row bb ok "babashka $v"
  else row bb OLD "babashka ${v:-?} < $MIN_BB: upgrade it"; missing_required=1; fi
else
  row bb MISSING "install: https://github.com/babashka/babashka#installation"; missing_required=1
fi

tw_version=$(site_value tailwind-version)
if [ -n "$TAILWIND_BIN" ]; then
  if [ -x "$TAILWIND_BIN" ]; then row tailwind ok "\$TAILWIND_BIN=$TAILWIND_BIN"
  else row tailwind BROKEN "\$TAILWIND_BIN=$TAILWIND_BIN is not executable"; missing_required=1; fi
elif [ -x ".bin/tailwindcss-v$tw_version" ] || [ -x ".bin/tailwindcss-v$tw_version.exe" ]; then
  row tailwind ok ".bin/tailwindcss-v$tw_version"
else
  row tailwind MISSING "run: bb tailwind-install (downloads v$tw_version into .bin/)"; missing_required=1
fi

if command -v curl >/dev/null 2>&1; then row curl ok "used to download Tailwind"
else row curl MISSING "needed by bb tailwind-install"; missing_required=1; fi

echo
echo "Optional, only for \`bb examples\` (running clojure :run blocks):"

if command -v clojure >/dev/null 2>&1; then
  row clojure ok "$(clojure --version 2>/dev/null | head -1)"
else
  row clojure MISSING "install: https://clojure.org/guides/install_clojure"
fi

if command -v java >/dev/null 2>&1; then
  jv=$(java -version 2>&1 | grep -oE 'version "[0-9]+' | grep -oE '[0-9]+$' | head -1)
  if [ -n "$jv" ] && [ "$jv" -ge "$MIN_JAVA" ]; then row java ok "JDK $jv"
  else row java OLD "JDK ${jv:-?}; use $MIN_JAVA or newer"; fi
else
  row java MISSING "a JDK $MIN_JAVA+ (e.g. Temurin)"
fi

clark_root=$(sed -n 's/.*:default-clark *{:local\/root *"\([^"]*\)"}.*/\1/p' site.edn | head -1)
if [ -n "$clark_root" ]; then
  if [ -f "$clark_root/deps.edn" ]; then row clark ok "$clark_root (default :clark-version)"
  else row clark MISSING "no Clark checkout at $clark_root (site.edn :default-clark); clone it there or change the path"; fi
fi

spark_host=${SPARK_CONNECT_HOST:-localhost}
spark_port=${SPARK_CONNECT_PORT:-15002}
if (exec 3<>"/dev/tcp/$spark_host/$spark_port") 2>/dev/null; then
  row spark ok "Spark Connect listening on $spark_host:$spark_port"
else
  row spark DOWN "nothing on $spark_host:$spark_port; start one with \$SPARK_HOME/sbin/start-connect-server.sh"
fi

echo
if [ "$missing_required" -eq 0 ]; then
  echo "Ready: run \`bb serve\` and open http://localhost:8080/"
else
  echo "Not ready: fix the required items above."
fi
exit "$missing_required"
