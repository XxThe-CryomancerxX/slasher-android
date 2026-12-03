package com.slasher.app;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AccountRecoveryTest {
    @Test public void cleanInstallRecoversAnAccountWithAnExistingBackupEpoch() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String scope = AccountStore.scopeForSubject("restore-" + UUID.randomUUID());
        OperationStore local = new OperationStore(context, scope);
        local.commit("setting", "local-edit", "upsert", Jsons.of("value", "kept"));
        String epoch = "epoch-1700000000000-abcdef12";
        SyncOperation saved = new SyncOperation(epoch, "previous", 1, 8, "track",
                "youtube:abcdefghijk", "upsert", Jsons.of("title", "Saved before reinstall"));
        SyncSegment backup = SyncCoordinator.createSegment(epoch, Collections.singletonList(saved));
        SyncMerge.Result restored = SyncMerge.restore(context, scope, Collections.singletonList(backup));
        assertEquals(1, restored.applied);
        assertEquals(epoch, local.setting("epoch", ""));
        assertEquals(epoch, local.pending(1).get(0).epoch);
        assertEquals("Saved before reinstall", local.dao.track("youtube:abcdefghijk").title);
        local.setSetting("epoch", "epoch-1800000000000-aaaa1234");
        assertEquals(0, SyncMerge.restore(context, scope, Collections.singletonList(backup)).applied);
        assertEquals("epoch-1800000000000-aaaa1234", local.setting("epoch", ""));
    }

    @Test public void freshAccountDatabaseRecoversHistorySavedAudioAndVideoPosition() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String sender=AccountStore.scopeForSubject("sender-"+UUID.randomUUID());
        String receiverSubject="receiver-"+UUID.randomUUID();
        String receiver=AccountStore.scopeForSubject(receiverSubject);
        File video=File.createTempFile("recovery-video",".mp4",context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS));
        try {
            try(InputStream input=InstrumentationRegistry.getInstrumentation().getContext().getAssets()
                    .open("synthetic-video.mp4");
                FileOutputStream output=new FileOutputStream(video)){
                byte[] buffer=new byte[32768];
                for(int count;(count=input.read(buffer))!=-1;)output.write(buffer,0,count);
            }
            Uri uri=SlasherFileProvider.uriFor(context,video);
            String hash=ResumeCheckpoint.hash(video,0,video.length());
            String song="youtube:abcdefghijk";
            OperationStore outgoing=new OperationStore(context,sender);
            outgoing.commit("track",song,"upsert",Jsons.of("trackKey",song,"title","Synthetic song"));
            outgoing.commit("favorite",song,"upsert",Jsons.of("favorite",true));
            new ListeningStore(context,sender).append("fixture",song,System.currentTimeMillis(),60000,true);
            RecoveryMedia sending=new RecoveryMedia(context,sender);
            sending.rememberAudio(song,23000);
            sending.remember(Jsons.of("sha256",hash,"trackKey",song,"sourcePage","https://youtu.be/abcdefghijk",
                    "mime","video/mp4","title","Synthetic video","size",video.length()),17000);
            assertEquals(0,new OperationStore(context,receiver).dao.trackCount());
            java.lang.reflect.Constructor<GoogleTokenVerifier.Identity> identity=
                    GoogleTokenVerifier.Identity.class.getDeclaredConstructor(JSONObject.class);
            identity.setAccessible(true);
            assertTrue(AccountStore.acceptVerified(context,identity.newInstance(Jsons.of("sub",receiverSubject,"name","Test"))));

            SyncSegment segment = new SyncSegment("initial",outgoing.writerId(),"fixture",0,1,
                    outgoing.pending(100),null);
            SyncSegment fromDrive = SyncCodec.decode(SyncCodec.encode(segment));
            SyncMerge.Result result = SyncMerge.apply(context,receiver,Collections.singletonList(fromDrive));
            assertEquals(5,result.applied);
            assertEquals("Synthetic song",new LibraryStore(context,receiver).track(song).optString("title"));
            assertEquals(60000,new ListeningStore(context,receiver).months().getJSONObject(0).getLong("listenedMs"));
            RecoveryMedia receiving=new RecoveryMedia(context,receiver);
            assertEquals(23000,receiving.audio().optInt("positionMs"));
            JSONArray missing=receiving.missingFiles(new JSONArray());
            assertEquals("https://www.youtube.com/watch?v=abcdefghijk",missing.getJSONObject(0).optString("sourcePage"));
            assertFalse(missing.getJSONObject(0).has("uri"));

            JSONArray visible=new JSONArray().put(Jsons.of("size",video.length(),"uri",uri.toString()));
            assertTrue(receiving.relink(visible));
            assertEquals(0,receiving.missingFiles(visible).length());
            assertEquals(17000,receiving.videoPosition(uri));
        } finally {
            AccountStore.signOut(context);
            video.delete();
        }
    }
}
