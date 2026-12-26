package app.robotremote;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.StringJoiner;

import static app.robotremote.RobotProtocol.Action.STOP;

/** Keeps all GATT state on the main thread and serializes motor writes. */
@SuppressLint("MissingPermission")
final class RobotConnection implements ProgramPlayback.Output {
    enum State { IDLE, SEARCHING, CONNECTING, READY, DISCONNECTING, ERROR }

    interface Listener {
        void onStateChanged(State state, int detail, String robotName);
    }

    private static final String TAG = "RobotRemote";
    private static final long SCAN_TIMEOUT_MS = 14_000;
    private static final long CONNECT_TIMEOUT_MS = 12_000;
    private static final long WRITE_TIMEOUT_MS = 1_200;
    private static final long DRIVE_PERIOD_MS = 75;
    private static final long ACTUATOR_PERIOD_MS = 100;
    private static final long FAST_DIAGONAL_TURN_MS = 350;
    private static final long SLOW_DIAGONAL_TURN_MS = 500;
    private static final long WRITE_BUSY_BACKOFF_MS = 25;
    private static final int MAX_BUSY_RETRIES = 3;
    private static final int STOP_REPETITIONS = 2;

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable scanTimeout = () -> fail(R.string.robot_not_found);
    private final Runnable connectTimeout = () -> fail(R.string.connection_timeout);
    private final Runnable writeTimeout = () -> fail(R.string.command_timeout);
    private final Runnable pump = this::writeNext;
    private final Runnable finishDiagonalTurn = this::startDiagonalTravel;

    private State state = State.IDLE;
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic commandCharacteristic;
    private RobotProtocol.Action desired = STOP;
    private RobotProtocol.Action displayedFace;
    private RobotProtocol.Action diagonalTravel;
    private RobotProtocol.Action writing;
    private RobotProtocol.Action lastReported;
    private boolean fast;
    private boolean writingFast;
    private boolean lastReportedFast;
    private boolean receivedNotification;
    private int stopPackets;
    private int sequence;
    private int writeType;
    private int busyRetries;
    private long writeStartedAt;
    private String robotName = "BLE_ROBOT";

