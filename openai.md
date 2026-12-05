# SigmaClutchServerPlugin — Project Brief for ChatGPT

Last updated: 2026-12-05

## 1. Project overview

Build a Minecraft Paper plugin named **SigmaClutchServerPlugin** for the **6b8t** anarchy server.

- Server platform: Paper
- Minecraft version: 1.20.1
- Target Java version: Java 17
- Build system: Maven
- Main output: `SigmaClutchServerPlugin.jar`
- Deliverables: complete Java source code, Maven project, configuration files, README, and compiled JAR.
- The plugin is being developed for the server owner. The owner must receive the full source code so they can inspect and build it themselves.
- The previous lava-dupe plugin reportedly contained an unauthorized backdoor. This project must be transparent and must not contain backdoors, hidden commands, telemetry, undisclosed network connections, or code downloaded at runtime.

**Important workflow preference:** Plan the architecture and behavior first. Do not start writing implementation code until the user explicitly says to begin coding.

## 2. Core architecture

The plugin must be modular and extensible. Each feature should have its own Java class/file so adding a new feature does not require rewriting the entire plugin.

### Mandatory GitHub repository layout

The GitHub repository is `SilentClutchPlays-projekts/LavaDupeFor6B8T`.

**All plugin code and build/runtime project files must be inside the repository's `code/` directory.** Do not put Java source files, Maven build files, plugin resources, runtime configuration files, or other implementation code at the repository root. The root is reserved for project documentation such as this `openai.md` (and optionally a short repository-level README).

Use this structure as the baseline (package names may be selected during architecture planning):

```text
LavaDupeFor6B8T/
├── openai.md
├── README.md                 # optional repository overview only
└── code/
    ├── pom.xml
    ├── README.md             # build instructions and plugin documentation
    ├── config.json
    ├── configs/
    │   ├── lava_dupe_config.json
    │   ├── crafting_dupe_config.json
    │   ├── item_frame_dupe_config.json
    │   └── dropped_item_timer_config.json
    └── src/
        └── main/
            ├── java/
            │   └── .../
            │       ├── SigmaClutchServerPlugin.java
            │       ├── core/
            │       ├── config/
            │       ├── antidupe/
            │       │   └── AntiDupeService.java
            │       ├── dupe/
            │       │   ├── LavaDupe.java
            │       │   ├── CraftingDupe.java
            │       │   └── ItemFrameDupe.java
            │       └── features/
            │           └── DroppedItemTimer.java
            └── resources/
                └── plugin.yml
```

The compiled JAR should be produced by the Maven build in `code/` (normally under `code/target/`). Generated build output may be excluded from Git if appropriate, but the complete source and everything needed to build the plugin must remain in `code/`.

**Persistent planning-document workflow:** Whenever the user approves or requests a change to the project plan, architecture, requirements, configuration, or feature list, update the root `openai.md` in this GitHub repository during that same task. First fetch the current GitHub version, merge the new decision without discarding existing requirements, then commit the updated file. Treat the GitHub copy as the canonical project brief; do not update only a local/downloadable copy. If the GitHub update cannot be completed, clearly tell the user and do not claim it was synchronized.

Architecture requirements:

- Each dupe is an independent module/class.
- Every dupe must call the same central `AntiDupeService` before performing any duplication; this is a required shared pipeline, not optional per-module behavior.
- Each additional plugin feature should be implemented in its own `.java` file where practical.
- Use shared interfaces/base classes and event registration so modules can be enabled or disabled independently.
- Keep global configuration separate from per-dupe configuration.
- Validate configuration values safely at startup.
- Unknown or invalid settings should produce clear console warnings and safe defaults, not crash the server.
- Do not silently overwrite an existing user configuration when updating the plugin.
- Include a configuration version and a safe migration strategy for future updates.
- Avoid unnecessary dependencies and external services.

### 2.1 Default feature enablement policy

**Only Lava Dupe is enabled by default.** This is an explicit requirement because the server owner originally requested the lava dupe; the other features are optional additions and must not activate unexpectedly.

- `dupes.lava.enabled`: `true` by default.
- `dupes.crafting.enabled`: `false` by default.
- `dupes.item_frame.enabled`: `false` by default.
- Every additional feature module, including the dropped-item despawn timer, is `false` by default unless the user later explicitly changes this policy.
- The owner can independently enable or disable each feature through documented configuration settings or the OP-only admin commands described in section 7.2.
- A disabled module must not register active gameplay behavior or alter the server.

