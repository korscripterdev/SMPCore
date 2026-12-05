package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;
import team.korscripterdev.smpcore.integration.IntegrationPolicy;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatPrefixesTest {

    private static final ChatPrefixes.Meta OWN = new ChatPrefixes.Meta("[Own] ", "", "owngroup");
    private static final ChatPrefixes.Meta EXTERNAL = new ChatPrefixes.Meta("&c[Ext] ", "&7*", "");

    private static ChatPrefixes.Resolved choose(IntegrationPolicy policy, boolean externalInstalled) {
        return ChatPrefixes.choose(policy, () -> OWN, externalInstalled ? () -> EXTERNAL : null, ChatPrefixes.Source.LUCKPERMS);
    }

    @Test
    void policiesPickTheSource() {
        assertEquals(new ChatPrefixes.Resolved(EXTERNAL, ChatPrefixes.Source.LUCKPERMS), choose(IntegrationPolicy.AUTO, true));
        assertEquals(new ChatPrefixes.Resolved(OWN, ChatPrefixes.Source.OWN), choose(IntegrationPolicy.AUTO, false));
        assertEquals(new ChatPrefixes.Resolved(OWN, ChatPrefixes.Source.OWN), choose(IntegrationPolicy.INTERNAL, true));
        assertEquals(new ChatPrefixes.Resolved(EXTERNAL, ChatPrefixes.Source.LUCKPERMS), choose(IntegrationPolicy.EXTERNAL, true));
        assertEquals(ChatPrefixes.Meta.EMPTY, choose(IntegrationPolicy.EXTERNAL, false).meta());
        assertEquals(ChatPrefixes.Meta.EMPTY, choose(IntegrationPolicy.DISABLED, true).meta());
    }

    @Test
    void preferPoliciesFillEmptyValuesFromTheOtherSide() {
        ChatPrefixes.Resolved internal = choose(IntegrationPolicy.PREFER_INTERNAL, true);
        assertEquals(new ChatPrefixes.Meta("[Own] ", "&7*", "owngroup"), internal.meta());
        assertEquals(ChatPrefixes.Source.MIXED, internal.source());

        ChatPrefixes.Resolved external = choose(IntegrationPolicy.PREFER_EXTERNAL, true);
        assertEquals(new ChatPrefixes.Meta("&c[Ext] ", "&7*", "owngroup"), external.meta());
        assertEquals(ChatPrefixes.Source.MIXED, external.source());

        ChatPrefixes.Resolved alone = choose(IntegrationPolicy.PREFER_EXTERNAL, false);
        assertEquals(OWN, alone.meta());
        assertEquals(ChatPrefixes.Source.OWN, alone.source());
    }

    @Test
    void ownListUsesTheFirstPermissionThePlayerHas() {
        List<ChatPrefixes.Own> list = List.of(
                new ChatPrefixes.Own("p.admin", new ChatPrefixes.Meta("A", "", "admin")),
                new ChatPrefixes.Own("p.vip", new ChatPrefixes.Meta("V", "", "vip")));
        assertEquals("V", ChatPrefixes.own(list, Set.of("p.vip")::contains).prefix());
        assertEquals("A", ChatPrefixes.own(list, Set.of("p.vip", "p.admin")::contains).prefix());
        assertEquals(ChatPrefixes.Meta.EMPTY, ChatPrefixes.own(list, Set.<String>of()::contains));
    }

    @Test
    void settingsAreRead() throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("""
                prefixes:
                  policy: prefer-external
                  external: luckperms
                  own:
                    mod:
                      prefix: "<green>[Mod] "
                    helper:
                      permission: custom.helper
                      prefix: "[H] "
                      group: helpers
                """);
        SettingsReader reader = new SettingsReader(yaml, "test");
        ChatPrefixes.Settings settings = ChatPrefixes.Settings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals(IntegrationPolicy.PREFER_EXTERNAL, settings.policy());
        assertEquals(ChatPrefixes.External.LUCKPERMS, settings.external());
        assertEquals(new ChatPrefixes.Own("smpcore.chat.prefix.mod", new ChatPrefixes.Meta("<green>[Mod] ", "", "mod")),
                settings.own().get(0));
        assertEquals(new ChatPrefixes.Own("custom.helper", new ChatPrefixes.Meta("[H] ", "", "helpers")), settings.own().get(1));

        YamlConfiguration bad = new YamlConfiguration();
        bad.loadFromString("prefixes:\n  policy: sometimes\n");
        SettingsReader badReader = new SettingsReader(bad, "test");
        assertEquals(IntegrationPolicy.AUTO, ChatPrefixes.Settings.read(badReader).policy());
        assertEquals(1, badReader.problems().size());
    }

    @Test
    void shippedConfigHasValidPrefixes() {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resources.resolve("modules/chat/config.yml").toFile());
        SettingsReader reader = new SettingsReader(yaml, "modules/chat/config.yml");
        ChatPrefixes.Settings settings = ChatPrefixes.Settings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals(IntegrationPolicy.AUTO, settings.policy());
        assertEquals("smpcore.chat.prefix.admin", settings.own().get(0).permission());
        assertTrue(ChatSettings.DEFAULT_FORMAT.contains("<prefix>"));
    }

    @Test
    void legacyAndMiniMessagePrefixesAreRead() {
        ChatPrefixes prefixes = new ChatPrefixes(Logger.getAnonymousLogger(), MiniMessage.miniMessage()::deserialize,
                new ChatPrefixes.Settings(IntegrationPolicy.AUTO, ChatPrefixes.External.AUTO, List.of()));

        Component ampersand = prefixes.component("&c[Admin] ");
        assertEquals("[Admin] ", PlainTextComponentSerializer.plainText().serialize(ampersand));
        assertEquals(NamedTextColor.RED, ampersand.children().isEmpty() ? ampersand.color() : ampersand.children().get(0).color());

        Component hex = prefixes.component("&#ff8800Gold");
        assertEquals(TextColor.color(0xff8800), hex.children().isEmpty() ? hex.color() : hex.children().get(0).color());

        Component section = prefixes.component("§a[VIP]");
        assertEquals("[VIP]", PlainTextComponentSerializer.plainText().serialize(section));

        Component mini = prefixes.component("<gold>[VIP]</gold> ");
        assertEquals("[VIP] ", PlainTextComponentSerializer.plainText().serialize(mini));

        // a plain & that is not a colour code stays MiniMessage text
        assertEquals("Tom & Jerry", PlainTextComponentSerializer.plainText().serialize(prefixes.component("Tom & Jerry")));
        assertEquals(Component.empty(), prefixes.component(""));

        assertEquals("&c[Admin] ", prefixes.legacy("&c[Admin] "));
        assertTrue(prefixes.legacy("<gold>[VIP]</gold> ").startsWith("&6[VIP]"), prefixes.legacy("<gold>[VIP]</gold> "));
    }
}