    RobotConnection(Context context, Listener listener, RobotProtocol.Action displayedFace) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.displayedFace = displayedFace;
        BluetoothManager manager = this.context.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
    }

    boolean canUseBluetooth() {
        return adapter != null;
    }

    boolean isBluetoothOn() {
        return adapter != null && adapter.isEnabled();
    }

    @Override public boolean isReady() {
        return state == State.READY;
    }

    void startScan() {
        if (state != State.IDLE && state != State.ERROR) {
            return;
        }
        if (!isBluetoothOn()) {
            fail(R.string.bluetooth_off);
            return;
        }
        try {
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                fail(R.string.bluetooth_off);
                return;
            }
            ScanCallback attempt = new ScanCallback() {
                @Override public void onScanResult(int callbackType, ScanResult result) {
                    handler.post(() -> considerResult(this, result));
                }

                @Override public void onScanFailed(int errorCode) {
                    handler.post(() -> {
                        if (scanCallback == this) {
                            Log.w(TAG, "BLE scan failed with code " + errorCode);
                            fail(R.string.scan_failed);
                        }
                    });
                }
            };
            scanCallback = attempt;
            update(State.SEARCHING, R.string.scanning_detail);
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build();
            scanner.startScan(null, settings, attempt);
            handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
        } catch (IllegalStateException | SecurityException error) {
            fail(R.string.scan_failed);
        }
    }

    @Override public void command(RobotProtocol.Action action, boolean fast) {
        if (!isReady() || action == STOP) {
            return;
        }
        cancelDiagonalTurn();
        this.fast = fast;
        if (action.isDiagonal()) {
            diagonalTravel = action.diagonalTravel();
            desired = action.diagonalTurn();
        } else {
            desired = action;
        }
        stopPackets = 0;
        busyRetries = 0;
        handler.removeCallbacks(pump);
        writeNext();
    }

    void updateDriveSpeed(boolean fast) {
        if (isReady() && desired.isDrive()) {
            this.fast = fast;
            handler.removeCallbacks(pump);
            writeNext();
        }
    }

    @Override public void stop() {
        if (!isReady()) {
            return;
        }
        requestStop();
    }

    void disconnect() {
        if (state == State.DISCONNECTING || state == State.IDLE) {
            return;
        }
        if (isReady()) {
            update(State.DISCONNECTING, R.string.disconnecting_detail);
            requestStop();
        } else {
            closeSession();
            update(State.IDLE, R.string.idle_detail);
        }
    }

    private void considerResult(ScanCallback attempt, ScanResult result) {
        if (scanCallback != attempt) {
            return;
        }
        try {
            ScanRecord record = result.getScanRecord();
            String name = record == null ? null : record.getDeviceName();
            if (name == null) {
                name = result.getDevice().getName();
            }
            if (!RobotProtocol.isRobotName(name)) {
                return;
            }
            stopScan();
            robotName = name;
            update(State.CONNECTING, R.string.connecting_detail);
            gatt = result.getDevice().connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) {
                fail(R.string.connection_failed);
            } else {
                handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
            }
        } catch (IllegalStateException | SecurityException error) {
            fail(R.string.connection_failed);
        }
    }

    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt source, int status, int newState) {
            handler.post(() -> connectionChanged(source, status, newState));
        }

        @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
            handler.post(() -> configureService(source, status));
        }

        @Override public void onDescriptorWrite(BluetoothGatt source, BluetoothGattDescriptor descriptor, int status) {
            handler.post(() -> {
                if (source == gatt && state == State.CONNECTING
                        && RobotProtocol.CLIENT_CONFIGURATION.equals(descriptor.getUuid())) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        fail(R.string.connection_failed);
                    } else {
                        completeConnection();
                    }
                }
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt source, BluetoothGattCharacteristic characteristic, int status) {
            handler.post(() -> finishWrite(source, characteristic, status));
        }

        @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic characteristic, byte[] value) {
            recordNotification(source, characteristic);
        }

        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic characteristic) {
            recordNotification(source, characteristic);
        }
    };

    private void connectionChanged(BluetoothGatt source, int status, int newState) {
        if (source != gatt) {
            return;
        }
        if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
            Log.i(TAG, "GATT connection ended with code " + status);
            if (state == State.DISCONNECTING) {
                closeSession();
                update(State.IDLE, R.string.idle_detail);
            } else {
                fail(state == State.CONNECTING ? R.string.connection_failed : R.string.connection_lost);
            }
        } else if (newState == BluetoothProfile.STATE_CONNECTED && state == State.CONNECTING) {
            try {
                if (!source.discoverServices()) {
                    fail(R.string.connection_failed);
                }
            } catch (SecurityException error) {
                fail(R.string.connection_lost);
            }
        }
    }

    private void configureService(BluetoothGatt source, int status) {
        if (source != gatt || state != State.CONNECTING) {
            return;
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            StringJoiner services = new StringJoiner(", ");
            for (BluetoothGattService service : source.getServices()) {
                services.add(service.getUuid().toString());
            }
            Log.i(TAG, "Robot GATT services: " + services);
        }
        BluetoothGattService service = source.getService(RobotProtocol.SERVICE);
        if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
            fail(R.string.unsupported_robot);
            return;
        }
        commandCharacteristic = service.getCharacteristic(RobotProtocol.COMMAND);
        BluetoothGattCharacteristic notify = service.getCharacteristic(RobotProtocol.NOTIFICATION);
        if (commandCharacteristic == null || notify == null) {
            fail(R.string.unsupported_robot);
            return;
        }
        int properties = commandCharacteristic.getProperties();
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        } else if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        } else {
            fail(R.string.unsupported_robot);
            return;
        }
        BluetoothGattDescriptor descriptor = notify.getDescriptor(RobotProtocol.CLIENT_CONFIGURATION);
        byte[] notificationMode = (notify.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
        try {
            if (descriptor == null || !source.setCharacteristicNotification(notify, true)
                    || !enableNotifications(source, descriptor, notificationMode)) {
                fail(R.string.connection_failed);
            }
        } catch (SecurityException error) {
            fail(R.string.connection_lost);
        }
    }

    @SuppressWarnings("deprecation")
    private boolean enableNotifications(BluetoothGatt source, BluetoothGattDescriptor descriptor, byte[] mode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return source.writeDescriptor(descriptor, mode) == BluetoothStatusCodes.SUCCESS;
        }
        return descriptor.setValue(mode) && source.writeDescriptor(descriptor);
    }

    private void completeConnection() {
        handler.removeCallbacks(connectTimeout);
        Log.i(TAG, "Robot service ready (GATT write type " + writeType + ")");
        update(State.READY, R.string.connected_detail);
        requestStop();
    }

    private void recordNotification(BluetoothGatt source, BluetoothGattCharacteristic characteristic) {
        handler.post(() -> {
            if (source == gatt && RobotProtocol.NOTIFICATION.equals(characteristic.getUuid()) && !receivedNotification) {
                receivedNotification = true;
                Log.d(TAG, "Received a robot notification");
            }
        });
    }

    private void requestStop() {
        cancelDiagonalTurn();
        desired = STOP;
        stopPackets = STOP_REPETITIONS;
        busyRetries = 0;
        handler.removeCallbacks(pump);
        writeNext();
    }

    private void startDiagonalTravel() {
        if (diagonalTravel == null || !isReady()) {
            return;
        }
        desired = diagonalTravel;
        diagonalTravel = null;
        handler.removeCallbacks(pump);
        writeNext();
    }

    private void cancelDiagonalTurn() {
        handler.removeCallbacks(finishDiagonalTurn);
        diagonalTravel = null;
    }

    private void writeNext() {
        if (gatt == null || writing != null) {
            return;
        }
        if (desired == STOP && stopPackets == 0) {
            if (state == State.DISCONNECTING) {
                closeSession();
                update(State.IDLE, R.string.idle_detail);
            }
            return;
        }
        sequence = (sequence + 1) & 0xff;
        if (sequence == 0xaa) {
            sequence++;
        }
        writing = desired;
        writingFast = fast;
        byte[] frame = RobotProtocol.frame(writing, writingFast, sequence, displayedFace);
        writeStartedAt = SystemClock.uptimeMillis();
        try {
            int result = write(frame);
            if (result == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY && busyRetries < MAX_BUSY_RETRIES) {
                busyRetries++;
                writing = null;
                handler.postDelayed(pump, WRITE_BUSY_BACKOFF_MS);
                return;
            }
            if (result != BluetoothStatusCodes.SUCCESS) {
                fail(R.string.command_timeout);
                return;
            }
        } catch (SecurityException error) {
            fail(R.string.connection_lost);
            return;
        }
        busyRetries = 0;
        if (writing == STOP) {
            stopPackets--;
        } else if (writing.isFace()) {
            desired = STOP;
        } else if (diagonalTravel != null && !handler.hasCallbacks(finishDiagonalTurn)) {
            handler.postDelayed(finishDiagonalTurn, writingFast ? FAST_DIAGONAL_TURN_MS : SLOW_DIAGONAL_TURN_MS);
        }
        handler.postDelayed(writeTimeout, WRITE_TIMEOUT_MS);
    }

    @SuppressWarnings("deprecation")
    private int write(byte[] frame) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return gatt.writeCharacteristic(commandCharacteristic, frame, writeType);
        }
        commandCharacteristic.setWriteType(writeType);
        return commandCharacteristic.setValue(frame) && gatt.writeCharacteristic(commandCharacteristic)
                ? BluetoothStatusCodes.SUCCESS : BluetoothStatusCodes.ERROR_UNKNOWN;
    }

    private void finishWrite(BluetoothGatt source, BluetoothGattCharacteristic characteristic, int status) {
        if (source != gatt || writing == null || !RobotProtocol.COMMAND.equals(characteristic.getUuid())) {
            return;
        }
        handler.removeCallbacks(writeTimeout);
        RobotProtocol.Action completed = writing;
        writing = null;
        if (status != BluetoothGatt.GATT_SUCCESS) {
            Log.w(TAG, "Robot write failed with GATT code " + status);
            fail(R.string.command_timeout);
            return;
        }
        if (completed.isFace()) {
            displayedFace = completed;
        }
        if (lastReported != completed || completed.isFace() || (completed.isDrive() && lastReportedFast != writingFast)) {
            lastReported = completed;
            lastReportedFast = writingFast;
            String drive = completed.isDrive() ? " (drive code " + completed.driveCode(writingFast) + ")" : "";
            Log.d(TAG, "GATT write completed: " + completed.name() + drive + ", display " + displayedFace.name());
        }
        handler.removeCallbacks(pump);
        if (desired != completed) {
            writeNext();
        } else {
            long period = completed.isDrive() ? DRIVE_PERIOD_MS : ACTUATOR_PERIOD_MS;
            long elapsed = SystemClock.uptimeMillis() - writeStartedAt;
            handler.postDelayed(pump, Math.max(0, period - elapsed));
        }
    }

    private void stopScan() {
        handler.removeCallbacks(scanTimeout);
        ScanCallback attempt = scanCallback;
        scanCallback = null;
        if (scanner != null && attempt != null) {
            try {
                scanner.stopScan(attempt);
            } catch (IllegalStateException | SecurityException ignored) {
                // The adapter can turn off while an attempt is active.
            }
        }
        scanner = null;
    }

    private void closeSession() {
        stopScan();
        handler.removeCallbacks(connectTimeout);
        handler.removeCallbacks(writeTimeout);
        handler.removeCallbacks(pump);
        cancelDiagonalTurn();
        BluetoothGatt old = gatt;
        gatt = null;
        commandCharacteristic = null;
        desired = STOP;
        writing = null;
        lastReported = null;
        stopPackets = 0;
        busyRetries = 0;
        receivedNotification = false;
        if (old != null) {
            try {
                old.disconnect();
                old.close();
            } catch (SecurityException ignored) {
                // There is no usable GATT session if permission has been revoked.
            }
        }
    }

    private void fail(int detail) {
        closeSession();
        update(State.ERROR, detail);
    }

    private void update(State next, int detail) {
        state = next;
        listener.onStateChanged(next, detail, robotName);
    }
}
