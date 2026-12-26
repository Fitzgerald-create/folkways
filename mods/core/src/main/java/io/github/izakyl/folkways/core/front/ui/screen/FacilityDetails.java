package io.github.izakyl.folkways.core.front.ui.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.FlexWrap;
import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicies;
import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicy;
import io.github.izakyl.folkways.core.assignment.api.ResidentAssignments;
import io.github.izakyl.folkways.core.assignment.api.ResidentFacilityAssignments;
import io.github.izakyl.folkways.core.assignment.api.WorkAssignmentResolver;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SubareaPlans;
import io.github.izakyl.folkways.core.build.district.SubareaStyles;
import io.github.izakyl.folkways.core.build.district.SubareaTexts;
import io.github.izakyl.folkways.core.build.district.DistrictStats;
import io.github.izakyl.folkways.core.build.district.SubareaTraits;
import io.github.izakyl.folkways.core.build.district.client.DistrictClient;
import io.github.izakyl.folkways.core.build.district.client.SubareaPlanText;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.client.CardLines;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.Operators;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.front.api.FacilitySceneryLine;
import io.github.izakyl.folkways.core.scenery.api.FacilityScenerySources;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.core.front.api.ui.Pages;
import io.github.izakyl.folkways.core.front.api.ui.Pane;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import io.github.izakyl.folkways.core.front.api.ui.Windows;
import io.github.izakyl.folkways.core.front.engine.Enrollments;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.front.engine.colony.Residents;
import io.github.izakyl.folkways.core.resident.api.Resident;
import io.github.izakyl.folkways.core.resident.api.ResidentKind;
import io.github.izakyl.folkways.core.resident.api.ResidentKinds;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.trait.api.TraitRequirement;
import io.github.izakyl.folkways.core.trait.api.TraitStatus;
import io.github.izakyl.folkways.core.world.api.Realm;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * The unified facility detail shell: one window in the book that answers what a facility is, where it stands, how it
 * stands, what it runs and needs, who may work it and how each resident is placed, its scenery and leisure values,
 * its exhibit summary, every possible trait level of its family, and where to open its existing card or map. It only
 * reads data other parts already own; the server builds one bounded snapshot at most once a second while the window
 * is open and the client redraws only when that snapshot changes.
 */
final class FacilityDetails {

    private static final int PERIOD = 20;
    private static final int MOST_LINES = 128;
    private static final int MOST_WORKERS = 32;

    private static final String OPEN = "open";

    // Server side: which facility (or subarea of it) the window shows, and the snapshot last read for it.
    private UUID selected;
    private String subarea;
    private long opened;
    private UUID readFor;
    private String readSubarea;
    private long readAt = -PERIOD;
    private boolean force = true;
    private Tag read = new CompoundTag();
    private final BiConsumer<UUID, String> subareaRequest;

    // Client side: the window and the last snapshot drawn in it.
    private Pane window;
    private long shownRequest = -1L;
    private long closedRequest = -1L;
    private UIElement content;
    private Tag lastShown;

    FacilityDetails(BiConsumer<UUID, String> subareaRequest) {
        this.subareaRequest = subareaRequest == null ? (district, part) -> { } : subareaRequest;
    }

    /** Asks the detail window to show this facility (server side of a row press). */
    void open(UUID facility) {
        selected = facility;
        subarea = null;
        opened++;
        force = true;
    }

    /** Asks the detail window to show one subarea of a district facility (server side of its row or entry press). */
    void openSubarea(UUID facility, String part) {
        selected = facility;
        subarea = part == null || part.isBlank() ? null : part;
        opened++;
        force = true;
    }

    /** Forgets the shown facility, closing the window on the next sync (window close or dismiss). */
    void clear() {
        selected = null;
        subarea = null;
        force = true;
    }

    void windows(Player player, Windows desk) {
        content = Rows.page();
        Tokens.name(content, "folkways.facility_detail.content");
        ScrollerView scroll = Rows.fills(Rows.box());
        scroll.addScrollViewChild(content);
        window = desk.add("facility_detail", Component.translatable("folkways.facility_detail.title"), scroll);
        if (window instanceof Window frame) {
            frame.preferSize(300, 340);
        }
        window.onDismiss(this::clear);
        window.onClose(this::closedLocally);
    }

    /** Remembers the request the player closed locally (Esc), so a stale refresh does not reopen it. */
    private void closedLocally() {
        if (shownRequest >= 0L) {
            closedRequest = shownRequest;
        }
    }

    /** The snapshot of the selected facility, built again only when the selection changed or its second passed. */
    Tag tag(Player player) {
        Optional<Colony> colony = Pages.colonyOf(player);
        Optional<ServerLevel> level = Pages.levelOf(player);
        if (colony.isEmpty() || level.isEmpty()) {
            return new CompoundTag();
        }
        MinecraftServer server = level.get().getServer();
        long now = server.getTickCount();
        if (!force && Objects.equals(selected, readFor) && Objects.equals(subarea, readSubarea)
                && now >= readAt && now - readAt < PERIOD) {
            return read;
        }
        force = false;
        readAt = now;
        readFor = selected;
        readSubarea = subarea;
        read = build(player, colony.get(), level.get(), server);
        return read;
    }

