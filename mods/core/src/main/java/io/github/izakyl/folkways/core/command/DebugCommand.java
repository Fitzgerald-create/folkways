package io.github.izakyl.folkways.core.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSettings;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.charter.CurrentColony;
import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryMode;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryStatus;
import io.github.izakyl.folkways.core.feed.api.FeedProfiles;
import io.github.izakyl.folkways.core.machine.api.MachineRules;
import io.github.izakyl.folkways.core.output.api.OutputProfile;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.processing.api.ProcessingProfiles;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricValue;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * /folkways debug: query the loaded data packs, the configured facility-effect ceilings and the facility under the
 * player, without changing the world. Every answer is read from the same registries the gameplay and card use.
 */
public final class DebugCommand {

    private static final String TOKEN = "folkways.debug";

    private DebugCommand() {
    }

    /** The debug branch hung under the shared /folkways root. */
    public static LiteralArgumentBuilder<CommandSourceStack> debug() {
        return Commands.literal("debug")
            .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
            .then(Commands.literal("diagnostics").executes(context -> diagnostics(context.getSource())))
            .then(Commands.literal("settings").executes(context -> settings(context.getSource())))
            .then(Commands.literal("profiles").executes(context -> profiles(context.getSource())))
            .then(Commands.literal("building")
                .then(Commands.argument("id", StringArgumentType.string())
                    .executes(context -> building(context.getSource(),
                        StringArgumentType.getString(context, "id")))))
            .then(Commands.literal("output")
                .then(Commands.argument("id", StringArgumentType.string())
                    .executes(context -> output(context.getSource(),
                        StringArgumentType.getString(context, "id")))))
            .then(Commands.literal("feed")
                .then(Commands.argument("animal", StringArgumentType.string())
                    .executes(context -> feed(context.getSource(),
                        StringArgumentType.getString(context, "animal")))))
            .then(Commands.literal("scenery").executes(context -> scenery(context.getSource())))
            .then(Commands.literal("streetcrowd").executes(context -> streetCrowd(context.getSource())))
            .then(Commands.literal("facilitymemory").executes(context -> facilityMemory(context.getSource())))
            .then(Commands.literal("here").executes(context -> here(context.getSource())));
    }

