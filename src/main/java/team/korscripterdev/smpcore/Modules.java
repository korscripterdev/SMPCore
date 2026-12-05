package team.korscripterdev.smpcore;

import team.korscripterdev.smpcore.core.SMPCore;
import team.korscripterdev.smpcore.feature.administration.AdministrationModule;
import team.korscripterdev.smpcore.feature.chat.ChatModule;
import team.korscripterdev.smpcore.feature.combat.CombatModule;
import team.korscripterdev.smpcore.feature.economy.EconomyModule;
import team.korscripterdev.smpcore.feature.friends.FriendModule;
import team.korscripterdev.smpcore.feature.teleport.TeleportModule;
import team.korscripterdev.smpcore.feature.welcome.WelcomeModule;
import team.korscripterdev.smpcore.feature.guild.GuildModule;
import team.korscripterdev.smpcore.feature.home.HomeModule;
import team.korscripterdev.smpcore.feature.killlog.KillLogModule;
import team.korscripterdev.smpcore.feature.mail.MailModule;
import team.korscripterdev.smpcore.feature.party.PartyModule;
import team.korscripterdev.smpcore.feature.placeholders.PlaceholdersModule;
import team.korscripterdev.smpcore.feature.tablist.TabListModule;
import team.korscripterdev.smpcore.lifecycle.ReloadService;
import team.korscripterdev.smpcore.module.SmpModule;

import java.util.List;

/**
 * The modules shipped in this jar, in declaration order.
 */
final class Modules {

    private Modules() {
    }

    static List<SmpModule> create(SMPCore core, ReloadService reloads) {
        return List.of(
                new AdministrationModule(core, reloads),
                new EconomyModule(core),
                new TeleportModule(core),
                new HomeModule(core),
                new ChatModule(core),
                new FriendModule(core),
                new PartyModule(core),
                new GuildModule(core),
                new TabListModule(core),
                new CombatModule(core),
                new MailModule(core),
                new WelcomeModule(core),
                new KillLogModule(core),
                new PlaceholdersModule(core));
    }
}
