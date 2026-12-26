package app.robotremote;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static app.robotremote.RobotProtocol.Action;

final class RobotProgram {
    static final int MAX_STEPS = 48;
    static final int MIN_DURATION_MS = 150;
    static final int MAX_DURATION_MS = 3_000;
    static final int DURATION_INCREMENT_MS = 50;

    record Step(Action action, int durationMs) {
        Step {
            Objects.requireNonNull(action);
            if (durationMs < MIN_DURATION_MS || durationMs > MAX_DURATION_MS
                    || durationMs % DURATION_INCREMENT_MS != 0) {
                throw new IllegalArgumentException("Invalid block duration: " + durationMs);
            }
        }
    }

    static List<Step> example() {
        return circleAndArms(4, 900, 2_650, 2_600);
    }

    static List<Step> questionAndBow() {
        return List.of(
                new Step(Action.STOP, 1_050),
                new Step(Action.LEFT, 550), new Step(Action.STOP, 750),
                new Step(Action.LEFT, 300), new Step(Action.STOP, 1_050),
                new Step(Action.RIGHT, 1_400), new Step(Action.STOP, 1_100),
                new Step(Action.LEFT, 700), new Step(Action.STOP, 1_050),
                new Step(Action.FORWARD, 300), new Step(Action.STOP, 1_150),
                new Step(Action.REVERSE, 250), new Step(Action.STOP, 1_300),
                new Step(Action.OPEN, 600), new Step(Action.STOP, 1_400),
                new Step(Action.RAISE, 650), new Step(Action.STOP, 700),
                new Step(Action.LOWER, 700), new Step(Action.STOP, 1_450),
                new Step(Action.CLOSE, 600), new Step(Action.STOP, 1_550));
    }

    static boolean isPreviousExample(List<Step> steps, boolean fast) {
        if (fast) {
            return steps.equals(circleAndArms(6, 900, 300))
                    || steps.equals(circleAndArms(4, 900, 2_700))
                    || steps.equals(circleAndArms(4, 900, 2_550))
                    || steps.equals(circleAndArms(4, 900, 2_650))
                    || steps.equals(circleAndArms(4, 900, 2_600))
                    || steps.equals(previousExampleWithLongerThirdStraight());
        }
        return steps.equals(circleAndArms(6, 350, 550));
    }

    private static List<Step> previousExampleWithLongerThirdStraight() {
        List<Step> blocks = new ArrayList<>(example());
        int thirdStraightIndex = 4;
        blocks.set(thirdStraightIndex, new Step(Action.FORWARD, 1_250));
        return blocks;
    }

    private static List<Step> circleAndArms(int segments, int straightMs, int... turnDurationsMs) {
        List<Step> blocks = new ArrayList<>();
        for (int segment = 0; segment < segments; segment++) {
            blocks.add(new Step(Action.FORWARD, straightMs));
            blocks.add(new Step(Action.RIGHT, turnDurationsMs[segment % turnDurationsMs.length]));
        }
        blocks.add(new Step(Action.OPEN, 600));
        blocks.add(new Step(Action.CLOSE, 600));
        return Collections.unmodifiableList(blocks);
    }

    static int dropIndex(int source, int target, boolean after) {
        int insertion = target + (after ? 1 : 0);
        return insertion > source ? insertion - 1 : insertion;
    }

    private RobotProgram() {}
}
