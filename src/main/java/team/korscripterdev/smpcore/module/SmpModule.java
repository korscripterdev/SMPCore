package team.korscripterdev.smpcore.module;

import team.korscripterdev.smpcore.storage.Migration;

import java.util.List;

/**
 * A feature area that can be switched on and off at runtime in modules.yml.
 * Declarations (features, commands, permissions) happen once at startup whether or not the module is enabled,
 * so it can be enabled later without a restart.
 */
public interface SmpModule {

    String id();

    /** Modules that must be enabled for this one to work. */
    default List<String> dependencies() {
        return List.of();
    }

    /** Required modules cannot be disabled. */
    default boolean required() {
        return false;
    }

    default boolean enabledByDefault() {
        return true;
    }

    default List<Migration> migrations() {
        return List.of();
    }

    void declare(Declarations declarations);

    void enable(ModuleContext context) throws Exception;

    /** Called after the module's configuration was re-read and validated. */
    default void reload(ModuleContext context) throws Exception {
    }

    /** Called before the context releases listeners, tasks and services. Save state here. */
    default void disable(ModuleContext context) {
    }
}
