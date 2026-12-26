package app.robotremote;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class MainActivity extends Activity {
    private enum Screen {
        REMOTE, PROGRAM, FACE;

        static Screen restore(String name) {
            for (Screen screen : values()) {
                if (screen.name().equals(name)) {
                    return screen;
                }
            }
            return REMOTE;
        }
    }
    static final int PAPER = Color.rgb(243, 244, 239);
    static final int INK = Color.rgb(21, 37, 56);
    static final int NAVY = Color.rgb(22, 51, 93);
    static final int MUTED = Color.rgb(78, 94, 109);
    static final int CARD = Color.WHITE;
    static final int CONTROL = Color.rgb(228, 237, 247);
    static final int LIME = Color.rgb(208, 249, 130);
    static final int RED = Color.rgb(161, 41, 46);

    private static final int PERMISSION_REQUEST = 40;
    private static final int BLUETOOTH_REQUEST = 41;
    private static final long ARM_BODY_HOLD_LIMIT_MS = 3_000;
    private static final long ACCESSIBILITY_PRESS_MS = 350;
    private static final long ACCESSIBILITY_DIAGONAL_PRESS_MS = 900;
    private static final String ARMS_REVERSED = "arms_reversed";
    private static final String MANUAL_FAST = "manual_fast";
    private static final String MANUAL_FACE = "manual_face";
    private static final String PERMISSION_ASKED = "permission_asked";
    private static final String SCREEN = "selected_screen";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Button> motorButtons = new ArrayList<>();
    private final Runnable finishHold = this::stopControl;

    private SharedPreferences preferences;
    private RobotConnection robot;
    private ProgramPlayback playback;
    private ProgramEditor programEditor;
    private FaceEditor faceEditor;
    private RobotConnection.State state = RobotConnection.State.IDLE;
    private ScrollView scroll;
    private LinearLayout manualPanel;
    private Button manualTab;
    private Button programTab;
    private Button faceTab;
    private TextView status;
    private TextView statusDetail;
    private View statusDot;
    private Button connectionButton;
    private Button stopButton;
    private Button slowButton;
    private Button fastButton;
    private View activeButton;
    private RobotProtocol.Action activeAction;
    private int activePointer = -1;
    private boolean fast;
    private boolean armsReversed;
    private boolean handlingTouchClick;
    private Screen screen = Screen.REMOTE;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("remote", MODE_PRIVATE);
        armsReversed = preferences.getBoolean(ARMS_REVERSED, true);
        fast = preferences.getBoolean(MANUAL_FAST, true);
        FacePreset face = savedFace();
        robot = new RobotConnection(this, this::showState, face.action);
        buildScreen(face);
        playback = new ProgramPlayback(robot, new ProgramPlayback.Timer() {
            @Override public void post(Runnable task, int durationMs) {
                handler.postDelayed(task, durationMs);
            }

            @Override public void remove(Runnable task) {
                handler.removeCallbacks(task);
            }
        }, programEditor);
        showTab(saved == null ? Screen.REMOTE : Screen.restore(saved.getString(SCREEN)));
        showState(RobotConnection.State.IDLE, R.string.idle_detail, "BLE_ROBOT");
    }

    private FacePreset savedFace() {
        try {
            return FacePreset.valueOf(preferences.getString(MANUAL_FACE, FacePreset.SMILE.name()));
        } catch (IllegalArgumentException invalid) {
            return FacePreset.SMILE;
        }
    }

    private void buildScreen(FacePreset initialFace) {
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getInsetsController().setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        FrameLayout scrollContent = new FrameLayout(this);
        scroll.addView(scrollContent, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout page = column();
        int width = Math.min(getResources().getConfiguration().screenWidthDp, 552);
        FrameLayout.LayoutParams pageSize = new FrameLayout.LayoutParams(dp(width), WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        scrollContent.addView(page, pageSize);
        page.setPadding(dp(16), dp(12), dp(16), dp(24));

        LinearLayout header = row();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_robot);
        icon.setBackground(shape(NAVY, 12));
        icon.setClipToOutline(true);
        header.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text(getString(R.string.app_name), 29, INK, true);
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        titleSize.setMarginStart(dp(12));
        header.addView(title, titleSize);
        addBlock(page, header, 0);

        LinearLayout connection = card(NAVY);
        LinearLayout connectionRow = row();
        statusDot = new View(this);
        LinearLayout.LayoutParams dotSize = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotSize.setMarginEnd(dp(8));
        connectionRow.addView(statusDot, dotSize);
        status = text("", 17, Color.WHITE, true);
        status.setId(R.id.connection_status);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        connectionRow.addView(status, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        connectionButton = button("", INK, LIME, 13);
        connectionButton.setId(R.id.connect);
        LinearLayout.LayoutParams connectSize = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(48));
        connectSize.setMarginStart(dp(8));
        connectionRow.addView(connectionButton, connectSize);
        connectionButton.setOnClickListener(v -> connectionAction());
        connection.addView(connectionRow);
        statusDetail = text("", 14, Color.rgb(220, 232, 247), false);
        addBlock(connection, statusDetail, 5);
        addBlock(page, connection, 14);

        manualTab = tab(R.id.manual_tab, R.string.manual_tab, Screen.REMOTE);
        programTab = tab(R.id.program_tab, R.string.program_tab, Screen.PROGRAM);
        faceTab = tab(R.id.face_tab, R.string.face_tab, Screen.FACE);
        addBlock(page, controlRow(48, manualTab, programTab, faceTab), 12);
        manualPanel = buildManualPanel();
        addBlock(page, manualPanel, 12);
        programEditor = new ProgramEditor(this, preferences, this::toggleProgram);
        addBlock(page, programEditor, 12);
        faceEditor = new FaceEditor(this, initialFace, this::showFace, this::addFaceToProgram);
        addBlock(page, faceEditor, 12);

        LinearLayout.LayoutParams footerSize = new LinearLayout.LayoutParams(dp(width), WRAP_CONTENT);
        footerSize.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(programEditor.footer(), footerSize);
        setContentView(root);
        root.requestApplyInsets();
    }

    private LinearLayout buildManualPanel() {
        LinearLayout panel = column();
        LinearLayout drive = card(CARD);
        LinearLayout driveTitle = row();
        TextView movementTitle = text(getString(R.string.drive), 22, INK, true);
        driveTitle.addView(movementTitle, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView speedLabel = text(getString(R.string.speed), 13, MUTED, false);
        LinearLayout.LayoutParams speedLabelSize = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        speedLabelSize.setMarginEnd(dp(6));
        driveTitle.addView(speedLabel, speedLabelSize);
        slowButton = speedButton(R.id.slow, R.string.slow, R.string.slow_description, false);
        fastButton = speedButton(R.id.fast, R.string.fast, R.string.fast_description, true);
        driveTitle.addView(slowButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams fastSize = new LinearLayout.LayoutParams(dp(48), dp(48));
        fastSize.setMarginStart(dp(5));
        driveTitle.addView(fastButton, fastSize);
        drive.addView(driveTitle);
        updateSpeed();

        Button forward = direction(R.id.forward, "↑", R.string.forward, RobotProtocol.Action.FORWARD);
        Button reverse = direction(R.id.reverse, "↓", R.string.reverse, RobotProtocol.Action.REVERSE);
        Button left = direction(R.id.left, "↶", R.string.rotate_counterclockwise, RobotProtocol.Action.LEFT);
        Button right = direction(R.id.right, "↷", R.string.rotate_clockwise, RobotProtocol.Action.RIGHT);
        Button forwardLeft = direction(R.id.forward_left, "↖", R.string.forward_left, RobotProtocol.Action.FORWARD_LEFT);
        Button forwardRight = direction(R.id.forward_right, "↗", R.string.forward_right, RobotProtocol.Action.FORWARD_RIGHT);
        Button reverseLeft = direction(R.id.reverse_left, "↙", R.string.reverse_left, RobotProtocol.Action.REVERSE_LEFT);
        Button reverseRight = direction(R.id.reverse_right, "↘", R.string.reverse_right, RobotProtocol.Action.REVERSE_RIGHT);
        stopButton = button(getString(R.string.stop), Color.WHITE, RED, 17);
        stopButton.setId(R.id.stop);
        stopButton.setOnClickListener(v -> stopControl());
        stopButton.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                stopControl();
            }
            return false;
        });
        addBlock(drive, controlRow(60, forwardLeft, forward, forwardRight), 10);
        addBlock(drive, controlRow(60, left, stopButton, right), 7);
        addBlock(drive, controlRow(60, reverseLeft, reverse, reverseRight), 7);
        TextView holdHint = text(getString(R.string.hold_hint), 13, MUTED, false);
        holdHint.setGravity(Gravity.CENTER);
        addBlock(drive, holdHint, 9);
        addBlock(panel, drive, 0);

        LinearLayout arms = card(CARD);
        arms.addView(text(getString(R.string.arms_and_body), 22, INK, true));
        Button open = motorButton(R.id.open_arms, R.string.open_arms, RobotProtocol.Action.OPEN);
        Button close = motorButton(R.id.close_arms, R.string.close_arms, RobotProtocol.Action.CLOSE);
        Button raise = motorButton(R.id.raise_body, R.string.raise_body, RobotProtocol.Action.RAISE);
        Button lower = motorButton(R.id.lower_body, R.string.lower_body, RobotProtocol.Action.LOWER);
        addBlock(arms, controlRow(54, open, close), 11);
        addBlock(arms, controlRow(54, raise, lower), 7);
        Switch reverseArms = new Switch(this);
        reverseArms.setId(R.id.invert_arms);
        reverseArms.setText(R.string.invert_arms);
        reverseArms.setTextSize(15);
        reverseArms.setTextColor(INK);
        reverseArms.setMinHeight(dp(48));
        reverseArms.setChecked(armsReversed);
        reverseArms.setOnCheckedChangeListener((view, checked) -> {
            stopControl();
            armsReversed = checked;
            preferences.edit().putBoolean(ARMS_REVERSED, checked).apply();
        });
        addBlock(arms, reverseArms, 8);
        addBlock(panel, arms, 12);
        return panel;
    }

    private Button tab(int id, int label, Screen destination) {
        Button tab = button(getString(label), NAVY, CONTROL, 14);
        tab.setId(id);
        tab.setOnClickListener(v -> showTab(destination));
        return tab;
    }

    private void showTab(Screen destination) {
        if (screen != destination) {
            if (activeButton != null) {
                stopControl();
            }
            if (screen == Screen.PROGRAM) {
                playback.cancel();
            }
            scroll.scrollTo(0, 0);
        }
        screen = destination;
        styleSpeed(manualTab, screen == Screen.REMOTE);
        styleSpeed(programTab, screen == Screen.PROGRAM);
        styleSpeed(faceTab, screen == Screen.FACE);
        manualPanel.setVisibility(screen == Screen.REMOTE ? View.VISIBLE : View.GONE);
        programEditor.setVisibility(screen == Screen.PROGRAM ? View.VISIBLE : View.GONE);
        programEditor.footer().setVisibility(screen == Screen.PROGRAM ? View.VISIBLE : View.GONE);
        faceEditor.setVisibility(screen == Screen.FACE ? View.VISIBLE : View.GONE);
    }

    private void addFaceToProgram(FacePreset preset) {
        String message = programEditor.addFace(preset) ? getString(R.string.face_added)
                : getString(R.string.program_full, RobotProgram.MAX_STEPS);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void showFace(FacePreset preset) {
        if (robot.isReady()) {
            preferences.edit().putString(MANUAL_FACE, preset.name()).apply();
            robot.command(preset.action, false);
        }
    }

    private void toggleProgram() {
        if (playback.isRunning()) {
            playback.cancel();
        } else if (screen == Screen.PROGRAM) {
            playback.start(programEditor.steps(), programEditor.fastMode(), armsReversed);
        }
    }

    private void showState(RobotConnection.State next, int detail, String robotName) {
        state = next;
        boolean ready = next == RobotConnection.State.READY;
        status.setText(switch (next) {
            case IDLE -> R.string.idle;
            case SEARCHING -> R.string.searching;
            case CONNECTING -> R.string.connecting;
            case READY -> R.string.ready;
            case DISCONNECTING -> R.string.disconnecting;
            case ERROR -> R.string.connection_error;
        });
        statusDot.setBackground(shape(ready ? LIME : Color.rgb(177, 195, 218), 5));
        statusDetail.setText(ready ? getString(detail, robotName) : getString(detail));
        connectionButton.setText(switch (next) {
            case READY -> R.string.disconnect;
            case SEARCHING, CONNECTING -> R.string.cancel;
            case DISCONNECTING -> R.string.wait;
            default -> R.string.connect;
        });
        connectionButton.setEnabled(next != RobotConnection.State.DISCONNECTING);
        for (Button motorButton : motorButtons) {
            motorButton.setEnabled(ready);
            motorButton.setAlpha(ready ? 1f : .52f);
        }
        stopButton.setEnabled(ready);
        stopButton.setAlpha(ready ? 1f : .52f);
        programEditor.setConnected(ready);
        faceEditor.setConnected(ready);
        if (ready) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            clearPress();
            playback.connectionLost();
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void connectionAction() {
        if (state == RobotConnection.State.IDLE || state == RobotConnection.State.ERROR) {
            connectWithPermissions();
        } else {
            playback.cancel();
            robot.disconnect();
        }
    }

    private void connectWithPermissions() {
        if (!robot.canUseBluetooth()) {
            showState(RobotConnection.State.ERROR, R.string.bluetooth_unavailable, "");
            return;
        }
        if (!hasBluetoothPermissions()) {
            boolean alreadyAsked = preferences.getBoolean(PERMISSION_ASKED, false);
            boolean canExplain = shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_SCAN)
                    || shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT);
            if (alreadyAsked && !canExplain) {
                showState(RobotConnection.State.ERROR, R.string.permission_settings, "");
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            } else {
                preferences.edit().putBoolean(PERMISSION_ASKED, true).apply();
                requestPermissions(new String[] { Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT }, PERMISSION_REQUEST);
            }
            return;
        }
        if (!robot.isBluetoothOn()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), BLUETOOTH_REQUEST);
            return;
        }
        robot.startScan();
    }

    private boolean hasBluetoothPermissions() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PERMISSION_REQUEST) {
            if (hasBluetoothPermissions()) {
                connectWithPermissions();
            } else {
                showState(RobotConnection.State.ERROR, R.string.permission_required, "");
            }
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == BLUETOOTH_REQUEST) {
            if (resultCode == RESULT_OK) {
                connectWithPermissions();
            } else {
                showState(RobotConnection.State.ERROR, R.string.bluetooth_off, "");
            }
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && playback != null) {
            if (activeButton != null) {
                stopControl();
            }
            playback.cancel();
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(SCREEN, screen.name());
    }

    @Override protected void onStop() {
        super.onStop();
        clearPress();
        playback.cancel();
        robot.disconnect();
    }

    private Button direction(int id, String arrow, int label, RobotProtocol.Action action) {
        Button view = button(arrow, NAVY, CONTROL, 33);
        view.setContentDescription(getString(label));
        setupHold(view, id, action);
        return view;
    }

    private Button motorButton(int id, int label, RobotProtocol.Action action) {
        Button view = button(getString(label), NAVY, CONTROL, 15);
        setupHold(view, id, action);
        return view;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupHold(Button button, int id, RobotProtocol.Action action) {
        button.setId(id);
        motorButtons.add(button);
        button.setOnClickListener(v -> {
            if (!handlingTouchClick) {
                long duration = action.isDiagonal() ? ACCESSIBILITY_DIAGONAL_PRESS_MS : ACCESSIBILITY_PRESS_MS;
                beginPress(v, action, -1, duration);
            }
        });
        button.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> beginPress(view, action, event.getPointerId(0),
                        action.isDrive() ? 0 : ARM_BODY_HOLD_LIMIT_MS);
                case MotionEvent.ACTION_MOVE -> {
                    if (activeButton == view) {
                        int index = event.findPointerIndex(activePointer);
                        if (index < 0 || outsideButton(view, event.getX(index), event.getY(index))) {
                            stopControl();
                        }
                    }
                }
                case MotionEvent.ACTION_POINTER_UP -> {
                    if (activeButton == view && event.getPointerId(event.getActionIndex()) == activePointer) {
                        stopControl();
                    }
                }
                case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                    if (activeButton == view) {
                        stopControl();
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            handlingTouchClick = true;
                            view.performClick();
                            handlingTouchClick = false;
                        }
                    }
                }
            }
            return true;
        });
    }

    private boolean outsideButton(View view, float x, float y) {
        int slop = dp(12);
        return x < -slop || x > view.getWidth() + slop || y < -slop || y > view.getHeight() + slop;
    }

    private void beginPress(View view, RobotProtocol.Action action, int pointer, long limit) {
        if (screen != Screen.REMOTE || activeButton != null || !robot.isReady()) {
            return;
        }
        activeButton = view;
        activeAction = RobotProtocol.motorAction(action, armsReversed);
        activePointer = pointer;
        view.setPressed(true);
        view.getParent().requestDisallowInterceptTouchEvent(true);
        robot.command(activeAction, fast);
        if (limit > 0) {
            handler.postDelayed(finishHold, limit);
        }
    }

    private void stopControl() {
        clearPress();
        robot.stop();
    }

    private void clearPress() {
        handler.removeCallbacks(finishHold);
        if (activeButton != null) {
            activeButton.setPressed(false);
            activeButton.getParent().requestDisallowInterceptTouchEvent(false);
            activeButton = null;
            activeAction = null;
            activePointer = -1;
        }
    }

    private Button speedButton(int id, int label, int description, boolean speed) {
        Button view = button(getString(label), NAVY, CONTROL, 16);
        view.setId(id);
        view.setContentDescription(getString(description));
        view.setOnClickListener(v -> {
            if (fast != speed && activeAction != null && activeAction.isDrive()) {
                robot.updateDriveSpeed(speed);
            }
            fast = speed;
            preferences.edit().putBoolean(MANUAL_FAST, speed).apply();
            updateSpeed();
        });
        return view;
    }

    private void updateSpeed() {
        styleSpeed(slowButton, !fast);
        styleSpeed(fastButton, fast);
    }

    private void styleSpeed(Button view, boolean selected) {
        view.setSelected(selected);
        view.setTextColor(selected ? Color.WHITE : NAVY);
        view.setBackground(ripple(selected ? NAVY : CONTROL, 12));
    }

    LinearLayout controlRow(int height, View... children) {
        LinearLayout row = row();
        for (int i = 0; i < children.length; i++) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(height), 1);
            if (i > 0) {
                size.setMarginStart(dp(7));
            }
            row.addView(children[i], size);
        }
        return row;
    }

    LinearLayout card(int color) {
        LinearLayout column = column();
        column.setBackground(shape(color, 19));
        column.setPadding(dp(14), dp(12), dp(14), dp(12));
        return column;
    }

    void addBlock(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        size.topMargin = dp(margin);
        parent.addView(child, size);
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    Button button(String label, int foreground, int background, int size) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(foreground);
        view.setAllCaps(false);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setMinHeight(0);
        view.setMinimumHeight(0);
        view.setPadding(dp(6), 0, dp(6), 0);
        view.setStateListAnimator(null);
        view.setBackground(ripple(background, 13));
        return view;
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    RippleDrawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x348899aa), shape(color, radius), null);
    }

    int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
