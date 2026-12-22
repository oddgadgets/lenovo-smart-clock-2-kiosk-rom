package org.kioskclock.nav;

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Media controls for whatever plays (Bluetooth from a phone, Kiosk Satellite, SmartTube, ...):
 *  - mini player: a small bar at the bottom while something plays; tap = full player, swipe
 *    sideways = hide it until that music stops (kioskclock_media_controls = auto, the default);
 *  - full player: slides in from the right with art, title, artist, source, progress,
 *    previous / play-pause / next and volume; swipe right, tap outside or ✕ closes it;
 *  - the nav bar's third slot shows ♫ while there is something to control (auto and manual).
 * kioskclock_media_controls: auto | manual (only via ♫) | off.
 * Gets out of the way while an alarm or timer rings or the voice assistant is active (Kiosk
 * Satellite's own broadcasts: the mini player would cover the alarm's Snooze / Stop buttons), and
 * an opened full player falls back to the clock after a while without touches (like Nest Hub).
 */
final class MediaUi extends android.content.BroadcastReceiver implements MediaWatcher.Listener {
    static final String SETTING = "kioskclock_media_controls";
    private static final long PAUSED_KEEP_MS = 30_000, FULL_IDLE_MS = 30_000;
    private static final int FULL_W = 440, MINI_W = 560;
    private static final String KS = "me.jxl.kiosk_satellite.event.";
    private static final String[] BUSY = {"ALARM_RINGING", "ALARM_SUNRISE", "VS_TIMER_FINISHED", "VS_STARTED", "INTERCOM_RINGING", "INTERCOM_IN_CALL"};
    private static final String[] FREE = {"ALARM_SNOOZED", "ALARM_STOPPED", "ALARM_SILENCED", "VS_TIMER_DISMISSED",
            "VS_TIMER_CANCELLED", "VS_ENDED", "INTERCOM_ENDED", "INTERCOM_MISSED"};
    private boolean busy;
    private final Runnable idleClose = this::closeFull;
    private final Runnable busyTimeout = () -> { busy = false; refreshMini(); };

    private final NavService svc;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MediaWatcher watcher;
    private final Runnable tick = this::tick;
    private final Runnable pausedTimeout = this::refreshMini;

    private Overlay mini;
    private TextView miniTitle, miniArtist;
    private ImageView miniArt, miniPlay;
    private Overlay full;
    private TextView fullTitle, fullArtist, fullSource, fullPos, fullDur, popupToggle;
    private ImageView fullArt, fullNoArt, fullPlay, fullPrev, fullNext;
    private SeekBar seek, volume;
    private boolean seeking, lastPlaying;
    /** App whose music the mini player was swiped away for; cleared once that music stops. */
    private String dismissedPkg;
    private Snackbar hint;
    private long pausedSince;

    MediaUi(NavService svc) {
        this.svc = svc;
        this.wm = svc.getSystemService(WindowManager.class);
        this.watcher = new MediaWatcher(svc, this);
    }

    void start() {
        android.content.IntentFilter f = new android.content.IntentFilter();
        for (String a : BUSY) f.addAction(KS + a);
        for (String a : FREE) f.addAction(KS + a);
        svc.registerReceiver(this, f);
        watcher.start();
    }

    void stop() {
        try { svc.unregisterReceiver(this); } catch (IllegalArgumentException ignored) { }
        watcher.stop();
        if (mini != null) mini.remove();
        if (full != null) full.remove();
        handler.removeCallbacksAndMessages(null);
    }

    /** Test / screenshot data without a real media session (NavService's adb hook). */
    void demo(boolean on) { watcher.demo(on); onMedia(watcher); }

    @Override
    public void onReceive(android.content.Context c, android.content.Intent i) {
        String a = i.getAction() == null ? "" : i.getAction().substring(KS.length());
        busy = java.util.Arrays.asList(BUSY).contains(a);
        handler.removeCallbacks(busyTimeout);
        if (busy) {
            handler.postDelayed(busyTimeout, 15 * 60_000L);   // never stay hidden if an "ended" event is missed
            closeFull();
        }
        refreshMini();
    }

