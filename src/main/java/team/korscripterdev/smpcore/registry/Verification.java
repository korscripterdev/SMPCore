package team.korscripterdev.smpcore.registry;

/**
 * How far a feature has been checked. Only {@link #SERVER_TESTED} counts as verified;
 * unit tests cover logic, not behaviour on a running server.
 */
public enum Verification {
    UNTESTED,
    UNIT_TESTED,
    SERVER_TESTED
}
