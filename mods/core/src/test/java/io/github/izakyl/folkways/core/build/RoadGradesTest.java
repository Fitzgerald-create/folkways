package io.github.izakyl.folkways.core.build;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.build.RoadGrades.Grade;
import org.junit.Test;

public final class RoadGradesTest {

    private static void assertGrade(Grade expected, double width, double length) {
        assertEquals(expected, RoadGrades.auto(width, length));
    }

    @Test
    public void shippedDefaultsDeriveMainRoadsFromWidthOrLength() {
        assertEquals(new RoadGrades.Settings(4.0D, 64.0D, 0.0D), RoadGrades.defaults());
        assertGrade(Grade.BRANCH, 1.0D, 63.9D);
        assertGrade(Grade.MAIN, 4.0D, 1.0D);
        assertGrade(Grade.MAIN, 1.0D, 64.0D);
        assertEquals("main", Grade.MAIN.token());
        assertEquals("folkways.road.grade.branch", Grade.BRANCH.translationKey());
        assertEquals(Grade.MAIN, Grade.parse(" MAIN ").orElseThrow());
        assertEquals(java.util.Optional.empty(), Grade.parse("primary"));
    }

    @Test
    public void configParsesOptionalFieldsAndRejectsUnknownOrInvalidValues() {
        assertEquals(RoadGrades.defaults(), RoadGrades.parse("empty", new JsonParser().parse("{}").getAsJsonObject()));
        RoadGrades.Settings tuned = RoadGrades.parse("tuned",
            new JsonParser().parse("{\"schema_version\": 1, \"main_min_width\": 6, "
                + "\"main_min_length\": 48, \"main_density_bonus\": 0.25}").getAsJsonObject());
        assertEquals(new RoadGrades.Settings(6.0D, 48.0D, 0.25D), tuned);
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("unknown", new JsonParser().parse("{\"seed\": 1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("schema", new JsonParser().parse("{\"schema_version\": 2}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("width", new JsonParser().parse("{\"main_min_width\": 0}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("length",
                new JsonParser().parse("{\"main_min_length\": -1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("bonus",
                new JsonParser().parse("{\"main_density_bonus\": -1}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class,
            () -> RoadGrades.parse("type",
                new JsonParser().parse("{\"main_min_width\": true}").getAsJsonObject()));
    }
}
