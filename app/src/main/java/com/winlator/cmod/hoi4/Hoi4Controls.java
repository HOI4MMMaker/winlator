package com.winlator.cmod.hoi4;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.winlator.cmod.R;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.xserver.XKeycode;
import com.winlator.cmod.xserver.XServer;

/**
 * Our three HOI4 control modes.
 *
 * <ul>
 *   <li><b>Joystick</b> — a floating stick in the bottom-right corner sends
 *       arrow keys through the X server.</li>
 *   <li><b>Two fingers</b> — the first finger must land outside the left 25%
 *       of the screen; the second finger pans the map.</li>
 *   <li><b>Edge hold</b> — the first finger holds the left 25%; the second
 *       finger pans the map.</li>
 * </ul>
 *
 * <p>The overlay is attached to {@code FLXServerDisplay} by
 * {@link XServerDisplayActivity}.  It never replaces the engine's
 * {@code InputControlsView}; the two layers work together.</p>
 */
public final class Hoi4Controls {
    public static final int JOYSTICK = 0;
    public static final int TWO_FINGERS = 1;
    public static final int EDGE_HOLD = 2;

    public static final String[] NAMES = {"Joystick", "Two fingers", "Edge hold"};

    private static final float EDGE_ZONE = 0.25f;
    private static final long CHOOSER_DELAY_MS = 10000;

    private static volatile XServerDisplayActivity activity;
    private static FrameLayout root;
    private static volatile JoystickView joystick;
    private static FrameLayout chooser;
    private static Handler handler;
    private static volatile Hoi4Prefs prefs;
    private static Runnable chooserRunnable;

    private static volatile boolean gameShown;
    private static boolean blocking;
    private static int gesture;
    private static float firstX;
    private static float sx0, sy0, sx1, sy1;

    private Hoi4Controls() {
    }

