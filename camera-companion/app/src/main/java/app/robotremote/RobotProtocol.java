package app.robotremote;

import java.util.UUID;

/** Frames understood by the Playtive BLE_ROBOT controller. */
final class RobotProtocol {
    static final UUID SERVICE = UUID.fromString("0000ae00-0000-1000-8000-00805f9b34fb");
    static final UUID COMMAND = UUID.fromString("0000ae01-0000-1000-8000-00805f9b34fb");
    static final UUID NOTIFICATION = UUID.fromString("0000ae02-0000-1000-8000-00805f9b34fb");
    static final UUID CLIENT_CONFIGURATION = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    enum Action {
        STOP(0, 0, 0),
        FORWARD(0, 0, 1), REVERSE(0, 0, 2), LEFT(0, 0, 3), RIGHT(0, 0, 4),
        RAISE(1, 0, 0), LOWER(2, 0, 0), OPEN(0, 1, 0), CLOSE(0, 2, 0),
        FACE_SURPRISED(1), FACE_SMILE(2), FACE_AMUSED(3), FACE_SAD(4), FACE_ANGRY(5),
        FORWARD_LEFT(LEFT, FORWARD), FORWARD_RIGHT(RIGHT, FORWARD),
        REVERSE_LEFT(RIGHT, REVERSE), REVERSE_RIGHT(LEFT, REVERSE);

        private final int body;
        private final int arms;
        private final int drive;
        private final int face;
        private final Action diagonalTurn;
        private final Action diagonalTravel;

        Action(int body, int arms, int drive) {
            this(body, arms, drive, 0);
        }

        Action(int face) {
            this(0, 0, 0, face);
        }

        Action(int body, int arms, int drive, int face) {
            this(body, arms, drive, face, null, null);
        }

        Action(Action turn, Action travel) {
            this(0, 0, 0, 0, turn, travel);
        }

        Action(int body, int arms, int drive, int face, Action diagonalTurn, Action diagonalTravel) {
            this.body = body;
            this.arms = arms;
            this.drive = drive;
            this.face = face;
            this.diagonalTurn = diagonalTurn;
            this.diagonalTravel = diagonalTravel;
        }

        boolean isDrive() {
            return drive != 0 || isDiagonal();
        }

        boolean isDiagonal() {
            return diagonalTurn != null;
        }

        Action diagonalTurn() {
            return diagonalTurn;
        }

        Action diagonalTravel() {
            return diagonalTravel;
        }

        boolean isFace() {
            return face != 0;
        }

        int driveCode(boolean fast) {
            if (isDiagonal()) {
                throw new IllegalArgumentException("A diagonal must be split into a turn and travel");
            }
            return drive != 0 && fast ? drive + 4 : drive;
        }
    }

    static boolean isRobotName(String name) {
        return name != null && (name.equals("BLE_ROBOT") || name.startsWith("BLE_ROBOT_"));
    }

    static Action motorAction(Action action, boolean armsReversed) {
        if (!armsReversed) {
            return action;
        }
        return switch (action) {
            case OPEN -> Action.CLOSE;
            case CLOSE -> Action.OPEN;
            default -> action;
        };
    }

    static byte[] frame(Action action, boolean fast, int sequence, Action displayedFace) {
        int drive = action.driveCode(fast);
        Action expression = action.isFace() ? action : displayedFace;
        int face = expression.face;
        int sound = 0;
        int sum = action.body + action.arms + face + sound + drive;
        return new byte[] {
            (byte) 0xa3, (byte) action.body, (byte) action.arms, (byte) face, (byte) sound,
            (byte) drive, (byte) sum, (byte) sequence, (byte) 0xaa
        };
    }

    private RobotProtocol() {}
}