This allows the owner to keep the requested lava dupe active while selectively enabling extra features when desired.


## 2.2 Minecraft and Java compatibility targets

The project should be designed for multiple Minecraft/Paper versions instead of being permanently tied to one server version.

### Compatibility tiers

1. **Paper 1.20.1** — primary legacy target; preserve compatibility with the original 6b8t deployment. The existing Java 17 project baseline remains the minimum bytecode target for this build unless testing shows a specific server/API requirement that forces a change.
2. **Paper 1.21.11 + Java 21** — supported target. Aim for all approved plugin modules and features to work.
3. **Paper 26.3 + Java 25** — experimental target. Aim to make as many features work as practical, but do not promise full compatibility. Individual features may be marked unsupported or disabled if API changes prevent safe operation.

Paper's current official requirements table lists Java 21 for Paper 1.20–1.21.11 and Java 25 for Paper 26.1+. Therefore, the server runtime must use the Java version required by its Paper release; the plugin's Java bytecode target is a separate build decision. A Java 17-targeted plugin artifact can run on newer Java runtimes, but that alone does not guarantee compatibility with changed Paper/Minecraft APIs. See the official Paper requirements: https://docs.papermc.io/paper/getting-started/

### Build and compatibility strategy

- Keep shared gameplay logic in common modules wherever possible.
- Isolate version-sensitive Paper/Bukkit API interactions behind compatibility adapters or version-specific source/build modules.
- Produce separate, clearly named build artifacts where necessary, rather than forcing one JAR to reference APIs unavailable on older server versions.
- The 1.20.1 build must not accidentally include classes compiled for Java 21 or Java 25.
- The 1.21.11 build must target a Java version supported by that server (Java 21).
- The 26.3 experimental build must target Java 25 and be built/tested against the corresponding Paper API.
- Use Maven profiles or a multi-module Maven layout if that proves the cleanest maintainable approach.
- Keep the same documented config format and migrate settings safely between compatible builds. Do not silently discard settings when moving between server versions.
- Add a startup compatibility check that clearly reports Minecraft/Paper version, Java runtime version, detected compatibility tier, and any disabled/unsupported modules.
- A feature must fail safely and clearly if its required API is unavailable; one unsupported feature must not prevent unrelated supported features from loading.
- Maintain a per-feature compatibility matrix in the README, distinguishing **supported/tested**, **experimental**, and **unsupported**. Never label a version or feature as tested unless it has actually been built and tested on that target.
- Keep the original 6b8t/Paper 1.20.1 target intact while adding newer-version support; do not make a newer API a mandatory dependency of the legacy build.

## 3. Configuration layout

### 3.1 Main `config.json`

This file controls global settings and which modules are enabled.

Planned global settings:

- Plugin enabled/disabled.
- Debug logging.
- Global anti-dupe item toggle.
- Global anti-dupe item list.
- Global shulker-container check toggle.
- Per-dupe module enable toggles.
- Per-dupe chance values (or references to per-module chance settings).
- Per-feature enable toggles, including the dropped-item timer.
- General logging and safety options.

Illustrative structure (not final schema):

```json
{
  "config_version": 1,
  "plugin": {
    "enabled": true,
    "debug": false
  },
  "global_anti_dupe": {
    "enabled": true,
    "blocked_items": [],
    "check_shulkers": true
  },
  "dupes": {
    "lava": {
      "enabled": true,
      "chance": 100,
      "config": "configs/lava_dupe_config.json"
    },
    "crafting": {
      "enabled": false,
      "chance": 100,
      "config": "configs/crafting_dupe_config.json"
    },
    "item_frame": {
      "enabled": false,
      "chance": 100,
      "config": "configs/item_frame_dupe_config.json"
    }
  },
  "features": {
    "dropped_item_timer": {
      "enabled": false,
      "config": "configs/dropped_item_timer_config.json"
    },
    "dupe_audit": {
      "enabled": false
    },
    "smart_dupe_limits": {
      "enabled": false,
      "config": "configs/smart_dupe_limits_config.json"
    }
  }
}
```

The global blacklist defaults to an empty list: every material is allowed by default. The owner adds materials to the blacklist explicitly. Shulker/container protection remains a separate toggle.

### 3.2 Per-module config files

Each dupe has its own JSON file in `configs/`:

