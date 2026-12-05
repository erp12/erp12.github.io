---
name: dev-setup
description: Set up or troubleshoot the local development environment for this blog (Babashka, the Tailwind standalone CLI, and optionally a project-pinned JDK via SDKMAN, the Clojure CLI, a Clark checkout and a Spark Connect server for `bb examples`). Use when someone asks to set up, install, get started, run the site locally, or when `bb build`, `bb serve` or `bb examples` fails because a tool is missing.
---

# Local dev environment

The site builds with **Babashka** and the **Tailwind v4 standalone CLI**. Nothing else is needed to write posts and preview them. Running `clojure :run` blocks with `bb examples` also needs a JDK (pinned for this project with SDKMAN, never set system-wide), the Clojure CLI, a Clark checkout and a reachable Spark Connect server. Treat those as optional unless the person wants to capture example output.

## 1. Check what's there

From the repo root:

```shell
.claude/skills/dev-setup/check.sh
```

It reports each tool as `ok`, `MISSING`, `OLD` or `DOWN`, with a fix hint. It changes nothing. It exits 0 when everything required for `bb build` is present. Rows under "Optional" don't affect the exit status.

## 2. Fix what's missing

Ask before installing anything system-wide (Homebrew, apt, a JDK). Show the command and let the person run it or approve it. Detect the platform with `uname -s` and `uname -m`.

**Babashka** (required, at least the version in `bb.edn` `:min-bb-version`):

- macOS or Linux with Homebrew: `brew install borkdude/brew/babashka`
- Linux without Homebrew: `bash < <(curl -s https://raw.githubusercontent.com/babashka/babashka/master/install)`. It installs to `/usr/local/bin`; pass `--dir ~/.local/bin` to avoid sudo.
- Windows: `scoop bucket add scoop-clojure https://github.com/littleli/scoop-clojure && scoop install babashka`

To upgrade an old version, use the same package manager (`brew upgrade babashka`) or re-run the installer.

**Tailwind** (required): `bb tailwind-install`. This downloads the version pinned in `site.edn` (`:tailwind-version`) into `.bin/`, which is git-ignored. `bb build` also does this on first use. Don't install Tailwind through npm: the project deliberately has no Node dependency, and the standalone binary bundles `@tailwindcss/typography`. To use a binary from somewhere else, set `TAILWIND_BIN=/path/to/tailwindcss`.

**For `bb examples` only:**

- A JDK, pinned to this project with SDKMAN. See "Project JDK" below.
- Clojure CLI: `brew install clojure/tools/clojure`, or the install script at https://clojure.org/guides/install_clojure. If Homebrew pulls in its own OpenJDK as a dependency, leave it: `bb examples` still runs on the project's pinned JDK.
- Clark: by default the examples run against a commit of the private `erp12/clark` repo (`:default-clark` in `site.edn`), fetched over SSH from `:clark-url`. This needs an SSH key with read access to the repo; `git ls-remote git@github.com:erp12/clark.git HEAD` confirms it. To run against a local checkout instead, set `:default-clark` to `{:local/root "<path>"}`.
- Spark Connect server: the script probes `localhost:15002`. Override with `SPARK_CONNECT_HOST`/`SPARK_CONNECT_PORT`. A local one: download Spark 3.5+ or 4.x, then run `$SPARK_HOME/sbin/start-connect-server.sh`. On Spark 3.5 this also needs `--packages org.apache.spark:spark-connect_2.12:<spark version>`; Spark 4 includes Connect. Stop it with `sbin/stop-connect-server.sh`.

## Project JDK (SDKMAN)

The JDK is set per project, not per machine. The repo root holds a `.sdkmanrc` with one line, `java=<identifier>` (for example `java=21.0.9-tem`), and it's committed so everyone gets the same JDK. Never change the global JDK: don't run `sdk default java …`, don't install a system JDK package, and don't edit `JAVA_HOME` in shell profiles.

