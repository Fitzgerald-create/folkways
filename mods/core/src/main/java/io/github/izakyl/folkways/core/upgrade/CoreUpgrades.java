package io.github.izakyl.folkways.core.upgrade;

import io.github.izakyl.folkways.core.base.persist.upgrade.Upgrades;

public final class CoreUpgrades {
    private CoreUpgrades() {
    }

    public static void register() {
        Upgrades.part("core/claims", new V2_Claims());
        V3_Namespaces.register();
        V5_Namespaces.register();
        V6_BuildNamespaces.register();
        Upgrades.part("core/card_sides", new V6_CardSides());
        Upgrades.part("core/seat_stance", new V5_SeatStance());
        Upgrades.part("core/facilities", new V5_Facilities());
        Upgrades.part("core/comfort_fields", new V7_ComfortFields());
        Upgrades.part("core/zone_parcels", new V9_ZoneParcels());
        Upgrades.part("core/seat_posts", new V34_SeatPosts());
        Upgrades.part("core/vehicle_seats", new V34_VehicleSeats());
        Upgrades.part("core/resident_settings", new V35_ResidentSettings());
        Upgrades.part("core/work_rules", new V35_WorkRules());
        Upgrades.part("core/house_freezes", new V24_HouseFreezes());
        Upgrades.part("core/path_radii", new V25_PathRadii());
        Upgrades.part("core/street_routes", new V26_StreetRoutes());
        Upgrades.part("core/resident_preferences", new V27_ResidentPreferences());
        Upgrades.part("core/facility_memory", new V28_FacilityMemory());
        Upgrades.part("core/subdistrict_marks", new V29_SubdistrictMarks());
        Upgrades.part("core/road_marks", new V30_RoadMarks());
        Upgrades.part("core/road_grades", new V31_RoadGrades());
        Upgrades.part("core/profile_duty", new V32_ProfileDuty());
    }
}