- `configs/lava_dupe_config.json`
- `configs/crafting_dupe_config.json`
- `configs/item_frame_dupe_config.json`

The dropped-item timer has its own independent file:

- `configs/dropped_item_timer_config.json`

Each module should have detailed, independent settings, including its own local item blacklist only and optional module-specific shulker checks if the final design calls for them.

### 3.3 Chance behavior

Every dupe module must have a configurable chance value.

- `100` means 100% chance.
- Values from `0` to `100` represent the configured percentage.
- Values greater than `100` must be safely clamped/treated as `100`, meaning guaranteed success. They must never cause a crash.
- Values below `0` should be safely clamped/treated as `0` or rejected with a warning and safe default. Decide consistently during implementation.
- Chance calculations should be centralized in a shared utility so every dupe uses the same validated behavior.
- Debug logs should make the effective chance clear.

## 4. Global anti-dupe protections

The main `config.json` should provide a global anti-dupe system so the server owner does not have to repeat the same blocked-item list in every dupe config.

Required global options:

- `enabled`: turns the global anti-dupe item filter on/off.
- `blocked_items`: list of item types that must not be duplicated by any dupe module.
- `check_shulkers`: global toggle. When enabled, if an item being considered for duplication is inside a shulker box/container item, that item must not be duplicated.
- Global checks should run consistently across all dupe modules.
- Each module may additionally support its own local restrictions, but global restrictions must be applied centrally and consistently.
- Clearly define how nested shulker boxes and items inside other containers are handled; avoid infinite recursion and malformed item data.
- The global protection should be possible to disable intentionally through configuration.

### 4.1 Shared central AntiDupeService

All dupe modules must use one shared anti-dupe service, implemented as a separate class such as `antidupe/AntiDupeService.java`.

- Every dupe must call this same service before it creates, drops, inserts, or otherwise grants any duplicate.
- No dupe module may reimplement or bypass the global anti-dupe logic.
- The service receives the item and relevant context and returns a clear allow/deny result, including a reason.
- It centrally applies the global enable toggle, global blocked-item list, shulker/container checks, and common safety rules.
- Module-specific restrictions may add further denials, but must never override a global denial.
- Future dupe modules must use this same service automatically as part of their required integration contract.
- Define recursive handling for nested shulkers/containers safely, with bounded traversal and malformed-data protection.

## 5. Planned dupe modules

### 5.1 Lava dupe

Desired visible setup/behavior, as described by the user:

1. There are two air blocks vertically aligned.
2. A hopper is directly below the lower air block.
3. Lava is placed in the upper air block.
4. A player drops an item into the lava.
5. The hopper should receive two copies of the item.

The user supplied this reference video:
https://www.youtube.com/watch?v=ndcgpuNDYBw

The video has not been independently inspected in this project context. Treat the written description above as the current specification until the user provides further details or a verifiable video description.

Potential settings to plan for (final list to be agreed):

- Module enabled.
- Chance.
- Allowed/blocked worlds.
- Allowed/blocked regions.
- Item blacklist only.
- Hopper detection/range.
- Required lava and air-block arrangement.
- Per-player cooldown.
- Maximum duplicated stack amount.
- Logging/debug output.
- Whether the setup must be exact or configurable.

### 5.2 Crafting dupe

Desired behavior:

1. The player drops an item.
2. The player repeatedly clicks/crafts a recipe while the dropped item is in the relevant state.
3. The more qualifying clicks occur, the larger the resulting stack becomes.
4. The intended click range is approximately 3–5 clicks, but it should be configurable.
5. The resulting stack size must never exceed **99**.
6. The system must support configurable blocked items.
7. The global anti-dupe list and global shulker check must also apply.

Potential settings to plan for:

- Module enabled.
- Chance.
- Minimum and maximum qualifying clicks.
- Stack growth per click or a configurable click-to-stack curve.
- Maximum resulting stack size, hard-capped at 99.
- Recipe/material restrictions.
- Item blacklist only.
- Per-player cooldown.
- World/region restrictions.
- Debug logs.
- Behavior when the player stops clicking, closes the inventory, changes recipe, disconnects, or the dropped item is picked up by another player.

Do not assume that every click must add exactly one item; the user wants stack size to grow with click count. The exact formula still needs to be agreed.

### 5.3 Item frame dupe

Desired behavior:

1. A player places an item into an item frame.
2. The player hits/breaks the item frame.
3. The item frame dupe produces the configured number of copies of the framed item.
4. The number of resulting items is configurable.

