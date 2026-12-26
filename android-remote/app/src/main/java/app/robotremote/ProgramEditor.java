package app.robotremote;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.robotremote.MainActivity.*;
import static app.robotremote.RobotProgram.Step;
import static app.robotremote.RobotProtocol.Action;

final class ProgramEditor extends LinearLayout implements ProgramPlayback.Listener {
    private static final String SAVED_PROGRAM = "program_blocks";
    private static final String SAVED_SPEED = "program_fast";
    private static final int TIME_BUTTON = 1;
    private static final int MOVE_UP = 2;
    private static final int MOVE_DOWN = 3;
    private static final int DELETE = 4;
    private static final int ARM_COLOR = 0xffece4f9;
    private static final int BODY_COLOR = 0xffdff2e5;
    private static final int PAUSE_COLOR = 0xffffefcc;
    private static final int FACE_COLOR = 0xfff9e3cb;
    private static final List<Action> PALETTE = List.of(Action.FORWARD, Action.REVERSE, Action.LEFT,
            Action.RIGHT, Action.FORWARD_LEFT, Action.FORWARD_RIGHT, Action.REVERSE_LEFT, Action.REVERSE_RIGHT,
            Action.OPEN, Action.CLOSE, Action.RAISE, Action.LOWER, Action.STOP);

    private final MainActivity host;
    private final SharedPreferences preferences;
    private final Resources englishResources;
    private final NumberFormat secondsFormat = NumberFormat.getNumberInstance(Locale.ENGLISH);
    private final List<Step> steps = new ArrayList<>();
    private final List<LinearLayout> tiles = new ArrayList<>();
    private final List<Button> tileButtons = new ArrayList<>();
    private final LinearLayout stack;
    private final LinearLayout footer;
    private final Button add;
    private final Button example;
    private final Button dance;
    private final Button slow;
    private final Button fast;
    private final Button launch;
    private final TextView summary;
    private final TextView progress;
    private final TextView reorderHint;

    private boolean fastMode;
    private boolean connected;
    private int playingIndex = -1;
    private int activeTotal;
    private ProgramPlayback.Result lastResult;

