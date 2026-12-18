package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.extension.api.Declaring;
import io.github.izakyl.folkways.core.front.api.Category;
import io.github.izakyl.folkways.core.front.api.Delegation;
import io.github.izakyl.folkways.core.front.api.Enrollment;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.Registering;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Shape;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaConfig;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * The independent mine facility: an automatic-output holding with its own delegation and work space. Its output is
 * settled per cycle through M21 from the data-pack output table and stored in the existing storage blocks found
 * inside the mine zone; no dig-speed bonus applies any more and no block, block entity, container or item is
 * registered for it.
 */
public final class MineContent {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine");

    /** The data-pack output profile drawn once per production cycle. */
    public static final ResourceLocation PROFILE = ID;

    /** The activity recorded on each settlement context. */
    public static final ResourceLocation WORK =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mining");

    /** The modifier source used for the mine's own size scaling. */
    public static final ResourceLocation MODIFIER_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine_size");

    private static final ResourceLocation ICON = ResourceLocation.withDefaultNamespace("iron_pickaxe");

    private MineContent() {
    }

    public static void declare(Declaring declaring) {
        declaring.colony(ID, scope -> {
            scope.activeWhileHeld(ID);
            MinePresence state = new MinePresence(scope.colony(), scope.server());
            scope.share(state);
            scope.tick(state::tick);
            scope.closed(state::closed);
        });
    }

    public static void enroll(Registering registering) {
        registering.defaultParcelRole(ID, ParcelRoles.MINE_FACE);
        registering.holding(ID,
            colony -> colony.service(ID, MinePresence.class).map(HoldingKind.class::cast));
        registering.enrollment(ID, new Enrollment(List.of(new Delegation(ID,
            new Shape.Volume(FolkwaysVanillaConfig.maxMineCells()), Schema.none(), ICON)
            .in(Category.CONSTRUCTION)), Schema.none()));
    }
}