Potential settings to plan for:

- Module enabled.
- Chance.
- Number of copies produced.
- Item blacklist only.
- Global anti-dupe integration.
- Global shulker check integration.
- Whether the frame itself is dropped normally.
- Whether normal item-frame drops are replaced or supplemented.
- World/region restrictions.
- Per-player cooldown.
- Debug logs.

The exact interaction semantics (punching/rotating versus breaking the frame) should be confirmed with the user before implementation.

## 6. Additional feature: dropped-item despawn timer

The user requested a feature inspired by a timer feature in an older plugin that the server later removed.

When this feature is enabled:

- Every item entity dropped into the world should receive a configurable lifetime in seconds before it despawns.
- A visible name/label should be displayed above the dropped item, showing the remaining time until despawn.
- The default display template must be the compact `{time}s` format, producing labels such as `10s`, `9s`, `8s`.
- The server owner must be able to customize the complete label text through `configs/dropped_item_timer_config.json`, without recompiling the plugin. Provide a configurable `name_template` string with the `{time}` placeholder, which is replaced with the remaining time in seconds. Examples: `{time}s` → `10s`; `Despawn in {time} seconds` → `Despawn in 10 seconds`; `The Item Despawns In {time} Seconds` → `The Item Despawns In 10 Seconds`.
- The `{time}` placeholder must be documented. If the configured template is missing, invalid, or does not contain `{time}`, use the safe default `{time}s` and log a clear warning where appropriate.
- The displayed countdown should update as time passes and remain synchronized with the item's actual remaining lifetime.
- When the timer reaches zero, the dropped item entity should despawn.
- The feature should apply consistently to dropped items regardless of whether they came from a player, a normal game event, or a plugin dupe, unless later configuration explicitly defines exceptions.
- The default lifetime is **10 seconds**, matching the behavior the user remembers from the older plugin. The duration must remain configurable in `configs/dropped_item_timer_config.json`.
- The timer configuration must include an `antitimerexploit` boolean toggle. Its default should be enabled (`true`) unless the user later changes this.
- When `antitimerexploit` is enabled, if two or more item entities/stacks merge, the merged stack inherits the **smallest remaining despawn time** among all merged inputs. Example: stacks with 8 seconds and 3 seconds remaining merge into a stack with 3 seconds remaining. Merging must never reset or extend the timer beyond the shortest input timer.
- This merge rule is intended to prevent timer-reset exploits and automated item-merging contraptions that repeatedly combine items to keep them alive and create excessive server load.
- When `antitimerexploit` is disabled, use the normal configured merge/timer behavior; the exact fallback policy can be finalized during implementation.
- Consider performance on a busy anarchy server: avoid creating an unnecessarily expensive repeating task per item; use an efficient shared scheduler/update loop and clean up tracking when items are picked up, merged, unloaded, or removed.
- Do not overwrite or interfere with unrelated custom names/metadata on item entities; the timer display should be implemented in a way that can be safely managed and cleaned up.
- This is an independent optional feature and is **disabled by default**, in accordance with the global policy that only Lava Dupe is enabled on a fresh installation.

The feature should be implemented in its own class, such as `features/DroppedItemTimer.java`, and be independently toggleable by the server owner.

## 7. Additional feature design

The user wants many more plugin features over time. The design must support adding them as independent Java classes/modules.

Possible future feature categories to discuss (not yet approved requirements):

- Per-world and per-region module controls.
- Per-player permissions and bypass permissions.
- Per-player and global cooldowns.
- Detailed audit logs.
- Statistics counters.
- Admin commands for status/reload/config validation.
- Safe config reload.
- Per-module enable/disable commands.
- Duplication limits and rate limits.
- Item metadata preservation (enchantments, names, lore, damage, potion data, etc.).
- Clear handling of full inventories and unavailable hopper storage.
- Protection against duplicate processing of the same event.
- Startup diagnostics and self-checks.

Do not add features that change gameplay without the user's approval.


## 7.1 Additional approved features

The user approved two optional features for the project. Both must be disabled by default and independently toggleable by the server owner.

### Dupe Audit System

- Main-config toggle: `features.dupe_audit.enabled`.
- Default: `false`.
- When enabled, record relevant dupe activity for later review:
  - Player involved.
  - Dupe module/method.
  - Item type and quantity involved or produced.
  - Whether the central AntiDupeService allowed or denied the attempt, including the denial reason where applicable.
  - World and event timestamp, where available.
