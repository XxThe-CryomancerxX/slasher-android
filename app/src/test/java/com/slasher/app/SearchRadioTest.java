package com.slasher.app;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SearchRadioTest {
    private JSONObject song(int id,String title,String artist,String genre){
        String key="youtube:"+String.format(Locale.ROOT,"%011d",id);
        return Jsons.of("trackKey",key,"uri","https://www.youtube.com/watch?v="+key.substring(8),
                "title",title,"artist",artist,"genre",genre,"durationMs",180000);
    }
    private final JSONObject seed=song(1,"Sol - Mar (Official Audio)","Sol - Topic","pop");
    private final JSONObject neighbor=song(2,"Nada","Outro","metal");
    private final JSONObject alternative=song(3,"Noite","Lua","pop");
    private final JSONObject familiar=song(4,"Manhã","SolVEVO","pop");
    private List<JSONObject> rank(JSONObject... songs){
        return SearchRadio.rank(seed,Arrays.asList(songs),Set.of(),Set.of(),Set.of(),Map.of(),"test");
    }
    @Test public void searchPositionDoesNotDetermineNext(){
        assertSame(alternative,rank(neighbor,familiar,alternative).get(0));
        assertEquals(rank(neighbor,familiar,alternative),rank(alternative,neighbor,familiar));
        assertTrue(rank(neighbor).isEmpty());
    }
    @Test public void relatedWorksForUntaggedMusic(){
        JSONObject raw=song(5,"Longe","Lua","");
        assertTrue(rank(raw).isEmpty());
        assertSame(raw,SearchRadio.rank(song(1,"A","B",""),List.of(raw),Set.of(raw.optString("trackKey")),
                Set.of(),Set.of(),Map.of(),"session").get(0));
    }
    @Test public void filtersVariantsAndNonSongs(){
        assertTrue(rank(seed,song(5,"Mar (Slowed + Reverb)","Sol","pop"),
                song(6,"Sol - Mar (Official Lyric Video)","Canal","pop"),
                song(7,"Podcast com Sol","Sol","pop"),
                song(8,"Sol - Mar (Extended Version) [Official Lyric Video]","Sol","pop"),
                song(9,"Cowboy montage","Sol","pop"),Jsons.put(familiar,"durationMs",3600000)).isEmpty());
    }
    @Test public void avoidsNamedRemixesAndReissuesOfSearchSelection(){
        assertTrue(rank(song(10,"Mar (DJ Lua Remix)","Sol","pop"),
                song(11,"Mar [2025 Remaster]","Sol","pop"),
                song(12,"Mar - 2025 Remastered","Sol","pop"),
                song(13,"Mar (Versão Acústica)","Sol","pop"),
                song(14,"Mar (Instrumental)","Sol","pop")).isEmpty());
    }
    @Test public void playsOneVersionPerSongAndKeepsDistinctTitles(){
        JSONObject reissue=song(15,"Noite (2024 Remaster)","Lua","pop");
        JSONObject remix=song(16,"Noite [DJ Lua Remix]","Lua","pop");
        JSONObject separate=song(17,"Noite (Parte II)","Lua","pop");
        List<JSONObject> picks=rank(alternative,reissue,remix,separate);
        assertEquals(2,picks.size());
        assertTrue(picks.contains(separate));
    }
    @Test public void aRemixSeedAlsoSkipsTheOriginal(){
        JSONObject remix=song(18,"Noite (Duo Solar Remix)","Lua","pop");
        assertEquals(List.of(familiar),SearchRadio.rank(remix,List.of(alternative,familiar),Set.of(),
                Set.of(),Set.of(),Map.of(),"test"));
    }
    @Test public void respectsHiddenArtistsAndTracks(){
        assertTrue(SearchRadio.rank(seed,List.of(alternative,familiar),Set.of(),
                Set.of(alternative.optString("trackKey")),Set.of("name:sol"),Map.of(),"test").isEmpty());
    }
    @Test public void historyHelpsChooseBetweenCompatibleArtists(){
        JSONObject other=song(6,"Rios","Delta","pop");
        JSONObject heard=song(8,"Outro som","Delta","metal");
        assertSame(other,SearchRadio.rank(seed,List.of(alternative,other,heard),Set.of(),Set.of(),Set.of(),
                Map.of(heard.optString("trackKey"),12d),"test").get(0));
    }
    @Test public void limitsAndAlternates(){
        List<JSONObject> pool=new ArrayList<>();
        for(int i=10;i<55;i++)pool.add(song(i,"Faixa "+i,"Artista "+(i%6),"pop"));
        List<JSONObject> picks=rank(pool.toArray(new JSONObject[0]));
        assertEquals(15,picks.size());
        for(int i=1;i<picks.size();i++)assertNotEquals(picks.get(i-1).optString("artist"),picks.get(i).optString("artist"));
    }
    @Test public void singleArtistCannotFillTheQueue(){
        List<JSONObject> songs=new ArrayList<>();
        for(int i=10;i<20;i++)songs.add(song(i,"Faixa "+i,"Sol","pop"));
        assertEquals(3,rank(songs.toArray(new JSONObject[0])).size());
    }
    @Test public void lyricsIgnoreVideoLabels(){
        assertEquals("Faísca",LyricsLookup.track("Faísca (Visualizer Oficial) [Legendado]","Sol - Topic","",0).title);
    }
}