    public static void attach(XServerDisplayActivity host, FrameLayout rootView) {
        detach();
        activity = host;
        root = rootView;
        prefs = new Hoi4Prefs(host);
        handler = new Handler(Looper.getMainLooper());

        joystick = new JoystickView(host);
        joystick.setVisibility(View.GONE);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(124), dp(124), Gravity.BOTTOM | Gravity.END);
        params.bottomMargin = dp(14);
        rootView.addView(joystick, params);
        rootView.addOnLayoutChangeListener((v, left, top, right, bottom,
                                            oldLeft, oldTop, oldRight, oldBottom) -> {
            if (joystick == null) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) joystick.getLayoutParams();
            int margin = (int) ((right - left) * 0.19f);
            if (lp.rightMargin != margin) {
                lp.rightMargin = margin;
                joystick.setLayoutParams(lp);
            }
        });

        apply();
    }

    public static void detach() {
        if (joystick != null) {
            joystick.releaseAll();
            if (joystick.getParent() instanceof ViewGroup) {
                ((ViewGroup) joystick.getParent()).removeView(joystick);
            }
        }
        if (chooser != null && chooser.getParent() instanceof ViewGroup) {
            ((ViewGroup) chooser.getParent()).removeView(chooser);
        }
        if (handler != null) handler.removeCallbacksAndMessages(null);
        activity = null;
        root = null;
        joystick = null;
        chooser = null;
        handler = null;
        prefs = null;
        chooserRunnable = null;
        gameShown = false;
        blocking = false;
        gesture = 0;
    }

    public static void onPause() {
        if (joystick != null) joystick.releaseAll();
    }

    /** Called when the first game window becomes visible. */
    public static void onGameAppeared() {
        if (activity == null) return;
        gameShown = true;
        apply();
        if (prefs.getControlMode() < 0 && chooserRunnable == null) {
            chooserRunnable = () -> {
                chooserRunnable = null;
                if (prefs != null && prefs.getControlMode() < 0) showChooser();
            };
            handler.postDelayed(chooserRunnable, CHOOSER_DELAY_MS);
        }
    }

    /**
     * Filters multi-touch gestures before they reach the engine's touchpad.
     *
     * @return true if the event was consumed and must not be dispatched further
     */
    public static boolean filterTouch(MotionEvent event) {
        if (activity == null || prefs == null || chooser != null) return false;
        int mode = prefs.getControlMode();
        if (mode < 0) return false;

        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            blocking = false;
            firstX = event.getX();
            gesture = onJoystick(event.getRawX(), event.getRawY()) ? 1 : 0;
            return false;
        }

        if (blocking) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                blocking = false;
            }
            return true;
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN
                && gesture == 0 && event.getPointerCount() == 2) {
            int index = event.getActionIndex();
            float rawX = event.getX(index) + (event.getRawX() - event.getX());
            float rawY = event.getY(index) + (event.getRawY() - event.getY());
            if (onJoystick(rawX, rawY)) {
                gesture = 1;
                return false;
            }

            float width = root != null && root.getWidth() > 0
                    ? root.getWidth()
                    : activity.getResources().getDisplayMetrics().widthPixels;
            boolean edge = firstX < width * EDGE_ZONE;

            if ((mode == EDGE_HOLD && edge) || (mode == TWO_FINGERS && !edge)) {
                gesture = 1;
                return false;
            }

            gesture = 2;
            sx0 = event.getX(0);
            sy0 = event.getY(0);
            sx1 = event.getX(1);
            sy1 = event.getY(1);
            return false;
        }

        if (action == MotionEvent.ACTION_MOVE && gesture == 2 && event.getPointerCount() >= 2) {
            float startDistance = (float) Math.hypot(sx1 - sx0, sy1 - sy0);
            float nowDistance = (float) Math.hypot(
                    event.getX(1) - event.getX(0), event.getY(1) - event.getY(0));
            float dx = ((event.getX(0) + event.getX(1)) - sx0 - sx1) / 2f;
            float dy = ((event.getY(0) + event.getY(1)) - sy0 - sy1) / 2f;
            float slop = activity.getResources().getDisplayMetrics().density * 16f;

            if (Math.abs(nowDistance - startDistance) > Math.max(slop, startDistance * 0.12f)) {
                // A real pinch: let the engine's touchpad handle zoom.
                gesture = 1;
                return false;
            }

            if (Math.hypot(dx, dy) > 1.5f * slop) {
                boolean bothMoved =
                        Math.hypot(event.getX(0) - sx0, event.getY(0) - sy0) > slop
                                && Math.hypot(event.getX(1) - sx1, event.getY(1) - sy1) > slop;
                if (mode == TWO_FINGERS && bothMoved) {
                    // The two-finger mode wants the native pan/zoom.
                    gesture = 1;
                    return false;
                }
                return block(event);
            }
        }

        return false;
    }

    /** @return true if the chooser consumed the back press */
    public static boolean onBackPressed() {
        if (chooser == null) return false;
        if (prefs != null && prefs.getControlMode() >= 0) {
            dismissChooser();
        }
        return true;
    }

    private static boolean block(MotionEvent event) {
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        activity.getWindow().superDispatchTouchEvent(cancel);
        cancel.recycle();
        blocking = true;
        return true;
    }

    private static boolean onJoystick(float rawX, float rawY) {
        if (joystick == null || joystick.getVisibility() != View.VISIBLE) return false;
        int[] location = new int[2];
        joystick.getLocationOnScreen(location);
        return rawX >= location[0] && rawX <= location[0] + joystick.getWidth()
                && rawY >= location[1] && rawY <= location[1] + joystick.getHeight();
    }

    private static void apply() {
        if (activity == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyOnUiThread();
        } else {
            // onGameAppeared() arrives on the X server thread; every View
            // operation (visibility, layout, alpha) must happen on the UI thread.
            activity.runOnUiThread(Hoi4Controls::applyOnUiThread);
        }
    }

    private static void applyOnUiThread() {
        if (joystick == null || prefs == null) return;
        boolean show = gameShown && prefs.getControlMode() == JOYSTICK && chooser == null;
        if (!show) joystick.releaseAll();
        joystick.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) joystick.bringToFront();
    }

    public static void showChooser() {
        if (activity == null || chooser != null) return;

        FrameLayout overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(0xCC000000);
        overlay.setClickable(true);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView title = new TextView(activity);
        title.setText(R.string.hoi4_chooser_title);
        title.setTextSize(18);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        column.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText(R.string.hoi4_chooser_subtitle);
        subtitle.setTextSize(12);
        subtitle.setTextColor(0xFF9AA5B5);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.bottomMargin = dp(12);
        column.addView(subtitle, subtitleParams);

        LinearLayout cards = new LinearLayout(activity);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setGravity(Gravity.CENTER);

        for (int i = 0; i < 3; i++) {
            final int mode = i;
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setPadding(dp(8), dp(8), dp(8), dp(8));
            card.setBackgroundResource(R.drawable.bg_hoi4_card);
            card.setClickable(true);
            card.setFocusable(true);

            PreviewView preview = new PreviewView(activity, i);
            card.addView(preview, new LinearLayout.LayoutParams(dp(92), dp(92)));

            TextView name = new TextView(activity);
            name.setText(modeName(activity, i));
            name.setTextSize(13);
            name.setTextColor(0xFFECEFF4);
            name.setGravity(Gravity.CENTER);
            card.addView(name);

            TextView description = new TextView(activity);
            description.setText(modeDescription(activity, i));
            description.setTextSize(9);
            description.setTextColor(0xFF9AA5B5);
            description.setGravity(Gravity.CENTER);
            description.setMaxLines(3);
            card.addView(description);

            card.setOnClickListener(v -> choose(mode));

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cardParams.setMargins(dp(4), 0, dp(4), 0);
            cards.addView(card, cardParams);
        }
        column.addView(cards, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        overlay.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        ViewGroup host = activity.findViewById(android.R.id.content);
        if (host == null) host = root;
        if (host == null) return;
        chooser = overlay;
        host.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.bringToFront();
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(200).start();
        apply();
    }

    private static void choose(int mode) {
        if (prefs == null) return;
        prefs.setControlMode(mode);
        dismissChooser();
    }

    private static void dismissChooser() {
        if (chooser == null) return;
        ViewGroup parent = (ViewGroup) chooser.getParent();
        if (parent != null) parent.removeView(chooser);
        chooser = null;
        apply();
    }

    private static String modeName(Context context, int mode) {
        switch (mode) {
            case JOYSTICK: return context.getString(R.string.hoi4_mode_joystick);
            case TWO_FINGERS: return context.getString(R.string.hoi4_mode_two);
            case EDGE_HOLD: return context.getString(R.string.hoi4_mode_edge);
            default: return "";
        }
    }

    private static String modeDescription(Context context, int mode) {
        switch (mode) {
            case JOYSTICK: return context.getString(R.string.hoi4_mode_joystick_desc);
            case TWO_FINGERS: return context.getString(R.string.hoi4_mode_two_desc);
            case EDGE_HOLD: return context.getString(R.string.hoi4_mode_edge_desc);
            default: return "";
        }
    }

    private static int dp(float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                activity.getResources().getDisplayMetrics());
    }

    /** Floating stick; sends arrow key press/release events. */
    private static final class JoystickView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean touching;
        private float kx;
        private float ky;
        private boolean up, down, left, right;

        JoystickView(Context context) {
            super(context);
            setAlpha(0.6f);
            setClickable(true);
        }

        private float dpLocal(float value) {
            return value * getResources().getDisplayMetrics().density;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float centerX = getWidth() / 2f;
            float centerY = getHeight() / 2f;
            float radius = (getWidth() / 2f) - dpLocal(4);
            float range = radius * 0.7f;

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touching = true;
                    performHapticFeedback(1, 1);
                    update(event.getX(), event.getY(), centerX, centerY, range);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    update(event.getX(), event.getY(), centerX, centerY, range);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    releaseAll();
                    return true;
                default:
                    return true;
            }
        }

        private void update(float x, float y, float centerX, float centerY, float range) {
            float nx = (x - centerX) / range;
            float ny = (y - centerY) / range;
            float length = (float) Math.hypot(nx, ny);
            if (length > 1f) {
                nx /= length;
                ny /= length;
            }
            kx = nx;
            ky = ny;
            setKeys(ny < -0.38f, ny > 0.38f, nx < -0.38f, nx > 0.38f);
            setAlpha(0.85f);
            invalidate();
        }

        void releaseAll() {
            touching = false;
            kx = 0f;
            ky = 0f;
            setKeys(false, false, false, false);
            setAlpha(0.6f);
            invalidate();
        }

        private void setKeys(boolean newUp, boolean newDown, boolean newLeft, boolean newRight) {
            up = key(XKeycode.KEY_UP, up, newUp);
            down = key(XKeycode.KEY_DOWN, down, newDown);
            left = key(XKeycode.KEY_LEFT, left, newLeft);
            right = key(XKeycode.KEY_RIGHT, right, newRight);
        }

        private boolean key(XKeycode keycode, boolean oldValue, boolean newValue) {
            if (oldValue == newValue) return newValue;
            XServer xServer = activity == null ? null : activity.getXServer();
            if (xServer != null) {
                if (newValue) xServer.injectKeyPress(keycode);
                else xServer.injectKeyRelease(keycode);
            }
            return newValue;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float centerX = getWidth() / 2f;
            float centerY = getHeight() / 2f;
            float radius = (getWidth() / 2f) - dpLocal(4);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x66111722);
            canvas.drawCircle(centerX, centerY, radius, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(radius * 0.04f);
            paint.setColor(0xFF9AA5B5);
            canvas.drawCircle(centerX, centerY, radius, paint);

            paint.setStrokeWidth(radius * 0.025f);
            paint.setColor(0xFF2E3A4E);
            canvas.drawCircle(centerX, centerY, radius * 0.5f, paint);

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(touching ? 0xFFECEFF4 : 0xFF9AA5B5);
            canvas.drawCircle(centerX + kx * radius * 0.6f, centerY + ky * radius * 0.6f,
                    radius * 0.38f, paint);
        }

        @Override
        protected void onDetachedFromWindow() {
            releaseAll();
            super.onDetachedFromWindow();
        }
    }

    /** Small animated-looking preview for the chooser cards. */
    private static final class PreviewView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind;

        PreviewView(Context context, int kind) {
            super(context);
            this.kind = kind;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float size = Math.min(w, h);
            float cx = w / 2f;
            float cy = h / 2f;
            int accent = ContextCompat.getColor(getContext(), R.color.hoi4_accent);
            int text = ContextCompat.getColor(getContext(), R.color.hoi4_text);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(size * 0.02f);
            paint.setColor(accent);
            paint.setPathEffect(null);

            if (kind == JOYSTICK) {
                float radius = size * 0.34f;
                canvas.drawCircle(cx, cy, radius, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x33ECEFF4);
                canvas.drawCircle(cx, cy, radius * 0.55f, paint);
                paint.setColor(accent);
                canvas.drawCircle(cx + radius * 0.35f, cy - radius * 0.2f, radius * 0.26f, paint);
            } else if (kind == TWO_FINGERS) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x44ECEFF4);
                canvas.drawCircle(cx - size * 0.18f, cy + size * 0.12f, size * 0.09f, paint);
                canvas.drawCircle(cx + size * 0.18f, cy - size * 0.12f, size * 0.09f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(accent);
                paint.setPathEffect(new DashPathEffect(new float[]{size * 0.05f, size * 0.04f}, 0));
                canvas.drawLine(cx - size * 0.35f, cy + size * 0.35f,
                        cx + size * 0.35f, cy - size * 0.35f, paint);
                paint.setPathEffect(null);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x335B9BD5);
                canvas.drawRect(0, 0, w * 0.25f, h, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(accent);
                paint.setPathEffect(new DashPathEffect(new float[]{size * 0.05f, size * 0.04f}, 0));
                canvas.drawLine(w * 0.25f, 0, w * 0.25f, h, paint);
                paint.setPathEffect(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(text);
                canvas.drawCircle(w * 0.12f, h * 0.55f, size * 0.08f, paint);
                paint.setColor(0xAAECEFF4);
                canvas.drawCircle(w * 0.62f, h * 0.42f, size * 0.08f, paint);
            }
        }
    }
}
