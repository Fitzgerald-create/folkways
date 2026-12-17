package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.util.Optional;
import org.junit.Test;

public final class QualityPropagationTest {

    @Test
    public void policyEnumAndCodecCoverTheReservedNames() {
        assertEquals(QualityPolicy.ALL_ELIGIBLE, QualityPropagation.DEFAULT_POLICY);
        assertEquals("all_eligible", QualityPolicy.ALL_ELIGIBLE.getSerializedName());
        assertEquals("all", QualityPolicy.ALL.getSerializedName());
        assertEquals("majority", QualityPolicy.MAJORITY.getSerializedName());
        assertEquals("any", QualityPolicy.ANY.getSerializedName());
        assertEquals("per_recipe", QualityPolicy.PER_RECIPE.getSerializedName());
        assertEquals("none", QualityPolicy.NONE.getSerializedName());
        assertEquals(6, QualityPolicy.values().length);
        for (QualityPolicy policy : QualityPolicy.values()) {
            var encoded = QualityPolicy.CODEC.encodeStart(JsonOps.INSTANCE, policy).getOrThrow();
            assertEquals(policy, QualityPolicy.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
            assertEquals(policy, QualityPolicy.fromName(policy.getSerializedName()));
        }
        assertTrue(QualityPolicy.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(false)).isError());
        assertThrows(IllegalArgumentException.class, () -> QualityPolicy.fromName("missing"));
    }

    @Test
    public void allEligibleNeedsEveryEligibleInputAndAtLeastOne() {
        assertTrue(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 3, 3, 3, 3));
        assertTrue(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 5, 2, 2, 2));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 3, 3, 2, 2));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 3, 0, 0, 0));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 0, 0, 0, 0));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 2, 2, 0, 0));
    }

    @Test
    public void allPolicyCountsEveryConsumedInput() {
        assertTrue(QualityPropagation.propagates(QualityPolicy.ALL, 3, 2, 2, 3));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL, 3, 2, 2, 2));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ALL, 0, 0, 0, 0));
    }

    @Test
    public void majorityNeedsAStrictMajorityOfEligibleInputs() {
        assertTrue(QualityPropagation.propagates(QualityPolicy.MAJORITY, 3, 3, 2, 2));
        assertTrue(QualityPropagation.propagates(QualityPolicy.MAJORITY, 3, 3, 3, 3));
        assertFalse(QualityPropagation.propagates(QualityPolicy.MAJORITY, 2, 2, 1, 1));
        assertFalse(QualityPropagation.propagates(QualityPolicy.MAJORITY, 4, 4, 2, 2));
        assertFalse(QualityPropagation.propagates(QualityPolicy.MAJORITY, 3, 3, 1, 1));
        assertFalse(QualityPropagation.propagates(QualityPolicy.MAJORITY, 3, 0, 0, 0));
    }

    @Test
    public void anyAndNonePolicies() {
        assertTrue(QualityPropagation.propagates(QualityPolicy.ANY, 3, 3, 1, 1));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ANY, 3, 3, 0, 0));
        assertFalse(QualityPropagation.propagates(QualityPolicy.ANY, 3, 0, 0, 0));
        for (int total = 0; total <= 4; total++) {
            for (int eligible = 0; eligible <= total; eligible++) {
                for (int premium = 0; premium <= eligible; premium++) {
                    assertFalse(QualityPropagation.propagates(QualityPolicy.NONE, total, eligible, premium, premium));
                }
            }
        }
    }

    @Test
    public void perRecipeUsesOnlyAnExplicitNonRecursivePolicy() {
        assertEquals(QualityPolicy.ALL_ELIGIBLE,
            QualityPropagation.effective(QualityPolicy.ALL_ELIGIBLE, Optional.of(QualityPolicy.NONE)));
        assertEquals(QualityPolicy.NONE, QualityPropagation.effective(QualityPolicy.PER_RECIPE, Optional.empty()));
        assertEquals(QualityPolicy.NONE,
            QualityPropagation.effective(QualityPolicy.PER_RECIPE, Optional.of(QualityPolicy.PER_RECIPE)));
        assertEquals(QualityPolicy.ANY,
            QualityPropagation.effective(QualityPolicy.PER_RECIPE, Optional.of(QualityPolicy.ANY)));
        assertFalse(QualityPropagation.propagates(QualityPolicy.PER_RECIPE, 3, 3, 3, 3));
        assertTrue(QualityPropagation.propagates(
            QualityPropagation.effective(QualityPolicy.PER_RECIPE, Optional.of(QualityPolicy.ALL)), 3, 3, 3, 3));
    }

    @Test
    public void invalidCountsAreRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, -1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
            () -> QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 2, 3, 0, 0));
        assertThrows(IllegalArgumentException.class,
            () -> QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 2, 1, 2, 0));
        assertThrows(IllegalArgumentException.class,
            () -> QualityPropagation.propagates(QualityPolicy.ALL_ELIGIBLE, 2, 1, 1, 3));
    }
}
