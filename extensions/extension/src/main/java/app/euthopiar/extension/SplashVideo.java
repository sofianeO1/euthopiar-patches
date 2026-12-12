package app.euthopiar.extension;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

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

            final TextureView video = new TextureView(activity);
            video.setOpaque(false);
            overlay.addView(video, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
            ));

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

            final MediaPlayer[] player = {null};
            final Runnable release = () -> {
                MediaPlayer mp = player[0];
                player[0] = null;
                if (mp != null) {
                    try { mp.release(); } catch (Throwable ignored) { }
                }
            };
            final Runnable finish = () -> {
                dismiss.run();
                handler.postDelayed(release, FADE_MS + 50);
            };

            final Uri uri = Uri.parse("android.resource://" + activity.getPackageName() + "/" + id);

            video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                    try {
                        MediaPlayer mp = new MediaPlayer();
                        player[0] = mp;
                        mp.setDataSource(activity, uri);
                        mp.setSurface(new Surface(texture));
                        mp.setVolume(0f, 0f);
                        mp.setOnPreparedListener(prepared -> {
                            fitCenter(video, prepared.getVideoWidth(), prepared.getVideoHeight());
                            prepared.start();
                        });
                        mp.setOnCompletionListener(done -> finish.run());
                        mp.setOnErrorListener((failed, what, extra) -> {
                            finish.run();
                            return true;
                        });
                        mp.prepareAsync();
                    } catch (Throwable t) {
                        finish.run();
                    }
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                    release.run();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                }
            });

            // Never keep the app covered if the video stalls.
            handler.postDelayed(finish, SAFETY_TIMEOUT_MS);
        } catch (Throwable ignored) {
            // Never break the app start because of the intro.
        }
    }

    /** Scales the video to fit the screen without stretching it. */
    private static void fitCenter(TextureView view, int videoWidth, int videoHeight) {
        int viewWidth = view.getWidth();
        int viewHeight = view.getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return;

        float scale = Math.min((float) viewWidth / videoWidth, (float) viewHeight / videoHeight);
        float scaleX = videoWidth * scale / viewWidth;
        float scaleY = videoHeight * scale / viewHeight;

        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f);
        view.setTransform(matrix);
    }
}
