package team.korscripterdev.smpcore.bootstrap;

import net.kyori.adventure.key.Key;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import team.korscripterdev.smpcore.registry.FeatureDefinition;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EscMenuTest {

    private static final Path BUNDLED = Path.of("src/main/resources/languages");

    private static YamlConfiguration yaml(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    /** The list is written by hand, so check it against what the modules really declare. */
    @Test
    void everyItemMatchesAMenuEntryAndAFeature() throws IOException {
        String sources;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            sources = files.filter(p -> p.toString().endsWith(".java")).map(p -> {
                try {
                    return Files.readString(p, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }).collect(Collectors.joining("\n"));
        }
        Set<String> features = team.korscripterdev.smpcore.DeclarationsTest.declareAll().features().stream()
                .map(FeatureDefinition::id).collect(Collectors.toSet());
        Map<String, String> english = EscMenu.messages(Path.of("missing"), BUNDLED, "en_us");
        for (EscMenu.Item item : EscMenu.ITEMS) {
            assertTrue(sources.contains("new MainMenu.Entry(\"" + item.id() + "\""), "no menu entry " + item.id());
            assertTrue(features.contains(item.feature()), "no feature " + item.feature());
            assertTrue(item.feature().startsWith(item.module() + "."), "feature of another module: " + item.feature());
            assertNotNull(english.get(item.labelKey()), "no English label " + item.labelKey());
        }
        assertNotNull(english.get("menu.open-full"));
        assertTrue(features.contains(EscMenu.ADMIN.feature()), "no feature " + EscMenu.ADMIN.feature());
        assertNotNull(english.get(EscMenu.ADMIN.labelKey()));
        // The pause screen is the menu itself, so a new personal menu entry must be added to EscMenu as well.
        java.util.regex.Matcher player = java.util.regex.Pattern
                .compile("new MainMenu\\.Entry\\(\"([a-z0-9-]+)\", MainMenu\\.Section\\.PLAYER").matcher(sources);
        Set<String> listed = EscMenu.ITEMS.stream().map(EscMenu.Item::id).collect(Collectors.toSet());
        int found = 0;
        while (player.find()) {
            found++;
            assertTrue(listed.contains(player.group(1)), "personal menu entry missing from the pause screen: " + player.group(1));
        }
        assertEquals(EscMenu.ITEMS.size(), found);
    }

    @Test
    void hidesDisabledModulesAndFeatures() throws InvalidConfigurationException {
        List<EscMenu.Item> all = EscMenu.visible(yaml("modules: {}"), yaml("disabled: []"));
        assertEquals(EscMenu.ITEMS, all);
        List<String> shown = EscMenu.visible(yaml("modules:\n  teleport: false\n  home: true"),
                yaml("disabled: [mail.menu-entry]")).stream().map(EscMenu.Item::id).toList();
        assertFalse(shown.contains("teleport"));
        assertFalse(shown.contains("warps"));
        assertFalse(shown.contains("mail"));
        assertTrue(shown.contains("homes"));
    }

    @Test
    void clickKeysRoundTripAndRejectOthers() {
        for (EscMenu.Item item : EscMenu.ITEMS) {
            assertEquals(Optional.of(item.id()), EscMenu.entryOf(EscMenu.clickKey(item)));
        }
        assertTrue(EscMenu.entryOf(Key.key("smpcore", "open/unknown")).isEmpty());
        assertTrue(EscMenu.entryOf(Key.key("other", "open/homes")).isEmpty());
        assertTrue(EscMenu.entryOf(SMPCoreBootstrap.OPEN_MENU).isEmpty());
        assertEquals(Optional.of("admin"), EscMenu.entryOf(EscMenu.clickKey(EscMenu.ADMIN)));
    }

    @Test
    void slotKeysRoundTrip() {
        assertEquals(SMPCoreBootstrap.MENU_DIALOG, EscMenu.slotKey(0));
        for (int slot = 0; slot < 40; slot++) {
            Key key = EscMenu.slotKey(slot);
            assertEquals(slot, EscMenu.slotIndex(key.namespace(), key.value()));
        }
        assertEquals(-1, EscMenu.slotIndex("minecraft", "menu"));
        assertEquals(-1, EscMenu.slotIndex("smpcore", "menu/0"));
        assertEquals(-1, EscMenu.slotIndex("smpcore", "menu/x"));
        assertEquals(-1, EscMenu.slotIndex("smpcore", "menus"));
        assertEquals(-1, EscMenu.slotIndex("smpcore", "open_menu"));
        assertEquals(32 + EscMenu.SPARE_SLOTS, EscMenu.slotCount(32));
        assertEquals(1 + EscMenu.SPARE_SLOTS, EscMenu.slotCount(0));
    }

    @Test
    void everyBundledLanguageGetsASlot() {
        Set<String> languages = EscMenu.languages(Path.of("missing"), BUNDLED);
        assertEquals(team.korscripterdev.smpcore.localization.Locales.SUPPORTED.size(), languages.size());
        assertTrue(languages.containsAll(team.korscripterdev.smpcore.localization.Locales.SUPPORTED));
    }

    @Test
    void ownLanguageIsNeverLeftWithoutASlot() {
        List<String> languages = List.of("de_de", "en_us", "ja_jp", "ko_kr");
        assertEquals(languages, EscMenu.assignSlots(languages, 12, "ko_kr"));
        assertEquals(List.of("de_de", "ko_kr"), EscMenu.assignSlots(languages, 2, "ko_kr"));
        assertEquals(List.of("de_de", "en_us"), EscMenu.assignSlots(languages, 2, "en_us"));
        assertEquals(List.of("de_de", "en_us"), EscMenu.assignSlots(languages, 2, "xx_xx"));
    }

    @Test
    void tagsPointAtOneSlotAndKeepOtherDialogs() {
        Set<Integer> slots = Set.of(40, 41, 42);
        assertEquals(List.of(7, 42), toList(EscMenu.retarget(new int[]{7, 40}, slots, 42)));
        assertEquals(List.of(41), toList(EscMenu.retarget(new int[]{40, 41, 42}, slots, 41)));
        assertEquals(null, EscMenu.retarget(new int[]{3, 4}, slots, 41));
    }

    private static List<Integer> toList(int[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    @Test
    void emptyTitleAndButtonUseTheTranslation() {
        assertEquals("서버 메뉴", SMPCoreBootstrap.title("", "서버 메뉴"));
        assertEquals("서버 메뉴", SMPCoreBootstrap.title("Server Menu", "서버 메뉴"));
        assertEquals("<gold>SMP", SMPCoreBootstrap.title("<gold>SMP", "서버 메뉴"));
        assertEquals("전체 메뉴", SMPCoreBootstrap.buttonText("Open", "전체 메뉴"));
        assertEquals("Go", SMPCoreBootstrap.buttonText("Go", "전체 메뉴"));
        Map<String, String> english = EscMenu.messages(Path.of("missing"), BUNDLED, "en_us");
        assertEquals("Server Menu", english.get("menu.server-menu"));
    }

    @Test
    void installedTextWinsThenServerLanguageThenEnglish(@TempDir Path installed) throws IOException {
        Files.createDirectories(installed.resolve("ko_kr"));
        Files.writeString(installed.resolve("ko_kr/home.yml"), "home:\n  menu: \"내 집들\"\n", StandardCharsets.UTF_8);
        Map<String, String> korean = EscMenu.messages(installed, BUNDLED, "ko_kr");
        assertEquals("내 집들", korean.get("home.menu"));
        Map<String, String> bundledKorean = EscMenu.messages(installed.resolve("none"), BUNDLED, "ko_kr");
        assertEquals(bundledKorean.get("friends.menu"), korean.get("friends.menu"));
        assertFalse(bundledKorean.get("friends.menu").equals("Friends"));
        Map<String, String> unknown = EscMenu.messages(installed, BUNDLED, "xx_xx");
        assertEquals("Friends", unknown.get("friends.menu"));
    }
}
