# Progress record

Last updated 2026-12-05. This file is the hand-off point between work sessions. It separates what exists from
what the project brief asks for, and says how each part was checked.

## How things were checked

- **Compiles** against `paper-api 26.2.build.135-stable` with Java 25.
- **Unit tests** (`./gradlew test`, 139 tests) cover: locales, translation validation, style parsing, durations,
  YAML merging, the database layer, command settings, module declarations (unique ids, short forms, feature
  descriptions), economy (parsing, formatting, transfers, overdraft, max balance, 400 concurrent transfers,
  fees), chat (filter, caps, duplicates, mentions, highlight, line format colours, config parsing, range,
  passwords), friends storage (requests, mutual adds, 50 simultaneous add pairs, removal, settings), combat
  (all six command policies, alias matching, zones, wall faces, wall gradient, config parsing), mail storage
  (item mail never deleted, partial claims), welcome config and kit parsing, kill log storage and death causes,
  chat buttons (page maths, safe click arguments, one-time and expiring pending actions, settings parsing,
  Bedrock detection), teleport requests (unique ids, an old button cannot answer a newer request, expiry,
  eight threads answering one request at once), the button settings keys (typed values, writing and reading
  every key back, comments of the bundled config.yml kept after a change, colours and click/hover tags in the
  format refused), the pause screen menu (registry slot keys, one slot per bundled language, the player's own
  language never left without a slot, tags pointed at one slot, a player's language before they have joined,
  stored permission results surviving a database upgrade), Vault amounts (deposits round down, withdrawals
  round up, unusable amounts refused), integration policies, placeholders (names with arguments, the longest
  name winning, switched-off features, failing sources, filling in text, cached database values read once and
  again after the refresh time, a failed read keeping the old value, short and plain number forms), chat prefixes (all six policies, the first own entry
  the player has a permission for, settings, `&`, `&#rrggbb`, `§` and MiniMessage prefixes), guilds (name and tag
  rules, invitations and the size limit, ranks, an owner leaving, rank rights from the settings, the bank never
  going below zero, alliances, everything kept after a restart), the player list settings (policy, world
  groups, weights from permission and group, the bundled config), and that every message key written in the code
  exists in English.
- **Mostly not tested on a server.** A Paper 26.2 test server has been used for the pause screen menu (see
  assumption 2) and the Vault bridge (below), with RCON and a protocol-level test client, never a real game
  client. Every other in-game behaviour (events, dialogs, chest menus, teleports, chat rendering, boss bars, fake
  blocks) is unverified.
- **Vault bridge**, checked on the test server with a stand-in plugin named Vault built from VaultAPI 1.7.1 that
  calls the registered economy: provider name, digits and currency names; balance by player and by name; a
  deposit of 12.349 credited 12.34; a withdrawal of 0.001 charged 0.01; insufficient funds, negative and NaN
  amounts and unknown names refused; banks reported as not implemented; `AUTO`, `EXTERNAL` and
  `prefer-internal` applied by `/sc reload` (priority Low, unregistered, High); an unknown policy reported on
  reload. Not checked: Vault starting after SMPCore (the plugin enable listener), and a second economy plugin
  registered at the same time. The same test found `/eco give|take|set|reset` broken since the economy was
  added (fixed; give, take, set and reset then worked over RCON).
- **Placeholders**, checked on the test server over RCON with `/placeholders`: status, the list with paging and
  search, and `parse` for a player who was offline: balance, short form ($1.2M), top name and balance, total,
  mail, kill stats, homes, PvP, chat mute, language and module count. Database values showed `...` on the very
  first read and the real value after it; an unknown currency gave an empty value; disabling the kill log module
  left its placeholder as it was. With the released PlaceholderAPI 2.12.3 the expansion registered on start and
  `/papi parse` filled in `%smpcore_...%` (balance, home limit, channel, friends, prefix, suffix, group).
  PlaceholderAPI 2.11.6 does not start on Paper 26.2 at all (it cannot parse the server version).
- **Chat prefixes**, checked on the test server with LuckPerms 5.5.87, Vault 1.7.3 and a player connected through
  the test client: a LuckPerms group prefix `&6[VIP]&r` and suffix `&7*` read through LuckPerms and, with
  `external: VAULT`, through Vault's chat service; each policy applied by `/sc reload` (INTERNAL gave the own
  `[Admin]` entry to the operator, PREFER_INTERNAL took the suffix from LuckPerms, DISABLED gave nothing). Without
  LuckPerms and Vault the server started cleanly and AUTO used the own list. Not checked: a chat line as other
  players see it (the test client cannot send chat messages); the line format with the prefix is unit tested.
- **Parties** (unit tests cover invitations, expiry, size limit, open parties, kicks, handover, disbanding and
  offline removal), checked on the test server with two test clients at once: invite with join and decline
  buttons, accept, info, party chat to both members, the leader-only check, friendly fire (a `/damage ... by` hit
  between members was cancelled with friendly fire off and went through, with a combat tag, after `/party pvp`),
  `/party open` and joining an open party, `/party leader`, the confirmation before a kick, leaving (the other
  member was told), removal of members offline longer than `offline-grace` (set to 10s for the test), `/party tp`
  arriving at the leader through the teleport module, and the five PlaceholderAPI values. Not checked: the
  member menu and its options dialog (the test client cannot click inventories), and a leader handover caused by
  the leader going offline.
