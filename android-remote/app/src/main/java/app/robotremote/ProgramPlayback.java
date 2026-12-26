package app.robotremote;

import java.util.ArrayList;
import java.util.List;

import static app.robotremote.RobotProtocol.Action;

/** Executes a fixed snapshot of the editor, one timed block at a time. */
final class ProgramPlayback {
    interface Output {
        boolean isReady();
        void command(Action action, boolean fast);
        void stop();
    }

    interface Timer {
        void post(Runnable task, int durationMs);
        void remove(Runnable task);
    }

    enum Result { FINISHED, STOPPED, LINK_LOST }

    interface Listener {
        void onBlockStarted(int index, int total);
        void onProgramEnded(Result result);
    }

    private final Output output;
    private final Timer timer;
    private final Listener listener;
    private final Runnable advanceBlock = this::advance;
    private List<RobotProgram.Step> program = List.of();
    private int index;
    private boolean fast;
    private boolean armsReversed;
    private boolean running;

    ProgramPlayback(Output output, Timer timer, Listener listener) {
        this.output = output;
        this.timer = timer;
        this.listener = listener;
    }

    boolean isRunning() {
        return running;
    }

    void start(List<RobotProgram.Step> steps, boolean fast, boolean armsReversed) {
        if (running || steps.isEmpty() || !output.isReady()) {
            return;
        }
        program = new ArrayList<>(steps);
        this.fast = fast;
        this.armsReversed = armsReversed;
        index = 0;
        running = true;
        advance();
    }

    void cancel() {
        finish(Result.STOPPED);
    }

    void connectionLost() {
        finish(Result.LINK_LOST);
    }

    private void advance() {
        if (!running) {
            return;
        }
        if (!output.isReady()) {
            connectionLost();
            return;
        }
        if (index == program.size()) {
            finish(Result.FINISHED);
            return;
        }
        RobotProgram.Step step = program.get(index);
        listener.onBlockStarted(index, program.size());
        index++;
        if (step.action() == Action.STOP) {
            output.stop();
        } else {
            output.command(RobotProtocol.motorAction(step.action(), armsReversed), fast);
        }
        if (running) {
            timer.post(advanceBlock, step.durationMs());
        }
    }

    private void finish(Result result) {
        if (!running) {
            return;
        }
        running = false;
        timer.remove(advanceBlock);
        program = List.of();
        if (result != Result.LINK_LOST && output.isReady()) {
            output.stop();
        }
        if (!output.isReady()) {
            result = Result.LINK_LOST;
        }
        listener.onProgramEnded(result);
    }
}
