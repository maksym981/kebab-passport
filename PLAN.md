# KebabPassport – milestone plan

Verified targets (November 2026):

| Item | Value | Source |
|---|---|---|
| Paper API | `io.papermc.paper:paper-api:26.3.build.263-stable` | repo.papermc.io maven-metadata |
| Java | 25 | Paper project-setup docs, server `version.json` |
| Resource pack format | 97.1 | server `version.json` (`resource_major`/`resource_minor`) |
| SQLite JDBC | bundled by Paper (`org.xerial:sqlite-jdbc:3.49.1.0` in server libraries) | Paperclip library list |
| WorldGuard | `com.sk89q.worldguard:worldguard-bukkit:7.0.21` | maven.enginehub.org |
| LuckPerms API | `net.luckperms:api:5.5` | Maven Central |
| Gradle | 9.9.3 | services.gradle.org |
| run-paper | 3.1.0 | Gradle plugin portal |
| Dialog API | `io.papermc.paper.dialog.Dialog`, `DialogInput.text/singleOption`, `DialogAction.customClick(callback, options)` | jd.papermc.io 26.3 |
| Commands | Brigadier via `LifecycleEvents.COMMANDS` from `onEnable` | Paper command docs |
| Resource packs | Adventure `ResourcePackRequest` / `ResourcePackInfo` (multi-pack) | Adventure 5 |
| Books | Adventure `Book` + `Audience#openBook` (no item given) | Adventure 5 |

## Milestones

1. **Skeleton** – Gradle (Kotlin DSL) + wrapper, `plugin.yml`, config/messages, CI workflow.
2. **Core data** – SQLite on a single writer thread, schema migrations, passports, marks,
   applications, sequential numbers, expiry logic, tamper-evident audit log with hash chain.
3. **Flows** – `/pass apply` dialog, passport offices (WorldGuard flag), clerk review with
   Approve/Reject buttons, edit/renew/revoke/reissue/residence, marks, viewing requests,
   show/inspect.
4. **Display** – book layout with bilingual labels and pixel-width wrapping, skin fetch and
   cache, bust renderer, pixel-font photo, resource pack (fonts, arms, stamp, frames) and the
   required pack prompt.
5. **Territories** – `passport-territory` / `permit-required` flags, access rules for nested
   regions, push-back and nearest-edge exit for cuboid and polygon regions, bans, per-player
   fake border wall, periodic sweep, grouped violation records.
6. **Integrations** – Discord webhooks (async queue, retry, 429 handling, flush on shutdown),
   LuckPerms city groups for DiscordSRV role sync.
7. **Quality** – unit tests (hash chain, durations/expiry, nearest edge, bust renderer,
   numbering), README with setup guides, decisions and manual test checklist.
