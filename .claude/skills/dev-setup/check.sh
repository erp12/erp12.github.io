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

java_major() {  # major version of the java binary at $1 ("1.8.0_452" → 8, "21.0.9" → 21)
  "$1" -version 2>&1 | sed -n 's/.*version "\(1\.\)\{0,1\}\([0-9][0-9]*\).*/\2/p' | head -1
}
sdkman_dir=${SDKMAN_DIR:-$HOME/.sdkman}
pin=$( [ -f .sdkmanrc ] && sed -n 's/^[[:space:]]*java[[:space:]]*=[[:space:]]*\([^[:space:]]*\).*/\1/p' .sdkmanrc | head -1 )

if [ -d "$sdkman_dir" ]; then row sdkman ok "$sdkman_dir"
else row sdkman MISSING "install: curl -s https://get.sdkman.io | bash (manages the project JDK)"; fi

if [ -n "$pin" ]; then
  pinned_java="$sdkman_dir/candidates/java/$pin/bin/java"
  if [ -x "$pinned_java" ]; then
    jv=$(java_major "$pinned_java")
    if [ -n "$jv" ] && [ "$jv" -ge "$MIN_JAVA" ]; then row java ok "JDK $jv, $pin pinned in .sdkmanrc (bb examples uses it)"
    else row java OLD "$pin is JDK ${jv:-?}; pin $MIN_JAVA or newer in .sdkmanrc"; fi
    # Is this shell already on the pin? Compare resolved bin dirs (SDKMAN's
    # `current` symlink is the global default, which may be a different JDK).
    active=$(command -v java 2>/dev/null)
    resolved() { (cd "$(dirname "$1")" 2>/dev/null && pwd -P); }
    if [ -z "$active" ] || [ "$(resolved "$active")" != "$(resolved "$pinned_java")" ]; then
      row "" note "this shell's java is ${active:-none}; run \`sdk env\` to switch to $pin"
    fi
  else
    row java MISSING ".sdkmanrc pins $pin but it isn't installed; run: sdk env install"
  fi
else
  if command -v java >/dev/null 2>&1; then
    jv=$(java_major java)
    row java UNPINNED "JDK ${jv:-?} from PATH; no .sdkmanrc yet, so pin one (see the skill)"
  else
    row java MISSING "no JDK; install SDKMAN, then pin one in .sdkmanrc (see the skill)"
  fi
fi

clark_root=$(sed -n 's/.*:default-clark *{:local\/root *"\([^"]*\)"}.*/\1/p' site.edn | head -1)
clark_sha=$(sed -n 's/.*:default-clark *{.*:git\/sha *"\([0-9a-f]*\)".*/\1/p' site.edn | head -1)
clark_url=$(sed -n 's/.*:clark-url *"\([^"]*\)".*/\1/p' site.edn | head -1)
if [ -n "$clark_root" ]; then
  if [ -f "$clark_root/deps.edn" ]; then row clark ok "$clark_root (default :clark-version)"
  else row clark MISSING "no Clark checkout at $clark_root (site.edn :default-clark); clone it there or change the path"; fi
elif [ -n "$clark_sha" ] && [ -n "$clark_url" ]; then
  if GIT_TERMINAL_PROMPT=0 GIT_SSH_COMMAND="ssh -o BatchMode=yes -o ConnectTimeout=5" \
       git ls-remote "$clark_url" HEAD >/dev/null 2>&1; then
    row clark ok "git ${clark_sha:0:7} from $clark_url (default :clark-version)"
  else
    row clark DOWN "can't read $clark_url (site.edn :clark-url); check git/SSH access to the repo"
  fi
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