- Provide useful, searchable audit records without flooding the console.
- Do not collect credentials, tokens, IP addresses, or unrelated personal data.
- When disabled, do not register or perform audit logging behavior.
- Keep audit records in documented plugin data/log locations. Any retention/rotation policy and owner-facing viewing command should be finalized before implementation; do not silently add undocumented commands.

### Smart Dupe Limits

- Main-config toggle: `features.smart_dupe_limits.enabled`.
- Default: `false`.
- Dedicated configuration file: `configs/smart_dupe_limits_config.json`.
- The feature should allow the server owner to configure safeguards such as:
  - Per-player duplication limits over a configurable time window.
  - Separate cooldowns for each dupe module.
  - Maximum items produced by one dupe event.
  - Optional server-wide duplication limits.
  - Optional rate/volume safeguards to reduce excessive event processing and server load.
- Limits and cooldowns must be configurable, validated safely, and clearly documented.
- When disabled, it must not impose gameplay restrictions or register active limit behavior.
- The system must integrate consistently with every dupe module and must not bypass or replace the mandatory central AntiDupeService. Define a shared integration point so future dupe modules inherit the limits.
- Exact numeric defaults and the tracking windows/scopes (per player, per module, and/or server-wide) should be finalized before implementation.
- **Approved limit-exhaustion behavior: combined partial allowance and blocking.** If a player has some allowance remaining, the dupe may proceed only up to the remaining permitted amount (for example, if 2 items remain under the limit, a request for 10 may produce at most 2). If no allowance remains, the dupe attempt is blocked completely until the relevant limit resets. The same principle must be applied consistently to applicable per-player, per-module, and server-wide limits.

The user explicitly rejected the proposed World & Region Control feature because tying configuration to world names would make it fragile when world names change. Do not add that feature to the approved scope unless the user later requests it.

## 8. Security and source-code transparency

Security is a major project requirement because the previous plugin reportedly contained a backdoor.

Mandatory requirements:

- No backdoor or hidden admin access.
- No hidden commands or undocumented permissions. The approved OP-only administration commands are fully listed and documented in section 7.2.
- No outbound HTTP requests, webhooks, telemetry, analytics, or remote code loading.
- No obfuscated or intentionally unreadable project source.
- No dynamically downloaded executable code.
- No hidden file writes outside the plugin's documented data/config/log locations.
- Do not collect player credentials, tokens, IPs, or unrelated personal data.
- All commands and permissions must be documented, including the approved OP-only administration command set in section 7.2.
- Log important dupe events and configuration errors without exposing sensitive data.
- Keep the source code buildable from the supplied Maven project.
- Document all dependencies and why they are needed.
- Provide the owner with all source files and build instructions.

## 9. Reliability and server safety

- Target Paper 1.20.1 and Java 17.
- Do not block the main server thread with slow operations.
- Validate all JSON values and material names.
- Handle null, missing, malformed, and outdated configuration files safely.
- Prevent accidental repeated processing of the same event.
- Avoid item loss or unintended item multiplication outside the configured dupe behavior.
- Handle server shutdown/restart and player disconnects safely.
- Do not crash if chance is configured above 100; treat it as 100%.
- Keep logs useful but avoid flooding the console.
- Test each dupe module independently and test interactions with the global anti-dupe system.

## 10. Planning questions still open

Before implementation, clarify:

1. Exact formula for crafting dupe stack growth based on click count.
2. Whether the crafting dupe should use a fixed click threshold or a configurable curve.
3. Exact item-frame trigger: punching/rotating the frame or breaking it.
4. Whether item-frame output replaces the normal framed-item drop or adds copies to it.
5. Exact lava setup detection and hopper behavior.
6. Final global blocked-item list.
7. Whether per-module local blacklists supplement the global list or can override it (recommended: local restrictions may add restrictions but never bypass global restrictions).
8. The dropped-item timer's fallback merge policy when `antitimerexploit` is disabled. The label format is decided: default `{time}s`, with an owner-editable `name_template` using `{time}` as the seconds placeholder.
9. Which additional features should be included in the first release.

## 11. Development workflow

