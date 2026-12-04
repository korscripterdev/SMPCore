package team.korscripterdev.smpcore.core;

/**
 * Scales optional work such as particles and display refresh rates. Never affects data safety or permission checks.
 */
public enum PerformanceMode {
    ECO(0.35, 2.0),
    BALANCED(0.7, 1.0),
    PERFORMANCE(1.0, 0.75),
    CUSTOM(1.0, 1.0);

    private final double effectScale;
    private final double intervalScale;

    PerformanceMode(double effectScale, double intervalScale) {
        this.effectScale = effectScale;
        this.intervalScale = intervalScale;
    }

    /** Multiplier for particle counts and other purely visual work. */
    public double effectScale() {
        return effectScale;
    }

    /** Multiplier for the period of repeating display tasks. */
    public double intervalScale() {
        return intervalScale;
    }
}
