# SMPCore

An all-in-one survival multiplayer plugin for Paper, by KorscripterDev. One jar, no client mods: menus use
vanilla dialogs and chest screens, chat heads use the native player head text component.

> **Status: early development.** The modules listed below are written and compile, and their storage and rule
> logic is covered by unit tests. **Nothing has been tested on a running server yet.** The long-term goal in the
> project brief is 10,000+ registered features; 313 are registered today. See
> [docs/development/PROGRESS.md](docs/development/PROGRESS.md) for exactly what is done, what is only unit
> tested and what is not started.

## Requirements

- Paper 26.2 or newer (built against `26.2.build.135-stable`)
- Java 25

SQLite is used for storage and is downloaded by Paper's library loader on first start.

Vault is optional. When it is installed, other plugins (shops, jobs, ...) can use SMPCore's economy through it;
`vault.policy` in `modules/economy/config.yml` decides whether SMPCore's economy or another economy plugin's
comes first. Without Vault nothing changes. PlaceholderAPI (2.12 or newer; 2.11 does not start on Paper 26.2)
and LuckPerms are optional in the same way: LuckPerms (or any permission plugin through Vault) can supply the
chat prefixes, and `prefixes.policy` in `modules/chat/config.yml` decides between them and SMPCore's own list.

## Modules

| Module | What it does |
|---|---|
| administration | `/smpcore` (`/sc`): menu, help, version, player info, reload with validation and rollback, module and feature switches, languages, console-only super administrators |
| economy | Balances with exact amounts, payments with fees and confirmation, rankings, transaction history, several currencies, offered to other plugins through Vault when it is installed |
| teleport | 38 teleport-request commands, spawn, warps, back, death back, random teleport, warmups, cooldowns, prices, safe landing |
| home | Named homes with icons, public homes, visit counts, per-permission limits |
| chat | Channels (global, local with range, trade, help, staff, player-made with passwords), player heads in chat, prefixes and suffixes from LuckPerms, Vault or SMPCore's own list, private messages, mentions, `[item]` and `[pos]`, filter, anti-spam, mutes, chat lock |
| friends | Friend requests, favourites, join notices, friend chat, friends menu |
| party | Parties with invitations, open parties, a leader who can remove members and hand over, friendly fire switch, party chat, teleporting to members, member menu |
| guild | Guilds kept in the database: name and tag, owner, officers and members with configurable rights, invitations or open joining, a shared home, a bank in the default currency, alliances, guild and ally chat, friendly fire and ally protection, rankings, member menu |
| tablist | Player list header and footer in each player's language, names with chat prefix, suffix and guild tag, order by permission or group weight, optionally only players of the same world or world group; steps aside for the TAB plugin |
| combat | Combat tag, command rules (blacklist, whitelist, block all, allow all, permission, custom), logout punishment, safe zones with an escape wall that fades red → orange → yellow → clear, personal PvP switch |
| mail | Mail to online and offline players with items attached; items are never deleted by the mail system |
| welcome | Join and leave messages in each reader's language, one-time starter kit, MOTD, welcome back |
| killlog | Death messages in each reader's language, weapon and health, kill stats, streaks, anti-farming |
| placeholders | 49 placeholders from the other modules (balance, kill stats, combat, mail, ...) for PlaceholderAPI as `%smpcore_<name>%`, and `/placeholders` to list and try them |

Every module can be switched off in `modules.yml` or with `/sc modules disable <module>`, and every feature in
`features.yml` or with `/sc features disable <feature>`.

Command reference: [docs/commands.md](docs/commands.md). Configuration: [docs/configuration.md](docs/configuration.md).
Placeholders: [docs/placeholders.md](docs/placeholders.md).

## The ESC menu

**Server Menu** on the pause screen (or the quick actions key) is the menu itself: homes, friends, party, guild,
chat channels, mail, balance, teleport requests, warps, teleport settings, language, chat buttons and Administration open with
one click. Each player sees it in their own language (the one chosen with `/sc language`, else their game
language) with only the entries their permissions and the enabled modules allow. Changing language, with
`/sc language` or in the game options, shows on the next ESC without reconnecting.

How it works: the pause screen shows a dialog from the client's copy of the dialog registry, which the server
sends to each connection separately while the player connects. SMPCore registers one dialog slot per language,
fills every slot with that player's menu in one language as the registry is sent, and points the pause screen tag
at the slot of their language. A later language change resends only that tag, which clients accept during play.
This works with unmodified clients. It uses server internals that Paper has no API for; if a future server
version changes them, the log says so and everyone gets the menu in the server language instead.

Permissions cannot be asked before a player has joined, so the entries follow the permissions seen in the
player's last session (granted ones also from Vault's permission plugin, such as LuckPerms), or the permission
defaults on a first visit. A permission change during play shows from the player's next connection: when the entries a
player may use no longer match their pause screen (a permission, module or feature change), they are told once to
reconnect. Until then a click on an entry they lost says it is unavailable, because the server checks every click.

`/sc menu` opens the same menu as a chat-command dialog. Set `esc-menu.admin-button: false` to hide
Administration from the pause screen, or `esc-menu.style: button` for a single button that opens `/sc menu`
instead.

## Chat buttons

Messages that used to ask players to type a command now carry buttons, for example `[ Accept ] | [ Deny ] |
[ Block ]` under a teleport request. Every click is checked again on the server: permission, whether the
request is still open, whether the player is still online. Requests carry their own id, so an old button can
never answer a newer request. Lists get a page bar that keeps the search term and filters. Important actions ask
for confirmation first.

Players who prefer typing can switch to plain commands with `/sc buttons text`; everything still works by
command. Bedrock players (Geyser/Floodgate) see the commands to type by default. Server owners can change
colours and format, or turn buttons off by group or module, in the `interactive` section of `config.yml` or in
game with `/sc interactive`.

## Languages

Player-facing text lives in `plugins/SMPCore/languages/<language>/`. Players get the language of their game
client automatically and can choose another with `/sc language`.

Included (32): `en_us`, `ko_kr`, `ja_jp`, `zh_cn`, `zh_tw`, `de_de`, `fr_fr`, `es_es`, `pt_pt`, `pt_br`,
`ru_ru`, `uk_ua`, `it_it`, `nl_nl`, `pl_pl`, `cs_cz`, `sk_sk`, `hu_hu`, `ro_ro`, `bg_bg`, `sv_se`, `nb_no`,
`da_dk`, `fi_fi`, `el_gr`, `tr_tr`, `ar_sa`, `he_il`, `hi_in`, `th_th`, `vi_vn`, `id_id`

A test checks that every language has the same keys and placeholders as English. The wording has not been
reviewed by native speakers yet; corrections are welcome.

Missing text falls back to the server language, then to English.

## Building

```
./gradlew build
```

The jar is written to `build/libs/SMPCore-<version>.jar`. `./gradlew test` runs the unit tests.

## License

GPL-3.0. See [LICENSE](LICENSE).
