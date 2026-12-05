# Placeholders

SMPCore's modules offer values for scoreboards, tab lists, holograms and other plugins. With PlaceholderAPI
installed they are written `%smpcore_<name>%`; without it they can still be tried with
`/placeholders parse <player> <text>`. `/placeholders list` shows every placeholder with your own value, and
only lists those whose module and feature are on.

A placeholder of a disabled module or feature is left as it is in the text. Placeholders marked *online* only
have a value while the player is on the server. Values read from the database (marked *db*) are kept for the
`refresh` time in `modules/placeholders/config.yml` (5 seconds by default) and show `...` until the first read
finishes. Yes and no are written in the player's language.

Arguments follow the name after an underscore: `%smpcore_economy_balance_gems%` is the balance in the currency
`gems`, `%smpcore_economy_top_name_3%` the third richest player, `%smpcore_economy_top_name_3_gems%` the same for
`gems`.

| Placeholder | Value | Argument | Notes |
|---|---|---|---|
| `player_language` | The player's language code, such as `ko_kr` | | |
| `modules_enabled` | Number of enabled modules | | server-wide |
| `features_active` | Number of active features | | server-wide |
| `economy_balance` | Balance, formatted (`$1,234.50`) | currency | db |
| `economy_balance_raw` | Balance as a plain number (`1234.5`) | currency | db |
| `economy_balance_short` | Balance in short form (`$1.2k`), rounded down | currency | db |
| `economy_currency` | Default currency id | | server-wide |
| `economy_currency_symbol` | A currency's symbol | currency | server-wide |
| `economy_total` | Total money in circulation | currency | server-wide, db |
| `economy_top_name` | Name at a rank of the richest players (top 100) | rank, rank_currency | server-wide, db |
| `economy_top_balance` | Balance at that rank | rank, rank_currency | server-wide, db |
| `combat_tagged` | Whether the player is in combat | | |
| `combat_tag_seconds` | Seconds left in combat | | |
| `combat_opponent` | The opponent in combat | | |
| `combat_pvp` | Whether the player's PvP is on | | |
| `combat_pvp_cooldown` | Seconds until PvP can be switched again | | |
| `chat_channel` | The player's chat channel | | online |
| `chat_channel_letter` | That channel's letter | | online |
| `chat_muted` | Whether the player is muted | | |
| `chat_locked` | Whether the chat is locked | | server-wide |
| `chat_prefix` | The player's prefix with `&` colour codes | | online |
| `chat_suffix` | The player's suffix with `&` colour codes | | online |
| `chat_group` | The player's group | | online |
| `friends_count` | Number of friends | | online |
| `friends_online` | Friends on the server | | online |
| `friends_requests` | Open friend requests | | online |
| `party_in` | Whether the player is in a party | | |
| `party_leader` | The party leader | | |
| `party_size` | Members of the party | | |
| `party_online` | Members of the party who are online | | |
| `party_members` | Names of the members, comma separated, leader first | | |
| `guild_name` | The guild's name | | |
| `guild_tag` | The guild's tag | | |
| `guild_role` | The player's rank in the guild, in their language while online (`owner`, `officer`, `member` otherwise) | | |
| `guild_members` | Members of the guild | | |
| `guild_online` | Members of the guild who are online | | |
| `guild_bank` | Money in the guild bank | | |
| `killlog_kills` | Kills | | db |
| `killlog_deaths` | Deaths | | db |
| `killlog_best_streak` | Best kill streak | | db |
| `killlog_ratio` | Kills per death, two decimals | | db |
| `killlog_streak` | Current kill streak | | |
| `mail_unread` | Unread mail | | db |
| `mail_total` | All mail | | db |
| `mail_items` | Mail with items | | db |
| `home_count` | Number of homes | | db |
| `home_limit` | Home limit, or the word for unlimited | | online |
| `teleport_requests_in` | Incoming teleport requests | | |
| `teleport_requests_out` | Outgoing teleport requests | | |