    private String mode() {
        String m = Settings.Global.getString(svc.getContentResolver(), SETTING);
        return m == null ? "auto" : m;
    }

    /** For the nav bar: show the ♫ button? */
    boolean available() { return !"off".equals(mode()) && watcher.has(); }

    /** Re-evaluate the mini player (screen went black/woke, setting changed). */
    void refresh() { refreshMini(); }

    @Override
    public void onMedia(MediaWatcher w) {
        if (w == null) { hideMini(); return; }
        MediaWatcher.Now n = w.now();
        if (n != null && !n.playing && pausedSince == 0) pausedSince = android.os.SystemClock.uptimeMillis();
        if (n != null && n.playing) pausedSince = 0;
        refreshMini();
        if (fullShown()) { if (n == null) closeFull(); else fillFull(n); }
    }

    private boolean fullShown() { return full != null && full.isShown(); }

    // ---- mini player ----------------------------------------------------------------------------

    private void refreshMini() {
        MediaWatcher.Now n = watcher.now();
        boolean paused = n != null && !n.playing;
        boolean pausedLong = paused && pausedSince != 0 && android.os.SystemClock.uptimeMillis() - pausedSince > PAUSED_KEEP_MS;
        if (n == null || pausedLong || (dismissedPkg != null && !dismissedPkg.equals(watcher.pkg()))) dismissedPkg = null;
        boolean want = n != null && "auto".equals(mode()) && !fullShown() && !svc.isBlack() && !svc.modalShown() && !pausedLong && !busy
                && dismissedPkg == null;
        if (!want) { hideMini(); return; }
        if (mini == null) buildMini();
        miniTitle.setText(n.title);
        miniArtist.setText(n.artist == null ? n.source : n.artist + " · " + n.source);
        miniPlay.setImageDrawable(new Icon(n.playing ? Icon.PAUSE : Icon.PLAY, Ui.TEXT, 34));
        miniPlay.setContentDescription(n.playing ? "Pause" : "Play");
        if (n.art != null) { miniArt.setImageBitmap(n.art); miniArt.setVisibility(View.VISIBLE); }
        else miniArt.setVisibility(View.GONE);
        mini.view.setTranslationX(0);
        mini.show();
        handler.removeCallbacks(pausedTimeout);
        if (paused) handler.postDelayed(pausedTimeout, PAUSED_KEEP_MS + 500);
    }

