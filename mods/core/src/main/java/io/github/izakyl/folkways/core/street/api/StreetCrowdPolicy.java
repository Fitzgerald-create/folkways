package io.github.izakyl.folkways.core.street.api;

import java.util.Locale;
import java.util.Optional;

/** A road's or street district's saved crowd intention: normal density, reduced by the configured ratio, or none. */
public enum StreetCrowdPolicy {
    NORMAL("normal"),
    REDUCED("reduced"),
    NONE("none");

    private final String token;

    StreetCrowdPolicy(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    public String translationKey() {
        return "folkways.street.policy." + token;
    }

    /** Reads a saved or card token; a missing or unknown token leaves the caller at its default of NORMAL. */
    public static Optional<StreetCrowdPolicy> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        int colon = normalized.lastIndexOf(':');
        if (colon >= 0) {
            normalized = normalized.substring(colon + 1);
        }
        for (StreetCrowdPolicy policy : values()) {
            if (policy.token.equals(normalized)) {
                return Optional.of(policy);
            }
        }
        return Optional.empty();
    }
}