1. Finish and approve the written specification.
2. Agree on the final config schema and defaults.
3. Design the modular Java architecture.
4. Implement one module at a time.
5. Build with Maven for Java 17.
6. Review source for suspicious network access, hidden commands, unexpected file operations, and unnecessary dependencies.
7. Test on a private Paper 1.20.1 test server.
8. Deliver the complete project source, configuration examples, README, and compiled JAR.

**Do not claim a module is tested unless it has actually been built and tested.**


## 12. Initial implementation progress

The user explicitly authorized implementation on 2026-12-05. The first implementation has been committed under `code/`; this is an initial build candidate, not yet a release or a claim of successful in-game testing.

### Implemented project structure

- Maven project and Java source are inside `code/`.
- Main entry point: `SigmaClutchServerPlugin.java`.
- Shared JSON config loader with safe in-memory defaults and no automatic overwriting of malformed existing files.
- Shared `AntiDupeService`, `DupeCoordinator`, chance validation, and `SmartDupeLimits`.
- Separate classes for Lava Dupe, Crafting Dupe, Item Frame Dupe, Dropped Item Timer, and Dupe Audit.
- Gson is shaded into the plugin JAR; Paper API is a provided dependency.
- A small JUnit test suite covers shared limit math and chance clamping.

### Initial implementation interpretations to verify

These are the first code interpretations needed to make progress while some earlier gameplay questions remain open. They must be verified on a private test server and can be revised after the user tests them:

- Lava Dupe currently interprets the setup as a lava block directly above one air block, with a hopper directly below that air block. A successful event inserts the original amount plus an equal permitted extra amount into the hopper.
- Crafting Dupe currently tracks a player's dropped item and counts matching crafting-result clicks within the configured range. It accepts a configurable minimum/maximum click burst (initially 3–5 clicks), waits for a configurable click idle timeout, then converts the dropped stack into an inventory stack with extra items based on the actual click count, capped at 99. Normal crafting clicks are not cancelled. This is an initial configurable interpretation, not a confirmed reproduction of the reference exploit.
- Item Frame Dupe currently triggers when an item frame is broken by an entity. `extra_copies` means copies added in addition to the normal vanilla framed-item drop. Both choices remain subject to user review.
- Smart Dupe Limits initial sample values are 100 extra items per player per 60-second window, 1000 extra items server-wide per 60-second window, 64 extra items per event, and 1000 ms cooldowns per module. The feature remains disabled by default; the values are editable and are not yet user-approved production defaults.
- The initial global blocked-item list is only a conservative sample (`BEDROCK`, `COMMAND_BLOCK`); the final list remains open.
- Each dupe config supports only a local `blocked_items` blacklist. All materials are allowed by default unless blocked by the global or relevant module blacklist. Existing `allowed_items` keys are removed during startup migration.
- The timer stores expiry metadata on the item entity so remaining time survives chunk unload/reload; the timer scans already-loaded items and handles newly loaded chunks. The non-antitimerexploit fallback keeps the target entity's existing timer; the anti-exploit mode applies the shortest remaining expiry after a successful merge.

### GitHub Actions build workflow

The repository now contains `.github/workflows/build.yml`, with Maven verification jobs for:
- Paper 1.20.1 / Java 17.
- Paper 1.21.11 / Java 21.
- Paper 26.3 / Java 25 (experimental, allowed to fail independently).

Each successful job is configured to upload its target-specific JAR as a workflow artifact. The 26.3 build is pinned to a Paper alpha API build and is explicitly experimental. A workflow file being committed does not itself prove a workflow run succeeded; record actual run results separately.

### Current verification status

- Source files and build workflow have been committed.
- **GitHub Actions run #14** (commit `d34632cf3fe44ea1a8fa63fe97a6c1b0a9ea4a07`) completed successfully for all three targets and uploaded all three JAR artifacts:
  - Paper 1.20.1 / Java 17 — Maven verify passed; 4 tests passed.
  - Paper 1.21.11 / Java 21 — Maven verify passed; 4 tests passed.
  - Paper 26.3 / Java 25 — Maven verify passed; 4 tests passed (experimental target).
- The 26.3 build uses Shade Plugin 3.6.2 to handle Java 25 class-file major version 69.
- **No in-game test has been performed.** CI verifies compilation and unit tests, not the live gameplay behavior of the dupe mechanics. Do not call the plugin fully gameplay-tested until private Paper servers have verified the mechanics.


## 13. Blacklist-only item filtering policy (2026-12-05)

