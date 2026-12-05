# Commands

Every command has a full name and a short form. Both, plus extra aliases, can be changed or disabled in
`plugins/SMPCore/commands/<module>.yml`; renames take effect after a restart. `/sc help [search]` lists the
commands a player can use, and `/sc features export` writes the full feature reference.

## Administration

| Command | Short | Permission | |
|---|---|---|---|
| `/smpcore menu` | `/sc m` | `smpcore.menu` | Personal menu |
| `/smpcore help [search]` | `/sc h` | – | Commands you can use |
| `/smpcore version` | `/sc v` | `smpcore.admin.version` | Plugin and server version |
| `/smpcore admin` | `/sc a` | `smpcore.admin.menu` | Administration dialog |
| `/smpcore player <player>` | `/sc p` | `smpcore.admin.player.info` | Join dates, playtime, language |
| `/smpcore reload [all\|config\|languages\|commands\|permissions\|features\|modules\|module <id>\|validate\|rollback\|status]` | `/sc rl` | `smpcore.admin.reload` | Reload with validation |
| `/smpcore modules [list\|info\|enable\|disable] [module]` | `/sc mod` | `smpcore.admin.modules` | Module switches |
| `/smpcore features [list\|info\|enable\|disable\|stats\|export] [feature]` | `/sc ft` | `smpcore.admin.features` | Feature switches |
| `/smpcore language [list\|set\|reset] [language] [player]` | `/sc lang` | `smpcore.language` | Language choice |
| `/smpcore superadmin [list\|add\|remove] [player]` | `/sc sa` | `smpcore.admin.superadmin.list` | Add and remove only from the console |
| `/smpcore buttons [full\|simple\|text\|reset]` | `/sc btn` | `smpcore.buttons` | How chat buttons are shown to you |
| `/smpcore interactive [show\|set\|reset] [setting] [value]` | `/sc ia` | `smpcore.admin.buttons` | Server-wide chat button settings (dialog without arguments) |
| `/smpcore confirm` | `/sc yes` | – | Confirm your last pending action |
| `/smpcore cancel` | `/sc no` | – | Cancel your last pending action |
| `/admin` | `/adm` | `smpcore.admin.menu` | Administration dialog |

## Economy

| Command | Short | Permission |
|---|---|---|
| `/balance [player] [currency]` | `/bal` | `smpcore.economy.balance` |
| `/transfer <player> <amount> [currency]` | `/pay` | `smpcore.economy.transfer` |
| `/balancetop [currency] [page]` | `/baltop` | `smpcore.economy.top` |
| `/transactions [player] [page]` | `/txs` | `smpcore.economy.history` |
| `/currencies` | `/curs` | `smpcore.economy.currencies` |
| `/economy <give\|take\|set\|reset> <player> [amount] [currency]` | `/eco` | `smpcore.economy.admin` |
| `/economy vault` | `/eco v` | `smpcore.economy.admin.vault` |

## Teleport

| Command | Short | Permission |
|---|---|---|
| `/spawn [player]` | `/sp` | `smpcore.teleport.spawn` |
| `/setspawn` | `/ssp` | `smpcore.teleport.spawn.set` |
| `/warp [warp]` | `/wp` | `smpcore.teleport.warp` |
| `/setwarp <warp> [icon]` | `/swp` | `smpcore.teleport.warp.set` |
| `/delwarp <warp>` | `/dwp` | `smpcore.teleport.warp.delete` |
| `/warps` | `/wps` | `smpcore.teleport.warp` |
| `/back` | `/bk` | `smpcore.teleport.back` |
| `/deathback` | `/dback` | `smpcore.teleport.back.death` |
| `/randomteleport` | `/rtp` | `smpcore.teleport.rtp` |

Teleport requests (permission prefix `smpcore.tpa.`):

