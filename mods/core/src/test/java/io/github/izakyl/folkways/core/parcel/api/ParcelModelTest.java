package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.EffectScope;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.Admission;
import io.github.izakyl.folkways.core.front.api.ColonyPanel;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.GhostSource;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.MemberPointing;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.ResidentLines;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Settings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.item.api.ItemFilter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class ParcelModelTest {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    private static ParcelSettings penSettings() {
        return ParcelSettings.empty().conformedTo(ParcelRoles.require(ParcelRoles.PEN).schema());
    }

    @Test
    public void builtInRolesCoverTheDocumentedUsesWithoutANurseryRole() {
        for (ResourceLocation expected : List.of(ParcelRoles.DEFAULT_ROLE, ParcelRoles.CROP_PLOT,
                ParcelRoles.FALLOW, ParcelRoles.PLANT_NURSERY, ParcelRoles.PEN, ParcelRoles.GRAZING,
                ParcelRoles.SHELTER, ParcelRoles.FOREST_STAND, ParcelRoles.FOREST_NURSERY,
                ParcelRoles.MINE_FACE, ParcelRoles.BENCH, ParcelRoles.DOCK, ParcelRoles.WATER)) {
            assertTrue("built in role " + expected, ParcelRoles.find(expected).isPresent());
        }
        assertTrue(ParcelRoles.find(ResourceLocation.fromNamespaceAndPath("folkways_core", "nursery")).isEmpty());
        assertTrue(ParcelRoles.find(ResourceLocation.fromNamespaceAndPath("folkways_core", "animal_nursery")).isEmpty());
        assertEquals(ParcelRoles.CROP_PLOT, ParcelRoles.defaultRole(FARM));
        assertEquals(ParcelRoles.PEN, ParcelRoles.defaultRole(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture")));
        assertEquals(ParcelRoles.SHELTER, ParcelRoles.defaultRole(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "apiary")));
        assertEquals(ParcelRoles.WATER, ParcelRoles.defaultRole(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish")));
        assertEquals(ParcelRoles.DEFAULT_ROLE, ParcelRoles.defaultRole(
            ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "ground")));
        assertEquals(ParcelRoles.DEFAULT_ROLE, ParcelRoles.defaultRole(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "unknown_delegation")));
    }

    @Test
    public void aPenCanBeMarkedAsAYoungAnimalPenWithoutANewRole() {
        BlockPos cell = new BlockPos(1, 64, 1);
        assertEquals("folkways.settings.parcel.nursery_pen", ParcelRoles.PEN_NURSERY.nameKey());
        assertFalse(((Schema.Setting.Flag) ParcelRoles.PEN_NURSERY).byDefault());
        Parcel regular = new Parcel("pen-a", ParcelRoles.PEN, Set.of(cell), penSettings(), Optional.empty());
        assertFalse(regular.settings().flag(ParcelRoles.NURSERY_PEN_FLAG));
        assertFalse(ParcelRoles.isNurseryPen(regular));
        Parcel young = new Parcel("pen-b", ParcelRoles.PEN, Set.of(cell),
            penSettings().withFlag(ParcelRoles.NURSERY_PEN_FLAG, true), Optional.empty());
        assertTrue(young.settings().flag(ParcelRoles.NURSERY_PEN_FLAG));
        assertTrue(ParcelRoles.isNurseryPen(young));
        Parcel nursery = new Parcel("plant-nursery", ParcelRoles.PLANT_NURSERY, Set.of(cell),
            ParcelSettings.empty().withFlag(ParcelRoles.NURSERY_PEN_FLAG, true), Optional.empty());
        assertFalse(ParcelRoles.isNurseryPen(nursery));
    }

    @Test
    public void aParcelCarriesIstableIdentityRoleCellsSettingsNameAndParentField() {
        BlockPos a = new BlockPos(2, 64, 3);
        BlockPos b = new BlockPos(2, 64, 4);
        ParcelSettings settings = ParcelSettings.empty().withChoice("crop",
            ResourceLocation.withDefaultNamespace("wheat"));
        Parcel parcel = new Parcel("field-east", ParcelRoles.CROP_PLOT, new LinkedHashSet<>(List.of(a, b)),
            settings, Optional.of("East"), Optional.empty());
        assertEquals("field-east", parcel.id());
        assertEquals(ParcelRoles.CROP_PLOT, parcel.role());
        assertEquals(Set.of(a, b), parcel.cells());
        assertEquals(settings, parcel.settings());
        assertEquals(Optional.of("East"), parcel.name());
        assertTrue(parcel.parentParcel().isEmpty());
        assertEquals("folkways_core:crop_plot", parcel.scopeRole());
        assertEquals("field-east", parcel.scopeId());

        Parcel unnamed = new Parcel("field-west", ParcelRoles.CROP_PLOT, Set.of(b), settings, Optional.empty());
        assertTrue(unnamed.name().isEmpty());
        assertTrue(unnamed.parentParcel().isEmpty());

        ParcelRefused nested = assertThrows(ParcelRefused.class, () -> new Parcel("child", ParcelRoles.CROP_PLOT,
            Set.of(a), settings, Optional.empty(), Optional.of("field-east")));
        assertEquals(ParcelRefused.Reason.NESTING_UNSUPPORTED, nested.reason());
        assertEquals(ParcelRefused.Reason.MALFORMED, assertThrows(ParcelRefused.class,
            () -> new Parcel(" ", ParcelRoles.CROP_PLOT, Set.of(a), settings, Optional.empty())).reason());
        assertEquals(ParcelRefused.Reason.EMPTY_CELLS, assertThrows(ParcelRefused.class,
            () -> new Parcel("empty", ParcelRoles.CROP_PLOT, Set.of(), settings, Optional.empty())).reason());
        assertEquals(ParcelRefused.Reason.UNKNOWN_ROLE, assertThrows(ParcelRefused.class,
            () -> new Parcel("unknown", ResourceLocation.fromNamespaceAndPath("folkways_test", "missing"),
                Set.of(a), settings, Optional.empty())).reason());
    }

    @Test
    public void codecRoundTripsParcelsAndRefusesMalformedOnes() {
        BlockPos a = new BlockPos(1, 70, -2);
        BlockPos b = new BlockPos(2, 70, -2);
        Parcel parcel = new Parcel("pen-east", ParcelRoles.PEN,
            new LinkedHashSet<>(List.of(a, b)), penSettings().withCount("target", 6), Optional.of("Pen East"));
        CompoundTag saved = ParcelCodec.encode(parcel);
        Parcel back = ParcelCodec.decode(saved);
        assertEquals(parcel, back);
        assertTrue(back.parentParcel().isEmpty());

        CompoundTag wrongFormat = saved.copy();
        wrongFormat.putInt("format", 99);
        assertEquals(ParcelRefused.Reason.INVALID_FORMAT,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(wrongFormat)).reason());
        CompoundTag noFormat = saved.copy();
        noFormat.remove("format");
        assertEquals(ParcelRefused.Reason.INVALID_FORMAT,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(noFormat)).reason());

        CompoundTag unknownRole = saved.copy();
        unknownRole.putString("role", "folkways_test:missing");
        assertEquals(ParcelRefused.Reason.UNKNOWN_ROLE,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(unknownRole)).reason());

        CompoundTag nested = saved.copy();
        nested.putString("parent", "root");
        assertEquals(ParcelRefused.Reason.NESTING_UNSUPPORTED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(nested)).reason());

        CompoundTag badCells = saved.copy();
        badCells.putIntArray("cells", new int[] {1, 2});
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(badCells)).reason());

        CompoundTag repeatedCell = saved.copy();
        repeatedCell.putIntArray("cells", new int[] {1, 2, 3, 1, 2, 3});
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(repeatedCell)).reason());
    }

    @Test
    public void unifiedParcelCarriesKindOwnerAndSurfacesThroughTheCodec() {
        BlockPos surface = new BlockPos(4, 70, -3);
        BlockPos cliff = new BlockPos(4, 66, -3);
        UUID id = UUID.fromString("00000000-0000-0000-0000-0000000000c8");
        SubareaOwner owner = SubareaOwner.district(id);
        Set<SubareaCell> cells = new LinkedHashSet<>(List.of(SubareaCell.of(surface, Direction.UP),
            SubareaCell.of(surface, Direction.NORTH), SubareaCell.of(cliff)));
        Parcel parcel = new Parcel("garden-east", ParcelRoles.CROP_PLOT, cells, ParcelSettings.empty(),
            Optional.of("East"), Optional.empty(), Optional.of(SubareaKinds.GARDEN), Optional.of(owner));
        CompoundTag saved = ParcelCodec.encode(parcel);
        assertEquals(ParcelCodec.FORMAT, saved.getInt("format"));
        Parcel back = ParcelCodec.decode(saved);
        assertEquals(parcel, back);
        assertEquals(Optional.of(owner), back.owner());
        assertEquals(Optional.of(SubareaKinds.GARDEN), back.kind());
        assertTrue(back.subareaCells().contains(SubareaCell.of(surface, Direction.NORTH)));
        assertTrue(back.subareaCells().contains(SubareaCell.of(cliff)));
        assertEquals(cliff.getY(), back.subareaCells().stream()
            .filter(cell -> cell.block().equals(cliff)).findFirst().orElseThrow().block().getY());

        CompoundTag oldFormat = saved.copy();
        oldFormat.putInt("format", 1);
        assertEquals(ParcelRefused.Reason.INVALID_FORMAT,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(oldFormat)).reason());
        CompoundTag badSurfaces = saved.copy();
        badSurfaces.putIntArray("surfaces", new int[] {4, 70, -3});
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(badSurfaces)).reason());
        CompoundTag unknownFace = saved.copy();
        unknownFace.putIntArray("surfaces", new int[] {4, 70, -3, 99});
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(unknownFace)).reason());
        CompoundTag faceOutside = saved.copy();
        faceOutside.putIntArray("surfaces", new int[] {9, 70, 9, Direction.UP.get3DDataValue()});
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(faceOutside)).reason());
        CompoundTag partialOwner = saved.copy();
        partialOwner.remove("owner_id");
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(partialOwner)).reason());
        CompoundTag unknownOwner = saved.copy();
        unknownOwner.putString("owner", "realm");
        assertEquals(ParcelRefused.Reason.MALFORMED,
            assertThrows(ParcelRefused.class, () -> ParcelCodec.decode(unknownOwner)).reason());

        Parcel replayed = parcel.withRole(ParcelRoles.FALLOW);
        assertEquals(ParcelRoles.FALLOW, replayed.role());
        assertEquals(cells, replayed.subareaCells());
        assertEquals(parcel.kind(), replayed.kind());
        assertEquals(parcel.owner(), replayed.owner());
    }

    @Test
    public void aRoleSuppliesItsOwnSettingsCodec() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("folkways_test", "custom_codec_role");
        ParcelRole custom = new ParcelRole.Defined(id, Schema.none(), new ParcelSettingsCodec() {
            @Override
            public CompoundTag encode(ParcelSettings settings) {
                CompoundTag tag = new CompoundTag();
                tag.putString("marker", "custom");
                tag.put("values", Value.saveAll(settings.parameters()));
                return tag;
            }

            @Override
            public ParcelSettings decode(CompoundTag tag) {
                if (!"custom".equals(tag.getString("marker"))) {
                    throw new ParcelRefused(ParcelRefused.Reason.MALFORMED, "custom codec marker is missing");
                }
                return ParcelSettings.ofParameters(Value.loadAll(tag.getCompound("values")))
                    .withFlag("decoded_by_role", true);
            }
        });
        ParcelRoles.register(custom);
        Parcel parcel = new Parcel("custom", id, Set.of(new BlockPos(0, 64, 0)),
            ParcelSettings.empty().withCount("size", 3), Optional.empty());
        CompoundTag saved = ParcelCodec.encode(parcel);
        assertEquals(Tag.TAG_COMPOUND, saved.get("settings").getId());
        CompoundTag settingsTag = saved.getCompound("settings");
        assertEquals("custom", settingsTag.getString("marker"));
        Parcel back = ParcelCodec.decode(saved);
        assertEquals(3, back.settings().count("size"));
        assertTrue(back.settings().flag("decoded_by_role"));
    }

    @Test
    public void settingsReadLikeTheBookAndConformToASchema() {
        ResourceLocation fallbackChoice = ResourceLocation.withDefaultNamespace("wheat");
        ResourceLocation otherChoice = ResourceLocation.withDefaultNamespace("carrot");
        Schema schema = new Schema(List.of(
            new Schema.Setting.Flag("do", "", ResourceLocation.withDefaultNamespace("stick"), true),
            new Schema.Setting.Count("amount", "", ResourceLocation.withDefaultNamespace("stick"), 0, 10, 4),
            new Schema.Setting.Choice("pick", "", ResourceLocation.withDefaultNamespace("stick"),
                List.of(fallbackChoice, otherChoice), fallbackChoice),
            new Schema.Setting.Items("items", "", ResourceLocation.withDefaultNamespace("stick"),
                List.of(ItemFilter.item(fallbackChoice)))));

        ParcelSettings defaults = ParcelSettings.byDefault(schema);
        assertTrue(defaults.flag("do"));
        assertEquals(4, defaults.count("amount"));
        assertEquals(fallbackChoice, defaults.choice("pick"));
        assertTrue(defaults.items("items").isPresent());

        ParcelSettings chosen = ParcelSettings.empty()
            .withFlag("do", false)
            .withCount("amount", 7)
            .withChoice("pick", otherChoice);
        ParcelSettings kept = chosen.conformedTo(schema);
        assertFalse(kept.flag("do"));
        assertEquals(7, kept.count("amount"));
        assertEquals(otherChoice, kept.choice("pick"));

        ParcelSettings outOfRange = ParcelSettings.empty()
            .withFlag("do", true)
            .withCount("amount", 42)
            .withChoice("pick", ResourceLocation.withDefaultNamespace("beetroot"));
        ParcelSettings fixed = outOfRange.conformedTo(schema);
        assertTrue(fixed.flag("do"));
        assertEquals(4, fixed.count("amount"));
        assertEquals(fallbackChoice, fixed.choice("pick"));
        assertFalse(fixed.flag("missing"));
        assertEquals(0, fixed.count("missing"));
        assertThrows(IllegalStateException.class, () -> fixed.choice("missing"));

        assertEquals(kept, ParcelSettings.load(kept.save()));

        Settings fallback = new Settings() {
            @Override
            public boolean flag(String key) {
                return "from-zone".equals(key);
            }

            @Override
            public int count(String key) {
                return "count".equals(key) ? 9 : 0;
            }

            @Override
            public ResourceLocation choice(String key) {
                return fallbackChoice;
            }

            @Override
            public Optional<io.github.izakyl.folkways.core.item.api.ItemSpec> items(String key) {
                return Optional.empty();
            }
        };
        ParcelSettings wrapped = ParcelSettings.wrapping(fallback);
        assertTrue(wrapped.flag("from-zone"));
        assertEquals(9, wrapped.count("count"));
        assertEquals(fallbackChoice, wrapped.choice("anything"));
        ParcelSettings overridden = wrapped.withFlag("from-zone", false).withCount("count", 2);
        assertFalse(overridden.flag("from-zone"));
        assertEquals(2, overridden.count("count"));
    }

    @Test
    public void registeringPublishesParcelRolesAndDefaultRoles() {
        ResourceLocation roleId = ResourceLocation.fromNamespaceAndPath("folkways_test", "registered_role");
        ResourceLocation delegation = ResourceLocation.fromNamespaceAndPath("folkways_test", "registered_delegation");
        ParcelRole role = ParcelRole.plain(roleId);
        Registering registering = new Registering(new Registering.Registry() {
            @Override
            public void enrollment(ResourceLocation owner, Enrollment enrollment) {
            }

            @Override
            public void admission(ResourceLocation owner, ResourceLocation residentKind, Admission how) {
            }

            @Override
            public void residentLines(ResourceLocation owner, Function<Colony, Optional<ResidentLines>> provider) {
            }

            @Override
            public void ghostSource(ResourceLocation owner, Function<Colony, Optional<GhostSource>> provider) {
            }

            @Override
            public void memberPointing(ResourceLocation owner, Function<Colony, Optional<MemberPointing>> provider) {
            }

            @Override
            public void holding(ResourceLocation delegation, Function<Colony, Optional<HoldingKind>> kind) {
            }

            @Override
            public void panel(ResourceLocation owner, Function<Colony, Optional<ColonyPanel>> panel) {
            }

            @Override
            public void parcelRole(ParcelRole published) {
                ParcelRoles.register(published);
            }

            @Override
            public void defaultParcelRole(ResourceLocation forDelegation, ResourceLocation forRole) {
                ParcelRoles.registerDefaultRole(forDelegation, forRole);
            }
        });
        registering.parcelRole(role);
        registering.defaultParcelRole(delegation, roleId);
        assertTrue(ParcelRoles.find(roleId).isPresent());
        assertEquals(roleId, ParcelRoles.defaultRole(delegation));
        registering.defaultParcelRole(delegation, roleId);
        assertThrows(IllegalStateException.class, () -> registering.parcelRole(role));
        registering.close();
        assertThrows(IllegalStateException.class, () -> registering.parcelRole(
            ParcelRole.plain(ResourceLocation.fromNamespaceAndPath("folkways_test", "closed_role"))));
    }

    @Test
    public void zoneSettingsParametersReadThroughParcelSettings() {
        ColonySettings zone = ColonySettings.empty()
            .with("clear", new ColonySettings.Value.Flag(true))
            .with("fill", new ColonySettings.Value.Flag(false))
            .with("block", new ColonySettings.Value.Items(List.of(
                ItemFilter.item(ResourceLocation.withDefaultNamespace("oak_log")))));
        ParcelSettings parcel = ParcelSettings.ofParameters(zone.parameters());
        assertTrue(parcel.flag("clear"));
        assertFalse(parcel.flag("fill"));
        assertTrue(parcel.items("block").flatMap(io.github.izakyl.folkways.core.item.api.ItemSpec::item).isPresent());
    }

    @Test
    public void parcelScopeAlignsWithBuildingEffectParcels() {
        Parcel parcel = new Parcel("field-east", ParcelRoles.CROP_PLOT, Set.of(new BlockPos(1, 64, 1)),
            ParcelSettings.empty(), Optional.empty());
        EffectScope.Parcel scope = new EffectScope.Parcel(Optional.of(parcel.scopeRole()),
            Optional.of(parcel.scopeId()));
        EffectContext context = EffectContext.builder()
            .parcelRole(parcel.scopeRole())
            .parcelId(parcel.scopeId())
            .build();
        assertTrue(scope.matches(context));
        assertFalse(scope.matches(EffectContext.builder()
            .parcelRole(parcel.scopeRole())
            .parcelId("another")
            .build()));
    }
}