- All Minecraft materials are allowed by default.
- The global `global_anti_dupe.blocked_items` list blocks listed materials for every dupe module while the global anti-dupe filter is enabled.
- Each dupe's local `blocked_items` list may add module-specific denials and cannot override the global blacklist.
- No whitelist or `allowed_items` behavior is supported. Existing `allowed_items` keys are removed from module JSON files during startup migration.

## 14. Crafting Dupe reliability update (2026-12-05)

- User reports Crafting Dupe still fails on Paper 1.20.1 / Java 17, while Dropped Item Timer works.
- Detect crafting output using raw view slot 0 in both player crafting and workbench inventories.
- Apply a short pickup delay to the dropped source item so it remains present during the click burst.
- Default click idle timeout is 20 ticks (1 second), replacing the old 5-tick default. Existing configs migrate old default 5 to 20.
- Debug mode logs tracked drops, accepted/ignored output clicks, session completion and rejection reasons.
- This is a code-side reliability improvement, not in-game verification; user testing remains required.


The global default blacklist was changed to an empty list on 2026-12-05, so no material types are blocked by default. The separate `check_shulkers` safety toggle remains enabled unless the owner disables it.

## 13. Confirmed dupe repair requirements (2026-12-05)

The user confirmed that **none of the three dupe modules work in their in-game tests**. Treat successful Maven/GitHub Actions builds as compile verification only, never as proof that a dupe works in-game.

### Lava protection and duplication

- Every dropped item entity that is taking lava damage must be protected from lava damage whenever a hopper is present in the same vertical X/Z column no more than **10 blocks below** the item.
- The protection is independent of whether duplication succeeds. It must still cancel lava damage if the hopper is full, the item is blacklisted, the configured chance misses, or Smart Dupe Limits deny the attempt.
- The protection search may find a hopper anywhere below the item in that vertical column within 10 blocks; it must not require the exact duplication arrangement.
- Actual duplication remains stricter: the item must be in source lava, the first non-air block below the lava must be the hopper, and the minimum distance defaults to 3 blocks (two air blocks between lava and hopper). The maximum configured distance is 10 blocks.
- Add debug output explaining protection, layout checks, hopper capacity, authorization and successful insertion.

### Crafting dupe

- A player drops an item and clicks a non-empty crafting result in either the player crafting grid or a crafting table while the dropped item remains nearby.
- The recipe output material does not need to match the dropped item's material. The crafting click is the trigger; the tracked dropped stack is the stack to duplicate.
- Count qualifying result-slot clicks, wait for the configured idle timeout, and grant the configured extra amount while keeping the final stack size at or below 99.
- Debug output must expose session creation, accepted clicks, expiry, range checks and authorization outcomes.

### Item-frame dupe

- A non-empty item frame broken by an entity should produce the configured number of additional copies of the framed item after the break completes.
- Preserve the vanilla item-frame drop; configured copies are additional.
- Capture the frame item before scheduling the post-break task, prevent duplicate processing of the same frame, and log each decision when debug mode is enabled.

### Verification policy

- Crafting sessions must survive the source item merging into another item entity; move the tracked session to the merge target and restore it if a later listener cancels the merge. Keep the dropped source item unavailable for pickup for the full 15-second interaction window.
- The lava protection column is measured directly below the dropped item's own block column, not merely below a potentially adjacent damage-source block. The actual damage-source block is still preferred when checking that the item is inside lava.
- Dropped Item Timer expiry data must persist through plugin/server reloads. Shutdown restores the original visible custom name but must not delete the persisted expiry metadata.
- Keep the unit tests and three-target build checks, but distinguish compilation from gameplay verification.
- Do not describe Lava Dupe, Crafting Dupe or Item Frame Dupe as working until each has been exercised on an actual Paper server with the documented setup and the user confirms the result.

## 14. User-confirmed behavior corrections (2026-12-05)

The user clarified that the prior implementations still did not work in their Paper 1.20.1 / Java 17 test server. Their Crafting Dupe target is specifically:
- Drop an item entity.
- Rapidly craft/collect a recipe output at least three times.
- Return the **same dropped item type** to the player's inventory as an exact 99-count stack.
- The crafted recipe output does not need to match the dropped item material; crafting is only the trigger.
- Preserve the 99 count by inserting directly into an empty player inventory slot. Do not use `Inventory.addItem()` for this overstack because the Bukkit inventory helper splits oversized stacks at the material maximum.
- Do not attach custom item metadata to the returned item; it must remain the ordinary material and be compatible with legitimate items of that material.
- Keep the dropped source entity unavailable for pickup for an 8-second session (shorter than the optional default 10-second dropped-item timer). On session expiry or any failed/denied attempt, restore pickup immediately so the item is not left stuck. Use Bukkit's `CraftItemEvent`, not a generic inventory click event, to detect actual recipe crafts. The API describes it as firing when a recipe item is completed in a crafting matrix.
- If the inventory has no empty slot, drop the exact 99-count stack at the player's feet rather than splitting or deleting it.

