# KebabPassport

Passports for the **Кебабская Республика / Kebab Republic** Minecraft server: applications,
passport offices, bilingual passport books with a photo rendered from the player's skin,
residency, permits and bans for closed territories, a tamper-evident audit log and Discord
notifications.

Target: **Paper 26.3**, **Java 25**. Requires **WorldGuard** (with WorldEdit) and **LuckPerms**.
**DiscordSRV** is optional.

---

## Contents

1. [Features](#features)
2. [Installation on exaroton](#installation-on-exaroton)
3. [Resource pack hosting](#resource-pack-hosting)
4. [WorldGuard setup](#worldguard-setup)
5. [LuckPerms setup](#luckperms-setup)
6. [Discord webhooks](#discord-webhooks)
7. [DiscordSRV role sync](#discordsrv-role-sync)
8. [Commands](#commands)
9. [Permissions](#permissions)
10. [Replacing the artwork](#replacing-the-artwork)
11. [Building and testing](#building-and-testing)
12. [Decisions](#decisions)
13. [Not yet tested on a live server](#not-yet-tested-on-a-live-server)

---

## Features

- **Passports live only in the database.** A passport is never an item. It opens as a written
  book directly on screen; nothing a player holds or sends is trusted.
- **Bilingual book**: cover with coat of arms and number, personal data with a skin photo,
  issuance page with status and stamp, marks (paginated automatically) and a staff page for
  `passport.staff`. Every label reads "Русский / English".
- **Photo from the skin**: a 16×16 head-and-shoulders bust (head + hat layer, top of the
  torso and both arms with overlays; classic, slim and old 64×32 skins). The texture is
  downloaded asynchronously, cached on disk by texture hash and re-rendered automatically when
  the skin changes. A neutral silhouette is shown when the skin can't be fetched.
- **Applications** through Paper's native dialog form (`/pass apply`): date of birth, sex,
  city. One pending application per player, editable and cancellable.
- **Passport offices**: WorldGuard regions with `passport-office: allow`. Clerks review
  applications with clickable **Approve** / **Reject** buttons; the citizen must be online and
  in the same office. Edit, renew, revoke, reissue and residence changes also only work inside
  an office.
- **Numbers** `ПС-000001`, sequential and never reused. At most one non-revoked passport per
  player, enforced by a database constraint.
- **Expiry**: valid 3 months by default; reminders on join from 14 days before expiry and on
  every join once expired. Expired passports still exist and keep residency, but permits need a
  valid passport.
- **Marks**: residence, position, permit, license, ban, each with issuer, date, optional
  expiry and status. Expired and removed marks stay as history.
- **Territories**: any WorldGuard region (cuboid or polygon, nested is fine) can be linked to a
  territory with `passport-territory`. `permit-required: allow` closes it. Residents, holders
  of a permit with a valid passport, and `passport.bypass` may enter. Others are pushed back at
  the border, or moved to the nearest safe spot just outside if they end up inside (pearl,
  teleport, elytra, vehicle, login, permit expiring). Banned players are sent to the world
  spawn as soon as they touch the territory.
- **Border wall**: within ~10 blocks of a forbidden edge the player sees a red glass wall (or
  red particles) that only they can see. Only air is replaced, client-side.
- **Audit log** of every change and sensitive action with before/after values, chained with
  SHA-256 hashes. `/pass log verify` finds the first tampered entry. No command can edit or
  delete entries, and the database refuses updates and deletes on the log table.
- **Discord webhooks** (async queue, retries, 429 handling, flushed on shutdown) with Russian
  embeds and the player's head as thumbnail. Residency changes are never posted.
- **LuckPerms city groups** (`city_mimozyr`, ...) for DiscordSRV role sync.
- **Clean shutdown**: queued database writes, violation records and webhooks are flushed when
  the server stops (exaroton stops it whenever it is empty).

---

## Installation on exaroton

1. **Build or download** `KebabPassport-<version>.jar` and `KebabPassport-pack-<version>.zip`
   (with its `.sha1` file). Every push builds both in GitHub Actions (tab *Actions* → latest run
   → *Artifacts*); version tags (`v1.0.0`) attach them to a GitHub Release.
2. In the exaroton panel, open your server → **Software** and make sure it runs **Paper 26.3**.
3. **Plugins**: install **WorldEdit**, **WorldGuard** and **LuckPerms** for 26.3 from the
   exaroton plugin browser (or upload them). DiscordSRV is optional.
4. **Upload KebabPassport**: exaroton → **Files** → `plugins/` → upload the jar.
5. **Host the resource pack** at a public direct URL (see next section).
6. **Start the server once**, then stop it. This creates `plugins/KebabPassport/config.yml`
   and `messages.yml`.
7. Edit `plugins/KebabPassport/config.yml` in the exaroton file editor:
   - `resource-pack.url` and `resource-pack.sha1` (the 40-character SHA-1 printed by the build
     and stored in the `.sha1` file next to the zip),
   - `discord.webhooks.*` and `territories.*.mayor-webhook` (optional),
   - cities, genders and validity if you want different defaults.
8. Start the server, then set up WorldGuard regions and LuckPerms groups as described below.
   After later config edits use `/pass reload`.

The plugin keeps its data in `plugins/KebabPassport/passports.db` (SQLite, a few hundred KB
even for a large community) and caches skin textures in `plugins/KebabPassport/skins/`
(about 2–5 KB each, pruned after 30 days unused). Back up `passports.db` with the rest of the
server.

---

## Resource pack hosting

The pack must be downloadable by every player's client from a **public, direct** URL (the URL
must return the zip itself, not an HTML page). exaroton cannot serve files for you.

Options, simplest first:

- **GitHub Release of a public repository.** Release assets of a *public* repo have stable
  direct URLs such as
  `https://github.com/<owner>/<repo>/releases/download/v1.0.0/KebabPassport-pack-1.0.0.zip`.
- **A separate public repository just for the pack**, if the plugin repository stays private.
  **Release assets of a private GitHub repository are not publicly downloadable** — clients
  would get a 404 — so never use a private repo's release URL.
- **mc-packs.net**: upload the zip, it gives you a direct URL and the SHA-1.
- Any web host or object storage (S3, R2, ...) that serves the file directly.

After uploading, put the URL and the SHA-1 into `config.yml`. The SHA-1 must match the file
exactly; whenever the pack changes you must update both. The build is reproducible, so the
SHA-1 only changes when the pack content changes.

The pack is sent on join as **required** with a Russian prompt (`resource-pack.prompt`). It is
added with the multi-pack API, so it coexists with any other server resource pack instead of
replacing it. Without the pack, passports still open but show placeholder squares instead of the
photo, coat of arms and stamp.

---

## WorldGuard setup

KebabPassport registers three flags:

| Flag | Type | Meaning |
|---|---|---|
| `passport-office` | state | `allow` makes the region a passport office. |
| `passport-territory` | string | Links the region to a territory id from `config.yml`. |
| `permit-required` | state | `allow` closes the territory: only residents, permit holders and `passport.bypass`. |

Set the flags **directly on the region**. Nested regions are supported: every closed region a
player stands in must allow them. Polygon regions work as well as cuboids. Bans apply to every
region with `passport-territory`, closed or open.

**A passport office** (select the room with the WorldEdit wand first):

```
//wand
/rg define passport_office_mimozyr
/rg flag passport_office_mimozyr passport-office allow
```

**A closed city** (only residents and permit holders):

```
/rg define city_mimozyr
/rg flag city_mimozyr passport-territory mimozyr
/rg flag city_mimozyr permit-required allow
```

**An open city** where only bans are enforced: set `passport-territory` without
`permit-required`.

**A closed quarter inside a city**, using a territory that is not a city (add it under
`territories:` in `config.yml` with `type: territory` and optionally `residents-of: mimozyr`):

```
//sel poly
/rg define gov_quarter
/rg setparent gov_quarter city_mimozyr
/rg flag gov_quarter passport-territory government
/rg flag gov_quarter permit-required allow
```

Make sure an office is reachable without entering a closed territory, and that closed regions
are not completely surrounded by other closed regions, otherwise there is no safe place to
move people to (the plugin logs a warning in that case).

---

## LuckPerms setup

City groups are created automatically on startup if they don't exist. Below is a ready-to-paste
role setup (run in the server console or with `/lp` in game). Replace `mimozyr` with each
mayor's territory id.

```
# Citizen: everyone (the plugin's player permissions default to true already)
lp group default permission set passport.use true
lp group default permission set passport.apply true
lp group default permission set passport.view true

# Clerk: passport office staff
lp creategroup clerk
lp group clerk permission set passport.issue true
lp group clerk permission set passport.staff true
lp group clerk permission set passport.log true

# Guard / police: inspections and bans
lp creategroup guard
lp group guard permission set passport.inspect true
lp group guard permission set passport.mark.ban true
lp group guard permission set passport.staff true

# Judge: bans, licenses, positions, log access
lp creategroup judge
lp group judge permission set passport.mark.ban true
lp group judge permission set passport.mark.license true
lp group judge permission set passport.mark.position true
lp group judge permission set passport.log true
lp group judge permission set passport.staff true

# Mayor of Mimozyr Town: permits for that territory only
lp creategroup mayor_mimozyr
lp group mayor_mimozyr permission set passport.mayor.mimozyr true

# Assign people
lp user SomeClerk parent add clerk
lp user SomeMayor parent add mayor_mimozyr
```

Do not assign the `city_*` groups by hand: KebabPassport manages them when residency changes
(and removes them when a passport is revoked).

---

## Discord webhooks

1. In Discord: channel settings → **Integrations** → **Webhooks** → **New Webhook** → copy URL.
2. Paste the URLs into `config.yml`:
   - `discord.webhooks.public`: passports issued/revoked/reissued, bans added/removed.
   - `discord.webhooks.staff`: forced inspections.
   - `territories.<id>.mayor-webhook`: permits granted/revoked/expired and grouped border and
     ban violations for that territory.
3. `/pass reload`.

An empty URL disables that destination. Each event type can be switched off under
`discord.events`. Residency changes are never posted. Thumbnails use
`discord.head-url` (default `https://mc-heads.net/avatar/{uuid}/64`).

---

## DiscordSRV role sync

KebabPassport only manages LuckPerms groups; DiscordSRV turns them into Discord roles.

1. Install DiscordSRV and link it to your bot as described in its documentation. Players must
   link their accounts (`/discord link`).
2. Create one Discord role per city (e.g. "Житель Мимозырь-Тауна"). Make sure the bot's role
   is **above** these roles in the server's role list. Copy each role ID (Developer mode →
   right click → Copy Role ID).
3. In `plugins/DiscordSRV/synchronization.yml`:

```yaml
GroupRoleSynchronizationGroupsAndRolesToSync: {"city_mimozyr": "000000000000000001", "city_lgbt": "000000000000000002", "city_bi": "000000000000000003", "city_cloud": "000000000000000004"}
GroupRoleSynchronizationMinecraftIsAuthoritative: true
GroupRoleSynchronizationOneWay: true
GroupRoleSynchronizationPrimaryGroupOnly: false
GroupRoleSynchronizationOnLink: true
GroupRoleSynchronizationCycleTime: 5
```

4. Restart the server (or `/discord reload`).

`MinecraftIsAuthoritative` + `OneWay` means Minecraft decides: when a clerk changes residency,
the old city role is removed and the new one added. `PrimaryGroupOnly: false` is required
because city groups are additional groups, not the primary group. A banned resident keeps
their residency and role.

---

## Commands

Main command `/pass`, alias `/passport`, full tab completion. Player arguments accept online
players and known passport holders who are offline.

| Command | Permission | Description |
|---|---|---|
| `/pass` | `passport.use` | Open your own passport. |
| `/pass help` | `passport.use` | Short help. |
| `/pass apply` (`edit`) | `passport.apply` | Open the application form (pre-filled when editing). |
| `/pass apply cancel` | `passport.apply` | Withdraw your application. |
| `/pass view <player>` | `passport.view` | Ask to see someone's passport. Expires after 60 s, short cooldown. |
| `/pass view accept` / `decline` | `passport.view` | Answer a request (or click the buttons). |
| `/pass show <player>` | `passport.view` | Open your passport on a nearby player's screen (≤ 6 blocks). |
| `/pass inspect <player>` | `passport.inspect` | Open a passport without consent. Owner notified, logged, posted to staff channel. |
| `/pass applications` | `passport.issue` | List pending applications. |
| `/pass issue <player>` | `passport.issue` | Review an application (office; citizen online in the same office). |
| `/pass reject <player> [reason]` | `passport.issue` | Reject an application (office). |
| `/pass edit <player> <birthdate\|gender\|firstday\|city> <value>` | `passport.issue` | Correct a field (office). |
| `/pass renew <player>` | `passport.issue` | Valid for another period from today (office). |
| `/pass revoke <player> <reason>` | `passport.issue` | Revoke (office). |
| `/pass reissue <player>` | `passport.issue` | New number, same data and active marks; old one revoked (office). |
| `/pass residence <player> <city>` | `passport.issue` | Change city of residence (office). |
| `/pass mark add <player> <type> <target or text> [duration or end date]` | see below | Add a mark. |
| `/pass mark remove <player> <id> <reason>` | see below | Remove a mark. |
| `/pass mark list <player>` | any mark permission or `passport.staff` | List all marks with ids. |
| `/pass permits <territory>` | `passport.mayor.<id>`, `passport.issue` or `passport.staff` | Who holds permits for a territory. |
| `/pass log [player \| number \| all] [page]` | `passport.log` | Read the audit log. |
| `/pass log verify` | `passport.log` | Verify the hash chain. |
| `/pass log export` | `passport.log` | Write the log as CSV to `plugins/KebabPassport/exports/`. |
| `/pass reload` | `passport.admin` | Reload `config.yml` and `messages.yml`. |

**Mark types** and who may add or remove them:

| Type | Argument | Permission |
|---|---|---|
| `position` | free text | `passport.mark.position` |
| `license` | free text | `passport.mark.license` |
| `permit` | territory id | `passport.mayor.<territory>` from anywhere, or `passport.issue` inside an office |
| `ban` | territory id (+ optional reason text) | `passport.mark.ban` |
| `residence` | city id | handled by `/pass residence` (office) |

Durations: `30m`, `12h`, `7d`, `2w`, `3mo`, `1y`, combinations like `1w3d`, or an end date
`31.12.2026` (valid through that day). Omit for no expiry. Examples:

```
/pass mark add Steve permit mimozyr 30d
/pass mark add Steve ban lgbt 14d Вандализм на площади
/pass mark add Alex position Министр строительства
/pass mark add Alex license Торговля шаурмой 3mo
```

---

## Permissions

| Permission | Default | Purpose |
|---|---|---|
| `passport.use` | everyone | `/pass`, open your own passport |
| `passport.apply` | everyone | Apply for a passport |
| `passport.view` | everyone | `/pass view`, `/pass show` |
| `passport.issue` | op | Passport office clerk |
| `passport.staff` | op | Staff page in passports |
| `passport.inspect` | op | Forced inspection |
| `passport.log` | op | Audit log |
| `passport.bypass` | op | Ignore territory restrictions and bans |
| `passport.admin` | op | `/pass reload` (includes everything except bypass and mayor nodes) |
| `passport.mark.position` | op | Position marks |
| `passport.mark.license` | op | License marks |
| `passport.mark.ban` | op | Territory bans |
| `passport.mayor.<territoryId>` | op | Permits for one territory |

---

## Replacing the artwork

All artwork is in `resourcepack/assets/kebab/textures/font/` as separate PNGs. Replace a file
with one of the **same size**, rebuild the pack, upload it and update `resource-pack.sha1`.

| File | Size (px) | Used for |
|---|---|---|
| `coat_of_arms.png` | 32 × 32 | Cover page |
| `stamp.png` | 32 × 32 | Issuance page (tinted grey when expired, red when revoked) |
| `divider.png` | 100 × 5 | Between marks |
| `frame_top.png` | 104 × 7 | Top of the cover |
| `frame_bottom.png` | 104 × 7 | Bottom of the cover |
| `pixel.png` | 1 × 8 | Photo pixel (do not change) |

Use transparency freely; artwork is drawn in its own colours. Other sizes are possible but then
the matching `height`/`ascent` in `assets/kebab/font/passport.json` and the size constants in
`PassportBook.java` must change too.

---

## Building and testing

```
mvn verify                    # compile, unit tests, plugin jar + resource pack zip and .sha1
./scripts/run-server.sh       # local Paper 26.3 test server in ./run with WorldGuard, WorldEdit, LuckPerms
```

Outputs: `target/KebabPassport-<version>.jar`, `target/KebabPassport-pack-<version>.zip` and
`target/KebabPassport-pack-<version>.zip.sha1`.

CI (`.github/workflows/build.yml`) builds and tests on every push, uploads the jar and the pack
as artifacts, boots a real Paper 26.3 server with the plugin to smoke-test startup and console
commands, and on `v*` tags attaches everything to a GitHub Release.

Unit tests cover the hash chain, expiry and duration parsing, nearest-edge search for cuboid and
polygon regions, the bust renderer (generated classic, slim, legacy and HD skins), passport
number sequencing and uniqueness, book page limits with long names and many marks, and the
resource pack font mapping.

---

## Decisions

Choices made where the spec left room, or where current docs differ from it:

1. **Build tool: Maven.** The spec asked for Gradle (Kotlin DSL) with `run-paper`. A
   collaborator switched the repository to Maven and the owner chose to keep it. Instead of
   `./gradlew runServer`, `scripts/run-server.sh` starts a local test server.
2. **Versions** verified in November 2026: `paper-api 26.3.build.263-stable`, Java 25,
   resource pack format 97.1 (`min_format [97, 1]`), WorldGuard 7.0.21, LuckPerms API 5.5.
3. **SQLite driver is not shaded**: Paper 26.3 ships `org.xerial:sqlite-jdbc` 3.49.1.0 on the
   server classpath (checked in the server's library list), so the jar stays tiny.
4. **Commands use Paper's Brigadier API** (registered in `onEnable` via the lifecycle API),
   so `/pass` is not listed under `commands:` in `plugin.yml`.
5. **Dialog API is available on 26.3**, so the chat wizard fallback was not needed.
6. **Database opening happens once in `onEnable`** before the server ticks; everything after
   that runs on a dedicated database thread. Passport data of a joining player is loaded in
   `AsyncPlayerPreLoginEvent`, so movement checks never touch the database.
7. **All writes are single transactions on one database thread** that re-read the current state.
   Two clerks acting at once get a clear error instead of corrupting data; approving an
   application that the citizen edited after the clerk opened it is refused.
8. **Labels**: kept short so each section fits on one book page (for example
   "Город / City", "Прибытие / Arrival" for the first day on the server, "Годен до / Expires").
   The capital is marked with ★.
9. **Photo size**: 16 × 16 skin pixels drawn as 2 × 2 GUI pixels (32 × 32), beside the name and
   sex, four text lines tall.
10. **Expired passport** keeps residency access and the LuckPerms city group; permits need a
    valid passport. **Revoked passport** removes the city group. **Reissue** carries over all
    active marks.
11. **A new permit or ban** for a territory replaces the existing one for that territory
    (marked "replaced" in history).
12. **Ban reasons**: text after the territory (and optional duration) is stored with the ban.
    For free-text marks the last word is treated as the duration if it looks like one.
13. **Office checks are strict**: clerk commands work only inside an office region, also for
    admins; there is no console path for clerk actions.
14. **`/pass log <query>`**: a number is treated as a passport number, anything else as a player
    name; use `/pass log all <page>` to page through everything.
15. **Teleports into a closed territory** are allowed to happen and then corrected one tick
    later (nearest safe spot outside). Banned players go to the world spawn, unless the spawn is
    itself inside the banned territory, in which case they go to the nearest edge.
16. **Violations** are grouped per player, territory and type for `violation-window-seconds`
    (5 minutes) into one log entry and one Discord message with the attempt count.
17. **View requests**: one pending request per owner (the newest replaces the older one),
    memory only, so they disappear on restart.
18. **Discord head thumbnails** use mc-heads.net (configurable), since a webhook can't upload
    images from the plugin cheaply.
19. **Skin downloads** only from `textures.minecraft.net` over HTTPS (configurable allowlist).
20. **Time zone**: `Europe/Moscow` by default for all displayed dates.

---

## Not yet tested on a live server

The code compiles against the real Paper, WorldGuard and LuckPerms APIs, the unit tests pass,
and CI boots a real Paper 26.3 server with the plugin and runs console commands. In-game flows
with real players (dialogs, books, resource pack rendering, movement) could not be exercised in
the build environment. Please run through this checklist once on a test server:

**Setup**
- [ ] Server starts; console shows `Enabling KebabPassport` and no errors. `/pass log verify` says the log is intact.
- [ ] On join you get the required resource pack prompt in Russian; declining disconnects you.
- [ ] Another server resource pack (if any) still loads alongside.

**Application and issue**
- [ ] `/pass` without a passport tells you to apply.
- [ ] `/pass apply` opens the form; an invalid date (`31.02.2005`) is rejected; a valid one is saved.
- [ ] `/pass apply` again shows your previous values; `/pass apply cancel` withdraws.
- [ ] Clerk outside an office: `/pass issue` is refused.
- [ ] Clerk and citizen in the same office: `/pass applications` lists it, `/pass issue <name>` shows Approve/Reject.
- [ ] Citizen steps out of the office before Approve: approval is refused.
- [ ] Approve: citizen gets the book open on screen with number `ПС-000001`, photo matches the skin.
- [ ] Two clerks clicking Approve at the same time: only one passport is created.
- [ ] Discord public channel shows "Выдан паспорт"; the player is in LuckPerms group `city_<id>`.

**Book**
- [ ] Cover shows coat of arms, republic name, ПАСПОРТ / PASSPORT, number, frames.
- [ ] Main page: photo, name, sex, date of birth, city, arrival date; nothing overlaps the photo.
- [ ] Issuance page: dates, clerk, status, stamp.
- [ ] Add 15+ marks: they paginate cleanly; a 16-character name fits.
- [ ] Staff page appears only for `passport.staff`; `[Журнал / Log]` runs `/pass log <name>`.
- [ ] Change your skin (classic ↔ slim), rejoin: the photo updates.

**Clerk actions** (each appears in `/pass log <name>`)
- [ ] `edit` birthdate/gender/firstday/city, `renew`, `residence` (LuckPerms group switches, nothing on Discord), `revoke` (status АННУЛИРОВАН, group removed), `reissue` (new number, marks kept).

**Viewing**
- [ ] `/pass view` → owner gets clickable [Принять]/[Отклонить]; accept opens the book for the requester; decline notifies.
- [ ] Request expires after 60 s; spam is rate-limited.
- [ ] `/pass show` works within 6 blocks and is refused further away.
- [ ] `/pass inspect` opens without consent, notifies the owner, posts to the staff channel.

**Territories**
- [ ] Closed city: non-resident walking in is pushed back with a message and sees a red glass wall near the edge; the wall disappears when walking away and no real blocks changed.
- [ ] Resident enters freely; permit holder enters; permit holder with an expired passport is refused.
- [ ] Ender pearl, `/tp`, elytra, boat/horse and logging in inside: player ends up just outside the nearest edge, never at spawn.
- [ ] Permit with `1m` duration expires while inside: player is moved out, mayor channel gets "Срок пропуска истёк".
- [ ] Ban: player touching the territory goes to world spawn, even as a resident or permit holder; resident keeps the city group.
- [ ] Nested closed regions and a polygon region behave the same way.
- [ ] Repeated border bumps create a single grouped log entry/Discord message per 5 minutes.
- [ ] `passport.bypass` ignores everything.

**Robustness**
- [ ] `/pass reload` applies config changes.
- [ ] Region without a configured territory id: warning in console, nobody gets stuck.
- [ ] Stop the server right after an action: on restart the change and its log entry are there; queued Discord messages were sent.
- [ ] Remove `resource-pack.url`: warning in console, book still opens (placeholder glyphs).
