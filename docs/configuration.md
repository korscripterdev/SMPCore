# Configuration

All files are created in `plugins/SMPCore/` on first start. New keys from plugin updates are added to existing
files without touching values you changed.

| File | Contents |
|---|---|
| `config.yml` | Default and forced language, message colours (`<success>`, `<error>`, `<warn>`, `<info>`, `<accent>`, `<muted>`, `<highlight>`), pause screen menu, log categories and retention, storage, performance mode |
| `modules.yml` | Turn whole modules on or off |
| `features.yml` | `disabled:` list of single features to turn off, by id (`chat.mentions`, `combat.escape-wall`, ...) |
| `superadmins.yml` | UUIDs of super administrators. Independent of OP; change it only from the console with `/sc superadmin` |
| `commands/<module>.yml` | Per command: `enabled`, `name`, `short`, `aliases`, `permission`, `console`, `cooldown`, `disabled-worlds`, `log` |
| `modules/<module>/config.yml` | Module settings, commented in the file |
| `languages/<language>/*.yml` | All player-facing text in MiniMessage format |

## Reloading

`/sc reload` reloads everything. Each file is validated first; if a file has errors the reload is cancelled and
the running configuration stays as it was. `/sc reload validate` only checks, `/sc reload rollback` restores the
files from before the last reload, `/sc reload status` shows what still needs a restart (command renames and new
aliases, because commands are registered once when the server starts).

## Chat buttons

The `interactive` section of `config.yml` controls the buttons under chat messages:

- `enabled`, `hover`: turn buttons or their hover text off for everyone
- `show.<group>`: turn off `requests`, `pagination`, `gui-links`, `details`, `follow-ups` or `actions`
- `colors.<role>`: colour of `positive`, `negative`, `info`, `warning` and `disabled` buttons
- `format` (must contain `<label>`) and `separator`: MiniMessage around and between buttons
- `action-lifetime`: how long one-time buttons such as accept and confirm keep working (10s to 1h)
- `default-mode`: `full`, `simple` (no hover text, fewer extra buttons) or `text` (commands to type)
- `bedrock-fallback`: show Bedrock players the commands instead of buttons
- `confirm-important-actions`: ask before deletions, balance changes and similar actions
- `disabled-modules`: modules that show commands to type instead of buttons

Changes apply with `/sc reload config`. Staff with `smpcore.admin.buttons` can also change every setting in game:
`/sc interactive` opens a dialog (also under Administration in the menu), and `/sc interactive set <setting>
<value>` works from the console, for example `/sc interactive set colors.positive dark_green bold`. A change that
would add a problem to `config.yml` is refused before anything is written; an accepted one is saved with the
file's comments kept, applied at once, and can be undone with `/sc reload rollback`. Saving also applies any
other edits already made to `config.yml` on disk, as `/sc reload config` would.

Players can override the display mode for themselves with `/sc buttons`; their choice is stored in the database.

## Storage

Only SQLite (`plugins/SMPCore/database/smpcore.db`) is implemented in this build. MySQL, MariaDB, PostgreSQL,
YAML and JSON storage from the project brief are not written yet.

## Module settings at a glance

- `modules/economy/config.yml`: currencies, starting and maximum balance, transfer fee, confirmation threshold,
  and the `vault` section: `policy` (below), the `currency` other plugins see and its singular and plural names

## Other plugins offering the same service

Where SMPCore and another plugin can both provide something, a `policy` setting decides who does:

| Policy | Effect |
|---|---|
| `AUTO` | SMPCore offers its service, behind any other plugin that offers one (Vault priority Low) |
| `INTERNAL` | SMPCore's service, in front of every other one (Highest) |
| `PREFER_INTERNAL` | SMPCore's service in front of plugins using the normal priority (High) |
| `PREFER_EXTERNAL` | SMPCore's service only as a fallback (Lowest) |
| `EXTERNAL` | Left to other plugins; SMPCore offers nothing |
| `DISABLED` | No contact with the other plugin at all |

Case and dashes do not matter (`prefer-internal` works). An unknown value is reported on reload and `AUTO` is
used. The economy is offered through Vault this way; `/eco vault` shows which economy Vault hands out.
- `modules/teleport/config.yml`: warmups, cooldowns and prices per teleport type (also `party` and `guild`), request timeout and limits,
  safe landing radius, random teleport worlds and range
- `modules/home/config.yml`: default limit and name, default icon, blocked worlds
- `modules/chat/config.yml`: line format, channels (letter, colour, range, world, permission, auto-join,
  leavable), player-made channels, spam rules, word filter, mentions, sharing, private messages, and `prefixes`:
  the policy (above), which permission plugin to ask and SMPCore's own permission-based prefixes
- `modules/friends/config.yml`: friend limit, open request limit, join notices
- `modules/party/config.yml`: default party size, invitation lifetime, how long members may stay offline before
  they leave, friendly fire in new parties, whether members may invite, creating a party on the first invitation,
  the summary when a member returns. Parties are kept in memory and end when the server stops
- `modules/guild/config.yml`: name and tag length, description length, default guild size, price of founding a
  guild, invitation lifetime, most allies, friendly fire in new guilds, protection between allies, join notices,
  and `roles`: what officers and members may do. Guilds are kept in the database
- `modules/tablist/config.yml`: policy towards other player list plugins (`external-plugins`, TAB by default),
  refresh interval, header and footer lines that replace the translated ones (`tablist.header` and
  `tablist.footer` in the language files), the name format with `<prefix>`, `<suffix>`, `<guild_tag>` and more,
  sorting by permission and group weight, and per-world lists with world groups
- `modules/combat/config.yml`: tag time, display, command policy, logout action, restrictions, safe zones and
  escape wall, PvP switch
- `modules/mail/config.yml`: inbox size, message length, join notice
- `modules/welcome/config.yml`: join and leave messages, starter kit and money, MOTD, welcome back
- `modules/killlog/config.yml`: death message radius, weapon and health, anti-farm window, streak milestones
- `modules/placeholders/config.yml`: `placeholderapi.policy` (AUTO offers `%smpcore_...%` to PlaceholderAPI,
  DISABLED does not) and `refresh`, how long database values are kept for placeholders