Lava Dupe reliability:
- Do not depend exclusively on a damage event to discover that an item entered lava. Inspect item spawn/drop and monitor relevant items briefly as they move; use the item bounding box to locate the lava block and handle `EntityDamageEvent` as an additional path.
- When the item is inside lava and a hopper exists in its X/Z column within 10 blocks below, protect the item even if the dupe layout is not valid or duplication is denied. Preserve and restore the entity's previous invulnerability flag after it leaves lava.
- Preserve the exact source-lava + first-non-air hopper layout for duplication. Hopper protection and duplicate attempt remain independent.

Item Frame Dupe reliability:
- Listen to the general `HangingBreakEvent`, not only `HangingBreakByEntityEvent`, so any non-cancelled item-frame removal event is caught.
- Snapshot the framed item immediately and issue configured extra copies on the next tick. Do not require `frame.isValid()` to become false after one tick as a condition for copying.

Default configuration:
- Only `dupes.lava.enabled` is true on a fresh install.
- Crafting, Item Frame, Dropped Item Timer, Dupe Audit and Smart Dupe Limits are false by default.
- Smart Dupe Limits config defaults to disabled and to a max of 99 items per event, so the exact Crafting Dupe overstack is not capped below 99 when an owner intentionally enables the limits feature and leaves the other defaults unchanged.
- Existing server-side JSON config files are intentionally not overwritten during plugin updates. Existing installations must manually change old feature toggles where needed; fresh-install defaults do not rewrite an existing `plugins/SigmaClutchServerPlugin/config.json`. One targeted migration upgrades the old generated Smart Dupe Limits event cap of 64 to 99 so it can authorize the required Crafting Dupe stack.

Testing policy remains: successful Maven/Actions runs verify compilation and unit tests, not in-game gameplay. Do not label the three dupes gameplay-working until the user tests them on a live Paper server.

## 15. Latest confirmed mechanics corrections (2026-12-05)

### Lava Dupe
- The user's real setup has source lava with a downward flowing lava block immediately below it. The item enters the flowing block, so the dupe must not reject it for not being source level 0.
- When the item touches flowing lava, resolve the source block directly above it. Duplication is allowed when this is source lava and the hopper is the first non-air/non-flowing-lava block below that source.
- If flowing lava directly occupies the first block beneath the source, allow the hopper at source distance 2, even though the older default minimum distance was 3. If there are extra air blocks, apply the normal configured minimum spacing.
- Keep the 10-block item protection independent from duplicate layout checks.

### Crafting Dupe
- The user describes spamming recipes; count both Paper's recipe-book click event and clicking a non-empty crafting result slot. Do not rely only on `CraftItemEvent`.
- During a session, debug all inventory click metadata (view type, raw slot, slot type, action), then count result-slot clicks in player crafting or workbench views.
- The default interaction window is 15 seconds. The source item is pickup-locked for that window and must be released on all failed outcomes.
- Use a shared PDC byte marker `crafting_dupe_active` while the session is active. DroppedItemTimer must pause expiry for that item until the session ends; it resumes normal expiry after the marker is removed.
- After at least three recipe/result clicks, return the dropped item as a plain exact 99-count stack, inserted directly in an empty inventory slot.

### Item Frame Dupe
- Trigger when the player removes the displayed item from an item frame, not when the frame itself is broken.
- Listen to Paper's `PlayerItemFrameChangeEvent` only for `ItemFrameChangeAction.REMOVE`. Ignore `PLACE` and `ROTATE`.
- Snapshot the frame's stored item before the change is applied and spawn the configured additional copies on the next tick. The vanilla removed item remains the original drop; `extra_copies` are additional copies.

### Default configuration policy
- Only Lava Dupe is enabled by default on a fresh install. Crafting, Item Frame and all optional feature modules remain disabled by default.
- Existing server configuration is not overwritten during updates; users may need to toggle older installed configs manually.

