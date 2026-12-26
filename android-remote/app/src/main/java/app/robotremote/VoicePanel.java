package app.robotremote;

import android.media.MediaPlayer;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import static app.robotremote.MainActivity.*;

/** Short local clips, independent of the robot connection. */
final class VoicePanel extends LinearLayout {
    private final MainActivity host;
    private MediaPlayer player;
    private Button current;
    private int currentColor;

    VoicePanel(MainActivity host, boolean wide) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        LinearLayout menu = host.card(CARD);
        Button[] phrases = {
                phrase(R.id.voice_hello, "👋", R.string.voice_hello, R.raw.voice_hello, 0xffffedbf),
                phrase(R.id.voice_play, "🎮", R.string.voice_play, R.raw.voice_play, 0xffdcecff),
                phrase(R.id.voice_story, "📚", R.string.voice_story, R.raw.voice_story, 0xffece3ff),
                phrase(R.id.voice_ready, "🚀", R.string.voice_ready, R.raw.voice_ready, 0xffceefeb),
                phrase(R.id.voice_well_done, "🏆", R.string.voice_well_done, R.raw.voice_well_done, 0xffe6f7c7),
                phrase(R.id.voice_goodbye, "💙", R.string.voice_goodbye, R.raw.voice_goodbye, 0xffffe2d9)
        };
        int columns = wide ? 3 : 2;
        int height = wide ? 128 : 148;
        if (getResources().getConfiguration().screenWidthDp < 480) {
            columns = 1;
            height = 116;
        }
        for (int i = 0; i < phrases.length; i += columns) {
            Button[] row = new Button[columns];
            System.arraycopy(phrases, i, row, 0, columns);
            host.addBlock(menu, host.controlRow(height, row), i == 0 ? 0 : 9);
        }
        TextView hint = host.text(host.getString(R.string.voice_hint), 14, MUTED, false);
        host.addBlock(menu, hint, 12);
        host.addBlock(this, menu, 0);
    }

    private Button phrase(int id, String icon, int title, int clip, int color) {
        Button button = host.button("", NAVY, color, 16);
        button.setId(id);
        String label = host.getString(title);
        SpannableString caption = new SpannableString(icon + "\n" + label);
        caption.setSpan(new AbsoluteSizeSpan(35, true), 0, icon.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(caption);
        button.setContentDescription(label);
        button.setOnClickListener(v -> toggle(button, clip, color));
        return button;
    }

    private void toggle(Button button, int clip, int color) {
        boolean repeat = button == current;
        stop();
        if (repeat) return;
        player = MediaPlayer.create(host, clip);
        if (player == null) {
            showError();
            return;
        }
        current = button;
        currentColor = color;
        button.setSelected(true);
        button.setTextColor(CARD);
        button.setBackground(host.ripple(NAVY, 13));
        player.setOnCompletionListener(done -> {
            if (player == done) stop();
        });
        player.setOnErrorListener((failed, what, extra) -> {
            if (player == failed) {
                stop();
                showError();
            }
            return true;
        });
        player.start();
    }

    private void showError() {
        Toast.makeText(host, R.string.voice_error, Toast.LENGTH_SHORT).show();
    }

    void stop() {
        if (player == null) return;
        player.release();
        player = null;
        current.setSelected(false);
        current.setTextColor(NAVY);
        current.setBackground(host.ripple(currentColor, 13));
        current = null;
    }
}
