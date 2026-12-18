package io.github.izakyl.folkways.core.handling.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class HandlingApiTest {

    private static final ResourceLocation COW = ResourceLocation.withDefaultNamespace("cow");

    private static final PenRef PEN = new PenRef(UUID.randomUUID(), "pen_east", ParcelRoles.PEN);

    private static final class Facts implements PenFacts {

        PenFunction function = PenFunction.ORDINARY;

        Set<ResourceLocation> species = Set.of(COW);

        int capacity = 2;

        int occupancy = 0;

        boolean reachable = true;

        @Override
        public PenFunction function(PenRef pen) {
            return function;
        }

        @Override
        public Set<ResourceLocation> species(PenRef pen) {
            return species;
        }

        @Override
        public int capacity(PenRef pen) {
            return capacity;
        }

        @Override
        public int occupancy(PenRef pen) {
            return occupancy;
        }

        @Override
        public boolean reachable(PenRef pen) {
            return reachable;
        }
    }

    @Test
    public void penRefNamesZoneParcelAndRole() {
        assertEquals(PEN.zone(), PEN.zone());
        assertEquals("pen_east", PEN.parcel());
        assertEquals(ParcelRoles.PEN, PEN.role());
        assertTrue("a pen role is a pen", PEN.isPen());
        assertFalse("a shelter role is no pen",
            new PenRef(PEN.zone(), "shed", ParcelRoles.SHELTER).isPen());
    }

    @Test
    public void checkRefusesInOrderFunctionSpeciesCapacityThenReach() {
        PenRequirement cow = PenRequirement.of(COW, PenFunction.ORDINARY);
        Facts facts = new Facts();
        assertEquals(new PenCheck.Accepted(PEN), PenCheck.check(PEN, cow, facts));

        PenRef notPen = new PenRef(PEN.zone(), "shed", ParcelRoles.SHELTER);
        assertEquals(new PenCheck.Refused(HandlingRefusal.NOT_A_PEN), PenCheck.check(notPen, cow, facts));

        facts.function = PenFunction.NURSERY;
        assertEquals(new PenCheck.Refused(HandlingRefusal.WRONG_PEN_FUNCTION), PenCheck.check(PEN, cow, facts));
        facts.function = PenFunction.ORDINARY;

        facts.species = Set.of(ResourceLocation.withDefaultNamespace("sheep"));
        assertEquals(new PenCheck.Refused(HandlingRefusal.SPECIES_NOT_ALLOWED), PenCheck.check(PEN, cow, facts));
        facts.species = Set.of(COW);

        facts.occupancy = 2;
        facts.reachable = false;
        assertEquals("capacity is tested before reach", new PenCheck.Refused(HandlingRefusal.PEN_FULL),
            PenCheck.check(PEN, cow, facts));
        facts.occupancy = 1;
        assertEquals(new PenCheck.Refused(HandlingRefusal.UNREACHABLE), PenCheck.check(PEN, cow, facts));
        facts.reachable = true;
        assertEquals(new PenCheck.Accepted(PEN), PenCheck.check(PEN, cow, facts));

        facts.occupancy = 1;
        assertEquals("a request of two needs two free places", new PenCheck.Refused(HandlingRefusal.PEN_FULL),
            PenCheck.check(PEN, new PenRequirement(COW, PenFunction.ORDINARY, 2), facts));
        facts.occupancy = 0;
        assertEquals(new PenCheck.Accepted(PEN), PenCheck.check(PEN, new PenRequirement(COW, PenFunction.ORDINARY, 2), facts));
    }

    @Test
    public void handlingRefusalsCarryShortfallLastingAndTranslations() {
        assertEquals(RefusalKind.Shortfall.NO_ROOM, HandlingRefusal.PEN_FULL.shortfall());
        assertEquals(RefusalKind.Shortfall.NO_ROOM, HandlingRefusal.NO_ROOM.shortfall());
        assertEquals(RefusalKind.Shortfall.NONE, HandlingRefusal.STUCK.shortfall());
        assertTrue("a full pen stays full until changed", HandlingRefusal.PEN_FULL.lasting());
        assertTrue("an unreachable pen stays so until changed", HandlingRefusal.UNREACHABLE.lasting());
        assertFalse("a gone animal is retried by the next plan", HandlingRefusal.ANIMAL_GONE.lasting());
        assertFalse("a player handling an animal passes", HandlingRefusal.PLAYER_HANDLING.lasting());
        assertEquals("folkways.refusal.handling.not_a_pen", HandlingRefusal.NOT_A_PEN.translationKey());
        assertEquals("folkways.refusal.handling.passes_no_door", HandlingRefusal.PASSES_NO_DOOR.translationKey());
    }

    @Test
    public void defaultHandlingCarriesWhatFitsAndLeadsOtherwise() {
        AnimalHandling handling = new AnimalHandling() {

            @Override
            public HandlingMode mode(net.minecraft.world.entity.Entity animal) {
                return HandlingMode.CARRY;
            }

            @Override
            public double size(net.minecraft.world.entity.Entity animal) {
                return 0.5D;
            }

            @Override
            public double carryLimit() {
                return 0.75D;
            }
        };
        assertTrue(handling.canCarry(null));
        assertFalse(handling.canLead(null));
        assertTrue(handling.carryable(null));
        assertTrue("passing a door is allowed unless refused", handling.passesDoor(null));
        assertEquals(0, handling.startleTicks(null));
        assertTrue(handling.tool(null).isEmpty());
        assertEquals(HandlingMode.NONE, AnimalHandlings.NONE.mode(null));
        assertFalse(AnimalHandlings.NONE.carryable(null));
        assertEquals(0.75D, handling.carryLimit(), 0.0D);
    }
}
