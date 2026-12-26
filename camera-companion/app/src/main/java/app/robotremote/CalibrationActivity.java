package app.robotremote;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class CalibrationActivity extends Activity {
    private static final String[] PERMISSIONS = {Manifest.permission.CAMERA,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
    private static final int MAX_PULSE_MS = 1_500;
    private static final long FRAME_MAX_AGE_MS = 800;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::pollCommand;
    private TextureView preview;
    private TextView status;
    private RobotConnection robot;
    private RobotConnection.State link = RobotConnection.State.IDLE;
    private HandlerThread framesThread;
    private volatile long lastFrameAt;
    private volatile String photoId;
    private Size cameraSize;
    private CameraDevice camera;
    private ImageReader reader;
    private Surface previewSurface;
    private Runnable pulseEnd;
    private String pulseId;
    private boolean opening;
    private boolean resumed;
    private boolean armed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(0xe820252b);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setPadding(20, 0, 20, 0);
        toolbar.addView(status);
        Button allow = new Button(this);
        allow.setText("Permissions");
        allow.setOnClickListener(v -> requestPermissions(PERMISSIONS, 1));
        toolbar.addView(allow);
        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> disarm("Stopped"));
        toolbar.addView(stop);
        FrameLayout.LayoutParams barSize = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(toolbar, barSize);
        setContentView(root);

        robot = new RobotConnection(this, (stateNow, message, name) -> {
            link = stateNow;
            writeText("link", stateNow.name());
            if (stateNow != RobotConnection.State.READY && armed) {
                disarm(getString(message));
            } else if (hasPermissions()) {
                status.setText(getString(message));
            }
        }, RobotProtocol.Action.FACE_SMILE);
        writeText("link", link.name());
        file("command").delete();
        file("result").delete();
        file("frame.pgm").delete();
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                openCamera();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                fitPreview();
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                disarm("Camera closed");
                closeCamera();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        });
    }

    private boolean hasPermissions() {
        return Arrays.stream(PERMISSIONS)
                .allMatch(p -> checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        status.setText(hasPermissions() ? "Calibration · waiting for connection" : "Allow camera and Bluetooth access");
        openCamera();
        main.post(poll);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (hasPermissions()) {
            status.setText("Calibration · waiting for connection");
            openCamera();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(poll);
        disarm("Calibration paused");
        closeCamera();
        robot.disconnect();
        super.onPause();
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        SurfaceTexture texture = preview.getSurfaceTexture();
        if (!resumed || !hasPermissions() || texture == null || camera != null || opening) {
            return;
        }
        try {
            CameraManager manager = getSystemService(CameraManager.class);
            String rear = null;
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                if (Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                        .equals(info.get(CameraCharacteristics.LENS_FACING))) {
                    rear = id;
                    break;
                }
            }
            if (rear == null) {
                status.setText("Rear camera unavailable");
                return;
            }
            CameraCharacteristics info = manager.getCameraCharacteristics(rear);
            Size[] sizes = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    .getOutputSizes(ImageFormat.YUV_420_888);
            Size size = Arrays.stream(sizes)
                    .filter(s -> s.getWidth() <= 1280 && s.getHeight() <= 960)
                    .max(Comparator.comparingInt(s -> s.getWidth() * s.getHeight()))
                    .orElse(new Size(640, 480));

            cameraSize = size;
            texture.setDefaultBufferSize(size.getWidth(), size.getHeight());
            fitPreview();
            previewSurface = new Surface(texture);
            framesThread = new HandlerThread("RobotCameraFrames");
            framesThread.start();
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(this::captureFrame, new Handler(framesThread.getLooper()));
            opening = true;
            manager.openCamera(rear, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    opening = false;
                    if (!resumed || reader == null) {
                        device.close();
                        if (resumed) {
                            openCamera();
                        }
                        return;
                    }
                    camera = device;
                    startPreview(device);
                }
                @Override public void onDisconnected(CameraDevice device) {
                    cameraError(device);
                }
                @Override public void onError(CameraDevice device, int error) {
                    cameraError(device);
                }
            }, main);
        } catch (Exception error) {
            closeCamera();
            status.setText("Could not open the camera");
        }
    }

    private void fitPreview() {
        int width = preview.getWidth();
        int height = preview.getHeight();
        if (cameraSize == null || width == 0 || height == 0) {
            return;
        }
        // In the Pixel's landscape preview the sensor buffer is displayed a quarter-turn clockwise.
        float frameAspect = (float) cameraSize.getHeight() / cameraSize.getWidth();
        float viewAspect = (float) width / height;
        Matrix transform = new Matrix();
        transform.setScale(Math.min(1f, frameAspect / viewAspect), Math.min(1f, viewAspect / frameAspect),
                width / 2f, height / 2f);
        preview.setTransform(transform);
    }

    @SuppressWarnings("deprecation")
    private void startPreview(CameraDevice device) {
        try {
            Surface frames = reader.getSurface();
            device.createCaptureSession(List.of(previewSurface, frames),
                    new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession session) {
                    if (camera != device) {
                        session.close();
                        return;
                    }
                    try {
                        CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        request.addTarget(previewSurface);
                        request.addTarget(frames);
                        request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                        session.setRepeatingRequest(request.build(), null, main);
                    } catch (Exception error) {
                        cameraError(device);
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession session) {
                    cameraError(device);
                }
            }, main);
        } catch (Exception error) {
            cameraError(device);
        }
    }

    private void cameraError(CameraDevice device) {
        device.close();
        closeCamera();
        disarm("Camera unavailable");
    }

    private void closeCamera() {
        lastFrameAt = 0;
        opening = false;
        if (camera != null) {
            camera.close();
            camera = null;
        }
        if (reader != null) {
            reader.close();
            reader = null;
        }
        if (previewSurface != null) {
            previewSurface.release();
            previewSurface = null;
        }
        if (framesThread != null) {
            framesThread.quitSafely();
            framesThread = null;
        }
    }

    private void captureFrame(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            long now = SystemClock.elapsedRealtime();
            if (image == null || now - lastFrameAt < 100) {
                return;
            }
            int width = image.getWidth();
            int height = image.getHeight();
            Image.Plane luma = image.getPlanes()[0];
            ByteBuffer input = luma.getBuffer();
            byte[] row = new byte[width];
            File next = file("frame.pending");
            try (FileOutputStream stream = new FileOutputStream(next)) {
                stream.write(("P5\n" + width + " " + height + "\n255\n").getBytes(StandardCharsets.US_ASCII));
                for (int y = 0; y < height; y++) {
                    input.position(y * luma.getRowStride());
                    input.get(row);
                    stream.write(row);
                }
            }
            replace(next, file("frame.pgm"));
            lastFrameAt = now;
            String photo = photoId;
            if (photo != null) {
                photoId = null;
                savePhoto(photo, image);
            }
        } catch (IllegalStateException | IOException error) {
            // Closing the camera can race with the final frame. A stale frame disarms the controller.
        }
    }

    private void pollCommand() {
        if (!resumed) {
            return;
        }
        if (armed && !cameraIsFresh()) {
            disarm("Camera frames stopped");
        }
        File pending = file("command");
        if (pending.isFile()) {
            try {
                String[] parts = new String(Files.readAllBytes(pending.toPath()), StandardCharsets.US_ASCII).trim().split("\\s+");
                Files.delete(pending.toPath());
                if (parts.length == 3 && parts[0].matches("[0-9]{1,20}")) {
                    accept(parts[0], parts[1], Integer.parseInt(parts[2]));
                }
            } catch (IllegalArgumentException | IOException error) {
                disarm("Invalid calibration command");
            }
        }
        main.postDelayed(poll, 35);
    }

    private void accept(String id, String action, int duration) {
        if ("STOP".equals(action)) {
            disarm("Stopped");
            reply(id, "DONE");
            return;
        }
        if ("CONNECT".equals(action) && hasPermissions()) {
            robot.startScan();
            reply(id, "DONE");
            return;
        }
        if ("ARM".equals(action) && cameraIsFresh() && robot.isReady() && hasWindowFocus()) {
            armed = true;
            status.setText("Calibration armed");
            reply(id, "DONE");
            return;
        }
        if ("PHOTO".equals(action)) {
            if (cameraIsFresh() && photoId == null) {
                photoId = id;
            } else {
                reply(id, "REJECTED");
            }
            return;
        }
        RobotProtocol.Action motor = switch (action) {
            case "FORWARD" -> RobotProtocol.Action.FORWARD;
            case "REVERSE" -> RobotProtocol.Action.REVERSE;
            case "LEFT" -> RobotProtocol.Action.LEFT;
            case "RIGHT" -> RobotProtocol.Action.RIGHT;
            case "OPEN" -> RobotProtocol.Action.OPEN;
            case "CLOSE" -> RobotProtocol.Action.CLOSE;
            case "RAISE" -> RobotProtocol.Action.RAISE;
            case "LOWER" -> RobotProtocol.Action.LOWER;
            default -> null;
        };
        if (motor == null || !armed || !hasWindowFocus() || !robot.isReady()
                || !cameraIsFresh() || duration < 100 || duration > MAX_PULSE_MS || pulseEnd != null) {
            reply(id, "REJECTED");
            return;
        }
        pulseId = id;
        pulseEnd = () -> {
            pulseEnd = null;
            pulseId = null;
            robot.stop();
            reply(id, "DONE");
        };
        main.postDelayed(pulseEnd, duration);
        robot.command(motor, true);
    }

    private void savePhoto(String id, Image image) {
        try {
            int width = image.getWidth();
            int height = image.getHeight();
            int lumaSize = width * height;
            byte[] nv21 = new byte[lumaSize * 3 / 2];
            Image.Plane[] planes = image.getPlanes();
            copyPlane(planes[0], nv21, 0, width, height, 1);
            copyPlane(planes[2], nv21, lumaSize, width / 2, height / 2, 2);
            copyPlane(planes[1], nv21, lumaSize + 1, width / 2, height / 2, 2);
            File pending = file("photo.pending");
            YuvImage color = new YuvImage(nv21, ImageFormat.NV21, width, height, null);
            try (FileOutputStream stream = new FileOutputStream(pending)) {
                if (!color.compressToJpeg(new Rect(0, 0, width, height), 94, stream)) {
                    reply(id, "REJECTED");
                    return;
                }
            }
            replace(pending, file("photo.jpg"));
            reply(id, "DONE");
        } catch (IOException | RuntimeException error) {
            reply(id, "REJECTED");
        }
    }

    private static void copyPlane(Image.Plane plane, byte[] output, int offset,
                                  int width, int height, int step) {
        ByteBuffer pixels = plane.getBuffer();
        int stride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                output[offset + (y * width + x) * step] = pixels.get(y * stride + x * pixelStride);
            }
        }
    }

    private void disarm(String message) {
        armed = false;
        if (pulseEnd != null) {
            main.removeCallbacks(pulseEnd);
            reply(pulseId, "STOPPED");
            pulseEnd = null;
            pulseId = null;
        }
        if (robot != null) {
            robot.stop();
        }
        if (status != null) {
            status.setText(message);
        }
    }

    private boolean cameraIsFresh() {
        long frameAt = lastFrameAt;
        return frameAt != 0 && SystemClock.elapsedRealtime() - frameAt < FRAME_MAX_AGE_MS;
    }

    private void reply(String id, String outcome) {
        writeText("result", id + " " + outcome);
    }

    private File file(String name) {
        return new File(getFilesDir(), name);
    }

    private synchronized void writeText(String name, String content) {
        try {
            File pending = file(name + ".pending");
            Files.write(pending.toPath(), content.getBytes(StandardCharsets.US_ASCII));
            replace(pending, file(name));
        } catch (IOException error) {
            android.util.Log.w("RobotCalibration", "Could not publish " + name, error);
        }
    }

    private static void replace(File source, File destination) throws IOException {
        Files.move(source.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
