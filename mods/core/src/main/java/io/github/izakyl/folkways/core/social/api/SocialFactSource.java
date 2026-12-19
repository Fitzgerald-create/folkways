package io.github.izakyl.folkways.core.social.api;

import java.util.List;

/** Publishes work, facility or living-condition facts on demand or on real events; never invents missing facts. */
@FunctionalInterface
public interface SocialFactSource {

    List<SocialFact> facts(SocialContext context);
}
