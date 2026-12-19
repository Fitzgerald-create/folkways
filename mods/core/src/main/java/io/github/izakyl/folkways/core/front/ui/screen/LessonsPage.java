package io.github.izakyl.folkways.core.front.ui.screen;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.AlignItems;
import io.github.izakyl.folkways.core.front.api.ui.Draw;
import io.github.izakyl.folkways.core.front.api.ui.Rows;
import io.github.izakyl.folkways.core.front.api.ui.Tokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.appliedenergistics.yoga.YogaJustify;

// The lessons as a tree: categories hold folders, folders hold scenes. A branch opens its own screen, with a
// breadcrumb and Back; a leaf plays. The scenes are the client's to know and to play, so on the server this page is
// an empty tree; it carries no synced value for the two to disagree on.
public final class LessonsPage implements Draw {

    private static final String PLAY = "▶";

    // A node names the lesson it plays, if any: a leaf plays it on a click, a branch from the button at its end.
    public record Node(String token, String nameKey, Optional<ResourceLocation> icon,
                       Optional<ResourceLocation> plays, String playToken, List<Node> children,
                       boolean openByDefault) {
        public Node {
            children = List.copyOf(children);
        }

        public boolean branch() {
            return !children.isEmpty();
        }
    }

    private static Supplier<List<Node>> roots = List::of;
    private static Consumer<ResourceLocation> player = lesson -> { };
    // The branch the player last walked into stays so for the session, across reopening the book.
    private static final List<String> SAVED = new ArrayList<>();
    private final List<Node> trail = new ArrayList<>();
    private Drilldown nav;

    private LessonsPage() {
    }

    public static LessonsPage create() {
        return new LessonsPage();
    }

    public static void install(Supplier<List<Node>> tree, Consumer<ResourceLocation> plays) {
        roots = tree;
        player = plays;
    }

    @Override
    public UIElement build(Player viewer) {
        nav = new Drilldown();
        restore();
        show();
        return nav.frame();
    }

    private void restore() {
        trail.clear();
        List<Node> level = roots.get();
        for (String token : SAVED) {
            Node match = null;
            for (Node node : level) {
                if (node.branch() && node.token().equals(token)) {
                    match = node;
                    break;
                }
            }
            if (match == null) {
                break;
            }
            trail.add(match);
            level = match.children();
        }
        remember();
    }

    private void remember() {
        SAVED.clear();
        trail.forEach(node -> SAVED.add(node.token()));
    }

    private UIElement node(Node node) {
        if (!node.branch()) {
            Button leaf = Drilldown.leafRow(node.token(), Component.translatable(node.nameKey()), node.icon());
            node.plays().ifPresent(lesson -> leaf.setOnClick(event -> player.accept(lesson)));
            return leaf;
        }
        Button head = Drilldown.openRow(node.token(), Component.translatable(node.nameKey()), node.icon(), null);
        head.setOnClick(event -> {
            trail.add(node);
            remember();
            show();
        });
        if (node.plays().isEmpty()) {
            return head;
        }
        ResourceLocation lesson = node.plays().get();
        Button all = Rows.act();
        all.layout(layout -> layout.height(Rows.ROW_HEIGHT - 2)
            .justifyContent(YogaJustify.CENTER).alignItems(AlignItems.CENTER));
        all.addChildren(Rows.worn(Component.literal(PLAY)));
        all.setOnClick(event -> player.accept(lesson));
        all.style(style -> style.tooltips(Component.translatable("folkways.lessons.play_all")));
        Tokens.name(all, node.playToken());
        UIElement row = Rows.strip().addChildren(head, all);
        row.layout(layout -> layout.gapAll(1));
        return row;
    }

    private void show() {
        List<Node> listed = trail.isEmpty() ? roots.get() : trail.getLast().children();
        UIElement body = Rows.table();
        if (!trail.isEmpty() && trail.getLast().plays().isPresent()) {
            Node branch = trail.getLast();
            ResourceLocation lesson = branch.plays().get();
            Button all = new Button().setText(Component.literal(PLAY + " ")
                .append(Component.translatable("folkways.lessons.play_all")));
            all.layout(layout -> layout.widthAuto().flexShrink(0).height(Rows.ROW_HEIGHT - 4));
            all.setOnClick(event -> player.accept(lesson));
            Tokens.name(all, branch.playToken());
            body.addChildren(Rows.strip().addChildren(all));
        }
        for (Node child : listed) {
            body.addChildren(node(child));
        }
        ScrollerView scroller = Rows.fills(Rows.box());
        scroller.addScrollViewChild(Rows.page().addChildren(body));
        if (trail.isEmpty()) {
            nav.showRoot(scroller);
        } else {
            nav.show(steps(), scroller);
        }
    }

    private List<Drilldown.Step> steps() {
        List<Drilldown.Step> steps = new ArrayList<>();
        steps.add(new Drilldown.Step(Component.translatable("folkways.tab.lessons"), "folkways.tab.lessons", () -> {
            trail.clear();
            remember();
            show();
        }));
        for (int index = 0; index < trail.size(); index++) {
            Node node = trail.get(index);
            int keep = index + 1;
            steps.add(new Drilldown.Step(Component.translatable(node.nameKey()), node.token(), () -> {
                while (trail.size() > keep) {
                    trail.removeLast();
                }
                remember();
                show();
            }));
        }
        return steps;
    }
}