    private Tag build(Player player, Colony colony, ServerLevel level, MinecraftServer server) {
        CompoundTag tag = new CompoundTag();
        if (selected == null) {
            tag.putBoolean(OPEN, false);
            return tag;
        }
        Optional<Operating> found = Operations.find(colony, selected);
        if (found.isEmpty()) {
            tag.putBoolean(OPEN, false);
            return tag;
        }
        Operating operating = found.get();
        RegistryAccess access = player.registryAccess();
        if (subarea != null && operating instanceof DistrictFacilities.DistrictFacility district) {
            ServerLevel own;
            try {
                own = operating.loaded(server).orElse(null);
            } catch (RuntimeException unreadable) {
                own = null;
            }
            if (own != null) {
                CompoundTag snapshot = buildSubarea(player, colony, own, district);
                if (snapshot != null) {
                    return snapshot;
                }
            }
        }
        tag.putBoolean(OPEN, true);
        tag.putString("mode", "facility");
        tag.putUUID("colony", colony.id());
        tag.putUUID("id", selected);
        tag.putLong("request", opened);
        tag.put("title", Pages.text(access, operating.title()));
        tag.put("kindName", Pages.text(access, BookFacilities.kindName(operating)));
        tag.putString("kind", operating.kind().toString());

        WorldPos site = null;
        try {
            site = operating.facility().site();
            tag.putLong("at", site.cell().asLong());
            tag.putString("dimension", site.realm() instanceof Realm.Dimension dimension
                ? dimension.id().location().toString() : site.realm().toString());
        } catch (RuntimeException unplaced) {
            // A facility with no place of its own is told by its name and kind alone.
        }

        ServerLevel loaded;
        try {
            loaded = operating.loaded(server).orElse(null);
        } catch (RuntimeException unreadable) {
            loaded = null;
        }
        List<Line> lines = List.of();
        Optional<Component> invalidReason = Optional.empty();
        if (loaded != null) {
            ServerLevel world = loaded;
            try {
                invalidReason = operating.facility().invalidReason(world);
                Map<String, Value> taken = new LinkedHashMap<>();
                operating.facility().readings(world).forEach((name, reading) ->
                    reading.read(world).ifPresent(value -> taken.put(name, value)));
                lines = operating.detailLines(world, taken);
            } catch (RuntimeException unreadable) {
                lines = List.of();
                invalidReason = Optional.empty();
            }
        }
        List<Line> problems = new ArrayList<>();
        invalidReason.ifPresent(reason -> problems.add(Line.text(reason)));
        for (Line line : lines) {
            if (line instanceof Line.Blocked) {
                problems.add(line);
            }
        }
        boolean blocked = invalidReason.isPresent() || !problems.isEmpty();
        String status = loaded == null ? "unloaded" : blocked ? "blocked"
            : !operating.running().isEmpty() ? "running" : "ready";
        Operating.Role role = operating.role();
        tag.putString("role", role.name().toLowerCase(Locale.ROOT));
        tag.putString("status", status);
        invalidReason.ifPresent(reason -> tag.put("statusReason", Pages.text(access, reason)));
        if (role != Operating.Role.PRODUCTION && loaded == null) {
            problems.add(Line.text(Component.translatable("folkways.facility_detail.unloaded")));
        }
        if (role == Operating.Role.LEISURE) {
            for (Line line : lines) {
                if (line instanceof Line.Text text && FacilityPanel.key(text.component())
                        .filter(key -> key.equals("folkways.venue.card.unreachable")).isPresent()) {
                    problems.add(line);
                }
            }
        }
        tag.putByteArray("problems", encode(problems, access));

        ListTag areaParts = new ListTag();
        if (loaded != null && operating instanceof DistrictFacilities.DistrictFacility district) {
            try {
                for (SubareaTexts.Shown shown : SubareaTexts.shown(loaded, colony, district.district())) {
                    CompoundTag part = new CompoundTag();
                    part.putString("id", shown.id());
                    part.put("label", Pages.text(access, shown.label()));
                    part.put("line", Pages.text(access, shown.line()));
                    areaParts.add(part);
                }
            } catch (RuntimeException unreadable) {
                areaParts = new ListTag();
            }
        }
        tag.put("subareas", areaParts);

        boolean leisure = role == Operating.Role.LEISURE;
        FacilityDetail extra = FacilityDetail.EMPTY;
        HeldFacilities.Held held = operating instanceof HeldFacilities.Held direct ? direct
            : operating instanceof DistrictFacilities.DistrictFacility district
                ? district.field().orElse(null) : null;
        if (loaded != null && held != null) {
            try {
                ColonyView view = colony.view(loaded);
                HoldingKind.Held heldView = held.view();
                for (HoldingKind kind : Enrollments.kinds(colony, held.delegation().id())) {
                    extra = merge(extra, kind.detail(heldView, view));
                }
            } catch (RuntimeException unreadable) {
                extra = FacilityDetail.EMPTY;
            }
        }

        if ("unloaded".equals(status)) {
            tag.putString("operationsMode", "unloaded");
        } else if (leisure) {
            tag.putString("operationsMode", "leisure");
        } else {
            tag.putString("operationsMode", "lines");
            List<Line> operations = withoutCompactScenery(lines);
            List<Line> areaTraits = new ArrayList<>();
            if (operating instanceof DistrictFacilities.DistrictFacility districtFacility) {
                operations = splitAreaTraits(operations, areaTraits);
                if (loaded != null) {
                    try {
                        List<Line> moved = upgradeLines(loaded, colony, districtFacility.district(), access);
                        if (!moved.isEmpty()) {
                            List<Line> combined = new ArrayList<>(moved);
                            combined.addAll(operations);
                            operations = List.copyOf(combined);
                        }
                    } catch (RuntimeException unreadable) {
                        // The upgrade read stays out when it cannot be read.
                    }
                }
            }
            tag.putByteArray("operations", encode(operations, access));
            if (!areaTraits.isEmpty()) {
                tag.putByteArray("areaTraits", encode(areaTraits, access));
            }
        }

        // The own value is never the local reading: the shell keeps the three apart and never adds them.
        extra.scenery().ifPresent(value -> tag.putDouble("scenery", value));
        tag.putByteArray("scenerySources", encode(extra.scenerySources(), access));
        Optional<ServerLevel> sceneryWorld = sceneryLevel(site, loaded, level);
        if (sceneryWorld.isPresent()) {
            ServerLevel world = sceneryWorld.get();
            try {
                BlockPos at = sceneryAnchor(world, loaded, site, held);
                tag.putDouble("sceneryLocal",
                    FacilityMetricField.localDisplay(FacilityMetric.SCENERY, world.dimension(), at));
            } catch (RuntimeException unreadable) {
                // The surrounding reading could not be resolved in a loaded world.
            }
            try {
                tag.putDouble("sceneryRegion",
                    FacilityMetricField.regionDisplay(FacilityMetric.SCENERY, world.dimension()));
            } catch (RuntimeException unreadable) {
                // The regional index could not be resolved in a loaded world.
            }
        }
        extra.leisure().ifPresent(value -> tag.putDouble("leisure", value));
        tag.putByteArray("exhibits", encode(extra.exhibits(), access));
        List<Line> traits = new ArrayList<>();
        List<Line.Chip> traitChips = new ArrayList<>();
        for (TraitStatus statusOfTrait : extra.traits()) {
            traitChips.add(traitChip(statusOfTrait));
        }
        if (!traitChips.isEmpty()) {
            traits.add(Line.chips(traitChips));
        }
        tag.putByteArray("traits", encode(traits, access));

        if (operating.operatorAssignment()) {
            tag.put("workers", workers(colony, server, access, operating));
        }
        return tag;
    }

