# Tandem Craft

**Tandem Craft** is a single-JVM, multi-player split-screen mod for Minecraft Java Edition, designed for high performance with modern rendering mods (**Sodium**, and planned **Distant Horizons**), flexible inputs (**Controlify** multi-controller + planned multi-keyboard/mouse), smooth drop-in/drop-out UX, and support for both **singleplayer** and **multiplayer servers**.

- **Primary Target (Milestone 1):** Minecraft `1.21.1` on **NeoForge** (`21.1.x`) with **Sodium `0.8.13`** and a multiplayer-enabled **Controlify** fork.
- **Portability:** Structured from Day 1 with **Stonecutter + Modstitch** for future Fabric and multi-version Minecraft support.

## Documentation

- [Architecture](docs/architecture.md) — Subsystem design, context-switching lifecycle, pluggable renderers, Controlify API bridge, networking, and UX flow.
- [Decision Log](docs/decisions.md) — Authoritative record of all `[User Decision]` and `[Agent Decision]` entries.
- [Milestone 1 (MVP) Tracker](docs/milestone-1.md) — Current implementation scope and verification status.
- [Agent Guidelines](AGENTS.md) — Rules for autonomous agents maintaining this repository.

## Development Setup

### Prerequisites
- **JDK 21** (required for Minecraft 1.21.1 / NeoForge 21.1)
- Sibling **Controlify** fork at `../Controlify` with the `ControlifyMultiplayerApi` changes published locally:

```powershell
cd ..\Controlify
.\gradlew :1.21.1-neoforge:publishToMavenLocal
```

### Building Tandem Craft

```powershell
cd ..\tandem-craft
.\gradlew :1.21.1-neoforge:build
```

To launch the dev client (with Sodium + Controlify loaded):

```powershell
.\gradlew :1.21.1-neoforge:runClient
```
