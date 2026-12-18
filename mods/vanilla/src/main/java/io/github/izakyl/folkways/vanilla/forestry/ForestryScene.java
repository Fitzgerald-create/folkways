package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.front.api.ponder.PonderScenery.Body;
import io.github.izakyl.folkways.core.front.api.ponder.PonderScenery;
import io.github.izakyl.folkways.core.front.api.ponder.Scenes;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@OnlyIn(Dist.CLIENT)
public final class ForestryScene {

    private static final int PLATE = 11;
    private static final float FACING_NORTH = 180.0F;

    private ForestryScene() {
    }

    public static void declare(FMLClientSetupEvent event) {
        event.enqueueWork(() -> Scenes.folder(Scenes.Category.PRODUCTION, ForestryContent.ID, "folkways.lessons.forestry",
            ResourceLocation.withDefaultNamespace("oak_sapling"),
            Scenes.scene("folkways_vanilla", "forestry", ForestryScene::program)));
    }

    public static void program(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("forestry", "Forestry: a managed stand, not just saplings");
        PonderScenery.openWorld(scene, util, PLATE);
        PonderScenery.grassGround(scene, util, PLATE);

        tree(scene, util, 1, 1, 4, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(scene, util, 2, 3, 5, Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES);
        tree(scene, util, 6, 2, 4, Blocks.SPRUCE_LOG, Blocks.SPRUCE_LEAVES);
        tree(scene, util, 4, 4, 4, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(scene, util, 2, 5, 4, Blocks.SPRUCE_LOG, Blocks.SPRUCE_LEAVES);
        Selection trail = util.select().fromTo(2, 0, 7, 7, 0, 7);
        scene.world().setBlocks(trail, Blocks.DIRT_PATH.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(7, 1, 7), Blocks.LANTERN.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(2, 1, 7), Blocks.OAK_SIGN.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(7, 1, 1), Blocks.BEE_NEST.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(7, 1, 2), Blocks.POPPY.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(7, 1, 3), Blocks.DANDELION.defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(0, 0, 0, PLATE - 1, 6, PLATE - 1), Direction.DOWN);
        scene.idle(10);

        Selection stand = util.select().fromTo(1, 0, 1, 8, 5, 7);
        scene.overlay().showOutline(PonderPalette.GREEN, "stand", stand, 100);
        scene.overlay().showText(90)
            .text("Mark the stand with the colony book like a farm, then right-click and choose Forestry. On its card set Tree species, Logging intensity (0–100) and Renew felled sites.")
            .pointAt(util.vector().topOf(4, 1, 4))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(100);

        scene.overlay().showOutline(PonderPalette.OUTPUT, "tree", util.select().fromTo(4, 1, 4, 4, 5, 4), 90);
        scene.overlay().showText(90)
            .text("Intensity decides how much is felled and how much is kept. A stand still at the default 50% with no plan reads as not configured, so its style stays Undetermined.")
            .pointAt(util.vector().topOf(4, 3, 4))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(100);

        Body forester = PonderScenery.body(scene, PersonBody.RESIDENT.get(), util.vector().topOf(4, 0, 5), FACING_NORTH);
        scene.idle(10);
        forester.hold(scene, new ItemStack(Items.IRON_AXE));
        scene.idle(10);
        for (int y = 4; y >= 1; y--) {
            scene.world().destroyBlock(util.grid().at(4, y, 4));
            scene.idle(5);
        }
        scene.world().setBlocks(util.select().fromTo(3, 4, 3, 5, 4, 5), Blocks.AIR.defaultBlockState(), true);
        scene.world().destroyBlock(util.grid().at(4, 5, 4));
        forester.hold(scene, new ItemStack(Items.OAK_LOG, 2));
        scene.idle(15);
        forester.hold(scene, new ItemStack(Items.OAK_SAPLING));
        scene.world().setBlock(util.grid().at(4, 1, 4), Blocks.OAK_SAPLING.defaultBlockState(), false);
        scene.idle(15);
        forester.hold(scene, ItemStack.EMPTY);
        scene.overlay().showOutline(PonderPalette.GREEN, "sapling", util.select().position(util.grid().at(4, 1, 4)), 80);
        scene.overlay().showText(90)
            .text("Foresters raise saplings in nursery cells, replant, fell chosen trees, haul logs and, with Renew felled sites on, renew felled spots.")
            .pointAt(util.vector().topOf(4, 1, 4))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(100);

        Selection mixed = util.select().fromTo(1, 1, 1, 6, 6, 5);
        scene.overlay().showOutline(PonderPalette.BLUE, "mixed", mixed, 90);
        scene.overlay().showText(100)
            .text("A stand logged at half or more is an Economic forest; below half with trees left it is a Scenic forest. A pure nursery counts as Economic. The card lists each branch with current and needed values.")
            .pointAt(util.vector().topOf(2, 2, 3))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(110);

        Selection grove = util.select().fromTo(7, 0, 1, 7, 2, 3);
        scene.overlay().showOutline(PonderPalette.OUTPUT, "trail", trail, 80);
        scene.overlay().showOutline(PonderPalette.BLUE, "grove", grove, 80);
        scene.overlay().showText(100)
            .text("Scenic extras come from the blocks: a continuous trail with a sign or light, and birdhouses beside flowers. Mixed wood needs three species; layered canopy and understory add more scenery.")
            .pointAt(util.vector().topOf(4, 1, 7))
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(110);
    }

    private static void tree(SceneBuilder scene, SceneBuildingUtil util, int x, int z, int height, Block log,
            Block leaves) {
        for (int y = 1; y <= height; y++) {
            scene.world().setBlock(util.grid().at(x, y, z), log.defaultBlockState(), false);
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    scene.world().setBlock(util.grid().at(x + dx, height, z + dz), leaves.defaultBlockState(), false);
                }
            }
        }
        scene.world().setBlock(util.grid().at(x, height + 1, z), leaves.defaultBlockState(), false);
    }
}
