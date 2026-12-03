package com.slasher.app;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.json.JSONObject;

/** A foreground preview decoder. The normal queue stays in PlaybackService. */
final class RecapAudio {
    private final Context context;
    private final Handler main;
    private final ExecutorService worker;
    private final Consumer<String> state;
    private PlaybackEngine engine;
    private Future<?> resolving;
    private Runnable restore;
    private boolean muted;
    private int generation;

    RecapAudio(Context context, Handler main, ExecutorService worker, Consumer<String> state) {
        this.context = context;
        this.main = main;
        this.worker = worker;
        this.state = state;
    }

    void start(String scope, JSONObject track) {
        stop();
        int token = generation;
        String local = track.optString("localUri");
        String uri = track.optString("uri");
        if (!local.startsWith("content://") && uri.startsWith("content://")) local = uri;
        if (local.startsWith("content://")) {
            open(scope, token, track, Uri.parse(local), null);
        } else if (OnlineTrack.isOnlineUri(uri)) {
            state.accept("loading");
            resolving = worker.submit(() -> {
                try {
                    OnlineAudioResolver.Result result = OnlineAudioResolver.resolve(uri);
                    main.post(() -> open(scope, token, track, null, result));
                } catch (Exception unavailable) {
                    main.post(() -> { if (token == generation) fail(); });
                }
            });
        } else state.accept("unavailable");
    }

    private void open(String scope, int token, JSONObject track, Uri local, OnlineAudioResolver.Result stream) {
        if (token != generation || !scope.equals(AccountStore.scope(context))) return;
        restore = PlaybackService.pauseForRecap(scope);
        engine = new PlaybackEngine(context, new PlaybackEngine.Listener() {
            @Override public void onPrepared(int duration, int width, int height) { state.accept(muted ? "muted" : "playing"); }
            @Override public void onStateChanged(PlaybackEngine.State value) {}
            @Override public void onCompletion() {}
            @Override public void onError(String message) { main.post(() -> { if (token == generation) fail(); }); }
            @Override public void onPlaybackIntentCanceled() {
                main.post(() -> {
                    if (token != generation) return;
                    restore = null;
                    fail();
                });
            }
        }, true);
        engine.setLogicalTrack(track);
        engine.setLooping(true);
        if (local != null) engine.setSource(local, 0, !muted);
        else {
            engine.beginResolving(0, !muted);
            engine.setResolvedAudioSource(stream.url, stream.headers);
        }
    }

    void mute(boolean value) {
        muted = value;
        if (engine != null) {
            if (muted) engine.pause();
            else engine.play();
            state.accept(muted ? "muted" : "playing");
        }
    }

    private void fail() {
        stop();
        state.accept("unavailable");
    }

    void stop() {
        generation++;
        muted = false;
        if (resolving != null) { resolving.cancel(true); resolving = null; }
        if (engine != null) { engine.release(); engine = null; }
        if (restore != null) {
            Runnable resume = restore;
            restore = null;
            resume.run();
        }
    }
}
