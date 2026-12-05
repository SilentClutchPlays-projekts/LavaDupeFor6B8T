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
6. Restart the server, or use the OP-only `/SigmaClutchServerPlugin restart` command after installing a version that includes the admin command.

Do not use the Java 21 or Java 25 artifact on a Java 17 runtime.

## Default enablement

Only Lava Dupe is enabled by default. Crafting Dupe, Item Frame Dupe, Dropped Item Timer, Dupe Audit and Smart Dupe Limits are disabled by default in `config.json`. All optional module config files are generated on first startup even while their modules remain disabled.

### Lava Dupe

**Lava protection:** dropped item entities are watched briefly after spawning and are also handled by lava-damage events. When an item is in lava and a hopper exists in the same vertical X/Z column up to `maximum_lava_to_hopper_distance` blocks below, the item is made invulnerable to prevent it being destroyed even if no Bukkit damage event is emitted for that item. Its previous invulnerability state is restored after it leaves the lava. The default and hard maximum are `10` blocks. This protection does not depend on the dupe succeeding, the hopper having room, the item's material being allowed, or the configured chance. **Duplication:** the item may touch source lava or the downward-flowing lava block directly below that source. When it touches flowing lava, the plugin resolves the source block immediately above it. Below the source, it skips that downward-flowing lava and air, then requires the hopper to be the first solid/non-flowing-liquid block. If flowing lava directly occupies the first block below the source, a hopper two blocks below the source is accepted; otherwise `minimum_lava_to_hopper_distance` defaults to `3` (two air blocks). The configured maximum defaults to `10`. The full original stack plus the permitted extra amount is inserted into the hopper. If the hopper cannot fit the complete output or a central protection rejects the attempt, the item remains protected from lava rather than burning.

### Operator commands

The root command is `/SigmaClutchServerPlugin`; the short alias is `/scsp`. Player senders must be server operators (OP). The console may also execute the commands.

| Command | Description |
|---|---|
| `/SigmaClutchServerPlugin help` | Show available commands |
| `/SigmaClutchServerPlugin restart` | Rebuild/re-register runtime modules from the current JSON configs |
| `/SigmaClutchServerPlugin reload` | Reload JSON configs and runtime modules |
| `/SigmaClutchServerPlugin status` | Show enabled/disabled states |
| `/SigmaClutchServerPlugin enable <module>` | Enable a module and save `config.json` |
| `/SigmaClutchServerPlugin disable <module>` | Disable a module and save `config.json` |
| `/SigmaClutchServerPlugin debug <on|off>` | Change the debug setting and reload |
| `/SigmaClutchServerPlugin version` | Show plugin and runtime versions |

Module names: `lava`, `crafting`, `item_frame`, `timer`, `audit`, `limits`. The short alias works identically, for example `/scsp status`.

### Crafting Dupe

A player drops an item and rapidly clicks recipes in the recipe book or clicks the crafting result in either the 2×2 player crafting grid or a 3×3 crafting table. Both Paper's `PlayerRecipeBookClickEvent` and the crafting result slot's `InventoryClickEvent` count as triggers; the result-slot handler logs the view type, raw slot, slot type and action during an active session to expose any missed click path. After at least `min_clicks` qualifying clicks (default 3), the dropped item is returned as an exact **99-count stack**. The clicked recipe output material does not need to match the dropped material: the click is the trigger, and the dropped stack is what returns. The 99 stack is inserted directly into an empty player-inventory slot rather than through `Inventory.addItem()`, because `addItem()` splits stacks at the normal material limit. The returned stack has no custom item metadata, so its material identity remains the same as ordinary items. The source entity is kept unavailable for pickup for `session_seconds` (default 15 seconds), its session follows item-entity merges, and the optional Dropped Item Timer temporarily pauses expiry of that entity while the session is active. If the attempt expires or is rejected by a shared protection/limit, pickup is restored and normal timer behavior resumes. With `plugin.debug` enabled, the console logs recipe-book selections, inventory clicks, accepted triggers and authorization results.

### Item Frame Dupe

When a player removes the displayed item from an item frame, the plugin handles Paper's `PlayerItemFrameChangeEvent` only when its action is `REMOVE`. Rotating an item or placing an item into a frame does not trigger the dupe, and breaking the frame itself is not the trigger. The framed stack is snapshotted at the removal event and the configured additional copies are dropped on the next tick. Vanilla's normal removed-item drop is left intact; `extra_copies` means extra copies in addition to the one vanilla item. With `plugin.debug` enabled, the console logs the frame action, captured item and authorization result. This module is disabled by default.

### Dropped Item Timer

The default lifetime is 10 seconds. `name_template` uses the `{time}` placeholder; default `{time}s` renders as `10s`. If an item already has a custom name, that name is appended to the timer label and restored when the timer shuts down. Expiry is stored on the item entity, so it survives chunk unload/reload and plugin/server reloads; shutdown restores the original visible name but deliberately keeps the persisted expiry metadata, so restarting does not reset item lifetimes. One shared scheduler updates tracked items and newly loaded chunks are scanned. When `antitimerexploit` is enabled, a successful merge inherits the earliest expiry among its tracked inputs.

### Dupe Audit

When enabled, writes audit events asynchronously to `logs/audit.log`, rotating one previous file as `audit.log.1`. Records include timestamp, player name/UUID when available, world, module, item, requested/granted extra count and outcome. No player IPs, credentials or tokens are collected. Console logging is separately configurable.

### Smart Dupe Limits

When enabled, partial remaining allowance is honored: if a request is for 10 extra items and only 2 remain, at most 2 are granted; if none remain, the attempt is blocked. Proposed initial defaults in the config are 100 extra items per player per 60-second window, 1000 server-wide per window, 99 per event and a 1-second cooldown per dupe module. Existing version-1 configs with the old generated default of 64 are migrated to 99 once so the required Crafting Dupe 99-stack can pass through the configured event limit. Cooldowns can be adjusted separately in `module_cooldowns_ms`. Counters are in-memory and reset on server restart. These values can be adjusted. The feature is off by default.

## Central protections

Every implemented dupe module calls the same `DupeCoordinator`, which checks the shared `AntiDupeService` before applying chance and Smart Dupe Limits. The global blocked-item list defaults to empty, so every material is allowed unless the owner adds it to `global_anti_dupe.blocked_items`. Container/shulker protection remains a separate configurable safety check in `config.json`. Each dupe config supports only a local `blocked_items` blacklist. All materials are allowed by default unless blocked by the global or relevant module blacklist. There is no whitelist. Existing `allowed_items` keys are removed from module configs on startup.

## Security and privacy

- No runtime HTTP requests, webhooks, telemetry, analytics or remote code loading.
- The documented `/SigmaClutchServerPlugin` (alias `/scsp`) administration commands require OP for player senders; console access is supported. The `sigmaclutch.admin` permission defaults to OP.
- No obfuscated source.
- Configuration and audit output are stored only under the plugin data folder.
- Gson is shaded into the plugin JAR to avoid relying on an undeclared server library at runtime. Paper API itself is provided by the server and is not bundled.
- The plugin does not collect player credentials, IP addresses or tokens.

## Testing status

The Lava Dupe checks hopper capacity before requesting/consuming Smart Dupe Limits allowance, so a full hopper does not consume a player's configured dupe quota.

The repository includes a JUnit test for shared limit math and a GitHub Actions workflow configured to compile/test all targets. A successful build is not a substitute for in-game testing. The dupe mechanics still need verification on private test servers for each target before being described as gameplay-tested.
