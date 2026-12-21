package io.github.izakyl.folkways.core.street.api;

import static org.junit.Assert.assertEquals;

import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

public final class RoadEnvironmentTest {

    @Test
    public void scenerySamplesUseHalfStepPointsAndAtLeastOneSample() {
        Vec3 from = new Vec3(0.5D, 0.5D, 0.5D);
        Vec3 to = new Vec3(8.5D, 0.5D, 0.5D);
        assertEquals(List.of(new BlockPos(2, 0, 0), new BlockPos(6, 0, 0)),
            RoadEnvironment.scenerySamples(from, to, 2));
        assertEquals(List.of(new BlockPos(4, 0, 0)), RoadEnvironment.scenerySamples(from, to, 1));
        assertEquals(List.of(new BlockPos(4, 0, 0)), RoadEnvironment.scenerySamples(from, to, 0));
    }

    @Test
    public void footfallStrengthIsTheReciprocalOfCapClampedToOne() {
        StreetCrowdSettings capFour = StreetCrowdSettings.parse("test", JsonParser.parseString(
            "{\"footfall_cap\": 4}").getAsJsonObject());
        assertEquals(0.25D, RoadEnvironment.footfallStrength(capFour), 0.0D);
        StreetCrowdSettings capHalf = StreetCrowdSettings.parse("test", JsonParser.parseString(
            "{\"footfall_cap\": 0.5}").getAsJsonObject());
        assertEquals(1.0D, RoadEnvironment.footfallStrength(capHalf), 0.0D);
        assertEquals(1.0D, RoadEnvironment.footfallStrength(StreetCrowdSettings.defaults()), 0.0D);
    }
}
