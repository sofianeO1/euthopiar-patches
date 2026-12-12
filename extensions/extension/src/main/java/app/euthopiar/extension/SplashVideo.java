package app.euthopiar.extension;

import android.app.Activity;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.VideoView;

/**
 * Plays the custom intro video on top of the app at a cold start.
 * The original launch animation keeps running underneath, hidden by the video.
 */
@SuppressWarnings("unused")
public final class SplashVideo {

    private static final String VIDEO_RESOURCE = "euth_splash_video";
    private static final long SAFETY_TIMEOUT_MS = 6000L;
    private static final long FADE_MS = 250L;

    private static boolean shownInProcess;

    private SplashVideo() {
    }

    /**
     * Called at the end of MainActivity.onCreate.
     */
    public static void show(Activity activity, Bundle savedInstanceState) {
        try {
            if (shownInProcess || savedInstanceState != null) return;
            shownInProcess = true;

            int id = activity.getResources().getIdentifier(VIDEO_RESOURCE, "raw", activity.getPackageName());
            if (id == 0) return;

            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();

            final FrameLayout overlay = new FrameLayout(activity);
            overlay.setBackgroundColor(Color.BLACK);
            overlay.setClickable(true); // Blocks touches while the intro plays.

            VideoView video = new VideoView(activity);
            video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE);
            FrameLayout.LayoutParams videoParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            );
            overlay.addView(video, videoParams);

            decor.addView(overlay, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            final Handler handler = new Handler(Looper.getMainLooper());
            final boolean[] dismissed = {false};
            final Runnable dismiss = () -> {
                if (dismissed[0]) return;
                dismissed[0] = true;
                overlay.animate()
                        .alpha(0f)
                        .setDuration(FADE_MS)
                        .withEndAction(() -> {
                            ViewGroup parent = (ViewGroup) overlay.getParent();
                            if (parent != null) parent.removeView(overlay);
                        })
                        .start();
            };

            video.setOnPreparedListener(mp -> mp.setVolume(0f, 0f));
            video.setOnCompletionListener(mp -> dismiss.run());
            video.setOnErrorListener((mp, what, extra) -> {
                dismiss.run();
                return true;
            });

            video.setVideoURI(Uri.parse("android.resource://" + activity.getPackageName() + "/" + id));
            video.start();

            // Never keep the app covered if the video stalls.
            handler.postDelayed(dismiss, SAFETY_TIMEOUT_MS);
        } catch (Throwable ignored) {
            // Never break the app start because of the intro.
        }
    }
}
