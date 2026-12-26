package app.robotremote;

import java.util.ArrayList;
import java.util.List;

import static app.robotremote.RobotProtocol.Action;
import static app.robotremote.RobotProtocol.Action.*;

/** Each entry starts on a musical accent. Leave a rest before the next accent. */
enum Dance {
    DISCO(R.id.dance_disco, R.string.dance_disco, R.raw.dance_disco, "🎧",
            1000, 500,
            FACE_AMUSED, LEFT, RIGHT, OPEN,
            RIGHT, LEFT, CLOSE, FACE_SURPRISED,
            RAISE, LEFT, RIGHT, LOWER,
            OPEN, CLOSE, FACE_AMUSED, FACE_SMILE),
    MARCH(R.id.dance_march, R.string.dance_march, R.raw.dance_march, "🥁",
            600, 300,
            FACE_SMILE, FORWARD, STOP, REVERSE, OPEN, OPEN, RAISE, STOP,
            FORWARD, STOP, REVERSE, STOP, CLOSE, CLOSE, LOWER, STOP,
            FACE_AMUSED, LEFT, LEFT, STOP, RIGHT, RIGHT, STOP, STOP,
            FORWARD, REVERSE, FORWARD, REVERSE, RAISE, LOWER, FACE_SMILE, STOP),
    WALTZ(R.id.dance_waltz, R.string.dance_waltz, R.raw.dance_space, "🪐",
            1500, 1000,
            FACE_SURPRISED, OPEN, LEFT, RIGHT,
            RAISE, RIGHT, LEFT, LOWER,
            LEFT, RIGHT, CLOSE, FACE_SMILE);

    final int id;
    final int title;
    final int music;
    final String icon;
    final List<RobotProgram.Step> steps = new ArrayList<>();

    Dance(int id, int title, int music, String icon, int interval, int hold, Action... actions) {
        this.id = id;
        this.title = title;
        this.music = music;
        this.icon = icon;
        for (Action action : actions) {
            if (action == STOP || action.isFace()) {
                steps.add(new RobotProgram.Step(action, interval));
            } else {
                steps.add(new RobotProgram.Step(action, hold));
                steps.add(new RobotProgram.Step(STOP, interval - hold));
            }
        }
    }
}
