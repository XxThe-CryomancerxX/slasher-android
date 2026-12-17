// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.util.*;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import com.slasher.app.GenreMetadata.Style;

/** Ranks a finite continuation for a single search selection. Search position has no weight. */
final class SearchRadio {
    static final int LIMIT = 15;
    private static final Pattern TALK = Pattern.compile(
            "\\b(montage|gameplay|amv|fan edit|nightcore|sub thai|sub esp|traducao|legendado|podcast|entrevista|react|reaction|reagindo|tutorial|karaoke|review|making of|behind the scenes|shorts|full album|album completo|compilacao|playlist|aula|como tocar|type beat)\\b");
    // Strip the whole edition credit before folding punctuation, so "DJ Lua"
    // in "(DJ Lua Remix)" never becomes part of the song's identity.
    private static final Pattern EDITION = Pattern.compile(
            "(?iu)[(\\[][^()\\[\\]]*\\b(?:remix|remaster(?:ed|izad[oa])?|instrumental|demo|"
                    + "ac[oú]stic[oa]|acoustic|vers[aã]o|version|radio edit|rework)\\b[^()\\[\\]]*[)\\]]");
    private static final Pattern VERSION = Pattern.compile(
            "\\s+(?:extended version|extended mix|radio edit|slowed|sped up|speed up|lyrics?|letra|traducao|legendado|official|video oficial|audio oficial|visualizer|remix|cover|ao vivo|live|acoustic|acustico|feat|ft|(?:[12][0-9]{3} )?remaster(?:ed|izad[oa])?)\\b.*$");

    private static final class Song {
        final JSONObject track;
        final String key, artist, title;
        final Set<Style> styles;
        final long duration;
        final boolean official;
        double score;

        Song(JSONObject track) {
            this.track = track;
            key = TrackKeys.canonical(track);
            LyricsLookup.Track parsed = LyricsLookup.track(track.optString("title"), track.optString("artist"), "", 0);
            artist = GenreMetadata.fold(parsed.artist);
            String channel=track.optString("artist");
            official = channel.endsWith(" - Topic") || channel.endsWith("VEVO")
                    || GenreMetadata.fold(track.optString("title")).contains("official")
                    || GenreMetadata.fold(track.optString("title")).contains("oficial");
            String name = GenreMetadata.fold(EDITION.matcher(parsed.title).replaceAll(" "));
            if (!artist.isEmpty() && name.startsWith(artist + " ")) name = name.substring(artist.length()+1);
            title = VERSION.matcher(name).replaceFirst("");
            duration = track.optLong("durationMs");
            styles = GenreMetadata.metadata(track);
            if (styles.isEmpty()) styles.addAll(GenreMetadata.titleHints(track.optString("title")));
        }
    }

    static void collect(Map<String,JSONObject> pool, JSONArray rows, Set<String> related) {
        if (rows == null) return;
        for (int i=0; i<Math.min(50,rows.length()); i++) {
            try {
                JSONObject track=OnlineTrack.clean(rows.optJSONObject(i));
                String key=TrackKeys.canonical(track);
                Jsons.put(track,"trackKey",key);
                pool.putIfAbsent(key,track);
                if (related!=null) related.add(key);
            } catch (IllegalArgumentException ignored) { /* Discard non-video URLs. */ }
        }
    }

    static List<JSONObject> rank(JSONObject seed, Collection<JSONObject> pool, Set<String> related,
            Set<String> blocked, Set<String> artists, Map<String,Double> history, String rotation) {
        Song origin = new Song(seed);
        List<Song> songs = new ArrayList<>();
        Map<String,Double> taste = new HashMap<>();
        Map<String,Set<Style>> evidence = new HashMap<>();
        Map<String,Set<String>> recordings = new HashMap<>();
        for (JSONObject track : pool) {
            if (!GenreMixes.visible(track,blocked,artists)) continue;
            Song song = new Song(track);
            if (song.artist.isEmpty() || song.title.isEmpty() || artists.contains("name:"+song.artist)
                    || artists.contains("name:"+GenreMetadata.performer(track))) continue;
            if (!song.styles.isEmpty()) {
                evidence.computeIfAbsent(song.artist,k->EnumSet.noneOf(Style.class)).addAll(song.styles);
                recordings.computeIfAbsent(song.artist,k->new HashSet<>()).add(song.title);
            }
            double weight = history.getOrDefault(song.key,0d) + (track.optBoolean("favorite")?4:0);
            if (weight>0) taste.merge(song.artist,weight,Double::sum);
            songs.add(song);
        }
        // Infer an untagged artist only from multiple consistent recordings.
        evidence.entrySet().removeIf(e->e.getValue().size()!=1 || recordings.get(e.getKey()).size()<2);
        if (origin.styles.isEmpty()) origin.styles.addAll(evidence.getOrDefault(origin.artist,Collections.emptySet()));

        List<Song> options = new ArrayList<>();
        for (Song song : songs) {
            if (origin.key.equals(song.key) || origin.title.equals(song.title)
                    || song.title.equals(origin.artist+" "+origin.title)
                    || song.duration<60000 || song.duration>Math.max(540000,Math.min(900000,origin.duration*2))
                    || TALK.matcher(GenreMetadata.fold(song.track.optString("title"))).find()) continue;
            boolean same = song.artist.equals(origin.artist);
            boolean linked = related.contains(song.key);
            if (song.styles.isEmpty()) song.styles.addAll(evidence.getOrDefault(song.artist,Collections.emptySet()));
            boolean style = !Collections.disjoint(song.styles,origin.styles);
            if (!style && !origin.styles.isEmpty() && !song.styles.isEmpty()) continue;
            if (!style && !same && !linked) continue;

            // Affinity and length break ties; neither alone makes a song relevant.
            double heard = history.getOrDefault(song.key,0d);
            double familiar = Math.min(8,Math.log1p(taste.getOrDefault(song.artist,0d))*2.5);
            double length = origin.duration<=0 ? 0 : 5*Math.exp(-Math.abs(song.duration-origin.duration)/90000d);
            int hash=(rotation+song.key).hashCode();
            hash = (hash ^ (hash >>> 16)) * 0x45d9f3b;
            double jitter = Math.floorMod(hash ^ (hash >>> 16),1009)/1009d;
            song.score = (linked?26:0) + (style?30:0) + (same?9:0) + familiar + length + (song.official?5:0)
                    + (song.track.optBoolean("favorite")?4:0) + (heard==0?3:Math.min(3,heard))
                    - Math.min(8,heard/2) + jitter*4;
            options.add(song);
        }
        List<JSONObject> result = new ArrayList<>();
        List<String> recent = new ArrayList<>(Collections.singletonList(origin.artist));
        Map<String,Integer> counts = new HashMap<>();
        while (!options.isEmpty() && result.size()<LIMIT) {
            Song best=null;
            double high=Double.NEGATIVE_INFINITY;
            for (Song song:options) {
                if (counts.getOrDefault(song.artist,0)>=3) continue;
                int distance=recent.size()-recent.lastIndexOf(song.artist);
                double penalty=recent.contains(song.artist)?(distance==1?20:distance==2?9:0):0;
                double score=song.score-penalty-counts.getOrDefault(song.artist,0)*5;
                if (score>high || (score==high && best!=null && song.key.compareTo(best.key)<0)) {
                    high=score;
                    best=song;
                }
            }
            if (best==null) break;
            result.add(best.track);
            recent.add(best.artist);
            counts.merge(best.artist,1,Integer::sum);
            String name=best.title;
            options.removeIf(song->song.title.equals(name));
        }
        return result;
    }
}
