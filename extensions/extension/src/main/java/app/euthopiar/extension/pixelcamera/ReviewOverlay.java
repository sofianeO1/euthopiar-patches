package app.euthopiar.extension.pixelcamera;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.InputStream;

/**
 * Visualizzatore "stile Google Foto" dentro la fotocamera, per le foto ancora in elaborazione:
 * la foto si apre crescendo dalla miniatura, sopra scorre un luccichio con la scritta "Elaborazione…",
 * e quando HDR+ e l'AI hanno finito la versione finale compare con una dissolvenza.
 */
final class ReviewOverlay {
    private static final String TAG = "EuthopiarReview";

    private final Activity activity;
    private final FrameLayout root;
    private final ImageView preview;
    private final ImageView finalImage;
    private final Shimmer shimmer;
    private final TextView label;
    private final TextView openButton;
    private Uri uri;
    private boolean closed;
    private Object backCallback;

    private ReviewOverlay(Activity activity) {
        this.activity = activity;
        Context c = activity;
        root = new FrameLayout(c);
        root.setBackgroundColor(Color.BLACK);
        root.setClickable(true); // non lascia passare i tocchi alla fotocamera

        preview = new ImageView(c);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        finalImage = new ImageView(c);
        finalImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        finalImage.setAlpha(0f);
        root.addView(finalImage, new FrameLayout.LayoutParams(-1, -1));

        shimmer = new Shimmer(c);
        root.addView(shimmer, new FrameLayout.LayoutParams(-1, -1));

        label = pill(c, "Elaborazione…");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(48);
        root.addView(label, lp);

        openButton = pill(c, "Apri in Google Foto");
        openButton.setAlpha(0f);
        openButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bp.bottomMargin = dp(48);
        root.addView(openButton, bp);
        openButton.setOnClickListener(v -> {
            Uri u = uri;
            close();
            if (u != null) ProcessingWait.openInViewer(activity, u, null);
        });

        root.setOnClickListener(v -> {
            if (uri != null) close();
        });
    }

    /** Mostra il visualizzatore con l'anteprima (anche sfocata) mentre la foto è in elaborazione. */
    static ReviewOverlay show(Activity activity, Bitmap placeholder, View from) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        ReviewOverlay o = new ReviewOverlay(activity);
        if (placeholder != null) o.preview.setImageBitmap(placeholder);
        decor.addView(o.root, new FrameLayout.LayoutParams(-1, -1));
        o.registerBack();
        o.animateIn(from);
        o.shimmer.start();
        return o;
    }

    private void animateIn(View from) {
        if (from == null || !from.isAttachedToWindow() || from.getWidth() == 0) {
            root.setAlpha(0f);
            root.animate().alpha(1f).setDuration(200).start();
            return;
        }
        root.post(() -> {
            int[] a = new int[2];
            int[] b = new int[2];
            from.getLocationInWindow(a);
            root.getLocationInWindow(b);
            float sx = from.getWidth() / (float) Math.max(1, root.getWidth());
            float sy = from.getHeight() / (float) Math.max(1, root.getHeight());
            float s = Math.max(sx, sy);
            float cx = a[0] - b[0] + from.getWidth() / 2f - root.getWidth() / 2f;
            float cy = a[1] - b[1] + from.getHeight() / 2f - root.getHeight() / 2f;
            root.setScaleX(s);
            root.setScaleY(s);
            root.setTranslationX(cx);
            root.setTranslationY(cy);
            root.setAlpha(0.6f);
            root.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).alpha(1f)
                    .setDuration(320).setInterpolator(new DecelerateInterpolator(2f)).start();
        });
    }

    /** La foto finale è pronta: la carica e la fa comparire con una dissolvenza. */
    void reveal(Uri ready) {
        if (closed) return;
        uri = ready;
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                bmp = decodeForScreen(ready);
            } catch (Throwable t) {
                Log.e(TAG, "anteprima della foto non caricata: " + t);
            }
            Bitmap result = bmp;
            root.post(() -> {
                if (closed) return;
                if (result != null) finalImage.setImageBitmap(result);
                finalImage.animate().alpha(1f).setDuration(450).start();
                shimmer.stop();
                label.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                    label.setVisibility(View.GONE);
                    openButton.setVisibility(View.VISIBLE);
                    openButton.animate().alpha(1f).setDuration(200).start();
                }).start();
            });
        }, "EuthopiarReviewDecode").start();
    }

    /** Tempo scaduto: smette di luccicare e lascia chiudere. */
    void timeout() {
        if (closed) return;
        shimmer.stop();
        label.setText("Elaborazione non completata");
        root.setOnClickListener(v -> close());
    }

    boolean isClosed() {
        return closed;
    }

    void close() {
        if (closed) return;
        closed = true;
        unregisterBack();
        shimmer.stop();
        root.animate().alpha(0f).setDuration(180).withEndAction(() -> {
            ViewGroup p = (ViewGroup) root.getParent();
            if (p != null) p.removeView(root);
        }).start();
        ProcessingWait.overlayClosed(this);
    }

    private void registerBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            OnBackInvokedCallback cb = this::close;
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb);
            backCallback = cb;
        } catch (Throwable t) {
            Log.e(TAG, "gesto indietro non registrato: " + t);
        }
    }

    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < 33 || backCallback == null) return;
        try {
            activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        } catch (Throwable ignored) {
        }
        backCallback = null;
    }

    private Bitmap decodeForScreen(Uri u) throws Exception {
        int maxSide = Math.max(root.getWidth(), root.getHeight());
        if (maxSide <= 0) maxSide = 2400;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = activity.getContentResolver().openInputStream(u)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap bmp;
        try (InputStream in = activity.getContentResolver().openInputStream(u)) {
            bmp = BitmapFactory.decodeStream(in, null, o);
        }
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream in = activity.getContentResolver().openInputStream(u)) {
            orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Throwable ignored) {
        }
        int deg = orientation == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                : orientation == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                : orientation == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        if (bmp != null && deg != 0) {
            Matrix m = new Matrix();
            m.postRotate(deg);
            Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (r != bmp) bmp.recycle();
            bmp = r;
        }
        return bmp;
    }

    private TextView pill(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setCornerRadius(dp(20));
        t.setBackground(bg);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    /** Banda di luce diagonale che scorre sulla foto, come l'elaborazione di Google Foto. */
    private static final class Shimmer extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private LinearGradient gradient;
        private ValueAnimator animator;
        private float phase;

        Shimmer(Context c) {
            super(c);
        }

        void start() {
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(1600);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                phase = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        void stop() {
            if (animator != null) animator.cancel();
            animate().alpha(0f).setDuration(300).setListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    setVisibility(GONE);
                }
            }).start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float band = Math.max(w, h) * 0.35f;
            if (gradient == null) {
                gradient = new LinearGradient(0, 0, band, band,
                        new int[]{0x00FFFFFF, 0x40FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            }
            float travel = w + h + band * 2;
            float offset = -band * 2 + travel * phase;
            matrix.setTranslate(offset, 0f);
            gradient.setLocalMatrix(matrix);
            paint.setShader(gradient);
            canvas.drawRect(new Rect(0, 0, w, h), paint);
        }
    }
}
