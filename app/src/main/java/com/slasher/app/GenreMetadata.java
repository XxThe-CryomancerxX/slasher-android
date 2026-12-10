// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only explicit genres and whole publisher tags qualify as metadata. */
final class GenreMetadata {
    enum Style {
        ROCK("rock", "Rock", "alternative rock", "indie rock", "classic rock", "hard rock", "punk rock", "punk", "grunge", "rock nacional", "pop rock"),
        METAL("metal", "Metal", "heavy metal", "nu metal", "death metal", "black metal", "thrash metal", "metalcore", "power metal"),
        POP("pop", "Pop", "indie pop", "k pop", "kpop", "j pop", "jpop", "synthpop", "dance pop", "pop brasileiro", "pop nacional"),
        RAP("hip-hop", "Rap e hip-hop", "rap", "rap nacional", "hip hop", "trap", "trap nacional", "boom bap", "drill", "rap brasileiro"),
        ELECTRONIC("eletronica", "Eletrônica", "electronic", "electronica", "electronic music", "musica eletronica", "edm", "house", "deep house", "tech house", "techno", "trance", "dubstep", "drum and bass", "dnb"),
        LOFI("lo-fi", "Lo-fi", "lofi", "lo fi hip hop", "lofi hip hop", "lo fi beats", "chillhop"),
        MPB("mpb", "MPB", "musica popular brasileira", "bossa nova", "tropicalia", "tropicalismo"),
        SAMBA("samba", "Samba e pagode", "pagode", "samba rock", "samba de roda", "samba enredo"),
        FUNK_BR("funk-brasileiro", "Funk brasileiro", "baile funk", "funk carioca", "funk paulista", "funk ostentacao", "funk melody", "funk br", "mandelao"),
        SERTANEJO("sertanejo", "Sertanejo", "sertanejo universitario", "sertanejo raiz", "moda de viola", "arrocha"),
        FORRO("forro", "Forró", "forro pe de serra", "forro eletronico", "baiao", "xote", "piseiro"),
        JAZZ("jazz", "Jazz", "smooth jazz", "jazz fusion", "bebop", "swing jazz"),
        BLUES("blues", "Blues", "delta blues", "blues rock", "electric blues"),
        SOUL("r-and-b", "R&B e soul", "r&b", "rnb", "rhythm and blues", "soul", "neo soul", "motown"),
        CLASSICAL("classica", "Clássica", "classical", "classical music", "musica classica", "baroque", "barroco", "opera"),
        REGGAE("reggae", "Reggae", "roots reggae", "dub reggae", "reggae rock"),
        COUNTRY("country", "Country", "country music", "country rock", "bluegrass", "americana"),
        LATIN("latina", "Música latina", "latin", "latin music", "latino", "reggaeton", "salsa", "bachata", "merengue", "cumbia"),
        GOSPEL("gospel", "Gospel", "musica gospel", "gospel brasileiro", "louvor", "worship"),
        FOLK("folk", "Folk", "folk rock", "indie folk"),
        AMBIENT("ambient", "Ambient", "ambient music", "dark ambient", "new age"),
        SOUNDTRACK("trilha-sonora", "Trilha sonora", "soundtrack", "original soundtrack", "film score", "video game soundtrack");

        final String id, label;
        final String[] aliases;
        Style(String id, String label, String... aliases) {
            this.id = id;
            this.label = label;
            this.aliases = aliases;
        }
    }

    private static final int GENRE_LIMIT = 120;
    private static final Map<String, Style> ALIASES = aliases();
    // ID3v1 genre numbers also appear in older ID3v2 TCON frames.
    private static final Map<String, Style> ID3 = Map.ofEntries(
            Map.entry("0", Style.BLUES), Map.entry("1", Style.ROCK), Map.entry("2", Style.COUNTRY),
            Map.entry("5", Style.SOUL), Map.entry("6", Style.ROCK), Map.entry("7", Style.RAP),
            Map.entry("8", Style.JAZZ), Map.entry("9", Style.METAL), Map.entry("13", Style.POP),
            Map.entry("14", Style.SOUL), Map.entry("15", Style.RAP), Map.entry("16", Style.REGGAE),
            Map.entry("17", Style.ROCK), Map.entry("18", Style.ELECTRONIC), Map.entry("22", Style.METAL),
            Map.entry("24", Style.SOUNDTRACK), Map.entry("26", Style.AMBIENT), Map.entry("31", Style.ELECTRONIC),
            Map.entry("32", Style.CLASSICAL), Map.entry("38", Style.GOSPEL), Map.entry("42", Style.SOUL),
            Map.entry("43", Style.ROCK), Map.entry("52", Style.ELECTRONIC), Map.entry("79", Style.ROCK));
    private static final Pattern TITLE_MARKER = Pattern.compile("\\[([^\\[\\]]{1,45})\\]|\\(([^()]{1,45})\\)");
    private static final Pattern ID3_PREFIX = Pattern.compile("^\\(([0-9]{1,3})\\)");

