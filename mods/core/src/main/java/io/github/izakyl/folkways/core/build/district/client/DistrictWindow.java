package io.github.izakyl.folkways.core.build.district.client;

import com.google.gson.JsonObject;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import io.github.izakyl.folkways.core.build.draft.client.KnobValues;
import io.github.izakyl.folkways.core.front.api.ui.Picker;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import io.github.izakyl.folkways.core.front.api.ui.Dock;
import io.github.izakyl.folkways.core.front.api.ui.OverheadTools;
import io.github.izakyl.folkways.core.front.ui.screen.DeskTextures;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.HashSet;
import java.util.List;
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
            if (Dock.shown().filter(DistrictCard.class::isInstance).isEmpty()) {
                closeAllPopups();
            }
            docked = null;
            return;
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
        dialog.titleBar.addChildren(new Label().setText(Component.translatable(SUBAREA_MENU + "title")));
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
        int extra = menu.stale() ? 46 : 0;
        popup = Picker.show(dialog, desk, 320, Math.min(320, 120 + menu.states().size() * 42 + extra));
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
        ClientDistricts.ask("subarea_state", args, reply -> stateSet(district, state, reply));
    }

    private void stateSet(UUID district, String state, JsonObject reply) {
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
            }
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