    /** The panel lines that name a farm area's traits and merged effects, shown in the traits section instead. */
    private static final Set<String> AREA_TRAIT_KEYS = Set.of(
        "folkways.farm.card.trait_line", "folkways.farm.card.traits_locked",
        "folkways.farm.card.trait_effects", "folkways.farm.card.locked_tier");

    private static List<Line> splitAreaTraits(List<Line> lines, List<Line> traits) {
        List<Line> kept = new ArrayList<>();
        for (Line line : lines) {
            String key = line instanceof Line.Text text ? FacilityPanel.key(text.component()).orElse("") : "";
            if (AREA_TRAIT_KEYS.contains(key) || key.startsWith("folkways.farm.card.trait_effect")) {
                traits.add(line);
            } else if (!"folkways.district.subdistrict.entry".equals(key)) {
                // The per-subarea lines are listed as the subareas section of the shell instead.
                kept.add(line);
            }
        }
        return kept;
    }

    /**
     * The upgrade read moved off the world card: the facility level, the current mainline and the space criteria
     * the next level lacks, in the same words the card once used.
     */
    private static List<Line> upgradeLines(ServerLevel level, Colony colony, District district, RegistryAccess access) {
        JsonObject found = DistrictStats.upgrade(level, colony, district).orElse(null);
        if (found == null) {
            return List.of();
        }
        int levelValue = found.has("level") ? found.get("level").getAsInt() : 0;
        boolean surveyed = found.has("surveyed") && found.get("surveyed").getAsBoolean();
        boolean top = found.has("top") && found.get("top").getAsBoolean();
        Component mainline = Component.empty();
        if (found.has("mainline") && found.get("mainline").isJsonPrimitive()) {
            try {
                mainline = Component.Serializer.fromJson(JsonParser.parseString(found.get("mainline").getAsString()),
                    access);
            } catch (RuntimeException malformed) {
                mainline = Component.empty();
            }
        }
        List<JsonObject> gaps = new ArrayList<>();
        if (found.has("shortfalls") && found.get("shortfalls").isJsonArray()) {
            for (JsonElement element : found.getAsJsonArray("shortfalls")) {
                if (element.isJsonObject()) {
                    gaps.add(element.getAsJsonObject());
                }
            }
        }
        Component next = !surveyed ? Component.translatable("folkways.district.card.upgrade.pending")
            : top ? Component.translatable("folkways.district.card.upgrade.top")
            : Component.translatable("folkways.district.card.upgrade.next", gaps.size());
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable("folkways.district.card.upgrade.summary",
            Component.translatable("folkways.district.card.upgrade.level", levelValue), mainline, next)));
        if (!gaps.isEmpty()) {
            MutableComponent list = Component.empty();
            for (int index = 0; index < gaps.size(); index++) {
                if (index > 0) {
                    list.append(Component.translatable("folkways.district.card.upgrade.separator"));
                }
                JsonObject gap = gaps.get(index);
                String criterion = gap.has("criterion") ? gap.get("criterion").getAsString() : "";
                int current = gap.has("current") ? gap.get("current").getAsInt() : 0;
                int target = gap.has("target") ? gap.get("target").getAsInt() : 0;
                list.append(Component.translatable("folkways.district.card.upgrade.gap",
                    Component.translatableWithFallback("folkways.room.card." + criterion, criterion),
                    current, target));
            }
            lines.add(Line.text(Component.translatable("folkways.district.card.upgrade.gaps", list)));
        }
        return List.copyOf(lines);
    }

    /**
     * One subarea of a district facility: its name, target state and current form, its crop plan when it has one,
     * its trait levels and shed quota when its module reports them, the scenery it is worth and the points it adds
     * to its district, and the actions of the place. Null when the subarea is not in the district's listing now, so
     * the window falls back to the district itself.
     */
    private CompoundTag buildSubarea(Player player, Colony colony, ServerLevel level,
            DistrictFacilities.DistrictFacility districtFacility) {
        District district = districtFacility.district();
        Subareas.Listing listing = Subareas.of(level, colony, district);
        List<Parcel> parts = listing.subareas();
        int index = -1;
        for (int each = 0; each < parts.size(); each++) {
            if (parts.get(each).id().equals(subarea)) {
                index = each;
                break;
            }
        }
        if (index < 0) {
            return null;
        }
        Parcel part = parts.get(index);
        RegistryAccess access = player.registryAccess();
        List<SubareaStyles.Reading> forms = new ArrayList<>(parts.size());
        for (Parcel each : parts) {
            forms.add(SubareaStyles.read(level, district, each));
        }
        SubareaStyles.Reading form = forms.get(index);
        Component label = SubareaTexts.label(parts, forms, index);
        boolean building = false;
        try {
            building = SubareaBuilds.activity(district.id(), SubareaBuilds.openOrders(colony, level))
                .underConstruction(level, part);
        } catch (RuntimeException unreadable) {
            building = false;
        }
        boolean stale = false;
        try {
            stale = !building && SubareaBuilds.stale(level, colony, district.id(), part);
        } catch (RuntimeException unreadable) {
            stale = false;
        }

        CompoundTag tag = new CompoundTag();
        tag.putBoolean(OPEN, true);
        tag.putString("mode", "subarea");
        tag.putUUID("colony", colony.id());
        tag.putUUID("id", selected);
        tag.putString("subarea", part.id());
        tag.putLong("request", opened);
        tag.put("title", Pages.text(access, label));
        tag.put("districtTitle", Pages.text(access, districtFacility.title()));
        tag.putInt("area", Subareas.area(part));
        String stateKey = part.kind().flatMap(SubareaKindConfigs::of).map(SubareaKindConfig::label).orElse(null);
        tag.put("state", Pages.text(access, stateKey == null || stateKey.isEmpty()
            ? Component.translatable("folkways.district.subarea.menu.unset")
            : Component.translatable(stateKey)));
        Component current = form.style()
            .map(style -> form.label().<Component>map(Component::translatable)
                .orElseGet(() -> Component.literal(style)))
            .orElseGet(() -> Component.translatable("folkways.district.subdistrict.current.undetermined"));
        tag.put("currentStyle", Pages.text(access, current));
        tag.putBoolean("missingStructure", form.missingStructure());
        tag.putBoolean("underConstruction", building);
        tag.putBoolean("stale", stale);
        try {
            WorldPos site = districtFacility.site();
            tag.putLong("at", site.cell().asLong());
            tag.putString("dimension", site.realm() instanceof Realm.Dimension dimension
                ? dimension.id().location().toString() : site.realm().toString());
        } catch (RuntimeException unplaced) {
            // The subarea is named and stated by what can be read in its world.
        }
        try {
            SubareaPlans.view(level, colony, district, part.id())
                .ifPresent(plan -> tag.putString("cropPlan", plan.toString()));
        } catch (RuntimeException unreadable) {
            // No plan can be read; the plan section stays out.
        }
        List<Line> traitLines = new ArrayList<>();
        try {
            Optional<SubareaTraits.Summary> summary = SubareaTraits.read(colony, district, part.id());
            if (summary.isPresent()) {
                for (SubareaTraits.Row row : summary.get().rows()) {
                    Component node = Component.translatable("folkways.farm.node." + row.node());
                    traitLines.add(Line.text(row.total() == 1 ? node
                        : Component.translatable("folkways.farm.card.trait_line", node, row.tier(), row.total())));
                }
                if (summary.get().locked() > 0 && summary.get().next().isPresent()) {
                    traitLines.add(Line.text(Component.translatable("folkways.farm.card.traits_locked",
                        summary.get().locked(),
                        Component.translatable("folkways.farm.node." + summary.get().next().get()))));
                }
                if (!summary.get().effects().isEmpty()) {
                    traitLines.add(Line.text(Component.translatable(TraitEffectText.HEADING)));
                    for (TraitEffectText.Effect effect : summary.get().effects()) {
                        traitLines.add(Line.text(TraitEffectText.line(effect)));
                    }
                }
                traitLines.addAll(summary.get().lockedLines());
                summary.get().scenery().ifPresent(scenery -> {
                    tag.putDouble("sceneryOwn", scenery.own());
                    tag.putDouble("sceneryFarmBonus", scenery.farmBonus());
                });
            }
        } catch (RuntimeException unreadable) {
            traitLines = new ArrayList<>();
        }
        if (!traitLines.isEmpty()) {
            tag.putByteArray("traits", encode(traitLines, access));
        }
        try {
            SubareaTraits.quota(colony, district, part.id(), level).ifPresent(quota -> {
                tag.putInt("shedUsed", quota.used());
                tag.putInt("shedCap", quota.cap());
            });
        } catch (RuntimeException unreadable) {
            // No quota is shown when it cannot be read.
        }
        return tag;
    }

    /**
     * The window shows this facility's own scenery value in its own scenery section, so the compact panel line the
     * same panel lines carry is dropped here: the value appears once in the detail window and once on the panel.
     */
    private static List<Line> withoutCompactScenery(List<Line> lines) {
        List<Line> kept = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text
                    && FacilityPanel.key(text.component()).filter(FacilitySceneryLine.KEY::equals).isPresent()) {
                continue;
            }
            kept.add(line);
        }
        return List.copyOf(kept);
    }

    private static FacilityDetail merge(FacilityDetail first, FacilityDetail part) {
        Optional<Double> scenery = first.scenery().isPresent() ? first.scenery() : part.scenery();
        Optional<Double> leisure = first.leisure().isPresent() ? first.leisure() : part.leisure();
        List<Line> scenerySources = new ArrayList<>(first.scenerySources());
        scenerySources.addAll(part.scenerySources());
        List<Line> exhibits = new ArrayList<>(first.exhibits());
        exhibits.addAll(part.exhibits());
        List<TraitStatus> traits = new ArrayList<>(first.traits());
        traits.addAll(part.traits());
        return new FacilityDetail(scenery, scenerySources, leisure, exhibits, traits);
    }

    /**
     * The point the surrounding scenery reading is taken at: the centre of a held zone, as the card's hover reads
     * it, else the facility's own site cell.
     */
    private static BlockPos sceneryAnchor(ServerLevel world, ServerLevel loaded, WorldPos site,
            HeldFacilities.Held held) {
        if (world == loaded && held != null) {
            try {
                var zone = held.view().zone();
                if (zone.isPresent() && !zone.get().cells().isEmpty()) {
                    return FacilityScenerySources.anchor(zone.get().cells());
                }
            } catch (RuntimeException unreadable) {
                // Fall back to the site anchor below.
            }
        }
        return world == loaded ? site.block(world) : site.cell();
    }

    /** The loaded world the facility's place can be read in, when there is one. */
    private static Optional<ServerLevel> sceneryLevel(WorldPos site, ServerLevel loaded, ServerLevel playerLevel) {
        if (site == null) {
            return Optional.empty();
        }
        if (loaded != null && site.in(loaded.dimension())) {
            return Optional.of(loaded);
        }
        if (playerLevel != null && site.in(playerLevel.dimension())) {
            return Optional.of(playerLevel);
        }
        return Optional.empty();
    }

    private static CompoundTag workers(Colony colony, MinecraftServer server, RegistryAccess access,
            Operating operating) {
        CompoundTag tag = new CompoundTag();
        UUID facility = operating.id();
        Operators operators = Operators.read(colony);
        FacilityWorkPolicy policy = FacilityWorkPolicies.read(colony).forFacility(facility);
        ResidentFacilityAssignments assignments = ResidentFacilityAssignments.read(colony);
        putNames(tag, "operators", "operatorsMore",
            sorted(operating.operators(colony)), colony, server, access);
        putNames(tag, "whitelist", "whitelistMore", sorted(policy.whitelist()), colony, server, access);
        putNames(tag, "blacklist", "blacklistMore", sorted(policy.blacklist()), colony, server, access);
        putNames(tag, "dedicated", "dedicatedMore", sorted(policy.dedicated()), colony, server, access);

        List<UUID> human = colony.residents().stream()
            .filter(resident -> ResidentKinds.of(resident.kind()).map(ResidentKind::workDefaults).orElse(false))
            .map(Resident::id)
            .sorted(Comparator.comparing(UUID::toString))
            .toList();
        ListTag residents = new ListTag();
        int listed = 0;
        int more = 0;
        for (UUID resident : human) {
            if (listed >= MOST_WORKERS) {
                more++;
                continue;
            }
            listed++;
            ResidentAssignments states = assignments.forResident(resident);
            Optional<String> conflict = WorkAssignmentResolver.conflict(states, facility, true,
                operators.permissions(resident).allows(facility), policy, resident);
            CompoundTag row = new CompoundTag();
            row.put("name", Pages.text(access, name(colony, server, resident)));
            row.putString("state", states.stateOf(facility).key());
            row.putBoolean("whitelisted", policy.whitelisted(resident));
            row.putBoolean("blacklisted", policy.blacklisted(resident));
            row.putBoolean("dedicated", policy.dedicatedTo(resident));
            conflict.ifPresent(reason -> row.putString("conflict", reason));
            residents.add(row);
        }
        tag.put("residents", residents);
        if (more > 0) {
            tag.putInt("residentsMore", more);
        }
        if (!policy.isEmpty()) {
            WorkAssignmentResolver.noCandidate(facility, policy, human, assignments::forResident,
                id -> operators.permissions(id).allows(facility))
                .ifPresent(reason -> tag.putString("noCandidate", reason));
        }
        return tag;
    }

    private static List<UUID> sorted(java.util.Collection<UUID> ids) {
        return ids.stream().filter(Objects::nonNull).distinct().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    private static void putNames(CompoundTag tag, String key, String moreKey, List<UUID> ids, Colony colony,
            MinecraftServer server, RegistryAccess access) {
        ListTag names = new ListTag();
        int listed = 0;
        int more = 0;
        for (UUID id : ids) {
            if (listed >= MOST_WORKERS) {
                more++;
                continue;
            }
            listed++;
            CompoundTag entry = new CompoundTag();
            entry.put("t", Pages.text(access, name(colony, server, id)));
            names.add(entry);
        }
        tag.put(key, names);
        if (more > 0) {
            tag.putInt(moreKey, more);
        }
    }

    private static Component name(Colony colony, MinecraftServer server, UUID resident) {
        return Residents.of(colony, server, resident).map(body -> body.mob().getDisplayName())
            .orElse(Component.literal(resident.toString()));
    }

    private static byte[] encode(List<Line> lines, RegistryAccess access) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            Line.encodeAll(buffer, lines, MOST_LINES);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return bytes;
        } finally {
            buffer.release();
        }
    }

    private static List<Line> decode(CompoundTag data, String key, RegistryAccess access) {
        if (!data.contains(key, Tag.TAG_BYTE_ARRAY)) {
            return List.of();
        }
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.wrappedBuffer(data.getByteArray(key)), access);
        try {
            return Line.decodeAll(buffer, MOST_LINES);
        } catch (RuntimeException malformed) {
            return List.of();
        } finally {
            buffer.release();
        }
    }

    private static Line.Chip traitChip(TraitStatus status) {
        String state = !status.unlocked() ? "folkways.venue.card.trait_locked"
            : status.active() ? "folkways.venue.card.trait_active" : "folkways.venue.card.trait_unlocked";
        Component title = Component.translatable("folkways.venue.card.trait",
            Component.translatable(status.name()), Component.translatable(state));
        Line.Tone tone = !status.unlocked() ? Line.Tone.BAD
            : status.active() ? Line.Tone.GOOD : Line.Tone.BUSY;
        return new Line.Chip(title, traitTooltip(status), tone);
    }

    private static Component traitTooltip(TraitStatus status) {
        List<Component> requirements = status.requirements().stream().map(FacilityDetails::requirement).toList();
        List<Component> missing = status.missing().stream().map(FacilityDetails::requirement).toList();
        Component condition = Component.translatable("folkways.venue.card.trait_condition", join(requirements, ", "));
        Component gaps = Component.translatable("folkways.venue.card.trait_missing",
            missing.isEmpty() ? Component.translatable("folkways.venue.card.trait_none") : join(missing, ", "));
        return Component.empty().append(condition).append(Component.literal("\n")).append(gaps);
    }

    private static Component requirement(TraitRequirement requirement) {
        return Component.translatable("folkways.venue.card.trait_requirement",
            Component.translatable(requirement.name()), format(requirement.current()), format(requirement.target()));
    }

    private static String format(double value) {
        if (Math.abs(value - Math.rint(value)) <= 1.0E-9D) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String amount(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // ---------------------------------------------------------------- client

    void show(Tag tag, RegistryAccess access) {
        if (content == null) {
            return;
        }
        CompoundTag data = tag instanceof CompoundTag compound ? compound : new CompoundTag();
        boolean open = data.getBoolean(OPEN);
        if (!open) {
            if (window != null && window.isOpen()) {
                window.close();
            }
            shownRequest = -1L;
            closedRequest = -1L;
            if (lastShown != null) {
                lastShown = null;
                content.clearAllChildren();
            }
            return;
        }
        long request = data.getLong("request");
        boolean fresh = request != shownRequest;
        if (fresh) {
            shownRequest = request;
            closedRequest = -1L;
        }
        if (request == closedRequest) {
            // The player closed this very request locally; only a new press asks for the window again.
            return;
        }
        if (window != null && (!window.isOpen() || fresh)) {
            window.open();
        }
        if (!fresh && data.equals(lastShown)) {
            return;
        }
        lastShown = data.copy();
        render(data, access);
    }

    private void render(CompoundTag data, RegistryAccess access) {
        content.clearAllChildren();
        UUID colony = data.getUUID("colony");
        UUID id = data.getUUID("id");
        String status = data.getString("status");
        Component title = Pages.readText(access, data.get("title"));
        if (window != null) {
            window.title(title.getString().isEmpty() ? Component.translatable("folkways.facility_detail.title") : title);
        }
        if ("subarea".equals(data.getString("mode"))) {
            renderSubarea(data, access, title);
            return;
        }

        section("identity");
        if (!title.getString().isEmpty()) {
            content.addChildren(Rows.text(title.copy().withStyle(ChatFormatting.BOLD)));
        }
        List<Line.Chip> facts = new ArrayList<>();
        facts.add(new Line.Chip(Pages.readText(access, data.get("kindName")),
            Component.translatable("folkways.facility_detail.kind"), Line.Tone.NEUTRAL));
        if (data.contains("at")) {
            BlockPos at = BlockPos.of(data.getLong("at"));
            Component where = Component.translatable("folkways.book.facilities.at", at.getX(), at.getY(), at.getZ());
            if (data.contains("dimension") && !data.getString("dimension").isEmpty()) {
                where = Component.literal(data.getString("dimension") + " · ").append(where);
            }
            facts.add(new Line.Chip(where, Component.translatable("folkways.facility_detail.location"),
                Line.Tone.NEUTRAL));
        }
        String role = data.getString("role");
        boolean production = role.isEmpty() || "production".equals(role);
        if (production) {
            Line.Tone statusTone = switch (status) {
                case "running", "ready" -> Line.Tone.GOOD;
                case "blocked" -> Line.Tone.BAD;
                default -> Line.Tone.NEUTRAL;
            };
            Component statusDetail = Component.translatable("folkways.facility_detail.status");
            if (data.contains("statusReason")) {
                statusDetail = statusDetail.copy().append(" · ")
                    .append(Pages.readText(access, data.get("statusReason")));
            }
            facts.add(new Line.Chip(Component.translatable("folkways.facility_detail.status." + status),
                statusDetail, statusTone));
        }
        content.addChildren(Rows.chips(facts));

        List<Line> problems = decode(data, "problems", access);
        if (!problems.isEmpty()) {
            section("problems");
            addLines(problems, CardLines.WARN);
        }

        if (production) {
            section("operations");
            if ("unloaded".equals(status)) {
                content.addChildren(Rows.note(Component.translatable("folkways.facility_detail.unloaded")));
            } else {
                List<Line> operations = decode(data, "operations", access);
                if (operations.isEmpty()) {
                    content.addChildren(Rows.note(
                        Component.translatable("folkways.facility_detail.operation.empty")));
                } else {
                    // Chips stay vivid; the detailed lines beneath them read as quiet notes of the same facts.
                    addLines(operations, Rows.QUIET);
                }
            }
        } else if ("road".equals(role)) {
            List<Line> effects = decode(data, "operations", access);
            if (!effects.isEmpty()) {
                section("effects");
                addLines(effects, Rows.QUIET);
            }
        }

        ListTag areaParts = data.getList("subareas", Tag.TAG_COMPOUND);
        if (!areaParts.isEmpty()) {
            section("subareas");
            for (int index = 0; index < areaParts.size(); index++) {
                CompoundTag part = areaParts.getCompound(index);
                String partId = part.getString("id");
                Component partLabel = Pages.readText(access, part.get("label"));
                Component partLine = Pages.readText(access, part.get("line"));
                Button open = new Button().setText(Component.empty().append(partLabel)
                    .append(Component.literal(" · ")).append(partLine.copy().withColor(Rows.QUIET & 0xFFFFFF)));
                open.layout(layout -> layout.widthPercent(100));
                open.setOnClick(event -> subareaRequest.accept(id, partId));
                Tokens.name(open, "folkways.facility_detail.subarea." + partId);
                content.addChildren(open);
            }
        }

        if (data.contains("workers", Tag.TAG_COMPOUND)) {
            renderWorkers(data.getCompound("workers"), access);
        }

        if (!"road".equals(role)) {
            section("scenery");
            Optional<Double> own = data.contains("scenery")
                ? Optional.of(data.getDouble("scenery")) : Optional.empty();
            Optional<Double> surrounding = data.contains("sceneryLocal")
                ? Optional.of(data.getDouble("sceneryLocal")) : Optional.empty();
            Optional<Double> regional = data.contains("sceneryRegion")
                ? Optional.of(data.getDouble("sceneryRegion")) : Optional.empty();
            content.addChildren(Rows.text(Component.translatable("folkways.facility_detail.scenery.own",
                FacilitySceneryLine.own(own))));
            content.addChildren(Rows.text(Component.translatable("folkways.facility_detail.scenery.local",
                FacilitySceneryLine.index(surrounding))));
            content.addChildren(Rows.text(Component.translatable("folkways.facility_detail.scenery.region",
                FacilitySceneryLine.index(regional))));
            List<Line> scenerySources = decode(data, "scenerySources", access);
            if (!scenerySources.isEmpty()) {
                addLines(scenerySources, Rows.INK);
            }
            content.addChildren(Rows.note(Component.translatable("folkways.facility_detail.scenery.note")));
        }

        if (data.contains("leisure")) {
            section("leisure");
            content.addChildren(Rows.chips(List.of(new Line.Chip(
                Component.translatable("folkways.facility_detail.leisure.value", amount(data.getDouble("leisure"))),
                Component.translatable("folkways.facility_detail.leisure"), Line.Tone.NEUTRAL))));
        }

        List<Line> exhibits = decode(data, "exhibits", access);
        if (!exhibits.isEmpty() && !"unloaded".equals(status)) {
            section("exhibits");
            addLines(exhibits, Rows.INK);
        }

        List<Line> traits = decode(data, "traits", access);
        List<Line> areaTraits = decode(data, "areaTraits", access);
        if (!traits.isEmpty() || !areaTraits.isEmpty()) {
            section("traits");
            if (!areaTraits.isEmpty()) {
                addLines(areaTraits, Rows.INK);
            }
            if (!traits.isEmpty()) {
                addLines(traits, Rows.INK);
            }
        }

        section("actions");
        UIElement actions = Rows.strip();
        actions.layout(layout -> layout.flexWrap(FlexWrap.WRAP).gapAll(Rows.GAP));
        Button openCard = new Button().setText(Component.translatable("folkways.facility_detail.action.open_card"));
        openCard.layout(layout -> layout.widthAuto().flexShrink(0));
        openCard.setOnClick(event -> BookCards.open(colony, id));
        Tokens.name(openCard, "folkways.facility_detail.action.open_card");
        actions.addChildren(openCard);
        if (data.contains("at")) {
            BlockPos at = BlockPos.of(data.getLong("at"));
            Button showMap = new Button().setText(Component.translatable("folkways.facility_detail.action.map"));
            showMap.layout(layout -> layout.widthAuto().flexShrink(0));
            showMap.setOnClick(event -> BookCards.onMap(colony, id, at));
            Tokens.name(showMap, "folkways.facility_detail.action.map");
            actions.addChildren(showMap);
        }
        content.addChildren(actions);
    }

    /** One subarea of a district: its state and form, crop plan, traits and scenery, and its actions. */
    private void renderSubarea(CompoundTag data, RegistryAccess access, Component title) {
        UUID colony = data.getUUID("colony");
        UUID district = data.getUUID("id");
        String subarea = data.getString("subarea");

        section("identity");
        if (!title.getString().isEmpty()) {
            content.addChildren(Rows.text(title.copy().withStyle(ChatFormatting.BOLD)));
        }
        List<Line.Chip> facts = new ArrayList<>();
        if (data.contains("districtTitle")) {
            facts.add(new Line.Chip(Pages.readText(access, data.get("districtTitle")),
                Component.translatable("folkways.facility_detail.subarea.district"), Line.Tone.NEUTRAL));
        }
        facts.add(new Line.Chip(
            Component.translatable("folkways.facility_detail.subarea.area_value", data.getInt("area")),
            Component.translatable("folkways.facility_detail.subarea.area"), Line.Tone.NEUTRAL));
        if (data.contains("state")) {
            facts.add(new Line.Chip(Pages.readText(access, data.get("state")),
                Component.translatable("folkways.facility_detail.subarea.state"), Line.Tone.NEUTRAL));
        }
        if (data.contains("currentStyle")) {
            facts.add(new Line.Chip(Pages.readText(access, data.get("currentStyle")),
                Component.translatable("folkways.facility_detail.subarea.current_style"), Line.Tone.NEUTRAL));
        }
        content.addChildren(Rows.chips(facts));
        if (data.getBoolean("missingStructure")) {
            content.addChildren(Rows.text(Component.translatable("folkways.district.subdistrict.missing_structure")
                .withStyle(ChatFormatting.GOLD)));
        }
        if (data.getBoolean("underConstruction")) {
            content.addChildren(Rows.text(Component.translatable("folkways.district.subarea.menu.under_construction")
                .withStyle(ChatFormatting.GOLD)));
        }
        if (data.getBoolean("stale")) {
            content.addChildren(Rows.text(Component.translatable("folkways.district.subarea.menu.stale")
                .withStyle(ChatFormatting.GOLD)));
        }

        Optional<SubareaPlanText.Lines> plan = Optional.empty();
        if (data.contains("cropPlan")) {
            try {
                plan = SubareaPlanText.read(JsonParser.parseString(data.getString("cropPlan")));
            } catch (RuntimeException malformed) {
                plan = Optional.empty();
            }
        }
        if (plan.isPresent()) {
            section("plan");
            content.addChildren(Rows.text(Component.translatable("folkways.facility_detail.subarea.crop_plan",
                plan.get().summary())));
            content.addChildren(Rows.note(Component.translatable("folkways.district.plan.effects",
                plan.get().effects())));
            if (plan.get().premium()) {
                content.addChildren(Rows.note(Component.translatable("folkways.district.plan.prefer_premium")));
            }
            plan.get().progress().ifPresent(line -> content.addChildren(Rows.note(line)));
        }

        List<Line> traits = decode(data, "traits", access);
        boolean shed = data.contains("shedUsed") && data.contains("shedCap");
        if (!traits.isEmpty() || shed) {
            section("traits");
            if (!traits.isEmpty()) {
                addLines(traits, Rows.INK);
            }
            if (shed) {
                content.addChildren(Rows.note(Component.translatable("folkways.farm.card.shed_quota",
                    data.getInt("shedUsed"), data.getInt("shedCap"))));
            }
        }

        if (data.contains("sceneryOwn") || data.contains("sceneryFarmBonus")) {
            section("scenery");
            double own = data.contains("sceneryOwn") ? data.getDouble("sceneryOwn") : 0.0D;
            double bonus = data.contains("sceneryFarmBonus") ? data.getDouble("sceneryFarmBonus") : 0.0D;
            content.addChildren(Rows.text(Component.translatable("folkways.district.subarea.menu.scenery",
                format(own))));
            content.addChildren(Rows.text(Component.translatable("folkways.district.subarea.menu.farm_bonus",
                format(bonus))));
        }

        section("actions");
        UIElement actions = Rows.strip();
        actions.layout(layout -> layout.flexWrap(FlexWrap.WRAP).gapAll(Rows.GAP));
        if (plan.isPresent()) {
            Button editPlan = new Button().setText(
                Component.translatable("folkways.facility_detail.action.edit_plan"));
            editPlan.layout(layout -> layout.widthAuto().flexShrink(0));
            editPlan.setOnClick(event -> {
                if (!DistrictClient.openPlan(district, subarea)) {
                    BookCards.open(colony, district);
                }
            });
            Tokens.name(editPlan, "folkways.facility_detail.action.edit_plan");
            actions.addChildren(editPlan);
        }
        Button openDistrict = new Button().setText(
            Component.translatable("folkways.facility_detail.action.open_district"));
        openDistrict.layout(layout -> layout.widthAuto().flexShrink(0));
        openDistrict.setOnClick(event -> BookCards.open(colony, district));
        Tokens.name(openDistrict, "folkways.facility_detail.action.open_district");
        actions.addChildren(openDistrict);
        if (data.contains("at")) {
            BlockPos at = BlockPos.of(data.getLong("at"));
            Button showMap = new Button().setText(Component.translatable("folkways.facility_detail.action.map"));
            showMap.layout(layout -> layout.widthAuto().flexShrink(0));
            showMap.setOnClick(event -> BookCards.onMap(colony, district, at));
            Tokens.name(showMap, "folkways.facility_detail.action.map");
            actions.addChildren(showMap);
        }
        content.addChildren(actions);
    }

    private void renderWorkers(CompoundTag workers, RegistryAccess access) {
        section("workers");
        List<Component> operators = readTexts(access, workers.getList("operators", Tag.TAG_COMPOUND));
        content.addChildren(line("workers.operators", operators.isEmpty()
            ? Component.translatable("folkways.facility_detail.workers.operators.none")
            : join(operators, ", ")));
        more("operatorsMore", workers);
        List<Component> whitelist = readTexts(access, workers.getList("whitelist", Tag.TAG_COMPOUND));
        List<Component> blacklist = readTexts(access, workers.getList("blacklist", Tag.TAG_COMPOUND));
        List<Component> dedicated = readTexts(access, workers.getList("dedicated", Tag.TAG_COMPOUND));
        if (whitelist.isEmpty() && blacklist.isEmpty() && dedicated.isEmpty()) {
            content.addChildren(Rows.note(Component.translatable("folkways.facility_detail.workers.policy.none")));
        } else {
            if (!whitelist.isEmpty()) {
                content.addChildren(line("workers.whitelist", join(whitelist, ", ")));
                more("whitelistMore", workers);
            }
            if (!blacklist.isEmpty()) {
                content.addChildren(line("workers.blacklist", join(blacklist, ", ")));
                more("blacklistMore", workers);
            }
            if (!dedicated.isEmpty()) {
                content.addChildren(line("workers.dedicated", join(dedicated, ", ")));
                more("dedicatedMore", workers);
            }
        }
        ListTag residents = workers.getList("residents", Tag.TAG_COMPOUND);
        if (residents.isEmpty()) {
            content.addChildren(Rows.note(Component.translatable("folkways.facility_detail.workers.no_residents")));
        } else {
            for (int index = 0; index < residents.size(); index++) {
                CompoundTag row = residents.getCompound(index);
                Component who = Pages.readText(access, row.get("name"));
                List<Component> facts = new ArrayList<>();
                facts.add(Component.translatable("folkways.assignment.facility.state",
                    Component.translatable("folkways.assignment.state." + row.getString("state"))));
                if (row.getBoolean("whitelisted")) {
                    facts.add(Component.translatable("folkways.assignment.facility.whitelisted"));
                }
                if (row.getBoolean("blacklisted")) {
                    facts.add(Component.translatable("folkways.assignment.facility.blacklisted"));
                }
                if (row.getBoolean("dedicated")) {
                    facts.add(Component.translatable("folkways.assignment.facility.dedicated"));
                }
                if (row.contains("conflict")) {
                    facts.add(Component.translatable("folkways.assignment.conflict." + row.getString("conflict")));
                } else {
                    facts.add(Component.translatable("folkways.assignment.facility.accepted"));
                }
                content.addChildren(Rows.text(Component.empty().append(who)
                    .append(Component.literal(" · ").withStyle(ChatFormatting.GRAY))
                    .append(join(facts, " · ").copy().withColor(Rows.QUIET & 0xFFFFFF))));
            }
            more("residentsMore", workers);
        }
        if (workers.contains("noCandidate")) {
            content.addChildren(Rows.note(Component.translatable("folkways.assignment.facility.no_candidate",
                Component.translatable("folkways.assignment.conflict." + workers.getString("noCandidate")))));
        }
    }

    private void more(String key, CompoundTag workers) {
        int more = workers.getInt(key);
        if (more > 0) {
            content.addChildren(Rows.note(Component.translatable("folkways.facility_detail.workers.more", more)));
        }
    }

    private static List<Component> readTexts(RegistryAccess access, ListTag list) {
        List<Component> out = new ArrayList<>();
        for (Tag each : list) {
            if (each instanceof CompoundTag entry && entry.contains("t")) {
                out.add(Pages.readText(access, entry.get("t")));
            }
        }
        return out;
    }

    private void section(String key) {
        UIElement heading = Rows.heading(Component.translatable("folkways.facility_detail." + key));
        Tokens.name(heading, "folkways.facility_detail." + key);
        content.addChildren(heading);
    }

    private static Label line(String key, Component value) {
        Label label = Rows.text(Component.empty()
            .append(Component.translatable("folkways.facility_detail." + key).copy()
                .withColor(Rows.QUIET & 0xFFFFFF))
            .append(" ").append(value));
        Tokens.name(label, "folkways.facility_detail." + key);
        return label;
    }

    private void addLines(List<Line> lines, int ink) {
        UIElement box = Rows.page();
        box.layout(layout -> layout.gapAll(2));
        for (Line line : lines) {
            CardLines.of(line, ink).forEach(box::addChildren);
        }
        if (!box.getChildren().isEmpty()) {
            content.addChildren(box);
        }
    }

    private static Component join(List<Component> parts, String delimiter) {
        MutableComponent joined = Component.empty();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                joined.append(delimiter);
            }
            joined.append(parts.get(index).copy().withColor(Rows.INK & 0xFFFFFF));
        }
        return joined;
    }
}
