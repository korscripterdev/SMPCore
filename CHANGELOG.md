# Changelog

## Unreleased

Not yet tested on a running server.

### Added

- Core: module system with dependencies and failure isolation, feature registry with verification state,
  command engine (renames, short forms, aliases, permissions, cooldowns, world limits, logging, conflict check),
  translations with validation, per-category logs, SQLite storage with migrations
- Administration: `/smpcore` with menu, help, version, player info, reload (validate, rollback, status),
  module and feature switches, languages, console-only super administrators; pause screen menu
- Economy with exact amounts, fees, confirmation, rankings, history and several currencies
- Teleport requests (38 commands), spawn, warps, back, death back, random teleport
- Homes with icons, public homes and per-permission limits
- Chat channels with player heads, local range, player-made channels, private messages, mentions, item and
  position sharing, filter, anti-spam, mutes, clear and lock, broadcasts
- Friends with requests, favourites, join notices and friend chat
- Parties: invitations with join and decline buttons, open parties, leader handover (also when the leader leaves),
  removing members, friendly fire switch, party chat, teleporting to members through the shared teleport rules,
  a member menu, removal of members offline longer than `offline-grace`, party size per permission and a
  `Parties` API for other plugins
- Guilds, kept in the database: a name and a tag, an owner, officers and members whose rights are set in the
  configuration, invitations with buttons or open joining, a shared home through the teleport rules, a bank in the
  default currency paid out to the owner on disbanding, alliances formed by both sides, guild and ally chat,
  friendly fire and ally protection, rankings by members or bank, a member menu, guild size per permission and a
  `Guilds` API for other plugins
- Player list: header and footer in each player's language (or own lines from the config) with online count,
  TPS, ping, world and time; names with chat prefix, suffix and guild tag; order by `smpcore.tablist.weight.<n>`
  and group weight; optional per-world lists with world groups; steps aside for the TAB plugin as `policy` says.
  The chat module now offers prefixes, suffixes and groups to other modules and plugins (`PlayerMeta`)
- Combat tagging with six command policies, logout punishment, movement restrictions, safe zones, escape wall
  and a personal PvP switch
- Mail with attached items
- Translated join and leave messages, one-time starter kit, MOTD and welcome back
- Translated death messages, kill statistics, streaks and anti-farming
- Translations for 32 languages, checked against English by a test (not yet reviewed by native speakers)
- Chat buttons: accept, deny and block under teleport and friend requests, a shared page bar (first, previous,
  next, last, keeping search and filters) under chat lists, shortcuts under admin output and suggested next steps
  under errors. Colours, format, separator, hover text, button groups and lifetime are set in `config.yml`.
  Players choose full, simple or typed-command mode with `/sc buttons`; Bedrock players get typed commands
- The pause screen's Server Menu is now the menu itself: its entries and Administration open with one click
  (`esc-menu.style: menu`, the default; `button` keeps a single button)
- The pause screen menu is in each player's own language and shows only the entries they may use. A language
  change, by `/sc language` or in the game options, applies on the next ESC without reconnecting; the title is
  translated (`menu.server-menu`) unless `esc-menu.title` is set. When a permission, module or feature change
  leaves a player's pause screen out of date, they are told once to reconnect
- `/sc interactive`: a dialog and commands for staff to change the chat button settings in game, with
  validation before saving, comments in `config.yml` kept and undo through `/sc reload rollback`
- The economy is offered to other plugins through Vault when Vault is installed, also when Vault starts after
  SMPCore. `vault.policy` (AUTO, INTERNAL, PREFER_INTERNAL, PREFER_EXTERNAL, EXTERNAL, DISABLED) decides whether
  SMPCore's economy or another plugin's comes first; amounts finer than the currency are rounded so that rounding
  never creates money. `/eco vault` shows which economy Vault hands out
- Placeholders: 49 values from the economy, combat, chat, friends, party, guild, kill log, mail, home and teleport modules,
  offered to PlaceholderAPI as `%smpcore_<name>%` (also when it starts after SMPCore), with arguments such as a
  currency or a rank. Database values are kept for a short time so placeholders answer at once.
  `/placeholders` (`/phs`) lists them with your own values, fills them in for any player and shows whether
  PlaceholderAPI is connected. See `docs/placeholders.md`
- Chat prefixes, suffixes and groups (`<prefix>`, `<suffix>`, `<group>` in the line format) from LuckPerms,
  from another permission plugin through Vault, or from SMPCore's own permission-based list in the chat config.
  `prefixes.policy` chooses between them, and the PREFER policies fill empty values from the other side. `&`
  colour codes (also `&#rrggbb`) and MiniMessage both work. `/chatprefix` (`/cpx`) shows a player's values and
  where they came from; `%smpcore_chat_prefix%`, `_suffix` and `_group` offer them to other plugins
- Confirmation in chat (`/sc confirm`, `/sc cancel`) before deleting homes, clearing mail, admin balance
  changes, resetting teleport settings, config rollback and turning off modules or features

### Fixed

- `/eco give`, `take`, `set` and `reset` read the player name as the action and always failed
- `/tpstatus` showed `tpa.on` and `tpa.off` instead of on and off, because YAML reads bare `on:` and `off:`
  keys as booleans
- A dialog confirmation can no longer run twice from a double click