    private GenreMetadata() { }

    /** Bounded and canonical across the bridge, track index, and sync operations. */
    static void copy(JSONObject from, JSONObject to) {
        Object raw = from.opt("genre");
        String genre = raw instanceof String ? OnlineTrack.text((String) raw, GENRE_LIMIT) : "";
        if (!genre.isEmpty()) Jsons.put(to, "genre", genre);
        Set<Style> tags = tags(from.optJSONArray("genreTags"));
        if (!tags.isEmpty()) {
            JSONArray cleaned = new JSONArray();
            for (Style style : tags) cleaned.put(style.id);
            Jsons.put(to, "genreTags", cleaned);
        }
    }

    static Set<Style> metadata(JSONObject track) {
        Set<Style> result = EnumSet.noneOf(Style.class);
        String genre = OnlineTrack.text(track.optString("genre"), GENRE_LIMIT);
        for (String piece : genre.split("[;,/|]")) {
            String value = piece.trim();
            Matcher numeric = ID3_PREFIX.matcher(value);
            if (numeric.find()) {
                add(result, ID3.get(numeric.group(1)));
                value = value.substring(numeric.end()).trim();
            }
            add(result, ID3.get(value));
            add(result, ALIASES.get(fold(value)));
        }
        return result.isEmpty() ? tags(track.optJSONArray("genreTags")) : result;
    }

    /** A single bracketed style or an explicit genre label may stand in for a missing tag. */
    static Set<Style> titleHints(String raw) {
        Set<Style> result = EnumSet.noneOf(Style.class);
        String title = OnlineTrack.text(raw, 300);
        Matcher markers = TITLE_MARKER.matcher(title);
        while (markers.find()) {
            String value = fold(markers.group(1) == null ? markers.group(2) : markers.group(1));
            add(result, ALIASES.get(value.replaceFirst("^(?:genero|genre|estilo) ", "")));
        }
        return result;
    }

    private static Set<Style> tags(JSONArray candidates) {
        Set<Style> result = EnumSet.noneOf(Style.class);
        if (candidates == null) return result;
        for (int i = 0; i < Math.min(candidates.length(), 64); i++) {
            Object candidate = candidates.opt(i);
            if (candidate instanceof String) {
                add(result, ALIASES.get(fold(OnlineTrack.text((String) candidate, GENRE_LIMIT))));
            }
        }
        return result;
    }

    private static Map<String, Style> aliases() {
        Map<String, Style> aliases = new HashMap<>();
        for (Style style : Style.values()) {
            aliases.put(fold(style.id), style);
            aliases.put(fold(style.label), style);
            for (String alias : style.aliases) aliases.put(fold(alias), style);
        }
        return aliases;
    }

    static String fold(String value) {
        return Jsons.folded(value).replaceAll("[^\\p{L}\\p{N}&]+", " ").trim();
    }

    private static final Pattern VIDEO_LABEL = Pattern.compile(
            "(?i)\\s*(?:[\\[(]\\s*(?:official (?:music )?video|official audio|lyric video|lyrics|audio oficial|cl[ií]pe oficial|v[ií]deo oficial|letra)\\s*[\\])]|\\s[-–—]\\s+(?:official (?:music )?video|official audio|lyric video|lyrics|audio oficial|cl[ií]pe oficial|v[ií]deo oficial|letra))\\s*$");

    static String performer(JSONObject track) {
        String name = fold(track.optString("artist").replaceFirst("(?i)\\s+-\\s+Topic$", ""));
        return Set.of("various artists", "varios artistas", "artista desconhecido",
                "unknown artist", "artista nao informado").contains(name) ? "" : name;
    }

    static String recording(JSONObject track, String key, String performer) {
        String title = track.optString("title").trim();
        String clean = VIDEO_LABEL.matcher(title).replaceFirst("");
        int separator = clean.indexOf(" - ");
        if (separator > 0 && fold(clean.substring(0, separator)).equals(performer)) {
            clean = clean.substring(separator + 3);
        }
        String name = fold(clean);
        return performer.isEmpty() || name.isEmpty() || Set.of("musica", "musica sem titulo").contains(name)
                ? key : performer + ':' + name;
    }

    private static void add(Set<Style> styles, Style style) {
        if (style != null) styles.add(style);
    }
}
