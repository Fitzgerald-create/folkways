package io.github.izakyl.folkways.core.house.api;

import io.github.izakyl.folkways.core.build.draft.Commission;
import io.github.izakyl.folkways.core.build.draft.Draft;
import io.github.izakyl.folkways.core.build.draft.Drafting;
import io.github.izakyl.folkways.core.build.draft.Drawn;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.build.draft.Pattern;
import io.github.izakyl.folkways.core.build.draft.Patterns;
import io.github.izakyl.folkways.core.build.draft.World;
import io.github.izakyl.folkways.core.front.api.Settings;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Residential house generator. It calls the reloadable Starlark pattern {@code folkways_vanilla:house_generator}
 * through the existing draft CGA ({@code site.rand}/{@code site.pick}, {@code house_kit}, {@code piece}/
 * {@code variants}) and returns the drawn cells without placing or persisting anything. The settings choose one
 * of the house-kit styles the pattern carries; the same seed, module version and settings always yield the same
 * result. Nothing calls this on load or on tick; a house is only produced when a caller asks for it.
 */
public final class HouseGenerator {

    public static final ResourceLocation PATTERN =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "house_generator");

    private HouseGenerator() {
    }

    /** The unit chosen for each structural slot. */
    public record Selection(String roof, String wing, String porch, String facade, String detail) {

        public Selection {
            Objects.requireNonNull(roof, "roof");
            Objects.requireNonNull(wing, "wing");
            Objects.requireNonNull(porch, "porch");
            Objects.requireNonNull(facade, "facade");
            Objects.requireNonNull(detail, "detail");
        }

        public String get(String slot) {
            return switch (slot) {
                case "roof" -> roof;
                case "wing" -> wing;
                case "porch" -> porch;
                case "facade" -> facade;
                case "detail" -> detail;
                default -> throw new IllegalArgumentException("unknown house generator slot '" + slot + "'");
            };
        }

        public Map<String, String> asMap() {
            Map<String, String> values = new LinkedHashMap<>();
            for (String slot : HouseGeneratorSettings.SLOTS) {
                values.put(slot, get(slot));
            }
            return Map.copyOf(values);
        }
    }

    /** One drawn cell, offset from the drawing's corner. */
    public record Cell(BlockPos offset, BlockState state) {

        public Cell {
            offset = Objects.requireNonNull(offset, "offset").immutable();
            Objects.requireNonNull(state, "state");
        }
    }

    /** The prototype's outcome: fresh drawn cells, or the draft refusal. */
    public sealed interface Outcome permits Outcome.Placed, Outcome.Refused {

        ResourceLocation pattern();

        String moduleVersion();

        long seed();

        HouseGeneratorSettings settings();

        record Placed(ResourceLocation pattern, String moduleVersion, long seed, HouseGeneratorSettings settings,
                Selection units, BlockPos corner, List<Cell> cells, Map<String, Double> reports) implements Outcome {

            public Placed {
                Objects.requireNonNull(pattern, "pattern");
                Objects.requireNonNull(moduleVersion, "moduleVersion");
                Objects.requireNonNull(settings, "settings");
                Objects.requireNonNull(units, "units");
                corner = Objects.requireNonNull(corner, "corner").immutable();
                cells = List.copyOf(cells);
                reports = Map.copyOf(reports);
            }
        }

        record Refused(ResourceLocation pattern, String moduleVersion, long seed, HouseGeneratorSettings settings,
                String reason, String detail) implements Outcome {

            public Refused {
                Objects.requireNonNull(pattern, "pattern");
                Objects.requireNonNull(moduleVersion, "moduleVersion");
                Objects.requireNonNull(settings, "settings");
                Objects.requireNonNull(reason, "reason");
                detail = detail == null ? "" : detail;
            }
        }
    }

    /** Generates with the settings currently loaded from the reloadable data config. */
    public static Outcome generate(Level level, BlockPos min, BlockPos max, Direction facing, long seed) {
        return generate(level, min, max, facing, seed, HouseGeneratorSettings.current());
    }

    /**
     * Draws one house over the marked zone. The zone corners and the returned corner/cell offsets are in world
     * coordinates, as existing draft commissions are; the caller decides what, if anything, to do with the cells.
     */
    public static Outcome generate(Level level, BlockPos min, BlockPos max, Direction facing, long seed,
            HouseGeneratorSettings settings) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(settings, "settings");
        Pattern pattern = Patterns.find(PATTERN).orElseThrow(() -> new IllegalStateException(
            "house generator pattern " + PATTERN + " is not loaded"));
        String version = moduleVersion(pattern);
        Commission commission = new Commission(new Hint.Zone(min, max), new Weights(settings), World.of(level),
            facing, seed);
        Drawn drawn = pattern.drawOn(commission);
        if (drawn instanceof Drawn.Ready ready) {
            Selection selection = selection(ready.reports());
            List<Cell> cells = ready.draft().cells().stream()
                .map(cell -> new Cell(cell.offset(), cell.state()))
                .sorted(Comparator.<Cell>comparingInt(cell -> cell.offset().getX())
                    .thenComparingInt(cell -> cell.offset().getY())
                    .thenComparingInt(cell -> cell.offset().getZ())
                    .thenComparing(cell -> cell.state().toString()))
                .toList();
            return new Outcome.Placed(PATTERN, version, seed, settings, selection, ready.corner(), cells,
                ready.reports());
        }
        if (drawn instanceof Drawn.Refused refused) {
            return new Outcome.Refused(PATTERN, version, seed, settings,
                refused.why().name().toLowerCase(Locale.ROOT), refused.detail());
        }
        throw new IllegalStateException("unexpected drawing result " + drawn);
    }

    /** Fingerprint of the generator pattern and the shared house kit sources it loads. */
    public static String moduleVersion(Pattern pattern) {
        Objects.requireNonNull(pattern, "pattern");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            Map<ResourceLocation, String> sources = Patterns.sources();
            read(digest, pattern.id().toString());
            read(digest, sources.get(pattern.id()));
            ResourceLocation kit = ResourceLocation.fromNamespaceAndPath(pattern.id().getNamespace(), "house_kit");
            read(digest, sources.get(kit));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void read(MessageDigest digest, String text) {
        digest.update((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    /** Parses the unit each slot chose out of a drawing's reports. */
    public static Selection selection(Map<String, Double> reports) {
        return new Selection(unit(reports, "roof"), unit(reports, "wing"), unit(reports, "porch"),
            unit(reports, "facade"), unit(reports, "detail"));
    }

    private static String unit(Map<String, Double> reports, String slot) {
        String prefix = slot + "=";
        return reports.keySet().stream()
            .filter(key -> key.startsWith(prefix))
            .map(key -> key.substring(prefix.length()))
            .sorted()
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("house generator reported no " + slot + " unit"));
    }

    /** The settings adapter the generator pattern draws with; it reads site.count("slot.unit") only. */
    public static Settings weights(HouseGeneratorSettings settings) {
        return new Weights(Objects.requireNonNull(settings, "settings"));
    }

    /** Presses the configured whole-number weights into the generic site.count knobs the pattern reads. */
    private record Weights(HouseGeneratorSettings settings) implements Settings {

        @Override
        public boolean flag(String key) {
            return false;
        }

        @Override
        public int count(String key) {
            int dot = key.indexOf('.');
            if (dot < 0) {
                return 0;
            }
            return settings.weight(key.substring(0, dot), key.substring(dot + 1));
        }

        @Override
        public ResourceLocation choice(String key) {
            if ("style".equals(key)) {
                // The draft site prints the plain namespace's path, so the pattern reads the style id back as-is.
                return ResourceLocation.fromNamespaceAndPath("pattern", settings.style());
            }
            throw new IllegalStateException("house generator declares no choice '" + key + "'");
        }

        @Override
        public Optional<ItemSpec> items(String key) {
            return Optional.empty();
        }
    }
}
