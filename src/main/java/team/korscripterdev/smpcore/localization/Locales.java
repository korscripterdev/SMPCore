package team.korscripterdev.smpcore.localization;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Supported language codes, written the way the Minecraft client reports them.
 */
public final class Locales {

    public static final String FALLBACK = "en_us";

    public static final List<String> SUPPORTED = List.of(
            "ko_kr", "en_us", "ja_jp", "zh_cn", "zh_tw", "de_de", "fr_fr", "es_es",
            "pt_pt", "pt_br", "ru_ru", "uk_ua", "it_it", "nl_nl", "pl_pl", "cs_cz",
            "sk_sk", "hu_hu", "ro_ro", "bg_bg", "sv_se", "nb_no", "da_dk", "fi_fi",
            "el_gr", "tr_tr", "ar_sa", "he_il", "hi_in", "th_th", "vi_vn", "id_id");

    private static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("no_no", "nb_no");
        ALIASES.put("nn_no", "nb_no");
        ALIASES.put("zh_hk", "zh_tw");
        ALIASES.put("in_id", "id_id");
        ALIASES.put("iw_il", "he_il");
    }

    private Locales() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }

    public static String of(Locale locale) {
        if (locale == null) {
            return "";
        }
        String country = locale.getCountry();
        return normalize(country.isEmpty() ? locale.getLanguage() : locale.getLanguage() + "_" + country);
    }

    /**
     * Maps an arbitrary client or user supplied locale to one of the supported codes.
     * Exact matches win, then known aliases, then the first supported code with the same language.
     */
    public static Optional<String> resolve(String raw, List<String> available) {
        String code = normalize(raw);
        if (code.isEmpty()) {
            return Optional.empty();
        }
        if (available.contains(code)) {
            return Optional.of(code);
        }
        String alias = ALIASES.get(code);
        if (alias != null && available.contains(alias)) {
            return Optional.of(alias);
        }
        int split = code.indexOf('_');
        String language = split < 0 ? code : code.substring(0, split);
        if (language.equals("no") || language.equals("nn")) {
            language = "nb";
        }
        for (String candidate : available) {
            if (candidate.startsWith(language + "_")) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
