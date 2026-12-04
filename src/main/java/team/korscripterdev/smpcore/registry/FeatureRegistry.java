package team.korscripterdev.smpcore.registry;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Central list of every feature SMPCore declares. Features can be switched off individually in
 * features.yml; a feature is active only while its module is enabled and it is not switched off.
 */
public final class FeatureRegistry {

    private final Map<String, FeatureDefinition> features = new LinkedHashMap<>();
    private final Set<String> disabled = ConcurrentHashMap.newKeySet();
    private volatile Predicate<String> moduleEnabled = module -> true;

    public synchronized void register(FeatureDefinition feature) {
        FeatureDefinition existing = features.putIfAbsent(feature.id(), feature);
        if (existing != null) {
            throw new IllegalStateException("Feature " + feature.id() + " is declared twice");
        }
    }

    public void bindModuleState(Predicate<String> moduleEnabled) {
        this.moduleEnabled = moduleEnabled;
    }

    public void setDisabled(Collection<String> ids) {
        disabled.clear();
        disabled.addAll(ids);
    }

    public Set<String> disabledIds() {
        return Collections.unmodifiableSet(disabled);
    }

    public FeatureDefinition get(String id) {
        return features.get(id);
    }

    public boolean exists(String id) {
        return features.containsKey(id);
    }

    public boolean isActive(String id) {
        if (id == null || id.isEmpty()) {
            return true;
        }
        FeatureDefinition feature = features.get(id);
        return feature != null && !disabled.contains(id) && moduleEnabled.test(feature.module());
    }

    public synchronized List<FeatureDefinition> all() {
        return List.copyOf(features.values());
    }

    public synchronized List<FeatureDefinition> byModule(String module) {
        return features.values().stream().filter(f -> f.module().equals(module)).toList();
    }

    public synchronized Map<String, Integer> countByModule() {
        Map<String, Integer> counts = new TreeMap<>();
        for (FeatureDefinition feature : features.values()) {
            counts.merge(feature.module(), 1, Integer::sum);
        }
        return counts;
    }

    public synchronized Map<Verification, Integer> countByVerification() {
        Map<Verification, Integer> counts = new TreeMap<>();
        for (Verification v : Verification.values()) {
            counts.put(v, 0);
        }
        for (FeatureDefinition feature : features.values()) {
            counts.merge(feature.verification(), 1, Integer::sum);
        }
        return counts;
    }
}