    private static int diagnostics(CommandSourceStack source) {
        List<String> lines = new ArrayList<>();
        add(lines, "building", BuildingProfiles.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "output", OutputProfiles.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "processing", ProcessingProfiles.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "feed", FeedProfiles.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "machine", MachineRules.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "scenery", FacilityMetricSettings.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "street_crowd", StreetCrowdSettings.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        add(lines, "facility_memory", FacilityMemorySettings.diagnostics(),
            item -> item.source() + " (" + item.code() + "): " + item.message());
        source.sendSuccess(() -> Component.translatable(TOKEN + ".diagnostics.heading", lines.size()), false);
        if (lines.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".diagnostics.none")
                .withStyle(ChatFormatting.GREEN), false);
        } else {
            lines.forEach(line -> source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.RED),
                false));
        }
        return lines.size();
    }

    private static int settings(CommandSourceStack source) {
        FacilityEffectSettings current = FacilityEffects.settings();
        FacilityEffectSettings defaults = FacilityEffectSettings.defaults();
        source.sendSuccess(() -> Component.translatable(TOKEN + ".settings.heading"), false);
        cap(source, "primary_output_count", current.primaryOutputCountCap(),
            defaults.primaryOutputCountCap());
        cap(source, "high_tier_chance", current.highTierChanceCap(), defaults.highTierChanceCap());
        cap(source, "premium_chance", current.premiumChanceCap(), defaults.premiumChanceCap());
        cap(source, "scenery", current.sceneryCap(), defaults.sceneryCap());
        source.sendSuccess(() -> Component.translatable(TOKEN + ".settings.levels",
            FolkwaysConfig.facilityTierLevels().toString(),
            FolkwaysConfig.facilityLevelOutputBonuses().toString()), false);
        FacilityMemorySettings memory = FacilityMemorySettings.current();
        source.sendSuccess(() -> Component.translatable(TOKEN + ".settings.facility_memory", memory.mode().id(),
            FacilityMemory.effectiveMode(memory).id(), memory.maxEvents(), memory.idleAfterTicks(),
            memory.gentleLinkHints()), false);
        return 1;
    }

    private static void cap(CommandSourceStack source, String key, double value, double fallback) {
        Component origin = Math.abs(value - fallback) <= 1.0E-9D
            ? Component.translatable(TOKEN + ".settings.default")
            : Component.translatable(TOKEN + ".settings.override", fallback);
        Component line = Component.translatable(TOKEN + ".settings.cap", key, value, origin);
        source.sendSuccess(() -> line, false);
    }

    private static int profiles(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable(TOKEN + ".profiles.heading"), false);
        ids(source, "building", BuildingProfiles.all().keySet());
        ids(source, "output", OutputProfiles.all().keySet());
        ids(source, "processing", ProcessingProfiles.all().keySet());
        ids(source, "feed", FeedProfiles.all().keySet());
        ids(source, "machine", MachineRules.all().keySet());
        return 0;
    }

    private static void ids(CommandSourceStack source, String kind, java.util.Collection<ResourceLocation> ids) {
        String joined = ids.stream().map(ResourceLocation::toString).sorted().collect(Collectors.joining(", "));
        source.sendSuccess(() -> Component.literal(kind + " (" + ids.size() + "): " + joined), false);
    }

    private static int building(CommandSourceStack source, String raw) {
        Optional<BuildingProfile> found = profile(raw).flatMap(BuildingProfiles::of);
        if (found.isEmpty()) {
            source.sendFailure(Component.translatable(TOKEN + ".unknown", "building", raw));
            return 0;
        }
        BuildingProfile profile = found.get();
        source.sendSuccess(() -> Component.literal("building " + profile.id() + " facility=" + profile.facility()
            + " variant=" + profile.variant().orElse("-") + " schema=" + profile.schemaVersion()
            + " craft_slots=" + profile.craftSlots() + " beauty_slots=" + profile.beautySlots()
            + " sampling=" + profile.sampling()), false);
        if (!profile.parameters().isEmpty()) {
            source.sendSuccess(() -> Component.literal("parameters " + profile.parameters()), false);
        }
        for (BuildingProfile.Root root : profile.styles()) {
            root(source, "style", root);
        }
        for (BuildingProfile.Root root : profile.modes()) {
            root(source, "mode", root);
        }
        for (BuildingProfile.Node node : profile.nodes()) {
            source.sendSuccess(() -> Component.literal("node " + name(node.name(), node.id()) + " layer="
                + node.layer() + " axis=" + node.axisId() + " parents=" + node.parents() + " min_grade="
                + node.minGrade() + " requires=" + node.requiresMechanism() + " when=" + node.condition()
                + " effects=" + node.effects()), false);
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            source.sendSuccess(() -> Component.literal("craft " + name(craft.name(), craft.id()) + " min_grade="
                + craft.minGrade() + " requires=" + craft.requiresMechanism() + " when=" + craft.when()
                + " effects=" + craft.effects()), false);
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            source.sendSuccess(() -> Component.literal("beauty " + name(beauty.name(), beauty.id()) + " min_grade="
                + beauty.minGrade() + " scenery=" + beauty.scenery() + " requires=" + beauty.requiresMechanism()
                + " when=" + beauty.when() + " effects=" + beauty.effects()), false);
        }
        return 1;
    }

    private static void root(CommandSourceStack source, String kind, BuildingProfile.Root root) {
        source.sendSuccess(() -> Component.literal(kind + " " + name(root.name(), root.id()) + " when="
            + root.when() + " effects=" + root.effects() + " attributes=" + root.attributes()), false);
    }

    private static String name(Optional<String> key, String fallback) {
        return key.map(text -> text + "/" + fallback).orElse(fallback);
    }

    private static int output(CommandSourceStack source, String raw) {
        Optional<OutputProfile> found = profile(raw).flatMap(OutputProfiles::of);
        if (found.isEmpty()) {
            source.sendFailure(Component.translatable(TOKEN + ".unknown", "output", raw));
            return 0;
        }
        OutputProfile profile = found.get();
        source.sendSuccess(() -> Component.literal("output " + profile.id() + " rolls=" + profile.rolls()
            + " high_tier_chance=" + profile.highTierChance()), false);
        profile.entries().forEach(entry -> source.sendSuccess(() -> Component.literal("entry "
            + BuiltInRegistries.ITEM.getKey(entry.item()) + " weight=" + entry.weight() + " count="
            + entry.minCount() + ".." + entry.maxCount() + " high_tier=" + entry.highTier()), false));
        return 1;
    }

    private static int feed(CommandSourceStack source, String raw) {
        Optional<ResourceLocation> animal = profile(raw);
        if (animal.isEmpty()) {
            source.sendFailure(Component.translatable(TOKEN + ".unknown", "animal", raw));
            return 0;
        }
        FeedProfiles.dietFor(animal.get()).ifPresentOrElse(diet -> {
            source.sendSuccess(() -> Component.literal("diet " + diet), false);
            source.sendSuccess(() -> Component.literal("config " + FeedProfiles.config()), false);
        }, () -> source.sendFailure(Component.translatable(TOKEN + ".feed_missing", animal.get())));
        return FeedProfiles.dietFor(animal.get()).isPresent() ? 1 : 0;
    }

    private static int scenery(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            source.sendFailure(Component.translatable(TOKEN + ".here.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        BlockPos block = player.blockPosition();
        FacilityMetricValue local = FacilityMetricField.local(FacilityMetric.SCENERY, level.dimension(), block);
        FacilityMetricValue region = FacilityMetricField.region(FacilityMetric.SCENERY, level.dimension());
        FacilityMetricSettings settings = FacilityMetricSettings.current();
        source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.heading",
            block.getX() + ", " + block.getY() + ", " + block.getZ(),
            level.dimension().location().toString()), false);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.settings", settings.localRadius(),
            settings.localTopN(), settings.distanceExponent(), settings.repeatDecay(), settings.diversityWeight(),
            settings.displayScale()), false);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.local", local.value(), local.display(),
            local.raw()), false);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.region", region.value(), region.display(),
            region.raw(), FacilityMetricField.sourcesIn(FacilityMetric.SCENERY, level.dimension()).size()), false);
        if (local.contributions().isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.none")
                .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        for (FacilityMetricValue.Contribution contribution : local.contributions()) {
            FacilityMetricSource item = contribution.source();
            source.sendSuccess(() -> Component.translatable(TOKEN + ".scenery.source", item.id().toString(),
                item.family().toString(), item.score(FacilityMetric.SCENERY), contribution.weight(),
                contribution.effective()), false);
        }
        return 1;
    }

    private static int streetCrowd(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            source.sendFailure(Component.translatable(TOKEN + ".here.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        MinecraftServer server = player.getServer();
        Optional<Colony> colony = CurrentColony.of(player);
        if (colony.isEmpty() && server != null) {
            colony = Facilities.colonyAt(level, WorldPos.of(level, player.blockPosition()))
                .flatMap(id -> Colonies.of(server, id));
        }
        if (colony.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.no_colony"), false);
            return 0;
        }
        Colony current = colony.get();
        StreetCrowdPlans.Computed computed = StreetCrowdPlans.current(current, level);
        StreetCrowdSettings settings = StreetCrowdSettings.current();
        source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.heading",
            current.id().toString(), level.dimension().location().toString()), false);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.settings", settings.baseDensity(),
            settings.sceneryWeight(), settings.footfallWeight(), settings.segmentLength(), settings.reducedRatio(),
            settings.maxSegments(), settings.maxWalkers(), settings.renderDistance()), false);
        if (computed.plans().isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.none")
                .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        int shown = 0;
        for (StreetCrowdPlan plan : computed.plans()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.street", plan.label(),
                plan.owner().toString(), plan.district().isPresent() ? "district" : "road", plan.policy().token(),
                plan.width(), plan.length(), plan.segments().size()), false);
            if (!plan.resolvable()) {
                source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.unresolved",
                    plan.owner().toString(), plan.unresolvedReason()).withStyle(ChatFormatting.RED), false);
            }
            for (StreetCrowdPlan.SegmentPlan segment : plan.segments()) {
                if (shown >= 64) {
                    break;
                }
                shown++;
                source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.segment", segment.index(),
                    segment.length(), segment.density(), segment.target()), false);
                source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.sources",
                    factor(segment.scenery()), factor(segment.footfall()), factor(segment.environment()),
                    factor(segment.widthFactor()), factor(segment.policyFactor())), false);
            }
        }
        if (computed.truncated()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".street_crowd.truncated")
                .withStyle(ChatFormatting.YELLOW), false);
        }
        return 1;
    }

    private static int facilityMemory(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            source.sendFailure(Component.translatable(TOKEN + ".here.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        MinecraftServer server = player.getServer();
        Optional<Colony> colony = CurrentColony.of(player);
        if (colony.isEmpty() && server != null) {
            colony = Facilities.colonyAt(level, WorldPos.of(level, player.blockPosition()))
                .flatMap(id -> Colonies.of(server, id));
        }
        if (colony.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.no_colony"), false);
            return 0;
        }
        Colony current = colony.get();
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        FacilityMemoryMode configured = settings.mode();
        FacilityMemoryMode effective = FacilityMemory.effectiveMode(settings);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.heading",
            current.id().toString(), configured.id(), effective.id(), FacilityMemory.talkAvailable()), false);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.settings",
            settings.maxEvents(), settings.idleAfterTicks(), settings.gentleLinkHints(),
            settings.trackedFacilityKinds().size()), false);
        Map<FacilityMemoryKind, FacilityMemoryStatus.CategoryStatus> categories =
            FacilityMemory.categoryStatuses(settings);
        Map<FacilityMemoryKind, FacilityMemoryStatus.SourceStatus> origins = FacilityMemory.sourceStatuses();
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            FacilityMemoryStatus.CategoryStatus category = categories.get(kind);
            FacilityMemoryStatus.SourceStatus origin = origins.get(kind);
            String ids = origin.sources().stream().map(ResourceLocation::toString)
                .collect(Collectors.joining(", "));
            source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.category", kind.id(),
                category.enabled(), category.ttlDays(), category.weight(), category.mergeWindowTicks(),
                origin.available(), origin.reason(), ids.isEmpty() ? "-" : ids), false);
        }
        long now = server == null ? level.getGameTime() : server.overworld().getGameTime();
        List<Claim> facilities = current.claims().stream()
            .filter(claim -> FacilityMemory.kindOf(current, claim.id()).filter(settings::tracks).isPresent())
            .toList();
        if (facilities.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.none")
                .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        int shown = 0;
        for (Claim claim : facilities) {
            if (shown >= 64) {
                break;
            }
            shown++;
            ResourceLocation kind = FacilityMemory.kindOf(current, claim.id()).orElseThrow();
            FacilityMemoryStatus status = FacilityMemory.status(current, claim.id(), kind, now);
            String kinds = status.summaryKinds().stream().map(FacilityMemoryKind::id)
                .collect(Collectors.joining(", "));
            source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.facility",
                claim.id().toString(), kind.toString(), status.panelVisible(), status.talkActive(),
                status.gentleHint(), kinds.isEmpty() ? "-" : kinds, status.events().size()), false);
            for (FacilityMemoryEvent event : status.events()) {
                String detail = event.detail().map(ResourceLocation::toString).orElse("-");
                source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.event",
                    event.kind().id(), event.tone().id(), event.source().toString(), event.at(),
                    event.severity(), event.count(), event.participants().size(), detail), false);
            }
        }
        if (facilities.size() > shown) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".facility_memory.truncated")
                .withStyle(ChatFormatting.YELLOW), false);
        }
        return 1;
    }

    private static String factor(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static int here(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            source.sendFailure(Component.translatable(TOKEN + ".here.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        BlockPos block = player.blockPosition();
        WorldPos pos = WorldPos.of(level, block);
        Optional<UUID> colonyId = Facilities.colonyAt(level, pos);
        if (colonyId.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".here.none"), false);
            return 0;
        }
        MinecraftServer server = player.getServer();
        Optional<Colony> colony = server == null ? Optional.empty() : Colonies.of(server, colonyId.get());
        if (colony.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".here.none"), false);
            return 0;
        }
        List<Operating> covering = Facilities.covering(level, colony.get(), pos);
        source.sendSuccess(() -> Component.translatable(TOKEN + ".here.heading", block.getX() + ", "
            + block.getY() + ", " + block.getZ(), colony.get().id().toString()), false);
        if (covering.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".here.none"), false);
            return 0;
        }
        for (Operating operating : covering) {
            source.sendSuccess(() -> Component.translatable(TOKEN + ".here.facility", operating.title(),
                operating.kind().toString(), operating.id().toString()), false);
            if (!operating.parameters().isEmpty()) {
                source.sendSuccess(() -> Component.literal("parameters " + operating.parameters()), false);
            }
            for (Line line : operating.facility().lines(level, Map.of())) {
                Component text = line instanceof Line.Text shown ? shown.component()
                    : Component.literal(line.toString());
                source.sendSuccess(() -> text, false);
            }
        }
        return covering.size();
    }

    private static Optional<ResourceLocation> profile(String raw) {
        ResourceLocation id = ResourceLocation.tryParse(raw);
        return Optional.ofNullable(id);
    }

    private static <T> void add(List<String> lines, String kind, List<T> diagnostics,
            Function<T, String> format) {
        for (T diagnostic : diagnostics) {
            lines.add("[" + kind + "] " + format.apply(diagnostic));
        }
    }
}
