package io.github.izakyl.folkways.core.social.api;

import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/** One existing conversation event, evaluated on demand on the server thread. */
public record SocialContext(ServerLevel level, Colony colony, UUID speaker, UUID listener, long now) {

    public SocialContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(listener, "listener");
    }
}
