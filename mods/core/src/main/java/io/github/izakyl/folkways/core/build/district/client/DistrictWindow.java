package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import io.github.izakyl.folkways.core.build.draft.client.KnobValues;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.core.front.api.ui.Picker;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import io.github.izakyl.folkways.core.front.api.ui.Dock;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.ui.screen.DeskTextures;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * The district settings window and its pickers, on an LDLib2 desk whose widget receives input before the brush,
 * and the card of the district picked, docked down the right ({@link DistrictCard}).
 */
final class DistrictWindow {

    static final DistrictWindow WINDOW = new DistrictWindow();

    private Screen screen;
    private ModularUI ui;
    private UIElement desk;
    private DistrictCard docked;
    private final Set<Integer> captured = new HashSet<>();
    private Dialog popup;
    private Dialog picker;
    private UUID pendingPlanDistrict;
    private String pendingPlanSubarea;

    private DistrictWindow() {
    }

    // -------------------------------------------------------------------------------------------- the widget

    void attach(Screen target, Consumer<GuiEventListener> add) {
        if (screen != target) {
            detach();
            screen = target;
            UIElement root = new UIElement().layout(layout -> layout.widthPercent(100).heightPercent(100));
            root.addClass("folkways_desk");
            root.setAllowHitTest(false);
            DeskTextures.installPopups(root);
            desk = root;
            ui = new ModularUI(UI.of(root, List.of(
                StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC),
                StylesheetManager.INSTANCE.getStylesheetSafe(
                    ResourceLocation.fromNamespaceAndPath("folkways_core", "lss/desk.lss")))),
                Minecraft.getInstance().player);
        }
        ui.setScreenAndInit(target);
        add.accept(ui.getWidget());
    }

    void detach() {
        if (ui != null) {
            ui.onRemoved();
        }
        ui = null;
        screen = null;
        desk = null;
        captured.clear();
        popup = null;
        picker = null;
    }

    boolean attachedTo(Screen target) {
        return ui != null && screen == target;
    }

    private boolean active() {
        return OverheadTools.selected().map(tool -> tool.id().equals(DistrictTool.ID)).orElse(false);
    }

    void tick() {
        if (ui == null) {
            return;
        }
        if (Minecraft.getInstance().screen != screen) {
            detach();
            return;
        }
        ui.tick();
        if (!active()) {
            pendingPlanDistrict = null;
            pendingPlanSubarea = null;
            if (Dock.shown().filter(DistrictCard.class::isInstance).isEmpty()) {
                closeAllPopups();
            }
            docked = null;
            return;
        }
        if (pendingPlanDistrict != null && pendingPlanSubarea != null && desk != null) {
            UUID district = pendingPlanDistrict;
            String subarea = pendingPlanSubarea;
            pendingPlanDistrict = null;
            pendingPlanSubarea = null;
            closeAllPopups();
            plan(district, subarea);
        }
        drawCard();
    }

    // ------------------------------------------------------------------------------------------------ the pickers

    void settings(DistrictData.Kind kind, KnobValues initial, Consumer<KnobValues> applied) {
        if (desk == null) {
            return;
        }
        closeAllPopups();
        Dialog dialog = new Dialog();
        Tokens.name(dialog, "folkways.district.settings");
        dialog.titleBar.addChildren(new Label().setText(Component.translatable("folkways.district.knobs")
            .append(" — ").append(kind.title())));
        UIElement page = Rows.page().layout(layout -> layout.gapAll(1).paddingAll(3));
        ScrollerView scroll = Rows.fills(Rows.box());
        scroll.layout(layout -> layout.widthPercent(100).minWidth(0));
        scroll.addScrollViewChild(page);
        UIElement column = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
            .flexGrow(1).flexShrink(1).minWidth(0).minHeight(0)).addChildren(scroll);
        UIElement body = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).heightPercent(100).gapAll(Rows.GAP)).addChildren(column);
        dialog.addContent(body);
        class Editor {
            DistrictData.Settings settings = kind.settings(initial);
            KnobValues values = KnobValues.restore(settings.schema(), initial.save(settings.schema()));

            void rebuild() {
                page.clearAllChildren();
                DistrictKnobs.rows(DistrictKnobs.TOKEN, settings, values, this::changed, opened -> picker = opened)
                    .forEach(page::addChildren);
            }

            void changed() {
                DistrictData.Settings next = kind.settings(values);
                if (!next.equals(settings)) {
                    // A different style has its own material defaults.
                    var saved = new net.minecraft.nbt.CompoundTag();
                    saved.putString("style", values.choice("style").toString());
                    values = KnobValues.restore(next.schema(), saved);
                    settings = next;
                    rebuild();
                }
            }
        }
        Editor editor = new Editor();
        editor.rebuild();
        Button cancel = new Button().setText(Component.translatable("folkways.action.cancel"));
        cancel.setOnClick(event -> closeAllPopups());
        dialog.addButton(cancel);
        Button apply = new Button().setText(Component.translatable("folkways.district.settings.apply"));
        Tokens.name(apply, "folkways.district.settings.apply");
        apply.setOnClick(event -> {
            closeAllPopups();
            applied.accept(editor.values);
        });
        dialog.addButton(apply);
        dialog.setClickOutsideClose(false);
        popup = Picker.show(dialog, desk, 300, Math.min(440, 80 + editor.settings.schema().settings().size() * 25));
    }

    private static final String SUBAREA_MENU = "folkways.district.subarea.menu.";

    /**
     * Opens the state menu of an explicit subarea: what state it is in, what states the server offers and why a
     * candidate cannot be taken. The candidates and their labels all come from the server.
     */
    void states(UUID district, String subarea) {
        if (desk == null) {
            return;
        }
        closeAllPopups();
        JsonObject args = new JsonObject();
        args.addProperty("id", district.toString());
        args.addProperty("subarea", subarea);
        ClientDistricts.ask("subarea_states", args, reply -> statesAsked(district, reply));
    }

    private void statesAsked(UUID district, JsonObject reply) {
        DistrictStates.Menu menu = DistrictStates.menu(reply);
        if (!menu.applied()) {
            DistrictTool.TOOL.refuse(menu.reason());
            return;
        }
        if (desk == null) {
            return;
        }
        openStates(district, menu);
    }

    private void openStates(UUID district, DistrictStates.Menu menu) {
        Dialog dialog = new Dialog();
        Tokens.name(dialog, "folkways.district.states");
        dialog.titleBar.addChildren(new Label().setText(subareaTitle(district, menu)));
        UIElement page = Rows.page().layout(layout -> layout.gapAll(1).paddingAll(3));
        ScrollerView scroll = Rows.fills(Rows.box());
        scroll.layout(layout -> layout.widthPercent(100).minWidth(0));
        scroll.addScrollViewChild(page);
        UIElement column = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
            .flexGrow(1).flexShrink(1).minWidth(0).minHeight(0)).addChildren(scroll);
        UIElement body = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).heightPercent(100).gapAll(Rows.GAP)).addChildren(column);
        dialog.addContent(body);

        Component current = menu.state()
            .map(state -> stateName(state, menu.states()))
            .orElseGet(() -> Component.translatable(SUBAREA_MENU + "unset"));
        page.addChildren(Rows.figure(Component.translatable(SUBAREA_MENU + "current"), current));
        Component form = menu.currentStyle()
            .map(style -> menu.currentStyleLabel().<Component>map(Component::translatable)
                .orElseGet(() -> Component.literal(style)))
            .orElseGet(() -> Component.translatable("folkways.district.subdistrict.current.undetermined"));
        page.addChildren(Rows.figure(Component.translatable(SUBAREA_MENU + "current_style"), form));
        menu.scenery().ifPresent(scenery -> {
            page.addChildren(Rows.figure(Component.translatable(SUBAREA_MENU + "scenery"),
                Component.literal(number(scenery.own()))));
            page.addChildren(Rows.figure(Component.translatable(SUBAREA_MENU + "farm_bonus"),
                Component.literal("+" + number(scenery.farmBonus()))));
        });
        menu.cropPlan().ifPresent(plan -> {
            page.addChildren(Rows.figure(Component.translatable(DistrictPlans.KEY + "title"),
                DistrictPlans.summary(plan)));
            page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "effects",
                DistrictPlans.effectsLine(plan))));
            if (plan.preferPremium()) {
                page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "prefer_premium")));
            }
            DistrictPlans.progress(plan).ifPresent(line -> page.addChildren(Rows.note(line)));
            Button edit = new Button().setText(Component.translatable(DistrictPlans.KEY + "edit"));
            Tokens.name(edit, "folkways.district.plan.edit");
            edit.addClass("folkways_candidate");
            edit.layout(layout -> layout.widthPercent(100));
            edit.setOnClick(event -> {
                closeAllPopups();
                plan(district, menu.subarea());
            });
            page.addChildren(edit);
        });
        if (!menu.traits().isEmpty() || !menu.effects().isEmpty()) {
            page.addChildren(Rows.heading(Component.translatable(SUBAREA_MENU + "traits")));
            for (DistrictData.Trait trait : menu.traits()) {
                Component node = Component.translatable("folkways.farm.node." + trait.node());
                page.addChildren(Rows.note(trait.total() == 1 ? node
                    : Component.translatable("folkways.farm.card.trait_line", node, trait.tier(), trait.total())));
            }
            if (!menu.effects().isEmpty()) {
                page.addChildren(Rows.heading(Component.translatable(TraitEffectText.HEADING)));
                for (DistrictData.Effect effect : menu.effects()) {
                    page.addChildren(Rows.note(TraitEffectText.line(
                        new TraitEffectText.Effect(effect.stat(), effect.value(), effect.percent()))));
                }
            }
        }
        menu.shed().ifPresent(shed -> page.addChildren(Rows.note(Component.translatable(
            "folkways.farm.card.shed_quota", shed.used(), shed.cap()))));
        if (menu.missingStructure()) {
            page.addChildren(Rows.text(Component.translatable("folkways.district.subdistrict.missing_structure")
                .withStyle(ChatFormatting.GOLD)));
        }
        if (menu.underConstruction()) {
            page.addChildren(Rows.text(Component.translatable(SUBAREA_MENU + "under_construction")
                .withStyle(ChatFormatting.GOLD)));
        }
        if (menu.stale()) {
            page.addChildren(Rows.text(Component.translatable(SUBAREA_MENU + "stale")
                .withStyle(ChatFormatting.GOLD)));
            Button rebuild = new Button().setText(Component.translatable(SUBAREA_MENU + "rebuild"));
            rebuild.addClass("folkways_candidate");
            rebuild.layout(layout -> layout.widthPercent(100));
            if (menu.underConstruction() || menu.state().isEmpty()) {
                rebuild.setActive(false);
            } else {
                rebuild.setOnClick(event -> {
                    closeAllPopups();
                    setState(district, menu.subarea(), menu.state().get(), true);
                });
            }
            page.addChildren(rebuild);
        }
        for (DistrictStates.Candidate candidate : menu.states()) {
            page.addChildren(candidateRow(district, menu, candidate));
        }
        dialog.setClickOutsideClose(false);
        int traits = menu.traits().isEmpty() && menu.effects().isEmpty() ? 0
            : 16 + 12 * (menu.traits().size()
                + (menu.effects().isEmpty() ? 0 : 1 + menu.effects().size()));
        int extra = (menu.stale() ? 46 : 0) + (menu.cropPlan().isPresent() ? 46 : 0) + traits
            + (menu.shed().isPresent() ? 12 : 0) + (menu.scenery().isPresent() ? 24 : 0);
        popup = Picker.show(dialog, desk, 320, Math.min(360, 120 + menu.states().size() * 42 + extra));
    }

    /**
     * The panel title of one subarea: its style name with the ordinal among the district's subareas that read under
     * the same name (棚区1, 棚区2). The current style is used when one is determined, else the target state's label;
     * an older client without the district's subareas falls back to the plain state-menu title.
     */
    private static Component subareaTitle(UUID district, DistrictStates.Menu menu) {
        List<DistrictData.Subarea> parts = ClientDistricts.district(district)
            .map(DistrictData.Plan::subareas).orElse(List.of());
        String ownKey = null;
        for (DistrictData.Subarea part : parts) {
            if (part.id().equals(menu.subarea())) {
                ownKey = subareaLabelKey(part);
                break;
            }
        }
        if (ownKey == null) {
            ownKey = menu.currentStyleLabel().orElseGet(() -> stateLabelKey(menu));
        }
        if (ownKey == null) {
            return Component.translatable(SUBAREA_MENU + "title");
        }
        Component base = Component.translatable(ownKey);
        String wording = base.getString();
        int number = 0;
        boolean found = false;
        for (DistrictData.Subarea part : parts) {
            String key = subareaLabelKey(part);
            if (key == null || !Component.translatable(key).getString().equals(wording)) {
                continue;
            }
            number++;
            if (part.id().equals(menu.subarea())) {
                found = true;
                break;
            }
        }
        if (!found) {
            number++;
        }
        return Component.translatable(SUBAREA_MENU + "named_title", base,
            Component.literal(Integer.toString(Math.max(1, number))));
    }

    private static String subareaLabelKey(DistrictData.Subarea part) {
        if (part == null) {
            return null;
        }
        if (part.currentStyleLabel().filter(key -> !key.isEmpty()).isPresent()) {
            return part.currentStyleLabel().get();
        }
        if (!part.kindLabel().isEmpty()) {
            return part.kindLabel();
        }
        return null;
    }

    private static String stateLabelKey(DistrictStates.Menu menu) {
        if (menu.state().isEmpty()) {
            return null;
        }
        return menu.states().stream()
            .filter(candidate -> candidate.id().equals(menu.state().get()))
            .map(DistrictStates.Candidate::label)
            .filter(label -> !label.isEmpty())
            .findFirst()
            .orElse(null);
    }

    private static String number(double value) {
        double rounded = Math.round(value * 100.0D) / 100.0D;
        if (rounded == Math.rint(rounded)) {
            return Long.toString((long) rounded);
        }
        String written = Double.toString(rounded);
        return written.endsWith(".0") ? written.substring(0, written.length() - 2) : written;
    }

    private UIElement candidateRow(UUID district, DistrictStates.Menu menu, DistrictStates.Candidate candidate) {
        UIElement block = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
            .widthPercent(100).gapAll(1));
        MutableComponent text = stateLabel(candidate).copy();
        if (candidate.current()) {
            text = text.append(" · ").append(Component.translatable(SUBAREA_MENU + "current_mark"));
        }
        Button press = new Button().setText(text);
        press.addClass("folkways_candidate");
        press.layout(layout -> layout.widthPercent(100));
        boolean locked = menu.underConstruction() || candidate.disabled();
        if (locked) {
            press.setActive(false);
        } else {
            press.setOnClick(event -> {
                closeAllPopups();
                setState(district, menu.subarea(), candidate.id());
            });
        }
        block.addChildren(press);
        Component orders = !candidate.build()
            ? Component.translatable(SUBAREA_MENU + "no_orders")
            : candidate.files()
                ? candidate.structure()
                    .map(structure -> (Component) Component.translatable(SUBAREA_MENU + "orders",
                        Component.literal(structure)))
                    .orElseGet(() -> Component.translatable(SUBAREA_MENU + "orders_plain"))
                : Component.translatable(SUBAREA_MENU + "orders_later",
                    Component.literal(candidate.structure().orElse(candidate.id())));
        block.addChildren(Rows.note(orders));
        Component area = candidate.maxCells() > 0
            ? Component.translatable(SUBAREA_MENU + "area_range", menu.area(), candidate.minCells(),
                candidate.maxCells())
            : Component.translatable(SUBAREA_MENU + "area_open", menu.area(), candidate.minCells());
        block.addChildren(Rows.note(area));
        if (candidate.autoSplit() && candidate.maxCells() > 0 && menu.area() > candidate.maxCells()) {
            block.addChildren(Rows.note(Component.translatable(SUBAREA_MENU + "area_auto_split",
                candidate.maxCells())));
        }
        if (menu.replacesStructure() && !candidate.current()) {
            block.addChildren(Rows.note(Component.translatable(SUBAREA_MENU + "demolish_first")));
        }
        if (candidate.disabled() && !candidate.reason().isEmpty()) {
            block.addChildren(Rows.note(DistrictTool.reason(candidate.reason())));
        }
        return block;
    }

    private static Component stateLabel(DistrictStates.Candidate candidate) {
        return candidate.label().isEmpty() ? Component.literal(candidate.id())
            : Component.translatable(candidate.label());
    }

    private static Component stateName(String state, List<DistrictStates.Candidate> candidates) {
        return candidates.stream().filter(candidate -> candidate.id().equals(state))
            .map(DistrictWindow::stateLabel).findFirst()
            .orElseGet(() -> Component.literal(state));
    }

    private void setState(UUID district, String subarea, String state) {
        setState(district, subarea, state, false);
    }

    private void setState(UUID district, String subarea, String state, boolean rebuild) {
        if (desk == null) {
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("id", district.toString());
        args.addProperty("subarea", subarea);
        args.addProperty("state", state);
        if (rebuild) {
            args.addProperty("rebuild", true);
        }
        // A creative painter who asked for work to be finished at once has this subarea's ground finished at once too.
        boolean print = DistrictTool.creative() && DistrictTool.TOOL.completing();
        if (print) {
            args.addProperty("realize", "print");
        }
        ClientDistricts.ask("subarea_state", args, reply -> stateSet(district, state, reply, print));
    }

    private void stateSet(UUID district, String state, JsonObject reply, boolean print) {
        if (DistrictTool.applied(reply)) {
            ClientDistricts.refresh();
            DistrictTool.TOOL.select(district);
            int split = DistrictData.integer(reply, "split", 1);
            if (split > 1) {
                DistrictTool.TOOL.notice(Component.translatable(SUBAREA_MENU + "split_done", split));
                return;
            }
            // A state that asks for a structure files nothing while no planner builds it, and the player is told so.
            if (reply.has("wants") && reply.get("wants").getAsBoolean()
                    && !(reply.has("filed") && reply.get("filed").getAsBoolean())) {
                boolean files = reply.has("files") && reply.get("files").getAsBoolean();
                DistrictTool.TOOL.notice(files
                    ? Component.translatable("folkways.district.reason.not_filed")
                    : Component.translatable(SUBAREA_MENU + "filed_later",
                        Component.literal(DistrictData.string(reply, "structure", state))));
                return;
            }
            // A non-cropping state writes its state only: the ground is not tilled or sown, and the player is told.
            if (print && reply.has("planted") && !reply.get("planted").getAsBoolean()) {
                DistrictTool.TOOL.notice(Component.translatable(SUBAREA_MENU + "not_planted"));
            }
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        DistrictTool.TOOL.refuse(reason.isEmpty() ? "refused" : reason);
    }

    // ------------------------------------------------------------------------------------------------ crop plans

    /** Asks for a subarea's crop plan editor as soon as the district tool is the active tool of the view. */
    void laterPlan(UUID district, String subarea) {
        pendingPlanDistrict = district;
        pendingPlanSubarea = subarea;
    }

    /** Asks the server for a parcel's plan and the crops it accepts, then opens the plan editor on the answer. */
    void plan(UUID district, String subarea) {
        if (desk == null) {
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("id", district.toString());
        args.addProperty("subarea", subarea);
        args.addProperty("action", "get");
        ClientDistricts.ask("subarea_plan", args, reply -> planAsked(district, subarea, reply));
    }

    private void planAsked(UUID district, String subarea, JsonObject reply) {
        if (!DistrictTool.applied(reply)) {
            DistrictTool.TOOL.refuse(DistrictData.string(reply, "reason", "not_planable"));
            return;
        }
        Optional<DistrictData.CropPlan> plan = DistrictData.cropPlan(reply.get("crop_plan"));
        if (desk == null) {
            return;
        }
        if (plan.isEmpty()) {
            DistrictTool.TOOL.refuse("not_planable");
            return;
        }
        openPlan(district, subarea, plan.get(), DistrictData.crops(reply.get("crops")),
            DistrictData.maturityDays(reply.get("maturity_days")));
    }

    /**
     * The crop plan editor: the plan a parcel follows now, then the planting mode chosen first among single,
     * striped or checker mix, rotation and fallow, the chosen mode's configured effects, the ordered crops that
     * mode allows (a rotation may add a resting step), premium-first sowing, and the rotation trigger, each step's
     * length with its crop's maturity and the group when the mode is a rotation. Apply stores the plan.
     */
    private void openPlan(UUID district, String subarea, DistrictData.CropPlan current, List<String> catalogue,
            Map<String, Integer> maturity) {
        Dialog dialog = new Dialog();
        Tokens.name(dialog, "folkways.district.plan");
        dialog.titleBar.addChildren(new Label().setText(Component.translatable(DistrictPlans.KEY + "title")));
        UIElement page = Rows.page().layout(layout -> layout.gapAll(1).paddingAll(3));
        ScrollerView scroll = Rows.fills(Rows.box());
        scroll.layout(layout -> layout.widthPercent(100).minWidth(0));
        scroll.addScrollViewChild(page);
        UIElement column = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.COLUMN)
            .flexGrow(1).flexShrink(1).minWidth(0).minHeight(0)).addChildren(scroll);
        UIElement body = new UIElement().layout(layout -> layout.flexDirection(FlexDirection.ROW)
            .widthPercent(100).heightPercent(100).gapAll(Rows.GAP)).addChildren(column);
        dialog.addContent(body);

        CropPlan.Kind initialKind = kindOf(current.kind());
        List<ResourceLocation> initialCrops = cropsOf(current.crops());
        CropPlan.Trigger initialTrigger = "DAYS".equals(current.trigger())
            ? CropPlan.Trigger.DAYS : CropPlan.Trigger.HARVEST;
        List<Integer> initialPeriods = new ArrayList<>();
        for (int index = 0; index < initialCrops.size(); index++) {
            ResourceLocation crop = initialCrops.get(index);
            int step = 1;
            if (initialKind == CropPlan.Kind.ROTATION) {
                List<Integer> saved = current.periods();
                if (saved.size() == initialCrops.size()) {
                    step = saved.get(index);
                } else if (saved.size() == 1) {
                    step = saved.getFirst();
                } else if (saved.isEmpty()) {
                    step = defaultPeriod(crop, initialTrigger, maturity);
                }
            }
            initialPeriods.add(Math.max(1, Math.min(CropPlan.MAX_PERIOD, step)));
        }

        class Editor {
            CropPlan.Kind kind = initialKind;
            List<ResourceLocation> crops = new ArrayList<>(initialCrops);
            CropPlan.Trigger trigger = initialTrigger;
            List<Integer> periods = new ArrayList<>(initialPeriods);
            int group = Math.max(0, Math.min(CropPlan.MAX_GROUP, current.group()));
            boolean preferPremium = current.preferPremium();
            int trimmedTo = 0;
            Runnable refresh = () -> { };

            CropPlan built() {
                boolean rotation = kind == CropPlan.Kind.ROTATION;
                return new CropPlan(kind, crops, rotation ? group : 0,
                    rotation ? trigger : CropPlan.Trigger.HARVEST, rotation ? periods : List.of(), preferPremium);
            }

            void resetPeriods() {
                for (int index = 0; index < periods.size(); index++) {
                    periods.set(index, defaultPeriod(crops.get(index), trigger, maturity));
                }
            }

            int cropLimit() {
                return kind == CropPlan.Kind.SINGLE ? 1 : CropPlan.MAX_CROPS;
            }

            boolean valid() {
                try {
                    built();
                    return true;
                } catch (IllegalArgumentException unfinished) {
                    return false;
                }
            }

            void changed() {
                refresh.run();
            }

            void rebuild() {
                page.clearAllChildren();
                page.addChildren(Rows.figure(Component.translatable(DistrictPlans.KEY + "parcel"),
                    ZoneParts.DEFAULT_ID.equals(subarea) ? Component.translatable(DistrictPlans.KEY + "parcel_all")
                        : Component.literal(subarea)));
                page.addChildren(Rows.figure(Component.translatable(DistrictPlans.KEY + "current"),
                    DistrictPlans.summary(current)));
                DistrictPlans.progress(current).ifPresent(line -> page.addChildren(Rows.note(line)));
                page.addChildren(Rows.heading(Component.translatable(DistrictPlans.KEY + "mode_title")));
                UIElement kinds = Rows.row().layout(layout -> layout.flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP)
                    .heightAuto().gapAll(2));
                for (CropPlan.Kind option : CropPlan.Kind.values()) {
                    Button press = new Button().setText(kindLabel(option));
                    if (option == kind) {
                        press.setText(kindLabel(option).copy().append(" · ")
                            .append(Component.translatable(SUBAREA_MENU + "current_mark")));
                    }
                    press.setOnClick(event -> {
                        if (kind == option) {
                            return;
                        }
                        kind = option;
                        trimmedTo = 0;
                        if (kind == CropPlan.Kind.FALLOW) {
                            crops.clear();
                            periods.clear();
                        } else if (kind == CropPlan.Kind.SINGLE && crops.size() > 1) {
                            while (crops.size() > 1) {
                                crops.removeLast();
                                if (periods.size() > 1) {
                                    periods.removeLast();
                                }
                            }
                            trimmedTo = 1;
                        }
                        rebuild();
                    });
                    kinds.addChildren(press);
                }
                page.addChildren(kinds);
                page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "effects_title")));
                for (Component line : DistrictPlans.effectsDetail(kind)) {
                    page.addChildren(Rows.note(line));
                }
                if (trimmedTo > 0) {
                    page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "too_many", trimmedTo)
                        .withStyle(ChatFormatting.GOLD)));
                }
                if (kind == CropPlan.Kind.FALLOW) {
                    page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "fallow_note")));
                } else {
                    page.addChildren(Rows.heading(Component.translatable(DistrictPlans.KEY + "crops")));
                    for (int index = 0; index < crops.size(); index++) {
                        final int at = index;
                        ResourceLocation crop = crops.get(index);
                        UIElement row = Rows.row();
                        row.addChildren(Rows.icon(DistrictPlans.cropIcon(crop.toString())));
                        row.addChildren(Rows.name(DistrictPlans.cropName(crop.toString())));
                        Button change = new Button().setText(Component.translatable(DistrictPlans.KEY + "change"));
                        change.setOnClick(event -> {
                            List<ResourceLocation> others = new ArrayList<>(crops);
                            others.remove(at);
                            pickCrop(change, kind, others, catalogue, picked -> {
                                crops.set(at, picked);
                                periods.set(at, defaultPeriod(picked, trigger, maturity));
                                trimmedTo = 0;
                                rebuild();
                            });
                        });
                        row.addChildren(change);
                        if (crops.size() > 1) {
                            Button up = new Button().setText(Component.literal("↑"));
                            up.setActive(at > 0);
                            up.setOnClick(event -> {
                                ResourceLocation held = crops.get(at);
                                crops.set(at, crops.get(at - 1));
                                crops.set(at - 1, held);
                                int heldPeriod = periods.get(at);
                                periods.set(at, periods.get(at - 1));
                                periods.set(at - 1, heldPeriod);
                                rebuild();
                            });
                            Button down = new Button().setText(Component.literal("↓"));
                            down.setActive(at < crops.size() - 1);
                            down.setOnClick(event -> {
                                ResourceLocation held = crops.get(at);
                                crops.set(at, crops.get(at + 1));
                                crops.set(at + 1, held);
                                int heldPeriod = periods.get(at);
                                periods.set(at, periods.get(at + 1));
                                periods.set(at + 1, heldPeriod);
                                rebuild();
                            });
                            Button remove = new Button().setText(Component.literal("×"));
                            remove.setOnClick(event -> {
                                crops.remove(at);
                                periods.remove(at);
                                trimmedTo = 0;
                                rebuild();
                            });
                            row.addChildren(up, down, remove);
                        }
                        page.addChildren(row);
                    }
                    int least = kind == CropPlan.Kind.MIX_STRIPES || kind == CropPlan.Kind.MIX_CHECKER ? 2 : 1;
                    if (crops.size() < cropLimit()) {
                        Button add = new Button().setText(Component.translatable(DistrictPlans.KEY + "add_crop"));
                        add.setOnClick(event -> pickCrop(add, kind, crops, catalogue, picked -> {
                            crops.add(picked);
                            periods.add(defaultPeriod(picked, trigger, maturity));
                            trimmedTo = 0;
                            rebuild();
                        }));
                        page.addChildren(add);
                    }
                    if (crops.size() < least) {
                        page.addChildren(Rows.note(least == 2
                            ? Component.translatable(DistrictPlans.KEY + "need_crops", least)
                            : Component.translatable(DistrictPlans.KEY + "need_one")));
                    }
                    if (kind == CropPlan.Kind.SINGLE && crops.size() >= 1) {
                        page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY
                            + "need_one_single")));
                    }
                    Button premium = new Button().setText(preferLabel(preferPremium));
                    premium.setOnClick(event -> {
                        preferPremium = !preferPremium;
                        rebuild();
                    });
                    page.addChildren(premium);
                    page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "prefer_premium_note")));
                    if (kind == CropPlan.Kind.ROTATION) {
                        page.addChildren(Rows.heading(Component.translatable(DistrictPlans.KEY + "rotation")));
                        UIElement triggers = Rows.row();
                        for (CropPlan.Trigger option : CropPlan.Trigger.values()) {
                            Button press = new Button().setText(DistrictPlans.triggerName(option.name()));
                            if (option == trigger) {
                                press.setText(DistrictPlans.triggerName(option.name()).copy().append(" · ")
                                    .append(Component.translatable(SUBAREA_MENU + "current_mark")));
                            }
                            press.setOnClick(event -> {
                                if (trigger != option) {
                                    trigger = option;
                                    resetPeriods();
                                }
                                rebuild();
                            });
                            triggers.addChildren(press);
                        }
                        page.addChildren(triggers);
                        page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "period")));
                        String unit = trigger == CropPlan.Trigger.DAYS
                            ? DistrictPlans.KEY + "period_unit.days" : DistrictPlans.KEY + "period_unit.harvest";
                        for (int index = 0; index < crops.size(); index++) {
                            final int at = index;
                            ResourceLocation stepCrop = crops.get(index);
                            UIElement stepRow = Rows.row();
                            stepRow.addChildren(Rows.name(DistrictPlans.cropName(stepCrop.toString())));
                            if (!CropPlan.FALLOW_CROP.equals(stepCrop)) {
                                Integer days = maturity.get(stepCrop.toString());
                                if (days != null && days > 0) {
                                    stepRow.addChildren(Rows.aside(Component.translatable(
                                        DistrictPlans.KEY + "maturity", days)));
                                }
                            }
                            TextField stepField = new TextField();
                            stepField.setNumbersOnlyInt(1, CropPlan.MAX_PERIOD);
                            stepField.textFieldStyle(style -> style.placeholder(Component.empty()));
                            stepField.setValue(Integer.toString(periods.get(index)), false);
                            stepField.setTextResponder(typed -> {
                                try {
                                    periods.set(at, Integer.parseInt(typed.trim()));
                                    changed();
                                } catch (NumberFormatException unfinished) {
                                    // Half-typed: the last whole number stands.
                                }
                            });
                            stepField.layout(layout -> layout.width(44).flexShrink(0));
                            stepRow.addChildren(stepField, Rows.aside(Component.translatable(unit)));
                            page.addChildren(stepRow);
                        }
                        TextField groupField = new TextField();
                        groupField.setNumbersOnlyInt(0, CropPlan.MAX_GROUP);
                        groupField.textFieldStyle(style -> style.placeholder(Component.empty()));
                        groupField.setValue(Integer.toString(group), false);
                        groupField.setTextResponder(typed -> {
                            try {
                                group = Integer.parseInt(typed.trim());
                                changed();
                            } catch (NumberFormatException unfinished) {
                                // Half-typed: the last whole number stands.
                            }
                        });
                        groupField.layout(layout -> layout.width(44).flexShrink(0));
                        UIElement groupRow = Rows.row();
                        groupRow.addChildren(Rows.name(Component.translatable(DistrictPlans.KEY + "group")),
                            groupField);
                        page.addChildren(groupRow);
                        page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "group_note")));
                    }
                }
                if (!valid()) {
                    page.addChildren(Rows.note(Component.translatable(DistrictPlans.KEY + "invalid")
                        .withStyle(ChatFormatting.GOLD)));
                }
                refresh.run();
            }
        }
        Editor editor = new Editor();
        Button cancel = new Button().setText(Component.translatable("folkways.action.cancel"));
        cancel.setOnClick(event -> closeAllPopups());
        dialog.addButton(cancel);
        Button apply = new Button().setText(Component.translatable(DistrictPlans.KEY + "apply"));
        Tokens.name(apply, "folkways.district.plan.apply");
        editor.refresh = () -> apply.setActive(editor.valid());
        apply.setOnClick(event -> {
            try {
                setPlan(district, subarea, editor.built());
            } catch (IllegalArgumentException unfinished) {
                DistrictTool.TOOL.refuse("invalid_plan");
            }
        });
        dialog.addButton(apply);
        editor.rebuild();
        dialog.setClickOutsideClose(false);
        popup = Picker.show(dialog, desk, 330, 320);
    }

    private static Component kindLabel(CropPlan.Kind kind) {
        return DistrictPlans.kindName(kind.name());
    }

    private static Component preferLabel(boolean on) {
        Component label = Component.translatable(DistrictPlans.KEY + "prefer_premium");
        return on ? label.copy().append(" · ").append(Component.translatable(SUBAREA_MENU + "current_mark"))
            : label;
    }

    private static final int DEFAULT_MATURITY_DAYS = 3;

    /** The step length a newly chosen crop or trigger starts with: one harvest, or its days to maturity. */
    private static int defaultPeriod(ResourceLocation crop, CropPlan.Trigger trigger, Map<String, Integer> maturity) {
        if (trigger != CropPlan.Trigger.DAYS || CropPlan.FALLOW_CROP.equals(crop)) {
            return 1;
        }
        return Math.max(1, Math.min(CropPlan.MAX_PERIOD,
            maturity.getOrDefault(crop.toString(), DEFAULT_MATURITY_DAYS)));
    }

    private static CropPlan.Kind kindOf(String written) {
        try {
            return CropPlan.Kind.parse(written);
        } catch (RuntimeException unknown) {
            return CropPlan.Kind.SINGLE;
        }
    }

    private static List<ResourceLocation> cropsOf(List<String> written) {
        List<ResourceLocation> crops = new ArrayList<>();
        for (String id : written) {
            ResourceLocation crop = ResourceLocation.tryParse(id);
            if (crop != null && !crops.contains(crop)) {
                crops.add(crop);
            }
        }
        return crops;
    }

    /** Opens the crop picker for one slot: the crops not already in the plan, and for a rotation a resting step. */
    private void pickCrop(UIElement host, CropPlan.Kind kind, List<ResourceLocation> held, List<String> catalogue,
            Consumer<ResourceLocation> picked) {
        List<Picker.Row> rows = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (ResourceLocation crop : held) {
            taken.add(crop.toString());
        }
        for (String id : catalogue) {
            if (taken.contains(id)) {
                continue;
            }
            ResourceLocation crop = ResourceLocation.tryParse(id);
            if (crop == null) {
                continue;
            }
            rows.add(new Picker.Row(id, Picker.labelOf(crop), Picker.iconOf(crop)));
        }
        if (kind == CropPlan.Kind.ROTATION && !taken.contains(CropPlan.FALLOW_CROP.toString())) {
            rows.add(new Picker.Row(CropPlan.FALLOW_CROP.toString(),
                Component.translatable(DistrictPlans.KEY + "fallow_step"),
                Picker.iconOf(ResourceLocation.withDefaultNamespace("dirt"))));
        }
        picker = Picker.open(host, Component.translatable(DistrictPlans.KEY + "pick_crop"), rows, null, key -> {
            ResourceLocation crop = ResourceLocation.tryParse(key);
            if (crop != null) {
                picked.accept(crop);
            }
        });
    }

    private void setPlan(UUID district, String subarea, CropPlan plan) {
        if (desk == null) {
            return;
        }
        JsonObject args = new JsonObject();
        args.addProperty("id", district.toString());
        args.addProperty("subarea", subarea);
        args.addProperty("action", "set");
        args.addProperty("kind", plan.kind().name());
        JsonArray crops = new JsonArray();
        for (ResourceLocation crop : plan.crops()) {
            crops.add(crop.toString());
        }
        args.add("crops", crops);
        args.addProperty("group", plan.rotationGroup());
        args.addProperty("trigger", plan.trigger().name());
        JsonArray periods = new JsonArray();
        for (int step : plan.periods()) {
            periods.add(step);
        }
        args.add("periods", periods);
        args.addProperty("prefer_premium", plan.preferPremium());
        ClientDistricts.ask("subarea_plan", args, this::planSaved);
    }

    private void planSaved(JsonObject reply) {
        if (DistrictTool.applied(reply)) {
            closeAllPopups();
            ClientDistricts.refresh();
            DistrictTool.TOOL.notice(Component.translatable(DistrictPlans.KEY + "saved"));
            return;
        }
        String reason = DistrictData.string(reply, "reason", "");
        DistrictTool.TOOL.refuse(reason.isEmpty() ? "refused" : reason);
    }

    private boolean popupOpen() {
        return popup != null && popup.getParent() != null;
    }

    // --------------------------------------------------------------------------------------------------- the card

    /**
     * The card of the district picked with the tool, docked down the right as every card is from above; picking
     * another, or none, puts it away.
     */
    private void drawCard() {
        Optional<UUID> picked = DistrictTool.TOOL.selected().filter(id -> ClientDistricts.district(id).isPresent());
        Optional<Dock.Content> shown = Dock.shown();
        if (picked.isEmpty()) {
            if (docked != null && shown.filter(content -> content == docked).isPresent()) {
                Dock.close(docked);
            }
            docked = null;
            return;
        }
        if (shown.filter(content -> content instanceof DistrictCard card && card.id().equals(picked.get()))
                .isEmpty()) {
            docked = new DistrictCard(picked.get());
            Dock.show(docked);
        }
    }

    static Component lotState(String state) {
        return Component.translatableWithFallback("folkways.district.lot." + state, state.replace('_', ' '));
    }

    static Component role(String role) {
        return Component.translatableWithFallback("folkways.district.role." + role, role.replace('_', ' '));
    }

    /** Whether a field of the pickers is being typed in, which keeps the keys it takes. */
    boolean typing() {
        return ui != null && ui.getFocusedElement() instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
    }

    /** A key for the field being typed in, handed straight to it before the view's own keys read it. */
    boolean keyed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            return closePopup();
        }
        if (!typing()) {
            return false;
        }
        ui.getWidget().keyPressed(keyCode, scanCode, modifiers);
        return true;
    }

    boolean closePopup() {
        if (picker != null && picker.getParent() != null) {
            picker.close();
            picker = null;
            return true;
        }
        picker = null;
        if (!popupOpen()) {
            popup = null;
            return false;
        }
        popup.close();
        popup = null;
        return true;
    }

    void closeAllPopups() {
        if (picker != null && picker.getParent() != null) {
            picker.close();
        }
        picker = null;
        closePopup();
    }

    // ----------------------------------------------------------------------------------------- pointer routing

    /** Whether the pointer is on an open picker rather than the ground. */
    boolean covers(double x, double y) {
        return popupOpen();
    }

    private boolean over(double x, double y) {
        if (ui == null || (!active() && !popupOpen())) {
            return false;
        }
        ui.refreshHoveredElementAtScreen((float) x, (float) y);
        return ui.getLastHoveredElement() != null;
    }

    boolean pressed(double x, double y, int button) {
        if (!over(x, y)) {
            return false;
        }
        captured.add(button);
        ui.getWidget().mouseClicked(x, y, button);
        return true;
    }

    boolean dragged(double x, double y, int button, double dx, double dy) {
        if (!captured.contains(button)) {
            return false;
        }
        ui.getWidget().mouseDragged(x, y, button, dx, dy);
        return true;
    }

    boolean released(double x, double y, int button) {
        if (!captured.remove(button)) {
            return false;
        }
        if (ui != null) {
            ui.getWidget().mouseReleased(x, y, button);
        }
        return true;
    }

    boolean scrolled(double x, double y, double dx, double dy) {
        if (!over(x, y)) {
            return false;
        }
        ui.getWidget().mouseScrolled(x, y, dx, dy);
        return true;
    }

    void reset() {
        docked = null;
        popup = null;
        picker = null;
    }
}