| Command | Short | | Command | Short |
|---|---|---|---|---|
| `/teleportrequest <player>` | `/tpa` | | `/teleportrequesthere <player>` | `/tpahere` |
| `/teleportaccept [player]` | `/tpaccept` | | `/teleportdeny [player]` | `/tpdeny` |
| `/teleportcancel [player]` | `/tpcancel` | | `/teleportacceptall` | `/tpacceptall` |
| `/teleportdenyall` | `/tpdenyall` | | `/teleportcancelall` | `/tpcancelall` |
| `/teleporttoggle` | `/tpatoggle` | | `/teleportautoaccept [off\|friends\|allowed\|all]` | `/tpauto` |
| `/teleportblock <player>` | `/tpblock` | | `/teleportunblock <player>` | `/tpunblock` |
| `/teleportblocklist` | `/tpblacklist` | | `/teleportallowlist [list\|add\|remove] [player]` | `/tpwhitelist` |
| `/teleportrequests` | `/tprequests` | | `/teleportincoming` | `/tpincoming` |
| `/teleportoutgoing` | `/tpoutgoing` | | `/teleporthistory [page]` | `/tphistory` |
| `/teleportstatus` | `/tpstatus` | | `/teleportsettings` | `/tpsettings` |
| `/teleportnotifications` | `/tpnotifications` | | `/teleportsound` | `/tpsound` |
| `/teleporttimeout` | `/tptimeout` | | `/teleportcooldown` | `/tpcooldown` |
| `/teleportwarmup` | `/tpwarmup` | | `/teleportcost` | `/tpcost` |
| `/teleportlimits` | `/tplimits` | | `/teleportsafety` | `/tpsafety` |
| `/teleportreset` | `/tpreset` | | `/teleportstats` | `/tpstats` |
| `/teleportgui` | `/tpgui` | | `/teleporthelp` | `/tphelp` |
| `/teleportfriends` | `/tpfriends` | | `/teleporthere <player>` | `/tphere` |
| `/teleportto <player>` | `/tpto` | | `/teleportaudit <player> [page]` | `/tpaudit` |
| `/teleportdebug` | `/tpdebug` | | `/teleportadmin [reset] <player>` | `/tpadmin` |

## Homes

| Command | Short | Permission |
|---|---|---|
| `/home [home]` | `/h` | `smpcore.home.use` |
| `/sethome [home]` | `/sh` | `smpcore.home.set` |
| `/delhome <home>` | `/dh` | `smpcore.home.delete` |
| `/homes [player]` | `/hs` | `smpcore.home.use` |
| `/renamehome <home> <new name>` | `/rh` | `smpcore.home.rename` |
| `/homeicon <home>` | `/hi` | `smpcore.home.icon` |
| `/homepublic <home>` | `/hp` | `smpcore.home.public` |
| `/visithome <player> <home>` | `/vh` | `smpcore.home.visit` |

Home limits: `smpcore.home.limit.<n>` or `smpcore.home.limit.unlimited`.

## Chat

| Command | Short | Permission |
|---|---|---|
| `/channel [channel] [message]` | `/ch` | `smpcore.chat.use` |
| `/channel create <name> [password]` | `/ch c` | `smpcore.chat.channel.create` |
| `/channel delete <channel>` | `/ch del` | `smpcore.chat.channel.create` |
| `/channel join <channel> [password]` | `/ch j` | `smpcore.chat.use` |
| `/channel leave <channel>` | `/ch lv` | `smpcore.chat.use` |
| `/channel list` | `/ch ls` | `smpcore.chat.use` |
| `/channel info [channel]` | `/ch i` | `smpcore.chat.use` |
| `/channel password <channel> [password]` | `/ch pw` | `smpcore.chat.channel.create` |
| `/channel color <channel> <colour>` | `/ch col` | `smpcore.chat.channel.create` |
| `/channels` | `/chs` | `smpcore.chat.use` |
| `/message <player> <message>` (also `/tell`, `/w`, `/whisper`) | `/msg` | `smpcore.chat.message` |
| `/reply <message>` | `/r` | `smpcore.chat.message` |
| `/messagetoggle` | `/msgtoggle` | `smpcore.chat.message` |
| `/ignore <player>` | `/ig` | `smpcore.chat.ignore` |
| `/ignorelist` | `/igl` | `smpcore.chat.ignore` |
| `/chatmentions` | `/cmentions` | `smpcore.chat.use` |
| `/socialspy` | `/spy` | `smpcore.chat.socialspy` |
| `/chatmute <player> [duration] [reason]` | `/cmute` | `smpcore.chat.mute` |
| `/chatunmute <player>` | `/cunmute` | `smpcore.chat.mute` |
| `/chatmutes` | `/cmutes` | `smpcore.chat.mute` |
| `/clearchat` | `/cc` | `smpcore.chat.clear` |
| `/chatlock` | `/clk` | `smpcore.chat.lock` |
| `/broadcast <message>` | `/bc` | `smpcore.chat.broadcast` |
| `/chatprefix [player]` | `/cpx` | `smpcore.chat.prefix.info` (`.others` for another player) |

## Friends

| Command | Short | Permission |
|---|---|---|
| `/friend [add\|accept\|deny\|cancel\|remove\|requests\|favourite\|toggle\|notify\|list] [player]` | `/fr` | `smpcore.friends.use` |
| `/friends` | `/frs` | `smpcore.friends.use` |
| `/friendchat <message>` | `/fc` | `smpcore.friends.chat` |

## Party

