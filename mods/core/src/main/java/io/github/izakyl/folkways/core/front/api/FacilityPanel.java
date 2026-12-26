package io.github.izakyl.folkways.core.front.api;

import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.RoadGrades;
import io.github.izakyl.folkways.core.build.Roads;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.street.api.FacilityInfluences;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * What facility panels show: a road tells only how it functions (its grade, the facilities it reaches and what it
 * influences), while production facilities keep their grade, style, entries and gaps and drop output ledgers and
 * day-to-day operation details. Raw card lines stay as they were for tests and debug reads; panels read here.
 */
public final class FacilityPanel {
    private FacilityPanel() {
    }

    /** What a facility kind is for by default: production, road or leisure facility. */
    public static Operating.Role roleOf(ResourceLocation kind) {
        if (BuildContent.ID.equals(kind)) {
            return Operating.Role.ROAD;
        }
        if (LeisureFamilies.of(kind).isPresent()) {
            return Operating.Role.LEISURE;
        }
        return Operating.Role.PRODUCTION;
    }

    /** What one facility instance is for right now, read from its own current state before its kind's default. */
    public static Operating.Role roleOf(Operating facility) {
        return facility.role();
    }

    /** The translation key of a component, when it is a plain translatable one. */
    public static Optional<String> key(Component component) {
        if (component == null) {
            return Optional.empty();
        }
        return component.getContents() instanceof TranslatableContents contents
            ? Optional.of(contents.getKey()) : Optional.empty();
    }

    /**
     * Keeps the chip and blocked lines, and the text lines whose key the panel wants. Every other line shape, such
     * as a past-day goods sentence or a goods row, is a production ledger and is dropped.
     */
    public static List<Line> keep(List<Line> lines, Predicate<String> keys) {
        List<Line> kept = new ArrayList<>();
        for (Line line : lines) {
            switch (line) {
                case Line.Chips chips -> kept.add(chips);
                case Line.Blocked blocked -> kept.add(blocked);
                case Line.Text text -> {
                    Optional<String> key = key(text.component());
                    if (key.isEmpty() || keys.test(key.get())) {
                        kept.add(line);
                    }
                }
                case Line.Said said -> {
                    Optional<String> key = key(said.notice().component());
                    if (key.isEmpty() || keys.test(key.get())) {
                        kept.add(line);
                    }
                }
                default -> {
                }
            }
        }
        return List.copyOf(kept);
    }

    /** Whether a card line is the grade, style/mode axis, root, entry or unavailability line of one family. */
    public static boolean cardKey(String prefix, String key, String... extras) {
        for (String extra : extras) {
            if (key.equals(extra)) {
                return true;
            }
        }
        String card = prefix + ".card.";
        if (!key.startsWith(card)) {
            return false;
        }
        String rest = key.substring(card.length());
        return rest.equals("grade") || rest.equals("unavailable") || rest.equals("trait_line")
            || rest.equals("traits_locked") || rest.equals("trait_effects") || rest.equals("trait_effect")
            || rest.equals("locked_tier") || rest.startsWith("style_") || rest.startsWith("mode_")
            || rest.startsWith("root_") || rest.startsWith("entry_") || rest.startsWith("event_");
    }

    /** Processing status lines stay; the cumulative completed-output line is production detail and is dropped. */
    public static boolean processingKey(String key) {
        return key.startsWith("folkways.processing.card.")
            && !key.equals("folkways.processing.card.completed");
    }

    /** The W68 road effect lines of several roads, such as the roads of one road district. */
    public static List<Line> roadLines(Colony colony, ServerLevel level, List<Roads.Road> roads) {
        List<Line> lines = new ArrayList<>();
        for (Roads.Road road : roads) {
            lines.addAll(roadLines(colony, level, road));
        }
        return List.copyOf(lines);
    }

    /** The W68 road effect lines: grade, influence and leads-to chips, with rebuild and unresolved notices. */
    public static List<Line> roadLines(Colony colony, ServerLevel level, Roads.Road road) {
        List<Line> lines = new ArrayList<>();
        if (BuildPresence.markedForRebuild(colony, road.id())) {
            lines.add(Line.text(Component.translatable("folkways.build.rebuild_marked")));
        }
        if (!road.resolvable()) {
            lines.add(Line.text(Component.translatable("folkways.street.unresolved")));
        }
        RoadGrades.Grade grade = RoadGrades.Grade.parse(road.grade()).orElse(RoadGrades.Grade.BRANCH);
        double length = road.segments().stream().mapToDouble(Roads.Segment::length).sum();
        lines.add(Line.chip(
            Component.translatable("folkways.road.grade.chip", Component.translatable(grade.translationKey())),
            Component.translatable("folkways.road.grade.chip.detail",
                String.format(Locale.ROOT, "%.1f", road.width()),
                String.format(Locale.ROOT, "%.0f", length)),
            Line.Tone.NEUTRAL));
        if (level != null) {
            FacilityInfluences.Report report = FacilityInfluences.of(level, colony, road.id());
            long incoming = report.incoming().stream()
                .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
            long outgoing = report.outgoing().stream()
                .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
            lines.add(Line.chip(Component.translatable("folkways.road.influence.chip", incoming, outgoing),
                Component.translatable("folkways.road.influence.chip.detail",
                    names(colony, report.incoming()), names(colony, report.outgoing())),
                Line.Tone.NEUTRAL));
            List<FacilityInfluences.Influence> leads = report.outgoing(FacilityInfluences.Mechanism.ACCESS);
            lines.add(Line.chip(Component.translatable("folkways.road.leads.chip", names(colony, leads)),
                Component.translatable("folkways.road.leads.chip.detail"), Line.Tone.NEUTRAL));
        }
        return List.copyOf(lines);
    }

    /** The bounded names of the facilities on one side of the influence chip, for its hover detail. */
    private static Component names(Colony colony, List<FacilityInfluences.Influence> influences) {
        List<UUID> unique = influences.stream()
            .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().limit(4).toList();
        if (unique.isEmpty()) {
            return Component.translatable("folkways.road.influence.none");
        }
        MutableComponent listed = Component.empty();
        for (int at = 0; at < unique.size(); at++) {
            if (at > 0) {
                listed.append(Component.translatable("folkways.road.influence.separator"));
            }
            UUID other = unique.get(at);
            listed.append(Operations.find(colony, other).map(Operating::title)
                .orElseGet(() -> Component.literal(other.toString().substring(0, 8))));
        }
        long total = influences.stream()
            .map((FacilityInfluences.Influence influence) -> influence.other()).distinct().count();
        if (total > unique.size()) {
            listed.append(Component.translatable("folkways.road.influence.more", total - unique.size()));
        }
        return listed;
    }
}
