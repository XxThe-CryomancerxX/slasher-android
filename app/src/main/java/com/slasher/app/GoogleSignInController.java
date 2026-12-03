// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.Activity;
import android.content.MutableContextWrapper;
import android.os.CancellationSignal;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Google picker + nonce/signature validation, independent from the privileged WebView. */
final class GoogleSignInController {
    interface Listener{void changed(String error);}
    private final Activity activity;
    private final Listener listener;
    private final CredentialManager manager;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CancellationSignal pending;
    private int generation;
    private boolean closed,busy;
    GoogleSignInController(Activity activity,Listener listener){this.activity=activity;this.listener=listener;manager=CredentialManager.create(activity);}
    void signIn(){
        if(closed||busy)return;if(!AccountStore.configured()){listener.changed("O login Google ainda não está disponível nesta versão.");return;}
        busy=true;final int token=++generation;byte[] random=new byte[32];new SecureRandom().nextBytes(random);final String nonce=Base64.getUrlEncoder().withoutPadding().encodeToString(random);pending=new CancellationSignal();
        GetSignInWithGoogleOption option=new GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).setNonce(nonce).build();GetCredentialRequest request=new GetCredentialRequest.Builder().addCredentialOption(option).build();
        try{manager.getCredentialAsync(new MutableContextWrapper(activity),request,pending,activity::runOnUiThread,new CredentialManagerCallback<GetCredentialResponse,GetCredentialException>(){
            @Override public void onResult(GetCredentialResponse result){
                if(!current(token))return;
                try{Credential credential=result.getCredential();if(!(credential instanceof CustomCredential)||!GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType()))throw new SecurityException();
                    String idToken=GoogleIdTokenCredential.createFrom(((CustomCredential)credential).getData()).getIdToken();
                    worker.execute(()->{try{GoogleTokenVerifier.Identity identity=GoogleTokenVerifier.verify(idToken,BuildConfig.GOOGLE_WEB_CLIENT_ID,nonce);activity.runOnUiThread(()->{if(!current(token))return;if(switchAccount(identity))finish(token,"");else finish(token,"Não foi possível salvar sua conta neste aparelho.");});}catch(Exception invalid){activity.runOnUiThread(()->finish(token,"Não foi possível confirmar sua conta Google. Verifique a conexão e tente novamente."));}});
                }catch(Exception invalid){finish(token,"Não foi possível confirmar sua conta Google. Tente novamente.");}
            }
            @Override public void onError(GetCredentialException error){finish(token,error instanceof GetCredentialCancellationException?"":"Não foi possível entrar com o Google. Confira sua conexão e os Serviços do Google Play.");}
        });}catch(RuntimeException unavailable){finish(token,"Não foi possível abrir o login Google neste aparelho.");}
    }
    void signOut(){
        if(closed)return;generation++;if(pending!=null)pending.cancel();busy=false;
        if(!switchAccount(null)){listener.changed("Não foi possível sair da conta. Tente novamente.");return;}
        listener.changed("");
        try{manager.clearCredentialStateAsync(new ClearCredentialStateRequest(),null,activity::runOnUiThread,new CredentialManagerCallback<Void,ClearCredentialException>(){@Override public void onResult(Void ignored){}@Override public void onError(ClearCredentialException ignored){}});}catch(RuntimeException ignored){}
    }
    private boolean switchAccount(GoogleTokenVerifier.Identity identity){
        synchronized(CapsuleJobService.class){
            PlaybackService.stopExisting(activity);
                boolean saved=identity==null?AccountStore.signOut(activity):AccountStore.acceptVerified(activity,identity);
            if(saved){
                CapsuleJobService.clearNotice(activity);
                DriveSessionHolder.clearSession();
            }
            return saved;
        }
    }
    private boolean current(int token){return !closed&&!activity.isFinishing()&&!activity.isDestroyed()&&generation==token;}
    private void finish(int token,String error){if(!current(token))return;busy=false;pending=null;listener.changed(error);}
    void close(){closed=true;generation++;if(pending!=null)pending.cancel();worker.shutdownNow();}
}
