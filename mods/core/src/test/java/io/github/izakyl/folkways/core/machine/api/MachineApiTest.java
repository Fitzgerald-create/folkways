package io.github.izakyl.folkways.core.machine.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public final class MachineApiTest {

    private static final ResourceLocation VANILLA = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "vanilla");
    private static final ResourceLocation CREATE = ResourceLocation.fromNamespaceAndPath("folkways_core", "create");
    private static final ResourceLocation PROBE = ResourceLocation.fromNamespaceAndPath("folkways_test", "probe");

    @BeforeClass
    public static void bootstrap() {
        MachineTestSupport.bootstrap();
    }

    @AfterClass
    public static void reset() {
        MachineRules.reload(MachineTestSupport.manager(Map.of()));
    }

    private static MachineRule parse(String json) {
        return MachineRules.parse("folkways_test:probe.json", MachineTestSupport.json(json));
    }

    private static void rejects(String json) {
        assertThrows("should reject " + json, IllegalArgumentException.class, () -> parse(json));
    }

    private static void close(double expected, double actual, String what) {
        assertEquals(what, expected, actual, 1.0E-9D);
    }

    @Test
    public void worksNameEveryBasicJobAndCarryTranslationKeys() {
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "till"), MachineWork.TILL.id());
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "plant"), MachineWork.PLANT.id());
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "harvest"), MachineWork.HARVEST.id());
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "fell"), MachineWork.FELL.id());
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "mine"), MachineWork.MINE.id());
        assertEquals(ResourceLocation.fromNamespaceAndPath("folkways_core", "haul"), MachineWork.HAUL.id());
        assertEquals("folkways.machine.work.folkways_core.till", MachineWork.TILL.translationKey());
        assertEquals("folkways.machine.work.folkways_core.mine", MachineWork.MINE.translationKey());
        assertThrows(NullPointerException.class, () -> new MachineWork(null));
        assertThrows(NullPointerException.class, () -> MachineWork.of((String) null));
        assertEquals(MachineWork.TILL, MachineWork.of("folkways_core:till"));
    }

    @Test
    public void indicatorsAddUpAndBecomeBuildingMetrics() {
        MachineIndicators first = new MachineIndicators(1.0D, 0.5D, 2.0D, 0.75D);
        MachineIndicators second = new MachineIndicators(0.5D, 0.5D, 0.0D, 0.25D);
        assertEquals(new MachineIndicators(1.5D, 1.0D, 2.0D, 1.0D), first.plus(second));
        assertEquals(MachineIndicators.ZERO, MachineIndicators.ZERO.plus(MachineIndicators.ZERO));

        Map<String, Double> values = first.asMap();
        assertEquals(Set.of(MachineIndicators.METRIC_POWER, MachineIndicators.METRIC_TRANSMISSION,
            MachineIndicators.METRIC_ACTUATORS, MachineIndicators.METRIC_WORK_AREA), values.keySet());
        close(1.0D, values.get(MachineIndicators.METRIC_POWER), "power is reported");
        close(0.5D, values.get(MachineIndicators.METRIC_TRANSMISSION), "transmission is reported");
        close(2.0D, values.get(MachineIndicators.METRIC_ACTUATORS), "actuators are reported");
        close(0.75D, values.get(MachineIndicators.METRIC_WORK_AREA), "work area is reported");

        BuildingMetrics metrics = first.toMetrics(3);
        assertEquals(Set.of(MachineIndicators.METRIC_POWER, MachineIndicators.METRIC_TRANSMISSION,
            MachineIndicators.METRIC_ACTUATORS, MachineIndicators.METRIC_WORK_AREA), metrics.all().keySet());
        close(1.0D, metrics.of(MachineIndicators.METRIC_POWER).orElseThrow().value(), "power metric value");
        assertEquals(3, metrics.of(MachineIndicators.METRIC_POWER).orElseThrow().samples());
        close(2.0D, metrics.of(MachineIndicators.METRIC_ACTUATORS).orElseThrow().value(), "actuator metric value");
        assertEquals("machine_power", MachineIndicators.METRIC_POWER);
        assertEquals("machine_transmission", MachineIndicators.METRIC_TRANSMISSION);
        assertEquals("machine_actuators", MachineIndicators.METRIC_ACTUATORS);
        assertEquals("machine_work_area", MachineIndicators.METRIC_WORK_AREA);

        assertThrows(IllegalArgumentException.class, () -> new MachineIndicators(-1.0D, 0.0D, 0.0D, 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new MachineIndicators(0.0D, Double.NaN, 0.0D, 0.0D));
        assertThrows(IllegalArgumentException.class, () -> new MachineIndicators(0.0D, 0.0D, -0.5D, 0.0D));
        assertThrows(IllegalArgumentException.class,
            () -> new MachineIndicators(0.0D, 0.0D, 0.0D, Double.POSITIVE_INFINITY));
    }

    @Test
    public void statusMergesCapabilitiesConsumablesAndMaintenance() {
        ResourceLocation fuel = ResourceLocation.fromNamespaceAndPath("folkways_core", "fuel");
        ResourceLocation wear = ResourceLocation.fromNamespaceAndPath("folkways_core", "wear");
        Consumable empty = new Consumable(fuel, 0.0D, 10.0D);
        assertTrue(empty.empty());
        close(0.0D, empty.fraction(), "empty consumable has no fill");
        Consumable half = new Consumable(fuel, 5.0D, 10.0D);
        assertFalse(half.empty());
        close(0.5D, half.fraction(), "half a tank reads as half");
        close(0.0D, new Consumable(fuel, 0.0D, 0.0D).fraction(), "a zero capacity holds nothing");
        assertEquals("folkways.machine.consumable.folkways_core.fuel", half.translationKey());
        assertThrows(IllegalArgumentException.class, () -> new Consumable(fuel, -1.0D, 10.0D));
        assertThrows(IllegalArgumentException.class, () -> new Consumable(fuel, 1.0D, -10.0D));
        assertThrows(NullPointerException.class, () -> new Consumable(null, 1.0D, 10.0D));

        Maintenance fresh = new Maintenance(wear, 10.0D, 10.0D, false);
        close(1.0D, fresh.fraction(), "a fresh machine reads as whole");
        Maintenance due = new Maintenance(wear, 1.0D, 4.0D, true);
        close(0.25D, due.fraction(), "a worn machine reads its share");
        close(0.0D, new Maintenance(wear, 0.0D, 0.0D, true).fraction(), "untracked condition reads zero");
        assertEquals("folkways.machine.maintenance.folkways_core.wear", due.translationKey());
        assertThrows(IllegalArgumentException.class, () -> new Maintenance(wear, -1.0D, 4.0D, false));
        assertThrows(IllegalArgumentException.class, () -> new Maintenance(wear, 1.0D, -4.0D, false));
        assertThrows(NullPointerException.class, () -> new Maintenance(null, 1.0D, 4.0D, false));

        MachineStatus status = new MachineStatus(Set.of(MachineWork.TILL), 2.0D, 4.0D, List.of(half), List.of(due));
        assertTrue(status.powered());
        assertTrue(status.maintenanceDue());
        MachineStatus emptyStatus = MachineStatus.empty();
        assertFalse(emptyStatus.powered());
        assertFalse(emptyStatus.maintenanceDue());
        assertEquals(MachineStatus.empty(), emptyStatus.plus(MachineStatus.empty()));

        MachineStatus merged = status.plus(new MachineStatus(Set.of(MachineWork.FELL), 1.0D, 2.0D,
            List.of(new Consumable(fuel, 1.0D, 2.0D)), List.of(fresh)));
        assertEquals(Set.of(MachineWork.TILL, MachineWork.FELL), merged.capabilities());
        close(3.0D, merged.power(), "power sums");
        close(6.0D, merged.powerCapacity(), "capacity sums");
        assertEquals(2, merged.consumables().size());
        assertEquals(2, merged.maintenance().size());
        assertTrue(merged.maintenanceDue());
        assertThrows(UnsupportedOperationException.class, () -> merged.capabilities().add(MachineWork.MINE));

        MachineStatus expanded = emptyStatus.withCapabilities(List.of(MachineWork.MINE, MachineWork.MINE));
        assertEquals(Set.of(MachineWork.MINE), expanded.capabilities());
        close(0.0D, expanded.power(), "capabilities alone add no power");
        assertThrows(IllegalArgumentException.class,
            () -> new MachineStatus(Set.of(), -1.0D, 0.0D, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
            () -> new MachineStatus(Set.of(), 0.0D, Double.NaN, List.of(), List.of()));
        assertThrows(NullPointerException.class,
            () -> new MachineStatus(null, 0.0D, 0.0D, List.of(), List.of()));
    }

    @Test
    public void rulesParseAndValidateEveryField() {
        MachineRule rule = parse("""
            {"schema_version": 1, "provider": "folkways_test:probe", "enabled": false, "automation": true,
             "work_area_reach": 3, "weights": {"power": 0.5, "transmission": 1.5, "actuators": 2.0, "work_area": 0.25}}
            """);
        assertEquals(PROBE, rule.provider());
        assertFalse(rule.enabled());
        assertTrue(rule.automation());
        assertEquals(3, rule.workAreaReach());
        close(0.5D, rule.powerWeight(), "power weight");
        close(1.5D, rule.transmissionWeight(), "transmission weight");
        close(2.0D, rule.actuatorWeight(), "actuator weight");
        close(0.25D, rule.workAreaWeight(), "work area weight");

        MachineRule defaults = parse("{\"provider\": \"folkways_test:probe\"}");
        assertEquals(MachineRule.defaults(PROBE), defaults);
        assertTrue(defaults.enabled());
        assertFalse(defaults.automation());
        assertEquals(1, defaults.workAreaReach());
        close(1.0D, defaults.powerWeight(), "default power weight");
        assertEquals(MachineRule.MAX_WORK_AREA_REACH, 16);
        assertThrows(IllegalArgumentException.class,
            () -> new MachineRule(PROBE, true, false, 17, 1.0D, 1.0D, 1.0D, 1.0D));
        assertThrows(IllegalArgumentException.class,
            () -> new MachineRule(PROBE, true, false, -1, 1.0D, 1.0D, 1.0D, 1.0D));
        assertThrows(IllegalArgumentException.class,
            () -> new MachineRule(PROBE, true, false, 1, -1.0D, 1.0D, 1.0D, 1.0D));
        assertThrows(IllegalArgumentException.class,
            () -> new MachineRule(PROBE, true, false, 1, 1.0D, Double.NaN, 1.0D, 1.0D));

        rejects("{}");
        rejects("{\"provider\": \"folkways_test:probe\", \"schema_version\": 2}");
        rejects("{\"provider\": \"folkways_test:probe\", \"schema_version\": 1.5}");
        rejects("{\"provider\": \"folkways_test:probe\", \"work_area_reach\": 1.5}");
        rejects("{\"provider\": \"folkways_test:probe\", \"work_area_reach\": 17}");
        rejects("{\"provider\": \"folkways_test:probe\", \"work_area_reach\": -1}");
        rejects("{\"provider\": \"folkways_test:probe\", \"work_area_reach\": 1, \"extra\": 1}");
        rejects("{\"provider\": \"folkways_test:probe\", \"enabled\": \"yes\"}");
        rejects("{\"provider\": \"folkways_test:probe\", \"automation\": 1}");
        rejects("{\"provider\": \"\"}");
        rejects("{\"provider\": 7}");
        rejects("{\"provider\": \"folkways_test:probe\", \"weights\": []}");
        rejects("{\"provider\": \"folkways_test:probe\", \"weights\": {\"power\": 1.0, \"extra\": 1.0}}");
        rejects("{\"provider\": \"folkways_test:probe\", \"weights\": {\"power\": -1.0}}");
        rejects("{\"provider\": \"folkways_test:probe\", \"weights\": {\"power\": \"1.0\"}}");
    }

    @Test
    public void rulesLoadFromDataPacksAndSkipInvalidFiles() {
        MachineRules.reload(MachineTestSupport.manager(Map.of(
            "folkways_test:folkways/machine/probe.json", """
                {"schema_version": 1, "provider": "folkways_test:probe", "enabled": false, "automation": true,
                 "work_area_reach": 2, "weights": {"power": 0.5}}
                """,
            "folkways_test:folkways/machine/zduplicate.json", """
                {"provider": "folkways_test:probe"}
                """,
            "folkways_test:folkways/machine/other.json", """
                {"provider": "folkways_test:other", "weights": {"work_area": 0.25}}
                """,
            "folkways_test:folkways/machine/bad.json", """
                {"provider": "folkways_test:bad", "work_area_reach": 99}
                """)));
        MachineRule probe = MachineRules.of(PROBE).orElseThrow();
        assertEquals(2, probe.workAreaReach());
        assertFalse(probe.enabled());
        assertTrue(probe.automation());
        close(0.5D, probe.powerWeight(), "configured power weight");
        close(1.0D, probe.transmissionWeight(), "omitted weight keeps its default");
        assertFalse(MachineRules.enabled(PROBE));
        assertTrue(MachineRules.automation(PROBE));
        assertTrue(MachineRules.enabled(CREATE));
        assertFalse(MachineRules.automation(CREATE));
        MachineRule other = MachineRules.rule(ResourceLocation.fromNamespaceAndPath("folkways_test", "other"));
        close(0.25D, other.workAreaWeight(), "work area weight is read");
        assertEquals(MachineRule.defaults(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing")),
            MachineRules.rule(ResourceLocation.fromNamespaceAndPath("folkways_test", "missing")));
        assertTrue(MachineRules.of(ResourceLocation.fromNamespaceAndPath("folkways_test", "bad")).isEmpty());
        assertEquals(2, MachineRules.diagnostics().size());
        assertTrue(MachineRules.diagnostics().stream().allMatch(diagnostic ->
            diagnostic.code().equals("invalid_machine_rule") && !diagnostic.message().isBlank()));

        MachineRules.reload(MachineTestSupport.manager(Map.of()));
        assertTrue(MachineRules.of(PROBE).isEmpty());
        assertTrue(MachineRules.enabled(PROBE));
        assertFalse(MachineRules.automation(PROBE));
        assertTrue(MachineRules.diagnostics().isEmpty());
    }

    @Test
    public void shippingRulesStayInTheirSupportedRange() {
        MachineRules.reload(MachineTestSupport.manager(Map.of(
            "folkways_vanilla:folkways/machine/vanilla.json", """
                {"schema_version": 1, "provider": "folkways_vanilla:vanilla", "enabled": true,
                 "automation": false, "work_area_reach": 1,
                 "weights": {"power": 0.5, "transmission": 0.5, "actuators": 0.5, "work_area": 0.25}}
                """,
            "folkways_core:folkways/machine/create.json", """
                {"schema_version": 1, "provider": "folkways_core:create", "enabled": true,
                 "automation": true, "work_area_reach": 1,
                 "weights": {"power": 1.0, "transmission": 1.0, "actuators": 1.0, "work_area": 0.25}}
                """)));
        MachineRule vanilla = MachineRules.of(VANILLA).orElseThrow();
        MachineRule create = MachineRules.of(CREATE).orElseThrow();
        assertTrue(vanilla.enabled());
        assertFalse(vanilla.automation());
        assertTrue(create.enabled());
        assertTrue(create.automation());
        assertEquals(1, vanilla.workAreaReach());
        assertEquals(1, create.workAreaReach());
        assertTrue("vanilla base mechanisms count for less than a full machine system",
            vanilla.powerWeight() < create.powerWeight());
        assertTrue(MachineRules.diagnostics().isEmpty());
    }

    @Test
    public void providersRegisterOnceWithStableIdsAndTheApiStaysReadOnly() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_test", "registry_probe");
        WorkProvider provider = new WorkProvider() {
            @Override
            public ResourceLocation id() {
                return id;
            }
        };
        Machines.register(provider);
        try {
            assertTrue(Machines.providers().contains(provider));
            assertSame(provider, Machines.providers().stream().filter(found -> found.id().equals(id))
                .findFirst().orElseThrow());
            assertThrows(IllegalStateException.class, () -> Machines.register(provider));
            assertThrows(NullPointerException.class, () -> Machines.register(null));
            assertThrows(NullPointerException.class, () -> Machines.unregister(null));
        } finally {
            Machines.unregister(id);
        }
        assertFalse(Machines.providers().stream().anyMatch(found -> found.id().equals(id)));
        assertThrows(NullPointerException.class, () -> MachineRules.of(null));
        assertThrows(NullPointerException.class, () -> MachineRules.enabled(null));
        assertThrows(NullPointerException.class, () -> MachineRules.rule(null));
        assertNotNull(MachineIndicators.ZERO);
    }
}
