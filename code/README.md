# SigmaClutchServerPlugin

Modular Paper plugin for the 6b8t project. Java source, Maven build and runtime configuration are all kept inside this `code/` directory.

## Build targets

Run the matching command from this directory (the checked-in Maven settings use a Google-hosted Maven Central mirror to reduce transient Central rate-limit failures):

| Target | Java | Maven command | Status goal |
|---|---:|---|---|
| Paper 1.20.1 | 17 | `mvn -s .mvn/settings.xml -B clean verify` | Primary target |
| Paper 1.21.11 | 21 | `mvn -s .mvn/settings.xml -B -Ppaper-1.21.11 clean verify` | Supported target |
| Paper 26.3 | 25 | `mvn -s .mvn/settings.xml -B -Ppaper-26.3 clean verify` | Experimental Paper alpha target |

Paper 26.3 is an experimental API line. Its Maven version range follows PaperMC's documented 26.3 dependency format and resolves an available published build; this can move as new builds are published. Compatibility is not guaranteed. Maven Shade Plugin 3.6.2 is used to handle Java 25 class files. Each target produces a separately named JAR in `target/`.

## GitHub Actions

The workflow at `.github/workflows/build.yml` is configured to run Maven compilation and unit tests for all three targets on relevant pushes and pull requests. The 26.3 job is experimental and is allowed to fail without hiding the stable-target results. Each successful job uploads its JAR as a workflow artifact.

You can also start the workflow manually from GitHub Actions using **Run workflow**. A configured workflow is not proof of a successful run; inspect its actual result before using the JAR on a live server.

## Installation

1. Build or download the JAR artifact matching the server's Minecraft/Paper and Java version.
2. Place the JAR in the server's `plugins/` directory.
3. Start the server once to create `plugins/SigmaClutchServerPlugin/`.
4. Stop the server before editing JSON configuration.
5. Edit `config.json` and files in `configs/`.
6. Restart the server.

Do not use the Java 21 or Java 25 artifact on a Java 17 runtime.

## Default enablement

Only Lava Dupe is enabled by default. Crafting Dupe, Item Frame Dupe, Dropped Item Timer, Dupe Audit and Smart Dupe Limits are disabled by default in `config.json`. All optional module config files are generated on first startup even while their modules remain disabled.

### Lava Dupe

The current implemented layout is a lava block with an air block directly below it and a hopper directly below that air block. An item entity must receive a LAVA damage event while inside the lava block. On a successful attempt, the original stack plus the permitted extra amount is inserted into the hopper and the dropped entity is consumed. If the hopper cannot fit the complete output, the attempt is not performed.

### Crafting Dupe

This is a configurable first implementation of the written mechanic, not a claim that it reproduces an undocumented server-specific exploit exactly. A player drops an item, then clicks a matching crafting result while the dropped item is nearby. After `required_clicks`, the dropped stack is converted into an inventory stack with extra items based on click count. The result is capped at 99. The recipe result and dropped item must have the same material type.

### Item Frame Dupe

When an item frame containing an item is broken by an entity, the plugin schedules the configured number of additional copies. Vanilla's normal item-frame drop is left intact; `extra_copies` means additional copies. This module is disabled by default.

### Dropped Item Timer

The default lifetime is 10 seconds. `name_template` uses the `{time}` placeholder; default `{time}s` renders as `10s`. If an item already has a custom name, that name is appended to the timer label and restored when the timer shuts down. Expiry is stored on the item entity, so it survives chunk unload/reload; one shared scheduler updates tracked items and newly loaded chunks are scanned. When `antitimerexploit` is enabled, a successful merge inherits the earliest expiry among its tracked inputs.

### Dupe Audit

When enabled, writes audit events asynchronously to `logs/audit.log`, rotating one previous file as `audit.log.1`. Records include timestamp, player name/UUID when available, world, module, item, requested/granted extra count and outcome. No player IPs, credentials or tokens are collected. Console logging is separately configurable.

### Smart Dupe Limits

When enabled, partial remaining allowance is honored: if a request is for 10 extra items and only 2 remain, at most 2 are granted; if none remain, the attempt is blocked. Proposed initial defaults in the config are 100 extra items per player per 60-second window, 1000 server-wide per window, 64 per event and a 1-second cooldown per dupe module. Cooldowns can be adjusted separately in `module_cooldowns_ms`. Counters are in-memory and reset on server restart. These values can be adjusted. The feature is off by default.

## Central protections

Every implemented dupe module calls the same `DupeCoordinator`, which checks the shared `AntiDupeService` before applying chance and Smart Dupe Limits. The global blocked-item list and container/shulker protection are in `config.json`. Each module config also supports `blocked_items` and an optional `allowed_items` whitelist. These local rules can only add restrictions and cannot override global denials.

## Security and privacy

- No runtime HTTP requests, webhooks, telemetry, analytics or remote code loading.
- No hidden commands or permissions; this first release adds no plugin commands.
- No obfuscated source.
- Configuration and audit output are stored only under the plugin data folder.
- Gson is shaded into the plugin JAR to avoid relying on an undeclared server library at runtime. Paper API itself is provided by the server and is not bundled.
- The plugin does not collect player credentials, IP addresses or tokens.

## Testing status

The Lava Dupe checks hopper capacity before requesting/consuming Smart Dupe Limits allowance, so a full hopper does not consume a player's configured dupe quota.

The repository includes a JUnit test for shared limit math and a GitHub Actions workflow configured to compile/test all targets. A successful build is not a substitute for in-game testing. The dupe mechanics still need verification on private test servers for each target before being described as gameplay-tested.