| Command | Short | Permission |
|---|---|---|
| `/party [create\|invite\|accept\|deny\|leave\|kick\|leader\|info\|list] [player]` | `/pt` | `smpcore.party.use` |
| `/party join <player>` | `/pt jn` | `smpcore.party.join` |
| `/party disband [player]` | `/pt db` | `smpcore.party.use` (`smpcore.party.admin.disband` for another player's party) |
| `/party info <player>` | `/pt i` | `smpcore.party.info.others` for another player |
| `/party pvp` | `/pt pv` | `smpcore.party.friendlyfire` (leader only) |
| `/party open` | `/pt op` | `smpcore.party.open` (leader only) |
| `/party tp [member]` | `/pt t` | `smpcore.party.teleport` |
| `/partychat <message>` | `/pc` | `smpcore.party.chat` |

`/party` alone opens the member menu, `/party <player>` invites. Party size comes from `smpcore.party.size.<n>` of the
leader (`smpcore.party.size.unlimited` for no limit), otherwise `default-size`.

## Guild

| Command | Short | Permission |
|---|---|---|
| `/guild create <tag> <name>` | `/gd cr` | `smpcore.guild.create` |
| `/guild [invite\|accept\|deny\|leave\|kick\|promote\|demote\|transfer\|info\|members] [player\|guild]` | `/gd` | `smpcore.guild.use` |
| `/guild join <guild>` | `/gd jn` | `smpcore.guild.join` |
| `/guild disband [guild]` | `/gd db` | `smpcore.guild.use` (`smpcore.guild.admin.disband` for another guild) |
| `/guild list [members\|bank] [page]` | `/gd ls` | `smpcore.guild.use` |
| `/guild home` | `/gd hm` | `smpcore.guild.home` |
| `/guild [sethome\|description\|rename\|tag\|open\|pvp]` | `/gd sh`, `ds`, `rn`, `tg`, `op`, `pv` | `smpcore.guild.use` and the rank's rights |
| `/guild [bank\|deposit\|withdraw] [amount]` | `/gd bk`, `dp`, `wd` | `smpcore.guild.bank` |
| `/guild [ally\|unally] <guild>` | `/gd al`, `ual` | `smpcore.guild.use` and the rank's rights |
| `/guildchat <message>` | `/gc` | `smpcore.guild.chat` |
| `/allychat <message>` | `/alc` | `smpcore.guild.allychat` |

`/guild` alone opens the member menu. A guild is found by its name or tag. The owner may do everything; what
officers and members may do (invite, kick, promote, set-home, withdraw, description, ally, settings) is set under
`roles` in `modules/guild/config.yml`. Guild size comes from `smpcore.guild.members.<n>` of the owner
(`smpcore.guild.members.unlimited` for no limit), otherwise `default-members`. An alliance forms when both guilds
ask for it; disbanding pays the bank out to the owner.

## Player list

| Command | Short | Permission |
|---|---|---|
| `/tablist [info] [player]` | `/tl i` | `smpcore.tablist.info` |
| `/tablist refresh` | `/tl rf` | `smpcore.tablist.refresh` |

Players are listed by the highest `smpcore.tablist.weight.<n>` they were given and the weight of their chat group
(`sort.groups`), highest first. Only nodes that were set count, so operators are not moved to the top.

## Combat

| Command | Short | Permission |
|---|---|---|
| `/combat` | `/ct` | `smpcore.combat.use` |
| `/pvp` | `/pvpt` | `smpcore.combat.pvp` |
| `/combatadmin <tag\|untag\|list\|stats> [player]` | `/cta` | `smpcore.combat.admin` |
| `/combatzone <pos1\|pos2\|create\|delete\|list> [zone]` | `/cz` | `smpcore.combat.zones` |

With the `PERMISSION` command policy, `smpcore.combat.command.<command>` allows a command during combat.

## Mail

| Command | Short | Permission |
|---|---|---|
| `/mail` or `/mail read` | `/ml` | `smpcore.mail.use` |
| `/mail send <player> <message>` | `/ml s` | `smpcore.mail.send` |
| `/mail items <player> [message]` | `/ml it` | `smpcore.mail.items` |
| `/mail clear` | `/ml cl` | `smpcore.mail.use` |
| `/mail sendall <message>` | `/ml sa` | `smpcore.mail.sendall` |

## Welcome

| Command | Short | Permission |
|---|---|---|
| `/motd` | `/mo` | `smpcore.welcome.motd` |

## Kill log

| Command | Short | Permission |
|---|---|---|
| `/killstats [player]` | `/ks` | `smpcore.killlog.stats` |
| `/killlog [player]` | `/kl` | `smpcore.killlog.log` |
| `/killtop` | `/ktop` | `smpcore.killlog.top` |

## Placeholders

| Command | Short | Permission |
|---|---|---|
| `/placeholders [list] [search] [page]` | `/phs` | `smpcore.placeholders.list` |
| `/placeholders parse <player> <text>` | `/phs p` | `smpcore.placeholders.parse` |
| `/placeholders status` | `/phs s` | `smpcore.placeholders.status` |
