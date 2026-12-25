package io.github.izakyl.folkways.core.work.api;

import io.github.izakyl.folkways.core.item.api.ItemSpec;

/**
 * One kind of goods a piece of work takes, how many, and whether the worker must already carry it. When
 * {@code preferPremium} is set, the goods are drawn from stacks carrying the premium quality first, falling back
 * to ordinary stacks when none are available.
 */
public record Need(ItemSpec spec, long count, boolean carried, boolean preferPremium) {

    public Need(ItemSpec spec, long count) {
        this(spec, count, false, false);
    }

    public Need(ItemSpec spec, long count, boolean carried) {
        this(spec, count, carried, false);
    }
}
