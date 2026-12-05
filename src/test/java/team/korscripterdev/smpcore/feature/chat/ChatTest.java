package team.korscripterdev.smpcore.feature.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import team.korscripterdev.smpcore.configuration.SettingsReader;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void filterReplacesWholeWordsOnly() {
        ChatFilter filter = new ChatFilter(List.of("bad", " "));
        assertEquals("that is *** news", filter.censor("that is BAD news"));
        assertEquals("badge stays", filter.censor("badge stays"));
        assertEquals("*** ***!", plain(filter.censor(Component.text("bad bad!"))));
        assertFalse(new ChatFilter(List.of()).active());
    }

    @Test
    void capsNeedEnoughLetters() {
        assertTrue(ChatFilter.tooManyCaps("HELLO EVERYONE", 70, 8));
        assertFalse(ChatFilter.tooManyCaps("HI ALL", 70, 8));
        assertFalse(ChatFilter.tooManyCaps("Hello Everyone", 70, 8));
        assertFalse(ChatFilter.tooManyCaps("HELLO EVERYONE", 100, 8));
    }

    @Test
    void duplicatesIgnoreCaseSpacesAndPunctuation() {
        assertEquals(ChatFilter.normalise("Hello there!"), ChatFilter.normalise("hello   there"));
    }

    @Test
    void mentionsMatchWholeNames() {
        assertTrue(ChatFilter.mentions("hey steve, look", "Steve"));
        assertTrue(ChatFilter.mentions("@Steve hi", "Steve"));
        assertFalse(ChatFilter.mentions("steven is here", "Steve"));
        assertFalse(ChatFilter.mentions("x_steve", "Steve"));
    }

    @Test
    void highlightColoursOnlyTheName() {
        Component message = ChatListener.highlight(Component.text("hi Steve!"), "Steve", "yellow");
        assertEquals("hi Steve!", plain(message));
        List<Component> parts = new ArrayList<>(message.children());
        parts.addFirst(message);
        assertTrue(parts.stream().anyMatch(c -> c instanceof TextComponent t && t.content().equals("Steve")
                && NamedTextColor.YELLOW.equals(c.color())));
    }

    @Test
    void defaultFormatRendersInSpecifiedColours() {
        Component line = MiniMessage.miniMessage().deserialize(ChatSettings.DEFAULT_FORMAT,
                Placeholder.component("player_head", Component.empty()),
                Placeholder.component("channel", Component.text("G", NamedTextColor.BLUE)),
                Placeholder.component("prefix", Component.text("[VIP] ", NamedTextColor.GOLD)),
                Placeholder.component("suffix", Component.text("*", NamedTextColor.RED)),
                Placeholder.component("name", Component.text("Steve")),
                Placeholder.component("message", Component.text("hello")));
        assertEquals(" G | [VIP] Steve* > hello", plain(line));
        List<Component> flat = new ArrayList<>();
        collect(line, flat);
        assertEquals(NamedTextColor.BLUE, colourOf(flat, "G"));
        assertEquals(NamedTextColor.WHITE, colourOf(flat, "|"));
        assertEquals(NamedTextColor.GRAY, colourOf(flat, "Steve"));
        assertEquals(NamedTextColor.GOLD, colourOf(flat, "[VIP]"));
        assertEquals(NamedTextColor.RED, colourOf(flat, "*"));
        assertEquals(NamedTextColor.WHITE, colourOf(flat, ">"));
        assertEquals(NamedTextColor.WHITE, colourOf(flat, "hello"));
    }

    private static void collect(Component component, List<Component> out) {
        out.add(component);
        component.children().forEach(child -> collect(child, out));
    }

    /** Colour of the text component with this content, inherited from its closest coloured parent. */
    private static NamedTextColor colourOf(List<Component> flat, String content) {
        return find(flat.getFirst(), content, null);
    }

    private static NamedTextColor find(Component component, String content, NamedTextColor inherited) {
        NamedTextColor colour = component.color() == null ? inherited : NamedTextColor.namedColor(component.color().value());
        if (component instanceof TextComponent text && text.content().trim().equals(content)) {
            return colour;
        }
        for (Component child : component.children()) {
            NamedTextColor found = find(child, content, colour);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Test
    void shippedConfigReadsWithoutProblems() {
        Path resources = Path.of(System.getProperty("smpcore.resources", "src/main/resources"));
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(resources.resolve("modules/chat/config.yml").toFile());
        SettingsReader reader = new SettingsReader(yaml, "modules/chat/config.yml");
        ChatSettings settings = ChatSettings.read(reader);
        assertEquals(List.of(), reader.problems());
        assertEquals("global", settings.defaultChannel());
        ChatChannel global = settings.channels().get("global");
        assertEquals("G", global.letter());
        assertEquals("blue", global.color());
        assertEquals(0, global.range());
        ChatChannel local = settings.channels().get("local");
        assertEquals("L", local.letter());
        assertEquals("yellow", local.color());
        assertTrue(local.range() > 0);
        assertEquals("smpcore.chat.channel.staff", settings.channels().get("staff").permission());
        assertEquals(750, settings.minInterval().toMillis());
    }

    @Test
    void invalidChannelsAreReported() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("channels.Bad Name.letter", "B");
        yaml.set("channels.ok.color", "not-a-colour");
        yaml.set("default-channel", "missing");
        SettingsReader reader = new SettingsReader(yaml, "test");
        ChatSettings settings = ChatSettings.read(reader);
        assertEquals(3, reader.problems().size());
        assertEquals("ok", settings.defaultChannel());
        assertEquals("white", settings.channels().get("ok").color());
    }

    @Test
    void rangeChecksUseWorldAndDistance() {
        UUID world = UUID.randomUUID();
        ChatService.Position a = new ChatService.Position(world, 0, 64, 0);
        assertTrue(a.within(new ChatService.Position(world, 60, 64, 60), 100, true));
        assertFalse(a.within(new ChatService.Position(world, 90, 64, 90), 100, true));
        assertFalse(a.within(new ChatService.Position(UUID.randomUUID(), 0, 64, 0), 100, false));
        assertTrue(a.within(new ChatService.Position(UUID.randomUUID(), 0, 64, 0), 0, false));
        assertFalse(a.within(new ChatService.Position(UUID.randomUUID(), 0, 64, 0), 0, true));
    }

    @Test
    void passwordsAreSaltedPerChannel() {
        assertEquals(ChatChannel.hash("Club", "pw"), ChatChannel.hash("club", "pw"));
        assertFalse(ChatChannel.hash("club", "pw").equals(ChatChannel.hash("other", "pw")));
        assertNull(new ChatChannel("x", "X", "white", "", "", 0, false, false, true, null, null, true).passwordHash());
    }

    @Test
    void reservedWordsAreNotChannelNames() {
        assertTrue(ChatCommands.RESERVED.contains("create"));
        assertTrue(ChatSettings.CHANNEL_ID.matcher("club_1").matches());
        assertFalse(ChatSettings.CHANNEL_ID.matcher("Club").matches());
    }
}
