package app.robotremote;

import android.media.MediaPlayer;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.EnumMap;

import static app.robotremote.MainActivity.*;

final class DancePanel extends LinearLayout implements ProgramPlayback.Listener {
    private final MainActivity host;
    private final ProgramPlayback playback;
    private final EnumMap<Dance, Button> choices = new EnumMap<>(Dance.class);
    private final Switch music;
    private final TextView hint;
    private final Button preview;
    private final Button run;
    final LinearLayout footer;
    private Dance selected = Dance.DISCO;
    private MediaPlayer player;
    private boolean connected;

    DancePanel(MainActivity host, boolean wide, ProgramPlayback.Output output, ProgramPlayback.Timer timer) {
        super(host);
        this.host = host;
        playback = new ProgramPlayback(output, timer, this);
        setOrientation(VERTICAL);
        LinearLayout menu = host.card(CARD);
        LinearLayout rows = wide ? host.row() : host.column();
        for (Dance dance : Dance.values()) {
            String title = host.getString(dance.title);
            Button item = host.button(dance.icon + (wide ? "\n" : "   ") + title, NAVY, CONTROL, 19);
            item.setId(dance.id);
            item.setContentDescription(title);
            item.setOnClickListener(v -> {
                if (!playback.isRunning()) {
                    boolean listening = player != null;
                    releaseMusic();
                    selected = dance;
                    if (listening) playMusic(false);
                    refresh();
                }
            });
            LayoutParams size = wide ? new LayoutParams(0, host.dp(132), 1)
                    : new LayoutParams(LayoutParams.MATCH_PARENT, host.dp(100));
            if (!choices.isEmpty()) {
                if (wide) size.setMarginStart(host.dp(9));
                else size.topMargin = host.dp(9);
            }
            rows.addView(item, size);
            choices.put(dance, item);
        }
        menu.addView(rows);
        music = new Switch(host);
        music.setId(R.id.dance_music);
        music.setText(R.string.dance_music);
        music.setTextColor(INK);
        music.setTextSize(17);
        music.setMinHeight(host.dp(54));
        music.setChecked(true);
        music.setOnCheckedChangeListener((v, enabled) -> {
            if (playback.isRunning() && player != null) {
                float volume = enabled ? 1f : 0f;
                player.setVolume(volume, volume);
            }
        });
        host.addBlock(menu, music, 9);
        hint = host.text("", 15, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        host.addBlock(menu, hint, 6);
        host.addBlock(this, menu, 0);

        preview = host.button("", NAVY, CONTROL, 17);
        preview.setId(R.id.dance_preview);
        preview.setOnClickListener(v -> {
            if (player == null) playMusic(false);
            else releaseMusic();
            refresh();
        });
        run = host.button("", INK, LIME, 17);
        run.setId(R.id.dance_run);
        run.setOnClickListener(v -> {
            if (playback.isRunning()) stop();
            else if (connected) {
                releaseMusic();
                if (!playMusic(!music.isChecked()) && music.isChecked()) {
                    refresh();
                    return;
                }
                playback.start(selected.steps, false, host.isArmsReversed());
                if (!playback.isRunning()) releaseMusic();
                refresh();
            }
        });
        footer = host.controlRow(64, preview, run);
        footer.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(12));
        refresh();
    }

    void setConnected(boolean connected) {
        this.connected = connected;
        if (!connected) playback.connectionLost();
        refresh();
    }

    void stop() {
        playback.cancel();
        releaseMusic();
        refresh();
    }

    private boolean playMusic(boolean muted) {
        player = MediaPlayer.create(host, selected.music);
        if (player == null) {
            showError();
            return false;
        }
        player.setOnCompletionListener(done -> {
            if (done == player) {
                releaseMusic();
                refresh();
            }
        });
        player.setOnErrorListener((failed, what, extra) -> {
            if (failed == player) {
                stop();
                showError();
            }
            return true;
        });
        if (muted) player.setVolume(0f, 0f);
        player.start();
        return true;
    }

    private void showError() {
        Toast.makeText(host, R.string.music_error, Toast.LENGTH_SHORT).show();
    }

    private void releaseMusic() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void refresh() {
        boolean dancing = playback.isRunning();
        choices.forEach((dance, button) -> {
            button.setEnabled(!dancing);
            host.styleSpeed(button, selected == dance);
        });
        hint.setText(dancing ? R.string.dance_playing : connected ? R.string.dance_hint : R.string.dance_offline);
        preview.setVisibility(dancing ? GONE : VISIBLE);
        preview.setText(player == null ? R.string.dance_preview : R.string.stop);
        run.setText(dancing ? R.string.stop : R.string.dance_run);
        run.setTextColor(dancing ? CARD : INK);
        run.setBackground(host.ripple(dancing ? RED : LIME, 13));
        run.setEnabled(connected);
        run.setAlpha(connected ? 1f : .52f);
    }

    @Override public void onBlockStarted(int index, int total) {}

    @Override public void onProgramEnded(ProgramPlayback.Result result) {
        releaseMusic();
        refresh();
    }
}
