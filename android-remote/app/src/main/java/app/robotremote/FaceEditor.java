package app.robotremote;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.View;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

import static app.robotremote.MainActivity.*;

final class FaceEditor extends LinearLayout {
    private final MainActivity host;
    private final Map<FacePreset, Button> presets = new EnumMap<>(FacePreset.class);
    private final Button show;
    private final TextView linkHint;
    private final TextView title;
    private final FaceDisplay display;
    private FacePreset selected;

    FaceEditor(MainActivity host, FacePreset initialFace, Consumer<FacePreset> showFace, Consumer<FacePreset> addFace) {
        super(host);
        this.host = host;
        selected = initialFace;
        setOrientation(VERTICAL);

        LinearLayout preview = host.card(CARD);
        title = host.text("", 22, INK, true);
        preview.addView(title);
        display = new FaceDisplay(host);
        display.setId(R.id.face_preview);
        display.setBackground(host.shape(0xff171b25, 16));
        LayoutParams displaySize = new LayoutParams(LayoutParams.MATCH_PARENT, host.dp(172));
        displaySize.topMargin = host.dp(10);
        preview.addView(display, displaySize);
        show = host.button(host.getString(R.string.face_show), INK, LIME, 15);
        show.setId(R.id.face_show);
        show.setOnClickListener(v -> showFace.accept(selected));
        Button add = host.button(host.getString(R.string.face_add), Color.WHITE, NAVY, 15);
        add.setId(R.id.face_add);
        add.setOnClickListener(v -> addFace.accept(selected));
        host.addBlock(preview, host.controlRow(54, show, add), 10);
        linkHint = host.text(host.getString(R.string.face_connect_hint), 13, MUTED, false);
        host.addBlock(preview, linkHint, 7);
        host.addBlock(this, preview, 0);

        LinearLayout gallery = host.card(CARD);
        gallery.addView(host.text(host.getString(R.string.face_presets), 19, INK, true));
        FacePreset[] available = FacePreset.values();
        for (int i = 0; i < available.length; i += 2) {
            View first = presetButton(available[i]);
            View second = i + 1 < available.length ? presetButton(available[i + 1]) : new View(host);
            host.addBlock(gallery, host.controlRow(49, first, second), 7);
        }
        host.addBlock(gallery, host.text(host.getString(R.string.face_hint), 14, MUTED, false), 9);
        host.addBlock(this, gallery, 12);
        select(selected);
    }

    void setConnected(boolean connected) {
        show.setEnabled(connected);
        show.setAlpha(connected ? 1f : .52f);
        linkHint.setVisibility(connected ? GONE : VISIBLE);
    }

    private Button presetButton(FacePreset preset) {
        Button button = host.button(host.getString(preset.title), NAVY, CONTROL, 15);
        button.setOnClickListener(v -> select(preset));
        presets.put(preset, button);
        return button;
    }

    private void select(FacePreset preset) {
        selected = preset;
        title.setText(preset.title);
        display.setContentDescription(host.getString(R.string.face_preview) + " · " + host.getString(preset.title));
        display.invalidate();
        presets.forEach((face, button) -> {
            boolean active = face == preset;
            button.setSelected(active);
            button.setTextColor(active ? Color.WHITE : NAVY);
            button.setBackground(host.ripple(active ? NAVY : CONTROL, 12));
        });
    }

    private final class FaceDisplay extends View {
        private final Paint lamp = new Paint(Paint.ANTI_ALIAS_FLAG);

        FaceDisplay(MainActivity host) {
            super(host);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int columns = FacePreset.COLUMNS;
            int rows = FacePreset.ROWS;
            float pitch = Math.min(getWidth() / (columns + 2f), getHeight() / (rows + 2f));
            float originX = (getWidth() - (columns - 1) * pitch) / 2f;
            float originY = (getHeight() - (rows - 1) * pitch) / 2f;
            for (int row = 0; row < rows; row++) {
                for (int column = 0; column < columns; column++) {
                    lamp.setColor(selected.isLit(row, column) ? 0xffffb35e : 0xff303641);
                    canvas.drawCircle(originX + column * pitch, originY + row * pitch, pitch * .28f, lamp);
                }
            }
        }
    }
}
