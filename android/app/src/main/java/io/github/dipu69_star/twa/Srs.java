package io.github.dipu69_star.twa;

/**
 * SM-2-lite spaced-repetition scheduling. Pure static math with no Android
 * dependencies so it can be unit-tested on a plain JVM.
 *
 * Grades: AGAIN / HARD / GOOD / EASY.
 *  - Again: interval 0 (due again today), ease −0.20 (floor 1.3), reps reset to 0.
 *  - Hard:  interval max(1, round(interval × 1.2)) (first time 1), ease −0.15, reps kept.
 *  - Good:  reps 0 → 1 day, reps 1 → 3 days, else round(interval × ease); reps +1.
 *  - Easy:  first time 4 days, else round(interval × ease × 1.3); ease +0.15; reps +1.
 * State: 1 = learning (has a progress row), 2 = known (reps ≥ 3).
 */
public class Srs {
    public static final int AGAIN = 0;
    public static final int HARD = 1;
    public static final int GOOD = 2;
    public static final int EASY = 3;

    public static final double DEFAULT_EASE = 2.5;
    public static final double MIN_EASE = 1.3;

    public static class Result {
        public double ease;
        public int interval; // days until due again (0 = today)
        public int reps;
        public int state;
    }

    public static Result next(double ease, int interval, int reps, int grade) {
        Result r = new Result();
        switch (grade) {
            case AGAIN:
                r.ease = Math.max(MIN_EASE, ease - 0.20);
                r.interval = 0;
                r.reps = 0;
                break;
            case HARD:
                r.ease = Math.max(MIN_EASE, ease - 0.15);
                r.interval = Math.max(1, (int) Math.round(interval * 1.2));
                r.reps = reps;
                break;
            case EASY:
                r.ease = ease + 0.15;
                if (reps <= 0) r.interval = 4;
                else r.interval = Math.max(1, (int) Math.round(interval * ease * 1.3));
                r.reps = reps + 1;
                break;
            case GOOD:
            default:
                r.ease = ease;
                if (reps <= 0) r.interval = 1;
                else if (reps == 1) r.interval = 3;
                else r.interval = Math.max(1, (int) Math.round(interval * ease));
                r.reps = reps + 1;
                break;
        }
        r.state = r.reps >= 3 ? 2 : 1;
        return r;
    }
}