    private void buildMini() {
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(12, 8, 8, 8);
        box.setBackground(Ui.round(0xF0202124, 40));
        miniArt = new ImageView(svc);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArt.setClipToOutline(true);
        miniArt.setBackground(Ui.round(Ui.SURFACE, 12));
        box.addView(miniArt, new LinearLayout.LayoutParams(58, 58));
        LinearLayout texts = new LinearLayout(svc);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(16, 0, 8, 0);
        miniTitle = line(17, Ui.TEXT, true);
        miniArtist = line(13, Ui.TEXT_DIM, false);
        texts.addView(miniTitle);
        texts.addView(miniArtist);
        box.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        miniPlay = Ui.iconButton(svc, Icon.PLAY, Ui.TEXT, 34, v -> watcher.playPause());
        box.addView(miniPlay, new LinearLayout.LayoutParams(68, 64));
        box.setOnTouchListener(new Swipe(this, false));

        WindowManager.LayoutParams p = Ui.overlay(MINI_W, ViewGroup.LayoutParams.WRAP_CONTENT, Ui.NOT_FOCUSABLE,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.y = 22;   // clear of the 12 px swipe-up strip
        mini = new Overlay(wm, box, p).slide(0, 60).timing(220, 160);
    }

    private void hideMini() {
        handler.removeCallbacks(pausedTimeout);
        if (mini != null) mini.hide();
    }

    void dismissMini() {
        dismissedPkg = watcher.pkg();
        handler.removeCallbacks(pausedTimeout);
        if (mini != null) mini.remove();
        // First time only: say how to turn the pop-up off for good.
        if (!"1".equals(Settings.Global.getString(svc.getContentResolver(), "kioskclock_media_hint_shown"))) {
            if (hint == null) hint = new Snackbar(svc);
            hint.show(Icon.MUSIC, "Hidden until the music stops. No more pop-ups: open the player, tap Pop-up");
            try { Settings.Global.putString(svc.getContentResolver(), "kioskclock_media_hint_shown", "1"); }
            catch (SecurityException ignored) { }
        }
    }

    private void setPopup(boolean on) {
        try { Settings.Global.putString(svc.getContentResolver(), SETTING, on ? null : "manual"); }
        catch (SecurityException ignored) { }
    }

    // ---- full player ----------------------------------------------------------------------------

    void openFull() {
        MediaWatcher.Now n = watcher.now();
        if (n == null || busy) return;
        touched();
        hideMini();
        if (full == null) buildFull();
        full.view.setTranslationX(0);
        fillFull(n);
        full.show();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    /** Any touch in the full player keeps it open a bit longer. */
    void touched() {
        handler.removeCallbacks(idleClose);
        handler.postDelayed(idleClose, FULL_IDLE_MS);
    }

    void closeFull() {
        handler.removeCallbacks(idleClose);
        handler.removeCallbacks(tick);
        if (full != null && full.isShown()) {
            full.hide();
            handler.postDelayed(this::refreshMini, 170);
        } else {
            refreshMini();
        }
    }

    private void buildFull() {
        LinearLayout box = new FullRoot(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(24, 10, 24, 12);
        box.setBackground(Ui.round(0xF7202124, 36, 0, 0, 36));

        LinearLayout top = new LinearLayout(svc);
        top.setGravity(Gravity.CENTER_VERTICAL);
        fullSource = line(14, Ui.TEXT_FAINT, false);
        top.addView(fullSource, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        popupToggle = Ui.text(svc, "Pop-up", 13, Ui.TEXT);
        popupToggle.setGravity(Gravity.CENTER);
        popupToggle.setPadding(18, 6, 18, 6);
        popupToggle.setOnClickListener(v -> {
            boolean on = !"auto".equals(mode());
            setPopup(on);
            Sound.toggle(svc, on);
            paintPopupToggle();
            touched();
        });
        Ui.give(popupToggle);
        top.addView(popupToggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 44));
        paintPopupToggle();
        ImageView close = Ui.iconButton(svc, Icon.CLOSE, Ui.TEXT, 28, v -> closeFull());
        close.setContentDescription("Close");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(60, 56);
        clp.setMargins(8, 0, 0, 0);
        top.addView(close, clp);
        box.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout artFrame = new FrameLayout(svc);
        artFrame.setBackground(Ui.round(Ui.SURFACE, 20));
        artFrame.setClipToOutline(true);
        fullArt = new ImageView(svc);
        fullArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artFrame.addView(fullArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fullNoArt = Ui.icon(svc, Icon.MUSIC, Ui.TEXT_FAINT, 64);
        artFrame.addView(fullNoArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Art beside the text: the panel is 480 px tall, so a stacked layout wouldn't fit.
        LinearLayout info = new LinearLayout(svc);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.addView(artFrame, new LinearLayout.LayoutParams(140, 140));
        LinearLayout texts = new LinearLayout(svc);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(20, 0, 0, 0);
        fullTitle = line(20, Ui.TEXT, true);
        fullTitle.setSingleLine(false);
        fullTitle.setMaxLines(2);
        fullArtist = line(15, Ui.TEXT_DIM, false);
        texts.addView(fullTitle);
        texts.addView(fullArtist);
        info.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.setMargins(0, 4, 0, 4);
        box.addView(info, ip);

        seek = new SeekBar(svc);
        seek.setPadding(16, 14, 16, 4);
        tint(seek);
        seek.setOnSeekBarChangeListener(new Seek(this));
        box.addView(seek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout times = new LinearLayout(svc);
        fullPos = line(12, Ui.TEXT_FAINT, false);
        fullDur = line(12, Ui.TEXT_FAINT, false);
        fullDur.setGravity(Gravity.END);
        times.addView(fullPos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(fullDur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.setPadding(16, 0, 16, 0);
        box.addView(times, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout ctl = new LinearLayout(svc);
        ctl.setGravity(Gravity.CENTER);
        fullPrev = Ui.iconButton(svc, Icon.PREV, Ui.TEXT, 36, v -> watcher.previous());
        fullPrev.setContentDescription("Previous");
        fullPlay = Ui.iconButton(svc, Icon.PLAY, Ui.ON_ACCENT, 42, v -> watcher.playPause());
        fullPlay.setBackground(Ui.ripple(Ui.round(Ui.ACCENT, 60), 60));
        fullNext = Ui.iconButton(svc, Icon.NEXT, Ui.TEXT, 36, v -> watcher.next());
        fullNext.setContentDescription("Next");
        ctl.addView(fullPrev, new LinearLayout.LayoutParams(96, 84));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(108, 84);
        pp.setMargins(20, 0, 20, 0);
        ctl.addView(fullPlay, pp);
        ctl.addView(fullNext, new LinearLayout.LayoutParams(96, 84));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(0, 6, 0, 0);
        box.addView(ctl, cp);

        // Speaker volume (media stream): the same pill slider as in quick settings.
        android.media.AudioManager am = svc.getSystemService(android.media.AudioManager.class);
        volume = Slider.create(svc, Icon.VOLUME, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        volume.setContentDescription("Volume");
        volume.setOnSeekBarChangeListener(new Volume(this, am));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Slider.HEIGHT);
        vp.setMargins(4, 14, 4, 0);
        box.addView(volume, vp);
        box.setOnTouchListener(new Swipe(this, true));

        WindowManager.LayoutParams p = Ui.overlay(FULL_W, ViewGroup.LayoutParams.MATCH_PARENT, Ui.NOT_FOCUSABLE | Ui.WATCH_OUTSIDE,
                Gravity.END | Gravity.TOP);
        full = new Overlay(wm, box, p).slide(FULL_W, 0).timing(220, 180);
    }

    private static void tint(SeekBar s) {
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        s.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE_HI));
    }

    /** "Pop-up" in the full player: the automatic mini player, without a trip to settings. */
    private void paintPopupToggle() {
        if (popupToggle == null) return;
        boolean on = "auto".equals(mode());
        popupToggle.setText(on ? "Pop-up: On" : "Pop-up: Off");
        popupToggle.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
        popupToggle.setBackground(Ui.ripple(Ui.round(on ? Ui.ACCENT : Ui.SURFACE, 30), 30));
    }

    private void fillFull(MediaWatcher.Now n) {
        fullSource.setText(n.source);
        fullTitle.setText(n.title);
        fullArtist.setText(n.artist == null ? "" : n.artist);
        if (fullPlay.getDrawable() == null || n.playing != lastPlaying) {
            fullPlay.setImageDrawable(new Icon(n.playing ? Icon.PAUSE : Icon.PLAY, Ui.ON_ACCENT, 42));
            fullPlay.setContentDescription(n.playing ? "Pause" : "Play");
            lastPlaying = n.playing;
        }
        fullPrev.setAlpha(n.canPrev ? 1f : 0.3f);
        fullPrev.setEnabled(n.canPrev);
        fullNext.setAlpha(n.canNext ? 1f : 0.3f);
        fullNext.setEnabled(n.canNext);
        if (n.art != null) { fullArt.setImageBitmap(n.art); fullNoArt.setVisibility(View.GONE); }
        else { fullArt.setImageDrawable(null); fullNoArt.setVisibility(View.VISIBLE); }
        boolean timed = n.duration > 0;
        seek.setVisibility(timed ? View.VISIBLE : View.INVISIBLE);
        seek.setEnabled(n.canSeek);
        seek.setMax((int) Math.min(Integer.MAX_VALUE, n.duration / 1000));
        if (!seeking) seek.setProgress((int) (MediaWatcher.position(n) / 1000));
        fullPos.setText(timed ? time(MediaWatcher.position(n)) : "");
        fullDur.setText(timed ? time(n.duration) : "");
        android.media.AudioManager am = svc.getSystemService(android.media.AudioManager.class);
        int v = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        if (volume != null && !volume.isPressed()) volume.setProgress(v);
        if (volume != null) Slider.icon(volume, v == 0 ? Icon.VOLUME_OFF : Icon.VOLUME);
        paintPopupToggle();
    }

    private void tick() {
        if (!fullShown()) return;
        MediaWatcher.Now n = watcher.now();
        if (n != null) fillFull(n);
        handler.postDelayed(tick, 1000);
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private TextView line(int sp, int color, boolean bold) {
        TextView t = Ui.text(svc, "", sp, color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Sideways swipe: mini player = hide for this track; full player = swipe right closes. */
    private static final class Swipe implements View.OnTouchListener {
        private final MediaUi ui;
        private final boolean full;
        private float downX = Float.NaN;
        private boolean moved;
        Swipe(MediaUi ui, boolean full) { this.ui = ui; this.full = full; }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (full) ui.touched();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_OUTSIDE:
                    if (full) ui.closeFull();
                    return true;
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Float.isNaN(downX)) { downX = v instanceof FullRoot ? ((FullRoot) v).x0 : e.getRawX(); moved = true; }
                    float dx = e.getRawX() - downX;
                    if (full) { if (dx > 0) v.setTranslationX(dx); }
                    else { v.setTranslationX(dx); v.setAlpha(Math.max(0.3f, 1 - Math.abs(dx) / 400f)); }
                    if (Math.abs(dx) > 20) moved = true;
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float d = Float.isNaN(downX) ? 0 : e.getRawX() - downX;
                    downX = Float.NaN;
                    if (full && d > 120) { ui.closeFull(); return true; }
                    if (!full && Math.abs(d) > 120) {
                        v.animate().translationX(Math.signum(d) * 600).alpha(0).setDuration(150)
                                .withEndAction(ui::dismissMini).start();
                        return true;
                    }
                    v.animate().translationX(0).alpha(1).setDuration(140).start();
                    if (!moved && !full && e.getActionMasked() == MotionEvent.ACTION_UP) { Sound.tick(ui.svc); ui.openFull(); }
                    return true;
                default:
                    return false;
            }
        }
    }

    /** Full player root: any touch keeps it open; a clear drag to the right, even from a button, closes it. */
    static final class FullRoot extends LinearLayout {
        private final MediaUi ui;
        private final int slop;
        float x0, y0;
        FullRoot(MediaUi ui) {
            super(ui.svc);
            this.ui = ui;
            slop = android.view.ViewConfiguration.get(ui.svc).getScaledTouchSlop() * 2;
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) ui.touched();
            return super.dispatchTouchEvent(e);
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - x0, dy = Math.abs(e.getRawY() - y0);
                    // Not from the sliders: dragging those sideways is their job.
                    return dx > slop * 2 && dx > dy * 2 && !sliderDragging();
                default: return false;
            }
        }
        private boolean sliderDragging() {
            for (SeekBar s : new SeekBar[]{ui.seek, ui.volume}) if (s != null && s.isPressed()) return true;
            return false;
        }
    }

    private static final class Volume implements SeekBar.OnSeekBarChangeListener {
        private final MediaUi ui;
        private final android.media.AudioManager am;
        Volume(MediaUi ui, android.media.AudioManager am) { this.ui = ui; this.am = am; }
        @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
            if (!fromUser) return;
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, p, 0);
            ui.touched();
        }
        @Override public void onStartTrackingTouch(SeekBar s) { ui.touched(); }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }

    private static final class Seek implements SeekBar.OnSeekBarChangeListener {
        private final MediaUi ui;
        Seek(MediaUi ui) { this.ui = ui; }
        @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
            if (fromUser) ui.fullPos.setText(time(p * 1000L));   // shows where you'll land while dragging
        }
        @Override public void onStartTrackingTouch(SeekBar s) { ui.seeking = true; ui.touched(); }
        @Override public void onStopTrackingTouch(SeekBar s) { ui.seeking = false; ui.watcher.seekTo(s.getProgress() * 1000L); }
    }
}