    ProgramEditor(MainActivity host, SharedPreferences preferences, Runnable onRunToggle) {
        super(host);
        this.host = host;
        this.preferences = preferences;
        setOrientation(VERTICAL);
        Configuration english = new Configuration(getResources().getConfiguration());
        english.setLocale(Locale.ENGLISH);
        englishResources = host.createConfigurationContext(english).getResources();
        secondsFormat.setMaximumFractionDigits(2);
        fastMode = preferences.getBoolean(SAVED_SPEED, false);
        load();
        if (RobotProgram.isPreviousExample(steps, fastMode)) {
            loadPresetBlocks(RobotProgram.example());
            persist();
        }

        LinearLayout tools = host.card(CARD);
        add = host.button(getString(R.string.add_block), Color.WHITE, NAVY, 15);
        add.setId(R.id.add_block);
        add.setOnClickListener(v -> showPalette());
        example = host.button(getString(R.string.program_example), NAVY, CONTROL, 15);
        example.setId(R.id.program_example);
        example.setOnClickListener(v -> offerPreset(RobotProgram.example(), R.string.replace_program_body));
        host.addBlock(tools, host.controlRow(48, add, example), 0);
        dance = host.button(getString(R.string.program_dance), NAVY, CONTROL, 15);
        dance.setId(R.id.program_dance);
        dance.setOnClickListener(v -> offerPreset(RobotProgram.questionAndBow(), R.string.replace_program_dance));
        host.addBlock(tools, host.controlRow(44, dance), 7);

        LinearLayout speed = host.row();
        speed.addView(host.text(getString(R.string.program_speed), 15, INK, true),
                new LayoutParams(0, WRAP_CONTENT, 1));
        slow = speedButton(false);
        fast = speedButton(true);
        speed.addView(slow, new LayoutParams(host.dp(48), host.dp(48)));
        LayoutParams fastSize = new LayoutParams(host.dp(48), host.dp(48));
        fastSize.setMarginStart(host.dp(6));
        speed.addView(fast, fastSize);
        host.addBlock(tools, speed, 7);
        host.addBlock(this, tools, 0);

        summary = host.text("", 15, INK, true);
        summary.setPadding(host.dp(3), 0, host.dp(3), 0);
        host.addBlock(this, summary, 14);
        stack = host.column();
        stack.setId(R.id.program_blocks);
        host.addBlock(this, stack, 7);
        reorderHint = host.text(getString(R.string.program_drag_hint), 13, MUTED, false);
        reorderHint.setPadding(host.dp(3), 0, host.dp(3), 0);
        host.addBlock(this, reorderHint, 9);

        footer = host.row();
        footer.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(8));
        footer.setBackgroundColor(PAPER);
        progress = host.text("", 14, INK, true);
        progress.setId(R.id.program_status);
        progress.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        footer.addView(progress, new LayoutParams(0, WRAP_CONTENT, 1));
        launch = host.button(getString(R.string.program_run), INK, LIME, 16);
        launch.setId(R.id.program_run);
        LayoutParams launchSize = new LayoutParams(WRAP_CONTENT, host.dp(51));
        launchSize.setMarginStart(host.dp(9));
        launch.setPadding(host.dp(16), 0, host.dp(16), 0);
        footer.addView(launch, launchSize);
        launch.setOnClickListener(v -> onRunToggle.run());
        rebuild();
    }

    View footer() {
        return footer;
    }

    List<Step> steps() {
        return List.copyOf(steps);
    }

    boolean fastMode() {
        return fastMode;
    }

    boolean addFace(FacePreset face) {
        return append(face.action);
    }

    void setConnected(boolean connected) {
        this.connected = connected;
        updateFooter();
    }

    @Override public void onBlockStarted(int index, int total) {
        boolean wasRunning = isRunning();
        int previous = playingIndex;
        playingIndex = index;
        activeTotal = total;
        lastResult = null;
        if (previous >= 0) {
            styleTile(previous, false);
        }
        styleTile(index, false);
        if (!wasRunning) {
            updateEditing();
        }
        updateFooter();
        LinearLayout tile = tiles.get(index);
        tile.requestRectangleOnScreen(new Rect(0, 0, tile.getWidth(), tile.getHeight()), false);
    }

    @Override public void onProgramEnded(ProgramPlayback.Result result) {
        int previous = playingIndex;
        playingIndex = -1;
        lastResult = result;
        if (previous >= 0) {
            styleTile(previous, false);
        }
        updateEditing();
        updateFooter();
    }

    private boolean isRunning() {
        return playingIndex >= 0;
    }

    private void updateEditing() {
        boolean editing = !isRunning();
        add.setEnabled(editing && steps.size() < RobotProgram.MAX_STEPS);
        example.setEnabled(editing);
        dance.setEnabled(editing);
        for (Button button : tileButtons) {
            button.setEnabled(editing);
        }
        styleSpeed(slow, !fastMode, editing);
        styleSpeed(fast, fastMode, editing);
    }

    private void updateFooter() {
        if (isRunning()) {
            progress.setText(getString(R.string.program_progress, playingIndex + 1, activeTotal));
        } else if (lastResult != null) {
            progress.setText(switch (lastResult) {
                case FINISHED -> R.string.program_complete;
                case STOPPED -> R.string.program_stopped;
                case LINK_LOST -> R.string.program_interrupted;
            });
        } else if (steps.isEmpty()) {
            progress.setText(R.string.program_add_hint);
        } else {
            progress.setText(connected ? summary.getText() : getString(R.string.program_start_hint));
        }
        launch.setText(isRunning() ? R.string.stop : R.string.program_run);
        launch.setTextColor(isRunning() ? Color.WHITE : INK);
        launch.setBackground(host.ripple(isRunning() ? RED : LIME, 13));
        launch.setEnabled(isRunning() || (connected && !steps.isEmpty()));
        launch.setAlpha(launch.isEnabled() ? 1f : .52f);
    }

    private void rebuild() {
        stack.removeAllViews();
        tiles.clear();
        tileButtons.clear();
        if (steps.isEmpty()) {
            LinearLayout empty = host.card(CARD);
            empty.addView(host.text(getString(R.string.program_empty), 15, MUTED, false));
            host.addBlock(stack, empty, 0);
        }
        for (int index = 0; index < steps.size(); index++) {
            host.addBlock(stack, blockTile(index), index == 0 ? 0 : 6);
        }
        int total = steps.stream().mapToInt(Step::durationMs).sum();
        String count = englishResources.getQuantityString(R.plurals.program_block_count, steps.size(), steps.size());
        summary.setText(getString(R.string.program_summary, count, duration(total)));
        summary.setVisibility(steps.isEmpty() ? GONE : VISIBLE);
        reorderHint.setVisibility(steps.size() > 1 ? VISIBLE : GONE);
        updateEditing();
        updateFooter();
    }

    private View blockTile(int index) {
        Step step = steps.get(index);
        LinearLayout tile = host.row();
        tiles.add(tile);
        styleTile(index, false);
        tile.setPadding(host.dp(4), host.dp(2), host.dp(4), host.dp(2));

        Button menu = host.button("⠿", NAVY, color(step.action()), 24);
        menu.setId(R.id.program_block_menu);
        menu.setContentDescription(getString(R.string.block_menu, index + 1));
        menu.setOnClickListener(v -> showBlockMenu(index, v));
        menu.setOnLongClickListener(v -> !isRunning()
                && v.startDragAndDrop(null, new DragShadowBuilder(tile), new DraggedBlock(this, index), 0));
        tile.addView(menu, new LayoutParams(host.dp(48), host.dp(48)));
        TextView glyph = host.text(symbol(step.action()), 21, NAVY, true);
        glyph.setGravity(Gravity.CENTER);
        glyph.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(glyph, new LayoutParams(host.dp(32), WRAP_CONTENT));
        TextView title = host.text(getString(label(step.action())), 16, INK, true);
        tile.addView(title, new LayoutParams(0, WRAP_CONTENT, 1));

        Button time = host.button(duration(step.durationMs()), NAVY, Color.WHITE, 14);
        time.setId(R.id.program_duration);
        time.setContentDescription(getString(R.string.block_edit_time, index + 1) + ", " + time.getText());
        time.setOnClickListener(v -> editDuration(index));
        time.setPadding(host.dp(9), 0, host.dp(9), 0);
        tile.addView(time, new LayoutParams(WRAP_CONTENT, host.dp(48)));
        tileButtons.add(menu);
        tileButtons.add(time);
        tile.setOnDragListener((view, event) -> handleDrag(index, view, event));
        return tile;
    }

    private record DraggedBlock(ProgramEditor editor, int index) {}

    private boolean handleDrag(int target, View tile, DragEvent event) {
        if (!(event.getLocalState() instanceof DraggedBlock dragged) || dragged.editor() != this || isRunning()) {
            return false;
        }
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_ENTERED -> styleTile(target, true);
            case DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> styleTile(target, false);
            case DragEvent.ACTION_DROP -> {
                boolean after = event.getY() >= tile.getHeight() / 2f;
                int source = dragged.index();
                post(() -> move(source, RobotProgram.dropIndex(source, target, after)));
            }
        }
        return true;
    }

    private void styleTile(int index, boolean dropTarget) {
        GradientDrawable background = host.shape(color(steps.get(index).action()), 13);
        if (dropTarget || index == playingIndex) {
            background.setStroke(host.dp(2), NAVY);
        }
        tiles.get(index).setBackground(background);
    }

    private void showBlockMenu(int index, View anchor) {
        PopupMenu menu = new PopupMenu(host, anchor);
        menu.getMenu().add(0, TIME_BUTTON, 0, R.string.block_duration);
        menu.getMenu().add(0, MOVE_UP, 1, R.string.block_earlier).setEnabled(index > 0);
        menu.getMenu().add(0, MOVE_DOWN, 2, R.string.block_later).setEnabled(index + 1 < steps.size());
        menu.getMenu().add(0, DELETE, 3, R.string.delete_block);
        menu.setOnMenuItemClickListener(item -> {
            if (isRunning() || index >= steps.size()) {
                return false;
            }
            switch (item.getItemId()) {
                case TIME_BUTTON -> editDuration(index);
                case MOVE_UP -> move(index, index - 1);
                case MOVE_DOWN -> move(index, index + 1);
                case DELETE -> {
                    steps.remove(index);
                    changed();
                }
                default -> { return false; }
            }
            return true;
        });
        menu.show();
    }

    private void move(int source, int destination) {
        if (!isRunning() && source >= 0 && source < steps.size() && destination >= 0
                && destination < steps.size() && source != destination) {
            steps.add(destination, steps.remove(source));
            changed();
        }
    }

    private void editDuration(int index) {
        Step block = steps.get(index);
        LinearLayout layout = host.column();
        layout.setPadding(host.dp(22), host.dp(12), host.dp(22), 0);
        TextView time = host.text(duration(block.durationMs()), 22, INK, true);
        layout.addView(time);
        SeekBar slider = new SeekBar(host);
        slider.setMax((RobotProgram.MAX_DURATION_MS - RobotProgram.MIN_DURATION_MS) / RobotProgram.DURATION_INCREMENT_MS);
        slider.setProgress((block.durationMs() - RobotProgram.MIN_DURATION_MS) / RobotProgram.DURATION_INCREMENT_MS);
        slider.setContentDescription(getString(R.string.block_duration));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                time.setText(duration(sliderDuration(value)));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        host.addBlock(layout, slider, 7);
        new AlertDialog.Builder(host)
                .setTitle(R.string.block_duration)
                .setView(layout)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (dialog, button) -> {
                    steps.set(index, new Step(block.action(), sliderDuration(slider.getProgress())));
                    changed();
                }).show();
    }

    private int sliderDuration(int progress) {
        return RobotProgram.MIN_DURATION_MS + progress * RobotProgram.DURATION_INCREMENT_MS;
    }

    private void showPalette() {
        LinearLayout palette = host.column();
        palette.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(12));
        ScrollView scroll = new ScrollView(host);
        scroll.addView(palette);
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(R.string.add_block)
                .setView(scroll).setNegativeButton(R.string.cancel, null).create();
        addPaletteRows(palette, PALETTE, dialog);
        host.addBlock(palette, host.text(getString(R.string.face_presets), 15, INK, true), 12);
        List<Action> faces = new ArrayList<>();
        for (FacePreset preset : FacePreset.values()) {
            faces.add(preset.action);
        }
        addPaletteRows(palette, faces, dialog);
        dialog.show();
    }

    private void addPaletteRows(LinearLayout palette, List<Action> actions, AlertDialog dialog) {
        for (int i = 0; i < actions.size(); i += 2) {
            Button first = paletteItem(actions.get(i), dialog);
            View second = i + 1 == actions.size() ? new View(host) : paletteItem(actions.get(i + 1), dialog);
            host.addBlock(palette, host.controlRow(50, first, second), i == 0 ? 0 : 6);
        }
    }

    private Button paletteItem(Action action, AlertDialog dialog) {
        Button button = host.button(getString(label(action)), INK, color(action), 14);
        button.setOnClickListener(v -> {
            if (append(action)) {
                LinearLayout added = tiles.get(tiles.size() - 1);
                added.post(() -> added.requestRectangleOnScreen(new Rect(0, 0, added.getWidth(), added.getHeight()), false));
            }
            dialog.dismiss();
        });
        return button;
    }

    private boolean append(Action action) {
        if (isRunning() || steps.size() >= RobotProgram.MAX_STEPS) {
            return false;
        }
        int time = switch (action) {
            case FORWARD, REVERSE -> 700;
            case LEFT, RIGHT -> 300;
            case FORWARD_LEFT, FORWARD_RIGHT, REVERSE_LEFT, REVERSE_RIGHT -> 1_200;
            case STOP -> 500;
            default -> action.isFace() ? 1_000 : 600;
        };
        steps.add(new Step(action, time));
        changed();
        return true;
    }

    private void offerPreset(List<Step> preset, int replaceMessage) {
        if (steps.isEmpty() || steps.equals(RobotProgram.example()) || steps.equals(RobotProgram.questionAndBow())) {
            loadPreset(preset);
        } else {
            new AlertDialog.Builder(host).setTitle(R.string.replace_program)
                    .setMessage(replaceMessage).setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.load_example, (dialog, button) -> loadPreset(preset)).show();
        }
    }

    private void loadPreset(List<Step> preset) {
        loadPresetBlocks(preset);
        changed();
    }

    private void loadPresetBlocks(List<Step> preset) {
        steps.clear();
        steps.addAll(preset);
        fastMode = true;
    }

    private Button speedButton(boolean speed) {
        Button button = host.button(getString(speed ? R.string.fast : R.string.slow), NAVY, CONTROL, 16);
        button.setContentDescription(getString(speed ? R.string.fast_description : R.string.slow_description));
        button.setOnClickListener(v -> {
            fastMode = speed;
            persist();
            updateEditing();
        });
        return button;
    }

    private void styleSpeed(Button button, boolean selected, boolean editable) {
        button.setEnabled(editable);
        button.setSelected(selected);
        button.setTextColor(selected ? Color.WHITE : NAVY);
        button.setBackground(host.ripple(selected ? NAVY : CONTROL, 12));
    }

    private void changed() {
        lastResult = null;
        persist();
        rebuild();
    }

    private void persist() {
        JSONArray blocks = new JSONArray();
        for (Step step : steps) {
            blocks.put(new JSONArray().put(step.action().name()).put(step.durationMs()));
        }
        preferences.edit().putString(SAVED_PROGRAM, blocks.toString()).putBoolean(SAVED_SPEED, fastMode).apply();
    }

    private void load() {
        try {
            JSONArray blocks = new JSONArray(preferences.getString(SAVED_PROGRAM, "[]"));
            for (int i = 0; i < Math.min(blocks.length(), RobotProgram.MAX_STEPS); i++) {
                JSONArray block = blocks.getJSONArray(i);
                steps.add(new Step(Action.valueOf(block.getString(0)), block.getInt(1)));
            }
        } catch (JSONException | IllegalArgumentException error) {
            // A partial or incompatible saved route must never run.
            steps.clear();
        }
    }

    private String duration(int milliseconds) {
        return getString(R.string.seconds, secondsFormat.format(milliseconds / 1000.0));
    }

    private String getString(int resource, Object... args) {
        return englishResources.getString(resource, args);
    }

    private static int color(Action action) {
        return switch (action) {
            case OPEN, CLOSE -> ARM_COLOR;
            case RAISE, LOWER -> BODY_COLOR;
            case STOP -> PAUSE_COLOR;
            default -> action.isFace() ? FACE_COLOR : CONTROL;
        };
    }

    private static int label(Action action) {
        return switch (action) {
            case FORWARD -> R.string.forward;
            case REVERSE -> R.string.reverse;
            case LEFT -> R.string.rotate_counterclockwise;
            case RIGHT -> R.string.rotate_clockwise;
            case FORWARD_LEFT -> R.string.forward_left;
            case FORWARD_RIGHT -> R.string.forward_right;
            case REVERSE_LEFT -> R.string.reverse_left;
            case REVERSE_RIGHT -> R.string.reverse_right;
            case OPEN -> R.string.open_arms;
            case CLOSE -> R.string.close_arms;
            case RAISE -> R.string.raise_body;
            case LOWER -> R.string.lower_body;
            case STOP -> R.string.block_pause;
            default -> FacePreset.forAction(action).title;
        };
    }

    private static String symbol(Action action) {
        return switch (action) {
            case FORWARD, RAISE -> "↑";
            case REVERSE, LOWER -> "↓";
            case LEFT -> "↶";
            case RIGHT -> "↷";
            case FORWARD_LEFT -> "↖";
            case FORWARD_RIGHT -> "↗";
            case REVERSE_LEFT -> "↙";
            case REVERSE_RIGHT -> "↘";
            case OPEN -> "↔";
            case CLOSE -> "⇥⇤";
            case STOP -> "Ⅱ";
            default -> "◉";
        };
    }
}