- **Guilds**, checked on the test server with two test clients: founding with a price taken through the economy,
  invitation with buttons, accept, an invitation already open, promote and demote, guild chat to both members,
  friendly fire (a `/damage ... by` hit cancelled between members, let through after `/guild pvp`), an officer
  refused a withdrawal by the default rank rights, leaving, `/guild open` and joining an open guild, deposit and
  withdrawal, `/guild home` starting the teleport warmup, a second guild, an alliance asked by one side and formed
  by the other, ally chat to both guilds, ally protection cancelling a hit and `/guild unally` lifting it, the
  ranking by bank, the six PlaceholderAPI values, and both guilds, the bank, the open setting and the members
  read back after a server restart, also in Korean. Not checked: the member menu and its options dialog, the
  confirmations for disband, kick and transfer (the test client cannot click dialogs), and the bank payout on
  disbanding.
- **Player list**, checked on the test server with two test clients in English and Korean: the header and footer
  arrived in each client's language with the online count, TPS, ping and time; `/tablist info` showed names with
  the LuckPerms prefix and suffix and the guild tag, a weight of 42 from `smpcore.tablist.weight.42` and 0 for an
  operator (an operator first got the maximum; fixed by counting only nodes that were set); with per-world lists
  on and no world groups, a player teleported to the Nether was taken out of the other's list both ways and put
  back on return; with `policy: EXTERNAL` the header and footer were cleared and `/tablist` said why. Not
  checked: the order and names as a real client draws them (the test client reads only the header packet).
  `/sc features stats` reports this honestly: 0 features are marked server tested.

`TranslationFilesTest` checks all 32 bundled languages against `en_us`: same keys, same placeholders, valid
MiniMessage. It does not check wording. No translation has been reviewed by a native speaker yet.

## Numbers

| | Count |
|---|---|
| Registered features | 472 (target in the brief: 10,000+) |
| Marked unit tested | 48 |
| Marked server tested | 0 |
| Commands | 98 (each with full name and short form) |
| Languages complete | 32 of 32 (keys and placeholders checked by test; wording not reviewed) |

## Implemented modules

administration, economy, teleport (incl. 38 TPA commands), home, chat, friends, party, guild, tablist, combat,
mail, welcome, killlog, placeholders.
See the README for what each does and `docs/commands.md` for commands.

## Assumptions to verify on a server first

1. `api-version: '26.2'` in `paper-plugin.yml` is accepted by Paper 26.2.
2. The registry dialog `smpcore:menu` appears on the pause screen and in quick actions with the entry list
   (`esc-menu.style: menu`), and each custom click opens the right entry. The entry list was seen on a test
   server; the single-button style is not checked yet.
   Per-player pause screen menus were checked on a Paper 26.2 test server with a protocol-level test client
   (not a real game client): each of the 40 dialog slots arrived holding the menu in one language; the pause
   screen and quick actions tags pointed at the client's language; `/sc language set`, `reset` and a game
   language change during play each sent one dialog tag update pointing at the new language; `/minecraft:reload`
   kept the player's slot; an operator's first visit showed Administration, and deop and op applied from the next
   connection. Still to see in a real client: that the pause screen picks up the new tag on the next ESC.
3. Player head text components (`Component.object(ObjectContents.playerHead()...)`) render in chat for vanilla
   clients, with the textures passed from the server.
4. Registering `/message` with aliases `tell`, `w`, `whisper` takes over the vanilla commands.
5. The chat listener reads `player.getLocation()` and the held item from the async chat thread (read only).
   Positions for range checks are copied on the main thread every 10 ticks.
6. `player.setHealth(0)` during `PlayerQuitEvent` kills the player and drops items (combat logout).
7. Fake wall blocks are restored correctly when combat ends, the player moves away or changes world.
8. Mail claims: items are added to the inventory before the remaining items are saved. A crash in between could
   duplicate (not lose) items.
9. `/channel <channel> <message>` uses a one-message override that the chat listener consumes, whichever thread
   the chat event runs on.
10. Chat buttons that need server-side state use Adventure `ClickEvent.callback` with a use limit and lifetime.
    Check that clicks arrive, that one-time buttons stop working after one click and that they expire.
11. Bedrock players are recognised by a UUID whose upper 64 bits are zero (Floodgate's default). A Floodgate
    setup with linked Java accounts is not detected and gets normal buttons.
12. The `/sc interactive` dialog: switches, the mode choice, the lifetime slider and text fields return the values
    read by `DialogResponseView`, and the dialog fits on screen with all pages.
13. Chest menus (homes, friends, channels, mail, warps) keep their own previous and next items; the shared chat
    page bar is only used for chat lists.

## Not started (from the brief)

Teams (parties and guilds with alliances are done), shops, auction house, orders, bounties, Advanced InvSee, ShulkerZone,
crates, lobby, Space dimension, protection/claims, quests, jobs, integrations with the TAB plugin beyond stepping aside, WorldGuard (soft dependency declared, no
code yet), LuckPerms beyond chat prefixes (contexts, offline permission checks), MiniPlaceholders, reading other plugins' PlaceholderAPI placeholders in
SMPCore's own messages, Vault permission and chat providers (only the economy is
offered), MySQL/MariaDB/PostgreSQL storage, YAML/JSON storage,
public developer API beyond the seven service interfaces (`Economy`, `Teleports`, `CombatStatus`, `Friends`, `Parties`, `Guilds`, `PlayerMeta`),
generated docs for permissions.

## Next steps

1. Run a Paper 26.2 test server and go through the assumptions above; mark features server tested only after
   checking them in game.
2. Continue with the modules above, next shops and the auction house, then orders and bounties. Parties,
   guilds with alliances, the player list, Vault economy, PlaceholderAPI placeholders and
   LuckPerms chat prefixes are done.
3. Have native speakers review the translations. Every new message key must be added to all 32 languages, or
   `TranslationFilesTest` fails.