1. **SDKMAN.** If `check.sh` reports it missing, install it with `curl -s "https://get.sdkman.io" | bash`. Ask first: the installer adds lines to `~/.bashrc`/`~/.zshrc`. It needs bash or zsh, so on Windows use WSL. Then run `source "$HOME/.sdkman/bin/sdkman-init.sh"`.
2. **If `.sdkmanrc` exists:** `sdk env install` installs the pinned JDK, and `sdk env` switches the current shell to it.
3. **If there's no `.sdkmanrc` yet, pick a version and pin it:**
   - Use the Java version Clark is built and tested with. Check Clark's CI workflow, `deps.edn` and README. If Clark doesn't say, use the newest Temurin LTS. It must be 17 or newer, because Apache Arrow (used for Spark Connect results) needs 17+.
   - Find the exact identifier with `sdk list java | grep -- '-tem'` (the right-hand "Identifier" column).
   - Write `.sdkmanrc` containing `java=<identifier>`, run `sdk env install`, and suggest committing `.sdkmanrc`. Don't make up an identifier: it must be one `sdk list java` shows.
4. **Optional, switch automatically on `cd`:** set `sdkman_auto_env=true` in `~/.sdkman/etc/config`. This is a user-wide SDKMAN setting, so ask first.

How the pin is used:

- **`bb examples`** reads `.sdkmanrc` itself and runs the JVM from `$SDKMAN_DIR/candidates/java/<identifier>` (it sets `JAVA_CMD`, which the Clojure CLI prefers over `java` on `PATH`). It works without `sdk env`. If the pinned JDK isn't installed, it prints a warning and falls back to `java` on `PATH`.
- **Other JVM commands** (a `clj` REPL, a Clark checkout's own tasks) use whatever `java` the shell has, so run `sdk env` first, or turn on auto-env.
- **Babashka** is a native binary and doesn't use the JDK.
- **Claude's own shell:** every Bash tool call starts a fresh non-interactive shell without SDKMAN loaded. Prefix SDKMAN commands with `source "${SDKMAN_DIR:-$HOME/.sdkman}/bin/sdkman-init.sh" &&`, for example `… && sdk env install`.

## 3. Verify

Run these in order and stop at the first failure:

1. `.claude/skills/dev-setup/check.sh` exits 0.
2. `bb build` ends with `Built N post(s), M talk(s) into public/`. A warning about a `:run` block with no captured output is expected for the sample post, which leaves one block uncaptured on purpose.
3. `bb serve` (leave it running), then `curl -sI http://localhost:8080/` returns `200`. Tell the person to open http://localhost:8080/. The server rebuilds on change, and they refresh the browser to see it.
4. Optional, if the examples toolchain was set up: `bb examples --check component-tour`. Its output should include a `JDK …/candidates/java/<identifier> (from .sdkmanrc)` line. It runs the post's blocks against the pinned Clark and reports drift without writing anything. The sample post calls a placeholder `clark` API, so failures there are expected until it's rewritten against the real API. A JVM that starts and resolves Clark is enough to show the setup works.

## Common failures

- `Could not locate nextjournal/markdown…` or other missing namespaces: Babashka is too old. Upgrade it.
- `Tailwind failed` with a download error: GitHub releases are unreachable (proxy or offline). Download `tailwindcss-<os>-<arch>` for the pinned version by hand and set `TAILWIND_BIN`.
- `WARN .sdkmanrc pins java=… but it isn't installed`: run `sdk env install` (load SDKMAN first, as above).
- `check.sh` shows `java UNPINNED`: there's no `.sdkmanrc` yet. Follow "Project JDK" step 3.
- `The Clojure CLI (clojure) isn't on PATH`: install the Clojure CLI (above). It's only needed for `bb examples`.
- `bb examples` fails resolving Clark: the `:clark-version` path doesn't exist, or a `{:git/sha …}` coordinate needs `:clark-lib` in `site.edn` to name the right GitHub repo, or an explicit `:git/url`.
- Connection refused during `bb examples`: no Spark Connect server at the address the snippets use.
- Port 8080 in use: `bb serve --port 8081`.
