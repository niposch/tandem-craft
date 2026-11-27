# Tandem Craft

**Tandem Craft** is a single-JVM, multi-player split-screen mod for Minecraft Java Edition, designed for high performance with modern rendering mods (**Sodium** and optional **Distant Horizons**), flexible inputs (**Controlify** multi-controller + planned multi-keyboard/mouse), smooth drop-in/drop-out UX, and support for both **singleplayer** and **multiplayer servers**.

- **Primary Target:** Minecraft `1.21.1` on **NeoForge** (`21.1.x`) with **Sodium `0.8.13`**, optional **Distant Horizons `3.3.3`**, and a multiplayer-enabled **Controlify** fork.
- **Portability:** Structured from Day 1 with **Stonecutter + Modstitch** for future Fabric and multi-version Minecraft support.

## Documentation

- [Architecture](docs/architecture.md) — Subsystem design, context-switching lifecycle, pluggable renderers, Controlify API bridge, networking, and UX flow.
- [Decision Log](docs/decisions.md) — Authoritative record of all `[User Decision]` and `[Agent Decision]` entries.
- [Milestone 1 (MVP) Tracker](docs/milestone-1.md) — Current implementation scope and verification status.
- [Agent Guidelines](AGENTS.md) — Rules for autonomous agents maintaining this repository.

## Development Setup

### Prerequisites
- **JDK 25** for running Gradle (required by Modstitch `0.8.4`) + **JDK 21** toolchain (used automatically by Gradle to compile Minecraft 1.21.1 / NeoForge 21.1)
- Sibling **Controlify** fork at `../Controlify` with the `ControlifyMultiplayerApi` changes published locally (use `CI_SINGLE_BUILD` to avoid configuring all 14 Stonecutter targets):

```powershell
cd ..\Controlify
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
$env:CI_SINGLE_BUILD = "1.21.1-neoforge:1.21.1"
[System.IO.File]::WriteAllText("$PWD\versions\current", "1.21.1-neoforge")
.\gradlew.bat "Refresh active project"
.\gradlew.bat :1.21.1-neoforge:publishToMavenLocal
git checkout -- .
```

### Building Tandem Craft

```powershell
cd ..\tandem-craft
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
.\gradlew.bat :1.21.1-neoforge:build
```

To run the automated in-Minecraft integration test suites (runs silently in a hidden, unfocused, muted window without disrupting your desktop):

```powershell
# Standard suite (without Distant Horizons — verifies optionality)
.\gradlew.bat :1.21.1-neoforge:runIntegrationTest

# Distant Horizons suite (with Distant Horizons 3.3.3 loaded)
.\gradlew.bat :1.21.1-neoforge:runIntegrationTestDH
```

To launch the interactive dev client (with Sodium 0.8.13 + Controlify loaded):

```powershell
# Without Distant Horizons
.\gradlew.bat :1.21.1-neoforge:runClient

# With Distant Horizons 3.3.3
.\gradlew.bat :1.21.1-neoforge:runClientDH
```
