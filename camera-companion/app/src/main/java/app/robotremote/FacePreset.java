package app.robotremote;

import static app.robotremote.RobotProtocol.Action;

/** Local illustrations for the five expression numbers understood by the robot. */
enum FacePreset {
    SURPRISED(Action.FACE_SURPRISED, R.string.face_surprised,
            ".#./#.#/.#.", ".#./#.#/.#.", "..###../..#.#../..###.."),
    SMILE(Action.FACE_SMILE, R.string.face_smile,
            ".#./#.#/...", ".#./#.#/...", "#.....#/.#...#./..###.."),
    AMUSED(Action.FACE_AMUSED, R.string.face_amused,
            "###/#.#/###", "###/#.#/###", "#######/#.....#/.#####."),
    SAD(Action.FACE_SAD, R.string.face_sad,
            "##./.##/...", ".##/##./...", "..###../.#...#./#.....#"),
    ANGRY(Action.FACE_ANGRY, R.string.face_angry,
            "#../##./.#.", "..#/.##/.#.", "......./..###../.#...#.");

    static final int COLUMNS = 15;
    static final int ROWS = 9;

    final Action action;
    final int title;
    private final String[] dots = new String[ROWS];

    FacePreset(Action action, int title, String leftEye, String rightEye, String mouth) {
        this.action = action;
        this.title = title;
        String[] left = leftEye.split("/");
        String[] right = rightEye.split("/");
        String[] mouthRows = mouth.split("/");
        String blank = "...............";
        dots[0] = blank;
        dots[4] = blank;
        dots[8] = blank;
        for (int i = 0; i < 3; i++) {
            dots[i + 1] = ".." + left[i] + "....." + right[i] + "..";
            dots[i + 5] = "...." + mouthRows[i] + "....";
        }
    }

    boolean isLit(int row, int column) {
        return dots[row].charAt(column) == '#';
    }

    static FacePreset forAction(Action action) {
        for (FacePreset preset : values()) {
            if (preset.action == action) {
                return preset;
            }
        }
        throw new IllegalArgumentException("Not a face preset: " + action);
    }
}
