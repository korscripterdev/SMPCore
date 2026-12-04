package team.korscripterdev.smpcore.core;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets modules use each other's services without compile-time cycles. A service disappears when the
 * module that provided it is disabled, so callers must handle {@link Optional#empty()}.
 */
public final class ServiceRegistry {

    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();

    public <T> void register(Class<T> type, T implementation) {
        Object previous = services.putIfAbsent(type, implementation);
        if (previous != null && previous != implementation) {
            throw new IllegalStateException(type.getName() + " is already provided");
        }
    }

    public <T> void unregister(Class<T> type, Object implementation) {
        services.remove(type, implementation);
    }

    public <T> Optional<T> get(Class<T> type) {
        return Optional.ofNullable(type.cast(services.get(type)));
    }
}
