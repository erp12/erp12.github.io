---
name: dev-setup
description: Set up or troubleshoot the local development environment for this blog (Babashka, the Tailwind standalone CLI, and optionally the Clojure CLI, a JDK, a Clark checkout and a Spark Connect server for `bb examples`). Use when someone asks to set up, install, get started, run the site locally, or when `bb build`, `bb serve` or `bb examples` fails because a tool is missing.
---

# Local dev environment

The site builds with **Babashka** and the **Tailwind v4 standalone CLI**. Nothing else is needed to write posts and preview them. Running `clojure :run` blocks with `bb examples` also needs a JDK, the Clojure CLI, a Clark checkout and a reachable Spark Connect server. Treat those as optional unless the person wants to capture example output.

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

- JDK 17 or newer, e.g. `brew install --cask temurin` or the distro's `openjdk-21-jdk` package.
- Clojure CLI: `brew install clojure/tools/clojure`, or the Linux script at https://clojure.org/guides/install_clojure.
- Clark: by default the examples run against a checkout at `../clark` (`:default-clark` in `site.edn`). Ask the person where their Clark repo is. Clone it beside this repo, or point `:default-clark` at the existing path. Don't guess a clone URL.
- Spark Connect server: the script probes `localhost:15002`. Override with `SPARK_CONNECT_HOST`/`SPARK_CONNECT_PORT`. A local one: download Spark 3.5+ or 4.x, then run `$SPARK_HOME/sbin/start-connect-server.sh`. On Spark 3.5 this also needs `--packages org.apache.spark:spark-connect_2.12:<spark version>`; Spark 4 includes Connect. Stop it with `sbin/stop-connect-server.sh`.

## 3. Verify

Run these in order and stop at the first failure:

1. `.claude/skills/dev-setup/check.sh` exits 0.
2. `bb build` ends with `Built N post(s), M talk(s) into public/`. A warning about a `:run` block with no captured output is expected for the sample post, which leaves one block uncaptured on purpose.
3. `bb serve` (leave it running), then `curl -sI http://localhost:8080/` returns `200`. Tell the person to open http://localhost:8080/. The server rebuilds on change, and they refresh the browser to see it.
4. Optional, if the examples toolchain was set up: `bb examples --check component-tour`. It runs the post's blocks against the pinned Clark and reports drift without writing anything. The sample post calls a placeholder `clark` API, so failures there are expected until it's rewritten against the real API. A JVM that starts and resolves Clark is enough to show the setup works.

## Common failures

- `Could not locate nextjournal/markdown…` or other missing namespaces: Babashka is too old. Upgrade it.
- `Tailwind failed` with a download error: GitHub releases are unreachable (proxy or offline). Download `tailwindcss-<os>-<arch>` for the pinned version by hand and set `TAILWIND_BIN`.
- `The Clojure CLI (clojure) isn't on PATH`: install the Clojure CLI (above). It's only needed for `bb examples`.
- `bb examples` fails resolving Clark: the `:clark-version` path doesn't exist, or a `{:git/sha …}` coordinate needs `:clark-lib` in `site.edn` to name the right GitHub repo, or an explicit `:git/url`.
- Connection refused during `bb examples`: no Spark Connect server at the address the snippets use.
- Port 8080 in use: `bb serve --port 8081`.
