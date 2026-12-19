package io.github.izakyl.folkways.core.leisure.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.After;
import org.junit.Test;

public final class LeisureServiceTest {

    private static final ResourceLocation TEA_HOUSE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "tea_house");
    private static final UUID VENUE = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @After
    public void reset() {
        LeisureServices.clear();
    }

    @Test
    public void bundledRegistryStartsEmptyWithoutPlaceholderServices() {
        assertTrue(LeisureServices.all().isEmpty());
        assertFalse(LeisureServices.of(TEA_HOUSE).isPresent());
        assertEquals(0, LeisureServices.all().size());
    }

    @Test
    public void registeredServiceIsLookedUpByFamilyAndCleared() {
        LeisureService service = new LeisureService() {
            @Override
            public ResourceLocation family() {
                return TEA_HOUSE;
            }

            @Override
            public String name() {
                return "test.leisure.service.tea";
            }

            @Override
            public boolean offered(UUID venue) {
                return VENUE.equals(venue);
            }
        };
        LeisureServices.register(service);

        assertEquals(1, LeisureServices.all().size());
        assertTrue(LeisureServices.of(TEA_HOUSE).isPresent());
        assertTrue(LeisureServices.of(TEA_HOUSE).orElseThrow().offered(VENUE));
        assertFalse(LeisureServices.of(TEA_HOUSE).orElseThrow().offered(UUID.randomUUID()));
        assertFalse(LeisureServices.of(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "theatre")).isPresent());

        LeisureServices.clear();
        assertTrue(LeisureServices.all().isEmpty());
        assertFalse(LeisureServices.of(TEA_HOUSE).isPresent());
    }

    @Test
    public void duplicateFamilyAndBlankNameAreRejected() {
        LeisureServices.register(new LeisureService() {
            @Override
            public ResourceLocation family() {
                return TEA_HOUSE;
            }

            @Override
            public String name() {
                return "test.leisure.service.tea";
            }

            @Override
            public boolean offered(UUID venue) {
                return false;
            }
        });
        assertThrows(IllegalArgumentException.class, () -> LeisureServices.register(new LeisureService() {
            @Override
            public ResourceLocation family() {
                return TEA_HOUSE;
            }

            @Override
            public String name() {
                return "test.leisure.service.tea_again";
            }

            @Override
            public boolean offered(UUID venue) {
                return false;
            }
        }));
        assertThrows(IllegalArgumentException.class, () -> LeisureServices.register(new LeisureService() {
            @Override
            public ResourceLocation family() {
                return ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "theatre");
            }

            @Override
            public String name() {
                return "  ";
            }

            @Override
            public boolean offered(UUID venue) {
                return false;
            }
        }));
        assertThrows(NullPointerException.class, () -> LeisureServices.register(null));
    }
}
