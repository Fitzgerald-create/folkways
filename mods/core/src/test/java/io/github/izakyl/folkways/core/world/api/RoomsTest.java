package io.github.izakyl.folkways.core.world.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class RoomsTest {
    @BeforeClass
    @SuppressWarnings("deprecation")
    public static void bootstrap() {
        // Fields touches EntityType during class initialization, which reads NeoForge feature flags.
        LoadingModList.of(List.of(), List.of(), List.of(), new ArrayList<>(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void grades() {
        assertEquals(3, HousingRooms.grade(4, 3, 2, true, false));
        assertEquals(1, HousingRooms.grade(4, 4, 0, true, false));
        assertEquals(1, HousingRooms.grade(4, 4, 4, true, true));
        assertEquals(0, HousingRooms.grade(4, 4, 4, false, false));
    }

    @Test
    public void tierNamesAndHomeMood() {
        var tiers = List.of(HousingRooms.Grade.NOT_A_ROOM, HousingRooms.Grade.MODEST,
            HousingRooms.Grade.DECENT, HousingRooms.Grade.FINE, HousingRooms.Grade.SPLENDID);
        int[] mood = {-6, 0, 3, 6, 10};
        String[] names = {"not_a_room", "modest", "decent", "fine", "splendid"};
        for (int i = 0; i < tiers.size(); i++) {
            var grade = tiers.get(i);
            assertEquals(i, grade.tier);
            assertEquals(mood[i], grade.mood);
            assertEquals(grade, HousingRooms.Grade.ofTier(i));
            assertEquals("folkways.housing." + names[i], ((TranslatableContents) grade.title().getContents()).getKey());
        }
    }

    @Test
    public void gradeLevelsMapToThree() {
        assertEquals(0, HousingRooms.Grade.PENDING.level());
        assertEquals(0, HousingRooms.Grade.NOT_A_ROOM.level());
        assertEquals(0, HousingRooms.Grade.MODEST.level());
        assertEquals(1, HousingRooms.Grade.DECENT.level());
        assertEquals(1, HousingRooms.Grade.FINE.level());
        assertEquals(2, HousingRooms.Grade.SPLENDID.level());
    }

    @Test
    public void nextLevelTierFollowsTheMapping() {
        assertEquals(2, HousingRooms.nextLevelTier(0).orElseThrow());
        assertEquals(2, HousingRooms.nextLevelTier(1).orElseThrow());
        assertEquals(4, HousingRooms.nextLevelTier(2).orElseThrow());
        assertEquals(4, HousingRooms.nextLevelTier(3).orElseThrow());
        assertTrue(HousingRooms.nextLevelTier(4).isEmpty());
    }

    @Test
    public void shortfallsNameOnlyWhatMustRise() {
        java.util.Map<String, Integer> empty = linked(0, 0, 0, 0, 0, 0);
        var all = HousingRooms.shortfalls(empty, 2);
        assertEquals(6, all.size());
        for (var gap : all) {
            assertEquals(0, gap.current());
            assertEquals(2, gap.target());
        }
        assertTrue(HousingRooms.shortfalls(linked(2, 2, 2, 2, 2, 2), 2).isEmpty());
        var one = HousingRooms.shortfalls(linked(0, 3, 3, 3, 3, 3), 2);
        assertEquals(1, one.size());
        assertEquals("c0", one.getFirst().criterion());
        assertEquals(1, one.getFirst().target());
        java.util.Map<String, Integer> raised = new java.util.LinkedHashMap<>(linked(0, 3, 3, 3, 3, 3));
        raised.put("c0", 1);
        assertTrue(HousingRooms.grade(raised.values(), true, false) >= 2);
        var next = HousingRooms.shortfalls(linked(2, 2, 2, 2, 2, 2), 4);
        assertEquals(6, next.size());
        for (var gap : next) {
            assertEquals(2, gap.current());
            assertEquals(4, gap.target());
        }
    }

    private static java.util.Map<String, Integer> linked(int... scores) {
        java.util.Map<String, Integer> map = new java.util.LinkedHashMap<>();
        for (int index = 0; index < scores.length; index++) {
            map.put("c" + index, scores[index]);
        }
        return map;
    }

    @Test
    public void validityOrder() {
        assertEquals("roof", HousingRooms.validityHint(false, false, false));
        assertEquals("entrance", HousingRooms.validityHint(true, false, false));
        assertEquals("light", HousingRooms.validityHint(true, true, false));
        assertEquals("complete", HousingRooms.validityHint(true, true, true));
    }

    @Test
    public void fieldSummation() {
        var positive = new Fields.Source(Fields.COMFORT, BlockPos.ZERO, 4, 8, 0, 100, false);
        var negative = new Fields.Source(Fields.COMFORT, BlockPos.ZERO, -3, 8, 0, 100, false);
        assertEquals(1, Fields.sum(Fields.COMFORT, List.of(positive, negative), BlockPos.ZERO, 1), 0.001);
        assertEquals(4, Fields.sum(Fields.COMFORT, List.of(positive, positive), BlockPos.ZERO, 1), 0.001);
        assertEquals(-4, Fields.sum(Fields.COMFORT, List.of(negative, negative), BlockPos.ZERO, 1), 0.001);
        assertEquals(2, Fields.sum(Fields.COMFORT, List.of(positive), BlockPos.ZERO.east(4), 1), 0.001);
        assertEquals(0, Fields.sum(Fields.COMFORT, List.of(positive), BlockPos.ZERO, 100), 0.001);
    }
}
